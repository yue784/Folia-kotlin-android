package dev.folia.domain.lyrics.lumiere

import dev.folia.domain.lyrics.hanabi.HanabiRandom
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 上游 `catalog.ts` / `lumiereUnitLayout.ts` / `lumiereDarkField.ts` 与 `color.ts` 的 Kotlin 移植：
 * 光位目录、单元布局（领头光位、每行排版、运镜）与调色。
 */

// ─── 随机 ──────────────────────────────────────────────────────────────

/**
 * 绘光的确定性随机数：按 key 播种的 mulberry32 流（key 先经 FNV-1a 散列）。
 * 与花火共用 `visualizerSeedHash` 的位运算，同一首歌同一个种子永远得到同一帧。
 */
class LumiereRng(seed: String) {
    private val stream = HanabiRandom.rng(seed)
    fun next(): Double = stream()
}

// ─── 目录 ──────────────────────────────────────────────────────────────

object LumiereCatalog {

    val FAMILY_LABELS: Map<String, String> = mapOf(
        "zenith" to "天光",
        "lattice" to "窗隙",
        "prism" to "棱镜",
        "caustic" to "焦散",
        "optics" to "光路",
        "wave" to "衍射",
        "botany" to "叶脉",
        "astral" to "星象",
        "stage" to "追光",
        "motes" to "萤尘",
    )

    /** 各族的画面，一句话（设置与调试面板里的族说明）。 */
    val FAMILY_DESCRIPTIONS: Map<String, String> = mapOf(
        "zenith" to "顶光：一束或数束光柱从正上方落下，最标准的绘光画面，哪段都能用",
        "lattice" to "光穿过百叶、窗格、门缝、树叶，投下条纹与格子影，室内、日常、回忆感",
        "prism" to "棱镜分光：白光拆成彩虹色的光束与光谱，色彩最多，适合上扬与副歌",
        "caustic" to "水、玻璃与晶体折出的流动光网，池底与杯影，温柔、流动",
        "optics" to "光路图解：透镜、焦点、镜面反射、光纤，理性、精密，像实验记录",
        "wave" to "干涉与衍射：同心环、双缝条纹、光栅、驻波，抽象、有节奏感",
        "botany" to "金色的叶脉、藤蔓、种子与花的线稿在光里生长，安静、有生命感",
        "astral" to "星图：轨道、星轨、星座连线、日冕与浑天仪，辽阔、适合副歌与尾声",
        "stage" to "舞台追光：聚光灯、探照灯、频闪、激光，浓烟，最有演出感和冲击力",
        "motes" to "以烟与光尘为主、几乎没有光束：浮尘、萤火、光雪、极光，最安静，适合间奏与换气",
    )

    /** 10 族 × 10 种，按族序排列。 */
    val profiles: List<LumiereProfile> =
        ZENITH_PROFILES + LATTICE_PROFILES + PRISM_PROFILES + CAUSTIC_PROFILES + OPTICS_PROFILES +
            WAVE_PROFILES + BOTANY_PROFILES + ASTRAL_PROFILES + STAGE_PROFILES + MOTES_PROFILES

    private val byKind: Map<String, LumiereProfile> = profiles.associateBy { it.kind }

    val kinds: List<String> = profiles.map { it.kind }

    /** 未知的 kind 退回天井。 */
    fun profileOf(kind: String): LumiereProfile = byKind[kind] ?: profiles.first()

    fun hasProfile(kind: String): Boolean = byKind.containsKey(kind)

    /** 按族取全部光位（设置面板的族预览用）。 */
    fun profilesOfFamily(family: String): List<LumiereProfile> = profiles.filter { it.family == family }
}

// ─── 调色 ──────────────────────────────────────────────────────────────

data class LumierePalette(
    val light: Rgb,
    val lit: Rgb,
    val unlit: Rgb,
)

/** 未唱字偏向的冷灰蓝。 */
private val UNLIT_COOL = Rgb(0.62, 0.68, 0.8)

/** 按最亮通道拉到 1：保留色相、去掉暗度，深色的主题色（浅色主题的字色）也能当发光色用；近黑时退回 fallback。 */
private fun glowOf(rgb: Rgb, fallback: Rgb): Rgb {
    val peak = max(rgb.r, max(rgb.g, rgb.b))
    return if (peak < 0.04) fallback else scaleRgb(rgb, 1.0 / peak)
}

/**
 * 光色与字色。themeMix（主题色占比，0..1）为 0 时是原来的香槟金光（里面掺 18% 强调色）；
 * 越高越跟随主题：光色（光束、烟雾、辉光、线稿、画框）→ 强调色，点亮的字 → 主色，未唱的字 → 次色（没有就用主色）。
 */
fun resolveLumierePalette(
    accentColor: String?,
    primaryColor: String?,
    secondaryColor: String?,
    themeMix: Double = 0.0,
): LumierePalette {
    val mix = min(1.0, max(0.0, themeMix))
    val accent = rgbOf(accentColor, Rgb.CHAMPAGNE)
    var light = mixRgb(mixRgb(Rgb.CHAMPAGNE, accent, 0.18), glowOf(accent, Rgb.CHAMPAGNE), mix)
    val peak = max(max(light.r, light.g), max(light.b, 1e-3))
    light = scaleRgb(light, 1.0 / peak)
    val warmLit = mixRgb(light, Rgb.WHITE, 0.2)
    val primary = glowOf(rgbOf(primaryColor, warmLit), warmLit)
    val secondary = if (secondaryColor != null) glowOf(rgbOf(secondaryColor, primary), primary) else primary
    return LumierePalette(
        light = light,
        lit = mixRgb(warmLit, mixRgb(primary, Rgb.WHITE, 0.2), mix),
        unlit = mixRgb(mixRgb(light, UNLIT_COOL, 0.55), mixRgb(secondary, UNLIT_COOL, 0.35), mix),
    )
}

// ─── 暗场 ──────────────────────────────────────────────────────────────

/** 主题背景亮度超过它就算浅色主题。 */
private const val BRIGHT_BACKGROUND_LUMINANCE = 0.18

/** 浅色主题的暗场保底（绘光始终在暗场里）：亮背景透出来光就不成立了。 */
const val LUMIERE_BRIGHT_DARK_FIELD_FLOOR = 0.94

/** 暗场颜色 = 主题背景色 × 这个系数。 */
private const val DARK_FIELD_SHADE = 0.06

data class LumiereDarkField(val color: Rgb, val alpha: Double)

/** 生效的暗场：深色主题 alpha = darkField；浅色主题取 max(darkField, 0.94)。颜色是主题背景色压暗。 */
fun resolveLumiereDarkField(backgroundColor: String?, darkField: Double): LumiereDarkField {
    val background = rgbOf(backgroundColor, Rgb.BLACK)
    val strength = if (darkField.isFinite()) min(1.0, max(0.0, darkField)) else 0.0
    val bright = luminance(background) > BRIGHT_BACKGROUND_LUMINANCE
    return LumiereDarkField(
        color = scaleRgb(background, DARK_FIELD_SHADE),
        alpha = if (bright) max(strength, LUMIERE_BRIGHT_DARK_FIELD_FLOOR) else strength,
    )
}

// ─── 运镜与单元布局 ────────────────────────────────────────────────────

/** 与 Pixi 容器相同的变换参数（先减 pivot，再缩放、旋转，最后移到 position）。 */
data class LumiereTransform(
    val x: Double,
    val y: Double,
    val pivotX: Double,
    val pivotY: Double,
    val scale: Double,
    val rotation: Double,
)

/** 场景镜头里布局函数用到的部分。 */
class LumiereLayoutShot(val profile: LumiereProfile, val lines: List<Int>)

/**
 * 领头光位（文字区、字号、运镜、浮尘、星空按它）：第一个有歌词的镜头。
 * 按段落切单元时就是第一个镜头；整首歌一个单元时跳过前奏的间奏镜头。
 */
fun resolveLumiereLeadShot(shots: List<LumiereLayoutShot>): LumiereLayoutShot =
    shots[max(0, shots.indexOfFirst { it.lines.isNotEmpty() })]

/** 第 i 行成为当前行时用它所在镜头的排版（不在任何镜头里的行跟随前一个有歌词的镜头）。 */
fun lumiereTypographyOfLine(shots: List<LumiereLayoutShot>): (Int) -> WindowTypography =
    fun(lineIndex: Int): WindowTypography {
        var found = shots.first()
        for (shot in shots) {
            if (lineIndex in shot.lines) return shot.profile.typography
            if (shot.lines.isNotEmpty() && shot.lines[0] < lineIndex) found = shot
        }
        return found.profile.typography
    }

/**
 * 运镜的推近进度（0..1，已缓入缓出）：没有 sections 时整个单元推一次；
 * 有 sections 时每个段落推一次、下一段拉回来，往返交替——段落边界处速度为 0 且位置连续。
 */
fun resolveLumiereCameraProgress(time: Double, startTime: Double, endTime: Double, sections: List<LumiereSection>?): Double {
    fun eased(start: Double, end: Double): Double {
        val linear = min(1.0, max(0.0, (time - start) / max(end - start, 0.001)))
        return (1 - cos(linear * PI)) / 2
    }
    if (sections.isNullOrEmpty()) return eased(startTime, endTime)
    var index = 0
    for (i in sections.indices) if (sections[i].startTime <= time) index = i
    val section = sections[index]
    val progress = eased(section.startTime, section.endTime)
    return if (index % 2 == 0) progress else 1.0 - progress
}

/**
 * 运镜：缓慢推近 + 平移（两端缓入缓出），再叠持续的手持感浮动。只由 time 决定。
 */
fun createLumiereCamera(
    width: Double,
    height: Double,
    camera: LumiereCameraSpec,
    startTime: Double,
    endTime: Double,
    sections: List<LumiereSection>? = null,
    animationIntensity: String? = null,
): (Double) -> LumiereTransform {
    val motion = when (animationIntensity) {
        "calm" -> 0.6
        "chaotic" -> 1.4
        else -> 1.0
    }
    return { time ->
        val progress = resolveLumiereCameraProgress(time, startTime, endTime, sections)
        val floatX = (sin(time * 0.21 + 0.4) * 0.6 + sin(time * 0.53 + 1.9) * 0.4) * 0.006 * motion
        val floatY = (cos(time * 0.17 + 1.1) * 0.6 + sin(time * 0.47 + 0.3) * 0.4) * 0.006 * motion
        LumiereTransform(
            x = width / 2 + (camera.driftX * progress + floatX) * width,
            y = height / 2 + (camera.driftY * progress + floatY) * height,
            pivotX = width / 2,
            pivotY = height / 2,
            scale = (1 + camera.push * progress) * (1 + 0.008 * motion * sin(time * 0.31 + 0.7)),
            rotation = 0.004 * motion * sin(time * 0.13 + 2.1),
        )
    }
}

/** 舞台坐标（没有运镜时的画面坐标）经运镜变换后的画面坐标。 */
fun applyLumiereCamera(transform: LumiereTransform, x: Double, y: Double): Vec2 {
    val cosR = cos(transform.rotation)
    val sinR = sin(transform.rotation)
    val dx = (x - transform.pivotX) * transform.scale
    val dy = (y - transform.pivotY) * transform.scale
    return Vec2(transform.x + dx * cosR - dy * sinR, transform.y + dx * sinR + dy * cosR)
}
