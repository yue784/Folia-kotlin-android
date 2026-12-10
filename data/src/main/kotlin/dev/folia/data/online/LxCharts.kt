package dev.folia.data.online

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import kotlin.random.Random

/**
 * 洛雪的「榜单」：酷我榜单当歌单，也是它唯一的推荐来源。
 *
 * 为什么是榜单而不是「猜你喜欢」：洛雪没有账号，做不出真正个性化的推荐——
 * 端上随便挑几首叫「每日推荐」，是在编一个不存在的东西。榜单不一样，它本来就是
 * 「这段时间大家在听什么」，谁点开都是同一份，名副其实；而且榜单曲目全是酷我的
 * 原生 id，取流走已有的免费直链那一套，点了就能播。
 *
 * 接口：`kbangserver.kuwo.cn/ksong.s?type=bang&data=content&id=<榜 id>`。
 * 返回的条目是**小写字段**（`id/name/artist/album/song_duration`），与搜结果的
 * 大写字段（`MUSICRID/SONGNAME`）不是一套；这里两种都认，免得哪天酷我又改回去。
 */
internal object LxCharts {

    /** 一个榜：id 是酷我的固定编号（网页端一直在用，没有目录接口）。 */
    data class Chart(val id: String, val name: String)

    /**
     * 上架的 12 个榜。
     *
     * 只挑「每天都在变、且大部分人一眼能看懂」的：热歌 / 飙升 / 新歌是主干，
     * 其余按语种与场景各留一个。酷我全量有 40 多个（铃声榜、KTV 点唱榜…），
     * 全摆上来只会把歌单墙挤满，反而找不着常用的那几个。
     */
    val FEATURED: List<Chart> = listOf(
        Chart("16", "酷我热歌榜"),
        Chart("93", "飙升榜"),
        Chart("17", "新歌榜"),
        Chart("158", "抖音热歌榜"),
        Chart("104", "华语榜"),
        Chart("22", "欧美榜"),
        Chart("183", "日语榜"),
        Chart("184", "韩语榜"),
        Chart("182", "粤语榜"),
        Chart("242", "电音榜"),
        Chart("278", "古风音乐榜"),
        Chart("26", "经典怀旧榜"),
    )

    /** 私人 FM 取歌的两个源：一个「现在最热」，一个「涨得最快」。 */
    private val FM_SOURCES = listOf("16", "93")

    /** 歌单 id 的前缀：歌单墙上的 `chart:16`，与真实歌单 id 不会撞。 */
    const val CHART_PREFIX = "chart:"

    private const val BANG = "https://kbangserver.kuwo.cn/ksong.s"

    /** FM 池子的有效期：榜单一天才动几次，五分钟刷一次已经够勤。 */
    private const val POOL_TTL_MS = 5 * 60 * 1000L
    private const val POOL_PER_CHART = 60

    private val poolLock = Mutex()
    private var pool: List<OnlineSong> = emptyList()
    private var poolAt = 0L

    fun asPlaylists(providerId: String): List<OnlinePlaylist> = FEATURED.map { chart ->
        OnlinePlaylist(
            id = CHART_PREFIX + chart.id,
            providerId = providerId,
            name = chart.name,
            creator = "酷我",
        )
    }

    fun isChart(playlistId: String): Boolean = playlistId.startsWith(CHART_PREFIX)

    fun chartIdOf(playlistId: String): String = playlistId.removePrefix(CHART_PREFIX)

    /** 一份榜的曲目（分页）。`pn` 从 0 起，`rn` 是每页条数。 */
    suspend fun songs(playlistId: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
        val chartId = chartIdOf(playlistId)
        val page = if (limit <= 0) 0 else offset / limit
        val url = "$BANG?from=pc&fmt=json&pn=$page&rn=$limit&type=bang&data=content" +
            "&id=${chartId.lxEncoded()}&show_copyright_off=1"
        val text = runCatching {
            HttpJson.getText(url, mapOf("Referer" to "https://www.kuwo.cn/"))
        }.getOrElse { error ->
            throw OnlineProviderError(
                code = OnlineErrorCode.NETWORK,
                message = "榜单拉取失败：${error.message ?: "网络不通"}",
                providerId = LxMusicApi.PROVIDER_ID,
            )
        }
        val payload = parse(text) ?: throw OnlineProviderError(
            code = OnlineErrorCode.INVALID_RESPONSE,
            message = "榜单返回了无法解析的内容",
            providerId = LxMusicApi.PROVIDER_ID,
        )
        val list = payload.optJSONArray("musiclist")
        val songs = ArrayList<OnlineSong>(list?.length() ?: 0)
        if (list != null) {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                songOf(item)?.let { songs += it }
            }
        }
        // `num` 是这个榜的总条数（热歌榜 300）；拿不到就按「这一页满了就还有」处理。
        val total = payload.optInt("num", 0).takeIf { it > 0 }
        return OnlinePage(
            items = songs,
            total = total,
            hasMore = if (total != null) offset + songs.size < total else songs.size >= limit,
            nextOffset = offset + songs.size,
        )
    }

    /**
     * 私人 FM 的一批：从热歌榜 + 飙升榜合成一个池子，打乱后给。
     *
     * 池子缓存五分钟：FM 每播两首续一批，每次都去重拉 120 首既慢又会被对方限流。
     * 用完一轮（池子里的都放过了）就重新拉，因此「一直播下去」不会停在同一个循环里。
     */
    suspend fun fmBatch(exclude: Set<String>, size: Int = 20): List<OnlineSong> {
        val fresh = poolLock.withLock {
            val now = System.currentTimeMillis()
            if (pool.isEmpty() || now - poolAt > POOL_TTL_MS) {
                val merged = LinkedHashMap<String, OnlineSong>()
                FM_SOURCES.forEach { chartId ->
                    runCatching { songs(CHART_PREFIX + chartId, POOL_PER_CHART, 0).items }
                        .getOrDefault(emptyList())
                        .forEach { merged.putIfAbsent(it.id, it) }
                }
                if (merged.isNotEmpty()) {
                    pool = merged.values.toList()
                    poolAt = now
                }
            }
            pool
        }
        if (fresh.isEmpty()) return emptyList()
        val remaining = fresh.filter { "${LxMusicApi.PROVIDER_ID}:${it.id}" !in exclude }
        // 池子里剩下的比一批还少时，允许重复几首（总比「FM 放两首就没了」好）。
        val source = remaining.ifEmpty { fresh }
        return source.shuffled(Random(System.nanoTime())).take(size.coerceAtLeast(1))
    }

    /** 榜单进不去缓存池时通知一声，下一次 FM 会重新拉。 */
    suspend fun invalidatePool() = poolLock.withLock {
        pool = emptyList()
        poolAt = 0L
    }

    // ------------------------------------------------------------------

    /** 与酷我搜索那套一样：标准 JSON 解析不了就试单引号版本。 */
    private fun parse(text: String): JSONObject? {
        val trimmed = text.trim().trimStart('\uFEFF')
        if (trimmed.isEmpty()) return null
        runCatching { JSONObject(trimmed) }.getOrNull()?.let { return it }
        return runCatching { JSONObject(trimmed.replace('\'', '"')) }.getOrNull()
    }

    /** 榜单条目 → 在线曲目。字段大小写两套都认；封面这条接口压根不给，留空让界面画占位。 */
    internal fun songOf(item: JSONObject): OnlineSong? {
        val id = pick(item, "id", "MUSICRID", "musicrid", "rid")
            .replace(Regex("^MUSIC_", RegexOption.IGNORE_CASE), "")
            .trim()
        if (id.isBlank()) return null
        val name = pick(item, "name", "SONGNAME", "songname").trim()
        if (name.isBlank()) return null
        val artists = pick(item, "artist", "ARTIST", "aartist")
            .split(Regex("[、,&/]| feat\\.? ", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { OnlineArtist(name = it) }
        // 榜单里 `duration` 不是时长（有时是 2），`song_duration` 才是秒数。
        val seconds = pick(item, "song_duration", "DURATION").toLongOrNull()?.takeIf { it > 0 } ?: 0L
        val albumId = pick(item, "albumid", "ALBUMID").takeIf { it.isNotBlank() }
        return OnlineSong(
            id = "kw:$id",
            name = name,
            artists = artists,
            album = OnlineAlbum(
                id = albumId,
                name = pick(item, "album", "ALBUM").trim().ifBlank { "未知专辑" },
                coverUrl = null,
            ),
            durationMs = seconds * 1000,
            sourceRef = PlaybackSourceRef.Online(
                providerId = LxMusicApi.PROVIDER_ID,
                // 与搜索一致的 `<平台>:<原生 id>`：同一首歌从榜里点、从搜索里点，落到同一个 id。
                mediaId = "kw:$id",
            ),
        )
    }

    private fun pick(item: JSONObject, vararg keys: String): String {
        keys.forEach { key ->
            val value = item.optString(key)
            if (value.isNotBlank() && value != "null") return value
        }
        return ""
    }
}
