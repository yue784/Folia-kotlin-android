package dev.folia.domain.tone

/**
 * 调音参数的合法区间，UI 滑杆与 reducer 夹取共用这一份。
 *
 * 数值必须与 C++ `model/prescription.cc::sanitized()` 完全一致：
 * 两端各写一遍是漂移的起点，这里立成单一真源，改范围只改这里（并同步 C++）。
 */
object ToneLimits {
    /** 与 C++ `model::kMaxPeqBands` 一致。 */
    const val MAX_PEQ_BANDS = 10

    /** 宽度百分比，1.0 = 100%。 */
    val WIDTH_PERCENT = 0..200

    val PREAMP_DB = -24f..12f
    val REPLAY_GAIN_DB = -30f..30f

    /** 音调 shelf 增益：与 C++ sanitized() 的 bass/treble ±12 dB 一致。 */
    val BASS_DB = -12f..12f
    val TREBLE_DB = -12f..12f

    /** 交叉馈送强度：与 C++ sanitized() 的 0..1 一致。 */
    val CROSSFEED = 0f..1f

    val BAND_FREQ_HZ = 20f..20000f
    val BAND_GAIN_DB = -24f..24f
    val BAND_Q = 0.1f..18f

    /**
     * 修复页截止滤波器的 Q。0.707 = Butterworth（最平通带），
     * 往上是更陡的切峰，往下更缓——都仍在这颗 biquad 的稳定区间内。
     */
    val CUT_Q = 0.5f..2f

    /** 限幅阈值 dBFS：与 C++ sanitized() 的 -12..0 一致。 */
    val LIMITER_THRESHOLD_DB = -12f..0f
    /** 响度补偿强度：与 C++ sanitized() 的 0..1 一致。 */
    val LOUDNESS_AMOUNT = 0f..1f
    /** 左右平衡：与 C++ sanitized() 的 -1..1 一致。 */
    val BALANCE = -1f..1f
}
