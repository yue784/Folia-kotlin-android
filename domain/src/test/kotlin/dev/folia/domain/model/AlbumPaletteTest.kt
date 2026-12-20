package dev.folia.domain.model

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 契约 23 号外观组：封面自动取色的纯函数。 */
class AlbumPaletteTest {

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `大面积红色封面取到偏红的强调色`() {
        val pixels = IntArray(600) { argb(208, 42, 42) } + IntArray(200) { argb(24, 24, 24) }
        val hex = AlbumPalette.extract(pixels, darkTheme = true)
        assertNotNull(hex)
        val rgb = ThemeColorMath.parse(hex!!)
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        assertTrue("红分量应最大：$hex", r > g && r > b)
    }

    @Test
    fun `灰阶封面不生成强调色`() {
        val pixels = IntArray(400) { i -> argb(80 + i % 60, 80 + i % 60, 80 + i % 60) }
        assertNull(AlbumPalette.extract(pixels, darkTheme = false))
    }

    @Test
    fun `纯黑与空数组返回空`() {
        assertNull(AlbumPalette.extract(IntArray(0), darkTheme = true))
        assertNull(AlbumPalette.extract(IntArray(100) { argb(0, 0, 0) }, darkTheme = true))
    }

    @Test
    fun `全透明像素不参选`() {
        val pixels = IntArray(100) { argb(220, 20, 20, a = 0) }
        assertNull(AlbumPalette.extract(pixels, darkTheme = true))
    }

    @Test
    fun `结果与页面底色达到最低对比度`() {
        val pixels = IntArray(300) { argb(20, 20, 96) }
        val dark = AlbumPalette.extract(pixels, darkTheme = true)!!
        assertTrue(ThemeColorMath.contrastRatio(dark, "#09090B") >= AlbumPalette.MIN_ACCENT_CONTRAST - 0.01)
        val light = AlbumPalette.extract(pixels, darkTheme = false)!!
        assertTrue(ThemeColorMath.contrastRatio(light, "#F5F5F4") >= AlbumPalette.MIN_ACCENT_CONTRAST - 0.01)
    }

    @Test
    fun `封面身份色保留灰阶且不做对比度校正`() {
        val gray = IntArray(400) { i -> argb(80 + i % 60, 80 + i % 60, 80 + i % 60) }
        val colors = AlbumPalette.extractThemeColors(gray, count = 4)
        assertTrue(colors.isNotEmpty())
        colors.forEach { hex ->
            val rgb = ThemeColorMath.parse(hex)
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            assertTrue("灰阶封面应保留灰阶，实际 $hex", kotlin.math.abs(r - g) <= 2 && kotlin.math.abs(g - b) <= 2)
        }
        val red = IntArray(600) { argb(208, 42, 42) } + IntArray(200) { argb(24, 24, 24) }
        val raw = AlbumPalette.extractThemeColors(red, count = 4)
        assertTrue(raw.isNotEmpty())
        // 取色器返回原始簇心色；红色不会被直接改写成与底色对比后的另一个颜色。
        assertTrue(raw.any { hex ->
            val rgb = ThemeColorMath.parse(hex)
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            r > g && r > b
        })
    }
}
