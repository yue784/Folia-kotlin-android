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

    /**
     * 效果链滑杆，顺序即上游 Web Audio 的信号流顺序。
     * 混响细化与压缩细化是主滑杆的展开项；压缩四参取 0（[ToneLimits.COMP_AUTO]）时
     * 跟随「动态压缩」强度滑杆推导，拉离 0 即显式接管。
     */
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
        val reverbRoom: Float = ToneLimits.REVERB_ROOM_DEFAULT,
        val reverbDamp: Float = ToneLimits.REVERB_DAMP_DEFAULT,
        val reverbPreDelayMs: Float = 0f,
        val compThresholdDb: Float = ToneLimits.COMP_AUTO,
        val compRatio: Float = ToneLimits.COMP_AUTO,
        val compAttackMs: Float = ToneLimits.COMP_AUTO,
        val compReleaseMs: Float = ToneLimits.COMP_AUTO,
    ) {
        val isNeutral: Boolean
            get() = abs(highpassHz - ToneLimits.HIGHPASS_NEUTRAL_HZ) <= EPSILON &&
                abs(lowpassHz - ToneLimits.LOWPASS_NEUTRAL_HZ) <= EPSILON &&
                drive <= EPSILON && crush <= EPSILON && wow <= EPSILON &&
                noise <= EPSILON && abs(width - ToneLimits.WIDTH_NEUTRAL) <= EPSILON &&
                space <= EPSILON && punch <= EPSILON &&
                abs(reverbRoom - ToneLimits.REVERB_ROOM_DEFAULT) <= EPSILON &&
                abs(reverbDamp - ToneLimits.REVERB_DAMP_DEFAULT) <= EPSILON &&
                reverbPreDelayMs <= EPSILON &&
                compThresholdDb == ToneLimits.COMP_AUTO && compRatio == ToneLimits.COMP_AUTO &&
                compAttackMs == ToneLimits.COMP_AUTO && compReleaseMs == ToneLimits.COMP_AUTO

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
            reverbRoom = clampFinite(reverbRoom, ToneLimits.REVERB_ROOM, ToneLimits.REVERB_ROOM_DEFAULT),
            reverbDamp = clampFinite(reverbDamp, ToneLimits.REVERB_DAMP, ToneLimits.REVERB_DAMP_DEFAULT),
            reverbPreDelayMs = clampFinite(reverbPreDelayMs, ToneLimits.REVERB_PREDELAY_MS, 0f),
            compThresholdDb = compOrAuto(compThresholdDb, ToneLimits.COMP_THRESHOLD_DB),
            compRatio = compOrAuto(compRatio, ToneLimits.COMP_RATIO),
            compAttackMs = compOrAuto(compAttackMs, ToneLimits.COMP_ATTACK_MS),
            compReleaseMs = compOrAuto(compReleaseMs, ToneLimits.COMP_RELEASE_MS),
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

/**
 * 压缩细化参数的净化：0（[ToneLimits.COMP_AUTO]）是合法的「自动」哨兵（不在显式区间内），
 * 原样保留；只有显式值才做区间夹取，非法值回到自动。
 */
private fun compOrAuto(value: Float, range: ClosedFloatingPointRange<Float>): Float =
    if (value == ToneLimits.COMP_AUTO) ToneLimits.COMP_AUTO
    else Prescription.clampFinite(value, range, ToneLimits.COMP_AUTO)
