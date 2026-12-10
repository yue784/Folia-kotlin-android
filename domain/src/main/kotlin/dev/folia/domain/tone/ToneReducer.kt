package dev.folia.domain.tone

import dev.folia.domain.model.AudioChain
import dev.folia.domain.model.FilterType
import dev.folia.domain.model.GraphicEq
import dev.folia.domain.model.PeqBand
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.model.TonePreset

/**
 * 纯函数 reducer：`(当前配方, 编辑意图) -> 新配方`。
 *
 * 它没有协程、没有 Android、没有引擎依赖，因此可以逐条单测——
 * "跨视图切换不丢参数 / 状态一致" 的验收就落在这里，而不是靠人工点界面。
 *
 * 唯一的副作用约定：除 [ToneEdit.SetPassthrough] 外，任何真正改变参数的编辑都会
 * 自动解除直通（用户动滑块即表示"想听处理后的声音"）。空操作不算改变，不会解直通。
 */
object ToneReducer {

    fun reduce(current: Prescription, edit: ToneEdit): Prescription = when (edit) {
        is ToneEdit.SetPassthrough ->
            current.copy(passthrough = edit.enabled)

        is ToneEdit.SetWidthPercent -> tuning(
            current,
            current.withWidthPercent(edit.percent.coerceIn(ToneLimits.WIDTH_PERCENT)),
        )

        is ToneEdit.SetPreampDb -> tuning(
            current,
            current.copy(preampDb = clampFinite(edit.db, ToneLimits.PREAMP_DB, 0f)),
        )

        is ToneEdit.SetReplayGainDb -> tuning(
            current,
            current.copy(replayGainDb = clampFinite(edit.db, ToneLimits.REPLAY_GAIN_DB, 0f)),
        )

        is ToneEdit.SetBassDb -> tuning(
            current,
            current.copy(bassDb = clampFinite(edit.db, ToneLimits.BASS_DB, 0f)),
        )

        is ToneEdit.SetTrebleDb -> tuning(
            current,
            current.copy(trebleDb = clampFinite(edit.db, ToneLimits.TREBLE_DB, 0f)),
        )

        is ToneEdit.SetCrossfeed -> tuning(
            current,
            current.copy(crossfeed = clampFinite(edit.amount, ToneLimits.CROSSFEED, 0f)),
        )

        is ToneEdit.SetLimiterEnabled -> tuning(current, current.copy(limiterEnabled = edit.enabled))

        is ToneEdit.SetLimiterThresholdDb -> tuning(
            current,
            current.copy(limiterThresholdDb = clampFinite(edit.db, ToneLimits.LIMITER_THRESHOLD_DB, -1f)),
        )

        is ToneEdit.SetLoudnessAmount -> tuning(
            current,
            current.copy(loudnessAmount = clampFinite(edit.amount, ToneLimits.LOUDNESS_AMOUNT, 0f)),
        )

        is ToneEdit.SetMonoMode -> tuning(current, current.copy(monoMode = edit.mode))

        is ToneEdit.SetBalance -> tuning(
            current,
            current.copy(balance = clampFinite(edit.value, ToneLimits.BALANCE, 0f)),
        )

        is ToneEdit.SetDitherEnabled -> tuning(current, current.copy(ditherEnabled = edit.enabled))

        is ToneEdit.ApplyPreset -> applyPreset(edit.preset)

        is ToneEdit.SetStageEnabled -> tuning(
            current,
            AudioChain.setEnabled(current, edit.stage, edit.enabled),
        )

        is ToneEdit.SetBandEnabled -> tuning(
            current,
            current.updateBand(edit.index) { it.copy(enabled = edit.enabled) },
        )

        is ToneEdit.SetBandType -> tuning(
            current,
            current.updateBand(edit.index) { it.copy(type = edit.type) },
        )

        is ToneEdit.SetBandFrequency -> tuning(
            current,
            current.updateBand(edit.index) {
                it.copy(freqHz = clampFinite(edit.hz, ToneLimits.BAND_FREQ_HZ, 1000f))
            },
        )

        is ToneEdit.SetBandGain -> tuning(
            current,
            current.updateBand(edit.index) {
                it.copy(gainDb = clampFinite(edit.db, ToneLimits.BAND_GAIN_DB, 0f))
            },
        )

        is ToneEdit.SetBandQ -> tuning(
            current,
            current.updateBand(edit.index) {
                it.copy(q = clampFinite(edit.q, ToneLimits.BAND_Q, 0.707f))
            },
        )

        is ToneEdit.ConfigureCut -> tuning(
            current,
            RepairCuts.configure(
                prescription = current,
                cut = edit.cut,
                enabled = edit.enabled,
                hz = edit.hz,
                q = edit.q,
            ),
        )

        is ToneEdit.MoveBand -> tuning(
            current,
            current.updateBand(edit.index) {
                it.copy(
                    freqHz = clampFinite(edit.hz, ToneLimits.BAND_FREQ_HZ, 1000f),
                    gainDb = clampFinite(edit.db, ToneLimits.BAND_GAIN_DB, 0f),
                )
            },
        )

        is ToneEdit.AddBand -> when {
            current.peq.size >= ToneLimits.MAX_PEQ_BANDS -> current
            else -> tuning(
                current,
                current.copy(
                    // 新高段默认启用：用户加段就是为了调它；
                    // gain 为 0 的 PEAK 在引擎里仍判为中性，不会偷偷染色。
                    peq = current.peq + PeqBand(type = edit.type, enabled = true),
                ),
            )
        }

        is ToneEdit.SetGraphicGain -> tuning(
            current,
            GraphicEq.withGain(
                prescription = current,
                index = edit.index,
                db = edit.db,
                maxBands = ToneLimits.MAX_PEQ_BANDS,
            ),
        )

        ToneEdit.FlattenGraphicEq -> tuning(current, GraphicEq.flattened(current))

        is ToneEdit.RemoveBand -> when (edit.index) {
            !in current.peq.indices -> current
            else -> tuning(
                current,
                current.copy(peq = current.peq.filterIndexed { index, _ -> index != edit.index }),
            )
        }

        ToneEdit.Reset -> if (current == Prescription()) current else Prescription()
    }

    /**
     * 套用预设：把模板夹到合法区间后作为新配方。
     * 走与手动调音相同的 param 约束，避免某个预设手滑写了越界值送进引擎。
     */
    private fun applyPreset(preset: TonePreset): Prescription = sanitize(preset.prescription)

    /** 把一份配方夹到所有合法区间；NaN/越界一律回中性值。 */
    private fun sanitize(p: Prescription): Prescription = p.copy(
        passthrough = p.passthrough,
        replayGainDb = clampFinite(p.replayGainDb, ToneLimits.REPLAY_GAIN_DB, 0f),
        preampDb = clampFinite(p.preampDb, ToneLimits.PREAMP_DB, 0f),
        width = clampFinite(p.width, 0f..2f, 1f),
        bassDb = clampFinite(p.bassDb, ToneLimits.BASS_DB, 0f),
        trebleDb = clampFinite(p.trebleDb, ToneLimits.TREBLE_DB, 0f),
        crossfeed = clampFinite(p.crossfeed, ToneLimits.CROSSFEED, 0f),
        limiterEnabled = p.limiterEnabled,
        limiterThresholdDb = clampFinite(p.limiterThresholdDb, ToneLimits.LIMITER_THRESHOLD_DB, -1f),
        loudnessAmount = clampFinite(p.loudnessAmount, ToneLimits.LOUDNESS_AMOUNT, 0f),
        monoMode = p.monoMode,
        balance = clampFinite(p.balance, ToneLimits.BALANCE, 0f),
        ditherEnabled = p.ditherEnabled,
        peq = p.peq.take(ToneLimits.MAX_PEQ_BANDS).map { band ->
            band.copy(
                freqHz = clampFinite(band.freqHz, ToneLimits.BAND_FREQ_HZ, 1000f),
                gainDb = clampFinite(band.gainDb, ToneLimits.BAND_GAIN_DB, 0f),
                q = clampFinite(band.q, ToneLimits.BAND_Q, 0.707f),
            )
        },
    )

    /** 真正改了参数就顺手解除直通；没改（空操作）则原样返回，避免误关直通。 */
    private fun tuning(current: Prescription, candidate: Prescription): Prescription {
        if (candidate == current) return current
        return if (candidate.passthrough) candidate.copy(passthrough = false) else candidate
    }

    private inline fun Prescription.updateBand(
        index: Int,
        transform: (PeqBand) -> PeqBand,
    ): Prescription {
        if (index !in peq.indices) return this
        val bands = peq.toMutableList()
        bands[index] = transform(bands[index])
        return copy(peq = bands)
    }

    private fun clampFinite(
        value: Float,
        range: ClosedFloatingPointRange<Float>,
        fallback: Float,
    ): Float = if (!value.isFinite()) fallback else value.coerceIn(range.start, range.endInclusive)
}
