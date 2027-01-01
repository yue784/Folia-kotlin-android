package dev.folia.domain.model

/**
 * 调音编辑意图：UI 只表达"想改哪一个滑杆、改成多少"，不直接构造或修改 [Prescription]。
 *
 * 夹取、自动开启总开关、重置规则全部由 [dev.folia.domain.tone.ToneReducer] 一处裁决；
 * 界面各区块发的是同一种语言，天然共享同一份状态。
 */
sealed interface ToneEdit {

    /** 原声直通总开关；这是唯一不会自动解除直通的编辑。 */
    data class SetEnabled(val enabled: Boolean) : ToneEdit

    /** 固定十段图形均衡器的第 [index] 段增益。 */
    data class SetBandGain(val index: Int, val db: Float) : ToneEdit

    /** 效果链九项滑杆。 */
    data class SetEffect(val param: EffectParam, val value: Float) : ToneEdit

    /** 前级与母线滑杆。 */
    data class SetMaster(val param: MasterParam, val value: Float) : ToneEdit

    /** ReplayGain 由分析器写入，保留独立入口。 */
    data class SetReplayGainDb(val db: Float) : ToneEdit

    /** 套用一份出厂预设；预设也是配方，复用同一条下发/落盘路径。 */
    data class ApplyPreset(val preset: TonePreset) : ToneEdit

    /** 恢复出厂：直通开、全部滑杆回到中性默认值。 */
    data object Reset : ToneEdit
}

enum class EffectParam {
    HIGHPASS_HZ,
    LOWPASS_HZ,
    DRIVE,
    CRUSH,
    WOW,
    NOISE,
    WIDTH,
    SPACE,
    PUNCH,

    /** 混响细化：房间大小（梳状延迟缩放）、阻尼、预延迟。 */
    REVERB_ROOM,
    REVERB_DAMP,
    REVERB_PREDELAY_MS,

    /** 压缩细化：0 = 自动（跟随 PUNCH 强度推导），拉离 0 显式接管。 */
    COMP_THRESHOLD_DB,
    COMP_RATIO,
    COMP_ATTACK_MS,
    COMP_RELEASE_MS,
}

enum class MasterParam {
    PREAMP_DB,
    CLARITY,
    LOUDNESS,
    CROSSFEED,
    BALANCE,
    LIMITER_THRESHOLD_DB,
    OUTPUT_CEILING_DB,
    DITHER,
}
