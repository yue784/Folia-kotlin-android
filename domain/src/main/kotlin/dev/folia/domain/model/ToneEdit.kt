package dev.folia.domain.model

/**
 * 调音编辑意图：UI 只表达"想改什么"，不直接构造/修改 [Prescription]。
 *
 * 这样做的三个理由：
 *  1) 夹取、段数上限、直通联动这些规则只由 `ToneReducer` 一处裁决，两层视图不会各写一套；
 *  2) 简单层与高级层发的是同一种"语言"，因此天然共享同一份状态，不存在第二份模型；
 *  3) 新增一个参数 = 加一个分支 + reducer 一个 case + 一个控件，改动面是线性的。
 */
sealed interface ToneEdit {

    /** 原声直通总开关；这是唯一不会自动解除直通的编辑。 */
    data class SetPassthrough(val enabled: Boolean) : ToneEdit

    /** 简单层用它，高级层也用它：改的是同一个 width，不存在两套值。 */
    data class SetWidthPercent(val percent: Int) : ToneEdit

    data class SetPreampDb(val db: Float) : ToneEdit

    data class SetReplayGainDb(val db: Float) : ToneEdit

    /** 音调：低频 shelf 增益（dB）。 */
    data class SetBassDb(val db: Float) : ToneEdit

    /** 音调：高频 shelf 增益（dB）。 */
    data class SetTrebleDb(val db: Float) : ToneEdit

    /** 交叉馈送强度 0..1。 */
    data class SetCrossfeed(val amount: Float) : ToneEdit

    /** 真峰限幅开关。 */
    data class SetLimiterEnabled(val enabled: Boolean) : ToneEdit

    /** 限幅阈值 dBFS。 */
    data class SetLimiterThresholdDb(val db: Float) : ToneEdit

    /** 响度补偿强度 0..1。 */
    data class SetLoudnessAmount(val amount: Float) : ToneEdit

    /** 声道矩阵模式。 */
    data class SetMonoMode(val mode: MonoMode) : ToneEdit

    /** 左右平衡 -1..1。 */
    data class SetBalance(val value: Float) : ToneEdit

    /** TPDF 抖动开关。 */
    data class SetDitherEnabled(val enabled: Boolean) : ToneEdit

    /**
     * 混音台里对「链上某一节」的旁路/接入。
     *
     * 它之所以是一条独立意图而不是"直接改参数"：一是语义更强的操作（旁路=归中性、
     * 接入=写保守默认值）只应在 [AudioChain] 里定义一次；二是这样混音台不需要知道
     * 每一节对应哪个字段，新增一节 DSP 不用改界面。
     */
    data class SetStageEnabled(val stage: ChainStage, val enabled: Boolean) : ToneEdit

    /** 套用一份出厂预设；预设也是配方，复用同一条下发/落盘路径。 */
    data class ApplyPreset(val preset: TonePreset) : ToneEdit

    data class SetBandEnabled(val index: Int, val enabled: Boolean) : ToneEdit

    data class SetBandType(val index: Int, val type: FilterType) : ToneEdit

    data class SetBandFrequency(val index: Int, val hz: Float) : ToneEdit

    data class SetBandGain(val index: Int, val db: Float) : ToneEdit

    data class SetBandQ(val index: Int, val q: Float) : ToneEdit

    /**
     * 「修复」页的一只截止滤波器（低频截止 / 高频截止）。
     *
     * 它最终写进的仍是 `peq` 列表里一只 `HIGH_PASS / LOW_PASS` 段——没有第二份状态，
     * 均衡器「高级」里能立刻看到同一段。用独立意图而不是让 UI 自己算下标，
     * 是因为「段不存在就追加、满了不追加」的规则只该由 domain 裁决一次。
     */
    data class ConfigureCut(
        val cut: CutFilter,
        val enabled: Boolean,
        val hz: Float,
        val q: Float = 0.707f,
    ) : ToneEdit

    /**
     * 图形 EQ 拖拽节点：一次手势同时改频率与增益。
     * 必须是原子意图——拆成两次 dispatch 会让曲线抖两下、并触发两次落盘。
     */
    data class MoveBand(val index: Int, val hz: Float, val db: Float) : ToneEdit

    /**
     * 十段推子：把第 [index] 个固定频点推到 [db]。
     *
     * 传下标而不是频率：界面上的十根推子就是 [GraphicEq.BANDS_HZ] 那十个点，
     * 让 UI 每次自己去算「这个频点是第几段」只会多一处可能对不上的映射。
     */
    data class SetGraphicGain(val index: Int, val db: Float) : ToneEdit

    /** 十段全部归 0（只删这十个固定频点上的段，修复截止段与自建段原样保留）。 */
    data object FlattenGraphicEq : ToneEdit

    /** 追加一段新 EQ；超过上限时 reducer 原样返回，不抛异常。 */
    data class AddBand(val type: FilterType = FilterType.PEAK) : ToneEdit
    data class RemoveBand(val index: Int) : ToneEdit

    /** 恢复出厂：直通开、无 EQ、宽度 1.0。 */
    data object Reset : ToneEdit
}
