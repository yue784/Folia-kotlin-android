package dev.folia.domain.model

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 契约 18 号 §4.1–§4.4 / major `bravaisConstants.ts` + `bravaisTilt.ts`：翻牌 / 波次 / 缝 / 倾斜 / 降级的数值与判定。 */
class BravaisMotionTest {

    @Test
    fun flipTotalIsThreeSixtyAndStaggerMatchesFlipPlan() {
        assertEquals(360, BravaisMotion.FLIP_TOTAL_MS)
        assertEquals(150, BravaisMotion.FLIP_OUT_MS)
        assertEquals(210, BravaisMotion.FLIP_IN_MS)
        assertEquals(18, BravaisMotion.FLIP_STAGGER_MS_PER_CELL)
        assertEquals(420, BravaisMotion.FLIP_MAX_DELAY_MS)
        assertEquals(400, BravaisMotion.FLIP_MAX_TILES)
    }

    @Test
    fun seamAndCameraTweens() {
        assertEquals(360, BravaisMotion.SEAM_TWEEN_MS)
        assertEquals(420, BravaisMotion.CAMERA_TWEEN_MS)
        assertEquals(0.36f, BravaisMotion.SEAM_TWEEN_S, 0f)
        assertEquals(0.42f, BravaisMotion.CAMERA_TWEEN_S, 0f)
    }

    @Test
    fun seamFlipAndWaveDurations() {
        assertEquals(160, BravaisMotion.SEAM_FLIP_OUT_MS)
        assertEquals(240, BravaisMotion.SEAM_FLIP_IN_MS)
        assertEquals(90f, BravaisMotion.WAVE_LIFT, 0f)
        assertEquals(30, BravaisMotion.WAVE_STAGGER_MS_PER_CELL)
        assertEquals(340, BravaisMotion.WAVE_MAX_DELAY_MS)
        assertEquals(280, BravaisMotion.WAVE_OUT_MS)
        assertEquals(420, BravaisMotion.WAVE_IN_MS)
        assertEquals(620, BravaisMotion.WAVE_EXIT_TOTAL_MS)
        assertEquals(0.88f, BravaisMotion.WAVE_LIFT_SCALE, 0f)
    }

    @Test
    fun reducedMotionUsesFadeDuration() {
        assertEquals(180, BravaisMotion.flipDurationMs(reducedMotion = true))
        assertEquals(360, BravaisMotion.flipDurationMs(reducedMotion = false))
        assertEquals(180, BravaisMotion.REDUCED_FADE_MS)
        assertEquals(90, BravaisMotion.REDUCED_FADE_HALF_MS)
    }

    @Test
    fun easingsMatchMajor() {
        assertArrayEquals(floatArrayOf(0.65f, 0f, 0.35f, 1f), BravaisMotion.SEAM_EASE)
        assertArrayEquals(floatArrayOf(0.22f, 1f, 0.36f, 1f), BravaisMotion.CAMERA_EASE)
        assertArrayEquals(floatArrayOf(0.55f, 0f, 0.9f, 0.45f), BravaisMotion.TILE_FLIP_OUT_EASE)
        assertArrayEquals(floatArrayOf(0.2f, 0.7f, 0.25f, 1f), BravaisMotion.TILE_FLIP_IN_EASE)
        assertArrayEquals(floatArrayOf(0.4f, 0f, 1f, 1f), BravaisMotion.WAVE_OUT_EASE)
        assertArrayEquals(floatArrayOf(0.2f, 0.9f, 0.3f, 1.04f), BravaisMotion.WAVE_IN_EASE)
        assertArrayEquals(floatArrayOf(0.42f, 0f, 1f, 1f), BravaisMotion.SEAM_FLIP_OUT_EASE)
        assertArrayEquals(floatArrayOf(0.2f, 0.7f, 0.25f, 1f), BravaisMotion.SEAM_FLIP_IN_EASE)
        assertArrayEquals(floatArrayOf(0.45f, 0f, 0.2f, 1f), BravaisMotion.TILT_EASE)
    }

    @Test
    fun tiltPageGroupingMatchesMajor() {
        assertEquals(BravaisMotion.TiltPage.POSTER, BravaisMotion.resolveTiltPage(BravaisSeamVariant.POSTER))
        assertEquals(BravaisMotion.TiltPage.HOME, BravaisMotion.resolveTiltPage(BravaisSeamVariant.HOME))
        assertEquals(BravaisMotion.TiltPage.HOME, BravaisMotion.resolveTiltPage(BravaisSeamVariant.HOME_SPINE))
        assertEquals(BravaisMotion.TiltPage.HOME, BravaisMotion.resolveTiltPage(BravaisSeamVariant.HOME_WIDE))
        assertEquals(BravaisMotion.TiltPage.COLLECTION, BravaisMotion.resolveTiltPage(BravaisSeamVariant.FULL))
        assertEquals(BravaisMotion.TiltPage.COLLECTION, BravaisMotion.resolveTiltPage(BravaisSeamVariant.SPINE))
        for (variant in listOf(
            BravaisSeamVariant.PANEL,
            BravaisSeamVariant.FORM,
            BravaisSeamVariant.SEARCH,
            BravaisSeamVariant.NONE,
        )) {
            assertNull(BravaisMotion.resolveTiltPage(variant))
        }
    }

    private fun tilt(
        variant: BravaisSeamVariant = BravaisSeamVariant.POSTER,
        openWidth: Float = 600f,
        targetAxis: BravaisSeamAxis? = BravaisSeamAxis.X,
        renderedAxis: BravaisSeamAxis? = BravaisSeamAxis.X,
        finite: Boolean = false,
        reducedMotion: Boolean = false,
        collectionTilt: Boolean = true,
    ) = BravaisMotion.resolveTiltDeg(
        variant = variant,
        openWidth = openWidth,
        targetAxis = targetAxis,
        renderedAxis = renderedAxis,
        finite = finite,
        reducedMotion = reducedMotion,
        collectionTilt = collectionTilt,
    )

    @Test
    fun resolveTiltDegTakesEachPageKindFromItsOwnEntry() {
        assertEquals(-10f, tilt(variant = BravaisSeamVariant.POSTER), 0f)
        assertEquals(-4f, tilt(variant = BravaisSeamVariant.FULL), 0f)
        assertEquals(-4f, tilt(variant = BravaisSeamVariant.SPINE), 0f)
        assertEquals(0f, tilt(variant = BravaisSeamVariant.HOME), 0f)
    }

    @Test
    fun resolveTiltDegStraightensForShutReducedFiniteAndRowSeams() {
        assertEquals(0f, tilt(variant = BravaisSeamVariant.FULL, openWidth = 0f), 0f)
        assertEquals(0f, tilt(variant = BravaisSeamVariant.FULL, reducedMotion = true), 0f)
        assertEquals(0f, tilt(variant = BravaisSeamVariant.FULL, finite = true), 0f)
        assertEquals(0f, tilt(variant = BravaisSeamVariant.POSTER, finite = true), 0f)
        assertEquals(0f, tilt(variant = BravaisSeamVariant.FULL, targetAxis = BravaisSeamAxis.Y, renderedAxis = BravaisSeamAxis.X), 0f)
        assertEquals(0f, tilt(variant = BravaisSeamVariant.FULL, targetAxis = null, renderedAxis = BravaisSeamAxis.X), 0f)
        // 横条还没合上时不转；合上（renderedAxis null）或已是竖的才转。
        assertEquals(0f, tilt(variant = BravaisSeamVariant.FULL, targetAxis = BravaisSeamAxis.X, renderedAxis = BravaisSeamAxis.Y), 0f)
        assertEquals(-4f, tilt(variant = BravaisSeamVariant.FULL, targetAxis = BravaisSeamAxis.X, renderedAxis = null), 0f)
    }

    @Test
    fun resolveTiltDegKeepsCollectionUprightWhenCollectionTiltIsOff() {
        assertEquals(0f, tilt(variant = BravaisSeamVariant.FULL, collectionTilt = false), 0f)
        assertEquals(0f, tilt(variant = BravaisSeamVariant.SPINE, collectionTilt = false), 0f)
        assertEquals(-10f, tilt(variant = BravaisSeamVariant.POSTER, collectionTilt = false), 0f)
        // 首页的出厂角度是 0，海报不受 collectionTilt 影响。
        assertEquals(0f, tilt(variant = BravaisSeamVariant.HOME, collectionTilt = false), 0f)
    }

    @Test
    fun tiltInIsSlowWithDelayOutIsFasterAndQuickOutUsesSeamTween() {
        assertTrue(BravaisMotion.isTurningIn(0f, -4f))
        assertFalse(BravaisMotion.isTurningIn(-4f, 0f))
        assertEquals(950, BravaisMotion.tiltDurationMs(turningIn = true))
        assertEquals(120, BravaisMotion.tiltDelayMs(turningIn = true))
        assertEquals(500, BravaisMotion.tiltDurationMs(turningIn = false))
        assertEquals(360, BravaisMotion.tiltDurationMs(turningIn = false, quickOut = true))
        assertEquals(0, BravaisMotion.tiltDelayMs(turningIn = false))
    }

    @Test
    fun reducedTransitionsIsLatticeOrCollectionMorph() {
        assertFalse(BravaisMotion.resolveReducedTransitions(false, false))
        assertTrue(BravaisMotion.resolveReducedTransitions(true, false))
        assertTrue(BravaisMotion.resolveReducedTransitions(false, true))
    }

    private fun assertArrayEquals(expected: FloatArray, actual: FloatArray) {
        assertEquals(expected.size, actual.size)
        for (index in expected.indices) {
            assertTrue(abs(expected[index] - actual[index]) < 1e-6f)
        }
    }
}
