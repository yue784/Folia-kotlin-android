package dev.folia.domain.lyrics.lumiere

import kotlin.math.PI

/**
 * 上游 `src/components/visualizer/lumiere/types.ts` / `light/rig.ts` / `light/motes.ts` /
 * `light/starfall.ts` / `lineart/lineArt.ts` / `text/windowTypes.ts` 的 Kotlin 移植：绘光（lumiere）
 * 风格包的共享类型。
 *
 * 一个「光位」（profile）= 光束组 + 烟雾 + 浮尘 + 前景散景 + 线稿配方 + 文字区 + 运镜，全是数据，
 * 由同一套场景构建器解释。10 族 × 10 种共 100 个光位，见 [LumiereCatalog]。
 *
 * 坐标约定与上游一致：光场内部一律用「以画面高度为 1」的单位（u = 像素 / 高度），y 向下；
 * 角度 0 = 向右，π/2 = 向下。声明里的位置用画面比例（x 占宽、y 占高），解析时换算。
 */

// ─── 颜色 ──────────────────────────────────────────────────────────────

/** 0..1 的线性 RGB。上游用 `[number, number, number]`，这里用值对象方便声明默认值。 */
data class Rgb(val r: Double, val g: Double, val b: Double) {
    companion object {
        val WHITE = Rgb(1.0, 1.0, 1.0)
        val BLACK = Rgb(0.0, 0.0, 0.0)
        /** 参考图的香槟金。 */
        val CHAMPAGNE = Rgb(1.0, 0.86, 0.62)
    }
}

fun mixRgb(a: Rgb, b: Rgb, amount: Double): Rgb = Rgb(
    a.r + (b.r - a.r) * amount,
    a.g + (b.g - a.g) * amount,
    a.b + (b.b - a.b) * amount,
)

fun scaleRgb(a: Rgb, k: Double): Rgb = Rgb(a.r * k, a.g * k, a.b * k)

fun rgbHex(rgb: Rgb): Int {
    fun channel(v: Double): Int = (v.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt()
    return (channel(rgb.r) shl 16) or (channel(rgb.g) shl 8) or channel(rgb.b)
}

fun luminance(rgb: Rgb): Double = 0.2126 * rgb.r + 0.7152 * rgb.g + 0.0722 * rgb.b

/** 解析 `#RRGGBB` / `#AARRGGBB` / `rgb()` 之类的主题色；解析不了用 fallback。 */
fun rgbOf(color: String?, fallback: Rgb = Rgb.WHITE): Rgb {
    val text = color?.trim() ?: return fallback
    if (text.startsWith("#")) {
        val hex = text.removePrefix("#")
        return when (hex.length) {
            6 -> {
                val value = hex.toLongOrNull(16) ?: return fallback
                Rgb(((value shr 16) and 0xFF) / 255.0, ((value shr 8) and 0xFF) / 255.0, (value and 0xFF) / 255.0)
            }
            8 -> {
                // Compose 是 #AARRGGBB。
                val value = hex.toLongOrNull(16) ?: return fallback
                Rgb(((value shr 16) and 0xFF) / 255.0, ((value shr 8) and 0xFF) / 255.0, (value and 0xFF) / 255.0)
            }
            3 -> {
                val r = hex[0].digitToIntOrNull(16) ?: return fallback
                val g = hex[1].digitToIntOrNull(16) ?: return fallback
                val b = hex[2].digitToIntOrNull(16) ?: return fallback
                Rgb((r * 17) / 255.0, (g * 17) / 255.0, (b * 17) / 255.0)
            }
            else -> fallback
        }
    }
    val rgbMatch = Regex("""rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)""").find(text)
    if (rgbMatch != null) {
        val (r, g, b) = rgbMatch.destructured
        return Rgb(
            (r.toDoubleOrNull() ?: return fallback) / 255.0,
            (g.toDoubleOrNull() ?: return fallback) / 255.0,
            (b.toDoubleOrNull() ?: return fallback) / 255.0,
        )
    }
    return fallback
}

// ─── 光位 ──────────────────────────────────────────────────────────────

/** 光位的情绪：quiet / neutral / loud。选光位时按段落性质筛。 */
enum class LumiereMood { QUIET, NEUTRAL, LOUD }

/** 正弦振荡（光束的摆动与呼吸）。 */
data class Oscillation(
    val amplitude: Double,
    /** 秒。 */
    val period: Double,
    /** 0..1。 */
    val phase: Double = 0.0,
)

/**
 * 窗影图样，在光束截面坐标里算：u = 横向位置（−1..1，光束两边），v = 沿光束的距离（高度单位）。
 * blinds：平行光带；cross：中间一道窗棂；lattice：斜交的菱格；leaves：斑驳的叶隙光斑。
 */
enum class GoboPattern(val id: Int) {
    BLINDS(1), CROSS(2), LATTICE(3), LEAVES(4),
}

data class GoboSpec(
    val pattern: GoboPattern,
    /** 图样密度。 */
    val frequency: Double,
    /** 透光的比例 0..1（叶隙为阈值，越小越亮）。 */
    val duty: Double,
    /** 图样随时间的滚动速度（叶隙为风吹动）。 */
    val drift: Double,
)

/** 一束光的声明。 */
data class BeamSpec(
    /** 光源位置（画面比例，可以在画外）。 */
    val x: Double,
    val y: Double,
    /** 弧度，π/2 = 竖直向下。 */
    val angle: Double,
    /** 半张角（弧度）。负数为会聚：光束先收窄到焦点，过了焦点再散开（沙漏形）。 */
    val spread: Double,
    /** 光源处的宽度（高度单位）；窗、门缝之类的光有初始宽度。 */
    val width: Double = 0.0,
    /** 沿光束方向的衰减长度（高度单位）。 */
    val length: Double,
    /** 边缘软度 0..1（占半宽的比例）。 */
    val softness: Double,
    val intensity: Double,
    /** 束内条纹：多少（0..1）、密度、滚动速度，以及中心比边缘亮多少（0..1）。 */
    val streaks: Double,
    val streakFreq: Double,
    val streakSpeed: Double = 0.0,
    val core: Double = 0.5,
    val sway: Oscillation? = null,
    val pulse: Oscillation? = null,
    /** 乘在光色上。 */
    val tint: Rgb? = null,
    /** 镜头开始后光束用多少秒从光源伸长到全长（垂降）；不给则一开始就是全长。 */
    val reveal: Double? = null,
    val gobo: GoboSpec? = null,
    /** 色散：光束从一侧到另一侧按色相展开成彩虹的程度 0..1（只影响颜色）。 */
    val spectrum: Double? = null,
    /** 射程（高度单位）：光束走到这里就收住（光路图里一段一段的光线）；不给则一直延伸。 */
    val reach: Double? = null,
)

/** 焦散：水面焦散的光网，调制光束亮度，也可以在一块区域（池底）单独发亮。 */
data class CausticSpec(
    /** 网格密度（每高度单位）、流动速度。 */
    val scale: Double,
    val speed: Double,
    /** 光束里被焦散调制的程度 0..1。 */
    val inBeam: Double,
    /** 池底区域（画面比例，中心 + 半径）与亮度；不给则只调制光束。 */
    val floor: CausticFloor? = null,
)

data class CausticFloor(
    val cx: Double,
    val cy: Double,
    val rx: Double,
    val ry: Double,
    val strength: Double,
)

/**
 * 干涉与衍射：在一块区域里发光的条纹。rings：牛顿环；slits：双缝条纹；sources：两个点源的圆波干涉；
 * airy：艾里斑（中心亮斑 + 外环）。
 */
enum class WaveMode(val id: Int) {
    RINGS(1), SLITS(2), SOURCES(3), AIRY(4),
}

data class WaveSpec(
    val mode: WaveMode,
    /** 区域中心与半径（画面比例 / 高度单位）。 */
    val cx: Double,
    val cy: Double,
    val radius: Double,
    /** 条纹密度、流动速度、亮度；sources 的两个源之间的距离（高度单位）。 */
    val frequency: Double,
    val speed: Double,
    val strength: Double,
    val separation: Double = 0.0,
    /** 文字区里把条纹压暗多少（0..1，默认 0.45）：条纹与字同色，叠在一起时字看不清。 */
    val shield: Double = 0.45,
)

data class FogSpec(
    /** 丁达尔：光束只有经过烟时才可见；base 为没有烟时仍可见的比例。 */
    val density: Double,
    val tyndallBase: Double,
    /** 噪声频率（每高度单位）。 */
    val scale: Double,
    /** 漂移速度（高度单位 / 秒）。烟往上飘时 y 为负。 */
    val driftX: Double,
    val driftY: Double,
    /** 域扭曲强度，让烟打卷。 */
    val warp: Double,
    /** 光束之外的整体烟雾亮度。 */
    val ambient: Double,
)

data class GlareSpec(
    val x: Double,
    val y: Double,
    /** 光晕半径（高度单位）。 */
    val radius: Double,
    val intensity: Double,
    /** 横向拉丝（anamorphic streak）强度。 */
    val streak: Double,
)

data class LightRig(
    val beams: List<BeamSpec>,
    val fog: FogSpec,
    val glare: GlareSpec? = null,
    val caustic: CausticSpec? = null,
    val wave: WaveSpec? = null,
)

/** 光位声明时拿到的上下文。 */
class RigContext(
    /** 宽高比。 */
    val aspect: Double,
    /** 按单元播种的随机数。 */
    val random: () -> Double,
)

/** 十字爆闪（EVA 式，行内一串小十字），只给部分光位（冠冕、日食、频闪、聚点……）。 */
data class BurstSpec(
    /** SUNG：挑中的字在被唱到时各自引爆；SWEEP：行首一口气沿整行连续炸开。 */
    val mode: BurstMode,
    /** 一行里挑多少比例的字（0..1，按种子）。 */
    val density: Double,
    /** 每隔几行一次（1 = 每行），从第 offset 行开始。 */
    val every: Int,
    val offset: Int,
    /** 竖向光柱长度（以当时的字号为单位）。 */
    val size: Double,
    /** 乘在光色上（偏橙红就是 EVA 的味道）。 */
    val tint: Rgb,
)

enum class BurstMode { SUNG, SWEEP }

/** 星空点亮（开场光点倾泻 + 星空 + 光雨）；不给则没有，主光柱照常淡入。 */
data class StarfallSpec(
    /** 星空里的星数。 */
    val stars: Int,
    /** 开场倾泻持续多久（秒）。 */
    val opening: Double,
    /** 同时在落的光雨粒数（0 = 没有光雨）。 */
    val rain: Int,
    /** 光雨下落速度（高度单位 / 秒）。 */
    val rainSpeed: Double,
    /** 光雨集中在光柱附近的程度：横向散布的宽度（占画面宽）。 */
    val rainSpread: Double,
    /** 星空整体亮度。 */
    val brightness: Double,
)

/** 浮尘与前景散景。位置是 (种子, t) 的闭式函数。 */
data class MotesSpec(
    val count: Int,
    /** 尺寸范围（高度单位，贴图直径）。 */
    val sizeMin: Double,
    val sizeMax: Double,
    /** 漂移（高度单位 / 秒）。 */
    val driftX: Double,
    val driftY: Double,
    /** 涡动幅度（高度单位）与周期（秒）。 */
    val swirl: Double,
    val swirlPeriod: Double,
    /** 闪烁 0..1。 */
    val twinkle: Double,
    /** 光束之外的亮度。 */
    val ambient: Double,
    /** 光束里的亮度倍率。 */
    val gain: Double,
)

// ─── 线稿 ──────────────────────────────────────────────────────────────

data class Vec2(val x: Double, val y: Double)

data class LinePath(
    val points: List<Vec2>,
    /** 线宽（高度单位）。 */
    val width: Double,
    /** 基础亮度 0..1。 */
    val alpha: Double,
    /** 描线开始的相对时刻 0..1（在整组的描线时长里错开）。 */
    val delay: Double = 0.0,
    /** 描完这一条占整组时长的比例。 */
    val span: Double = 1.0,
    /** 虚线：实段与空段长度（高度单位）。 */
    val dash: Pair<Double, Double>? = null,
)

data class LineNode(
    val at: Vec2,
    /** 闪点直径（高度单位）。 */
    val size: Double,
    /** 出现的相对时刻 0..1。 */
    val delay: Double = 0.0,
    val twinklePhase: Double = 0.0,
)

data class LineArtSpec(
    val paths: List<LinePath> = emptyList(),
    val nodes: List<LineNode> = emptyList(),
)

fun mergeSpecs(vararg specs: LineArtSpec): LineArtSpec = LineArtSpec(
    paths = specs.flatMap { it.paths },
    nodes = specs.flatMap { it.nodes },
)

// ─── 文字区与排版 ──────────────────────────────────────────────────────

/** 文字区（画面比例，中心 + 宽高）。 */
data class Region(val cx: Double, val cy: Double, val w: Double, val h: Double)

/** horizontal：横排为主；vertical：竖排为主（右起）；crossed：当前行横排，周围的行自由落点、横竖都有。 */
enum class WindowTypography { HORIZONTAL, VERTICAL, CROSSED }

/** 崩解：字点亮后多久开始漂离、强度。 */
data class DecaySpec(
    /** 崩解强度（0 = 不崩解）。 */
    val strength: Double,
    /** 字点亮后多久开始漂离（秒）。 */
    val delay: Double,
)

data class LumiereCameraSpec(
    /** 镜头全程推近多少（1 + push）。 */
    val push: Double,
    /** 全程平移（画面比例）。 */
    val driftX: Double,
    val driftY: Double,
)

/** 背景歌词碎片的最大字号（占画面高度）。 */
data class EchoSpec(val size: Double)

/** 一个光位。 */
class LumiereProfile(
    val kind: String,
    val label: String,
    val family: String,
    val mood: LumiereMood,
    val light: (RigContext) -> LightRig,
    val motes: MotesSpec,
    /** 前景散景（在文字之上）；null 表示没有。 */
    val front: MotesSpec?,
    val lineArt: (RigContext) -> LineArtSpec,
    val region: Region,
    /** 当前行字号（占画面高度）。 */
    val heroSize: Double,
    /** 默认排版。 */
    val typography: WindowTypography,
    val decay: DecaySpec,
    val burst: BurstSpec? = null,
    val starfall: StarfallSpec? = null,
    val echo: EchoSpec? = null,
    /** 线稿亮度倍率（以线稿为主角的族调高）；不给为 1。 */
    val artGain: Double = 1.0,
    val camera: LumiereCameraSpec = LumiereCameraSpec(0.035, 0.0, -0.006),
)

// ─── 调参 ──────────────────────────────────────────────────────────────

/**
 * 场景直接读的参数。用户可见的调参在设置层，由运行时映射过来。
 */
data class LumiereSceneTuning(
    /** 光强倍率。 */
    val lightIntensity: Double = 1.0,
    /** 光束随低频变亮的程度（1 = 低频打满时亮 15%，0 = 不随音乐变）。 */
    val audioResponse: Double = 1.0,
    /** 烟雾浓度倍率。 */
    val fogDensity: Double = 1.0,
    /** 暗场强度（0..1，浅色主题保底 0.94）。 */
    val darkField: Double = 0.75,
    /** 浮尘数量倍率。 */
    val moteAmount: Double = 1.0,
    /** 图形组（光场、线稿、浮尘）bloom 强度倍率。 */
    val bloom: Double = 1.0,
    /** 文字组 bloom 强度倍率。 */
    val textBloom: Double = 1.0,
    /** 未唱字的不透明度。 */
    val unlitOpacity: Double = 0.22,
    /** 当前行之外显示几行。 */
    val windowNeighbors: Int = 2,
    /** 崩解强度倍率（0 = 字一直待在排版位置上）。 */
    val decay: Double = 1.0,
    /** 背景歌词（巨大空心字）的亮度倍率（0 = 关）。 */
    val echo: Double = 1.0,
    /** 烟雾噪声倍频数（画质）。 */
    val fogOctaves: Double = 5.0,
    val lineArt: Boolean = true,
    val frontBokeh: Boolean = true,
    /** 所有换位都让字沿曲线飞、带径迹（默认只有纵横交错或横竖切换时飞）。 */
    val trails: Boolean = false,
    /** 隐藏歌词径迹，字的飞行仍照常。 */
    val hideTrails: Boolean = false,
    /** 画框装饰（取景器的四角、刻度与对位十字）。 */
    val overlayFrame: Boolean = true,
    /** 仅显示歌词文字：只画字和字上的效果，图形组与前景不画。 */
    val textOnly: Boolean = false,
    /** 关键字着色：主题 wordColors 的关键字点亮时带关键字色。 */
    val keywordColors: Boolean = true,
    /** 主题图标：主题 lyricsIcons 的图标画成线稿，散落在文字区外。 */
    val themeIcons: Boolean = true,
    /** 主题色占比 0..1：0 = 香槟金光，越高光色越接近强调色、字色越接近主色 / 次色。 */
    val themeColorMix: Double = 0.3,
)

/** bloom 的默认值：绘光的主要观感，给得高。 */
data class BloomPreset(
    val strength: Double,
    val threshold: Double,
    val knee: Double,
    val levels: Int,
    val spread: Double,
)

object LumiereBloom {
    /** 图形组阈值高一些：只让光源与光柱芯发晕，光柱本身不再被抬亮，文字在光里才压得住。 */
    val graphics = BloomPreset(strength = 1.5, threshold = 0.42, knee = 0.3, levels = 6, spread = 0.9)

    /** 文字组：原来的 1.9 × 调试时试出的 0.6（可读性最好）。 */
    val text = BloomPreset(strength = 1.15, threshold = 0.12, knee = 0.2, levels = 5, spread = 0.95)
}

/** 与 JS 的 `%` 相同语义（结果与除数同号）的浮点取模。 */
internal fun jsMod(value: Double, divisor: Double): Double = value - divisor * kotlin.math.floor(value / divisor)

internal const val TWO_PI = PI * 2.0
