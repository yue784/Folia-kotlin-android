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

    /**
     * 主线程下发的滤波目标。`NONE` 表示「要求关掉」，但**不是立刻旁路**——
     * 见 [advanceTransitionFilter]：截止频率要在一百多毫秒内扫回全开，否则
     * 过渡收尾那一下高频会瞬间回来，听感就是「音量突然暴涨」。
     */
    @Volatile
    private var transKindWanted = FilterKind.NONE

    /** 与 [transKindWanted] 配对；先写它再写 kind，保证音频线程看到新 kind 时频率已就位。 */
    @Volatile
    private var transHzWanted = 0f

    /** 音频线程自己的当前滤波状态（逐块向目标逼近）。 */
    private var filterKind = FilterKind.NONE
    private var filterHz = 0f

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
        transL.reset()
        transR.reset()
        transActive = false
        // 波形已断开：丢掉音频线程的滤波状态，下次启用时直接落到目标频率，
        // 不要从旧频率扫过来（那会把新曲开头无谓地染一遍）。
        filterKind = FilterKind.NONE
        filterHz = 0f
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
        resetGainState()
        applied = null
        resetFilterState()
        transL.reset()
        transR.reset()
        transActive = false
        // 波形已断开：丢掉音频线程的滤波状态，下次启用时直接落到目标频率，
        // 不要从旧频率扫过来（那会把新曲开头无谓地染一遍）。
        filterKind = FilterKind.NONE
        filterHz = 0f
        echoWet = 0f
        echoWrite = 0
        tapRead = 0
        tapWrite = 0
        limiterGain = 1f
    }

    override fun onReset() {
        resetGainState()
        applied = null
        resetFilterState()
        transL.reset()
        transR.reset()
        transActive = false
        // 波形已断开：丢掉音频线程的滤波状态，下次启用时直接落到目标频率，
        // 不要从旧频率扫过来（那会把新曲开头无谓地染一遍）。
        filterKind = FilterKind.NONE
        filterHz = 0f
        echoWet = 0f
        echoWrite = 0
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

    /**
     * 设置过渡滤波器。[kind] 为 [FilterKind.NONE] 时旁路并复位状态。
     *
     * 由引擎在主线程每 16 ms 调一次（滤波扫频时要连续改截止频率）。系数在这里
     * 算好、整份换引用；音频线程只做 biquad 的乘加，不碰三角函数。
     */
    fun setTransitionFilter(kind: FilterKind, cutoffHz: Float) {
        // 只下发目标，真正的系数推进在音频线程逐块完成（见 [advanceTransitionFilter]）。
        // `NONE` 也是一条目标：它表示「扫回全开后再旁路」，而不是硬切。
        transHzWanted = cutoffHz
        transKindWanted = kind
    }

    /**
     * 立刻旁路过渡滤波（不扫回）。
     *
     * 只给「波形本来就被切断」的路径用：换源、换队列、中止过渡。那里前后两段音频
     * 没有连续性，再扫一遍只会让新曲开头无谓地闷一百毫秒。
     */
    fun clearTransitionFilter() {
        transKindWanted = FilterKind.NONE
        transHzWanted = 0f
        transActive = false
        filterKind = FilterKind.NONE
        filterHz = 0f
        transL.reset()
        transR.reset()
    }

    /**
     * 音频线程：每个缓冲区开始时把滤波截止频率向目标推进一步。
     *
     * 为什么不在主线程直接把系数换掉：16 ms 一次的控制率对上逐块（约 21 ms）的音频，
     * 截止频率会一跳一跳地走；扫频结束时更是从「只剩低中频」直接跳到「全开」，
     * 高频一整块冲回来，听起来就是音量暴涨。这里改成**对数域逐块插值**，
     * 频率按倍频程均匀变化，人耳听到的是连续的「打开」而不是一次台阶。
     */
    private fun advanceTransitionFilter() {
        val fs = sampleRate
        if (fs <= 0) return
        val wanted = transKindWanted
        if (wanted != FilterKind.NONE) {
            val hz = transHzWanted.coerceIn(20f, fs * 0.45f)
            if (!transActive || filterKind != wanted) {
                // 首次启用或换滤波类型：直接落到目标。
                // 换类型时从上一轮的频率扫过去没有意义（低通 800 Hz ≠ 高通 800 Hz），
                // 而首次启用本来就该从目标开始，不然会先听到一段莫名的扫频。
                filterKind = wanted
                filterHz = hz
            } else {
                filterHz = logStep(filterHz, hz, FILTER_STEP)
            }
            transL.configure(fs, filterKind, filterHz)
            transR.configure(fs, filterKind, filterHz)
            transActive = true
            return
        }
        if (!transActive) return
        // 关闭：扫回「全开」。足够接近才真正旁路并复位状态。
        val open = if (filterKind == FilterKind.LOW_PASS) 20_000f else 20f
        filterHz = logStep(filterHz, open, FILTER_STEP)
        val settled = if (filterKind == FilterKind.LOW_PASS) filterHz >= 18_000f else filterHz <= 24f
        if (settled) {
            transActive = false
            filterKind = FilterKind.NONE
            filterHz = 0f
            transL.reset()
            transR.reset()
        } else {
            transL.configure(fs, filterKind, filterHz)
            transR.configure(fs, filterKind, filterHz)
        }
    }

    /** 在对数频率轴上按 [step]（0..1）向 [to] 靠近：倍频程等距，听感才是均匀的扫频。 */
    private fun logStep(from: Float, to: Float, step: Float): Float {
        val a = ln(from.coerceAtLeast(1f))
        val b = ln(to.coerceAtLeast(1f))
        return exp(a + (b - a) * step)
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

        val p = prescriptionRef.get()
        // 消费主线程下发的目标：本块的线性步进在这里一次算好，循环里只做加法。
        beginGainBlock()
        // 滤波截止频率也按块推进：扫频与收尾「扫回全开」都在这里完成，
        // 所以下面读到的 transActive 是本块真正生效的状态。
        advanceTransitionFilter()
        val fadeTarget = gainTargetRef.get() / GAIN_UNITY.toFloat()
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
            // 线性斜坡已在块开头算好步进，这里逐帧推进即可。
            val fade = advanceGain()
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

        /** Butterworth Q：二阶节在 -3 dB 处无峰值，扫频时不会有共振尖。 */
        const val BUTTERWORTH_Q = 0.70710678f

        /**
         * 滤波截止频率每块向目标推进的比例（对数域）。
         *
         * 一块约 21 ms（48 kHz / 1024 帧）。0.22 意味着每块走剩余距离的 22%，
         * 从 800 Hz 扫回 20 kHz 约需 5~6 块、合 120 ms：足够让「高频回来」听起来
         * 是一段打开而不是一个台阶，又不会让新曲开头一直闷着。
         */
        const val FILTER_STEP = 0.22f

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
