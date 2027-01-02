package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 队列拼贴：形态解析、无限墙周期几何、展开块重排与方向导航（电台几何见 `RadioWallTest`）。 */
class LatticeLayoutTest {

    private val metrics = WallMetrics()
    private val geometry = LatticeQueueLayout.geometry(totalEntries = 24, metrics = metrics)
    private val pitch = LatticeQueueLayout.getPitch(metrics)

    @Test
    fun `进入视图与形态解析对未知值回退默认`() {
        assertEquals(PlaybackEntryView.LATTICE, PlaybackEntryView.fromId("lattice"))
        assertEquals(PlaybackEntryView.PLAYER, PlaybackEntryView.fromId("nope"))
        assertEquals(PlaybackEntryView.PLAYER, PlaybackEntryView.fromId(null))
        assertEquals(LatticeWallForm.RADIO, LatticeWallForm.fromId("radio"))
        assertEquals(LatticeWallForm.POSTER, LatticeWallForm.fromId("poster"))
        assertEquals(LatticeWallForm.POSTER, LatticeWallForm.fromId("wall"))
        assertEquals(LatticeWallForm.POSTER, LatticeWallForm.fromId("nope"))
        assertEquals(LatticeWallForm.POSTER, LatticeWallForm.fromId(null))
    }

    @Test
    fun `周期几何按 12 个槽位一块推算`() {
        val pitch = LatticeQueueLayout.getPitch(metrics)
        assertEquals(128f, metrics.cellSize, 0f)
        assertEquals(8f, metrics.gap, 0f)
        assertEquals(136f, pitch, 0f)

        val single = LatticeQueueLayout.geometry(10, metrics)
        assertEquals(1, single.blocksPerRow)
        assertEquals(1, single.blockRows)
        assertEquals(12, single.cellSlots)
        assertEquals(12 * pitch, single.blockWidth, 0f)
        assertEquals(8 * pitch, single.blockHeight, 0f)

        // 24 首要 2 块：横向偏好 2.2 下排成 2 列 1 行。
        assertEquals(2, geometry.blocksPerRow)
        assertEquals(1, geometry.blockRows)
        assertEquals(24, geometry.cellSlots)
        assertEquals(2 * 12 * pitch, geometry.cellWidth, 0f)
        assertEquals(1 * 8 * pitch, geometry.cellHeight, 0f)
    }

    @Test
    fun `实例按模板落位并按格数扣缝`() {
        val instance = LatticeQueueLayout.locateInstanceAt(geometry, 24, 0, 0, 0, metrics)!!
        val slot = BravaisWall.template(0, 0)[0]
        assertEquals(0, instance.queueIndex)
        assertEquals("0:0:0", instance.instanceId)
        assertEquals(slot.x * pitch, instance.x, 0.001f)
        assertEquals(slot.y * pitch, instance.y, 0.001f)
        assertEquals(slot.cols * pitch - metrics.gap, instance.width, 0.001f)
        assertEquals(slot.rows * pitch - metrics.gap, instance.height, 0.001f)

        // 下一份周期的同一座位只是平移一整格宽度。
        val repeat = LatticeQueueLayout.locateInstanceAt(geometry, 24, 2, 0, 0, metrics)!!
        assertEquals(1, repeat.repeatX)
        assertEquals(instance.queueIndex, repeat.queueIndex)
        assertEquals(instance.x + geometry.cellWidth, repeat.x, 0.001f)
        assertEquals("0:1:0", repeat.instanceId)

        // 负块坐标也合法。
        assertNotNull(LatticeQueueLayout.locateInstanceAt(geometry, 24, -1, -1, 0, metrics))
        assertNull(LatticeQueueLayout.locateInstanceAt(geometry, 0, 0, 0, 0, metrics))
        assertNull(LatticeQueueLayout.locateInstanceAt(geometry, 24, 0, 0, 12, metrics))
    }

    @Test
    fun `块坐标可从实例反推`() {
        val instance = LatticeQueueLayout.locateInstanceAt(geometry, 24, 3, 2, 5, metrics)!!
        val (column, row, slotIndex) = LatticeQueueLayout.instanceBlock(geometry, instance)
        assertEquals(3, column)
        assertEquals(2, row)
        assertEquals(5, slotIndex)
    }

    @Test
    fun `最近副本落在离世界点最近的那个周期`() {
        val near = LatticeQueueLayout.locateNearestInstance(geometry, 24, 0, 3000f, 1000f, metrics)!!
        assertEquals(0, near.queueIndex)
        // 24 首时每格 24 个座位、每首正好一个座位；点靠近哪份周期就取哪份。
        assertEquals(0, near.cellSlot)
        assertNull(LatticeQueueLayout.locateNearestInstance(geometry, 0, 0, 0f, 0f, metrics))
        assertNull(LatticeQueueLayout.locateNearestInstance(geometry, 24, 24, 0f, 0f, metrics))

        // 队列不足一格时一首占多个座位：逐座挑最近的那份。
        val small = LatticeQueueLayout.geometry(totalEntries = 5, metrics = metrics)
        val seats = listOf(0, 5, 10).map { cellSlot ->
            LatticeQueueLayout.locateInstanceAt(small, 5, 0, 0, cellSlot, metrics)!!
        }
        val targetX = seats[2].x + seats[2].width / 2f + 10f
        val picked = LatticeQueueLayout.locateNearestInstance(small, 5, 0, targetX, seats[2].y + 1f, metrics)!!
        assertEquals(10, picked.cellSlot)
    }

    @Test
    fun `视口裁剪只返回相交且不超过上限的实例`() {
        val bounds = WallBounds(left = 0f, right = 800f, top = 0f, bottom = 600f)
        val instances = LatticeQueueLayout.layoutLattice(geometry, 24, bounds, overscan = 0f, metrics = metrics)
        assertTrue(instances.isNotEmpty())
        assertTrue(instances.all { LatticeQueueLayout.overlaps(LatticeQueueLayout.toBounds(it), bounds) })

        val huge = WallBounds(left = -100000f, right = 100000f, top = -100000f, bottom = 100000f)
        val capped = LatticeQueueLayout.layoutLattice(geometry, 24, huge, overscan = 0f, metrics = metrics)
        assertEquals(LatticeQueueLayout.MAX_RENDERED_INSTANCES, capped.size)
        assertTrue(LatticeQueueLayout.layoutLattice(geometry, 0, bounds, 0f, metrics).isEmpty())
    }

    @Test
    fun `展开块重排保留块的占位且展开卡为 6x6`() {
        val active = LatticeQueueLayout.locateInstanceAt(geometry, 24, 0, 0, 0, metrics)!!
        val grown = LatticeQueueLayout.layoutExpandedBlock(geometry, 24, active, metrics)
        assertEquals(12, grown.size)
        val expanded = grown[active.instanceId]!!
        assertEquals(0f, expanded.x, 0f)
        assertEquals(0f, expanded.y, 0f)
        assertEquals(6 * pitch - metrics.gap, expanded.width, 0f)
        assertEquals(6 * pitch - metrics.gap, expanded.height, 0f)
        // 块外实例不在表内。
        assertTrue(grown.keys.all { it.endsWith(":0:0") })
    }

    @Test
    fun `方向导航一步落到相邻卡而不是斜角`() {
        val from = LatticeQueueLayout.locateInstanceAt(geometry, 24, 0, 0, 0, metrics)!!
        val right = LatticeQueueLayout.findAdjacentInstance(
            from,
            WallDirection.RIGHT,
            geometry,
            24,
            metrics,
        )
        assertNotNull(right)
        assertEquals("1:0:0", right!!.instanceId)

        // 左侧没有块时也能跨进负块坐标（无限墙没有边）。
        val left = LatticeQueueLayout.findAdjacentInstance(
            from,
            WallDirection.LEFT,
            geometry,
            24,
            metrics,
        )
        assertNotNull(left)
        assertTrue(left!!.x < from.x)
    }

    @Test
    fun `展开块内按重排后的矩形导航`() {
        val from = LatticeQueueLayout.locateInstanceAt(geometry, 24, 0, 0, 0, metrics)!!
        val grown = LatticeQueueLayout.layoutExpandedBlock(geometry, 24, from, metrics)
        // 展开后 6x6 占满左半块；右边仍在原位，一步向右应落到重排表里的那张。
        val right = LatticeQueueLayout.findAdjacentInstance(
            from,
            WallDirection.RIGHT,
            geometry,
            24,
            metrics,
            rendered = grown,
        )
        assertNotNull(right)
        val drawn = grown[right!!.instanceId]!!
        assertTrue(drawn.x >= from.x + grown[from.instanceId]!!.width)
    }

    @Test
    fun `最近实例按中心距挑选`() {
        val list = listOf(
            LatticeQueueLayout.locateInstanceAt(geometry, 24, 0, 0, 0, metrics)!!,
            LatticeQueueLayout.locateInstanceAt(geometry, 24, 0, 0, 1, metrics)!!,
        )
        val nearest = LatticeQueueLayout.findNearestInstance(list, 2000f, 2000f) {
            ReflowTile(it.instanceId, it.x, it.y, it.width, it.height)
        }
        assertNotNull(nearest)
    }
}
