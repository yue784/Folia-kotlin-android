package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 缝内弹出与小块显现参数（major `bravaisSeamMotion.ts`）。 */
class BravaisSeamMotionTest {

    @Test
    fun `pop above grows from the bottom edge with upward shift`() {
        val pop = BravaisMotion.seamPopParams(BravaisMotion.SeamPopAnchor.ABOVE, reduced = false)
        assertEquals(0.5f, pop.originX, 0f)
        assertEquals(1f, pop.originY, 0f)
        assertEquals(180, pop.enterMs)
        assertEquals(120, pop.leaveMs)
        assertEquals(0f, pop.enterFromOpacity, 0f)
        assertEquals(0.94f, pop.enterFromScale, 0f)
        assertEquals(8f, pop.enterFromShiftY, 0f)
        assertEquals(0.96f, pop.leaveToScale, 0f)
        assertEquals(4f, pop.leaveToShiftY, 0f)
        assertTrue(pop.enterEase.contentEquals(BravaisMotion.SEAM_FLIP_IN_EASE))
        assertTrue(pop.leaveEase.contentEquals(BravaisMotion.SEAM_FLIP_OUT_EASE))
    }

    @Test
    fun `pop below grows from the top edge with downward shift`() {
        val pop = BravaisMotion.seamPopParams(BravaisMotion.SeamPopAnchor.BELOW, reduced = false)
        assertEquals(0f, pop.originY, 0f)
        assertEquals(-8f, pop.enterFromShiftY, 0f)
        assertEquals(-4f, pop.leaveToShiftY, 0f)
    }

    @Test
    fun `reduced pop only fades and leaves faster`() {
        val pop = BravaisMotion.seamPopParams(BravaisMotion.SeamPopAnchor.ABOVE, reduced = true)
        assertEquals(180, pop.enterMs)
        assertEquals(90, pop.leaveMs)
        assertEquals(1f, pop.enterFromScale, 0f)
        assertEquals(0f, pop.enterFromShiftY, 0f)
        assertEquals(1f, pop.leaveToScale, 0f)
        assertEquals(0f, pop.leaveToShiftY, 0f)
        assertEquals(1f, pop.originY, 0f)
    }

    @Test
    fun `reveal rises six units normally and only fades when reduced`() {
        val normal = BravaisMotion.seamRevealParams(reduced = false)
        assertEquals(200, normal.enterMs)
        assertEquals(90, normal.leaveMs)
        assertEquals(6f, normal.enterFromShiftY, 0f)
        assertEquals(0f, normal.enterFromOpacity, 0f)
        assertTrue(normal.enterEase.contentEquals(BravaisMotion.SEAM_FLIP_IN_EASE))
        assertTrue(normal.leaveEase.contentEquals(BravaisMotion.SEAM_FLIP_OUT_EASE))

        val reduced = BravaisMotion.seamRevealParams(reduced = true)
        assertEquals(180, reduced.enterMs)
        assertEquals(90, reduced.leaveMs)
        assertEquals(0f, reduced.enterFromShiftY, 0f)
        assertFalse(reduced.enterEase.contentEquals(BravaisMotion.SEAM_FLIP_OUT_EASE))
    }

    @Test
    fun `row seam in the top half pops below`() {
        assertEquals(
            BravaisMotion.SeamPopAnchor.BELOW,
            BravaisMotion.seamPopAnchorFor(BravaisSeamAxis.Y, seamScreenY = 100f, viewHeight = 600f),
        )
        assertEquals(
            BravaisMotion.SeamPopAnchor.ABOVE,
            BravaisMotion.seamPopAnchorFor(BravaisSeamAxis.Y, seamScreenY = 400f, viewHeight = 600f),
        )
        assertEquals(
            BravaisMotion.SeamPopAnchor.ABOVE,
            BravaisMotion.seamPopAnchorFor(BravaisSeamAxis.X, seamScreenY = 100f, viewHeight = 600f),
        )
    }
}
