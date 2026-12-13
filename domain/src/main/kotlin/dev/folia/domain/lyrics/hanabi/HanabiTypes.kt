package dev.folia.domain.lyrics.hanabi

/**
 * 上游 `src/components/visualizer/hanabi/types.ts` 的 Kotlin 移植：花火（hanabi）风格包的共享类型。
 *
 * 文字引擎、MG 部件库、场景三块只通过这里的数据对接。时间统一用**秒 Double**（与上游一致），
 * 歌词侧的毫秒在入口处换算；所有随机量都走 [HanabiRandom]，与 JS 逐位一致。
 */

// ─── 颜色 ──────────────────────────────────────────────────────────────

/** 一个镜头用的调色板（0xRRGGBB）。 */
data class HanabiPalette(
    /** 色块上的字色。 */
    val ink: Int,
    /** 反差色：描边、没有色块时的字色、纸白。 */
    val paper: Int,
    /** 字底色块（按顺序循环取；2–3 个）。 */
    val blocks: List<Int>,
    /** 烟花与火花（3–5 个）。 */
    val sparks: List<Int>,
    /** MG 装饰件的主色。 */
    val accent: Int,
    /** 光晕 / 辉光。 */
    val glow: Int,
)

enum class PaletteRole(val key: String) {
    NIGHT("night"), FESTIVAL("festival"), PASTEL("pastel"), MONO("mono"),
    GOLD("gold"), NEON("neon"), SAKURA("sakura"), OCEAN("ocean"), KAWAII("kawaii"),
}

// ─── 文字 ──────────────────────────────────────────────────────────────

enum class TextLayout(val key: String) {
    CENTER("center"),
    LEFT("left"),
    RIGHT("right"),
    STAGGER("stagger"),
    DIAGONAL("diagonal"),
    SCATTER("scatter"),
    VERTICAL("vertical"),
    VERTICAL_SPLIT("vertical-split"),
    ARC("arc"),
}

enum class BlockStyle(val key: String) {
    NONE("none"),
    TILE("tile"),
    BAND("band"),
    SLANT("slant"),
    DOUBLE("double"),
    PILL("pill"),
    SPLIT("split"),
    TICKET("ticket"),
    MARKER("marker"),
    OUTLINE("outline"),
    CIRCLE("circle"),
    STAIR("stair"),
}

enum class EnterFx(val key: String) {
    POP("pop"),
    DROP("drop"),
    RISE("rise"),
    SPIN("spin"),
    WIPE("wipe"),
    TYPE("type"),
    SCRAMBLE("scramble"),
    STRETCH("stretch"),
    ELASTIC("elastic"),
    SPLIT("split"),
    SPIRAL("spiral"),
    FLIP("flip"),
    GLITCH("glitch"),
    STAMP("stamp"),
    WAVE("wave"),
    ZOOM("zoom"),
    BURST("burst"),
}

enum class SingFx(val key: String) {
    NONE("none"),
    BOUNCE("bounce"),
    FLASH("flash"),
    SWELL("swell"),
    SHAKE("shake"),
    JUMP("jump"),
    GLOW("glow"),
    UNDERLINE("underline"),
    COLOR("color"),
}

enum class ExitFx(val key: String) {
    ASCEND("ascend"),
    SCATTER("scatter"),
    SHRINK("shrink"),
    SLIDE("slide"),
    DISSOLVE("dissolve"),
    FALL("fall"),
    BLINK("blink"),
}

data class TextSpec(
    val layout: TextLayout,
    /** 主字号（占画面短边的比例，0.06–0.2）。 */
    val heroSize: Double,
    /** 词之间字号的起伏（0 = 一样大，1 = 强调词最多放大 1.8 倍）。 */
    val emphasis: Double,
    /** 整组文字的倾斜（弧度）。 */
    val tilt: Double,
    val block: BlockStyle,
    val enter: EnterFx,
    val sing: SingFx,
    val exit: ExitFx,
    /** 逐字入场的间隔（秒）。 */
    val stagger: Double,
    /** 字加描边（paper 色）。 */
    val outline: Boolean,
    /** 字后面错位的实色投影（日式 PV 的硬阴影）。 */
    val hardShadow: Boolean,
)

/** 族 / 预设里对 [TextSpec] 的局部覆盖（除排版四件套以外）。 */
data class TextPatch(
    val heroSize: Double? = null,
    val emphasis: Double? = null,
    val tilt: Double? = null,
    val stagger: Double? = null,
    val outline: Boolean? = null,
    val hardShadow: Boolean? = null,
) {
    fun applyTo(spec: TextSpec): TextSpec = spec.copy(
        heroSize = heroSize ?: spec.heroSize,
        emphasis = emphasis ?: spec.emphasis,
        tilt = tilt ?: spec.tilt,
        stagger = stagger ?: spec.stagger,
        outline = outline ?: spec.outline,
        hardShadow = hardShadow ?: spec.hardShadow,
    )
}

// ─── MG 部件 ────────────────────────────────────────────────────────────

enum class BurstKind(val key: String) {
    KIKU("kiku"),
    BOTAN("botan"),
    YANAGI("yanagi"),
    KAMURO("kamuro"),
    SENRIN("senrin"),
    RING("ring"),
    HEART("heart"),
    STAR("star"),
    PALM("palm"),
    CROSSETTE("crossette"),
    STROBE("strobe"),
    HACHI("hachi"),
    WILLOW_RING("willow-ring"),
    MINE("mine"),
}

data class BurstSpec(
    val kind: BurstKind,
    /** 粒子数（整个特效，tuning.sparkAmount 会再乘）。 */
    val count: Int,
    /** 半径（占画面短边的比例）。 */
    val radius: Double,
    /** 从开花到完全熄灭（秒）。 */
    val duration: Double,
    /** 调色板 sparks 里的下标（循环取）。 */
    val colors: List<Int>,
    /** 0..1：尾迹长度。 */
    val trail: Double,
    /** 0..1：闪烁程度。 */
    val twinkle: Double,
)

data class BurstEvent(
    val x: Double,
    val y: Double,
    val at: Double,
    val spec: BurstSpec,
    val seed: String,
    /** 半径倍率。 */
    val scale: Double = 1.0,
    /** 椭圆压扁（ring 类用；1 = 正圆）。 */
    val squash: Double = 1.0,
    val rotation: Double = 0.0,
)

/** 升空尾迹（昇り曲導）：从 from 摇曳着升到 to，到达时刻 = at + duration。 */
data class LaunchEvent(
    val fromX: Double,
    val fromY: Double,
    val toX: Double,
    val toY: Double,
    val at: Double,
    val duration: Double,
    val color: Int,
    val seed: String,
)

enum class OrnamentKind(val key: String) {
    RING("ring"),
    SPOKES("spokes"),
    SPARKLE("sparkle"),
    ORBIT("orbit"),
    CHEVRONS("chevrons"),
    BRACKETS("brackets"),
    CROSS("cross"),
    ZIGZAG("zigzag"),
    WAVE("wave"),
    HALFTONE("halftone"),
    CONFETTI("confetti"),
    SHARDS("shards"),
    DASH_CIRCLE("dash-circle"),
    SQUARES("squares"),
    STREAKS("streaks"),
    PETALS("petals"),
    STAMP("stamp"),
    RAYS("rays"),
    UNDERLINE("underline"),
    DOTS_LINE("dots-line"),
    GLINTS("glints"),
}

enum class OrnamentPlacement(val key: String) {
    GLYPHS("glyphs"),
    AROUND("around"),
    BEHIND("behind"),
    CORNERS("corners"),
    LINE_START("line-start"),
    LINE_END("line-end"),
    SCREEN("screen"),
}

enum class ColorRole(val key: String) {
    SPARK("spark"), ACCENT("accent"), BLOCK("block"), PAPER("paper"), GLOW("glow"),
}

enum class OrnamentLayer(val key: String) { BACK("back"), FRONT("front") }

data class OrnamentSpec(
    val kind: OrnamentKind,
    val placement: OrnamentPlacement,
    /** 0..1 数量 / 密度。 */
    val density: Double = 0.6,
    /** 尺寸倍率。 */
    val scale: Double = 1.0,
    /** 用调色板哪一类颜色。 */
    val color: ColorRole = ColorRole.ACCENT,
    /** 相对文字入场的延迟（秒，可为负）。 */
    val delay: Double = 0.0,
    /** 在文字前面还是后面。 */
    val layer: OrnamentLayer,
)

// ─── 预设（镜头风格） ───────────────────────────────────────────────────

/** 文字区（画面比例，中心 + 宽高）。 */
data class HanabiRegion(val cx: Double, val cy: Double, val w: Double, val h: Double)

data class HanabiCamera(
    /** 镜头边界处世界上升的距离（占画面高度），0.2–0.9。 */
    val rise: Double,
    /** 镜头内的推近（1 + push）。 */
    val push: Double,
    /** 镜头内的倾斜摆动（弧度）。 */
    val roll: Double,
    /** 文字入场时的镜头震动（0..1）。 */
    val punch: Double,
)

data class HanabiCameraPatch(
    val rise: Double? = null,
    val push: Double? = null,
    val roll: Double? = null,
    val punch: Double? = null,
) {
    fun applyTo(base: HanabiCamera): HanabiCamera = base.copy(
        rise = rise ?: base.rise,
        push = push ?: base.push,
        roll = roll ?: base.roll,
        punch = punch ?: base.punch,
    )
}

enum class BurstAt(val key: String) {
    BEHIND("behind"), ABOVE("above"), SIDES("sides"), SKY("sky"),
}

data class HanabiProfile(
    val kind: String,
    /** 中文名（界面）。 */
    val label: String,
    val family: String,
    val mood: ParagraphMood,
    val text: TextSpec,
    /** 文字区（画面比例，中心 + 宽高）。 */
    val region: HanabiRegion,
    /** 文字入场时在文字区里开的主烟花；null = 不开。 */
    val burst: BurstSpec?,
    /** 主烟花开在哪。 */
    val burstAt: BurstAt,
    /** 被唱到的字各自放的小烟花（null = 不放）。 */
    val sungBurst: BurstSpec?,
    val ornaments: List<OrnamentSpec>,
    /** 升空尾迹：镜头开始前从画面底边升到烟花位置。 */
    val launch: Boolean,
    val palette: PaletteRole,
    val camera: HanabiCamera,
)

/** 段落性质（与 `paragraphStructure.ts` 的分类相同）。 */
enum class ParagraphKind(val key: String) {
    BREATH("breath"), VERSE("verse"), LIFT("lift"), CHORUS("chorus"), BREAK("break"), OUTRO("outro"),
}

/** 段落气质（预设挑选用）。 */
enum class ParagraphMood(val key: String) { LOUD("loud"), NEUTRAL("neutral"), QUIET("quiet") }

// ─── tuning ────────────────────────────────────────────────────────────

enum class HanabiColorMode(val key: String) { THEME("theme"), VIVID("vivid"), MIXED("mixed") }

enum class HanabiRenderQuality(val key: String) { FULL("full"), BALANCED("balanced"), LOW("low") }

data class HanabiTuning(
    val colorMode: HanabiColorMode = HanabiColorMode.MIXED,
    /** 烟花粒子数量倍率 0..2。 */
    val sparkAmount: Double = 1.0,
    /** MG 装饰件数量倍率 0..2。 */
    val ornamentAmount: Double = 1.0,
    /** 文字动作幅度 0..2。 */
    val textMotion: Double = 1.0,
    /** 字底色块不透明度 0..1。 */
    val blockOpacity: Double = 1.0,
    /** 上升速度倍率 0..2（0 = 不上升）。 */
    val riseSpeed: Double = 1.0,
    /** 旋转倍率 0..2。 */
    val spin: Double = 1.0,
    /** 环境粒子 0..2。 */
    val ambient: Double = 1.0,
    /** 辉光 0..2。 */
    val glow: Double = 1.0,
    /** 整体辉光 0..2。 */
    val bloom: Double = 0.8,
    /** 副歌辉光 0..2。 */
    val chorusBloom: Double = 1.3,
    /** 升空尾迹开关。 */
    val launches: Boolean = true,
    /** 画框装饰开关。 */
    val overlayFrame: Boolean = true,
    /** 仅显示歌词文字。 */
    val textOnly: Boolean = false,
    /** 夜空底不透明度 0..1。 */
    val sky: Double = 0.85,
    /** PV 拼贴装饰 0..2。 */
    val collage: Double = 1.0,
    val renderQuality: HanabiRenderQuality = HanabiRenderQuality.FULL,
)

// ─── 随机 ──────────────────────────────────────────────────────────────

/**
 * `visualizerSeedHash.ts` 的 mulberry32 随机流，与 `NebbiaRandom` 同一套位运算。
 * 单独放一份是为了让 hanabi 的 domain 代码不反向依赖 nebbia 包。
 */
object HanabiRandom {

    fun hashSeed(value: String): Int {
        var hash = -2128831035 // 2166136261
        for (ch in value) {
            hash = hash xor ch.code
            hash *= 16777619
        }
        return hash
    }

    fun rng(seed: String): () -> Double = rng(hashSeed(seed))

    fun rng(seed: Int): () -> Double {
        var state = seed
        return {
            state += 0x6d2b79f5
            var t = (state xor (state ushr 15)) * (1 or state)
            t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
            unsignedToUnit(t xor (t ushr 14))
        }
    }

    private fun unsignedToUnit(value: Int): Double =
        (value.toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
}

// ─── 小工具（上游 hanabiConstants / 共用） ─────────────────────────────

internal fun clamp(value: Double, min: Double, max: Double): Double = minOf(max, maxOf(min, value))

internal fun smooth(value: Double): Double {
    val t = clamp(value, 0.0, 1.0)
    return t * t * (3 - 2 * t)
}
