package dev.folia.player.ui.player.lyric.miro

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纸面波纹节流：首帧必须重绘，之后约 30fps；seek 回退也要立即重绘。 */
class MiroPaperThrottleTest {

    @Test
    fun firstFrameAlwaysRedraws() {
        assertTrue(shouldRedrawThrottled(0L, -1L))
        assertTrue(shouldRedrawThrottled(12_345L, -1L))
    }

    @Test
    fun throttlesToAbout30Fps() {
        assertFalse(shouldRedrawThrottled(16L, 0L))
        assertTrue(shouldRedrawThrottled(33L, 0L))
        assertFalse(shouldRedrawThrottled(49L, 33L))
        assertTrue(shouldRedrawThrottled(66L, 33L))
    }

    @Test
    fun seekBackwardRedrawsImmediately() {
        assertTrue(shouldRedrawThrottled(1_000L, 5_000L))
    }
}
