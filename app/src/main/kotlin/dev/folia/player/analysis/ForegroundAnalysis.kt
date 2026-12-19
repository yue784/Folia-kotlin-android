package dev.folia.player.analysis

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.folia.data.analysis.AudioPcmDecoder
import dev.folia.data.analysis.BeatAnalysisRunner
import dev.folia.data.analysis.BeatOnnxRunner
import dev.folia.data.analysis.FoliaFeatureDatabase
import dev.folia.data.analysis.HeavyAnalysisRunner
import dev.folia.data.analysis.LightweightAnalysisRunner
import dev.folia.data.analysis.RoomAudioFeatureRepository
import dev.folia.data.analysis.ScnetSeparator
import dev.folia.data.online.EncryptedAudioCache
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.MelFrontend
import dev.folia.domain.analysis.TrackMeta
import dev.folia.domain.lyrics.beatfx.SmartBeatMode
import dev.folia.domain.lyrics.beatfx.SmartBeatSettings
import dev.folia.domain.repository.SettingsRepository
import dev.folia.player.di.ApplicationScope
import dev.folia.player.integration.RunLog
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** 分析流水线的阶段，用来把「卡在哪一步」直接显示出来。 */
enum class AnalysisStage {
    /** 空闲：没有排队任务。 */
    IDLE,

    /** 正在把 ONNX 模型落盘 / 建 session（首次启动最慢，几十秒都可能）。 */
    LOADING_MODEL,

    /** 正在解密 + 解码成 PCM。 */
    DECODING,

    /** PCM 已就绪，正在做 mel + 逐窗推理。 */
    INFERRING,
}

/** 「进程内即时分析」的进度快照，供设置页展示，让「分析有没有在跑」一眼可见。 */
data class ForegroundAnalysisState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val stage: AnalysisStage = AnalysisStage.IDLE,
    /** 正在处理哪一首（标题或 trackId），null 表示没有。 */
    val current: String? = null,
    /** 最近一次失败的原因（模型加载失败 / 解码停滞 / 超时等），null 表示没有失败。 */
    val lastError: String? = null,
) {
    val idle: Boolean get() = !running && done >= total
}

/**
 * 进程内的即时分析器：**不经过 WorkManager**，只要进程活着就直接分析。
 *
 * ## 为什么必须有这一层
 *
 * 之前轻量 / 节拍全交给 WorkManager 后台任务。WorkManager 在国产 ROM（华为、小米、
 * OPPO、vivo 等）以及系统省电模式下会被**长期延后甚至不执行**——而缓存下载走的是
 * 前台进程里的协程，于是出现「歌缓存下来了、分析数据一行都没有」：设置页永远是「暂无」，
 * 智能过渡永远退化成固定时长。日志里连一句失败都没有，因为任务根本没被唤醒。
 *
 * 所以这里把「分析」提到进程内做：用户正在听歌 = 进程活着 = 分析立刻发生。
 * WorkManager 仍然保留，作为**跨进程重启后的兜底**（`CacheAnalysisCoordinator`）。
 *
 * ## 只做轻量 + 节拍，不做 SCNet 分离
 *
 * 轻量（BPM / 静音 / VAD）是流式解码，内存只有几 MB；节拍要整轨 PCM，但对 5 分钟的歌
 * 也就几十 MB，且**串行、逐首、每首之间让出 CPU**，不会和播放抢资源。
 * SCNet 四轨分离动辄几分钟满载 CPU，仍然只交给带 Wi-Fi 约束的后台任务。
 *
 * ## 与后台 Worker 的协作
 *
 * 两边都靠库里的状态判断是否值得跑（`needsAnalysis` / `needsBeat` / `claimBeat`）：
 * 前台先跑完，后台醒来看到 COMPLETED 直接退出；反之亦然。不会重复解码整首歌。
 *
 * ## 为什么每首都有硬超时
 *
 * 单个音频可能让解码器进入无输出的僵死状态（文件尾截断、容器时长与码流不符、
 * 厂商解码器对特定帧的死锁）。没有超时的话，消费者协程会永远卡在那一首里：
 * `running` 一直是 true、`done` 一直是 0，队列再也不前进，而且**没有任何报错**——
 * 用户看到的就是「分析中 0/6」永远不动。这里给每首一个上限，超时就记失败、
 * 放弃这一首继续下一首，保证队列永远能往前推。
 */
@Singleton
class ForegroundAnalysis @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cache: EncryptedAudioCache,
    db: FoliaFeatureDatabase,
    private val settings: SettingsRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {

    private val repository = RoomAudioFeatureRepository(db.profiles())
    private val decoder = AudioPcmDecoder(File(context.cacheDir, TEMP_DIR))

    /** 串行执行：同时解码两首会把 CPU 和内存都推满，正在播放的歌直接卡住。 */
    private val mutex = Mutex()

    /** 同一文件在队列里只保留一份：缓存事件、首播触发、启动扫描会重复投递同一首。 */
    private val queued = ConcurrentHashMap.newKeySet<String>()

    /** 重型分离（鼓点）队列：与轻量/节拍分开，几分钟的推理不挡住下一首的过渡分析。 */
    private val heavyQueued = ConcurrentHashMap.newKeySet<String>()
    private val heavyQueue = Channel<Work>(Channel.UNLIMITED)
    private val heavyMutex = Mutex()

    /** 最近一次播放请求：用户把智能动感切到「开启」时，立刻给当前这首补算鼓点。 */
    @Volatile
    private var lastPlayback: Work? = null

    /** 智能动感模式是否为「开启」（只有开启才新触发重型分析；只用已分析不触发）。 */
    @Volatile
    private var smartBeatOn = false

    private val _state = MutableStateFlow(ForegroundAnalysisState())
    val state: StateFlow<ForegroundAnalysisState> = _state.asStateFlow()

    @Volatile
    private var started = false

    /** mel 滤波器与 ORT 会话是重资源，进程内只建一次；模型按需加载（warmUp）。 */
    private val melFrontend: MelFrontend by lazy { MelFrontend(readMelFilter()) }
    private val onnx: BeatOnnxRunner by lazy { BeatOnnxRunner(context) }

    /** 模型加载失败结论只记一次：避免每首都去重复尝试一个已知坏掉的模型。 */
    @Volatile
    private var modelError: String? = null

    /**
     * 是否启用节拍模型（设置里的开关，默认关）。
     *
     * 关掉时整条模型链都不碰：不预热、不落盘 21 MB 模型、不整轨解码。
     * 轻量与段落分析照常跑——它们只流式解码，代价小，且是视效/过渡的兜底输入。
     */
    @Volatile
    private var modelEnabled = false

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
                val work = Work(ready.trackId, ready.fileName)
                offer(work)
                // 下载完成时如果智能动感是「开启」，进程内直接补算鼓点，不等 WorkManager。
                if (smartBeatOn) offerHeavy(work)
            }
        }
        // 设置是「热」的：用户拨开关后，下一次投递就按新语义走，不必重启进程。
        scope.launch {
            settings.values.collect { values ->
                modelEnabled = values[BEAT_MODEL_KEY]?.toBoolean() == true
                val beat = SmartBeatSettings.fromSettings(values)
                val active = beat.mode == SmartBeatMode.ON
                if (active != smartBeatOn) {
                    smartBeatOn = active
                    RunLog.i(TAG_RUN, "智能动感模式：${beat.mode.key}")
                }
                if (active) lastPlayback?.let { offerHeavy(it) }
            }
        }
        scope.launch {
            // 上一进程被杀留下的 PROCESSING 重型条目在冷启动时不可能还在跑，立刻退回 PENDING。
            runCatching { repository.resetProcessingHeavy() }
                .onSuccess { if (it > 0) RunLog.i(TAG_RUN, "回收残留重型任务 $it 条") }
            delay(STARTUP_SCAN_DELAY_MS)
            requeueAfterRuntimeChange()
            scanCached()
        }
        // 后台预热模型：这是「第一首」最慢的一步（落盘 + 建 session）。提前做好，
        // 真正分析时就不会让用户盯着「加载模型」等几十秒。失败也只在日志里记一笔，
        // 真正失败结论由 runBeat 里第一次 warmUp 记录（这里不抢）。
        scope.launch {
            delay(MODEL_WARMUP_DELAY_MS)
            if (!modelEnabled) {
                Log.i(TAG, "节拍模型已关闭（设置 → 播放页），跳过预热")
                return@launch
            }
            runCatching { onnx.ensureLoaded() }
                .onFailure { Log.w(TAG, "模型预热失败（将在分析时重试）", it) }
        }
        scope.launch { consume() }
        scope.launch { consumeHeavy() }
    }

    /** 用户点「立即分析」：立刻把磁盘上所有已缓存曲目排进队列，不等启动延迟。 */
    fun analyzeAllCached() {
        scope.launch { scanCached() }
    }

    /**
     * 播放页当前曲目进入分析：轻量/节拍走原队列；重型（鼓点）只在智能动感「开启」时
     * 进程内立即补算——国产 ROM 上 WorkManager 的重型任务经常长期不唤醒，只靠它的话
     * 时计「仿真鼓面」永远没有鼓点数据。
     */
    fun offerPlayback(
        trackId: String,
        fileName: String?,
        uri: String?,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ) {
        if (fileName == null && uri == null) return
        val work = Work(trackId, fileName, uri, title, artist, album, durationMs)
        lastPlayback = work
        if (fileName != null) offer(work)
        if (smartBeatOn) offerHeavy(work)
    }

    /**
     * APK 更新（= 换了模型 / ORT / 预处理）后，把历史 FAILED 的节拍条目退回 PENDING。
     *
     * 失败原因里有一类是**环境性**的：运行库缺算子、模型文件损坏、内存策略过于激进。
     * 这类失败在旧版本里被判成「这首歌就是算不出拍点」，状态落到 FAILED 就再也不会被
     * 重试；用户更新到修好的版本后，设置页还是「7 首失败」，看起来像是修复没起作用。
     * 用 `lastUpdateTime` 做标记：每次安装/更新只重排一次，不会变成每次都白算一遍。
     */
    private suspend fun requeueAfterRuntimeChange() {
        val marker = File(context.filesDir, RUNTIME_MARKER)
        val current = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.lastUpdateTime}:${info.versionName}"
        }.getOrNull() ?: return
        val previous = runCatching { marker.readText() }.getOrNull()
        if (previous == current) return
        val n = runCatching { repository.requeueFailedBeats() }.getOrDefault(0)
        if (n > 0) Log.i(TAG, "运行环境已更新，重排 $n 首失败的节拍分析")
        runCatching { marker.writeText(current) }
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

    private fun offer(work: Work) {
        if (!queued.add(work.trackId)) return
        if (queue.trySend(work).isFailure) queued.remove(work.trackId)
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
                    val beatOk = withTimeout(TRACK_TIMEOUT_MS) {
                        analyze(work)
                    }
                    _state.value = _state.value.copy(
                        done = _state.value.done + 1,
                        // 只有这首歌真的算出了拍点才清掉上一条失败原因。
                        // 之前是无条件清空：runBeat 内部「模型加载失败 / 解码失败」都是
                        // 不抛异常的正常返回，紧随其后的清空会把唯一的线索抹掉，
                        // 用户看到的就只剩「7 首失败」四个字。
                        lastError = if (beatOk) null else _state.value.lastError,
                    )
                } catch (e: TimeoutCancellationException) {
                    // 超时是「这一首有问题」，不是「整个分析器坏了」：记一笔、继续下一首。
                    timedOut = true
                    Log.e(TAG, "分析超时（${TRACK_TIMEOUT_MS / 1000}s）${work.trackId}", e)
                    _state.value = _state.value.copy(
                        lastError = "${work.trackId}：解码/推理超过 ${TRACK_TIMEOUT_MS / 1000}s 未完成",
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

    /**
     * 处理一首：轻量先跑（快、代价低），节拍后跑。
     *
     * @return 节拍这一层是否拿到了可用结果。false 时调用方保留 [ForegroundAnalysisState.lastError]，
     *   否则「失败原因」会被下一次成功覆盖成空。
     */
    private suspend fun analyze(work: Work): Boolean {
        decoder.purgeTemp()
        // 本地 content:// 曲目：轻量/节拍仍由 WorkManager 链路处理；这里只负责重型鼓点。
        val fileName = work.fileName ?: return true

        // ① 轻量：流式解码，BPM / 首尾静音 / VAD / 段落很快就能用，优先跑。
        _state.value = _state.value.copy(stage = AnalysisStage.DECODING)
        val light = LightweightAnalysisRunner(cache, repository, decoder)
        if (light.needsAnalysis(work.trackId)) {
            val ok = light.analyze(work.trackId, fileName) != null
            Log.i(TAG, "轻量 ${work.trackId} -> ${if (ok) "OK" else "无结果"}")
        } else if (light.needsSections(work.trackId)) {
            // 从旧版本升级上来的曲目：dsp 早就 COMPLETED，但没有段落。
            // 走单独的补算入口，避免重写 dsp 把模型拍点冲掉。
            val ok = light.analyzeSections(work.trackId, fileName)
            Log.i(TAG, "段落补算 ${work.trackId} -> ${if (ok) "OK" else "无结果"}")
        }

        // ② 节拍：整轨解码 + ONNX 推理，是智能过渡真正用来对拍的一层。
        // 开关关掉时这一层整段不跑：轻量追踪器已经给了 BPM，视效走 FFT 兜底。
        if (!modelEnabled) {
            _state.value = _state.value.copy(stage = AnalysisStage.IDLE)
            return true
        }
        return runBeat(work.trackId, fileName)
    }

    private fun offerHeavy(work: Work) {
        if (work.fileName == null && work.uri == null) return
        // 在线占位地址不是音频文件；没有加密缓存时投进去只会得到「解码失败或音频为空」。
        if (work.fileName == null && work.uri?.startsWith("folia-online://") == true) return
        if (!heavyQueued.add(work.trackId)) return
        if (heavyQueue.trySend(work).isFailure) heavyQueued.remove(work.trackId)
    }

    private suspend fun consumeHeavy() {
        for (work in heavyQueue) {
            heavyMutex.withLock {
                try {
                    runHeavy(work)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "重型分析失败 ${work.trackId}", e)
                    RunLog.w(TAG_RUN, "鼓点异常 ${work.trackId.take(24)}：${e.message ?: e.javaClass.simpleName}")
                } finally {
                    heavyQueued.remove(work.trackId)
                }
            }
        }
    }

    /**
     * 单首重型分离。状态机由 [HeavyAnalysisRunner] 负责（抢占 / 完成 / 失败 / 取消退回），
     * 这里只负责资源生命周期与日志。超时取消时 Runner 会在 NonCancellable 里把条目退回 PENDING，
     * 下次播放 / 开启智能动感还能重来。
     */
    private suspend fun runHeavy(work: Work) {
        if (!smartBeatOn) return
        val profile = runCatching { repository.get(work.trackId) }.getOrNull()
        if (profile?.heavy?.status == AnalysisStatus.COMPLETED) return
        // 环境性失败（OOM / 解码失败）重试两次就够，别每次切歌都再喂一次 62MB 张量。
        if ((profile?.heavy?.attempts ?: 0) >= HEAVY_MAX_ATTEMPTS) {
            RunLog.i(TAG_RUN, "鼓点跳过 ${work.trackId.take(24)}：失败已达上限")
            return
        }
        if (!HeavyAnalysisRunner.hasEnoughHeap()) {
            RunLog.i(
                TAG_RUN,
                "鼓点跳过 ${work.trackId.take(24)}：内存不足（可用 ${HeavyAnalysisRunner.availableHeapBytes() / (1024 * 1024)} MB）",
            )
            return
        }

        val heavyDecoder = AudioPcmDecoder(File(context.cacheDir, HEAVY_TEMP_DIR))
        heavyDecoder.purgeTemp()
        val runner = HeavyAnalysisRunner(
            context = context,
            cache = cache,
            repository = repository,
            decoder = heavyDecoder,
            separator = ScnetSeparator(context.assets),
        )
        try {
            RunLog.i(TAG_RUN, "鼓点开始 ${work.trackId.take(24)}")
            val outcome = withTimeout(HEAVY_TIMEOUT_MS) {
                runner.analyze(work.trackId, work.fileName, work.uri, work.meta)
            }
            when (outcome) {
                is HeavyAnalysisRunner.Outcome.Done ->
                    RunLog.i(TAG_RUN, "鼓点完成 ${work.trackId.take(24)}：${outcome.drumHits} 个 / ${outcome.segments} 段")
                is HeavyAnalysisRunner.Outcome.Failed ->
                    RunLog.w(TAG_RUN, "鼓点失败 ${work.trackId.take(24)}：${outcome.reason}")
                HeavyAnalysisRunner.Outcome.Skipped ->
                    RunLog.i(TAG_RUN, "鼓点跳过 ${work.trackId.take(24)}")
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "重型分析超时（${HEAVY_TIMEOUT_MS / 1000}s）${work.trackId}")
            RunLog.w(TAG_RUN, "鼓点超时 ${work.trackId.take(24)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "重型分析异常 ${work.trackId}", e)
            RunLog.w(TAG_RUN, "鼓点异常 ${work.trackId.take(24)}：${e.message ?: e.javaClass.simpleName}")
        } finally {
            runCatching { runner.close() }
            runCatching { heavyDecoder.purgeTemp() }
        }
    }

    /** 把失败原因写进状态：设置页直接展示，不必连电脑抓 logcat。 */
    private fun noteFailure(trackId: String, reason: String) {
        _state.value = _state.value.copy(lastError = "$trackId：$reason")
    }

    /** @return 是否已拿到可用的节拍结果（含「本来就已完成、无需再算」）。 */
    private suspend fun runBeat(trackId: String, fileName: String): Boolean {
        // 先建骨架：needsBeat / claimBeat 都是 UPDATE，没有行就更新 0 行。
        if (repository.get(trackId) == null) {
            repository.ensure(TrackMeta(trackId, "", "", "", 0L))
        }
        if (!repository.needsBeat(trackId)) return true
        if (!repository.claimBeat(trackId)) return true

        val runner = BeatAnalysisRunner(repository, onnx, melFrontend)
        try {
            // 模型加载失败是「全局性」结论：记一次就够了，不必每首都重试。
            val known = modelError
            if (known != null) {
                repository.markBeatFailed(trackId)
                noteFailure(trackId, "模型不可用：$known")
                Log.w(TAG, "节拍跳过 $trackId：模型不可用（$known）")
                return false
            }
            _state.value = _state.value.copy(stage = AnalysisStage.LOADING_MODEL)
            // 先把模型加载起来：加载失败（算子缺失 / 文件损坏）就别浪费一次整轨解码。
            try {
                runner.warmUp()
            } catch (e: Exception) {
                modelError = e.message ?: e::class.java.simpleName
                repository.markBeatFailed(trackId)
                noteFailure(trackId, "模型加载失败：${e.message ?: e::class.java.simpleName}")
                throw e
            }

            val encrypted = cache.cachedFile(fileName)
            val key = cache.cipherFor(fileName)
            if (encrypted == null || key == null) {
                repository.releaseBeat(trackId)
                noteFailure(trackId, "缓存文件或密钥不可用（$fileName）")
                Log.w(TAG, "节拍跳过 $trackId：缓存文件不可用（$fileName）")
                return false
            }

            _state.value = _state.value.copy(stage = AnalysisStage.DECODING)
            val pcm = decoder.decodeAll(encrypted, key, MAX_SAMPLES)
            if (pcm == null || pcm.first.isEmpty()) {
                repository.markBeatFailed(trackId)
                noteFailure(trackId, "解码失败或空音频（$fileName）")
                Log.w(TAG, "节拍跳过 $trackId：解码失败或空音频")
                return false
            }

            _state.value = _state.value.copy(stage = AnalysisStage.INFERRING)
            val outcome = runner.analyze(trackId, pcm.first, pcm.second)
            return when (outcome) {
                is BeatAnalysisRunner.Outcome.Success -> {
                    Log.i(TAG, "节拍 $trackId OK（${outcome.windows} 窗口）")
                    true
                }

                is BeatAnalysisRunner.Outcome.Failed -> {
                    if (outcome.retryable) repository.releaseBeat(trackId)
                    else repository.markBeatFailed(trackId)
                    noteFailure(trackId, outcome.reason)
                    Log.w(TAG, "节拍失败 $trackId：${outcome.reason}")
                    false
                }
            }
        } catch (e: CancellationException) {
            // 超时/取消时协程已是取消态，普通 suspend 调用（如 Room 的 releaseBeat）
            // 会立刻再抛 CancellationException 而什么都不做，导致这首的 beatStatus
            // 卡在 PROCESSING、以后**永远不会**再被分析。用 NonCancellable 保证清理落库。
            withContext(NonCancellable) { runCatching { repository.releaseBeat(trackId) } }
            throw e
        } catch (e: Exception) {
            runCatching { repository.releaseBeat(trackId) }
            throw e
        }
    }

    /** assets 里的 mel 矩阵是小端 float32（numpy `tofile` 导出），按小端显式读。 */
    private fun readMelFilter(): FloatArray {
        val bytes = context.assets.open(MEL_ASSET).use { it.readBytes() }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4).also { buffer.asFloatBuffer().get(it) }
    }

    private data class Work(
        val trackId: String,
        val fileName: String? = null,
        val uri: String? = null,
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val durationMs: Long = 0L,
    ) {
        val meta: TrackMeta get() = TrackMeta(trackId, title, artist, album, durationMs)
    }

    private companion object {
        const val TAG = "FoliaAnalysis"
        const val TAG_RUN = "Analysis"
        const val TEMP_DIR = "analysis-tmp"
        const val HEAVY_TEMP_DIR = "heavy-tmp"
        const val MEL_ASSET = "beat_mel_fb.bin"

        /** 设置键：节拍模型开关（SettingsSchema 里的 `beat_model_enabled`）。 */
        const val BEAT_MODEL_KEY = "beat_model_enabled"

        /** 记录「上次分析用的运行环境」，用来判断是否需要重排历史失败条目。 */
        const val RUNTIME_MARKER = "analysis-runtime.txt"

        /** 6 秒：足够让冷启动的媒体库、封面、首帧渲染先跑完，别在开屏时抢 IO。 */
        const val STARTUP_SCAN_DELAY_MS = 6_000L

        /** 8 秒后预热模型：避开开屏最忙的一段，又能在用户点「立即分析」前就绪。 */
        const val MODEL_WARMUP_DELAY_MS = 8_000L

        /** 每首之间让出 300ms，给播放线程和 UI 留出 CPU。 */
        const val THROTTLE_MS = 300L

        /**
         * 单首硬上限。正常一首 3–6 分钟的歌，解码 + 推理在手机上通常 < 40s；
         * 给到 3 分钟是留足低端机余量，同时能及时放弃卡死的解码器。
         */
        const val TRACK_TIMEOUT_MS = 180_000L

        /** 20 分钟上限：与 BeatAnalysisWorker 一致，超长整轨解码会把进程内存推向危险。 */
        const val MAX_SAMPLES = 20 * 60 * 48_000

        /** 重型分离单首上限：3–6 分钟的歌通常 1–3 分钟算完，给 8 分钟留余量并及时释放。 */
        const val HEAVY_TIMEOUT_MS = 8 * 60_000L

        /** 与 WorkManager 的重型 Worker 一致：环境性失败最多再试两次。 */
        const val HEAVY_MAX_ATTEMPTS = 2
    }
}
