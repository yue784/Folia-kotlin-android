package dev.folia.domain.model

import dev.folia.domain.lyrics.style.SubtitleLayout

/** 共享底部字幕的设置键：与上游 `useTypographySettingsStore` 的 localStorage 键同名，跨端配置对得上。 */
object SubtitleKeys {
    /** 隐藏播放页翻译字幕 / 共享底部字幕总开关（默认 false）。 */
    const val HIDDEN = "hide_player_translation_subtitle"

    /** 行档位（见 `SubtitleLayout`，默认 `translation`；本端保留旧的 `off` 关闭档）。 */
    const val LAYOUT = "subtitle_overlay_layout"

    /** 字幕整体不透明度（上游默认 0.6，范围 0.2–1，步进 0.05）。 */
    const val OPACITY = "subtitle_overlay_opacity"

    /** 是否画字幕底部的柔光底（上游默认 true）。 */
    const val BACKGROUND = "subtitle_overlay_background"

    /** 下一句 / 预览行是否轻模糊（上游默认 true）。 */
    const val UPCOMING_BLUR = "subtitle_upcoming_lyrics_blur"

    /** 字幕字号缩放（上游默认 1，范围 0.85–1.4，步进 0.05）。 */
    const val FONT_SCALE = "subtitle_font_scale"

    /** 副字幕内容档：`translation` / `romanization` / `both` / `none`。 */
    const val CONTENT_MODE = "subtitle_content_mode"

    const val DEFAULT_OPACITY = 0.6f
    const val MIN_OPACITY = 0.2f
    const val MAX_OPACITY = 1f
    const val OPACITY_STEP = 0.05f

    const val DEFAULT_FONT_SCALE = 1f
    const val MIN_FONT_SCALE = 0.85f
    const val MAX_FONT_SCALE = 1.4f
    const val FONT_SCALE_STEP = 0.05f
}

/** 副字幕内容档（上游 `SubtitleContentMode`）。 */
enum class SubtitleContentMode(val key: String, val label: String) {
    TRANSLATION("translation", "翻译"),
    ROMANIZATION("romanization", "罗马音"),
    BOTH("both", "罗马音 + 翻译"),
    NONE("none", "不显示"),
    ;

    val showsTranslation: Boolean get() = this == TRANSLATION || this == BOTH

    val showsRomanization: Boolean get() = this == ROMANIZATION || this == BOTH

    companion object {
        fun fromKey(key: String?): SubtitleContentMode? = entries.firstOrNull { it.key == key }

        fun of(showsTranslation: Boolean, showsRomanization: Boolean): SubtitleContentMode = when {
            showsTranslation && showsRomanization -> BOTH
            showsRomanization -> ROMANIZATION
            showsTranslation -> TRANSLATION
            else -> NONE
        }
    }
}

/**
 * 播放页共享底部字幕的完整配置（上游 `VisualizerSubtitleOverlay` 的一揽子参数）。
 *
 * 所有值都从设置表读；未写入的键按上游默认值回落：
 *  - 隐藏开关默认关、行档位默认 `translation`、不透明度 0.6、带柔光底、下一句模糊、缩放 1；
 *  - 副字幕内容档缺省时按旧的「显示翻译 / 显示罗马音」两个开关派生，保证旧配置平滑迁移。
 */
data class SubtitleSettings(
    val hidden: Boolean = false,
    val contentMode: SubtitleContentMode = SubtitleContentMode.TRANSLATION,
    val layout: String = SubtitleLayout.DEFAULT,
    val opacity: Float = SubtitleKeys.DEFAULT_OPACITY,
    val background: Boolean = true,
    val upcomingBlur: Boolean = true,
    val fontScale: Float = SubtitleKeys.DEFAULT_FONT_SCALE,
) {
    /** 共享字幕层此刻是否应该渲染：总开关关、内容选「不显示」、或选到本端关闭档都不画。 */
    val visible: Boolean
        get() = !hidden && contentMode != SubtitleContentMode.NONE && layout != "off"

    val showsTranslation: Boolean get() = contentMode.showsTranslation

    val showsRomanization: Boolean get() = contentMode.showsRomanization

    /** 实际用于解析行档位的字符串（`off` 已由 [visible] 拦下，这里回落到默认档）。 */
    val effectiveLayout: String get() = if (layout == "off") SubtitleLayout.DEFAULT else layout

    companion object {
        val DEFAULT = SubtitleSettings()

        fun fromSettings(settings: Map<String, String>): SubtitleSettings {
            val base = DEFAULT
            fun flag(key: String, fallback: Boolean) = when (settings[key]) {
                "true" -> true
                "false" -> false
                else -> fallback
            }
            fun float(key: String, min: Float, max: Float, fallback: Float): Float =
                settings[key]?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(min, max) ?: fallback

            val contentMode = SubtitleContentMode.fromKey(settings[SubtitleKeys.CONTENT_MODE])
                ?: SubtitleContentMode.of(
                    showsTranslation = settings[MonetKeys.SHOW_TRANSLATION]?.let { it != "false" }
                        ?: base.contentMode.showsTranslation,
                    showsRomanization = settings[MonetKeys.SHOW_ROMANIZATION]?.let { it == "true" }
                        ?: base.contentMode.showsRomanization,
                )
            return SubtitleSettings(
                hidden = flag(SubtitleKeys.HIDDEN, base.hidden),
                contentMode = contentMode,
                layout = settings[SubtitleKeys.LAYOUT]?.takeIf { it.isNotBlank() } ?: base.layout,
                opacity = float(
                    SubtitleKeys.OPACITY,
                    SubtitleKeys.MIN_OPACITY,
                    SubtitleKeys.MAX_OPACITY,
                    base.opacity,
                ),
                background = flag(SubtitleKeys.BACKGROUND, base.background),
                upcomingBlur = flag(SubtitleKeys.UPCOMING_BLUR, base.upcomingBlur),
                fontScale = float(
                    SubtitleKeys.FONT_SCALE,
                    SubtitleKeys.MIN_FONT_SCALE,
                    SubtitleKeys.MAX_FONT_SCALE,
                    base.fontScale,
                ),
            )
        }
    }
}
