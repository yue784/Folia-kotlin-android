package dev.folia.data.online

import dev.folia.domain.model.OnlineAuthSession
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineProviderError
import org.json.JSONObject
import java.util.Base64

/**
 * 酷狗请求层（原始接口全部收在这里，别的文件不碰平台 URL）。
 *
 * 每条请求都能在 sonnet 里找到对应实现：
 *  - 匿名搜索：`kugou/kugouTransport.ts:252-307` `requestKugouAnonymousSearch`
 *  - 扫码登录：`kugou.js:4572-4730`（`kgFetchWebSignedGet` + `handleKGLoginQrKey/QrCheck`）
 *  - 登录取流：`kugou.js:1759-1840` `fetchKGAndroidFastSongUrl` → `gateway.kugou.com/v5/url`
 *  - 网页取流：`kugou.js:3006-3060` `fetchKGPlayGetData` → `wwwapi.kugou.com/yy/index.php`
 *  - 游客取流：`kugou.js` `fetchKGPlayInfo` → `m.kugou.com/app/i/getSongInfo.php`
 *  - 歌词：`android/.../online/KugouNativeLyrics.kt:15-38`（krcs → lyrics 下载 LRC）
 *
 * **为什么必须登录才有付费曲**：`/v5/url` 用匿名身份请求会直接回
 * `{"errcode":20028,"error":"本次请求需要验证"}`（本机实测）。地址是按 `userid + token`
 * 的会员权益发的，游客只能拿到免费曲；所以取流顺序是「登录走 v5/getdata，没登录或都失败
 * 才退回游客 playInfo」，而不是「游客先试一遍」。
 *
 * 所有函数都是 suspend：内部的 [HttpJson] 会切到 IO 线程，调用方在主线程也能安全调。
 */
internal object KugouTransport {

    /** 搜索签名盐（`kugouTransport.ts:296`，与官方 Android 客户端的匿名签名一致）。 */
    private const val SEARCH_SIGN_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"

    /** 网页版签名盐（`kugou.js:877` `KG_WEB_SIGN_SALT`）。 */
    private const val WEB_SIGN_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"

    /** 取流 tracker key 的盐（`kugou.js:170` `KG_TRACKER_SECRET`）。 */
    private const val TRACKER_SECRET = "185672dd44712f60bb1736df5a377e82"

    private const val SEARCH_ENDPOINT = "http://complexsearch.kugou.com/v2/search/song"
    private const val LEGACY_PLAY_INFO = "https://m.kugou.com/app/i/getSongInfo.php"
    private const val PLAY_GET_DATA = "https://wwwapi.kugou.com/yy/index.php"
    private const val V5_URL = "https://gateway.kugou.com/v5/url"
    private const val LYRIC_SEARCH = "https://krcs.kugou.com/search"
    private const val LYRIC_DOWNLOAD = "https://lyrics.kugou.com/download"
    private const val LOGIN_USER_BASE = "https://login-user.kugou.com"

    // ---- 平台常量（逐条对应 kugou.js 顶部的 KG_*） ----

    /** 官方 Android 客户端 appid（`kugou.js:28-30` `KG_ANDROID_APPID`）。 */
    private const val ANDROID_APPID = "3116"

    /** 取二维码用的 appid（`kugou.js:165` `KG_QR_KEY_APPID`）。 */
    private const val QR_KEY_APPID = "1001"

    /** 网页版来源 appid（`kugou.js:164` `KG_SRCAPPID`）。 */
    private const val SRC_APPID = "2919"

    /** 网页登录接口的 clientver（`kugou.js:29` 的 `KG_LITE_CLIENTVER`）。 */
    private const val LOGIN_CLIENTVER = "11440"

    /** `/v5/url` 的 clientver（`kugou.js:159` `KG_TRACKER_CLIENTVER`，官方写死值）。 */
    private const val TRACKER_CLIENTVER = "11430"

    /** `/v5/url` 的分页参数，三条都来自官方客户端抓包（`kugou.js:160-162`）。 */
    private const val SONG_PAGE_ID = "967177915"
    private const val SONG_PPID = "356753938,823673182,967485191"
    private const val SONG_PID = "411"

    /** 网页版 UA（`kugou.js:25` `KG_UA_PC`）。 */
    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /** Android 客户端 UA（`kugou.js:27` `KG_ANDROID_UA`）：`/v5/url` 按它发设备权益。 */
    private const val ANDROID_UA = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"

    // ---------------------------------------------------------------------
    // 搜索
    // ---------------------------------------------------------------------

    /**
     * 匿名搜索（游客可用）。
     *
     * 参数顺序无关：签名按 key 排序后再拼，服务端也这么算。
     * `clienttime` 用秒、`mid` 用同一毫秒时间戳的 md5 —— 两者必须来自同一次取时，
     * 否则服务端会判签名过期。
     */
    suspend fun search(keyword: String, page: Int, pageSize: Int, device: KugouDevice): JSONObject {
        val clientTimeMs = System.currentTimeMillis()
        val clientTimeSec = clientTimeMs / 1000

        val params = linkedMapOf(
            "sorttype" to "0",
            "keyword" to keyword,
            "pagesize" to pageSize.toString(),
            "page" to page.toString(),
            "userid" to "0",
            "appid" to ANDROID_APPID,
            "token" to "",
            "clienttime" to clientTimeSec.toString(),
            "iscorrection" to "1",
            "uuid" to "-",
            "mid" to device.mid,
            "dfid" to "-",
            "clientver" to "11070",
            "platform" to "AndroidFilter",
        )
        val signatureSource = params.keys.sorted().joinToString("") { key -> "$key=${params[key]}" }
        val signature = md5Hex(SEARCH_SIGN_SALT + signatureSource + SEARCH_SIGN_SALT)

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

    /**
     * 游客取流的结果。
     *
     * 把「没给地址」和「为什么没给」一起带回来：酷狗的付费曲会回
     * `{"url":"", "error":"需要付费", "pay_type":3}`，把它压成一句「失败」会让用户
     * 反复点同一首，而实际上这首本来就播不了（契约 01 §6.2 的 `subscription-required`）。
     */
    data class PlayInfo(
        val url: String?,
        val reason: String?,
        val payType: Int,
    )

    /**
     * 游客取流（免费曲的兜底通道）。
     *
     * 带上会话时服务端会按账号给更好的地址；没会话就是纯粹的未登录请求。
     */
    suspend fun playInfo(
        hash: String,
        albumAudioId: String?,
        login: KugouLogin?,
        device: KugouDevice,
    ): PlayInfo {
        if (!HASH_PATTERN.matches(hash)) return PlayInfo(null, "hash 不合法", 0)
        val query = buildString {
            append("cmd=playInfo&hash=").append(hash.urlEncoded())
            if (!albumAudioId.isNullOrBlank()) {
                append("&album_audio_id=").append(albumAudioId.urlEncoded())
            }
        }
        val body = HttpJson.getJson(
            "$LEGACY_PLAY_INFO?$query",
            headers = mapOf(
                "User-Agent" to ANDROID_UA,
                "Referer" to "https://m.kugou.com/",
                "Cookie" to cookieOf(login, device),
            ),
        )
        val url = firstHttpUrl(body.optString("url", ""))
            ?: firstHttpUrl(body.optString("play_url", ""))
            ?: firstHttpUrl(body.optString("backup_url", ""))
        val reason = body.optString("error", "").trim().ifEmpty { null }
        return PlayInfo(url = url, reason = reason, payType = body.optInt("pay_type", 0))
    }

    // ---------------------------------------------------------------------
    // 登录态取流
    // ---------------------------------------------------------------------

    /** `/v5/url` 的结果：失败时把平台的原话带出来，界面能说清「为什么没播」。 */
    data class UrlResult(
        val url: String?,
        val status: Int,
        val error: String?,
    )

    /**
     * 官方 Android 客户端的取流接口（`fetchKGAndroidFastSongUrl`）。
     *
     * 请求要三样东西同时正确，缺一样服务端就回 20028：
     *  1. `key` = md5(hash + 盐 + appid + mid + userid)，用户身份参与签名；
     *  2. `signature` = 对全部参数排序拼接后的 Android 签名；
     *  3. `Cookie` 里带 `userid` 与 `token`（`buildKGLeanCookie`）。
     *
     * [quality] 用 128：hash 本身已经指向某个码率的文件，这里只是告诉服务端「按这个档位
     * 给地址」；给 320/flac 但 hash 是 128 的文件时，服务端会回落而不是报错。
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
            "appid" to ANDROID_APPID,
            "clienttime" to clientTime.toString(),
            "token" to login.token,
            "userid" to userId,
        )
        params["key"] = trackerKey(hash.lowercase(), device.mid, userId)
        params["signature"] = androidSignature(params)

        val query = params.entries.joinToString("&") { (key, value) ->
            "${key.urlEncoded()}=${value.urlEncoded()}"
        }
        val body = HttpJson.getJson(
            "$V5_URL?$query",
            headers = mapOf(
                "User-Agent" to ANDROID_UA,
                "Referer" to "https://www.kugou.com/",
                "Cookie" to cookieOf(login, device),
                "dfid" to device.dfid,
                "clienttime" to clientTime.toString(),
                "mid" to device.mid,
                "kg-rc" to "1",
                "kg-thash" to "5d816a0",
                "kg-rec" to "1",
                "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
                "x-router" to "trackercdn.kugou.com",
            ),
        )
        val url = playUrlOf(body)
        return UrlResult(
            url = url,
            status = body.optInt("status", 0),
            error = body.optString("error", "").trim().ifEmpty {
                body.optInt("errcode", 0).takeIf { it != 0 }?.let { "errcode=$it" }
            },
        )
    }

    /**
     * 网页播放页的取链接口（`fetchKGPlayGetData`）。
     *
     * 与 `/v5/url` 互补：v5 走客户端签名，这条走网页 cookie + `vipToken`。
     * 有的账号/曲目只在其中一条上出地址（尤其是刚续费的会员，v5 的权益缓存还没刷新），
     * 所以两条都试，谁先给地址用谁。
     */
    suspend fun playGetData(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        login: KugouLogin,
        device: KugouDevice,
    ): String? {
        if (!HASH_PATTERN.matches(hash)) return null
        val query = buildString {
            append("r=play/getdata")
            append("&hash=").append(hash.lowercase().urlEncoded())
            append("&album_id=").append(albumId?.toLongOrNull()?.toString() ?: "0")
            if (!albumAudioId.isNullOrBlank()) append("&album_audio_id=").append(albumAudioId.urlEncoded())
            append("&mid=").append(device.mid.urlEncoded())
            append("&dfid=").append(device.dfid.urlEncoded())
            append("&platid=4&from=mkugou")
            append("&appid=").append(ANDROID_APPID)
            append("&clientver=").append(TRACKER_CLIENTVER)
            append("&userid=").append(login.userId.urlEncoded())
            append("&token=").append(login.token.urlEncoded())
            append("&vipType=").append(login.vipType.toString())
            login.vipToken?.takeIf { it.isNotBlank() }?.let { append("&vip_token=").append(it.urlEncoded()) }
        }
        val body = runCatching {
            HttpJson.getJson(
                "$PLAY_GET_DATA?$query",
                headers = mapOf(
                    "User-Agent" to WEB_UA,
                    "Referer" to "https://www.kugou.com/",
                    "Cookie" to cookieOf(login, device),
                    "Authorization" to "KugooToken ${login.token}",
                ),
            )
        }.getOrNull() ?: return null
        return playUrlOf(body.optJSONObject("data") ?: JSONObject())
    }

    // ---------------------------------------------------------------------
    // 歌词
    // ---------------------------------------------------------------------

    /**
     * 歌词。返回带时间轴的 LRC 原文；拿不到返回 null。
     *
     * `krcs/search` 返回候选列表（同一 hash 常有多份，含翻译/罗马音），
     * 逐个下载到第一份**真的含时间戳**的为止 —— 服务端偶尔 HTTP 200 但内容是
     * `No Action Found!`，只看状态码会把空文本当成歌词。
     */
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

    // ---------------------------------------------------------------------
    // 扫码登录（kugou.js:4572-4730）
    // ---------------------------------------------------------------------

    /**
     * 取二维码 + 轮询用户信息：两条都是 `login-user.kugou.com` 的网页签名接口
     * （`kugou.js:4572-4594` 的 `kgFetchWebSignedGet`）。
     *
     * 签名算法与匿名搜索不是同一套：网页版是 `md5(盐 + 按 key 排序的 k=v 直拼 + 盐)`，
     * 拼的是**原始值**（不 urlencode），签名算完才把整串 query 编码。这两点错一个就 403。
     */
    private suspend fun loginUserSignedGet(
        path: String,
        extra: Map<String, String>,
        device: KugouDevice,
    ): JSONObject {
        val clientTimeMs = System.currentTimeMillis()
        val mid = device.mid
        val params = linkedMapOf(
            "dfid" to device.dfid,
            "mid" to mid,
            "uuid" to mid,
            "clientver" to LOGIN_CLIENTVER,
            "clienttime" to (clientTimeMs / 1000).toString(),
        )
        params.putAll(extra)
        val signatureSource = params.keys.sorted().joinToString("") { key -> "$key=${params[key]}" }
        params["signature"] = md5Hex(WEB_SIGN_SALT + signatureSource + WEB_SIGN_SALT)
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

    /**
     * 取一张二维码（`kugou.js:4620-4644` `handleKGLoginQrKey`）。
     *
     * 返回的 key 用于轮询；`qrcode_img` 是平台**直接给的 PNG data URL**，
     * 所以客户端不需要二维码编码库（这点与 sonnet 桌面端不同：那边用
     * `api.qrserver.com` 现画，Android 上不该依赖第三个服务）。
     */
    suspend fun qrKey(device: KugouDevice): Pair<String, String?> {
        val body = loginUserSignedGet(
            "/v2/qrcode",
            mapOf(
                "appid" to QR_KEY_APPID,
                "type" to "1",
                "plat" to "4",
                "qrcode_txt" to
                    "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=$ANDROID_APPID&",
                "srcappid" to SRC_APPID,
            ),
            device = device,
        )
        val data = body.optJSONObject("data")
        val key = sequenceOf(
            data?.optString("qrcode"),
            data?.optString("qrcode_key"),
            data?.optString("key"),
            body.optString("qrcode"),
            body.optString("key"),
        ).mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.firstOrNull()
            ?: return "" to null
        val image = data?.optString("qrcode_img")?.trim()?.takeIf { it.startsWith("data:image") }
        return key to image
    }

    /**
     * 轮询一次（`kugou.js:4661-4680`）。
     *
     * `status`：0 过期 / 1 等待扫码 / 2 待确认 / 4 成功。
     * 成功时 `data` 里带 `userid`、`token`、`nickname`、`pic`、`vip_token`。
     */
    suspend fun qrCheck(key: String, device: KugouDevice): JSONObject {
        if (key.isEmpty()) {
            throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_RESPONSE,
                message = "缺少二维码 key",
                providerId = "kugou",
            )
        }
        return loginUserSignedGet(
            "/v2/get_userinfo_qrcode",
            mapOf(
                "plat" to "4",
                "appid" to ANDROID_APPID,
                "srcappid" to SRC_APPID,
                "qrcode" to key,
            ),
            device = device,
        )
    }

    // ---------------------------------------------------------------------
    // 内部
    // ---------------------------------------------------------------------

    /**
     * tracker key（`buildKGTrackerKey`）：hash + 盐 + appid + mid + userid。
     *
     * userid 只保留数字，非数字一律按 "0"（官方实现里的 `replace(/\D/g, '')`）——
     * 登录态里 userid 带字母时，key 会和 token 对不上，服务端只回「需要验证」。
     */
    private fun trackerKey(hash: String, mid: String, userId: String): String {
        val digits = userId.filter(Char::isDigit).ifEmpty { "0" }
        return md5Hex(hash + TRACKER_SECRET + ANDROID_APPID + mid + digits)
    }

    /** Android 签名：`md5(盐 + 排序后的 k=v + 盐)`，值用原始形式（`signatureKGAndroidParams`）。 */
    private fun androidSignature(params: Map<String, String>): String {
        val source = params.keys.sorted().joinToString("") { key -> "$key=${params[key]}" }
        return md5Hex(SEARCH_SIGN_SALT + source + SEARCH_SIGN_SALT)
    }

    /**
     * 精简 cookie（`buildKGLeanCookie`）。
     *
     * 不把整条酷狗 cookie 串塞进来：它体积大且含浏览器侧字段，网关会因此判请求异常。
     */
    private fun cookieOf(login: KugouLogin?, device: KugouDevice): String {
        if (login == null) return "dfid=${device.dfid}"
        return buildString {
            append("userid=").append(login.userId)
            append("; KugooID=").append(login.userId)
            append("; token=").append(login.token)
            append("; t=").append(login.token)
            if (device.dfid.isNotEmpty() && device.dfid != "-") append("; dfid=").append(device.dfid)
            login.vipToken?.takeIf { it.isNotBlank() }?.let { append("; vip_token=").append(it) }
        }
    }

    /** 从任意层级的响应里挑一个能播的地址（`parseKGPlayUrl`）。 */
    private fun playUrlOf(body: JSONObject): String? {
        val candidates = listOf(
            body.optString("url", ""),
            body.optString("backupUrl", ""),
            body.optString("backup_url", ""),
            body.optJSONObject("data")?.optString("url", ""),
            body.optJSONObject("data")?.optString("play_url", ""),
            body.optJSONObject("data")?.optString("play_backup_url", ""),
            body.optJSONObject("data")?.optString("playUrl", "") ?: "",
        )
        return candidates.firstNotNullOfOrNull { firstHttpUrl(it) }
    }

    // ---- 扫码登录常量 ----

    /** 酷狗 hash 是 32 位 hex；不合规的直接判死，别把脏参数发给平台。 */
    private val HASH_PATTERN = Regex("[a-fA-F0-9]{32}")

    /** LRC 时间戳：`[mm:ss]` / `[mm:ss.xx]` / `[mm:ss:xx]`。 */
    val TIMESTAMP = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")

    private fun firstHttpUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.length < 8) return null
        return trimmed.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }
}
