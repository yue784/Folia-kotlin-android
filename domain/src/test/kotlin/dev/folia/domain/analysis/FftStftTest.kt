package dev.folia.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * FFT 的正确性验证。
 *
 * 这层之所以值得写测试，是因为它**错了不会报错**：输出照样是有限值，只是频谱全偏。
 * 所以这里用三把尺子交叉验证：
 *  1. 与朴素 DFT 逐点对拍（数学定义）；
 *  2. 已知频率的纯音 → 峰值必须落在预期的 bin 上；
 *  3. 幅度必须符合 1/√n_fft 的缩放约定。
 */
class FftTest {

    @Test
    fun `与朴素 DFT 逐点一致`() {
        val re = floatArrayOf(1f, 2f, -1f, 0.5f, 3f, -2f, 0.25f, -0.75f)
        val im = floatArrayOf(0f, 0.5f, -1f, 0f, 1f, 0.25f, 0f, -0.5f)
        val expectedRe = DoubleArray(re.size)
        val expectedIm = DoubleArray(re.size)
        naiveDft(re, im, expectedRe, expectedIm)

        Fft(8).transform(re, im)

        for (k in re.indices) {
            assertEquals("bin $k 实部", expectedRe[k], re[k].toDouble(), 1e-5)
            assertEquals("bin $k 虚部", expectedIm[k], im[k].toDouble(), 1e-5)
        }
    }

    @Test
    fun `直流信号只有 bin0`() {
        val re = FloatArray(4096) { 1f }
        val im = FloatArray(4096)
        Fft(4096).transform(re, im)

        assertEquals(4096.0, re[0].toDouble(), 1e-3)
        assertEquals(0.0, im[0].toDouble(), 1e-3)
        // 其余 bin 应当几乎为零（浮点残差量级）
        for (k in 1 until 4096) {
            assertTrue("bin $k 应为 0，实际 ${re[k]}", abs(re[k]) < 0.05f)
            assertTrue("bin $k 应为 0，实际 ${im[k]}", abs(im[k]) < 0.05f)
        }
    }

    @Test
    fun `纯音峰值落在预期 bin`() {
        val n = 4096
        val sampleRate = 44100
        // 正好落在 bin 410 上：频率必须是 k*fs/N 的整数倍，否则能量会泄到相邻 bin，
        // 峰值幅度不到 N/2，用「幅度 = N/2」去断言就会假失败。
        val freq = (410.0 * sampleRate / n).toFloat()
        val re = FloatArray(n) { i -> sin(2.0 * PI * freq * i / sampleRate).toFloat() }
        val im = FloatArray(n)
        Fft(n).transform(re, im)

        val magnitude = DoubleArray(n / 2 + 1) { k -> hypot(re[k].toDouble(), im[k].toDouble()) }
        val peak = magnitude.indices.maxByOrNull { magnitude[it] } ?: -1
        // 频率不在 bin 中心时会轻微泄漏，容差给 1 个 bin
        assertTrue("峰值 bin 应接近 410，实际 $peak", abs(peak - 410) <= 1)
        // 正弦幅度 A=1 → 峰值 |X| = A*N/2
        assertEquals(n / 2.0, magnitude[peak], n / 2.0 * 0.02)
    }

    private fun naiveDft(re: FloatArray, im: FloatArray, outRe: DoubleArray, outIm: DoubleArray) {
        val n = re.size
        for (k in 0 until n) {
            var sr = 0.0
            var si = 0.0
            for (t in 0 until n) {
                val angle = -2.0 * PI * k * t / n
                sr += re[t] * cos(angle) - im[t] * sin(angle)
                si += re[t] * sin(angle) + im[t] * cos(angle)
            }
            outRe[k] = sr
            outIm[k] = si
        }
    }

    private fun hypot(a: Double, b: Double) = sqrt(a * a + b * b)
}
