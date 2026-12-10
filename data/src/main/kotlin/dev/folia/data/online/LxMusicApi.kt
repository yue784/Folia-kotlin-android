package dev.folia.data.online

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import org.json.JSONObject
import java.util.Locale

/**
 * 「洛雪音源」的平台侧（移植自 sonnet `lxmusic/lxPublicApi.ts` 的酷我一段）。
 *
 * 洛雪与另外几家最大的不同：**它没有账号**。它读的是各家网页端那套公开接口，
 * 不需要登录，也不需要把凭据交给任何服务器。所以这里不声明任何账户能力，
 * 账户页那一行如实显示「免登录」（`capabilities` 里没有 auth，就没有假的登录按钮）。
 *
 * 当前接入的是酷我：搜索（`search.kuwo.cn/r.s`）、播放地址（`antiserver.kuwo.cn/anti.s`
 * 的免费直链）、歌词（`m.kuwo.cn/newh5/singles/songinfoandlrc`）；榜单在 `LxCharts`。
 *
 * 「导入自定义音源（JS 脚本）」在 `lx/` 那一包里：脚本跑在 WebView 里，取不到地址时
 * 才轮到它（见 [dev.folia.data.online.lx.LxSourceManager]）；内置接口拿得到就绝不打扰它，
 * 因为音源服务器通常比酷我自己的接口慢得多。
 */
internal object LxMusicApi {

    private const val SEARCH = "https://search.kuwo.cn/r.s"
    private const val FREE_URL = "https://antiserver.kuwo.cn/anti.s"
    private const val LYRIC = "https://m.kuwo.cn/newh5/singles/songinfoandlrc"

    /** 酷我封面 CDN：接口常给 `120/85/1/4091887608.jpg` 这类相对短路径。 */
    private const val COVER_BASE = "https://img1.kuwo.cn/star/albumcover/"
    private val COVER_SHORT_PATH = Regex("^\\d+/[\\w.-]+/[\\w.-]+/[\\w.-]+\\.(?:jpe?g|png|webp)$", RegexOption.IGNORE_CASE)

    suspend fun search(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
        val page = offset / limit
        val url = "$SEARCH?all=${query.trim().lxEncoded()}&ft=music&itemset=web_2013&client=kt" +
            "&pn=$page&rn=$limit&rformat=json&encoding=utf8"
        val text = HttpJson.getText(url, mapOf("Referer" to "https://www.kuwo.cn/"))
        val payload = looseJson(text)
            ?: throw OnlineProviderError(
                code = OnlineErrorCode.INVALID_RESPONSE,
                message = "洛雪（酷我）返回了无法解析的内容",
                providerId = PROVIDER_ID,
            )
        val list = payload.optJSONArray("abslist")
        val songs = ArrayList<OnlineSong>(list?.length() ?: 0)
        if (list != null) {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                songOf(item)?.let { songs += it }
            }
        }
        val total = payload.optInt("TOTAL", 0).takeIf { it > 0 }
        return OnlinePage(
            items = songs,
            total = total,
            hasMore = if (total != null) offset + songs.size < total else songs.size >= limit,
            nextOffset = offset + songs.size,
        )
    }

    /**
     * 免费播放地址：`anti.s?type=convert_url&rvid=MUSIC_<rid>&format=mp3&response=url`。
     *
     * 响应体就是一行地址（不是 JSON）。酷我只对能免费播的曲目给地址，其余返回空。
     */
    suspend fun audioUrl(mediaId: String): String? {
        val url = "$FREE_URL?type=convert_url&rvid=MUSIC_${mediaId.lxEncoded()}&format=mp3&response=url"
        val text = runCatching { HttpJson.getText(url, mapOf("Referer" to "https://www.kuwo.cn/")) }
            .getOrNull()
            ?.trim()
            ?: return null
        return text.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    /** 歌词：`lrclist` 里每行是一个 `{time, lineLyric}`，拼回 LRC 文本再交给统一解析。 */
    suspend fun lyrics(mediaId: String): OnlineLyricsResult {
        val text = runCatching {
            HttpJson.getText("$LYRIC?musicId=${mediaId.lxEncoded()}", mapOf("Referer" to "https://m.kuwo.cn/"))
        }.getOrNull() ?: return OnlineLyricsResult()
        val payload = runCatching { JSONObject(text) }.getOrNull() ?: return OnlineLyricsResult()
        val list = payload.optJSONObject("data")?.optJSONArray("lrclist") ?: return OnlineLyricsResult()
        val lrc = buildString {
            for (index in 0 until list.length()) {
                val line = list.optJSONObject(index) ?: continue
                val seconds = line.optDouble("time", -1.0)
                val content = line.optString("lineLyric").trim()
                if (seconds < 0 || content.isEmpty()) continue
                val minutes = (seconds / 60).toInt()
                val rest = seconds - minutes * 60
                append("[%02d:%05.2f]%s\n".format(Locale.US, minutes, rest, content))
            }
        }
        val lines = parseLrcLines(lrc)
        return OnlineLyricsResult(lyrics = lines.takeIf { it.isNotEmpty() })
    }

    private fun songOf(item: JSONObject): OnlineSong? {
        val id = item.optString("MUSICRID").replace(Regex("^MUSIC_", RegexOption.IGNORE_CASE), "").trim()
        if (id.isBlank()) return null
        val name = clean(item.optString("SONGNAME"))
        if (name.isBlank()) return null
        val artists = clean(item.optString("ARTIST"))
            .split(Regex("[、,&/]| feat\\.? ", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { OnlineArtist(name = it) }
        val cover = coverOf(item.optString("web_albumpic_short").ifBlank { item.optString("albumpic") })
        // 榜单接口里 `duration` 有时不是时长；搜索结果给的是 `DURATION`（秒）。
        val seconds = item.optLong("DURATION", 0L).takeIf { it > 0 }
            ?: item.optString("DURATION").toLongOrNull()?.takeIf { it > 0 }
            ?: 0L
        return OnlineSong(
            id = "kw:$id",
            name = name,
            artists = artists,
            album = OnlineAlbum(
                id = item.optString("ALBUMID").takeIf { it.isNotBlank() },
                name = clean(item.optString("ALBUM")).ifBlank { "未知专辑" },
                coverUrl = cover,
            ),
            durationMs = seconds * 1000,
            sourceRef = PlaybackSourceRef.Online(
                providerId = PROVIDER_ID,
                // 洛雪内部用 `<平台>:<原生 id>`（与 sonnet 一致）：同一首歌换成别的平台不会串。
                mediaId = "kw:$id",
            ),
        )
    }

    /** `kw:123` → `123`；不是酷我的 id 返回 null。 */
    fun nativeId(mediaId: String): String? {
        val prefix = "kw:"
        if (!mediaId.startsWith(prefix)) return null
        return mediaId.removePrefix(prefix).takeIf { it.isNotBlank() }
    }

    private fun coverOf(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val path = value.trimStart('/')
        if (path.startsWith("star/", ignoreCase = true) && !value.startsWith("http")) {
            return "https://img1.kuwo.cn/$path"
        }
        if (COVER_SHORT_PATH.matches(path)) return "$COVER_BASE$path"
        // 酷我另一个 CDN（img1.kwcdn.kuwo.cn）在部分网络下 TLS 握手不过，同路径换成 img1.kuwo.cn 就正常。
        return value
            .replace(Regex("^https?://(img\\d+\\.)?kwcdn\\.kuwo\\.cn", RegexOption.IGNORE_CASE), "https://img1.kuwo.cn")
            .replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
            .replace("{size}", "240")
    }

    /** 酷我的标题里带 `&nbsp;` 这类实体，也带 `<em>` 高亮标签：一起清掉。 */
    private fun clean(raw: String): String = raw
        .replace(Regex("<[^>]*>"), "")
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&#39;", "'")
        .replace("&apos;", "'", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .replace(Regex("\\s+"), " ")
        .trim()

    /** 酷我 `r.s` 返回的是单引号 JSON：先按标准解析，失败再把单引号换成双引号试一次。 */
    private fun looseJson(text: String): JSONObject? {
        val trimmed = text.trim().trimStart('\uFEFF')
        if (trimmed.isEmpty()) return null
        runCatching { JSONObject(trimmed) }.getOrNull()?.let { return it }
        return runCatching { JSONObject(trimmed.replace('\'', '"')) }.getOrNull()
    }

    internal const val PROVIDER_ID = "lxmusic"
}

internal fun String.lxEncoded(): String =
    java.net.URLEncoder.encode(this, "UTF-8").replace("+", "%20")
