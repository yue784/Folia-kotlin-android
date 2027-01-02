package dev.folia.domain.tone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

class BiquadMathTest {

    private fun magnitudeDb(c: BiquadCoeffs, freq: Double, sr: Double): Double {
        val w = 2.0 * PI * freq / sr
        val cw = cos(w)
        val sw = sin(w)
        val c2w = cos(2.0 * w)
        val s2w = sin(2.0 * w)
        val numRe = c.b0 + c.b1 * cw + c.b2 * c2w
        val numIm = -(c.b1 * sw + c.b2 * s2w)
        val denRe = 1.0 + c.a1 * cw + c.a2 * c2w
        val denIm = -(c.a1 * sw + c.a2 * s2w)
        return 10.0 * log10((numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm))
    }

    @Test
    fun `十段均衡器首尾为搁架中间为峰值且中心增益准确`() {
        val sr = 48_000.0
        ToneConstants.EQ_FREQUENCIES_HZ.forEachIndexed { index, freq ->
            val boost = BiquadMath.eqBand(sr, index, 6.0)
            val cut = BiquadMath.eqBand(sr, index, -6.0)
            assertFalse("增益非零时不应直通", boost.passthrough)
            // 峰值段在中心频率取满增益；首尾搁架段在中心频率取半增益（RBJ / Web Audio 定义）
            val expected = if (index == 0 || index == ToneConstants.EQ_FREQUENCIES_HZ.lastIndex) 3.0 else 6.0
            assertEquals("第 $index 段中心应为 +$expected dB", expected, magnitudeDb(boost, freq, sr), 0.05)
            assertEquals("第 $index 段中心应为 -$expected dB", -expected, magnitudeDb(cut, freq, sr), 0.05)
        }
        assertEquals(
            6.0,
            magnitudeDb(BiquadMath.eqBand(sr, 0, 6.0), 10.0, sr),
            0.1,
        )
        assertEquals(
            6.0,
            magnitudeDb(BiquadMath.eqBand(sr, ToneConstants.EQ_FREQUENCIES_HZ.lastIndex, 6.0), 22_000.0, sr),
            0.1,
        )
        assertEquals(
            BiquadMath.lowShelf(sr, ToneConstants.EQ_FREQUENCIES_HZ.first(), 6.0),
            BiquadMath.eqBand(sr, 0, 6.0),
        )
        assertEquals(
            BiquadMath.highShelf(sr, ToneConstants.EQ_FREQUENCIES_HZ.last(), 6.0),
            BiquadMath.eqBand(sr, ToneConstants.EQ_FREQUENCIES_HZ.lastIndex, 6.0),
        )
    }

    @Test
    fun `零增益与非法参数返回直通`() {
        val out = DoubleArray(5)
        assertFalse(BiquadMath.fillEqBand(48_000.0, 4, 0.0, out))
        assertFalse(BiquadMath.fillPeaking(48_000.0, 1000.0, 0.0, 1.4, out))
        assertFalse(BiquadMath.fillLowShelf(48_000.0, 120.0, Double.NaN, out))
        assertFalse(BiquadMath.fillHighPass(0.0, 100.0, 0.707, out))
        assertFalse(BiquadMath.fillLowPass(48_000.0, 30_000.0, 0.707, out))
        assertEquals(BiquadCoeffs.PASSTHROUGH, BiquadMath.eqBand(48_000.0, 4, 0.0))
    }

    @Test
    fun `零分配 fill 版本与对象版本系数完全一致`() {
        val out = DoubleArray(5)
        assertTrue(BiquadMath.fillEqBand(48_000.0, 3, 4.5, out))
        assertEquals(BiquadCoeffs(out[0], out[1], out[2], out[3], out[4]), BiquadMath.eqBand(48_000.0, 3, 4.5))
        assertTrue(BiquadMath.fillLowPass(48_000.0, 6000.0, 0.707, out))
        assertEquals(BiquadCoeffs(out[0], out[1], out[2], out[3], out[4]), BiquadMath.lowPass(48_000.0, 6000.0, 0.707))
        assertTrue(BiquadMath.fillHighPass(48_000.0, 120.0, 0.707, out))
        assertEquals(BiquadCoeffs(out[0], out[1], out[2], out[3], out[4]), BiquadMath.highPass(48_000.0, 120.0, 0.707))
        assertTrue(BiquadMath.fillBandpass(48_000.0, 2600.0, 0.5, out))
        assertEquals(BiquadCoeffs(out[0], out[1], out[2], out[3], out[4]), BiquadMath.bandpass(48_000.0, 2600.0, 0.5))
    }

    @Test
    fun `高通与低通在通带和阻带按预期滚降`() {
        val hp = BiquadMath.highPass(48_000.0, 1000.0, 0.707)
        assertTrue(magnitudeDb(hp, 100.0, 48_000.0) < -15.0)
        assertEquals(0.0, magnitudeDb(hp, 2000.0, 48_000.0), 2.0)

        val lp = BiquadMath.lowPass(48_000.0, 1000.0, 0.707)
        assertTrue(magnitudeDb(lp, 8000.0, 48_000.0) < -15.0)
        assertEquals(0.0, magnitudeDb(lp, 500.0, 48_000.0), 2.0)
    }
}
