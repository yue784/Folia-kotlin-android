package dev.folia.domain.model

import dev.folia.domain.tone.ToneLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrescriptionSanitizeTest {

    @Test
    fun `默认配方是完全中性且关闭的`() {
        val p = Prescription()
        assertFalse(p.enabled)
        assertTrue(p.isNeutral)
        assertEquals(ToneLimits.EQ_BANDS, p.gains.size)
        assertTrue(p.gains.all { it == 0f })
        assertTrue(p.effects.isNeutral)
        assertTrue(p.master.isNeutral)
    }

    @Test
    fun `增益数量不足或超出都补齐或截断为十段`() {
        val short = Prescription(gains = listOf(3f, -3f)).sanitized()
        assertEquals(ToneLimits.EQ_BANDS, short.gains.size)
        assertEquals(3f, short.gains[0], 0f)
        assertEquals(0f, short.gains[9], 0f)

        val long = Prescription(gains = List(20) { 1f }).sanitized()
        assertEquals(ToneLimits.EQ_BANDS, long.gains.size)
    }

    @Test
    fun `非法与越界数值全部夹回合法区间`() {
        val dirty = Prescription(
            enabled = true,
            gains = listOf(Float.NaN, 99f, -99f, Float.POSITIVE_INFINITY) + List(6) { 0f },
            effects = Prescription.Effects(
                highpassHz = -5f,
                lowpassHz = Float.NaN,
                drive = 5f,
                crush = -1f,
                wow = Float.NaN,
                noise = 2f,
                width = 9f,
                space = -3f,
                punch = Float.POSITIVE_INFINITY,
            ),
            master = Prescription.Master(
                preampDb = 99f,
                clarity = -1f,
                loudness = 3f,
                crossfeed = Float.NaN,
                balance = -9f,
                limiterThresholdDb = 5f,
                outputCeilingDb = -99f,
                dither = 2f,
            ),
            replayGainDb = Float.NaN,
        ).sanitized()

        assertEquals(0f, dirty.gains[0], 0f)
        assertEquals(ToneLimits.BAND_GAIN_DB.endInclusive, dirty.gains[1], 0f)
        assertEquals(ToneLimits.BAND_GAIN_DB.start, dirty.gains[2], 0f)
        assertEquals(0f, dirty.gains[3], 0f)

        assertEquals(ToneLimits.HIGHPASS_HZ.start, dirty.effects.highpassHz, 0f)
        assertEquals(ToneLimits.LOWPASS_NEUTRAL_HZ, dirty.effects.lowpassHz, 0f)
        assertEquals(1f, dirty.effects.drive, 0f)
        assertEquals(0f, dirty.effects.crush, 0f)
        assertEquals(0f, dirty.effects.wow, 0f)
        assertEquals(1f, dirty.effects.noise, 0f)
        assertEquals(ToneLimits.WIDTH.endInclusive, dirty.effects.width, 0f)
        assertEquals(0f, dirty.effects.space, 0f)
        assertEquals(0f, dirty.effects.punch, 0f)

        assertEquals(ToneLimits.PREAMP_DB.endInclusive, dirty.master.preampDb, 0f)
        assertEquals(0f, dirty.master.clarity, 0f)
        assertEquals(1f, dirty.master.loudness, 0f)
        assertEquals(0f, dirty.master.crossfeed, 0f)
        assertEquals(ToneLimits.BALANCE.start, dirty.master.balance, 0f)
        assertEquals(ToneLimits.LIMITER_THRESHOLD_DB.endInclusive, dirty.master.limiterThresholdDb, 0f)
        assertEquals(ToneLimits.OUTPUT_CEILING_DB.start, dirty.master.outputCeilingDb, 0f)
        assertEquals(1f, dirty.master.dither, 0f)
        assertEquals(0f, dirty.replayGainDb, 0f)
    }

    @Test
    fun `activeGains 在总开关关闭时全为零但保留用户增益`() {
        val p = Prescription(enabled = false, gains = List(ToneLimits.EQ_BANDS) { 4f })
        assertTrue(p.activeGains.all { it == 0f })
        assertTrue(p.gains.all { it == 4f })
        assertFalse(p.isNeutral)
        assertTrue(p.copy(enabled = true).activeGains.all { it == 4f })
    }
}
