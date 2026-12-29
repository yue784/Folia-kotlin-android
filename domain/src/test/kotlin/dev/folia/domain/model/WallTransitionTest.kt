package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 换内容翻牌与整墙波次计划（major `flipPlan.ts` / `bravaisWallWave.ts`）。 */
class WallTransitionTest {

    private fun slot(index: Int, x: Float, y: Float, width: Float = 100f, height: Float = 100f) = BravaisSlot(
        key = "0,0,$index",
        column = 0,
        row = 0,
        slotIndex = index,
        x = x,
        y = y,
        width = width,
        height = height,
    )

    @Test
    fun `flip delay staggers per cell and caps at 420`() {
        assertEquals(0f, WallTransition.getFlipDelay(0f), 1e-6f)
        assertEquals(18f, WallTransition.getFlipDelay(BravaisMetrics.PITCH), 1e-6f)
        assertEquals(420f, WallTransition.getFlipDelay(100_000f), 1e-6f)
    }

    @Test
    fun `planFlip keeps nearest changes within budget and swaps the rest`() {
        val visible = WallTransition.Bounds(-1000f, 1000f, -1000f, 1000f)
        val changes = listOf(
            WallTransition.FlipSlotChange(slot(0, 100f, 100f), "a", "b"),
            WallTransition.FlipSlotChange(slot(1, 1000f, 100f), "c", "d"),
            WallTransition.FlipSlotChange(slot(2, 100f, 100f), "same", "same"),
        )
        val plan = WallTransition.planFlip(
            changes = changes,
            origin = WallTransition.FlipOrigin.Point(150f, 150f),
            visible = visible,
            maxTiles = 1,
        )
        assertEquals(1, plan.unchanged)
        assertEquals(1, plan.flips.size)
        // 离起点更近的 slot 0 先翻；slot 1 超出预算直接换。
        assertEquals("0,0,0", plan.flips[0].key)
        assertEquals(1, plan.flips[0].direction)
        assertEquals("0,0,1", plan.swaps[0].key)
        assertEquals(plan.flips[0].delay + BravaisMotion.FLIP_TOTAL_MS, plan.durationMs, 1e-4f)

        val leftDirection = WallTransition.planFlip(
            changes = listOf(WallTransition.FlipSlotChange(slot(0, 100f, 100f), "a", "b")),
            origin = WallTransition.FlipOrigin.Point(500f, 0f),
            visible = visible,
        )
        assertEquals(-1, leftDirection.flips[0].direction)
    }

    @Test
    fun `planFlip swaps offscreen slots and seam edge origins measure from the split line`() {
        val visible = WallTransition.Bounds(-200f, 200f, -200f, 200f)
        val plan = WallTransition.planFlip(
            changes = listOf(
                WallTransition.FlipSlotChange(slot(0, 300f, 0f), "a", "b"),
                WallTransition.FlipSlotChange(slot(1, 100f, 0f), "a", "b"),
            ),
            origin = WallTransition.FlipOrigin.SeamEdgesX(0f),
            visible = visible,
        )
        assertEquals(1, plan.swaps.size)
        assertEquals("0,0,0", plan.swaps[0].key)
        assertEquals(1, plan.flips.size)
        assertEquals(1, plan.flips[0].direction)
        assertEquals(WallTransition.getFlipDelay(150f), plan.flips[0].delay, 1e-4f)
    }

    @Test
    fun `planWallWave staggers along the diagonal and lays out out and in delays`() {
        val viewport = WallTransition.Bounds(0f, 1000f, 0f, 1000f)
        val visible = WallTransition.Bounds(-200f, 4000f, -200f, 1200f)
        val cornerSlot = slot(0, 0f, 0f)
        val farSlot = slot(1, BravaisMetrics.PITCH * 10, 0f)
        val plan = WallTransition.planWallWave(
            changes = listOf(
                WallTransition.FlipSlotChange(cornerSlot, "a", "b"),
                WallTransition.FlipSlotChange(farSlot, "a", "b"),
                WallTransition.FlipSlotChange(slot(2, 0f, 0f), "x", "x"),
            ),
            viewport = viewport,
            visible = visible,
        )
        assertEquals(2, plan.steps.size)
        val near = plan.steps.first { it.key == cornerSlot.key }
        val far = plan.steps.first { it.key == farSlot.key }
        // 近的晚出场、早入场；远的先在出场波次里抬走、晚落回。
        assertEquals(BravaisMotion.WAVE_MAX_DELAY_MS, near.outDelay)
        assertEquals(BravaisMotion.WAVE_EXIT_TOTAL_MS, near.inDelay)
        // 10 格远处 stagger = min(340, 10 × 30) = 300 → outDelay = 340 − 300 = 40。
        assertEquals(40, far.outDelay)
        assertEquals(BravaisMotion.WAVE_EXIT_TOTAL_MS + 300, far.inDelay)
        assertEquals(far.inDelay + BravaisMotion.WAVE_IN_MS, plan.durationMs)
    }

    @Test
    fun `planWallWave swaps offscreen and overflow slots and reports zero duration when idle`() {
        val viewport = WallTransition.Bounds(0f, 500f, 0f, 500f)
        val visible = WallTransition.Bounds(-100f, 600f, -100f, 600f)
        val plan = WallTransition.planWallWave(
            changes = listOf(
                WallTransition.FlipSlotChange(slot(0, 0f, 0f), "a", "b"),
                WallTransition.FlipSlotChange(slot(1, 0f, 0f), "a", "b"),
                WallTransition.FlipSlotChange(slot(2, 0f, 0f), "c", "d"),
                WallTransition.FlipSlotChange(slot(3, 900f, 0f), "c", "d"),
            ),
            viewport = viewport,
            visible = visible,
            maxTiles = 2,
        )
        assertEquals(2, plan.steps.size)
        assertEquals(2, plan.swaps.size)

        val idle = WallTransition.planWallWave(
            changes = listOf(WallTransition.FlipSlotChange(slot(0, 0f, 0f), "same", "same")),
            viewport = viewport,
            visible = visible,
        )
        assertTrue(idle.steps.isEmpty())
        assertEquals(0, idle.durationMs)
    }

    @Test
    fun `resolveTileTransition distinguishes none flip fade and swap`() {
        val step = WallTransition.FlipStep("k", "to", 0f, 1)
        assertEquals(WallTransition.TileTransition.NONE, WallTransition.resolveTileTransition("a", "a", null, false))
        assertEquals(WallTransition.TileTransition.FLIP, WallTransition.resolveTileTransition("a", "to", step, false))
        assertEquals(WallTransition.TileTransition.FADE, WallTransition.resolveTileTransition("a", "to", step, true))
        assertEquals(WallTransition.TileTransition.SWAP, WallTransition.resolveTileTransition("a", "other", step, false))
        assertEquals(WallTransition.TileTransition.SWAP, WallTransition.resolveTileTransition("a", "to", null, false))
    }

    @Test
    fun `entrance delay uses diagonal stagger and is zero when reduced`() {
        val corner = WallTransition.Corner(0f, 0f)
        val far = slot(0, BravaisMetrics.PITCH * 3, BravaisMetrics.PITCH * 2)
        assertNotNull(WallTransition.entranceDelayMs(far, corner, false))
        assertTrue(WallTransition.entranceDelayMs(far, corner, false) > 0)
        assertEquals(0, WallTransition.entranceDelayMs(far, corner, true))
    }
}
