package dev.folia.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 段落粗分的回归测试。
 *
 * 这里不测“能不能听出副歌”——那不可判定；测的是几个会直接毁掉视效的性质：
 *  - 安静前奏 + 响副歌必须切成两段，且副歌 level 更高（否则「副歌提亮」方向反了）；
 *  - 整首恒定的曲子不能被切成一堆碎段（否则亮度每几秒抖一次）；
 *  - 段必须首尾相接、覆盖全曲（否则播放到缝隙处亮度会掉回默认）；
 *  - 短曲 / 空输入不能崩。
 */
class SectionAnalyzerTest {

    private fun envelope(vararg levels: Float): FloatArray = levels

    /** 生成一段恒定 RMS 的包络。 */
    private fun block(value: Float, buckets: Int): FloatArray = FloatArray(buckets) { value }

    private fun concat(vararg parts: FloatArray): FloatArray {
        val size = parts.sumOf { it.size }
        val out = FloatArray(size)
        var at = 0
        parts.forEach { p ->
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }

    @Test
    fun `安静前奏与响副歌切成两段且方向正确`() {
        val env = concat(block(0.03f, 40), block(0.30f, 60))
        val total = env.size * SectionAnalyzer.BUCKET_MS
        val sections = SectionAnalyzer.analyze(env, totalMs = total)

        assertEquals("前奏与副歌应当是两段：$sections", 2, sections.size)
        assertTrue("第一段应比第二段暗", sections[0].level < sections[1].level)
        assertTrue("副歌应被标成高档", sections[1].tag == SectionTag.HIGH)
        assertEquals("第一段从 0 开始", 0L, sections[0].startMs)
        assertEquals("最后一段必须覆盖到结尾", total, sections.last().endMs)
    }

    @Test
    fun `恒定能量不会被切成碎段`() {
        // 加一点 ±1% 的抖动，模拟真实解码后的微小起伏：不该被当成段落边界。
        val env = FloatArray(200) { i -> 0.2f + if (i % 2 == 0) 0.002f else -0.002f }
        val sections = SectionAnalyzer.analyze(env)
        assertEquals("恒定的曲线只应有一段", 1, sections.size)
    }

    @Test
    fun `段首尾相接且覆盖全曲`() {
        val env = concat(block(0.05f, 30), block(0.25f, 50), block(0.08f, 30), block(0.35f, 40))
        val sections = SectionAnalyzer.analyze(env)
        assertTrue(sections.size >= 2)
        assertEquals(0L, sections.first().startMs)
        for (i in 0 until sections.size - 1) {
            assertEquals(
                "第 $i 段的结束必须等于第 ${i + 1} 段的开始",
                sections[i].endMs,
                sections[i + 1].startMs,
            )
        }
    }

    @Test
    fun `空输入与极短输入不崩`() {
        assertTrue(SectionAnalyzer.analyze(FloatArray(0)).isEmpty())
        val short = SectionAnalyzer.analyze(envelope(0.1f, 0.2f))
        assertEquals(1, short.size)
        assertEquals(0L, short[0].startMs)
    }

    @Test
    fun `包络收集器按桶长切分并带上余数`() {
        val sampleRate = 1000 // 1 kHz：1 个桶 = 500 样本
        val collector = EnergyEnvelopeCollector(sampleRate)
        // 1200 个样本 = 2 个整桶 + 200 的余数（最后一桶也应当保留）
        val samples = FloatArray(1200) { 0.5f }
        collector.accept(samples, 0, samples.size)
        val env = collector.finish()
        assertEquals(3, env.size)
        assertEquals(0.5f, env[0], 0.01f)
        assertEquals(0.5f, env[2], 0.01f)
    }

    @Test
    fun `level 是曲内归一化的相对值`() {
        // 整首很轻的曲子：响段也应当接近 1，而不是因为绝对值小就变暗。
        val quiet = concat(block(0.002f, 40), block(0.010f, 40))
        val sections = SectionAnalyzer.analyze(quiet)
        assertTrue(sections.size >= 2)
        assertTrue("响段应接近满档", sections.last().level > 0.8f)
        // 归一化不该引入 NaN（0 方差曲线的除零）。
        sections.forEach { assertTrue("level 不能是 NaN", !it.level.isNaN()) }
    }
}
