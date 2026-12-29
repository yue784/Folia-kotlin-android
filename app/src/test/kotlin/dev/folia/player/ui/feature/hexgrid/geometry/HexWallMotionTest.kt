package dev.folia.player.ui.feature.hexgrid.geometry

import dev.folia.domain.model.GridMorph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** major `motion-dom` 惯性物理与 `morphGeometry` / `morphScatter` 几何的纯数值回归。 */
class HexWallMotionTest {

    @Test
    fun dragElasticOnlyFollowsFivePercentOfOverflow() {
        assertEquals(100f, HexWallMotion.applyConstraints(100f, 0f, 100f), 0f)
        assertEquals(105f, HexWallMotion.applyConstraints(200f, 0f, 100f), 0.0001f)
        assertEquals(-5f, HexWallMotion.applyConstraints(-100f, 0f, 100f), 0.0001f)
        assertEquals(120f, HexWallMotion.applyConstraints(200f, 0f, 100f, elastic = 0.2f), 0.0001f)
    }

    @Test
    fun inertiaAmplitudeUsesPowerAndMaxSpeed() {
        assertEquals(0.16f * 1000f, HexWallMotion.inertiaAmplitude(1000f), 0.0001f)
        assertEquals(-0.16f * 1000f, HexWallMotion.inertiaAmplitude(-1000f), 0.0001f)
        assertEquals(0.16f * HexWallMotion.MAX_FLING_VELOCITY_PX, HexWallMotion.inertiaAmplitude(9999f), 0.0001f)
        assertEquals(-0.16f * HexWallMotion.MAX_FLING_VELOCITY_PX, HexWallMotion.inertiaAmplitude(-9999f), 0.0001f)
    }

    @Test
    fun inertiaIntegratesToTargetWithTimeConstant() {
        val origin = 40f
        val amplitude = HexWallMotion.inertiaAmplitude(1000f)
        assertEquals(origin, HexWallMotion.inertiaPosition(origin, amplitude, 0f), 0.0001f)
        assertEquals(
            origin + amplitude * (1f - 1f / exp(1f)),
            HexWallMotion.inertiaPosition(origin, amplitude, HexWallMotion.DRAG_TIME_CONSTANT_MS),
            0.001f,
        )
        assertEquals(origin + amplitude, HexWallMotion.inertiaTarget(origin, amplitude), 0.0001f)
        assertEquals(
            origin + amplitude,
            HexWallMotion.inertiaPosition(origin, amplitude, HexWallMotion.DRAG_TIME_CONSTANT_MS * 10f),
            0.01f,
        )
    }

    @Test
    fun inertiaVelocityDecaysWithSameTimeConstant() {
        val amplitude = 160f
        val v0 = HexWallMotion.inertiaVelocity(0f, amplitude)
        assertEquals(amplitude / HexWallMotion.DRAG_TIME_CONSTANT_MS * 1000f, v0, 0.001f)
        assertEquals(
            v0 / exp(1f),
            HexWallMotion.inertiaVelocity(HexWallMotion.DRAG_TIME_CONSTANT_MS, amplitude),
            0.001f,
        )
    }

    @Test
    fun inertiaRestDeltaStopsWithinHalfPixel() {
        val amplitude = 1f
        val restTime = HexWallMotion.DRAG_TIME_CONSTANT_MS * ln(2f)
        assertEquals(HexWallMotion.REST_DELTA_PX, absDelta(amplitude, restTime), 0.0001f)
        assertTrue(HexWallMotion.inertiaDone(restTime, amplitude))
        assertFalse(HexWallMotion.inertiaDone(0f, amplitude))
    }

    @Test
    fun bounceSpringMatchesFramerStiffnessAndDamping() {
        assertEquals(
            HexWallMotion.BOUNCE_DAMPING / (2f * sqrt(HexWallMotion.BOUNCE_STIFFNESS)),
            HexWallMotion.bounceSpringDampingRatio,
            0.0001f,
        )
    }

    @Test
    fun flyInUsesRadialDirectionAndCascadeDelay() {
        // 与 origin 重合时按 morphGeometry.ts 取 (0, -1)，位移一整个 reach、不倾斜。
        val center = HexWallMotion.flyInOf(0f, 0f, 0f, 0f, 100f, 200f, 0f)
        assertEquals(0f, center.x, 0.0001f)
        assertEquals(-200f, center.y, 0.0001f)
        assertEquals(GridMorph.ROTATE_DEG, center.rotate, 0f)
        assertEquals(0.04f, center.delay, 0.0001f)

        val far = HexWallMotion.flyInOf(1000f, 0f, 0f, 0f, 100f, 200f, 0.5f)
        assertEquals(200f, far.x, 0.0001f)
        assertEquals(0f, far.y, 0.0001f)
        assertEquals(GridMorph.cascadeDelayS(1f, 0.5f), far.delay, 0.0001f)
    }

    @Test
    fun scatterPushStaggersByDistance() {
        val near = HexWallMotion.scatterPushOf(100f, 0f, 0f, 0f, 40f, 500f, 0.2f)
        val far = HexWallMotion.scatterPushOf(500f, 0f, 0f, 0f, 40f, 500f, 0.2f)
        assertEquals(40f, near.x, 0.0001f)
        assertEquals(0f, near.y, 0.0001f)
        assertTrue(near.delay < far.delay)
        assertEquals(GridMorph.SCATTER_STAGGER_MS.toFloat(), far.delay, 0.0001f)
        assertTrue(kotlin.math.abs(far.rotate) >= 1.6f && kotlin.math.abs(far.rotate) <= 3.2f)
    }

    private fun absDelta(amplitude: Float, elapsedMs: Float): Float =
        kotlin.math.abs(HexWallMotion.inertiaDelta(elapsedMs, amplitude))
}
