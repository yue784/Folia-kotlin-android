package dev.folia.engine

import dev.folia.domain.analysis.BeatGrid
import dev.folia.domain.analysis.BeatGridSource
import dev.folia.domain.analysis.Fft
import dev.folia.domain.model.RealtimeFeatureSource
import dev.folia.domain.model.RealtimeFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 实时频谱总线：把 DSP 输出旁路的样本变成 [RealtimeFrame]。
 *
 * 分工刻意切成两半：
 *  - **音频线程**只做一件事——把最终输出的单声道混合值写进无锁环（见
 *    `FoliaDspAudioProcessor.tap`）。不 FFT、不分配、不加锁。
 *  - **协程线程**每 [FRAME_MS] 取一次环、补窗、做 FFT、算三个频段的能量。
 *    采样率 48 kHz、1024 点窗 ≈ 21 ms，40 ms 出一次 25 fps 的画面更新，
 *    对律动视效足够，也不会让 UI 频繁重组。
 *
 * 为什么不用 Media3 的 `Visualizer`：它绑在 AudioTrack 会话上，需要音频会话 ID、
 * 部分机型要 RECORD_AUDIO 权限，而且拿到的是系统下混后的数据。直接从自己的
 * DSP 输出取，既不需要权限，也和「用户实际听到的声音」严格一致（包含 EQ、
 * 响度、过渡淡化）。
 */
internal class RealtimeFeatureBus(
    private val engine: CrossfadeEngine,
    /** 当前曲的落库网格（P4）。默认空：没有分析数据时走 FFT 兜底。 */
    private val beatGridSource: BeatGridSource = BeatGridSource.EMPTY,
    /** 当前播放位置（毫秒）；由宿主从 engine 快照读。 */
    private val positionMs: () -> Long = { 0L },
) : RealtimeFeatureSource {

    /**
     * 分析放在 Default 而不是主线程：一次 pump 要搬近两千个样本、补窗、做 1024 点
     * FFT，放在主线程会直接吃掉一帧的预算，视效反而更卡。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _frames = MutableStateFlow(RealtimeFrame.SILENT)
    override val frames: StateFlow<RealtimeFrame> = _frames.asStateFlow()

    private var job: Job? = null

    /** 环形历史：保存最近两个窗口，避免「新样本不足一窗」时补零造成能量骤降。 */
    private val ring = FloatArray(FFT_SIZE * 2)
    private var ringPos = 0
    private var ringFilled = 0

    private val drain = FloatArray(DRAIN_SIZE)
    private val windowed = FloatArray(FFT_SIZE)
    private val re = FloatArray(FFT_SIZE)
    private val im = FloatArray(FFT_SIZE)
    private val fft = Fft(FFT_SIZE)
    private val hann = FloatArray(FFT_SIZE) { i ->
        (0.5 - 0.5 * kotlin.math.cos(2.0 * Math.PI * i / (FFT_SIZE - 1))).toFloat()
    }

    /** 低频的慢速均值，用于「相对跳起」判据（FFT 兜底）。 */
    private var bassFloor = 0.02f
    private var lastBeatAtMs = 0L

    /** 网格模式：上一次触发的拍下标，用于生成单帧脉冲并检测切歌/seek。 */
    private var lastGridBeatIndex = -1
    private var lastPosition = 0L

    override fun setSamplingEnabled(enabled: Boolean) {
        engine.setRealtimeTap(enabled)
        if (enabled) start() else stop()
    }

    private fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                delay(FRAME_MS)
                pump()
            }
        }
    }

    private fun stop() {
        job?.cancel()
        job = null
        engine.setRealtimeTap(false)
        ringPos = 0
        ringFilled = 0
        bassFloor = 0.02f
        lastBeatAtMs = 0L
        lastGridBeatIndex = -1
        lastPosition = 0L
        // 归零而不是停在最后一帧：否则离开播放页再回来，画面会先冻在旧值上。
        _frames.value = RealtimeFrame.SILENT
    }

    private fun pump() {
        val n = engine.drainRealtimeTap(drain)
        if (n > 0) append(drain, n)
        if (ringFilled < FFT_SIZE / 2) {
            _frames.value = RealtimeFrame.SILENT
            return
        }

        val count = minOf(ringFilled, FFT_SIZE)
        val start = ((ringPos - count) % ring.size + ring.size) % ring.size
        for (i in 0 until count) {
            windowed[i] = ring[(start + i) % ring.size] * hann[i]
        }
        for (i in count until FFT_SIZE) windowed[i] = 0f
        windowed.copyInto(re, 0, 0, FFT_SIZE)
        im.fill(0f)
        fft.transform(re, im)

        val sampleRate = engine.realtimeSampleRate().takeIf { it > 0 } ?: 44_100
        val binHz = sampleRate.toFloat() / FFT_SIZE

        val bass = bandLevel(re, im, binHz, 20f, 250f)
        val mid = bandLevel(re, im, binHz, 250f, 2_000f)
        val treble = bandLevel(re, im, binHz, 2_000f, 16_000f)
        val rms = sqrt(windowed.fold(0.0) { acc, v -> acc + v * v } / FFT_SIZE).toFloat()
            .coerceIn(0f, 1f)

        // 节拍：优先用落库的模型网格（按播放位置判定），没有网格时退回 FFT 启发式。
        val grid = beatGridSource.current()
        val pos = positionMs().coerceAtLeast(0L)
        // 切歌 / seek：位置大幅回退就重置网格脉冲状态，避免残留上一首的拍相位。
        if (pos + SEEK_RESET_MS < lastPosition) {
            lastGridBeatIndex = -1
        }
        lastPosition = pos

        val onBeat: Boolean
        val onDownbeat: Boolean
        val beatPhase: Float
        val gridBpm: Float
        val beatSource: String
        if (grid.beatsMs.isNotEmpty()) {
            // 网格模式：找到当前位置所在的拍区间。
            val idx = beatIndexAt(grid.beatsMs, pos)
            onBeat = idx >= 0 && idx != lastGridBeatIndex
            if (onBeat) lastGridBeatIndex = idx
            onDownbeat = onBeat && idx >= 0 && grid.downbeatsMs.binarySearch(grid.beatsMs[idx]) >= 0
            val period = gridPeriodMs(grid.beatsMs)
            beatPhase = if (idx >= 0 && period > 0f) {
                ((pos - grid.beatsMs[idx]).toFloat() / period).coerceIn(0f, 1f)
            } else 0f
            gridBpm = BeatGridSource.bpmOf(grid)
            beatSource = grid.source.name
            // 跟随网格时不再更新 FFT 的 bassFloor：两套判据互不污染。
        } else {
            // FFT 兜底（空窗期）：低频相对慢速均值跳起一截。
            val nowFft = System.currentTimeMillis()
            onBeat = bass > BASS_FLOOR_MIN && bass - bassFloor > BEAT_DELTA &&
                nowFft - lastBeatAtMs >= BEAT_MIN_GAP_MS
            if (onBeat) lastBeatAtMs = nowFft
            bassFloor += (bass - bassFloor) * BASS_FLOOR_SMOOTH
            onDownbeat = false
            beatPhase = 0f
            gridBpm = 0f
            beatSource = grid.source.name // NONE → 消费端据此知道是兜底
            lastGridBeatIndex = -1
        }

        _frames.value = RealtimeFrame(
            rms = rms, bass = bass, mid = mid, treble = treble,
            beat = onBeat,
            onBeat = onBeat,
            onDownbeat = onDownbeat,
            beatPhase = beatPhase,
            bpm = gridBpm,
            beatSource = beatSource,
        )
    }

    /** 把一个频段内各 bin 的幅度压成 0..1。-60 dB 映射到 0、0 dB 映射到 1。 */
    private fun bandLevel(re: FloatArray, im: FloatArray, binHz: Float, fromHz: Float, toHz: Float): Float {
        val from = (fromHz / binHz).toInt().coerceIn(1, FFT_SIZE / 2 - 1)
        val to = (toHz / binHz).toInt().coerceIn(from, FFT_SIZE / 2 - 1)
        var sum = 0.0
        var i = from
        while (i <= to) {
            val a = re[i].toDouble()
            val b = im[i].toDouble()
            sum += a * a + b * b
            i++
        }
        val bins = (to - from + 1).coerceAtLeast(1)
        // 单边谱幅度：除以 N/2 还原时域峰值量级；再除以 2 补偿 Hann 窗的相干增益
        // （加窗后幅度只剩一半，不补的话整条视效能差 6 dB，安静段落会像没声音）。
        val amp = sqrt(sum / bins) / (FFT_SIZE / 4.0)
        if (amp <= 1e-7) return 0f
        val db = 20.0 * log10(amp)
        return ((db + LEVEL_FLOOR_DB) / LEVEL_FLOOR_DB).toFloat().coerceIn(0f, 1f)
    }

    /** 当前位置落在第几个拍点（最后一个 <= pos 的下标）；pos 在首拍之前返回 -1。 */
    private fun beatIndexAt(beats: List<Long>, pos: Long): Int {
        var lo = 0
        var hi = beats.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (beats[mid] <= pos) lo = mid + 1 else hi = mid
        }
        return lo - 1
    }

    /** 中位拍间隔，用于算拍内相位；抗漏检。 */
    private fun gridPeriodMs(beats: List<Long>): Float {
        if (beats.size < 2) return 0f
        val gaps = ArrayList<Float>(beats.size - 1)
        for (i in 1 until beats.size) {
            val d = (beats[i] - beats[i - 1]).toFloat()
            if (d > 0f) gaps.add(d)
        }
        if (gaps.isEmpty()) return 0f
        gaps.sort()
        return gaps[gaps.size / 2]
    }

    /** 宿主销毁时调用：停协程、关取样。 */
    fun release() {
        stop()
        scope.cancel()
    }

    private fun append(src: FloatArray, n: Int) {
        var i = 0
        while (i < n) {
            ring[ringPos] = src[i]
            ringPos = (ringPos + 1) % ring.size
            if (ringFilled < ring.size) ringFilled++
            i++
        }
    }

    private companion object {
        /** FFT 点数：48 kHz 下约 21 ms，低频分辨率 46.9 Hz，够区分底鼓与贝斯。 */
        const val FFT_SIZE = 1024

        /** 每次最多取走的样本数：40 ms @ 48 kHz ≈ 1920，留一倍余量。 */
        const val DRAIN_SIZE = 4096

        /** 画面更新间隔。25 fps 对律动足够，再高只是在重复重组 UI。 */
        const val FRAME_MS = 40L

        /** 电平映射下限：-60 dB 以下一律当静音。 */
        const val LEVEL_FLOOR_DB = 60.0

        /** 低频绝对下限：低于它不可能是鼓点，避免安静段落被噪声触发。 */
        const val BASS_FLOOR_MIN = 0.22f

        /** 相对均值跳起的幅度（0..1 的 dB 映射上约 3 dB）。 */
        const val BEAT_DELTA = 0.10f

        /** 两次节拍的最小间隔，防止一个鼓点被连续两帧判成两次。 */
        const val BEAT_MIN_GAP_MS = 180L

        /** 低频均值的平滑系数：约 0.5 s 跟上一次，慢到不会被单次鼓点带跑。 */
        const val BASS_FLOOR_SMOOTH = 0.08f

        /** 位置回退超过 2 s 视为切歌/seek，重置网格脉冲状态。 */
        const val SEEK_RESET_MS = 2_000L
    }
}
