package dev.folia.data.online

import dev.folia.data.lyrics.LyricCrypto
import dev.folia.data.lyrics.LyricTextRules
import dev.folia.domain.lyrics.LyricDiagnostics
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import java.util.Base64

/**
 * 酷狗请求层（原始接口全部收在这里，别的文件不碰平台 URL）。
 *
 * 游客可用能力，每条都能在 sonnet 里找到对应实现：
 *  - 匿名搜索：`kugou/kugouTransport.ts:252-307` `requestKugouAnonymousSearch`
 *  - 游客取流：`kugou.js` `fetchKGPlayInfo` → `m.kugou.com/app/i/getSongInfo.php`
 *  - 歌词：`android/.../online/KugouNativeLyrics.kt:15-38`（krcs → lyrics 下载 LRC）
 *
 * 所有函数都是 suspend：内部的 [HttpJson] 会切到 IO 线程，调用方在主线程也能安全调。
 */
internal object KugouTransport {

    /** 搜索签名盐（`kugouTransport.ts:296`，与官方 Android 客户端的匿名签名一致）。 */
    private const val SEARCH_SIGN_SALT = "LnT6xpN3khm36zse0QzvmgTZ3waWdRSA"

    private const val SEARCH_ENDPOINT = "http://complexsearch.kugou.com/v2/search/song"
    private const val LEGACY_PLAY_INFO = "https://m.kugou.com/app/i/getSongInfo.php"
    private const val V5_URL = "https://gateway.kugou.com/v5/url"
    private const val V5_URL_TRACKER = "https://gateway.kugou.com/tracker/v5/url"
    private const val PLAY_GETDATA = "https://wwwapi.kugou.com/yy/index.php"
    private const val LYRIC_SEARCH = "https://krcs.kugou.com/search"

    /** 老式 tracker 取流：`trackercdn.kugou.com/i/v2/`（`kugou.js:171` `KG_TRACKER_HOSTS`）。 */
    private const val TRACKER_PATH = "/i/v2/"
    private val TRACKER_HOSTS = listOf(
        "https://trackercdn.kugou.com",
        "https://trackercdnbj.kugou.com",
    )
    private const val LYRIC_DOWNLOAD = "https://lyrics.kugou.com/download"

    /** 官方 Android 客户端 appid（`kugou.js:28-30` `KG_ANDROID_APPID`）。 */
    private const val ANDROID_APPID = "3116"

    /** 网关取流的 clientver（`KG_TRACKER_CLIENTVER = 11430`）。与账号接口的 20489 不是一套。 */
    private const val TRACKER_CLIENTVER = "11430"

    /** cloudlist 网关用的版本号：与安卓客户端一致（`KG_ANDROID_CLIENTVER = 11440`）。 */
    private const val CLOUDLIST_CLIENTVER = "11440"

    /** 酷狗网关按 `x-router` 分流：路径只写服务内路径，服务名放这个头里。 */
    private const val ROUTER_CLOUDLIST = "cloudlist.service.kugou.com"
    private const val ROUTER_EVERYDAY = "everydayrec.service.kugou.com"
    private const val ROUTER_PERSISTENT_FM = "persnfm.service.kugou.com"

    /** 私人 FM 正文里的固定设备指纹（App 端写死；缺了服务端回空 `data`）。 */
    private const val FAKEM = "ca981cfc583a4c37f28d2d49000013c16a0a"

    /** `u_info` 的 AES 密钥与 IV（App `libj.so` 里的静态表）。 */
    private const val U_INFO_KEY = "269b560a2955ee7c8aeeeefaafe136da"
    private const val U_INFO_IV = "6a74a4b145d6a017"

    /** cloudlist 的两个入口：网关根路径与自带 `/cloudlist.service` 前缀那条。 */
    private val CLOUDLIST_BASES = listOf(
        "https://gateway.kugou.com",
        "https://gateway.kugou.com/cloudlist.service",
    )

    private const val KG_GATEWAY = "https://gateway.kugou.com"

    /** 曲目接口的两代路径：旧账号只在 `/v2` 上给数据。 */
    private val CLOUDLIST_TRACK_PATHS = listOf("/v4/get_list_all_file", "/v2/get_list_all_file")

    /** cloudlist 单页上限（平台硬上限 300）。 */
    private const val CLOUD_PAGE_SIZE = 300

    /** 公开收藏接口单页上限。 */
    private const val PUBLIC_PAGE_SIZE = 100

    /** 单次读取最多翻几页：够 1000 首以内的歌单，再多也只是白等。 */
    private const val MAX_PAGES = 6

    /** 一次读歌单最多补几张封面。 */
    private const val MAX_COVER_LOOKUPS = 8

    /** web `play/getdata` 的 clientver（`KG_ANDROID_CLIENTVER = 11440`）。 */
    private const val ANDROID_CLIENTVER = "11440"

    /** 取流时的固定分页参数（`kugou.js` 的 KG_SONG_* 常量，官方客户端原值）。 */
    private const val SONG_PAGE_ID = "967177915"
    private const val SONG_PPID = "356753938,823673182,967485191"
    private const val SONG_PID = "411"

    /** Android 客户端 UA（`kugou.js:27` `KG_ANDROID_UA`）。 */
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
    suspend fun search(
        keyword: String,
        page: Int,
        pageSize: Int,
        device: KugouDevice,
        /** 登录态；游客时传空串，`userid` 会回落成 `0`。两者都参与签名。 */
        token: String = "",
        userId: String = "",
    ): JSONObject {
        val clientTimeMs = System.currentTimeMillis()
        val clientTimeSec = clientTimeMs / 1000

        val params = linkedMapOf(
            "sorttype" to "0",
            "keyword" to keyword,
            "pagesize" to pageSize.toString(),
            "page" to page.toString(),
            "userid" to (userId.takeIf { it.isNotBlank() && it != "0" } ?: "0"),
            "appid" to ANDROID_APPID,
            "token" to token,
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
        val reason: String? = null,
        val payType: Int = 0,
        val quality: String = "standard",
        /** 命中的通道，排查「为什么这首没声」时看它。 */
        val channel: String = "playInfo",
        /** 被风控要求二次验证（`status=2`）：换档位/换签名都没用，只能换通道。 */
        val blocked: Boolean = false,
    )

    /**
     * 取播放地址：登录态优先走带权限的通道，最后才退回游客。
     *
     * 顺序按「本端登录方式」排，而不是照搬上游：
     * 1. **web `play/getdata`**：本端扫码拿到的是 web token，这个接口认的就是 web cookie，
     *    且不验签名——失败率最低，所以排第一。
     * 2. **`/v5/url`**：Android tracker 网关。会员曲与高音质的主力通道，需要 tracker `key`
     *    与独立盐的 `signature`；被拦时服务端只回 `status=2`（二次验证），此时不再重试。
     * 3. **游客 `playInfo`**：免费曲兜底。付费曲在这里只会回试听或不给地址。
     *
     * [login] 为空就是游客，直接走第 3 条。
     */
    suspend fun songUrl(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        device: KugouDevice,
        login: KugouAccount?,
    ): PlayInfo {
        if (!HASH_PATTERN.matches(hash)) return PlayInfo(null, "hash 不合法")
        val token = login?.token?.takeIf { it.isNotBlank() }
        val userId = login?.userId?.takeIf { it.isNotBlank() && it != "0" }

        if (token != null && userId != null) {
            // 登录通道的失败原因比游客通道的「需要付费」有用得多，先留着。
            var authFailure: PlayInfo? = null
            fun remember(failure: PlayInfo?) {
                if (failure != null && authFailure == null) authFailure = failure
            }

            val appToken = login.appToken?.takeIf { it.isNotBlank() }

            // ① 安卓网关 `/v5/url` + app token：会员曲的主力通道。
            //    换不到 app token 时这条路必回 status=2，跳过省一次往返。
            if (appToken != null) {
                v5WithProfile(
                    hash = hash,
                    albumId = albumId,
                    albumAudioId = albumAudioId,
                    device = device,
                    token = appToken,
                    userId = userId,
                    vipToken = login.vipToken,
                    profile = ANDROID_PROFILE,
                ).let { hit ->
                    if (hit?.url != null) return hit.copy(channel = "v5-${ANDROID_PROFILE.appId}")
                    remember(hit)
                }
            }

            // ② web `play/getdata`：只认 Cookie 里的 userid/token，会员票在 `vip_token`。
            val web = playGetData(
                hash = hash,
                albumId = albumId,
                albumAudioId = albumAudioId,
                device = device,
                token = token,
                userId = userId,
                vipType = login.vipType,
                vipToken = login.vipToken,
            )
            if (web?.url != null) return web
            remember(web)

            // ③ `trackercdn /i/v2/`：appid 1005，只靠 `vip_token` + `key`，
            //    连签名都不验——换证失败但拿到了会员票时，这条是最后的会员曲通道。
            trackerUrl(
                hash = hash,
                albumId = albumId,
                albumAudioId = albumAudioId,
                device = device,
                token = token,
                userId = userId,
                vipToken = login.vipToken,
                vipType = login.vipType,
            ).let { hit ->
                if (hit?.url != null) return hit
                remember(hit)
            }

            // ④ 用扫码凭证直接打 1005 那套 v5：免费曲通常能过，会员曲会回 status=2。
            if (appToken != null) {
                v5WithProfile(
                    hash = hash,
                    albumId = albumId,
                    albumAudioId = albumAudioId,
                    device = device,
                    token = token,
                    userId = userId,
                    vipToken = login.vipToken,
                    profile = CONCEPT_PROFILE,
                ).let { hit ->
                    if (hit?.url != null) return hit.copy(channel = "v5-${CONCEPT_PROFILE.appId}")
                    remember(hit)
                }
            }

            val guest = playInfo(hash, albumAudioId, device, login)
            if (guest.url != null) return guest
            return authFailure ?: guest
        }

        return playInfo(hash, albumAudioId, device, login)
    }

    /** 一次 `/v5/url`（含 320k → 128k 两档）；成功就带地址回来，失败返回最后一次的说明。 */
    private suspend fun v5WithProfile(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        device: KugouDevice,
        token: String,
        userId: String,
        vipToken: String?,
        profile: V5Profile,
    ): PlayInfo? {
        var last: PlayInfo? = null
        for ((quality, label) in QUALITY_ATTEMPTS) {
            val hit = v5Url(
                hash = hash,
                albumId = albumId,
                albumAudioId = albumAudioId,
                device = device,
                token = token,
                userId = userId,
                quality = quality,
                loginVipToken = vipToken,
                profile = profile,
            )
            if (hit?.url != null) return hit.copy(quality = label)
            last = hit ?: last
            // status=2 是「本次请求需要二次验证」：同一套 appid 换档位也一样被拦，不必再试。
            if (hit == null || hit.blocked) break
        }
        return last
    }

    /**
     * `/v5/url` 的两套身份体系。
     *
     * 酷狗按 **appid** 校验 token 的签发方：用别的 appid 打，签名再对也只会回 20028。
     * 换到安卓凭证（`login_by_token`，appid 3116）之后就用官方客户端那套（3116 / 11430，
     * tracker 盐）；只有换证失败时才退回扫码本身的 1005 / 20489（账号盐）。
     * 这两套的**顺序随凭证变化**，见 [profilesFor]。
     */
    private data class V5Profile(val appId: String, val clientVer: String, val salt: String)

    private val ANDROID_PROFILE = V5Profile(ANDROID_APPID, TRACKER_CLIENTVER, KugouSign.TRACKER_SALT)
    private val CONCEPT_PROFILE = V5Profile("1005", "20489", KugouSign.ACCOUNT_SALT)

    /**
     * `trackercdn /i/v2/`：酷狗最老的一条取流线路，**不验签名**，只验 `key` 与 Cookie。
     *
     * 它和网关那条是两套东西：`appid=1005`、`version=9108`，会员档位由 `vipType` 显式传，
     * 会员票放 `vip_token`。优点是只要手里有会员票就能过，不需要安卓 token；
     * 缺点是档位猜错只回空，所以要按 [vipType] 逐个试（`kugou.js:2275` 的候选表）。
     */
    private suspend fun trackerUrl(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        device: KugouDevice,
        token: String,
        userId: String,
        vipToken: String?,
        vipType: Int,
    ): PlayInfo? {
        val mid = device.mid
        val dfid = device.dfid.ifBlank { "-" }
        // 有会员票就多试两档：服务端按 `vipType` 决定给哪一档地址，猜错只回空不给错。
        val vipTypes = linkedSetOf(vipTypeCode(vipType), "6", "33").take(3)
        var lastStatus = 0
        for (host in TRACKER_HOSTS) {
            for (vip in vipTypes) {
                val params = linkedMapOf(
                    "cmd" to "26",
                    "key" to KugouSign.trackerKey(hash, CONCEPT_PROFILE.appId, mid, userId),
                    "hash" to hash.lowercase(),
                    "behavior" to "play",
                    "mid" to mid,
                    "dfid" to dfid,
                    "appid" to CONCEPT_PROFILE.appId,
                    "userid" to userId,
                    "version" to "9108",
                    "vipType" to vip,
                    "token" to token,
                    "album_id" to (albumId?.toLongOrNull() ?: 0L).toString(),
                    "album_audio_id" to (albumAudioId?.toLongOrNull() ?: 0L).toString(),
                    "area_code" to "1",
                    "pid" to "2",
                    "pidversion" to "3001",
                    "with_res_tag" to "1",
                )
                if (!vipToken.isNullOrBlank()) params["vip_token"] = vipToken
                val query = params.entries.joinToString("&") { (key, value) ->
                    "${key.urlEncoded()}=${value.urlEncoded()}"
                }
                val body = runCatching {
                    HttpJson.getJson(
                        "$host$TRACKER_PATH?$query",
                        headers = mapOf(
                            "User-Agent" to ANDROID_UA,
                            "Referer" to "https://www.kugou.com/",
                            "Cookie" to leanCookie(userId, token, dfid, vipToken),
                            "Authorization" to "KugooToken $token",
                        ),
                    )
                }.getOrNull() ?: continue
                val status = body.optInt("status", 0)
                val url = firstUrl(body.opt("url"))
                    ?: firstUrl(body.optJSONObject("data")?.opt("url"))
                    ?: firstUrl(body.opt("backup_url"))
                if (!url.isNullOrBlank()) return PlayInfo(url, channel = "tracker")
                if (status > 0) lastStatus = status
            }
        }
        // 只有「被要求验证」值得当成失败原因带回去；其余空响应让上层保留更具体的说明。
        return if (lastStatus == 2) {
            PlayInfo(null, "酷狗要求二次验证（tracker）", channel = "tracker", blocked = true)
        } else {
            null
        }
    }

    /**
     * 拼 `/v5/url` 的完整 query。
     *
     * 参数集合、`key`、`signature` 三样必须同时正确，服务端才会给地址；任一项不对只会回
     * `20028`（本次请求需要验证），看不出是哪一项。抽成纯函数是为了能脱离网络逐字节核对。
     */
    internal fun buildV5Query(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        mid: String,
        dfid: String,
        token: String,
        userId: String,
        clientTime: Long,
        quality: Int,
        appId: String = ANDROID_APPID,
        clientVer: String = TRACKER_CLIENTVER,
        salt: String = KugouSign.TRACKER_SALT,
    ): String {
        val params = linkedMapOf(
            "album_id" to (albumId?.toLongOrNull() ?: 0L).toString(),
            "area_code" to "1",
            "hash" to hash.lowercase(),
            "ssa_flag" to "is_fromtrack",
            "version" to clientVer,
            "page_id" to SONG_PAGE_ID,
            "quality" to quality.toString(),
            "album_audio_id" to (albumAudioId?.toLongOrNull() ?: 0L).toString(),
            "behavior" to "play",
            "pid" to SONG_PID,
            "cmd" to "26",
            "pidversion" to "3001",
            "IsFreePart" to "0",
            "ppage_id" to SONG_PPID,
            "cdnBackup" to "1",
            "module" to "",
            "clientver" to clientVer,
            "dfid" to dfid,
            "mid" to mid,
            "uuid" to "-",
            "appid" to appId,
            "clienttime" to clientTime.toString(),
            "token" to token,
            "userid" to userId,
            "key" to KugouSign.trackerKey(hash, appId, mid, userId),
        )
        val signature = KugouSign.androidSignature(params, "", salt)
        return params.entries.joinToString("&") { (key, value) ->
            "${key.urlEncoded()}=${value.urlEncoded()}"
        } + "&signature=" + signature.urlEncoded()
    }

    /**
     * `/v5/url`：Android tracker 网关取流。
     *
     * 失败也返回一个 [PlayInfo]（`url=null`），把 `status=2` 与普通「没给地址」分开——
     * 前者换档位重试没有意义，调用方据此直接换通道。
     */
    private suspend fun v5Url(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        device: KugouDevice,
        token: String,
        userId: String,
        quality: Int,
        loginVipToken: String?,
        profile: V5Profile,
    ): PlayInfo? {
        val clientTime = System.currentTimeMillis() / 1000
        val dfid = device.dfid.ifBlank { "-" }
        val vipToken = loginVipToken
        val query = buildV5Query(
            hash = hash,
            albumId = albumId,
            albumAudioId = albumAudioId,
            mid = device.mid,
            dfid = dfid,
            token = token,
            userId = userId,
            clientTime = clientTime,
            quality = quality,
            appId = profile.appId,
            clientVer = profile.clientVer,
            salt = profile.salt,
        )

        val headers = mapOf(
            "User-Agent" to ANDROID_UA,
            "Referer" to "https://www.kugou.com/",
            "x-router" to "trackercdn.kugou.com",
            "dfid" to dfid,
            "mid" to device.mid,
            "clienttime" to clientTime.toString(),
            "Cookie" to leanCookie(userId, token, dfid, vipToken),
            "Authorization" to "KugooToken $token",
            "kg-rc" to "1",
            "kg-thash" to "5d816a0",
            "kg-rec" to "1",
            "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F",
        )

        for (endpoint in listOf(V5_URL, V5_URL_TRACKER)) {
            val body = runCatching { HttpJson.getJson("$endpoint?$query", headers) }.getOrNull() ?: continue
            val status = body.optInt("status", -1)
            val url = firstUrl(body.opt("url"))
                ?: firstUrl(body.optJSONObject("data")?.opt("url"))
                ?: firstUrl(body.opt("backupUrl"))
                ?: firstUrl(body.opt("backup_url"))
            if (!url.isNullOrBlank()) return PlayInfo(url, quality = "standard")
            // `status=2` 与 `errcode=20028` 是同一件事的两种写法（token 没通过设备/会员校验），
            // 换档位重试没有意义，必须让调用方去重换凭证。
            val errcode = body.optInt("errcode", 0)
            if (status == 2 || errcode == 20028) {
                return PlayInfo(
                    url = null,
                    reason = "酷狗要求二次验证（${if (errcode == 20028) "20028" else "status=2"}）",
                    channel = "v5-${profile.appId}",
                    blocked = true,
                )
            }
            body.optString("error").takeIf { it.isNotBlank() }?.let {
                return PlayInfo(null, it, errcode, channel = "v5-${profile.appId}")
            }
        }
        return null
    }

    /**
     * web 端 `play/getdata`：不验签名，只认 cookie 里的 `userid` / `token`。
     *
     * 它是 `/v5/url` 的备胎，也是「登录了但还是没声」时最好查的一条——返回里
     * `err_code=30020` 就是没认到登录态，而不是没有会员。
     */
    private suspend fun playGetData(
        hash: String,
        albumId: String?,
        albumAudioId: String?,
        device: KugouDevice,
        token: String,
        userId: String,
        vipType: Int,
        vipToken: String?,
    ): PlayInfo? {
        val dfid = device.dfid.ifBlank { "-" }
        val params = linkedMapOf(
            "r" to "play/getdata",
            "hash" to hash.lowercase(),
            "album_id" to (albumId?.toLongOrNull() ?: 0L).toString(),
            "album_audio_id" to (albumAudioId?.toLongOrNull() ?: 0L).toString(),
            "mid" to device.mid,
            "dfid" to dfid,
            "platid" to "4",
            "from" to "mkugou",
            "appid" to ANDROID_APPID,
            "clientver" to ANDROID_CLIENTVER,
            "userid" to userId,
            "token" to token,
            "vipType" to vipTypeCode(vipType),
        )
        // 会员票据既要在 Cookie 里，也要在 query 上：这个接口两种读法都用，
        // 只给 Cookie 时部分会员曲仍按游客处理（回「需要付费」）。
        if (!vipToken.isNullOrBlank()) params["vip_token"] = vipToken
        val query = params.entries.joinToString("&") { (key, value) ->
            "${key.urlEncoded()}=${value.urlEncoded()}"
        }
        val body = runCatching {
            HttpJson.getJson(
                "$PLAY_GETDATA?$query",
                headers = mapOf(
                    "Referer" to "https://www.kugou.com/",
                    "User-Agent" to ANDROID_UA,
                    "Cookie" to leanCookie(userId, token, dfid, vipToken),
                ),
            )
        }.getOrNull() ?: return null

        val data = body.optJSONObject("data")
        val url = firstUrl(data?.opt("play_url"))
            ?: firstUrl(data?.opt("play_backup_url"))
            ?: firstUrl(data?.opt("playUrl"))
            ?: firstUrl(data?.opt("url"))
        if (!url.isNullOrBlank()) return PlayInfo(url, channel = "getdata")
        if (data == null) return null
        val reason = when (val err = body.optInt("err_code", 0)) {
            0 -> null
            30020 -> "酷狗没认到登录态（err_code=30020）"
            else -> "酷狗未返回播放地址（err_code=$err）"
        }
        return PlayInfo(null, reason, data.optInt("pay_type", 0), channel = "getdata")
    }

    /** 会员码：`6` 普通会员 / `33` 概念版（超级）。上游对任何登录用户至少报 6。 */
    private fun vipTypeCode(type: Int): String = when (type) {
        KugouVip.SUPER -> "33"
        KugouVip.VIP -> "6"
        else -> "6"
    }

    /** 精简 Cookie：网关对超长 cookie 会直接判「请求异常」。 */
    private fun leanCookie(
        userId: String,
        token: String,
        dfid: String,
        vipToken: String? = null,
    ): String = buildString {
        append("userid=").append(userId)
        append("; KugooID=").append(userId)
        append("; token=").append(token)
        append("; t=").append(token)
        if (dfid != "-") append("; dfid=").append(dfid)
        // 会员票据排在最后：酷狗的解析取「最后一个同名 cookie」。
        if (!vipToken.isNullOrBlank()) append("; vip_token=").append(vipToken)
    }

    /**
     * 取流档位：先 320k，不支持再退 128k。
     *
     * 不把 999（无损）放进来：非会员请求无损只会回空，白白多一次往返；
     * 无损要等音质设置接进播放链路后再按用户选择加。
     */
    private val QUALITY_ATTEMPTS = listOf(320 to "high", 128 to "standard")

    /** 取流响应里的地址可能是字符串，也可能是数组（`url: ["..."]`）。 */
    private fun firstUrl(value: Any?): String? = when (value) {
        is String -> firstHttpUrl(value)
        is org.json.JSONArray -> (0 until value.length())
            .asSequence()
            .mapNotNull { firstHttpUrl(value.optString(it)) }
            .firstOrNull()
        else -> null
    }

    /**
     * 网页播放接口（`m.kugou.com/app/i/getSongInfo.php`）。
     *
     * 带 [login] 时把 token 一起放进 Cookie 与 `Authorization`：这个接口是按 cookie 认人的，
     * 游客请求对会员曲只会回 `error=需要付费`/`pay_type=3`，带上登录态才会给地址。
     * 它是「v5 与 getdata 都被拒」之后最有希望的一条，也是最后的免费曲兜底。
     */
    suspend fun playInfo(
        hash: String,
        albumAudioId: String?,
        device: KugouDevice,
        login: KugouAccount? = null,
    ): PlayInfo {
        if (!HASH_PATTERN.matches(hash)) return PlayInfo(null, "hash 不合法", 0)
        val query = buildString {
            append("cmd=playInfo&hash=").append(hash.urlEncoded())
            if (!albumAudioId.isNullOrBlank()) {
                append("&album_audio_id=").append(albumAudioId.urlEncoded())
            }
        }
        val token = login?.token?.takeIf { it.isNotBlank() }
        val userId = login?.userId?.takeIf { it.isNotBlank() && it != "0" }
        val cookie = if (token != null && userId != null) {
            leanCookie(userId, token, device.dfid.ifBlank { "-" }, login.vipToken)
        } else {
            "dfid=${device.dfid}"
        }
        val body = HttpJson.getJson(
            "$LEGACY_PLAY_INFO?$query",
            headers = buildMap {
                put("User-Agent", ANDROID_UA)
                put("Referer", "https://m.kugou.com/")
                put("Cookie", cookie)
                if (token != null) put("Authorization", "KugooToken $token")
            },
        )
        val url = firstHttpUrl(body.optString("url", ""))
            ?: firstHttpUrl(body.optString("play_url", ""))
            ?: firstHttpUrl(body.optString("backup_url", ""))
        // 顺手记下封面：同一首在歌单里补图时直接命中缓存，不必再问一次。
        coverFromSongInfo(body)?.let { OnlineCoverFiller.remember(hash, it) }
        val reason = body.optString("error", "").trim().ifEmpty { null }
        return PlayInfo(url = url, reason = reason, payType = body.optInt("pay_type", 0))
    }

    /**
     * 按 hash 取封面（公开的 `getSongInfo.php`，游客即可用）。
     *
     * 云歌单 / 收藏歌单的列表条目在多数账号上**不带专辑与封面**（`Image` / `album_img`
     * 全空，`relate_goods` 也不回），这正是「歌名歌手对、封面全灰」的根因。
     * 同一首按 hash 问一次 `getSongInfo` 就能拿到 `album_img`
     * （实测：`http://imge.kugou.com/stdmusic/{size}/20250125/xxx.jpg`），
     * 用它给每首缺封面的歌兜底。
     *
     * 注意 `imgUrl` 是**歌手头像**，不能当封面；只认 `album_img` / `album_sizable_cover`
     * / `trans_param.union_cover` 这些专辑图字段。
     */
    /**
     * 一次详情请求，把「云歌单 / 收藏 / 榜单」里常被裁掉的三个字段一起捞回来：
     * 封面、歌手、专辑名。三条链路（封面兜底、未知歌手、专辑空白）本来就是同一个响应，
     * 分三次请求纯属浪费，也更容易撞平台频控。
     */
    suspend fun detailsOfHash(
        hash: String,
        albumAudioId: String?,
        device: KugouDevice,
        login: KugouAccount? = null,
    ): OnlineSongDetails? {
        if (!HASH_PATTERN.matches(hash)) return null
        return runCatching {
            val query = buildString {
                append("cmd=playInfo&hash=").append(hash.urlEncoded())
                if (!albumAudioId.isNullOrBlank()) {
                    append("&album_audio_id=").append(albumAudioId.urlEncoded())
                }
            }
            val token = login?.token?.takeIf { it.isNotBlank() }
            val userId = login?.userId?.takeIf { it.isNotBlank() && it != "0" }
            val cookie = if (token != null && userId != null) {
                leanCookie(userId, token, device.dfid.ifBlank { "-" }, login.vipToken)
            } else {
                "dfid=${device.dfid}"
            }
            val body = HttpJson.getJson(
                "$LEGACY_PLAY_INFO?$query",
                headers = buildMap {
                    put("User-Agent", ANDROID_UA)
                    put("Referer", "https://m.kugou.com/")
                    put("Cookie", cookie)
                    if (token != null) put("Authorization", "KugooToken $token")
                },
            )
            OnlineSongDetails(
                coverUrl = coverFromSongInfo(body),
                artist = artistFromSongInfo(body),
                albumName = firstString(body, "album_name", "albumname", "AlbumName", "album"),
            ).takeIf { !it.isEmpty() }
        }.getOrNull()
    }

    /** `playInfo` 的歌手字段：顶层是标量，部分返回里是 `authors` 数组。 */
    private fun artistFromSongInfo(body: JSONObject): String? {
        firstString(
            body, "author_name", "authorName", "singername", "singer_name", "singerName", "SingerName",
        )?.let { return it }
        val authors = body.optJSONArray("authors") ?: body.optJSONArray("Authors") ?: return null
        for (index in 0 until authors.length()) {
            val entry = authors.optJSONObject(index) ?: continue
            firstString(entry, "author_name", "authorName", "name")?.let { return it }
        }
        return null
    }

    /** 从 `getSongInfo` 响应取专辑封面；`imgUrl`（歌手头像）不在候选里。 */
    private fun coverFromSongInfo(body: JSONObject): String? {
        val trans = body.optJSONObject("trans_param") ?: body.optJSONObject("TransParam")
        val raw = firstString(
            body, "album_img", "album_sizable_cover", "albumimg", "sizable_cover", "Image", "img",
        ) ?: trans?.let { firstString(it, "union_cover", "unionCover", "album_img", "imgurl") }
        return raw?.let { normalizeCover(it, 400) }
    }

    // ---------------------------------------------------------------------
    // 歌词
    // ---------------------------------------------------------------------

    /** 下载到的酷狗歌词：原文 + 是否来自加密 KRC（contenttype == 0）。 */
    data class DownloadedLyric(
        val text: String,
        val encryptedKrc: Boolean,
    )

    private val KRC_TIMED_LINE = Regex("^\\s*\\[\\d+,\\d+]", RegexOption.MULTILINE)
    private val LRC_TIMED_LINE = Regex("^\\s*\\[\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?]", RegexOption.MULTILINE)

    /**
     * 歌词。返回 `fmt=krc` 下载到的原文（contenttype 0 时先按 KRC 解密）；拿不到返回 null。
     *
     * `krcs/search` 返回候选列表（同一 hash 常有多份），带上时长与 album_audio_id 缩小范围；
     * 逐个下载到第一份**真的含时间轴**（KRC/LRC 时间标签或纯音乐提示）的为止 ——
     * 服务端偶尔回 200 但内容是 `No Action Found!`，只看状态码会把空文本当歌词。
     * 内嵌 `[language:]` 翻译/罗马音由 [dev.folia.domain.lyrics.LyricParsers.parseKrc] 解析。
     */
    suspend fun lyric(hash: String, durationMs: Long = 0L, albumAudioId: String? = null): DownloadedLyric? {
        val key = hash.take(10)
        if (!HASH_PATTERN.matches(hash)) {
            LyricDiagnostics.report("酷狗歌词 hash 非法：${hash.take(16)}")
            return null
        }
        val baseQuery = buildString {
            append("ver=1&man=no&client=mobi&hash=").append(hash.urlEncoded())
            if (durationMs >= 1) append("&duration=").append(durationMs)
        }
        // `album_audio_id` 只是缩小候选的过滤项：字段来源不同（歌单 / 每日推荐 / FM）时这个值可能是
        // 别的 id（例如 `audio_id`），带上它 `krcs/search` 会直接回 404 无候选——而只按 hash 查本来就能命中。
        // 与上游一致只认真正的 album_audio_id / mixsongid 字段；同时带参查不到时再省略它按 hash 重试一次，
        // 兜住旧队列快照里已经存下的错误值。
        val aaid = albumAudioId?.takeIf { value -> value.isNotBlank() && value.all { it.isDigit() } }
        val queries = buildList {
            if (aaid != null) add("$baseQuery&album_audio_id=$aaid" to true)
            add(baseQuery to false)
        }
        var candidates: org.json.JSONArray? = null
        for ((query, withAlbumAudioId) in queries) {
            val search = runCatching { HttpJson.getJson("$LYRIC_SEARCH?$query", headers = LYRIC_HEADERS) }
                .onFailure { LyricDiagnostics.report("酷狗歌词搜索失败 $key：${it.message ?: it.javaClass.simpleName}") }
                .getOrNull()
            val found = search?.optJSONArray("candidates")
            if (found != null && found.length() > 0) {
                candidates = found
                break
            }
            if (search != null) {
                val status = search.optInt("status", -1)
                val errcode = search.optInt("errcode", search.optInt("error_code", -1))
                if (withAlbumAudioId) {
                    LyricDiagnostics.report("酷狗歌词带 album_audio_id=$aaid 无候选，改按 hash 重试 $key：status=$status errcode=$errcode")
                } else {
                    LyricDiagnostics.report("酷狗歌词无候选 $key：status=$status errcode=$errcode")
                }
            }
        }
        if (candidates == null || candidates.length() == 0) return null
        val limit = minOf(candidates.length(), 6)
        LyricDiagnostics.report("酷狗歌词命中候选 $key：$limit 个")
        // fmt=krc 是首选（逐字 + 内嵌翻译）；个别设备/账号拿不到时退回旧的 fmt=lrc，
        // 不因为一次接口语义差异就把整首歌判成「无歌词」。
        for (format in arrayOf("krc", "lrc")) {
            for (index in 0 until limit) {
                val candidate = candidates.optJSONObject(index) ?: continue
                val id = candidate.optString("id", "")
                val accessKey = candidate.optString("accesskey", "")
                if (id.isEmpty() || accessKey.isEmpty()) continue
                val body = runCatching {
                    HttpJson.getJson(
                        "$LYRIC_DOWNLOAD?ver=1&client=pc&id=${id.urlEncoded()}" +
                            "&accesskey=${accessKey.urlEncoded()}&fmt=$format&charset=utf8",
                        headers = LYRIC_HEADERS,
                    )
                }.getOrNull() ?: continue
                val status = body.optInt("status", -1)
                if (status != 200) {
                    LyricDiagnostics.report("酷狗歌词下载失败 $key/$format#$index：status=$status")
                    continue
                }
                val errcode = if (body.has("errcode")) body.optInt("errcode", -1) else body.optInt("error_code", 0)
                if (errcode != 0) {
                    LyricDiagnostics.report("酷狗歌词下载被拒 $key/$format#$index：errcode=$errcode")
                    continue
                }
                val content = body.optString("content", "")
                if (content.isEmpty()) continue
                val contentType = body.optInt("contenttype", 1)
                val bytes = runCatching {
                    Base64.getDecoder().decode(content.replace(Regex("\\s"), ""))
                }.getOrNull() ?: continue
                // contenttype 有时缺失：KRC 密文自带 `krc1` 魔数，嗅探到就按 KRC 解密。
                val krcEncrypted = contentType == 0 || (bytes.size > 4 &&
                    bytes[0].toInt() and 0xFF == 0x6B && bytes[1].toInt() and 0xFF == 0x72 &&
                    bytes[2].toInt() and 0xFF == 0x63 && bytes[3].toInt() and 0xFF == 0x31)
                val text = runCatching {
                    if (krcEncrypted) LyricCrypto.krcDecrypt(bytes) else String(bytes, Charsets.UTF_8)
                }.onFailure {
                    LyricDiagnostics.report("酷狗歌词解密失败 $key/$format#$index：${it.message ?: it.javaClass.simpleName}")
                }.getOrNull() ?: continue
                if (text.isBlank()) continue
                if (
                    KRC_TIMED_LINE.containsMatchIn(text) ||
                    LRC_TIMED_LINE.containsMatchIn(text) ||
                    LyricTextRules.isPureMusicLyricText(text)
                ) {
                    LyricDiagnostics.report("酷狗歌词就绪 $key/$format#$index：${text.length} 字，KRC=$krcEncrypted")
                    return DownloadedLyric(text, encryptedKrc = krcEncrypted)
                }
                LyricDiagnostics.report("酷狗歌词无时间轴 $key/$format#$index：${text.take(24)}")
            }
        }
        LyricDiagnostics.report("酷狗歌词最终无可用内容 $key")
        return null
    }

    private val LYRIC_HEADERS = mapOf(
        "User-Agent" to "Mozilla/5.0",
        "Referer" to "https://www.kugou.com/",
    )

    // ---------------------------------------------------------------------
    // 推荐（每日推荐 / 私人 FM）
    // ---------------------------------------------------------------------

    /**
     * 每日推荐：`POST /everyday_song_recommend`（`x-router: everydayrec.service.kugou.com`）。
     *
     * 正文为空，`platform` 放在 query 里；返回 `data.song_list`。登录后按账号画像排序，
     * 游客退回通用曲库。
     *
     * 注意路径里**不带**服务名：网关靠 `x-router` 把请求转给对应服务。把
     * `/everydayrec.service` 拼进路径、又不带 router 的那一版会被网关当成未知路由，
     * 回一个没有 `song_list` 的 200 —— 看着像「今天没有推荐」，实际是根本没到服务。
     */
    suspend fun everydayRecommend(device: KugouDevice, login: KugouAccount): List<OnlineSong> {
        val token = login.appToken?.takeIf { it.isNotBlank() } ?: login.token
        val json = gatewayPost(
            path = "/everyday_song_recommend",
            router = ROUTER_EVERYDAY,
            device = device,
            token = token,
            userId = login.userId,
            extraQuery = mapOf("platform" to "android"),
            body = null,
        ) ?: return emptyList()
        return songsOf(json)
    }

    /**
     * 私人 FM（「猜你喜欢」）：`POST /v2/personal_recommend`
     * （`x-router: persnfm.service.kugou.com`）。
     *
     * 安卓 App 的取歌是两步：第一次 `action=login` 让服务端建这一轮的推荐池（顺带回
     * `sync_point`），之后 `action=play` 继续要。这里没有跨请求的会话，所以每次都先
     * 用 `login` 要一批；`login` 没给出歌时再用 `play` 试一次（有些账号反过来）。
     *
     * 正文里除了常规设备参数，还要 `key`（`md5(appid + 盐 + clientver + 毫秒时间)`）与
     * 固定的 `fakem`：少任何一个，网关照回 200，但 `data` 是空的。
     */
    suspend fun personalFm(device: KugouDevice, login: KugouAccount): List<OnlineSong> {
        val token = login.appToken?.takeIf { it.isNotBlank() } ?: login.token
        val first = fmBatch(device, login, token, action = "login")
        if (first.first.isNotEmpty()) return first.first
        val second = fmBatch(device, login, token, action = "play")
        if (second.first.isNotEmpty()) return second.first

        // 两趟都没有歌：如果服务端明确给了原因（152 未登录、20028 要验证、风控…），
        // 把它冒到界面上——否则用户只会看到「这次没有推荐」，没法判断是账号还是接口的问题。
        val note = second.second ?: first.second
        if (note != null) {
            throw OnlineProviderError(
                code = if (note.contains("登录") || note.contains("152")) {
                    OnlineErrorCode.AUTH_REQUIRED
                } else {
                    OnlineErrorCode.NETWORK
                },
                message = "酷狗私人 FM：$note",
                providerId = "kugou",
            )
        }
        return emptyList()
    }

    private suspend fun fmBatch(
        device: KugouDevice,
        login: KugouAccount,
        token: String,
        action: String,
    ): Pair<List<OnlineSong>, String?> {
        val nowMs = System.currentTimeMillis()
        val body = JSONObject().apply {
            put("appid", ANDROID_APPID.toIntOrNull() ?: ANDROID_APPID)
            put("clienttime", nowMs)
            put("mid", device.mid)
            put("action", action)
            put("recommend_source_locked", 0)
            put("song_pool_id", 0)
            put("callerid", 0)
            // App 端非会员是 0；传 1 会被当成「音乐包会员」去要会员曲。
            put("m_type", 0)
            put("platform", "android")
            put("area_code", 1)
            put("remain_songcnt", 0)
            put("clientver", CLOUDLIST_CLIENTVER.toIntOrNull() ?: CLOUDLIST_CLIENTVER)
            put("is_overplay", 0)
            put("mode", "normal")
            put("fakem", FAKEM)
            put("key", md5Hex("$ANDROID_APPID${KugouSign.TRACKER_SALT}$CLOUDLIST_CLIENTVER$nowMs"))
            put("uuid", "-")
            if (login.userId.isNotBlank()) {
                put("userid", login.userId.toLongOrNull() ?: login.userId)
                put("kguid", login.userId.toLongOrNull() ?: login.userId)
            }
            if (token.isNotBlank()) {
                put("token", token)
                // 安卓身份要这一串（token 的 AES 密文），缺了服务端只回空 data。
                uInfo(token).takeIf { it.isNotBlank() }?.let { put("u_info", it) }
            }
            if (action == "login") {
                put("playlist_ver", 2)
                put("active_swtich", "on")
            }
        }
        val json = gatewayPost(
            path = "/v2/personal_recommend",
            router = ROUTER_PERSISTENT_FM,
            device = device,
            token = token,
            userId = login.userId,
            body = body,
        ) ?: return emptyList<OnlineSong>() to null
        return songsOf(json) to failureNote(json)
    }

    /** 服务端明说的失败原因（`status=0` 或非零 `error_code`）；成功时为 null。 */
    private fun failureNote(json: JSONObject): String? {
        val errorCode = json.optInt("error_code", 0)
        val status = json.optInt("status", 1)
        if (errorCode == 0 && status == 1) return null
        val message = firstString(json, "error_msg", "error", "msg", "message").orEmpty()
        return message.ifBlank { "服务端 status=$status" + if (errorCode != 0) "，error_code=$errorCode" else "" }
    }

    /** 安卓客户端的 `u_info`：AES-256-CBC/PKCS7 加密 `{"token":"…"}` 后转小写 hex。 */
    private fun uInfo(token: String): String = runCatching {
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(U_INFO_KEY.toByteArray(), "AES"),
            javax.crypto.spec.IvParameterSpec(U_INFO_IV.toByteArray()),
        )
        cipher.doFinal("{\"token\":\"$token\"}".toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }.getOrDefault("")

    /**
     * 网关签名 POST（query 与正文都参与签名）。
     *
     * 路径只写服务内路径（`/v2/…`），服务由 `x-router` 指定 —— 这是酷狗网关的规矩：
     * 把服务名拼进路径同时又不带 router，网关会转去一个不存在的地方回空 `data`。
     */
    private suspend fun gatewayPost(
        path: String,
        router: String,
        device: KugouDevice,
        token: String,
        userId: String,
        extraQuery: Map<String, String> = emptyMap(),
        body: JSONObject?,
    ): JSONObject? {
        val clientTime = System.currentTimeMillis() / 1000
        val params = linkedMapOf(
            "dfid" to device.dfid.ifBlank { "-" },
            "mid" to device.mid,
            "uuid" to "-",
            "appid" to ANDROID_APPID,
            "clientver" to CLOUDLIST_CLIENTVER,
            "clienttime" to clientTime.toString(),
        )
        if (token.isNotBlank()) params["token"] = token
        if (userId.isNotBlank()) params["userid"] = userId
        params.putAll(extraQuery)
        val bodyText = body?.toString() ?: ""
        val signature = KugouSign.androidSignature(params, bodyText, KugouSign.TRACKER_SALT)
        val query = (params + ("signature" to signature)).entries.joinToString("&") {
            "${it.key.urlEncoded()}=${it.value.urlEncoded()}"
        }
        val headers = signedHeaders(device, token, userId, clientTime, json = true, router = router)
        return runCatching {
            HttpJson.postJson("$KG_GATEWAY$path?$query", bodyText, headers)
        }.getOrNull()
    }

    /**
     * 从推荐响应里找曲目：各服务把歌放在 `data.song_list`、`data.info`、`data.list`
     * 甚至 `data.data` 里，键名不统一。按形状找第一个「元素带 hash 的数组」，
     * 再走 cloudlist 的那套映射——同一首歌在推荐与歌单里不会显示成两个样子。
     */
    private fun songsOf(json: JSONObject): List<OnlineSong> {
        val array = findSongArray(json) ?: return emptyList()
        val out = ArrayList<OnlineSong>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            mapCloudSong(item)?.let { out += it }
        }
        return out
    }

    private fun findSongArray(root: JSONObject): org.json.JSONArray? {
        val queue = ArrayDeque<Any>()
        queue += root
        var budget = 64
        while (queue.isNotEmpty() && budget-- > 0) {
            when (val node = queue.removeFirst()) {
                is org.json.JSONArray -> {
                    if (node.length() == 0) continue
                    val first = node.optJSONObject(0) ?: continue
                    val base = first.optJSONObject("base")
                    val audio = first.optJSONObject("audio_info") ?: first.optJSONObject("audioInfo")
                    if (firstString(first, "hash", "FileHash", "filehash", "HASH", "kgHash", "audioHash", "audio_hash") != null ||
                        audio != null ||
                        base?.let { firstString(it, "hash", "FileHash", "filehash") } != null
                    ) {
                        return node
                    }
                    for (index in 0 until node.length()) node.optJSONObject(index)?.let { queue += it }
                }
                is JSONObject -> {
                    for (key in node.keys()) {
                        when (val value = node.opt(key)) {
                            is JSONObject -> queue += value
                            is org.json.JSONArray -> queue += value
                        }
                    }
                }
            }
        }
        return null
    }

    // ---------------------------------------------------------------------
    // 平台歌单（歌单墙）
    // ---------------------------------------------------------------------

    /**
     * `POST /v7/get_all_list`：账号自己的歌单（含「我喜欢」与收藏）。
     *
     * 走 cloudlist 网关，必须用**安卓 token + 安卓签名**：网页 token 打这个接口只会回
     * 20017（`kugou.js:3417` 的注释）。拿不到安卓 token 时就退回网页 token 试一次，
     * 失败返回空表——首页墙不该因为一个平台没登录而上报错误。
     */
    suspend fun userPlaylists(device: KugouDevice, login: KugouAccount): List<OnlinePlaylist> {
        val token = login.appToken?.takeIf { it.isNotBlank() } ?: login.token
        val seen = LinkedHashSet<String>()
        val out = ArrayList<OnlinePlaylist>()
        // type 2 = 全部；网关偶尔只认 0（自建）/ 1（收藏），三趟都要走一遍。
        // 两个主机是同一个服务的不同入口（`gateway` 与带 `/cloudlist.service` 前缀那条），
        // 一个 502 时另一个通常还在。
        for (listType in listOf(2, 0, 1)) {
            for (base in CLOUDLIST_BASES) {
                val json = runCatching {
                    cloudlistPost(
                        base = base,
                        path = "/v7/get_all_list",
                        body = JSONObject().apply {
                            put("userid", login.userId)
                            put("token", token)
                            put("total_ver", 979)
                            put("type", listType)
                            put("page", 1)
                            put("pagesize", 100)
                        },
                        device = device,
                        token = token,
                        userId = login.userId,
                    )
                }.getOrNull() ?: continue
                val items = extractCloudLists(json)
                if (items.isEmpty()) continue
                items.forEach { item ->
                    val id = playlistId(item) ?: return@forEach
                    if (!seen.add(id)) return@forEach
                    val name = firstString(item, "name", "listname", "list_name", "specialname", "title")
                        ?: return@forEach
                    out += OnlinePlaylist(
                        id = id,
                        providerId = "kugou",
                        name = name,
                        coverUrl = extractPlaylistCover(item, 240),
                        trackCount = firstInt(item, "songcount", "song_count", "count", "track_count", "total"),
                        creator = firstString(item, "nickname", "user_name", "username", "creator"),
                        isFavorite = name.contains("喜欢") || firstString(item, "specialid") == "2",
                        subscribed = firstInt(item, "type", "list_type") == 1,
                    )
                }
                // 这一套已经给到列表就不再换主机；下一轮换 type 继续补。
                break
            }
        }
        return withPlaylistCovers(device, login, out, token)
    }

    /**
     * 歌单卡缺封面时补一张。
     *
     * 云歌单列表接口对「我喜欢」等特殊歌单不给 `pic`，卡片就会一直停在唱片占位图。
     * 平台自己的做法是取第一首歌的专辑图（`fetchKGPlaylistCoverFromTracks`）——这里照做。
     * 按 6 个一批并发、最多补 [MAX_COVER_LOOKUPS] 张：歌单一多，逐个补会把首页拖成十几秒。
     */
    private suspend fun withPlaylistCovers(
        device: KugouDevice,
        login: KugouAccount,
        playlists: List<OnlinePlaylist>,
        token: String,
    ): List<OnlinePlaylist> {
        if (playlists.isEmpty()) return playlists
        val missing = playlists.withIndex()
            .filter { (_, playlist) -> playlist.coverUrl.isNullOrBlank() && playlist.trackCount > 0 }
            // 「我喜欢」排前面：它是首页第一张卡，没有封面最显眼。
            .sortedByDescending { (_, playlist) -> if (playlist.isFavorite) 1 else 0 }
            .take(MAX_COVER_LOOKUPS)
        if (missing.isEmpty()) return playlists

        val covers = HashMap<String, String>()
        for (chunk in missing.chunked(6)) {
            coroutineScope {
                chunk.map { (_, playlist) ->
                    async {
                        val cover = runCatching { firstCover(device, login, playlist.id, token) }
                            .getOrNull()
                        if (!cover.isNullOrBlank()) covers[playlist.id] = cover
                    }
                }.awaitAll()
            }
        }
        if (covers.isEmpty()) return playlists
        return playlists.map { playlist ->
            if (!playlist.coverUrl.isNullOrBlank()) {
                playlist
            } else {
                covers[playlist.id]?.let { playlist.copy(coverUrl = it) } ?: playlist
            }
        }
    }

    /**
     * 一份歌单的第一张封面：先问云端曲目，再走公开收藏接口。
     *
     * 只问 `gateway` 一个入口、只取 4 首：这是首页加载路径上的补图，不是主内容，
     * 为一张封面把两个主机 × 两种 type 各试一遍会把整面墙拖慢一秒以上。
     */
    private suspend fun firstCover(
        device: KugouDevice,
        login: KugouAccount,
        listId: String,
        token: String,
    ): String? {
        for (listType in listOf(0, 1)) {
            val songs = runCatching {
                cloudlistTracks(
                    base = "https://gateway.kugou.com",
                    path = "/v4/get_list_all_file",
                    device = device,
                    login = login,
                    listId = listId,
                    listType = listType,
                    limit = 4,
                    token = token,
                )
            }.getOrNull().orEmpty()
            songs.firstNotNullOfOrNull { it.album?.coverUrl }?.let { return it }
        }
        val numeric = playlistNumericId(listId) ?: return null
        val globalId = "collection_3_${login.userId}_${numeric}_0"
        return runCatching { publicCollectionTracks(device, login, globalId, 4, token) }
            .getOrNull()
            ?.firstNotNullOfOrNull { it.album?.coverUrl }
    }

    /**
     * 一份歌单的曲目。
     *
     * 平台把「自己的云歌单」和「别人的歌单」拆成两套接口，而且**都不是稳定契约**：
     *  - cloudlist `/v4|/v2/get_list_all_file`：挑 `type`（0 自建 / 1 收藏），传错时回空列表
     *    而不是错误码，所以两种都试；路径也分两代，旧账号只在 `/v2` 上有数据。
     *  - `/pubsongs/v2/get_other_list_file_nofilt`：按 `global_collection_id` 取，自己的列表同样有效。
     *
     * 这里**两条都走**，取到非空即返回。只写一条时，账号一旦不被 cloudlist 认
     * （回 20017 / 空 `data`），界面就是「这份歌单里还没有歌」——正是之前的表现。
     */
    suspend fun playlistSongs(
        device: KugouDevice,
        login: KugouAccount,
        listId: String,
        pageSize: Int = 300,
    ): OnlinePage<OnlineSong> {
        val limit = pageSize.coerceIn(1, 1000)
        val token = login.appToken?.takeIf { it.isNotBlank() } ?: login.token
        val codes = mutableListOf<Int>()

        for (listType in listOf(0, 1)) {
            for (path in CLOUDLIST_TRACK_PATHS) {
                for (base in CLOUDLIST_BASES) {
                    val songs = runCatching {
                        cloudlistTracks(base, path, device, login, listId, listType, limit, token, codes)
                    }.getOrNull().orEmpty()
                    if (songs.isNotEmpty()) return pageOf(songs, limit)
                }
            }
        }

        val globalIds = buildList {
            if (listId.startsWith("collection_", ignoreCase = true)) add(listId)
            playlistNumericId(listId)?.let { add("collection_3_${login.userId}_${it}_0") }
        }.distinct()
        for (globalId in globalIds) {
            val songs = runCatching {
                publicCollectionTracks(device, login, globalId, limit, token)
            }.getOrNull().orEmpty()
            if (songs.isNotEmpty()) return pageOf(songs, limit)
        }

        // 两条通道都空、但网关明确回了错（20017 = token 体系不对、20018 = token 假）：
        // 这不是「歌单是空的」，而是登录态没被认出来。报出来，别让界面显示「还没有歌」。
        val denied = codes.firstOrNull { it != 0 && it != 200 }
        if (denied != null) {
            throw OnlineProviderError(
                code = OnlineErrorCode.AUTH_REQUIRED,
                message = "酷狗歌单鉴权失败（$denied），请在账户里重新扫码登录",
                providerId = "kugou",
            )
        }
        return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = 0)
    }

    /** cloudlist 曲目分页：单页上限 300，服务端缺 `total` 时按「本页是否满」判断有没有下一页。 */
    private suspend fun cloudlistTracks(
        base: String,
        path: String,
        device: KugouDevice,
        login: KugouAccount,
        listId: String,
        listType: Int,
        limit: Int,
        token: String,
        /** 收集每次尝试的 `error_code`：全部落空时用它给用户一句能照做的提示。 */
        codeSink: MutableList<Int>? = null,
    ): List<OnlineSong> {
        val out = LinkedHashMap<String, OnlineSong>()
        var page = 1
        val numericId = listId.toLongOrNull()
        while (out.size < limit && page <= MAX_PAGES) {
            val pageSize = minOf(limit - out.size, CLOUD_PAGE_SIZE).coerceAtLeast(1)
            val json = cloudlistPost(
                base = base,
                path = path,
                body = JSONObject().apply {
                    put("listid", numericId ?: listId)
                    put("userid", login.userId.toLongOrNull() ?: login.userId)
                    put("token", token)
                    put("area_code", 1)
                    // 必须为 1：album_info / trans_param / relate_goods 里的专辑名与封面
                    // 都随它一起返回。设 0 时服务端只给 filename / 歌名 / 歌手，专辑名与
                    // 封面整条链路都是空的——正是"歌名歌手对、封面全灰"的表现。
                    put("show_relate_goods", 1)
                    put("pagesize", pageSize)
                    put("allplatform", 1)
                    put("show_cover", 1)
                    put("type", listType)
                    put("page", page)
                },
                device = device,
                token = token,
                userId = login.userId,
            )
            // status=0 且带非零 error_code 才是「这次请求被拒」；只回空 data 的继续下一套参数。
            codeSink?.add(json.optInt("error_code", 0))
            if (json.optInt("status", 0) == 0 && json.optInt("error_code", 0) != 0) break
            val items = extractCloudLists(json)
            if (items.isEmpty()) break
            items.forEach { item -> mapCloudSong(item)?.let { out.putIfAbsent(it.id, it) } }
            if (items.size < pageSize) break
            page += 1
        }
        return out.values.toList()
    }

    /** 公开收藏接口（按 `collection_{type}_{uid}_{listid}_{x}` 取）：自己的歌单同样能取。 */
    private suspend fun publicCollectionTracks(
        device: KugouDevice,
        login: KugouAccount,
        globalId: String,
        limit: Int,
        token: String,
    ): List<OnlineSong> {
        val out = LinkedHashMap<String, OnlineSong>()
        val pageSize = minOf(limit, PUBLIC_PAGE_SIZE).coerceAtLeast(1)
        var begin = 0
        var page = 0
        while (out.size < limit && page < MAX_PAGES) {
            val json = androidSignedGet(
                path = "/pubsongs/v2/get_other_list_file_nofilt",
                extra = linkedMapOf(
                    "area_code" to "1",
                    "begin_idx" to begin.toString(),
                    "plat" to "1",
                    "type" to "1",
                    "mode" to "1",
                    "personal_switch" to "1",
                    "pagesize" to pageSize.toString(),
                    "global_collection_id" to globalId,
                ),
                device = device,
                token = token,
                userId = login.userId,
            )
            val items = extractCloudLists(json)
            if (items.isEmpty()) break
            items.forEach { item -> mapCloudSong(item)?.let { out.putIfAbsent(it.id, it) } }
            if (items.size < pageSize) break
            begin += items.size
            page += 1
        }
        return out.values.toList()
    }

    /** 安卓签名 GET（`kgFetchAndroidSigned`）：query 参与签名，正文为空。 */
    private suspend fun androidSignedGet(
        path: String,
        extra: Map<String, String>,
        device: KugouDevice,
        token: String,
        userId: String,
    ): JSONObject {
        val clientTime = System.currentTimeMillis() / 1000
        val params = linkedMapOf(
            "dfid" to device.dfid.ifBlank { "-" },
            "mid" to device.mid,
            "uuid" to "-",
            "appid" to ANDROID_APPID,
            "clientver" to CLOUDLIST_CLIENTVER,
            "clienttime" to clientTime.toString(),
        )
        if (token.isNotBlank()) params["token"] = token
        if (userId.isNotBlank()) params["userid"] = userId
        params.putAll(extra)
        val signature = KugouSign.androidSignature(params, "", KugouSign.TRACKER_SALT)
        val query = (params + ("signature" to signature)).entries.joinToString("&") {
            "${it.key.urlEncoded()}=${it.value.urlEncoded()}"
        }
        return HttpJson.getJson(
            "$KG_GATEWAY$path?$query",
            headers = signedHeaders(device, token, userId, clientTime, json = false, router = null),
        )
    }

    private fun pageOf(songs: List<OnlineSong>, limit: Int): OnlinePage<OnlineSong> = OnlinePage(
        items = songs.take(limit),
        total = songs.size,
        hasMore = songs.size >= limit,
        nextOffset = minOf(songs.size, limit),
    )

    /** `collection_3_{uid}_{listid}_{x}` / 纯数字 id 都归一成数字 listid。 */
    private fun playlistNumericId(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.all { it.isDigit() }) return text
        return Regex("collection_\\d+_\\d+_(\\d+)_\\d+", RegexOption.IGNORE_CASE)
            .find(text)
            ?.groupValues
            ?.getOrNull(1)
    }

    /** cloudlist 网关的安卓签名 POST：query 与正文都参与签名。 */
    private suspend fun cloudlistPost(
        base: String = "https://gateway.kugou.com",
        path: String,
        body: JSONObject,
        device: KugouDevice,
        token: String,
        userId: String,
    ): JSONObject {
        val clientTime = System.currentTimeMillis() / 1000
        val params = linkedMapOf(
            "dfid" to device.dfid.ifBlank { "-" },
            "mid" to device.mid,
            "uuid" to "-",
            "appid" to ANDROID_APPID,
            "clientver" to CLOUDLIST_CLIENTVER,
            "clienttime" to clientTime.toString(),
            "token" to token,
            "userid" to userId,
            "plat" to "1",
        )
        val bodyText = body.toString()
        val signature = KugouSign.androidSignature(params, bodyText, KugouSign.TRACKER_SALT)
        val query = (params + ("signature" to signature)).entries.joinToString("&") {
            "${it.key.urlEncoded()}=${it.value.urlEncoded()}"
        }
        return HttpJson.postJson(
            "$base$path?$query",
            bodyText,
            headers = signedHeaders(device, token, userId, clientTime, json = true),
        )
    }

    /**
     * 安卓签名请求的公共头（`kgFetchAndroidSigned` / `kgPostAndroidSigned` 的那一组）。
     *
     * `dfid` / `mid` / `clienttime` 三件套在 query 与 header 里各有一份，服务端会交叉核对；
     * 少一个 header 时部分账号会回「需要验证」，看起来像 token 失效。
     */
    private fun signedHeaders(
        device: KugouDevice,
        token: String,
        userId: String,
        clientTime: Long,
        json: Boolean,
        router: String? = if (json) ROUTER_CLOUDLIST else null,
    ): Map<String, String> = buildMap {
        put("User-Agent", ANDROID_UA)
        if (json) put("Content-Type", "application/json")
        put("dfid", device.dfid)
        put("mid", device.mid)
        put("clienttime", clientTime.toString())
        if (token.isNotBlank()) put("Cookie", leanCookie(userId, token, device.dfid.ifBlank { "-" }))
        if (token.isNotBlank()) put("Authorization", "KugooToken $token")
        if (router != null) put("x-router", router)
        put("kg-rc", "1")
        put("kg-thash", "5d816a0")
        put("kg-rec", "1")
        put("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F")
    }

    /** 歌单/曲目列表可能在 `data.info` / `data.list` / `data.songs` / `data`（数组）。 */
    private fun extractCloudLists(json: JSONObject): List<JSONObject> {
        val data = json.optJSONObject("data")
        val nestedData = data?.optJSONObject("data")
        val array = json.optJSONArray("data")
            ?: data?.optJSONArray("info")
            ?: data?.optJSONArray("files")
            ?: data?.optJSONArray("songs")
            ?: data?.optJSONArray("list")
            ?: data?.optJSONArray("lists")
            ?: data?.optJSONArray("playlist")
            ?: data?.optJSONArray("playlists")
            ?: data?.optJSONArray("list_info")
            ?: data?.optJSONArray("listInfo")
            ?: data?.optJSONArray("info_list")
            ?: data?.optJSONArray("collection_list")
            ?: data?.optJSONArray("collections")
            ?: nestedData?.optJSONArray("info")
            ?: nestedData?.optJSONArray("list")
            ?: nestedData?.optJSONArray("files")
            ?: json.optJSONArray("info")
            ?: json.optJSONArray("list")
            ?: json.optJSONArray("lists")
            ?: json.optJSONArray("files")
            ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    /** `collection_{type}_{userid}_{listid}_{x}` 里抠 listid（`kugou.js:1195`）。 */
    private fun playlistId(item: JSONObject): String? {
        firstString(item, "listid", "list_id", "global_list_id", "listId")?.let { return it }
        val global = firstString(item, "global_collection_id", "globalCollectionId", "gid")
        return global
            ?.substringAfter('_', "")
            ?.split('_')
            ?.takeIf { it.size >= 3 }
            ?.getOrNull(2)
    }

    /** cloudlist 的曲目行 → [OnlineSong]。字段大小写混乱，两套写法都认。 */
    internal fun mapCloudSong(item: JSONObject): OnlineSong? {
        val base = item.optJSONObject("base")
        val audio = item.optJSONObject("audio_info") ?: item.optJSONObject("audioInfo")
        val nested = item.optJSONArray("relate_goods")?.optJSONObject(0)
        // hash 可能在顶层、`audio_info`、`relate_goods[0]` 或 `base`；cloudlist 与 pubsongs 给的位置不同。
        // 上游 `hashOf` 还认 `kgHash` / `audioHash` / `audio_info.hash_128`，这里一并读齐。
        // 只认 128k 的 hash 会把「只有 320 / 无损档」的歌整条丢掉（sonnet：hash128 || hash320 || hashSq）。
        val hash128 = firstString(item, "hash", "FileHash", "filehash", "HASH", "128hash", "kgHash", "audio_hash", "audioHash")
            ?: audio?.let { firstString(it, "hash", "hash_128", "FileHash", "filehash") }
            ?: nested?.let { firstString(it, "hash", "FileHash") }
            ?: base?.let { firstString(it, "hash", "FileHash") }
        val hash320 = firstString(item, "320hash", "HQFileHash", "h320hash", "hash_320")
            ?: audio?.let { firstString(it, "hash_320", "320hash") }
            ?: nested?.let { firstString(it, "hash_320") }
        val hashSq = firstString(item, "sqhash", "SQFileHash", "hash_flac", "hash_sq")
            ?: audio?.let { firstString(it, "sqhash") }
            ?: nested?.let { firstString(it, "sqhash") }
        val hashCandidates = listOfNotNull(hash128, hash320, hashSq)
            .map { it.trim().uppercase() }
            .filter { it.isNotBlank() }
        // 优先 32 位 hex，其次任意非空（不为了格式细节丢歌）。
        // 与上游 `hashOf` 及搜索映射一致统一大写：否则同一首歌从搜索与从歌单/FM 进来会得到
        // 两个大小写不同的曲目 id，缓存、收藏与歌词缓存各记一份。
        val hash = hashCandidates.firstOrNull { HASH_PATTERN.matches(it) }
            ?: hashCandidates.firstOrNull()
            ?: return null

        val fileName = firstString(item, "filename", "FileName", "file_name", "name")
        // 歌名：`audio_name` / `songname` 优先；只有文件名时去掉扩展名（不要对正常歌名做 `substringBeforeLast('.')`，
        // 那会把「Mr. Blue」这类带点的歌名截断）。
        val audioName = firstString(item, "audio_name", "songname", "SongName", "song_name", "ori_audio_name", "OriSongName")
            ?: audio?.let { firstString(it, "audio_name", "songName", "ori_audio_name", "name") }
            ?: base?.let { firstString(it, "audio_name", "songName", "ori_audio_name", "name") }
        var name = audioName ?: fileName?.substringBeforeLast('.')?.trim() ?: return null
        var artists = cloudArtists(item)
        // cloudlist 常把「歌手 - 歌名.mp3」整串塞进 filename/name；歌名本身带「歌手 - 」前缀时也剥掉。
        if (name.contains(" - ")) {
            val parts = name.split(" - ", limit = 2)
            if (artists.isEmpty()) {
                artists = parts[0].split('、', ',', '&', '/')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { OnlineArtist(name = it) }
                name = parts[1].trim()
            } else if (artists.any { normalizeNameText(it.name) == normalizeNameText(parts[0]) }) {
                name = parts[1].trim()
            }
        }
        val albumInfo = item.optJSONObject("album_info") ?: item.optJSONObject("albumInfo")
        val albumName = firstString(item, "album_name", "albumname", "AlbumName")
            ?: albumInfo?.let { firstString(it, "album_name", "albumName", "name") }
            // 开了 show_relate_goods 后，专辑名也可能只出现在 relate_goods[0]。
            ?: nested?.let { firstString(it, "album_name", "albumName", "name", "album") }
            ?: base?.let { firstString(it, "album_name", "albumName") }
            ?: ""
        // `timelength` 是毫秒，`duration` 是秒；两个都可能缺。上游还读 `Duration` / `audio_info.duration`。
        val durationRaw = firstPositiveLong(item, "Duration", "duration", "timelen", "timeLength", "timelength", "time_length")
            ?: audio?.let { firstPositiveLong(it, "duration", "timelength", "duration_128") }
            ?: base?.let { firstPositiveLong(it, "duration", "timelength") }
            ?: 0L
        val durationMs = if (durationRaw in 1 until 10_000L) durationRaw * 1000L else durationRaw
        val albumId = firstString(item, "album_id", "AlbumID", "albumid")
            ?: albumInfo?.let { firstString(it, "album_id", "albumId", "id") }
            ?: nested?.let { firstString(it, "album_id", "albumId", "id") }
            ?: base?.let { firstString(it, "album_id", "albumId", "AlbumID") }
        // 酷狗歌词检索真正的过滤 id 是 `album_audio_id`（部分接口叫 `MixSongID` / `mixsongid` / `mixSongId`）。
        // 绝不能拿 `audio_id` 兜底：那是音源 id（与 album_audio_id 不同），带上它 `krcs/search` 会 404 无候选；
        // 上游 `normalizeKugouSong` 同样只认这几个字段，没有 `audio_id`。
        val albumAudioId = firstString(
            item, "album_audio_id", "albumAudioId", "MixSongID", "mixsongid", "mixSongId", "mix_song_id",
        )
            ?: base?.let {
                firstString(it, "album_audio_id", "albumAudioId", "MixSongID", "mixsongid", "mixSongId")
            }
            ?: audio?.let { firstString(it, "album_audio_id", "albumAudioId", "mixsongid", "mixSongId") }
        // 封面独立于专辑名：专辑名缺了也照样建 album，否则卡片会连图一起丢。
        val cover = extractCover(item, 400)
        return OnlineSong(
            id = hash,
            name = name.trim(),
            // 缺歌手就留空：写死「未知歌手」会让详情补全（按 artists.isEmpty() 判定）不再触发。
            artists = artists,
            album = if (albumName.isNotBlank() || cover != null) {
                OnlineAlbum(id = albumId, name = albumName, coverUrl = cover)
            } else {
                null
            },
            durationMs = durationMs,
            sourceRef = PlaybackSourceRef.Online(
                providerId = "kugou",
                mediaId = hash,
                providerData = buildMap {
                    put("hash", hash)
                    albumId?.let { put("albumId", it) }
                    albumAudioId?.let { put("albumAudioId", it) }
                },
            ),
        )
    }

    /**
     * 云歌曲行里的歌手：上游 `normalizeArtists` 的数组形态（`Singers` / `singers` / `singerinfo` /
     * `authors` / `artists`）优先，其次单串字段（`SingerName` / `singername` / `author_name` …）。
     * FM / 歌单接口常只给 `authors[].author_name` 或 `singers[].name`，不读数组会让整首歌没有歌手，
     * 后续按歌名歌手匹配歌词时永远对不上。
     */
    private fun cloudArtists(item: JSONObject): List<OnlineArtist> {
        val base = item.optJSONObject("base")
        val arrayKeys = listOf(
            "Singers", "singers", "singerinfo", "SingerList", "singer_list",
            "authors", "artists", "artist_list", "author_list", "artistList",
        )
        for (key in arrayKeys) {
            val value = item.opt(key) ?: base?.opt(key) ?: continue
            val entries: List<Any?> = when (value) {
                is org.json.JSONArray -> (0 until value.length()).map { value.opt(it) }
                is JSONObject -> listOf(value)
                else -> continue
            }
            val names = entries.mapNotNull { entry ->
                when (entry) {
                    is String -> entry.trim().takeIf { it.isNotEmpty() }
                    is JSONObject -> {
                        val entryBase = entry.optJSONObject("base")
                        firstString(entry, "author_name", "authorName", "name", "singername", "singerName", "nickname")
                            ?: entryBase?.let { firstString(it, "author_name", "authorName", "name", "singername") }
                    }
                    else -> null
                }
            }
            if (names.isNotEmpty()) return names.map { OnlineArtist(name = it) }
        }
        val joined = firstString(
            item, "SingerName", "singername", "singerName", "singer_name", "author_name", "authorName",
            "Singer", "singer", "artist_name", "artistName", "artist",
        ) ?: base?.let {
            firstString(it, "SingerName", "singername", "singer_name", "author_name", "authorName", "name")
        } ?: return emptyList()
        return joined.split('、', ',', '&', '/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { OnlineArtist(name = it) }
    }

    /** 全半角/标点/空白不敏感的歌名歌手比较（`normalizeKugouTitleAndArtists` 同口径）。 */
    private fun normalizeNameText(value: String): String =
        value.lowercase().replace(Regex("[\\s\\p{Punct}·・]+"), "")

    /**
     * 封面字段（`extractKGCover`）：`trans_param.union_cover` 带 `{size}` 占位，
     * `album_info` 里也有整串地址；两处都不看的话，歌单曲目永远没有封面。
     */
    /**
     * 歌单封面字段（对齐 sonnet `extractKGPlaylistCover`）。
     *
     * 云歌单列表给封面的字段名各家不一（`pic` / `flexible_cover` / `list_pic` …），
     * 只认 `pic` 一张会把大部分歌单卡画成占位图；同时必须过 [normalizeCover]，
     * 否则 `//imge.kugou.com/...` 这种协议相对地址会被当成非法 URL 加载失败。
     */
    private fun extractPlaylistCover(item: JSONObject, size: Int): String? {
        val raw = firstString(
            item,
            "pic", "pic_cover", "cover", "imgurl", "img", "flexible_cover",
            "list_pic", "list_pic_url", "pic_url", "cover_url", "heats_pic",
            "sound", "ico", "icon", "list_cover", "collect_pic", "user_cover",
        ) ?: return null
        return normalizeCover(raw, size)
    }

    private fun extractCover(item: JSONObject, size: Int): String? {
        val trans = item.optJSONObject("trans_param") ?: item.optJSONObject("TransParam")
        val album = item.optJSONObject("album_info") ?: item.optJSONObject("albumInfo")
        // cloudlist 把音频信息塞在 audio_info、把封面塞在 relate_goods[0] 的也见过，一并兜住。
        val audio = item.optJSONObject("audio_info") ?: item.optJSONObject("audioInfo")
        // 酷狗有时把 trans_param 嵌在 audio_info 里（sonnet `coverOf` 的 `audio_info.trans_param.union_cover`）。
        val audioTrans = audio?.optJSONObject("trans_param") ?: audio?.optJSONObject("transParam")
        val nested = item.optJSONArray("relate_goods")?.optJSONObject(0)
        val raw = firstString(
            item, "Image", "img", "album_img", "album_sizable_cover", "albumimg", "sizable_cover",
            "cover", "pic", "picUrl", "coverUrl", "sizable_avatar",
        )
            ?: trans?.let { firstString(it, "union_cover", "unionCover", "album_img", "imgurl", "img", "sizable_cover") }
            ?: audioTrans?.let { firstString(it, "union_cover", "unionCover", "album_img", "imgurl") }
            ?: album?.let {
                firstString(it, "sizable_cover", "album_sizable_cover", "cover", "album_img", "img", "sizable_img", "pic", "picUrl")
            }
            ?: audio?.let { firstString(it, "cover", "img", "album_img", "sizable_cover", "pic") }
            ?: nested?.let {
                firstString(it, "cover", "img", "album_img", "sizable_cover", "album_sizable_cover", "union_cover", "pic", "image")
            }
            ?: return null
        return normalizeCover(raw, size)
    }

    private fun normalizeCover(raw: String, size: Int): String? {
        var url = raw.trim().replace("{size}", size.toString(), ignoreCase = true)
        if (url.isEmpty() || url == "0" || url.equals("null", ignoreCase = true)) return null
        // 完整协议地址：统一升到 https。
        if (url.startsWith("//")) url = "https:$url"
        if (url.startsWith("http://", ignoreCase = true)) url = "https://" + url.substring(7)
        if (url.startsWith("http", ignoreCase = true)) return url
        // 至此是**相对地址**：酷狗歌单的 `union_cover` 常见 `{size}/2023…/x.jpg`、
        // `sizable_cover` 常见纯文件名 `20231201123456.jpg`。此前这里直接丢弃，
        // 导致歌单曲目永远拿不到封面（albumId=-1 → 占位唱片）。按酷狗图片 CDN 补全：
        if (Regex("^\\d{8,}\\.(?:jpe?g|png|webp)$", RegexOption.IGNORE_CASE).matches(url)) {
            // 纯文件名：前 8 位是日期目录（与 KugouProvider.coverOf 同一规则）。
            return "https://c1.kgimg.com/stdmusic/$size/${url.take(8)}/$url"
        }
        url = url.trimStart('/')
        if (url.isEmpty()) return null
        // 相对路径（含已替换的 {size} 目录）：拼 imge 的 stdmusic 目录。
        return "https://imge.kugou.com/stdmusic/$url"
    }

    private fun firstString(item: JSONObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            item.opt(key)?.toString()?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        }

    private fun firstInt(item: JSONObject, vararg keys: String): Int =
        keys.firstNotNullOfOrNull { key -> item.opt(key)?.toString()?.toIntOrNull() } ?: 0

    /** 第一个可解析为正整数的字段；值为 0 / 空 / 非数字时继续看后面的键。 */
    private fun firstPositiveLong(item: JSONObject, vararg keys: String): Long? {
        for (key in keys) {
            val parsed = item.opt(key)?.toString()?.trim()?.toLongOrNull() ?: continue
            if (parsed > 0L) return parsed
        }
        return null
    }

    // ---------------------------------------------------------------------
    // 内部
    // ---------------------------------------------------------------------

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
