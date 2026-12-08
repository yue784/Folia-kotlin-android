package dev.folia.data.online

import org.json.JSONObject

/** 扫码这一轮此刻处在哪一步（800 过期 / 801 待扫 / 802 已扫待确认 / 803 成功）。 */
enum class NeteaseQrState { WAITING, SCANNED, CONFIRMED, EXPIRED, ERROR }

/** 一张待扫的二维码：`unikey` 用于轮询，`qrUrl` 就是二维码里真正要编码的内容。 */
data class NeteaseQrTicket(val unikey: String, val qrUrl: String)

data class NeteaseQrStatus(
    val state: NeteaseQrState,
    /** 仅当 [state] 为 [NeteaseQrState.CONFIRMED] 时非空：可直接落盘的登录 Cookie。 */
    val cookie: String? = null,
    val message: String? = null,
)

/**
 * 网易云扫码登录（纯 Kotlin，直连官方服务器，不依赖任何自建后端）。
 *
 * 流程与 NeteaseCloudMusicApi 的 `login_qr_*` 一致：
 * 1. `/weapi/login/qrcode/unikey` 取一次 key；
 * 2. 二维码内容就是 `https://music.163.com/login?codekey=<unikey>`，本地生成 QR 图；
 * 3. 每 2s 轮询 `/weapi/login/qrcode/client/login`，803 时把 Set-Cookie 收起来当登录凭证。
 *
 * 一个实例对应一轮登录：`create()` 会清掉上一轮攒下的 Cookie。
 */
class NeteaseQrLogin {

    private val cookies = LinkedHashMap<String, String>()

    suspend fun create(): NeteaseQrTicket {
        cookies.clear()
        val response = NeteaseWeApi.post("/weapi/login/qrcode/unikey", JSONObject().put("type", 1))
        absorb(response.setCookies)
        val unikey = response.json.optString("unikey")
        if (unikey.isBlank()) {
            throw IllegalStateException("网易云没有返回二维码 key")
        }
        return NeteaseQrTicket(unikey, "https://music.163.com/login?codekey=$unikey")
    }

    suspend fun check(unikey: String): NeteaseQrStatus {
        val response = NeteaseWeApi.post(
            "/weapi/login/qrcode/client/login",
            JSONObject().put("key", unikey).put("type", 1),
            cookieHeader(),
        )
        absorb(response.setCookies)
        val code = response.json.optInt("code", -1)
        val message = response.json.optString("message")
        return when (code) {
            800 -> NeteaseQrStatus(NeteaseQrState.EXPIRED, message = message)
            801 -> NeteaseQrStatus(NeteaseQrState.WAITING, message = message)
            802 -> NeteaseQrStatus(NeteaseQrState.SCANNED, message = message)
            803 -> NeteaseQrStatus(NeteaseQrState.CONFIRMED, cookie = cookieHeader(), message = message)
            else -> NeteaseQrStatus(NeteaseQrState.ERROR, message = message.ifBlank { "code=$code" })
        }
    }

    /**
     * 登录后取一次账号资料：昵称 / 头像 / 会员。
     *
     * `/weapi/w/nuser/account/get` 的 `profile` 里三样都有（`vipType` 11 是黑胶、10 是音乐包），
     * 一次请求就能把平台行填满；失败返回 null，界面回退成「已登录」。
     */
    suspend fun fetchProfile(cookie: String): NeteaseProfile? = try {
        val response = NeteaseWeApi.post("/weapi/w/nuser/account/get", JSONObject(), cookie)
        val profile = response.json.optJSONObject("profile")
        val account = response.json.optJSONObject("account")
        if (profile == null && account == null) {
            null
        } else {
            val fromProfile = profile?.optInt("vipType", 0) ?: 0
            val fromAccount = account?.optInt("vipType", 0) ?: 0
            NeteaseProfile(
                // `profile.userId` 是账号数字 id：歌单接口要它，别拿别的字段凑。
                userId = profile?.opt("userId")?.toString()?.takeIf { it.isNotBlank() && it != "0" },
                nickname = profile?.optString("nickname")?.takeIf { it.isNotBlank() },
                avatarUrl = profile?.optString("avatarUrl")?.takeIf { it.startsWith("http") },
                vipType = if (fromProfile > 0) fromProfile else fromAccount,
            )
        }
    } catch (error: Exception) {
        null
    }

    private fun absorb(setCookies: List<String>) {
        setCookies.forEach { raw ->
            val pair = raw.substringBefore(';').trim()
            val name = pair.substringBefore('=').trim()
            if (name.isNotEmpty()) cookies[name] = pair
        }
    }

    private fun cookieHeader(): String = cookies.values.joinToString("; ")
}
