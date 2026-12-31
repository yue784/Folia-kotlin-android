package dev.folia.player.ui.player.lyric.lumiere

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import dev.folia.domain.lyrics.lumiere.ICON_VIEWBOX
import dev.folia.domain.lyrics.lumiere.IconPolyline
import dev.folia.domain.lyrics.lumiere.Vec2
import dev.folia.player.ui.player.lyric.hanabi.HanabiLucide
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * lucide 图标 → 折线（移植自上游 `lumiere/lineart/iconPaths.ts`）。
 * 项目已依赖 `com.composables:icons-lucide`（与 lucide 1:1 的 24×24 路径数据），
 * 这里把 `ImageVector` 的路径节点按上游同样的精度（整圆 48 段、贝塞尔每段 12 段）展平成折线。
 */
object LumiereLucide {

    /** 曲线展平的精度：整圆 48 段，贝塞尔每段 12 段。 */
    private const val CIRCLE_STEPS = 48
    private const val CURVE_STEPS = 12

    private val cache = ConcurrentHashMap<String, List<IconPolyline>>()

    /** 主题给的名字列表 → 去重、过滤解析不到的图标后的 Lucide 导出名（上游 `resolveLucideIconNames`）。 */
    fun resolveNames(names: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in names) {
            val canonical = HanabiLucide.canonicalName(raw) ?: continue
            out += canonical
        }
        return out.toList()
    }

    /** 按图标名取折线；未知图标返回 null（与上游同样按名字缓存结果）。 */
    fun polylines(name: String): List<IconPolyline>? {
        val canonical = HanabiLucide.canonicalName(name) ?: return null
        cache[canonical]?.let { return it }
        val vector = HanabiLucide.imageVector(canonical) ?: return null
        val polylines = flattenVector(vector)
            .filter { it.points.size > 1 }
            .takeIf { it.isNotEmpty() }
        if (polylines != null) cache[canonical] = polylines
        return polylines
    }

    private class Affine(
        val a: Double = 1.0,
        val b: Double = 0.0,
        val c: Double = 0.0,
        val d: Double = 1.0,
        val tx: Double = 0.0,
        val ty: Double = 0.0,
    ) {
        fun apply(p: Vec2): Vec2 = Vec2(a * p.x + c * p.y + tx, b * p.x + d * p.y + ty)

        /** this ∘ local（先 local 再 this）。 */
        fun concat(local: Affine): Affine = Affine(
            a = a * local.a + c * local.b,
            b = b * local.a + d * local.b,
            c = a * local.c + c * local.d,
            d = b * local.c + d * local.d,
            tx = a * local.tx + c * local.ty + tx,
            ty = b * local.tx + d * local.ty + ty,
        )

        companion object {
            fun of(
                scaleX: Double, scaleY: Double, rotationDeg: Double,
                pivotX: Double, pivotY: Double, translationX: Double, translationY: Double,
            ): Affine {
                var m = Affine()
                if (scaleX != 1.0 || scaleY != 1.0) {
                    // Android Matrix.postScale(sx, sy, px, py) 的等价变换。
                    m = Affine(scaleX, 0.0, 0.0, scaleY, pivotX - pivotX * scaleX, pivotY - pivotY * scaleY)
                }
                if (rotationDeg != 0.0) {
                    val r = rotationDeg * PI / 180.0
                    val cs = cos(r)
                    val sn = sin(r)
                    val rot = Affine(
                        cs, sn, -sn, cs,
                        pivotX - pivotX * cs + pivotY * sn,
                        pivotY - pivotX * sn - pivotY * cs,
                    )
                    m = m.concat(rot)
                }
                if (translationX != 0.0 || translationY != 0.0) {
                    m = m.concat(Affine(tx = translationX, ty = translationY))
                }
                return m
            }
        }
    }

    private fun flattenVector(vector: ImageVector): List<IconPolyline> {
        val out = ArrayList<IconPolyline>()
        collectGroup(vector.root, Affine(), out)
        return out
    }

    private fun collectGroup(group: VectorGroup, parent: Affine, out: MutableList<IconPolyline>) {
        val local = Affine.of(
            scaleX = group.scaleX.toDouble(),
            scaleY = group.scaleY.toDouble(),
            rotationDeg = group.rotation.toDouble(),
            pivotX = group.pivotX.toDouble(),
            pivotY = group.pivotY.toDouble(),
            translationX = group.translationX.toDouble(),
            translationY = group.translationY.toDouble(),
        )
        val combined = parent.concat(local)
        val count = group.size
        for (i in 0 until count) {
            when (val node: VectorNode = group.get(i)) {
                is VectorPath -> {
                    for (polyline in flattenPath(node.pathData)) {
                        out += IconPolyline(
                            points = polyline.points.map { combined.apply(it) },
                            closed = polyline.closed,
                        )
                    }
                }

                is VectorGroup -> collectGroup(node, combined, out)
                else -> Unit
            }
        }
    }

    private fun ellipsePoints(cx: Double, cy: Double, rx: Double, ry: Double): List<Vec2> =
        List(CIRCLE_STEPS + 1) { i ->
            val a = (i.toDouble() / CIRCLE_STEPS) * PI * 2
            Vec2(cx + cos(a) * rx, cy + sin(a) * ry)
        }

    /** SVG 椭圆弧（端点参数化）→ 折线（不含起点）。按 SVG 规范换成圆心参数化，半径不够时等比放大。 */
    private fun arcToPoints(
        from: Vec2, rxIn: Double, ryIn: Double, angleDeg: Double,
        largeArc: Boolean, sweep: Boolean, to: Vec2,
    ): List<Vec2> {
        var rx = abs(rxIn)
        var ry = abs(ryIn)
        if (rx == 0.0 || ry == 0.0 || (from.x == to.x && from.y == to.y)) return listOf(to)
        val phi = angleDeg * PI / 180
        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        val dx = (from.x - to.x) / 2
        val dy = (from.y - to.y) / 2
        val x1 = cosPhi * dx + sinPhi * dy
        val y1 = -sinPhi * dx + cosPhi * dy
        val lambda = (x1 * x1) / (rx * rx) + (y1 * y1) / (ry * ry)
        if (lambda > 1) {
            val scale = sqrt(lambda)
            rx *= scale
            ry *= scale
        }
        val numerator = rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1
        val denominator = rx * rx * y1 * y1 + ry * ry * x1 * x1
        val factor = (if (largeArc == sweep) -1 else 1) * sqrt(max(0.0, numerator / max(denominator, 1e-12)))
        val cx1 = (factor * rx * y1) / ry
        val cy1 = (-factor * ry * x1) / rx
        val cx = cosPhi * cx1 - sinPhi * cy1 + (from.x + to.x) / 2
        val cy = sinPhi * cx1 + cosPhi * cy1 + (from.y + to.y) / 2
        val start = kotlin.math.atan2((y1 - cy1) / ry, (x1 - cx1) / rx)
        var delta = kotlin.math.atan2((-y1 - cy1) / ry, (-x1 - cx1) / rx) - start
        if (sweep && delta < 0) delta += PI * 2
        if (!sweep && delta > 0) delta -= PI * 2
        val steps = max(2, ceil((abs(delta) / (PI * 2)) * CIRCLE_STEPS).toInt())
        val points = ArrayList<Vec2>(steps)
        for (i in 1..steps) {
            val a = start + (delta * i) / steps
            val ex = cos(a) * rx
            val ey = sin(a) * ry
            points += if (i == steps) to else Vec2(cosPhi * ex - sinPhi * ey + cx, sinPhi * ex + cosPhi * ey + cy)
        }
        return points
    }

    private fun cubicTo(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2): List<Vec2> =
        List(CURVE_STEPS) { k ->
            val t = (k + 1).toDouble() / CURVE_STEPS
            val u = 1 - t
            val a = u * u * u
            val b = 3 * u * u * t
            val c = 3 * u * t * t
            val d = t * t * t
            Vec2(
                a * p0.x + b * p1.x + c * p2.x + d * p3.x,
                a * p0.y + b * p1.y + c * p2.y + d * p3.y,
            )
        }

    private fun quadTo(p0: Vec2, p1: Vec2, p2: Vec2): List<Vec2> =
        List(CURVE_STEPS) { k ->
            val t = (k + 1).toDouble() / CURVE_STEPS
            val u = 1 - t
            Vec2(
                u * u * p0.x + 2 * u * t * p1.x + t * t * p2.x,
                u * u * p0.y + 2 * u * t * p1.y + t * t * p2.y,
            )
        }

    /**
     * SVG path 的 d → 折线（每个子路径一条）。与上游 `svgPathToPolylines` 相同的命令语义与展平步数；
     * 这里消费的是 Compose 已解析好的 `PathNode` 序列。
     */
    private fun flattenPath(nodes: List<PathNode>): List<IconPolyline> {
        val result = ArrayList<IconPolyline>()
        var current = Vec2(0.0, 0.0)
        var start = Vec2(0.0, 0.0)
        var points = ArrayList<Vec2>()
        var lastControl: Vec2? = null
        var lastKind = 0 // 1 = 三次曲线，2 = 二次曲线

        fun flush(closed: Boolean) {
            if (points.size > 1) result += IconPolyline(points.toList(), closed)
            points = ArrayList()
        }

        for (node in nodes) {
            when (node) {
                is PathNode.MoveTo -> {
                    flush(false)
                    current = Vec2(node.x.toDouble(), node.y.toDouble())
                    start = current
                    points = arrayListOf(current)
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.RelativeMoveTo -> {
                    flush(false)
                    current = Vec2(current.x + node.dx, current.y + node.dy)
                    start = current
                    points = arrayListOf(current)
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.LineTo -> {
                    current = Vec2(node.x.toDouble(), node.y.toDouble())
                    points += current
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.RelativeLineTo -> {
                    current = Vec2(current.x + node.dx, current.y + node.dy)
                    points += current
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.HorizontalTo -> {
                    current = Vec2(node.x.toDouble(), current.y)
                    points += current
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.RelativeHorizontalTo -> {
                    current = Vec2(current.x + node.dx, current.y)
                    points += current
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.VerticalTo -> {
                    current = Vec2(current.x, node.y.toDouble())
                    points += current
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.RelativeVerticalTo -> {
                    current = Vec2(current.x, current.y + node.dy)
                    points += current
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.CurveTo -> {
                    val c1 = Vec2(node.x1.toDouble(), node.y1.toDouble())
                    val c2 = Vec2(node.x2.toDouble(), node.y2.toDouble())
                    val end = Vec2(node.x3.toDouble(), node.y3.toDouble())
                    if (points.isEmpty()) points += current
                    points.addAll(cubicTo(current, c1, c2, end))
                    current = end
                    lastControl = c2
                    lastKind = 1
                }

                is PathNode.RelativeCurveTo -> {
                    val c1 = Vec2(current.x + node.dx1, current.y + node.dy1)
                    val c2 = Vec2(current.x + node.dx2, current.y + node.dy2)
                    val end = Vec2(current.x + node.dx3, current.y + node.dy3)
                    if (points.isEmpty()) points += current
                    points.addAll(cubicTo(current, c1, c2, end))
                    current = end
                    lastControl = c2
                    lastKind = 1
                }

                is PathNode.ReflectiveCurveTo -> {
                    val c1 = if (lastKind == 1 && lastControl != null) {
                        Vec2(current.x * 2 - lastControl.x, current.y * 2 - lastControl.y)
                    } else current
                    val c2 = Vec2(node.x1.toDouble(), node.y1.toDouble())
                    val end = Vec2(node.x2.toDouble(), node.y2.toDouble())
                    if (points.isEmpty()) points += current
                    points.addAll(cubicTo(current, c1, c2, end))
                    current = end
                    lastControl = c2
                    lastKind = 1
                }

                is PathNode.RelativeReflectiveCurveTo -> {
                    val c1 = if (lastKind == 1 && lastControl != null) {
                        Vec2(current.x * 2 - lastControl.x, current.y * 2 - lastControl.y)
                    } else current
                    val c2 = Vec2(current.x + node.dx1, current.y + node.dy1)
                    val end = Vec2(current.x + node.dx2, current.y + node.dy2)
                    if (points.isEmpty()) points += current
                    points.addAll(cubicTo(current, c1, c2, end))
                    current = end
                    lastControl = c2
                    lastKind = 1
                }

                is PathNode.QuadTo -> {
                    val c = Vec2(node.x1.toDouble(), node.y1.toDouble())
                    val end = Vec2(node.x2.toDouble(), node.y2.toDouble())
                    if (points.isEmpty()) points += current
                    points.addAll(quadTo(current, c, end))
                    current = end
                    lastControl = c
                    lastKind = 2
                }

                is PathNode.RelativeQuadTo -> {
                    val c = Vec2(current.x + node.dx1, current.y + node.dy1)
                    val end = Vec2(current.x + node.dx2, current.y + node.dy2)
                    if (points.isEmpty()) points += current
                    points.addAll(quadTo(current, c, end))
                    current = end
                    lastControl = c
                    lastKind = 2
                }

                is PathNode.ReflectiveQuadTo -> {
                    val c = if (lastKind == 2 && lastControl != null) {
                        Vec2(current.x * 2 - lastControl.x, current.y * 2 - lastControl.y)
                    } else current
                    val end = Vec2(node.x.toDouble(), node.y.toDouble())
                    if (points.isEmpty()) points += current
                    points.addAll(quadTo(current, c, end))
                    current = end
                    lastControl = c
                    lastKind = 2
                }

                is PathNode.RelativeReflectiveQuadTo -> {
                    val c = if (lastKind == 2 && lastControl != null) {
                        Vec2(current.x * 2 - lastControl.x, current.y * 2 - lastControl.y)
                    } else current
                    val end = Vec2(current.x + node.dx, current.y + node.dy)
                    if (points.isEmpty()) points += current
                    points.addAll(quadTo(current, c, end))
                    current = end
                    lastControl = c
                    lastKind = 2
                }

                is PathNode.ArcTo -> {
                    val end = Vec2(node.arcStartX.toDouble(), node.arcStartY.toDouble())
                    if (points.isEmpty()) points += current
                    points.addAll(
                        arcToPoints(
                            from = current,
                            rxIn = node.horizontalEllipseRadius.toDouble(),
                            ryIn = node.verticalEllipseRadius.toDouble(),
                            angleDeg = node.theta.toDouble(),
                            largeArc = node.isMoreThanHalf,
                            sweep = node.isPositiveArc,
                            to = end,
                        ),
                    )
                    current = end
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.RelativeArcTo -> {
                    val end = Vec2(current.x + node.arcStartDx, current.y + node.arcStartDy)
                    if (points.isEmpty()) points += current
                    points.addAll(
                        arcToPoints(
                            from = current,
                            rxIn = node.horizontalEllipseRadius.toDouble(),
                            ryIn = node.verticalEllipseRadius.toDouble(),
                            angleDeg = node.theta.toDouble(),
                            largeArc = node.isMoreThanHalf,
                            sweep = node.isPositiveArc,
                            to = end,
                        ),
                    )
                    current = end
                    lastControl = null
                    lastKind = 0
                }

                is PathNode.Close -> {
                    if (points.isNotEmpty()) {
                        points += start
                        flush(true)
                    }
                    current = start
                    lastControl = null
                    lastKind = 0
                }

                else -> Unit
            }
        }
        flush(false)
        return result
    }
}
