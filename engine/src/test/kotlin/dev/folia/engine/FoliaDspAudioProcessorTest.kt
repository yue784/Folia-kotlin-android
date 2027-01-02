package dev.folia.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import dev.folia.domain.tone.ToneConstants
import dev.folia.domain.tone.ToneLimits
import dev.folia.domain.model.Prescription
import dev.folia.domain.tone.EqResponse
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DSP 过渡路径与十段均衡 / 效果链 / 母带的算术验收。
 */
@androidx.media3.common.util.UnstableApi
class FoliaDspAudioProcessorTest {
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

    // ---- 十段均衡 / 效果链 / 母带 ----

    private fun pcmStereoConstant(frames: Int, left: Float, right: Float): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        val l = (left.coerceIn(-1f, 1f) * 32_767f).toInt().toShort()
        val r = (right.coerceIn(-1f, 1f) * 32_767f).toInt().toShort()
        repeat(frames) {
            buffer.putShort(l)
            buffer.putShort(r)
        }
        buffer.flip()
        return buffer
    }

    private fun sineFrames(frames: Int, freq: Double, amplitude: Float): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val v = (sin(2.0 * PI * freq * i / sampleRate) * amplitude).toFloat()
            val s = (v.coerceIn(-1f, 1f) * 32_767f).toInt().toShort()
            repeat(channels) { buffer.putShort(s) }
        }
        buffer.flip()
        return buffer
    }

    private fun drainChannels(processor: FoliaDspAudioProcessor): Pair<FloatArray, FloatArray> {
        val out = processor.output
        val frames = out.remaining() / (channels * 2)
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        for (i in 0 until frames) {
            left[i] = out.short / 32_768f
            right[i] = out.short / 32_768f
        }
        return left to right
    }

    private fun rms(values: FloatArray, from: Int, to: Int = values.size): Double {
        var sum = 0.0
        for (i in from until to) sum += values[i].toDouble() * values[i]
        return sqrt(sum / (to - from))
    }

    private fun expectedGain(prescription: Prescription, freq: Double): Float =
        10.0.pow(EqResponse.magnitudeDb(prescription, freq) / 20.0).toFloat()

    /** 用一段正弦测实际线性增益：取后半段稳态 RMS 与输入 RMS 的比值。 */
    private fun measureGain(prescription: Prescription, freq: Double, amplitude: Float = 0.15f): Float {
        val processor = newProcessor()
        processor.setPrescription(prescription)
        val frames = 4_800
        processor.queueInput(sineFrames(frames, freq, amplitude))
        val out = drain(processor)
        val inputRms = (amplitude / sqrt(2.0)) * (32_767f / 32_768f)
        return (rms(out, frames - 2_400) / inputRms).toFloat()
    }

    private fun assertGainMatchesCurve(prescription: Prescription, freq: Double) {
        val expected = expectedGain(prescription, freq)
        val measured = measureGain(prescription, freq)
        assertEquals(
            "频率 ${freq}Hz 的引擎增益应等于曲线",
            expected,
            measured,
            maxOf(0.02f, expected * 0.05f),
        )
    }

    @Test
    fun `总开关关闭时不处理湿声链逐样本直通`() {
        val processor = newProcessor()
        processor.setPrescription(
            Prescription(
                enabled = false,
                gains = List(ToneLimits.EQ_BANDS) { 12f },
                master = Prescription.Master(preampDb = 12f),
            ),
        )
        processor.queueInput(pcmStereoConstant(128, 0.25f, -0.25f))
        val (left, right) = drainChannels(processor)
        assertEquals(0.25f, left.last(), 0.001f)
        assertEquals(-0.25f, right.last(), 0.001f)
    }

    @Test
    fun `前级与 ReplayGain 相加后缩放样本`() {
        val processor = newProcessor()
        processor.setPrescription(
            Prescription(
                enabled = true,
                master = Prescription.Master(preampDb = 3f),
                replayGainDb = 3f,
            ),
        )
        processor.queueInput(pcmFrames(4_800, 0.25f))
        val out = drain(processor)
        val gain = 10.0.pow(6.0 / 20.0).toFloat()
        assertEquals(0.25f * gain, out.last(), 0.004f)
    }

    @Test
    fun `十段推子的引擎响应与频响曲线一致`() {
        ToneConstants.EQ_FREQUENCIES_HZ.forEachIndexed { index, freq ->
            if (freq > 10_000.0) return@forEachIndexed
            val gains = MutableList(ToneLimits.EQ_BANDS) { 0f }
            gains[index] = if (index % 2 == 0) 6f else -6f
            assertGainMatchesCurve(Prescription(enabled = true, gains = gains), freq)
        }
    }

    @Test
    fun `高通与低通按截止频率滚降且与曲线一致`() {
        val hp = Prescription(enabled = true, effects = Prescription.Effects(highpassHz = 420f))
        assertGainMatchesCurve(hp, 1000.0)
        assertTrue("100 Hz 应被明显衰减", measureGain(hp, 100.0) < 0.2f)

        val lp = Prescription(enabled = true, effects = Prescription.Effects(lowpassHz = 3800f))
        assertGainMatchesCurve(lp, 1000.0)
        assertTrue("12 kHz 应被明显衰减", measureGain(lp, 12_000.0) < 0.08f)
    }

    @Test
    fun `清晰度与响度补偿的引擎响应与曲线一致`() {
        val clarity = Prescription(enabled = true, master = Prescription.Master(clarity = 1f))
        assertGainMatchesCurve(clarity, 3000.0)
        assertEquals(1f, measureGain(clarity, 100.0), 0.05f)

        val loudness = Prescription(enabled = true, master = Prescription.Master(loudness = 1f))
        assertGainMatchesCurve(loudness, 60.0)
        assertGainMatchesCurve(loudness, 16_000.0)
    }

    @Test
    fun `立体声宽度按 M S 定义变换左右声道`() {
        val mono = newProcessor()
        mono.setPrescription(Prescription(enabled = true, effects = Prescription.Effects(width = 0f)))
        mono.queueInput(pcmStereoConstant(128, 0.4f, 0.2f))
        val (ml, mr) = drainChannels(mono)
        assertEquals(0.3f, ml.last(), 0.003f)
        assertEquals(0.3f, mr.last(), 0.003f)

        val wide = newProcessor()
        wide.setPrescription(Prescription(enabled = true, effects = Prescription.Effects(width = 2f)))
        wide.queueInput(pcmStereoConstant(128, 0.4f, 0.2f))
        val (wl, wr) = drainChannels(wide)
        assertEquals(0.5f, wl.last(), 0.003f)
        assertEquals(0.1f, wr.last(), 0.003f)
    }

    @Test
    fun `交叉馈送与左右平衡按定义变换`() {
        val crossfeed = newProcessor()
        crossfeed.setPrescription(Prescription(enabled = true, master = Prescription.Master(crossfeed = 1f)))
        crossfeed.queueInput(pcmStereoConstant(128, 0.4f, 0f))
        val (cl, cr) = drainChannels(crossfeed)
        // a=0.5，mono=(0.4+0)/4=0.1 → L=0.3，R=0.1
        assertEquals(0.3f, cl.last(), 0.003f)
        assertEquals(0.1f, cr.last(), 0.003f)

        val balance = newProcessor()
        balance.setPrescription(Prescription(enabled = true, master = Prescription.Master(balance = 0.5f)))
        balance.queueInput(pcmStereoConstant(128, 0.4f, 0.4f))
        val (bl, br) = drainChannels(balance)
        assertEquals(0.2f, bl.last(), 0.003f)
        assertEquals(0.4f, br.last(), 0.003f)
    }

    @Test
    fun `动态冲击压缩大信号并叠加补偿增益`() {
        val p = Prescription(enabled = true, effects = Prescription.Effects(punch = 1f))
        val processor = newProcessor()
        processor.setPrescription(p)
        processor.queueInput(pcmFrames(4_096, 0.5f))
        val loud = drain(processor)
        // 上游公式：-32 dB 阈值、8:1、+3 dB 补偿，0.5 输入稳态约 0.052
        assertTrue("大信号应被压缩", loud.last() < 0.55f)
        assertTrue("压缩应生效", loud.last() > 0.04f)

        val quiet = newProcessor()
        quiet.setPrescription(p)
        quiet.queueInput(pcmFrames(4_096, 0.02f))
        // -34 dBFS 低于 -32 dBFS 阈值：仅有 +3 dB 补偿
        assertEquals(0.02f * 10.0.pow(3.0 / 20.0).toFloat(), drain(quiet).last(), 0.002f)
    }

    @Test
    fun `限幅器把超过阈值的峰值压回阈值`() {
        val p = Prescription(enabled = true, master = Prescription.Master(limiterThresholdDb = -6f))
        val processor = newProcessor()
        processor.setPrescription(p)
        processor.queueInput(pcmFrames(512, 0.8f))
        val out = drain(processor)
        val threshold = 10.0.pow(-6.0 / 20.0).toFloat()
        assertEquals(threshold, out.last(), 0.005f)
        assertTrue("第一帧应还在衰减过程中", out[0] > out.last())

        val bypass = newProcessor()
        bypass.setPrescription(p.copy(master = p.master.copy(limiterThresholdDb = 0f)))
        bypass.queueInput(pcmFrames(512, 0.8f))
        assertEquals(0.8f, drain(bypass).last(), 0.002f)
    }

    @Test
    fun `输出上限对峰值做绝对钳位`() {
        val p = Prescription(enabled = true, master = Prescription.Master(outputCeilingDb = -6f))
        val processor = newProcessor()
        processor.setPrescription(p)
        processor.queueInput(pcmStereoConstant(256, 0.9f, -0.9f))
        val (left, right) = drainChannels(processor)
        val ceiling = 10.0.pow(-6.0 / 20.0).toFloat()
        assertEquals(ceiling, left.last(), 0.004f)
        assertEquals(-ceiling, right.last(), 0.004f)
        left.forEach { assertTrue(abs(it) <= ceiling + 0.004f) }
        right.forEach { assertTrue(abs(it) <= ceiling + 0.004f) }
    }

    @Test
    fun `抖动只在开启时注入极微弱的 16 位噪声`() {
        val off = newProcessor()
        off.setPrescription(Prescription(enabled = true))
        off.queueInput(pcmFrames(256, 0f))
        drain(off).forEach { assertEquals(0f, it, 1e-6f) }

        val on = newProcessor()
        on.setPrescription(Prescription(enabled = true, master = Prescription.Master(dither = 1f)))
        on.queueInput(pcmFrames(512, 0f))
        val out = drain(on)
        assertTrue("开启抖动后应有微弱噪声", out.any { abs(it) > 0f })
        out.forEach { assertTrue("噪声幅度必须很小", abs(it) <= 3f / 32_768f) }
    }

    @Test
    fun `参数变化走平滑过渡而不是瞬间跳变`() {
        val processor = newProcessor()
        processor.queueInput(pcmFrames(64, 0.25f))
        drain(processor)

        processor.setPrescription(
            Prescription(enabled = true, master = Prescription.Master(preampDb = 6f)),
        )
        processor.queueInput(pcmFrames(4_800, 0.25f))
        val out = drain(processor)
        val target = 0.25f * 10.0.pow(6.0 / 20.0).toFloat()
        assertTrue("起始样本应接近旧音量而不是瞬间跳到目标", out[0] in 0.23f..0.30f)
        assertEquals("100ms 后应到达目标", target, out.last(), 0.01f)
    }

    @Test
    fun `切换总开关时用干湿混合斜坡避免咔哒声`() {
        val processor = newProcessor()
        val wet = Prescription(enabled = true, master = Prescription.Master(preampDb = 6f))
        processor.setPrescription(wet)
        processor.queueInput(pcmFrames(4_800, 0.25f))
        drain(processor)

        processor.setPrescription(wet.copy(enabled = false))
        processor.queueInput(pcmFrames(4_800, 0.25f))
        val out = drain(processor)
        assertTrue("切换第一帧不应直接跳回干声", out[0] > 0.40f)
        assertEquals("过渡结束后回到干声", 0.25f, out.last(), 0.01f)
    }
}
}
