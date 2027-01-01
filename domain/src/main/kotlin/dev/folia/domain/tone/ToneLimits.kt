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
