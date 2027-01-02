package dev.folia.domain.tone

/**
 * 频率与映射单一真源：[EqResponse] 曲线与 DSP 引擎共用这里的常量，
 * 避免"界面画的曲线"和"实际听到的频响"漂移。
 */
object ToneConstants {
    const val REFERENCE_SAMPLE_RATE_HZ = 48000.0

    /** 与 Folium major 的十段图形均衡器完全一致。 */
    val EQ_FREQUENCIES_HZ: List<Double> = listOf(
        31.0, 62.0, 125.0, 250.0, 500.0,
        1000.0, 2000.0, 4000.0, 8000.0, 16000.0,
    )
    const val EQ_Q = 1.4
    const val FILTER_Q = 0.7071

    const val CLARITY_PEAK_HZ = 3000.0
    const val CLARITY_Q = 0.9
    const val CLARITY_MAX_GAIN_DB = 6.0

    const val LOUDNESS_LOW_HZ = 120.0
    const val LOUDNESS_HIGH_HZ = 9000.0
    const val LOUDNESS_LOW_MAX_GAIN_DB = 6.0
    const val LOUDNESS_HIGH_MAX_GAIN_DB = 3.0

    /** 抖晃延迟线基础延迟（秒），与上游 wowBranch 一致。 */
    const val WOW_BASE_DELAY_SECONDS = 0.012
    const val WOW_LFO_HZ = 0.7
    const val FLUTTER_LFO_HZ = 6.8
    const val WOW_MAX_DEPTH_SECONDS = 0.0045
    const val FLUTTER_MAX_DEPTH_SECONDS = 0.0006

    /** 黑胶底噪带通中心与 Q。 */
    const val NOISE_BANDPASS_HZ = 2600.0
    const val NOISE_BANDPASS_Q = 0.5
    const val NOISE_MAX_GAIN = 0.55f

    fun clarityGainDb(amount: Float): Double = amount.coerceIn(0f, 1f) * CLARITY_MAX_GAIN_DB
    fun loudnessLowGainDb(amount: Float): Double = amount.coerceIn(0f, 1f) * LOUDNESS_LOW_MAX_GAIN_DB
    fun loudnessHighGainDb(amount: Float): Double = amount.coerceIn(0f, 1f) * LOUDNESS_HIGH_MAX_GAIN_DB
}
