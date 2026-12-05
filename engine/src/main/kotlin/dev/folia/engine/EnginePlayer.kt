package dev.folia.engine

import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.QueueController
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/**
 * PlayerController 的引擎实现。
 *
 * 三条纪律，破了任何一条都会在真机上出难查的问题：
 *  1) 所有 native 控制调用必须串行 —— C++ 侧的控制接口不是线程安全的，
 *     所以这里用一条命令通道 + 单消费者协程，而不是到处加锁；
 *  2) 采样率属于"输出流"，不属于"文件" —— 换曲时若采样率变了，
 *     必须重启输出流（C++ 不做重采样，避免在引擎里塞一个劣质 SRC）；
 *  3) 状态推送是"离散事件 + 定时快照"，不是每帧跨 JNI（全局不变量 5）。
 */
class EnginePlayer(
    private val openFd: (Track) -> Int,
    private val defaultSampleRate: Int = 48_000,
    private val channels: Int = 2,
    private val framesPerBurst: Int = 192,
) : PlayerController, QueueController {

    private val native = NativePlayer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = Channel<() -> Unit>(Channel.UNLIMITED)

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    override val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    // 以下状态只在控制线程（命令消费者的上下文）里读写，跨线程只经 _snapshot / _queue 暴露
    private var queueList: List<Track> = emptyList()
    private var index: Int = -1
    private var repeatMode: RepeatMode = RepeatMode.OFF
    private var running: Boolean = false
    @Volatile
    private var sinkSampleRate: Int = 0
    private var volume: Float = 1.0f

    init {
        scope.launch { for (command in commands) command() }
        scope.launch { pollLoop() }
    }

    override fun setQueue(tracks: List<Track>, startIndex: Int, autoPlay: Boolean) {
        post {
            queueList = tracks
            _queue.value = tracks
            _snapshot.update { it.copy(queueSize = tracks.size, queueIndex = -1, repeatMode = repeatMode) }
            if (tracks.isEmpty()) {
                native.unload()
                index = -1
                _snapshot.update { it.copy(status = PlaybackStatus.IDLE, currentTrack = null, durationMs = 0, positionMs = 0) }
                return@post
            }
            if (startIndex !in tracks.indices) return@post
            openIndex(startIndex, autoPlay = autoPlay)
        }
    }

    override fun play() = post {
        if (index < 0) {
            if (queueList.isNotEmpty()) openIndex(0, autoPlay = true)
            return@post
        }
        // 用"当前这首的采样率"而非常量默认值：否则 44.1k 的曲子会被按 48k 重开流，
        // 听起来就是变速，甚至因为设备不支持这次重开而直接失声。
        val rate = currentSourceRate()
        if (!ensureOutput(rate)) return@post
        // 曲终后按播放 = 重播当前曲，而不是"再播一次已经到头的流"
        if (native.state == STATE_ENDED) seekToInternal(0L)
        native.play()
    }

    override fun pause() = post { native.pause() }

    override fun toggle() = post {
        if (native.state == STATE_PLAYING) {
            native.pause()
        } else if (index >= 0) {
            if (!ensureOutput(currentSourceRate())) return@post
            if (native.state == STATE_ENDED) seekToInternal(0L)
            native.play()
        } else if (queueList.isNotEmpty()) {
            openIndex(0, autoPlay = true)
        }
    }

    override fun next() = post {
        val target = index + 1
        if (target in queueList.indices) {
            openIndex(target, autoPlay = true)
        } else if (repeatMode == RepeatMode.ALL && queueList.isNotEmpty()) {
            openIndex(0, autoPlay = true)
        }
    }

    override fun previous() = post {
        // 播放超过 3 秒时"上一首"先回开头，这是所有播放器的共同肌肉记忆
        if (_snapshot.value.positionMs > 3_000L) {
            seekToInternal(0L)
        } else if (index - 1 >= 0) {
            openIndex(index - 1, autoPlay = true)
        } else {
            seekToInternal(0L)
        }
    }

    override fun seekTo(positionMs: Long) = post { seekToInternal(positionMs) }

    override fun setRepeatMode(mode: RepeatMode) = post {
        repeatMode = mode
        _snapshot.update { it.copy(repeatMode = mode) }
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        val applied = this.volume
        post { native.setVolume(applied) }
    }

    override fun apply(prescription: Prescription) = post {
        if (!native.apply(prescription)) Log.w(TAG, "引擎拒绝了这份调音配方（字节损坏或未就绪）")
    }

    // ---- 队列增删改（QueueController，G1）------------------------------------

    override fun insertNext(track: Track) = post {
        val pos = if (index < 0) 0 else index + 1
        val list = queueList.toMutableList().apply { add(pos.coerceAtMost(size), track) }
        commitQueue(list, index)
    }

    override fun enqueue(tracks: List<Track>) = post {
        if (tracks.isEmpty()) return@post
        val wasEmpty = queueList.isEmpty()
        val list = queueList + tracks
        if (wasEmpty) {
            queueList = list
            _queue.value = list
            // 空队列：装载第一首（不自动播），让封面/时长先就位。
            openIndex(0, autoPlay = false)
        } else {
            commitQueue(list, index)
        }
    }

    override fun moveToEnd(fromIndex: Int) = post {
        if (fromIndex !in queueList.indices) return@post
        val item = queueList[fromIndex]
        val list = queueList.toMutableList().apply { removeAt(fromIndex); add(item) }
        val newIndex = when {
            fromIndex == index -> list.size - 1
            fromIndex < index -> index - 1
            else -> index
        }
        commitQueue(list, newIndex)
    }

    override fun moveToNext(fromIndex: Int) = post {
        if (fromIndex !in queueList.indices || fromIndex == index) return@post
        val item = queueList[fromIndex]
        val list = queueList.toMutableList().apply { removeAt(fromIndex) }
        val adjustedIndex = if (fromIndex < index) index - 1 else index
        val target = (adjustedIndex + 1).coerceAtMost(list.size)
        list.add(target, item)
        commitQueue(list, adjustedIndex)
    }

    override fun removeAt(indexToRemove: Int) = post {
        if (indexToRemove !in queueList.indices) return@post
        val wasCurrent = indexToRemove == index
        val list = queueList.toMutableList().apply { removeAt(indexToRemove) }
        queueList = list
        _queue.value = list
        if (list.isEmpty()) {
            index = -1
            native.unload()
            _snapshot.update {
                it.copy(queueSize = 0, queueIndex = -1, status = PlaybackStatus.IDLE, currentTrack = null, durationMs = 0, positionMs = 0)
            }
            return@post
        }
        if (wasCurrent) {
            // 删除当前曲目：播下一首（原版行为）；删的是最后一首则落到新队尾。
            val target = indexToRemove.coerceAtMost(list.size - 1)
            openIndex(target, autoPlay = true)
        } else {
            val newIndex = if (indexToRemove < index) index - 1 else index
            commitQueue(list, newIndex)
        }
    }

    override fun clear() = post {
        queueList = emptyList()
        _queue.value = emptyList()
        index = -1
        native.unload()
        _snapshot.update {
            it.copy(queueSize = 0, queueIndex = -1, status = PlaybackStatus.IDLE, currentTrack = null, durationMs = 0, positionMs = 0)
        }
    }

    override fun reorder(from: Int, to: Int) = post {
        if (from !in queueList.indices || to !in queueList.indices || from == to) return@post
        val item = queueList[from]
        val list = queueList.toMutableList().apply { removeAt(from); add(to, item) }
        val newIndex = when {
            from == index -> to
            from < index && to >= index -> index - 1
            from > index && to <= index -> index + 1
            else -> index
        }
        commitQueue(list, newIndex)
    }

    override fun shuffle() = post {
        if (queueList.size <= 2) return@post
        val current = queueList.getOrNull(index)
        val others = queueList.filterIndexed { i, _ -> i != index }.shuffled()
        val list = if (current != null) {
            others.toMutableList().apply { add(index.coerceIn(0, size), current) }
        } else {
            queueList.shuffled()
        }
        commitQueue(list, if (current != null) index else -1)
    }

    /** 提交一份新队列并同步镜像与快照；[newIndex] 是重排后当前曲目的新位置。 */
    private fun commitQueue(newQueue: List<Track>, newIndex: Int) {
        queueList = newQueue
        _queue.value = newQueue
        index = newIndex
        _snapshot.update { it.copy(queueSize = newQueue.size, queueIndex = newIndex, repeatMode = repeatMode) }
    }

    override fun dumpDiagnostics(): String = native.dumpLog()

    override fun release() {
        commands.close()
        scope.cancel()
        native.stop()
        native.release()
        running = false
    }

    // ---- 控制线程内部 --------------------------------------------------------

    private fun post(block: () -> Unit) {
        commands.trySend(block)
    }

    private fun seekToInternal(positionMs: Long) {
        if (index < 0 || !running) return
        val clamped = positionMs.coerceIn(0L, _snapshot.value.durationMs.coerceAtLeast(0L))
        native.seek(clamped * 1000L)
        _snapshot.update { it.copy(positionMs = clamped) }
    }

    /** 输出流只在"没开"或"采样率变了"时重建；同采样率换曲不重启，避免切歌爆音/断顿。 */
    private fun ensureOutput(sampleRate: Int): Boolean {
        if (running && sinkSampleRate == sampleRate) return true
        if (running) {
            native.stop()
            running = false
        }
        if (!native.start(sampleRate, channels, framesPerBurst)) {
            val reason = native.lastError.ifEmpty { "输出流打开失败（$sampleRate Hz）" }
            Log.e(TAG, "engine start failed: $reason")
            _snapshot.update { it.copy(status = PlaybackStatus.ERROR, message = reason) }
            return false
        }
        running = true
        sinkSampleRate = sampleRate
        native.setVolume(volume)
        return true
    }

    /** 当前这首的采样率；还没装载时退回输出流/默认值。 */
    private fun currentSourceRate(): Int =
        native.sourceSampleRate.takeIf { it > 0 }
            ?: sinkSampleRate.takeIf { it > 0 }
            ?: defaultSampleRate

    private fun openIndex(target: Int, autoPlay: Boolean) {
        val track = queueList.getOrNull(target) ?: return
        _snapshot.update {
            it.copy(
                status = PlaybackStatus.PREPARING,
                currentTrack = track,
                queueIndex = target,
                queueSize = queueList.size,
                positionMs = 0L,
                durationMs = track.durationMs,
                repeatMode = repeatMode,
                message = "",
            )
        }

        // 先停掉旧曲再装载：避免"新源已交接、旧回调还在跑"的那一小段重叠
        if (native.state == STATE_PLAYING) native.pause()

        val fd = runCatching { openFd(track) }.getOrDefault(-1)
        if (fd < 0) {
            index = -1
            Log.e(TAG, "open fd failed: ${track.uri}")
            _snapshot.update {
                it.copy(status = PlaybackStatus.ERROR, message = "打不开文件：没有读取权限，或文件已被移动")
            }
            return
        }
        if (!native.loadFd(fd, track.title)) {
            index = -1
            val reason = native.lastError.ifEmpty { "没有解码器能识别这个格式" }
            Log.e(TAG, "load failed: ${track.title} ($reason)")
            _snapshot.update { it.copy(status = PlaybackStatus.ERROR, message = reason) }
            return
        }
        Log.i(TAG, "loaded ${track.title} rate=${native.sourceSampleRate} dur=${native.sourceDurationMicros / 1000}ms")

        // 采样率以文件为准确认：容器里写的可能和上层预估不一致（尤其是 VBR mp3）
        val rate = native.sourceSampleRate.takeIf { it > 0 } ?: defaultSampleRate
        if (!ensureOutput(rate)) return

        index = target
        native.seek(0L)
        val decodedDurationMs = native.sourceDurationMicros / 1000L
        _snapshot.update {
            it.copy(
                durationMs = if (decodedDurationMs > 0) decodedDurationMs else track.durationMs,
                status = if (autoPlay) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED,
                message = "",
            )
        }
        if (autoPlay) native.play() else native.pause()
    }

    private fun onTrackEnded() {
        when (repeatMode) {
            // ONE：曲末重播当前曲（seek 0 再播），手动「下一首」仍切下一首（PC 行为）
            RepeatMode.ONE -> {
                if (index in queueList.indices) {
                    seekToInternal(0L)
                    native.play()
                    _snapshot.update { it.copy(status = PlaybackStatus.PLAYING) }
                }
            }

            // ALL：最后一首播完回到第 0 首继续
            RepeatMode.ALL -> {
                if (index + 1 < queueList.size) {
                    openIndex(index + 1, autoPlay = true)
                } else if (queueList.isNotEmpty()) {
                    openIndex(0, autoPlay = true)
                }
            }

            // OFF：原逻辑——有下一首播下一首，否则 ENDED
            RepeatMode.OFF -> {
                if (index + 1 < queueList.size) {
                    openIndex(index + 1, autoPlay = true)
                } else {
                    _snapshot.update { it.copy(status = PlaybackStatus.ENDED, positionMs = it.durationMs) }
                }
            }
        }
    }

    /**
     * 输出流被系统切换设备时断开（接入/拔出蓝牙、耳机）。Oboe 的自动重建在
     * "先断旧设备、再连新设备"场景下不可靠，因此走既有的输出管理路径自行重建。
     * 本方法运行在串行命令通道里，与 play/pause 同一上下文，不与其它 native 调用并发。
     */
    private fun onSinkDisconnected(errCode: Int, errValue: Long) {
        if (index < 0) return
        val wasPlaying = native.state == STATE_PLAYING ||
            _snapshot.value.status == PlaybackStatus.PLAYING
        // positionMicros 由引擎渲染位置驱动，断连后不再推进，正是断连瞬间的进度
        val resumePosMs = (native.positionMicros / 1000L).coerceAtLeast(0L)
        Log.w(TAG, "output disconnected (err=$errCode/$errValue), reopening: " +
            "wasPlaying=$wasPlaying pos=${resumePosMs}ms")

        // 强制重建：即便采样率没变也必须重开。ensureOutput 里
        // "running && rate 相同 → 直接返回" 的短路，正是底层流已断却不再重开、导致失声的根因。
        running = false
        if (!ensureOutput(currentSourceRate())) {
            Log.e(TAG, "failed to reopen output after device switch")
            return  // ensureOutput 已把 ERROR 与原因写进快照
        }
        // open_sink 里的 prepare 会把位置清零，显式 seek 回断连前的进度
        if (resumePosMs > 0L) seekToInternal(resumePosMs)
        if (wasPlaying) native.play() else native.pause()
        _snapshot.update { it.copy(message = "") }
    }

    // ---- 状态推送 ------------------------------------------------------------

    private suspend fun pollLoop() {
        var lastPosMs = -1L
        var stalledMs = 0L
        var shownHint = ""
        while (coroutineContext.isActive) {
            drainEvents()
            val state = native.state
            val positionMs = native.positionMicros / 1000L

            // 播放中位置却不动，只有两种可能：输出回调没跑，或解码泵没数据。
            // 把它说出来，比让用户对着"播放中"却毫无声音发呆强。
            if (state == STATE_PLAYING && positionMs == lastPosMs) {
                stalledMs += POLL_INTERVAL_MS
            } else {
                stalledMs = 0L
            }
            lastPosMs = positionMs
            val hint = if (stalledMs >= STALL_HINT_MS) STALL_HINT else ""

            _snapshot.update { previous ->
                // previous.message 若正是我们自己上一次写的提示，恢复时应当清掉；
                // 其它来源（装载/输出失败）的信息则要保留。
                val persistent = if (previous.message == shownHint) "" else previous.message
                previous.copy(
                    status = if (previous.status == PlaybackStatus.ERROR) {
                        previous.status
                    } else {
                        statusOf(state)
                    },
                    positionMs = if (state == STATE_ENDED) previous.durationMs else positionMs,
                    xruns = native.xruns,
                    latencyMs = latencyMillis(),
                    message = when {
                        previous.status == PlaybackStatus.ERROR -> previous.message
                        hint.isNotEmpty() -> hint
                        else -> persistent
                    },
                )
            }
            shownHint = hint
            delay(POLL_INTERVAL_MS)
        }
    }

    private fun drainEvents() {
        while (true) {
            val event = native.pollEvent() ?: return
            when (event.type) {
                // 曲终是唯一会改变队列位置的离散事件；状态/欠载/错误已由轮询快照覆盖，
                // 这里留出分支是为了"事件类型即协议"，新增类型不会被无声吞掉。
                EVENT_TRACK_ENDED -> post { onTrackEnded() }
                EVENT_SINK_DISCONNECTED -> post { onSinkDisconnected(event.arg, event.value) }
                EVENT_STATE_CHANGED, EVENT_UNDERRUN, EVENT_ERROR -> Unit
                else -> Unit
            }
        }
    }

    private fun latencyMillis(): Int {
        val rate = sinkSampleRate
        return if (rate <= 0) 0 else native.latencySamples * 1000 / rate
    }

    private fun statusOf(raw: Int): PlaybackStatus =
        PlaybackStatus.entries.getOrElse(raw) { PlaybackStatus.IDLE }

    private companion object {
        const val TAG = "FoliaEngine"
        const val POLL_INTERVAL_MS = 50L
        const val STALL_HINT_MS = 2_000L
        const val STALL_HINT = "音频输出没有推进（设备未就绪或被占用）"

        // 与 C++ core::Event::Type 的取值一一对应（顺序即协议）
        const val EVENT_STATE_CHANGED = 0
        const val EVENT_TRACK_ENDED = 1
        const val EVENT_UNDERRUN = 2
        const val EVENT_ERROR = 3
        const val EVENT_SINK_DISCONNECTED = 4

        // 与 C++ core::State 的取值一一对应（顺序即协议）
        const val STATE_PLAYING = 2
        const val STATE_ENDED = 4
    }
}
