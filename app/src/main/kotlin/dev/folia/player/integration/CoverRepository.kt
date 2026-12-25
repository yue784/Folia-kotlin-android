package dev.folia.player.integration

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap

/**
 * 封面读取/缓存的**唯一**共享入口（D4）。
 *
 * 为什么是 `object` 而不是 Hilt 注入的类：Composable 不能直接 Hilt 注入，而头像、探索页、
 * 歌单选择器等只有远端 URL 的封面又拿不到 `loadCover(albumId, size)` 参数。把缓存放在
 * 进程级单例里，DI 注入的 [AppCoverLoader] 和 UI 直读的 [CoverRepository.load] 落在**同一份**
 * 缓存、同一套 in-flight 去重与失败集合上。本地封面通道（MediaStore → [LocalCoverStore]
 * 识别回落）由 [AppCoverLoader] 在 Hilt 构造时通过 [installLocalSource] 装进来
 * （它依赖只有 Hilt 图里才有的 OnlineMusicFacade）。全工程只此一份位图内存缓存。
 *
 * 统一读取语义：
 * - [load] 的 `url` 非空 → 远端；
 * - `albumId` 是 [OnlineCoverStore] 的合成 id → 查 URL → 远端；
 * - 其余 → 本地专辑（MediaStore → 内嵌 / 同目录 / 在线严格匹配的本地识别）。
 *
 * 缓存 key 同时带**来源**与**尺寸**：`url:<url>@<sizePx>` / `album:<albumId>@<sizePx>`。
 * 同一张图同一尺寸只缓存一份；首页卡 / 集合墙按 URL 取、队列 / 详情按合成 id（解析回 URL）取，
 * 最终都落到 `url:<url>@…` 同一个 key，不会重复请求、重复缓存。
 *
 * - in-flight 去重：同一 key 同时只有一个真正取图的协程，其它调用方 await 同一个结果；
 *   取图跑在独立 scope 里，单个调用方取消不会打断其它等待者。
 * - 失败集合：取图返回 null / 抛异常时记入 [failed]，[FAILURE_TTL_MS] 内不再重复请求，
 *   避免列表/墙对同一张坏图反复打网络；TTL 过后允许重试，避免一次网络抖动把某张封面在
 *   进程内永久钉死（墙上的占位与停止旋转由 `HexCoverCache` 的 UI 状态负责）。
 * - 容量按**字节**算，沿用原 MediaStore 通道的「堆 1/8，夹在 8~40MB」策略；它取代了原先
 *   RemoteCoverLoader(24MB) + MediaStoreCoverLoader(1/8 堆) + LocalCoverStore(16MB) 三份内存缓存。
 */
object CoverRepository {

    /** 失败后多久允许重试（同一来源 + 尺寸）。 */
    private const val FAILURE_TTL_MS = 60_000L

    /** 失败集合上限：避免长时间浏览大量不同封面 / 坏链后只增不减。 */
    private const val FAILED_MAX_ENTRIES = 256

    /** 全工程唯一一份位图 LRU（按字节计）。 */
    private val cache = object : LruCache<String, Bitmap>(cacheBudgetBytes()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** in-flight 去重：同一个缓存 key 只有一个真正取图的协程。 */
    private val inflight = ConcurrentHashMap<String, Deferred<Bitmap?>>()

    /** 失败集合（key → 失败时刻）。 */
    private val failed = ConcurrentHashMap<String, Long>()

    /** 取图用的进程级作用域：调用方取消不应打断其它等待同一封面的调用方。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 本地封面通道；由 [AppCoverLoader] 构造时装入（见 [installLocalSource]）。 */
    @Volatile
    private var localSource: (suspend (Long, Int) -> Bitmap?)? = null

    /**
     * 装入本地封面通道。只该由 Hilt 绑定的 [AppCoverLoader] 调用一次。
     * 本地通道尚未装入时 [load] 对本地专辑返回 null 且**不记失败**（装入后可重试）。
     */
    fun installLocalSource(source: suspend (Long, Int) -> Bitmap?) {
        localSource = source
    }

    /** 只按专辑 id 读取（本地专辑 id 或 [OnlineCoverStore] 合成 id）。 */
    suspend fun load(albumId: Long, sizePx: Int): Bitmap? = load(albumId, null, sizePx)

    /** 只按远端 URL 读取（头像、在线歌单/专辑、探索页等只有 URL 的封面）。 */
    suspend fun loadUrl(url: String, sizePx: Int): Bitmap? = load(-1L, url, sizePx)

    /**
     * 统一读取语义：`url` 非空走远端；否则合成 id 走远端、普通专辑 id 走本地。
     * 远端与本地共用同一份缓存/去重/失败集合，调用方不需要再自己判来源。
     */
    suspend fun load(albumId: Long, url: String?, sizePx: Int): Bitmap? {
        if (sizePx <= 0) return null
        val remoteUrl = url?.takeIf { it.isNotBlank() } ?: remoteUrlFor(albumId)
        // 合成 id 查不到 URL（进程重启 / 未登记）就是没有封面，不要误查本地专辑。
        if (remoteUrl == null && (albumId < 0 || OnlineCoverStore.isSynthetic(albumId))) return null
        // 本地通道还没装好（极早的调用 / 预览）：这是「暂时不能取」，不是「取不到」。
        if (remoteUrl == null && localSource == null) return null

        val key = cacheKey(remoteUrl, albumId, sizePx)
        cache.get(key)?.let { return it }
        if (isRecentFailure(key)) return null

        while (true) {
            cache.get(key)?.let { return it }
            if (isRecentFailure(key)) return null

            val running = inflight[key]
            if (running != null) {
                val result = awaitOrNull(running)
                if (result != null) return result
                // 别人刚失败/取消：再看缓存与失败集合，必要时重新发起一次。
                continue
            }

            val deferred = scope.async(start = CoroutineStart.LAZY) {
                fetchAndStore(key, albumId, remoteUrl, sizePx)
            }
            val prior = inflight.putIfAbsent(key, deferred)
            if (prior != null) {
                deferred.cancel()
                continue
            }
            // 由取图协程自己清理 in-flight 表：即使等待方被取消，其它等待者仍能共享这次请求。
            deferred.invokeOnCompletion { inflight.remove(key, deferred) }
            deferred.start()
            return deferred.await()
        }
    }

    private suspend fun fetchAndStore(key: String, albumId: Long, remoteUrl: String?, sizePx: Int): Bitmap? {
        val bitmap = try {
            if (remoteUrl != null) {
                RemoteCoverLoader.fetch(remoteUrl, sizePx)
            } else {
                localSource?.invoke(albumId, sizePx)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        if (bitmap != null) {
            cache.put(key, bitmap)
            failed.remove(key)
        } else {
            val now = System.currentTimeMillis()
            failed[key] = now
            if (failed.size > FAILED_MAX_ENTRIES) pruneFailures(now)
        }
        return bitmap
    }

    /** 先清过期项；仍超上限就按失败时间从旧到新淘汰（只在超过上限时触发，不是热路径）。 */
    private fun pruneFailures(now: Long) {
        val cutoff = now - FAILURE_TTL_MS
        val iterator = failed.entries.iterator()
        while (iterator.hasNext()) {
            if (iterator.next().value < cutoff) iterator.remove()
        }
        if (failed.size <= FAILED_MAX_ENTRIES) return
        val oldest = failed.entries.sortedBy { it.value }
        for (entry in oldest) {
            if (failed.size <= FAILED_MAX_ENTRIES) break
            failed.remove(entry.key, entry.value)
        }
    }

    private suspend fun awaitOrNull(deferred: Deferred<Bitmap?>): Bitmap? = try {
        deferred.await()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    }

    private fun remoteUrlFor(albumId: Long): String? =
        if (OnlineCoverStore.isSynthetic(albumId)) OnlineCoverStore.urlFor(albumId) else null

    private fun cacheKey(remoteUrl: String?, albumId: Long, sizePx: Int): String =
        if (remoteUrl != null) "url:$remoteUrl@$sizePx" else "album:$albumId@$sizePx"

    private fun isRecentFailure(key: String): Boolean {
        val at = failed[key] ?: return false
        if (System.currentTimeMillis() - at < FAILURE_TTL_MS) return true
        failed.remove(key, at)
        return false
    }

    /** 取堆的 1/8，夹在 8~40MB 之间（与原 MediaStore 通道同一策略）。 */
    private fun cacheBudgetBytes(): Int {
        val eighth = Runtime.getRuntime().maxMemory() / 8
        return eighth.coerceIn(8L * 1024 * 1024, 40L * 1024 * 1024).toInt()
    }
}
