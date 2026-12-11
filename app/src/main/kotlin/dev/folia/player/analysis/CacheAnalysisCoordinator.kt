package dev.folia.player.analysis

import dev.folia.data.analysis.BeatAnalysisRequest
import dev.folia.data.analysis.FeatureAnalysisScheduler
import dev.folia.data.online.EncryptedAudioCache
import dev.folia.player.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 把「缓存下完了」和「该分析这首了」连起来。
 *
 * 单独一个对象而不是写在 `FoliaApplication.onCreate` 里，是为了让这条链路
 * 有明确的**生命周期**与**注入边界**：Application 只负责在启动时 `start()` 一次，
 * 具体怎么订阅、投给谁都在这里。
 *
 * 为什么不在应用作用域里直接跑分析：轻量分析要解码整首歌，CPU 占用可达数秒；
 * 放在前台进程里会和播放抢资源，且 App 被杀后中断、下次不会自动续上。
 * 交给 WorkManager 才有「进程重启后仍会执行」的保证。
 */
@Singleton
class CacheAnalysisCoordinator @Inject constructor(
    private val cache: EncryptedAudioCache,
    private val scheduler: FeatureAnalysisScheduler,
    @ApplicationScope private val scope: CoroutineScope,
) {

    /**
     * 幂等：Application 只调一次。重复调用会多一个订阅者，
     * 但事件与任务本身都幂等（订阅端 `KEEP` 去重、Worker 先查状态）。
     */
    fun start() {
        scope.launch {
            cache.storedAudio.collect { ready ->
                // 逐条隔离：某一条投递失败（WorkManager 尚未就绪 / 单首参数异常）不能让
                // collect 协程整体崩掉——崩掉之后这个进程就再也收不到缓存事件了。
                runCatching { scheduler.enqueueLightweight(ready.trackId, ready.fileName) }
                // 重型任务也一起投：它带 Wi-Fi 约束，不会立刻跑，
                // 但需要提前排进队列——否则用户拔掉 Wi-Fi 的瞬间就再也不会被安排。
                runCatching { scheduler.enqueueHeavy(ready.trackId, ready.fileName) }
                // 节拍独立投递：没有网络约束，Wi-Fi 没连上也能先把拍点算出来。
                runCatching { scheduler.enqueueBeat(BeatAnalysisRequest(ready.trackId, fileName = ready.fileName)) }
            }
        }
        scope.launch { scanExisting() }
    }

    /**
     * 补偿扫描：把**此前已经下载好、但从未分析过**的缓存补上。
     *
     * 为什么必须有：`storedAudio` 只在下载完成的那一刻发事件。进程重启、
     * 用户清过分析数据、或者「本版本之前就已缓存」的歌，都收不到那个事件，
     * 不扫的话它们永远不会被分析。
     *
     * 三处刻意的设计：
     *  - **延迟启动**：等 `onCreate` 之后几秒再跑，不和冷启动抢磁盘 IO；
     *  - **先查库再投递**：`needsAnalysis` 在 Worker 里还会再判一次，
     *    这里不做（扫描时逐首查库反而更慢），交给 Worker 快速跳过；
     *  - **不阻塞**：投完就结束。几百首的任务由 WorkManager 自己排队，
     *    受电量约束限制，不会在用户开屏时一起冲上来。
     */
    private suspend fun scanExisting(delayMs: Long = STARTUP_SCAN_DELAY_MS) {
        if (delayMs > 0L) delay(delayMs)
        val pending = withContext(Dispatchers.IO) {
            runCatching { cache.cachedAudioIndex() }.getOrDefault(emptyList())
        }
        if (pending.isEmpty()) return
        pending.forEach { item ->
            // 单次投递失败（WorkManager 未初始化等）不该让后面的全部放弃。
            runCatching { scheduler.enqueueLightweight(item.trackId, item.fileName) }
            runCatching { scheduler.enqueueHeavy(item.trackId, item.fileName) }
            runCatching { scheduler.enqueueBeat(BeatAnalysisRequest(item.trackId, fileName = item.fileName)) }
        }
    }

    /**
     * 用户清空分析数据后调用：立刻把「已缓存但已没分析」的歌重新排队。
     *
     * 不调它的话，[scanExisting] 只在冷启动跑一次——用户在设置页清完数据、
     * 不重启就继续听，所有歌都会一直停在「未分析」，过渡永久退化为固定时长，
     * 用户会以为清除功能把分析弄坏了。这里不延迟：用户刚做完一个明确的操作，
     * 立刻开始重排才是对的。
     */
    fun rescan() {
        scope.launch { scanExisting(delayMs = 0L) }
    }

    private companion object {
        /** 5 秒：足够让冷启动的首页、封面、媒体库查询先跑完。 */
        const val STARTUP_SCAN_DELAY_MS = 5_000L
    }
}
