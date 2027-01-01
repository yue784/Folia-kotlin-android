package dev.folia.player.analysis

import android.content.Context
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.folia.data.analysis.AudioPcmDecoder
import dev.folia.data.analysis.FoliaFeatureDatabase
import dev.folia.data.analysis.LightweightAnalysisRunner
import dev.folia.data.analysis.RoomAudioFeatureRepository
import dev.folia.data.online.EncryptedAudioCache
import dev.folia.domain.analysis.TrackMeta
import dev.folia.player.di.ApplicationScope
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/** 分析流水线的阶段，用来把「卡在哪一步」直接显示出来。 */
enum class AnalysisStage {
    /** 空闲：没有排队任务。 */
    IDLE,

    /** 正在解密 + 解码成 PCM。 */
    DECODING,
}

/** 「进程内即时分析」的进度快照，供设置页展示，让「分析有没有在跑」一眼可见。 */
data class ForegroundAnalysisState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val stage: AnalysisStage = AnalysisStage.IDLE,
    /** 正在处理哪一首（标题或 trackId），null 表示没有。 */
    val current: String? = null,
    /** 最近一次失败的原因（解码停滞 / 超时等），null 表示没有失败。 */
    val lastError: String? = null,
) {
    val idle: Boolean get() = !running && done >= total
}

/**
 * 进程内的即时轻量分析器：**不经过 WorkManager**，只要进程活着就直接分析。
 *
 * WorkManager 在国产 ROM（华为、小米、OPPO、vivo 等）以及系统省电模式下会被长期延后
 * 甚至不执行；把轻量分析提到进程内做，用户正在听歌 = 进程活着 = 分析立刻发生。
 * WorkManager 仍然保留，作为跨进程重启后的兜底（[CacheAnalysisCoordinator]）。
 *
 * 只做流式解码的轻量分析（BPM / 拍网格 / 静音 / VAD / 响度 / 段落），内存只有几 MB；
 * 串行、逐首、每首之间让出 CPU，不会和播放抢资源。
 *
 * 两边都靠库里的状态判断是否值得跑（`needsAnalysis` / `needsSections`）：前台先跑完，
 * 后台醒来看到 COMPLETED 直接退出；反之亦然。不会重复解码整首歌。
 *
 * 每首都有硬超时：单个音频可能让解码器进入无输出的僵死状态，没有超时的话消费者协程
 * 会永远卡在那一首里且没有任何报错。
 */
@Singleton
class ForegroundAnalysis @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cache: EncryptedAudioCache,
    db: FoliaFeatureDatabase,
    @ApplicationScope private val scope: CoroutineScope,
) {

    private val repository = RoomAudioFeatureRepository(db.profiles())
    private val decoder = AudioPcmDecoder(File(context.cacheDir, TEMP_DIR))

    /** 串行执行：同时解码两首会把 CPU 和内存都推满，正在播放的歌直接卡住。 */
    private val mutex = Mutex()

    /** 同一文件在队列里只保留一份：缓存事件与启动扫描会重复投递同一首。 */
    private val queued = ConcurrentHashMap.newKeySet<String>()

    private val _state = MutableStateFlow(ForegroundAnalysisState())
    val state: StateFlow<ForegroundAnalysisState> = _state.asStateFlow()

    @Volatile
    private var started = false

    /**
     * 幂等启动。Application 在 `onCreate` 调一次：
     *  - 订阅「缓存完整落盘」，新下完的歌立刻分析；
     *  - 延迟补扫磁盘上已有的缓存（进程重启前下好的，收不到事件）；
     *  - 起一个消费者协程串行处理队列。
     */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            cache.storedAudio.collect { ready ->
                offer(Work(ready.trackId, ready.fileName))
            }
        }
        scope.launch {
            delay(STARTUP_SCAN_DELAY_MS)
            scanCached()
        }
        scope.launch { consume() }
    }

    /** 用户点「立即分析」：立刻把磁盘上所有已缓存曲目排进队列，不等启动延迟。 */
    fun analyzeAllCached() {
        scope.launch { scanCached() }
    }

    /** 播放到本地曲目（content:// / file://）时投递：不经过加密缓存，直接解码 URI。 */
    fun offerLocal(
        trackId: String,
        uri: String,
        title: String = "",
        artist: String = "",
        album: String = "",
        durationMs: Long = 0L,
    ) {
        if (offer(Work(trackId, uri = uri, title = title, artist = artist, album = album, durationMs = durationMs))) {
            _state.value = _state.value.copy(total = _state.value.total + 1)
        }
    }

    private suspend fun scanCached() {
        val items = runCatching { cache.cachedAudioIndex() }.getOrDefault(emptyList())
        if (items.isEmpty()) return
        // total 反映「这一轮要做多少」，用已排队 + 本轮新增估算，避免多次扫描重复累加。
        _state.value = _state.value.copy(
            total = maxOf(_state.value.total, _state.value.done + items.size),
        )
        items.forEach { offer(Work(it.trackId, it.fileName)) }
    }

    private fun offer(work: Work): Boolean {
        if (!queued.add(work.trackId)) return false
        if (queue.trySend(work).isFailure) {
            queued.remove(work.trackId)
            return false
        }
        return true
    }

    /** 无界队列：缓存事件可能在任意时刻到达，不能因为一时忙就丢弃请求。 */
    private val queue = Channel<Work>(Channel.UNLIMITED)

    private suspend fun consume() {
        for (work in queue) {
            mutex.withLock {
                _state.value = _state.value.copy(
                    running = true,
                    current = work.trackId,
                    stage = AnalysisStage.IDLE,
                )
                var timedOut = false
                try {
                    val ok = withTimeout(TRACK_TIMEOUT_MS) {
                        analyze(work)
                    }
                    _state.value = _state.value.copy(
                        done = _state.value.done + 1,
                        lastError = if (ok) null else _state.value.lastError,
                    )
                } catch (e: TimeoutCancellationException) {
                    // 超时是「这一首有问题」，不是「整个分析器坏了」：记一笔、继续下一首。
                    timedOut = true
                    Log.e(TAG, "分析超时（${TRACK_TIMEOUT_MS / 1000}s）${work.trackId}", e)
                    _state.value = _state.value.copy(
                        lastError = "${work.trackId}：解码超过 ${TRACK_TIMEOUT_MS / 1000}s 未完成",
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "分析失败 ${work.trackId}", e)
                    _state.value = _state.value.copy(
                        lastError = "${work.trackId}：${e.message ?: e::class.java.simpleName}",
                    )
                } finally {
                    queued.remove(work.trackId)
                    _state.value = _state.value.copy(
                        running = false,
                        current = null,
                        stage = AnalysisStage.IDLE,
                    )
                    // 超时/失败的那一首也要计入「已处理」，否则进度永远停在 0。
                    if (timedOut) {
                        _state.value = _state.value.copy(done = _state.value.done + 1)
                    }
                    // 每首之间喘口气：分析是「顺带变好」，绝不能把正在播放的歌卡出爆音。
                    delay(THROTTLE_MS)
                }
            }
        }
    }

    /** 处理一首：轻量流式解码（加密缓存或本地 URI）；失败不抛异常，返回 false 保留失败原因。 */
    private suspend fun analyze(work: Work): Boolean {
        val fileName = work.fileName
        val localUri = work.uri?.let { Uri.parse(it) }
        if (fileName == null && localUri == null) return true
        if (fileName != null) decoder.purgeTemp()

        _state.value = _state.value.copy(stage = AnalysisStage.DECODING)
        val light = LightweightAnalysisRunner(cache, repository, decoder)
        val meta = TrackMeta(
            trackId = work.trackId,
            title = work.title,
            artist = work.artist,
            album = work.album,
            durationMs = work.durationMs,
        )
        val ok = when {
            light.needsAnalysis(work.trackId) -> when {
                fileName != null -> light.analyze(work.trackId, fileName) != null
                localUri != null -> light.analyzeUri(context, work.trackId, localUri, meta) != null
                else -> true
            }
            light.needsSections(work.trackId) -> when {
                fileName != null -> light.analyzeSections(work.trackId, fileName)
                localUri != null -> light.analyzeSectionsUri(context, work.trackId, localUri)
                else -> false
            }
            else -> true
        }
        Log.i(TAG, "轻量 ${work.trackId} -> ${if (ok) "OK" else "无结果"}")
        return ok
    }

    private data class Work(
        val trackId: String,
        val fileName: String? = null,
        val uri: String? = null,
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val durationMs: Long = 0L,
    )

    private companion object {
        const val TAG = "FoliaAnalysis"
        const val TEMP_DIR = "analysis-tmp"

        /** 6 秒：足够让冷启动的媒体库、封面、首帧渲染先跑完，别在开屏时抢 IO。 */
        const val STARTUP_SCAN_DELAY_MS = 6_000L

        /** 每首之间让出 300ms，给播放线程和 UI 留出 CPU。 */
        const val THROTTLE_MS = 300L

        /** 单首硬上限：正常一首 3–6 分钟的歌流式解码 < 10s，给足低端机余量。 */
        const val TRACK_TIMEOUT_MS = 180_000L
    }
}
