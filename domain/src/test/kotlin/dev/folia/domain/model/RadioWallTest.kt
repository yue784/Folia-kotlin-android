package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** 电台墙（移植自 major `radioWallModel.ts`）：取卡、轨道摆位、弧上位置、台线、打码宽度。 */
class RadioWallTest {

    private val phone = RadioWall.metrics(width = 360f, height = 720f)
    private val tablet = RadioWall.metrics(width = 900f, height = 700f)

    private fun tiles(count: Int, nowIndex: Int): List<RadioTile> =
        List(count) { index -> RadioTile(id = "t$index", index = index, isNow = index == nowIndex) }

    @Test
    fun `正中那张居中且是正方卡`() {
        val rect = RadioWall.cardRect(0f, phone)
        assertEquals(180f, rect.centerX, 0.01f)
        assertEquals(720f * RadioWall.CENTER_HEIGHT, rect.centerY, 0.01f)
        assertEquals(rect.width, rect.height, 0.001f)
        assertEquals(0f, rect.rotate, 0.001f)
    }

    @Test
    fun `两边的卡越往外越小越斜越低`() {
        val first = RadioWall.cardRect(1f, tablet)
        val second = RadioWall.cardRect(2f, tablet)
        val third = RadioWall.cardRect(3f, tablet)
        assertTrue(first.width > second.width)
        assertTrue(second.width > third.width)
        assertTrue(first.rotate < second.rotate)
        assertTrue(second.rotate < third.rotate)
        assertTrue(first.centerY < second.centerY)
        // 右侧下沉 + 正倾，左侧镜像
        val left = RadioWall.cardRect(-1f, tablet)
        assertEquals(first.rotate, -left.rotate, 0.001f)
        assertEquals(first.centerY, left.centerY, 0.001f)
        assertEquals(2f * tablet.centerX, first.centerX + left.centerX, 0.5f)
    }

    @Test
    fun `相邻两张卡不重叠`() {
        for (offset in -3 until 3) {
            val a = RadioWall.cardRect(offset.toFloat(), phone)
            val b = RadioWall.cardRect(offset + 1f, phone)
            val overlapX = minOf(a.x + a.width, b.x + b.width) - maxOf(a.x, b.x)
            val overlapY = minOf(a.y + a.height, b.y + b.height) - maxOf(a.y, b.y)
            assertFalse("offset=$offset 两张卡重叠", overlapX > 1f && overlapY > 0f)
        }
    }

    @Test
    fun `逐张变小的幅度不超过档位比例`() {
        val second = RadioWall.cardRect(2f, phone)
        val first = RadioWall.cardRect(1f, phone)
        assertTrue(second.width >= 56f)
        assertTrue(abs(second.width - first.width * RadioWall.CARD_TAPER) <= 1.5f)
    }

    @Test
    fun `取卡左二右三且当前曲在正中`() {
        val cards = RadioWall.buildRadioCards(tiles(10, nowIndex = 4))
        assertEquals(listOf(-2, -1, 0, 1, 2, 3), cards.map { it.offset })
        assertEquals(listOf(2, 3, 4, 5, 6, 7), cards.map { it.index })
        assertEquals("t2", cards[0].key)
        assertEquals(RadioCardRole.NOW, cards.first { it.offset == 0 }.role)
        assertEquals(2, cards.count { it.role == RadioCardRole.PLAYED })
        assertEquals(3, cards.count { it.role == RadioCardRole.UPCOMING })
    }

    @Test
    fun `不循环时到队头队尾就停`() {
        val head = RadioWall.buildRadioCards(tiles(10, nowIndex = 1))
        assertEquals(listOf(-1, 0, 1, 2, 3), head.map { it.offset })
        val tail = RadioWall.buildRadioCards(tiles(10, nowIndex = 8))
        assertEquals(listOf(-2, -1, 0, 1), tail.map { it.offset })
    }

    @Test
    fun `列表循环时两边绕过队头队尾且不重复`() {
        val cards = RadioWall.buildRadioCards(tiles(5, nowIndex = 0), wrap = true)
        assertEquals(listOf(4, 0, 1, 2, 3), cards.map { it.index })
        assertEquals(cards.size, cards.map { it.key }.toSet().size)
        // 队列比视野还短：不会把自己重复摆两次
        val tiny = RadioWall.buildRadioCards(tiles(2, nowIndex = 0), wrap = true)
        assertEquals(listOf(0, 1), tiny.map { it.index })
    }

    @Test
    fun `当前曲不在队列时右边从队首起摆`() {
        val cards = RadioWall.buildRadioCards(tiles(4, nowIndex = -1))
        assertEquals(listOf(0, 1, 2), cards.map { it.index })
        assertTrue(cards.none { it.role == RadioCardRole.NOW })
    }

    @Test
    fun `浏览范围不越过队列两端`() {
        assertEquals(-1..8, RadioWall.radioBrowseRange(tiles(10, 1), wrap = false))
        assertEquals(-8..1, RadioWall.radioBrowseRange(tiles(10, 8), wrap = false))
        // 循环：两边各能绕整整一圈
        assertEquals(-4..4, RadioWall.radioBrowseRange(tiles(5, 2), wrap = true))
    }

    @Test
    fun `摆位优先认正在播那张的旧位置`() {
        val first = RadioWall.buildRadioCards(tiles(10, nowIndex = 4))
        val placed = RadioWall.placeRadioRow(first, null)
        assertEquals(0, placed.anchor)
        assertEquals(0, placed.positions["t4"])

        // 切到下一首：上一行的 t5 原在 anchor+1，整行沿轨道滑过去，anchor 落到 1。
        val next = RadioWall.buildRadioCards(tiles(10, nowIndex = 5))
        val moved = RadioWall.placeRadioRow(next, placed)
        assertEquals(1, moved.anchor)
        assertEquals(1, moved.positions["t5"])
        assertEquals(0, moved.positions["t4"])

        // 往回点：同样认 t4 的旧位置，anchor 回到 0。
        val back = RadioWall.placeRadioRow(first, moved)
        assertEquals(0, back.anchor)
    }

    @Test
    fun `列表循环浏览超过一圈时带圈数作 key 且角色跟随原本那张`() {
        val cards = RadioWall.buildRadioBrowseCards(tiles(5, nowIndex = 2), from = -8, to = 2, wrap = true)
        // 5 首循环：offset -8 对应索引 4 的另一圈。
        val lap = cards.first { it.offset == -8 }
        assertEquals("t4@-2", lap.key)
        assertEquals(4, lap.index)
        assertEquals(RadioCardRole.UPCOMING, lap.role)
        // 平常那一行的卡原样保留。
        assertEquals("t2", cards.first { it.offset == 0 }.key)
        assertEquals(RadioCardRole.NOW, cards.first { it.offset == 0 }.role)
    }

    @Test
    fun `不循环时浏览只向队列两端延伸`() {
        val cards = RadioWall.buildRadioBrowseCards(tiles(10, nowIndex = 1), from = -5, to = 0, wrap = false)
        assertEquals(-1, cards.first().offset)
        assertEquals("t0", cards.first().key)
        // 往左浏览到尽头时左边多摆几张（BROWSE_REACH），队列本身没变长。
        assertTrue(cards.size <= 10)
    }

    @Test
    fun `台线端点正好落在电台带上`() {
        val (cx, cy) = RadioWall.waveCenter(phone)
        val radius = RadioWall.stationRadius(phone)
        for (offset in -3..3) {
            val rect = RadioWall.cardRect(offset.toFloat(), phone)
            val drop = RadioWall.stationDrop(rect, phone)
            if (drop == 0f) continue
            val theta = rect.rotate * Math.PI / 180.0
            val endX = rect.centerX - Math.sin(theta).toFloat() * (rect.height / 2f + drop)
            val endY = rect.centerY + Math.cos(theta).toFloat() * (rect.height / 2f + drop)
            assertEquals(radius.toDouble(), hypot((endX - cx).toDouble(), (endY - cy).toDouble()), 0.6)
        }
    }

    @Test
    fun `手机窄屏正中卡不超出宽度`() {
        assertTrue(phone.nowSize <= 360f - 48f + 0.1f)
        assertTrue(phone.gap >= 12f)
        val wide = RadioWall.metrics(width = 1200f, height = 800f)
        assertTrue(wide.nowSize <= 800f * 0.56f + 1f)
        assertTrue(wide.nowSize > phone.nowSize)
    }

    @Test
    fun `小数偏移按两边插值`() {
        val from = RadioWall.cardRect(1f, tablet)
        val to = RadioWall.cardRect(2f, tablet)
        val mid = RadioWall.cardRect(1.5f, tablet)
        assertEquals((from.width + to.width) / 2f, mid.width, 0.01f)
        assertEquals((from.rotate + to.rotate) / 2f, mid.rotate, 0.01f)
    }

    @Test
    fun `打码条长度随字数变化且有上下限`() {
        val short = RadioWall.redactionWidths("A", "B")
        val long = RadioWall.redactionWidths("一首特别特别长的歌名用来测试打码条", "一个很长的歌手名字")
        assertTrue(short.first < long.first)
        assertTrue(long.first <= 72f)
        assertTrue(long.second <= 46f)
        assertTrue(short.second >= 14f)
    }

    @Test
    fun `可视判定带半张小卡余量`() {
        val rect = RadioWall.cardRect(1f, phone)
        assertTrue(RadioWall.cardInView(rect, phone))
        val far = RadioRect(x = 10000f, y = 0f, width = 100f, height = 100f, rotate = 0f)
        assertFalse(RadioWall.cardInView(far, phone))
        // 左边缘刚好在余量内算可见，超出余量不可见。
        val margin = phone.cardSize / 2f
        assertTrue(RadioWall.cardInView(RadioRect(-margin + 1f, 0f, 10f, 10f, 0f), phone))
        // 整张卡都在余量之外（右缘 <= -margin）才算不可见。
        assertFalse(RadioWall.cardInView(RadioRect(-margin - 10f, 0f, 10f, 10f, 0f), phone))
    }

    @Test
    fun `上部轨道圆顶落在正中卡上方`() {
        val rings = RadioWall.upperRings(tablet)
        assertEquals(3, rings.size)
        val cardTop = tablet.centerY - tablet.nowSize / 2f
        val (_, waveY) = RadioWall.waveCenter(tablet)
        assertTrue(rings.all { it in cardTop..waveY })
        assertTrue(rings[0] > rings[1] && rings[1] > rings[2])
    }
}
