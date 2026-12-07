package dev.folia.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.folia.domain.model.FilterType
import dev.folia.domain.model.MonoMode
import dev.folia.domain.model.PeqBand
import dev.folia.domain.model.Prescription
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 十节调音链的 media3 重写。
 *
 * 旧实现是 C++ `dsp::registry()` 里的一串模块（rg → preamp → peq → crossfeed → width →
 * tone → loudness → matrix → limiter → dither）。迁移到 Media3 后，解码与输出交给 ExoPlayer，
 * 这一段 PCM 处理落到 [AudioProcessor] 里：由 `FoliaRenderersFactory` 把它插进
 * `DefaultAudioSink` 的处理器链，ExoPlayer 在写 AudioTrack 之前把 PCM 交给我们。
 *
 * 设计约束：
 *  - **实时安全**：`queueInput` 里不分配对象（滤波器与缓冲都在构造/configure 期建好），
 *    只做标量运算与内存拷贝；参数变化只在缓冲区边界重算系数。
 *  - **线程**：`setPrescription` 可在任意线程调用（ToneSession 的 scope 是 Default），
 *    通过 [AtomicReference] 交接；`queueInput` 在播放器音频线程读，二者不共享可变状态。
 *  - **直通零成本**：`PassThrough` / 全中性时整段逐字节拷贝，不做逐样本数学。
 *
 * 与 C++ 原版的差异（诚实边界）：
 *  - 交叉馈送是「中置混合」的简化版，不建模耳间延迟与 HRTF；听感上仍是「收紧头中效应」。
 *  - 限幅是无前瞻的峰值限幅（快 attack / 慢 release），不做真峰过采样检测。
 *  - 参数在缓冲区边界直接切换，没有 C++ 的逐样本平滑；极端快速拖动时可能出现极轻微阶跃。
 *  - 抖动仅在 16-bit 输出时注入；float 输出不做（float 本身无量化误差）。
 */
@UnstableApi
class FoliaDspAudioProcessor : BaseAudioProcessor() {

    private val prescriptionRef = AtomicReference(Prescription())

    /** 与 [prescriptionRef] 相等的最近一次已生效配方；用于判断是否需要重算系数。 */
    private var applied: Prescription? = null

    private var sampleRate = 48_000
    private var channelCount = 2
    private var encoding = C.ENCODING_PCM_16BIT

    private val peqL = Array(MAX_PEQ_BANDS) { Biquad() }
    private val peqR = Array(MAX_PEQ_BANDS) { Biquad() }
    private var activePeqCount = 0

    private val bassL = Biquad()
    private val bassR = Biquad()
    private val trebleL = Biquad()
    private val trebleR = Biquad()
    private val loudLowL = Biquad()
    private val loudLowR = Biquad()
    private val loudHighL = Biquad()
    private val loudHighR = Biquad()

    /** 限幅器的增益包络（1 = 未衰减）。 */
    private var limiterGain = 1f

    /** xorshift 状态：给 TPDF 抖动提供无分配、无锁的伪随机数。 */
    private var rngState = 0x9E3779B9.toInt()

    /** 由播放器控制层在配方变化时调用；任意线程安全。 */
    fun setPrescription(prescription: Prescription) {
        prescriptionRef.set(prescription)
    }

    // ---- BaseAudioProcessor 生命周期 ----------------------------------------

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        // 只处理单/双声道；多声道原样旁路（交给系统下混），不在这里悄悄改声道语义。
        if (inputAudioFormat.channelCount != 1 && inputAudioFormat.channelCount != 2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        applied = null
        resetFilterState()
        limiterGain = 1f
        return inputAudioFormat
    }

    override fun onFlush() {
        applied = null
        resetFilterState()
        limiterGain = 1f
    }

    override fun onReset() {
        applied = null
        resetFilterState()
        limiterGain = 1f
    }

    // ---- 音频处理 -----------------------------------------------------------

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size <= 0) return

        val output = replaceOutputBuffer(size)
        inputBuffer.order(ByteOrder.nativeOrder())
        output.order(ByteOrder.nativeOrder())

        val p = prescriptionRef.get().sanitized()
        if (p.passthrough || isNeutral(p)) {
            // 原样逐字节拷贝：不读样本、不做数学，保证直通时零染色。
            output.put(inputBuffer)
            output.flip()
            return
        }

        ensureCoefficients(p)

        val stereo = channelCount == 2
        val frameCount = size / ((if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2) * channelCount)
        val gain = dbToLinear(p.replayGainDb) * dbToLinear(p.preampDb)
        val crossfeed = p.crossfeed.coerceIn(0f, 1f)
        val width = p.width.coerceIn(0f, 2f)
        val balance = p.balance.coerceIn(-1f, 1f)
        val limiterThreshold = dbToLinear(p.limiterThresholdDb)
        val dither = p.ditherEnabled && encoding == C.ENCODING_PCM_16BIT

        for (frame in 0 until frameCount) {
            var l = readSample(inputBuffer)
            var r = if (stereo) readSample(inputBuffer) else l

            // 1) 响度增益 + 2) 前级：合并成一次乘法
            l *= gain
            r *= gain

            // 3) 参数均衡：逐段 biquad（左右各一份状态，系数共享）
            for (band in 0 until activePeqCount) {
                l = peqL[band].process(l)
                if (stereo) r = peqR[band].process(r)
            }

            if (stereo) {
                // 4) 交叉馈送（简化）：向对侧混合少量中置成分
                if (crossfeed > EPSILON) {
                    val a = crossfeed * 0.5f
                    val mono = (l + r) * 0.5f
                    l = l * (1f - a) + mono * a
                    r = r * (1f - a) + mono * a
                }
                // 5) 立体声宽度：mid/side 缩放
                if (abs(width - 1f) > EPSILON) {
                    val mid = (l + r) * 0.5f
                    val side = (l - r) * 0.5f * width
                    l = mid + side
                    r = mid - side
                }
            }

            // 6) 音调：低/高架 shelf
            l = bassL.process(l)
            l = trebleL.process(l)
            if (stereo) {
                r = bassR.process(r)
                r = trebleR.process(r)
            }

            // 7) 响度补偿：小音量下补高低频
            l = loudLowL.process(l)
            l = loudHighL.process(l)
            if (stereo) {
                r = loudLowR.process(r)
                r = loudHighR.process(r)
            }

            if (stereo) {
                // 8) 声道矩阵
                when (p.monoMode) {
                    MonoMode.STEREO -> if (abs(balance) > EPSILON) {
                        if (balance > 0f) l *= (1f - balance) else r *= (1f + balance)
                    }
                    MonoMode.MONO -> {
                        val mono = (l + r) * 0.5f
                        l = mono
                        r = mono
                    }
                    MonoMode.LEFT -> r = 0f
                    MonoMode.RIGHT -> l = 0f
                }
            }

            // 9) 真峰限幅：快 attack、慢 release 的峰值增益包络
            if (p.limiterEnabled) {
                val peak = max(abs(l), if (stereo) abs(r) else 0f)
                val target = if (peak > limiterThreshold && peak > 0f) limiterThreshold / peak else 1f
                val coeff = if (target < limiterGain) ATTACK else RELEASE
                limiterGain += (target - limiterGain) * coeff
                l *= limiterGain
                if (stereo) r *= limiterGain
            }

            // 10) TPDF 抖动（仅 16-bit 输出）：两个均匀噪声相减
            if (dither) {
                l += (nextNoise() - nextNoise())
                if (stereo) r += (nextNoise() - nextNoise())
            }

            writeSample(output, l)
            if (stereo) writeSample(output, r)
        }

        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    // ---- 系数重算 -----------------------------------------------------------

    private fun ensureCoefficients(p: Prescription) {
        if (p == applied) return

        val bands = p.peq.take(MAX_PEQ_BANDS)
        activePeqCount = 0
        for (band in bands) {
            if (!band.enabled) continue
            configureBand(peqL[activePeqCount], band)
            configureBand(peqR[activePeqCount], band)
            activePeqCount++
        }

        // 音调：低频架 120 Hz、高频架 6 kHz。
        bassL.setShelf(sampleRate, 120f, p.bassDb, high = false)
        bassR.setShelf(sampleRate, 120f, p.bassDb, high = false)
        trebleL.setShelf(sampleRate, 6_000f, p.trebleDb, high = true)
        trebleR.setShelf(sampleRate, 6_000f, p.trebleDb, high = true)

        // 响度：标准等响补偿近似——低端补得更多，高端补得少一些。
        val lowGain = p.loudnessAmount * 6f
        val highGain = p.loudnessAmount * 3f
        loudLowL.setShelf(sampleRate, 120f, lowGain, high = false)
        loudLowR.setShelf(sampleRate, 120f, lowGain, high = false)
        loudHighL.setShelf(sampleRate, 9_000f, highGain, high = true)
        loudHighR.setShelf(sampleRate, 9_000f, highGain, high = true)

        applied = p
    }

    private fun configureBand(biquad: Biquad, band: PeqBand) {
        when (band.type) {
            FilterType.PEAK -> biquad.setPeak(sampleRate, band.freqHz, band.gainDb, band.q)
            FilterType.LOW_SHELF -> biquad.setShelf(sampleRate, band.freqHz, band.gainDb, high = false)
            FilterType.HIGH_SHELF -> biquad.setShelf(sampleRate, band.freqHz, band.gainDb, high = true)
            FilterType.LOW_PASS -> biquad.setLowPass(sampleRate, band.freqHz, band.q)
            FilterType.HIGH_PASS -> biquad.setHighPass(sampleRate, band.freqHz, band.q)
        }
    }

    private fun resetFilterState() {
        for (band in 0 until MAX_PEQ_BANDS) {
            peqL[band].reset()
            peqR[band].reset()
        }
        bassL.reset(); bassR.reset()
        trebleL.reset(); trebleR.reset()
        loudLowL.reset(); loudLowR.reset()
        loudHighL.reset(); loudHighR.reset()
        activePeqCount = 0
    }

    // ---- 采样读写 -----------------------------------------------------------

    private fun readSample(buffer: ByteBuffer): Float =
        if (encoding == C.ENCODING_PCM_FLOAT) buffer.float
        else buffer.short / 32_768f

    private fun writeSample(buffer: ByteBuffer, value: Float) {
        val clamped = value.coerceIn(-1f, 1f)
        if (encoding == C.ENCODING_PCM_FLOAT) {
            buffer.putFloat(clamped)
        } else {
            buffer.putShort((clamped * 32_767f).toInt().toShort())
        }
    }

    /** TPDF：两个 [-1,1] 均匀噪声相减，幅度约 ±1 LSB。 */
    private fun nextNoise(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return (x / Int.MAX_VALUE.toFloat()) * DITHER_LSB
    }

    private fun isNeutral(p: Prescription): Boolean =
        abs(p.replayGainDb) <= EPSILON &&
            abs(p.preampDb) <= EPSILON &&
            p.peq.none { it.enabled } &&
            p.crossfeed <= EPSILON &&
            abs(p.width - 1f) <= EPSILON &&
            abs(p.bassDb) <= EPSILON &&
            abs(p.trebleDb) <= EPSILON &&
            p.loudnessAmount <= EPSILON &&
            p.monoMode == MonoMode.STEREO &&
            abs(p.balance) <= EPSILON &&
            !p.limiterEnabled &&
            !p.ditherEnabled

    /**
     * 单个二阶节（Direct Form I）。系数在缓冲区边界整份替换；状态跨缓冲区保留，
     * 所以拖动参数不会在缓冲边界之外重建滤波器历史。
     */
    private class Biquad {
        private var b0 = 1f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var x1 = 0f
        private var x2 = 0f
        private var y1 = 0f
        private var y2 = 0f

        fun reset() {
            x1 = 0f; x2 = 0f; y1 = 0f; y2 = 0f
        }

        fun process(x: Float): Float {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x
            y2 = y1; y1 = y
            return y
        }

        fun setPeak(fs: Int, freq: Float, gainDb: Float, q: Float) {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / fs
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.05f))
            set(
                b0 = 1.0 + alpha * a,
                b1 = -2.0 * cosW,
                b2 = 1.0 - alpha * a,
                a0 = 1.0 + alpha / a,
                a1 = -2.0 * cosW,
                a2 = 1.0 - alpha / a,
            )
        }

        fun setShelf(fs: Int, freq: Float, gainDb: Float, high: Boolean) {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / fs
            val cosW = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(2.0) // S = 1
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            if (!high) {
                set(
                    b0 = a * ((a + 1) - (a - 1) * cosW + twoSqrtAAlpha),
                    b1 = 2 * a * ((a - 1) - (a + 1) * cosW),
                    b2 = a * ((a + 1) - (a - 1) * cosW - twoSqrtAAlpha),
                    a0 = (a + 1) + (a - 1) * cosW + twoSqrtAAlpha,
                    a1 = -2 * ((a - 1) + (a + 1) * cosW),
                    a2 = (a + 1) + (a - 1) * cosW - twoSqrtAAlpha,
                )
            } else {
                set(
                    b0 = a * ((a + 1) + (a - 1) * cosW + twoSqrtAAlpha),
                    b1 = -2 * a * ((a - 1) + (a + 1) * cosW),
                    b2 = a * ((a + 1) + (a - 1) * cosW - twoSqrtAAlpha),
                    a0 = (a + 1) - (a - 1) * cosW + twoSqrtAAlpha,
                    a1 = 2 * ((a - 1) - (a + 1) * cosW),
                    a2 = (a + 1) - (a - 1) * cosW - twoSqrtAAlpha,
                )
            }
        }

        fun setLowPass(fs: Int, freq: Float, q: Float) {
            val w0 = 2.0 * PI * freq / fs
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.05f))
            set(
                b0 = (1 - cosW) / 2,
                b1 = 1 - cosW,
                b2 = (1 - cosW) / 2,
                a0 = 1 + alpha,
                a1 = -2 * cosW,
                a2 = 1 - alpha,
            )
        }

        fun setHighPass(fs: Int, freq: Float, q: Float) {
            val w0 = 2.0 * PI * freq / fs
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q.coerceAtLeast(0.05f))
            set(
                b0 = (1 + cosW) / 2,
                b1 = -(1 + cosW),
                b2 = (1 + cosW) / 2,
                a0 = 1 + alpha,
                a1 = -2 * cosW,
                a2 = 1 - alpha,
            )
        }

        private fun set(
            b0: Double, b1: Double, b2: Double,
            a0: Double, a1: Double, a2: Double,
        ) {
            val inv = 1.0 / a0
            this.b0 = (b0 * inv).toFloat()
            this.b1 = (b1 * inv).toFloat()
            this.b2 = (b2 * inv).toFloat()
            this.a1 = (a1 * inv).toFloat()
            this.a2 = (a2 * inv).toFloat()
        }
    }

    private companion object {
        const val MAX_PEQ_BANDS = 10
        const val EPSILON = 0.005f
        const val ATTACK = 0.5f
        const val RELEASE = 0.002f
        const val DITHER_LSB = 1f / 32_768f

        fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()
    }
}
