package dev.folia.domain.tone

/**
 * 调音参数边界：单一真源，UI 滑杆、[ToneReducer] 净化、[dev.folia.domain.tone.ToneLibraryCodec]
 * 与 DSP 引擎都从这里取值。
 *
 * 效果链与 10 段均衡器对齐 Folium major：
 *  - 10 段固定频率（31~16k Hz），每段 ±12 dB，首尾低/高搁架、其余峰值，Q=1.4；
 *  - 高通 20~2000 Hz、低通 500~20000 Hz，端点即中性直通；
 *  - 饱和/位深压缩/抖晃/底噪/空间/动态 0..100%，宽度 0..200%（100% 为中性）。
 */
object ToneLimits {
    const val EQ_BANDS = 10
    val BAND_GAIN_DB = -12f..12f
    const val EQ_Q = 1.4f

    val HIGHPASS_HZ = 20f..2000f
    const val HIGHPASS_NEUTRAL_HZ = 20f
    val LOWPASS_HZ = 500f..20000f
    const val LOWPASS_NEUTRAL_HZ = 20000f

    val AMOUNT = 0f..1f
    val WIDTH = 0f..2f
    const val WIDTH_NEUTRAL = 1f

    /** 混响细化：房间大小是梳状延迟的缩放（100% 即出厂房间），阻尼 0..1 直接是高频吸收系数。 */
    val REVERB_ROOM = 0.25f..1.5f
    const val REVERB_ROOM_DEFAULT = 1f
    val REVERB_DAMP = 0f..1f
    const val REVERB_DAMP_DEFAULT = 0.5f
    val REVERB_PREDELAY_MS = 0f..100f

    /**
     * 压缩细化：0 表示「自动」（跟随动态压缩强度滑杆推导），显式值用下表区间。
     * 阈值上限取 -1 dB，把 0 留作自动哨兵，避免与“阈值 0 dB”语义冲突。
     */
    const val COMP_AUTO = 0f
    val COMP_THRESHOLD_DB = -48f..-1f
    val COMP_RATIO = 1f..16f
    val COMP_ATTACK_MS = 1f..100f
    val COMP_RELEASE_MS = 20f..500f

    /** 母带与输出：中性值即旁路，全部是滑杆，不引入开关矩阵。 */
    val PREAMP_DB = -12f..12f
    val REPLAY_GAIN_DB = -24f..24f
    val CLARITY = 0f..1f
    val LOUDNESS = 0f..1f
    val CROSSFEED = 0f..1f
    val BALANCE = -1f..1f

    /** 0 dB 表示不限幅；其余值是把峰值压回该阈值。 */
    val LIMITER_THRESHOLD_DB = -24f..0f
    val OUTPUT_CEILING_DB = -12f..0f
    val DITHER = 0f..1f
}
