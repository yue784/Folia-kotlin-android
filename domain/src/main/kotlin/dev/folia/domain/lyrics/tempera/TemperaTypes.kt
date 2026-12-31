package dev.folia.domain.lyrics.tempera

import kotlin.math.cos
import kotlin.math.sin

/**
 * 凝彩（tempera）的公共模型（上游 `tempera/types.ts` + `src/types.ts` 的 Tempera 部分）。
 *
 * 全部为纯数据：节目编译、排版、运动、调色板与图形语汇都在 domain 层，
 * 渲染层只消费这些结果。坐标/时间统一用上游语义：时间秒（Double），画面坐标逻辑 CSS px。
 */
enum class TemperaParagraphKind(val key: String) {
    BREATH("breath"),
    VERSE("verse"),
    LIFT("lift"),
    CHORUS("chorus"),
    BREAK("break"),
    OUTRO("outro"),
    ;

    companion object {
        fun fromKey(key: String): TemperaParagraphKind =
            entries.firstOrNull { it.key == key } ?: VERSE
    }
}

enum class TemperaParagraphBoundary(val key: String) {
    SONG_START("song-start"),
    TIME_GAP("time-gap"),
    METADATA("metadata"),
    DURATION_CAP("duration-cap"),
    LINE_CAP("line-cap"),
}

enum class TemperaTransitionKind(val key: String) {
    BLOCK_WIPE("block-wipe"),
    CAMERA_PAN("camera-pan"),
    SHAPE_CARRY("shape-carry"),
    ;

    companion object {
        val ALL: List<TemperaTransitionKind> = entries
    }
}

enum class TemperaDecorMotif(val key: String) {
    DIAMONDS("diamonds"),
    HATCH_TWIN("hatch-twin"),
    BAND_CROSS("band-cross"),
    POSTER_DIAMOND("poster-diamond"),
    DOODLE("doodle"),
    ;

    companion object {
        val ALL: List<TemperaDecorMotif> = entries
    }
}

enum class TemperaMood(val key: String) {
    QUIET("quiet"),
    NEUTRAL("neutral"),
    LOUD("loud"),
}

/** 121 个镜头构图种类（上游 `TEMPERA_SHOT_KINDS`，顺序一致）。 */
enum class TemperaShotKind(val key: String) {
    // Splits and grids
    DUO_SPLIT("duo-split"),
    QUAD_SPLIT("quad-split"),
    TRI_COLUMN("tri-column"),
    THIRDS_STACK("thirds-stack"),
    CHECKER_QUAD("checker-quad"),
    CORNER_WEDGE("corner-wedge"),
    DIAGONAL_HALVES("diagonal-halves"),
    CROSS_AXIS("cross-axis"),
    OFFSET_HALVES("offset-halves"),
    STAIR_BLOCKS("stair-blocks"),
    PILLAR_GAP("pillar-gap"),
    CORNER_QUAD("corner-quad"),
    SLIVER_STACK("sliver-stack"),

    // Bands
    BAND_STRIP("band-strip"),
    HORIZON_BAND("horizon-band"),
    DEEP_DIVE("deep-dive"),
    TONE_RAMP("tone-ramp"),
    DOUBLE_BAND("double-band"),
    TILT_BAND("tilt-band"),
    EDGE_RAILS("edge-rails"),
    GRADIENT_WALL("gradient-wall"),
    TERRACE("terrace"),

    // Frames and windows
    FRAME_WINDOW("frame-window"),
    DOUBLE_FRAME("double-frame"),
    CIRCLE_WINDOW("circle-window"),
    LADDER_FRAME("ladder-frame"),
    CORNER_BRACKETS("corner-brackets"),
    INSET_BOX("inset-box"),
    BRACKET_PAIR("bracket-pair"),
    ARCH_WINDOW("arch-window"),
    GRID_CELLS("grid-cells"),
    KEYHOLE("keyhole"),

    // Posters and shapes
    POSTER_PANEL("poster-panel"),
    DIAMOND_STACK("diamond-stack"),
    SLASH_POSTER("slash-poster"),
    ARROW_WEDGE("arrow-wedge"),
    EDGE_BLEED("edge-bleed"),
    TRIANGLE_MASS("triangle-mass"),
    RIBBON_CROSS("ribbon-cross"),
    HALF_DISC("half-disc"),
    STACKED_SLABS("stacked-slabs"),
    WEDGE_PAIR("wedge-pair"),

    // Sparse fields
    QUIET_LINE("quiet-line"),
    STARFIELD_DOTS("starfield-dots"),
    RIPPLE_LINES("ripple-lines"),
    HAIR_GRID("hair-grid"),
    MARGIN_RULE("margin-rule"),
    DOT_DRIFT("dot-drift"),
    ARC_SWEEP("arc-sweep"),
    BLANK_PAGE("blank-page"),

    // Cinema mattes
    CINEMA_SCOPE("cinema-scope"),
    CINEMA_WIDE("cinema-wide"),
    CINEMA_ACADEMY("cinema-academy"),
    CINEMA_SQUARE("cinema-square"),
    CINEMA_PORTRAIT("cinema-portrait"),
    CINEMA_TALL("cinema-tall"),
    CINEMA_TWIN("cinema-twin"),

    // Rounded shapes
    BUBBLE_DRIFT("bubble-drift"),
    CLOUD_WINDOW("cloud-window"),
    HEART_BURST("heart-burst"),
    SPARKLE_FIELD("sparkle-field"),
    PETAL_ARC("petal-arc"),
    SCALLOP_BAND("scallop-band"),
    RIBBON_LOOP("ribbon-loop"),
    ROUND_PLATE("round-plate"),
    HALO_BURST("halo-burst"),

    // Punched plates
    IRIS_HOLE("iris-hole"),
    SLOT_RAIL("slot-rail"),
    PUNCH_ROW("punch-row"),
    FILM_GATE("film-gate"),
    CROSS_VENT("cross-vent"),
    LOUVRE_SLATS("louvre-slats"),
    RING_EYE("ring-eye"),
    NOTCH_STACK("notch-stack"),
    WEDGE_GAP("wedge-gap"),
    DOT_SIEVE("dot-sieve"),

    // Instrument panels
    SIGHT_MARK("sight-mark"),
    DIAL_SCALE("dial-scale"),
    CHEVRON_RUN("chevron-run"),
    TALLY_COLUMN("tally-column"),
    GRID_FOCUS("grid-focus"),
    AXIS_CAPS("axis-caps"),
    STROBE_SLATS("strobe-slats"),
    OFFSET_PLATE("offset-plate"),
    RADIAL_COMB("radial-comb"),
    BRACKET_TARGET("bracket-target"),

    // Corridors
    FLOW_CHANNEL("flow-channel"),
    TWIN_CHANNEL("twin-channel"),
    REED_RUN("reed-run"),
    TAPER_CHANNEL("taper-channel"),
    CHAIN_PORTS("chain-ports"),
    DASH_CHANNEL("dash-channel"),
    WINDOW_RUN("window-run"),
    BRIDGE_SPAN("bridge-span"),
    BRAID_CHANNEL("braid-channel"),
    PORT_LADDER("port-ladder"),

    // Brutalist monoliths
    APEX_MASS("apex-mass"),
    ZIGGURAT("ziggurat"),
    SLAB_WALL("slab-wall"),
    CANTILEVER("cantilever"),
    PYLON_PAIR("pylon-pair"),
    BUNKER_SLIT("bunker-slit"),
    PLINTH_STACK("plinth-stack"),
    BUTTRESS_RUN("buttress-run"),
    VOID_CORE("void-core"),
    SHEAR_BLOCK("shear-block"),

    // Terrain
    RIDGE_LINE("ridge-line"),
    CHASM("chasm"),
    OVERHANG("overhang"),
    STEP_WELL("step-well"),
    PIER_ROW("pier-row"),
    REVETMENT("revetment"),
    TOWER_CROP("tower-crop"),
    LINTEL("lintel"),
    RUBBLE_FAN("rubble-fan"),
    GNOMON("gnomon"),

    // Monogatari interstitials
    MONOGATARI_CARD("monogatari-card"),
    MONOGATARI_RULE("monogatari-rule"),
    MONOGATARI_EDGE("monogatari-edge"),
    MONOGATARI_STACK("monogatari-stack"),
    MONOGATARI_FLASH("monogatari-flash"),
    ;

    companion object {
        val ALL: List<TemperaShotKind> = entries

        fun fromKey(key: String?): TemperaShotKind =
            entries.firstOrNull { it.key == key } ?: DUO_SPLIT
    }
}

// ─── 调参（上游 `TemperaTuning` / `DEFAULT_TEMPERA_TUNING`） ─────────────────

enum class TemperaColorMode(val key: String, val label: String) {
    DUO("duo", "主题双色"),
    MONO("mono", "黑白灰"),
    GRADIENT("gradient", "封面渐变"),
    ;

    companion object {
        fun fromKey(key: String?): TemperaColorMode =
            entries.firstOrNull { it.key == key } ?: DUO
    }
}

enum class TemperaLayerImageAlign(val key: String) {
    LEFT("left"),
    CENTER("center"),
    RIGHT("right"),
    FREE("free"),
    ;

    companion object {
        fun fromKey(key: String?): TemperaLayerImageAlign =
            entries.firstOrNull { it.key == key } ?: FREE
    }
}

enum class TemperaLayerImageVerticalAlign(val key: String) {
    TOP("top"),
    CENTER("center"),
    BOTTOM("bottom"),
    FREE("free"),
    ;

    companion object {
        fun fromKey(key: String?): TemperaLayerImageVerticalAlign =
            entries.firstOrNull { it.key == key } ?: BOTTOM
    }
}

data class TemperaLayerImage(
    val id: String,
    val name: String,
    val align: TemperaLayerImageAlign = TemperaLayerImageAlign.FREE,
    val verticalAlign: TemperaLayerImageVerticalAlign = TemperaLayerImageVerticalAlign.BOTTOM,
    val scale: Float = 0.7f,
    val opacity: Float = 1f,
)

const val TEMPERA_MAX_LAYER_IMAGES = 16

/** 画布图片的深度层：歌词之前 / 之后。 */
enum class TemperaLayerImageDepth(val key: String) {
    BACK("back"),
    FRONT("front"),
    ;

    companion object {
        fun fromKey(key: String?): TemperaLayerImageDepth =
            entries.firstOrNull { it.key == key } ?: BACK
    }
}

/** 分辨率与抗锯齿的样式覆盖（上游 `LyricRenderOverride`）：`global` 表示跟随全局档位。 */
data class TemperaRenderOverride(
    val scale: String = "global",
    val antialias: String = "global",
)

/** 凝彩调参（上游 `TemperaTuning`）；默认值逐项取自 `DEFAULT_TEMPERA_TUNING`。 */
data class TemperaTuning(
    val render: TemperaRenderOverride = TemperaRenderOverride(),
    val cameraIntensity: Float = 1f,
    val glyphMotion: Float = 1f,
    val wholeLineLyrics: Boolean = false,
    val glyphSettleStretch: Float = 0.5f,
    val depthOfField: Float = 1f,
    val depthPan: Float = 1f,
    val glyphDepth: Float = 1f,
    val colorMode: TemperaColorMode = TemperaColorMode.DUO,
    val showBlocks: Boolean = true,
    val showDecor: Boolean = true,
    val showCornerMarks: Boolean = true,
    val textInversion: Boolean = true,
    val layerImages: List<TemperaLayerImage> = emptyList(),
    val layerImageDepth: TemperaLayerImageDepth = TemperaLayerImageDepth.BACK,
    val layerImageFrequency: Float = 0.6f,
    val enableTransitions: Boolean = true,
    val textureResolution: Float = 1.5f,
    val postProcessEnabled: Boolean = true,
    val postProcessTextureCompression: Boolean = false,
    val postProcessGrain: Float = 0.2f,
    val postProcessContrast: Float = 0f,
    val postProcessRgbShift: Float = 0f,
    val postProcessVignette: Float = 0.85f,
    val postProcessLensDistortion: Float = 0.3f,
) {
    companion object {
        val DEFAULT = TemperaTuning()
    }
}

// ─── 节目模型（上游 `types.ts`） ───────────────────────────────────────────

/** 字素时间（上游 `GraphemeTiming`，秒）。 */
data class TemperaGrapheme(
    val char: String,
    val start: Double,
    val end: Double,
)

data class TemperaSegment(
    val text: String,
    val startOffset: Int,
    val endOffset: Int,
    val graphemes: List<TemperaGrapheme>,
    val startTime: Double,
    val endTime: Double,
    val isWordLike: Boolean,
)

/** 参与编译的歌词行（上游 `Line` 的凝彩所需字段子集）。 */
data class TemperaSourceLine(
    /** 原始歌词行在列表里的下标（与上游 `line.sourceIndex` 对应，用于定位/着色）。 */
    val sourceIndex: Int,
    val startTime: Double,
    val endTime: Double,
    val fullText: String,
    val isChorus: Boolean,
    val songPart: String?,
    val blockIndex: Int?,
    /** 解析层的逐词时间（行文本偏移需自洽），可为空。 */
    val words: List<TemperaSourceWord>,
    /** 用户保存的手动分词（上游 `Line.wordSegments`）；null 时走预切/自动。 */
    val wordSegments: List<String>? = null,
    /** icu-folia 预切分词（上游 `Line.autoWordSegments`）。 */
    val autoWordSegments: List<String>? = null,
)

data class TemperaSourceWord(
    val text: String,
    val startTime: Double,
    val endTime: Double,
)

data class TemperaCompiledLine(
    val sourceIndex: Int,
    val line: TemperaSourceLine,
    val renderEndTime: Double,
    val segments: List<TemperaSegment>,
)

data class TemperaCameraKey(
    val x: Double,
    val y: Double,
    val zoom: Double,
    val rotation: Double,
)

data class TemperaDecorFragment(
    val char: String,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val scale: Double,
)

data class TemperaDecorWatermark(
    val text: String,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val scale: Double,
)

data class TemperaDecorSpec(
    val motif: TemperaDecorMotif,
    val hatchAngle: Double,
    val crossCount: Int,
    val scribbleSeed: Long,
    val fragments: List<TemperaDecorFragment>,
    val watermark: TemperaDecorWatermark?,
)

data class TemperaShotSlice(
    val lineIndex: Int,
    val segmentStart: Int,
    val segmentEnd: Int,
)

data class TemperaShot(
    val id: String,
    val kind: TemperaShotKind,
    val startTime: Double,
    val endTime: Double,
    val lyricEndTime: Double,
    val slices: List<TemperaShotSlice>,
    val isBridge: Boolean,
    val camera: TemperaCameraKey,
    val cameraEnd: TemperaCameraKey,
    val flowAngle: Double,
    val decor: TemperaDecorSpec,
)

data class TemperaTransition(
    val kind: TemperaTransitionKind,
    val startTime: Double,
    val endTime: Double,
)

data class TemperaParagraph(
    val id: String,
    val kind: TemperaParagraphKind,
    val boundary: TemperaParagraphBoundary,
    val startTime: Double,
    val endTime: Double,
    val lines: List<TemperaCompiledLine>,
    val shots: List<TemperaShot>,
    val transitionOut: TemperaTransition?,
)

data class TemperaProgram(
    val version: Int = 1,
    val seed: String,
    val paragraphGapThreshold: Double,
    val paragraphs: List<TemperaParagraph>,
) {
    companion object {
        val EMPTY = TemperaProgram(1, "tempera", 0.0, emptyList())
    }
}

// ─── 镜头档案（上游 `TemperaShotProfile`） ─────────────────────────────────

enum class TemperaRegionAlign(val key: String) {
    CENTER("center"),
    LEFT("left"),
    RIGHT("right"),
}

data class TemperaShotRegion(
    val cx: Double,
    val cy: Double,
    val w: Double,
    val h: Double,
    val align: TemperaRegionAlign = TemperaRegionAlign.CENTER,
    val rotation: Double = 0.0,
    val fontScale: Double = 1.0,
)

data class TemperaEnter2D(
    val x: Double,
    val y: Double,
)

data class TemperaCameraProfile(
    val travel: Double,
    val zoomStart: Double,
    val zoomEnd: Double,
)

data class TemperaShotProfile(
    val region: TemperaShotRegion,
    val enter: TemperaEnter2D,
    val camera: TemperaCameraProfile,
    val mood: TemperaMood,
    val sharedDecor: Boolean = true,
)

// ─── 其它纯数据帧（供 domain/app 共用） ───────────────────────────────────

/** 镜头运动帧（上游 `TemperaCameraFrame`）。 */
data class TemperaCameraFrame(
    val x: Double,
    val y: Double,
    val scale: Double,
    val rotation: Double,
)

/** 逐字运动帧（上游 `TemperaGlyphMotionFrame`）。 */
data class TemperaGlyphMotionFrame(
    val x: Double,
    val y: Double,
    val rotation: Double,
    val scaleX: Double,
    val scaleY: Double,
    val alpha: Double,
    val echoX: Double,
    val echoY: Double,
    val echoAlpha: Double,
    val visible: Boolean,
)

/** 段落/场景转场帧（上游 `TemperaTransitionFrame`）。 */
data class TemperaTransitionFrame(
    val x: Double,
    val y: Double,
    val scale: Double,
    val rotation: Double,
    val alpha: Double,
    val blur: Double,
    val wipe: Double,
    val wipeAngle: Double,
) {
    companion object {
        val IDLE = TemperaTransitionFrame(0.0, 0.0, 1.0, 0.0, 1.0, 0.0, 0.0, 0.0)
    }
}

/** 极小的数学助手，避免各处重复写钳位。 */
internal fun temperaClamp(value: Double, min: Double, max: Double): Double =
    if (value < min) min else if (value > max) max else value

internal fun temperaClamp01(value: Double): Double = temperaClamp(value, 0.0, 1.0)

internal fun temperaMix(from: Double, to: Double, amount: Double): Double = from + (to - from) * amount

internal fun rotateAround(x: Double, y: Double, cx: Double, cy: Double, angle: Double): DoubleArray {
    if (angle == 0.0) return doubleArrayOf(x, y)
    val c = cos(angle)
    val s = sin(angle)
    val dx = x - cx
    val dy = y - cy
    return doubleArrayOf(cx + dx * c - dy * s, cy + dx * s + dy * c)
}
