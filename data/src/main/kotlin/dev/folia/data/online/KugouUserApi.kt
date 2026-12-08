package dev.folia.data.online

import org.json.JSONObject

/**
 * 一份酷狗用户资料：昵称、头像、会员状态。
 *
 * 扫码接口只给 `token` + `userid`，这两样东西都要另外问一次：
 * 1. `POST /v3/get_my_info` 拿昵称与头像，正文里的 `p` 是**酷狗内置公钥做裸 RSA**（无填充）
 *    加密的 `{token, clienttime}`，十六进制大写；1024 位密钥，明文左侧补零到 128 字节。
 * 2. `GET /v1/get_union_vip` 拿会员，见 [KugouVipParser]。
 *
 * 两处都用 Android 版签名：参数（含 `dfid`/`mid`/`clientver`/`clienttime`）按 `key=value`
 * 排序拼接，`get_my_info` 还要**再拼上正文**，前后夹盐取 md5。
 *
 * 任何一步失败都只让对应字段为 null / 0，不影响登录本身——昵称回退成「酷狗用户 <id>」，
 * 会员显示成非会员，而不是把已经成功的扫码登录判成失败。
 */
data class KugouProfile(
    val nickname: String? = null,
    val avatarUrl: String? = null,
    /** null = 这一次没读到会员（别覆盖已知状态）；[KugouVip.NONE_VIP] = 明确不是会员。 */
    val vip: KugouVip? = null,
)

class KugouUserApi(private val device: KugouDeviceIdentity) {

    /** 一次拿全资料；全部请求都失败才返回 null（调用方据此保留上一次的资料）。 */
    suspend fun fetchProfile(token: String, userId: String): KugouProfile? {
        if (token.isBlank()) return null
        val base = try {
            fetchAccount(token, userId)
        } catch (error: Exception) {
            null
        }
        // `get_my_info` 的 data 里偶尔也带会员字段，已经有就不再打第二次。
        val vip = base?.vip?.takeIf { it.isVip }
            ?: try {
                fetchVip(token, userId)
            } catch (error: Exception) {
                null
            }
        // 两问都空 = 这次什么都没问到，交给调用方保留旧值，别把会员清成非会员。
        if (base == null && vip == null) return null
        return KugouProfile(
            nickname = base?.nickname,
            avatarUrl = base?.avatarUrl,
            vip = vip ?: base?.vip,
        )
    }

    /**
     * `get_my_info`：昵称 / 头像，顺带读它可能带的会员字段。
     *
     * 这个接口的 `data` 里有时也直接带 `vip_type`（与 `get_union_vip` 顶层同义），
     * 有就不再打第二次请求；没有（或为 0）再单独查会员。
     */
    private suspend fun fetchAccount(token: String, userId: String): KugouProfile? {
        // 依次试两套客户端身份：token 是扫码（3116）签发的就用 3116；老版本留下的
        // 概念版 token 用 1005。appid 与签名盐必须成对，错配只会回 20018。
        for (profile in PROFILES) {
            val hit = runCatching { fetchAccountOnce(token, userId, profile) }.getOrNull()
            if (hit != null) return hit
        }
        return null
    }

    private suspend fun fetchAccountOnce(
        token: String,
        userId: String,
        profile: Profile,
    ): KugouProfile? {
        val identity = device.current()
        val clientTime = System.currentTimeMillis() / 1000

        val plain = JSONObject().apply {
            put("token", token)
            put("clienttime", clientTime)
        }.toString()
        val body = JSONObject().apply {
            put("visit_time", clientTime)
            put("usertype", 1)
            put("p", KugouSign.rawRsaHex(plain))
            put("userid", userId.toLongOrNull() ?: 0L)
        }.toString()

        val params = linkedMapOf(
            "dfid" to identity.dfid,
            "mid" to identity.mid,
            "uuid" to "-",
            "appid" to profile.appId,
            "clientver" to profile.clientVer,
            "clienttime" to clientTime.toString(),
            "token" to token,
            "userid" to (userId.ifBlank { "0" }),
            "plat" to "1",
        )
        val signature = KugouSign.androidSignature(params, body, profile.salt)
        val query = (params + ("signature" to signature))
            .entries
            .joinToString("&") { "${it.key}=${it.value.urlEncoded()}" }

        val json = HttpJson.postJson(
            "$BASE/v3/get_my_info?$query",
            body,
            headers(identity, clientTime) + ("x-router" to "usercenter.kugou.com"),
        )
        if (json.optInt("error_code", 0) != 0) return null
        val data = json.optJSONObject("data") ?: return null
        return KugouProfile(
            nickname = listOf("nickname", "nick_name", "username", "name")
                .firstNotNullOfOrNull { key ->
                    data.optString(key).trim().takeIf { it.isNotBlank() }
                },
            avatarUrl = listOf("pic", "avatar", "headimg")
                .firstNotNullOfOrNull { key ->
                    data.optString(key).trim().takeIf { it.startsWith("http") }
                },
            vip = KugouVipParser.parse(data),
        )
    }

    /** `get_union_vip`：会员状态。`data` 才有内容，`status` 不为 1 视为这一问没结果。 */
    private suspend fun fetchVip(token: String, userId: String): KugouVip? {
        for (profile in PROFILES) {
            val hit = runCatching { fetchVipOnce(token, userId, profile) }.getOrNull()
            if (hit != null) return hit
        }
        return null
    }

    private suspend fun fetchVipOnce(
        token: String,
        userId: String,
        profile: Profile,
    ): KugouVip? {
        val identity = device.current()
        val clientTime = System.currentTimeMillis() / 1000
        val params = linkedMapOf(
            "dfid" to identity.dfid,
            "mid" to identity.mid,
            "uuid" to "-",
            "appid" to profile.appId,
            "clientver" to profile.clientVer,
            "clienttime" to clientTime.toString(),
            "token" to token,
            "userid" to (userId.ifBlank { "0" }),
            "busi_type" to "concept",
        )
        val query = (params + ("signature" to KugouSign.androidSignature(params, "", profile.salt)))
            .entries
            .joinToString("&") { "${it.key}=${it.value.urlEncoded()}" }
        val json = HttpJson.getJson("$VIP_BASE/v1/get_union_vip?$query", headers(identity, clientTime))
        if (json.optInt("error_code", 0) != 0) return null
        val data = json.optJSONObject("data") ?: return null
        return KugouVipParser.parse(data)
    }

    private fun headers(identity: KugouDevice, clientTime: Long): Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "dfid" to identity.dfid,
        "mid" to identity.mid,
        "clienttime" to clientTime.toString(),
        "kg-rc" to "1",
        "kg-thash" to "5d816a0",
        "kg-rec" to "1",
        "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
    )

    private data class Profile(val appId: String, val clientVer: String, val salt: String)

    private companion object {
        const val BASE = "https://gateway.kugou.com"
        const val VIP_BASE = "https://kugouvip.kugou.com"
        const val USER_AGENT = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"

        /** 扫码签发的 token 属于 3116 端；1005 只用来兜住老版本留下的登录态。 */
        val PROFILES = listOf(
            Profile("3116", "11440", KugouSign.TRACKER_SALT),
            Profile("1005", "20489", KugouSign.ACCOUNT_SALT),
        )
    }
}
