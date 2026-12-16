package dev.folia.domain.model

/**
 * 莫奈（Monet）视觉层的调参模型 —— 对应上游 `types.ts` 的 `MonetTuning` / `MonetBackgroundTuning`。
 *
 * 默认值与取值范围逐项对齐上游 `DEFAULT_MONET_TUNING` / `DEFAULT_MONET_BACKGROUND_TUNING`
 * （`src/types.ts:1242-1324`）。
 *
 * 注意：`lyricFontStyle` 与共享底部字幕的 `showRomanization` / `showTranslation` 仍被其它
 * 歌词样式复用；莫奈自身的歌词字体取主题的 `fontStyle`（上游 `resolveThemeFontStack(theme)`），
 * 副字幕内容由这两个开关组合成上游的 `SubtitleContentMode`（默认仅翻译）。
 */
data class MonetVisuals(
    // ---- 背景（对应 MonetBackgroundTuning）----
    /** 背景布局：上游默认 `full-overlay`。 */
    val backgroundLayout: MonetBackgroundLayout = MonetBackgroundLayout.FULL_OVERLAY,
    /** 烘焙背景时对封面图施加的模糊（px，上游默认 6）。 */
    val backgroundBlurPx: Float = 6f,
    /** 漂移开关（上游默认 true）。 */
    val backgroundDriftEnabled: Boolean = true,
    /** 漂移强度 0..1（上游默认 0.5）。 */
    val backgroundDriftStrength: Float = 0.5f,
    /** 条纹处理开关（上游默认 true）。 */
    val backgroundStreaksEnabled: Boolean = true,
    /** 半屏图水平偏移百分比（上游默认 0）。 */
    val backgroundHalfPaneOffsetX: Float = 0f,
    /** 图片叠加不透明度 0..1（上游默认 0.74）。 */
    val backgroundOverlayOpacity: Float = 0.74f,
    /** 后处理灰度 0..1（默认 0）。 */
    val backgroundGrayscale: Float = 0f,
    /** 后处理饱和度 0..2（默认 1.05）。 */
    val backgroundSaturation: Float = 1.05f,
    /** 后处理主题洗色强度 0..1（默认 0.34）。 */
    val backgroundWash: Float = 0.34f,
    /** 自定义背景图（content:// 或 file:// URI）；为空用当前曲目封面。 */
    val customBackgroundUri: String? = null,

    // ---- 歌词（对应 MonetTuning）----
    /** 关键词着色（上游默认 true）。 */
    val keywordColoringEnabled: Boolean = true,
    /** 字号缩放：上游默认 1.2，范围 0.7..1.5。 */
    val fontScale: Float = 1.2f,
    /** 其它样式沿用的歌词字体档位（莫奈自己按主题 fontStyle 解析）。 */
    val lyricFontStyle: MonetLyricFontStyle = MonetLyricFontStyle.SERIF,
    /** 副字幕：罗马音（上游默认仅翻译，故默认关）。 */
    val showRomanization: Boolean = false,
    /** 副字幕：翻译（上游默认开）。 */
    val showTranslation: Boolean = true,
    /** 描述胶囊显隐：上游默认 auto（触屏无 hover 时常显）。 */
    val descriptionVisibility: MonetChromeVisibility = MonetChromeVisibility.AUTO,
    /** 自定义描述（最多 120 字）。 */
    val customDescription: String = "",
    /** 是否在底部显示音频可视化（上游默认 true）。 */
    val showAudioVisualization: Boolean = true,
    /** 底部音频条样式：bar（默认）/ line。 */
    val audioStyle: MonetAudioStyle = MonetAudioStyle.BAR,
    /** 肖像来源：cover（默认）/ none（本端未接上传肖像，不提供 custom）。 */
    val portraitSource: MonetPortraitSource = MonetPortraitSource.COVER,
    /** 肖像框形：square（上游默认）/ rectangular。 */
    val portraitStyle: MonetPortraitStyle = MonetPortraitStyle.SQUARE,
    /** 肖像拖动挂条显隐（上游默认 auto）。 */
    val portraitHangerVisibility: MonetChromeVisibility = MonetChromeVisibility.AUTO,
    /** 肖像水平偏移（-150..0，上游默认 0）。 */
    val portraitOffsetX: Float = 0f,
    /** 左右镜像布局（上游默认 false）。 */
    val mirrorLayout: Boolean = false,

    // ---- 本端复用的全局动效/智能动感接线 ----
    /** 是否让视觉层随拍点律动；默认关（上游无此扩展）。 */
    val beatReactive: Boolean = false,
    /** 律动强度 0..1。 */
    val beatIntensity: Float = 0f,

    // ---- 兼容旧键（上游 showDescription / showPortraitDragHanger 由 visibility 派生）----
    val showDescription: Boolean = true,
    val showPortraitDragHanger: Boolean = true,
    /** 旧字段：上游没有逐字弹跳，保留位以兼容旧设置键，不参与渲染。 */
    val wordBounceEnabled: Boolean = false,
) {
    companion object {
        const val CUSTOM_DESCRIPTION_MAX_LENGTH = 120

        val DEFAULT = MonetVisuals()

        fun fromSettings(settings: Map<String, String>): MonetVisuals {
            val base = DEFAULT
            fun flag(key: String, fallback: Boolean) = settings[key]?.let { it == "true" } ?: fallback
            fun float(key: String, min: Float, max: Float, fallback: Float) =
                settings[key]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(min, max) ?: fallback

            val descriptionVisibility = resolveVisibility(
                settings[MonetKeys.DESCRIPTION_VISIBILITY],
                settings[MonetKeys.SHOW_DESCRIPTION]?.let { it == "true" },
            )
            val hangerVisibility = resolveVisibility(
                settings[MonetKeys.PORTRAIT_HANGER_VISIBILITY],
                settings[MonetKeys.SHOW_PORTRAIT_HANGER]?.let { it == "true" },
            )
            return base.copy(
                backgroundLayout = when (settings[MonetKeys.BACKGROUND_LAYOUT]) {
                    "full", "full-overlay" -> MonetBackgroundLayout.FULL_OVERLAY
                    "half", "half-pane-gradient" -> MonetBackgroundLayout.HALF_PANE_GRADIENT
                    else -> base.backgroundLayout
                },
                backgroundDriftEnabled = flag(MonetKeys.BACKGROUND_DRIFT, base.backgroundDriftEnabled),
                backgroundDriftStrength = float(
                    MonetKeys.BACKGROUND_DRIFT_STRENGTH, 0f, 1f, base.backgroundDriftStrength,
                ),
                backgroundStreaksEnabled = flag(MonetKeys.BACKGROUND_STREAKS, base.backgroundStreaksEnabled),
                backgroundHalfPaneOffsetX = float(
                    MonetKeys.BACKGROUND_HALF_PANE_OFFSET_X, -40f, 40f, base.backgroundHalfPaneOffsetX,
                ),
                backgroundOverlayOpacity = float(
                    MonetKeys.BACKGROUND_OVERLAY_OPACITY, 0f, 1f, base.backgroundOverlayOpacity,
                ),
                backgroundBlurPx = float(MonetKeys.BACKGROUND_BLUR, 0f, 60f, base.backgroundBlurPx),
                backgroundGrayscale = float(MonetKeys.BACKGROUND_GRAYSCALE, 0f, 1f, base.backgroundGrayscale),
                backgroundSaturation = float(MonetKeys.BACKGROUND_SATURATION, 0f, 2f, base.backgroundSaturation),
                backgroundWash = float(MonetKeys.BACKGROUND_WASH, 0f, 1f, base.backgroundWash),
                lyricFontStyle = MonetLyricFontStyle.fromKey(settings[MonetKeys.LYRIC_FONT_STYLE]),
                keywordColoringEnabled = flag(MonetKeys.KEYWORD_COLORING, base.keywordColoringEnabled),
                fontScale = float(MonetKeys.LYRIC_FONT_SCALE, 0.7f, 1.5f, base.fontScale),
                showRomanization = flag(MonetKeys.SHOW_ROMANIZATION, base.showRomanization),
                showTranslation = flag(MonetKeys.SHOW_TRANSLATION, base.showTranslation),
                descriptionVisibility = descriptionVisibility,
                showDescription = descriptionVisibility != MonetChromeVisibility.HIDDEN,
                customDescription = settings[MonetKeys.CUSTOM_DESCRIPTION]
                    ?.trim()?.take(CUSTOM_DESCRIPTION_MAX_LENGTH).orEmpty(),
                audioStyle = when (settings[MonetKeys.AUDIO_STYLE]) {
                    "line" -> MonetAudioStyle.LINE
                    "bar" -> MonetAudioStyle.BAR
                    else -> base.audioStyle
                },
                portraitSource = when (settings[MonetKeys.PORTRAIT_SOURCE]) {
                    "none" -> MonetPortraitSource.NONE
                    else -> MonetPortraitSource.COVER
                },
                portraitStyle = when (settings[MonetKeys.PORTRAIT_STYLE]) {
                    "rectangular" -> MonetPortraitStyle.RECTANGULAR
                    "square" -> MonetPortraitStyle.SQUARE
                    else -> base.portraitStyle
                },
                portraitHangerVisibility = hangerVisibility,
                showPortraitDragHanger = hangerVisibility != MonetChromeVisibility.HIDDEN,
                portraitOffsetX = float(MonetKeys.PORTRAIT_OFFSET_X, -150f, 0f, base.portraitOffsetX),
                mirrorLayout = flag(MonetKeys.MIRROR_LAYOUT, base.mirrorLayout),
                beatReactive = flag(MonetKeys.BEAT_REACTIVE, base.beatReactive),
                beatIntensity = float(MonetKeys.BEAT_INTENSITY, 0f, 1f, base.beatIntensity),
                showAudioVisualization = flag(MonetKeys.SHOW_AUDIO_VISUALIZATION, base.showAudioVisualization),
                customBackgroundUri = settings[MonetKeys.BACKGROUND_IMAGE]?.takeIf { it.isNotBlank() },
            )
        }

        /** 上游 `resolveMonetChromeVisibility`：三态显隐，旧开关 false 一律 hidden。 */
        fun resolveVisibility(visibility: String?, shown: Boolean?): MonetChromeVisibility {
            if (shown == false) return MonetChromeVisibility.HIDDEN
            MonetChromeVisibility.fromKey(visibility)?.let { return it }
            return MonetChromeVisibility.AUTO
        }
    }
}

/** 三态显隐（上游 `MonetChromeVisibility`）。 */
enum class MonetChromeVisibility(val key: String) {
    AUTO("auto"),
    ALWAYS("always"),
    HIDDEN("hidden"),
    ;

    companion object {
        fun fromKey(key: String?): MonetChromeVisibility? = entries.firstOrNull { it.key == key }
    }
}

enum class MonetAudioStyle(val key: String) { BAR("bar"), LINE("line") }

enum class MonetPortraitStyle(val key: String) { SQUARE("square"), RECTANGULAR("rectangular") }

enum class MonetPortraitSource(val key: String) { COVER("cover"), NONE("none") }

/** 设置键名（全端对齐上游 `monetTuning` / `monetBackgroundTuning` 字段名）。 */
object MonetKeys {
    const val BEAT_REACTIVE = "lyric_beat_reactive"
    const val BEAT_INTENSITY = "lyric_beat_intensity"
    const val BACKGROUND_LAYOUT = "monet_background_layout"
    const val BACKGROUND_DRIFT = "monet_background_drift"
    const val BACKGROUND_DRIFT_STRENGTH = "monet_background_drift_strength"
    const val BACKGROUND_STREAKS = "monet_background_streaks"
    const val BACKGROUND_IMAGE = "monet_background_image"
    const val BACKGROUND_BLUR = "monet_background_blur"
    const val BACKGROUND_OVERLAY_OPACITY = "monet_background_overlay_opacity"
    const val BACKGROUND_HALF_PANE_OFFSET_X = "monet_background_half_pane_offset_x"
    const val BACKGROUND_GRAYSCALE = "monet_background_grayscale"
    const val BACKGROUND_SATURATION = "monet_background_saturation"
    const val BACKGROUND_WASH = "monet_background_wash"
    const val LYRIC_FONT_STYLE = "monet_lyric_font_style"
    const val LYRIC_FONT_SCALE = "monet_lyric_font_scale"
    const val SHOW_ROMANIZATION = "monet_show_romanization"
    const val SHOW_TRANSLATION = "monet_show_translation"
    const val SHOW_AUDIO_VISUALIZATION = "monet_show_audio_visualization"
    const val AUDIO_STYLE = "monet_audio_style"
    const val WORD_BOUNCE = "monet_word_bounce"
    const val MIRROR_LAYOUT = "monet_mirror_layout"
    const val KEYWORD_COLORING = "monet_keyword_coloring"
    const val DESCRIPTION_VISIBILITY = "monet_description_visibility"
    const val SHOW_DESCRIPTION = "monet_show_description"
    const val CUSTOM_DESCRIPTION = "monet_custom_description"
    const val PORTRAIT_SOURCE = "monet_portrait_source"
    const val PORTRAIT_STYLE = "monet_portrait_style"
    const val PORTRAIT_OFFSET_X = "monet_portrait_offset_x"
    const val PORTRAIT_HANGER_VISIBILITY = "monet_portrait_hanger_visibility"
    const val SHOW_PORTRAIT_HANGER = "monet_show_portrait_drag_hanger"
}

/** 歌词字体三档，对应上游 `fontStyle` 的 `serif` / `sans` / `mono`。 */
enum class MonetLyricFontStyle(val key: String) {
    SERIF("serif"),
    SANS("sans"),
    MONO("mono"),
    ;

    companion object {
        fun fromKey(key: String?): MonetLyricFontStyle =
            entries.firstOrNull { it.key == key } ?: SERIF
    }
}

/** 背景布局两档，对应上游 `MonetBackgroundLayout`。 */
enum class MonetBackgroundLayout {
    /** 整幅铺满 + 可读性渐变（上游默认）。 */
    FULL_OVERLAY,

    /** 左侧半屏图（带渐隐遮罩）+ 右侧渐变底。 */
    HALF_PANE_GRADIENT,
}
