package dev.folia.domain.tone

import dev.folia.domain.model.EffectParam
import dev.folia.domain.model.MasterParam
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.model.TonePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneReducerTest {

    @Test
    fun `总开关是唯一不会自动开启的编辑`() {
        val tuned = Prescription(enabled = true, gains = List(ToneLimits.EQ_BANDS) { 2f })
        val off = ToneReducer.reduce(tuned, ToneEdit.SetEnabled(false))
        assertFalse(off.enabled)
        assertEquals(tuned.gains, off.gains)

        val on = ToneReducer.reduce(off, ToneEdit.SetEnabled(true))
        assertTrue(on.enabled)
        assertEquals(tuned.gains, on.gains)
    }

    @Test
    fun `任意滑杆编辑都会自动开启总开关并夹取数值`() {
        val off = Prescription()
        val band = ToneReducer.reduce(off, ToneEdit.SetBandGain(3, 6f))
        assertTrue(band.enabled)
        assertEquals(6f, band.gains[3], 0f)
        assertTrue(band.gains.filterIndexed { i, _ -> i != 3 }.all { it == 0f })

        assertEquals(
            ToneLimits.BAND_GAIN_DB.endInclusive,
            ToneReducer.reduce(band, ToneEdit.SetBandGain(0, 99f)).gains[0],
            0f,
        )
        assertEquals(
            0f,
            ToneReducer.reduce(band, ToneEdit.SetBandGain(0, Float.NaN)).gains[0],
            0f,
        )
        assertEquals(band, ToneReducer.reduce(band, ToneEdit.SetBandGain(-1, 5f)))
        assertEquals(band, ToneReducer.reduce(band, ToneEdit.SetBandGain(ToneLimits.EQ_BANDS, 5f)))
    }

    @Test
    fun `效果链全部九项滑杆逐项映射并夹取`() {
        var p = ToneReducer.reduce(Prescription(), ToneEdit.SetEffect(EffectParam.HIGHPASS_HZ, 120f))
        p = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.LOWPASS_HZ, 8000f))
        p = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.DRIVE, 0.4f))
        p = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.CRUSH, 0.3f))
        p = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.WOW, 0.2f))
        p = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.NOISE, 0.1f))
        p = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.WIDTH, 1.4f))
        p = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.SPACE, 0.5f))
        p = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.PUNCH, 0.6f))
        assertTrue(p.enabled)
        assertEquals(
            Prescription.Effects(120f, 8000f, 0.4f, 0.3f, 0.2f, 0.1f, 1.4f, 0.5f, 0.6f),
            p.effects,
        )
        assertFalse(p.effects.isNeutral)

        val clamped = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.HIGHPASS_HZ, 99_999f))
        assertEquals(ToneLimits.HIGHPASS_HZ.endInclusive, clamped.effects.highpassHz, 0f)
        val badLowpass = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.LOWPASS_HZ, Float.NaN))
        assertEquals(ToneLimits.LOWPASS_NEUTRAL_HZ, badLowpass.effects.lowpassHz, 0f)
        val wide = ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.WIDTH, 5f))
        assertEquals(ToneLimits.WIDTH.endInclusive, wide.effects.width, 0f)
    }

    @Test
    fun `前级与母带全部八项滑杆逐项映射并夹取`() {
        var p = ToneReducer.reduce(Prescription(), ToneEdit.SetMaster(MasterParam.PREAMP_DB, -3f))
        p = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.CLARITY, 0.5f))
        p = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.LOUDNESS, 0.6f))
        p = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.CROSSFEED, 0.4f))
        p = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.BALANCE, -0.25f))
        p = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.LIMITER_THRESHOLD_DB, -2f))
        p = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.OUTPUT_CEILING_DB, -1f))
        p = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.DITHER, 0.3f))
        assertTrue(p.enabled)
        assertEquals(
            Prescription.Master(-3f, 0.5f, 0.6f, 0.4f, -0.25f, -2f, -1f, 0.3f),
            p.master,
        )
        assertFalse(p.master.isNeutral)

        val clamped = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.BALANCE, -8f))
        assertEquals(ToneLimits.BALANCE.start, clamped.master.balance, 0f)
        val bad = ToneReducer.reduce(p, ToneEdit.SetMaster(MasterParam.PREAMP_DB, Float.NaN))
        assertEquals(0f, bad.master.preampDb, 0f)
    }

    @Test
    fun `ReplayGain 不改变总开关且独立夹取`() {
        val p = ToneReducer.reduce(Prescription(), ToneEdit.SetReplayGainDb(-6.5f))
        assertFalse(p.enabled)
        assertEquals(-6.5f, p.replayGainDb, 0f)
        assertEquals(ToneLimits.REPLAY_GAIN_DB.endInclusive,
            ToneReducer.reduce(p, ToneEdit.SetReplayGainDb(999f)).replayGainDb, 0f)
    }

    @Test
    fun `套用预设与恢复默认替换全部参数`() {
        val custom = ToneReducer.reduce(Prescription(), ToneEdit.SetBandGain(4, 9f))
        val lofi = ToneReducer.reduce(custom, ToneEdit.ApplyPreset(TonePreset.LOFI))
        assertEquals(TonePreset.LOFI.prescription, lofi)
        assertTrue(lofi.enabled)
        assertEquals(0f, lofi.master.preampDb, 0f)

        assertEquals(Prescription(), ToneReducer.reduce(lofi, ToneEdit.Reset))
        assertEquals(Prescription(), ToneReducer.reduce(Prescription(), ToneEdit.Reset))
    }

    @Test
    fun `无变化时返回原实例`() {
        val p = Prescription(enabled = true, gains = List(ToneLimits.EQ_BANDS) { 3f })
        assertEquals(p, ToneReducer.reduce(p, ToneEdit.SetBandGain(2, 3f)))
        assertEquals(p, ToneReducer.reduce(p, ToneEdit.SetEnabled(true)))
        assertEquals(p, ToneReducer.reduce(p, ToneEdit.SetEffect(EffectParam.DRIVE, 0f)))
    }
}
