package dev.folia.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.folia.domain.model.Prescription
import dev.folia.domain.tone.BiquadMath
import dev.folia.domain.tone.ToneConstants
import dev.folia.domain.tone.ToneLimits
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 音频效果链（对齐 Folium major 的十段均衡 + 九项效果链 + 母线输出）。
 *
 * ```
 * preamp(ReplayGain + 前级)
 *   → 10 段 EQ(31~16k Hz, Q=1.4) → 高通/低通(中性走旁路) → 饱和 → 位深压缩
 *   → 抖晃延迟 → 宽度 → 动态 → 空间混响 → 黑胶底噪
 *   → clarity/loudness/交叉馈送/平衡 → 限幅 → 输出上限/抖动
 *   → 干湿混合 → 淡入淡出增益
 * ```
 *
 * 约束：
 *  - **实时安全**：`queueInput` 不分配对象；全部滤波器、延迟线、混响缓冲与系数数组在构造/onConfigure 建立；
 *  - **系数唯一来源**：biquad 系数一律来自 domain 的 [BiquadMath]，与 [dev.folia.domain.tone.EqResponse] 共用公式；
 *  - **参数平滑**：每个子块（[SUB_BLOCK_FRAMES] 帧）向目标一阶平滑（[SMOOTH_TAU_MS]），
 *    总开关/旁路由干湿混合斜坡过渡，无咔哒声；
 *  - **线程**：`setPrescription` 可在任意线程调用，通过 [AtomicReference] 交接；
 *  - **直通零成本**：直通且湿声归零、无淡变、无实时取样时逐字节拷贝。
 */
@UnstableApi
class FoliaDspAudioProcessor : BaseAudioProcessor() {

    private val prescriptionRef = AtomicReference(Prescription().sanitized())

    // ---- 交叉淡化 / 起播淡入增益（与调音链相互独立）--------------------------

    private val gainTargetRef = AtomicInteger(GAIN_UNITY)
    private val gainRequestSeq = AtomicInteger(0)
    private val gainRampMsRef = AtomicInteger(DECLICK_MS.toInt())
    private val gainHoldSilence = AtomicBoolean(false)

    private var gainNow = 1f
    private var gainFramesLeft = 0
    private var gainStep = 0f
    private var gainSeenSeq = 0
    private var gainSnapNext = true

    @Volatile
    private var gainSnapshot = 1f

    // ---- 流格式与处理状态 ---------------------------------------------------

    private var applied: Prescription? = null
    private var pendingSnap = true
    private var coefficientsDirty = false

    private var sampleRate = 48_000
    private var channelCount = 2
    private var encoding = C.ENCODING_PCM_16BIT

    // ---- 滤波器组（左右各一份，系数共享）------------------------------------

    private val eqL = Array(ToneLimits.EQ_BANDS) { Biquad() }
    private val eqR = Array(ToneLimits.EQ_BANDS) { Biquad() }
    private val highpassL = Biquad()
    private val highpassR = Biquad()
    private val lowpassL = Biquad()
    private val lowpassR = Biquad()
    private val noiseBandL = Biquad()
    private val noiseBandR = Biquad()
    private val clarityL = Biquad()
    private val clarityR = Biquad()
    private val loudLowL = Biquad()
    private val loudLowR = Biquad()
    private val loudHighL = Biquad()
    private val loudHighR = Biquad()

    /** 系数重算复用缓冲（b0,b1,b2,a1,a2），避免音频线程分配。 */
    private val coeffScratch = DoubleArray(5)

    // ---- 延迟线 / 空间混响（onConfigure 时按采样率分配）----------------------

    private var wowBufferL = FloatArray(1)
    private var wowBufferR = FloatArray(1)
    private var wowMask = 0
    private var wowWrite = 0
    private var wowPhase = 0.0

    private var reverb = Reverb(48_000)
    private var noiseCrackleL = 0f
    private var noiseCrackleR = 0f

    // ---- 平滑参数（音频线程私有）--------------------------------------------

    private val smoothCur = FloatArray(SMOOTH_COUNT)
    private val smoothTgt = FloatArray(SMOOTH_COUNT)

    /** 压缩器增益包络（dB，0 = 不压缩）。 */
    private var compGainDb = 0f

    /** 限幅器增益包络（1 = 未衰减）。 */
    private var limiterGain = 1f

    /** 截止滤波中性交叉淡化（1 = 走旁路）。 */
    private var filterBypass = 1f

    /** xorshift 状态：给抖动与黑胶底噪提供无分配、无锁的伪随机数。 */
    private var rngState = 0x9E3779B9.toInt()

    /** 饱和响度补偿只在 shape 变化时重算，避免每个子块重复积分。 */
    private var cachedSatShape = -1f
    private var cachedSatGain = 1f

    // ---- 实时取样（律动视效）------------------------------------------------

    private val tapRing = FloatArray(TAP_RING_SIZE)
    @Volatile
    private var tapWrite = 0
    @Volatile
    private var tapEnabled = false
    private var tapRead = 0

    /**
     * 由播放器控制层在配方变化时调用；任意线程安全。
     * 合法性夹取在调用线程完成，`queueInput` 里只读不可变快照。
     */
    fun setPrescription(prescription: Prescription) {
        prescriptionRef.set(prescription.sanitized())
    }

    fun setFadeGain(gain: Float) = setFadeGain(gain, DECLICK_MS)

    fun setFadeGain(gain: Float, rampMs: Long) {
        val clamped = gain.coerceIn(0f, 1f)
        gainRampMsRef.set(rampMs.coerceIn(0L, MAX_RAMP_MS).toInt())
        gainTargetRef.set((clamped * GAIN_UNITY).toInt())
        gainRequestSeq.incrementAndGet()
    }

    fun holdSilence() {
        gainTargetRef.set(0)
        gainRampMsRef.set(0)
        gainHoldSilence.set(true)
        gainRequestSeq.incrementAndGet()
    }

    fun currentGain(): Float = gainSnapshot

    // ---- BaseAudioProcessor 生命周期 ----------------------------------------

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount != 1 && inputAudioFormat.channelCount != 2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding

        // 抖晃延迟线：基础 12 ms + 最大调制 5.1 ms，留 8 ms 余量。
        val wowLength = max(64, nextPowerOfTwo((0.030 * sampleRate).toInt()))
        wowBufferL = FloatArray(wowLength)
        wowBufferR = FloatArray(wowLength)
        wowMask = wowLength - 1
        wowWrite = 0
        wowPhase = 0.0

        reverb = Reverb(sampleRate)
        resetGainState()
        resetProcessingState()
        tapRead = 0
        tapWrite = 0
        return inputAudioFormat
    }

    override fun onFlush() {
        resetGainState()
        resetProcessingState()
        tapRead = 0
        tapWrite = 0
    }

    override fun onReset() {
        resetGainState()
        resetProcessingState()
    }

    private fun resetProcessingState() {
        applied = null
        pendingSnap = true
        coefficientsDirty = false
        eqL.forEach { it.reset() }
        eqR.forEach { it.reset() }
        highpassL.reset(); highpassR.reset()
        lowpassL.reset(); lowpassR.reset()
        noiseBandL.reset(); noiseBandR.reset()
        clarityL.reset(); clarityR.reset()
        loudLowL.reset(); loudLowR.reset()
        loudHighL.reset(); loudHighR.reset()
        wowBufferL.fill(0f)
        wowBufferR.fill(0f)
        reverb.reset()
        noiseCrackleL = 0f
        noiseCrackleR = 0f
        compGainDb = 0f
        limiterGain = 1f
        filterBypass = 1f
        cachedSatShape = -1f
        cachedSatGain = 1f
        java.util.Arrays.fill(smoothCur, 0f)
        java.util.Arrays.fill(smoothTgt, 0f)
    }

    // ---- 增益斜坡（音频线程推进）--------------------------------------------

    private fun resetGainState() {
        gainNow = gainTargetRef.get() / GAIN_UNITY.toFloat()
        gainFramesLeft = 0
        gainStep = 0f
        gainSeenSeq = gainRequestSeq.get()
        gainSnapNext = true
        gainSnapshot = gainNow
    }

    private fun beginGainBlock() {
        if (gainHoldSilence.getAndSet(false)) {
            gainNow = 0f
            gainFramesLeft = 0
            gainStep = 0f
            gainSnapshot = 0f
            gainSnapNext = false
        }
        val target = gainTargetRef.get() / GAIN_UNITY.toFloat()
        val seq = gainRequestSeq.get()
        if (gainSnapNext) {
            gainNow = target
            gainFramesLeft = 0
            gainStep = 0f
            gainSnapNext = false
            gainSeenSeq = seq
            gainSnapshot = gainNow
            return
        }
        if (seq != gainSeenSeq) {
            gainSeenSeq = seq
            val frames = (gainRampMsRef.get().toLong() * sampleRate / 1_000L).toInt()
            if (frames <= 0 || abs(target - gainNow) < GAIN_SNAP) {
                gainNow = target
                gainFramesLeft = 0
                gainStep = 0f
            } else {
                gainFramesLeft = frames
                gainStep = (target - gainNow) / frames
            }
            gainSnapshot = gainNow
        } else if (gainFramesLeft == 0) {
            gainNow = target
        }
    }

    private fun advanceGain(): Float {
        if (gainFramesLeft > 0) {
            gainNow += gainStep
            gainFramesLeft--
            if (gainFramesLeft == 0) {
                gainNow = gainTargetRef.get() / GAIN_UNITY.toFloat()
                gainStep = 0f
            }
        }
        return gainNow
    }

    val sampleRateHz: Int get() = sampleRate

    fun setTapEnabled(enabled: Boolean) {
        tapEnabled = enabled
    }

    fun drainTap(out: FloatArray): Int {
        val w = tapWrite
        var r = tapRead
        var n = 0
        while (r != w && n < out.size) {
            out[n++] = tapRing[r]
            r = (r + 1) and TAP_MASK
        }
        tapRead = r
        return n
    }

    // ---- 目标下发与系数重算 -------------------------------------------------

    private fun applyTargets(p: Prescription, snap: Boolean) {
        val e = p.effects
        val m = p.master
        val hpHz = min(e.highpassHz.toDouble(), 0.475 * sampleRate).toFloat()
        val lpHz = min(e.lowpassHz.toDouble(), 0.475 * sampleRate).toFloat()

        smoothTgt[IDX_PREAMP] = m.preampDb + p.replayGainDb
        smoothTgt[IDX_HP_HZ] = hpHz
        smoothTgt[IDX_LP_HZ] = lpHz
        smoothTgt[IDX_DRIVE] = e.drive
        smoothTgt[IDX_CRUSH] = e.crush
        smoothTgt[IDX_WOW] = e.wow
        smoothTgt[IDX_WIDTH] = e.width
        smoothTgt[IDX_PUNCH] = e.punch
        smoothTgt[IDX_SPACE] = e.space
        smoothTgt[IDX_NOISE] = e.noise
        smoothTgt[IDX_CLARITY_DB] = ToneConstants.clarityGainDb(m.clarity).toFloat()
        smoothTgt[IDX_LOUD_LOW_DB] = ToneConstants.loudnessLowGainDb(m.loudness).toFloat()
        smoothTgt[IDX_LOUD_HIGH_DB] = ToneConstants.loudnessHighGainDb(m.loudness).toFloat()
        smoothTgt[IDX_CROSSFEED] = m.crossfeed
        smoothTgt[IDX_BALANCE] = m.balance
        smoothTgt[IDX_LIM_THRESHOLD] = m.limiterThresholdDb
        smoothTgt[IDX_CEILING] = m.outputCeilingDb
        smoothTgt[IDX_DITHER] = m.dither
        smoothTgt[IDX_REV_ROOM] = e.reverbRoom
        smoothTgt[IDX_REV_DAMP] = e.reverbDamp
        smoothTgt[IDX_REV_PREDELAY] = e.reverbPreDelayMs
        smoothTgt[IDX_COMP_TH] = e.compThresholdDb
        smoothTgt[IDX_COMP_RATIO] = e.compRatio
        smoothTgt[IDX_COMP_ATK] = e.compAttackMs
        smoothTgt[IDX_COMP_REL] = e.compReleaseMs
        smoothTgt[IDX_WET] = if (p.enabled) 1f else 0f

        val activeGains = p.activeGains
        for (i in 0 until ToneLimits.EQ_BANDS) {
            smoothTgt[IDX_EQ_GAIN + i] = activeGains[i]
        }

        if (snap) {
            System.arraycopy(smoothTgt, 0, smoothCur, 0, SMOOTH_COUNT)
            coefficientsDirty = true
        }
    }

    /** 用当前平滑值重算全部 biquad 系数；每子块最多一次，复用 coeffScratch 零分配。 */
    private fun applyCoefficients() {
        val sr = sampleRate.toDouble()
        for (i in 0 until ToneLimits.EQ_BANDS) {
            val active = BiquadMath.fillEqBand(sr, i, smoothCur[IDX_EQ_GAIN + i].toDouble(), coeffScratch)
            if (active) {
                eqL[i].setCoeffs(coeffScratch)
                eqR[i].setCoeffs(coeffScratch)
            } else {
                eqL[i].setPassthrough()
                eqR[i].setPassthrough()
            }
        }

        val hpActive = BiquadMath.fillHighPass(sr, smoothCur[IDX_HP_HZ].toDouble(), ToneConstants.FILTER_Q, coeffScratch)
        if (hpActive) {
            highpassL.setCoeffs(coeffScratch)
            highpassR.setCoeffs(coeffScratch)
        } else {
            highpassL.setPassthrough()
            highpassR.setPassthrough()
        }
        val lpActive = BiquadMath.fillLowPass(sr, smoothCur[IDX_LP_HZ].toDouble(), ToneConstants.FILTER_Q, coeffScratch)
        if (lpActive) {
            lowpassL.setCoeffs(coeffScratch)
            lowpassR.setCoeffs(coeffScratch)
        } else {
            lowpassL.setPassthrough()
            lowpassR.setPassthrough()
        }
        val filtersNeutral = smoothCur[IDX_HP_HZ] <= ToneLimits.HIGHPASS_NEUTRAL_HZ + 0.5f &&
            smoothCur[IDX_LP_HZ] >= ToneLimits.LOWPASS_NEUTRAL_HZ - 0.5f
        filterBypass = if (filtersNeutral) 1f else 0f

        if (BiquadMath.fillBandpass(sr, ToneConstants.NOISE_BANDPASS_HZ, ToneConstants.NOISE_BANDPASS_Q, coeffScratch)) {
            noiseBandL.setCoeffs(coeffScratch)
            noiseBandR.setCoeffs(coeffScratch)
        }

        if (BiquadMath.fillPeaking(sr, ToneConstants.CLARITY_PEAK_HZ, smoothCur[IDX_CLARITY_DB].toDouble(),
                ToneConstants.CLARITY_Q, coeffScratch)
        ) {
            clarityL.setCoeffs(coeffScratch)
            clarityR.setCoeffs(coeffScratch)
        } else {
            clarityL.setPassthrough()
            clarityR.setPassthrough()
        }
        if (BiquadMath.fillLowShelf(sr, ToneConstants.LOUDNESS_LOW_HZ, smoothCur[IDX_LOUD_LOW_DB].toDouble(), coeffScratch)) {
            loudLowL.setCoeffs(coeffScratch)
            loudLowR.setCoeffs(coeffScratch)
        } else {
            loudLowL.setPassthrough()
            loudLowR.setPassthrough()
        }
        if (BiquadMath.fillHighShelf(sr, ToneConstants.LOUDNESS_HIGH_HZ, smoothCur[IDX_LOUD_HIGH_DB].toDouble(), coeffScratch)) {
            loudHighL.setCoeffs(coeffScratch)
            loudHighR.setCoeffs(coeffScratch)
        } else {
            loudHighL.setPassthrough()
            loudHighR.setPassthrough()
        }
    }

    private fun advanceSmoothing(frames: Int) {
        var dirty = false
        for (i in 0 until SMOOTH_COUNT) {
            val cur = smoothCur[i]
            val tgt = smoothTgt[i]
            if (cur != tgt) {
                val alpha = 1f - exp(-frames / (SMOOTH_TAU_MS * sampleRate / 1000f))
                val next = cur + (tgt - cur) * alpha
                smoothCur[i] = if (abs(tgt - next) < 1e-3f) tgt else next
                dirty = true
            }
        }
        coefficientsDirty = coefficientsDirty || dirty
    }

    // ---- 音频处理 -----------------------------------------------------------

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size <= 0) return

        val output = replaceOutputBuffer(size)
        inputBuffer.order(ByteOrder.nativeOrder())
        output.order(ByteOrder.nativeOrder())

        val p = prescriptionRef.get()
        if (p != applied) {
            applyTargets(p, snap = pendingSnap)
            pendingSnap = false
            applied = p
        }
        beginGainBlock()
        val fadeTarget = gainTargetRef.get() / GAIN_UNITY.toFloat()
        val tapping = tapEnabled

        if (!tapping && gainFramesLeft == 0 && fadeTarget >= 0.999f && gainNow >= 0.999f &&
            smoothCur[IDX_WET] <= 0f && smoothTgt[IDX_WET] <= 0f
        ) {
            output.put(inputBuffer)
            output.flip()
            return
        }

        val stereo = channelCount == 2
        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val frameCount = size / (bytesPerSample * channelCount)
        val dt = 1.0 / sampleRate

        var frameOffset = 0
        while (frameOffset < frameCount) {
            val subFrames = minOf(SUB_BLOCK_FRAMES, frameCount - frameOffset)
            advanceSmoothing(subFrames)
            if (coefficientsDirty) {
                applyCoefficients()
                coefficientsDirty = false
            }

            val wet = smoothCur[IDX_WET]
            val processWet = wet > 0f
            val preampGain = dbToLinear(smoothCur[IDX_PREAMP])
            val drive = smoothCur[IDX_DRIVE]
            val crush = smoothCur[IDX_CRUSH]
            val wow = smoothCur[IDX_WOW]
            val width = smoothCur[IDX_WIDTH]
            val punch = smoothCur[IDX_PUNCH]
            val space = smoothCur[IDX_SPACE]
            val noise = smoothCur[IDX_NOISE]
            val crossfeed = smoothCur[IDX_CROSSFEED]
            val balance = smoothCur[IDX_BALANCE]
            val limiterThreshold = smoothCur[IDX_LIM_THRESHOLD]
            val ceiling = smoothCur[IDX_CEILING]
            val dither = smoothCur[IDX_DITHER]
            val makeupGain = dbToLinear(punch * PUNCH_MAKEUP_DB)

            // 饱和：tanh(shape*x) / tanh(shape)，并用参考正弦 RMS 做响度补偿。
            val satShape = 1f + drive * 4f
            if (drive <= 0f) {
                cachedSatShape = -1f
                cachedSatGain = 1f
            } else if (satShape != cachedSatShape) {
                val satScale = tanh(satShape).toFloat()
                cachedSatGain = saturationCompensation(satShape, satScale) / satScale
                cachedSatShape = satShape
            }
            val satGain = cachedSatGain

            // 位深压缩：bits = 16 - sqrt(amount)*12，steps = 2^(bits-1)。
            val crushSteps = if (crush > 0f) max(2f, 2f.pow(15f - sqrt(crush) * 12f)) else 0f

            // 动态（punch）：Web Audio DynamicsCompressor 的映射；
            // 细化滑杆拉离「自动」(0) 时逐项显式接管，仍沿用强度滑杆的拐点与补偿。
            val compThreshold = if (smoothCur[IDX_COMP_TH] != 0f) smoothCur[IDX_COMP_TH] else -6f - punch * 26f
            val compRatio = if (smoothCur[IDX_COMP_RATIO] != 0f) smoothCur[IDX_COMP_RATIO] else 1f + punch * 7f
            val compKnee = 30f - punch * 18f
            val attackSec = if (smoothCur[IDX_COMP_ATK] != 0f) smoothCur[IDX_COMP_ATK] / 1000f else 0.008f
            val releaseSec = if (smoothCur[IDX_COMP_REL] != 0f) smoothCur[IDX_COMP_REL] / 1000f else 0.18f
            val compAttack = (1.0 - exp(-dt / attackSec)).toFloat()
            val compRelease = (1.0 - exp(-dt / releaseSec)).toFloat()
            val compSlope = 1f - 1f / compRatio

            // 空间混响细化：房间大小（梳状延迟缩放）、阻尼、预延迟逐子块跟随平滑值。
            reverb.setParams(smoothCur[IDX_REV_ROOM], smoothCur[IDX_REV_DAMP], smoothCur[IDX_REV_PREDELAY])

            // 背景噪声增益：amount^1.4 * 0.55。
            val noiseGain = if (noise > 0f) noise.pow(1.4f) * ToneConstants.NOISE_MAX_GAIN else 0f
            val wetSpace = space * 0.75f
            val dryTrim = 1f - space * 0.2f
            val wowDepth = wow * ToneConstants.WOW_MAX_DEPTH_SECONDS
            val flutterDepth = wow * ToneConstants.FLUTTER_MAX_DEPTH_SECONDS
            val pcm16 = encoding == C.ENCODING_PCM_16BIT

            for (frame in 0 until subFrames) {
                val fade = advanceGain()
                val dryL = readSample(inputBuffer)
                val dryR = if (stereo) readSample(inputBuffer) else dryL
                var l = dryL
                var r = dryR

                if (processWet) {
                    // 1) 前级（ReplayGain + 前级增益）
                    l *= preampGain
                    r *= preampGain

                    // 2) 固定十段均衡器
                    for (i in 0 until ToneLimits.EQ_BANDS) {
                        l = eqL[i].process(l)
                        if (stereo) r = eqR[i].process(r)
                    }

                    // 3) 截止滤波（中性端点走真正旁路，避免相位漂移）
                    if (filterBypass < 0.999f) {
                        val fl = highpassL.process(lowpassL.process(l))
                        val fr = if (stereo) highpassR.process(lowpassR.process(r)) else fl
                        l = l * filterBypass + fl * (1f - filterBypass)
                        r = r * filterBypass + fr * (1f - filterBypass)
                    }

                    // 4) 饱和（响度匹配）
                    if (drive > 0f) {
                        l = tanh(satShape * l) * satGain
                        if (stereo) r = tanh(satShape * r) * satGain
                    }

                    // 5) 位深压缩
                    if (crushSteps > 0f) {
                        l = (l * crushSteps).toInt() / crushSteps
                        if (stereo) r = (r * crushSteps).toInt() / crushSteps
                    }

                    // 6) 抖晃延迟（0.7 Hz wow + 6.8 Hz flutter）
                    if (wow > 0f) {
                        wowPhase += dt
                        val delaySec = ToneConstants.WOW_BASE_DELAY_SECONDS +
                            wowDepth * sin(2.0 * PI * ToneConstants.WOW_LFO_HZ * wowPhase) +
                            flutterDepth * sin(2.0 * PI * ToneConstants.FLUTTER_LFO_HZ * wowPhase)
                        val delayFrames = (delaySec * sampleRate).toInt().coerceAtLeast(0)
                        wowBufferL[wowWrite] = l
                        wowBufferR[wowWrite] = if (stereo) r else l
                        val read = (wowWrite - delayFrames) and wowMask
                        l = wowBufferL[read]
                        r = if (stereo) wowBufferR[read] else l
                        wowWrite = (wowWrite + 1) and wowMask
                    }

                    // 7) 立体声宽度：L' = mid + width*side，R' = mid - width*side
                    if (width != 1f) {
                        val mid = (l + r) * 0.5f
                        val side = (l - r) * 0.5f
                        l = mid + width * side
                        r = mid - width * side
                    }

                    // 8) 动态（punch）：前馈 + 立体声联动 + 软拐点 + 补偿
                    if (punch > 0f) {
                        val level = max(abs(l), abs(r))
                        val levelDb = if (level > 1e-6f) 20f * ln(level.toDouble()).toFloat() / LN10 else -120f
                        val over = levelDb - compThreshold
                        val targetDb = when {
                            over <= -compKnee * 0.5f -> 0f
                            over < compKnee * 0.5f -> {
                                val x = over + compKnee * 0.5f
                                -compSlope * x * x / (2f * compKnee)
                            }
                            else -> -compSlope * over
                        }
                        val coeff = if (targetDb < compGainDb) compAttack else compRelease
                        compGainDb += (targetDb - compGainDb) * coeff
                        val gain = dbToLinear(compGainDb) * makeupGain
                        l *= gain
                        r *= gain
                    } else if (compGainDb != 0f) {
                        compGainDb *= 0.99f
                    }

                    // 9) 空间混响（并行，干声轻微衰减）
                    if (space > 0f) {
                        val wetL = reverb.processL(l)
                        val wetR = reverb.processR(if (stereo) r else l)
                        l = l * dryTrim + wetL * wetSpace
                        r = r * dryTrim + wetR * wetSpace
                    }

                    // 10) 黑胶底噪（hiss + 稀疏爆豆，经带通）
                    if (noiseGain > 0f) {
                        noiseCrackleL *= 0.88f
                        noiseCrackleR *= 0.88f
                        if (nextRandom01() < 0.0007) noiseCrackleL = nextRandomSigned()
                        if (nextRandom01() < 0.0007) noiseCrackleR = nextRandomSigned()
                        val rawL = nextRandomSigned() * 0.12f + noiseCrackleL * 0.9f
                        val rawR = nextRandomSigned() * 0.12f + noiseCrackleR * 0.9f
                        l += noiseBandL.process(rawL) * noiseGain
                        r += noiseBandR.process(rawR) * noiseGain
                    }

                    // 11) 母带音色：清晰度、响度补偿、交叉馈送、平衡
                    l = loudHighL.process(clarityL.process(loudLowL.process(l)))
                    if (stereo) r = loudHighR.process(clarityR.process(loudLowR.process(r)))
                    else r = l

                    if (crossfeed > 0f) {
                        val a = 1f - crossfeed * 0.5f
                        val mono = (l + r) * 0.5f * crossfeed * 0.5f
                        val nl = l * a + mono
                        val nr = r * a + mono
                        l = nl
                        r = nr
                    }
                    if (abs(balance) > 1e-3f) {
                        if (balance < 0f) r *= 1f + balance
                        else l *= 1f - balance
                    }

                    // 12) 限幅（声压包络）
                    if (limiterThreshold < -0.05f) {
                        val threshold = dbToLinear(limiterThreshold)
                        val peak = max(abs(l), abs(r))
                        val target = if (peak > threshold) threshold / peak else 1f
                        val coeff = if (target < limiterGain) LIMITER_ATTACK else LIMITER_RELEASE
                        limiterGain += (target - limiterGain) * coeff
                        l *= limiterGain
                        r *= limiterGain
                    } else if (limiterGain < 0.999f) {
                        limiterGain += (1f - limiterGain) * LIMITER_RELEASE
                    }

                    // 13) 输出上限（绝对钳位）
                    if (ceiling < -0.05f) {
                        val cap = dbToLinear(ceiling)
                        l = l.coerceIn(-cap, cap)
                        r = r.coerceIn(-cap, cap)
                    }

                    // 14) 抖动（仅 16-bit，TPDF 两个均匀噪声相减）
                    if (dither > 0f && pcm16) {
                        val d1 = (nextRandomSigned() - nextRandomSigned()) * DITHER_LSB * dither
                        val d2 = (nextRandomSigned() - nextRandomSigned()) * DITHER_LSB * dither
                        l += d1
                        r += d2
                    }
                }

                // 干湿混合 + 淡入淡出
                l = (dryL + (l - dryL) * wet) * fade
                r = (dryR + (r - dryR) * wet) * fade

                if (tapping) {
                    tapRing[tapWrite] = (l + r) * 0.5f
                    tapWrite = (tapWrite + 1) and TAP_MASK
                }
                writeSample(output, l)
                if (stereo) writeSample(output, r)
            }
            frameOffset += subFrames
        }
        output.flip()
    }

    // ---- 采样读写与辅助 -----------------------------------------------------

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

    private fun nextRandom01(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return ((x ushr 8) and 0xFFFFFF) / 16_777_216f
    }

    private fun nextRandomSigned(): Float = nextRandom01() * 2f - 1f

    /** 与上游 createSaturationCurve 相同的参考正弦 RMS 补偿。 */
    private fun saturationCompensation(shape: Float, scale: Float): Float {
        var energy = 0.0
        val samples = 256
        for (i in 0 until samples) {
            val input = 0.5 * sin(2.0 * PI * i / samples)
            val shaped = tanh(shape * input) / scale
            energy += shaped * shaped
        }
        val rms = sqrt(energy / samples)
        return if (rms > 0.0) (0.5 / sqrt(2.0) / rms).toFloat() else 1f
    }

    /** 单个二阶节（Direct Form I），状态跨缓冲区保留。 */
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

        fun setPassthrough() {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
        }

        fun setCoeffs(c: DoubleArray) {
            b0 = c[0].toFloat()
            b1 = c[1].toFloat()
            b2 = c[2].toFloat()
            a1 = c[3].toFloat()
            a2 = c[4].toFloat()
        }

        fun process(x: Float): Float {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x
            y2 = y1; y1 = y
            return y
        }
    }

    /**
     * 轻量 Schroeder 混响（可选预延迟 + 4 梳状 + 2 全通），左右独立，零分配。
     *
     * 参数化（对照 [dev.folia.domain.tone.ToneLimits] 的细化滑杆）：
     *  - 房间大小：梳状/全通延迟按 [setParams] 的 roomScale 缩放，缓冲按最大房间 1.5 倍分配；
     *  - 阻尼：梳状反馈内的一阶低通系数（出厂 0.5）；
     *  - 预延迟：干声进混响网前的独立延迟线（出厂 0 ms，上限 100 ms）。
     */
    private class Reverb(sampleRate: Int) {
        private val sampleRateHz = sampleRate
        private val combBase = intArrayOf(
            (0.0297 * sampleRate).toInt(), (0.0371 * sampleRate).toInt(),
            (0.0411 * sampleRate).toInt(), (0.0437 * sampleRate).toInt(),
        )
        private val allpassBase = intArrayOf(
            (0.0050 * sampleRate).toInt(), (0.0117 * sampleRate).toInt(),
        )
        private val combL = combBase.map { FloatArray(max(2, (it * 1.5f).toInt())) }.toTypedArray()
        private val combR = combBase.map { FloatArray(max(2, (it * 1.5f).toInt())) }.toTypedArray()
        private val allL = allpassBase.map { FloatArray(max(2, (it * 1.5f).toInt())) }.toTypedArray()
        private val allR = allpassBase.map { FloatArray(max(2, (it * 1.5f).toInt())) }.toTypedArray()
        private val combIdxL = IntArray(4)
        private val combIdxR = IntArray(4)
        private val combFilterL = FloatArray(4)
        private val combFilterR = FloatArray(4)
        private val allIdxL = IntArray(2)
        private val allIdxR = IntArray(2)

        private val predelaySize = max(2, (0.100 * sampleRate).toInt())
        private val predelayL = FloatArray(predelaySize)
        private val predelayR = FloatArray(predelaySize)
        private var predelayWriteL = 0
        private var predelayWriteR = 0

        private val combLens = IntArray(4)
        private val allLens = IntArray(2)
        private var predelayFrames = 0
        private var damping = DAMPING

        init {
            setParams(1f, DAMPING, 0f)
        }

        /** roomScale ∈ 0.25..1.5、阻尼系数 0..1（实际夹到 0.05..0.95）、预延迟毫秒。 */
        fun setParams(roomScale: Float, damp: Float, predelayMs: Float) {
            val scale = roomScale.coerceIn(0.25f, 1.5f)
            for (i in 0 until 4) {
                combLens[i] = (combBase[i] * scale).toInt().coerceIn(2, combL[i].size)
            }
            for (k in 0 until 2) {
                allLens[k] = (allpassBase[k] * scale).toInt().coerceIn(2, allL[k].size)
            }
            damping = damp.coerceIn(0.05f, 0.95f)
            predelayFrames = (predelayMs * sampleRateHz / 1000f).toInt().coerceIn(0, predelaySize - 1)
        }

        fun reset() {
            combL.forEach { it.fill(0f) }
            combR.forEach { it.fill(0f) }
            allL.forEach { it.fill(0f) }
            allR.forEach { it.fill(0f) }
            predelayL.fill(0f)
            predelayR.fill(0f)
            java.util.Arrays.fill(combIdxL, 0)
            java.util.Arrays.fill(combIdxR, 0)
            java.util.Arrays.fill(combFilterL, 0f)
            java.util.Arrays.fill(combFilterR, 0f)
            java.util.Arrays.fill(allIdxL, 0)
            java.util.Arrays.fill(allIdxR, 0)
            predelayWriteL = 0
            predelayWriteR = 0
        }

        fun processL(x: Float): Float {
            var input = x
            if (predelayFrames > 0) {
                predelayL[predelayWriteL] = x
                input = predelayL[(predelayWriteL - predelayFrames + predelaySize) % predelaySize]
                predelayWriteL = (predelayWriteL + 1) % predelaySize
            }
            var sum = 0f
            for (i in 0 until 4) {
                val buf = combL[i]
                val idx = combIdxL[i]
                val delayed = buf[idx]
                val filtered = delayed * damping + combFilterL[i] * (1f - damping)
                combFilterL[i] = filtered
                buf[idx] = input + filtered * COMB_FEEDBACK
                combIdxL[i] = (idx + 1) % combLens[i]
                sum += delayed
            }
            return allpass(allL, allIdxL, sum * 0.25f)
        }

        fun processR(x: Float): Float {
            var input = x
            if (predelayFrames > 0) {
                predelayR[predelayWriteR] = x
                input = predelayR[(predelayWriteR - predelayFrames + predelaySize) % predelaySize]
                predelayWriteR = (predelayWriteR + 1) % predelaySize
            }
            var sum = 0f
            for (i in 0 until 4) {
                val buf = combR[i]
                val idx = combIdxR[i]
                val delayed = buf[idx]
                val filtered = delayed * damping + combFilterR[i] * (1f - damping)
                combFilterR[i] = filtered
                buf[idx] = input + filtered * COMB_FEEDBACK
                combIdxR[i] = (idx + 1) % combLens[i]
                sum += delayed
            }
            return allpass(allR, allIdxR, sum * 0.25f)
        }

        private fun allpass(buffers: Array<FloatArray>, idxArray: IntArray, input: Float): Float {
            var x = input
            for (k in 0 until 2) {
                val buf = buffers[k]
                val idx = idxArray[k]
                val delayed = buf[idx]
                val y = -ALLPASS_GAIN * x + delayed
                buf[idx] = x + ALLPASS_GAIN * y
                idxArray[k] = (idx + 1) % allLens[k]
                x = y
            }
            return x
        }
    }

    private companion object {
        const val EPSILON = 0.005f
        const val LIMITER_ATTACK = 0.5f
        const val LIMITER_RELEASE = 0.002f
        const val DITHER_LSB = 1f / 32_768f
        const val LN10 = 2.3025851f
        const val PUNCH_MAKEUP_DB = 3f
        const val COMB_FEEDBACK = 0.78f
        const val DAMPING = 0.5f
        const val ALLPASS_GAIN = 0.7f

        const val SMOOTH_TAU_MS = 15f
        const val SUB_BLOCK_FRAMES = 64

        const val GAIN_UNITY = 10_000
        const val DECLICK_MS = 5L
        const val MAX_RAMP_MS = 10_000L
        const val GAIN_SNAP = 0.0001f

        const val TAP_RING_SIZE = 16_384
        const val TAP_MASK = TAP_RING_SIZE - 1

        const val IDX_PREAMP = 0
        const val IDX_HP_HZ = 1
        const val IDX_LP_HZ = 2
        const val IDX_DRIVE = 3
        const val IDX_CRUSH = 4
        const val IDX_WOW = 5
        const val IDX_WIDTH = 6
        const val IDX_PUNCH = 7
        const val IDX_SPACE = 8
        const val IDX_NOISE = 9
        const val IDX_CLARITY_DB = 10
        const val IDX_LOUD_LOW_DB = 11
        const val IDX_LOUD_HIGH_DB = 12
        const val IDX_CROSSFEED = 13
        const val IDX_BALANCE = 14
        const val IDX_LIM_THRESHOLD = 15
        const val IDX_CEILING = 16
        const val IDX_DITHER = 17
        const val IDX_WET = 18
        const val IDX_EQ_GAIN = 19
        const val SMOOTH_COUNT_EQ = ToneLimits.EQ_BANDS

        // 混响细化与压缩细化（压缩细化 0 = 自动，跟随强度滑杆推导）
        const val IDX_REV_ROOM = IDX_EQ_GAIN + SMOOTH_COUNT_EQ
        const val IDX_REV_DAMP = IDX_REV_ROOM + 1
        const val IDX_REV_PREDELAY = IDX_REV_ROOM + 2
        const val IDX_COMP_TH = IDX_REV_ROOM + 3
        const val IDX_COMP_RATIO = IDX_REV_ROOM + 4
        const val IDX_COMP_ATK = IDX_REV_ROOM + 5
        const val IDX_COMP_REL = IDX_REV_ROOM + 6
        const val SMOOTH_COUNT = IDX_COMP_REL + 1

        fun dbToLinear(db: Float): Float = Math.pow(10.0, db / 20.0).toFloat()

        fun nextPowerOfTwo(v: Int): Int {
            var n = 1
            while (n < v) n = n shl 1
            return n
        }
    }
}
