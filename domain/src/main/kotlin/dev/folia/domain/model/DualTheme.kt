package dev.folia.domain.model

import dev.folia.domain.color.HexColor

/**
 * 可编辑 / 可持久化的主题（对应上游 `Theme`）：颜色以 `#rrggbb` 字符串表达，
 * 与主题 JSON、主题乐园编辑器、自定义/歌曲主题存储同一形态。
 *
 * 渲染用的 [FoliaTheme] 由 [toFoliaTheme] 派生——渲染层仍然只消费 ARGB Long。
 */
data class ThemeSpec(
    val name: String,
    val description: String = "",
    val backgroundColor: String,
    val primaryColor: String,
    val accentColor: String,
    val secondaryColor: String,
    val fontStyle: FontStyle = FontStyle.SANS,
    val fontFamily: String? = null,
    val fontWeight: Int? = null,
    val animationIntensity: AnimationIntensity = AnimationIntensity.NORMAL,
    val wordColors: List<WordColor> = emptyList(),
    val lyricsIcons: List<String> = emptyList(),
    val provider: String = "Built-in",
)

data class DualTheme(
    val light: ThemeSpec,
    val dark: ThemeSpec,
)

/** 主题乐园与主题存储共用的边界与上限（对齐上游 `themeParkDraft.ts` / `themeSanitizer.ts`）。 */
object ThemeLimits {
    const val NAME_MAX_LENGTH = 32
    const val DESCRIPTION_MAX_LENGTH = 120
    const val LYRICS_ICON_LIMIT = 12
    const val WORD_COLOR_LIMIT = 40
    const val RECOMMENDED_COLOR_LIMIT = 12
    const val PROMPT_SNIPPET_LIMIT = 2000
}

/** 主题清洗与回退（对应上游 `services/themeSanitizer.ts`）。纯函数，浏览器/服务端/本端共用同一套规则。 */
object ThemeSanitizer {
    private val HEX_PATTERN = Regex("^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")

    val FALLBACK_LIGHT: ThemeSpec = ThemeSpec(
        name = "Light",
        backgroundColor = "#ffffff",
        primaryColor = "#111827",
        accentColor = "#2563eb",
        secondaryColor = "#475569",
        provider = "Built-in",
    )

    val FALLBACK_DARK: ThemeSpec = ThemeSpec(
        name = "Dark",
        backgroundColor = "#0f172a",
        primaryColor = "#f8fafc",
        accentColor = "#7dd3fc",
        secondaryColor = "#cbd5e1",
        provider = "Built-in",
    )

    val FALLBACK_DUAL_THEME: DualTheme = DualTheme(FALLBACK_LIGHT, FALLBACK_DARK)

    fun normalizeHexCandidate(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (!HEX_PATTERN.matches(trimmed)) return null
        val hex = trimmed.substring(1).lowercase()
        if (hex.length == 3) {
            return "#" + hex.map { "$it$it" }.joinToString("")
        }
        return "#$hex"
    }

    fun isHexColor(value: String?): Boolean = normalizeHexCandidate(value) != null

    fun normalizeHex(value: String?, fallback: String, hardFallback: String = "#ffffff"): String =
        normalizeHexCandidate(value)
            ?: normalizeHexCandidate(fallback)
            ?: hardFallback

    private fun normalizeWordColors(raw: List<WordColor>?, fallbackColor: String): List<WordColor> {
        if (raw == null) return emptyList()
        return raw.mapNotNull { entry ->
            val word = entry.word.trim()
            if (word.isEmpty()) return@mapNotNull null
            val hex = normalizeHex(HexColor.format(entry.color.toInt()).uppercase(), fallbackColor)
            val rgb = HexColor.parse(hex) ?: return@mapNotNull null
            WordColor(word, 0xFF000000L or rgb.toLong())
        }.take(ThemeLimits.WORD_COLOR_LIMIT)
    }

    private fun normalizeLyricsIcons(raw: List<String>?): List<String> =
        raw.orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(ThemeLimits.LYRICS_ICON_LIMIT)

    fun sanitizeTheme(value: ThemeSpec?, fallback: ThemeSpec = FALLBACK_DARK): ThemeSpec {
        if (value == null) return fallback
        val accent = normalizeHex(value.accentColor, fallback.accentColor)
        return fallback.copy(
            name = value.name.trim().ifEmpty { fallback.name },
            description = value.description.trim(),
            backgroundColor = normalizeHex(value.backgroundColor, fallback.backgroundColor),
            primaryColor = normalizeHex(value.primaryColor, fallback.primaryColor),
            accentColor = accent,
            secondaryColor = normalizeHex(value.secondaryColor, fallback.secondaryColor),
            fontStyle = value.fontStyle,
            fontFamily = value.fontFamily,
            fontWeight = value.fontWeight,
            animationIntensity = value.animationIntensity,
            wordColors = normalizeWordColors(value.wordColors, accent),
            lyricsIcons = normalizeLyricsIcons(value.lyricsIcons),
            provider = value.provider.trim().ifEmpty { fallback.provider },
        )
    }

    fun sanitizeDualTheme(
        value: DualTheme?,
        fallback: DualTheme = FALLBACK_DUAL_THEME,
    ): DualTheme {
        if (value == null) return fallback
        return DualTheme(
            light = sanitizeTheme(value.light, fallback.light),
            dark = sanitizeTheme(value.dark, fallback.dark),
        )
    }

    /** 主题乐园的草稿规范化：允许空名称等中间态，只保证可渲染、字段类型正确。 */
    fun normalizeDraft(value: DualTheme, fallback: DualTheme? = null): DualTheme {
        val fallbackLight = fallback?.light ?: FALLBACK_LIGHT
        val fallbackDark = fallback?.dark ?: FALLBACK_DARK
        fun normalize(spec: ThemeSpec, fallbackSpec: ThemeSpec) = spec.copy(
            name = spec.name.trim(),
            description = spec.description.trim(),
            backgroundColor = normalizeHex(spec.backgroundColor, fallbackSpec.backgroundColor),
            primaryColor = normalizeHex(spec.primaryColor, fallbackSpec.primaryColor),
            accentColor = normalizeHex(spec.accentColor, fallbackSpec.accentColor),
            secondaryColor = normalizeHex(spec.secondaryColor, fallbackSpec.secondaryColor),
            wordColors = spec.wordColors.map { WordColor(it.word.trim(), it.color) }.filter { it.word.isNotEmpty() }.take(ThemeLimits.WORD_COLOR_LIMIT),
            lyricsIcons = spec.lyricsIcons.map { it.trim() }.filter { it.isNotEmpty() }.take(ThemeLimits.LYRICS_ICON_LIMIT),
        )
        return DualTheme(
            light = normalize(value.light, fallbackLight),
            dark = normalize(value.dark, fallbackDark),
        )
    }
}

/** 主题调的共享调色板工具（对应上游 `themeEditorPalette.ts`）。 */
object ThemeEditorPalette {
    fun collectThemeColors(theme: DualTheme): List<String> = listOf(
        theme.light.backgroundColor,
        theme.light.primaryColor,
        theme.light.accentColor,
        theme.light.secondaryColor,
        theme.dark.backgroundColor,
        theme.dark.primaryColor,
        theme.dark.accentColor,
        theme.dark.secondaryColor,
    )

    /** 封面色在前（一眼可点回封面配色），再接主题自身八色，去重后最多 12 个。 */
    fun buildRecommendedColors(theme: DualTheme, coverColors: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        (coverColors + collectThemeColors(theme)).forEach { raw ->
            val normalized = ThemeSanitizer.normalizeHexCandidate(raw)
            if (normalized != null) seen += normalized
        }
        return seen.take(ThemeLimits.RECOMMENDED_COLOR_LIMIT)
    }
}

/** 主题切换开关的互斥约束（对应上游 `themePreferences.ts` 的 resolver）。 */
object ThemePreferenceRules {
    data class SwitchState(
        val customPreferred: Boolean,
        val autoSwitch: Boolean,
        val autoGenerate: Boolean,
    )

    fun onCustomPreferredChange(state: SwitchState, enabled: Boolean): SwitchState =
        if (enabled) SwitchState(customPreferred = true, autoSwitch = false, autoGenerate = false)
        else state.copy(customPreferred = false)

    fun onAutoSwitchChange(state: SwitchState, enabled: Boolean): SwitchState =
        if (enabled) state.copy(customPreferred = false, autoSwitch = true)
        else state.copy(autoSwitch = false, autoGenerate = false)

    fun onAutoGenerateChange(state: SwitchState, enabled: Boolean): SwitchState =
        if (enabled) state.copy(customPreferred = false, autoSwitch = true, autoGenerate = true)
        else state.copy(autoGenerate = false)
}

/** [ThemeSpec] → 渲染用的 [FoliaTheme]。表面/描边由底色与主字色按比例混合，保持可读对比。 */
fun ThemeSpec.toFoliaTheme(
    id: String,
    isDark: Boolean,
): FoliaTheme {
    val bg = HexColor.parse(backgroundColor) ?: 0x09090B
    val fg = HexColor.parse(primaryColor) ?: 0xF4F4F5
    val accentRgb = HexColor.parse(accentColor) ?: 0xF4F4F5
    val secondaryRgb = HexColor.parse(secondaryColor) ?: 0x71717A
    val outlineRgb = HexColor.parse(secondaryColor) ?: 0x71717A

    fun mix(base: Int, overlay: Int, amount: Float): Long {
        val br = HexColor.red(base); val bgc = HexColor.green(base); val bb = HexColor.blue(base)
        val or = HexColor.red(overlay); val og = HexColor.green(overlay); val ob = HexColor.blue(overlay)
        fun channel(a: Int, b: Int): Int = (a + (b - a) * amount).toInt().coerceIn(0, 255)
        val rgb = (channel(br, or) shl 16) or (channel(bgc, og) shl 8) or channel(bb, ob)
        return 0xFF000000L or rgb.toLong()
    }

    // 关键词颜色全部来自主题的 wordColors（与上游一致）；不再有独立的重点词 accent 色表。
    val mergedWordColors = wordColors
        .map { it.copy(word = it.word.trim()) }
        .filter { it.word.isNotEmpty() }
        .take(ThemeLimits.WORD_COLOR_LIMIT)

    return FoliaTheme(
        id = id,
        name = name,
        isDark = isDark,
        background = 0xFF000000L or bg.toLong(),
        surface = mix(bg, fg, if (isDark) 0.055f else 0.025f),
        surfaceVariant = mix(bg, fg, if (isDark) 0.09f else 0.05f),
        primary = 0xFF000000L or fg.toLong(),
        onSurface = 0xFF000000L or fg.toLong(),
        accent = 0xFF000000L or accentRgb.toLong(),
        secondary = 0xFF000000L or secondaryRgb.toLong(),
        outline = mix(bg, outlineRgb, 0.28f),
        fontStyle = fontStyle,
        fontFamily = fontFamily,
        fontWeight = fontWeight,
        animationIntensity = animationIntensity,
        wordColors = mergedWordColors,
        lyricsIcons = lyricsIcons,
        description = description.ifBlank { null },
    )
}

/** 把主题乐园草稿/自定义主题注入渲染主题时，保留原有的 [FoliaTheme] 扩展类型。 */
fun DualTheme.forMode(isDark: Boolean, id: String): FoliaTheme =
    (if (isDark) dark else light).toFoliaTheme(id = id, isDark = isDark)

/** 内置主题 → 可编辑的 [ThemeSpec]（默认自定义主题与主题乐园种子主题用）。 */
fun FoliaTheme.toThemeSpec(
    provider: String = "Custom",
    nameOverride: String? = null,
    descriptionOverride: String? = null,
): ThemeSpec = ThemeSpec(
    name = nameOverride ?: name,
    description = descriptionOverride ?: "",
    backgroundColor = HexColor.format((background and 0xFFFFFF).toInt()),
    primaryColor = HexColor.format((primary and 0xFFFFFF).toInt()),
    accentColor = HexColor.format((accent and 0xFFFFFF).toInt()),
    secondaryColor = HexColor.format((secondary and 0xFFFFFF).toInt()),
    wordColors = emptyList(),
    lyricsIcons = emptyList(),
    provider = provider,
)

/** 与上游 `buildDefaultCustomDualTheme` / `BASE_DUAL_THEME` 同义：内置亮 / 暗主题包装成的双主题。 */
fun builtinDualTheme(provider: String = "Custom"): DualTheme = DualTheme(
    light = FoliaTheme.DAYLIGHT.toThemeSpec(provider = provider),
    dark = FoliaTheme.MIDNIGHT.toThemeSpec(provider = provider),
)
