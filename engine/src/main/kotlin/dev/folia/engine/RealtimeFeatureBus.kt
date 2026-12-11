package dev.folia.engine

import dev.folia.domain.analysis.Fft
import dev.folia.domain.analysis.TrackVisualContext
import dev.folia.domain.analysis.VisualContextSource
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
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 实时频谱总线：把 DSP 输出旁路的样本变成 [RealtimeFrame]。
 *
 * 分工刻意切成两半：
 *  - **音频线程**只做一件事——把最终输出的单声道混合值写进无锁环（见
 *    `FoliaDspAudioProcessor.tap`）。不 FFT、不分配、不加锁。
 *  - **协程线程**每 [FRAME_MS] 取一次环、补窗、做 FFT、算频段能量。
 *    采样率 48 kHz、1024 点窗 ≈ 21 ms，20 ms 出一次 50 fps 的画面更新。
 *
 * 为什么不用 Media3 的 `Visualizer`：它绑在 AudioTrack 会话上，需要音频会话 ID、
 * 部分机型要 RECORD_AUDIO 权限，而且拿到的是系统下混后的数据。直接从自己的
 * DSP 输出取，既不需要权限，也和「用户实际听到的声音」严格一致（包含 EQ、
 * 响度、过渡淡化）。
 *
 * ## 三层增益，各管一件事
 *
 *  - **频段能量**：这一帧有多响，反映的是「现在」。
 *  - **拍包络**（[RealtimeFrame.beatEnvelope]）：这一拍走到哪了，反映的是「节奏位置」。
 *    有模型网格时按相位算，没有时按 FFT 命中后指数衰减。
 *  - **段落亮度**（[RealtimeFrame.sectionLevel]）：这一段整体多满，反映的是「结构」。
 *    慢速平滑，不参与逐帧跳变，只把整条视效往上/往下抬一档。
 *
 * 三者相乘（再乘静音/伴奏抑制）才是最终亮度，所以「前奏暗、副歌亮、鼓点亮」
 * 是同一套数的自然结果，不需要给每种情况写分支。
 */
internal class RealtimeFeatureBus(
    private val engine: CrossfadeEngine,
    /** 当前曲的落库上下文（网格 / 段落 / 静音 / 人声）。默认空：没有分析数据时全走兜底。 */
    private val contextSource: VisualContextSource = VisualContextSource.EMPTY,
    /** 当前播放位置（毫秒）；由宿主从 engine 快照读。 */
    private val positionMs: () -> Long = { 0L },
) : RealtimeFeatureSource {

    /**
     * 分析放在 Default 而不是主线程：一次 pump 要搬两千个样本、补窗、做 1024 点
     * FFT，还要求 12 个频段，放在主线程会直接吃掉一帧的预算，视效反而更卡。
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

    /** 频段边界（bin 下标）按采样率缓存：换输出设备（44.1k ↔ 48k）才重算。 */
    private var bandRanges: IntArray? = null
    private var bandRangesRate = 0

    private val bandRaw = FloatArray(BAND_COUNT)
    private val bandSmooth = FloatArray(BAND_COUNT)

    /** 段落亮度的慢速跟随值；-1 = 还没有段落数据。 */
    private var sectionSmooth = -1f
    private var lastSectionKey = ""

    /** 播放页可见 / Lite 联动请求，两个来源各自记账（见 [setExternalSampling]）。 */
    private var pageVisible = false
    private var externalWanted = false

    override fun setSamplingEnabled(enabled: Boolean) {
        pageVisible = enabled
        applySampling()
    }

    /**
     * Lite 联动读取频谱时开的第二个开关。
     *
     * 不能复用 [setSamplingEnabled]：播放页每次进出都无条件写这个值，会把 Lite 正在用的
     * 取样顺手关掉（表现就是「切一下 Folia 界面，Lite 的频谱就死了」）。
     */
    override fun setExternalSampling(enabled: Boolean) {
        externalWanted = enabled
        applySampling()
    }

    private fun applySampling() {
        val wanted = pageVisible || externalWanted
        engine.setRealtimeTap(wanted)
        if (wanted) start() else stop()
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
        sectionSmooth = -1f
        lastSectionKey = ""
        bandSmooth.fill(0f)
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

        val ctx = contextSource.current()
        val pos = positionMs().coerceAtLeast(0L)

        // 切歌 / seek：位置大幅回退就重置网格脉冲状态，避免残留上一首的拍相位。
        if (pos + SEEK_RESET_MS < lastPosition) {
            lastGridBeatIndex = -1
            sectionSmooth = -1f
            lastSectionKey = ""
        }
        lastPosition = pos

        val band = computeBands(re, im, binHz, sampleRate)
        val duck = duckFactor(ctx, pos)
        val sectionLevel = sectionLevel(ctx, pos)

        val beat = resolveBeat(ctx, pos, bass)
        // 叠完三层增益才是最终亮度；频段与标量同步缩放，视觉与 energy 语义一致。
        val gain = (beat.envelope * 0.62f + 0.38f) * duck
        for (i in band.indices) band[i] = (band[i] * gain).coerceIn(0f, 1f)

        _frames.value = RealtimeFrame(
            rms = rms * duck,
            bass = (bass * gain).coerceIn(0f, 1f),
            mid = (mid * gain).coerceIn(0f, 1f),
            treble = (treble * gain).coerceIn(0f, 1f),
            beat = beat.triggered,
            onBeat = beat.triggered,
            onDownbeat = beat.downbeat,
            beatPhase = beat.phase,
            bpm = beat.bpm,
            beatSource = beat.source,
            bands = band.toList(),
            beatEnvelope = beat.envelope,
            sectionLevel = sectionLevel,
        )
    }

    // ---- 频段 ---------------------------------------------------------------

    /**
     * 12 个对数间隔频段。40 Hz 以下是次声，16 kHz 以上基本只有噪声，都裁掉。
     *
     * 边界只算一次（按采样率缓存），每帧只做区间求和——这是把 3 段扩到 12 段
     * 还能保持 50 fps 的关键：多出来的成本是几十次乘加，不是多几次 FFT。
     */
    private fun computeBands(re: FloatArray, im: FloatArray, binHz: Float, sampleRate: Int): FloatArray {
        if (bandRangesRate != sampleRate || bandRanges == null) {
            bandRanges = buildBandRanges(binHz)
            bandRangesRate = sampleRate
        }
        val ranges = bandRanges!!
        for (i in 0 until BAND_COUNT) {
            val from = ranges[i * 2]
            val to = ranges[i * 2 + 1]
            bandRaw[i] = bandLevel(re, im, binHz, from * binHz, to * binHz)
        }
        // 攻击快、释放慢：鼓点起得快才有冲击，落得慢一点画面不会抖。
        for (i in 0 until BAND_COUNT) {
            val target = bandRaw[i]
            val coef = if (target > bandSmooth[i]) BAND_ATTACK else BAND_RELEASE
            bandSmooth[i] += (target - bandSmooth[i]) * coef
            bandRaw[i] = bandSmooth[i]
        }
        return bandRaw
    }

    private fun buildBandRanges(binHz: Float): IntArray {
        val out = IntArray(BAND_COUNT * 2)
        val ratio = (BAND_MAX_HZ / BAND_MIN_HZ).toDouble().pow(1.0 / BAND_COUNT)
        var edge = BAND_MIN_HZ.toDouble()
        for (i in 0 until BAND_COUNT) {
            val next = edge * ratio
            val from = (edge / binHz).toInt().coerceIn(1, FFT_SIZE / 2 - 1)
            val to = (next / binHz).toInt().coerceIn(from, FFT_SIZE / 2 - 1)
            out[i * 2] = from
            out[i * 2 + 1] = to
            edge = next
        }
        return out
    }

    // ---- 节拍 ---------------------------------------------------------------

    private class BeatState(
        val triggered: Boolean,
        val downbeat: Boolean,
        val envelope: Float,
        val phase: Float,
        val bpm: Float,
        val source: String,
    )

    private fun resolveBeat(ctx: TrackVisualContext, pos: Long, bass: Float): BeatState {
        if (ctx.hasBeat) {
            val beats = ctx.beatsMs
            val idx = beatIndexAt(beats, pos)
            val period = gridPeriodMs(beats)
            val triggered = idx >= 0 && idx != lastGridBeatIndex
            if (triggered) lastGridBeatIndex = idx

            val phase = if (idx >= 0 && period > 0f) {
                ((pos - beats[idx]).toFloat() / period).coerceIn(0f, 1f)
            } else {
                0f
            }
            // 相位 → 包络：刚过拍 = 1，接近下一拍 = 0。指数 1.8 让衰减更像「落下去」
            // 而不是线性滑落；40 ms 一帧也能看出形状。
            val envelope = if (idx >= 0) (1f - phase).pow(1.8f) else 0f

            val meter = ctx.effectiveMeter
            val isDownbeat = triggered && when {
                ctx.downbeatsMs.isNotEmpty() -> hitsDownbeat(ctx.downbeatsMs, beats[idx])
                // 模型没给重拍（老数据 / 弱拍检测失败）时按拍号推：每小节第一拍。
                else -> idx >= 0 && idx % meter == 0
            }
            // 低置信度网格只用来推进相位，不做重拍强调：错拍的曲子满幅强跳比不跳更糟。
            val trusted = ctx.confidence <= 0f || ctx.confidence >= MIN_CONFIDENCE
            val downbeat = isDownbeat && trusted

            lastBeatAtMs = System.currentTimeMillis()
            return BeatState(
                triggered = triggered,
                downbeat = downbeat,
                envelope = envelope,
                phase = phase,
                bpm = TrackVisualContext.bpmOf(beats),
                source = ctx.effectiveSource.name,
            )
        }

        // FFT 兜底（空窗期）：低频相对慢速均值跳起一截，命中后指数衰减出包络。
        val now = System.currentTimeMillis()
        val trig = bassFloorTrigger(bass, now)
        if (trig) lastBeatAtMs = now
        val since = (now - lastBeatAtMs).coerceAtLeast(0L)
        val envelope = exp(-since / FFT_ENVELOPE_MS).toFloat().coerceIn(0f, 1f)
        lastGridBeatIndex = -1
        return BeatState(
            triggered = trig,
            downbeat = false,
            envelope = if (trig) 1f else envelope,
            phase = 0f,
            bpm = 0f,
            // 没有网格时明确告诉消费端「这是兜底」，不要显示 BPM。
            source = TrackVisualContext.EMPTY.source.name,
        )
    }

    private fun bassFloorTrigger(bass: Float, now: Long): Boolean {
        val trig = bass > BASS_FLOOR_MIN && bass - bassFloor > BEAT_DELTA &&
            now - lastBeatAtMs >= BEAT_MIN_GAP_MS
        bassFloor += (bass - bassFloor) * BASS_FLOOR_SMOOTH
        return trig
    }

    private fun hitsDownbeat(downbeats: List<Long>, beat: Long): Boolean {
        var lo = 0
        var hi = downbeats.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = downbeats[mid]
            when {
                v == beat -> return true
                v < beat -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return false
    }

    // ---- 段落 / 静音 / 人声 ---------------------------------------------------

    /**
     * 段落亮度：找到当前位置所在的段，慢速跟随它的 level。
     *
     * 为什么不直接乘上去：段落边界处 level 会阶跃（主歌 0.5 → 副歌 0.9），
     * 视效突然提亮会像「闪了一下」。用 3% 的时间常数跟过去（约 0.6 s），
     * 听感上正好是「推到副歌时慢慢亮起来」。
     */
    private fun sectionLevel(ctx: TrackVisualContext, pos: Long): Float {
        if (ctx.sections.isEmpty()) {
            sectionSmooth = -1f
            lastSectionKey = ""
            return -1f
        }
        var target = -1f
        var key = ""
        for (s in ctx.sections) {
            if (pos >= s.startMs && pos < s.endMs) {
                target = s.level
                key = "${s.startMs}"
                break
            }
        }
        if (target < 0f) {
            // 位置在所有段之外（尾奏之后 / 数据不全）：交给上一段的亮度，不要归零。
            target = sectionSmooth.coerceAtLeast(0f)
        }
        if (sectionSmooth < 0f || key != lastSectionKey) {
            lastSectionKey = key
            if (sectionSmooth < 0f) sectionSmooth = target
        }
        sectionSmooth += (target - sectionSmooth) * SECTION_SMOOTH
        return sectionSmooth.coerceIn(0f, 1f)
    }

    /**
     * 静音与纯伴奏的抑制系数。
     *
     *  - 首尾静音（分析过才敢用）：压到 0.35，前奏空白不再满屏乱跳；
     *  - 人声区间之外：0.82，纯伴奏段整体略暗，人声进来时自然抬一档。
     *
     * 这两个值都不是 0：用户放歌时看到「完全黑掉」会以为视效坏了。
     */
    private fun duckFactor(ctx: TrackVisualContext, pos: Long): Float {
        if (ctx.silenceAnalyzed) {
            if (pos < ctx.headSilenceMs) return SILENCE_DUCK
            if (ctx.durationMs > 0 && pos > ctx.durationMs - ctx.tailSilenceMs) return SILENCE_DUCK
        }
        if (ctx.vocalRanges.isNotEmpty() && !inVocalRange(ctx.vocalRanges, pos)) {
            return INSTRUMENTAL_DUCK
        }
        return 1f
    }

    private fun inVocalRange(ranges: List<dev.folia.domain.analysis.VocalRange>, pos: Long): Boolean {
        for (r in ranges) {
            if (r.startMs > pos) return false // 区间按起点升序，后面的只会更晚
            if (pos < r.endMs) return true
        }
        return false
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

        /**
         * 画面更新间隔：50 fps。
         *
         * 25 fps 时一拍只有 12 帧左右，拍包络在快歌上会明显台阶化；
         * 50 fps 的代价只是每秒多做 25 次 1024 点 FFT（约 2–3% 单核），换得来。
         */
        const val FRAME_MS = 20L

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

        /** 12 段对数频段。 */
        const val BAND_COUNT = 12
        const val BAND_MIN_HZ = 40f
        const val BAND_MAX_HZ = 16_000f

        /** 频段包络：攻击快（0.75）、释放慢（0.28），时域上约 10 ms / 30 ms。 */
        const val BAND_ATTACK = 0.75f
        const val BAND_RELEASE = 0.28f

        /** FFT 兜底节拍的包络时间常数：180 ms 衰减到 1/e。 */
        const val FFT_ENVELOPE_MS = 180f

        /** 段落亮度的跟随系数：20 ms 一帧下约 0.6 s 到达目标。 */
        const val SECTION_SMOOTH = 0.035f

        /** 静音段与纯伴奏段的亮度系数。 */
        const val SILENCE_DUCK = 0.35f
        const val INSTRUMENTAL_DUCK = 0.82f

        /** 低于这个置信度的网格不做重拍强调（仍用于相位推进）。 */
        const val MIN_CONFIDENCE = 0.35f
    }
}
