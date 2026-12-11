package dev.folia.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 静音边界检测的验收：首尾定位、短静音不误判、异常数据保守回退。
 *
 * 统一用 hopMs = 10ms，帧数换算成毫秒一眼可见。有声帧用 0.5（≈ -6 dBFS），
 * 静音帧用 0f，阈值 0.004 把它们分得干干净净。
 */
class SilenceBoundaryTrackerTest {

    private fun tracker(hopMs: Float = 10f) = SilenceBoundaryTracker(hopMs)

    private fun SilenceBoundaryTracker.feed(active: Int, silent: Int) {
        repeat(active) { accept(0.5f) }
        repeat(silent) { accept(0f) }
    }

    @Test
    fun `all silence yields none`() {
        val t = tracker()
        repeat(500) { t.accept(0f) }
        val trim = t.finish(5_000L)
        assertFalse(trim.analyzed)
        assertEquals(SilenceTrim.NONE, trim)
    }

    @Test
    fun `head silence is measured`() {
        val t = tracker()
        t.feed(active = 0, silent = 200) // 2.0 s 静音
        t.feed(active = 800, silent = 0) // 8.0 s 有声
        val trim = t.finish(10_000L)
        assertTrue(trim.analyzed)
        assertEquals(2_000L, trim.headMs)
        assertEquals(0L, trim.tailMs)
    }

    @Test
    fun `tail silence is measured`() {
        val t = tracker()
        t.feed(active = 500, silent = 0) // 5.0 s 有声
        t.feed(active = 0, silent = 300) // 3.0 s 静音
        val trim = t.finish(8_000L)
        assertTrue(trim.analyzed)
        assertEquals(0L, trim.headMs)
        assertEquals(3_000L, trim.tailMs)
    }

    @Test
    fun `both ends are trimmed`() {
        val t = tracker()
        t.feed(active = 0, silent = 150)   // 1.5 s
        t.feed(active = 600, silent = 0)   // 1.5 s ~ 7.5 s
        t.feed(active = 0, silent = 250)   // 2.5 s
        val trim = t.finish(10_000L)
        assertEquals(1_500L, trim.headMs)
        assertEquals(2_500L, trim.tailMs)
    }

    @Test
    fun `short gaps in the middle do not split content`() {
        val t = tracker()
        t.feed(active = 0, silent = 100)  // 1.0 s 头部
        t.feed(active = 300, silent = 0)
        t.feed(active = 0, silent = 5)    // 50 ms 间隙，短于确认窗口
        t.feed(active = 300, silent = 0)
        t.feed(active = 0, silent = 100)  // 1.0 s 尾部
        val trim = t.finish(8_050L)
        assertEquals(1_000L, trim.headMs)
        assertEquals(1_000L, trim.tailMs)
    }

    @Test
    fun `single click is not treated as onset`() {
        val t = tracker()
        repeat(100) { t.accept(0f) }
        t.accept(0.9f) // 单帧咔哒，不足 80 ms
        repeat(100) { t.accept(0f) }
        assertFalse(t.finish(2_010L).analyzed)
    }

    @Test
    fun `suspiciously long trim is rejected`() {
        val t = tracker()
        t.feed(active = 0, silent = 400)  // 4.0 s
        t.feed(active = 50, silent = 0)   // 0.5 s 有效内容
        t.feed(active = 0, silent = 550)  // 5.5 s
        // 首尾合计 95%，有效内容只有 5%：判为不可信，不裁。
        assertFalse(t.finish(10_000L).analyzed)
    }

    @Test
    fun `has trim reflects analyzed and non zero`() {
        assertFalse(SilenceTrim.NONE.hasTrim)
        assertTrue(SilenceTrim(headMs = 1_200L, analyzed = true).hasTrim)
        // 测过但确实没有静音：analyzed=true、数值为 0，不应被当成「需要裁剪」。
        assertFalse(SilenceTrim(headMs = 0L, tailMs = 0L, analyzed = true).hasTrim)
    }
}
