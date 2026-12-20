package dev.folia.domain.ai

import dev.folia.domain.model.AlbumPalette
import dev.folia.domain.model.BuiltinThemeGenerator
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.ThemeColorMath
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeSpec
import dev.folia.domain.model.builtinDualTheme
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 主题生成、封面取色与连接解析的领域层测试（不联网、不打真实 AI）。 */
class ThemeGenerationDomainTest {

    private val hexPattern = Regex("^#[0-9a-f]{6}$")

    @Test
    fun `封面取色生成的双主题满足对比度下限且亮暗不同`() {
        val dual = BuiltinThemeGenerator.generate(
            coverColors = listOf("#1e3a8a", "#f97316", "#0f766e", "#e2e8f0"),
            random = Random(7),
        )
        listOf(dual.light, dual.dark).forEach { spec ->
            assertTrue(hexPattern.matches(spec.backgroundColor))
            assertTrue(hexPattern.matches(spec.primaryColor))
            assertTrue(hexPattern.matches(spec.accentColor))
            assertTrue(hexPattern.matches(spec.secondaryColor))
            assertTrue(
                "主文字对比度不足：${spec.primaryColor} on ${spec.backgroundColor}",
                ThemeColorMath.contrastRatio(spec.primaryColor, spec.backgroundColor) >= 8.9,
            )
            assertTrue(
                "强调色对比度不足",
                ThemeColorMath.contrastRatio(spec.accentColor, spec.backgroundColor) >= 3.1,
            )
            assertTrue(
                "次文字对比度不足",
                ThemeColorMath.contrastRatio(spec.secondaryColor, spec.backgroundColor) >= 4.4,
            )
            assertEquals("Built-in", spec.provider)
            assertTrue(spec.name.isNotBlank())
            assertTrue(spec.description.isNotBlank())
        }
        assertTrue(ThemeColorMath.relativeLuminance(dual.light.backgroundColor) > 0.5)
        assertTrue(ThemeColorMath.relativeLuminance(dual.dark.backgroundColor) < 0.2)
    }

    @Test
    fun `没有封面颜色时也能生成可用的双主题`() {
        val dual = BuiltinThemeGenerator.generate(emptyList(), Random(11))
        assertTrue(hexPattern.matches(dual.light.backgroundColor))
        assertTrue(hexPattern.matches(dual.dark.accentColor))
        assertTrue(ThemeColorMath.contrastRatio(dual.dark.primaryColor, dual.dark.backgroundColor) >= 8.9)
    }

    @Test
    fun `normalizeDraft 保留草稿颜色而不被 fallback 覆盖`() {
        val draft = DualTheme(
            light = ThemeSpec(
                name = "",
                backgroundColor = "#123456",
                primaryColor = "#abcdef",
                accentColor = "#fedcba",
                secondaryColor = "#654321",
            ),
            dark = ThemeSpec(
                name = "夜",
                backgroundColor = "#010203",
                primaryColor = "#fefefe",
                accentColor = "#00ff88",
                secondaryColor = "#8899aa",
            ),
        )
        val normalized = ThemeSanitizer.normalizeDraft(draft, builtinDualTheme("Custom"))
        assertEquals("", normalized.light.name)
        assertEquals("#123456", normalized.light.backgroundColor)
        assertEquals("#abcdef", normalized.light.primaryColor)
        assertEquals("#fedcba", normalized.light.accentColor)
        assertEquals("#010203", normalized.dark.backgroundColor)
    }

    @Test
    fun `旧存储地址为空时按 OpenAI 官方解析而不是按预设改投其它主机`() {
        // 与上游 resolveAiConnection 一致：URL 从不按 preset 补全。旧数据里 preset 还停在
        // DeepSeek、地址却是空的，只能按 OpenAI 官方处理；否则会把旧 key 改投到第三方主机。
        val resolved = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.PROVIDER to "openai",
                AiSettingsKeys.PRESET to "deepseek",
                AiSettingsKeys.API_KEY to "sk-test",
                AiSettingsKeys.API_MODEL to "",
            ),
        )
        assertEquals("openai", resolved.adapterId)
        assertEquals("openai", resolved.presetId)
        assertEquals("", resolved.apiUrl)
        assertEquals(AiProviderRegistry.DEFAULT_OPENAI_MODEL, resolved.model)
        assertEquals("https://api.openai.com/v1/chat/completions", AiConnectionResolver.chatCompletionsUrl(resolved))

        val custom = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.PROVIDER to "openai",
                AiSettingsKeys.PRESET to "custom",
                AiSettingsKeys.API_KEY to "sk-test",
            ),
        )
        assertEquals("custom", custom.presetId)
        assertEquals("openai", custom.adapterId)
        assertEquals("", custom.apiUrl)
    }

    @Test
    fun `resolveForm 按 URL host 推断适配器并保留表单预设`() {
        val resolved = AiConnectionResolver.resolveForm(
            provider = "openai",
            presetId = "openai",
            apiUrl = "https://api.deepseek.com/v1",
            apiKey = "sk-test",
            model = "",
            temperature = null,
            stream = null,
        )
        assertEquals("deepseek", resolved.adapterId)
        assertEquals("deepseek", resolved.presetId)
        assertNotNull(resolved.model)
        assertEquals(0.7, resolved.temperature!!, 1e-6)
        assertEquals("流式默认关闭", false, resolved.stream)
    }

    @Test
    fun `显式保存流式开关后才开启`() {
        val resolved = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.PROVIDER to "openai",
                AiSettingsKeys.PRESET to "deepseek",
                AiSettingsKeys.API_URL to "https://api.deepseek.com",
                AiSettingsKeys.API_KEY to "sk-test",
                AiSettingsKeys.API_MODEL to "deepseek-flash",
                AiSettingsKeys.STREAM to "true",
            ),
        )
        assertEquals(true, resolved.stream)
    }

    @Test
    fun `resolveForm 对自定义预设保留 custom 但用 host 决定协议`() {
        val resolved = AiConnectionResolver.resolveForm(
            provider = "openai",
            presetId = "custom",
            apiUrl = "https://api.anthropic.com/v1",
            apiKey = "sk-ant",
            model = "claude-sonnet-4-5-20250929",
        )
        assertEquals("custom", resolved.presetId)
        assertEquals("anthropic", resolved.adapterId)
        assertEquals(AiProtocol.ANTHROPIC, resolved.protocol)
        assertTrue(AiConnectionResolver.anthropicMessagesUrl(resolved).endsWith("/v1/messages"))
        assertTrue(AiConnectionResolver.modelsUrl(resolved).startsWith("https://api.anthropic.com/v1/models"))
    }

    @Test
    fun `OpenAI 兼容地址补齐 chat completions 与 models 路径`() {
        val resolved = AiConnectionResolver.resolveForm(
            provider = "openai",
            presetId = "custom",
            apiUrl = "https://proxy.example.com/v1",
            apiKey = "k",
            model = "gpt-4o-mini",
        )
        assertEquals(
            "https://proxy.example.com/v1/chat/completions",
            AiConnectionResolver.chatCompletionsUrl(resolved),
        )
        assertEquals("https://proxy.example.com/v1/models", AiConnectionResolver.modelsUrl(resolved))
        val full = resolved.copy(apiUrl = "https://proxy.example.com/v1/chat/completions")
        assertEquals("https://proxy.example.com/v1/models", AiConnectionResolver.modelsUrl(full))
    }

    @Test
    fun `封面调色板提取多个互不近似代表色`() {
        val pixels = IntArray(64 * 64)
        for (y in 0 until 64) {
            for (x in 0 until 64) {
                pixels[y * 64 + x] = when {
                    y < 16 -> 0xFFE53935.toInt()
                    y < 32 -> 0xFF1E88E5.toInt()
                    y < 48 -> 0xFF43A047.toInt()
                    else -> 0xFFFDD835.toInt()
                }
            }
        }
        val colors = AlbumPalette.extractMany(pixels, darkTheme = false, count = 4)
        assertTrue(colors.size in 1..4)
        colors.forEach { assertNotNull(ThemeColorMath.parse(it)) }
        assertTrue(colors.distinct().size == colors.size)
    }

    @Test
    fun `带查询串的接口地址在补齐路径后仍保留查询串`() {
        val resolved = AiConnectionResolver.resolveForm(
            provider = "openai",
            presetId = "custom",
            apiUrl = "https://proxy.example.com/v1?api-version=2024-10-21",
            apiKey = "k",
            model = "m",
        )
        assertEquals(
            "https://proxy.example.com/v1/chat/completions?api-version=2024-10-21",
            AiConnectionResolver.chatCompletionsUrl(resolved),
        )
        assertEquals(
            "https://proxy.example.com/v1/models?api-version=2024-10-21",
            AiConnectionResolver.modelsUrl(resolved),
        )

        val full = resolved.copy(
            apiUrl = "https://proxy.example.com/openai/deployments/demo/chat/completions?api-version=2024-10-21",
        )
        assertEquals(
            "https://proxy.example.com/openai/deployments/demo/chat/completions?api-version=2024-10-21",
            AiConnectionResolver.chatCompletionsUrl(full),
        )
        assertEquals(
            "https://proxy.example.com/openai/deployments/demo/models?api-version=2024-10-21",
            AiConnectionResolver.modelsUrl(full),
        )
    }

    @Test
    fun `Anthropic 地址缺路径时补 v1 且保留查询串`() {
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            AiConnectionResolver.normalizeAnthropicMessagesUrl("https://api.anthropic.com"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages?beta=true",
            AiConnectionResolver.normalizeAnthropicMessagesUrl("https://api.anthropic.com/v1/messages?beta=true"),
        )
        val resolved = AiConnectionResolver.resolveForm(
            provider = "openai",
            presetId = "custom",
            apiUrl = "https://api.anthropic.com",
            apiKey = "k",
            model = "claude-haiku-5-5",
        )
        assertEquals("https://api.anthropic.com/v1/messages", AiConnectionResolver.anthropicMessagesUrl(resolved))
        assertEquals("https://api.anthropic.com/v1/models?limit=1000", AiConnectionResolver.modelsUrl(resolved))
    }

    @Test
    fun `OpenAI 兼容密钥只对保存时的站点生效`() {
        val bound = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.PROVIDER to "openai",
                AiSettingsKeys.PRESET to "deepseek",
                AiSettingsKeys.API_URL to "https://api.deepseek.com",
                AiSettingsKeys.API_KEY to "sk-test",
                AiSettingsKeys.KEY_ENDPOINT to "https://api.deepseek.com",
            ),
        )
        assertEquals("sk-test", bound.apiKey)

        val moved = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.PROVIDER to "openai",
                AiSettingsKeys.PRESET to "deepseek",
                AiSettingsKeys.API_URL to "https://api.deepseek.com",
                AiSettingsKeys.API_KEY to "sk-test",
                AiSettingsKeys.KEY_ENDPOINT to "https://api.openai.com",
            ),
        )
        assertEquals("", moved.apiKey)
        assertTrue(!moved.hasKey)
    }

    @Test
    fun `导入主题缺字段时沿用目标基线且非法词色退回强调色`() {
        val fallback = DualTheme(
            light = ThemeSpec(
                name = "基线亮",
                description = "基线描述",
                backgroundColor = "#fefefe",
                primaryColor = "#101010",
                accentColor = "#123456",
                secondaryColor = "#777777",
                wordColors = listOf(dev.folia.domain.model.WordColor("旧词", 0xFF000000L or 0xABCDEF)),
            ),
            dark = ThemeSpec(
                name = "基线暗",
                description = "暗描述",
                backgroundColor = "#010101",
                primaryColor = "#f0f0f0",
                accentColor = "#654321",
                secondaryColor = "#888888",
            ),
        )
        val parsed = ThemeAiJsonParser.parseDualTheme(
            """{"light":{"name":"新亮","wordColors":[{"word":"梦","color":"not-a-color"}]},"dark":{"name":"新暗"}}""",
            fallback,
        )
        assertNotNull(parsed)
        val dual = parsed!!
        assertEquals("新亮", dual.light.name)
        assertEquals("#fefefe", dual.light.backgroundColor)
        assertEquals("基线描述", dual.light.description)
        assertEquals("#654321", dual.dark.accentColor)
        assertEquals("暗描述", dual.dark.description)
        assertEquals(1, dual.light.wordColors.size)
        assertEquals("#123456", dev.folia.domain.color.HexColor.format(dual.light.wordColors.single().color.toInt()).lowercase())
    }
}
