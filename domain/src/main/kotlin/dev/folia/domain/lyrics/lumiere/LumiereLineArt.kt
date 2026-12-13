package dev.folia.domain.lyrics.lumiere

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 上游 `lineart/recipes.ts` 与 `lineart/diagrams.ts` 的 Kotlin 移植：线稿配方与各族图解。
 *
 * 坐标一律高度单位（x 在 0..aspect），每个函数返回 [LineArtSpec]，按 delay 错开描线。
 * 风格统一：主线 0.0016–0.0024、辅助线 0.0008–0.0012、虚线用于光轴 / 法线 / 虚像。
 */
private const val TAU = PI * 2.0

/** 线稿样式（对应上游的 `Style`）。 */
data class LineStyle(
    val width: Double = 0.0016,
    val alpha: Double = 0.55,
    val delay: Double = 0.0,
    val span: Double = 0.4,
    val dash: Pair<Double, Double>? = null,
)

private fun path(points: List<Vec2>, style: LineStyle = LineStyle()): LinePath =
    LinePath(points, style.width, style.alpha, style.delay, style.span, style.dash)

private fun node(at: Vec2, size: Double = 0.018, delay: Double = 0.4, twinklePhase: Double = 0.0): LineNode =
    LineNode(at, size, delay, twinklePhase)

fun segment(a: Vec2, b: Vec2, style: LineStyle = LineStyle()): LineArtSpec =
    LineArtSpec(paths = listOf(path(listOf(a, b), style)))

/** 圆弧采样（含两端）。 */
fun arcPoints(cx: Double, cy: Double, r: Double, from: Double, to: Double, steps: Int = 64): List<Vec2> =
    (0..steps).map { i ->
        val a = from + (to - from) * i / steps
        Vec2(cx + cos(a) * r, cy + sin(a) * r)
    }

/** 三次贝塞尔采样（含两端）。 */
fun cubicPoints(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2, steps: Int = 40): List<Vec2> =
    (0..steps).map { i ->
        val t = i.toDouble() / steps
        val u = 1.0 - t
        val a = u * u * u
        val b = 3 * u * u * t
        val c = 3 * u * t * t
        val d = t * t * t
        Vec2(
            a * p0.x + b * p1.x + c * p2.x + d * p3.x,
            a * p0.y + b * p1.y + c * p2.y + d * p3.y,
        )
    }

/** 圆 / 椭圆（可旋转）。 */
fun ellipsePath(
    cx: Double, cy: Double, rx: Double, ry: Double,
    rotation: Double = 0.0, from: Double = 0.0, to: Double = TAU, steps: Int = 96,
): List<Vec2> {
    val cosR = cos(rotation)
    val sinR = sin(rotation)
    return arcPoints(0.0, 0.0, 1.0, from, to, steps).map { p ->
        Vec2(cx + p.x * rx * cosR - p.y * ry * sinR, cy + p.x * rx * sinR + p.y * ry * cosR)
    }
}

fun circle(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec =
    LineArtSpec(paths = listOf(path(ellipsePath(cx, cy, r, r), style)))

fun mergeDiagrams(vararg specs: LineArtSpec): LineArtSpec = mergeSpecs(*specs)

/** 放射线：从 r0 到 r1、在 from..to 角度之间均匀 count 条。 */
fun rays(
    cx: Double, cy: Double, r0: Double, r1: Double, count: Int,
    from: Double = 0.0, to: Double = TAU, style: LineStyle = LineStyle(),
): LineArtSpec {
    val full = to - from >= TAU - 1e-6
    val paths = (0 until count).map { i ->
        val a = from + (to - from) * (i + if (full) 0.0 else 0.5) / count
        val segmentStyle = LineStyle(
            width = 0.001,
            alpha = 0.4,
            delay = style.delay + (i.toDouble() / count) * 0.3,
            span = 0.2,
            dash = style.dash,
        )
        path(
            listOf(
                Vec2(cx + cos(a) * r0, cy + sin(a) * r0),
                Vec2(cx + cos(a) * r1, cy + sin(a) * r1),
            ),
            segmentStyle,
        )
    }
    return LineArtSpec(paths = paths)
}

private fun concentric(cx: Double, cy: Double, radii: List<Double>, style: LineStyle = LineStyle()): LineArtSpec =
    LineArtSpec(paths = radii.mapIndexed { i, r ->
        val s = LineStyle(0.0011, 0.45, style.delay + i * 0.06, style.span, style.dash)
        path(ellipsePath(cx, cy, r, r), s)
    })

// ─── 窗隙 ──────────────────────────────────────────────────────────────

fun crossWindow(x: Double, y: Double, w: Double, h: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(
            listOf(Vec2(x, y), Vec2(x + w, y), Vec2(x + w, y + h), Vec2(x, y + h), Vec2(x, y)),
            LineStyle(0.002, 0.55, style.delay, style.span, style.dash),
        ),
        path(listOf(Vec2(x + w / 2, y), Vec2(x + w / 2, y + h)), LineStyle(0.0014, 0.45, style.delay + 0.15, style.span)),
        path(listOf(Vec2(x, y + h / 2), Vec2(x + w, y + h / 2)), LineStyle(0.0014, 0.45, style.delay + 0.2, style.span)),
    ),
    nodes = listOf(node(Vec2(x + w / 2, y + h / 2), 0.02, style.delay + 0.4)),
)

fun archWindow(x: Double, y: Double, w: Double, h: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val r = w / 2
    val top = y + r
    val outline = mutableListOf(Vec2(x, y + h), Vec2(x, top))
    outline += arcPoints(x + r, top, r, PI, TAU, 40)
    outline += listOf(Vec2(x + w, y + h), Vec2(x, y + h))
    return LineArtSpec(
        paths = listOf(
            path(outline, LineStyle(0.0018, 0.55, style.delay, style.span, style.dash)),
            path(listOf(Vec2(x + r, y), Vec2(x + r, y + h)), LineStyle(0.001, 0.35, style.delay + 0.2, style.span)),
        ),
        nodes = listOf(node(Vec2(x + r, y + 0.01), 0.018, style.delay + 0.4)),
    )
}

fun roseWindow(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val base = LineStyle(0.0016, 0.55, style.delay, style.span, style.dash)
    val petals = (0 until 12).map { i ->
        val a = i.toDouble() / 12 * TAU
        val s = LineStyle(0.0009, 0.35, style.delay + 0.35 + i * 0.02, style.span)
        circle(cx + cos(a) * r * 0.8, cy + sin(a) * r * 0.8, r * 0.14, s)
    }
    return mergeSpecs(
        concentric(cx, cy, listOf(r, r * 0.62, r * 0.22), base),
        rays(cx, cy, r * 0.22, r, 12, 0.0, TAU, LineStyle(delay = style.delay + 0.2)),
        mergeSpecs(*petals.toTypedArray()),
        LineArtSpec(nodes = listOf(node(Vec2(cx, cy), 0.028, style.delay + 0.5))),
    )
}

fun doorSlit(cx: Double, top: Double, bottom: Double, gap: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(listOf(Vec2(cx - gap / 2, top), Vec2(cx - gap / 2, bottom)), LineStyle(0.0018, 0.55, style.delay, style.span, style.dash)),
        path(listOf(Vec2(cx + gap / 2, top), Vec2(cx + gap / 2, bottom)), LineStyle(0.0018, 0.55, style.delay + 0.05, style.span)),
        path(
            listOf(Vec2(cx - gap / 2 - 0.25, bottom), Vec2(cx + gap / 2 + 0.25, bottom)),
            LineStyle(0.001, 0.35, style.delay + 0.2, style.span),
        ),
    ),
    nodes = listOf(node(Vec2(cx, top + 0.02), 0.02, style.delay + 0.4)),
)

fun gridPanel(
    x: Double, y: Double, w: Double, h: Double, cols: Int, rows: Int,
    diagonal: Boolean = false, style: LineStyle = LineStyle(),
): LineArtSpec {
    val paths = mutableListOf(
        path(
            listOf(Vec2(x, y), Vec2(x + w, y), Vec2(x + w, y + h), Vec2(x, y + h), Vec2(x, y)),
            LineStyle(0.0018, 0.5, style.delay, style.span, style.dash),
        ),
    )
    val inner = LineStyle(0.0009, 0.32, style.delay + 0.15, 0.25)
    if (diagonal) {
        val n = cols + rows
        for (i in 1 until n) {
            val t = i.toDouble() / n
            paths += path(
                listOf(
                    Vec2(x + w * min(1.0, t * 2), y + h * max(0.0, t * 2 - 1)),
                    Vec2(x + w * max(0.0, t * 2 - 1), y + h * min(1.0, t * 2)),
                ),
                inner,
            )
            paths += path(
                listOf(
                    Vec2(x + w * (1 - min(1.0, t * 2)), y + h * max(0.0, t * 2 - 1)),
                    Vec2(x + w * (1 - max(0.0, t * 2 - 1)), y + h * min(1.0, t * 2)),
                ),
                inner,
            )
        }
    } else {
        for (i in 1 until cols) paths += path(listOf(Vec2(x + w * i / cols, y), Vec2(x + w * i / cols, y + h)), inner)
        for (j in 1 until rows) paths += path(listOf(Vec2(x, y + h * j / rows), Vec2(x + w, y + h * j / rows)), inner)
    }
    return LineArtSpec(paths = paths)
}

fun tallWindows(x0: Double, x1: Double, y: Double, h: Double, count: Int, style: LineStyle = LineStyle()): LineArtSpec {
    val specs = (0 until count).map { i ->
        val w = (x1 - x0) / count * 0.45
        val x = x0 + (x1 - x0) * (i + 0.5) / count - w / 2
        archWindow(x, y, w, h, LineStyle(style.width, 0.45, style.delay + i * 0.07, style.span, style.dash))
    }
    return mergeSpecs(*specs.toTypedArray())
}

// ─── 棱镜 ──────────────────────────────────────────────────────────────

fun shards(aspect: Double, random: () -> Double, count: Int, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = (0 until count).map { i ->
        val cx = (0.1 + random() * 0.8) * aspect
        val cy = 0.12 + random() * 0.76
        val r = 0.025 + random() * 0.05
        val a = random() * TAU
        val points = (0..3).map { k ->
            Vec2(
                cx + cos(a + k * TAU / 3) * r,
                cy + sin(a + k * TAU / 3) * r * (0.7 + random() * 0.6),
            )
        }
        path(points, LineStyle(0.0014, 0.5, style.delay + i * 0.04, 0.25, style.dash))
    },
)

fun spectrumLines(
    x0: Double, x1: Double, y: Double, h: Double,
    random: () -> Double, count: Int, style: LineStyle = LineStyle(),
): LineArtSpec {
    val paths = mutableListOf(
        path(listOf(Vec2(x0, y + h / 2), Vec2(x1, y + h / 2)), LineStyle(0.001, 0.35, style.delay, style.span, style.dash)),
    )
    for (i in 0 until count) {
        val x = x0 + (x1 - x0) * (0.05 + 0.9 * random())
        val k = 0.3 + random() * 0.7
        paths += path(
            listOf(Vec2(x, y + h / 2), Vec2(x, y + h / 2 - h * k)),
            LineStyle(0.0012 + random() * 0.0012, 0.4 + k * 0.3, style.delay + 0.1 + i * 0.03, 0.2),
        )
    }
    return LineArtSpec(paths = paths)
}

fun cubeSplitter(cx: Double, cy: Double, size: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(
            listOf(
                Vec2(cx - size / 2, cy - size / 2), Vec2(cx + size / 2, cy - size / 2),
                Vec2(cx + size / 2, cy + size / 2), Vec2(cx - size / 2, cy + size / 2),
                Vec2(cx - size / 2, cy - size / 2),
            ),
            LineStyle(0.002, 0.6, style.delay, style.span, style.dash),
        ),
        path(
            listOf(Vec2(cx - size / 2, cy + size / 2), Vec2(cx + size / 2, cy - size / 2)),
            LineStyle(0.0012, 0.45, style.delay + 0.2, style.span),
        ),
    ),
    nodes = listOf(node(Vec2(cx, cy), 0.022, style.delay + 0.35)),
)

fun rainbowArcs(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(arcPoints(cx, cy, r, PI * 1.08, PI * 1.92, 72), LineStyle(0.0018, 0.5, style.delay, style.span, style.dash)),
        path(
            arcPoints(cx, cy, r * 1.18, PI * 1.1, PI * 1.9, 72),
            LineStyle(0.001, 0.3, style.delay + 0.15, style.span, Pair(0.006, 0.01)),
        ),
        path(ellipsePath(cx, cy - r * 0.4, 0.03, 0.03), LineStyle(0.0012, 0.45, style.delay + 0.3, style.span)),
    ),
)

// ─── 焦散 ──────────────────────────────────────────────────────────────

fun glassCup(cx: Double, top: Double, w: Double, h: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(ellipsePath(cx, top, w / 2, w * 0.12), LineStyle(0.0016, 0.5, style.delay, style.span, style.dash)),
        path(
            listOf(Vec2(cx - w / 2, top), Vec2(cx - w * 0.4, top + h), Vec2(cx + w * 0.4, top + h), Vec2(cx + w / 2, top)),
            LineStyle(0.0016, 0.5, style.delay + 0.1, style.span),
        ),
        path(ellipsePath(cx, top + h, w * 0.4, w * 0.09, 0.0, 0.0, PI), LineStyle(0.001, 0.35, style.delay + 0.2, style.span)),
    ),
    nodes = listOf(node(Vec2(cx - w * 0.3, top + h * 0.3), 0.016, style.delay + 0.35)),
)

fun ripples(cx: Double, cy: Double, r: Double, count: Int, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = (0 until count).map { i ->
        path(
            ellipsePath(cx, cy, r * (i + 1) / count, r * 0.3 * (i + 1) / count),
            LineStyle(0.0012, 0.5 - i * 0.07, style.delay + i * 0.08, style.span, style.dash),
        )
    },
    nodes = listOf(node(Vec2(cx, cy), 0.02, style.delay + 0.3)),
)

fun waterline(aspect: Double, y: Double, amplitude: Double, waves: Int, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(
            (0..120).map { i ->
                val t = i / 120.0
                Vec2(t * aspect, y + sin(t * waves * TAU) * amplitude)
            },
            LineStyle(0.0014, 0.45, style.delay, 0.6, style.dash),
        ),
    ),
)

fun magnifier(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(ellipsePath(cx, cy, r, r), LineStyle(0.0022, 0.6, style.delay, style.span, style.dash)),
        path(ellipsePath(cx, cy, r * 0.9, r * 0.9), LineStyle(0.0009, 0.3, style.delay + 0.1, style.span)),
        path(listOf(Vec2(cx + r * 0.7, cy + r * 0.7), Vec2(cx + r * 1.6, cy + r * 1.6)), LineStyle(0.004, 0.5, style.delay + 0.2, style.span)),
    ),
)

fun crystal(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val outer = (0..6).map { i -> Vec2(cx + cos(i * TAU / 6) * r, cy + sin(i * TAU / 6) * r * 1.3) }
    val paths = mutableListOf(path(outer, LineStyle(0.002, 0.55, style.delay, style.span, style.dash)))
    for (i in 0..2) {
        paths += path(listOf(outer[i], outer[i + 3]), LineStyle(0.0009, 0.3, style.delay + 0.15 + i * 0.05, style.span))
    }
    val nodes = (0..5).filter { it % 2 == 0 }.mapIndexed { idx, i -> node(outer[i], 0.016, style.delay + 0.4, idx.toDouble()) }
    return LineArtSpec(paths, nodes)
}

// ─── 光路 ──────────────────────────────────────────────────────────────

fun lens(cx: Double, cy: Double, h: Double, convex: Boolean, aspect: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val bulge = h * 0.18
    val top = Vec2(cx, cy - h / 2)
    val bottom = Vec2(cx, cy + h / 2)
    fun side(sign: Int): List<Vec2> {
        val x = if (convex) cx + sign * bulge else cx - bulge * 0.2 + sign * bulge * 0.6
        return cubicPoints(top, Vec2(x, cy - h / 4), Vec2(x, cy + h / 4), bottom, 32)
    }
    val outline: List<Vec2> = if (convex) {
        side(1) + side(-1).reversed()
    } else {
        listOf(Vec2(cx - bulge * 0.7, cy - h / 2), Vec2(cx + bulge * 0.7, cy - h / 2)) +
            cubicPoints(
                Vec2(cx + bulge * 0.7, cy - h / 2), Vec2(cx + bulge * 0.1, cy - h / 4),
                Vec2(cx + bulge * 0.1, cy + h / 4), Vec2(cx + bulge * 0.7, cy + h / 2), 24,
            ) +
            listOf(Vec2(cx - bulge * 0.7, cy + h / 2)) +
            cubicPoints(
                Vec2(cx - bulge * 0.7, cy + h / 2), Vec2(cx - bulge * 0.1, cy + h / 4),
                Vec2(cx - bulge * 0.1, cy - h / 4), Vec2(cx - bulge * 0.7, cy - h / 2), 24,
            )
    }
    return LineArtSpec(
        paths = listOf(
            path(outline, LineStyle(0.002, 0.6, style.delay, style.span, style.dash)),
            path(
                listOf(Vec2(aspect * 0.05, cy), Vec2(aspect * 0.95, cy)),
                LineStyle(0.0009, 0.3, style.delay + 0.1, 0.5, Pair(0.008, 0.008)),
            ),
        ),
    )
}

fun rayPath(points: List<Vec2>, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(path(points, LineStyle(0.0014, 0.6, style.delay, 0.5, style.dash))),
    nodes = listOf(node(points.last(), 0.016, style.delay + style.span, points.size.toDouble())),
)

fun focusMark(x: Double, y: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(listOf(Vec2(x - 0.012, y), Vec2(x + 0.012, y)), LineStyle(0.0012, 0.55, style.delay, style.span)),
        path(listOf(Vec2(x, y - 0.012), Vec2(x, y + 0.012)), LineStyle(0.0012, 0.55, style.delay, style.span)),
    ),
    nodes = listOf(node(Vec2(x, y), 0.024, style.delay + 0.3)),
)

fun mirror(cx: Double, cy: Double, length: Double, angle: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val dx = cos(angle) * length / 2
    val dy = sin(angle) * length / 2
    val nx = -sin(angle)
    val ny = cos(angle)
    val paths = mutableListOf(
        path(listOf(Vec2(cx - dx, cy - dy), Vec2(cx + dx, cy + dy)), LineStyle(0.003, 0.6, style.delay, style.span, style.dash)),
    )
    for (i in 0..9) {
        val t = -0.45 + i / 9.0 * 0.9
        val bx = cx + dx * 2 * t
        val by = cy + dy * 2 * t
        paths += path(
            listOf(Vec2(bx, by), Vec2(bx + nx * 0.015 - dx * 0.04, by + ny * 0.015 - dy * 0.04)),
            LineStyle(0.0008, 0.3, style.delay + 0.2 + i * 0.01, 0.1),
        )
    }
    paths += path(
        listOf(Vec2(cx, cy), Vec2(cx - nx * length * 0.5, cy - ny * length * 0.5)),
        LineStyle(0.0009, 0.35, style.delay + 0.25, style.span, Pair(0.006, 0.006)),
    )
    val normalAngle = atan2(-ny, -nx)
    paths += path(arcPoints(cx, cy, length * 0.12, normalAngle - 0.5, normalAngle + 0.5, 20), LineStyle(0.0009, 0.4, style.delay + 0.35, style.span))
    return LineArtSpec(paths = paths)
}

fun interfaceLine(aspect: Double, y: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf(
        path(listOf(Vec2(aspect * 0.06, y), Vec2(aspect * 0.94, y)), LineStyle(0.002, 0.55, style.delay, 0.5, style.dash)),
    )
    for (i in 0..23) {
        val x = aspect * (0.08 + i / 23.0 * 0.84)
        paths += path(listOf(Vec2(x, y + 0.01), Vec2(x - 0.02, y + 0.04)), LineStyle(0.0008, 0.22, style.delay + 0.2 + i * 0.01, 0.1))
    }
    return LineArtSpec(paths = paths)
}

fun ruler(x0: Double, x1: Double, y: Double, ticks: Int, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf(
        path(listOf(Vec2(x0, y), Vec2(x1, y)), LineStyle(0.0016, 0.5, style.delay, 0.5, style.dash)),
    )
    for (i in 0..ticks) {
        val x = x0 + (x1 - x0) * i / ticks
        val long = i % 5 == 0
        paths += path(
            listOf(Vec2(x, y), Vec2(x, y + if (long) 0.02 else 0.01)),
            LineStyle(0.0008, 0.4, style.delay + 0.2 + i * 0.005, 0.08),
        )
    }
    return LineArtSpec(paths = paths)
}

fun fiber(points: List<Vec2>, thickness: Double, style: LineStyle = LineStyle()): LineArtSpec {
    require(points.size == 4) { "fiber 需要 4 个控制点" }
    val center = cubicPoints(points[0], points[1], points[2], points[3], 60)
    fun offset(sign: Double): List<Vec2> = center.mapIndexed { i, p ->
        val a = center[max(0, i - 1)]
        val b = center[min(center.lastIndex, i + 1)]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy).let { if (it == 0.0) 1.0 else it }
        Vec2(p.x - dy / len * thickness * sign, p.y + dx / len * thickness * sign)
    }
    return LineArtSpec(
        paths = listOf(
            path(offset(1.0), LineStyle(0.0014, 0.5, style.delay, 0.6, style.dash)),
            path(offset(-1.0), LineStyle(0.0014, 0.5, style.delay + 0.05, 0.6)),
        ),
        nodes = listOf(node(center.last(), 0.024, style.delay + 0.6)),
    )
}

fun pinholeBox(cx: Double, cy: Double, w: Double, h: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(
            listOf(
                Vec2(cx - w / 2, cy - h / 2), Vec2(cx + w / 2, cy - h / 2),
                Vec2(cx + w / 2, cy + h / 2), Vec2(cx - w / 2, cy + h / 2), Vec2(cx - w / 2, cy - h / 2),
            ),
            LineStyle(0.0018, 0.5, style.delay, style.span, style.dash),
        ),
        path(
            listOf(Vec2(cx - w / 2 - 0.25, cy - h * 0.35), Vec2(cx - w / 2 - 0.25, cy + h * 0.35)),
            LineStyle(0.0016, 0.45, style.delay + 0.1, style.span),
        ),
        path(
            listOf(Vec2(cx + w / 2 - 0.02, cy + h * 0.28), Vec2(cx + w / 2 - 0.02, cy - h * 0.28)),
            LineStyle(0.0014, 0.4, style.delay + 0.3, style.span, Pair(0.005, 0.005)),
        ),
        path(
            listOf(Vec2(cx - w / 2 - 0.25, cy - h * 0.35), Vec2(cx + w / 2 - 0.02, cy + h * 0.28)),
            LineStyle(0.0008, 0.3, style.delay + 0.2, style.span),
        ),
        path(
            listOf(Vec2(cx - w / 2 - 0.25, cy + h * 0.35), Vec2(cx + w / 2 - 0.02, cy - h * 0.28)),
            LineStyle(0.0008, 0.3, style.delay + 0.2, style.span),
        ),
    ),
    nodes = listOf(node(Vec2(cx - w / 2, cy), 0.02, style.delay + 0.3)),
)

// ─── 干涉 ──────────────────────────────────────────────────────────────

fun rings(cx: Double, cy: Double, r: Double, count: Int, style: LineStyle = LineStyle()): LineArtSpec =
    concentric(cx, cy, (0 until count).map { r * sqrt((it + 1).toDouble() / count) }, style)

fun grating(cx: Double, y: Double, width: Double, slits: Int, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf(
        path(listOf(Vec2(cx - width / 2, y), Vec2(cx + width / 2, y)), LineStyle(0.0022, 0.55, style.delay, style.span, style.dash)),
    )
    for (i in 0 until slits) {
        val x = cx - width * 0.3 + width * 0.6 * i / max(1, slits - 1)
        paths += path(listOf(Vec2(x, y - 0.01), Vec2(x, y + 0.01)), LineStyle(0.0008, 0.4, style.delay + 0.15 + i * 0.01, 0.1))
    }
    return LineArtSpec(paths = paths)
}

fun twoSources(cx: Double, cy: Double, separation: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec = mergeSpecs(
    concentric(cx - separation / 2, cy, listOf(r * 0.25, r * 0.5, r * 0.75, r), LineStyle(style.width, 0.3, style.delay, style.span, style.dash)),
    concentric(cx + separation / 2, cy, listOf(r * 0.25, r * 0.5, r * 0.75, r), LineStyle(style.width, 0.3, style.delay + 0.1, style.span, style.dash)),
    LineArtSpec(
        nodes = listOf(
            node(Vec2(cx - separation / 2, cy), 0.024, 0.3),
            node(Vec2(cx + separation / 2, cy), 0.024, 0.35, 1.0),
        ),
    ),
)

fun moire(cx: Double, cy: Double, size: Double, count: Int, rotation: Double, style: LineStyle = LineStyle()): LineArtSpec {
    fun set(angle: Double, delay: Double): List<LinePath> = (0 until count).map { i ->
        val t = -0.5 + i.toDouble() / (count - 1)
        val ox = cos(angle + PI / 2) * t * size
        val oy = sin(angle + PI / 2) * t * size
        path(
            listOf(
                Vec2(cx + ox - cos(angle) * size / 2, cy + oy - sin(angle) * size / 2),
                Vec2(cx + ox + cos(angle) * size / 2, cy + oy + sin(angle) * size / 2),
            ),
            LineStyle(0.0008, 0.3, delay + i * 0.008, 0.15),
        )
    }
    return LineArtSpec(paths = set(0.0, style.delay) + set(rotation, style.delay + 0.2))
}

fun standingWave(x0: Double, x1: Double, y: Double, amplitude: Double, loops: Int, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = listOf(-1.0, -0.5, 0.5, 1.0).mapIndexed { j, k ->
        path(
            (0..120).map { i ->
                val t = i / 120.0
                Vec2(x0 + (x1 - x0) * t, y + sin(t * loops * PI) * amplitude * k)
            },
            LineStyle(0.0012, 0.35 + abs(k) * 0.2, style.delay + j * 0.06, 0.5, style.dash),
        )
    }
    val nodes = (0..loops).map { i -> node(Vec2(x0 + (x1 - x0) * i / loops, y), 0.014, style.delay + 0.5, i.toDouble()) }
    return LineArtSpec(paths, nodes)
}

fun polarizers(cx: Double, cy: Double, r: Double, gap: Double, rotation: Double, style: LineStyle = LineStyle()): LineArtSpec {
    fun disc(x: Double, angle: Double, delay: Double): List<LinePath> {
        val paths = mutableListOf(
            path(ellipsePath(x, cy, r, r), LineStyle(0.0016, 0.5, delay, style.span, style.dash)),
        )
        for (i in 0..6) {
            val t = -0.75 + i / 6.0 * 1.5
            val half = sqrt(max(0.0, 1 - t * t)) * r
            val ox = -sin(angle) * t * r
            val oy = cos(angle) * t * r
            paths += path(
                listOf(
                    Vec2(x + ox - cos(angle) * half, cy + oy - sin(angle) * half),
                    Vec2(x + ox + cos(angle) * half, cy + oy + sin(angle) * half),
                ),
                LineStyle(0.0008, 0.3, delay + 0.15 + i * 0.02, 0.15),
            )
        }
        return paths
    }
    return LineArtSpec(paths = disc(cx - gap / 2, 0.0, style.delay) + disc(cx + gap / 2, rotation, style.delay + 0.2))
}

// ─── 叶脉 ──────────────────────────────────────────────────────────────

fun bigLeaf(cx: Double, cy: Double, length: Double, angle: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val dx = cos(angle)
    val dy = sin(angle)
    val nx = -dy
    val ny = dx
    fun at(along: Double, across: Double) = Vec2(
        cx + dx * length * (along - 0.5) + nx * across,
        cy + dy * length * (along - 0.5) + ny * across,
    )
    val bulge = length * 0.3
    val paths = mutableListOf(
        path(cubicPoints(at(0.0, 0.0), at(0.3, bulge), at(0.75, bulge * 0.8), at(1.0, 0.0), 48), LineStyle(0.002, 0.6, style.delay, 0.4, style.dash)),
        path(cubicPoints(at(0.0, 0.0), at(0.3, -bulge), at(0.75, -bulge * 0.8), at(1.0, 0.0), 48), LineStyle(0.002, 0.6, style.delay + 0.05, 0.4)),
        path(listOf(at(-0.12, 0.0), at(1.0, 0.0)), LineStyle(0.0014, 0.5, style.delay + 0.15, 0.4)),
    )
    for (v in 1..6) {
        val f = v / 7.5
        for (s in listOf(1.0, -1.0)) {
            paths += path(
                cubicPoints(at(f, 0.0), at(f + 0.05, s * bulge * 0.3), at(f + 0.1, s * bulge * 0.55), at(f + 0.15, s * bulge * (0.8 - f * 0.35)), 16),
                LineStyle(0.0009, 0.4, style.delay + 0.25 + v * 0.05, 0.18),
            )
        }
    }
    return LineArtSpec(paths, listOf(node(at(1.0, 0.0), 0.026, style.delay + 0.6)))
}

fun canopy(aspect: Double, random: () -> Double, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf<LinePath>()
    fun grow(x: Double, y: Double, angle: Double, length: Double, depth: Int, delay: Double) {
        val x1 = x + cos(angle) * length
        val y1 = y + sin(angle) * length
        paths += path(listOf(Vec2(x, y), Vec2(x1, y1)), LineStyle(0.0008 + depth * 0.0005, 0.3 + depth * 0.08, delay, 0.2))
        if (depth <= 0) return
        grow(x1, y1, angle - 0.35 - random() * 0.3, length * 0.72, depth - 1, delay + 0.08)
        grow(x1, y1, angle + 0.35 + random() * 0.3, length * 0.72, depth - 1, delay + 0.08)
    }
    listOf(0.08, 0.35, 0.65, 0.92).forEachIndexed { i, fx ->
        grow(fx * aspect, -0.02, PI / 2 + (random() - 0.5) * 0.6, 0.14, 4, style.delay + i * 0.05)
    }
    return LineArtSpec(paths = paths)
}

fun fernCurl(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val spiral = (0..139).map { i ->
        val t = i / 139.0
        val a = t * TAU * 2.2
        val rr = r * exp(-t * 2.4)
        Vec2(cx + cos(a) * rr, cy + sin(a) * rr)
    }
    val stem = listOf(Vec2(cx + r, cy), Vec2(cx + r, cy + r * 2.2))
    val leaflets = (0..8).map { i ->
        val p = spiral[floor(i / 9.0 * 90).toInt()]
        circle(p.x, p.y, 0.008 + (1 - i / 9.0) * 0.01, LineStyle(0.0008, 0.35, style.delay + 0.4 + i * 0.03, 0.1))
    }.map { it.paths.first() }
    return LineArtSpec(
        paths = listOf(
            path(stem, LineStyle(0.0016, 0.5, style.delay, style.span, style.dash)),
            path(spiral, LineStyle(0.0016, 0.55, style.delay + 0.1, 0.5)),
        ) + leaflets,
    )
}

fun seedRoots(cx: Double, cy: Double, random: () -> Double, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf(
        path(ellipsePath(cx, cy, 0.025, 0.035, 0.3), LineStyle(0.002, 0.6, style.delay, style.span, style.dash)),
    )
    for (i in 0..5) {
        val spread = (i - 2.5) * 0.05
        paths += path(
            cubicPoints(
                Vec2(cx, cy + 0.03), Vec2(cx + spread * 0.4, cy + 0.08),
                Vec2(cx + spread, cy + 0.12), Vec2(cx + spread * 1.4 + (random() - 0.5) * 0.04, cy + 0.2 + random() * 0.06), 24,
            ),
            LineStyle(0.0009, 0.4, style.delay + 0.2 + i * 0.05, 0.35),
        )
    }
    return LineArtSpec(paths, listOf(node(Vec2(cx, cy - 0.04), 0.03, style.delay + 0.2)))
}

fun bloom(cx: Double, cy: Double, r: Double, petals: Int, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = (0 until petals).map { i ->
        val a = i.toDouble() / petals * TAU
        val dx = cos(a)
        val dy = sin(a)
        val nx = -dy
        val ny = dx
        val tip = Vec2(cx + dx * r, cy + dy * r)
        val w = r * 0.35
        val outline = cubicPoints(
            Vec2(cx, cy), Vec2(cx + dx * r * 0.4 + nx * w, cy + dy * r * 0.4 + ny * w),
            Vec2(cx + dx * r * 0.9 + nx * w * 0.6, cy + dy * r * 0.9 + ny * w * 0.6), tip, 20,
        ) + cubicPoints(
            tip, Vec2(cx + dx * r * 0.9 - nx * w * 0.6, cy + dy * r * 0.9 - ny * w * 0.6),
            Vec2(cx + dx * r * 0.4 - nx * w, cy + dy * r * 0.4 - ny * w), Vec2(cx, cy), 20,
        )
        path(outline, LineStyle(0.0016, 0.5, style.delay + i * 0.05, 0.3))
    }.toMutableList()
    paths += path(ellipsePath(cx, cy, r * 0.12, r * 0.12), LineStyle(0.0012, 0.5, style.delay + 0.4, style.span))
    return LineArtSpec(paths, listOf(node(Vec2(cx, cy), 0.03, style.delay + 0.5)))
}

fun vine(x: Double, bottom: Double, top: Double, amplitude: Double, turns: Int, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(
            (0..160).map { i ->
                val t = i / 160.0
                Vec2(x + sin(t * turns * TAU) * amplitude * (1 - t * 0.4), bottom + (top - bottom) * t)
            },
            LineStyle(0.0016, 0.55, style.delay, 0.7, style.dash),
        ),
        path(
            listOf(Vec2(x, bottom), Vec2(x, top)),
            LineStyle(0.0008, 0.25, style.delay + 0.1, 0.5, Pair(0.005, 0.008)),
        ),
    ),
    nodes = listOf(node(Vec2(x, top), 0.024, style.delay + 0.7)),
)

fun cells(cx: Double, cy: Double, r: Double, random: () -> Double, count: Int, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf(path(ellipsePath(cx, cy, r, r), LineStyle(0.0022, 0.5, style.delay, style.span, style.dash)))
    for (i in 0 until count) {
        val a = random() * TAU
        val d = sqrt(random()) * r * 0.8
        paths += path(
            ellipsePath(cx + cos(a) * d, cy + sin(a) * d, 0.012 + random() * 0.012, 0.008 + random() * 0.008, random() * PI),
            LineStyle(0.0009, 0.4, style.delay + 0.15 + i * 0.02, 0.15),
        )
    }
    return LineArtSpec(paths = paths)
}

fun molecule(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val hex = (0..6).map { i -> Vec2(cx + cos(i * TAU / 6 + PI / 6) * r, cy + sin(i * TAU / 6 + PI / 6) * r) }
    val paths = mutableListOf(
        path(hex, LineStyle(0.0018, 0.55, style.delay, style.span, style.dash)),
        path(ellipsePath(cx, cy, r * 0.55, r * 0.55), LineStyle(0.001, 0.35, style.delay + 0.2, style.span)),
    )
    val nodes = mutableListOf<LineNode>()
    listOf(0, 2, 4).forEachIndexed { i, k ->
        val p = hex[k]
        val end = Vec2(p.x + (p.x - cx) * 0.8, p.y + (p.y - cy) * 0.8)
        paths += path(listOf(p, end), LineStyle(0.0012, 0.45, style.delay + 0.3 + i * 0.05, style.span))
        nodes += node(end, 0.02, style.delay + 0.45, i.toDouble())
    }
    return LineArtSpec(paths, nodes)
}

// ─── 星象 ──────────────────────────────────────────────────────────────

fun orbits(
    cx: Double, cy: Double, radii: List<Double>, tilt: Double, flatten: Double,
    random: () -> Double, style: LineStyle = LineStyle(),
): LineArtSpec {
    val paths = radii.mapIndexed { i, r ->
        path(ellipsePath(cx, cy, r, r * flatten, tilt), LineStyle(0.0012, 0.45, style.delay + i * 0.07, 0.5, style.dash))
    }
    val nodes = mutableListOf(node(Vec2(cx, cy), 0.04, style.delay + 0.2))
    radii.forEachIndexed { i, r ->
        val a = random() * TAU
        val p = ellipsePath(cx, cy, r, r * flatten, tilt, a, a, 1).first()
        nodes += node(p, 0.018 + random() * 0.012, style.delay + 0.5 + i * 0.05, i.toDouble())
    }
    return LineArtSpec(paths, nodes)
}

fun starTrails(cx: Double, cy: Double, random: () -> Double, count: Int, maxR: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = (0 until count).map { i ->
        val r = maxR * (0.1 + random() * 0.9)
        val a = random() * TAU
        val span = 0.4 + random() * 0.8
        path(
            arcPoints(cx, cy, r, a, a + span, 24),
            LineStyle(0.0008 + random() * 0.0008, 0.25 + random() * 0.3, style.delay + i.toDouble() / count * 0.4, 0.3),
        )
    }
    return LineArtSpec(paths, listOf(node(Vec2(cx, cy), 0.03, style.delay + 0.1)))
}

fun sextant(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec = mergeSpecs(
    LineArtSpec(
        paths = listOf(
            path(arcPoints(cx, cy, r, PI * 0.33, PI * 0.67, 48), LineStyle(0.002, 0.6, style.delay, style.span, style.dash)),
            path(
                listOf(Vec2(cx, cy), Vec2(cx + cos(PI * 0.33) * r, cy + sin(PI * 0.33) * r)),
                LineStyle(0.0014, 0.5, style.delay + 0.1, style.span),
            ),
            path(
                listOf(Vec2(cx, cy), Vec2(cx + cos(PI * 0.67) * r, cy + sin(PI * 0.67) * r)),
                LineStyle(0.0014, 0.5, style.delay + 0.12, style.span),
            ),
            path(
                listOf(Vec2(cx, cy), Vec2(cx + cos(PI * 0.45) * r * 1.1, cy + sin(PI * 0.45) * r * 1.1)),
                LineStyle(0.001, 0.45, style.delay + 0.3, style.span, Pair(0.006, 0.006)),
            ),
            path(
                listOf(Vec2(cx - r * 0.9, cy - r * 0.2), Vec2(cx + r * 0.2, cy - r * 0.05)),
                LineStyle(0.0009, 0.35, style.delay + 0.35, style.span, Pair(0.004, 0.006)),
            ),
        ),
        nodes = listOf(node(Vec2(cx, cy), 0.022, style.delay + 0.3)),
    ),
    rays(cx, cy, r * 0.94, r, 30, PI * 0.33, PI * 0.67, LineStyle(alpha = 0.4, delay = style.delay + 0.2)),
)

fun constellation(
    aspect: Double, random: () -> Double, count: Int,
    region: List<Double>, style: LineStyle = LineStyle(),
): LineArtSpec {
    val (x0, y0, x1, y1) = region
    val stars = (0 until count).map { Vec2((x0 + random() * (x1 - x0)) * aspect, y0 + random() * (y1 - y0)) }
        .sortedBy { it.x }
    val paths = stars.drop(1).mapIndexed { i, star ->
        path(listOf(stars[i], star), LineStyle(0.001, 0.4, style.delay + 0.2 + i * 0.06, 0.2, style.dash))
    }
    val nodes = stars.mapIndexed { i, at -> node(at, 0.018 + random() * 0.016, style.delay + i * 0.05, i.toDouble()) }
    return LineArtSpec(paths, nodes)
}

fun corona(cx: Double, cy: Double, r: Double, random: () -> Double, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf(path(ellipsePath(cx, cy, r, r), LineStyle(0.0024, 0.65, style.delay, style.span, style.dash)))
    for (i in 0 until 40) {
        val a = i.toDouble() / 40 * TAU + random() * 0.05
        val len = r * (0.25 + random() * 0.9)
        paths += path(
            listOf(
                Vec2(cx + cos(a) * r * 1.05, cy + sin(a) * r * 1.05),
                Vec2(cx + cos(a) * (r + len), cy + sin(a) * (r + len)),
            ),
            LineStyle(0.0008, 0.25 + random() * 0.3, style.delay + 0.2 + i / 40.0 * 0.3, 0.15),
        )
    }
    return LineArtSpec(paths, listOf(node(Vec2(cx + r * 0.7, cy - r * 0.7), 0.03, style.delay + 0.5)))
}

fun crescent(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(arcPoints(cx, cy, r, PI * 0.35, PI * 1.65, 60), LineStyle(0.002, 0.6, style.delay, style.span, style.dash)),
        path(arcPoints(cx + r * 0.45, cy, r * 0.85, PI * 0.58, PI * 1.42, 60), LineStyle(0.0012, 0.4, style.delay + 0.15, style.span)),
    ),
)

fun armillary(cx: Double, cy: Double, r: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(ellipsePath(cx, cy, r, r), LineStyle(0.002, 0.55, style.delay, style.span, style.dash)),
        path(ellipsePath(cx, cy, r, r * 0.3, 0.0), LineStyle(0.0014, 0.45, style.delay + 0.1, style.span)),
        path(ellipsePath(cx, cy, r, r * 0.3, 0.41), LineStyle(0.0014, 0.45, style.delay + 0.15, style.span)),
        path(ellipsePath(cx, cy, r * 0.3, r, 0.0), LineStyle(0.0012, 0.4, style.delay + 0.2, style.span)),
        path(
            listOf(
                Vec2(cx - sin(0.41) * r * 1.25, cy - cos(0.41) * r * 1.25),
                Vec2(cx + sin(0.41) * r * 1.25, cy + cos(0.41) * r * 1.25),
            ),
            LineStyle(0.0012, 0.45, style.delay + 0.3, style.span),
        ),
    ),
    nodes = listOf(node(Vec2(cx, cy), 0.03, style.delay + 0.3)),
)

fun meteors(aspect: Double, random: () -> Double, count: Int, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf<LinePath>()
    val nodes = mutableListOf<LineNode>()
    for (i in 0 until count) {
        val x = (0.2 + random() * 0.8) * aspect
        val y = random() * 0.5
        val len = 0.12 + random() * 0.25
        val head = Vec2(x - len * 0.8, y + len * 0.6)
        paths += path(listOf(Vec2(x, y), head), LineStyle(0.0012 + random() * 0.001, 0.45, style.delay + i * 0.08, 0.2, style.dash))
        nodes += node(head, 0.02, style.delay + i * 0.08 + 0.2, i.toDouble())
    }
    return LineArtSpec(paths, nodes)
}

// ─── 追光 ──────────────────────────────────────────────────────────────

fun lampHead(x: Double, y: Double, angle: Double, size: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val dx = cos(angle)
    val dy = sin(angle)
    val nx = -dy
    val ny = dx
    val back = Vec2(x - dx * size, y - dy * size)
    val corners = listOf(
        Vec2(back.x + nx * size * 0.35, back.y + ny * size * 0.35),
        Vec2(x + nx * size * 0.6, y + ny * size * 0.6),
        Vec2(x - nx * size * 0.6, y - ny * size * 0.6),
        Vec2(back.x - nx * size * 0.35, back.y - ny * size * 0.35),
    )
    return LineArtSpec(paths = listOf(path(corners + corners.first(), LineStyle(0.0018, 0.55, style.delay, 0.3, style.dash))))
}

fun curtains(aspect: Double, gap: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf<LinePath>()
    for (side in listOf(-1.0, 1.0)) {
        for (i in 0..5) {
            val base = aspect / 2 + side * (gap / 2 + i * 0.05)
            paths += path(
                (0..40).map { k ->
                    val t = k / 40.0
                    Vec2(base + sin(t * 5 + i) * 0.008 * side, -0.02 + t * 1.04)
                },
                LineStyle(0.001 + (5 - i) * 0.0002, 0.2 + (5 - i) * 0.05, style.delay + i * 0.05, 0.5),
            )
        }
    }
    return LineArtSpec(paths = paths)
}

fun projector(x: Double, y: Double, size: Double, style: LineStyle = LineStyle()): LineArtSpec = LineArtSpec(
    paths = listOf(
        path(
            listOf(
                Vec2(x - size, y - size * 0.3), Vec2(x, y - size * 0.3),
                Vec2(x, y + size * 0.3), Vec2(x - size, y + size * 0.3), Vec2(x - size, y - size * 0.3),
            ),
            LineStyle(0.0018, 0.55, style.delay, style.span, style.dash),
        ),
        path(ellipsePath(x - size * 0.75, y - size * 0.65, size * 0.33, size * 0.33), LineStyle(0.0014, 0.5, style.delay + 0.1, style.span)),
        path(ellipsePath(x - size * 0.25, y - size * 0.65, size * 0.33, size * 0.33), LineStyle(0.0014, 0.5, style.delay + 0.15, style.span)),
        path(
            listOf(
                Vec2(x, y - size * 0.12), Vec2(x + size * 0.18, y - size * 0.18),
                Vec2(x + size * 0.18, y + size * 0.18), Vec2(x, y + size * 0.12),
            ),
            LineStyle(0.0014, 0.5, style.delay + 0.2, style.span),
        ),
    ),
    nodes = listOf(node(Vec2(x + size * 0.18, y), 0.024, style.delay + 0.3)),
)

fun horizon(aspect: Double, y: Double, style: LineStyle = LineStyle()): LineArtSpec {
    val paths = mutableListOf(
        path(listOf(Vec2(0.0, y), Vec2(aspect, y)), LineStyle(0.0014, 0.4, style.delay, 0.6, style.dash)),
    )
    for (i in 0..15) {
        val x = aspect * (i + 0.5) / 16
        paths += path(listOf(Vec2(x, y), Vec2(x, y + 0.012)), LineStyle(0.0008, 0.3, style.delay + 0.3 + i * 0.01, 0.08))
    }
    return LineArtSpec(paths = paths)
}

// ─── 绘光自有的配方（recipes.ts） ────────────────────────────────────────

/**
 * 量角器似的光环：以光源为圆心的下半圆（外弧 + 内弧），辐条，外弧上的细刻度。参考图顶部那一圈。
 */
fun protractorHalo(
    cx: Double, cy: Double, radius: Double,
    delay: Double = 0.0, alpha: Double = 0.5, spokeStep: Double = PI / 12,
): LineArtSpec {
    val from = PI * 0.04
    val to = PI * 0.96
    val inner = radius * 0.62
    val paths = mutableListOf(
        path(arcPoints(cx, cy, radius, to, from, 96), LineStyle(0.0016, alpha, delay, 0.45)),
        path(arcPoints(cx, cy, inner, from, to, 72), LineStyle(0.0013, alpha * 0.8, delay + 0.08, 0.4)),
        path(arcPoints(cx, cy, radius * 1.18, from + 0.1, to - 0.1, 80), LineStyle(0.0011, alpha * 0.45, delay + 0.2, 0.4, Pair(0.004, 0.009))),
    )
    val nodes = mutableListOf<LineNode>()
    var index = 0
    var a = PI / 2 - spokeStep * 5
    while (a <= PI / 2 + spokeStep * 5 + 1e-6) {
        val long = index % 2 == 0
        val r0 = inner * 0.2
        val r1 = radius * (if (long) 1.12 else 1.02)
        paths += path(
            listOf(Vec2(cx + cos(a) * r0, cy + sin(a) * r0), Vec2(cx + cos(a) * r1, cy + sin(a) * r1)),
            LineStyle(if (long) 0.0013 else 0.0009, alpha * (if (long) 0.7 else 0.45), delay + 0.12 + abs(a - PI / 2) * 0.12, 0.3),
        )
        if (long) nodes += node(Vec2(cx + cos(a) * radius, cy + sin(a) * radius), 0.022, delay + 0.45, index * 1.7)
        index += 1
        a += spokeStep
    }
    var t = from
    while (t <= to) {
        paths += path(
            listOf(
                Vec2(cx + cos(t) * radius, cy + sin(t) * radius),
                Vec2(cx + cos(t) * radius * 0.975, cy + sin(t) * radius * 0.975),
            ),
            LineStyle(0.0008, alpha * 0.4, delay + 0.25 + (t - from) * 0.05, 0.15),
        )
        t += PI / 72
    }
    return LineArtSpec(paths, nodes)
}

/** 取景框：一个大矩形、四角加粗的角标、边上的刻度、两侧竖直的点线。 */
fun viewfinderFrame(
    aspect: Double, left: Double, top: Double, right: Double, bottom: Double,
    delay: Double = 0.0, alpha: Double = 0.3,
): LineArtSpec {
    val l = left * aspect
    val r = right * aspect
    val corner = 0.03
    val paths = mutableListOf(
        path(
            listOf(Vec2(l, top), Vec2(r, top), Vec2(r, bottom), Vec2(l, bottom), Vec2(l, top)),
            LineStyle(0.0009, alpha * 0.55, delay, 0.6),
        ),
    )
    val corners = listOf(
        listOf(Vec2(l, top + corner), Vec2(l, top), Vec2(l + corner, top)),
        listOf(Vec2(r - corner, top), Vec2(r, top), Vec2(r, top + corner)),
        listOf(Vec2(r, bottom - corner), Vec2(r, bottom), Vec2(r - corner, bottom)),
        listOf(Vec2(l + corner, bottom), Vec2(l, bottom), Vec2(l, bottom - corner)),
    )
    corners.forEachIndexed { i, points ->
        paths += path(points, LineStyle(0.0018, alpha, delay + 0.1 + i * 0.05, 0.2))
    }
    val ticks = 12
    for (i in 1 until ticks) {
        val x = l + (r - l) * i / ticks
        val y = top + (bottom - top) * i / ticks
        val len = if (i % 3 == 0) 0.014 else 0.007
        val s = LineStyle(0.0008, alpha * 0.6, delay + 0.3 + i * 0.01, 0.1)
        paths += path(listOf(Vec2(x, top), Vec2(x, top + len)), s)
        paths += path(listOf(Vec2(x, bottom), Vec2(x, bottom - len)), s)
        paths += path(listOf(Vec2(l, y), Vec2(l + len, y)), s)
        paths += path(listOf(Vec2(r, y), Vec2(r - len, y)), s)
    }
    listOf(l + (r - l) * 0.14, r - (r - l) * 0.14).forEachIndexed { i, x ->
        paths += path(
            listOf(Vec2(x, top + 0.06), Vec2(x, bottom - 0.06)),
            LineStyle(0.001, alpha * 0.5, delay + 0.35 + i * 0.05, 0.4, Pair(0.003, 0.012)),
        )
    }
    return LineArtSpec(paths)
}

/**
 * 萌芽：从画面底部升起的茎，顶端两片叶（外轮廓 + 主脉 + 侧脉），叶尖与叶缘有闪点。
 * baseY 为茎顶（叶的起点），size 为叶长。
 */
fun sprout(
    cx: Double, baseY: Double, size: Double,
    delay: Double = 0.0, alpha: Double = 0.55, open: Double = 1.0,
): LineArtSpec {
    val paths = mutableListOf(
        path(
            cubicPoints(Vec2(cx, 1.04), Vec2(cx + 0.01, 0.94), Vec2(cx - 0.008, baseY + 0.08), Vec2(cx, baseY)),
            LineStyle(0.0016, alpha, delay, 0.3),
        ),
    )
    val nodes = mutableListOf<LineNode>()
    fun leaf(side: Double, index: Int) {
        // 叶子主轴：与竖直方向夹 lean 角，左叶向左上、右叶向右上（y 向下）。
        val lean = (0.2 + 0.2 * open) * PI
        val dx = sin(lean) * side
        val dy = -cos(lean)
        val nx = -dy
        val ny = dx
        val base = Vec2(cx, baseY)
        val tip = Vec2(base.x + dx * size, base.y + dy * size - size * 0.12)
        val bulge = size * 0.34
        fun at(along: Double, across: Double) = Vec2(
            base.x + dx * size * along + nx * across,
            base.y + dy * size * along + ny * across - size * 0.12 * along * along,
        )
        val leafDelay = delay + 0.22 + index * 0.08
        paths += path(cubicPoints(base, at(0.3, bulge), at(0.78, bulge * 0.9), tip, 48), LineStyle(0.0026, alpha, leafDelay, 0.35))
        paths += path(cubicPoints(base, at(0.3, -bulge * 0.95), at(0.8, -bulge * 0.6), tip, 48), LineStyle(0.0026, alpha, leafDelay + 0.04, 0.35))
        paths += path(cubicPoints(base, at(0.35, bulge * 0.08), at(0.7, bulge * 0.05), tip, 32), LineStyle(0.0011, alpha * 0.7, leafDelay + 0.12, 0.3))
        for (v in 1..4) {
            val f = v / 5.2
            val start = at(f, bulge * 0.04)
            for (s in listOf(1.0, -1.0)) {
                val end = at(f + 0.14, s * bulge * (0.72 - f * 0.35))
                paths += path(
                    cubicPoints(start, at(f + 0.04, s * bulge * 0.25), at(f + 0.1, s * bulge * 0.5), end, 16),
                    LineStyle(0.0008, alpha * 0.45, leafDelay + 0.2 + v * 0.03, 0.18),
                )
            }
        }
        nodes += node(tip, 0.03, leafDelay + 0.3, index * 2.1)
        nodes += node(at(0.45, bulge * 0.86), 0.014, leafDelay + 0.33, index * 2.1 + 1)
        nodes += node(at(0.6, -bulge * 0.8), 0.012, leafDelay + 0.36, index * 2.1 + 2)
    }
    leaf(-1.0, 0)
    leaf(1.0, 1)
    nodes += node(Vec2(cx, baseY), 0.02, delay + 0.3, 0.5)
    return LineArtSpec(paths, nodes)
}

/** 散落的小闪点（参考图里画面各处零星的亮点）。 */
fun scatteredSparks(
    aspect: Double, count: Int, random: () -> Double,
    delay: Double = 0.0, region: List<Double> = listOf(0.05, 0.08, 0.95, 0.92),
): LineArtSpec {
    val (x0, y0, x1, y1) = region
    val nodes = (0 until count).map { i ->
        node(
            Vec2((x0 + (x1 - x0) * random()) * aspect, y0 + (y1 - y0) * random()),
            0.006 + random() * 0.012,
            delay + random() * 0.5,
            i * 2.399,
        )
    }
    return LineArtSpec(nodes = nodes)
}

/** 百叶窗：窗框 + 一排横向叶片（窗隙族）。x、y、w、h 为高度单位。 */
fun blindsWindow(x: Double, y: Double, w: Double, h: Double, slats: Int, delay: Double = 0.0, alpha: Double = 0.5): LineArtSpec {
    val paths = mutableListOf(
        path(
            listOf(Vec2(x, y), Vec2(x + w, y), Vec2(x + w, y + h), Vec2(x, y + h), Vec2(x, y)),
            LineStyle(0.0018, alpha, delay, 0.5),
        ),
    )
    for (i in 1 until slats) {
        val sy = y + h * i / slats
        paths += path(listOf(Vec2(x, sy), Vec2(x + w, sy)), LineStyle(0.001, alpha * 0.6, delay + 0.1 + i * 0.03, 0.2))
    }
    return LineArtSpec(paths, listOf(node(Vec2(x + w, y + h), 0.018, delay + 0.4, 1.0)))
}

/** 三棱镜：正三角形轮廓（棱镜族），cx、cy 为中心，size 为边长（高度单位）。 */
fun prismTriangle(cx: Double, cy: Double, size: Double, delay: Double = 0.0, alpha: Double = 0.7): LineArtSpec {
    val h = size * sqrt(3.0) / 2
    val top = Vec2(cx, cy - h * 2 / 3)
    val left = Vec2(cx - size / 2, cy + h / 3)
    val right = Vec2(cx + size / 2, cy + h / 3)
    return LineArtSpec(
        paths = listOf(
            path(listOf(top, right, left, top), LineStyle(0.0022, alpha, delay, 0.5)),
            path(listOf(top, Vec2(cx, cy + h / 3)), LineStyle(0.0008, alpha * 0.4, delay + 0.3, 0.3, Pair(0.004, 0.008))),
        ),
        nodes = listOf(top, left, right).mapIndexed { i, at -> node(at, 0.02, delay + 0.4 + i * 0.05, i * 1.3) },
    )
}

/** 双缝挡板：一条横线中间开两个缝（衍射族）。y 为挡板高度，gap 为缝宽，separation 为两缝间距（高度单位）。 */
fun slitBarrier(
    cx: Double, y: Double, width: Double, gap: Double, separation: Double,
    delay: Double = 0.0, alpha: Double = 0.6,
): LineArtSpec {
    val a = cx - separation / 2
    val b = cx + separation / 2
    val segments = listOf(
        Pair(cx - width / 2, a - gap / 2),
        Pair(a + gap / 2, b - gap / 2),
        Pair(b + gap / 2, cx + width / 2),
    )
    return LineArtSpec(
        paths = segments.mapIndexed { i, (from, to) ->
            path(listOf(Vec2(from, y), Vec2(to, y)), LineStyle(0.0026, alpha, delay + i * 0.08, 0.3))
        },
        nodes = listOf(a, b).mapIndexed { i, x -> node(Vec2(x, y), 0.022, delay + 0.35 + i * 0.05, i * 2.0) },
    )
}
