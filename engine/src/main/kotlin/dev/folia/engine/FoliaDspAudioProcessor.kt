package dev.folia.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import dev.folia.domain.model.FilterKind
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.folia.domain.model.FilterType
import dev.folia.domain.model.MonoMode
import dev.folia.domain.model.PeqBand
import dev.folia.domain.model.Prescription
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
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

    /**
     * 交叉淡化增益，定点整数存（`Float` 非原子）。10000 = 1.0。
     *
     * 独立于 [Prescription]：它是过渡期间的临时系数，由双实例引擎在音频线程之外
     * 以 ramp 方式推进；直通时也要生效（淡出就是把它推到 0），所以不能混进配方。
     */
    private val fadeGainRef = AtomicInteger(GAIN_UNITY)

    /**
     * 增益的**当前实际值**（仅音频线程读写）。
     *
     * [fadeGainRef] 是目标值，可能在一瞬间从 1 跳到 0（换曲、中止过渡、暂停）。
     * 如果直接把目标值乘上去，波形在跳变点被硬切一刀，听感就是「啪」的一声爆音
     * ——在双实例切换、切歌时尤其明显。这里让实际增益按约 8 ms 的时间常数逐样本
     * 逼近目标：阶跃被抹成一小段斜坡，低于人耳对瞬态的敏感度，也不会影响
     * 秒级的交叉淡化曲线（那条曲线每 20 ms 才动一点点）。
     */
    private var fadeCurrent = 1f

    /** 逐样本逼近系数，按采样率算好（8 ms 时间常数）。 */
    private var fadeCoef = 0.003f

    /**
     * 下一块音频是否需要把增益**直接对齐**目标，而不是从当前值爬过去。
     *
     * 斜坡只在「连续流内部」有意义：同一段波形里增益跳变会把波形切一刀（爆音），
     * 所以要摊成 8 ms。但 configure / flush / reset 之后波形本来就断了，此时若还从
     * 上一段的旧增益往新目标爬，反而会把新曲开头的音量灌成全量再衰减——既不是用户
     * 想要的淡入，也正是换源爆音的来源之一。所以换流后的第一块直接对齐。
     */
    private var gainNeedsSnap = true

    /** 与 [prescriptionRef] 相等的最近一次已生效配方；用于判断是否需要重算系数。 */
    private var applied: Prescription? = null

    private var sampleRate = 48_000
    private var channelCount = 2
    private var encoding = C.ENCODING_PCM_16BIT

    private val peqL = Array(MAX_PEQ_BANDS) { Biquad() }
    private val peqR = Array(MAX_PEQ_BANDS) { Biquad() }
    private var activePeqCount = 0

    /**
     * 过渡滤波器：低通/高通各用一路，但同一时刻只启用一种。
     *
     * 与 PEQ 的 [Biquad] 分开是因为线程模型不同：PEQ 系数只在音频线程的
     * `ensureCoefficients` 里改；过渡滤波器的截止频率由引擎每 16 ms 从主线程推一次。
     * 所以这里用「不可变系数 + volatile 引用」做原子换血，绝不在音频线程算三角函数。
     */
    private val transL = TransitionFilter()
    private val transR = TransitionFilter()

    /** 过渡滤波器是否启用。音频线程每个缓冲区读一次，避免逐样本判空。 */
    @Volatile
    private var transActive = false

    // ---- 过渡回声（延迟反馈）----------------------------------------------
    // 「回声推远」需要让旧曲在淡出的同时留一串衰减重复。缓冲按帧懒分配：
    // 只用这一种模式时才占内存，且只在主线程（setEcho）里建，音频线程只看引用。
    /** 立体声延迟线：`[0]` 左、`[1]` 右，长度 [ECHO_FRAMES]（约 1.36 s @48 kHz）。 */
    @Volatile
    private var echoBuffers: Array<FloatArray>? = null

    /** 写指针，只有音频线程推进。 */
    @Volatile
    private var echoWrite = 0

    /** 延迟帧数；0 = 未配置，音频线程据此旁路（防「读到刚写的样本」自激）。 */
    @Volatile
    private var echoDelayFrames = 0

    /** 反馈系数，< 0.6 才稳定。 */
    @Volatile
    private var echoFeedback = 0f

    /**
     * 湿声比例 0..1。它是**唯一**让回声生效的开关：引擎在过渡开始时配好延迟，
     * 再用这个值做「渐入 → 保持 → 收尾归零」，保证旧实例 stop 时不会截断尾巴。
     */
    @Volatile
    private var echoWet = 0f

    // ---- 实时取样（智能动感）----------------------------------------------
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

    /** 由播放器控制层在配方变化时调用；任意线程安全。 */
    fun setPrescription(prescription: Prescription) {
        prescriptionRef.set(prescription)
    }

    /**
     * 设置交叉淡化增益（0..1）。供双实例引擎在过渡中逐帧推进；任意线程安全。
     *
     * 与调音链相互独立：淡出把增益推到 0 时，调音参数照常生效，只是整体电平归零。
     */
    fun setFadeGain(gain: Float) {
        val clamped = gain.coerceIn(0f, 1f)
        fadeGainRef.set((clamped * GAIN_UNITY).toInt())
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
        fadeCoef = (1f / (DECLICK_TAU_SECONDS * sampleRate)).coerceIn(0.00005f, 0.5f)
        fadeCurrent = fadeGainRef.get() / GAIN_UNITY.toFloat()
        gainNeedsSnap = true
        applied = null
        resetFilterState()
        transL.reset()
        transR.reset()
        transActive = false
        echoWet = 0f
        echoDelayFrames = 0
        echoWrite = 0
        tapRead = 0
        tapWrite = 0
        limiterGain = 1f
        return inputAudioFormat
    }

    override fun onFlush() {
        // flush 意味着波形本来就不连续（seek / 换源），此时直接对齐目标值，
        // 不要从上一段的增益再爬一遍。
        fadeCurrent = fadeGainRef.get() / GAIN_UNITY.toFloat()
        gainNeedsSnap = true
        applied = null
        resetFilterState()
        transL.reset()
        transR.reset()
        transActive = false
        echoWet = 0f
        echoWrite = 0
        tapRead = 0
        tapWrite = 0
        limiterGain = 1f
    }

    override fun onReset() {
        fadeCurrent = fadeGainRef.get() / GAIN_UNITY.toFloat()
        gainNeedsSnap = true
        applied = null
        resetFilterState()
        transL.reset()
        transR.reset()
        transActive = false
        echoWet = 0f
        echoWrite = 0
        limiterGain = 1f
    }

    /**
     * 设置过渡滤波器。[kind] 为 [FilterKind.NONE] 时旁路并复位状态。
     *
     * 由引擎在主线程每 16 ms 调一次（滤波扫频时要连续改截止频率）。系数在这里
     * 算好、整份换引用；音频线程只做 biquad 的乘加，不碰三角函数。
     */
    fun setTransitionFilter(kind: FilterKind, cutoffHz: Float) {
        val fs = sampleRate
        if (fs <= 0) return
        if (kind == FilterKind.NONE) {
            transL.reset()
            transR.reset()
            transActive = false
            return
        }
        transL.configure(fs, kind, cutoffHz)
        transR.configure(fs, kind, cutoffHz)
        transActive = true
    }

    /** 当前输出采样率；`onConfigure` 之前为 0。 */
    val sampleRateHz: Int get() = sampleRate

    /**
     * 配置过渡回声：一拍长度的延迟 + 固定反馈，湿声比例由 [setEchoWet] 控制。
     *
     * 主线程调用。[enabled] = false 时只关湿声，不释放缓冲（下次过渡复用，
     * 释放/重建反而会在音频线程上制造一次不必要的 GC 压力）。
     */
    fun setEcho(enabled: Boolean, delayMs: Float, feedback: Float) {
        if (!enabled) {
            echoWet = 0f
            echoFeedback = 0f
            echoDelayFrames = 0
            return
        }
        val fs = sampleRate.coerceAtLeast(8_000)
        val frames = ((delayMs / 1000f) * fs).toInt().coerceIn(64, ECHO_FRAMES - 1)
        // 先建缓冲、再放开延迟与反馈，最后才由引擎推湿声：顺序保证音频线程
        // 读到「湿声 > 0」时，延迟帧数一定已经写好。
        val buffers = echoBuffers ?: Array(2) { FloatArray(ECHO_FRAMES) }.also { echoBuffers = it }
        // 清掉上一轮残留：湿声此刻还是 0，音频线程不会输出这些旧样本，
        // 但如果不擦，它们会在湿声升起来的前半拍混进来。
        buffers[0].fill(0f)
        buffers[1].fill(0f)
        echoDelayFrames = frames
        echoFeedback = feedback.coerceIn(0f, 0.55f)
    }

    /** 过渡回声的湿声比例 0..1；任意线程安全。 */
    fun setEchoWet(wet: Float) {
        echoWet = wet.coerceIn(0f, 0.6f)
    }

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

        val p = prescriptionRef.get().sanitized()
        // 目标增益（可能在这一瞬间发生阶跃）；实际乘上去的是逐样本逼近它的 fadeNow。
        val fadeTarget = fadeGainRef.get() / GAIN_UNITY.toFloat()
        val fadeCoefLocal = fadeCoef
        // 流刚换过（或刚配置）：这一块不爬坡，直接站在目标值上。
        if (gainNeedsSnap) {
            fadeCurrent = fadeTarget
            gainNeedsSnap = false
        }
        var fadeNow = fadeCurrent
        val filtering = transActive
        // volatile 读提到循环外：逐样本读会带内存屏障，几十万次的开销不该付。
        val tapping = tapEnabled
        // 回声生效时必须走完整路径：延迟线要读「未淡出」的干声，直通分支没有这个位置。
        val echoBuf = echoBuffers.takeIf { echoWet > 0.0005f && echoDelayFrames > 0 }
        val echoOn = echoBuf != null
        // 过渡滤波期间即使 EQ 全中性也不能走直通：滤波扫频正是靠 biquad 起作用的，
        // 旁路掉就等于模式失效（而且只在 fade≈1 的最初一小段失效，很难查）。
        if (!filtering && !echoOn && (p.passthrough || isNeutral(p))) {
            // 直通时若没有淡出（fade≈1），原样逐字节拷贝，零染色；
            // 但过渡期间 fade<1 必须逐样本缩放，否则淡出听不出来。
            if (!tapping && fadeTarget >= 0.999f && fadeNow >= 0.999f) {
                output.put(inputBuffer)
                output.flip()
                return
            }
            val stereoFast = channelCount == 2
            val floatFast = encoding == C.ENCODING_PCM_FLOAT
            val frameCountFast = size / ((if (floatFast) 4 else 2) * channelCount)
            for (frame in 0 until frameCountFast) {
                fadeNow += (fadeTarget - fadeNow) * fadeCoefLocal
                if (abs(fadeTarget - fadeNow) < GAIN_SNAP) fadeNow = fadeTarget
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
            fadeCurrent = fadeNow
            inputBuffer.position(inputBuffer.limit())
            output.flip()
            return
        }

        ensureCoefficients(p)

        val stereo = channelCount == 2
        val frameCount = size / ((if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2) * channelCount)
        // 交叉淡化增益单独提出：回声要拿「淡出之前」的干声写进延迟线，
        // 所以 fade 不能像以前那样并进总增益里，得留到最后一步再乘。
        val gain = dbToLinear(p.replayGainDb) * dbToLinear(p.preampDb)
        val echoDelay = echoDelayFrames
        val echoFb = echoFeedback
        val echoAmount = echoWet
        var echoW = echoWrite
        val crossfeed = p.crossfeed.coerceIn(0f, 1f)
        val width = p.width.coerceIn(0f, 2f)
        val balance = p.balance.coerceIn(-1f, 1f)
        val limiterThreshold = dbToLinear(p.limiterThresholdDb)
        val dither = p.ditherEnabled && encoding == C.ENCODING_PCM_16BIT

        for (frame in 0 until frameCount) {
            // 逐样本逼近目标增益：把「1 → 0」「0.3 → 1」这类阶跃摊成 ~8 ms 的斜坡。
            fadeNow += (fadeTarget - fadeNow) * fadeCoefLocal
            if (abs(fadeTarget - fadeNow) < GAIN_SNAP) fadeNow = fadeTarget
            val fade = fadeNow
            var l = readSample(inputBuffer)
            var r = if (stereo) readSample(inputBuffer) else l

            // 1) 响度增益 + 2) 前级：合并成一次乘法
            l *= gain
            r *= gain

            // 2.5) 过渡滤波（滤波扫频 / 低频交换）：只在一路启用，另一路恒旁路。
            if (filtering) {
                l = transL.process(l)
                if (stereo) r = transR.process(r)
            }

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

            // 11) 过渡：淡出增益 + 回声。放在限幅之后，理由有两个：
            //     - 回声要拿未淡出的干声写延迟线，否则湿声会跟着干声一起归零，听不出「推远」；
            //     - 淡出期间限幅器仍按满电平工作，不会因为电平下降而放开，音色全程一致。
            if (echoBuf != null) {
                val read = (echoW - echoDelay) and ECHO_MASK
                val wetL = echoBuf[0][read]
                val wetR = echoBuf[1][read]
                // 写入「干声 + 反馈」，反馈 < 0.6 保证衰减到 0 而不是自激。
                echoBuf[0][echoW] = l + wetL * echoFb
                echoBuf[1][echoW] = r + wetR * echoFb
                echoW = (echoW + 1) and ECHO_MASK
                l = l * fade + wetL * echoAmount
                r = r * fade + wetR * echoAmount
            } else if (fade < 0.999f) {
                l *= fade
                if (stereo) r *= fade
            }

            if (tapping) tap(l, if (stereo) r else l)
            writeSample(output, l)
            if (stereo) writeSample(output, r)
        }

        if (echoOn) echoWrite = echoW
        fadeCurrent = fadeNow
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
     * 单路过渡滤波器（Direct Form I）。
     *
     * 与 [Biquad] 的区别只有一个：系数是**不可变对象 + volatile 引用**。
     * 引擎在主线程改截止频率，音频线程同时逐样本读；如果像 PEQ 那样逐个字段赋值，
     * 音频线程会读到「新 b0 + 旧 a1」的混合系数，轻则染色、重则自激。
     */
    private class TransitionFilter {
        private class Coeffs(
            val b0: Float,
            val b1: Float,
            val b2: Float,
            val a1: Float,
            val a2: Float,
        )

        @Volatile
        private var coeffs: Coeffs? = null

        private var x1 = 0f
        private var x2 = 0f
        private var y1 = 0f
        private var y2 = 0f

        fun reset() {
            x1 = 0f; x2 = 0f; y1 = 0f; y2 = 0f
        }

        /** 主线程调用：算好系数后整份替换。 */
        fun configure(fs: Int, kind: FilterKind, cutoffHz: Float) {
            // 上限压到 Nyquist 的 0.45：再高会让双线性变换后的极点跑出单位圆。
            val hz = cutoffHz.coerceIn(20f, fs * 0.45f)
            val w0 = 2.0 * PI * hz / fs
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * BUTTERWORTH_Q)
            val a0 = 1.0 + alpha
            val a1 = (-2.0 * cosW / a0).toFloat()
            val a2 = ((1.0 - alpha) / a0).toFloat()
            coeffs = if (kind == FilterKind.LOW_PASS) {
                Coeffs(
                    b0 = ((1.0 - cosW) / 2.0 / a0).toFloat(),
                    b1 = ((1.0 - cosW) / a0).toFloat(),
                    b2 = ((1.0 - cosW) / 2.0 / a0).toFloat(),
                    a1 = a1,
                    a2 = a2,
                )
            } else {
                Coeffs(
                    b0 = ((1.0 + cosW) / 2.0 / a0).toFloat(),
                    b1 = (-(1.0 + cosW) / a0).toFloat(),
                    b2 = ((1.0 + cosW) / 2.0 / a0).toFloat(),
                    a1 = a1,
                    a2 = a2,
                )
            }
        }

        fun process(x: Float): Float {
            val c = coeffs ?: return x
            val y = c.b0 * x + c.b1 * x1 + c.b2 * x2 - c.a1 * y1 - c.a2 * y2
            x2 = x1; x1 = x
            y2 = y1; y1 = y
            return y
        }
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
         * 增益去咔哒的时间常数：8 ms。
         *
         * 选这个长度是因为它同时满足两头——短到听不出「音量在滑」，长到足以把
         * 一次 1→0 的阶跃摊成几百个采样点的斜坡（48 kHz 下约 380 点），
         * 波形不再有断口。真正的交叉淡化曲线是秒级的，这个平滑完全不会改变它的形状。
         */
        const val DECLICK_TAU_SECONDS = 0.008f

        /** 与目标差小于万分之一时直接对齐，避免指数逼近永远差一点点。 */
        const val GAIN_SNAP = 0.0001f

        /** Butterworth Q：二阶节在 -3 dB 处无峰值，扫频时不会有共振尖。 */
        const val BUTTERWORTH_Q = 0.70710678f

        /** 取样环长度（2 的幂）：48 kHz 下约 340 ms，远超一次 FFT 窗口。 */
        const val TAP_RING_SIZE = 16_384
        const val TAP_MASK = TAP_RING_SIZE - 1

        /**
         * 回声延迟线长度（2 的幂）：48 kHz 下约 1.36 s。
         *
         * 一拍最长压在 900 ms（40 BPM 的慢歌），再长没有音乐意义；
         * 用 2 的幂是为了把取模换成按位与，音频线程里不做整数除法。
         */
        const val ECHO_FRAMES = 1 shl 16
        const val ECHO_MASK = ECHO_FRAMES - 1

        fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()
    }
}
