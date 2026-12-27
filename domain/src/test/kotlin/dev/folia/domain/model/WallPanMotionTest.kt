package dev.folia.domain.model

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 墙面惯性 / 滚轮平滑（major `wallPanMotion.ts` + framer `inertia` 的口径）。 */
class WallPanMotionTest {

    @Test
    fun `inertia target is power times capped velocity`() {
        assertEquals(300.0, WallPanMotion.projectedDistance(1000.0), 1e-9)
        // 速度夹到上限 4000 → 4000 * 0.3 = 1200。
        assertEquals(1200.0, WallPanMotion.projectedDistance(9999.0), 1e-9)
        assertEquals(0.0, WallPanMotion.projectedDistance(39.0), 1e-9)
    }

    @Test
    fun `inertia generator decays toward target and lands within restDelta`() {
        val generator = WallPanMotion.createInertia(1000.0)
        assertEquals(300.0, generator.targetValue(), 1e-9)
        val start = generator.next(0.0)
        assertEquals(0.0, start.value, 1e-9)
        assertFalse(start.done)
        // 300 * (1 - e^(-100/280)) = 90.45...
        assertEquals(300.0 * (1.0 - kotlin.math.exp(-100.0 / 280.0)), generator.next(100.0).value, 1e-9)
        // 剩余 300 * e^(-t/280) <= 0.5 → t >= 280 ln 600 ≈ 1791ms
        assertFalse(generator.next(1700.0).done)
        val settled = generator.next(1800.0)
        assertTrue(settled.done)
        assertEquals(300.0, settled.value, 1e-9)
    }

    @Test
    fun `inertia distance helpers match the generator`() {
        assertEquals(0.0, WallPanMotion.inertiaDistance(1000.0, 0.0), 1e-9)
        val expected = 300.0 * WallPanMotion.distanceFraction(100.0)
        assertEquals(expected, WallPanMotion.inertiaDistance(1000.0, 100.0), 1e-9)
        assertFalse(WallPanMotion.inertiaDone(1000.0, 1700.0))
        assertTrue(WallPanMotion.inertiaDone(1000.0, 1800.0))
        assertTrue(WallPanMotion.inertiaDone(10.0, 0.0))
    }

    @Test
    fun `inertia generator handles bounds by catching a spring`() {
        val generator = WallPanMotion.InertiaGenerator(
            origin = 0.0,
            velocity = 1000.0,
            power = 0.3,
            timeConstant = 280.0,
            min = 0.0,
            max = 150.0,
            restDelta = 0.5,
        )
        // 起步就在界内；越过 150 后被接住，最终回到边界 150。
        var last = generator.next(0.0)
        var t = 0.0
        while (!last.done && t < 10_000.0) {
            t += 16.0
            last = generator.next(t)
        }
        assertTrue(last.done)
        assertEquals(150.0, last.value, 0.5)
    }

    private fun wheel(deltaX: Double, deltaY: Double, timeStamp: Double, deltaMode: Int = 0) =
        Triple(deltaX, deltaY, timeStamp) to deltaMode

    @Test
    fun `wheel classifier treats line and page deltas as a mouse wheel`() {
        val classify = WallPanMotion.createWallWheelClassifier()
        assertEquals(WallPanMotion.WallWheelSource.WHEEL, classify.classify(1, 0.0, 3.0, 0.0))
        assertEquals(WallPanMotion.WallWheelSource.WHEEL, classify.classify(2, 0.0, 1.0, 500.0))
    }

    @Test
    fun `wheel classifier treats large single axis pixel steps as wheel notches`() {
        val classify = WallPanMotion.createWallWheelClassifier()
        assertEquals(WallPanMotion.WallWheelSource.WHEEL, classify.classify(0, 0.0, 100.0, 0.0))
        assertEquals(WallPanMotion.WallWheelSource.WHEEL, classify.classify(0, 0.0, 100.0, 16.0))
        assertEquals(WallPanMotion.WallWheelSource.WHEEL, classify.classify(0, 0.0, -53.33, 400.0))
        assertEquals(WallPanMotion.WallWheelSource.WHEEL, classify.classify(0, 120.0, 0.0, 900.0))
    }

    @Test
    fun `wheel classifier treats small or two axis deltas as a trackpad`() {
        val classify = WallPanMotion.createWallWheelClassifier()
        assertEquals(WallPanMotion.WallWheelSource.TRACKPAD, classify.classify(0, 0.0, 12.0, 0.0))
        assertEquals(WallPanMotion.WallWheelSource.TRACKPAD, classify.classify(0, 160.0, 120.0, 1000.0))
        assertEquals(WallPanMotion.WallWheelSource.TRACKPAD, classify.classify(0, 0.0, 49.0, 2000.0))
    }

    @Test
    fun `wheel classifier remembers a trackpad gesture across momentum peaks`() {
        val classify = WallPanMotion.createWallWheelClassifier()
        assertEquals(WallPanMotion.WallWheelSource.TRACKPAD, classify.classify(0, 0.0, 8.0, 0.0))
        assertEquals(WallPanMotion.WallWheelSource.TRACKPAD, classify.classify(0, 0.0, 140.0, 16.0))
        assertEquals(WallPanMotion.WallWheelSource.TRACKPAD, classify.classify(0, 0.0, 90.0, 32.0))
        assertEquals(
            WallPanMotion.WallWheelSource.WHEEL,
            classify.classify(0, 0.0, 100.0, 32.0 + WallPanMotion.WHEEL_GESTURE_GAP_MS + 1.0),
        )
    }

    @Test
    fun `wallWheelDelta converts lines and pages and maps shift vertical to horizontal`() {
        assertEquals(0.0 to 16.0 * 3, WallPanMotion.wallWheelDelta(1, 0.0, 3.0, false, 720.0))
        assertEquals(0.0 to 720.0, WallPanMotion.wallWheelDelta(2, 0.0, 1.0, false, 720.0))
        assertEquals(100.0 to 0.0, WallPanMotion.wallWheelDelta(0, 0.0, 100.0, true, 720.0))
        assertEquals(100.0 to 0.0, WallPanMotion.wallWheelDelta(0, 100.0, 0.0, true, 720.0))
    }

    @Test
    fun `stepWallWheel approaches monotonically and lands exactly`() {
        var pendingX = -100.0
        var pendingY = 0.0
        var travelled = 0.0
        var previousStep = Double.POSITIVE_INFINITY
        var frames = 0
        while (pendingX != 0.0 || pendingY != 0.0) {
            val result = WallPanMotion.stepWallWheel(pendingX, pendingY, 1000.0 / 60.0)
            assertTrue(result.stepX < 0.0)
            assertTrue(result.pendingX <= 0.0)
            if (result.pendingX != 0.0) {
                assertTrue(abs(result.stepX) <= previousStep + 1e-9)
            } else {
                assertTrue(abs(result.stepX) < WallPanMotion.WHEEL_REST_DISTANCE_PX * 4)
            }
            previousStep = abs(result.stepX)
            travelled += result.stepX
            pendingX = result.pendingX
            pendingY = result.pendingY
            frames += 1
            assertTrue(frames < 60)
        }
        assertEquals(-100.0, travelled, 1e-6)
        assertTrue(frames > 8)
        assertTrue(frames * 1000.0 / 60.0 < 600.0)
    }

    @Test
    fun `stepWallWheel caps a long frame`() {
        val result = WallPanMotion.stepWallWheel(0.0, 200.0, 5000.0)
        assertTrue(result.stepY < 200.0)
        val expected = 200.0 * (1.0 - kotlin.math.exp(-WallPanMotion.WHEEL_MAX_FRAME_MS / WallPanMotion.WHEEL_TIME_CONSTANT_MS))
        assertEquals(expected, result.stepY, 1e-6)
    }
}
