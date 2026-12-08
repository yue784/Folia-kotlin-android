package dev.folia.data.online

import org.json.JSONObject

/** 酷狗扫码这一轮处在哪一步（0 过期 / 1 待扫 / 2 已扫待确认 / 4 授权成功）。 */
enum class KugouQrState { WAITING, SCANNED, CONFIRMED, EXPIRED, ERROR }

/** 一张待扫的二维码：[key] 用于轮询，[qrUrl] 是二维码里真正要编码的内容。 */
data class KugouQrTicket(val key: String, val qrUrl: String)

data class KugouQrStatus(
    val state: KugouQrState,
    /** 仅当 [state] 为 [KugouQrState.CONFIRMED] 时非空：登录后有期限的 token。 */
    val token: String? = null,
    val userId: String? = null,
    val nickname: String? = null,
    /**
     * 扫码响应里可能直接带的会员票据。上游（`kugou.js:4714`）也是从这里取：
     * 取得到就省掉一次 `login_by_token`，取不到再换。
     */
    val vipToken: String? = null,
    /** 酷狗原始档位码（6/33/4…），由上层折算成 [KugouVip]。 */
    val rawVipType: Int = 0,
    val message: String? = null,
)

/**
 * 酷狗扫码登录（纯 Kotlin，直连 `login-user.kugou.com`，不经自建后端）。
 *
 * 协议取自 KuGouMusicApi 的 `login_qr_key` / `login_qr_check` 两个模块：
 * 1. `GET /v2/qrcode` 取一次 key（返回体里的 `data.qrcode`）；
 * 2. 二维码内容是 H5 登录页 `https://h5.kugou.com/apps/loginQRCode/html/index.html?qrcode=<key>`；
 * 3. 每 2s 轮询 `GET /v2/get_userinfo_qrcode`，`data.status=4` 时带着 `token` / `userid`。
 *
 * 两个接口都要 `signature`：把**全部**请求参数按 `key=value` 拼接、按 key 排序，
 * 前后各夹一个盐再取 md5（`signatureWebParams`）。签名用的是**未编码**的原值，
 * 编码只发生在拼 URL 这一步——少这一步服务端会回 `error_code=20010`。
 *
 * 参数里除了接口自己的那几个，还必须带 `mid` / `dfid` / `clientver` / `clienttime`
 * 这些设备默认参数：它们同样参与签名，缺一个都会被判成伪造请求。
 */
class KugouQrLogin(
    private val device: KugouDeviceIdentity,
    /**
     * 设备登记。**必须在取码之前**跑一次：酷狗的 token 与 `dfid` 绑定，
     * 用没登记过的设备出码，token 能用但取流一律 20028（需要二次验证）。
     */
    private val registry: KugouDeviceRegistry? = null,
) {

    /** 取一张二维码。返回的 key 里已经带上了 appid 尾巴，轮询时原样回传即可。 */
    suspend fun create(): KugouQrTicket {
        registry?.ensureRegistered()
        val identity = device.current()
        val params = commonParams(identity) + mapOf(
            "appid" to QR_APPID,
            "type" to "1",
            "plat" to "4",
            // 二维码指向的登录页要声明「这次登录是哪个客户端在办」：写 3116，扫码后
            // 服务端才会按 Android 客户端（3116/11440）签发 token。写 1005 拿到的是
            // 概念版 token，拿去 `/v5/url` 一律被判「客户端与凭证不匹配」。
            "qrcode_txt" to "$QR_PAGE?appid=$APPID&",
            "srcappid" to SRC_APPID,
        )
        val json = get("/v2/qrcode", params, identity)
        val key = json.optJSONObject("data")?.optString("qrcode").orEmpty()
        if (key.isBlank()) {
            throw IllegalStateException("酷狗没有返回二维码 key（error_code=${json.optInt("error_code")}）")
        }
        return KugouQrTicket(key, "$QR_PAGE?qrcode=$key")
    }

    suspend fun check(key: String): KugouQrStatus {
        val identity = device.current()
        val json = get("/v2/get_userinfo_qrcode", checkParams(identity, key, APPID), identity)
        // 外层 error_code 非 0 表示这一轮请求本身不成立（key 失效、签名被拒等）；
        // 真正「扫没扫」的进度在内层 data.status。
        val errorCode = json.optInt("error_code", 0)
        if (errorCode != 0) {
            return KugouQrStatus(
                KugouQrState.ERROR,
                message = "error_code=$errorCode",
            )
        }
        var data = json.optJSONObject("data")
            ?: return KugouQrStatus(KugouQrState.ERROR, message = "响应里没有 data")
        // 个别账号在 3116 端只回「授权成功」而不带 token（服务端按旧端签发）。同一个 key
        // 再问一次 1005 就有——这一步只在缺 token 时才发，正常路径不会多打一次。
        if (data.optInt("status", -1) == 4 && data.optString("token").isBlank()) {
            runCatching { get("/v2/get_userinfo_qrcode", checkParams(identity, key, LEGACY_APPID), identity) }
                .getOrNull()
                ?.optJSONObject("data")
                ?.takeIf { it.optString("token").isNotBlank() }
                ?.let { data = it }
        }
        return when (data.optInt("status", -1)) {
            0 -> KugouQrStatus(KugouQrState.EXPIRED)
            1 -> KugouQrStatus(KugouQrState.WAITING)
            2 -> KugouQrStatus(KugouQrState.SCANNED)
            4 -> {
                val token = data.optString("token").takeIf { it.isNotBlank() }
                val userId = data.optString("userid").takeIf { it.isNotBlank() }
                // 酷狗这个接口不一定带昵称；取不到就交给上层回退，不额外为昵称发一次
                // 需要 RSA 签名的 `/v3/get_my_info` 请求。
                val nickname = data.optString("nickname").takeIf { it.isNotBlank() }
                // 会员票据不一定下发，但下发了就是最省事的一条路：直接拿去取流。
                val vipToken = data.optString("vip_token")
                    .ifBlank { data.optString("vipToken") }
                    .takeIf { it.isNotBlank() }
                val rawVip = data.optInt("vip_type", 0).takeIf { it > 0 }
                    ?: data.optInt("vipType", 0)
                if (token == null) {
                    KugouQrStatus(KugouQrState.ERROR, message = "授权成功但没有 token")
                } else {
                    KugouQrStatus(
                        KugouQrState.CONFIRMED,
                        token = token,
                        userId = userId,
                        nickname = nickname,
                        vipToken = vipToken,
                        rawVipType = rawVip,
                    )
                }
            }
            else -> KugouQrStatus(KugouQrState.ERROR, message = "data.status=${data.optInt("status")}")
        }
    }

    private fun checkParams(identity: KugouDevice, key: String, appId: String): Map<String, String> =
        commonParams(identity) + mapOf(
            "plat" to "4",
            "appid" to appId,
            "srcappid" to SRC_APPID,
            "qrcode" to key,
        )

    private suspend fun get(path: String, params: Map<String, String>, identity: KugouDevice): JSONObject =
        HttpJson.getJson(
            "$BASE$path?${signedQuery(params)}",
            mapOf(
                "User-Agent" to USER_AGENT,
                "dfid" to identity.dfid,
                "mid" to identity.mid,
                "clienttime" to params["clienttime"].orEmpty(),
                "kg-rc" to "1",
                "kg-thash" to "5d816a0",
                "kg-rec" to "1",
                "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
            ),
        )

    /** 每个接口都要带的设备参数；`clienttime` 取秒，且必须与请求头里的那份一致。 */
    private fun commonParams(identity: KugouDevice): Map<String, String> = mapOf(
        "dfid" to identity.dfid,
        "mid" to identity.mid,
        "uuid" to "-",
        "clientver" to CLIENTVER,
        "clienttime" to (System.currentTimeMillis() / 1000).toString(),
    )

    /** 先按原值算签名，再统一 URL 编码拼成 query（顺序无关，但键值必须与签名时一致）。 */
    private fun signedQuery(params: Map<String, String>): String {
        val source = params.toSortedMap().entries.joinToString("") { "${it.key}=${it.value}" }
        val signature = md5Hex("$WEB_SALT$source$WEB_SALT")
        return (params + ("signature" to signature))
            .entries
            .joinToString("&") { "${it.key}=${it.value.urlEncoded()}" }
    }

    private companion object {
        const val BASE = "https://login-user.kugou.com"
        const val QR_PAGE = "https://h5.kugou.com/apps/loginQRCode/html/index.html"

        /** 网页版签名盐（`helper.js:41`）。 */
        const val WEB_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"

        /** 取码接口的 appid 与其它接口不同：取码是 1001，查询/授权是 3116（Android 端）。 */
        const val QR_APPID = "1001"

        /** 3116 + 11440：与 `KG_ANDROID_APPID` / `KG_ANDROID_CLIENTVER` 一致。 */
        const val APPID = "3116"

        /** 概念版 appid，只在 3116 没给 token 时兜底问一次。 */
        const val LEGACY_APPID = "1005"
        const val SRC_APPID = "2919"
        const val CLIENTVER = "11440"
        const val USER_AGENT = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"
    }
}
