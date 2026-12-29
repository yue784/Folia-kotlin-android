package dev.folia.engine

import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.folia.domain.analysis.SilenceTrim
import dev.folia.domain.model.AutoTransitionChooser
import dev.folia.domain.model.FilterKind
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.TransitionConfig
import dev.folia.domain.model.TransitionFxCurve
import dev.folia.domain.model.TransitionMode
import dev.folia.domain.model.TransitionPlanner
import dev.folia.domain.model.TransitionTiming
import dev.folia.domain.model.Track
import dev.folia.domain.model.TrackTiming
import dev.folia.domain.playback.AudioClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 双实例交叉淡化引擎。
 *
 * 为什么需要两个 ExoPlayer：交叉淡化的本质是「旧曲在淡出的同时，新曲在淡入」——
 * 两者必须**同时出声**。单个 ExoPlayer 的 playlist 只能串行解码，做不到重叠，
 * 所以过渡只能硬切。两个实例各解一首、各走自己的 DSP，才能在交界处叠加。
 *
 * 角色分工（同一时刻）：
 *  - `active`：正在出声/即将淡出的那一路；
 *  - `standby`：预加载下一首、准备淡入的那一路。
 *  淡化完成后两者交换角色（[swapRoles]），不销毁实例、不重建解码器。
 *
 * 队列是**自管**的：双实例后每个 ExoPlayer 只装单曲（`setMediaItem(单曲)`），
 * 不再依赖 ExoPlayer 的 playlist 来承载队列语义。这样 `next / previous / playAt`
 * 直接改 [tracks] 列表 + 驱动淡化，不受 playlist 内部状态牵连；队列增删改也只是
 * 一次列表操作，不必动播放器的 playlist（旧实现改一行队列要 `moveMediaItem` 对账）。
 *
 * 线程：所有状态变更与 ExoPlayer 调用都收敛到构造时传入的 [scope]（主线程），
 * 淡化推进用同一个 scope 的协程逐帧调 DSP 增益。
 */
@UnstableApi
internal class CrossfadeEngine(
    private val scope: CoroutineScope,
    /** 构建一路 ExoPlayer + 它的 DSP 处理器。两路用同样的配置，只有实例不同。 */
    private val buildPlayer: () -> Pair<ExoPlayer, FoliaDspAudioProcessor>,
    /** 把 Track 投影成 media3 能消费的 MediaItem。 */
    private val toMediaItem: (Track) -> MediaItem,
    initialVolume: Float,
    /** 音频属性；焦点策略按「谁在响」逐路下发，见 [applyAudioFocusRoles]。 */
    private var audioAttributes: AudioAttributes,
    /**
     * 是否向系统请求音频焦点（= 设置里「与其他音源同时播放」关掉时）。
     *
     * 只给 active 那一路；standby 恒为 false。两路都抢焦点时，淡化一开始待命那路
     * 一请求，正在响的那路就收到 LOSS 被暂停——听感就是「过渡刚开始旧曲就断了」。
     */
    handleAudioFocus: Boolean,
    /**
     * 查一首歌的过渡特征（时长 / 静音 / BPM / 拍网格 / 重拍）。
     *
     * 由宿主从特征库的内存索引里**同步**读：引擎的所有回调都在主线程，
     * 不能在这里做 Room / 磁盘 IO。查不到返回 [TrackTiming.UNKNOWN]，
     * 一切决策退化为「不裁、不对齐」。
     */
    private val timingOf: (Track) -> TrackTiming = { TrackTiming.UNKNOWN },
) {

    // ---- 两路实例 -----------------------------------------------------------

    private val activePair: Pair<ExoPlayer, FoliaDspAudioProcessor> = buildPlayer()
    private val standbyPair: Pair<ExoPlayer, FoliaDspAudioProcessor> = buildPlayer()

    /** 当前出声的一路；淡化完成后与 [standby] 交换。用可变引用而非数组，读起来更直白。 */
    private var active: ExoPlayer = activePair.first
    private var activeDsp: FoliaDspAudioProcessor = activePair.second
    private var standby: ExoPlayer = standbyPair.first
    private var standbyDsp: FoliaDspAudioProcessor = standbyPair.second

    // ---- 自管队列 -----------------------------------------------------------

    private val tracks = mutableListOf<Track>()

    /**
     * 全应用共用的音频时钟（地基）。
     *
     * 引擎是它唯一的写入者：[publish] 每轮询一次喂采样，换曲 / seek / 暂停各补一次。
     * 过渡曲线、播放页背景、歌词、智能动感都从这里读时间，保证同一瞬间看到同一个
     * 位置——不再各自拿 `currentPosition` 去凑，也就没有 50 ms 阶梯与互相漂移。
     */
    val clock: AudioClock = AudioClock()

    /** 当前曲目在 [tracks] 中的下标；-1 表示空队列。 */
    private var currentIndex = -1

    /**
     * 队列结构版本：任何会影响「队列长什么样」的变更都 +1。
     *
     * 门面（[CrossfadePlayer]）据此缓存它自己的 playlist，避免每 200ms 的轮询
     * 都把整条队列重新投影一遍 MediaItemData（几百首时那是白烧的分配）。
     */
    var queueVersion = 0
        private set

    private var repeatMode = RepeatMode.OFF
    private var shuffleEnabled = false

    private var volume = initialVolume.coerceIn(0f, 1f)

    /** 见构造参数 [handleAudioFocus]。 */
    private var focusEnabled = handleAudioFocus

    /** 实时取样是否被 UI 要求开启；换边时要据此把 tap 交给新的 active。 */
    @Volatile
    private var realtimeTapWanted = false

    /** 过渡配置：默认关闭（行为与单实例完全一致）。由外部按设置推送。 */
    private var transition = TransitionConfig()

    /** 正在进行的淡化任务；切换/暂停时取消。 */
    private var fadeJob: Job? = null

    /**
     * 本次过渡已经推进到的最大进度。
     *
     * 曲线必须单调：`standby.currentPosition` 在 seek 落定、缓冲回退时会短暂倒退一帧，
     * 若直接照着算，增益会被拉回去再推上来，听感是一下抖动。这里只允许前进。
     */
    private var lastTransitionP = 0f

    /** 上一次打过渡诊断日志时的「已播毫秒」，用来把日志压到每 500 ms 一行。 */
    private var lastXfadeLogMs = 0L

    /**
     * 暂停时「等淡出走完再真正 pause」的任务。
     *
     * 单独一个 Job 而不是复用 [fadeJob]：暂停淡出与交叉淡化是两条独立的时间线，
     * 用户在淡出中途点播放时，[play] 只需要撤掉这一个，不能误杀正在跑的过渡。
     */
    private var pauseJob: Job? = null

    /**
     * 用户已经按下暂停、淡出协程尚未真正 `active.pause()` 的窗口（约 70 ms）。
     *
     * 存在两个原因：
     *  - **状态先走**：`publish()` 把它当作「逻辑上已暂停」，UI 按钮 / 通知 / 锁屏
     *    立刻翻转，不用等淡出走完（旧实现 280 ms 内快照还是 PLAYING，既显得按了
     *    没反应，也导致用户在窗口内再点一下被 `toggle()` 误判成「再暂停一次」）；
     *  - **可撤销**：窗口内再点播放只需取消 `pauseJob` 并把增益推回去，
     *    不必重新起播；`loadActive` / `advance` / `stop` 换源前必须清掉它，
     *    否则旧计时器会把新曲在 100 ms 后 pause 掉。
     */
    @Volatile
    private var pausePending = false

    /** 待落下的 seek（合并连续请求用）；-1 表示没有。见 [seekTo]。 */
    private var pendingSeekMs = -1L

    /** 合并 seek 的协程：同一小段窗口内的多次请求只对最后一次下发 `active.seekTo`。 */
    private var seekJob: Job? = null

    /**
     * 上一次下发给 ExoPlayer 的减速倍率。
     *
     * 「减速刹车」每 16 ms 算一次曲线，但 `setPlaybackParameters` 会让 Sonic 重建
     * 时间伸缩器，不能逐帧调。只在变化超过 1.5% 时下发，听感上是连续的滑音。
     */
    private var lastSpinSpeed = 1f

    /**
     * 上一次「智能过渡」实际选中的手法。
     *
     * 只用来避开连续重复：候选池里还有别的选择时，不会再选同一个。
     * 不参与计划计算，也不落盘——重启后从「没有历史」开始，本来就是新会话。
     */
    private var lastAutoMode: TransitionMode? = null

    /**
     * 过渡计划的一格缓存（当前曲 → 下一首）。
     *
     * 开启无缝过渡后，轮询每 50 ms 都会问一次「下一首计划是什么、用哪种手法」：
     * 智能模式还会分配候选池、拼 seed 字符串、算二分。这些输入在换曲 / 换队列 /
     * 特征落库（timing 对象被替换）/ 设置变化之前都不变，缓存下来避免每秒几十次
     * 无谓分配——主线程上的 GC 压力最终会以音频欠载的形式被听见。
     *
     * 失效判据全部用「同一性」（timing 用 `===`）：特征库更新时会替换
     * `timingCache` 里的实例，一旦替换就自然重新计划。
     */
    private var planMemo: PlanMemo? = null

    private class PlanMemo(
        val fromIndex: Int,
        val toIndex: Int,
        val queueVersion: Int,
        val fromTiming: TrackTiming,
        val toTiming: TrackTiming,
        val measuredFromMs: Long,
        val transition: TransitionConfig,
        val avoid: TransitionMode?,
        val decision: PlanDecision,
    )

    private class PlanDecision(
        val mode: TransitionMode,
        val plan: TransitionPlanner.Plan?,
    )

    /** 本次过渡是否仍在进行（用于丢弃过期的曲末回填）。 */
    private var transitioning = false

    /** 换队列时「队列已换、播放器还没换」的 90 ms 窗口：这期间不发布状态，
     * 否则快照会拿新曲的元信息配旧曲的播放进度，UI 先跳一下再跳回来。 */
    @Volatile
    private var switchingQueue = false

    /** 上一次发布的「结构指纹」：区分「只是进度在走」与「状态 / 曲目 / 队列真的变了」。 */
    private var lastStructureKey: StructureKey? = null

    /** 上一次发布的播放位置：用来识别 seek 造成的位置跳变。 */
    private var lastPublishedPosition = 0L

    /**
     * 锁定后的时长，以及它属于哪首。
     *
     * 过渡开始时新曲刚 prepare，`duration` 可能还是 TIME_UNSET，只能退回元信息；
     * 过渡结束那一刻实测值才就绪——若直接用实测替换元信息，进度条的比例会在
     * 「切歌瞬间」跳一下。所以换曲后第一次拿到的非零时长就锁定，直到换下一首。
     */
    private var durationLockMs = 0L
    private var durationTrackId: String? = null

    /**
     * 正在淡入的那一首在 [tracks] 里的下标；未在过渡时为 -1。
     *
     * 为什么不直接把 [currentIndex] 在淡化开始时就改掉：淡化期间「当前曲」的进度要读
     * **淡入那一路**（新曲从 0 开始），而真正的当前音频还在旧那一路的 `active` 上。
     * 两个下标分开存，[publish] 才能在过渡期间对外报「新曲、位置 0」，与用户看到的
     * （新曲已经开始响了）一致，也不会在淡化结束那一刻再跳一次。
     */
    private var pendingIndex = -1

    /**
     * standby 上已经预载好的下一首（[Track.stableId]）；空串表示没有预载。
     *
     * 交叉淡化最怕「到点才开始加载」：旧曲已经走到淡出点，新曲还在 prepare，
     * 旧曲只能继续满音量往前播——几百毫秒后它可能已经播进尾部静音，而新曲才刚从 0
     * 起来，两首根本没叠在同一段时间上，听感就是中间空了一块。
     *
     * 所以当前曲一旦稳定播放，就先把下一首装进 standby 并 prepare 好；到点时只需
     * `playWhenReady = true`，二三十毫秒就能出声。这才是「两首叠在一起」的前提。
     */
    private var preloadedTrackId = ""

    /** 已经释放：释放后轮询与状态发布都要停手，避免往已释放的 ExoPlayer 上取值。 */
    private var released = false

    /**
     * 状态发布回调。参数 [structureChanged] 表示「会影响 MediaSession / 系统通知的结构」
     * 是否变化（播放态、曲目、队列、倍速、时长、或 seek 造成的进度跳变）。
     *
     * 进度本身每次轮询都在变，但系统通知的进度由 media3 的 PositionSupplier 外推，
     * 不需要为每一帧重建通知——所以宿主只在结构变化时才刷新门面，避免 50ms 一次
     * 的通知 / 锁屏重组（那是纯浪费的 CPU 与 SystemUI 压力）。
     */
    var onStateChanged: ((structureChanged: Boolean) -> Unit)? = null

    /** 播放器报错。Media3Player 用它做「在线曲解析失败自动跳过」。 */
    var onPlayerError: ((PlaybackException) -> Unit)? = null

    /** 诊断出口（由宿主接 RunLog）：待命路预载失败这类不会上报 UI 的事件也要留痕。 */
    var onDiagnostic: ((tag: String, message: String) -> Unit)? = null

    /** 真的出声 / 停下时回调（只在 active 那一路变化时触发，standby 的启停不算）。 */
    var onIsPlayingChanged: ((Boolean) -> Unit)? = null

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    init {
        // 两路都静音 standby，active 起播时设为正常音量。
        standby.volume = 0f
        standbyDsp.setFadeGain(0f)
        active.volume = volume
        activeDsp.setFadeGain(1f)
        applyAudioFocusRoles()

        // 两路播放器按「当前角色」解释事件：只有 active（此刻出声的那一路）才代表队列的播放状态。
        // standby 只是「下一首的预载」，它的取流失败 / 解码错误与当前曲无关；
        // 若把两路错误一并上报宿主，预载一失败就会触发「在线曲自动跳过」，
        // 把正在正常播放的当前曲顶掉，而且错误文案随即被播放态清掉 —— 表现为
        // 「播几秒无提示自动跳下一首」。swapRoles 会交换引用，所以按注册时的实例判定角色。
        active.addListener(listenerFor(active))
        standby.addListener(listenerFor(standby))

        scope.launch {
            while (isActive && !released) {
                publish()
                // 先把下一首备在 standby 上：交叉淡化触发时它必须已经能出声。
                preloadNext()
                maybeTriggerCrossfade()
                maybeSkipTailSilence()
                // 只有真正在出声时才高频采样进度；暂停 / 曲终 / 空闲降到 1s 一次。
                // 状态变化本身走 Player.Listener 事件，不会因为降频而漏掉。
                delay(
                    when {
                        transitioning -> POLL_STEP_MS
                        active.isPlaying -> POSITION_POLL_MS
                        else -> IDLE_POLL_MS
                    },
                )
            }
        }
    }

    // ---- 队列与播控 ---------------------------------------------------------

    fun setQueue(newTracks: List<Track>, startIndex: Int, autoPlay: Boolean, startPositionMs: Long) {
        // 整条队列被换掉：淡化到一半的那首没有意义了，直接丢弃（不完成它）。
        abortTransition()
        cancelPendingSeek()
        clearPausePending()
        // 旧的那路是不是正在出声——决定换源前要不要先淡出（播放中硬换必爆音）。
        val wasPlaying = active.isPlaying
        tracks.clear()
        tracks.addAll(newTracks)
        if (tracks.isEmpty()) {
            currentIndex = -1
            releaseMedia()
            touchQueue()
            return
        }
        currentIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val target = tracks[currentIndex]
        // 「播放淡入淡出」是独立设置，以前被 `transition.enabled` 绑在无缝过渡上，
        // 于是默认用户靠 ViewModel 的 12 步 setVolume 淡入（216 ms、还有台阶），
        // 开了过渡的用户则两层叠加——又慢又会在换歌时「抽」一下。
        // 现在只有 DSP 这一条淡入链路，两种开关组合行为一致。
        val fadeEnabled = transition.playbackFade
        val load = {
            switchingQueue = false
            loadActive(target, startPositionMs, autoPlay)
            touchQueue()
        }
        if (autoPlay && wasPlaying && fadeEnabled) {
            // 换队列（点专辑/歌单播放）与切歌一样是硬换源：先 60 ms 淡出再装新曲，
            // 否则正响着的那一路会在任意相位被 stop() 截断，听感是一声爆响。
            switchingQueue = true
            fadeJob?.cancel()
            fadeJob = scope.launch {
                activeDsp.setFadeGain(0f, SWITCH_FADE_OUT_MS)
                delay(SWITCH_FADE_OUT_MS)
                if (isActive) {
                    fadeJob = null
                    load()
                }
            }
        } else {
            load()
        }
    }

    fun play() {
        if (currentIndex < 0) return
        // 已经在播（重复下发 play / 播放中点了播放）：直接确认状态即可。
        // 不能再走一遍 holdSilence，否则声音会先被压到 0 再淡回来，像「抽」了一下。
        if (!pausePending && active.playWhenReady && active.playbackState == Player.STATE_READY) {
            publish()
            return
        }
        // 暂停淡出还没落到 `active.pause()` 时又点播放：撤销计时器，直接把增益推回去。
        // 不能先 holdSilence：那会把 Gain 重新压到 0 再爬升，听感是「按了播放先哑一下」。
        val resumingFromPauseFade = pausePending && active.isPlaying
        clearPausePending()
        // stop() 之后是 IDLE、曲终之后是 ENDED：这两种状态直接 playWhenReady 不会出声，
        // 必须先回到「装好、可播」的状态（老实现里对应 ensurePrepared + 曲终 seek 0）。
        when (active.playbackState) {
            Player.STATE_IDLE -> active.prepare()
            // 曲终再按播放：回到有效内容起点，而不是从文件的 0（可能还是一段空白）。
            Player.STATE_ENDED ->
                active.seekTo(trimOf(tracks.getOrNull(currentIndex)).headMs.coerceAtLeast(0L))
        }
        if (transition.playbackFade) {
            active.volume = volume
            if (resumingFromPauseFade) {
                // 正在淡出：直接从当下增益拉回满音量，不打断播放。
                activeDsp.setFadeGain(1f, PLAYBACK_FADE_MS)
            } else {
                // 顺序是铁律：先把输出压到静音并让音频线程立即对齐，再允许出声，
                // 最后把淡入整段交给音频线程。旧实现先 playWhenReady 再异步拉增益，
                // 音频线程会在归零前吐出一块满音量——那就是「点播放先炸一下」。
                activeDsp.holdSilence()
                active.playWhenReady = true
                activeDsp.setFadeGain(1f, PLAYBACK_FADE_MS)
            }
        } else {
            activeDsp.setFadeGain(1f, rampMs = 0)
            active.playWhenReady = true
        }
        // 只有已经就绪时 currentPosition 才可信；缓冲/IDLE 下保持换曲时钉好的位置。
        if (active.playbackState == Player.STATE_READY) {
            clock.seekTo(active.currentPosition.coerceAtLeast(0L))
        }
        publish()
    }

    fun pause() {
        if (currentIndex < 0) return
        // 淡化途中暂停：先把这次过渡一次性走完再暂停（新曲已经是当前曲，停在它上面），
        // 然后做一次短淡出。不能只是「掐掉淡入」，那样旧曲会留在半音量上无处可去。
        finishTransitionNow()
        val wasPlaying = active.playWhenReady
        if (!wasPlaying && !pausePending) {
            // 已经处于暂停（或已暂停的缓冲）：不需要再走一次淡出计时。
            publish()
            return
        }
        if (!transition.playbackFade) {
            clearPausePending()
            activeDsp.setFadeGain(0f, rampMs = 0)
            active.pause()
            publish()
            return
        }
        pausePending = true
        pauseJob?.cancel()
        // 淡出交给音频线程；到点再真正 pause。窗口内用户点播放由 [play] 撤销。
        activeDsp.setFadeGain(0f, PAUSE_FADE_MS)
        pauseJob = scope.launch {
            delay(PAUSE_FADE_MS + PAUSE_SETTLE_MS)
            // cancel() 会让 delay 抛出；能走到这里说明用户没有重新点播放。
            if (isActive && pausePending) {
                pausePending = false
                active.pause()
                pauseJob = null
                publish()
            }
        }
        // 关键：状态立刻发布为 PAUSED。UI 按钮 / 媒体通知 / 锁屏进度不等淡出协程，
        // 否则按下暂停后最长 ~280 ms 快照还是 PLAYING，看起来就是「按了没反应」。
        publish()
    }

    /** 媒体会话的 stop：回到 IDLE（通知随之收起）。再 play 时由 [play] 重新 prepare。 */
    fun stop() {
        clearPausePending()
        cancelPendingSeek()
        abortTransition()
        active.stop()
        standby.stop()
        standby.clearMediaItems()
        activeDsp.holdSilence()
        clock.reset()
        publish()
    }

    fun prepare() {
        if (currentIndex < 0) return
        if (active.playbackState == Player.STATE_IDLE) active.prepare()
        publish()
    }

    fun next() = advance(1)

    fun previous() = advance(-1)

    fun playAt(index: Int) {
        if (index !in tracks.indices) return
        abortTransition()
        cancelPendingSeek()
        clearPausePending()
        switchTo(index, 0L)
    }

    /**
     * 硬切场景（点队列某首、关闭过渡时的上/下一首）的换源。
     *
     * 直接 `stop() + setMediaItem` 会把正在出声的波形在任意相位上截断，接上满音量的
     * 新曲——听感就是「啪/炸」一下。这里先做 ~60 ms 淡出再换源，换完从 0 淡入 ~90 ms：
     * 总延迟不到 0.2 s，用户感觉仍是「立刻切」，但断口被斜坡抹掉了。
     *
     * 过渡开启且当前在播时，正常切歌本来就走交叉淡化，走不到这里；
     * 这条路径只在「过渡被关掉 / 当前是暂停或未就绪」时兜底。
     */
    private fun switchTo(index: Int, positionMs: Long) {
        val track = tracks.getOrNull(index) ?: return
        val load = {
            currentIndex = index
            loadActive(track, positionMs, autoPlay = true)
            touchQueue()
        }
        val fadeEnabled = transition.playbackFade
        if (fadeEnabled && active.isPlaying) {
            // 淡出也交给音频线程；60 ms 后换源。换源本身再压一次静音（loadActive 内）。
            fadeJob?.cancel()
            fadeJob = scope.launch {
                activeDsp.setFadeGain(0f, SWITCH_FADE_OUT_MS)
                delay(SWITCH_FADE_OUT_MS)
                if (isActive) {
                    fadeJob = null
                    load()
                }
            }
        } else {
            load()
        }
    }

    fun seekTo(positionMs: Long) {
        if (currentIndex < 0) return
        // 用户拖进度：先把过渡走完（当前曲变成新曲），再在新曲上定位。
        finishTransitionNow()
        val target = positionMs.coerceAtLeast(0L)
        // 目标与当前实际位置几乎重合（点进度条当前点 / 连点歌词同一行）：直接返回。
        // 每一次真正的 seek 都会 flush 音频管线（重解码 + 重缓冲），无意义的地下发
        // 会听成一下一下的「顿」。
        if (seekJob?.isActive != true &&
            active.playbackState == Player.STATE_READY &&
            abs(active.currentPosition - target) <= SEEK_NOOP_TOLERANCE_MS
        ) {
            pendingSeekMs = -1L
            clock.seekTo(target)
            publish()
            return
        }
        // 连续请求合并：同一小段窗口内只对**最后一次**目标下发 seek。以前每请求一次就
        // `active.seekTo` 一次，拖动 / 连点歌词会连续 flush 音频管线——那就是
        // 「调整进度条时音频卡顿抽搐」的来源。
        pendingSeekMs = target
        // 时钟与快照立刻跟到新位置：视觉/歌词下一帧就落在用户拖到的地方，
        // 不用等实际 seek 落下、也不用于下一次轮询再「追」过来。
        clock.seekTo(target)
        publish()
        if (seekJob?.isActive == true) return
        seekJob = scope.launch {
            delay(SEEK_COALESCE_MS)
            val landing = pendingSeekMs
            pendingSeekMs = -1L
            seekJob = null
            if (isActive && landing >= 0L) {
                active.seekTo(landing)
                publish()
            }
        }
    }

    fun setRepeatMode(mode: RepeatMode) {
        repeatMode = mode
        publish()
    }

    /** 收起所有「暂停淡出」状态与计时器（换源 / 起播 / stop / 调设置时用）。 */
    private fun clearPausePending() {
        pausePending = false
        pauseJob?.cancel()
        pauseJob = null
    }

    /** 取消尚未落下的合并 seek（换源 / stop 时用，避免把旧目标 seek 到新曲上）。 */
    private fun cancelPendingSeek() {
        pendingSeekMs = -1L
        seekJob?.cancel()
        seekJob = null
    }

    /**
     * 随机播放标记。
     *
     * 只作为「报给 UI / 存档」的状态：真正的随机由 [shuffle] 把队列重新排好实现，
     * 播放顺序永远等于队列顺序。旧实现把这个开关交给 ExoPlayer 的 shuffleMode，
     * 于是界面上的队列顺序和实际播放顺序是两回事，恢复现场时尤其容易对不上。
     */
    fun setShuffleEnabled(enabled: Boolean) {
        shuffleEnabled = enabled
        publish()
    }

    fun setVolume(v: Float) {
        volume = v.coerceIn(0f, 1f)
        // 只改 active 的播放器音量；standby 恒为 0，过渡时才抬。
        active.volume = volume
        // 过渡途中调音量：淡入那一路也在出声，得一起跟，否则用户拉音量只影响一半。
        if (transitioning) standby.volume = volume
        publish()
    }

    fun apply(prescription: Prescription) {
        activeDsp.setPrescription(prescription)
        standbyDsp.setPrescription(prescription)
    }

    fun setTransition(config: TransitionConfig) {
        val wasEnabled = transition.enabled
        val wasPlaybackFade = transition.playbackFade
        transition = config
        // 从「开」切到「关」时，如果正卡在淡化中途，立刻走完这次过渡，
        // 别让两路同时响到曲末。
        if (wasEnabled && !config.enabled) finishTransitionNow()
        // 正在暂停淡出时把「播放淡入淡出」关掉：别让淡出计时继续挂着，
        // 立刻按「无淡出」语义落定暂停。
        if (wasPlaybackFade && !config.playbackFade && pausePending) {
            clearPausePending()
            activeDsp.setFadeGain(0f, rampMs = 0)
            active.pause()
            publish()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        active.setPlaybackSpeed(speed)
        standby.setPlaybackSpeed(speed)
        publish()
    }

    /**
     * 更新音频属性与焦点策略。设置页切换「与其他音源同时播放」时调用。
     *
     * 必须重新下发 AudioAttributes（而不是只改字段）：焦点策略挂在 ExoPlayer 的
     * AudioFocusManager 上，只在 `setAudioAttributes` 时更新。
     */
    fun setAudioAttributes(attributes: AudioAttributes, handleAudioFocus: Boolean) {
        audioAttributes = attributes
        focusEnabled = handleAudioFocus
        applyAudioFocusRoles()
    }

    // ---- 队列增删改（QueueController 的落地）--------------------------------

    fun insertNext(track: Track) {
        // 队列结构要动：先把可能的过渡走完，下标才不会和「正在淡入的那首」错位。
        finishTransitionNow()
        if (tracks.isEmpty()) {
            setQueue(listOf(track), 0, autoPlay = false, startPositionMs = 0L)
            return
        }
        val at = (currentIndex + 1).coerceIn(0, tracks.size)
        tracks.add(at, track)
        touchQueue()
    }

    fun enqueue(newTracks: List<Track>) {
        if (newTracks.isEmpty()) return
        val wasEmpty = tracks.isEmpty()
        tracks.addAll(newTracks)
        if (wasEmpty) {
            // 空队列：装载第一首但不自动播（与「加了不抢播」的语义一致）。
            currentIndex = 0
            loadActive(tracks[0], 0L, autoPlay = false)
        }
        touchQueue()
    }

    fun moveToEnd(fromIndex: Int) {
        if (fromIndex !in tracks.indices) return
        finishTransitionNow()
        val wasCurrent = fromIndex == currentIndex
        val item = tracks.removeAt(fromIndex)
        tracks.add(item)
        when {
            // 正在播的那首被移到队尾：声音不用动，只有「它是第几首」变了。
            wasCurrent -> currentIndex = tracks.lastIndex
            fromIndex < currentIndex -> currentIndex -= 1
        }
        touchQueue()
    }

    fun moveToNext(fromIndex: Int) {
        if (fromIndex !in tracks.indices || fromIndex == currentIndex) return
        finishTransitionNow()
        val item = tracks.removeAt(fromIndex)
        if (fromIndex < currentIndex) currentIndex -= 1
        val target = (currentIndex + 1).coerceIn(0, tracks.size)
        tracks.add(target, item)
        touchQueue()
    }

    fun removeAt(position: Int) {
        if (position !in tracks.indices) return
        finishTransitionNow()
        val wasCurrent = position == currentIndex
        tracks.removeAt(position)
        when {
            tracks.isEmpty() -> {
                currentIndex = -1
                abortTransition()
                releaseMedia()
            }
            // 删的正是当前曲：接着播原位置的下一首（原版行为）。
            wasCurrent -> {
                abortTransition()
                currentIndex = position.coerceAtMost(tracks.lastIndex)
                loadActive(tracks[currentIndex], 0L, autoPlay = true)
            }
            position < currentIndex -> currentIndex -= 1
        }
        touchQueue()
    }

    fun reorder(from: Int, to: Int) {
        if (from !in tracks.indices || to !in tracks.indices || from == to) return
        finishTransitionNow()
        val item = tracks.removeAt(from)
        tracks.add(to, item)
        currentIndex = when {
            from == currentIndex -> to
            from < currentIndex && to >= currentIndex -> currentIndex - 1
            from > currentIndex && to <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        touchQueue()
    }

    fun shuffle() {
        if (tracks.size <= 2) return
        finishTransitionNow()
        val current = tracks.getOrNull(currentIndex)
        // 正在播的这首钉到第一位，其余 Fisher-Yates 洗（与旧实现同一语义：
        // 留在第 N 位等于「打乱后还得往下滚 N 张才知道放什么」）。
        val others = tracks.filterIndexed { i, _ -> i != currentIndex }.shuffled()
        val newList = if (current != null) listOf(current) + others else others
        tracks.clear()
        tracks.addAll(newList)
        currentIndex = if (current != null) 0 else -1
        touchQueue()
    }

    fun clear() = setQueue(emptyList(), 0, autoPlay = false, startPositionMs = 0L)

    fun currentIndex(): Int = currentIndex
    fun currentTracks(): List<Track> = tracks.toList()
    fun isShuffleEnabled(): Boolean = shuffleEnabled

    fun dumpActive(): String = buildString {
        appendLine("engine=dual active=${if (active === activePair.first) "A" else "B"}")
        appendLine(
            "active state=${active.playbackState} playing=${active.isPlaying} " +
                "pos=${active.currentPosition} dur=${active.duration}",
        )
        appendLine("standby state=${standby.playbackState} vol=${standby.volume}")
        append("crossfade=${transition.effectiveCrossfadeMs}ms queue=${tracks.size}@$currentIndex")
    }

    /** 幂等：Media3Player 与门面都可能触发释放（服务销毁 / 会话释放），第二次必须是空操作。 */
    fun release() {
        if (released) return
        released = true
        clearPausePending()
        cancelPendingSeek()
        fadeJob?.cancel()
        active.release()
        standby.release()
    }

    // ---- 淡化调度 -----------------------------------------------------------

    /** 当前配置下的静音裁剪；开关关闭或曲目未分析都退化为「不裁」。 */
    private fun trimOf(track: Track?): SilenceTrim =
        if (track != null && transition.skipSilence) timingOf(track).trim else SilenceTrim.NONE

    /**
     * 算一次过渡计划。纯内存计算，每次调用只做几次二分，轮询里现算即可。
     *
     * 自动混音与淡入淡出的区别就落在这里：前者强制节拍对齐、窗口至少 8 拍，
     * 后者听用户的「节拍对齐」开关与时长设置。
     *
     * [mode] 是**已经解析过**的具体模式：设置里选「智能过渡」时，调用方先用
     * [resolveMode] 把它翻译成这一次真正要用的手法，计划与曲线必须基于同一个值，
     * 否则会出现「按 8 拍算窗口、却用 30 ms 硬切执行」的错位。
     */
    private fun planFor(
        fromIndex: Int,
        toIndex: Int,
        mode: TransitionMode = transition.mode,
    ): TransitionPlanner.Plan? {
        val from = tracks.getOrNull(fromIndex) ?: return null
        val to = tracks.getOrNull(toIndex) ?: return null
        val automix = mode == TransitionMode.AUTOMIX
        // 时长优先级：ExoPlayer 实测 > 特征库 > 媒体库元数据。
        // 在线流与变速播放时媒体库时长会偏，实测值才是这段音频真正的尽头。
        fun withDuration(timing: TrackTiming, track: Track, measuredMs: Long): TrackTiming {
            val d = when {
                measuredMs > 0L -> measuredMs
                timing.durationMs > 0L -> timing.durationMs
                else -> track.durationMs
            }
            return if (timing.durationMs == d) timing else timing.copy(durationMs = d)
        }

        val cut = mode == TransitionMode.CUT
        // 门控与双曲叠加在 2 拍窗口里只剩 4 个门 / 一次冲刺，听不出编排感；
        // 抬到 4 拍（一小节）是这两种模式的最低可听门槛。
        val rhythmic = mode.needsBeat || mode == TransitionMode.DROP
        return TransitionPlanner.plan(
            TransitionPlanner.Input(
                from = withDuration(timingOf(from), from, active.duration),
                to = withDuration(timingOf(to), to, 0L),
                requestedFadeMs = transition.effectiveCrossfadeMs,
                beatMatch = automix || transition.beatMatch,
                minBeats = when {
                    automix -> AUTOMIX_MIN_BEATS
                    rhythmic -> RHYTHMIC_MIN_BEATS
                    else -> TransitionPlanner.MIN_BEATS
                },
                // 硬切不取整拍：窗口固定 30 ms，取整会被拉成几百毫秒，听感就变成淡化了。
                snapToBeats = !cut,
                minFadeMs = if (cut) TransitionConfig.CUT_WINDOW_MS else TransitionPlanner.MIN_FADE_MS,
                minAutoFadeMs = if (cut) TransitionConfig.CUT_WINDOW_MS else TransitionPlanner.MIN_AUTO_FADE_MS,
            )
        )
    }

    /**
     * 把设置里的模式解析成这一次具体要用的手法。
     *
     * 非智能模式原样返回；智能模式按两首歌的分析结果与「上一次用过什么」现选。
     * 纯函数调用（不写状态），所以轮询里算计划、真正启动时再算一次，结果一致。
     */
    private fun resolveMode(fromIndex: Int, toIndex: Int): TransitionMode {
        if (!transition.mode.isDeferred) return transition.mode
        val fromTrack = tracks.getOrNull(fromIndex)
        val toTrack = tracks.getOrNull(toIndex)
        if (fromTrack == null || toTrack == null) return TransitionMode.CROSSFADE
        return AutoTransitionChooser.choose(
            from = timingOf(fromTrack),
            to = timingOf(toTrack),
            seed = AutoTransitionChooser.seedOf(fromTrack.stableId, toTrack.stableId),
            avoid = lastAutoMode,
        )
    }

    /**
     * 「这次该用哪种手法 + 计划」的缓存入口。
     *
     * 轮询里（preloadNext / maybeTriggerCrossfade / maybeSkipTailSilence）会反复问
     * 同一个问题；输入不变时直接返回同一份 [PlanDecision]，不再每次都让
     * `AutoTransitionChooser` 分配候选池、拼字符串、跑二分。换曲 / 换队列 / 特征更新 /
     * 设置变化后按 [PlanMemo] 的判据自然失效。
     */
    private fun planAndMode(fromIndex: Int, toIndex: Int): PlanDecision? {
        val from = tracks.getOrNull(fromIndex) ?: return null
        val to = tracks.getOrNull(toIndex) ?: return null
        val fromTiming = timingOf(from)
        val toTiming = timingOf(to)
        val measured = active.duration
        val memo = planMemo
        if (memo != null &&
            memo.fromIndex == fromIndex && memo.toIndex == toIndex &&
            memo.queueVersion == queueVersion &&
            memo.fromTiming === fromTiming && memo.toTiming === toTiming &&
            memo.measuredFromMs == measured &&
            memo.transition == transition && memo.avoid == lastAutoMode
        ) {
            return memo.decision
        }
        val mode = resolveMode(fromIndex, toIndex)
        val decision = PlanDecision(mode, planFor(fromIndex, toIndex, mode))
        planMemo = PlanMemo(
            fromIndex = fromIndex,
            toIndex = toIndex,
            queueVersion = queueVersion,
            fromTiming = fromTiming,
            toTiming = toTiming,
            measuredFromMs = measured,
            transition = transition,
            avoid = lastAutoMode,
            decision = decision,
        )
        return decision
    }

    /**
     * 尾部静音的兜底跳过。
     *
     * 交叉淡化本身会在「有效内容末尾」前 fadeMs 开始，天然吃掉尾巴；这里只兜
     * **过渡不会发生**的场景：过渡关闭、单曲循环、或已经是最后一首。没有它，
     * 一首尾部留白 10 秒的歌会让用户对着静音发呆 10 秒。
     *
     * 只有静音长度超过 [TAIL_SKIP_MIN_MS] 才动手：太短的尾巴（混响、自然淡出）
     * 属于音乐的一部分，切掉反而突兀。
     */
    private fun maybeSkipTailSilence() {
        if (!transition.skipSilence || transitioning || pausePending) return
        if (currentIndex < 0) return
        val track = tracks.getOrNull(currentIndex) ?: return
        val trim = timingOf(track).trim
        if (!trim.analyzed || trim.tailMs < TAIL_SKIP_MIN_MS) return
        if (active.playbackState != Player.STATE_READY || !active.isPlaying) return

        val hasNext = when (repeatMode) {
            RepeatMode.ONE -> false
            RepeatMode.ALL -> tracks.size > 1
            RepeatMode.OFF -> currentIndex + 1 < tracks.size
        }
        // 过渡会自己处理尾巴（在计划里的淡出起点启动），这里不重复插一脚。
        // 用计划而不是「开关 + 时长」判断：短曲/新歌剩余太短时计划会说「放不下」，
        // 那时过渡根本不会发生，尾巴必须由这里兜底。
        val next = nextIndex()
        // 过渡会自己处理尾巴（在计划里的淡出起点启动），这里不重复插一脚。
        // 用计划而不是「开关 + 时长」判断：短曲/新歌剩余太短时计划会说「放不下」，
        // 那时过渡根本不会发生，尾巴必须由这里兜底。
        val willCrossfade = transition.enabled && hasNext &&
            planAndMode(currentIndex, next)?.plan?.fits == true
        if (willCrossfade) return

        val duration = active.duration
        if (duration <= 0L) return
        val contentEnd = duration - trim.tailMs
        if (contentEnd <= 0L) return
        // 留一点缓冲，避免切在最后一个混响尾巴上。
        if (active.currentPosition < contentEnd - TAIL_SKIP_GUARD_MS) return

        when {
            repeatMode == RepeatMode.ONE || (repeatMode == RepeatMode.ALL && tracks.size <= 1) -> {
                active.seekTo(trim.headMs.coerceAtLeast(0L))
                active.playWhenReady = true
            }
            hasNext -> advance(1)
            else -> {
                // 最后一首：停在有效内容末尾，而不是继续播完那段尾巴空白。
                active.pause()
                publish()
            }
        }
    }

    /**
     * 把下一首预载到 standby，等交叉淡化触发时能立刻出声。
     *
     * 幂等：已经在 standby 上（同一首、且媒体项还在）就直接返回，轮询每 50 ms 调一次
     * 也只是做一次字符串比较。只在「当前曲稳定播放 + 不在过渡中 + 不在换队列」时动作，
     * 避免和淡化抢 standby。
     *
     * 入口位置直接复用 [planFor] 的结果：与 [maybeTriggerCrossfade] 走的是同一套纯函数，
     * 所以预载的起点就是过渡真正要用的起点，触发时不用再 seek（seek 会重新预缓冲）。
     */
    private fun preloadNext() {
        if (!transition.enabled || transitioning || switchingQueue || pausePending) return
        if (currentIndex < 0 || tracks.isEmpty()) return
        if (!active.isPlaying) return

        val next = nextIndexForPreload()
        if (next == null) {
            clearPreload()
            return
        }
        val track = tracks[next]
        if (preloadedTrackId == track.stableId && standby.mediaItemCount > 0) return

        val entryMs = planAndMode(currentIndex, next)?.plan?.inStartMs?.takeIf { it >= 0L }
            ?: trimOf(track).headMs.coerceAtLeast(0L)

        // 先压静音再换源：stop() 会 flush，DSP 会把「当前目标」直接对齐——目标还停在
        // 1.0 的话，新流第一块就是满音量，这一路虽然 volume=0 也不该靠它兜底。
        standbyDsp.holdSilence()
        standby.stop()
        standby.clearMediaItems()
        standby.playWhenReady = false
        standby.setMediaItem(toMediaItem(track), entryMs)
        standby.volume = 0f
        standbyDsp.setFadeGain(0f, rampMs = 0)
        standby.prepare()
        preloadedTrackId = track.stableId
    }

    /**
     * 预载目标下标：单曲循环不做交叉（直接重播），队列已到末尾且不循环时没有下一首。
     */
    private fun nextIndexForPreload(): Int? = when {
        repeatMode == RepeatMode.ONE -> null
        repeatMode == RepeatMode.ALL && tracks.size > 1 -> (currentIndex + 1) % tracks.size
        currentIndex + 1 < tracks.size -> currentIndex + 1
        else -> null
    }

    /** 丢掉预载：队列 / 当前曲变了，standby 上那首已经不该再用。 */
    private fun clearPreload() {
        if (preloadedTrackId.isEmpty()) return
        preloadedTrackId = ""
        standbyDsp.holdSilence()
        standby.stop()
        standby.clearMediaItems()
        standby.volume = 0f
        standbyDsp.setFadeGain(0f, rampMs = 0)
    }

    /**
     * 曲末预判：active 播到距结尾 [TransitionConfig.effectiveCrossfadeMs] 之内时，
     * 启动到下一首的交叉淡化。只在过渡开启、有下一首、尚未在过渡中时触发。
     */
    private fun maybeTriggerCrossfade() {
        if (!transition.enabled || transitioning || fadeJob?.isActive == true || pausePending) return
        if (currentIndex < 0) return
        if (!active.isPlaying) return
        val hasNext = when (repeatMode) {
            RepeatMode.ONE -> false // 单曲循环不做交叉淡化，直接重播
            RepeatMode.ALL -> tracks.size > 1
            RepeatMode.OFF -> currentIndex + 1 < tracks.size
        }
        if (!hasNext) return
        val target = nextIndex()
        // 先解析模式，再用同一个值算计划：智能模式下 planFor 与曲线必须一致。
        // 缓存命中时 mode/plan 是同一个 decision，保证计划与曲线不会各算各的。
        val decision = planAndMode(currentIndex, target) ?: return
        val mode = decision.mode
        val plan = decision.plan ?: return
        // `fits == false` = 窗口放不下（短曲 / 新歌剩余太短）。
        // 让它自然播完再硬切，比「整首都压在淡化里」正常。
        if (!plan.usable || !plan.fits) return

        // 触发判据是「到达计划里的淡出起点」，而不是「距结尾还剩几秒」。
        // 后者会在尾部静音、长前奏、非整拍时长下算出不同的起点，白做对齐。
        val remaining = plan.outStartMs - active.currentPosition
        // 提前 [XFADE_ARM_LEAD_MS] 启动：给 standby 从「预载就绪」走到「真正出声」留余量。
        // 曲线由旧曲位置驱动，提前启动不会让淡出提前发生（进度为负时钳在 0）。
        if (remaining > XFADE_ARM_LEAD_MS) return
        if (remaining < -plan.fadeMs) return
        startCrossfadeTo(target, plan, mode, anchorMs = plan.outStartMs)
    }

    /**
     * 真正的交叉淡化：两路**同时出声**，旧曲从 [anchorMs] 起退场，新曲同步进场。
     *
     * 三条约束决定它为什么长这样：
     *
     *  1. **必须真叠在一起**。新曲不能等「旧曲快结束了」才开始加载——那几百毫秒里
     *     旧曲只能继续满音量往前播，等它播进尾部静音，新曲才刚从 0 起来，中间就是空的。
     *     所以下一首由 [preloadNext] 提前备好，这里只对齐入口并 `playWhenReady = true`。
     *  2. **进度按旧曲走**。用旧曲位置算 p，旧曲一定在计划的那一段里退完，不会因为
     *     新曲迟到而把整个窗口推到旧曲尾巴上；新曲迟到就把锚点后移、窗口压短，
     *     宁可短一点也不空着。
     *  3. **等新曲真的出声**再起曲线。曲线从 p=0 走、out=1，等的这几百毫秒旧曲仍是满音量，
     *     听不出异常；反过来（先淡旧曲再等新曲）就正好是用户听到的那段空隙。
     *
     * [plan] 为 null 时（手动切歌且算不出计划）退化为「配置时长 + 有效内容起点」。
     * [anchorMs] < 0 时取 `plan.outStartMs`，再不行取当前播放位置。
     */
    private fun startCrossfadeTo(
        targetIndex: Int,
        plan: TransitionPlanner.Plan? = null,
        mode: TransitionMode = resolveMode(currentIndex, targetIndex),
        anchorMs: Long = -1L,
    ) {
        if (targetIndex !in tracks.indices) return
        transitioning = true
        pendingIndex = targetIndex
        // 每次过渡重新计时，进度只从这一轮算。
        lastTransitionP = 0f
        lastXfadeLogMs = 0L
        // 记为「上一次用过的手法」，下一次智能选择会避开它——
        // 连听十几首时，同一个接缝手法不重复出现，这是用户能直接听出来的差别。
        if (transition.mode.isDeferred) lastAutoMode = mode

        var fadeMs = plan?.fadeMs?.takeIf { it > 0L } ?: transition.effectiveCrossfadeMs
        // 旧曲的淡出起点：计划给的 outStartMs，或调用方指定的「此刻」。
        var anchor = when {
            anchorMs >= 0L -> anchorMs
            plan != null -> plan.outStartMs
            else -> active.currentPosition
        }
        // 旧曲有效内容到哪儿结束：planner 保证 outStart + fade ≤ fromEnd，反推即可。
        // 只用于迟到裁剪，所以算不出来时（没有计划）就不裁。
        val contentEnd = plan?.let { it.outStartMs + it.fadeMs }?.takeIf { it > 0L } ?: 0L
        val beatMs = beatMsOf(currentIndex)
        // 新曲从计划入场点起播：既跳过开头静音，又落在它自己的小节头上。
        val headMs = plan?.inStartMs?.takeIf { it >= 0L }
            ?: trimOf(tracks[targetIndex]).headMs.coerceAtLeast(0L)

        // 过渡起点日志：真机反馈「过渡中声音变小 / 中间有空隙 / 切完暴涨」时，
        // 靠这几行判断是模式、窗口、锚点，还是预载没命中。
        // adb logcat -s FoliaXfade
        val track = tracks[targetIndex]
        val reuse = preloadedTrackId == track.stableId && standby.mediaItemCount > 0 &&
            standby.playbackState != Player.STATE_IDLE
        Log.i(
            TAG,
            "xfade start mode=$mode fade=${fadeMs}ms inStart=$headMs anchor=$anchor " +
                "out=${active.currentPosition}/${active.duration} preloaded=$reuse",
        )

        // 回声：先配好延迟线，湿声由淡化循环从 0 推上去（顺序保证不会先出声再配参）。
        if (mode == TransitionMode.ECHO_OUT) {
            activeDsp.setEcho(
                enabled = true,
                delayMs = beatMs.coerceIn(ECHO_MIN_DELAY_MS, ECHO_MAX_DELAY_MS),
                feedback = ECHO_FEEDBACK,
            )
        }

        // 顺序同 loadActive：先压静音、再装载、最后才允许出声，否则第一块满音量。
        standbyDsp.holdSilence()
        if (reuse) {
            // 预载命中：只对齐入口。偏差很小时不 seek —— seek 会让 ExoPlayer
            // 重新预缓冲，预载就白做了（那正是空隙的来源）。
            if (abs(standby.currentPosition - headMs) > PRELOAD_SEEK_TOLERANCE_MS) {
                standby.seekTo(headMs)
            }
        } else {
            standby.stop()
            standby.clearMediaItems()
            standby.playWhenReady = false
            standby.setMediaItem(toMediaItem(track), headMs)
            standby.prepare()
        }
        standby.volume = volume
        standbyDsp.setFadeGain(0f, rampMs = 0)
        standby.playWhenReady = true
        preloadedTrackId = ""
        // 共同时钟钉在新曲入场点：等它 READY 后由 publish 接着外推。
        clock.freezeAt(headMs)

        fadeJob = scope.launch {
            // 等新曲**真的出声**。预载命中时二三十毫秒；没命中（刚换队列 / 刚切歌）
            // 可能几百毫秒。这期间旧曲保持满音量，不会出现「旧曲先退、新曲还没来」的空隙。
            val waitBegin = System.currentTimeMillis()
            while (isActive && !standby.isPlaying &&
                System.currentTimeMillis() - waitBegin < XFADE_MAX_WAIT_MS
            ) {
                delay(POLL_STEP_MS)
            }
            if (!isActive) return@launch

            // 迟到裁剪：新曲出声时旧曲可能已经越过锚点。把锚点挪到当下，
            // 并把窗口压进旧曲剩下的有效内容里——宁可短一点，也不要交叉结束时
            // 旧曲早已播进尾部静音（那一段就是用户听到的「留白」）。
            val drift = active.currentPosition - anchor
            if (drift > XFADE_LATE_TOLERANCE_MS) anchor = active.currentPosition
            if (contentEnd > 0L) {
                val room = contentEnd - anchor - CROSSFADE_END_GUARD_MS
                if (room <= MIN_CROSSFADE_MS) {
                    // 旧曲有效内容已经不够叠了：压到最短，至少不是一刀切。
                    fadeMs = MIN_CROSSFADE_MS
                } else if (fadeMs > room) {
                    fadeMs = room
                }
            }
            val timing = TransitionTiming(beatMs = beatMs, fadeMs = fadeMs)
            if (drift > XFADE_LATE_TOLERANCE_MS || fadeMs != plan?.fadeMs) {
                Log.i(TAG, "xfade late drift=${drift}ms -> anchor=$anchor fade=${fadeMs}ms")
            }

            while (isActive) {
                // 进度取**旧曲**的位置：旧曲一定在计划的那一段里退完，不会因为新曲迟到
                // 而把整个窗口推到旧曲尾巴上。新曲同时也在走，两首就是真正叠在一起。
                val played = (active.currentPosition - anchor).coerceAtLeast(0L)
                var p = if (fadeMs <= 0L) 1f else (played.toFloat() / fadeMs).coerceIn(0f, 1f)
                // 旧曲有效内容比计划还短、已经自然播完：直接收尾，别卡在 p<1 空转。
                if (active.playbackState == Player.STATE_ENDED) p = 1f
                // 曲线只许前进：缓冲回退时 currentPosition 会退一两帧，跟着算就是一次抖动。
                if (p < lastTransitionP) p = lastTransitionP else lastTransitionP = p
                val fx = TransitionFxCurve.at(mode, p, timing)
                activeDsp.setFadeGain(fx.outGain)
                standbyDsp.setFadeGain(fx.inGain)
                activeDsp.setTransitionFilter(fx.outFilter.kind, fx.outFilter.cutoffHz)
                standbyDsp.setTransitionFilter(fx.inFilter.kind, fx.inFilter.cutoffHz)
                if (fx.outSpeed < 1f) applySpinSpeed(fx.outSpeed)
                if (mode == TransitionMode.ECHO_OUT) activeDsp.setEchoWet(fx.outEcho)
                // 每 500 ms 打一行：p / 曲线给出的两路增益 / 两路 DSP 的实际增益。
                // 三者应当同步；若 DSP 实际值长期低于曲线值，问题在增益链路而不是曲线。
                if (played - lastXfadeLogMs >= XFADE_LOG_STEP_MS) {
                    lastXfadeLogMs = played
                    Log.i(
                        TAG,
                        "xfade p=${"%.3f".format(p)} out=${"%.3f".format(fx.outGain)}" +
                            " in=${"%.3f".format(fx.inGain)}" +
                            " dsp=${"%.3f".format(activeDsp.currentGain())}" +
                            "/${"%.3f".format(standbyDsp.currentGain())} pos=$played",
                    )
                }
                if (p >= 1f) break
                delay(POLL_STEP_MS)
            }
            if (!isActive) return@launch
            // 收尾：新曲正式接任（旧曲停掉、新曲满音量、交换角色）。
            // 先把 fadeJob 置空，免得 finishTransitionNow 把这个正在跑协程取消掉。
            Log.i(
                TAG,
                "xfade finish p=${"%.3f".format(lastTransitionP)}" +
                    " dsp=${"%.3f".format(activeDsp.currentGain())}" +
                    "/${"%.3f".format(standbyDsp.currentGain())}",
            )
            fadeJob = null
            finishTransitionNow()
            publish()
        }
    }

    /**
     * 下发给 ExoPlayer 的减速倍率。
     *
     * 速度与音高同时降（`pitch = speed`）才是黑胶停转；只降 speed 会变成
     * 「慢放但不变调」，ExoPlayer 默认就保持音高，那听起来只是拖沓，不是刹车。
     * 同时降 pitch 会让 Sonic 多做一层重采样，音质略糊——这正是这个模式的听感。
     */
    private fun applySpinSpeed(speed: Float) {
        val s = speed.coerceIn(SPIN_MIN_SPEED, 1f)
        if (abs(s - lastSpinSpeed) < SPIN_SPEED_STEP) return
        lastSpinSpeed = s
        active.setPlaybackParameters(PlaybackParameters(s, s))
    }

    /** 旧曲的拍长（毫秒）；没分析出 BPM 时回落 120 BPM。 */
    private fun beatMsOf(index: Int): Float {
        val t = tracks.getOrNull(index)?.let { timingOf(it) } ?: return DEFAULT_BEAT_MS
        return TransitionTiming.safeBeatMs(t.beatMs)
    }

    /**
     * 切歌（非淡化路径 / 用户手动切）。淡化开启时，手动切也走短交叉；
     * 关闭时直接换源硬切，行为与单实例一致。
     */
    private fun advance(delta: Int) {
        if (tracks.isEmpty()) return
        // 淡化途中手动切歌：先把这次过渡一次性走完（新曲已经算当前曲），再从这里继续切。
        finishTransitionNow()
        cancelPendingSeek()
        clearPausePending()
        val target = when {
            delta > 0 -> nextIndex()
            else -> previousIndex()
        }
        if (target == currentIndex || target !in tracks.indices) return

        val canCrossfade = transition.enabled && transition.effectiveCrossfadeMs > 0L &&
            active.playbackState == Player.STATE_READY && active.isPlaying
        if (canCrossfade) {
            val mode = resolveMode(currentIndex, target)
            // 手动切歌是「我现在就要听下一首」，不是「帮我把两首编排在一起」。
            // 用完整窗口（默认 5 s，自动混音可达 12 s）会把两首混很久：旧曲一路淡出，
            // 新曲又可能从很轻的前奏开始，主观就是「切完声音变小、过一会儿才回来」。
            // 压到 900 ms 内：断口仍被斜坡抹掉，但听不出「混合」这件事。
            val plan = planFor(currentIndex, target, mode)?.let { p ->
                if (p.fadeMs > MANUAL_FADE_MS) p.copy(fadeMs = MANUAL_FADE_MS) else p
            }
            // 锚点必须是「旧曲此刻的位置」：计划里的 outStartMs 是按整首算出来的，
            // 与用户点下按钮的那一刻无关。
            startCrossfadeTo(target, plan, mode, anchorMs = active.currentPosition)
        } else {
            switchTo(target, 0L)
        }
    }

    private fun nextIndex(): Int = when {
        currentIndex + 1 < tracks.size -> currentIndex + 1
        repeatMode == RepeatMode.ALL -> 0
        else -> currentIndex
    }

    private fun previousIndex(): Int =
        if (currentIndex - 1 >= 0) currentIndex - 1 else currentIndex

    private fun loadActive(track: Track, positionMs: Long, autoPlay: Boolean) {
        // 换源前把任何「针对旧曲的未决动作」收掉：暂停淡出计时若留到这一刻，
        // 会在新曲起播 100 ms 后把它 pause 掉；待落下的 seek 也会打到新曲上。
        clearPausePending()
        cancelPendingSeek()
        // 从 0 起播时跳过开头静音；恢复现场（positionMs > 0）尊重用户停在的位置。
        val startMs = if (positionMs > 0L) positionMs
        else trimOf(track).headMs.coerceAtLeast(0L)
        // 换源前先把增益压到静音。stop() 会 flush，DSP 会把「当前目标」直接对齐；
        // 若目标还停在上一次的 1.0，新流的第一块就是满音量——这正是换歌时那声爆响。
        activeDsp.holdSilence()
        active.playWhenReady = autoPlay
        active.stop()
        active.clearMediaItems()
        active.setMediaItem(toMediaItem(track), startMs)
        active.prepare()
        active.volume = volume
        // flush 之后 DSP 已对齐到 0；这里再显式确认一次，避免 configure 顺序差异。
        activeDsp.setFadeGain(0f, rampMs = 0)
        standby.volume = 0f
        standbyDsp.setFadeGain(0f, rampMs = 0)
        // 当前曲换了，standby 上预载的那首（旧队列的下一首）不再可信，下一轮轮询重备。
        preloadedTrackId = ""
        // 换源：波形已断，滤波立即清掉（不要扫回，否则新曲开头发闷）。
        resetTransitionFilters(immediate = true)
        // 换曲瞬间把共同时钟钉到新曲起点（暂停外推，等真正 READY 再由采样接管）。
        clock.freezeAt(startMs)
        // 起播统一在这里淡入：所有换源入口（setQueue / switchTo / playAt / removeAt / enqueue）
        // 都经过这里，不会再有某个分支忘了把增益从 0 推回 1（删当前曲曾因此静音），
        // 也不会和 ViewModel 的 setVolume 淡入叠成两层。
        if (autoPlay) {
            if (transition.playbackFade) activeDsp.setFadeGain(1f, PLAYBACK_FADE_MS)
            else activeDsp.setFadeGain(1f, rampMs = 0)
        }
    }

    /**
     * 开启/关闭实时取样。
     *
     * 只 tap **当前出声的那一路**：过渡期间 standby 也在响，但视效跟随主曲更稳定
     * （否则画面会在换边瞬间从一首歌的律动跳到另一首）。
     */
    fun setRealtimeTap(enabled: Boolean) {
        realtimeTapWanted = enabled
        activeDsp.setTapEnabled(enabled)
        standbyDsp.setTapEnabled(false)
    }

    /** 读走当前 active 的取样；没有数据返回 0。 */
    fun drainRealtimeTap(out: FloatArray): Int = activeDsp.drainTap(out)

    /** 当前 active 的采样率；还没配置时返回 0，调用方自行兜底。 */
    fun realtimeSampleRate(): Int = activeDsp.sampleRateHz

    /**
     * 两路滤波一并旁路。过渡结束、换边、中止、装新曲时都要调。
     *
     * [immediate] 决定「怎么旁路」：
     *  - `false`（默认）：交给 DSP 把截止频率扫回全开再关。过渡被中途走完时正需要它
     *    ——滤波还停在 800 Hz 的旧曲突然恢复全频，就是那声「音量暴涨」；
     *  - `true`：立刻断掉。只给换源用：波形本来就断了，再扫一遍只会让新曲开头发闷。
     */
    private fun resetTransitionFilters(immediate: Boolean = false) {
        if (immediate) {
            activeDsp.clearTransitionFilter()
            standbyDsp.clearTransitionFilter()
        } else {
            activeDsp.setTransitionFilter(FilterKind.NONE, 0f)
            standbyDsp.setTransitionFilter(FilterKind.NONE, 0f)
        }
        // 减速刹车把旧曲留在 0.55 倍速：换边 / 中止必须复位，否则下一首一开口就是慢的。
        if (lastSpinSpeed != 1f) {
            lastSpinSpeed = 1f
            active.setPlaybackParameters(PlaybackParameters.DEFAULT)
            standby.setPlaybackParameters(PlaybackParameters.DEFAULT)
        }
        // 回声湿声归零；延迟缓冲保留，下次过渡直接复用（释放重建会白压一次 GC）。
        activeDsp.setEchoWet(0f)
        standbyDsp.setEchoWet(0f)
    }

    /**
     * 焦点只给 active，standby 恒不请求。
     *
     * 两个 ExoPlayer 各自带 AudioFocusManager；淡化时待命那路一旦播放就会请求焦点，
     * 系统随即给正在响的那路发 LOSS，ExoPlayer 会把它暂停——过渡直接断在开头。
     * 所以按角色下发，并在每次换边后重下发（[swapRoles]）。
     */
    private fun applyAudioFocusRoles() {
        active.setAudioAttributes(audioAttributes, focusEnabled)
        standby.setAudioAttributes(audioAttributes, false)
    }

    /** 交换 active/standby：新曲升为 active，旧曲降为 standby 并静音、卸载。 */
    private fun swapRoles() {
        val oldActive = active
        val oldActiveDsp = activeDsp
        active = standby
        activeDsp = standbyDsp
        standby = oldActive
        standbyDsp = oldActiveDsp

        active.volume = volume
        // 自然走完时新曲增益已在 1，直接落定；中途被打断（手动切歌、暂停）则从
        // **DSP 的实际增益**补上去。不能用 lastInGain：它是协程最后一次写入的值，
        // 可能落后一整帧，甚至还是初始的 0（协程没来得及跑第一轮）——那会让新曲
        // 从静音 120 ms 冲到满，听起来正是「音量突然暴涨」。
        if (activeDsp.currentGain() >= 0.999f) {
            activeDsp.setFadeGain(1f, rampMs = 0)
        } else {
            activeDsp.setFadeGain(1f, FINISH_RAMP_MS)
        }
        standby.volume = 0f
        standbyDsp.setFadeGain(0f, rampMs = 0)
        // 滤波状态必须清掉：接任的那一路刚才可能是「被低通到 300 Hz」的旧曲，
        // 不清的话新曲一开口就是闷的，要等下一次过渡才会自己恢复。
        resetTransitionFilters()
        // 取样跟着走到新的 active 上，旧的那路立刻关掉。
        activeDsp.setTapEnabled(realtimeTapWanted)
        standbyDsp.setTapEnabled(false)
        standby.stop()
        standby.clearMediaItems()
        // 换边后 standby 上什么都没有了，等下一轮轮询把新的「下一首」备进去。
        preloadedTrackId = ""
        // 角色换了：焦点跟着走到新的 active 上（旧的那路已停，不会再来抢）。
        applyAudioFocusRoles()
    }

    /**
     * 把正在进行的交叉淡化**一次性走完**：新曲立刻成为当前曲，旧曲停掉。
     *
     * 用于「用户在过渡期间动了手」（暂停 / 拖进度 / 切歌 / 关掉过渡）。语义是
     * 「这次过渡结束了」，而不是「回退到旧曲」——新曲已经响了，用户按的就是当下。
     */
    private fun finishTransitionNow() {
        if (!transitioning) {
            fadeJob?.cancel()
            fadeJob = null
            return
        }
        fadeJob?.cancel()
        fadeJob = null
        if (pendingIndex in tracks.indices) currentIndex = pendingIndex
        pendingIndex = -1
        transitioning = false
        // 从新曲当下的实际增益接着补满，而不是一步拉到 1.0。
        swapRoles()
    }

    /**
     * 丢弃正在进行的交叉淡化：回退到旧曲，把淡入那一路停掉卸载。
     *
     * 关键副作用是**把 standby 停掉**：它已经 playWhenReady=true，不掐掉就会两首同时响。
     * 用在「当前曲整体被替换/清空」（换队列、clear、删掉当前曲）这类场景：
     * 淡入的那首根本不在新队列里，不能让它接任。
     */
    private fun abortTransition() {
        val wasTransitioning = transitioning
        fadeJob?.cancel()
        fadeJob = null
        transitioning = false
        pendingIndex = -1
        if (wasTransitioning) {
            standbyDsp.holdSilence()
            standby.stop()
            standby.clearMediaItems()
            standby.volume = 0f
            preloadedTrackId = ""
            // 旧曲（也就是现在的 active）可能正被淡到 0.6，回到满音量要走一小段斜坡，
            // 不能一步对齐——那一下就是「啪」。120 ms 与暂停淡出同量级。
            activeDsp.setFadeGain(1f, ABORT_RAMP_MS)
        }
        resetTransitionFilters()
    }

    /** 卸载两路里的媒体但不释放实例（空队列 / 删空时用）。 */
    private fun releaseMedia() {
        clearPausePending()
        cancelPendingSeek()
        active.stop()
        active.clearMediaItems()
        standby.stop()
        standby.clearMediaItems()
        standbyDsp.setFadeGain(0f, rampMs = 0)
        activeDsp.setFadeGain(1f, rampMs = 0)
        preloadedTrackId = ""
        clock.reset()
    }

    /**
     * 给其中一路播放器装监听器。[self] 是注册时那一路的实例：
     * 换边（[swapRoles]）后引用会变，只有此刻仍担任 active 的那一路才处置曲末 / 起播 / 错误。
     * 两路的事件都照常 [publish]，因为过渡期间进度取自正在淡入的那一路。
     */
    private fun listenerFor(self: ExoPlayer) = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            // handleStateChange 内部会 publish；standby 只更新快照，不做队列推进。
            if (self === active) handleStateChange() else publish()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (self === active && active.isPlaying == isPlaying) onIsPlayingChanged?.invoke(isPlaying)
            publish()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (self === active) {
                onPlayerError?.invoke(error)
            } else {
                // 待命路预载失败：清掉这次预载，不打断当前曲；等真正轮到它时
                // 再由 active 路径按正常错误处理。
                // 过渡中 standby 已经是正在淡入的新曲，此时不能掐掉它。
                onDiagnostic?.invoke(
                    "Xfade",
                    "待命路预载失败（transitioning=$transitioning）：${error.errorCodeName} ${error.message.orEmpty()}",
                )
                if (!transitioning) clearPreload()
            }
            publish()
        }
    }

    private fun handleStateChange() {
        publish()
        // 交叉淡化在飞时旧曲到 ENDED 是预期内的（淡出尾巴），不能在这里再触发一次切歌。
        if (transitioning) return
        // 到达曲末（非淡化、或单曲循环）时自动前进。
        if (active.playbackState == Player.STATE_ENDED) {
            when (repeatMode) {
                RepeatMode.ONE -> {
                    active.seekTo(0L)
                    active.playWhenReady = true
                }
                RepeatMode.ALL -> advance(1)
                RepeatMode.OFF -> if (currentIndex + 1 < tracks.size) advance(1)
            }
        }
    }

    private fun touchQueue() {
        queueVersion += 1
        _queue.value = tracks.toList()
        publish()
    }

    private fun publish() {
        if (released || switchingQueue) return
        // 过渡期间「当前曲」是正在淡入的那一路：用户听到的新曲已经开始了，
        // 进度条也该从它这里取（0 → 走），否则会在淡化最后一刻再跳一次。
        val source = if (transitioning) standby else active
        val index = if (transitioning) pendingIndex else currentIndex
        val state = source.playbackState
        val track = tracks.getOrNull(index)
        val measured = source.duration.let { if (it == C.TIME_UNSET || it <= 0L) 0L else it }
        // 时长锁定（见 [durationLockMs]）：换曲后第一次拿到的非零值就固定，
        // 避免「过渡中只能读元信息、过渡后能读实测」造成的比例跳变。
        if (track?.stableId != durationTrackId) {
            durationTrackId = track?.stableId
            durationLockMs = 0L
        }
        if (durationLockMs <= 0L) {
            durationLockMs = if (measured > 0L) measured else (track?.durationMs ?: 0L)
        }
        val duration = durationLockMs
        // 暂停淡出期间逻辑上已经是暂停（状态先走，见 [pausePending]）。
        val playingNow = source.playWhenReady && !pausePending
        // 合并窗口内（见 [seekTo]）先报目标位置：进度条 / 时钟 / 通知不用等真实
        // seek 落下才跳过去，也不会在 await 期间被轮询拽回旧位置。
        val pendingSeek = pendingSeekMs.takeIf { it >= 0L }
        val position = (pendingSeek ?: source.currentPosition).coerceAtLeast(0L)
        val status = when {
            state == Player.STATE_IDLE -> PlaybackStatus.IDLE
            state == Player.STATE_BUFFERING -> PlaybackStatus.PREPARING
            state == Player.STATE_READY ->
                if (playingNow) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
            state == Player.STATE_ENDED -> PlaybackStatus.ENDED
            else -> PlaybackStatus.IDLE
        }
        // 统一音频时钟：全应用只此一个时间源。过渡中它跟随淡入那一路，
        // 换边后是同一个实例，位置连续，不会跳。
        // 过渡中若新曲还没 READY，`currentPosition` 还是 0（seek 尚未落定），
        // 不能拿它覆盖 [AudioClock.freezeAt] 设好的 headMs，否则进度会先掉到 0 再弹回。
        if (!transitioning || state == Player.STATE_READY) {
            clock.onSample(
                positionMs = if (state == Player.STATE_ENDED) duration else position,
                playing = playingNow,
                speed = source.playbackParameters.speed,
                advancing = state == Player.STATE_READY && pendingSeek == null,
            )
        }
        val snapshot = PlaybackSnapshot(
            status = status,
            playWhenReady = playingNow,
            positionMs = if (state == Player.STATE_ENDED) duration else position,
            durationMs = duration,
            bufferedPositionMs = source.bufferedPosition.coerceAtLeast(position),
            currentTrack = track,
            queueIndex = index,
            queueSize = tracks.size,
            repeatMode = repeatMode,
            shuffleEnabled = shuffleEnabled,
            playbackSpeed = source.playbackParameters.speed,
        )
        // StateFlow 用 equals 去重：暂停 / 停在原地时这里不会触发下游重组。
        _snapshot.value = snapshot

        // 结构指纹只装「通知/锁屏需要重建」的字段，不含逐帧变化的进度。
        val key = StructureKey(
            status = status,
            playWhenReady = playingNow,
            trackId = track?.stableId,
            index = index,
            queueSize = tracks.size,
            durationMs = duration,
            repeatMode = repeatMode,
            shuffleEnabled = shuffleEnabled,
            speed = snapshot.playbackSpeed,
        )
        // 拖动进度 / 通知 seek 会让位置瞬间跳变：必须刷新门面，否则系统进度会沿旧基准外推。
        val jumped = abs(position - lastPublishedPosition) > SEEK_DISCONTINUITY_MS
        val structureChanged = key != lastStructureKey || jumped
        lastStructureKey = key
        lastPublishedPosition = position
        onStateChanged?.invoke(structureChanged)
    }

    /**
     * 影响 MediaSession / 系统通知的结构字段（不含逐帧变化的进度）。
     *
     * 只要它不变，门面（[CrossfadePlayer]）就无需重建 State——进度交给 media3 的
     * PositionSupplier 外推，通知与锁屏不会因为「位置多了 50ms」而反复刷新。
     */
    private data class StructureKey(
        val status: PlaybackStatus,
        val playWhenReady: Boolean,
        val trackId: String?,
        val index: Int,
        val queueSize: Int,
        val durationMs: Long,
        val repeatMode: RepeatMode,
        val shuffleEnabled: Boolean,
        val speed: Float,
    )

    private companion object {
        /**
         * 硬切换曲时的淡出/淡入时长。
         *
         * 60 ms 淡出 + 90 ms 淡入（见 [PLAYBACK_FADE_MS]）：足够抹掉断口，又不会被感知成「慢」。
         * 以前是 90 + 180 ms，再加 ViewModel 的 216 ms 音量淡入，一次切歌要 ~0.5 s 才到满音量。
         */
        const val SWITCH_FADE_OUT_MS = 60L

        /**
         * 位置轮询间隔。
         *
         * 从 200 ms 降到这里是为了硬切：它的窗口只有 30 ms，200 ms 的轮询会让切点
         * 最多晚一整拍才落下，听感就是「切在小节中间」。50 ms 对普通淡化也更准，
         * 代价只是每秒多几次 currentPosition 读取（不入库、不发网络）。
         */
        const val POSITION_POLL_MS = 50L
        const val POLL_STEP_MS = 16L

        /** 暂停 / 曲终 / 空闲时的采样间隔：没有进度可采，降到 1s 省电。 */
        const val IDLE_POLL_MS = 1_000L

        /** 位置一次跳变超过它即视为 seek（而非正常播放推进），需要强制刷新门面。 */
        const val SEEK_DISCONTINUITY_MS = 1_500L

        /**
         * 起播 / 恢复播放的淡入时长。
         *
         * 250 ms 太长：用户按下播放时先有近 1/4 秒是在爬坡，主观就是「有延迟」。
         * 90 ms 仍然能把 1→0 的阶跃摊成约 4300 个采样点（48 kHz），不会出咔哒声，
         * 又已经落在「按下就出声」的感知范围内。
         */
        const val PLAYBACK_FADE_MS = 90L

        /**
         * 暂停淡出时长。
         *
         * 独立于起播淡入：暂停要的是「立刻停」，60 ms 足够消除硬截断的爆音，
         * 又不会让用户等半拍才安静下来。真正 `active.pause()` 在
         * [PAUSE_FADE_MS] + [PAUSE_SETTLE_MS] 后落下，而状态在按下的瞬间就发布。
         */
        const val PAUSE_FADE_MS = 60L

        /**
         * 连续 seek 的合并窗口。
         *
         * 进度条松手、歌词连点、外部 Provider 连续下发都可能在几十毫秒内送出多个目标。
         * 每次真正的 ExoPlayer.seekTo 都会 flush 音频管线（重定位 + 重新预缓冲）；
         * 合并到一帧左右只执行最后一次，既不影响跟手感，又不会把音频切得「抽搐」。
         */
        const val SEEK_COALESCE_MS = 16L

        /** 距离当前播放位置小于它就不再下发 seek：避免无意义的命中 flush。 */
        const val SEEK_NOOP_TOLERANCE_MS = 100L

        /**
         * 交叉淡化提前启动的余量。
         *
         * 预载命中时新曲从「就绪」到「出声」只要二三十毫秒，但 ExoPlayer 的第一块
         * 音频要经过一次 AudioTrack 唤醒，偶发能拖到一两百毫秒。提前 250 ms 启动，
         * 这段延迟被吃在「旧曲满音量继续播」里，用户听不到。
         */
        const val XFADE_ARM_LEAD_MS = 250L

        /**
         * 等新曲出声的上限。
         *
         * 超过它就认定「这次没法真叠」，转而裁剪窗口而不是继续等：继续等只会让旧曲
         * 播出有效内容，留下那段空白——那正是要消灭的东西。
         */
        const val XFADE_MAX_WAIT_MS = 600L

        /** 新曲出声时旧曲已越过锚点超过它，就把锚点挪到当下（窗口整体后移）。 */
        const val XFADE_LATE_TOLERANCE_MS = 80L

        /** 交叉结束前给旧曲有效内容留的余量：不压在最后一个混响尾巴上。 */
        const val CROSSFADE_END_GUARD_MS = 120L

        /** 兜底的最短交叉：旧曲内容已经不够叠时，至少留这么长，保证不是一刀切。 */
        const val MIN_CROSSFADE_MS = 400L

        /** 预载复用时的入口容差：偏差小于它就不 seek（seek 会重新预缓冲）。 */
        const val PRELOAD_SEEK_TOLERANCE_MS = 60L

        /**
         * 暂停淡出结束后，再多等一小段才真正 `pause()`。
         *
         * 音频淡出由 DSP 按帧推进，主线程这里的 delay 只是「大致到点了」。多留 16 ms
         * （约一个音频块）让最后一小段斜坡确实送进 AudioTrack，避免在还剩几个 dB 时截断。
         */
        const val PAUSE_SETTLE_MS = 16L

        /**
         * 过渡被中途走完时，把新曲从当下增益补到满音量所用的时间。
         *
         * 原来是 120 ms：从三成增益补到满只有 0.12 秒，等于「突然变大」——用户反馈
         * 的「切歌时声音暴涨」有一半来自这里。250 ms 与起播淡入同量级：能听出是
         * 「推上来」而不是「跳上来」，又不会让用户觉得新曲迟迟不出声。
         */
        const val FINISH_RAMP_MS = 250L

        /** 过渡诊断日志的 TAG：`adb logcat -s FoliaXfade` 直接看。 */
        const val TAG = "FoliaXfade"

        /** 过渡诊断日志的间隔（按新曲已播毫秒算）：一次过渡约 5~10 行。 */
        const val XFADE_LOG_STEP_MS = 500L

        /** 中止过渡后把旧曲推回满音量的时长：不能一步对齐，那一下就是「啪」。 */
        const val ABORT_RAMP_MS = 120L

        /**
         * 手动切歌的交叉窗口。
         *
         * 用户点「下一首」要的是立刻换歌，不是把两首编排在一起。用完整窗口
         * （默认 5 s、自动混音 8 拍以上）会长时间停在「两首都半音量」的状态，
         * 新曲若从前奏起步，主观响度还会更低。900 ms 足够抹掉断口。
         */
        const val MANUAL_FADE_MS = 900L

        /** 尾部静音短于它就不跳：混响、自然淡出都属于音乐本身。 */
        const val TAIL_SKIP_MIN_MS = 1_500L

        /** 距有效内容末尾的缓冲，避免切在最后一个混响尾巴上。 */
        const val TAIL_SKIP_GUARD_MS = 250L

        /** 自动混音的最短窗口：8 拍约等于两个小节，混合才听得出「编排」而不是「接缝」。 */
        const val AUTOMIX_MIN_BEATS = 8

        /** 节奏类模式（门控 / 双曲叠加）的最短窗口：4 拍一小节。 */
        const val RHYTHMIC_MIN_BEATS = 4

        /** 没检测出 BPM 时的拍长（120 BPM）。 */
        const val DEFAULT_BEAT_MS = 500f

        /** 减速刹车的下限：再低 Sonic 的音质会露出明显毛刺。 */
        const val SPIN_MIN_SPEED = 0.5f

        /** 减速倍率的最小下发步长：小于它就不调 ExoPlayer，避免逐帧重建 Sonic。 */
        const val SPIN_SPEED_STEP = 0.015f

        /** 回声延迟取一拍，但夹在 180..900 ms：太短是梳状滤波，太长就听不出「跟着拍」。 */
        const val ECHO_MIN_DELAY_MS = 180f
        const val ECHO_MAX_DELAY_MS = 900f

        /** 回声反馈：0.36 大约 6 次重复后降到 -18 dB，够听到「尾巴」又不糊。 */
        const val ECHO_FEEDBACK = 0.36f
    }
}
