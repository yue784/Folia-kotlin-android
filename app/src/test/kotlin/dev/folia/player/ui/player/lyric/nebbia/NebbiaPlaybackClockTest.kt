package dev.folia.player.ui.player.lyric.nebbia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 雾笺写字时钟：必须逐帧平滑推进，否则「一笔一笔写」会退化成「整字直接出现」。
 *
 * 直接喂 snapshot.positionMs（几百毫秒一跳）是上一版没有手写过程的根因；
 * 这些断言把「低频锚点 + 逐帧外推」的语义钉死，防止再退化回去。
 */
class NebbiaPlaybackClockTest {

    private val epsilon = 1e-9

    @Test
    fun `首帧锚点对齐`() {
        val clock = NebbiaPlaybackClock()
        clock.anchor(12.5)
        assertEquals(12.5, clock.seconds, epsilon)
    }

    @Test
    fun `逐帧外推平滑推进`() {
        val clock = NebbiaPlaybackClock()
        clock.anchor(1.0)
        // 模拟 60fps，共 1 秒 / 60 帧。
        repeat(60) { clock.advance(1.0 / 60) }
        assertEquals(2.0, clock.seconds, 1e-9)

        // 每一帧的增量都要是细小的步进，而不是一次跳一大截。
        val c2 = NebbiaPlaybackClock()
        c2.anchor(1.0)
        var prev = c2.seconds
        var maxStep = 0.0
        repeat(60) {
            c2.advance(1.0 / 60)
            maxStep = maxOf(maxStep, c2.seconds - prev)
            prev = c2.seconds
        }
        assertTrue("单帧步进过大，会看成跳变：$maxStep", maxStep < 0.02)
    }

    @Test
    fun `快照小偏差不把时间拉回去`() {
        val clock = NebbiaPlaybackClock()
        clock.anchor(10.0)       // 首帧锚点
        repeat(30) { clock.advance(1.0 / 60) }  // 外推到约 10.5
        val before = clock.seconds

        // 播放器下一帧快照只前进了 0.2s（滞后于外推值），偏差小于阈值，应忽略。
        clock.anchor(10.2)
        assertEquals("小偏差不该倒退写字进度", before, clock.seconds, epsilon)
    }

    @Test
    fun `seek 大跳立即重锚`() {
        val clock = NebbiaPlaybackClock()
        clock.anchor(5.0)
        clock.anchor(120.0)      // 用户拖进度条到 2 分钟
        assertEquals(120.0, clock.seconds, epsilon)
    }

    @Test
    fun `暂停时不推进`() {
        val clock = NebbiaPlaybackClock()
        clock.anchor(8.0)
        clock.advance(0.0)       // 暂停帧 dt = 0
        assertEquals(8.0, clock.seconds, epsilon)
    }
}
