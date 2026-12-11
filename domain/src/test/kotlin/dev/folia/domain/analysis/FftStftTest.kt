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
 * FFT / STFT 的正确性验证。
 *
 * 这层之所以值得写测试，是因为它**错了不会报错**：模型照样跑完、输出照样是有限值，
 * 只是特征全偏。所以这里用三把尺子交叉验证：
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

class StftTest {

    private val sampleRate = 44100

    @Test
    fun `帧数与 torch center=True 一致`() {
        val stft = Stft(4096, 1024)
        // 11 秒：485100 / 1024 = 473.7 → 474 帧（官方再 pad 到模型要求的 476）
        assertEquals(474, stft.frameCount(485_100))
        // 486400 = 475 * 1024 → 476 帧，正好是模型静态形状要的帧数
        assertEquals(476, stft.frameCount(486_400))
        assertEquals(0, stft.frameCount(0))
    }

    @Test
    fun `频率维长度是 n_fft 一半加一`() {
        assertEquals(2049, Stft(4096, 1024).bins)
    }

    @Test
    fun `纯音能量落在正确 bin 且幅度符合 1 除以根号 n_fft`() {
        val stft = Stft(4096, 1024)
        val frames = 4
        val sampleCount = (frames - 1) * 1024 + 4096
        // 同样要对齐到整数 bin：93 * 44100 / 4096 ≈ 1001.2 Hz
        val freq = (93.0 * sampleRate / 4096).toFloat()
        val samples = FloatArray(sampleCount) { i ->
            cos(2.0 * PI * freq * i / sampleRate).toFloat()
        }
        val out = FloatArray(4 * stft.bins * frames)
        stft.analyze(samples, samples, frames, out)

        val plane = stft.bins * frames
        // 只看中间那一帧，避开首尾 reflect padding 的边缘效应
        val frame = 2
        val expectedBin = Math.round(freq * 4096 / sampleRate).toInt() // = 93

        var bestBin = -1
        var bestMag = 0.0
        for (bin in 0 until stft.bins) {
            val re = out[bin * frames + frame]
            val im = out[plane + bin * frames + frame]
            val mag = sqrt((re * re + im * im).toDouble())
            if (mag > bestMag) {
                bestMag = mag
                bestBin = bin
            }
        }
        assertTrue("峰值 bin 应接近 $expectedBin，实际 $bestBin", abs(bestBin - expectedBin) <= 1)

        // 幅度：A * (n_fft/2) / sqrt(n_fft) = A * sqrt(n_fft)/2 = 32
        val expected = sqrt(4096.0) / 2.0
        assertEquals(expected, bestMag, expected * 0.05)
    }

    @Test
    fun `左右声道写在不同平面`() {
        val stft = Stft(4096, 1024)
        val frames = 4
        val sampleCount = (frames - 1) * 1024 + 1
        val left = FloatArray(sampleCount) { 0.5f }
        val right = FloatArray(sampleCount) { -0.5f }
        val out = FloatArray(4 * stft.bins * frames)
        stft.analyze(left, right, frames, out)

        val plane = stft.bins * frames
        // 直流分量的实部：左 +0.5*n_fft/sqrt(n_fft)，右 -0.5*n_fft/sqrt(n_fft)
        assertEquals(sqrt(4096.0) * 0.5, out[0].toDouble(), 1e-2)
        assertEquals(-sqrt(4096.0) * 0.5, out[2 * plane].toDouble(), 1e-2)
    }

    @Test
    fun `静音输入输出全零`() {
        val stft = Stft(4096, 1024)
        val frames = 3
        val silence = FloatArray((frames - 1) * 1024 + 1)
        val out = FloatArray(4 * stft.bins * frames)
        stft.analyze(silence, silence, frames, out)
        assertTrue(out.all { it == 0f })
    }
}
