package dev.folia.engine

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
import dev.folia.domain.model.CrossfadeCurve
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
     * 过渡中「新曲那一路」最近一次的增益。
     *
     * 收尾要用它做平滑：过渡只走了三成时（用户手动切歌 / 暂停）如果直接把新曲拉到 1.0，
     * 就是一次听得出来的「音量突然变大」；从这里接着往上补，才没有跳变。
     */
    private var lastInGain = 1f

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
     * 正在淡入的那一首在 [tracks] 里的下标；未在过渡时为 -1。
     *
     * 为什么不直接把 [currentIndex] 在淡化开始时就改掉：淡化期间「当前曲」的进度要读
     * **淡入那一路**（新曲从 0 开始），而真正的当前音频还在旧那一路的 `active` 上。
     * 两个下标分开存，[publish] 才能在过渡期间对外报「新曲、位置 0」，与用户看到的
     * （新曲已经开始响了）一致，也不会在淡化结束那一刻再跳一次。
     */
    private var pendingIndex = -1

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

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) = handleStateChange()
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // 只有 active 出声才算「在播」；standby 在淡化时会短暂出声，不算。
                if (active.isPlaying == isPlaying) onIsPlayingChanged?.invoke(isPlaying)
                publish()
            }
            override fun onPlayerError(error: PlaybackException) {
                onPlayerError?.invoke(error)
                publish()
            }
        }
        active.addListener(listener)
        standby.addListener(listener)

        scope.launch {
            while (isActive && !released) {
                publish()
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
        val fadeEnabled = transition.enabled && transition.playbackFade
        val load = {
            switchingQueue = false
            loadActive(target, startPositionMs, autoPlay)
            when {
                // 起播做一次淡入（不重叠，从 0 升到目标音量）。
                autoPlay && fadeEnabled -> {
                    active.volume = volume
                    activeDsp.setFadeGain(0f)
                    fadeGain(activeDsp, from = 0f, to = 1f, durationMs = PLAYBACK_FADE_MS)
                }
                else -> activeDsp.setFadeGain(1f)
            }
            touchQueue()
        }
        if (autoPlay && wasPlaying && fadeEnabled) {
            // 换队列（点专辑/歌单播放）与切歌一样是硬换源：先 90 ms 淡出再装新曲，
            // 否则正响着的那一路会在任意相位被 stop() 截断，听感是一声爆响。
            switchingQueue = true
            fadeGain(activeDsp, from = 1f, to = 0f, durationMs = SWITCH_FADE_OUT_MS) { load() }
        } else {
            load()
        }
    }

    fun play() {
        if (currentIndex < 0) return
        // stop() 之后是 IDLE、曲终之后是 ENDED：这两种状态直接 playWhenReady 不会出声，
        // 必须先回到「装好、可播」的状态（老实现里对应 ensurePrepared + 曲终 seek 0）。
        when (active.playbackState) {
            Player.STATE_IDLE -> active.prepare()
            // 曲终再按播放：回到有效内容起点，而不是从文件的 0（可能还是一段空白）。
            Player.STATE_ENDED ->
                active.seekTo(trimOf(tracks.getOrNull(currentIndex)).headMs.coerceAtLeast(0L))
        }
        if (transition.enabled && transition.playbackFade) {
            active.volume = volume
            active.playWhenReady = true
            fadeGain(activeDsp, from = 0f, to = 1f, durationMs = PLAYBACK_FADE_MS)
        } else {
            activeDsp.setFadeGain(1f)
            active.playWhenReady = true
        }
        publish()
    }

    fun pause() {
        // 淡化途中暂停：先把这次过渡一次性走完再暂停（新曲已经是当前曲，停在它上面），
        // 然后做一次短淡出。不能只是「掐掉淡入」，那样旧曲会留在半音量上无处可去。
        finishTransitionNow()
        if (!transition.enabled || !transition.playbackFade) {
            active.pause()
            publish()
            return
        }
        // 暂停做一次短淡出再真的暂停，避免硬切爆音。
        fadeGain(activeDsp, from = 1f, to = 0f, durationMs = PLAYBACK_FADE_MS) {
            active.pause()
            publish()
        }
    }

    /** 媒体会话的 stop：回到 IDLE（通知随之收起）。再 play 时由 [play] 重新 prepare。 */
    fun stop() {
        abortTransition()
        active.stop()
        standby.stop()
        standby.clearMediaItems()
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
        switchTo(index, 0L)
    }

    /**
     * 硬切场景（点队列某首、关闭过渡时的上/下一首）的换源。
     *
     * 直接 `stop() + setMediaItem` 会把正在出声的波形在任意相位上截断，接上满音量的
     * 新曲——听感就是「啪/炸」一下。这里先做 ~90 ms 淡出再换源，换完从 0 淡入 ~180 ms：
     * 总延迟不到 0.3 s，用户感觉仍是「立刻切」，但断口被斜坡抹掉了。
     *
     * 过渡开启且当前在播时，正常切歌本来就走交叉淡化，走不到这里；
     * 这条路径只在「过渡被关掉 / 当前是暂停或未就绪」时兜底。
     */
    private fun switchTo(index: Int, positionMs: Long) {
        val track = tracks.getOrNull(index) ?: return
        val load = {
            currentIndex = index
            loadActive(track, positionMs, autoPlay = true)
            activeDsp.setFadeGain(0f)
            fadeGain(activeDsp, from = 0f, to = 1f, durationMs = SWITCH_FADE_IN_MS)
            touchQueue()
        }
        val fadeEnabled = transition.enabled && transition.playbackFade
        if (fadeEnabled && active.isPlaying) {
            // 淡出用当前音量到 0：正常播放时就是 1.0；万一是个半截增益也不会突跳。
            fadeGain(activeDsp, from = 1f, to = 0f, durationMs = SWITCH_FADE_OUT_MS) { load() }
        } else {
            load()
        }
    }

    fun seekTo(positionMs: Long) {
        if (currentIndex < 0) return
        // 用户拖进度：先把过渡走完（当前曲变成新曲），再在新曲上定位。
        finishTransitionNow()
        active.seekTo(positionMs.coerceAtLeast(0L))
        publish()
    }

    fun setRepeatMode(mode: RepeatMode) {
        repeatMode = mode
        publish()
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
        transition = config
        // 从「开」切到「关」时，如果正卡在淡化中途，立刻走完这次过渡，
        // 别让两路同时响到曲末。
        if (wasEnabled && !config.enabled) finishTransitionNow()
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
        if (!transition.skipSilence || transitioning) return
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
        val willCrossfade = transition.enabled && hasNext &&
            planFor(currentIndex, nextIndex(), resolveMode(currentIndex, nextIndex()))?.fits == true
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
     * 曲末预判：active 播到距结尾 [TransitionConfig.effectiveCrossfadeMs] 之内时，
     * 启动到下一首的交叉淡化。只在过渡开启、有下一首、尚未在过渡中时触发。
     */
    private fun maybeTriggerCrossfade() {
        if (!transition.enabled || transitioning || fadeJob?.isActive == true) return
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
        val mode = resolveMode(currentIndex, target)
        val plan = planFor(currentIndex, target, mode) ?: return
        // `fits == false` = 窗口放不下（短曲 / 新歌剩余太短）。
        // 让它自然播完再硬切，比「整首都压在淡化里」正常。
        if (!plan.usable || !plan.fits) return

        // 触发判据是「到达计划里的淡出起点」，而不是「距结尾还剩几秒」。
        // 后者会在尾部静音、长前奏、非整拍时长下算出不同的起点，白做对齐。
        val remaining = plan.outStartMs - active.currentPosition
        // 轮询间隔内进入起点就启动；已经越过起点但还没走完整个窗口，也补启动。
        if (remaining > POSITION_POLL_MS) return
        if (remaining < -plan.fadeMs) return
        startCrossfadeTo(target, plan, mode)
    }

    /**
     * 真正的交叉淡化：standby 装载下一首并从计划里的入口淡入，active 同步淡出。
     *
     * [plan] 为 null 时（手动切歌且算不出计划）退化为「配置时长 + 有效内容起点」，
     * 行为与加节拍对齐之前一致。
     *
     * [mode] 必须与算 [plan] 时用的是同一个值；不传则现算（手动切歌路径）。
     */
    private fun startCrossfadeTo(
        targetIndex: Int,
        plan: TransitionPlanner.Plan? = null,
        mode: TransitionMode = resolveMode(currentIndex, targetIndex),
    ) {
        if (targetIndex !in tracks.indices) return
        transitioning = true
        pendingIndex = targetIndex
        // 记为「上一次用过的手法」，下一次智能选择会避开它——
        // 连听十几首时，同一个接缝手法不重复出现，这是用户能直接听出来的差别。
        if (transition.mode.isDeferred) lastAutoMode = mode
        val fadeMs = plan?.fadeMs?.takeIf { it > 0L } ?: transition.effectiveCrossfadeMs
        // 曲线需要的上下文：门控按旧曲的拍长切、回声延迟取一拍。
        // 拍点没检测出来时 [TransitionTiming.safeBeatMs] 会回落 120 BPM，
        // 门控仍然规律，只是和真实鼓点对不上——这类曲目不选节奏类模式即可。
        val timing = TransitionTiming(beatMs = beatMsOf(currentIndex), fadeMs = fadeMs)
        // 回声：先配好延迟线，湿声由淡化循环从 0 推上去（顺序保证不会先出声再配参）。
        if (mode == TransitionMode.ECHO_OUT) {
            activeDsp.setEcho(
                enabled = true,
                delayMs = timing.beatMs.coerceIn(ECHO_MIN_DELAY_MS, ECHO_MAX_DELAY_MS),
                feedback = ECHO_FEEDBACK,
            )
        }
        // 新曲从计划入场点起播：既跳过开头静音，又落在它自己的小节头上。
        val headMs = plan?.inStartMs?.takeIf { it >= 0L }
            ?: trimOf(tracks[targetIndex]).headMs.coerceAtLeast(0L)
        standby.stop()
        standby.clearMediaItems()
        standby.setMediaItem(toMediaItem(tracks[targetIndex]), headMs)
        standby.prepare()
        standby.volume = volume
        standbyDsp.setFadeGain(0f)
        lastInGain = 0f
        standby.playWhenReady = true

        fadeJob = scope.launch {
            val startedAt = System.currentTimeMillis()
            // 等 standby 真正就绪再开始计进度，避免「淡入已经开始但新曲还在缓冲」。
            while (isActive && standby.playbackState != Player.STATE_READY &&
                System.currentTimeMillis() - startedAt < READY_TIMEOUT_MS
            ) {
                delay(POLL_STEP_MS)
            }
            val begin = System.currentTimeMillis()
            while (isActive) {
                val elapsed = System.currentTimeMillis() - begin
                val p = CrossfadeCurve.progress(elapsed, fadeMs)
                // 增益与滤波都由模式曲线给出：扫频改的是截止频率，交叉改的是增益，
                // 两者共用同一个进度 p，DSP 不需要知道是哪种模式。
                val fx = TransitionFxCurve.at(mode, p, timing)
                lastInGain = fx.inGain
                activeDsp.setFadeGain(fx.outGain)
                standbyDsp.setFadeGain(fx.inGain)
                activeDsp.setTransitionFilter(fx.outFilter.kind, fx.outFilter.cutoffHz)
                standbyDsp.setTransitionFilter(fx.inFilter.kind, fx.inFilter.cutoffHz)
                if (fx.outSpeed < 1f) applySpinSpeed(fx.outSpeed)
                if (mode == TransitionMode.ECHO_OUT) activeDsp.setEchoWet(fx.outEcho)
                if (p >= 1f) break
                delay(POLL_STEP_MS)
            }
            if (!isActive) return@launch
            // 收尾：新曲正式接任（旧曲停掉、新曲满音量、交换角色）。
            // 先把 fadeJob 置空，免得 finishTransitionNow 把这个正在跑协程取消掉。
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
        val target = when {
            delta > 0 -> nextIndex()
            else -> previousIndex()
        }
        if (target == currentIndex || target !in tracks.indices) return

        val canCrossfade = transition.enabled && transition.effectiveCrossfadeMs > 0L &&
            active.playbackState == Player.STATE_READY && active.isPlaying
        if (canCrossfade) {
            val mode = resolveMode(currentIndex, target)
            startCrossfadeTo(target, planFor(currentIndex, target, mode), mode)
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
        // 从 0 起播时跳过开头静音；恢复现场（positionMs > 0）尊重用户停在的位置。
        val startMs = if (positionMs > 0L) positionMs
        else trimOf(track).headMs.coerceAtLeast(0L)
        active.playWhenReady = autoPlay
        active.stop()
        active.clearMediaItems()
        active.setMediaItem(toMediaItem(track), startMs)
        active.prepare()
        active.volume = volume
        standby.volume = 0f
        standbyDsp.setFadeGain(0f)
        resetTransitionFilters()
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

    /** 两路滤波一并旁路。过渡结束、换边、中止、装新曲时都要调。 */
    private fun resetTransitionFilters() {
        activeDsp.setTransitionFilter(FilterKind.NONE, 0f)
        standbyDsp.setTransitionFilter(FilterKind.NONE, 0f)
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
    private fun swapRoles(entryGain: Float = 1f) {
        val oldActive = active
        val oldActiveDsp = activeDsp
        active = standby
        activeDsp = standbyDsp
        standby = oldActive
        standbyDsp = oldActiveDsp

        active.volume = volume
        // 自然走完时 entryGain 已是 1，直接落定；中途被打断（手动切歌、暂停）
        // 则从当下增益补上去 —— 否则新曲会在这一帧从三成音量跳到满音量。
        if (entryGain >= 0.999f) {
            activeDsp.setFadeGain(1f)
        } else {
            fadeGain(activeDsp, from = entryGain, to = 1f, durationMs = FINISH_RAMP_MS)
        }
        standby.volume = 0f
        standbyDsp.setFadeGain(0f)
        // 滤波状态必须清掉：接任的那一路刚才可能是「被低通到 300 Hz」的旧曲，
        // 不清的话新曲一开口就是闷的，要等下一次过渡才会自己恢复。
        resetTransitionFilters()
        // 取样跟着走到新的 active 上，旧的那路立刻关掉。
        activeDsp.setTapEnabled(realtimeTapWanted)
        standbyDsp.setTapEnabled(false)
        standby.stop()
        standby.clearMediaItems()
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
        // 从新曲当下的增益接着补满，而不是一步拉到 1.0。
        swapRoles(entryGain = lastInGain)
        lastInGain = 1f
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
            standby.stop()
            standby.clearMediaItems()
            standby.volume = 0f
            standbyDsp.setFadeGain(0f)
            activeDsp.setFadeGain(1f)
        }
        resetTransitionFilters()
    }

    /** 卸载两路里的媒体但不释放实例（空队列 / 删空时用）。 */
    private fun releaseMedia() {
        active.stop()
        active.clearMediaItems()
        standby.stop()
        standby.clearMediaItems()
        standbyDsp.setFadeGain(0f)
        activeDsp.setFadeGain(1f)
    }

    /** 在 [durationMs] 内把某路 DSP 增益从 [from] 线性推进到 [to]，完成后回调 [onDone]。 */
    private fun fadeGain(
        dsp: FoliaDspAudioProcessor,
        from: Float,
        to: Float,
        durationMs: Long,
        onDone: (() -> Unit)? = null,
    ) {
        fadeJob?.cancel()
        fadeJob = scope.launch {
            val begin = System.currentTimeMillis()
            while (isActive) {
                val p = CrossfadeCurve.progress(System.currentTimeMillis() - begin, durationMs)
                dsp.setFadeGain(from + (to - from) * p)
                if (p >= 1f) break
                delay(POLL_STEP_MS)
            }
            if (isActive) onDone?.invoke()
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
        val duration = source.duration.let {
            if (it == C.TIME_UNSET || it <= 0L) track?.durationMs ?: 0L else it
        }
        val position = source.currentPosition.coerceAtLeast(0L)
        val status = when {
            state == Player.STATE_IDLE -> PlaybackStatus.IDLE
            state == Player.STATE_BUFFERING -> PlaybackStatus.PREPARING
            state == Player.STATE_READY ->
                if (source.playWhenReady) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
            state == Player.STATE_ENDED -> PlaybackStatus.ENDED
            else -> PlaybackStatus.IDLE
        }
        val snapshot = PlaybackSnapshot(
            status = status,
            playWhenReady = source.playWhenReady,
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
            playWhenReady = source.playWhenReady,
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
        /** 硬切换曲时的淡出/淡入时长：足够抹掉断口，又不会被感知成「慢」。 */
        const val SWITCH_FADE_OUT_MS = 90L
        const val SWITCH_FADE_IN_MS = 180L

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

        const val PLAYBACK_FADE_MS = 250L
        const val READY_TIMEOUT_MS = 2_000L

        /**
         * 过渡被中途走完时，把新曲从当下增益补到满音量所用的时间。
         *
         * 比起播淡入（250 ms）短：用户已经在听这首歌了，等太久会显得「闷着不出来」；
         * 但不能是 0 —— 一帧跳到满音量就是那声「突然变大」。
         */
        const val FINISH_RAMP_MS = 120L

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
