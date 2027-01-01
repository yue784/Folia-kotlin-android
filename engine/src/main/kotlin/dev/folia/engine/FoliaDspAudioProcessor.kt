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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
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

    private val prescriptionRef = AtomicReference(Prescription().sanitized())

    /**
     * 交叉淡化 / 起播淡入的增益目标，定点整数存（`Float` 非原子）。10000 = 1.0。
     *
     * 主线程只写「目标 + 斜坡时长」，**推进完全在音频线程按采样帧完成**
     * （见 [beginGainBlock] / [advanceGain]）。旧实现由主线程每 16 ms 推一次、
     * DSP 再叠一层 8 ms 指数平滑：两个时钟互相追赶，既滞后，又会在换源瞬间
     * 把一整块满音量吐出去。现在淡入耗时由音频帧数决定，主线程被 Compose
     * 重组或首页动画卡住也不会停下来等。
     */
    private val gainTargetRef = AtomicInteger(GAIN_UNITY)

    /** 主线程每调一次 [setFadeGain] 递增；音频线程据此判断「有新目标要执行」。 */
    private val gainRequestSeq = AtomicInteger(0)

    /** 最近一次请求的斜坡时长（ms），与 [gainRequestSeq] 配对写。0 = 立即对齐。 */
    private val gainRampMsRef = AtomicInteger(DECLICK_MS.toInt())

    /**
     * 「下一块的第一帧就静音」。
     *
     * 起播前必须用它把输出压住：同一主线程消息里紧接着会下发「250 ms 淡入到 1」，
     * 音频线程只看得到最后一个目标，中间那个 0 会被吞掉，结果就是第一块满音量
     * 出声——那声「炸」正是这么来的。这里用一个独立的强制标志，保证音频线程
     * 在下一块开头无条件从 0 起。
     */
    private val gainHoldSilence = AtomicBoolean(false)

    /** 音频线程的当前增益（逐帧推进）。 */
    private var gainNow = 1f

    /** 音频线程：剩余斜坡帧数；0 表示已到达目标。 */
    private var gainFramesLeft = 0

    /** 音频线程：每帧步进（线性斜坡）。 */
    private var gainStep = 0f

    /** 音频线程：已处理的请求序号。 */
    private var gainSeenSeq = 0

    /** 流边界（configure / flush / reset）后的第一块直接对齐目标，不爬坡。 */
    private var gainSnapNext = true

    /** 实际增益快照，供主线程读（换边时决定从哪补到满音量）。 */
    @Volatile
    private var gainSnapshot = 1f

    /** 与 [prescriptionRef] 相等的最近一次已生效配方；用于判断是否需要重算系数。 */
    private var applied: Prescription? = null

    private var sampleRate = 48_000
    private var channelCount = 2
    private var encoding = C.ENCODING_PCM_16BIT

    private val peqL = Array(MAX_PEQ_BANDS) { Biquad() }
    private val peqR = Array(MAX_PEQ_BANDS) { Biquad() }
    private var activePeqCount = 0

    // ---- 实时取样（律动视效）----------------------------------------------
    // 单生产者（音频线程）单消费者（特征总线协程）的无锁环。写端只推进 tapWrite，
    // 读端只推进 tapRead；读跟不上时写端直接覆盖旧数据——视效要的是「此刻」，
    // 丢掉几帧历史比阻塞音频线程正确得多。
    private val tapRing = FloatArray(TAP_RING_SIZE)
    @Volatile private var tapWrite = 0
    @Volatile private var tapEnabled = false
    private var tapRead = 0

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

    /**
     * 由播放器控制层在配方变化时调用；任意线程安全。
     *
     * 合法性夹取与列表拷贝在**调用线程**做一次，`queueInput` 里只读不可变快照。
     * 以前每个音频块都调 `sanitized()`：会在实时线程上反复分配 Prescription /
     * PeqBand / List，攒到一次 GC 就是一声「卡顿抽搐」，也违背本类
     * 「queueInput 里不分配对象」的实时安全约定。
     */
    fun setPrescription(prescription: Prescription) {
        prescriptionRef.set(prescription.sanitized())
    }

    /**
     * 设置交叉淡化增益（0..1），用默认的去咔哒斜坡。任意线程安全。
     *
     * 与调音链相互独立：淡出把增益推到 0 时，调音参数照常生效，只是整体电平归零。
     */
    fun setFadeGain(gain: Float) = setFadeGain(gain, DECLICK_MS)

    /**
     * 在 [rampMs] 内线性走到 [gain]。任意线程安全。
     *
     * 这是唯一的增益入口：起播淡入、暂停淡出、交叉淡化都走它。时长由调用方给，
     * 推进按音频帧数在音频线程完成，与主线程是否卡顿无关。
     */
    fun setFadeGain(gain: Float, rampMs: Long) {
        val clamped = gain.coerceIn(0f, 1f)
        gainRampMsRef.set(rampMs.coerceIn(0L, MAX_RAMP_MS).toInt())
        gainTargetRef.set((clamped * GAIN_UNITY).toInt())
        gainRequestSeq.incrementAndGet()
    }

    /**
     * 立刻把输出压到静音，并让音频线程在**下一块的第一帧**就生效。
     *
     * 起播必须用它，而不是「setFadeGain(0f) 后再 setFadeGain(1f, 250)」：
     * 两次调用在同一个主线程消息里，音频线程只看得到最后一个目标，中间的 0
     * 会被吞掉，第一块就是满音量——那声「炸」正是这么来的。
     */
    fun holdSilence() {
        gainTargetRef.set(0)
        gainRampMsRef.set(0)
        gainHoldSilence.set(true)
        gainRequestSeq.incrementAndGet()
    }

    /** 主线程读当前实际增益（近似，用于换边时决定补多少）。 */
    fun currentGain(): Float = gainSnapshot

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
        resetGainState()
        applied = null
        resetFilterState()
        tapRead = 0
        tapWrite = 0
        limiterGain = 1f
        return inputAudioFormat
    }

    override fun onFlush() {
        // flush 意味着波形本来就不连续（seek / 换源），此时直接对齐目标值，
        // 不要从上一段的增益再爬一遍。
        resetGainState()
        applied = null
        resetFilterState()
        tapRead = 0
        tapWrite = 0
        limiterGain = 1f
    }

    override fun onReset() {
        resetGainState()
        applied = null
        resetFilterState()
        limiterGain = 1f
    }

    // ---- 增益斜坡（音频线程推进）--------------------------------------------

    /**
     * 流边界后的增益复位：直接站在目标值上，不爬坡。
     *
     * 调用点在 configure / flush / reset —— 这些时刻波形本来就是断的，
     * 从旧增益爬过去只会把新流开头灌成满音量再衰减。
     */
    private fun resetGainState() {
        gainNow = gainTargetRef.get() / GAIN_UNITY.toFloat()
        gainFramesLeft = 0
        gainStep = 0f
        gainSeenSeq = gainRequestSeq.get()
        gainSnapNext = true
        gainSnapshot = gainNow
    }

    /**
     * 每个音频块开头执行一次：消费主线程下发的目标，算好本块的线性步进。
     *
     * 用「请求序号」而不是直接比较目标值：主线程可能连续下发同一个目标（例如
     * 交叉淡化每 16 ms 推一次相同的 0.98），序号能区分「新请求」与「已处理」，
     * 避免每一块都重算斜坡。
     */
    private fun beginGainBlock() {
        // 起播强制静音优先级最高：无论目标是什么，这一块都从 0 起。
        // 但**不 return**：紧接着按新请求算斜坡，让淡入从这一块的第一帧就开始，
        // 而不是白白多出一整个块的静音（20~80 ms 的空窗，用户会觉得「点了没反应」）。
        if (gainHoldSilence.getAndSet(false)) {
            gainNow = 0f
            gainFramesLeft = 0
            gainStep = 0f
            gainSnapshot = 0f
            // 必须清 snap 标志，否则下面会直接把增益对齐到「淡入到 1」的目标。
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
            // 没有新请求、斜坡也走完了：维持目标。
            gainNow = target
        }
    }

    /** 逐帧推进并返回当前增益。 */
    private fun advanceGain(): Float {
        if (gainFramesLeft > 0) {
            gainNow += gainStep
            gainFramesLeft--
            if (gainFramesLeft == 0) {
                // 用目标值收尾，避免浮点累加的残差。
                gainNow = gainTargetRef.get() / GAIN_UNITY.toFloat()
                gainStep = 0f
            }
        }
        return gainNow
    }

    /** 当前输出采样率；调用方据此计算实时取样的频率。 */
    val sampleRateHz: Int get() = sampleRate

    /** 开启/关闭实时取样。播放页可见时开，切走即关。 */
    fun setTapEnabled(enabled: Boolean) {
        tapEnabled = enabled
    }

    /**
     * 取走自上次调用以来写入的样本（单声道混合，按写入顺序）。
     *
     * 读端在协程里，非音频线程；返回实际条数。读落后于写时只保证「拿到的是较新的
     * 数据」，不保证连续——FFT 只关心最近 ~20 ms 的窗口，中间丢几帧没有影响。
     */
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

    // ---- 音频处理 -----------------------------------------------------------

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size <= 0) return

        val output = replaceOutputBuffer(size)
        inputBuffer.order(ByteOrder.nativeOrder())
        output.order(ByteOrder.nativeOrder())

        val p = prescriptionRef.get()
        // 消费主线程下发的目标：本块的线性步进在这里一次算好，循环里只做加法。
        beginGainBlock()
        val fadeTarget = gainTargetRef.get() / GAIN_UNITY.toFloat()
        // volatile 读提到循环外：逐样本读会带内存屏障，几十万次的开销不该付。
        val tapping = tapEnabled
        if (p.passthrough || isNeutral(p)) {
            // 直通时若没有淡出（fade≈1），原样逐字节拷贝，零染色；
            // 但过渡期间 fade<1 必须逐样本缩放，否则淡出听不出来。
            if (!tapping && gainFramesLeft == 0 && fadeTarget >= 0.999f && gainNow >= 0.999f) {
                output.put(inputBuffer)
                output.flip()
                return
            }
            val stereoFast = channelCount == 2
            val floatFast = encoding == C.ENCODING_PCM_FLOAT
            val frameCountFast = size / ((if (floatFast) 4 else 2) * channelCount)
            for (frame in 0 until frameCountFast) {
                val fadeNow = advanceGain()
                var l = readSample(inputBuffer) * fadeNow
                if (stereoFast) {
                    val r = readSample(inputBuffer) * fadeNow
                    if (tapping) tap(l, r)
                    writeSample(output, l)
                    writeSample(output, r)
                } else {
                    if (tapping) tap(l, l)
                    writeSample(output, l)
                }
            }
            gainSnapshot = gainNow
            inputBuffer.position(inputBuffer.limit())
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
            // 线性斜坡已在块开头算好步进，这里逐帧推进即可。
            val fade = advanceGain()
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

            // 11) 过渡：淡出增益。放在限幅之后，淡出期间限幅器仍按满电平工作，
            //     不会因为电平下降而放开，音色全程一致。
            if (fade < 0.999f) {
                l *= fade
                if (stereo) r *= fade
            }

            if (tapping) tap(l, if (stereo) r else l)
            writeSample(output, l)
            if (stereo) writeSample(output, r)
        }

        gainSnapshot = gainNow
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    // ---- 系数重算 -----------------------------------------------------------

    /** 音频线程：单声道混合后写入环。数组写 + 一次 volatile 写，无分配。 */
    private fun tap(l: Float, r: Float) {
        tapRing[tapWrite] = (l + r) * 0.5f
        tapWrite = (tapWrite + 1) and TAP_MASK
    }

    private fun ensureCoefficients(p: Prescription) {
        if (p == applied) return

        // 用下标遍历而不是 `take(...)`：seek / flush 会把 applied 清空，下一次
        // queueInput 仍要在实时线程上重算一次系数，不要再顺带分配一个列表。
        val bands = p.peq
        activePeqCount = 0
        val count = minOf(bands.size, MAX_PEQ_BANDS)
        for (i in 0 until count) {
            val band = bands[i]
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

    /**
     * 配方是否全中性（快速路径判据）。
     *
     * 用下标循环而不是 `peq.none {}`：后者每次调用都会创建一个迭代器对象，
     * 而本函数在音频线程里每块都要跑一次。
     */
    private fun isNeutral(p: Prescription): Boolean {
        if (abs(p.replayGainDb) > EPSILON) return false
        if (abs(p.preampDb) > EPSILON) return false
        val bands = p.peq
        for (i in bands.indices) if (bands[i].enabled) return false
        if (p.crossfeed > EPSILON) return false
        if (abs(p.width - 1f) > EPSILON) return false
        if (abs(p.bassDb) > EPSILON) return false
        if (abs(p.trebleDb) > EPSILON) return false
        if (p.loudnessAmount > EPSILON) return false
        if (p.monoMode != MonoMode.STEREO) return false
        if (abs(p.balance) > EPSILON) return false
        if (p.limiterEnabled) return false
        if (p.ditherEnabled) return false
        return true
    }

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

        /** 定点增益刻度：10000 = 1.0，留给淡化的分辨率约 0.0001。 */
        const val GAIN_UNITY = 10_000

        /**
         * 默认去咔哒斜坡长度（毫秒）。
         *
         * 旧实现用 8 ms 指数逼近：每次目标更新只走 63%，在 16 ms 一次的交叉淡化里
         * 会稳定滞后约半拍，听感就是新曲「迟迟出不来」。改成 5 ms **线性**斜坡后，
         * 每个目标在三个音频块内精确到达，曲线形状与算法一致；同时仍能把 1→0 的
         * 阶跃摊成 240 个采样点（48 kHz），不会产生咔哒。
         */
        const val DECLICK_MS = 5L

        /** 单次斜坡上限：再长就不是「去咔哒」而是淡入了。 */
        const val MAX_RAMP_MS = 10_000L

        /** 与目标差小于万分之一时直接对齐。 */
        const val GAIN_SNAP = 0.0001f

        /** 取样环长度（2 的幂）：48 kHz 下约 340 ms，远超一次 FFT 窗口。 */
        const val TAP_RING_SIZE = 16_384
        const val TAP_MASK = TAP_RING_SIZE - 1

        fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()
    }
}
