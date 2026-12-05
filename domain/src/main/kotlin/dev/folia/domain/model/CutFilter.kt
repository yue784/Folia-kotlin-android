package dev.folia.domain.model

/**
 * 调音台「修复」页的两只截止滤波器（sonnet `AUDIO_CONSOLE_EFFECT_IDS = ['highpass','lowpass']`）。
 *
 * 引擎没有独立的 highpass/lowpass 模块，但 PEQ 的每段本来就支持
 * `LOW_PASS / HIGH_PASS` 两种类型（`engine/src/main/cpp/dsp/modules/peq.cc` 里
 * 分别走 `low_pass_coeffs / high_pass_coeffs`）。因此这两颗滤波器**不是 UI 假控件**：
 * 它们就是 EQ 链首的两个专用段，写进同一份 `Prescription.peq`，引擎逐样本执行。
 *
 * 范围照 sonnet `audioEffects.ts:33-34`：
 *  - highpass 20–2000 Hz，中性 20 Hz（等于不切）；
 *  - lowpass 500–20000 Hz，中性 20000 Hz（等于不切）。
 *
 * 命名用 sonnet 的中文文案：`highpass` = 低频截止（切掉低频），
 * `lowpass` = 高频截止（切掉高频）——两者说的是“被截止的那一头”。
 */
enum class CutFilter(
    val type: FilterType,
    val label: String,
    val supporting: String,
    val hz: ClosedFloatingPointRange<Float>,
    val neutralHz: Float,
    val defaultHz: Float,
) {
    HIGH_PASS(
        type = FilterType.HIGH_PASS,
        label = "低频截止",
        supporting = "切掉 20–2000 Hz 以下的隆隆、直流与喷麦气流；20 Hz 等于不切。",
        hz = 20f..2000f,
        neutralHz = 20f,
        defaultHz = 80f,
    ),
    LOW_PASS(
        type = FilterType.LOW_PASS,
        label = "高频截止",
        supporting = "切掉 500–20000 Hz 以上的嘶声与齿音毛刺；20 kHz 等于不切。",
        hz = 500f..20000f,
        neutralHz = 20000f,
        defaultHz = 12000f,
    ),
    ;

    /** 截止频率落在中性点：即使段是启用状态，也几乎不改变频响。 */
    fun isNeutralHz(hz: Float): Boolean = kotlin.math.abs(hz - neutralHz) < 0.5f
}
