package dev.folia.engine

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.FeatureSection
import dev.folia.domain.analysis.SilenceTrim
import dev.folia.domain.model.OutputRoute
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.TransitionConfig
import dev.folia.domain.model.Track
import dev.folia.domain.model.TrackTiming
import dev.folia.domain.repository.OnlineAudioCache
import dev.folia.domain.repository.OnlineAudioResolver
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.QueueController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PlayerController / QueueController 的 Media3 实现。
 *
 * 结构（P4 起）：这一层是**宿主**，不再直接持有播放逻辑。
 *  - [CrossfadeEngine]：两路 ExoPlayer + 两路 DSP，负责解码、缓冲、输出与交叉淡化；
 *  - [CrossfadePlayer]：包住引擎的稳定 `Player` 门面，只给 MediaSession 用；
 *  - 本类：把 domain 契约翻译成引擎动作，并把引擎的状态补上诊断字段后发布给 UI。
 *
 * 为什么不在「单实例」和「双实例」之间留分支：两条播放路径意味着两套边界行为
 * （曲末、暂停、随机、错误跳过各一份），迟早会分叉出「开了过渡就不对」的问题。
 * 双实例在过渡关闭时就是硬切，听感与单实例一致，所以只留一条路径。
 *
 * 线程模型：ExoPlayer 固定跑在主线程（`setLooper(mainLooper)`）。所有会改播放器状态的方法
 * 都经 [onMain] 收敛到主线程，避免从后台线程（例如 ToneSession 的 Default 调度器）误调。
 * [snapshot] / [queue] 是 StateFlow，任意线程可读。
 */
@UnstableApi
class Media3Player(
    private val context: Context,
    private val onlineResolver: OnlineAudioResolver? = null,
    audioCache: OnlineAudioCache? = null,
    /**
     * 「与其他音源同时播放」：true = 不向系统请求音频焦点（别的应用出声时不停）。
     * 与设置项 `mix_with_other_audio` 同源，默认开；运行期由 [setMixWithOtherAudio] 改。
     */
    initialMixWithOtherAudio: Boolean = true,
    /**
     * 特征库：查每首歌的首尾静音长度。为 null 时静音裁剪整体退化为「不裁」，
     * 便于不含分析模块的测试环境直接构造。
     */
    private val featureRepository: AudioFeatureRepository? = null,
    /**
     * 「这首还没有模型拍点，需要补算」的回调。
     *
     * 引擎不知道 WorkManager 的存在，也分不清内容来自加密缓存还是本地文件——
     * 那两件事由宿主（AppModule）决定。为 null 时（测试 / 极简宿主）什么都不发生。
     */
    private val onNeedsBeatAnalysis: ((Track) -> Unit)? = null,
    /** 引擎层诊断出口（由宿主接 RunLog）：引擎不反向依赖 app 模块。 */
    private val onDiagnostic: ((tag: String, message: String) -> Unit)? = null,
) : PlayerController, QueueController {

    /**
     * 在线曲目的数据源：队列里放 `folia-online://<provider>/<mediaId>` 占位 url，
     * 播到这一首时由 [onlineResolver] 换成「本地密文」或「平台 http 地址」；
     * 前者由 [OnlineCachingDataSourceFactory] 插一层 AES-256-CTR 解密，
     * 后者直接流式播放（同时后台把它下载成密文缓存）。
     */
    private val dataSourceFactory: DataSource.Factory = run {
        val base = DefaultDataSource.Factory(context)
        val resolver = onlineResolver ?: return@run base
        OnlineCachingDataSourceFactory(base, resolver, audioCache)
    }

    /** 音乐用途的属性；焦点策略单独由 [setMixWithOtherAudio] 决定，不写死在这份属性里。 */
    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    /** 见 [setMixWithOtherAudio]。设置在后台调度器上收集，所以读侧用 @Volatile。 */
    @Volatile
    private var mixWithOtherAudio: Boolean = initialMixWithOtherAudio

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * stableId → 过渡特征（时长 / 静音 / BPM / 拍网格 / 重拍）。
     *
     * 引擎在主线程同步读，所以是内存表；写入在 IO 线程（查 Room），用并发容器。
     * 未分析过的歌写 [TrackTiming.UNKNOWN]（不裁、不对齐），补算完成后由特征变更流刷新。
     */
    private val timingCache = java.util.concurrent.ConcurrentHashMap<String, TrackTiming>()

    /** 本次进程里已经请求过节拍分析（或已确认有 MODEL 拍点）的曲目，避免重复投递。 */
    private val beatRequested: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** 上一次为哪首做过「当前 + 后几首」的投递；只有换歌时才重扫队列。 */
    private var beatAnchor: String? = null

    /** 正在预取中的 stableId：同一首在队列里出现多次时只查一次库。 */
    private val pendingTiming: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** 欠载计数：media3 的 AudioTrack 饿死事件，对应旧引擎的 xrun 诊断字段。两路都算在一起。 */
    @Volatile
    private var xruns = 0L
    private var lastError = ""

    /** 在线曲连续解析失败被跳过的次数（起播成功后清零）。 */
    private var onlineSkipStreak = 0

    /** 上一次为哪首预取过下一首：publish 每 50ms 跑一次，靠它只在换曲时扫队列。 */
    private var prefetchAnchor: String? = null

    /** 本进程已经发起过解析的在线占位 uri，避免同一首在队列里重复时反复打平台。 */
    private val prefetchedUris: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val audioListener = object : AnalyticsListener {
        override fun onAudioUnderrun(
            eventTime: AnalyticsListener.EventTime,
            bufferSize: Int,
            bufferSizeMs: Long,
            elapsedSinceLastFeedMs: Long,
        ) {
            xruns++
        }
    }

    /**
     * 造「一路」播放器：ExoPlayer + 它的 DSP。
     *
     * 引擎要两路，所以这是一个工厂而不是一个字段——两路的配置必须完全相同，
     * 只是实例不同；差异只有「谁在响」由引擎调度。
     */
    private fun buildPlayer(): Pair<ExoPlayer, FoliaDspAudioProcessor> {
        val dsp = FoliaDspAudioProcessor()
        val player = ExoPlayer.Builder(context, FoliaRenderersFactory(context, dsp))
            .setLooper(Looper.getMainLooper())
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            // 焦点先一律关掉：两路都在这里抢焦点会互相顶掉，改由引擎按「谁在响」下发
            // （见 CrossfadeEngine.applyAudioFocusRoles）。
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ false)
            // 后台 / 熄屏继续播：不持 CPU 锁的话，切到别的应用后系统一休眠，
            // 网络流就断在缓冲里（表现是「切出去一会儿就停」）。权限清单里已有 WAKE_LOCK。
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setHandleAudioBecomingNoisy(true)
            // 面向「点开就响」的缓冲策略，替代默认的 50s / 2.5s 保守值。
            .setLoadControl(loadControl())
            .build()
        player.addAnalyticsListener(audioListener)
        return player to dsp
    }

    /**
     * 缓冲策略：默认值（50s 起播缓冲 / 断流后 5s 才续）对在线流太保守，弱网下体感是
     * 「点了半天才响」。按主流音乐 App 的取舍收紧：
     *  - 起播只需 300 ms 缓冲、断流恢复 800 ms：点开就响；seek 之后也会因为
     *    `bufferForPlaybackMs` 重新攒满 1.5 s 才出声——之前拖动进度条松手后的
     *    「顿一下再响」主要来自这里；
     *  - 维持 10 s 最低缓冲、30 s 上限：持续弱网下有足够余量，又不会一次预读 60 s 占内存；
     *  - 起播阶段优先按「时间」而非「字节」判断缓冲是否够：不同码率下等待更一致。
     *
     * 两路播放器共用同一份参数，过渡换边时缓冲行为一致。
     */
    private fun loadControl(): DefaultLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ 10_000,
            /* maxBufferMs = */ 30_000,
            /* bufferForPlaybackMs = */ 300,
            /* bufferForPlaybackAfterRebufferMs = */ 800,
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    private val engine = CrossfadeEngine(
        scope = scope,
        buildPlayer = ::buildPlayer,
        toMediaItem = { it.toMediaItem() },
        initialVolume = 1f,
        audioAttributes = audioAttributes,
        handleAudioFocus = !mixWithOtherAudio,
        timingOf = { track -> timingCache[track.stableId] ?: TrackTiming.UNKNOWN },
    )

    private val facade = CrossfadePlayer(
        engine = engine,
        looper = Looper.getMainLooper(),
        audioAttributes = audioAttributes,
        initialVolume = 1f,
        toMediaItem = { it.toMediaItem() },
    )

    /** 暴露给 MediaSessionService 的底层播放器：稳定门面，不是某一路 ExoPlayer。 */
    val player: Player get() = facade

    /**
     * 全应用共用的音频时钟（地基）。
     *
     * 歌词逐字、背景律动、智能动感的拍点相位都从这里取时间，而不是各自去读
     * `snapshot.positionMs`。后者只有 50 ms 精度、还是离散的，直接拿去驱动画面会
     * 得到阶梯；更关键的是各处各读各的，同一个瞬间不同模块看到的时间并不一致。
     */
    val audioClock: dev.folia.domain.playback.AudioClock get() = engine.clock

    /**
     * 实时频谱：播放页的律动视效读这个。没人看时不会采样。
     *
     * P4：注入「当前曲网格」与「当前播放位置」两个来源，让律动条按落库的模型拍点
     * 闪，而不是只靠 FFT 猜。网格从 [timingCache] 读（由特征库异步填充，无 IO），
     * 位置从引擎快照读。空窗期网格为空，自动退回 FFT 兜底。
     */
    private val realtimeBus = RealtimeFeatureBus(
        engine = engine,
        contextSource = object : dev.folia.domain.analysis.VisualContextSource {
            override fun current(): dev.folia.domain.analysis.TrackVisualContext {
                val id = engine.snapshot.value.currentTrack?.stableId
                    ?: return dev.folia.domain.analysis.TrackVisualContext.EMPTY
                val t = timingCache[id] ?: return dev.folia.domain.analysis.TrackVisualContext.EMPTY
                return dev.folia.domain.analysis.TrackVisualContext(
                    beatsMs = t.beatGridMs,
                    downbeatsMs = t.downbeatsMs,
                    // meter / confidence 以前在这里被写死成 0：库里明明有，视效却永远拿不到。
                    meter = t.meter,
                    confidence = t.confidence,
                    source = t.beatSource,
                    headSilenceMs = t.trim.headMs,
                    tailSilenceMs = t.trim.tailMs,
                    silenceAnalyzed = t.trim.analyzed,
                    vocalRanges = t.vocalRanges,
                    sections = t.sections,
                    durationMs = t.durationMs,
                )
            }
        },
        positionMs = { engine.clock.positionMs() },
    )
    val realtime: dev.folia.domain.model.RealtimeFeatureSource get() = realtimeBus

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    override val queue: StateFlow<List<Track>> get() = engine.queue

    private val framesPerBurst: Int by lazy {
        audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
            ?.toIntOrNull() ?: DEFAULT_FRAMES_PER_BURST
    }
    private var routeCache = OutputRoute.UNKNOWN
    private var routeCachedAt = 0L

    init {
        // 引擎每次发布状态都会回调这里：UI 快照每帧更新（进度条要平滑），
        // 但只有「结构变化」（播放态 / 曲目 / 队列 / seek 跳变）才刷新门面——
        // 通知与锁屏的进度由 media3 的 PositionSupplier 外推，不必逐帧重建。
        engine.onStateChanged = { structureChanged ->
            if (structureChanged) facade.invalidate()
            publish()
        }
        engine.onPlayerError = ::onPlayerError
        engine.onDiagnostic = onDiagnostic
        engine.onIsPlayingChanged = { playing ->
            // 真的出声了才清零「连续跳过」计数：失败时的切歌不算起播。
            if (playing) onlineSkipStreak = 0
        }

        // 特征索引：Worker 补算完成后，特征库会发一条 DSP 变更；这里顺手刷新缓存，
        // 用户几秒后切到这首时新结果就已经生效，不必等下次重启。
        featureRepository?.let { repo ->
            scope.launch {
                repo.changes.collect { change ->
                    // 段落 / 重型鼓点也算「这首的特征变了」：不刷新的话，补算完的结果
                    // （尤其鼓点数量与 heavyComplete）要等重启才生效。
                    if (change.section != FeatureSection.DSP &&
                        change.section != FeatureSection.SECTIONS &&
                        change.section != FeatureSection.HEAVY
                    ) {
                        return@collect
                    }
                    timingCache.remove(change.trackId)
                    loadTiming(change.trackId)
                }
            }
        }
        publish()
    }

    // ---- 播控 ---------------------------------------------------------------

    override fun setQueue(
        tracks: List<Track>,
        startIndex: Int,
        autoPlay: Boolean,
        startPositionMs: Long,
    ) = onMain {
        lastError = ""
        // 先发起预取（异步查库）再装载：首播那首若还没结果就先不裁，
        // 后续曲目在预取完成后即生效。
        prefetchTiming(tracks)
        engine.setQueue(tracks, startIndex, autoPlay, startPositionMs)
    }

    override fun play() = onMain {
        lastError = ""
        engine.play()
    }

    override fun pause() = onMain { engine.pause() }

    override fun toggle() = onMain {
        val playing = engine.snapshot.value.status == PlaybackStatus.PLAYING
        if (playing) {
            engine.pause()
        } else {
            lastError = ""
            engine.play()
        }
    }

    override fun next() = onMain {
        lastError = ""
        engine.next()
    }

    override fun previous() = onMain {
        lastError = ""
        engine.previous()
    }

    override fun seekTo(positionMs: Long) = onMain { engine.seekTo(positionMs) }

    override fun setRepeatMode(mode: RepeatMode) = onMain { engine.setRepeatMode(mode) }

    override fun setShuffleEnabled(enabled: Boolean) = onMain { engine.setShuffleEnabled(enabled) }

    override fun setPlaybackSpeed(speed: Float) = onMain {
        engine.setPlaybackSpeed(speed.coerceIn(MIN_SPEED, MAX_SPEED))
    }

    override fun setVolume(volume: Float) = onMain { engine.setVolume(volume.coerceIn(0f, 1f)) }

    /**
     * 「与其他音源同时播放」开关（设置 → 播放控制，默认开）。
     *
     * 打开 = `handleAudioFocus = false`：不向系统请求音频焦点。别的应用出声（导航播报、
     * 短视频、游戏音效）时 ExoPlayer 收不到 LOSS，音乐不会被按下去，两边一起响。
     * 关闭 = 按系统默认抢焦点：对方一出声，这边就暂停（ExoPlayer 的 AudioFocusManager 自理）。
     *
     * 必须重新下发 AudioAttributes：焦点策略挂在 AudioFocusManager 上，只在
     * `setAudioAttributes` 时更新，改字段不会生效。切换时会顺带请求 / 放弃一次焦点，
     * 所以先比一次值，避免设置流每次发射都重来一遍。两路都要下发，否则过渡后换边会丢策略。
     */
    fun setMixWithOtherAudio(enabled: Boolean) {
        if (mixWithOtherAudio == enabled) return
        mixWithOtherAudio = enabled
        onMain { engine.setAudioAttributes(audioAttributes, /* handleAudioFocus = */ !enabled) }
    }

    /** 过渡配置（设置页的「无缝过渡 / 过渡模式 / 时长 / 播放淡入淡出」）。 */
    fun setTransition(config: TransitionConfig) = onMain { engine.setTransition(config) }

    override fun apply(prescription: Prescription) {
        // 只更新 DSP 的原子引用，不触碰 ExoPlayer，因此可以在任意线程调用。
        engine.apply(prescription)
    }

    // ---- 队列（QueueController）--------------------------------------------

    override fun insertNext(track: Track) = onMain {
        prefetchTiming(listOf(track))
        engine.insertNext(track)
    }

    override fun playAt(index: Int) = onMain {
        lastError = ""
        engine.currentTracks().getOrNull(index)?.let { prefetchTiming(listOf(it)) }
        engine.playAt(index)
    }

    override fun enqueue(tracks: List<Track>) = onMain {
        prefetchTiming(tracks)
        engine.enqueue(tracks)
    }

    override fun moveToEnd(fromIndex: Int) = onMain { engine.moveToEnd(fromIndex) }

    override fun moveToNext(fromIndex: Int) = onMain { engine.moveToNext(fromIndex) }

    override fun removeAt(position: Int) = onMain { engine.removeAt(position) }

    override fun clear() = onMain {
        lastError = ""
        engine.clear()
    }

    override fun reorder(from: Int, to: Int) = onMain { engine.reorder(from, to) }

    override fun shuffle() = onMain { engine.shuffle() }

    // ---- 诊断 / 释放 --------------------------------------------------------

    override fun dumpDiagnostics(): String = runCatching {
        buildString {
            appendLine(engine.dumpActive())
            appendLine(
                "xruns=$xruns latency=${latencyMs()}ms route=${route()} " +
                    "mix=${if (mixWithOtherAudio) "on" else "off"}",
            )
            append("error=${lastError.ifEmpty { "none" }}")
        }
    }.getOrDefault("")

    override fun onAnalysisCacheCleared() = onMain {
        // 库里删干净了，内存里这份也不能留：否则过渡仍会拿旧的 BPM/静音去裁切与对齐，
        // 用户看到「已清除 0 首」却感觉什么都没变。
        timingCache.clear()
        pendingTiming.clear()
        // 立刻重取当前队列：清库后第一首的过渡应当马上退化为「固定时长、不裁静音」，
        // 而不是等下一次切歌才更新。
        prefetchTiming(engine.currentTracks())
    }

    override fun release() {
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        engine.release()
    }

    // ---- 内部 ---------------------------------------------------------------

    /**
     * 读一首歌的过渡特征并写入 [timingCache]。
     *
     * 查库在 IO 线程，结果写并发表。查不到写 [TrackTiming.UNKNOWN]：
     * 宁可不动（不裁、不对齐），也不要拿一个猜出来的值去裁掉用户的前奏、
     * 或者把入口推到歌曲中间。
     */
    private suspend fun loadTiming(trackId: String, track: dev.folia.domain.model.Track? = null) {
        val repo = featureRepository ?: return
        var profile = withContext(Dispatchers.IO) {
            runCatching { repo.get(trackId) }.getOrNull()
        }
        // A2 回填（伏笔核对报告 §2）：分析骨架建表时只有 trackId、歌名歌手为空，
        // 导致跨应用按歌名反查不到。播放时手上有完整 Track，顺手补一次元信息。
        // ensure 幂等，只 refreshMeta，不动任何已算好的特征列。
        if (profile != null && track != null && profile.meta.title.isBlank() && track.title.isNotBlank()) {
            val meta = dev.folia.domain.analysis.TrackMeta(
                trackId = trackId,
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = if (profile.durationMs > 0) profile.durationMs else track.durationMs,
            )
            profile = withContext(Dispatchers.IO) {
                runCatching { repo.ensure(meta) }.getOrNull()
            } ?: profile
        }
        timingCache[trackId] = if (profile == null) {
            TrackTiming.UNKNOWN
        } else {
            val dsp = profile.dsp
            TrackTiming(
                durationMs = profile.durationMs,
                // 没跑过边界检测就当作「没有静音」：0 既可能是真的没有，
                // 也可能是旧版本没测过，只有 analyzed 才敢用。
                trim = if (dsp.silenceAnalyzed) {
                    SilenceTrim(dsp.headSilenceMs, dsp.tailSilenceMs, true)
                } else {
                    SilenceTrim.NONE
                },
                bpm = dsp.bpm,
                beatGridMs = dsp.beatGridMs,
                downbeatsMs = dsp.downbeatsMs,
                bassActive = profile.heavy.bassActive,
                beatSource = runCatching {
                    dev.folia.domain.analysis.BeatSource.valueOf(dsp.beatSource)
                }.getOrDefault(dev.folia.domain.analysis.BeatSource.NONE),
                meter = dsp.beatMeter,
                confidence = dsp.beatConfidence,
                vocalRanges = profile.vad.vocalActiveRanges,
                sections = profile.sections,
                heavyComplete = profile.heavy.status == dev.folia.domain.analysis.AnalysisStatus.COMPLETED,
            )
        }
    }

    /** 队列换血时批量预取；已在缓存或正在预取的不重复查。 */
    private fun prefetchTiming(tracks: List<Track>) {
        if (featureRepository == null) return
        tracks.forEach { track ->
            val id = track.stableId
            // 显式 containsKey：ConcurrentHashMap 的 `in` 会被解析成 containsValue。
            if (timingCache.containsKey(id)) return@forEach
            if (!pendingTiming.add(id)) return@forEach
            scope.launch {
                try {
                    loadTiming(id, track)
                } finally {
                    pendingTiming.remove(id)
                }
            }
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    /**
     * 播放器报错：只把真实错误发布出去，由 [PlayerViewModel] 按 `auto_skip_unplayable`
     * 设置决定是否跳下一首（默认关闭）。
     *
     * 引擎层不能擅自 `engine.next()`：那会绕过用户设置，且把 `lastError` 清空后
     * 「失败」和「正在播放」在界面上完全一样 —— 在线取流失败时表现为卡住不动，
     * 后台轮询一旦跳到队列里能播的下一首，又变成「莫名其妙自己响起来」。
     */
    private fun onPlayerError(error: PlaybackException) {
        val tracks = engine.currentTracks()
        val current = tracks.getOrNull(engine.currentIndex())
        val online = current?.uri?.startsWith("${OnlineTrackUri.SCHEME}:") == true
        if (online && tracks.size > 1 && onlineSkipStreak < tracks.size) {
            onlineSkipStreak += 1
        }
        val message = friendly(error)
        onDiagnostic?.invoke("Playback", "播放失败 ${current?.title ?: "-"}（在线=$online）：$message")
        lastError = message
        publish()
    }

    /**
     * 把引擎快照补上本层独有的诊断字段（欠载、延迟、路由、错误文案）后发布。
     *
     * 这些字段引擎拿不到：xruns 来自 AnalyticsListener，路由来自 AudioManager，
     * 错误文案是这里翻译的。UI 只认 [PlaybackSnapshot] 一个出口，所以在这里合并。
     */
    private fun publish() {
        val base = engine.snapshot.value
        // 起播成功就撤掉上一次的错误：前一首是会员曲 / 版权曲被跳过时，新曲已经在放，
        // 界面却还挂着「播放失败」，用户会以为整队都坏了。
        if (base.status == PlaybackStatus.PLAYING || base.status == PlaybackStatus.PAUSED) {
            lastError = ""
        }
        _snapshot.value = base.copy(
            status = if (lastError.isNotEmpty()) PlaybackStatus.ERROR else base.status,
            xruns = xruns,
            latencyMs = latencyMs(),
            outputRoute = route(),
            message = lastError,
        )
        maybeRequestBeatAnalysis(base.currentTrack)
        maybePrefetchOnline(base.currentTrack)
    }

    /**
     * 当前曲还没有模型拍点 → 请宿主投一次分析。
     *
     * 放在 [publish] 里而不是切歌回调里：轮询本来每 50 ms 就跑一次，当前曲的生命周期
     * （队列装载、恢复现场、切歌、过渡换边）全都会经过这里，不需要再挂五处钩子。
     * 用 [beatRequested] 去重，同一首在一个进程里只投一次——重复投递由 Worker 的
     * `needsBeat` 兜住，但没必要白建一堆 WorkRequest。
     *
     * 判据用 `beatSource` 而不是「有没有网格」：轻量层的等间隔兜底网格（TRACKER_FALLBACK）
     * 也是网格，可它没有真实鼓点，智能过渡拿它对拍只会更糟。
     *
     * 顺带预取后面几首：过渡需要**两首**都有网格，只算当前曲的话，第一次听一个歌单
     * 每条接缝都会因为「下一首还没分析」而退化。多投两首只多花一分钟 CPU，
     * 之后整条队列就都是就绪状态。
     */
    private fun maybeRequestBeatAnalysis(track: dev.folia.domain.model.Track?) {
        val callback = onNeedsBeatAnalysis ?: return
        if (track == null) return
        if (track.stableId == beatAnchor) return
        // 特征还没从库里读回来时先等一轮，否则会把「已算过」的曲子重投一遍。
        if (!timingCache.containsKey(track.stableId)) return
        beatAnchor = track.stableId

        val tracks = engine.currentTracks()
        val start = engine.currentIndex().coerceAtLeast(0)
        val end = minOf(start + BEAT_PREFETCH, tracks.size)
        for (i in start until end) {
            val candidate = tracks[i]
            val id = candidate.stableId
            val timing = timingCache[id] ?: continue
            // 拍点已经是模型结果、但鼓点还没算完时仍要投一次：
            // 宿主回调同时负责节拍与重型两条链，漏投的话时计「仿真鼓面」拿不到鼓点。
            if (timing.beatSource == dev.folia.domain.analysis.BeatSource.MODEL && timing.heavyComplete) continue
            if (!beatRequested.add(id)) continue
            callback(candidate)
        }
    }

    /**
     * 在线曲的「下一首」要趁现在解析。
     *
     * 队列里在线曲放的是 `folia-online://` 占位地址，真正播到那一首才向平台要地址。
     * 若等当前曲结束才开始要，换曲会停在 BUFFERING 等签名 / 重定向：短则一两秒的空白，
     * 网络差或平台慢时就是「播完了不往下走」。这里在当前曲播放期间把后面几首的地址
     * 先拿到——解析顺带会触发整首缓存下载，轮到它们时多半已命中本地密文，切歌接近本地曲。
     *
     * 只预热队列里的在线曲，且每个占位 uri 每进程只解析一次：地址有时效，过早拿会过期。
     */
    private fun maybePrefetchOnline(current: Track?) {
        val resolver = onlineResolver ?: return
        if (current == null) return
        if (current.stableId == prefetchAnchor) return
        prefetchAnchor = current.stableId
        val tracks = engine.currentTracks()
        val start = engine.currentIndex()
        if (start !in tracks.indices) return
        val end = minOf(start + ONLINE_PREFETCH_AHEAD, tracks.lastIndex)
        // 顺序预热，不并发：一次只打一个平台接口。
        // 自定义音源（洛雪脚本）的取址跑在共享的 JS 运行时里，两首同时解析会互相等；
        // 顺带也避免两首同时下载把带宽切成两半、结果谁都没下完。
        val pending = (start + 1)..end
        val targets = pending.mapNotNull { i ->
            tracks.getOrNull(i)?.takeIf { it.uri.startsWith("${OnlineTrackUri.SCHEME}:") && prefetchedUris.add(it.uri) }
        }
        if (targets.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            for (track in targets) {
                // 用户已经切走就别继续预取：省流量，也省得和真正的起播抢接口。
                if (prefetchAnchor != current.stableId) break
                // 预取失败不提示：真播到那首还会再试一次，仍失败则按「跳过下一首」处理。
                runCatching { resolver.resolve(track.uri) }
            }
        }
    }

    private fun latencyMs(): Int = (framesPerBurst * 1000 / SAMPLE_RATE).coerceAtLeast(0)

    private fun route(): OutputRoute {
        val now = System.currentTimeMillis()
        if (now - routeCachedAt < ROUTE_TTL_MS) return routeCache
        routeCachedAt = now
        routeCache = computeRoute()
        return routeCache
    }

    private fun computeRoute(): OutputRoute {
        val devices = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?: return OutputRoute.UNKNOWN
        var wired = false
        var speaker = false
        for (device in devices) {
            when (device.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                -> return OutputRoute.BLUETOOTH

                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                -> wired = true

                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> speaker = true
            }
        }
        return when {
            wired -> OutputRoute.WIRED
            speaker -> OutputRoute.SPEAKER
            else -> OutputRoute.UNKNOWN
        }
    }

    private fun friendly(error: PlaybackException): String = buildString {
        append(error.errorCodeName)
        error.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
    }

    private companion object {
        const val ROUTE_TTL_MS = 2_000L
        const val SAMPLE_RATE = 48_000
        const val DEFAULT_FRAMES_PER_BURST = 256
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f

        /** 换歌时顺带预分析的曲目数：当前 + 后两首，够覆盖一次典型的「听三首」。 */
        const val BEAT_PREFETCH = 3

        /**
         * 预取地址的曲目数：下一首 + 再下一首。
         *
         * 不贪多：解析会连带把整首下载进加密缓存，一次预热十几首等于把整张歌单拉一遍，
         * 流量和存储都受不了；两首足够覆盖「正常听」与「连着按两次下一首」。
         */
        const val ONLINE_PREFETCH_AHEAD = 2
    }
}
