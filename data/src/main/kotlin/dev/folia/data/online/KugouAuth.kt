package dev.folia.data.online

import dev.folia.domain.model.OnlineAuthSession
import dev.folia.domain.model.OnlineAuthUser
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineQrCheck
import dev.folia.domain.model.OnlineQrPhase
import dev.folia.domain.model.OnlineQrTicket
import dev.folia.domain.repository.OnlineAuthProvider
import org.json.JSONObject

/**
 * 酷狗扫码登录（`kugou.js:4620-4730`）。
 *
 * 三步，全部是 `login-user.kugou.com` 的网页签名接口：
 *  1. `/v2/qrcode` 取 key（顺带返回一张 PNG 二维码 data URL）；
 *  2. 用户用酷狗 App 扫这张码；
 *  3. `/v2/get_userinfo_qrcode` 每两秒问一次，`status=4` 时拿到 userid 与 token。
 *
 * 为什么只做扫码：酷狗另有账号密码登录（`kgCookieLoginPwd`），但那条路要处理
 * 验证码与人机校验，客户端无法可靠走完；扫码是酷狗自己的主路径，也最稳。
 */
class KugouAuth(
    private val store: OnlineAuthStore,
    private val device: KugouDeviceIdentity = InMemoryKugouDevice(),
) : OnlineAuthProvider {

    override suspend fun currentUser(): OnlineAuthUser? = store.read(PROVIDER_ID)?.user

    override suspend fun requestQrCode(): OnlineQrTicket {
        val (key, image) = KugouTransport.qrKey(device.current())
        if (key.isEmpty()) {
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_RESPONSE,
                message = "酷狗没有返回二维码，请稍后重试",
                providerId = PROVIDER_ID,
            )
        }
        return OnlineQrTicket(key = key, imageDataUrl = image)
    }

    override suspend fun checkQrCode(key: String): OnlineQrCheck {
        val body = KugouTransport.qrCheck(key, device.current())
        val data = body.optJSONObject("data")
        val status = data?.optInt("status", -1)?.takeIf { it >= 0 } ?: body.optInt("status", -1)
        if (status < 0) {
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_RESPONSE,
                message = "酷狗没有返回扫码状态",
                providerId = PROVIDER_ID,
            )
        }
        when (status) {
            STATUS_EXPIRED -> return OnlineQrCheck(OnlineQrPhase.EXPIRED)
            STATUS_SCANNED -> return OnlineQrCheck(OnlineQrPhase.SCANNED)
            STATUS_CONFIRMED -> Unit
            // 1 = 等待扫码；其余未定义值按「还在等」处理，别把人赶去刷新一张其实还有效的码。
            else -> return OnlineQrCheck(OnlineQrPhase.WAITING)
        }

        val userId = data?.let { firstNonBlank(it.optString("userid"), it.optString("user_id"), it.optString("KugooID")) }
        val token = data?.let { firstNonBlank(it.optString("token"), it.optString("t")) }
        if (userId == null || token == null) {
            // `handleKGLoginQrCheck` 同样把这当成失败：码用掉了但没有凭证，只能换一张。
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_RESPONSE,
                message = "扫码成功但没有拿到登录凭证，请刷新二维码重试",
                providerId = PROVIDER_ID,
            )
        }
        val vipToken = data.let { firstNonBlank(it?.optString("vip_token"), it?.optString("vipToken")) }
        val vipType = data?.let { firstInt(it, "vip_type", "vipType") } ?: 0
        val user = OnlineAuthUser(
            id = userId,
            nickname = data?.let {
                firstNonBlank(it.optString("nickname"), it.optString("nick_name"), it.optString("username"))
            }?.let(::stripTags) ?: "酷狗用户",
            avatarUrl = data?.let {
                firstNonBlank(
                    it.optString("pic"),
                    it.optString("user_pic"),
                    it.optString("avatar"),
                    it.optString("headimg"),
                )
            }?.let(::normalizeAvatar),
            vip = vipType > 0 || vipToken != null,
        )
        // 概念版登录：把网页 token 换成安卓 appToken（`kugou.js` 扫码成功后
        // `saveKGVipSessionCache({ appToken: token })` + `/v5/login_by_token` 刷新）。
        // 换不到 appToken 时仍先落盘网页 token：账号已成立，下次取流会再试一次换 token，
        // 不能因为一次网络抖动就把已扫成功的登录判为失败。
        val webT1 = data?.let { firstNonBlank(it.optString("t1"), it.optString("T1")) }
        var appToken: String? = null
        var effectiveVipToken = vipToken
        var effectiveVipType = vipType
        runCatching {
            sessionLoginResult(userId, token, webT1, device.current()).let { result ->
                appToken = result.token
                if (result.vipToken != null) effectiveVipToken = result.vipToken
                if (result.vipType > 0) effectiveVipType = result.vipType
            }
        }

        // 先落盘再回给界面：返回 CONFIRMED 就意味着「下次启动还是登录状态」，
        // 两者不能有一个先成功、另一个失败。
        store.write(
            PROVIDER_ID,
            OnlineAuthSession(
                user = user.copy(vip = effectiveVipType > 0 || effectiveVipToken != null),
                token = token,
                appToken = appToken,
                webT1 = webT1,
                vipToken = effectiveVipToken,
                vipType = effectiveVipType,
            ),
        )
        return OnlineQrCheck(OnlineQrPhase.CONFIRMED, user.copy(vip = effectiveVipType > 0 || effectiveVipToken != null))
    }

    override suspend fun signOut() {
        store.write(PROVIDER_ID, null)
    }

    /**
     * 重新走一次概念版登录换 appToken（取流时 appToken 失效就调它）。
     *
     * 只更新凭证字段，不动 user —— 头像昵称是扫码那一次的结果，换 token 不会变。
     */
    suspend fun refreshAppToken(): Boolean {
        val session = store.read(PROVIDER_ID) ?: return false
        val result = sessionLoginResult(session.user.id, session.token, session.webT1, device.current())
        if (result.token == null) return false
        store.write(
            PROVIDER_ID,
            session.copy(
                appToken = result.token,
                vipToken = result.vipToken ?: session.vipToken,
                vipType = if (result.vipType > 0) result.vipType else session.vipType,
            ),
        )
        return true
    }

    private suspend fun sessionLoginResult(
        userId: String,
        webToken: String,
        webT1: String?,
        deviceInfo: KugouDevice,
    ): KugouTransport.LoginResult = KugouTransport.loginByToken(
        KugouLogin(userId = userId, webToken = webToken, webT1 = webT1),
        deviceInfo,
    )

    /** 昵称里带 `<em>` 高亮（搜索/推荐接口返回的命中标记），原样显示会露出标签。 */
    private fun stripTags(value: String): String =
        value.replace(Regex("</?em>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<[^>]+>"), "")
            .trim()

    /**
     * 头像地址（`normalizeKGCover`，`kugou.js:1409-1418`）。
     *
     * 三种脏值都要当没有：`null` 字面量、`0`、以及 `/softhead/{size}/0` 这类占位——
     * 直接把占位当头像画出来，用户看到的就是一张破图。
     */
    private fun normalizeAvatar(raw: String): String? {
        var url = raw.trim()
        if (url.isEmpty() || url.equals("null", true) || url == "0" || url == "undefined") return null
        if (Regex("/softhead/(?:\\{size\\}/)?(?:0+|default)", RegexOption.IGNORE_CASE).containsMatchIn(url) &&
            !Regex("/[a-f0-9]{16,}").containsMatchIn(url)
        ) {
            return null
        }
        url = url.replace("{size}", AVATAR_SIZE.toString(), ignoreCase = true)
        if (url.startsWith("//")) url = "https:$url"
        if (url.startsWith("http://")) url = "https://" + url.substring(7)
        return url
    }

    private fun firstNonBlank(vararg values: String?): String? =
        values.firstOrNull { !it.isNullOrBlank() }?.trim()

    /** `vip_type` 有时是数字、有时是字符串（`6` / `"6"`），两种都认。 */
    private fun firstInt(json: JSONObject, vararg keys: String): Int {
        keys.forEach { key ->
            val value = json.opt(key)
            val parsed = when (value) {
                is Number -> value.toInt()
                is String -> value.trim().toIntOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return 0
    }

    private companion object {
        const val PROVIDER_ID = "kugou"

        /** 头像取 180：`kugou.js:864` 的 `normalizeKGCover(..., 180)`。 */
        const val AVATAR_SIZE = 180

        /** `handleKGLoginQrCheck` 的 status 取值（`kugou.js:4662-4663`）。 */
        const val STATUS_EXPIRED = 0
        const val STATUS_SCANNED = 2
        const val STATUS_CONFIRMED = 4
    }
}
