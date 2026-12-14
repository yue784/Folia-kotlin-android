package dev.folia.domain.model

/**
 * 播放页歌词样式。id 与上游 `src/types/visualizerModes.ts` 的 mode 字符串一致，
 * 设置里存 id，跨端配置可以对得上。
 *
 * 第一批是**纯 Compose 文本**五种：`monet`（已有）、`classic`、`still`、`tilt`、`partita`。
 * 第二批是纯 Canvas / 离屏文本实现的五种：`cadenza`（心象）、`claddagh`（回环）、
 * `cappella`（群唱）、`fume`（浮名）、`pendolo`（时计，取上游 Canvas2D 回退路径）。
 * 上游剩下的 diorama、machi、metaphor、sonnet、tempera 依赖 WebGL 3D / Pixi 滤镜，
 * 尚未移植。
 */
enum class LyricVisualStyle(val key: String, val label: String, val hint: String) {
    /** 莫奈：左侧歌词列 + 左上曲目块，逐字点亮 + 脉冲（本仓库既有实现）。 */
    MONET("monet", "莫奈", "左侧歌词列，逐字点亮"),

    /** 流光：单行居中，词各自从随机方向飞入、弹簧落位（上游 `classic`）。 */
    CLASSIC("classic", "流光", "单行居中，逐词飞入"),

    /** 静止：三行静态歌词，当前行放大（上游 `still`）。 */
    STILL("still", "静止", "三行静态，低占用"),

    /** 倾诉：一行拆 1~4 段，主行水平、副行斜体错落（上游 `tilt`）。 */
    TILT("tilt", "倾诉", "主行水平，副行倾斜"),

    /** 云阶：一行切成若干块，竖向码成一列、左右交错（上游 `partita`）。 */
    PARTITA("partita", "云阶", "分块竖排，左右错落"),

    /** 心象：整行散成云，焦点词被放大居中、光圈套住（上游 `cadenza`）。 */
    CADENZA("cadenza", "心象", "字散成云，焦点词套光圈"),

    /** 回环：一行字沿倾斜椭圆环排开，换行时整环转半圈（上游 `claddagh`）。 */
    CLADDAGH("claddagh", "回环", "椭圆环排字，整环转动"),

    /** 群唱：歌词变成左右交替的聊天气泡，逐字浮现（上游 `cappella`）。 */
    CAPPELLA("cappella", "群唱", "歌词排成聊天气泡"),

    /** 浮名：全曲排成一篇文章，相机在字里行间推移（上游 `fume`）。 */
    FUME("fume", "浮名", "全曲成文，相机穿行"),

    /** 时计：表盘齿轮 + 沿弧线排布的歌词，换行棘轮式转动（上游 `pendolo`）。 */
    PENDOLO("pendolo", "时计", "表盘齿轮，弧线排词"),

    /** 雾笺：雨夜车窗，歌词按笔顺一笔一笔写在起雾的玻璃上（上游 `nebbia`，GLES 3.0）。 */
    NEBBIA("nebbia", "雾笺", "雨夜车窗，手写歌词起雾"),

    /** 花火：夜空里放烟花，歌词逐字炸开成色带，MG 装饰件跟着字跑（上游 `hanabi`，GLES 3.0）。 */
    HANABI("hanabi", "花火", "夜空烟花，逐字炸开"),

    /**
     * 绘光：体积光柱穿过烟雾，歌词落在光束里，唱到哪个字就被哪束光照亮
     * （上游 `lumiere`，GLES 3.0 双组 bloom + 全屏光场 pass）。
     */
    LUMIERE("lumiere", "绘光", "光柱穿雾，逐字被照亮"),

    /**
     * 商籁：海报式排版 —— 每段选一个主词放大、其余按编辑栏/冲击/拼贴等版式落位，
     * 镜头缓慢推近，画框是四角的非对称角标（上游 `sonnet`）。
     */
    SONNET("sonnet", "商籁", "海报排版，镜头推近"),

    ;

    companion object {
        fun fromKey(key: String?): LyricVisualStyle =
            entries.firstOrNull { it.key == key } ?: MONET
    }
}

/** 歌词样式的持久化键与各样式自有的调参键（与上游 localStorage 键同风格）。 */
object LyricStyleKeys {
    /** 当前样式 id，取值见 [LyricVisualStyle.key]。 */
    const val STYLE = "lyric_visual_style"

    // ---- classic（上游 `classic_tuning`）----
    const val CLASSIC_WORD_ROTATION = "classic_word_rotation"
    const val CLASSIC_BREATHING_FLOAT = "classic_breathing_float"
    const val CLASSIC_WORD_SPACING = "classic_word_spacing"
    const val CLASSIC_AVOID_OVERLAP = "classic_avoid_overlap"
    const val CLASSIC_LEGACY_LAYOUT = "classic_legacy_layout"

    // ---- tilt（上游 `tilt_tuning`）----
    const val TILT_SPLIT_PROBABILITY = "tilt_split_probability"
    const val TILT_STYLE_PROBABILITY = "tilt_style_probability"
    const val TILT_COLOR_SCHEME = "tilt_color_scheme"

    // ---- partita（上游 `partita_tuning`）----
    const val PARTITA_GUIDE_LINES = "partita_guide_lines"
    const val PARTITA_SEMANTIC_LAYOUT = "partita_semantic_layout"
    const val PARTITA_STAGGER_MIN = "partita_stagger_min"
    const val PARTITA_STAGGER_MAX = "partita_stagger_max"
    const val PARTITA_AVOID_OVERLAP = "partita_avoid_overlap"

    // ---- lumiere（上游 `lumiere_tuning`）----
    const val LUMIERE_LIGHT_INTENSITY = "lumiere_light_intensity"
    const val LUMIERE_AUDIO_RESPONSE = "lumiere_audio_response"
    const val LUMIERE_FOG_DENSITY = "lumiere_fog_density"
    const val LUMIERE_DARK_FIELD = "lumiere_dark_field"
    const val LUMIERE_BLOOM = "lumiere_bloom"
    const val LUMIERE_TEXT_BLOOM = "lumiere_text_bloom"
    const val LUMIERE_UNLIT_OPACITY = "lumiere_unlit_opacity"
    const val LUMIERE_DECAY = "lumiere_decay"
    const val LUMIERE_ECHO = "lumiere_echo"
    const val LUMIERE_LINE_ART = "lumiere_line_art"
    const val LUMIERE_FRONT_BOKEH = "lumiere_front_bokeh"
    const val LUMIERE_OVERLAY_FRAME = "lumiere_overlay_frame"
    const val LUMIERE_TEXT_ONLY = "lumiere_text_only"
    const val LUMIERE_THEME_COLOR_MIX = "lumiere_theme_color_mix"

    /** 底部共享字幕的档位（上游 `subtitleOverlayLayout`），默认 `translation`。 */
    const val SUBTITLE_OVERLAY_LAYOUT = "subtitle_overlay_layout"
}

/** tilt 的四种配色（上游 `TiltColorScheme`），取值与上游一致。 */
enum class TiltColorScheme(val key: String, val label: String) {
    DEFAULT("default", "主色 / 强调"),
    SWAP("swap", "强调 / 主色"),
    ACCENT_ALL("accentAll", "全强调色"),
    PRIMARY_ALL("primaryAll", "全主色"),
    ;

    companion object {
        fun fromKey(key: String?): TiltColorScheme =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * 非莫奈样式的调参快照。
 *
 * 默认值逐项取自上游 `src/types.ts`：
 *  - `DEFAULT_CLASSIC_TUNING`：rotation=true / breathingFloat=1 / legacy=false / spacing=0.7 / avoidOverlap=false
 *  - `DEFAULT_TILT_TUNING`：splitProbability=0.75 / tiltStyleProbability=0.35 / colorScheme='default'
 *  - `DEFAULT_PARTITA_TUNING`：showGuideLines=true / useSemanticLayout=true / staggerMin=20 /
 *    staggerMax=100 / avoidOverlap=false
 */
data class LyricStyleSettings(
    val classicWordRotation: Boolean = true,
    val classicBreathingFloat: Float = 1f,
    val classicWordSpacing: Float = 0.7f,
    val classicAvoidOverlap: Boolean = false,
    val classicLegacyLayout: Boolean = false,
    val tiltSplitProbability: Float = 0.75f,
    val tiltStyleProbability: Float = 0.35f,
    val tiltColorScheme: TiltColorScheme = TiltColorScheme.DEFAULT,

    // ---- partita ----
    /** 块左侧/右侧的引导线（上游 `showGuideLines`，默认开）。 */
    val partitaGuideLines: Boolean = true,
    /** 先按语义合词再切块（上游 `useSemanticLayout`，默认开）。 */
    val partitaSemanticLayout: Boolean = true,
    /** 左右交错的最小/最大幅度（上游 20 / 100，单位 CSS px）。 */
    val partitaStaggerMin: Float = 20f,
    val partitaStaggerMax: Float = 100f,
    /** 打开后块与块之间按词的旋转包围盒补间距（上游 `avoidOverlap`，默认关）。 */
    val partitaAvoidOverlap: Boolean = false,

    // ---- lumiere ----
    /** 光强倍率（上游默认 1）。 */
    val lumiereLightIntensity: Float = 1f,
    /** 光束随低频变亮的程度（1 = 低频打满时亮 15%，0 = 不随音乐变）。 */
    val lumiereAudioResponse: Float = 1f,
    /** 烟雾浓度倍率。 */
    val lumiereFogDensity: Float = 1f,
    /** 暗场强度 0..1（浅色主题保底 0.94）。 */
    val lumiereDarkField: Float = 0.75f,
    /** 图形组 bloom 强度倍率。 */
    val lumiereBloom: Float = 1f,
    /** 文字组 bloom 强度倍率。 */
    val lumiereTextBloom: Float = 1f,
    /** 未唱字的不透明度。 */
    val lumiereUnlitOpacity: Float = 0.22f,
    /** 崩解强度倍率（0 = 字一直待在排版位置上）。 */
    val lumiereDecay: Float = 1f,
    /** 背景歌词（巨大碎片字）的亮度倍率（0 = 关）。 */
    val lumiereEcho: Float = 1f,
    /** 线稿。 */
    val lumiereLineArt: Boolean = true,
    /** 前景散景。 */
    val lumiereFrontBokeh: Boolean = true,
    /** 画框装饰（四角、刻度与对位十字）。 */
    val lumiereOverlayFrame: Boolean = true,
    /** 仅显示歌词文字：只画字与字上的效果。 */
    val lumiereTextOnly: Boolean = false,
    /** 主题色占比 0..1：0 = 香槟金光，越高光色越接近强调色、字色越接近主色 / 次色。 */
    val lumiereThemeColorMix: Float = 0.3f,

    /** 底部共享字幕的档位字符串（见 `SubtitleLayout`），默认 `translation`。 */
    val subtitleOverlayLayout: String = "translation",
) {
    companion object {
        val DEFAULT = LyricStyleSettings()

        fun fromSettings(settings: Map<String, String>): LyricStyleSettings {
            val base = DEFAULT
            fun flag(key: String, fallback: Boolean) = settings[key]?.let { it == "true" } ?: fallback
            fun range(key: String, fallback: Float) =
                settings[key]?.toFloatOrNull()?.coerceIn(0f, 2f) ?: fallback
            fun rangeIn(key: String, fallback: Float, min: Float, max: Float) =
                settings[key]?.toFloatOrNull()?.coerceIn(min, max) ?: fallback
            return LyricStyleSettings(
                classicWordRotation = flag(LyricStyleKeys.CLASSIC_WORD_ROTATION, base.classicWordRotation),
                classicBreathingFloat = range(
                    LyricStyleKeys.CLASSIC_BREATHING_FLOAT,
                    base.classicBreathingFloat,
                ),
                classicWordSpacing = range(LyricStyleKeys.CLASSIC_WORD_SPACING, base.classicWordSpacing),
                classicAvoidOverlap = flag(
                    LyricStyleKeys.CLASSIC_AVOID_OVERLAP,
                    base.classicAvoidOverlap,
                ),
                classicLegacyLayout = flag(
                    LyricStyleKeys.CLASSIC_LEGACY_LAYOUT,
                    base.classicLegacyLayout,
                ),
                tiltSplitProbability = settings[LyricStyleKeys.TILT_SPLIT_PROBABILITY]
                    ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: base.tiltSplitProbability,
                tiltStyleProbability = settings[LyricStyleKeys.TILT_STYLE_PROBABILITY]
                    ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: base.tiltStyleProbability,
                tiltColorScheme = TiltColorScheme.fromKey(settings[LyricStyleKeys.TILT_COLOR_SCHEME]),
                partitaGuideLines = flag(LyricStyleKeys.PARTITA_GUIDE_LINES, base.partitaGuideLines),
                partitaSemanticLayout = flag(
                    LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT,
                    base.partitaSemanticLayout,
                ),
                // 上游把两个交错值夹在 0..180，且小的在前（`resolvePartitaTuning`）。
                partitaStaggerMin = settings[LyricStyleKeys.PARTITA_STAGGER_MIN]
                    ?.toFloatOrNull()?.coerceIn(0f, 180f) ?: base.partitaStaggerMin,
                partitaStaggerMax = settings[LyricStyleKeys.PARTITA_STAGGER_MAX]
                    ?.toFloatOrNull()?.coerceIn(0f, 180f) ?: base.partitaStaggerMax,
                partitaAvoidOverlap = flag(
                    LyricStyleKeys.PARTITA_AVOID_OVERLAP,
                    base.partitaAvoidOverlap,
                ),
                lumiereLightIntensity = rangeIn(
                    LyricStyleKeys.LUMIERE_LIGHT_INTENSITY,
                    base.lumiereLightIntensity,
                    0.4f,
                    1.8f,
                ),
                lumiereAudioResponse = range(LyricStyleKeys.LUMIERE_AUDIO_RESPONSE, base.lumiereAudioResponse),
                lumiereFogDensity = range(LyricStyleKeys.LUMIERE_FOG_DENSITY, base.lumiereFogDensity),
                lumiereDarkField = rangeIn(
                    LyricStyleKeys.LUMIERE_DARK_FIELD,
                    base.lumiereDarkField,
                    0f,
                    1f,
                ),
                lumiereBloom = rangeIn(LyricStyleKeys.LUMIERE_BLOOM, base.lumiereBloom, 0f, 2f),
                lumiereTextBloom = rangeIn(LyricStyleKeys.LUMIERE_TEXT_BLOOM, base.lumiereTextBloom, 0f, 2f),
                lumiereUnlitOpacity = rangeIn(
                    LyricStyleKeys.LUMIERE_UNLIT_OPACITY,
                    base.lumiereUnlitOpacity,
                    0f,
                    0.8f,
                ),
                lumiereDecay = rangeIn(LyricStyleKeys.LUMIERE_DECAY, base.lumiereDecay, 0f, 1.6f),
                lumiereEcho = rangeIn(LyricStyleKeys.LUMIERE_ECHO, base.lumiereEcho, 0f, 1.6f),
                lumiereLineArt = flag(LyricStyleKeys.LUMIERE_LINE_ART, base.lumiereLineArt),
                lumiereFrontBokeh = flag(LyricStyleKeys.LUMIERE_FRONT_BOKEH, base.lumiereFrontBokeh),
                lumiereOverlayFrame = flag(LyricStyleKeys.LUMIERE_OVERLAY_FRAME, base.lumiereOverlayFrame),
                lumiereTextOnly = flag(LyricStyleKeys.LUMIERE_TEXT_ONLY, base.lumiereTextOnly),
                lumiereThemeColorMix = rangeIn(
                    LyricStyleKeys.LUMIERE_THEME_COLOR_MIX,
                    base.lumiereThemeColorMix,
                    0f,
                    1f,
                ),
                subtitleOverlayLayout = settings[LyricStyleKeys.SUBTITLE_OVERLAY_LAYOUT]
                    ?.takeIf { it.isNotBlank() } ?: base.subtitleOverlayLayout,
            )
        }
    }
}
