package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 花火横竖屏布局档位：竖屏恒等，横屏只收紧镜头幅度 / 文字倾斜 / 文字区尺寸。 */
class HanabiLayoutProfileTest {

    @Test
    fun `resolve follows viewport orientation`() {
        assertEquals(HanabiOrientation.PORTRAIT, HanabiLayoutProfile.resolve(1080, 2400).orientation)
        assertEquals(HanabiOrientation.LANDSCAPE, HanabiLayoutProfile.resolve(2400, 1080).orientation)
        // 正方形按竖屏（与 LyricStage 的 width > height 判定一致）。
        assertEquals(HanabiOrientation.PORTRAIT, HanabiLayoutProfile.resolve(1000, 1000).orientation)
    }

    @Test
    fun `portrait profile is identity to upstream`() {
        assertEquals(1.0, HanabiLayoutProfile.PORTRAIT.cameraScale, 0.0)
        assertEquals(1.0, HanabiLayoutProfile.PORTRAIT.textTiltScale, 0.0)
        assertEquals(1.0, HanabiLayoutProfile.PORTRAIT.regionScale, 0.0)
    }

    @Test
    fun `landscape camera scale shrinks push roll and punch`() {
        val shot = HanabiTimeline.TimelineShot(
            startTime = 0.0,
            endTime = 4.0,
            firstSung = 0.5,
            lastSungEnd = 3.0,
            camera = HanabiCamera(rise = 0.4, push = 0.2, roll = 0.06, punch = 0.5),
        )
        val full = HanabiTimeline.build(
            listOf(shot),
            HanabiTimeline.Options(0.0, 4.0, 1000.0, 1.0, 1.0),
        )
        val shrunk = HanabiTimeline.build(
            listOf(shot),
            HanabiTimeline.Options(0.0, 4.0, 1000.0, 1.0, 1.0, cameraScale = 0.8),
        )
        var sawPush = false
        var time = 0.0
        while (time <= 4.0) {
            val a = full.camera(time)
            val b = shrunk.camera(time)
            assertTrue("t=$time scale=${b.scale}", b.scale.isFinite() && b.scale > 0)
            if (a.scale > 1.001) {
                sawPush = true
                assertEquals(1.0 + (a.scale - 1.0) * 0.8, b.scale, 1e-6)
            }
            val peak = maxOf(abs(a.dx), abs(a.dy))
            assertTrue("t=$time 震动幅度应随档位收敛", abs(b.dx) <= abs(a.dx) + 1e-9 && abs(b.dy) <= abs(a.dy) + 1e-9)
            assertTrue("t=$time 摆转幅度应随档位收敛", abs(b.rotation) <= abs(a.rotation) + 1e-9)
            if (peak > 1e-6) assertTrue(abs(b.dx) < abs(a.dx) + 1e-9)
            time += 0.02
        }
        assertTrue("整个镜头内应出现推近", sawPush)
    }

    @Test
    fun `landscape shrinks text tilt and region`() {
        val landscape = HanabiLayoutProfile.LANDSCAPE
        assertTrue(landscape.cameraScale in 0.0..1.0)
        assertTrue(landscape.textTiltScale in 0.0..1.0)
        assertTrue(landscape.regionScale in 0.0..1.0)
    }
}
