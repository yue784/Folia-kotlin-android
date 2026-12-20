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
    fun `旧存储预设地址为空时按预设默认站点解析而不是落到 OpenAI`() {
        val resolved = AiConnectionResolver.resolve(
            mapOf(
                AiSettingsKeys.PROVIDER to "openai",
                AiSettingsKeys.PRESET to "deepseek",
                AiSettingsKeys.API_KEY to "sk-test",
                AiSettingsKeys.API_MODEL to "",
            ),
        )
        assertEquals("deepseek", resolved.adapterId)
        assertEquals("deepseek", resolved.presetId)
        assertEquals("https://api.deepseek.com", resolved.apiUrl)
        assertEquals("deepseek-flash", resolved.model)
        assertTrue(AiConnectionResolver.chatCompletionsUrl(resolved).startsWith("https://api.deepseek.com/v1/chat/completions"))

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
}
