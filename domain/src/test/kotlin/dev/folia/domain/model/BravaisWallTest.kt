package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 契约 12 号 §2/§3 的几何自检：模板铺满、朝向稳定、无限拼贴覆盖、窗位洗牌、透光面。
 */
class BravaisWallTest {

    @Test
    fun `每套模板的每种镜像都正好铺满 12x8 的块`() {
        // 16 种朝向都要按格子逐一覆盖，且不重叠——这是「块 = 12 slot，没有砖缝」的前提。
        for (column in 0 until 4) {
            for (row in 0 until 16) {
                val grid = Array(BravaisMetrics.BLOCK_ROWS) { BooleanArray(BravaisMetrics.BLOCK_COLS) }
                val slots = BravaisWall.template(column, row)
                assertEquals(12, slots.size)
                slots.forEach { rect ->
                    for (y in rect.y until rect.y + rect.rows) {
                        for (x in rect.x until rect.x + rect.cols) {
                            assertTrue("越界 ($x,$y)", x in 0 until BravaisMetrics.BLOCK_COLS && y in 0 until BravaisMetrics.BLOCK_ROWS)
                            assertTrue("重叠 ($x,$y) 朝向 ${BravaisWall.orientation(column, row)}", !grid[y][x])
                            grid[y][x] = true
                        }
                    }
                }
                assertTrue("有空格 朝向 ${BravaisWall.orientation(column, row)}", grid.all { rowCells -> rowCells.all { it } })
            }
        }
    }

    @Test
    fun `朝向对同一坐标稳定、相邻块不同`() {
        assertEquals(BravaisWall.orientation(3, 5), BravaisWall.orientation(3, 5))
        // 模板按 column + row × 2 递推：右邻与下邻必然换模板。
        assertTrue(BravaisWall.orientation(0, 0) / 4 != BravaisWall.orientation(1, 0) / 4)
        assertTrue(BravaisWall.orientation(0, 0) / 4 != BravaisWall.orientation(0, 1) / 4)
    }

    @Test
    fun `书脊与集合页保持原版 4x2 块周期`() {
        // GRID 是首页 / 集合页在用的排布，必须与 sonnet blockTemplates 原版逐位一致：
        // 模板 = (column + row × 2) % 4，横向隔 4 块、纵向隔 2 块回到同一套。
        for (column in -6..6) {
            for (row in -4..4) {
                assertEquals(
                    "块 ($column,$row) 的模板不是原版递推",
                    ((column + row * 2) % 4 + 4) % 4,
                    BravaisWall.orientation(column, row) / 4,
                )
            }
        }
    }

    @Test
    fun `队列拼贴的排布打破 4x2 周期`() {
        // SCATTER 下不该再按 4 块 / 2 块复读：抽查一圈，至少要有几处与 GRID 不同。
        var differences = 0
        for (column in 0..7) {
            for (row in 0..5) {
                if (BravaisWall.orientation(column, row, BravaisLayoutStyle.SCATTER) !=
                    BravaisWall.orientation(column, row, BravaisLayoutStyle.GRID)
                ) {
                    differences += 1
                }
            }
        }
        assertTrue("SCATTER 与 GRID 应有大量不同，实际 $differences / 48", differences > 24)
    }

    @Test
    fun `slot 的世界坐标按 pitch 展开、宽高扣掉格缝`() {
        // 不假设 (0,0) 用哪套模板：按它实际用的那套反查格子数。
        val slot = BravaisWall.blockSlots(0, 0).first()
        val rect = BravaisWall.template(0, 0)[slot.slotIndex]
        assertEquals(rect.x * BravaisMetrics.PITCH, slot.x, 0.001f)
        assertEquals(rect.y * BravaisMetrics.PITCH, slot.y, 0.001f)
        assertEquals(rect.cols * BravaisMetrics.PITCH - BravaisMetrics.GAP, slot.width, 0.001f)
        assertEquals(rect.rows * BravaisMetrics.PITCH - BravaisMetrics.GAP, slot.height, 0.001f)

        val second = BravaisWall.blockSlots(1, 0)
        assertTrue(second.all { it.x >= BravaisMetrics.blockWidth })
    }

    @Test
    fun `块内 12 个槽位映射到 12 首不同的歌`() {
        // 块内移位必须是双射：否则两首歌会挤进同一格、另有格子空着。
        // GRID 是恒等，SCATTER 才真的移位——两种都要满足。
        for (style in BravaisLayoutStyle.entries) {
            for (column in -3..3) {
                for (row in -3..3) {
                    val indices = BravaisWall.blockSlots(column, row, style)
                        .mapNotNull { BravaisWall.wrapIndex(it, 24, 0, style) }
                    assertEquals(12, indices.size)
                    assertEquals("$style 块 ($column,$row) 有重复", 12, indices.toSet().size)
                }
            }
        }
    }

    @Test
    fun `只有队列拼贴做块内移位`() {
        // 书脊 / 集合页的块内落位必须与 slotIndex 一一对应，位置关系才有意义；
        // 歌词墙才需要错开，让同一首别总落在同形状的格子上。
        val slot = BravaisWall.blockSlots(2, 1).first()
        assertEquals(0, BravaisWall.wrapIndex(slot, 24, 0, BravaisLayoutStyle.GRID))
        // 逐块看「第几个格 → 显示第几首」：GRID 必须恒等，SCATTER 至少有一块错开。
        fun seats(column: Int, row: Int, style: BravaisLayoutStyle): List<Int> {
            val slots = BravaisWall.blockSlots(column, row, style)
            return slots.indices.map { index ->
                BravaisWall.wrapIndex(slots[index], 24, 0, style)!! % 12
            }
        }
        for (column in -2..2) for (row in -2..2) {
            assertEquals(
                "GRID 块 ($column,$row) 的落位应与序号一致",
                (0 until 12).toList(),
                seats(column, row, BravaisLayoutStyle.GRID),
            )
        }
        val shifted = (-2..2).flatMap { column ->
            (-2..2).map { row -> seats(column, row, BravaisLayoutStyle.SCATTER) }
        }
        assertTrue(
            "SCATTER 应至少有一块错开落位",
            shifted.any { seat -> seat.withIndex().any { (position, item) -> position != item } },
        )
    }

    @Test
    fun `负块坐标也取到合法模板`() {
        val slots = BravaisWall.blockSlots(-2, -3)
        assertEquals(12, slots.size)
        assertTrue(slots.all { it.x < 0f && it.y < 0f })
    }

    @Test
    fun `无限拼贴让每一项至少出现一次`() {
        for (count in 1..30) {
            val seen = HashSet<Int>()
            val period = BravaisWall.wrapPeriod(count, 0)
            for (row in 0 until period.blockRows) {
                for (column in 0 until period.blocksPerRow) {
                    BravaisWall.blockSlots(column, row).forEach { slot ->
                        BravaisWall.wrapIndex(slot, count, 0)?.let { seen += it }
                    }
                }
            }
            assertEquals("itemCount=$count 没有盖满", count, seen.size)
        }
    }

    @Test
    fun `起点偏移让起点 slot 显示第 0 项`() {
        val start = BravaisWall.blockSlots(0, 0)[2]
        for (count in 1..12) {
            val offset = BravaisWall.startWrapOffset(start, count, 0)
            assertEquals(0, BravaisWall.itemIndex(start, count, 0, offset))
        }
    }

    @Test
    fun `部分透明的窗是洗牌前缀：k 加一只多扣一个，且窗位不显示内容`() {
        val shuffle = BravaisWall.slotShuffle(1, 2)
        assertEquals(12, shuffle.distinct().size)
        for (k in 1..6) {
            val reserved = BravaisWall.reservedSlots(1, 2, k)
            assertEquals(k, reserved.size)
            assertEquals(shuffle.take(k), reserved)
        }
        val mask = BravaisWall.reservedMask(1, 2, 3)
        BravaisWall.blockSlots(1, 2).forEachIndexed { index, slot ->
            if (mask[index]) assertNull(BravaisWall.wrapIndex(slot, 10, 3))
        }
    }

    @Test
    fun `开窗后内容会跳过窗位、块容量减少`() {
        val period = BravaisWall.wrapPeriod(24, 4)
        assertEquals(8, period.perBlock)
        val filled = BravaisWall.blockSlots(0, 0).count { BravaisWall.wrapIndex(it, 24, 4) != null }
        assertEquals(8, filled)
    }

    @Test
    fun `缩放档位按视口宽度断点`() {
        assertEquals(0.44f, BravaisMetrics.scaleFor(390f))
        assertEquals(0.54f, BravaisMetrics.scaleFor(900f))
        assertEquals(0.65f, BravaisMetrics.scaleFor(1200f))
    }

    @Test
    fun `队列拼贴的档位比集合页大一档，横屏按短边压回竖屏档`() {
        // sonnet PosterWall.getScale：0.52 / 0.64 / 0.76。
        assertEquals(0.52f, BravaisMetrics.scaleFor(390f, 844f, BravaisScalePolicy.LATTICE))
        assertEquals(0.64f, BravaisMetrics.scaleFor(900f, 1200f, BravaisScalePolicy.LATTICE))
        assertEquals(0.76f, BravaisMetrics.scaleFor(1280f, 900f, BravaisScalePolicy.LATTICE))
        // 手机横屏：宽落进桌面档，短边 < 480 要压回 0.52，否则磁贴大 23%、可见范围小一截。
        assertEquals(0.52f, BravaisMetrics.scaleFor(844f, 390f, BravaisScalePolicy.LATTICE))
        // 集合页不看短边。
        assertEquals(0.54f, BravaisMetrics.scaleFor(844f, 390f, BravaisScalePolicy.BRAVAIS))
    }

    @Test
    fun `透光面规则：实色全画框、全透明内容只留标题、窗只来自部分透明`() {
        assertEquals(BravaisTileKind.CONTENT, BravaisWall.tileKind(hasItem = true, reserved = true))
        assertEquals(BravaisTileKind.WINDOW, BravaisWall.tileKind(hasItem = false, reserved = true))
        assertEquals(BravaisTileKind.WALL, BravaisWall.tileKind(hasItem = false, reserved = false))

        assertTrue(BravaisWall.isSeeThrough(LibraryWallLook.CLEAR, BravaisTileKind.CONTENT))
        assertTrue(!BravaisWall.isSeeThrough(LibraryWallLook.PARTIAL, BravaisTileKind.CONTENT))
        assertTrue(BravaisWall.isPlateHole(BravaisTileKind.WINDOW, seeThrough = false))
        assertTrue(BravaisWall.isPlateHole(BravaisTileKind.CONTENT, seeThrough = true))
        assertTrue(!BravaisWall.drawsPlates(LibraryWallLook.SOLID))
        assertTrue(BravaisWall.drawsPlates(LibraryWallLook.PARTIAL))
    }

    @Test
    fun `世界层 transform 是墙与磁贴共用的一份`() {
        val transform = BravaisWorldTransform(scale = 0.5f, x = 10f, y = 20f)
        assertEquals(60f, transform.screenX(100f), 0.001f)
        assertEquals(70f, transform.screenY(100f), 0.001f)
    }

    @Test
    fun `nearestSlotFor 返回的槽位确实显示这一项`() {
        // 队列拼贴按这个函数摆相机：返回的 slot 必须真的属于该项，否则镜头会落到别的卡上。
        for (itemCount in listOf(1, 3, 12, 18, 40)) {
            for (item in 0 until itemCount) {
                val slot = BravaisWall.nearestSlotFor(item, itemCount, reservedPerBlock = 0, nearX = 0f, nearY = 0f)
                assertTrue("itemCount=$itemCount item=$item 应当能找到槽位", slot != null)
                assertEquals(
                    "itemCount=$itemCount item=$item 的槽位显示的是别的项",
                    item,
                    BravaisWall.wrapIndex(slot!!, itemCount, reservedPerBlock = 0),
                )
            }
        }
    }

    @Test
    fun `nearestSlotFor 取离视点最近的那个周期副本`() {
        val itemCount = 18
        val item = 5
        for (near in listOf(0f to 0f, 900f to -400f, -2600f to 1500f)) {
            val slot = BravaisWall.nearestSlotFor(item, itemCount, 0, near.first, near.second)!!

            // 暴力枚举若干周期，找真正的最近副本。
            var bestKey = ""
            var bestDistance = Float.MAX_VALUE
            for (column in -6..6) {
                for (row in -4..4) {
                    BravaisWall.blockSlots(column, row).forEach { candidate ->
                        if (BravaisWall.wrapIndex(candidate, itemCount, 0) != item) return@forEach
                        val dx = candidate.centerX - near.first
                        val dy = candidate.centerY - near.second
                        val distance = dx * dx + dy * dy
                        if (distance < bestDistance) {
                            bestDistance = distance
                            bestKey = candidate.key
                        }
                    }
                }
            }
            // 周期副本里可能有多个等距解（镜像位置），只要求挑中的距离等于最小距离。
            val dx = slot.centerX - near.first
            val dy = slot.centerY - near.second
            assertEquals("near=$near 没挑到最近的副本", bestDistance, dx * dx + dy * dy, 0.5f)
            assertEquals(item, BravaisWall.wrapIndex(slot, itemCount, 0))
        }
    }
}
