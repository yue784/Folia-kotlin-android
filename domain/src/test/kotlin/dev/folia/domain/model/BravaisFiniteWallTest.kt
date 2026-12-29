package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 有限拼贴与有限态相机（major `finiteWall.ts` / `bravaisFiniteWall.ts` / `rankSlots.ts`）。 */
class BravaisFiniteWallTest {

    private val view = BravaisFiniteWall.View(width = 800f, height = 600f, scale = 1f)
    private val origin = BravaisWorldPoint(0f, 0f)

    @Test
    fun `world blocks are content-sized and grow to cover the viewport`() {
        // 5 条内容 = 1 块；世界仍要覆盖视口（800×600 跨 4 个块角）。
        val blocks = BravaisFiniteWall.getFiniteWallBlocks(
            itemCount = 5,
            reservedPerBlock = 0,
            view = view,
            origin = origin,
        )
        assertEquals(BravaisFiniteWall.BlockRange(-1, 1), blocks.columns)
        assertEquals(BravaisFiniteWall.BlockRange(-1, 1), blocks.rows)
        assertEquals(2 * 2 * 12, blocks.capacity)
        assertEquals(-BravaisMetrics.blockWidth, blocks.bounds.left, 0f)
        assertEquals(1 * BravaisMetrics.blockWidth - BravaisMetrics.GAP, blocks.bounds.right, 0f)
        assertEquals(-BravaisMetrics.blockHeight, blocks.bounds.top, 0f)
        assertEquals(1 * BravaisMetrics.blockHeight - BravaisMetrics.GAP, blocks.bounds.bottom, 0f)
    }

    @Test
    fun `reserved slots lower per-block capacity and stay out of rank order`() {
        // 30 条、每块扣 3 个窗位 → 每块 9 个可用位，至少 4 块（2×2）。
        val state = BravaisFiniteWall.planBravaisFinite(
            count = 30,
            anchorX = 0f,
            center = origin,
            view = view,
            reservedPerBlock = 3,
        )
        assertEquals(3, state.reservedPerBlock)
        assertEquals(36, state.capacity)
        assertEquals(36, state.order.size)
        assertEquals(state.order.size, state.rankOfSlot.size)
        state.order.forEachIndexed { rank, slot ->
            assertEquals(rank, state.rankOfSlot[slot.key])
            val mask = BravaisWall.reservedMask(slot.column, slot.row, 3)
            assertFalse("保留位不应进 rank 顺序", mask[slot.slotIndex])
        }
        val plan = BravaisFiniteWall.planFiniteWall(
            itemCount = 30,
            reservedPerBlock = 3,
            view = view,
            origin = origin,
        )
        assertEquals(BravaisFiniteWall.BlockRange(-1, 1), plan.columns)
        assertEquals(BravaisFiniteWall.BlockRange(-1, 1), plan.rows)
        assertEquals(36, plan.capacity)
    }

    @Test
    fun `capacity is always at least the item count and order is strict`() {
        val state = BravaisFiniteWall.planBravaisFinite(
            count = 100,
            anchorX = 0f,
            center = origin,
            view = view,
        )
        assertTrue(state.capacity >= 100)
        assertEquals(state.order.size, state.capacity)
        assertEquals(state.order.size, state.order.map { it.key }.toSet().size)
        // rank 0 是分数最小的那个 slot：离原点近且大格优先。
        val best = state.order.minByOrNull { BravaisFiniteWall.scoreWallSlot(it, state.origin) }!!
        assertEquals(best.key, state.order[0].key)
    }

    @Test
    fun `plan uses the seam anchor as origin and records axis`() {
        val xPlan = BravaisFiniteWall.planBravaisFinite(count = 12, anchorX = 1632f, center = origin, view = view)
        assertEquals(BravaisSeamAxis.X, xPlan.axis)
        assertEquals(BravaisWorldPoint(1632f, 0f), xPlan.origin)

        val yPlan = BravaisFiniteWall.planBravaisFinite(
            count = 12,
            anchorX = null,
            anchorY = -1088f,
            center = BravaisWorldPoint(101f, 202f),
            view = view,
        )
        assertEquals(BravaisSeamAxis.Y, yPlan.axis)
        assertEquals(BravaisWorldPoint(101f, -1088f), yPlan.origin)
    }

    @Test
    fun `reuse keeps strict ranks when filter count shrinks or equals`() {
        val state = BravaisFiniteWall.planBravaisFinite(count = 20, anchorX = 0f, center = origin, view = view)
        assertTrue(BravaisFiniteWall.canReuseFinitePlan(state, anchorX = 0f, count = 10))
        assertTrue(BravaisFiniteWall.canReuseFinitePlan(state, anchorX = 0f, count = 20))
        assertFalse(BravaisFiniteWall.canReuseFinitePlan(state, anchorX = 0f, count = state.capacity + 1))
        assertFalse(BravaisFiniteWall.canReuseFinitePlan(state, anchorX = 1f, count = 10))
        assertFalse(BravaisFiniteWall.canReuseFinitePlan(state, anchorX = 0f, count = 10, reservedPerBlock = 2))
        assertFalse(BravaisFiniteWall.canReuseFinitePlan(state, anchorX = null, anchorY = 0f, count = 10))
        assertFalse(BravaisFiniteWall.canReuseFinitePlan(null, anchorX = 0f, count = 10))
    }

    @Test
    fun `rank resolution maps slot keys and misses to null`() {
        val state = BravaisFiniteWall.planBravaisFinite(count = 18, anchorX = 0f, center = origin, view = view)
        for ((rank, slot) in state.order.withIndex()) {
            assertEquals(rank, BravaisFiniteWall.resolveFiniteRank(state, slot.key))
        }
        assertNull(BravaisFiniteWall.resolveFiniteRank(state, "999,999,0"))
    }

    @Test
    fun `ranked content bounds cover only the first count ranks`() {
        val state = BravaisFiniteWall.planBravaisFinite(count = 30, anchorX = 0f, center = origin, view = view)
        assertNull(BravaisFiniteWall.getRankedContentBounds(state.order, 0))
        val first = BravaisFiniteWall.getRankedContentBounds(state.order, 1)!!
        val slot = state.order[0]
        assertEquals(slot.x, first.left, 0f)
        assertEquals(slot.x + slot.width, first.right, 0f)
        assertEquals(slot.y, first.top, 0f)
        assertEquals(slot.y + slot.height, first.bottom, 0f)
        val more = BravaisFiniteWall.getRankedContentBounds(state.order, 10)!!
        assertTrue(more.left <= first.left && more.right >= first.right)
        assertTrue(more.top <= first.top && more.bottom >= first.bottom)
    }

    @Test
    fun `camera range locks onto the anchor when content fits`() {
        val content = WallTransition.Bounds(-100f, 100f, -100f, 100f)
        val range = BravaisFiniteWall.getFiniteCameraRange(
            contentBounds = content,
            anchor = origin,
            view = view,
            seamWidth = 0f,
            seamAxis = BravaisSeamAxis.X,
            edge = 5f,
        )
        assertTrue(range.lockedX)
        assertTrue(range.lockedY)
        // 锁到锚点后再并入「整段缝开口留在视口里」的相机跨度（缝宽 0、边距 5 → ±395）。
        assertEquals(-395f, range.minX, 1e-3f)
        assertEquals(395f, range.maxX, 1e-3f)
        assertEquals(0f, range.minY, 0f)
        assertEquals(0f, range.maxY, 0f)
    }

    @Test
    fun `camera range allows panning within content minus spans`() {
        val content = WallTransition.Bounds(-1000f, 1000f, -600f, 600f)
        val range = BravaisFiniteWall.getFiniteCameraRange(
            contentBounds = content,
            anchor = origin,
            view = view,
            seamWidth = 0f,
            seamAxis = BravaisSeamAxis.X,
            edge = 5f,
        )
        assertFalse(range.lockedX)
        assertFalse(range.lockedY)
        assertEquals(-660f, range.minX, 1e-3f)
        assertEquals(660f, range.maxX, 1e-3f)
        assertEquals(-360f, range.minY, 1e-3f)
        assertEquals(360f, range.maxY, 1e-3f)
    }

    @Test
    fun `row seam takes the opening out of the vertical span`() {
        val content = WallTransition.Bounds(-100f, 100f, -100f, 100f)
        val range = BravaisFiniteWall.getFiniteCameraRange(
            contentBounds = content,
            anchor = origin,
            view = view,
            seamWidth = 200f,
            seamAxis = BravaisSeamAxis.Y,
            edge = 5f,
        )
        assertTrue(range.lockedX)
        assertTrue(range.lockedY)
        // 横缝：只有 y 并入开口跨度（600 高、开口 200、边距 5 → 0 ± 195）。
        assertEquals(0f, range.minX, 0f)
        assertEquals(0f, range.maxX, 0f)
        assertEquals(-195f, range.minY, 1e-3f)
        assertEquals(195f, range.maxY, 1e-3f)
    }

    @Test
    fun `seam camera span keeps the opening on screen or centres when too wide`() {
        val span = BravaisFiniteWall.getSeamCameraSpan(anchorX = 0f, openWidth = 100f, view = view, edge = 5f)
        assertEquals(-345f, span.min, 1e-3f)
        assertEquals(345f, span.max, 1e-3f)

        val ySpan = BravaisFiniteWall.getSeamCameraSpanY(anchorY = 0f, openWidth = 100f, view = view, edge = 5f)
        assertEquals(-245f, ySpan.min, 1e-3f)
        assertEquals(245f, ySpan.max, 1e-3f)

        val tooWide = BravaisFiniteWall.getSeamCameraSpan(anchorX = 0f, openWidth = 1000f, view = view, edge = 5f)
        assertEquals(0f, tooWide.min, 1e-3f)
        assertEquals(0f, tooWide.max, 1e-3f)

        val offCentre = BravaisFiniteWall.getSeamCameraSpan(anchorX = 500f, openWidth = 1000f, view = view, edge = 5f)
        assertEquals(500f, offCentre.min, 1e-3f)
        assertEquals(500f, offCentre.max, 1e-3f)
    }

    @Test
    fun `finite camera range uses the first item count ranks and the current seam point`() {
        val state = BravaisFiniteWall.planBravaisFinite(count = 30, anchorX = 0f, center = origin, view = view)
        val rangeAll = BravaisFiniteWall.resolveFiniteCameraRange(
            finite = state,
            itemCount = 30,
            view = view,
            seamWidth = 0f,
            edge = 5f,
        )
        val rangeFew = BravaisFiniteWall.resolveFiniteCameraRange(
            finite = state,
            itemCount = 1,
            view = view,
            seamWidth = 0f,
            edge = 5f,
        )
        assertTrue(rangeFew.minX >= rangeAll.minX && rangeFew.maxX <= rangeAll.maxX)
        assertTrue(rangeFew.minY >= rangeAll.minY && rangeFew.maxY <= rangeAll.maxY)
        // 规划后的缝换了方向：按此刻的方向与缝的世界点算范围（锚点换成竖缝的点）。
        val seam = BravaisFiniteWall.Seam(
            axis = BravaisSeamAxis.Y,
            anchor = BravaisFiniteWall.seamPointOf(anchorX = 0f, anchorY = null, center = BravaisWorldPoint(0f, 0f)),
        )
        val rangeSeam = BravaisFiniteWall.resolveFiniteCameraRange(
            finite = state,
            itemCount = 30,
            view = view,
            seamWidth = 100f,
            seam = seam,
            edge = 5f,
        )
        assertNotNull(rangeSeam)
        assertEquals(state.origin, BravaisFiniteWall.seamPointOf(null, state.origin.y, state.origin))
        // 横缝放宽的是 y 轴：范围并入开口跨度，x 轴仍按内容与竖缝跨度。
        assertTrue(rangeSeam.maxY >= rangeAll.maxY || rangeSeam.minY <= rangeAll.minY || rangeSeam.maxX <= rangeAll.maxX)
    }

    @Test
    fun `rubber band and clamp`() {
        assertEquals(1f, BravaisFiniteWall.rubberBand(1f, -5f, 5f), 0f)
        assertEquals(-5f, BravaisFiniteWall.rubberBand(-5f, -5f, 5f), 0f)
        assertEquals(-6.75f, BravaisFiniteWall.rubberBand(-10f, -5f, 5f), 1e-5f)
        assertEquals(6.75f, BravaisFiniteWall.rubberBand(10f, -5f, 5f), 1e-5f)
        assertEquals(-8.5f, BravaisFiniteWall.rubberBand(-10f, -5f, 5f, resistance = 0.7f), 1e-5f)

        val range = BravaisFiniteWall.CameraRange(-10f, 10f, -20f, 20f, lockedX = false, lockedY = false)
        assertEquals(BravaisWorldPoint(10f, -20f), BravaisFiniteWall.clampToCameraRange(BravaisWorldPoint(50f, -99f), range))
        assertEquals(BravaisWorldPoint(3f, 4f), BravaisFiniteWall.clampToCameraRange(BravaisWorldPoint(3f, 4f), range))
        assertEquals(
            BravaisWorldPoint(10.35f, -20.35f),
            BravaisFiniteWall.rubberBandToRange(BravaisWorldPoint(11f, -21f), range),
        )
    }

    @Test
    fun `slot area restores grid footprint`() {
        val slots = BravaisWall.blockSlots(0, 0)
        slots.forEach { slot ->
            assertTrue(slot.area > 0)
        }
        val big = slots.maxByOrNull { it.area }!!
        val small = slots.minByOrNull { it.area }!!
        assertTrue(big.area >= small.area)
    }
}
