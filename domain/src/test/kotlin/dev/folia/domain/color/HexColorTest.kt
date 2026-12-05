package dev.folia.domain.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 颜色换算：解析边界、HSV 往返、越界输入（对应 `hexColor.ts` 的行为）。 */
class HexColorTest {

    @Test
    fun `parses six digit hex with and without case`() {
        assertEquals(0xFF0000, HexColor.parse("#FF0000"))
        assertEquals(0x00FF00, HexColor.parse("#00ff00"))
        assertEquals(0x161419, HexColor.parse("  #161419 "))
    }

    @Test
    fun `expands three digit shorthand`() {
        assertEquals(0xAABBCC, HexColor.parse("#abc"))
        assertEquals(0xFFFFFF, HexColor.parse("#fff"))
    }

    @Test
    fun `rejects malformed input instead of guessing`() {
        assertNull(HexColor.parse(""))
        assertNull(HexColor.parse("#12"))
        assertNull(HexColor.parse("112233"))
        assertNull(HexColor.parse("#gggggg"))
        assertNull(HexColor.parse("#12345"))
    }

    @Test
    fun `formats back to lowercase six digit`() {
        assertEquals("#161419", HexColor.format(0x161419))
        assertEquals("#00ff7f", HexColor.format(0x00FF7F))
        assertEquals(HexColor.FALLBACK, HexColor.normalize("nope"))
    }

    @Test
    fun `converts primaries to hsv`() {
        val red = HexColor.toHsv(0xFF0000)
        assertEquals(0f, red.hue, 0.01f)
        assertEquals(1f, red.saturation, 0.01f)
        assertEquals(1f, red.value, 0.01f)

        val green = HexColor.toHsv(0x00FF00)
        assertEquals(120f, green.hue, 0.01f)

        val blue = HexColor.toHsv(0x0000FF)
        assertEquals(240f, blue.hue, 0.01f)
    }

    @Test
    fun `grey has no saturation and black has no value`() {
        val grey = HexColor.toHsv(0x808080)
        assertEquals(0f, grey.saturation, 0.001f)
        assertTrue(grey.value > 0.49f && grey.value < 0.51f)

        val black = HexColor.toHsv(0x000000)
        assertEquals(0f, black.value, 0.001f)
        assertEquals(0f, black.saturation, 0.001f)
    }

    @Test
    fun `hsv round trips every primary and a random swatch`() {
        for (rgb in listOf(0xFF0000, 0x00FF00, 0x0000FF, 0x161419, 0x7F3Fbf, 0xFFFFFF, 0x000000)) {
            val back = HexColor.fromHsv(HexColor.toHsv(rgb))
            assertEquals("round trip of ${HexColor.format(rgb)}", rgb, back)
        }
    }

    @Test
    fun `out of range hsv is clamped`() {
        val clamped = HexColor.fromHsv(Hsv(hue = 400f, saturation = 2f, value = 2f))
        // 400° 与 40° 同色；饱和度/明度夹到 1 后是纯色相色。
        assertEquals(HexColor.hueColor(40f), clamped)
        val zero = HexColor.fromHsv(Hsv(hue = 0f, saturation = 0f, value = 0f))
        assertEquals(0x000000, zero)
    }

    @Test
    fun `hueColor is the brightest of the hue`() {
        assertEquals(0xFF0000, HexColor.hueColor(0f))
        assertEquals(0x00FF00, HexColor.hueColor(120f))
        assertEquals(0x0000FF, HexColor.hueColor(240f))
    }
}
