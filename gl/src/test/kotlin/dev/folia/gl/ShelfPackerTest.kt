package dev.folia.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ShelfPackerTest {

    @Test
    fun `同一货架按行累加`() {
        val packer = ShelfPacker(width = 100, height = 100, paddingPx = 2)
        val a = packer.pack(20, 10)
        val b = packer.pack(30, 10)
        assertNotNull(a)
        assertNotNull(b)
        // 第一个块从 padding 起；第二个紧接其后，中间隔两块 padding。
        assertEquals(2, a!!.x)
        assertEquals(2, a.y)
        assertEquals(2 + 20 + 4, b!!.x)
        assertEquals(2, b.y)
        assertEquals(14, packer.packedHeight)
    }

    @Test
    fun `宽度放不下时换新货架`() {
        val packer = ShelfPacker(width = 50, height = 100, paddingPx = 0)
        val a = packer.pack(30, 10)!!
        val b = packer.pack(30, 10)!!
        assertEquals(0, a.y)
        assertEquals(10, b.y)
        assertEquals(20, packer.packedHeight)
    }

    @Test
    fun `高度不足时返回 null`() {
        val packer = ShelfPacker(width = 50, height = 15, paddingPx = 0)
        // 第一行占满宽度，第二个块必须开新货架，但只剩 5 像素高。
        assertNotNull(packer.pack(50, 10))
        assertNull(packer.pack(10, 10))
    }

    @Test
    fun `单块超过图集尺寸直接拒绝`() {
        val packer = ShelfPacker(width = 50, height = 50, paddingPx = 1)
        assertNull(packer.pack(51, 10))
        assertNull(packer.pack(10, 51))
        assertNull(packer.pack(0, 10))
    }

    @Test
    fun `reset 后可重新使用整张图集`() {
        val packer = ShelfPacker(width = 20, height = 20, paddingPx = 0)
        assertNotNull(packer.pack(20, 20))
        assertNull(packer.pack(1, 1))
        packer.reset()
        assertEquals(0, packer.packedHeight)
        assertNotNull(packer.pack(20, 20))
    }
}
