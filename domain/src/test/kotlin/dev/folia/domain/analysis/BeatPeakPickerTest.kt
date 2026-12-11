package dev.folia.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [BeatPeakPicker] 纯函数验证：峰值、拍号、吸附、拼接、置信度。 */
class BeatPeakPickerTest {

    private fun logitsAt(peaks: List<Int>, size: Int, peakValue: Float = 3f, floor: Float = -2f): FloatArray {
        val a = FloatArray(size) { floor }
        peaks.forEach { a[it] = peakValue }
        return a
    }

    @Test
    fun `峰值拾取_120BPM每25帧一拍`() {
        val peaks = listOf(0, 25, 50, 75, 100, 125, 150, 175)
        val picked = BeatPeakPicker.pickPeaks(logitsAt(peaks, 200))
        assertEquals(peaks, picked)
    }

    @Test
    fun `峰值拾取_过滤弱峰与合并抖动`() {
        // 强峰在 10,40,70；20 是负 logit；41 是同一次击打的抖动（相邻）
        val a = FloatArray(100) { -1f }
        a[10] = 3f; a[40] = 3f; a[41] = 2.9f; a[70] = 3f
        val picked = BeatPeakPicker.pickPeaks(a)
        assertEquals(listOf(10, 40, 70), picked)
    }

    @Test
    fun `帧到毫秒_20ms`() {
        assertEquals(0L, BeatPeakPicker.frameToMs(0))
        assertEquals(500L, BeatPeakPicker.frameToMs(25))
        assertEquals(1000L, BeatPeakPicker.frameToMs(50))
    }

    @Test
    fun `吸附重拍到最近拍点`() {
        val beats = listOf(0L, 500L, 1000L, 1500L, 2000L)
        // downbeat 有 5ms 误差，应吸到 0 和 2000
        val snapped = BeatPeakPicker.snapDownbeats(listOf(5L, 2003L), beats)
        assertEquals(listOf(0L, 2000L), snapped)
    }

    @Test
    fun `吸附_超出半拍的误检丢弃`() {
        val beats = listOf(0L, 500L, 1000L, 1500L, 2000L)
        // 260ms 远离任何拍点（最近 250ms 差 10ms 在内；这里用 130 帧=2600ms 超出整首范围）
        val snapped = BeatPeakPicker.snapDownbeats(listOf(2600L), beats)
        assertTrue(snapped.isEmpty())
    }

    @Test
    fun `拍号推断_4分之4`() {
        val beats = (0..16).map { it * 500L }
        val downs = listOf(0L, 2000L, 4000L, 6000L, 8000L)  // 每 4 拍
        assertEquals(4, BeatPeakPicker.inferMeter(beats, downs))
    }

    @Test
    fun `拍号推断_3分之4`() {
        val beats = (0..18).map { it * 500L }
        val downs = listOf(0L, 1500L, 3000L, 4500L, 6000L, 7500L)  // 每 3 拍
        assertEquals(3, BeatPeakPicker.inferMeter(beats, downs))
    }

    @Test
    fun `拍号推断_数据不足返回未知`() {
        assertEquals(0, BeatPeakPicker.inferMeter(listOf(0L, 500L), listOf(0L)))
    }

    @Test
    fun `置信度_规整网格接近1`() {
        val beats = (0..60).map { it * 500L }
        val c = BeatPeakPicker.confidence(beats)
        assertTrue("规整网格置信度应高，实际 $c", c > 0.9f)
    }

    @Test
    fun `置信度_稀疏网格为0`() {
        assertEquals(0f, BeatPeakPicker.confidence(listOf(0L, 500L, 1000L)), 0f)
    }

    @Test
    fun `分窗拼接_去重不漏`() {
        // 两窗，每窗 1500 帧，重叠 12 帧；窗1 峰值在 25/50，窗2 峰值在 25(=整首 1513)
        val w1 = listOf(25, 50)
        val w2 = listOf(25, 50)
        val joined = BeatPeakPicker.joinWindows(listOf(w1, w2), listOf(0, 1488), overlapFrames = 12)
        // 窗1: 500ms,1000ms; 窗2 第25帧 → 1488+25=1513帧 → 30260ms, 第50帧 → 30760ms
        assertEquals(listOf(500L, 1000L, 30260L, 30760L), joined)
    }
}
