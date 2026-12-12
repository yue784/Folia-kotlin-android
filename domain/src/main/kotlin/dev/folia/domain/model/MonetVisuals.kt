package dev.folia.domain.model

/**
 * 莫奈（Monet）视觉层的调参模型 —— 对应上游 `types.ts` 的 `MonetTuning` / `MonetBackgroundTuning`。
 *
 * 只搬运**本端播放页当前要用的字段**，不照抄 152 项设置里与桌面/OBS 有关的项。
 * 放在 domain 模块是为了：纯 Kotlin、不依赖 Android，漂移算法与默认值都能用 JVM 单测覆盖。
 *
 * ## 与智能动感的关系
 * [beatReactive] / [beatIntensity] 是**智能动感模式**的接线位：
 * 打开后背景 / 封面卡在绘制阶段读实时频谱的低频包络，随拍点上浮、放大。
 */
data class MonetVisuals(
    // ---- 背景（对应 MonetBackgroundTuning）----
    /** 背景布局：`full-overlay` 整幅铺满，`half-pane-gradient` 左侧半屏图 + 渐变（上游默认）。 */
    val backgroundLayout: MonetBackgroundLayout = MonetBackgroundLayout.HALF_PANE_GRADIENT,
    /** 漂移开关（上游 `backgroundDriftEnabled` 默认 true）。 */
    val backgroundDriftEnabled: Boolean = true,
    /** 漂移强度 0..1（上游 `backgroundDriftStrength` 默认 0.5）。 */
    val backgroundDriftStrength: Float = 0.5f,
    /** 条纹/斜线处理开关（上游 `backgroundStreaksEnabled` 默认 true）。 */
    val backgroundStreaksEnabled: Boolean = true,
    /** 半屏图水平偏移百分比（上游 `backgroundHalfPaneOffsetX` 默认 0）。 */
    val backgroundHalfPaneOffsetX: Float = 0f,
    /** 图片叠加不透明度 0..1（上游 `backgroundOverlayOpacity` 默认 0.5）。 */
    val backgroundOverlayOpacity: Float = 0.5f,
    /**
     * 自定义背景图（content:// 或 file:// URI）。为空时用当前曲目封面。
     *
     * 上游的莫奈背景默认吃封面，但也允许换图；本端把选择结果存进设置表，
     * 由 `rememberCustomBackground` 解码后交给同一个绘制流程（漂移/条纹照常生效）。
     */
    val customBackgroundUri: String? = null,

    // ---- 歌词（对应 MonetTuning）----
    /** 关键词着色（上游 `keywordColoringEnabled` 默认 true）。 */
    val keywordColoringEnabled: Boolean = true,
    /** 字号缩放（上游 `fontScale` 默认 1.2，已乘全局歌词字号）。 */
    val fontScale: Float = 1.2f,
    /**
     * 歌词字体档位。上游 serif 用「獅尾四季春加糖 SC」（宋体基底、去三角衬线），
     * 本端内置同一款子集字体；另两档走系统字体。
     */
    val lyricFontStyle: MonetLyricFontStyle = MonetLyricFontStyle.SERIF,
    /** 显示罗马音（副字幕第一行）。 */
    val showRomanization: Boolean = true,
    /** 显示翻译（副字幕第二行）。 */
    val showTranslation: Boolean = true,
    /** 是否显示歌曲描述文字（上游 `showDescription` 默认 true）。 */
    val showDescription: Boolean = true,
    /**
     * 逐字弹跳：唱到某个字时让该字向上轻跳并放大一点。
     *
     * 与上游的「扫色遮罩」不同——扫色会把一个字切成亮暗两半，看起来像黑白交替滚动；
     * 这里改成**整字离散点亮 + 脉冲**，字与字之间不会出现半截分界。
     */
    val wordBounceEnabled: Boolean = true,
    /** 是否在底部显示音频可视化条（上游 `showAudioVisualization` 默认 true）。 */
    val showAudioVisualization: Boolean = true,
    /** 左右镜像布局（上游 `mirrorLayout` 默认 false）。 */
    val mirrorLayout: Boolean = false,

    // ---- 智能动感 ----
    /** 是否让视觉层随拍点律动；打开「智能动感」时置 true。 */
    val beatReactive: Boolean = false,
    /** 律动强度 0..1；[beatReactive] 为 false 时无效。 */
    val beatIntensity: Float = 0f,
) {
    companion object {
        /** 上游默认值（`DEFAULT_MONET_TUNING` + `DEFAULT_MONET_BACKGROUND_TUNING` 的核心子集）。 */
        val DEFAULT = MonetVisuals()

        /**
         * 从通用设置表解析。键名与各档取值集中在 [MonetKeys]，UI 写、渲染读都引用同一份常量，
         * 不会出现「面板写 A 键、播放页读 B 键」这种静默失效。非法值一律回落到默认。
         */
        fun fromSettings(settings: Map<String, String>): MonetVisuals {
            val base = DEFAULT
            fun flag(key: String, fallback: Boolean) =
                settings[key]?.let { it == "true" } ?: fallback
            return base.copy(
                backgroundLayout = when (settings[MonetKeys.BACKGROUND_LAYOUT]) {
                    "full" -> MonetBackgroundLayout.FULL_OVERLAY
                    "half" -> MonetBackgroundLayout.HALF_PANE_GRADIENT
                    else -> base.backgroundLayout
                },
                backgroundDriftEnabled = flag(MonetKeys.BACKGROUND_DRIFT, base.backgroundDriftEnabled),
                backgroundDriftStrength = settings[MonetKeys.BACKGROUND_DRIFT_STRENGTH]
                    ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: base.backgroundDriftStrength,
                backgroundStreaksEnabled = flag(MonetKeys.BACKGROUND_STREAKS, base.backgroundStreaksEnabled),
                lyricFontStyle = MonetLyricFontStyle.fromKey(settings[MonetKeys.LYRIC_FONT_STYLE]),
                fontScale = settings[MonetKeys.LYRIC_FONT_SCALE]
                    ?.toFloatOrNull()?.coerceIn(0.7f, 1.9f) ?: base.fontScale,
                showRomanization = flag(MonetKeys.SHOW_ROMANIZATION, base.showRomanization),
                showTranslation = flag(MonetKeys.SHOW_TRANSLATION, base.showTranslation),
                beatReactive = flag(MonetKeys.BEAT_REACTIVE, base.beatReactive),
                beatIntensity = settings[MonetKeys.BEAT_INTENSITY]
                    ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: base.beatIntensity,
                wordBounceEnabled = flag(MonetKeys.WORD_BOUNCE, base.wordBounceEnabled),
                showAudioVisualization = flag(MonetKeys.SHOW_AUDIO_VISUALIZATION, base.showAudioVisualization),
                customBackgroundUri = settings[MonetKeys.BACKGROUND_IMAGE]?.takeIf { it.isNotBlank() },
            )
        }
    }
}

/** 设置键名（与 sonnet 的 localStorage 键同风格：小写下划线，跨端可对齐）。 */
object MonetKeys {
    const val BEAT_REACTIVE = "lyric_beat_reactive"
    const val BEAT_INTENSITY = "lyric_beat_intensity"
    const val BACKGROUND_LAYOUT = "monet_background_layout"
    const val BACKGROUND_DRIFT = "monet_background_drift"
    const val BACKGROUND_DRIFT_STRENGTH = "monet_background_drift_strength"
    const val BACKGROUND_STREAKS = "monet_background_streaks"
    const val LYRIC_FONT_STYLE = "monet_lyric_font_style"
    const val LYRIC_FONT_SCALE = "monet_lyric_font_scale"
    const val SHOW_ROMANIZATION = "monet_show_romanization"
    const val SHOW_TRANSLATION = "monet_show_translation"
    const val SHOW_AUDIO_VISUALIZATION = "monet_show_audio_visualization"
    const val WORD_BOUNCE = "monet_word_bounce"
    const val BACKGROUND_IMAGE = "monet_background_image"
}

/** 歌词字体三档，对应上游 `fontStyle` 的 `serif` / `sans` / `mono`。 */
enum class MonetLyricFontStyle(val key: String) {
    /** 宋体基底（上游同款「獅尾四季春加糖 SC」，本端内置）。 */
    SERIF("serif"),

    /** 系统无衬线（黑体）。 */
    SANS("sans"),

    /** 等宽。 */
    MONO("mono"),
    ;

    companion object {
        fun fromKey(key: String?): MonetLyricFontStyle =
            entries.firstOrNull { it.key == key } ?: SERIF
    }
}

/** 背景布局两档，对应上游 `MonetBackgroundLayout`。 */
enum class MonetBackgroundLayout {
    /** 整幅铺满 + 可读性渐变。 */
    FULL_OVERLAY,

    /** 左侧半屏图（带斜线遮罩）+ 右侧渐变底（上游默认）。 */
    HALF_PANE_GRADIENT,
}
