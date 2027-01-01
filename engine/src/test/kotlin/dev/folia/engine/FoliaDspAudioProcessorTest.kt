package dev.folia.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DSP 过渡路径的算术验收：增益斜坡、交叉淡化与调音链。
 */
@androidx.media3.common.util.UnstableApi
class FoliaDspAudioProcessorTest {

    private val sampleRate = 48_000
    private val channels = 2

    private fun newProcessor(): FoliaDspAudioProcessor {
        val processor = FoliaDspAudioProcessor()
        processor.configure(AudioProcessor.AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT))
        return processor
    }

    /** 单调立体声 PCM：左右相同，方便按帧讨论。 */
    private fun pcm(vararg values: Float): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(values.size * channels * 2).order(ByteOrder.nativeOrder())
        values.forEach { v ->
            val s = (v.coerceIn(-1f, 1f) * 32_767f).toInt().toShort()
            repeat(channels) { buffer.putShort(s) }
        }
        buffer.flip()
        return buffer
    }

    /** 长块用：避免几千个 vararg 参数拖慢编译。 */
    private fun pcmFrames(frames: Int, value: Float): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        val s = (value.coerceIn(-1f, 1f) * 32_767f).toInt().toShort()
        repeat(frames) {
            repeat(channels) { buffer.putShort(s) }
        }
        buffer.flip()
        return buffer
    }

    /** 把输出按帧摊平成单声道（左右取平均）。 */
    private fun drain(processor: FoliaDspAudioProcessor): FloatArray {
        val out = processor.output
        val frames = out.remaining() / (channels * 2)
        val result = FloatArray(frames)
        for (i in 0 until frames) {
            var sum = 0f
            repeat(channels) { sum += out.short / 32_768f }
            result[i] = sum / channels
        }
        return result
    }

    @Test
    fun `无过渡时逐字节直通`() {
        val processor = newProcessor()
        val input = pcm(0.25f, -0.25f, 0.5f)
        processor.queueInput(input)
        val out = drain(processor)
        assertEquals(3, out.size)
        assertEquals(0.25f, out[0], 0.001f)
        assertEquals(-0.25f, out[1], 0.001f)
        assertEquals(0.5f, out[2], 0.001f)
    }

    @Test
    fun `淡出增益会乘到直通样本上`() {
        val processor = newProcessor()
        processor.setFadeGain(0.5f)
        processor.queueInput(pcm(0.4f, 0.4f, 0.4f))
        val out = drain(processor)
        out.forEach { assertEquals(0.2f, it, 0.002f) }
    }

    @Test
    fun `淡出为零时彻底静音`() {
        val processor = newProcessor()
        processor.setFadeGain(0f)
        processor.queueInput(pcm(0.8f, 0.8f))
        val out = drain(processor)
        out.forEach { assertEquals(0f, it, 0.0005f) }
    }

    /**
     * 起播不炸音的验收。
     *
     * 旧实现在 `playWhenReady = true` 之后才异步把增益拉到 0，音频线程会在归零前
     * 吐出一整块满音量——听感就是「点播放先炸一下」。现在的契约是：`holdSilence()`
     * 之后的**第一帧**必须已经是 0，并且当块内就开始按斜坡上升。
     */
    @Test
    fun `起播压静音后第一帧不炸音`() {
        val processor = newProcessor()
        // 先跑一块，让增益稳定在 1（模拟正在播放的旧曲）。
        processor.queueInput(pcm(*FloatArray(512) { 0.8f }))
        drain(processor)

        processor.holdSilence()
        processor.setFadeGain(1f, 200)
        val frames = 4_800 // 100 ms
        processor.queueInput(pcm(*FloatArray(frames) { 0.8f }))
        val out = drain(processor)

        assertEquals("第一帧必须是静音", 0f, out[0], 0.002f)
        // 200 ms 的淡入，走到 100 ms 时应约在 0.4（振幅 0.8 × 0.5）。
        assertEquals("半程应到一半音量", 0.4f, out[frames - 1], 0.06f)
        assertTrue("应单调上升", out[frames - 1] > out[frames / 2])
    }

    /**
     * 线性斜坡要比旧的 8 ms 指数逼近更「到位」。
     *
     * 指数逼近每块只走 63%，16 ms 一次的交叉淡化永远差一点点，新曲听感上迟迟
     * 出不来。线性斜坡应在给定帧数内精确落在目标上，且没有残余误差。
     */
    @Test
    fun `增益目标在下一块内精确到达`() {
        val processor = newProcessor()
        processor.queueInput(pcm(*FloatArray(64) { 1f }))
        drain(processor)

        processor.setFadeGain(0.25f, 10) // 10 ms = 480 帧
        val frames = 512
        processor.queueInput(pcm(*FloatArray(frames) { 1f }))
        val out = drain(processor)

        assertTrue("起手应仍接近原音量", out[0] > 0.95f)
        assertEquals("480 帧后应精确停在 0.25", 0.25f, out[frames - 1], 0.01f)
    }
}
