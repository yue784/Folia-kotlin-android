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
}
