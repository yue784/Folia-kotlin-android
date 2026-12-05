package dev.folia.data.online

import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineProviderError
import org.json.JSONObject
import java.util.Base64

/**
 * 酷狗请求层（原始接口全部收在这里，别的文件不碰平台 URL）。
 *
 * 每条请求都能在 sonnet 里找到对应实现：
 *  - 匿名搜索：`kugou/kugouTransport.ts:252-307`
 *  - 扫码登录：`kugou.js:4572-4730`（`handleKGLoginQrKey/QrCheck`）
 *  - **概念版登录**：`kugou.js:585-710` `refreshKGLoginByToken` → `/v5/login_by_token`
 *  - **登录取流**：`kugou.js:1759-1840` `fetchKGAndroidFastSongUrl` → `/v5/url`
 *  - 网页取流：`kugou.js:3006-3060` `fetchKGPlayGetData` → `wwwapi.kugou.com/yy/index.php`
 *  - 游客取流：`kugou.js` `fetchKGPlayInfo` → `m.kugou.com/app/i/getSongInfo.php`
 *  - 歌词：`android/.../online/KugouNativeLyrics.kt:15-38`
 *
 * ## 为什么必须有「概念版登录」这一步
 *
 * 上游把平台定位成 `lite`（概念版，`KG_PLATFORM='lite'`、`appid=3116`、
 * `clientver=11440`），扫码拿到的只是**网页 token**，只能用来换概念版 token：
 *
 * ```
 * 扫码 token（网页） ── /v5/login_by_token（AES p3/t1/t2 + RSA pk）──> 概念版 appToken
 *        │                                                                    │
 *        └── 直接拿去 /v5/url → 20028「本次请求需要验证」                    └── /v5/url → 会员地址
 * ```
 *
 * 这一步不能省、不能用网页 token 代替。所有函数都是 suspend：内部 [HttpJson] 切 IO 线程，
 * 调用方在主线程也能安全调。
 */
internal object KugouTransport {

    // ---- 签名盐 ----

    /** 搜索/取流签名盐（`kugou.js:166` `KG_ANDROID_SIGN_SALT`）。 */
    private const val ANDROID_SIGN_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"

    /** 网页登录签名盐（`kugou.js:877` `KG_WEB_SIGN_SALT`）。 */
    private const val WEB_SIGN_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"

    /** tracker key 盐（`kugou.js:170`）。 */
    private const val TRACKER_SECRET = "185672dd44712f60bb1736df5a377e82"

    // ---- 端点 ----

    private const val SEARCH_ENDPOINT = "http://complexsearch.kugou.com/v2/search/song"
    private const val LEGACY_PLAY_INFO = "https://m.kugou.com/app/i/getSongInfo.php"
    private const val PLAY_GET_DATA = "https://wwwapi.kugou.com/yy/index.php"
    private const val V5_URL = "https://gateway.kugou.com/v5/url"
    private const val LYRIC_SEARCH = "https://krcs.kugou.com/search"
    private const val LYRIC_DOWNLOAD = "https://lyrics.kugou.com/download"
    private const val LOGIN_USER_BASE = "https://login-user.kugou.com"
    private const val GATEWAY = "https://gateway.kugou.com"

    // ---- 概念版常量 ----

    /** 概念版 appid（`kugou.js:28` `KG_LITE_APPID`）。 */
    private const val APPID = "3116"

    /** 概念版登录用的 clientver（`kugou.js:29` `KG_LITE_CLIENTVER` = 11440）。 */
    private const val LITE_CLIENTVER = "11440"

    /** `/v5/url` 写死的 clientver（`kugou.js:159` `KG_TRACKER_CLIENTVER` = 11430）。 */
    private const val TRACKER_CLIENTVER = "11430"

    /** 搜索的 clientver（老接口，保持 11070）。 */
    private const val SEARCH_CLIENTVER = "11070"

    private const val SONG_PAGE_ID = "967177915"
    private const val SONG_PPID = "356753938,823673182,967485191"
    private const val SONG_PID = "411"

    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val ANDROID_UA = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"

    /** 取二维码用的 appid（`kugou.js:165`）。 */
    private const val QR_KEY_APPID = "1001"

    /** 网页版来源 appid（`kugou.js:164`）。 */
    private const val SRC_APPID = "2919"

    // =====================================================================
    // 概念版登录：网页 token → 安卓 appToken
    // =====================================================================

    /** 概念版登录结果。[token] 是换到的 appToken，null = 失败（看 [error]）。 */
    data class LoginResult(
        val token: String?,
        val vipToken: String?,
        val vipType: Int,
        val error: String? = null,
    )

    /**
     * `refreshKGLoginByToken`（`kugou.js:585-710`）。
     *
     * 请求体是三层加密：
     *  - `p3` = AES(网页 token + clienttime，登录固定密钥)；
     *  - `t1` = AES(网页 t1 + 毫秒时间戳，T1 密钥)，`t2` = AES(guid|固定串|mac|dev|毫秒，T2 密钥)；
     *  - `pk` = RSA(毫秒 + 临时 AES 钥匙原文，概念版 1024 位公钥)，`params` = AES({}) 用临时钥匙派生密钥。
     *
     * 回包里的 `secu_params` 仍是用那把临时钥匙加密的，解开才是 vip_token/vip_type —— 不解密
     * 就会把会员账号当成普通账号。
     */
    suspend fun loginByToken(login: KugouLogin, device: KugouDevice): LoginResult {
        if (login.userId.isBlank() || login.webToken.isBlank()) {
            return LoginResult(null, null, 0, "缺少登录凭证")
        }
        if (!device.hasConceptIdentity()) {
            return LoginResult(null, null, 0, "设备身份不完整，无法走概念版登录")
        }

        val nowMs = System.currentTimeMillis()
        val clienttime = nowMs / 1000
        val envelope = KugouConceptCrypto.encryptParams()
        val p3 = KugouConceptCrypto.encryptP3(clienttime, login.webToken)
        val t1 = KugouConceptCrypto.encryptT1(login.webT1.orEmpty(), nowMs)
        val t2 = KugouConceptCrypto.encryptT2(
            device.guid,
            KugouConceptCrypto.T2_DEVICE_SECRET,
            device.mac,
            device.dev,
            nowMs,
        )
        val pk = KugouConceptCrypto.encryptPk(nowMs, envelope.key)

        // 字段顺序/值与服务端按 JSON.stringify 收到的原串逐字对应，签名也用同一个串。
        val bodyJson = buildString {
            append('{')
            append("\"dfid\":").append(JSONObject.quote(device.dfid)).append(',')
            append("\"p3\":").append(JSONObject.quote(p3)).append(',')
            append("\"plat\":1,")
            append("\"t1\":").append(JSONObject.quote(t1)).append(',')
            append("\"t2\":").append(JSONObject.quote(t2)).append(',')
            append("\"t3\":\"MCwwLDAsMCwwLDAsMCwwLDA=\",")
            append("\"pk\":").append(JSONObject.quote(pk)).append(',')
            append("\"params\":").append(JSONObject.quote(envelope.str)).append(',')
            append("\"userid\":").append(JSONObject.quote(login.userId)).append(',')
            append("\"clienttime_ms\":").append(nowMs).append(',')
            append("\"dev\":").append(JSONObject.quote(device.dev))
            append('}')
        }

        val params = linkedMapOf(
            "dfid" to device.dfid,
            "mid" to device.mid,
            "uuid" to "-",
            "appid" to APPID,
            "clientver" to LITE_CLIENTVER,
            "clienttime" to clienttime.toString(),
            "token" to login.webToken,
            "userid" to login.userId,
        )
        // 签名里带上 body 原串（signatureKGAndroidParams(params, bodyJson)）。
        params["signature"] = androidSignature(params, bodyJson)

        val query = params.entries.joinToString("&") { (key, value) ->
            "${key.urlEncoded()}=${value.urlEncoded()}"
        }
        // 上游走 gateway + x-router：login.user.kugou.com 的三层域名证书在部分网络会校验失败。
        val body = HttpJson.postJson(
            "$GATEWAY/v5/login_by_token?$query",
            body = bodyJson,
            headers = conceptHeaders(login, device, clienttime) + mapOf(
                "Content-Type" to "application/json",
                "x-router" to "login.user.kugou.com",
            ),
        )

        if (body.optInt("status", 0) != 1) {
            return LoginResult(
                null,
                null,
                0,
                body.optString("error", "").ifBlank { body.optString("errmsg", "概念版登录未成功") },
            )
        }
        var data = body.optJSONObject("data") ?: JSONObject()
        // 会员字段可能在 secu_params 里加密下发。
        val encrypted = data.optString("secu_params", "")
        if (encrypted.isNotBlank()) {
            val decrypted = KugouConceptCrypto.decryptParams(encrypted, envelope.key)
            if (!decrypted.isNullOrBlank()) {
                val parsed = runCatching { JSONObject(decrypted) }.getOrNull()
                if (parsed != null) {
                    val merged = JSONObject(data.toString())
                    parsed.keys().forEach { key -> merged.put(key, parsed.opt(key)) }
                    data = merged
                } else {
                    data.put("token", decrypted)
                }
            }
        }
        val appToken = firstNonBlank(data.optString("token"), data.optString("t")).orEmpty()
        val vipToken = firstNonBlank(data.optString("vip_token"), data.optString("vipToken"))
        val vipType = data.optInt("vip_type", 0).takeIf { it > 0 }
            ?: data.optInt("vipType", 0).takeIf { it > 0 }
            ?: 0
        return LoginResult(appToken.takeIf { it.isNotBlank() }, vipToken, vipType)
    }

    // =====================================================================
    // 搜索
    // =====================================================================

    /** 匿名搜索（游客可用）。 */
    suspend fun search(keyword: String, page: Int, pageSize: Int, device: KugouDevice): JSONObject {
        val clientTimeMs = System.currentTimeMillis()
        val clientTimeSec = clientTimeMs / 1000
        val params = linkedMapOf(
            "sorttype" to "0",
            "keyword" to keyword,
            "pagesize" to pageSize.toString(),
            "page" to page.toString(),
            "userid" to "0",
            "appid" to APPID,
            "token" to "",
            "clienttime" to clientTimeSec.toString(),
            "iscorrection" to "1",
            "uuid" to "-",
            "mid" to device.mid,
            "dfid" to "-",
            "clientver" to SEARCH_CLIENTVER,
            "platform" to "AndroidFilter",
        )
        val signature = md5Hex(ANDROID_SIGN_SALT + sortedKv(params) + ANDROID_SIGN_SALT)
        val query = params.entries.joinToString("&") { (key, value) ->
            "${key.urlEncoded()}=${value.urlEncoded()}"
        } + "&signature=${signature.urlEncoded()}"
        return HttpJson.getJson(
            "$SEARCH_ENDPOINT?$query",
            headers = mapOf(
                "User-Agent" to "Android14-1070-11070-201-0-SearchSong-wifi",
                "KG-Rec" to "1",
                "KG-RC" to "1",
                "KG-CLIENTTIMEMS" to clientTimeMs.toString(),
                "mid" to device.mid,
                "x-router" to "complexsearch.kugou.com",
            ),
        )
    }

    // =====================================================================
    // 取流
    // =====================================================================

    data class PlayInfo(val url: String?, val reason: String?, val payType: Int)

    /** `/v5/url` 的结果：失败时把平台原话带出来。 */
    data class UrlResult(val url: String?, val status: Int, val error: String?)

    /**
     * 官方概念版取流（`fetchKGAndroidFastSongUrl`）。
     *
     * 必须用 appToken（[KugouLogin.appToken]），不是扫码的网页 token。
     * `key = md5(hash + 盐 + appid + mid + userid)`，mid 是概念版十进制设备号。
     */
    suspend fun v5Url(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        login: KugouLogin,
        device: KugouDevice,
        quality: Int = 128,
    ): UrlResult {
        if (!HASH_PATTERN.matches(hash)) return UrlResult(null, 0, "hash 不合法")
        val token = login.appToken ?: return UrlResult(null, 0, "没有概念版 appToken")
        val clientTime = System.currentTimeMillis() / 1000
        val userId = login.userId
        val params = linkedMapOf(
            "album_id" to (albumId?.toLongOrNull()?.toString() ?: "0"),
            "area_code" to "1",
            "hash" to hash.lowercase(),
            "ssa_flag" to "is_fromtrack",
            "version" to TRACKER_CLIENTVER,
            "page_id" to SONG_PAGE_ID,
            "quality" to quality.toString(),
            "album_audio_id" to (albumAudioId?.toLongOrNull()?.toString() ?: "0"),
            "behavior" to "play",
            "pid" to SONG_PID,
            "cmd" to "26",
            "pidversion" to "3001",
            "IsFreePart" to "0",
            "ppage_id" to SONG_PPID,
            "cdnBackup" to "1",
            "module" to "",
            "clientver" to TRACKER_CLIENTVER,
            "dfid" to device.dfid,
            "mid" to device.mid,
            "uuid" to "-",
            "appid" to APPID,
            "clienttime" to clientTime.toString(),
            "token" to token,
            "userid" to userId,
        )
        params["key"] = trackerKey(hash.lowercase(), device.mid, userId)
        params["signature"] = androidSignature(params)

        val query = params.entries.joinToString("&") { (key, value) ->
            "${key.urlEncoded()}=${value.urlEncoded()}"
        }
        val body = HttpJson.getJson(
            "$V5_URL?$query",
            headers = conceptHeaders(login, device, clientTime) + mapOf("x-router" to "trackercdn.kugou.com"),
        )
        return UrlResult(
            url = playUrlOf(body),
            status = body.optInt("status", 0),
            error = body.optString("error", "").trim().takeIf { it.isNotBlank() }
                ?: body.optInt("errcode", 0).takeIf { it != 0 }?.let { "errcode=$it" },
        )
    }

    /** 网页取流兜底（`fetchKGPlayGetData`）：与 v5 互补，有的账号只在这条出地址。 */
    suspend fun playGetData(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        login: KugouLogin,
        device: KugouDevice,
    ): String? {
        if (!HASH_PATTERN.matches(hash)) return null
        val token = login.appToken ?: login.webToken
        val query = buildString {
            append("r=play/getdata&hash=").append(hash.lowercase().urlEncoded())
            append("&album_id=").append(albumId?.toLongOrNull()?.toString() ?: "0")
            if (!albumAudioId.isNullOrBlank()) append("&album_audio_id=").append(albumAudioId.urlEncoded())
            append("&mid=").append(device.mid.urlEncoded())
            append("&dfid=").append(device.dfid.urlEncoded())
            append("&platid=4&from=mkugou")
            append("&appid=").append(APPID)
            append("&clientver=").append(LITE_CLIENTVER)
            append("&userid=").append(login.userId.urlEncoded())
            append("&token=").append(token.urlEncoded())
            append("&vipType=").append(login.vipType.toString())
            login.vipToken?.takeIf { it.isNotBlank() }?.let { append("&vip_token=").append(it.urlEncoded()) }
        }
        val body = runCatching {
            HttpJson.getJson(
                "$PLAY_GET_DATA?$query",
                headers = mapOf(
                    "User-Agent" to WEB_UA,
                    "Referer" to "https://www.kugou.com/",
                    "Cookie" to leanCookieOf(login, device),
                    "Authorization" to "KugooToken $token",
                ),
            )
        }.getOrNull() ?: return null
        return playUrlOf(body.optJSONObject("data") ?: JSONObject())
    }

    /** 游客取流（免费曲兜底）。 */
    suspend fun playInfo(
        hash: String,
        albumAudioId: String?,
        login: KugouLogin?,
        device: KugouDevice,
    ): PlayInfo {
        if (!HASH_PATTERN.matches(hash)) return PlayInfo(null, "hash 不合法", 0)
        val query = buildString {
            append("cmd=playInfo&hash=").append(hash.urlEncoded())
            if (!albumAudioId.isNullOrBlank()) append("&album_audio_id=").append(albumAudioId.urlEncoded())
        }
        val body = HttpJson.getJson(
            "$LEGACY_PLAY_INFO?$query",
            headers = mapOf(
                "User-Agent" to ANDROID_UA,
                "Referer" to "https://m.kugou.com/",
                "Cookie" to (login?.let { leanCookieOf(it, device) } ?: "dfid=${device.dfid}"),
            ),
        )
        return PlayInfo(
            url = firstHttpUrl(body.optString("url", ""))
                ?: firstHttpUrl(body.optString("play_url", ""))
                ?: firstHttpUrl(body.optString("backup_url", "")),
            reason = body.optString("error", "").trim().ifEmpty { null },
            payType = body.optInt("pay_type", 0),
        )
    }

    // =====================================================================
    // 歌词
    // =====================================================================

    suspend fun lyric(hash: String): String? {
        if (!HASH_PATTERN.matches(hash)) return null
        val search = HttpJson.getJson(
            "$LYRIC_SEARCH?ver=1&man=yes&client=mobi&hash=$hash&lrctxt=1",
            headers = LYRIC_HEADERS,
        )
        val candidates = search.optJSONArray("candidates") ?: return null
        for (index in 0 until minOf(candidates.length(), 4)) {
            val candidate = candidates.optJSONObject(index) ?: continue
            val id = candidate.optString("id", "")
            val accessKey = candidate.optString("accesskey", "")
            if (id.isEmpty() || accessKey.isEmpty()) continue
            val body = runCatching {
                HttpJson.getJson(
                    "$LYRIC_DOWNLOAD?ver=1&client=pc&id=${id.urlEncoded()}" +
                        "&accesskey=${accessKey.urlEncoded()}&fmt=lrc&charset=utf8",
                    headers = LYRIC_HEADERS,
                )
            }.getOrNull() ?: continue
            val content = body.optString("content", "")
            if (content.isEmpty()) continue
            val text = runCatching {
                String(Base64.getDecoder().decode(content.replace(Regex("\\s"), "")), Charsets.UTF_8)
            }.getOrNull() ?: continue
            if (TIMESTAMP.containsMatchIn(text)) return text
        }
        return null
    }

    private val LYRIC_HEADERS = mapOf(
        "User-Agent" to "Mozilla/5.0",
        "Referer" to "https://www.kugou.com/",
    )

    // =====================================================================
    // 扫码登录
    // =====================================================================

    private suspend fun loginUserSignedGet(
        path: String,
        extra: Map<String, String>,
        device: KugouDevice,
    ): JSONObject {
        val clientTimeMs = System.currentTimeMillis()
        val params = linkedMapOf(
            "dfid" to device.dfid,
            "mid" to device.mid,
            "uuid" to device.mid,
            "clientver" to LITE_CLIENTVER,
            "clienttime" to (clientTimeMs / 1000).toString(),
        )
        params.putAll(extra)
        params["signature"] = md5Hex(WEB_SIGN_SALT + sortedKv(params) + WEB_SIGN_SALT)
        val query = params.entries.joinToString("&") { (key, value) ->
            "${key.urlEncoded()}=${value.urlEncoded()}"
        }
        return HttpJson.getJson(
            "$LOGIN_USER_BASE$path?$query",
            headers = mapOf(
                "Referer" to "https://www.kugou.com/",
                "User-Agent" to WEB_UA,
                "Accept" to "application/json, text/plain, */*",
            ),
        )
    }

    /** 取二维码（平台直接给 PNG data URL，无需二维码库）。 */
    suspend fun qrKey(device: KugouDevice): Pair<String, String?> {
        val body = loginUserSignedGet(
            "/v2/qrcode",
            mapOf(
                "appid" to QR_KEY_APPID,
                "type" to "1",
                "plat" to "4",
                "qrcode_txt" to
                    "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=$APPID&",
                "srcappid" to SRC_APPID,
            ),
            device,
        )
        val data = body.optJSONObject("data")
        val key = sequenceOf(
            data?.optString("qrcode"), data?.optString("qrcode_key"), data?.optString("key"),
            body.optString("qrcode"), body.optString("key"),
        ).mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.firstOrNull() ?: return "" to null
        val image = data?.optString("qrcode_img")?.trim()?.takeIf { it.startsWith("data:image") }
        return key to image
    }

    /** 轮询一次：status 0 过期 / 1 等待 / 2 待确认 / 4 成功。 */
    suspend fun qrCheck(key: String, device: KugouDevice): JSONObject {
        if (key.isEmpty()) {
            throw OnlineProviderError(OnlineErrorCode.INVALID_RESPONSE, "缺少二维码 key", providerId = "kugou")
        }
        return loginUserSignedGet(
            "/v2/get_userinfo_qrcode",
            mapOf("plat" to "4", "appid" to APPID, "srcappid" to SRC_APPID, "qrcode" to key),
            device,
        )
    }

    // =====================================================================
    // 内部
    // =====================================================================

    /**
     * 概念版请求头（`kgFetchAndroidSigned` / `kgPostAndroidSigned` 的 headers）。
     *
     * Cookie 用 leanCookie：精简掉浏览器那一大坨，但保留 `KUGOU_API_*` 设备字段，
     * 这正是概念版与普通版的关键差别。
     */
    private fun conceptHeaders(
        login: KugouLogin,
        device: KugouDevice,
        clientTime: Long,
    ): Map<String, String> = mapOf(
        "User-Agent" to ANDROID_UA,
        "Referer" to "https://www.kugou.com/",
        "Cookie" to leanCookieOf(login, device),
        "Authorization" to "KugooToken ${login.appToken ?: login.webToken}",
        "dfid" to device.dfid,
        "clienttime" to clientTime.toString(),
        "mid" to device.mid,
        "kg-rc" to "1",
        "kg-thash" to "5d816a0",
        "kg-rec" to "1",
        "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
    )

    /** `buildKGLeanCookie`：token 放最后（客户端按尾部扫描取当前 token）。 */
    private fun leanCookieOf(login: KugouLogin, device: KugouDevice): String {
        val token = login.appToken ?: login.webToken
        return buildString {
            append("userid=").append(login.userId)
            append("; KugooID=").append(login.userId)
            append("; token=").append(token)
            append("; t=").append(token)
            if (device.dfid.isNotEmpty() && device.dfid != "-") append("; dfid=").append(device.dfid)
            login.vipToken?.takeIf { it.isNotBlank() }?.let { append("; vip_token=").append(it) }
            login.webT1?.takeIf { it.isNotBlank() }?.let { append("; t1=").append(it) }
            if (device.hasConceptIdentity()) {
                append("; KUGOU_API_PLATFORM=").append(device.platform)
                append("; KUGOU_API_GUID=").append(device.guid)
                append("; KUGOU_API_MID=").append(device.mid)
                append("; KUGOU_API_DEV=").append(device.dev)
                append("; KUGOU_API_MAC=").append(device.mac)
                append("; KUGOU_API_WEBGL=").append(device.webgl)
            }
        }
    }

    /** tracker key：`buildKGTrackerKey`，appid 固定概念版 3116。 */
    private fun trackerKey(hash: String, mid: String, userId: String): String {
        val digits = userId.filter(Char::isDigit).ifEmpty { "0" }
        return md5Hex(hash + TRACKER_SECRET + APPID + mid + digits)
    }

    /** Android 签名：`md5(盐 + 排序 k=v + data + 盐)`，[data] 是 POST body 原串。 */
    private fun androidSignature(params: Map<String, String>, data: String = ""): String =
        md5Hex(ANDROID_SIGN_SALT + sortedKv(params) + data + ANDROID_SIGN_SALT)

    private fun sortedKv(params: Map<String, String>): String =
        params.keys.sorted().joinToString("") { key -> "$key=${params[key]}" }

    /** 从任意层级的响应里挑一个能播的地址（`parseKGPlayUrl`）。 */
    private fun playUrlOf(body: JSONObject): String? {
        val candidates = listOf(
            body.optString("url", ""),
            body.optString("backupUrl", ""),
            body.optString("backup_url", ""),
            body.optJSONObject("data")?.optString("url", ""),
            body.optJSONObject("data")?.optString("play_url", ""),
            body.optJSONObject("data")?.optString("play_backup_url", ""),
            body.optJSONObject("data")?.optString("playUrl", ""),
        )
        return candidates.firstNotNullOfOrNull { firstHttpUrl(it) }
    }

    private fun firstNonBlank(vararg values: String): String? =
        values.firstOrNull { it.isNotBlank() }?.trim()

    private fun firstHttpUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.length < 8) return null
        return trimmed.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    private val HASH_PATTERN = Regex("[a-fA-F0-9]{32}")

    val TIMESTAMP = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")
}
