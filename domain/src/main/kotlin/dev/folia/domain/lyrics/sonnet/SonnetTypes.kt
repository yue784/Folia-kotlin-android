package dev.folia.domain.lyrics.sonnet

/**
 * 商籁（sonnet）的数据模型：段落 → 镜头 → 语义段 → 逐字。
 *
 * 全部是纯数据，不含 Android 依赖；渲染层只消费编译结果，因此可以跨线程、按曲目缓存。
 * 字段与上游 `sonnet/types.ts` 对齐，但只保留本端 M1 真正消费的部分（见
 * `docs/ui-replication/15-剩余13种样式移植方案.md` 的 sonnet 规格）。
 */

/** 七种镜头（上游 `SonnetShotKind`）。 */
enum class SonnetShotKind(val key: String) {
    EDITORIAL_COLUMN("editorial-column"),
    TYPE_IMPACT("type-impact"),
    FRAGMENT_COLLAGE("fragment-collage"),
    TRACKING_RIBBON("tracking-ribbon"),
    MASK_REVEAL("mask-reveal"),
    POSTER_BLOCKS("poster-blocks"),
    QUIET_TABLEAU("quiet-tableau"),
    ;

    companion object {
        val ALL: List<SonnetShotKind> = entries.toList()
    }
}

/** 段落性质（上游 `classifyParagraph`）。 */
enum class SonnetParagraphKind { VERSE, CHORUS, BREAK, OUTRO, BREATH, LIFT }

/** 段落转场（`camera-pull` 实际只改透明度，见上游注释）。 */
enum class SonnetTransitionKind { FAST_BLUR, MONO_GLITCH, CAMERA_PULL }

/** 一个字的起止（秒）。 */
data class SonnetGlyph(
    val char: String,
    val start: Double,
    val end: Double,
)

/** 一个语义段：排版与角色选择的最小单位。 */
data class SonnetSegment(
    val text: String,
    val start: Double,
    val end: Double,
    val glyphs: List<SonnetGlyph>,
    /** 由实词构成（标点段不参与 hero 评选）。 */
    val wordLike: Boolean,
)

/** 一行歌词（秒），`renderEnd` 已按下一行起点封顶。 */
data class SonnetLine(
    val start: Double,
    val end: Double,
    val renderEnd: Double,
    val text: String,
    val segments: List<SonnetSegment>,
    val isChorus: Boolean,
    /** TTML `songPart` 等段落标记（上游判别 chorus/bridge/break）。 */
    val songPart: String? = null,
)

/** 一个镜头：一组行 + 相机初始参数。 */
data class SonnetShot(
    val kind: SonnetShotKind,
    val start: Double,
    val end: Double,
    val lineIndices: List<Int>,
    /** 相对画面中心的横向/纵向偏移（画面比例，±0.09 / ±0.07）。 */
    val offsetX: Double,
    val offsetY: Double,
    val zoom: Double,
    val rotation: Double,
)

/** 一个段落：若干镜头 + 出场转场。 */
data class SonnetParagraph(
    val kind: SonnetParagraphKind,
    val start: Double,
    val end: Double,
    val lines: List<SonnetLine>,
    val shots: List<SonnetShot>,
    val transition: SonnetTransitionKind,
    val transitionDuration: Double,
)

/** 整首编译结果。 */
data class SonnetProgram(
    val seed: String,
    val lines: List<SonnetLine>,
    val paragraphs: List<SonnetParagraph>,
    val lyricEnd: Double?,
)

/**
 * 商籁调参（默认值与上游 `DEFAULT_SONNET_TUNING` 中影响 M1 的字段一致）。
 */
data class SonnetTuning(
    val cameraIntensity: Double = 1.0,
    val typographyMotion: Double = 1.0,
    val showOnlyText: Boolean = false,
    val showGuide: Boolean = true,
    val showBackgroundMg: Boolean = true,
    /** 固定几何 & 开放画框（上游 showFixedGeo）。 */
    val showFixedGeo: Boolean = true,
    /** 背景粒子 & 主题图标（上游 showBackgroundDecor）。 */
    val showBackgroundDecor: Boolean = true,
    /** 巨大空心装饰字（上游 showGiantDecorativeText）。 */
    val showGiantDecorativeText: Boolean = true,
    val enableTransitions: Boolean = true,
    /** 上游外层画框模式："full" 显示角标与元信息，其余隐藏。 */
    val outerFrameMode: String = "full",
    /** 上游 mgDensity*5+4 的背景 HUD 线密度；默认 1.0 → 9 条。 */
    val mgDensity: Double = 1.0,
    val showFrame: Boolean = true,
    val fontSizeScale: Double = 1.0,
    /** 纹理分辨率 0.5..4（上游默认 1.5）。 */
    val textureResolution: Double = 1.5,
    val postProcessEnabled: Boolean = false,
    val postProcessGrain: Double = 0.2,
    val postProcessContrast: Double = 0.0,
    val postProcessRgbShift: Double = 0.0,
    val postProcessHalftone: Double = 0.0,
    val postProcessVignette: Double = 0.85,
    val postProcessLensDistortion: Double = 0.3,
    val postProcessLensDispersion: Double = 0.6,
)

/** 逐帧镜头姿态（dp / 弧度）。 */
data class SonnetShotFrame(
    val offsetX: Double,
    val offsetY: Double,
    val scale: Double,
    val rotation: Double,
)

/**
 * 一个 shot 在某一时刻的镜头状态，对应上游 `sonnetShotFrame.updateSonnetShot` 写进
 * `shotContainer` 的 position / pivot / scale / rotation。
 *
 * 子节点坐标是布局坐标（中心为 0），渲染时按下式映射：
 * `screen = position + R(rotation) * scale * (child - pivot)`。
 */
data class SonnetCameraState(
    val positionX: Double,
    val positionY: Double,
    val pivotX: Double,
    val pivotY: Double,
    val scale: Double,
    val rotation: Double,
    /** 未乘 cameraIntensity 的镜头路径位移（装饰视差用）。 */
    val frameX: Double,
    val frameY: Double,
    /** 未乘 cameraIntensity 的镜头路径缩放（粒子层缩放用）。 */
    val frameScale: Double = 1.0,
    val cameraIntensity: Double,
    /** 文字入场位移是否生效的尺度（typographyMotion × 主题动画强度）。 */
    val motionScale: Double,
)

/** 一个字形（grapheme）的落点与入场参数（dp / 秒）。坐标相对镜头容器原点。 */
data class SonnetGlyphPlacement(
    val char: String,
    val baseX: Double,
    val baseY: Double,
    val enterX: Double,
    val enterY: Double,
    val entryRotation: Double,
    val startTime: Double,
    val settleTime: Double,
    /** 装饰字的视差深度（0 表示不参与视差）。 */
    val zDepth: Double,
)

/**
 * 一个语义段在画面上的落点（dp）。
 *
 * `centerX` / `centerY` 相对**画面中心**（上游 Pixi 的 stage 坐标同样是中心原点），
 * 渲染时再加 `width/2`、`height/2`。`vertical` 表示 CJK 竖排（字沿 y 轴逐字排）；
 * `enterX/enterY` 是入场方向上的偏移（上游每个 box 的 enter 向量）。
 */
data class SonnetPlacement(
    val segment: SonnetSegment,
    val role: SonnetRole,
    val centerX: Double,
    val centerY: Double,
    val fontDp: Double,
    val rotation: Double,
    val vertical: Boolean = false,
    val enterX: Double = 0.0,
    val enterY: Double = 0.0,
    /** 逐字落点；上游 `buildSonnetGlyphLayout` 的输出。 */
    val glyphs: List<SonnetGlyphPlacement> = emptyList(),
    /** 上游 placement.timingPhase（引导线回退方向/时序用）。 */
    val timingPhase: Double = 0.5,
    /** 上游 placement.layoutDirection："horizontal" 或 "vertical"。 */
    val layoutDirection: String = "horizontal",
    /** 上游 segmentIndex：段在 shot 中的顺序。 */
    val segmentIndex: Int = 0,
)

/** 文字角色（上游 `SonnetSegmentRole`）。 */
enum class SonnetRole { HERO, SEMI_HERO, SUPPORT, DECORATION }
