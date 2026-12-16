package dev.folia.domain.model

/**
 * Folia 主题：数据驱动，一套渲染引擎配多份数据（对应上游 8E.2 的设计）。
 *
 * 每份主题只是一组 ARGB 颜色 + 元数据，不含任何行为代码。
 * 新增主题 = 加一份数据，不改渲染逻辑——这是"单一真源、防耦合"的关键。
 *
 * 颜色取值来自上游 sonnet 的 baseThemes.ts（午夜墨染 / 日光素白）与
 * Grid3D 的半透明层设计，保证复刻风格一致。
 */
data class FoliaTheme(
    val id: String,
    val name: String,
    val isDark: Boolean,
    val background: Long,      // 页面底色（对应原版 backgroundColor）
    val surface: Long,         // 卡片 / 面板表面
    val surfaceVariant: Long,  // 次级表面（导航 pill、输入框）
    val primary: Long,         // 主文字 / 主色（对应原版 primaryColor）
    val onSurface: Long,       // 表面上的文字
    val accent: Long,          // 强调色（对应原版 accentColor）
    val secondary: Long,       // 次文字（对应原版 secondaryColor）
    val outline: Long,         // 描边 / 分割线

    // ---- 契约 17 号 §4.1：主题扩展字段（给歌词/动效/词色用，全部带默认值，旧构造不受影响）----
    val fontStyle: FontStyle = FontStyle.SANS,
    val fontFamily: String? = null,
    val fontWeight: Int? = null,
    val animationIntensity: AnimationIntensity = AnimationIntensity.NORMAL,
    val wordColors: List<WordColor> = emptyList(),
    val lyricsIcons: List<String> = emptyList(),
    /** 主题描述（上游 Monet 胶囊 `theme.description`；内置主题没有，回落主题名）。 */
    val description: String? = null,
) {
    companion object {
        /** 午夜墨染：对齐 baseThemes.ts DEFAULT_THEME（zinc-950 底 / zinc-100 字 / zinc-500 次字）。 */
        val MIDNIGHT = FoliaTheme(
            id = "midnight",
            name = "午夜墨染",
            isDark = true,
            background = 0xFF09090B,
            surface = 0xFF18181B,
            surfaceVariant = 0x1AFFFFFF,
            primary = 0xFFF4F4F5,
            onSurface = 0xFFF4F4F5,
            accent = 0xFFF4F4F5,
            secondary = 0xFF71717A,
            outline = 0x14FFFFFF,
        )

        /** 日光素白：对齐 baseThemes.ts DAYLIGHT_THEME（stone-100 底 / orange-600 强调 / stone-700 次字）。 */
        val DAYLIGHT = FoliaTheme(
            id = "daylight",
            name = "日光素白",
            isDark = false,
            background = 0xFFF5F5F4,
            surface = 0xFFFFFFFF,
            surfaceVariant = 0x0D000000,
            primary = 0xFF1C1917,
            onSurface = 0xFF1C1917,
            accent = 0xFFEA580C,
            secondary = 0xFF44403C,
            outline = 0x14000000,
        )

        /** 全部内置主题——UI 主题选择器从这里遍历，单一真源。 */
        val ALL = listOf(MIDNIGHT, DAYLIGHT)

        fun byId(id: String): FoliaTheme = ALL.firstOrNull { it.id == id } ?: MIDNIGHT
    }
}

/**
 * 主题来源（sonnet `ThemeMode` 的 default / ai / custom 三态，播放页面板的「主题来源」行）。
 *
 * 与 [ThemeMode] 正交：[ThemeMode] 决定亮暗，本枚举决定这套颜色从哪来。
 * 本端只有 默认 与 自定义 两态真实可用（AI 需要在线服务，未接），不可用的显示为置灰占位。
 */
enum class ThemeSource { DEFAULT, AI, CUSTOM }

/** 主题模式：跟随系统 / 强制深色 / 强制浅色。 */
enum class ThemeMode {
    SYSTEM, DARK, LIGHT;

    companion object {
        fun fromId(id: String): ThemeMode = entries.firstOrNull { it.name == id } ?: SYSTEM
    }
}

/** 字体族（契约 17 号 §4.1，对齐 sonnet `FontStyle`）。 */
enum class FontStyle { SANS, SERIF, MONO }

/** 动画强度（对齐 sonnet `animationIntensity`：calm|normal|chaotic）。 */
enum class AnimationIntensity { CALM, NORMAL, CHAOTIC }

/** 词色：AI 主题给特定词指定颜色（对齐 sonnet `{ word, color }`）。 */
data class WordColor(val word: String, val color: Long)
