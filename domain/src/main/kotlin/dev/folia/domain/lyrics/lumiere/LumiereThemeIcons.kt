package dev.folia.domain.lyrics.lumiere

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * 主题图标线稿（移植自上游 `lumiere/lineart/themeIcons.ts`）：
 * 主题 `lyricsIcons` 的 lucide 图标按种子散落在构图空处——避开文字区、画面边缘和彼此——
 * 每枚按图标自己的折线描出来，节点上有闪点。坐标一律高度单位。
 */

/** lucide 的 viewBox 边长。 */
const val ICON_VIEWBOX = 24.0

/** 一个 lucide 图标节点展平后的折线（坐标留在图标自己的 24×24 viewBox 里）。 */
data class IconPolyline(
    val points: List<Vec2>,
    val closed: Boolean,
)

/** 文字区（高度单位，中心 + 宽高）。 */
data class IconAvoidRegion(
    val cx: Double,
    val cy: Double,
    val w: Double,
    val h: Double,
)

data class PlacedThemeIcon(
    val name: String,
    val cx: Double,
    val cy: Double,
    /** 边长（高度单位）。 */
    val size: Double,
    val rotation: Double,
)

data class ThemeIconOptions(
    val names: List<String>,
    val aspect: Double,
    val avoid: IconAvoidRegion,
    val random: () -> Double,
    /** 从第几个图标开始轮流取（各镜头轮到不同的图标）。 */
    val offset: Int = 0,
    /** 这一组放几枚（默认 2–3 枚，按种子）。 */
    val count: Int? = null,
    /** 整组描线开始的相对时刻。 */
    val delay: Double = 0.18,
    val alpha: Double = 0.5,
)

/** 图标边长范围、与文字区 / 彼此之间留的空、离画面边缘的距离（高度单位）。 */
private val ICON_SIZE = 0.085 to 0.13
private const val TEXT_PAD = 0.05
private const val EDGE = 0.05
private const val ATTEMPTS = 48

private fun overlapsRegion(cx: Double, cy: Double, half: Double, region: IconAvoidRegion, pad: Double): Boolean =
    abs(cx - region.cx) < half + region.w / 2 + pad &&
        abs(cy - region.cy) < half + region.h / 2 + pad

/**
 * 按种子给图标找落点：在画面内（留边）随机取位置，拒绝与文字区（外扩 TEXT_PAD）或已放下的图标重叠的候选。
 * 找不到空处的图标就不放（文字区占满画面时可能一枚都没有）。
 */
fun placeThemeIcons(options: ThemeIconOptions, available: (String) -> Boolean): List<PlacedThemeIcon> {
    val names = options.names.filter(available)
    if (names.isEmpty()) return emptyList()
    val count = options.count ?: (2 + if (options.random() < 0.5) 1 else 0)
    val placed = ArrayList<PlacedThemeIcon>()
    for (i in 0 until count) {
        val name = names[(options.offset + i).mod(names.size)]
        val size = ICON_SIZE.first + options.random() * (ICON_SIZE.second - ICON_SIZE.first)
        val rotation = (options.random() - 0.5) * 0.3
        val half = size * 0.72 // 转动后的外接半径（留一点余量）
        for (attempt in 0 until ATTEMPTS) {
            val cx = EDGE + half + options.random() * max(0.0, options.aspect - 2 * (EDGE + half))
            val cy = EDGE + half + options.random() * max(0.0, 1 - 2 * (EDGE + half))
            if (overlapsRegion(cx, cy, half, options.avoid, TEXT_PAD)) continue
            if (placed.any { hypot(it.cx - cx, it.cy - cy) < (it.size + size) * 0.9 }) continue
            placed += PlacedThemeIcon(name, cx, cy, size, rotation)
            break
        }
    }
    return placed
}

/** 图标折线（viewBox 坐标）→ 画面折线：以图标中心为原点缩放、转动、平移。 */
private fun transformPolyline(polyline: IconPolyline, icon: PlacedThemeIcon): List<Vec2> {
    val scale = icon.size / ICON_VIEWBOX
    val c = cos(icon.rotation)
    val s = sin(icon.rotation)
    val half = ICON_VIEWBOX / 2
    return polyline.points.map { p ->
        val lx = (p.x - half) * scale
        val ly = (p.y - half) * scale
        Vec2(icon.cx + lx * c - ly * s, icon.cy + lx * s + ly * c)
    }
}

private fun polylineLength(points: List<Vec2>): Double {
    var length = 0.0
    for (i in 1 until points.size) {
        length += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
    }
    return length
}

/**
 * 摆好的图标 → 线稿：每枚依次开始描（错开 0.12），图标内的笔画再各错开一点；最长那一笔的起点与
 * 另一个按种子挑的端点上各有一个闪点，笔画描到时出现。
 */
fun themeIconsArt(
    icons: List<PlacedThemeIcon>,
    polylineOf: (String) -> List<IconPolyline>?,
    random: () -> Double,
    delay: Double = 0.18,
    alpha: Double = 0.5,
): LineArtSpec {
    val paths = ArrayList<LinePath>()
    val nodes = ArrayList<LineNode>()
    icons.forEachIndexed { iconIndex, icon ->
        val polylines = polylineOf(icon.name) ?: return@forEachIndexed
        val start = delay + iconIndex * 0.12
        val strokes = polylines.map { transformPolyline(it, icon) }
        strokes.forEachIndexed { strokeIndex, points ->
            paths += LinePath(
                points = points,
                width = 0.0013,
                alpha = alpha,
                delay = start + minOf(strokeIndex, 8) * 0.035,
                span = 0.32,
            )
        }
        var longest = 0
        for (index in 1 until strokes.size) {
            if (polylineLength(strokes[index]) > polylineLength(strokes[longest])) longest = index
        }
        val longestPoints = strokes[longest]
        if (longestPoints.isNotEmpty()) {
            nodes += LineNode(
                at = longestPoints.first(),
                size = 0.02,
                delay = start + 0.08,
                twinklePhase = random() * PI * 2,
            )
        }
        if (strokes.size > 1) {
            val other = strokes[(random() * strokes.size).toInt().coerceIn(0, strokes.lastIndex)]
            if (other.isNotEmpty()) {
                nodes += LineNode(
                    at = other.last(),
                    size = 0.015,
                    delay = start + 0.3,
                    twinklePhase = random() * PI * 2,
                )
            }
        }
    }
    return LineArtSpec(paths = paths, nodes = nodes)
}

/** 一个镜头的主题图标线稿：找落点 + 画成线稿。没有可用图标时是空的。 */
fun buildThemeIconArt(
    options: ThemeIconOptions,
    polylineOf: (String) -> List<IconPolyline>?,
): LineArtSpec {
    val icons = placeThemeIcons(options) { polylineOf(it) != null }
    return themeIconsArt(icons, polylineOf, options.random, options.delay, options.alpha)
}

/**
 * 场景单元里每个镜头的主题图标线稿（与镜头一一对应）。开关关掉、主题没有图标或图标名都无效时返回空数组——
 * 不退回默认图标。每个镜头按 `${seed}:${index}:${kind}:icons` 播种，并轮到不同的图标。
 */
fun buildShotIconArts(
    names: List<String>,
    enabled: Boolean,
    shotKinds: List<String>,
    seed: String,
    aspect: Double,
    avoid: IconAvoidRegion,
    polylineOf: (String) -> List<IconPolyline>?,
    delay: Double = 0.18,
    alpha: Double = 0.5,
): List<LineArtSpec> {
    if (!enabled) return emptyList()
    val valid = names.filter { polylineOf(it) != null }
    if (valid.isEmpty()) return emptyList()
    return shotKinds.mapIndexed { index, kind ->
        val rng = LumiereRng("$seed:$index:$kind:icons")
        buildThemeIconArt(
            ThemeIconOptions(
                names = valid,
                aspect = aspect,
                avoid = avoid,
                random = { rng.next() },
                offset = index * 2,
                delay = delay,
                alpha = alpha,
            ),
            polylineOf,
        )
    }
}
