package dev.folia.domain.model

import dev.folia.domain.color.HexColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 主题模型、JSON 解析与封面取色生成的纯领域测试（AI 服务已移除，只覆盖保留功能）。 */
class ThemeDomainTest {

    private fun spec(
        name: String = "亮",
        bg: String = "#ffffff",
        primary: String = "#111111",
        accent: String = "#3366ff",
        secondary: String = "#555555",
        wordColors: List<WordColor> = emptyList(),
        icons: List<String> = emptyList(),
        provider: String = "Custom",
    ) = ThemeSpec(
        name = name,
        description = "描述",
        backgroundColor = bg,
        primaryColor = primary,
        accentColor = accent,
        secondaryColor = secondary,
        wordColors = wordColors,
        lyricsIcons = icons,
        provider = provider,
    )

    @Test
    fun `sanitizer 规范化三色缩写与非法值回退`() {
        val sanitized = ThemeSanitizer.sanitizeTheme(
            spec(bg = "#fff", primary = "bad", accent = "#ABC", secondary = "#123456"),
            ThemeSanitizer.FALLBACK_LIGHT,
        )
        assertEquals("#ffffff", sanitized.backgroundColor)
        assertEquals(ThemeSanitizer.FALLBACK_LIGHT.primaryColor, sanitized.primaryColor)
        assertEquals("#aabbcc", sanitized.accentColor)
        assertEquals("#123456", sanitized.secondaryColor)
    }

    @Test
    fun `sanitizer 限制图标数量并保留词色上限`() {
        val icons = (0 until 30).map { "Icon$it" }
        val words = (0 until 60).map { WordColor("w$it", 0xFFFF0000) }
        val sanitized = ThemeSanitizer.sanitizeTheme(
            spec(wordColors = words, icons = icons, accent = "#ff0000"),
            ThemeSanitizer.FALLBACK_LIGHT,
        )
        assertEquals(ThemeLimits.WORD_COLOR_LIMIT, sanitized.wordColors.size)
        assertEquals(0xFFFF0000, sanitized.wordColors.first().color)
        assertEquals(ThemeLimits.LYRICS_ICON_LIMIT, sanitized.lyricsIcons.size)
    }

    @Test
    fun `sanitizer 对空主题回退到内置双主题`() {
        assertEquals(
            ThemeSanitizer.FALLBACK_LIGHT,
            ThemeSanitizer.sanitizeTheme(null, ThemeSanitizer.FALLBACK_LIGHT),
        )
    }

    @Test
    fun `解析主题 JSON 允许代码围栏与散文包裹并支持单侧词色共享`() {
        val raw = """Here:
            ```json
            {"light":{"name":"晨雾","description":"清晨","backgroundColor":"#fff","primaryColor":"#111111","accentColor":"#ff8800","secondaryColor":"#555555","wordColors":[{"word":"梦","color":"#ff0000"}],"lyricsIcons":["Star"]},
             "dark":{"name":"夜航","description":"夜色","backgroundColor":"#000","primaryColor":"#eeeeee","accentColor":"#88ccff","secondaryColor":"#999999","wordColors":[],"lyricsIcons":["Star"]}}
            ```
            done"""
        val parsed = ThemeJsonParser.parseDualTheme(raw)
        assertNotNull(parsed)
        assertEquals("晨雾", parsed!!.light.name)
        assertEquals(0xFFFF0000, parsed.light.wordColors.single().color)
        assertEquals(0xFFFF0000, parsed.dark.wordColors.single().color)
    }

    @Test
    fun `解析非法 JSON 返回 null`() {
        assertNull(ThemeJsonParser.parseDualTheme("{bad json"))
        assertNull(ThemeJsonParser.parseDualTheme("{\"theme\":\"missing dual shape\"}"))
    }

    @Test
    fun `DualThemeCodec 编解码往返一致`() {
        val dual = DualTheme(
            light = spec(name = "亮", wordColors = listOf(WordColor("灯", 0xFFAA00BB)), icons = listOf("Star")),
            dark = spec(name = "暗", bg = "#000000", primary = "#eeeeee", accent = "#88ccff", secondary = "#999999"),
        )
        val decoded = DualThemeCodec.decode(DualThemeCodec.encode(dual))
        assertNotNull(decoded)
        assertEquals("亮", decoded!!.light.name)
        assertEquals(0xFFAA00BB, decoded.light.wordColors.single().color)
        assertEquals(listOf("Star"), decoded.light.lyricsIcons)
    }

    @Test
    fun `ThemeSpec 转 FoliaTheme 映射颜色并保留扩展字段`() {
        val theme = spec(
            name = "夜",
            bg = "#0f172a",
            primary = "#f8fafc",
            accent = "#7dd3fc",
            secondary = "#cbd5e1",
            wordColors = listOf(WordColor("星", 0xFF7DD3FC)),
            icons = listOf("Star"),
        ).toFoliaTheme(id = "song", isDark = true)
        assertEquals("夜", theme.name)
        assertTrue(theme.isDark)
        assertEquals(0xFF0F172AL, theme.background)
        assertEquals(0xFF7DD3FCL, theme.accent)
        assertEquals(listOf("Star"), theme.lyricsIcons)
        assertEquals(0xFF7DD3FCL, theme.wordColors.single().color)
        assertFalse(theme.wordColors.isEmpty())
    }

    @Test
    fun `封面取色生成的双主题满足对比度下限且亮暗不同`() {
        val dual = BuiltinThemeGenerator.generate(
            coverColors = listOf("#1e3a8a", "#f97316", "#0f766e", "#e2e8f0"),
            random = Random(7),
        )
        listOf(dual.light, dual.dark).forEach { spec ->
            assertTrue(ThemeColorMath.contrastRatio(spec.primaryColor, spec.backgroundColor) >= 8.9)
            assertTrue(ThemeColorMath.contrastRatio(spec.accentColor, spec.backgroundColor) >= 3.1)
            assertTrue(ThemeColorMath.contrastRatio(spec.secondaryColor, spec.backgroundColor) >= 4.4)
            assertEquals("Built-in", spec.provider)
        }
        assertTrue(ThemeColorMath.relativeLuminance(dual.light.backgroundColor) > 0.5)
        assertTrue(ThemeColorMath.relativeLuminance(dual.dark.backgroundColor) < 0.2)
    }

    @Test
    fun `没有封面颜色时也能生成可用的双主题`() {
        val dual = BuiltinThemeGenerator.generate(emptyList(), Random(11))
        assertTrue(ThemeColorMath.contrastRatio(dual.dark.primaryColor, dual.dark.backgroundColor) >= 8.9)
    }

    @Test
    fun `normalizeDraft 保留草稿颜色而不被 fallback 覆盖`() {
        val draft = DualTheme(
            light = spec(name = "", bg = "#123456", primary = "#abcdef", accent = "#fedcba", secondary = "#654321"),
            dark = spec(name = "夜", bg = "#010203", primary = "#fefefe", accent = "#00ff88", secondary = "#8899aa"),
        )
        val normalized = ThemeSanitizer.normalizeDraft(draft, builtinDualTheme("Custom"))
        assertEquals("", normalized.light.name)
        assertEquals("#123456", normalized.light.backgroundColor)
        assertEquals("#abcdef", normalized.light.primaryColor)
        assertEquals("#fedcba", normalized.light.accentColor)
    }
}
