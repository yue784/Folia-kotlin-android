package dev.folia.domain.model

/**
 * 播放中的实时频谱快照（智能动感的输入）。
 *
 * 与 `TrackFeatureProfile` 的区别：那一份是**离线分析**的结果（播完一次才有、写库、
 * 描述整首歌的宏观结构）；这一份是**当下这一刻**的声音在三个频段上的能量，
 * 只活在内存里，不落盘。
 *
 * 数值范围统一为 0..1：
 *  - 0 表示该频段此刻基本没有能量（或还没开始采）；
 *  - 1 表示达到「参考满刻度」，不是绝对声压。消费端只该用它做相对强弱，
 *    不要拿去做 dB 换算或音量显示。
 */
data class RealtimeFrame(
    /** 全带 RMS，用于整体亮度/呼吸。 */
    val rms: Float = 0f,
    /** 低频（约 20–250 Hz）：底鼓、贝斯，驱动「跳」。 */
    val bass: Float = 0f,
    /** 中频（约 250–2000 Hz）：人声与主奏，驱动「呼吸」。 */
    val mid: Float = 0f,
    /** 高频（约 2–16 kHz）：镲片、齿音，驱动「闪烁」。 */
    val treble: Float = 0f,
    /**
     * 这一帧是否是一次「重击」（低频能量相对近期均值明显跳起）。
     *
     * 只在该帧为 true，下一帧自动回落——消费端据此做一次性的脉冲动画，
     * 而不是持续状态。
     */
    val beat: Boolean = false,
    /** 对齐到落库网格的逐拍脉冲（P4）；无网格时与 [beat] 等价（FFT 兜底）。 */
    val onBeat: Boolean = false,
    /** 对齐到落库网格的重拍脉冲；无网格时常驻 false。 */
    val onDownbeat: Boolean = false,
    /** 拍内相位 0..1（0=刚过拍点，1=下一拍前）；无网格时为 0。 */
    val beatPhase: Float = 0f,
    /** 当前 BPM；无网格时为 0。 */
    val bpm: Float = 0f,
    /** 拍点来源：MODEL / TRACKER_FALLBACK / FFT_FALLBACK / NONE。 */
    val beatSource: String = "NONE",

    /**
     * 对数间隔的细分频段能量（默认 12 段，40 Hz – 16 kHz，0..1）。
     *
     * 三个频段够表达「低音在跳」，但表达不出「军鼓和镲片是两件事」。
     * 数组形式的契约留在这里，消费端为空时自己退回 [bass]/[mid]/[treble] 插值——
     * 这样旧实现（预览替身、测试）不改也能跑。
     */
    val bands: List<Float> = emptyList(),

    /**
     * 拍包络 0..1：这一拍已经过去多久的形状（刚过拍 = 1，接近下一拍 = 0）。
     *
     * 与 [onBeat] 的区别：那个是「这一帧刚好命中」的布尔值，40 ms 一帧只能闪一下；
     * 这个是从网格相位（或 FFT 兜底的衰减）推出来的连续值，直接当亮度用就有了
     * 「随拍呼吸」而不是「被拍闪一下」。
     */
    val beatEnvelope: Float = 0f,

    /**
     * 段落亮度 0..1（来自 [dev.folia.domain.analysis.TrackSection.level]），
     * 已经过慢速平滑；没有段落数据时为 -1（消费端按「不调制」处理）。
     */
    val sectionLevel: Float = -1f,
) {
    /** 低频主导的整体强度，视效最常用的那个数。 */
    val energy: Float get() = maxOf(bass, mid * 0.7f, treble * 0.5f)

    companion object {
        val SILENT = RealtimeFrame()
    }
}

/**
 * 实时特征的来源契约。
 *
 * 引擎实现它（从 DSP 输出旁路取样 + FFT），UI 只读 [frames]。做成接口是为了
 * 让播放页能在没有引擎的预览环境里拿到一个恒为静音的替身。
 */
interface RealtimeFeatureSource {
    val frames: kotlinx.coroutines.flow.StateFlow<RealtimeFrame>

    /**
     * 是否开启取样。播放页可见时开、退到后台或切页时关——
     * 音频线程的取样与后台 FFT 都不该在没人看的时候继续跑。
     */
    fun setSamplingEnabled(enabled: Boolean)

    /**
     * 外部（Folia Lite 的联动频谱）请求取样。
     *
     * 与 [setSamplingEnabled] 分开记，是因为两者**互不覆盖**：Lite 在后台读频谱时，
     * 播放页可能并没有打开；而播放页关掉时也不能把 Lite 正在用的取样一起关掉。
     * 实现方应把两个开关做「或」再决定是否真的跑 FFT。
     *
     * 默认空实现：没有实时链路的替身不用关心。
     */
    fun setExternalSampling(enabled: Boolean) {}
}
