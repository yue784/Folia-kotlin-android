package dev.folia.player.ui.player.lyric.hanabi

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import com.composables.icons.lucide.Lucide
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 主题 lucide 图标的解析与路径转换（上游 `services/lucideIconResolver.ts` + `lucidePath2d.ts` 的
 * Kotlin/Android 对应物）。
 *
 * 项目已依赖 `com.composables:icons-lucide`（lucide 的 Compose 端口，1:1 的 24×24 路径数据）。
 * 每个图标在 `Lucide` 上是扩展属性（顶层 `XxxKt.getXxx(Lucide)`），这里按名字反射取到
 * `ImageVector`，再把 `PathNode` 列表转成 Android 的 `Path`，供 [HanabiCollageTextures] 在
 * Android Canvas 上按上游同样的「粗白边 + 彩色描线」绘制。
 */
object HanabiLucide {

    private val vectorCache = HashMap<String, ImageVector?>()
    private val nameCache = HashMap<String, String?>()
    private val pathCache = HashMap<String, Path?>()

    /** 上游 `resolveLucideIconNames`：去重、过滤掉解析不到的图标，保留 Lucide 导出名。 */
    fun resolveNames(names: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in names) {
            val canonical = canonicalName(raw) ?: continue
            out += canonical
        }
        return out.toList()
    }

    /** 主题给的名字（Pascal / kebab / 小写）→ Lucide 导出名；解析不到返回 null。 */
    fun canonicalName(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        synchronized(nameCache) {
            nameCache[trimmed]?.let { return it }
            val candidates = listOf(toPascal(trimmed), trimmed).distinct()
            val resolved = candidates.firstOrNull { vectorOf(it) != null }
            nameCache[trimmed] = resolved
            return resolved
        }
    }

    /** 供同一套 lucide 路径数据的其它转场/线稿复用：取到 24×24 的 ImageVector。 */
    fun imageVector(name: String): ImageVector? = canonicalName(name)?.let { vectorOf(it) }

    /** 解析某个图标名到 24×24 坐标系下的 Android `Path`；取不到返回 null（调用方退回花）。 */
    fun path(name: String): Path? {
        val canonical = canonicalName(name) ?: return null
        return pathCache.getOrPut(canonical) {
            val vector = vectorOf(canonical) ?: return@getOrPut null
            val out = Path()
            collectGroup(vector.root, Matrix(), out)
            out
        }
    }

    private fun toPascal(name: String): String {
        if (name.isEmpty()) return name
        val parts = name.split('-', '_', ' ')
        if (parts.size == 1) {
            val single = parts[0]
            return if (single.isEmpty()) single else single.substring(0, 1).uppercase() + single.substring(1)
        }
        val sb = StringBuilder()
        for (part in parts) {
            if (part.isEmpty()) continue
            sb.append(part.substring(0, 1).uppercase())
            sb.append(part.substring(1))
        }
        return sb.toString()
    }

    private fun vectorOf(pascal: String): ImageVector? {
        if (pascal.isEmpty()) return null
        synchronized(vectorCache) {
            if (vectorCache.containsKey(pascal)) return vectorCache[pascal]
            val vector = try {
                val kt = Class.forName("com.composables.icons.lucide.${pascal}Kt")
                val getter = kt.getMethod("get$pascal", Lucide::class.java)
                getter.invoke(Lucide) as? ImageVector
            } catch (t: Throwable) {
                null
            }
            vectorCache[pascal] = vector
            return vector
        }
    }

    private fun collectGroup(group: VectorGroup, parent: Matrix, out: Path) {
        val local = Matrix()
        if (group.scaleX != 1f || group.scaleY != 1f) {
            local.postScale(group.scaleX, group.scaleY, group.pivotX, group.pivotY)
        }
        if (group.rotation != 0f) local.postRotate(group.rotation, group.pivotX, group.pivotY)
        if (group.translationX != 0f || group.translationY != 0f) {
            local.postTranslate(group.translationX, group.translationY)
        }
        val combined = Matrix(parent)
        combined.preConcat(local)
        val count = group.size
        for (i in 0 until count) {
            when (val node: VectorNode = group.get(i)) {
                is VectorPath -> {
                    val fragment = buildPath(node.pathData)
                    fragment.transform(combined)
                    out.addPath(fragment)
                }

                is VectorGroup -> collectGroup(node, combined, out)
                else -> Unit
            }
        }
    }

    private fun buildPath(nodes: List<PathNode>): Path {
        val path = Path()
        var curX = 0f
        var curY = 0f
        var startX = 0f
        var startY = 0f
        var ctrlX = 0f
        var ctrlY = 0f
        // 0 = 无，1 = 三次曲线，2 = 二次曲线（决定 reflective 控制点怎么反射）。
        var lastKind = 0

        for (node in nodes) {
            when (node) {
                is PathNode.MoveTo -> {
                    curX = node.x; curY = node.y
                    startX = curX; startY = curY
                    path.moveTo(curX, curY)
                    lastKind = 0
                }

                is PathNode.RelativeMoveTo -> {
                    curX += node.dx; curY += node.dy
                    startX = curX; startY = curY
                    path.moveTo(curX, curY)
                    lastKind = 0
                }

                is PathNode.LineTo -> {
                    curX = node.x; curY = node.y
                    path.lineTo(curX, curY)
                    lastKind = 0
                }

                is PathNode.RelativeLineTo -> {
                    curX += node.dx; curY += node.dy
                    path.lineTo(curX, curY)
                    lastKind = 0
                }

                is PathNode.HorizontalTo -> {
                    curX = node.x
                    path.lineTo(curX, curY)
                    lastKind = 0
                }

                is PathNode.RelativeHorizontalTo -> {
                    curX += node.dx
                    path.lineTo(curX, curY)
                    lastKind = 0
                }

                is PathNode.VerticalTo -> {
                    curY = node.y
                    path.lineTo(curX, curY)
                    lastKind = 0
                }

                is PathNode.RelativeVerticalTo -> {
                    curY += node.dy
                    path.lineTo(curX, curY)
                    lastKind = 0
                }

                is PathNode.CurveTo -> {
                    path.cubicTo(node.x1, node.y1, node.x2, node.y2, node.x3, node.y3)
                    ctrlX = node.x2; ctrlY = node.y2
                    curX = node.x3; curY = node.y3
                    lastKind = 1
                }

                is PathNode.RelativeCurveTo -> {
                    val x1 = curX + node.dx1; val y1 = curY + node.dy1
                    val x2 = curX + node.dx2; val y2 = curY + node.dy2
                    val x3 = curX + node.dx3; val y3 = curY + node.dy3
                    path.cubicTo(x1, y1, x2, y2, x3, y3)
                    ctrlX = x2; ctrlY = y2
                    curX = x3; curY = y3
                    lastKind = 1
                }

                is PathNode.ReflectiveCurveTo -> {
                    val x1 = if (lastKind == 1) 2f * curX - ctrlX else curX
                    val y1 = if (lastKind == 1) 2f * curY - ctrlY else curY
                    path.cubicTo(x1, y1, node.x1, node.y1, node.x2, node.y2)
                    ctrlX = node.x1; ctrlY = node.y1
                    curX = node.x2; curY = node.y2
                    lastKind = 1
                }

                is PathNode.RelativeReflectiveCurveTo -> {
                    val x1 = if (lastKind == 1) 2f * curX - ctrlX else curX
                    val y1 = if (lastKind == 1) 2f * curY - ctrlY else curY
                    val x2 = curX + node.dx1; val y2 = curY + node.dy1
                    val x3 = curX + node.dx2; val y3 = curY + node.dy2
                    path.cubicTo(x1, y1, x2, y2, x3, y3)
                    ctrlX = x2; ctrlY = y2
                    curX = x3; curY = y3
                    lastKind = 1
                }

                is PathNode.QuadTo -> {
                    path.quadTo(node.x1, node.y1, node.x2, node.y2)
                    ctrlX = node.x1; ctrlY = node.y1
                    curX = node.x2; curY = node.y2
                    lastKind = 2
                }

                is PathNode.RelativeQuadTo -> {
                    val x1 = curX + node.dx1; val y1 = curY + node.dy1
                    val x2 = curX + node.dx2; val y2 = curY + node.dy2
                    path.quadTo(x1, y1, x2, y2)
                    ctrlX = x1; ctrlY = y1
                    curX = x2; curY = y2
                    lastKind = 2
                }

                is PathNode.ReflectiveQuadTo -> {
                    val x1 = if (lastKind == 2) 2f * curX - ctrlX else curX
                    val y1 = if (lastKind == 2) 2f * curY - ctrlY else curY
                    path.quadTo(x1, y1, node.x, node.y)
                    ctrlX = x1; ctrlY = y1
                    curX = node.x; curY = node.y
                    lastKind = 2
                }

                is PathNode.RelativeReflectiveQuadTo -> {
                    val x1 = if (lastKind == 2) 2f * curX - ctrlX else curX
                    val y1 = if (lastKind == 2) 2f * curY - ctrlY else curY
                    val x2 = curX + node.dx; val y2 = curY + node.dy
                    path.quadTo(x1, y1, x2, y2)
                    ctrlX = x1; ctrlY = y1
                    curX = x2; curY = y2
                    lastKind = 2
                }

                is PathNode.ArcTo -> {
                    arcTo(path, curX, curY, node.horizontalEllipseRadius, node.verticalEllipseRadius,
                        node.theta, node.isMoreThanHalf, node.isPositiveArc, node.arcStartX, node.arcStartY)
                    curX = node.arcStartX; curY = node.arcStartY
                    lastKind = 0
                }

                is PathNode.RelativeArcTo -> {
                    val ex = curX + node.arcStartDx
                    val ey = curY + node.arcStartDy
                    arcTo(path, curX, curY, node.horizontalEllipseRadius, node.verticalEllipseRadius,
                        node.theta, node.isMoreThanHalf, node.isPositiveArc, ex, ey)
                    curX = ex; curY = ey
                    lastKind = 0
                }

                is PathNode.Close -> {
                    path.close()
                    curX = startX; curY = startY
                    lastKind = 0
                }
            }
        }
        return path
    }

    /** SVG 端点式椭圆弧 → Android `Path.arcTo`（返回圆心参数化后取整段扫描角）。 */
    private fun arcTo(
        path: Path,
        x0: Float, y0: Float,
        rxIn: Float, ryIn: Float,
        thetaDeg: Float,
        largeArc: Boolean,
        sweep: Boolean,
        x1: Float, y1: Float,
    ) {
        var rx = abs(rxIn)
        var ry = abs(ryIn)
        if (rx <= 1e-6f || ry <= 1e-6f) {
            path.lineTo(x1, y1)
            return
        }
        val phi = Math.toRadians(thetaDeg.toDouble())
        val cosPhi = cos(phi)
        val sinPhi = sin(phi)
        val dx = (x0 - x1) / 2.0
        val dy = (y0 - y1) / 2.0
        val x1p = cosPhi * dx + sinPhi * dy
        val y1p = -sinPhi * dx + cosPhi * dy
        val rxD = rx.toDouble()
        val ryD = ry.toDouble()
        val lambda = (x1p * x1p) / (rxD * rxD) + (y1p * y1p) / (ryD * ryD)
        if (lambda > 1.0) {
            val scale = sqrt(lambda)
            rx = (rxD * scale).toFloat()
            ry = (ryD * scale).toFloat()
        }
        val rx2 = rx.toDouble() * rx
        val ry2 = ry.toDouble() * ry
        val x1p2 = x1p * x1p
        val y1p2 = y1p * y1p
        val num = max(0.0, rx2 * ry2 - rx2 * y1p2 - ry2 * x1p2)
        val den = rx2 * y1p2 + ry2 * x1p2
        val coef = (if (largeArc == sweep) -1.0 else 1.0) * sqrt(if (den > 1e-12) num / den else 0.0)
        val cxp = coef * (rx.toDouble() * y1p / ry.toDouble())
        val cyp = coef * (-(ry.toDouble() * x1p / rx.toDouble()))
        val cx = cosPhi * cxp - sinPhi * cyp + (x0 + x1) / 2.0
        val cy = sinPhi * cxp + cosPhi * cyp + (y0 + y1) / 2.0

        fun vecAngle(ux: Double, uy: Double, vx: Double, vy: Double): Double {
            val dot = ux * vx + uy * vy
            val len = sqrt((ux * ux + uy * uy) * (vx * vx + vy * vy))
            val cosA = if (len > 1e-12) (dot / len).coerceIn(-1.0, 1.0) else 1.0
            val ang = Math.toDegrees(kotlin.math.acos(cosA))
            return if (ux * vy - uy * vx < 0) -ang else ang
        }

        val ux = (x1p - cxp) / rx.toDouble()
        val uy = (y1p - cyp) / ry.toDouble()
        val vx = (-x1p - cxp) / rx.toDouble()
        val vy = (-y1p - cyp) / ry.toDouble()
        val startDeg = vecAngle(1.0, 0.0, ux, uy)
        var delta = vecAngle(ux, uy, vx, vy)
        if (!sweep && delta > 0) delta -= 360.0
        if (sweep && delta < 0) delta += 360.0

        val clampedRx = rx.toDouble()
        val clampedRy = ry.toDouble()
        val temp = Path()
        temp.arcTo(RectF(-clampedRx.toFloat(), -clampedRy.toFloat(), clampedRx.toFloat(), clampedRy.toFloat()), startDeg.toFloat(), delta.toFloat(), true)
        val m = Matrix()
        m.setRotate(thetaDeg)
        m.postTranslate(cx.toFloat(), cy.toFloat())
        temp.transform(m)
        path.addPath(temp)
    }
}
