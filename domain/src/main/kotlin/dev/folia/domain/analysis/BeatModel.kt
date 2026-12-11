package dev.folia.domain.analysis

/**
 * 节拍网格的纯数据契约（P1 模型节拍的产物）。
 *
 * 与 [DspFeatures] 的关系：[DspFeatures.beatGridMs] / [DspFeatures.downbeatsMs] 是最终的
 * 「时间轴事实」，所有消费端（过渡、律动条）都读它们。这里多一层 [BeatGrid] 是为了
 * 让「模型节拍」这条新链路在**落库之前**能带着来源与置信度流转，并在落库时由
 * [BeatPeakPicker] 决定要不要覆盖轻量层的兜底网格。
 *
 * 为什么单独建模而不是直接塞进 DspFeatures：
 *  - 模型节拍是「一次性算完的整段结果」，不是逐帧流；它有自己的失败/回退状态；
 *  - 置信度是消费端决定「信模型还是信 BeatTracker」的依据，必须有地方承载；
 *  - 保持 DspFeatures 的字段不变（零侵入兼容），模型结果只是把三个既有字段写得更准。
 */
data class BeatGrid(
    /** 逐拍起点（毫秒，距音频起点），严格升序。得到的是真实拍点，不是等间隔铺格。 */
    val beatsMs: List<Long>,
    /** 小节第一拍，是 [beatsMs] 的子集。 */
    val downbeatsMs: List<Long>,
    /** 拍号：0=未知，3/4/5 等。由重拍间隔 / 拍间隔推断。 */
    val meter: Int,
    /** 0..1；越低越该退回 [BeatSource.TRACKER_FALLBACK]。 */
    val confidence: Float,
    /** 这份网格的来源，决定消费端如何信任它。 */
    val source: BeatSource,
) {
    val isEmpty: Boolean get() = beatsMs.isEmpty()

    companion object {
        val EMPTY = BeatGrid(emptyList(), emptyList(), 0, 0f, BeatSource.NONE)
    }
}

/** 节拍网格来源。顺序即可信度从高到低（NONE 除外）。 */
enum class BeatSource {
    /** Beat This! 模型，逐拍真实检测，支持变速。 */
    MODEL,
    /** 轻量能量法 + 自相关的兜底（[BeatTracker]）。 */
    TRACKER_FALLBACK,
    /** 实时 FFT 启发式（空窗期，分析还没落库时）。 */
    FFT_FALLBACK,
    /** 没有任何网格。 */
    NONE,
}
