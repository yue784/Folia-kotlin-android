package dev.folia.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * MelFrontend 的正确性验证：与参考 `logmel.onnx` 的输出逐元素对拍。
 *
 * 测试资源由 `evidence/` 里的脚本从真实模型常量导出（见 results.txt）：
 *  - mel_fb.bin：从 logmel.onnx 导出的 mel 滤波器 [513,128]；
 *  - test_audio.bin：1 秒确定性多频信号；
 *  - test_mel_ref.bin：logmel.onnx 对该信号的输出（51×128）。
 *
 * 前端现在用 FFT 而不是导出的 1026×1024 DFT 核（见 MelFrontend 的类注释），
 * 所以这份对拍同时承担「证明两条实现等价」的责任——阈值仍是 1e-3，
 * 实测最大误差在 1e-5 量级（float32 输出本身的精度）。
 */
class MelFrontendTest {

    private val dir: File get() = File("src/test/resources/beat")

    private fun readFloats(name: String): FloatArray {
        val bytes = File(dir, name).readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val out = FloatArray(buf.remaining())
        buf.get(out)
        return out
    }

    private fun frontend(): MelFrontend = MelFrontend(readFloats("mel_fb.bin"))

    @Test
    fun `构造参数校验`() {
        assertTrue(runCatching { MelFrontend(FloatArray(10)) }.isFailure)
        assertTrue(runCatching { MelFrontend(FloatArray(MelFrontend.MEL_BINS * MelFrontend.N_MELS)) }.isSuccess)
    }

    @Test
    fun `帧数与参考一致`() {
        val audio = readFloats("test_audio.bin")  // 22050 = 1 秒
        val fe = frontend()
        // 1 + 22050/441 = 51 帧
        assertEquals(51, fe.frameCount(audio.size))
    }

    @Test
    fun `逐帧 mel 与 logmel onnx 对拍`() {
        val audio = readFloats("test_audio.bin")
        val ref = readFloats("test_mel_ref.bin")  // 51×128
        val fe = frontend()
        val out = FloatArray(MelFrontend.N_MELS)
        var maxAbs = 0f
        for (frame in 0 until 51) {
            fe.computeFrame(audio, frame, out)
            for (m in 0 until MelFrontend.N_MELS) {
                val expected = ref[frame * MelFrontend.N_MELS + m]
                val diff = kotlin.math.abs(out[m] - expected)
                if (diff > maxAbs) maxAbs = diff
            }
        }
        // FFT 与导出的 DFT 核数学等价，只剩 float32 舍入差。
        assertTrue("mel 对拍最大误差 $maxAbs 应 < 1e-3", maxAbs < 1e-3f)
    }

    @Test
    fun `computeWindow 首尾补零帧`() {
        val audio = readFloats("test_audio.bin")
        val fe = frontend()
        val window = fe.computeWindow(audio, frameStart = 0)
        assertEquals(MelFrontend.WINDOW_FRAMES * MelFrontend.N_MELS, window.size)
        // 起始帧 0..50 有值，51 之后补零（音频只有 1 秒）
        var firstZeroRow = -1
        for (f in 0 until MelFrontend.WINDOW_FRAMES) {
            val sum = (0 until MelFrontend.N_MELS).sumOf { window[f * MelFrontend.N_MELS + it].toDouble() }
            if (sum == 0.0 && firstZeroRow < 0) firstZeroRow = f
        }
        assertEquals(51, firstZeroRow)
    }
}
