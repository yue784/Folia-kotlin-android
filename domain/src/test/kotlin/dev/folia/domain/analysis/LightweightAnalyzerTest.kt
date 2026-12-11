package dev.folia.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * 轻量分析的验收：用**合成信号**验证每条特征有没有落在正确的位置。
 *
 * 合成而不是拿真歌做基线，是因为断言的语义要明确——「120 BPM 的节拍必须测出 120」，
 * 而不是「和某次跑出来的数字一样」。后者会把 bug 固化成基线。
 */
class LightweightAnalyzerTest {

    private val sampleRate = 44_100

    /** 每拍一个宽带短脉冲：模拟鼓点（低频正弦无法通过高通，不能用来测起音）。 */
    private fun clickTrack(bpm: Double, seconds: Double, amplitude: Float = 0.8f): FloatArray {
        val total = (seconds * sampleRate).toInt()
        val out = FloatArray(total)
        val random = Random(7)
        val period = 60.0 / bpm
        val clickLength = (0.02 * sampleRate).toInt()
        val decay = 0.004 * sampleRate
        var beatTime = 0.0
        while (beatTime < seconds) {
            val start = (beatTime * sampleRate).toInt()
            for (i in 0 until clickLength) {
                val index = start + i
                if (index >= total) break
                val envelope = exp(-i / decay).toFloat()
                out[index] += (random.nextFloat() * 2f - 1f) * envelope * amplitude
            }
            beatTime += period
        }
        return out
    }

    private fun sine(freq: Double, seconds: Double, amplitude: Float): FloatArray {
        val total = (seconds * sampleRate).toInt()
        return FloatArray(total) { i ->
            (sin(2.0 * PI * freq * i / sampleRate) * amplitude).toFloat()
        }
    }

    @Test
    fun `120 BPM 的节拍被测成 120`() {
        val pcm = clickTrack(bpm = 120.0, seconds = 12.0)

        val result = LightweightAnalyzer.analyze(pcm, sampleRate, durationMs = 12_000L)

        assertEquals(AnalysisStatus.COMPLETED, result.dsp.status)
        assertEquals(120f, result.dsp.bpm, 3f)
    }

    @Test
    fun `拍网格覆盖整曲且间隔等于拍长`() {
        val pcm = clickTrack(bpm = 100.0, seconds = 12.0)

        val result = LightweightAnalyzer.analyze(pcm, sampleRate, durationMs = 12_000L)

        val beats = result.dsp.beatGridMs
        assertTrue("拍点太少：${beats.size}", beats.size >= 18)
        // 100 BPM → 每拍 600 ms
        for (i in 1 until beats.size) {
            assertEquals(600f, (beats[i] - beats[i - 1]).toFloat(), 12f)
        }
        assertTrue("拍点超出曲长", beats.last() <= 12_000L)
        assertTrue("首拍不应该太晚", beats.first() <= 600L)
    }

    @Test
    fun `重拍是拍网格的子集且每四拍一个`() {
        val pcm = clickTrack(bpm = 128.0, seconds = 16.0)

        val result = LightweightAnalyzer.analyze(pcm, sampleRate, durationMs = 16_000L)

        val beats = result.dsp.beatGridMs.toSet()
        val downbeats = result.dsp.downbeatsMs
        assertTrue("没有重拍", downbeats.isNotEmpty())
        assertTrue("重拍不在拍网格里", downbeats.all { it in beats })
        // 每 4 拍一个：数量应该约等于拍数 / 4
        assertTrue(
            "重拍数量异常：${downbeats.size} / 拍数 ${beats.size}",
            downbeats.size in (beats.size / 4 - 1)..(beats.size / 4 + 1),
        )
    }

    @Test
    fun `静音得到无 BPM 的完成态而不是失败`() {
        // 「分析过了，但没测出拍」是确定结论，不能让它被反复重试。
        val silence = FloatArray(sampleRate * 5)

        val result = LightweightAnalyzer.analyze(silence, sampleRate, durationMs = 5_000L)

        assertEquals(AnalysisStatus.COMPLETED, result.dsp.status)
        assertEquals(0f, result.dsp.bpm, 0f)
        assertTrue(result.dsp.beatGridMs.isEmpty())
        assertTrue(result.vad.vocalActiveRanges.isEmpty())
    }

    @Test
    fun `过短的样本直接判失败`() {
        val tiny = FloatArray(64) { 0.1f }

        val result = LightweightAnalyzer.analyze(tiny, sampleRate, durationMs = 1L)

        assertEquals(AnalysisStatus.FAILED, result.dsp.status)
        assertEquals(AnalysisStatus.FAILED, result.vad.status)
    }

    @Test
    fun `人声段只覆盖有声的那一半`() {
        // 前 4 秒 1 kHz 正弦（人声频带中心），后 4 秒静音。
        val voiced = sine(1_000.0, 4.0, 0.3f)
        val pcm = voiced + FloatArray(sampleRate * 4)

        val result = LightweightAnalyzer.analyze(pcm, sampleRate, durationMs = 8_000L)

        val ranges = result.vad.vocalActiveRanges
        assertTrue("没有检测到人声段", ranges.isNotEmpty())
        val covered = ranges.first()
        assertTrue("人声段起点太晚：${covered.startMs}", covered.startMs < 500)
        assertTrue("人声段终点越界：${covered.endMs}", covered.endMs in 3_500..4_800)
    }

    @Test
    fun `流式喂入与一次性分析结果一致`() {
        val pcm = clickTrack(bpm = 140.0, seconds = 10.0)
        val oneShot = LightweightAnalyzer.analyze(pcm, sampleRate, durationMs = 10_000L)

        val streaming = LightweightAnalyzer(sampleRate)
        var offset = 0
        // 故意用不规则块长：解码器给的 buffer 就是这个样子。
        val chunkSizes = intArrayOf(1000, 4001, 777, 8192, 333)
        var chunkIndex = 0
        while (offset < pcm.size) {
            val size = minOf(chunkSizes[chunkIndex % chunkSizes.size], pcm.size - offset)
            streaming.accept(pcm, offset, size)
            offset += size
            chunkIndex++
        }
        val streamed = streaming.finish(10_000L)

        assertEquals(oneShot.dsp.bpm, streamed.dsp.bpm, 0.01f)
        assertEquals(oneShot.dsp.beatGridMs.size, streamed.dsp.beatGridMs.size)
    }

    @Test
    fun `结束可以重复调用`() {
        val analyzer = LightweightAnalyzer(sampleRate)
        analyzer.accept(clickTrack(bpm = 120.0, seconds = 4.0))

        val first = analyzer.finish(4_000L)
        val second = analyzer.finish(4_000L)

        assertEquals(first.dsp.bpm, second.dsp.bpm, 0f)
        assertEquals(first.dsp.beatGridMs.size, second.dsp.beatGridMs.size)
    }

    @Test
    fun `响的信号得到负的 replay gain`() {
        // 满幅正弦 ≈ 0 dBFS，远高于 -14 LUFS 目标，修正必须是负的（要压下来）。
        val loud = sine(440.0, 6.0, 0.95f)

        val result = LightweightAnalyzer.analyze(loud, sampleRate, durationMs = 6_000L)

        assertTrue("响度没测出来", result.dsp.integratedLufs > -30f)
        assertTrue("增益方向反了：${result.dsp.replayGainDb}", result.dsp.replayGainDb < 0f)
    }

    @Test
    fun `安静的信号得到正的 replay gain`() {
        val quiet = sine(440.0, 6.0, 0.01f)

        val result = LightweightAnalyzer.analyze(quiet, sampleRate, durationMs = 6_000L)

        assertTrue("增益方向反了：${result.dsp.replayGainDb}", result.dsp.replayGainDb > 0f)
    }
}
