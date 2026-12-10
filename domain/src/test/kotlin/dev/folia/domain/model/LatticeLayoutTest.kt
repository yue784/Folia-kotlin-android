package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 契约 18 号 §4.6：队列拼贴的海报墙布局与进入视图解析（电台几何见 `RadioWallTest`）。 */
class LatticeLayoutTest {

    private val width = 360f

    @Test
    fun `海报墙两列且列宽按留白扣减`() {
        val tiles = LatticeLayout.poster(count = 4, viewportWidthDp = width, margin = 16f, gutter = 12f, columns = 2)
        assertEquals(4, tiles.size)
        assertEquals(158f, tiles[0].width, 0.01f)
        assertEquals(16f, tiles[0].x, 0.01f)
        assertEquals(16f + 158f + 12f, tiles[1].x, 0.01f)
        // 第 3 张回到第一列，纵向落在一整张卡 + 间距之后
        assertEquals(tiles[0].y + tiles[0].height + 12f, tiles[2].y, 0.01f)
        assertEquals(0, tiles[2].column)
    }

    @Test
    fun `奇数列起始高度错开一段`() {
        val tiles = LatticeLayout.poster(count = 2, width, columns = 2)
        assertEquals(0f, tiles[0].y, 0.01f)
        assertEquals(LatticeLayout.STAGGER, tiles[1].y, 0.01f)
    }

    @Test
    fun `列倾角左右交替`() {
        val tiles = LatticeLayout.poster(count = 4, width, columns = 2)
        assertTrue(tiles[0].tiltDeg > 0f)
        assertTrue(tiles[1].tiltDeg < 0f)
        assertEquals(-tiles[0].tiltDeg, tiles[1].tiltDeg, 0.001f)
    }

    @Test
    fun `空队列与非法宽度返回空表`() {
        assertTrue(LatticeLayout.poster(0, width).isEmpty())
        assertTrue(LatticeLayout.poster(3, 0f).isEmpty())
        assertEquals(0f, LatticeLayout.posterContentHeight(0, width), 0.001f)
    }

    @Test
    fun `内容总高取最高列再加留白`() {
        val tiles = LatticeLayout.poster(count = 5, width, columns = 2)
        val expected = tiles.maxOf { it.y + it.height } + 16f
        assertEquals(expected, LatticeLayout.posterContentHeight(5, width), 0.01f)
    }

    @Test
    fun `进入视图与形态解析对未知值回退默认`() {
        assertEquals(PlaybackEntryView.LATTICE, PlaybackEntryView.fromId("lattice"))
        assertEquals(PlaybackEntryView.PLAYER, PlaybackEntryView.fromId("nope"))
        assertEquals(PlaybackEntryView.PLAYER, PlaybackEntryView.fromId(null))
        assertEquals(LatticeWallForm.RADIO, LatticeWallForm.fromId("radio"))
        assertEquals(LatticeWallForm.POSTER, LatticeWallForm.fromId("poster"))
        assertEquals(LatticeWallForm.WALL, LatticeWallForm.fromId("nope"))
        assertEquals(LatticeWallForm.WALL, LatticeWallForm.fromId(null))
    }
}
