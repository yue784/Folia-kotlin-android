package dev.folia.data.navidrome

import dev.folia.data.online.md5Hex
import dev.folia.domain.account.PasswordLoginError
import dev.folia.domain.account.passwordErrorOf
import dev.folia.domain.lyrics.StructuredLyric
import dev.folia.domain.lyrics.StructuredLyricAgent
import dev.folia.domain.lyrics.StructuredLyricCue
import dev.folia.domain.lyrics.StructuredLyricCueLine
import dev.folia.domain.lyrics.StructuredLyricLine
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineProviderError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

/**
 * Navidrome / Subsonic 服务器配置。
 *
 * 与 sonnet `navidromeService.ts:118-127` 一致：Subsonic 的鉴权是 `token = md5(密码 + salt)`，
 * 所以**密码必须明文保存**（服务端每次换 salt 重算，预先哈希没用）。这是协议要求，不是偷懒；
 * 只存在本机 DataStore 里，不进任何日志。
 */
data class NavidromeConfig(
    val serverUrl: String,
    val username: String,
    val password: String,
) {
    /** 去掉结尾斜杠；用户从浏览器复制地址时常带一个。 */
    val baseUrl: String get() = serverUrl.trim().trimEnd('/')

    /** 配置完整才算"配好了"（`searchSources.ts:51-55` 的 `serverUrl && username`）。 */
    val isComplete: Boolean get() = baseUrl.isNotBlank() && username.isNotBlank()
}

/** ping 的结果：成功时带服务器自报的身份，失败时带**是哪一种失败**（密码错不是网络错）。 */
data class NavidromePing(
    val ok: Boolean,
    val serverType: String? = null,
    val serverVersion: String? = null,
    val openSubsonic: Boolean = false,
    val error: PasswordLoginError? = null,
    val detail: String? = null,
)

data class NavidromeSong(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String?,
    val artistId: String?,
    val durationSec: Int,
    val coverArt: String?,
    val suffix: String?,
    val bitRate: Int,
)

data class NavidromeSearchResult(
    val songs: List<NavidromeSong> = emptyList(),
)

/** Subsonic `getAlbumList2` / `getAlbum` / `getStarred2` 的专辑行。 */
data class NavidromeAlbum(
    val id: String,
    val name: String,
    val artist: String,
    val coverArt: String?,
    val trackCount: Int,
)

/** Subsonic `getPlaylists` / `getPlaylist` 的歌单行。 */
data class NavidromePlaylist(
    val id: String,
    val name: String,
    val coverArt: String?,
    val trackCount: Int,
    val owner: String?,
)

/**
 * Subsonic API 客户端（只做这一版真正用到的三件事：ping、search3、流地址）。
 *
 * 用 HttpURLConnection 而不是 OkHttp：与 data 层其余在线平台保持同一种请求写法，
 * 排查时不用在两套 HTTP 栈之间换算。
 */
class NavidromeClient {

    private val saltCache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 8
    }

    // ---- 对外 ----

    /** 测试连接：能 ping 通、且服务器说自己是 Subsonic 兼容的。 */
    suspend fun ping(config: NavidromeConfig): NavidromePing {
        val response = try {
            request(config, "ping")
        } catch (error: OnlineProviderError) {
            return NavidromePing(ok = false, error = PasswordLoginError.NETWORK, detail = error.message)
        }
        val body = response.json ?: return NavidromePing(
            ok = false,
            error = passwordErrorOf(response.status, null, reachedServer = true),
            detail = "服务器没有回 Subsonic 响应（HTTP ${response.status}）",
        )
        val root = body.optJSONObject("subsonic-response")
            ?: return NavidromePing(
                ok = false,
                error = PasswordLoginError.UNAVAILABLE,
                detail = "地址不像 Subsonic 服务（缺 subsonic-response）",
            )
        val status = root.optString("status", "")
        if (status != "ok") {
            val errorNode = root.optJSONObject("error")
            val code = errorNode?.optInt("code", -1)?.takeIf { it >= 0 }
            return NavidromePing(
                ok = false,
                error = passwordErrorOf(response.status, code, reachedServer = true),
                detail = errorNode?.optString("message")?.takeIf { it.isNotBlank() },
            )
        }
        return NavidromePing(
            ok = true,
            serverType = root.optString("type").takeIf { it.isNotBlank() },
            serverVersion = root.optString("serverVersion").takeIf { it.isNotBlank() },
            openSubsonic = root.optBoolean("openSubsonic", false),
        )
    }

    /** `search3`：按关键词搜歌曲。Subsonic 9 及以上支持 `songOffset` 翻页。 */
    suspend fun searchSongs(
        config: NavidromeConfig,
        query: String,
        limit: Int,
        offset: Int,
    ): NavidromeSearchResult {
        val response = request(
            config,
            "search3",
            mapOf(
                "query" to query,
                "songCount" to limit.toString(),
                "songOffset" to offset.toString(),
                "albumCount" to "0",
                "artistCount" to "0",
            ),
        )
        val body = response.json
        if (body == null) {
            throw OnlineProviderError(
                code = if (response.status == 401) OnlineErrorCode.AUTH_REQUIRED else OnlineErrorCode.NETWORK,
                message = "Navidrome 搜索失败：HTTP ${response.status}",
                providerId = PROVIDER_ID,
                httpStatus = response.status,
            )
        }
        val root = body.optJSONObject("subsonic-response")
        if (root == null || root.optString("status") != "ok") {
            val errorNode = root?.optJSONObject("error")
            val code = errorNode?.optInt("code", -1) ?: -1
            throw OnlineProviderError(
                code = if (code == 40 || response.status == 401) OnlineErrorCode.AUTH_REQUIRED else OnlineErrorCode.UNAVAILABLE,
                message = errorNode?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: "Navidrome 搜索被拒绝（HTTP ${response.status}）",
                providerId = PROVIDER_ID,
                httpStatus = response.status,
            )
        }
        val songs = root.optJSONObject("searchResult3")?.optJSONArray("song") ?: JSONArray()
        return NavidromeSearchResult(songs = parseSongs(songs))
    }

    /** `getAlbumList2`：按 newest / recent / frequent / random / alphabeticalByName 取专辑一页。 */
    suspend fun albumList(
        config: NavidromeConfig,
        type: String = "alphabeticalByName",
        size: Int = 100,
        offset: Int = 0,
    ): List<NavidromeAlbum> {
        val response = request(
            config,
            "getAlbumList2",
            mapOf("type" to type, "size" to size.coerceIn(1, 500).toString(), "offset" to offset.coerceAtLeast(0).toString()),
        )
        val root = okRoot(response, "专辑列表")
        return parseAlbums(root.optJSONObject("albumList2")?.optJSONArray("album") ?: JSONArray())
    }

    /** `getAlbum`：一张专辑的元数据与全部曲目。 */
    suspend fun album(config: NavidromeConfig, albumId: String): Pair<NavidromeAlbum?, List<NavidromeSong>> {
        val response = request(config, "getAlbum", mapOf("id" to albumId))
        val root = okRoot(response, "专辑")
        val node = root.optJSONObject("album") ?: return null to emptyList()
        val album = parseAlbums(JSONArray().put(node)).firstOrNull()
        return album to parseSongs(node.optJSONArray("song") ?: JSONArray())
    }

    /** `getPlaylists`：账号可见的歌单。 */
    suspend fun playlists(config: NavidromeConfig): List<NavidromePlaylist> {
        val response = request(config, "getPlaylists")
        val root = okRoot(response, "歌单列表")
        val array = root.optJSONObject("playlists")?.optJSONArray("playlist") ?: JSONArray()
        return parsePlaylists(array)
    }

    /** `getPlaylist`：一份歌单的元数据与曲目。 */
    suspend fun playlist(config: NavidromeConfig, playlistId: String): Pair<NavidromePlaylist?, List<NavidromeSong>> {
        val response = request(config, "getPlaylist", mapOf("id" to playlistId))
        val root = okRoot(response, "歌单")
        val node = root.optJSONObject("playlist") ?: return null to emptyList()
        val playlist = parsePlaylists(JSONArray().put(node)).firstOrNull()
        val entries = node.optJSONArray("entry") ?: JSONArray()
        return playlist to parseSongs(entries)
    }

    private fun okRoot(response: RawResponse, action: String): JSONObject {
        val body = response.json ?: throw OnlineProviderError(
            code = if (response.status == 401) OnlineErrorCode.AUTH_REQUIRED else OnlineErrorCode.NETWORK,
            message = "Navidrome $action 失败：HTTP ${response.status}",
            providerId = PROVIDER_ID,
            httpStatus = response.status,
        )
        val root = body.optJSONObject("subsonic-response")
        if (root == null || root.optString("status") != "ok") {
            val errorNode = root?.optJSONObject("error")
            val code = errorNode?.optInt("code", -1) ?: -1
            throw OnlineProviderError(
                code = if (code == 40 || response.status == 401) OnlineErrorCode.AUTH_REQUIRED else OnlineErrorCode.UNAVAILABLE,
                message = errorNode?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: "Navidrome $action 被拒绝（HTTP ${response.status}）",
                providerId = PROVIDER_ID,
                httpStatus = response.status,
            )
        }
        return root
    }

    private fun parseAlbums(array: JSONArray): List<NavidromeAlbum> = buildList {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            add(
                NavidromeAlbum(
                    id = id,
                    name = item.optString("name").ifBlank { "未知专辑" },
                    artist = item.optString("artist").ifBlank { item.optString("displayArtist") },
                    coverArt = item.optString("coverArt").takeIf { it.isNotBlank() },
                    trackCount = item.optInt("songCount", 0),
                ),
            )
        }
    }

    private fun parsePlaylists(array: JSONArray): List<NavidromePlaylist> = buildList {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            add(
                NavidromePlaylist(
                    id = id,
                    name = item.optString("name").ifBlank { "未命名歌单" },
                    coverArt = item.optString("coverArt").takeIf { it.isNotBlank() },
                    trackCount = item.optInt("songCount", 0),
                    owner = item.optString("owner").takeIf { it.isNotBlank() },
                ),
            )
        }
    }

    /**
     * `getLyricsBySongId`（OpenSubsonic）：结构化歌词，含 `line` 行级与 `cueLine` 逐字时间；
     * 请求带 `enhanced=true` 让服务端带回 `line` 内的增强 LRC/内嵌翻译。
     */
    suspend fun getStructuredLyrics(config: NavidromeConfig, songId: String): List<StructuredLyric>? {
        val response = runCatching {
            request(config, "getLyricsBySongId", mapOf("id" to songId, "enhanced" to "true"))
        }.getOrNull() ?: return null
        val body = response.json ?: return null
        val root = body.optJSONObject("subsonic-response") ?: return null
        if (root.optString("status") != "ok") return null
        val container = root.optJSONObject("lyricsList")?.opt("structuredLyrics") ?: return null
        val array = when (container) {
            is JSONArray -> container
            is JSONObject -> JSONArray().put(container)
            else -> return null
        }
        return parseStructuredLyrics(array)
    }

    /** 旧 `getLyrics(artist, title)` 接口：返回纯文本（通常是带时间戳的 LRC）。 */
    suspend fun getLegacyLyrics(config: NavidromeConfig, artist: String, title: String): String? {
        val response = runCatching {
            request(config, "getLyrics", mapOf("artist" to artist, "title" to title))
        }.getOrNull() ?: return null
        val root = response.json?.optJSONObject("subsonic-response") ?: return null
        if (root.optString("status") != "ok") return null
        return root.optJSONObject("lyrics")?.optString("value")?.takeIf { it.isNotBlank() }
    }

    private fun parseStructuredLyrics(array: JSONArray): List<StructuredLyric> {
        val out = ArrayList<StructuredLyric>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val lines = ArrayList<StructuredLyricLine>()
            item.optJSONArray("line")?.let { lineArray ->
                for (lineIndex in 0 until lineArray.length()) {
                    val line = lineArray.optJSONObject(lineIndex) ?: continue
                    lines += StructuredLyricLine(
                        startMs = line.longOrNull("start"),
                        value = line.optString("value"),
                    )
                }
            }
            val cueLines = ArrayList<StructuredLyricCueLine>()
            item.optJSONArray("cueLine")?.let { cueArray ->
                for (cueIndex in 0 until cueArray.length()) {
                    val cueLine = cueArray.optJSONObject(cueIndex) ?: continue
                    val cues = ArrayList<StructuredLyricCue>()
                    cueLine.optJSONArray("cue")?.let { inner ->
                        for (innerIndex in 0 until inner.length()) {
                            val cue = inner.optJSONObject(innerIndex) ?: continue
                            cues += StructuredLyricCue(
                                startMs = cue.longOrNull("start"),
                                endMs = cue.longOrNull("end"),
                                value = cue.optString("value"),
                            )
                        }
                    }
                    cueLines += StructuredLyricCueLine(
                        index = cueLine.optInt("index", cueIndex),
                        startMs = cueLine.longOrNull("start"),
                        endMs = cueLine.longOrNull("end"),
                        value = cueLine.optString("value"),
                        agentId = cueLine.optString("agentId").takeIf { it.isNotBlank() },
                        cue = cues,
                    )
                }
            }
            val agents = ArrayList<StructuredLyricAgent>()
            item.optJSONArray("agents")?.let { agentArray ->
                for (agentIndex in 0 until agentArray.length()) {
                    val agent = agentArray.optJSONObject(agentIndex) ?: continue
                    val id = agent.optString("id")
                    if (id.isBlank()) continue
                    agents += StructuredLyricAgent(
                        id = id,
                        role = agent.optString("role").takeIf { it.isNotBlank() },
                    )
                }
            }
            out += StructuredLyric(
                displayTitle = item.optString("displayTitle").takeIf { it.isNotBlank() },
                displayArtist = item.optString("displayArtist").takeIf { it.isNotBlank() },
                kind = item.optString("kind").takeIf { it.isNotBlank() },
                synced = item.optBoolean("synced", false),
                offsetMs = item.longOrNull("offset"),
                line = lines,
                cueLine = cueLines,
                agents = agents,
            )
        }
        return out
    }

    private fun JSONObject.longOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        val value = opt(key)
        return (value as? Number)?.toLong() ?: (value as? String)?.trim()?.toLongOrNull()
    }

    /**
     * 流地址。
     *
     * salt 按 (服务器, 账号, 密码) 缓存：播放引擎与缓存层会对同一个 id 反复取地址，
     * 每次换 salt 会让 CDN/反代缓存全失效，也更容易触发服务端的鉴权频控
     * （对应 sonnet 的 `stableUrlSaltCache`）。
     */
    fun streamUrl(config: NavidromeConfig, songId: String): String =
        "${endpoint(config, "stream")}?${authQuery(config, stableSalt(config))}&id=${songId.urlEncoded()}"

    /** 封面地址（600px，与 sonnet `getCoverArtUrl` 的默认值一致）。 */
    fun coverArtUrl(config: NavidromeConfig, coverId: String, size: Int = 600): String =
        "${endpoint(config, "getCoverArt")}?${authQuery(config, stableSalt(config))}" +
            "&id=${coverId.urlEncoded()}&size=$size"

    // ---- 内部 ----

    private data class RawResponse(val status: Int, val text: String) {
        val json: JSONObject? get() = try {
            JSONObject(text)
        } catch (_: Exception) {
            null
        }
    }

    private fun endpoint(config: NavidromeConfig, name: String): String {
        val base = config.baseUrl
        // 容错：用户可能把 /rest 也贴进来了。
        val root = if (base.endsWith("/rest")) base else "$base/rest"
        return "$root/$name.view"
    }

    private fun generateSalt(): String {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        return buildString(bytes.size * 2) {
            bytes.forEach { byte ->
                val v = byte.toInt() and 0xFF
                append(HEX[v ushr 4])
                append(HEX[v and 0x0F])
            }
        }
    }

    private fun stableSalt(config: NavidromeConfig): String = synchronized(saltCache) {
        val key = "${config.baseUrl}|${config.username}|${config.password.hashCode()}"
        saltCache[key] ?: generateSalt().also { saltCache[key] = it }
    }

    private fun authQuery(config: NavidromeConfig, salt: String): String {
        val token = md5Hex(config.password + salt)
        return "u=${config.username.urlEncoded()}&t=$token&s=$salt&v=1.16.1&c=Folia&f=json"
    }

    private suspend fun request(
        config: NavidromeConfig,
        name: String,
        params: Map<String, String> = emptyMap(),
    ): RawResponse = withContext(Dispatchers.IO) {
        val query = buildString {
            append(authQuery(config, generateSalt()))
            params.forEach { (key, value) -> append("&").append(key.urlEncoded()).append("=").append(value.urlEncoded()) }
        }
        val url = "${endpoint(config, name)}?$query"
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
        } catch (error: Exception) {
            throw OnlineProviderError(OnlineErrorCode.NETWORK, "Navidrome 地址不合法：${error.describe()}", cause = error)
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            RawResponse(status, text)
        } catch (error: SocketTimeoutException) {
            throw OnlineProviderError(OnlineErrorCode.TIMEOUT, "Navidrome 请求超时", cause = error)
        } catch (error: IOException) {
            throw OnlineProviderError(OnlineErrorCode.NETWORK, "Navidrome 网络错误：${error.describe()}", cause = error)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseSongs(array: JSONArray): List<NavidromeSong> = buildList {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            add(
                NavidromeSong(
                    id = id,
                    title = item.optString("title").ifBlank { "未知曲目" },
                    artist = item.optString("artist").ifBlank { item.optString("albumArtist") },
                    album = item.optString("album"),
                    albumId = item.optString("albumId").takeIf { it.isNotBlank() },
                    artistId = item.optString("artistId").takeIf { it.isNotBlank() },
                    durationSec = item.optInt("duration", 0),
                    coverArt = item.optString("coverArt").takeIf { it.isNotBlank() },
                    suffix = item.optString("suffix").takeIf { it.isNotBlank() },
                    bitRate = item.optInt("bitRate", 0),
                ),
            )
        }
    }

    companion object {
        const val PROVIDER_ID: String = "navidrome"
        private const val HEX = "0123456789abcdef"
        private const val USER_AGENT = "Folia/0.1.10 (Android)"
    }
}

private fun String.urlEncoded(): String = java.net.URLEncoder.encode(this, "UTF-8")

private fun Throwable.describe(): String =
    message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
