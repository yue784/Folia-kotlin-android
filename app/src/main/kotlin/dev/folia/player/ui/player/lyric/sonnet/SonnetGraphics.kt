package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 商籁的素材几何记录器，对应上游 `sonnetAnimatedGraphics.ts` 的 `AnimatedGraphics`。
 *
 * 记录 `moveTo/lineTo/quadraticCurveTo/bezierCurveTo/arc/circle/rect` 与 `fill/stroke`，
 * 绘制时按原版的**金比例 stagger**（描边/填充各自计时）逐步露出：描边按路径长度截断、
 * 矩形填充按宽度擦除、其余填充按 alpha 渐入。这样 MG 素材是“画出来”的，不是贴图。
 *
 * 坐标为屏幕中心原点的 CSS px（dp）；[draw] 负责乘 density。
 */
internal class SonnetGraphics(private val seed: Long = 0L) {

    private sealed interface Node {
        val length: Double
        data class MoveTo(val x: Double, val y: Double) : Node { override val length = 0.0 }
        data class LineTo(val x: Double, val y: Double, override val length: Double) : Node
        data class Quadratic(
            val cx: Double, val cy: Double, val tx: Double, val ty: Double,
            override val length: Double, val lastX: Double, val lastY: Double,
        ) : Node
        data class Cubic(
            val c1x: Double, val c1y: Double, val c2x: Double, val c2y: Double,
            val tx: Double, val ty: Double, override val length: Double,
            val lastX: Double, val lastY: Double,
        ) : Node
        data class Arc(
            val cx: Double, val cy: Double, val r: Double, val start: Double, val end: Double,
            val anticlockwise: Boolean, override val length: Double, val diff: Double,
        ) : Node
        data class RectHint(val x: Double, val y: Double, val w: Double, val h: Double) : Node {
            override val length = 0.0
        }
    }

    private class Command(
        val stroke: Boolean,
        val nodes: List<Node>,
        val length: Double,
        val color: Color,
        val width: Double,
        val colorAlpha: Double,
        val order: Int,
    )

    private val commands = ArrayList<Command>()
    private val currentPath = ArrayList<Node>()
    private var currentLength = 0.0
    private var lastX = 0.0
    private var lastY = 0.0
    private var strokeIndex = 0
    private var fillIndex = 0
    private var circleRandom = kotlin.random.Random((seed xor (seed ushr 32)).toInt())
    private var clipBounds: Rect? = null

    /** 静态矩形裁剪（固定几何的 hatch 用）。 */
    fun setClipRect(x: Double, y: Double, w: Double, h: Double): SonnetGraphics {
        clipBounds = Rect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        return this
    }

    fun moveTo(x: Double, y: Double): SonnetGraphics {
        currentPath += Node.MoveTo(x, y)
        lastX = x
        lastY = y
        return this
    }

    fun lineTo(x: Double, y: Double): SonnetGraphics {
        val length = hypot(x - lastX, y - lastY)
        currentPath += Node.LineTo(x, y, length)
        currentLength += length
        lastX = x
        lastY = y
        return this
    }

    fun quadraticCurveTo(cx: Double, cy: Double, tx: Double, ty: Double): SonnetGraphics {
        val length = hypot(cx - lastX, cy - lastY) + hypot(tx - cx, ty - cy)
        currentPath += Node.Quadratic(cx, cy, tx, ty, length, lastX, lastY)
        currentLength += length
        lastX = tx
        lastY = ty
        return this
    }

    fun bezierCurveTo(c1x: Double, c1y: Double, c2x: Double, c2y: Double, tx: Double, ty: Double): SonnetGraphics {
        val length = hypot(c1x - lastX, c1y - lastY) +
            hypot(c2x - c1x, c2y - c1y) +
            hypot(tx - c2x, ty - c2y)
        currentPath += Node.Cubic(c1x, c1y, c2x, c2y, tx, ty, length, lastX, lastY)
        currentLength += length
        lastX = tx
        lastY = ty
        return this
    }

    fun arc(cx: Double, cy: Double, r: Double, start: Double, end: Double, anticlockwise: Boolean = false): SonnetGraphics {
        var diff = end - start
        if (anticlockwise && diff > 0) diff -= PI * 2
        else if (!anticlockwise && diff < 0) diff += PI * 2
        val length = abs(diff) * r
        currentPath += Node.Arc(cx, cy, r, start, end, anticlockwise, length, diff)
        currentLength += length
        lastX = cx + cos(end) * r
        lastY = cy + sin(end) * r
        return this
    }

    fun circle(x: Double, y: Double, r: Double): SonnetGraphics {
        // 上游用 Math.random 决定起点与方向；这里用确定性伪随机（同一次运行/seek 一致）。
        val start = circleRandom.nextDouble() * PI * 2
        val anticlockwise = circleRandom.nextBoolean()
        val diff = if (anticlockwise) -PI * 2 else PI * 2
        val startX = x + cos(start) * r
        val startY = y + sin(start) * r
        moveTo(startX, startY)
        // moveTo 已经记录了起点；arc 的 last 位置也同步为起点。
        lastX = startX
        lastY = startY
        val length = PI * 2 * r
        currentPath += Node.Arc(x, y, r, start, start + diff, anticlockwise, length, diff)
        currentLength += length
        lastX = x + cos(start + diff) * r
        lastY = y + sin(start + diff) * r
        return this
    }

    fun rect(x: Double, y: Double, w: Double, h: Double): SonnetGraphics {
        currentPath += Node.RectHint(x, y, w, h)
        moveTo(x, y)
        lineTo(x + w, y)
        lineTo(x + w, y + h)
        lineTo(x, y + h)
        lineTo(x, y)
        return this
    }

    fun stroke(color: Color, width: Double = 1.0, alpha: Double = 1.0): SonnetGraphics {
        if (currentPath.isNotEmpty()) {
            commands += Command(
                stroke = true,
                nodes = ArrayList(currentPath),
                length = currentLength,
                color = color,
                width = width,
                colorAlpha = alpha,
                order = strokeIndex++,
            )
            currentPath.clear()
            currentLength = 0.0
        }
        return this
    }

    fun fill(color: Color, alpha: Double = 1.0): SonnetGraphics {
        if (currentPath.isNotEmpty()) {
            commands += Command(
                stroke = false,
                nodes = ArrayList(currentPath),
                length = currentLength,
                color = color,
                width = 0.0,
                colorAlpha = alpha,
                order = fillIndex++,
            )
            currentPath.clear()
            currentLength = 0.0
        }
        return this
    }

    /** 按原版 stagger 进度画出所有已记录命令。`rotation` 为弧度，绕原点旋转。 */
    fun draw(
        scope: DrawScope,
        rawProgress: Double,
        density: Float,
        rotation: Double = 0.0,
        layerAlpha: Float = 1f,
    ) {
        if (commands.isEmpty()) return
        val progress = rawProgress.coerceIn(0.0, 1.0)
        scope.withTransform({
            rotate((rotation * 180.0 / PI).toFloat())
            scale(density, density, pivot = Offset.Zero)
        }) {
            val drawCommands: () -> Unit = {
                commands.forEach { command ->
                val delay: Double
                val span: Double
                if (command.stroke) {
                    val slot = (command.order * GOLDEN) % 1.0
                    val jitter = ((command.order * 2654435761L) and 0xFFFFFFFFL) / 4294967296.0
                    delay = slot * 0.5
                    span = min(0.32 + jitter * 0.26, 1.0 - delay)
                } else {
                    val slot = (command.order * GOLDEN) % 1.0
                    val jitter = ((command.order * 2654435761L) and 0xFFFFFFFFL) / 4294967296.0
                    delay = slot * 0.45
                    span = min(0.4 + jitter * 0.25, 1.0 - delay)
                }
                val localRaw = ((progress - delay) / span).coerceIn(0.0, 1.0)
                if (command.stroke) {
                    drawStrokedCommand(command, localRaw, layerAlpha)
                } else {
                    drawFilledCommand(command, localRaw, layerAlpha)
                }
                }
            }
            val clip = clipBounds
            if (clip != null) {
                clipRect(clip.left, clip.top, clip.right, clip.bottom) { drawCommands() }
            } else {
                drawCommands()
            }
        }
    }

    private fun DrawScope.drawFilledCommand(command: Command, localRaw: Double, layerAlpha: Float) {
        val alphaProgress = (1.0 - Math.pow(1.0 - min(1.0, localRaw * 2), 3.0))
        val nodes = command.nodes
        val color = command.color.copy(alpha = (command.color.alpha * command.colorAlpha * alphaProgress * layerAlpha).toFloat())
        if (nodes.size == 6 && nodes[0] is Node.RectHint) {
            val hint = nodes[0] as Node.RectHint
            val progress = 1.0 - Math.pow(1.0 - localRaw, 3.0)
            drawRect(color, Offset(hint.x.toFloat(), hint.y.toFloat()), Size((hint.w * progress).toFloat(), hint.h.toFloat()))
            return
        }
        val path = Path()
        appendFullPath(path, nodes)
        drawPath(path, color)
    }

    private fun DrawScope.drawStrokedCommand(command: Command, localRaw: Double, layerAlpha: Float) {
        if (command.length <= 0.0) return
        val progress = 1.0 - Math.pow(1.0 - localRaw, 3.0)
        var target = command.length * progress
        if (target <= 0.0) return
        val path = Path()
        var current = 0.0
        var lastX = command.nodes.firstOrNull()?.let { (it as? Node.MoveTo)?.x } ?: 0.0
        var lastY = (command.nodes.firstOrNull() as? Node.MoveTo)?.y ?: 0.0
        var started = false
        for (node in command.nodes) {
            when (node) {
                is Node.RectHint -> Unit
                is Node.MoveTo -> {
                    path.moveTo(node.x.toFloat(), node.y.toFloat())
                    lastX = node.x
                    lastY = node.y
                    started = true
                }
                is Node.LineTo -> {
                    if (current >= target) break
                    if (current + node.length <= target) {
                        path.lineTo(node.x.toFloat(), node.y.toFloat())
                        current += node.length
                        lastX = node.x
                        lastY = node.y
                    } else {
                        val ratio = (target - current) / node.length
                        val x = lastX + (node.x - lastX) * ratio
                        val y = lastY + (node.y - lastY) * ratio
                        path.lineTo(x.toFloat(), y.toFloat())
                        break
                    }
                }
                is Node.Quadratic -> {
                    if (current >= target) break
                    if (current + node.length <= target) {
                        path.quadraticTo(node.cx.toFloat(), node.cy.toFloat(), node.tx.toFloat(), node.ty.toFloat())
                        current += node.length
                        lastX = node.tx
                        lastY = node.ty
                    } else {
                        val ratio = (target - current) / node.length
                        // 上游按控制多边形比例插值（不是弧长），这里用 De Casteljau 的 t=ratio。
                        val qx = lastX + (node.cx - lastX) * ratio
                        val qy = lastY + (node.cy - lastY) * ratio
                        val px = lastX + (node.cx - lastX) * ratio
                        val py = lastY + (node.cy - lastY) * ratio
                        val tx = (1 - ratio) * (1 - ratio) * lastX + 2 * (1 - ratio) * ratio * node.cx + ratio * ratio * node.tx
                        val ty = (1 - ratio) * (1 - ratio) * lastY + 2 * (1 - ratio) * ratio * node.cy + ratio * ratio * node.ty
                        path.quadraticTo(px.toFloat(), py.toFloat(), tx.toFloat(), ty.toFloat())
                        break
                    }
                }
                is Node.Cubic -> {
                    if (current >= target) break
                    if (current + node.length <= target) {
                        path.cubicTo(
                            node.c1x.toFloat(), node.c1y.toFloat(),
                            node.c2x.toFloat(), node.c2y.toFloat(),
                            node.tx.toFloat(), node.ty.toFloat(),
                        )
                        current += node.length
                        lastX = node.tx
                        lastY = node.ty
                    } else {
                        val ratio = (target - current) / node.length
                        val p0x = lastX; val p0y = lastY
                        val p1x = p0x + (node.c1x - p0x) * ratio
                        val p1y = p0y + (node.c1y - p0y) * ratio
                        val p2x = node.c1x + (node.c2x - node.c1x) * ratio
                        val p2y = node.c1y + (node.c2y - node.c1y) * ratio
                        val p3x = node.c2x + (node.tx - node.c2x) * ratio
                        val p3y = node.c2y + (node.ty - node.c2y) * ratio
                        val q1x = p1x + (p2x - p1x) * ratio
                        val q1y = p1y + (p2y - p1y) * ratio
                        val q2x = p2x + (p3x - p2x) * ratio
                        val q2y = p2y + (p3y - p2y) * ratio
                        val rx = q1x + (q2x - q1x) * ratio
                        val ry = q1y + (q2y - q1y) * ratio
                        path.cubicTo(p1x.toFloat(), p1y.toFloat(), q1x.toFloat(), q1y.toFloat(), rx.toFloat(), ry.toFloat())
                        break
                    }
                }
                is Node.Arc -> {
                    if (current >= target) break
                    if (!started) {
                        path.moveTo((node.cx + cos(node.start) * node.r).toFloat(), (node.cy + sin(node.start) * node.r).toFloat())
                        started = true
                    }
                    val rect = Rect(
                        (node.cx - node.r).toFloat(), (node.cy - node.r).toFloat(),
                        (node.cx + node.r).toFloat(), (node.cy + node.r).toFloat(),
                    )
                    val sweepDegrees: Double
                    val startDegrees = Math.toDegrees(node.start)
                    if (current + node.length <= target) {
                        sweepDegrees = Math.toDegrees(node.diff)
                        current += node.length
                    } else {
                        val ratio = (target - current) / node.length
                        sweepDegrees = Math.toDegrees(node.diff * ratio)
                        path.arcTo(rect, startDegrees.toFloat(), sweepDegrees.toFloat(), false)
                        break
                    }
                    path.arcTo(rect, startDegrees.toFloat(), sweepDegrees.toFloat(), false)
                    lastX = node.cx + cos(node.end) * node.r
                    lastY = node.cy + sin(node.end) * node.r
                    started = true
                }
            }
        }
        val color = command.color.copy(alpha = (command.color.alpha * command.colorAlpha * layerAlpha).toFloat())
        drawPath(
            path,
            color,
            style = Stroke(width = command.width.toFloat(), cap = androidx.compose.ui.graphics.StrokeCap.Butt, join = androidx.compose.ui.graphics.StrokeJoin.Miter),
        )
    }

    private fun appendFullPath(path: Path, nodes: List<Node>) {
        for (node in nodes) {
            when (node) {
                is Node.RectHint -> Unit
                is Node.MoveTo -> path.moveTo(node.x.toFloat(), node.y.toFloat())
                is Node.LineTo -> path.lineTo(node.x.toFloat(), node.y.toFloat())
                is Node.Quadratic -> path.quadraticTo(node.cx.toFloat(), node.cy.toFloat(), node.tx.toFloat(), node.ty.toFloat())
                is Node.Cubic -> path.cubicTo(
                    node.c1x.toFloat(), node.c1y.toFloat(),
                    node.c2x.toFloat(), node.c2y.toFloat(),
                    node.tx.toFloat(), node.ty.toFloat(),
                )
                is Node.Arc -> {
                    val rect = Rect(
                        (node.cx - node.r).toFloat(), (node.cy - node.r).toFloat(),
                        (node.cx + node.r).toFloat(), (node.cy + node.r).toFloat(),
                    )
                    path.arcTo(
                        rect,
                        Math.toDegrees(node.start).toFloat(),
                        Math.toDegrees(node.diff).toFloat(),
                        false,
                    )
                }
            }
        }
    }

    private companion object {
        const val GOLDEN = 0.6180339887498949
    }
}
