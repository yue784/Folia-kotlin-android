package dev.folia.domain.tone

import dev.folia.domain.model.EffectParam
import dev.folia.domain.model.MasterParam
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.Prescription.Companion.clampFinite
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.model.TonePreset

/**
 * 纯函数状态机：所有调音编辑经此裁决后得到一份合法的新 [Prescription]。
 *
 * 规则：
 *  - 总开关是唯一不会自动打开的编辑；任何滑杆或预设编辑都会自动开始处理（与上游 major 一致）；
 *  - 滑杆值逐项夹取，非法索引/非有限值不会污染状态；
 *  - 每个分支都返回新实例（无变化时返回原实例），便于 StateFlow 去重与防抖落盘。
 */
object ToneReducer {

    fun reduce(current: Prescription, edit: ToneEdit): Prescription = when (edit) {
        is ToneEdit.SetEnabled -> current.copy(enabled = edit.enabled)

        is ToneEdit.SetBandGain -> {
            if (edit.index !in 0 until ToneLimits.EQ_BANDS) return current
            val next = clampFinite(edit.db, ToneLimits.BAND_GAIN_DB, 0f)
            if (current.gains[edit.index] == next && current.enabled) return current
            current.copy(
                enabled = true,
                gains = current.gains.toMutableList().also { it[edit.index] = next },
            )
        }

        is ToneEdit.SetEffect -> {
            val effects = when (edit.param) {
                EffectParam.HIGHPASS_HZ -> current.effects.copy(
                    highpassHz = clampFinite(edit.value, ToneLimits.HIGHPASS_HZ, ToneLimits.HIGHPASS_NEUTRAL_HZ),
                )
                EffectParam.LOWPASS_HZ -> current.effects.copy(
                    lowpassHz = clampFinite(edit.value, ToneLimits.LOWPASS_HZ, ToneLimits.LOWPASS_NEUTRAL_HZ),
                )
                EffectParam.DRIVE -> current.effects.copy(drive = clampFinite(edit.value, ToneLimits.AMOUNT, 0f))
                EffectParam.CRUSH -> current.effects.copy(crush = clampFinite(edit.value, ToneLimits.AMOUNT, 0f))
                EffectParam.WOW -> current.effects.copy(wow = clampFinite(edit.value, ToneLimits.AMOUNT, 0f))
                EffectParam.NOISE -> current.effects.copy(noise = clampFinite(edit.value, ToneLimits.AMOUNT, 0f))
                EffectParam.WIDTH -> current.effects.copy(
                    width = clampFinite(edit.value, ToneLimits.WIDTH, ToneLimits.WIDTH_NEUTRAL),
                )
                EffectParam.SPACE -> current.effects.copy(space = clampFinite(edit.value, ToneLimits.AMOUNT, 0f))
                EffectParam.PUNCH -> current.effects.copy(punch = clampFinite(edit.value, ToneLimits.AMOUNT, 0f))
                EffectParam.REVERB_ROOM -> current.effects.copy(
                    reverbRoom = clampFinite(edit.value, ToneLimits.REVERB_ROOM, ToneLimits.REVERB_ROOM_DEFAULT),
                )
                EffectParam.REVERB_DAMP -> current.effects.copy(
                    reverbDamp = clampFinite(edit.value, ToneLimits.REVERB_DAMP, ToneLimits.REVERB_DAMP_DEFAULT),
                )
                EffectParam.REVERB_PREDELAY_MS -> current.effects.copy(
                    reverbPreDelayMs = clampFinite(edit.value, ToneLimits.REVERB_PREDELAY_MS, 0f),
                )
                EffectParam.COMP_THRESHOLD_DB -> current.effects.copy(
                    compThresholdDb = autoOrClamp(edit.value, ToneLimits.COMP_THRESHOLD_DB),
                )
                EffectParam.COMP_RATIO -> current.effects.copy(
                    compRatio = autoOrClamp(edit.value, ToneLimits.COMP_RATIO),
                )
                EffectParam.COMP_ATTACK_MS -> current.effects.copy(
                    compAttackMs = autoOrClamp(edit.value, ToneLimits.COMP_ATTACK_MS),
                )
                EffectParam.COMP_RELEASE_MS -> current.effects.copy(
                    compReleaseMs = autoOrClamp(edit.value, ToneLimits.COMP_RELEASE_MS),
                )
            }
            if (effects == current.effects && current.enabled) return current
            current.copy(enabled = true, effects = effects)
        }

        is ToneEdit.SetMaster -> {
            val master = when (edit.param) {
                MasterParam.PREAMP_DB -> current.master.copy(
                    preampDb = clampFinite(edit.value, ToneLimits.PREAMP_DB, 0f),
                )
                MasterParam.CLARITY -> current.master.copy(clarity = clampFinite(edit.value, ToneLimits.CLARITY, 0f))
                MasterParam.LOUDNESS -> current.master.copy(loudness = clampFinite(edit.value, ToneLimits.LOUDNESS, 0f))
                MasterParam.CROSSFEED -> current.master.copy(
                    crossfeed = clampFinite(edit.value, ToneLimits.CROSSFEED, 0f),
                )
                MasterParam.BALANCE -> current.master.copy(balance = clampFinite(edit.value, ToneLimits.BALANCE, 0f))
                MasterParam.LIMITER_THRESHOLD_DB -> current.master.copy(
                    limiterThresholdDb = clampFinite(edit.value, ToneLimits.LIMITER_THRESHOLD_DB, 0f),
                )
                MasterParam.OUTPUT_CEILING_DB -> current.master.copy(
                    outputCeilingDb = clampFinite(edit.value, ToneLimits.OUTPUT_CEILING_DB, 0f),
                )
                MasterParam.DITHER -> current.master.copy(dither = clampFinite(edit.value, ToneLimits.DITHER, 0f))
            }
            if (master == current.master && current.enabled) return current
            current.copy(enabled = true, master = master)
        }

        is ToneEdit.SetReplayGainDb -> {
            val db = clampFinite(edit.db, ToneLimits.REPLAY_GAIN_DB, 0f)
            if (current.replayGainDb == db) return current
            current.copy(replayGainDb = db)
        }

        is ToneEdit.ApplyPreset -> {
            val next = edit.preset.prescription.sanitized()
            if (next == current) return current
            next
        }

        ToneEdit.Reset -> if (current == Prescription()) current else Prescription()
    }

    /**
     * 压缩细化滑杆的裁决：0（[ToneLimits.COMP_AUTO]）是合法的「自动」位置，原样保留；
     * 其余值夹取到显式区间，非法值回到自动。
     */
    private fun autoOrClamp(value: Float, range: ClosedFloatingPointRange<Float>): Float =
        if (value == ToneLimits.COMP_AUTO) ToneLimits.COMP_AUTO
        else clampFinite(value, range, ToneLimits.COMP_AUTO)
}
