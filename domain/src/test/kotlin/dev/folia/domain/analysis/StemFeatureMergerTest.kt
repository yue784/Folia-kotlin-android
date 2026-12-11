package dev.folia.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跨段合并的正确性。
 *
 * 这里测的是「重叠区不许重复计数」——SCNet 的段重叠 8.25 秒，
 * 同一个鼓击会被相邻好几段各检出一次。合并写错的表现是歌词特效连抖三下，
 * 而这种错误在音频分析结果里看不出来（时间戳都合理，只是多了几倍）。
 */
class StemFeatureMergerTest {

    private val sampleRate = 44100
    private val framesPerSegment = 4
    private val merger = StemFeatureMerger(
        sampleRate = sampleRate,
        framesPerSegment = framesPerSegment,
    )

    private fun segment(
        onsets: List<StemFeatureExtractor.Onset> = emptyList(),
        vocal: FloatArray = FloatArray(framesPerSegment),
        bass: FloatArray = FloatArray(framesPerSegment),
    ) = StemFeatureExtractor.Segment(onsets, vocal, bass)

    private fun placement(startMs: Long, seg: StemFeatureExtractor.Segment) =
        StemFeatureMerger.Placement(startMs * sampleRate / 1000, seg)

    @Test
    fun `重叠区同一鼓击只保留一个`() {
        val first = segment(onsets = listOf(StemFeatureExtractor.Onset(2000, 0.5f)))
        // 第二段从 2000 ms 开始，同一击打落在段内 10 ms 处 → 绝对时间 2010 ms
        val second = segment(onsets = listOf(StemFeatureExtractor.Onset(10, 0.9f)))

        val merged = merger.merge(
            listOf(placement(0, first), placement(2000, second)),
            durationMs = 5000,
        )

        assertEquals("应只保留一个鼓点", 1, merged.drumHits.size)
        assertEquals(2000L, merged.drumHits[0].tMs)
        assertEquals("强度取两者较大的", 0.9f, merged.drumHits[0].strength, 1e-6f)
    }

    @Test
    fun `间隔超过阈值的两点都保留`() {
        val seg = segment(
            onsets = listOf(
                StemFeatureExtractor.Onset(100, 0.5f),
                StemFeatureExtractor.Onset(400, 0.5f),
            ),
        )

        val merged = merger.merge(listOf(placement(0, seg)), durationMs = 5000)

        assertEquals(2, merged.drumHits.size)
    }

    @Test
    fun `人声能量在重叠区取平均而不是相加`() {
        val loud = segment(vocal = FloatArray(framesPerSegment) { 1f })
        val silent = segment(vocal = FloatArray(framesPerSegment) { 0f })

        val merged = merger.merge(
            listOf(placement(0, loud), placement(500, silent)),
            durationMs = 3000,
        )

        assertEquals("时长 3 秒应有 3 个点", 3, merged.vocalEnergyCurve.size)
        // 第 0 秒同时被两段覆盖：4 个 1 和 4 个 0 → 0.5
        assertEquals(0.5f, merged.vocalEnergyCurve[0], 1e-4f)
        // 第 1 秒只有第二段（静音）
        assertEquals(0f, merged.vocalEnergyCurve[1], 1e-4f)
    }

    @Test
    fun `没有分段时返回全零曲线`() {
        val merged = merger.merge(emptyList(), durationMs = 2500)
        assertEquals(3, merged.vocalEnergyCurve.size)
        assertTrue(merged.vocalEnergyCurve.all { it == 0f })
        assertTrue(merged.drumHits.isEmpty())
        assertEquals(false, merged.bassActive)
    }

    @Test
    fun `持续低频才判贝斯活跃`() {
        // 每一帧都有相近的低频能量 → 中位数接近峰值
        val steady = segment(bass = FloatArray(framesPerSegment) { 1f })
        val active = merger.merge(listOf(placement(0, steady)), durationMs = 1000)
        assertTrue("持续低频应判为有贝斯", active.bassActive)
    }

    @Test
    fun `偶发的低频尖峰不算贝斯`() {
        // 只有一帧很响，其余为零 → 中位数是 0
        val spike = segment(bass = floatArrayOf(0f, 0f, 10f, 0f))
        val inactive = merger.merge(listOf(placement(0, spike)), durationMs = 1000)
        assertEquals("偶发尖峰不应判为有贝斯", false, inactive.bassActive)
    }
}
