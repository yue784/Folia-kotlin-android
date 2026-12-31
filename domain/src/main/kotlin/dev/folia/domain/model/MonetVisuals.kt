package dev.folia.domain.model

import dev.folia.domain.lyrics.MiniJsonWriter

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
    /** 背景来源：封面派生（默认）/ 上传的全局背景图。 */
    val backgroundSource: MonetBackgroundSource = MonetBackgroundSource.COVER_DERIVED,
    /** 洗色色彩模式：跟随主题（默认）/ 自定义颜色。 */
    val backgroundWashColorMode: MonetBackgroundWashColorMode = MonetBackgroundWashColorMode.THEME,
    /** 自定义洗色（`#rrggbb` 小写，默认 `#8fb7ff`）。 */
    val backgroundWashCustomColor: String = DEFAULT_WASH_CUSTOM_COLOR,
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
    /** 肖像来源：cover（默认）/ custom（自定义上传图）/ none（关闭）。 */
    val portraitSource: MonetPortraitSource = MonetPortraitSource.COVER,
    /** 自定义肖像图 URI（对应上游 IndexedDB 里的 `monetPortraitImage`，本端存持久化 URI）。 */
    val portraitImageUri: String? = null,
    /** 肖像框形：square（上游默认）/ rectangular。 */
    val portraitStyle: MonetPortraitStyle = MonetPortraitStyle.SQUARE,
    /** 肖像拖动挂条显隐（上游默认 auto）。 */
    val portraitHangerVisibility: MonetChromeVisibility = MonetChromeVisibility.AUTO,
    /** 肖像水平偏移（-150..0，上游默认 0）。 */
    val portraitOffsetX: Float = 0f,
    /** 左右镜像布局（上游默认 false）。 */
    val mirrorLayout: Boolean = false,
    /** 歌词画布分辨率（上游 `MonetTuning.render.scale`，默认 global；抗锯齿行在莫奈不显示）。 */
    val renderScale: String = "global",

    // ---- 兼容旧键（上游 showDescription / showPortraitDragHanger 由 visibility 派生）----
    val showDescription: Boolean = true,
    val showPortraitDragHanger: Boolean = true,
    /** 旧字段：上游没有逐字弹跳，保留位以兼容旧设置键，不参与渲染。 */
    val wordBounceEnabled: Boolean = false,
) {
    companion object {
        const val CUSTOM_DESCRIPTION_MAX_LENGTH = 120
        const val DEFAULT_WASH_CUSTOM_COLOR = "#8fb7ff"

        val DEFAULT = MonetVisuals()

        /** 规范化 `#rrggbb`：去空白与 `#` 后须恰好 6 位十六进制，返回小写带 `#`。 */
        fun normalizeHexColor(value: String?): String? {
            val withoutHash = value?.trim()?.removePrefix("#") ?: return null
            if (withoutHash.length != 6 || withoutHash.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
            return "#" + withoutHash.lowercase()
        }

        fun fromSettings(settings: Map<String, String>): MonetVisuals {
            val base = DEFAULT
            fun flag(key: String, fallback: Boolean) = settings[key]?.let { it == "true" } ?: fallback
            fun float(key: String, min: Float, max: Float, fallback: Float) =
                settings[key]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(min, max) ?: fallback

            // 上游 `monet_background_tuning` 单键 JSON；旧版本端把背景参数写在扁平
            // `monet_background_*` 键里，上游旧键 `monet_tuning` 里也可能带背景字段，读取都兼容。
            val backgroundJson = parseJsonObjectOrNull(settings[BackgroundKeys.MONET_TUNING])
                ?: parseJsonObjectOrNull(settings["monet_tuning"])
            fun jsonNumber(jsonKey: String, flatKey: String, min: Float, max: Float, fallback: Float): Float {
                (backgroundJson?.get(jsonKey) as? Number)?.toFloat()
                    ?.takeIf { it.isFinite() }?.coerceIn(min, max)?.let { return it }
                return settings[flatKey]?.toFloatOrNull()?.takeIf { it.isFinite() }
                    ?.coerceIn(min, max) ?: fallback
            }
            fun jsonBoolean(jsonKey: String, flatKey: String, fallback: Boolean): Boolean {
                (backgroundJson?.get(jsonKey) as? Boolean)?.let { return it }
                return settings[flatKey]?.let { it == "true" } ?: fallback
            }
            val parsedLayout = when (backgroundJson?.get("backgroundLayout") as? String) {
                "full-overlay" -> MonetBackgroundLayout.FULL_OVERLAY
                "half-pane-gradient" -> MonetBackgroundLayout.HALF_PANE_GRADIENT
                else -> null
            } ?: when (settings[MonetKeys.BACKGROUND_LAYOUT]) {
                "full", "full-overlay" -> MonetBackgroundLayout.FULL_OVERLAY
                "half", "half-pane-gradient" -> MonetBackgroundLayout.HALF_PANE_GRADIENT
                else -> base.backgroundLayout
            }
            val parsedSource = when (backgroundJson?.get("backgroundSource") as? String) {
                "uploaded-global" -> MonetBackgroundSource.UPLOADED_GLOBAL
                "cover-derived" -> MonetBackgroundSource.COVER_DERIVED
                else -> null
            } ?: when (settings[MonetKeys.BACKGROUND_SOURCE]) {
                "uploaded-global" -> MonetBackgroundSource.UPLOADED_GLOBAL
                else -> base.backgroundSource
            }
            val parsedWashMode = when (backgroundJson?.get("backgroundWashColorMode") as? String) {
                "custom" -> MonetBackgroundWashColorMode.CUSTOM
                "theme" -> MonetBackgroundWashColorMode.THEME
                else -> null
            } ?: when (settings[MonetKeys.BACKGROUND_WASH_COLOR_MODE]) {
                "custom" -> MonetBackgroundWashColorMode.CUSTOM
                else -> base.backgroundWashColorMode
            }
            val parsedWashCustom = normalizeHexColor(backgroundJson?.get("backgroundWashCustomColor") as? String)
                ?: normalizeHexColor(settings[MonetKeys.BACKGROUND_WASH_CUSTOM_COLOR])
                ?: base.backgroundWashCustomColor
            val descriptionVisibility = resolveVisibility(
                settings[MonetKeys.DESCRIPTION_VISIBILITY],
                settings[MonetKeys.SHOW_DESCRIPTION]?.let { it == "true" },
            )
            val hangerVisibility = resolveVisibility(
                settings[MonetKeys.PORTRAIT_HANGER_VISIBILITY],
                settings[MonetKeys.SHOW_PORTRAIT_HANGER]?.let { it == "true" },
            )
            return base.copy(
                backgroundLayout = parsedLayout,
                backgroundSource = parsedSource,
                backgroundWashColorMode = parsedWashMode,
                backgroundWashCustomColor = parsedWashCustom,
                backgroundDriftEnabled = jsonBoolean(
                    "backgroundDriftEnabled", MonetKeys.BACKGROUND_DRIFT, base.backgroundDriftEnabled,
                ),
                backgroundDriftStrength = jsonNumber(
                    "backgroundDriftStrength", MonetKeys.BACKGROUND_DRIFT_STRENGTH, 0f, 1f, base.backgroundDriftStrength,
                ),
                backgroundStreaksEnabled = jsonBoolean(
                    "backgroundStreaksEnabled", MonetKeys.BACKGROUND_STREAKS, base.backgroundStreaksEnabled,
                ),
                backgroundHalfPaneOffsetX = jsonNumber(
                    "backgroundHalfPaneOffsetX", MonetKeys.BACKGROUND_HALF_PANE_OFFSET_X, -40f, 40f,
                    base.backgroundHalfPaneOffsetX,
                ),
                backgroundOverlayOpacity = jsonNumber(
                    "backgroundOverlayOpacity", MonetKeys.BACKGROUND_OVERLAY_OPACITY, 0f, 1f,
                    base.backgroundOverlayOpacity,
                ),
                backgroundBlurPx = jsonNumber(
                    "backgroundBlurPx", MonetKeys.BACKGROUND_BLUR, 0f, 60f, base.backgroundBlurPx,
                ),
                backgroundGrayscale = jsonNumber(
                    "backgroundGrayscale", MonetKeys.BACKGROUND_GRAYSCALE, 0f, 1f, base.backgroundGrayscale,
                ),
                backgroundSaturation = jsonNumber(
                    "backgroundSaturation", MonetKeys.BACKGROUND_SATURATION, 0f, 2f, base.backgroundSaturation,
                ),
                backgroundWash = jsonNumber(
                    "backgroundWash", MonetKeys.BACKGROUND_WASH, 0f, 1f, base.backgroundWash,
                ),
                lyricFontStyle = MonetLyricFontStyle.fromKey(settings[MonetKeys.LYRIC_FONT_STYLE]),
                // 全局关键词着色是总开关，再叠加各样式自己的开关；两个都开才着色。
                // 上游只有莫奈自己的关键词开关；不再叠一个全局开关（全局关闭会让所有样式都没词色）。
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
                    "custom" -> if (settings[MonetKeys.PORTRAIT_IMAGE]?.isNotBlank() == true) {
                        MonetPortraitSource.CUSTOM
                    } else {
                        MonetPortraitSource.COVER
                    }
                    else -> MonetPortraitSource.COVER
                },
                portraitImageUri = settings[MonetKeys.PORTRAIT_IMAGE]?.takeIf { it.isNotBlank() },
                renderScale = TemperaStyleCodec.normalizeRenderScale(settings[MonetKeys.RENDER_SCALE]),
                portraitStyle = when (settings[MonetKeys.PORTRAIT_STYLE]) {
                    "rectangular" -> MonetPortraitStyle.RECTANGULAR
                    "square" -> MonetPortraitStyle.SQUARE
                    else -> base.portraitStyle
                },
                portraitHangerVisibility = hangerVisibility,
                showPortraitDragHanger = hangerVisibility != MonetChromeVisibility.HIDDEN,
                portraitOffsetX = float(MonetKeys.PORTRAIT_OFFSET_X, -150f, 0f, base.portraitOffsetX),
                mirrorLayout = flag(MonetKeys.MIRROR_LAYOUT, base.mirrorLayout),
                showAudioVisualization = flag(MonetKeys.SHOW_AUDIO_VISUALIZATION, base.showAudioVisualization),
                customBackgroundUri = settings[MonetKeys.BACKGROUND_IMAGE]?.takeIf { it.isNotBlank() },
            )
        }

        /** 把背景调参编码成上游 `monet_background_tuning` JSON（写入时整对象覆盖）。 */
        fun backgroundTuningJson(visuals: MonetVisuals): String = MiniJsonWriter.stringify(
            linkedMapOf(
                "backgroundSource" to visuals.backgroundSource.key,
                "backgroundLayout" to visuals.backgroundLayout.wireValue,
                "backgroundBlurPx" to visuals.backgroundBlurPx,
                "backgroundOverlayOpacity" to visuals.backgroundOverlayOpacity,
                "backgroundGrayscale" to visuals.backgroundGrayscale,
                "backgroundSaturation" to visuals.backgroundSaturation,
                "backgroundWash" to visuals.backgroundWash,
                "backgroundHalfPaneOffsetX" to visuals.backgroundHalfPaneOffsetX,
                "backgroundWashColorMode" to visuals.backgroundWashColorMode.key,
                "backgroundWashCustomColor" to visuals.backgroundWashCustomColor,
                "backgroundDriftEnabled" to visuals.backgroundDriftEnabled,
                "backgroundDriftStrength" to visuals.backgroundDriftStrength,
                "backgroundStreaksEnabled" to visuals.backgroundStreaksEnabled,
            ),
        )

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

enum class MonetPortraitSource(val key: String) { COVER("cover"), CUSTOM("custom"), NONE("none") }

/** 设置键名（全端对齐上游 `monetTuning` / `monetBackgroundTuning` 字段名）。 */
object MonetKeys {
    const val BACKGROUND_TUNING = "monet_background_tuning"
    const val BACKGROUND_SOURCE = "monet_background_source"
    const val BACKGROUND_WASH_COLOR_MODE = "monet_background_wash_color_mode"
    const val BACKGROUND_WASH_CUSTOM_COLOR = "monet_background_wash_custom_color"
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
    const val PORTRAIT_IMAGE = "monet_portrait_image"
    const val PORTRAIT_STYLE = "monet_portrait_style"
    const val PORTRAIT_OFFSET_X = "monet_portrait_offset_x"
    const val PORTRAIT_HANGER_VISIBILITY = "monet_portrait_hanger_visibility"
    const val SHOW_PORTRAIT_HANGER = "monet_show_portrait_drag_hanger"
    const val RENDER_SCALE = "monet_render_scale"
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
enum class MonetBackgroundLayout(val wireValue: String) {
    /** 整幅铺满 + 可读性渐变（上游默认）。 */
    FULL_OVERLAY("full-overlay"),

    /** 左侧半屏图（带渐隐遮罩）+ 右侧渐变底。 */
    HALF_PANE_GRADIENT("half-pane-gradient"),
}

/** 背景来源（上游 `MonetBackgroundSource`）。 */
enum class MonetBackgroundSource(val key: String) {
    /** 跟随当前曲目封面（默认）。 */
    COVER_DERIVED("cover-derived"),

    /** 上传的全局背景图。 */
    UPLOADED_GLOBAL("uploaded-global"),
}

/** 洗色色彩模式（上游 `MonetBackgroundWashColorMode`）。 */
enum class MonetBackgroundWashColorMode(val key: String) {
    THEME("theme"),
    CUSTOM("custom"),
}
