package dev.folia.domain.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音频时钟的语义验收。
 *
 * 这些断言就是「地基」的规格：外推速率、暂停冻结、seek 重锚、卡顿封顶。
 * 后面歌词 / 视觉 / 动感都依赖它们，改坏任何一条都会表现为「画面跟不上声音」。
 */
class AudioClockTest {

    private var nowNanos = 0L
    private val clock = AudioClock(nanoTime = { nowNanos })

    private fun advanceMs(ms: Long) {
        nowNanos += ms * 1_000_000L
    }

    @Test
    fun `播放中按真实时间外推`() {
        clock.onSample(positionMs = 1_000L, playing = true, speed = 1f)
        advanceMs(20)
        // 20 ms 后应读到 1020 ms，而不是冻结在 1000。
        assertEquals(1_020L, clock.positionMs())
        advanceMs(30)
        assertEquals(1_050L, clock.positionMs())
    }

    @Test
    fun `暂停时不外推`() {
        clock.onSample(positionMs = 5_000L, playing = false, speed = 1f, advancing = false)
        advanceMs(1_000)
        assertEquals(5_000L, clock.positionMs())
    }

    @Test
    fun `暂停后恢复的外推从新锚点继续`() {
        clock.onSample(positionMs = 5_000L, playing = false, speed = 1f, advancing = false)
        advanceMs(1_000)
        clock.onSample(positionMs = 5_000L, playing = true, speed = 1f)
        advanceMs(100)
        assertEquals(5_100L, clock.positionMs())
    }

    @Test
    fun `seek 之后立刻回到新位置`() {
        clock.onSample(positionMs = 10_000L, playing = true, speed = 1f)
        advanceMs(10)
        clock.seekTo(2_000L)
        assertEquals(2_000L, clock.positionMs())
        advanceMs(50)
        assertEquals(2_050L, clock.positionMs())
    }

    @Test
    fun `倍速按倍率外推`() {
        clock.onSample(positionMs = 0L, playing = true, speed = 2f)
        advanceMs(100)
        assertEquals(200L, clock.positionMs())
    }

    @Test
    fun `主线程卡顿超过上限时冻结而不是继续冲`() {
        clock.onSample(positionMs = 0L, playing = true, speed = 1f)
        advanceMs(AudioClock.MAX_EXTRAPOLATE_MS + 2_000L)
        // 没有新采样：最多外推 250 ms。
        assertEquals(AudioClock.MAX_EXTRAPOLATE_MS, clock.positionMs())
    }

    @Test
    fun `稳态采样不会被量化误差拽成阶梯`() {
        clock.onSample(positionMs = 1_000L, playing = true, speed = 1f)
        advanceMs(50)
        // 播放器 50 ms 后才上报 1049（少 1 ms，量化误差）。
        clock.onSample(positionMs = 1_049L, playing = true, speed = 1f)
        // 不应直接跳到 1049 再冻结，而是保留连续外推并缓慢吸收误差。
        val atSample = clock.positionMs()
        assertTrue("外推应保持在 1049 附近而不是回退", atSample >= 1_049L)
        advanceMs(50)
        assertTrue("下一次采样间隔内仍应继续推进", clock.positionMs() > atSample)
    }

    @Test
    fun `大跳变视为 seek 而不是漂移`() {
        clock.onSample(positionMs = 1_000L, playing = true, speed = 1f)
        advanceMs(50)
        clock.onSample(positionMs = 60_000L, playing = true, speed = 1f)
        assertEquals(60_000L, clock.positionMs())
    }

    @Test
    fun `缓冲期间不推进`() {
        clock.onSample(positionMs = 3_000L, playing = true, speed = 1f, advancing = false)
        advanceMs(500)
        assertEquals(3_000L, clock.positionMs())
        assertTrue(!clock.isPlaying())
    }
}
