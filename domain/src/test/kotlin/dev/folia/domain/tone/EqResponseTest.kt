package dev.folia.domain.tone

import dev.folia.domain.model.Prescription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EqResponseTest {

    private val sr = ToneConstants.REFERENCE_SAMPLE_RATE_HZ

    @Test
    fun `总开关关闭或全中性时曲线为平直零 dB`() {
        val off = Prescription(gains = List(ToneLimits.EQ_BANDS) { 6f })
        assertEquals(0.0, EqResponse.magnitudeDb(off, 1000.0), 1e-9)
        assertTrue(EqResponse.sample(off, EqResponse.logFrequencies(32)).all { it == 0.0 })
        assertTrue(EqResponse.sample(Prescription(enabled = true), EqResponse.logFrequencies(32)).all { it == 0.0 })
    }

    @Test
    fun `十段推子增益与中心频率响应一致`() {
        ToneConstants.EQ_FREQUENCIES_HZ.forEachIndexed { index, freq ->
            val gains = MutableList(ToneLimits.EQ_BANDS) { 0f }
            gains[index] = 6f
            val p = Prescription(enabled = true, gains = gains)
            val expected = if (index == 0 || index == ToneConstants.EQ_FREQUENCIES_HZ.lastIndex) 3.0 else 6.0
            assertEquals("第 $index 段 ${freq}Hz 应为 +$expected dB", expected, EqResponse.magnitudeDb(p, freq), 0.05)
        }
    }

    @Test
    fun `截止滤波在阻带产生滚降且中性时不影响曲线`() {
        val hp = Prescription(enabled = true, effects = Prescription.Effects(highpassHz = 420f))
        assertTrue(EqResponse.magnitudeDb(hp, 100.0) < -10.0)
        assertEquals(0.0, EqResponse.magnitudeDb(hp, 4000.0), 1.0)

        val lp = Prescription(enabled = true, effects = Prescription.Effects(lowpassHz = 3800f))
        assertTrue(EqResponse.magnitudeDb(lp, 12000.0) < -10.0)
        assertEquals(0.0, EqResponse.magnitudeDb(lp, 500.0), 1.0)

        val neutral = Prescription(enabled = true)
        assertEquals(0.0, EqResponse.magnitudeDb(neutral, 20.0), 1e-9)
        assertEquals(0.0, EqResponse.magnitudeDb(neutral, 19_000.0), 1e-9)
    }

    @Test
    fun `清晰度与响度补偿按常量叠加`() {
        val clarity = Prescription(enabled = true, master = Prescription.Master(clarity = 1f))
        assertEquals(ToneConstants.CLARITY_MAX_GAIN_DB, EqResponse.magnitudeDb(clarity, 3000.0), 0.05)
        assertEquals(0.0, EqResponse.magnitudeDb(clarity, 100.0), 0.3)

        val loudness = Prescription(enabled = true, master = Prescription.Master(loudness = 1f))
        // 搁架在截止频率为半增益，通带远端渐近满增益
        assertEquals(ToneConstants.LOUDNESS_LOW_MAX_GAIN_DB / 2.0,
            EqResponse.magnitudeDb(loudness, ToneConstants.LOUDNESS_LOW_HZ), 0.1)
        assertEquals(ToneConstants.LOUDNESS_LOW_MAX_GAIN_DB,
            EqResponse.magnitudeDb(loudness, 20.0), 0.2)
        assertEquals(ToneConstants.LOUDNESS_HIGH_MAX_GAIN_DB / 2.0,
            EqResponse.magnitudeDb(loudness, ToneConstants.LOUDNESS_HIGH_HZ), 0.1)
        assertEquals(ToneConstants.LOUDNESS_HIGH_MAX_GAIN_DB,
            EqResponse.magnitudeDb(loudness, 20_000.0), 0.2)
    }

    @Test
    fun `非线性效果与母线电平不进入频响曲线`() {
        val nonlinear = Prescription(
            enabled = true,
            effects = Prescription.Effects(drive = 1f, crush = 1f, wow = 1f, noise = 1f, space = 1f, punch = 1f),
            master = Prescription.Master(preampDb = 6f, crossfeed = 1f, limiterThresholdDb = -6f, outputCeilingDb = -6f),
        )
        assertTrue(EqResponse.sample(nonlinear, EqResponse.logFrequencies(64)).all { abs(it) < 1e-9 })
    }

    @Test
    fun `对数采样从 20Hz 单调递增到 20kHz`() {
        val freqs = EqResponse.logFrequencies(65)
        assertEquals(65, freqs.size)
        assertEquals(20.0, freqs.first(), 1e-9)
        assertEquals(20_000.0, freqs.last(), 1e-6)
        assertTrue(freqs.zipWithNext().all { (a, b) -> b > a })
    }

    private fun abs(v: Double) = kotlin.math.abs(v)
}
