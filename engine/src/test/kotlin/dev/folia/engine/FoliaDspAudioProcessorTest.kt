package dev.folia.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import dev.folia.domain.model.FilterKind
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DSP 过渡路径的算术验收。
 *
 * 为什么值得单独测：`fade` 与回声的先后顺序被改过一次——延迟线必须写入
 * **未淡出**的干声，否则湿声会跟着干声一起归零，「回声推远」就变成了普通淡出。
 * 这个顺序在真机上只能靠听，出问题时又很难定位，所以在 JVM 上用一段脉冲
 * 直接把「干声衰减」和「回声出现在第几帧」量出来。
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

    @Test
    fun `回声在延迟之后出现且幅度等于湿声比例`() {
        val processor = newProcessor()
        // 10 ms ≈ 480 帧；反馈 0，只测一次反射。
        processor.setEcho(enabled = true, delayMs = 10f, feedback = 0f)
        processor.setEchoWet(0.5f)
        processor.setFadeGain(1f)

        val frames = 700
        val values = FloatArray(frames)
        values[0] = 0.5f
        processor.queueInput(pcm(*values))
        val out = drain(processor)

        // 干声：第 0 帧原样 0.5。
        assertEquals(0.5f, out[0], 0.005f)
        // 湿声：第 480 帧应是 0.5 × 0.5 = 0.25，且之前那一段必须是安静的
        // （否则说明延迟读取用错了索引，变成了「同一帧立刻反射」）。
        assertEquals(0.25f, out[480], 0.01f)
        assertTrue("延迟前不应有回声", abs(out[240]) < 0.005f)
        assertEquals("回声只反射一次", 0f, out[481], 0.005f)
    }

    @Test
    fun `回声写的是未淡出的干声`() {
        val processor = newProcessor()
        processor.setEcho(enabled = true, delayMs = 10f, feedback = 0f)
        processor.setEchoWet(0.5f)
        // 旧曲在淡出：干声被压到 0，但延迟线里应该还留着满幅内容。
        processor.setFadeGain(0f)

        val frames = 700
        val values = FloatArray(frames)
        values[0] = 0.5f
        processor.queueInput(pcm(*values))
        val out = drain(processor)

        assertEquals("干声应被淡出归零", 0f, out[0], 0.005f)
        assertEquals("回声应仍是满幅的一半", 0.25f, out[480], 0.01f)
    }

    @Test
    fun `反馈会让回声逐次衰减`() {
        val processor = newProcessor()
        processor.setEcho(enabled = true, delayMs = 5f, feedback = 0.5f) // 240 帧
        // 湿声上限是 0.6（再高会把新曲也糊掉），所以第一次反射是 0.4 × 0.6。
        processor.setEchoWet(0.6f)
        processor.setFadeGain(1f)

        val frames = 1_200
        val values = FloatArray(frames)
        values[0] = 0.4f
        processor.queueInput(pcm(*values))
        val out = drain(processor)

        // 第一次反射 0.24，之后每次乘反馈 0.5。
        assertEquals(0.24f, out[240], 0.01f)
        assertEquals(0.12f, out[480], 0.01f)
        assertEquals(0.06f, out[720], 0.01f)
    }

    @Test
    fun `关闭回声后不再有湿声`() {
        val processor = newProcessor()
        processor.setEcho(enabled = true, delayMs = 10f, feedback = 0f)
        processor.setEchoWet(0.5f)
        processor.queueInput(pcm(*FloatArray(700) { 0f }))
        drain(processor)

        processor.setEcho(enabled = false, delayMs = 0f, feedback = 0f)
        processor.setFadeGain(1f)
        val values = FloatArray(700)
        values[0] = 0.5f
        processor.queueInput(pcm(*values))
        val out = drain(processor)
        // 关掉之后连延迟线也不再被读取：第 480 帧必须是安静的。
        assertEquals(0f, out[480], 0.005f)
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

    /**
     * 关闭过渡滤波必须是「扫回全开」，不能瞬间旁路。
     *
     * 真机上过渡收尾时若把低通直接摘掉，被压到 800 Hz 的那一路会在一帧之内
     * 恢复全部高频——听感就是「声音突然暴涨」。这里用 4 kHz 正弦量出三段：
     * 滤波中（很闷）、刚关闭的第一块（应已抬起来但还没到干声）、几块之后（全开）。
     */
    @Test
    fun `关闭过渡滤波时截止频率逐块扫回而不是瞬切`() {
        val processor = newProcessor()
        // 先用一段静音把增益稳到 1，避免淡入斜坡干扰 RMS。
        processor.queueInput(pcm(*FloatArray(64) { 0f }))
        drain(processor)

        processor.setTransitionFilter(FilterKind.LOW_PASS, 800f)
        processor.queueInput(sine(4_000f, 8_192))
        val filtered = rms(drain(processor))

        processor.setTransitionFilter(FilterKind.NONE, 0f)
        processor.queueInput(sine(4_000f, 8_192))
        val firstChunk = rms(drain(processor))

        repeat(5) {
            processor.queueInput(sine(4_000f, 8_192))
            drain(processor)
        }
        processor.queueInput(sine(4_000f, 8_192))
        val settled = rms(drain(processor))

        assertTrue("滤波中应明显被压低：$filtered", filtered < 0.12f)
        assertTrue("关闭后的第一块应仍在恢复中：$firstChunk", firstChunk > filtered)
        assertTrue("但不该一步到位：$firstChunk vs 干声 $settled", firstChunk < settled * 0.92f)
        assertTrue("几块之后应基本全开：$settled", settled > 0.30f)
    }

    private fun sine(hz: Float, frames: Int, amp: Float = 0.5f): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val v = amp * kotlin.math.sin(2.0 * Math.PI * hz * i / sampleRate)
            val s = (v.coerceIn(-1.0, 1.0) * 32_767.0).toInt().toShort()
            repeat(channels) { buffer.putShort(s) }
        }
        buffer.flip()
        return buffer
    }

    private fun rms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (v in samples) sum += v.toDouble() * v
        return kotlin.math.sqrt(sum / samples.size).toFloat()
    }
}
