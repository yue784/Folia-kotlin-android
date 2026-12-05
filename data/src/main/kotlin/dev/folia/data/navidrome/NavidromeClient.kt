package dev.folia.data.navidrome

import dev.folia.data.online.md5Hex
import dev.folia.domain.account.PasswordLoginError
import dev.folia.domain.account.passwordErrorOf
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

    /**
     * 流地址。
     *
     * salt 按 (服务器, 账号, 密码) 缓存：播放引擎与缓存层会对同一个 id 反复取地址，
     * 每次换 salt 会让 CDN/反代缓存全失效，也更容易触发服务端的鉴权频控
     * （对应 sonnet 的 `stableUrlSaltCache`）。
     */
    fun streamUrl(config: NavidromeConfig, songId: String): String =
        "${endpoint(config, "stream")}?${authQuery(config, stableSalt(config)).toString()}&id=${songId.urlEncoded()}"

    /** 封面地址（600px，与 sonnet `getCoverArtUrl` 的默认值一致）。 */
    fun coverArtUrl(config: NavidromeConfig, coverId: String, size: Int = 600): String =
        "${endpoint(config, "getCoverArt")}?${authQuery(config, stableSalt(config)).toString()}" +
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
