package dev.folia.domain.model

import dev.folia.domain.tone.ToneLimits
import kotlin.math.abs

/**
 * 调音配方：整条信号链的唯一真源，按信号流分组，全部是滑杆参数，没有"添加/删除频段"。
 *
 * 布局与 Folium major 的音频效果器对齐：
 *  1. [enabled] 总开关（关闭即原声直通，参数完整保留）；
 *  2. [gains] 固定十段图形均衡器（-12..+12 dB），首尾搁架、其余峰值，Q=1.4；
 *  3. [effects] 九段效果链（截止频率、饱和、位深压缩、抖晃、底噪、宽度、空间、动态）；
 *  4. [master] 前级与母带输出（ReplayGain、清晰度、响度、交叉馈送、平衡、限幅、输出上限、抖动）。
 *
 * 所有夹取都由 [sanitized] 一次性裁决：[ToneReducer]、存储读入与引擎下发共用同一份规则。
 */
data class Prescription(
    val enabled: Boolean = false,
    val gains: List<Float> = List(ToneLimits.EQ_BANDS) { 0f },
    val effects: Effects = Effects(),
    val master: Master = Master(),
    val replayGainDb: Float = 0f,
) {

    /** 效果链九项滑杆，顺序即上游 Web Audio 的信号流顺序。 */
    data class Effects(
        val highpassHz: Float = ToneLimits.HIGHPASS_NEUTRAL_HZ,
        val lowpassHz: Float = ToneLimits.LOWPASS_NEUTRAL_HZ,
        val drive: Float = 0f,
        val crush: Float = 0f,
        val wow: Float = 0f,
        val noise: Float = 0f,
        val width: Float = ToneLimits.WIDTH_NEUTRAL,
        val space: Float = 0f,
        val punch: Float = 0f,
    ) {
        val isNeutral: Boolean
            get() = abs(highpassHz - ToneLimits.HIGHPASS_NEUTRAL_HZ) <= EPSILON &&
                abs(lowpassHz - ToneLimits.LOWPASS_NEUTRAL_HZ) <= EPSILON &&
                drive <= EPSILON && crush <= EPSILON && wow <= EPSILON &&
                noise <= EPSILON && abs(width - ToneLimits.WIDTH_NEUTRAL) <= EPSILON &&
                space <= EPSILON && punch <= EPSILON

        fun sanitized(): Effects = Effects(
            highpassHz = clampFinite(highpassHz, ToneLimits.HIGHPASS_HZ, ToneLimits.HIGHPASS_NEUTRAL_HZ),
            lowpassHz = clampFinite(lowpassHz, ToneLimits.LOWPASS_HZ, ToneLimits.LOWPASS_NEUTRAL_HZ),
            drive = clampFinite(drive, ToneLimits.AMOUNT, 0f),
            crush = clampFinite(crush, ToneLimits.AMOUNT, 0f),
            wow = clampFinite(wow, ToneLimits.AMOUNT, 0f),
            noise = clampFinite(noise, ToneLimits.AMOUNT, 0f),
            width = clampFinite(width, ToneLimits.WIDTH, ToneLimits.WIDTH_NEUTRAL),
            space = clampFinite(space, ToneLimits.AMOUNT, 0f),
            punch = clampFinite(punch, ToneLimits.AMOUNT, 0f),
        )
    }

    /** 前级与母线：每项中性值即旁路，均以滑杆调节。 */
    data class Master(
        val preampDb: Float = 0f,
        val clarity: Float = 0f,
        val loudness: Float = 0f,
        val crossfeed: Float = 0f,
        val balance: Float = 0f,
        val limiterThresholdDb: Float = 0f,
        val outputCeilingDb: Float = 0f,
        val dither: Float = 0f,
    ) {
        val isNeutral: Boolean
            get() = abs(preampDb) <= EPSILON && clarity <= EPSILON && loudness <= EPSILON &&
                crossfeed <= EPSILON && abs(balance) <= EPSILON &&
                limiterThresholdDb <= EPSILON && outputCeilingDb <= EPSILON && dither <= EPSILON

        fun sanitized(): Master = Master(
            preampDb = clampFinite(preampDb, ToneLimits.PREAMP_DB, 0f),
            clarity = clampFinite(clarity, ToneLimits.CLARITY, 0f),
            loudness = clampFinite(loudness, ToneLimits.LOUDNESS, 0f),
            crossfeed = clampFinite(crossfeed, ToneLimits.CROSSFEED, 0f),
            balance = clampFinite(balance, ToneLimits.BALANCE, 0f),
            limiterThresholdDb = clampFinite(limiterThresholdDb, ToneLimits.LIMITER_THRESHOLD_DB, 0f),
            outputCeilingDb = clampFinite(outputCeilingDb, ToneLimits.OUTPUT_CEILING_DB, 0f),
            dither = clampFinite(dither, ToneLimits.DITHER, 0f),
        )
    }

    /** 全部参数是否都处于中性位置（与总开关无关）。 */
    val isNeutral: Boolean
        get() = gains.all { abs(it) <= EPSILON } &&
            effects.isNeutral && master.isNeutral && abs(replayGainDb) <= EPSILON

    /** 引擎实际使用的十段增益：总开关关闭时全部为 0。 */
    val activeGains: List<Float>
        get() = if (enabled) gains else List(ToneLimits.EQ_BANDS) { 0f }

    fun sanitized(): Prescription {
        val safeGains = List(ToneLimits.EQ_BANDS) { index ->
            clampFinite(gains.getOrNull(index) ?: 0f, ToneLimits.BAND_GAIN_DB, 0f)
        }
        return copy(
            gains = safeGains,
            effects = effects.sanitized(),
            master = master.sanitized(),
            replayGainDb = clampFinite(replayGainDb, ToneLimits.REPLAY_GAIN_DB, 0f),
        )
    }

    companion object {
        const val EPSILON = 1e-4f

        fun clampFinite(value: Float, range: ClosedFloatingPointRange<Float>, fallback: Float): Float =
            if (value.isFinite()) value.coerceIn(range) else fallback
    }
}
