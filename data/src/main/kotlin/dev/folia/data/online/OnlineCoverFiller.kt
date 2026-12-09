package dev.folia.data.online

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineSong
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import java.util.Collections

/**
 * 在线歌曲封面兜底的**公共执行器**（对应 sonnet 各平台的 `resolveSongCatalogRefs` 中
 * 补 `coverUrl` 的那一段）。
 *
 * 各平台只需要提供「按一首歌取封面 URL」这一个小函数，下面的横切逻辑统一在这里：
 *  - **只补缺封面的**：已经有 `album.coverUrl` 的直接跳过，不做无谓请求；
 *  - **并发限流**：几百首一起发会被平台限流（酷狗尤其明显），这里用信号量压到 8 路；
 *  - **失败静默**：补图是增强项，任何一首失败都不该让整张歌单报错；
 *  - **进程内缓存**：同一份歌单第二次打开、或同一首歌在别的歌单出现时，不再重复请求；
 *  - **顺序不变**：`awaitAll` 保序，页面拿到的列表与输入一一对应。
 *
 * 为什么收口在这里：之前封面逻辑散落在每个页面 / 每个主题里，改一个漏一个 ——
 * 这份需求要的是「一次把所有平台都处理掉」，所以补全只能有一套实现。
 */
object OnlineCoverFiller {

    /** 并发上限：够快，又不至于让平台判频控。 */
    private const val MAX_PARALLEL = 12

    /** 单首补图超时：个别请求挂住时不该拖垮整张歌单，超时就留占位。 */
    private const val PER_SONG_TIMEOUT_MS = 4_000L

    /** 缓存条目上限（一首一条 URL，4000 条约几百 KB，够几个大歌单）。 */
    private const val CACHE_LIMIT = 4000

    /** 按访问顺序淘汰的 LRU；`Collections.synchronizedMap` 保证跨协程安全。 */
    private val cache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean =
                size > CACHE_LIMIT
        },
    )

    fun cached(key: String): String? = cache[key]

    /** 播放取流等路径顺手拿到的封面，也可以塞进来，之后列表补全直接命中。 */
    fun remember(key: String, url: String?) {
        if (!url.isNullOrBlank()) cache[key] = url
    }

    suspend fun fill(
        songs: List<OnlineSong>,
        cacheKey: (OnlineSong) -> String?,
        fetch: suspend (OnlineSong) -> String?,
    ): List<OnlineSong> {
        if (songs.isEmpty()) return songs
        // 全部都有封面时直接返回，连协程都不开。
        if (songs.all { !it.album?.coverUrl.isNullOrBlank() }) return songs

        val gate = Semaphore(MAX_PARALLEL)
        return coroutineScope {
            songs.map { song -> async { fillOne(song, cacheKey, fetch, gate) } }.awaitAll()
        }
    }

    private suspend fun fillOne(
        song: OnlineSong,
        cacheKey: (OnlineSong) -> String?,
        fetch: suspend (OnlineSong) -> String?,
        gate: Semaphore,
    ): OnlineSong {
        if (!song.album?.coverUrl.isNullOrBlank()) return song

        val key = cacheKey(song)
        if (key != null) {
            cache[key]?.let { return song.withCover(it) }
        }

        val url = try {
            gate.withPermit { withTimeout(PER_SONG_TIMEOUT_MS) { fetch(song) } }
        } catch (error: Throwable) {
            // 超时 / 取消 / 网络错误：都按「这首没有封面」处理，不影响其余。
            null
        }
        if (url.isNullOrBlank()) return song

        if (key != null) cache[key] = url
        return song.withCover(url)
    }

    private fun OnlineSong.withCover(url: String): OnlineSong {
        val current = album
        return copy(
            album = when {
                current == null -> OnlineAlbum(name = "", coverUrl = url)
                current.coverUrl.isNullOrBlank() -> current.copy(coverUrl = url)
                else -> current
            },
        )
    }
}
