package dev.folia.engine

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.folia.domain.model.OutputRoute
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineAudioCache
import dev.folia.domain.repository.OnlineAudioResolver
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.QueueController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * PlayerController / QueueController 的 Media3 实现。
 *
 * 迁移要点：
 *  - 解码、缓冲、输出、音频焦点、拔耳机暂停全部交给 ExoPlayer；
 *  - 队列直接落到 ExoPlayer 的播放列表（MediaItem 列表），这样系统媒体控制
 *    （通知栏 / 锁屏 / 蓝牙）里的「上一首 / 下一首」天然可用，不再需要我们自己转发；
 *  - 调音链通过 [FoliaDspAudioProcessor] 插在音频输出链上（见 [FoliaRenderersFactory]）。
 *
 * 线程模型：ExoPlayer 固定跑在主线程（`setLooper(mainLooper)`）。所有会改播放器状态的方法
 * 都经 [onMain] 收敛到主线程，避免从后台线程（例如 ToneSession 的 Default 调度器）误调。
 * [snapshot] / [queue] 是 StateFlow，任意线程可读。
 */
@UnstableApi
class Media3Player(
    context: Context,
    onlineResolver: OnlineAudioResolver? = null,
    audioCache: OnlineAudioCache? = null,
    /**
     * 「与其他音源同时播放」：true = 不向系统请求音频焦点（别的应用出声时不停）。
     * 与设置项 `mix_with_other_audio` 同源，默认开；运行期由 [setMixWithOtherAudio] 改。
     */
    initialMixWithOtherAudio: Boolean = true,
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

    private val dsp = FoliaDspAudioProcessor()

    /** 音乐用途的属性；焦点策略单独由 [setMixWithOtherAudio] 决定，不写死在这份属性里。 */
    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    /** 见 [setMixWithOtherAudio]。设置在后台调度器上收集，所以读侧用 @Volatile。 */
    @Volatile
    private var mixWithOtherAudio: Boolean = initialMixWithOtherAudio

    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(
        context,
        FoliaRenderersFactory(context, dsp),
    )
        .setLooper(Looper.getMainLooper())
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .setAudioAttributes(
            audioAttributes,
            /* handleAudioFocus = */ !initialMixWithOtherAudio,
        )
        // 后台 / 熄屏继续播：不持 CPU 锁的话，切到别的应用后系统一休眠，
        // 网络流就断在缓冲里（表现是「切出去一会儿就停」）。权限清单里已有 WAKE_LOCK。
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setHandleAudioBecomingNoisy(true)
        .build()

    /** 暴露给 MediaSessionService 的底层播放器。 */
    val player: Player get() = exoPlayer

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(AudioManager::class.java)

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    override val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    /** 队列的权威镜像，只允许在主线程读写。 */
    private val tracks = mutableListOf<Track>()

    private var repeatMode = RepeatMode.OFF
    private var volume = 1f
    private var xruns = 0L
    private var lastError = ""

    private val framesPerBurst: Int by lazy {
        audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
            ?.toIntOrNull() ?: DEFAULT_FRAMES_PER_BURST
    }
    private var routeCache = OutputRoute.UNKNOWN
    private var routeCachedAt = 0L

    /** 播放器离散状态变化：位置/缓冲之外的变化即时推给 UI。 */
    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) = publish()
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // 真的出声了才清零「连续跳过」计数：失败时的 seekToNext 不算起播。
            if (isPlaying) onlineSkipStreak = 0
            publish()
        }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = publish()
        override fun onRepeatModeChanged(repeatMode: Int) = publish()
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = publish()
        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = publish()
        override fun onPlayerError(error: PlaybackException) {
            lastError = friendly(error)
            /*
             * 在线占位曲解析失败（会员 / 版权 / 地址失效）不该卡死整张歌单：
             * 自动跳到下一首继续。整队都失败时（连续跳过 = 队列长度）收手，
             * 免得在「全都没登录」这种情形下无限转圈。
             */
            val scheme = exoPlayer.currentMediaItem?.localConfiguration?.uri?.scheme
            if (scheme == OnlineTrackUri.SCHEME && tracks.size > 1 && onlineSkipStreak < tracks.size) {
                onlineSkipStreak += 1
                exoPlayer.seekToNext()
                ensurePrepared()
                exoPlayer.play()
            }
            publish()
        }
    }

    /** 在线曲连续解析失败被跳过的次数（起播成功后清零）。 */
    private var onlineSkipStreak = 0

    /** 欠载计数：media3 的 AudioTrack 饿死事件，对应旧引擎的 xrun 诊断字段。 */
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

    init {
        exoPlayer.addListener(playerListener)
        exoPlayer.addAnalyticsListener(audioListener)
        exoPlayer.repeatMode = repeatMode.toPlayerRepeat()
        exoPlayer.volume = volume
        // 定时把播放位置/缓冲/路由推给 UI；离散状态变化另有监听器即时推送。
        scope.launch {
            while (isActive) {
                publish()
                delay(POSITION_POLL_MS)
            }
        }
    }

    // ---- 播控 ---------------------------------------------------------------

    override fun setQueue(
        tracks: List<Track>,
        startIndex: Int,
        autoPlay: Boolean,
        startPositionMs: Long,
    ) = onMain {
        this.tracks.clear()
        this.tracks.addAll(tracks)
        _queue.value = tracks.toList()
        lastError = ""

        if (tracks.isEmpty()) {
            exoPlayer.clearMediaItems()
            exoPlayer.stop()
            publish()
            return@onMain
        }

        val start = startIndex.coerceIn(0, tracks.lastIndex)
        exoPlayer.setMediaItems(tracks.map { it.toMediaItem() }, start, startPositionMs.coerceAtLeast(0L))
        exoPlayer.repeatMode = repeatMode.toPlayerRepeat()
        exoPlayer.prepare()
        if (autoPlay) exoPlayer.play() else exoPlayer.pause()
        publish()
    }

    override fun play() = onMain { playInternal() }

    override fun pause() = onMain {
        exoPlayer.pause()
        publish()
    }

    override fun toggle() = onMain {
        val ended = exoPlayer.playbackState == Player.STATE_ENDED
        if (exoPlayer.isPlaying && !ended) {
            exoPlayer.pause()
            publish()
        } else {
            playInternal()
        }
    }

    override fun next() = onMain {
        if (tracks.isEmpty()) return@onMain
        lastError = ""
        val hasNext = exoPlayer.hasNextMediaItem() || repeatMode == RepeatMode.ALL
        if (hasNext) {
            exoPlayer.seekToNext()
            ensurePrepared()
            exoPlayer.play()
        }
        publish()
    }

    override fun previous() = onMain {
        if (tracks.isEmpty()) return@onMain
        lastError = ""
        exoPlayer.seekToPrevious()
        ensurePrepared()
        exoPlayer.play()
        publish()
    }

    override fun seekTo(positionMs: Long) = onMain {
        if (tracks.isEmpty()) return@onMain
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        publish()
    }

    override fun setRepeatMode(mode: RepeatMode) = onMain {
        repeatMode = mode
        exoPlayer.repeatMode = mode.toPlayerRepeat()
        publish()
    }

    override fun setShuffleEnabled(enabled: Boolean) = onMain {
        exoPlayer.shuffleModeEnabled = enabled
        publish()
    }

    override fun setPlaybackSpeed(speed: Float) = onMain {
        exoPlayer.setPlaybackSpeed(speed.coerceIn(MIN_SPEED, MAX_SPEED))
        publish()
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        val applied = this.volume
        onMain { exoPlayer.volume = applied }
    }

    /**
     * 「与其他音源同时播放」开关（设置 → 播放控制，默认开）。
     *
     * 打开 = `handleAudioFocus = false`：不向系统请求音频焦点。别的应用出声（导航播报、
     * 短视频、游戏音效）时 ExoPlayer 收不到 LOSS，音乐不会被按下去，两边一起响。
     * 关闭 = 按系统默认抢焦点：对方一出声，这边就暂停（ExoPlayer 的 AudioFocusManager 自理）。
     *
     * 必须重新下发 AudioAttributes：焦点策略挂在 AudioFocusManager 上，只在
     * `setAudioAttributes` 时更新，改字段不会生效。切换时会顺带请求 / 放弃一次焦点，
     * 所以先比一次值，避免设置流每次发射都重来一遍。
     */
    fun setMixWithOtherAudio(enabled: Boolean) {
        if (mixWithOtherAudio == enabled) return
        mixWithOtherAudio = enabled
        onMain {
            exoPlayer.setAudioAttributes(audioAttributes, /* handleAudioFocus = */ !enabled)
        }
    }

    override fun apply(prescription: Prescription) {
        // 只更新 DSP 的原子引用，不触碰 ExoPlayer，因此可以在任意线程调用。
        dsp.setPrescription(prescription)
    }

    // ---- 队列（QueueController）--------------------------------------------

    override fun insertNext(track: Track) = onMain {
        val current = exoPlayer.currentMediaItemIndex
        val pos = if (current < 0) tracks.size else (current + 1).coerceAtMost(tracks.size)
        tracks.add(pos, track)
        _queue.value = tracks.toList()
        exoPlayer.addMediaItem(pos, track.toMediaItem())
        publish()
    }

    override fun enqueue(newTracks: List<Track>) = onMain {
        if (newTracks.isEmpty()) return@onMain
        val wasEmpty = tracks.isEmpty()
        tracks.addAll(newTracks)
        _queue.value = tracks.toList()
        exoPlayer.addMediaItems(newTracks.map { it.toMediaItem() })
        if (wasEmpty) {
            // 空队列：装载第一首但不自动播（与旧引擎「加了不抢播」的语义一致）。
            exoPlayer.repeatMode = repeatMode.toPlayerRepeat()
            exoPlayer.prepare()
            exoPlayer.pause()
        }
        publish()
    }

    override fun moveToEnd(fromIndex: Int) = onMain {
        if (fromIndex !in tracks.indices) return@onMain
        val item = tracks.removeAt(fromIndex)
        tracks.add(item)
        _queue.value = tracks.toList()
        exoPlayer.moveMediaItem(fromIndex, tracks.lastIndex)
        publish()
    }

    override fun moveToNext(fromIndex: Int) = onMain {
        val current = exoPlayer.currentMediaItemIndex
        if (fromIndex !in tracks.indices || fromIndex == current) return@onMain
        val item = tracks.removeAt(fromIndex)
        val adjustedCurrent = if (fromIndex < current) current - 1 else current
        val target = (adjustedCurrent + 1).coerceIn(0, tracks.size)
        tracks.add(target, item)
        _queue.value = tracks.toList()
        exoPlayer.moveMediaItem(fromIndex, target)
        publish()
    }

    override fun removeAt(position: Int) = onMain {
        if (position !in tracks.indices) return@onMain
        val wasCurrent = position == exoPlayer.currentMediaItemIndex
        tracks.removeAt(position)
        _queue.value = tracks.toList()
        exoPlayer.removeMediaItem(position)
        if (tracks.isEmpty()) {
            exoPlayer.stop()
            publish()
            return@onMain
        }
        if (wasCurrent) {
            exoPlayer.prepare()
            exoPlayer.play()
        }
        publish()
    }

    override fun clear() = onMain {
        tracks.clear()
        _queue.value = emptyList()
        exoPlayer.clearMediaItems()
        exoPlayer.stop()
        lastError = ""
        publish()
    }

    override fun reorder(from: Int, to: Int) = onMain {
        if (from !in tracks.indices || to !in tracks.indices || from == to) return@onMain
        val item = tracks.removeAt(from)
        tracks.add(to, item)
        _queue.value = tracks.toList()
        exoPlayer.moveMediaItem(from, to)
        publish()
    }

    override fun shuffle() = onMain {
        if (tracks.size <= 2) return@onMain
        val currentIndex = exoPlayer.currentMediaItemIndex
        val current = tracks.getOrNull(currentIndex)
        // sonnet `shuffleQueue`：正在播的这首钉到第一位，其余 Fisher-Yates 洗。
        // 不留在原位——留在第 N 位等于「打乱后还得往下滚 N 张才知道放什么」。
        val others = tracks.filterIndexed { i, _ -> i != currentIndex }.shuffled()
        val newList = if (current != null) listOf(current) + others else others

        // 就地换序（与 reorder / moveToNext 同一条路径），不重建播放列表：
        // 旧实现用 setMediaItems + prepare 重建整条 playlist，正在播的那首会掉进 BUFFERING，
        // 听感上就是「点打乱 → 暂停一下 → 打乱完继续」。
        newList.forEachIndexed { target, want ->
            val from = tracks.indexOfFirst { it === want }
            if (from < 0 || from == target) return@forEachIndexed
            tracks.removeAt(from)
            tracks.add(target, want)
            exoPlayer.moveMediaItem(from, target)
        }
        _queue.value = tracks.toList()
        publish()
    }

    // ---- 诊断 / 释放 --------------------------------------------------------

    override fun dumpDiagnostics(): String = runCatching {
        buildString {
            appendLine("media3 state=${exoPlayer.playbackState} playWhenReady=${exoPlayer.playWhenReady} isPlaying=${exoPlayer.isPlaying}")
            appendLine(
                "item=${exoPlayer.currentMediaItemIndex + 1}/${exoPlayer.mediaItemCount} " +
                    "repeat=${exoPlayer.repeatMode} shuffle=${exoPlayer.shuffleModeEnabled} " +
                    "speed=${exoPlayer.playbackParameters.speed}",
            )
            appendLine("pos=${exoPlayer.currentPosition} buffered=${exoPlayer.bufferedPosition} duration=${exoPlayer.duration}")
            appendLine("xruns=$xruns latency=${latencyMs()}ms route=${route()}")
            appendLine("audioSession=${exoPlayer.audioSessionId}")
            append("error=${lastError.ifEmpty { "none" }}")
        }
    }.getOrDefault("")

    override fun release() {
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        exoPlayer.removeListener(playerListener)
        exoPlayer.removeAnalyticsListener(audioListener)
        exoPlayer.release()
    }

    // ---- 内部 ---------------------------------------------------------------

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun playInternal() {
        if (tracks.isEmpty()) return
        lastError = ""
        if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.playbackState == Player.STATE_ENDED) {
            // 曲终后按播放 = 重播当前曲，而不是对着一个已到头的流干等。
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(exoPlayer.currentMediaItemIndex.coerceAtLeast(0), 0L)
            }
            exoPlayer.prepare()
        }
        exoPlayer.play()
        publish()
    }

    private fun ensurePrepared() {
        if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.prepare()
        }
    }

    private fun publish() {
        val state = exoPlayer.playbackState
        val index = exoPlayer.currentMediaItemIndex
        val track = tracks.getOrNull(index)
        val duration = exoPlayer.duration.let {
            if (it == C.TIME_UNSET || it <= 0L) track?.durationMs ?: 0L else it
        }
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)

        _snapshot.value = PlaybackSnapshot(
            status = currentStatus(),
            positionMs = if (state == Player.STATE_ENDED) duration else position,
            durationMs = duration,
            bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(position),
            currentTrack = track,
            queueIndex = if (index == C.INDEX_UNSET) -1 else index,
            queueSize = tracks.size,
            xruns = xruns,
            latencyMs = latencyMs(),
            outputRoute = route(),
            repeatMode = repeatMode,
            shuffleEnabled = exoPlayer.shuffleModeEnabled,
            playbackSpeed = exoPlayer.playbackParameters.speed,
            message = lastError,
        )
    }

    private fun currentStatus(): PlaybackStatus {
        if (lastError.isNotEmpty()) return PlaybackStatus.ERROR
        return when (exoPlayer.playbackState) {
            Player.STATE_IDLE -> PlaybackStatus.IDLE
            Player.STATE_BUFFERING -> PlaybackStatus.PREPARING
            Player.STATE_READY -> if (exoPlayer.playWhenReady) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
            Player.STATE_ENDED -> PlaybackStatus.ENDED
            else -> PlaybackStatus.IDLE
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

    private fun RepeatMode.toPlayerRepeat(): Int = when (this) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    private fun friendly(error: PlaybackException): String = buildString {
        append(error.errorCodeName)
        error.message?.takeIf { it.isNotBlank() }?.let { append(": ").append(it) }
    }

    private companion object {
        const val POSITION_POLL_MS = 100L
        const val ROUTE_TTL_MS = 2_000L
        const val SAMPLE_RATE = 48_000
        const val DEFAULT_FRAMES_PER_BURST = 256
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
    }
}
