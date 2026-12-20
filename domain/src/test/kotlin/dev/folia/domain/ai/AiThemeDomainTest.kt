package dev.folia.domain.ai

import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.DualThemeCodec
import dev.folia.domain.model.FontStyle
import dev.folia.domain.repository.PureMusicRule
import dev.folia.domain.model.ThemeEditorPalette
import dev.folia.domain.model.ThemePreferenceRules
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeSpec
import dev.folia.domain.model.WordColor
import dev.folia.domain.model.forMode
import dev.folia.domain.model.toFoliaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiThemeDomainTest {

    private fun spec(
        name: String = "测试",
        bg: String = "#abc",
        primary: String = "#112233",
        accent: String = "#ddeeff",
        secondary: String = "#445566",
        wordColors: List<WordColor> = emptyList(),
        icons: List<String> = emptyList(),
    ) = ThemeSpec(
        name = name,
        description = " 描述 ",
        backgroundColor = bg,
        primaryColor = primary,
        accentColor = accent,
        secondaryColor = secondary,
        fontStyle = FontStyle.SERIF,
        animationIntensity = AnimationIntensity.CHAOTIC,
        wordColors = wordColors,
        lyricsIcons = icons,
    )

    @Test
    fun `sanitizer 规范化三色缩写与非法值回退`() {
        val sanitized = ThemeSanitizer.sanitizeTheme(
            spec(bg = "#ABC", primary = "not-a-color", accent = "#123456"),
            ThemeSanitizer.FALLBACK_LIGHT,
        )
        assertEquals("#aabbcc", sanitized.backgroundColor)
        assertEquals(ThemeSanitizer.FALLBACK_LIGHT.primaryColor, sanitized.primaryColor)
        assertEquals("#123456", sanitized.accentColor)
        assertEquals("描述", sanitized.description)
        assertEquals(FontStyle.SERIF, sanitized.fontStyle)
        assertEquals(AnimationIntensity.CHAOTIC, sanitized.animationIntensity)
    }

    @Test
    fun `sanitizer 限制图标数量并保留词色上限`() {
        val icons = (0 until 20).map { "Icon$it" }
        val words = (0 until 60).map { WordColor("w$it", 0xFFFF0000) }
        val sanitized = ThemeSanitizer.sanitizeTheme(
            spec(wordColors = words, icons = icons, accent = "#ff0000"),
            ThemeSanitizer.FALLBACK_LIGHT,
        )
        assertEquals(12, sanitized.lyricsIcons.size)
        assertEquals(40, sanitized.wordColors.size)
        assertEquals(0xFFFF0000, sanitized.wordColors.first().color)
    }

    @Test
    fun `sanitizer 对空主题回退到内置双主题`() {
        val dual = ThemeSanitizer.sanitizeDualTheme(null)
        assertEquals(ThemeSanitizer.FALLBACK_LIGHT, dual.light)
        assertEquals(ThemeSanitizer.FALLBACK_DARK, dual.dark)
    }

    @Test
    fun `解析 AI 返回的代码围栏与散文包裹 JSON`() {
        val fenced = """
            这是结果：
            ```json
            {
              "light": {"name":"晨雾","description":"清晨的雾","backgroundColor":"#fff","primaryColor":"#111111","accentColor":"#ff8800","secondaryColor":"#555555","wordColors":[{"word":"梦","color":"#ff0000"}],"lyricsIcons":["Star","Cloud"]},
              "dark": {"name":"夜航","description":"夜色里的航行","backgroundColor":"#000","primaryColor":"#eeeeee","accentColor":"#88ccff","secondaryColor":"#999999","wordColors":[{"word":"梦","color":"#ff0000"}],"lyricsIcons":["Star","Cloud"]}
            }
            ```
            希望你喜欢。
        """.trimIndent()
        val dual = ThemeAiJsonParser.parseDualTheme(fenced)
        assertNotNull(dual)
        assertEquals("#ffffff", dual!!.light.backgroundColor)
        assertEquals("晨雾", dual.light.name)
        assertEquals(0xFFFF0000, dual.light.wordColors.single().color)
        assertEquals(listOf("Star", "Cloud"), dual.dark.lyricsIcons)
        assertEquals("#000000", dual.dark.backgroundColor)
    }

    @Test
    fun `解析非法或畸形 JSON 返回 null`() {
        assertNull(ThemeAiJsonParser.parseDualTheme("不是 JSON"))
        assertNull(ThemeAiJsonParser.parseDualTheme("{\"light\":{}}"))
    }

    @Test
    fun `DualThemeCodec 编解码往返一致`() {
        val source = DualTheme(
            light = spec(name = "亮", wordColors = listOf(WordColor("灯", 0xFFAA00BB)), icons = listOf("Star")),
            dark = spec(name = "暗", bg = "#09090b", icons = listOf("CloudRain")),
        )
        val encoded = DualThemeCodec.encode(source)
        val decoded = DualThemeCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals("亮", decoded!!.light.name)
        assertEquals("#aabbcc", decoded.light.backgroundColor)
        assertEquals(0xFFAA00BB, decoded.light.wordColors.single().color)
        assertEquals(listOf("Star"), decoded.light.lyricsIcons)
        assertEquals(listOf("CloudRain"), decoded.dark.lyricsIcons)
    }

    @Test
    fun `推荐色封面优先且去重限制 12 个`() {
        val dual = DualTheme(
            light = spec(bg = "#111111", primary = "#222222", accent = "#333333", secondary = "#444444"),
            dark = spec(bg = "#555555", primary = "#666666", accent = "#777777", secondary = "#888888"),
        )
        val cover = listOf("#AAAAAA", "#111111", "#bbbbbb")
        val colors = ThemeEditorPalette.buildRecommendedColors(dual, cover)
        assertEquals("#aaaaaa", colors.first())
        assertEquals("#111111", colors[1])
        assertEquals(colors.size, colors.distinct().size)
        assertEquals(10, colors.size)
        val manyCover = (0 until 20).map { "#%06x".format(it * 0x010203 + 0x101010) }
        assertEquals(12, ThemeEditorPalette.buildRecommendedColors(dual, manyCover).size)
    }

    @Test
    fun `主题开关互斥约束`() {
        val start = ThemePreferenceRules.SwitchState(false, false, false)
        val customOn = ThemePreferenceRules.onCustomPreferredChange(start, true)
        assertTrue(customOn.customPreferred)
        assertFalse(customOn.autoSwitch)
        assertFalse(customOn.autoGenerate)

        val autoGen = ThemePreferenceRules.onAutoGenerateChange(ThemePreferenceRules.SwitchState(true, false, false), true)
        assertFalse(autoGen.customPreferred)
        assertTrue(autoGen.autoSwitch)
        assertTrue(autoGen.autoGenerate)

        val switchOff = ThemePreferenceRules.onAutoSwitchChange(autoGen, false)
        assertFalse(switchOff.autoSwitch)
        assertFalse(switchOff.autoGenerate)
    }

    @Test
    fun `URL 推断服务商并解析连接`() {
        assertEquals("openai", AiProviderRegistry.inferProviderFromUrl(""))
        assertEquals("openai", AiProviderRegistry.inferProviderFromUrl("https://api.openai.com/v1"))
        assertEquals("deepseek", AiProviderRegistry.inferProviderFromUrl("https://api.deepseek.com/v1"))
        assertEquals("glm", AiProviderRegistry.inferProviderFromUrl("https://open.bigmodel.cn/api/paas/v4"))
        assertEquals("custom", AiProviderRegistry.inferProviderFromUrl("https://api.deepseek.com.evil.example/v1"))
        assertEquals("custom", AiProviderRegistry.inferProviderFromUrl("not a url"))

        val openai = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.API_KEY to "sk-test",
                AiSettingsKeys.API_MODEL to "gpt-5.6-luna",
            ),
        )
        assertEquals("openai", openai.adapterId)
        assertEquals(AiProtocol.OPENAI, openai.protocol)
        assertEquals("gpt-5.6-luna", openai.model)
        assertTrue(openai.hasKey)

        val deepseek = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.PRESET to "deepseek",
                AiSettingsKeys.API_URL to "https://api.deepseek.com",
                AiSettingsKeys.API_KEY to "k",
            ),
        )
        assertEquals("deepseek", deepseek.presetId)
        assertEquals("deepseek", deepseek.adapterId)
        assertEquals("deepseek-flash", deepseek.model)

        val gemini = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.PROVIDER to "gemini",
                AiSettingsKeys.API_KEY to "k",
            ),
        )
        assertEquals("gemini", gemini.adapterId)
        assertEquals(AiProtocol.GEMINI, gemini.protocol)
        assertEquals(AiProviderRegistry.DEFAULT_GEMINI_MODEL, gemini.model)
    }

    @Test
    fun `chat completions 地址规范化`() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiConnectionResolver.normalizeChatCompletionsUrl(""),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiConnectionResolver.normalizeChatCompletionsUrl("https://api.openai.com"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiConnectionResolver.normalizeChatCompletionsUrl("https://api.openai.com/v1"),
        )
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            AiConnectionResolver.normalizeChatCompletionsUrl("https://open.bigmodel.cn/api/paas/v4"),
        )
        assertEquals(
            "https://proxy.example.com/v1/chat/completions",
            AiConnectionResolver.normalizeChatCompletionsUrl("https://proxy.example.com/v1/chat/completions"),
        )
    }

    @Test
    fun `尝试阶梯按任务与模型族区分`() {
        val openai = AiProviderRegistry.adapter("openai")
        val segmentation = openai.attemptsFor(AiTask.SEGMENTATION, "gpt-5.6-luna")
        assertEquals("reasoning_effort=none", segmentation.first().label)
        assertTrue(segmentation.first().reasoningOff)
        val theme = openai.attemptsFor(AiTask.THEME, "gpt-5.6-luna")
        assertEquals("reasoning_effort=low", theme.first().label)
        val old = openai.attemptsFor(AiTask.THEME, "gpt-4.1-mini")
        assertEquals("plain", old.single().label)
        assertTrue(openai.alwaysThinks("o3-mini"))

        val gemini = AiProviderRegistry.adapter("gemini")
        val geminiTheme = gemini.attemptsFor(AiTask.THEME, "gemini-3-flash-preview")
        assertEquals("thinkingLevel=low", geminiTheme.first().label)
        val geminiSeg = gemini.attemptsFor(AiTask.SEGMENTATION, "gemini-3-flash-preview")
        assertEquals(mapOf("thinkingBudget" to 0), geminiSeg.first().params)

        val anthropic = AiProviderRegistry.adapter("anthropic")
        val anthropicSeg = anthropic.attemptsFor(AiTask.SEGMENTATION, "claude-haiku-5-5")
        assertEquals("thinking=disabled+effort=low", anthropicSeg.first().label)
    }

    @Test
    fun `退役模型提示与纯音乐判定`() {
        assertNotNull(AiProviderRegistry.adapter("openai").retiredHint("gpt-4"))
        assertEquals("gpt-5.6-luna", AiProviderRegistry.adapter("openai").retiredHint("gpt-4"))
        assertNull(AiProviderRegistry.adapter("openai").retiredHint("gpt-5.6-luna"))

        assertTrue(PureMusicRule.isPureMusicText("纯音乐，请欣赏"))
        assertTrue(PureMusicRule.isPureMusicText("此歌曲为没有填词的纯音乐，请您欣赏\n作曲：某人"))
        assertFalse(PureMusicRule.isPureMusicText(""))
        assertFalse(PureMusicRule.isPureMusicText("我在纯音乐里听见了你\n第二句歌词"))
    }

    @Test
    fun `重点词去重截断并以本面强调色并入词色表`() {
        val withEmphasis = spec(
            accent = "#7dd3fc",
            wordColors = listOf(WordColor("星", 0xFF111111), WordColor("重点", 0xFF222222)),
        ).copy(
            emphasisWords = listOf(" 重点 ", "", "重点", "梦", "梦") + (0 until 30).map { "词$it" },
        )
        val sanitized = ThemeSanitizer.sanitizeTheme(withEmphasis, ThemeSanitizer.FALLBACK_LIGHT)
        assertEquals(dev.folia.domain.model.ThemeLimits.EMPHASIS_WORD_LIMIT, sanitized.emphasisWords.size)
        assertEquals("重点", sanitized.emphasisWords.first())
        assertEquals(sanitized.emphasisWords.size, sanitized.emphasisWords.distinct().size)

        val theme = sanitized.toFoliaTheme(id = "ai", isDark = true)
        val accentColor = 0xFF000000L or 0x7DD3FCL
        assertEquals(accentColor, theme.wordColors.first { it.word == "梦" }.color)
        assertEquals(accentColor, theme.wordColors.first { it.word == "重点" }.color)
        // 被重点词覆盖的词不再保留旧词色，未命中的词色保留。
        assertEquals(1, theme.wordColors.count { it.word == "重点" })
        assertEquals(0xFF111111L, theme.wordColors.first { it.word == "星" }.color)
        assertTrue(theme.wordColors.size <= dev.folia.domain.model.ThemeLimits.WORD_COLOR_LIMIT + dev.folia.domain.model.ThemeLimits.EMPHASIS_WORD_LIMIT)
    }

    @Test
    fun `解析器读取重点词与字体字段且编解码往返保留`() {
        val json = """{
            "light": {"name":"晨雾","description":"清晨","backgroundColor":"#fff","primaryColor":"#111111","accentColor":"#ff8800","secondaryColor":"#555555","wordColors":[{"word":"梦","color":"#ff0000"}],"emphasisWords":["雾","光"],"lyricsIcons":["Star"],"fontStyle":"serif","fontWeight":600,"animationIntensity":"chaotic"},
            "dark": {"name":"夜航","description":"夜色","backgroundColor":"#000","primaryColor":"#eeeeee","accentColor":"#88ccff","secondaryColor":"#999999","wordColors":[],"emphasisWords":["梦"],"lyricsIcons":[]}
        }"""
        val parsed = ThemeAiJsonParser.parseDualTheme(json)!!
        assertEquals(listOf("雾", "光"), parsed.light.emphasisWords)
        assertEquals(FontStyle.SERIF, parsed.light.fontStyle)
        assertEquals(600, parsed.light.fontWeight)
        assertEquals(AnimationIntensity.CHAOTIC, parsed.light.animationIntensity)
        val decoded = DualThemeCodec.decode(DualThemeCodec.encode(parsed))!!
        assertEquals(listOf("雾", "光"), decoded.light.emphasisWords)
        assertEquals(FontStyle.SERIF, decoded.light.fontStyle)
        assertEquals(600, decoded.light.fontWeight)
        assertEquals(AnimationIntensity.CHAOTIC, decoded.light.animationIntensity)
    }

    @Test
    fun `ThemeSpec 转 FoliaTheme 保留扩展字段并映射颜色`() {
        val theme = spec(
            name = "夜",
            bg = "#0f172a",
            primary = "#f8fafc",
            accent = "#7dd3fc",
            secondary = "#cbd5e1",
            wordColors = listOf(WordColor("星", 0xFF7DD3FC)),
            icons = listOf("Star"),
        ).toFoliaTheme(id = "ai", isDark = true)
        assertEquals("夜", theme.name)
        assertTrue(theme.isDark)
        assertEquals(0xFF0F172AL, theme.background)
        assertEquals(0xFF7DD3FCL, theme.accent)
        assertEquals(FontStyle.SERIF, theme.fontStyle)
        assertEquals(listOf("Star"), theme.lyricsIcons)
        val dual = DualTheme(spec(bg = "#ffffff", primary = "#111111", accent = "#336699", secondary = "#555555"), spec())
        val dark = dual.forMode(isDark = true, id = "ai")
        assertTrue(dark.isDark)
        assertEquals(0xFFAABBCCL, dark.background)
    }
}
