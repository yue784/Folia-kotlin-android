package dev.folia.data.online

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import java.util.Collections

/**
 * 在线歌曲**详情兜底**的公共执行器（对应 sonnet 各平台 `resolveSongCatalogRefs` 补字段那一段）。
 *
 * 原始需求只是「补封面」，但同一个现象还有一半：云歌单 / 收藏 / 榜单这类列表接口经常
 * 把歌手与专辑一起裁掉，列表里就成了「未知歌手」。它们要的数据来自**同一个详情接口**，
 * 分两次请求是白花流量，所以这里把「缺封面 / 缺歌手 / 缺专辑」合成一次补全。
 *
 * 各平台只提供「按一首歌取详情」这一个小函数，下面的横切逻辑统一在这里：
 *  - **只补缺的**：三项都齐的直接跳过，不做无谓请求；
 *  - **并发限流**：几百首一起发会被平台限流（酷狗尤其明显），这里用信号量压到 12 路；
 *  - **失败静默**：补全是增强项，任何一首失败都不该让整张列表报错；
 *  - **进程内缓存**：同一份歌单第二次打开、或同一首歌在别的歌单出现时，不再重复请求；
 *  - **顺序不变**：`awaitAll` 保序，页面拿到的列表与输入一一对应。
 */
object OnlineCoverFiller {

    /** 并发上限：够快，又不至于让平台判频控。 */
    private const val MAX_PARALLEL = 12

    /** 单首补全超时：个别请求挂住时不该拖垮整张列表，超时就保持原样。 */
    private const val PER_SONG_TIMEOUT_MS = 4_000L

    /** 缓存条目上限（一首一条，4000 条约几百 KB，够几个大歌单）。 */
    private const val CACHE_LIMIT = 4000

    /** 按访问顺序淘汰的 LRU；`Collections.synchronizedMap` 保证跨协程安全。 */
    private val cache: MutableMap<String, OnlineSongDetails> = Collections.synchronizedMap(
        object : LinkedHashMap<String, OnlineSongDetails>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, OnlineSongDetails>): Boolean =
                size > CACHE_LIMIT
        },
    )

    fun cached(key: String): String? = cache[key]?.coverUrl

    /** 播放取流等路径顺手拿到的封面，也可以塞进来，之后列表补全直接命中。 */
    fun remember(key: String, url: String?) {
        if (!url.isNullOrBlank()) cache[key] = OnlineSongDetails(coverUrl = url)
    }

    /** 只补封面的旧入口：内部按「详情」处理，行为与以前一致。 */
    suspend fun fill(
        songs: List<OnlineSong>,
        cacheKey: (OnlineSong) -> String?,
        fetch: suspend (OnlineSong) -> String?,
    ): List<OnlineSong> = fillDetails(songs, cacheKey) { song ->
        fetch(song)?.let { OnlineSongDetails(coverUrl = it) }
    }

    /**
     * 补全列表里缺的字段。
     *
     * @param fetch 返回 null / 抛异常 / 超时都按「这首查不到」处理，原样返回。
     */
    suspend fun fillDetails(
        songs: List<OnlineSong>,
        cacheKey: (OnlineSong) -> String?,
        fetch: suspend (OnlineSong) -> OnlineSongDetails?,
    ): List<OnlineSong> {
        if (songs.isEmpty()) return songs
        // 全都不缺时直接返回，连协程都不开。
        if (songs.none(::needsDetails)) return songs

        val gate = Semaphore(MAX_PARALLEL)
        return coroutineScope {
            songs.map { song -> async { fillOne(song, cacheKey, fetch, gate) } }.awaitAll()
        }
    }

    private fun needsDetails(song: OnlineSong): Boolean =
        song.album?.coverUrl.isNullOrBlank() ||
            song.artists.isEmpty() ||
            song.album?.name.isNullOrBlank()

    private suspend fun fillOne(
        song: OnlineSong,
        cacheKey: (OnlineSong) -> String?,
        fetch: suspend (OnlineSong) -> OnlineSongDetails?,
        gate: Semaphore,
    ): OnlineSong {
        if (!needsDetails(song)) return song

        val key = cacheKey(song)
        if (key != null) {
            cache[key]?.let { cachedDetails -> return song.mergedWith(cachedDetails) }
        }

        val details = try {
            gate.withPermit { withTimeout(PER_SONG_TIMEOUT_MS) { fetch(song) } }
        } catch (error: Throwable) {
            // 超时 / 取消 / 网络错误：都按「这首查不到」处理，不影响其余。
            null
        }
        if (details == null || details.isEmpty()) return song

        if (key != null) cache[key] = details
        return song.mergedWith(details)
    }

    /** 只覆盖仍然缺失的字段：接口给的旧值不能盖掉列表里已有的准确值。 */
    private fun OnlineSong.mergedWith(details: OnlineSongDetails): OnlineSong {
        val current = album
        val cover = details.coverUrl?.takeIf { it.isNotBlank() }
        val artist = details.artist?.takeIf { it.isNotBlank() }
        val albumName = details.albumName?.takeIf { it.isNotBlank() }

        val nextArtists = if (artists.isEmpty() && artist != null) {
            listOf(OnlineArtist(name = artist))
        } else {
            artists
        }
        val nextAlbum = when {
            current == null && (cover != null || albumName != null) ->
                OnlineAlbum(name = albumName.orEmpty(), coverUrl = cover)
            current == null -> null
            else -> current.copy(
                name = current.name.takeIf { it.isNotBlank() } ?: albumName.orEmpty(),
                coverUrl = current.coverUrl.takeIf { !it.isNullOrBlank() } ?: cover,
            )
        }
        return copy(artists = nextArtists, album = nextAlbum)
    }
}

/** 详情接口的一次结果：三个字段都可能缺，缺的保持 null。 */
data class OnlineSongDetails(
    val coverUrl: String? = null,
    val artist: String? = null,
    val albumName: String? = null,
) {
    fun isEmpty(): Boolean =
        coverUrl.isNullOrBlank() && artist.isNullOrBlank() && albumName.isNullOrBlank()
}
