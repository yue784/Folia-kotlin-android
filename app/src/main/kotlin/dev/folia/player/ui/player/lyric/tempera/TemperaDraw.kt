package dev.folia.player.ui.player.lyric.tempera

import android.graphics.Typeface
import android.opengl.GLES30
import dev.folia.domain.lyrics.tempera.TemperaDrawNode
import dev.folia.domain.lyrics.tempera.TemperaGradient
import dev.folia.domain.lyrics.tempera.TemperaShape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 图形/文字绘制器：把 domain 的 [TemperaDrawNode] 与字形按 2D 仿射矩阵画进当前绑定的离屏目标。
 *
 * - 坐标：矩阵 [xf] 已包含从本地坐标到离屏目标像素（左上原点）的全部层级缩放；
 * - 填充：实色 / 四色局部渐变；带洞或凹多边形走模板缓冲 even-odd；
 * - 描边：本地空间半宽偏移后变换，与 Pixi Graphics 的「几何随节点缩放」一致；
 * - 文字：白色字形图集 × 顶点色（含 alpha）。
 */
class TemperaShapePainter(private val batch: TemperaFillBatch) {

    private val gradientCache = HashMap<String, FloatArray>()

    fun begin(widthPx: Int, heightPx: Int) {
        batch.begin(widthPx, heightPx)
    }

    fun end() {
        batch.end()
    }

    fun flush() {
        batch.flush()
    }

    // ─── 入口：一个 Graphics 节点 ─────────────────────────────────────────────

    /**
     * @param parent 父级（场景/镜头/子组/缩放）矩阵
     * @param x 节点当前帧 position.x
     * @param y 节点当前帧 position.y
     * @param rotation 节点当前帧 rotation
     * @param scaleX 节点当前帧 scale.x
     * @param scaleY 节点当前帧 scale.y
     * @param alpha 节点当前帧 alpha（含容器 alpha 的乘算由调用方决定；这里再乘 shape.alpha）
     */
    fun drawNode(
        node: TemperaDrawNode,
        parent: TemperaXf,
        x: Double,
        y: Double,
        rotation: Double,
        scaleX: Double,
        scaleY: Double,
        alpha: Double,
    ) {
        if (alpha <= 0.001 || scaleX == 0.0 || scaleY == 0.0) return
        val xf = parent.mul(
            TemperaXf.node(
                x = x,
                y = y,
                pivotX = node.pivotX,
                pivotY = node.pivotY,
                rotation = rotation,
                scaleX = scaleX,
                scaleY = scaleY,
            ),
        )
        drawShape(node.shape, xf, alpha)
    }

    private fun drawShape(shape: TemperaShape, xf: TemperaXf, nodeAlpha: Double) {
        when (shape) {
            is TemperaShape.PolygonFill -> drawPolygonFill(
                polygon = shape.polygon,
                holes = shape.holes,
                color = shape.color,
                alpha = shape.alpha * nodeAlpha,
                gradient = shape.gradient,
                xf = xf,
            )
            is TemperaShape.PolygonOutline -> strokePolygon(
                polygon = shape.polygon,
                color = shape.color,
                width = shape.width,
                alpha = shape.alpha * nodeAlpha,
                closed = true,
                xf = xf,
            )
            is TemperaShape.Hatch -> drawLines(
                lines = shape.lines,
                color = shape.color,
                width = shape.width,
                alpha = shape.alpha * nodeAlpha,
                xf = xf,
                join = false,
            )
            is TemperaShape.DiscsFill -> drawDiscs(
                discs = shape.discs,
                color = shape.color,
                alpha = shape.alpha * nodeAlpha,
                gradient = shape.gradient,
                xf = xf,
            )
            is TemperaShape.Rings -> drawRings(
                discs = shape.discs,
                color = shape.color,
                width = shape.width,
                alpha = shape.alpha * nodeAlpha,
                xf = xf,
            )
            is TemperaShape.Lines -> drawLines(
                lines = shape.lines,
                color = shape.color,
                width = shape.width,
                alpha = shape.alpha * nodeAlpha,
                xf = xf,
                join = false,
            )
            is TemperaShape.Polyline -> drawPolyline(
                points = shape.points,
                color = shape.color,
                width = shape.width,
                alpha = shape.alpha * nodeAlpha,
                xf = xf,
            )
            is TemperaShape.ConcentricDiamonds -> {
                val rings = max(1, shape.rings)
                for (ring in 0 until rings) {
                    val shrink = 1 - ring * 0.22
                    val polygon = doubleArrayOf(
                        shape.cx, shape.cy - shape.ry * shrink,
                        shape.cx + shape.rx * shrink, shape.cy,
                        shape.cx, shape.cy + shape.ry * shrink,
                        shape.cx - shape.rx * shrink, shape.cy,
                    )
                    strokePolygon(
                        polygon = polygon,
                        color = shape.color,
                        width = if (ring % 2 == 0) 3.5 else 1.4,
                        alpha = shape.alpha * nodeAlpha,
                        closed = true,
                        xf = xf,
                    )
                }
            }
            is TemperaShape.CrossMarks -> {
                val c = TemperaColors.rgbOpaque(shape.color)
                for (mark in shape.marks) {
                    val cs = cos(mark.rotation + PI / 4) * mark.size
                    val sn = sin(mark.rotation + PI / 4) * mark.size
                    strokeSegment(
                        mark.x - cs, mark.y - sn, mark.x + cs, mark.y + sn,
                        shape.width, c[0], c[1], c[2], (shape.alpha * nodeAlpha).toFloat(), xf,
                    )
                    strokeSegment(
                        mark.x - sn, mark.y + cs, mark.x + sn, mark.y - cs,
                        shape.width, c[0], c[1], c[2], (shape.alpha * nodeAlpha).toFloat(), xf,
                    )
                }
            }
            is TemperaShape.SquareMarks -> {
                val c = TemperaColors.rgbOpaque(shape.color)
                val alpha = (shape.alpha * nodeAlpha).toFloat()
                batch.solid(c[0], c[1], c[2], alpha)
                for (mark in shape.marks) {
                    val half = mark.size / 2
                    emitLocalQuad(
                        transform = xf,
                        ax = mark.x - half, ay = mark.y - half,
                        bx = mark.x + half, by = mark.y - half,
                        cx = mark.x + half, cy = mark.y + half,
                        dx = mark.x - half, dy = mark.y + half,
                    )
                }
            }
        }
    }

    // ─── 多边形填充 ───────────────────────────────────────────────────────────

    private fun drawPolygonFill(
        polygon: DoubleArray,
        holes: List<DoubleArray>,
        color: String,
        alpha: Double,
        gradient: TemperaGradient?,
        xf: TemperaXf,
    ) {
        if (alpha <= 0.001 || polygon.size < 6) return
        val bounds = boundsOf(polygon)
        val useGradient = gradient != null && gradient.colors.size > 1
        val boundsCenterX = (bounds[0] + bounds[2]) / 2
        val boundsCenterY = (bounds[1] + bounds[3]) / 2
        fun gradAt(x: Double, y: Double): Float {
            if (!useGradient || gradient == null) return -1f
            return gradientT(gradient, x, y, bounds)
        }
        fun setFill() {
            val c = TemperaColors.rgbOpaque(color)
            if (useGradient && gradient != null) {
                batch.gradient(buildStops(gradient, color), 1f, 1f, 1f, alpha.toFloat())
            } else {
                batch.solid(c[0], c[1], c[2], alpha.toFloat())
            }
        }

        val hasHoles = holes.isNotEmpty()
        if (!hasHoles && isConvex(polygon)) {
            setFill()
            emitFan(polygon, xf, ::gradAt)
            return
        }
        // even-odd 模板：外轮廓与每个洞的扇形都做 INVERT，再在包围盒内按模板 != 0 填色。
        batch.flush()
        GLES30.glEnable(GLES30.GL_STENCIL_TEST)
        GLES30.glStencilMask(0xFF)
        GLES30.glColorMask(false, false, false, false)
        GLES30.glClear(GLES30.GL_STENCIL_BUFFER_BIT)
        GLES30.glStencilFunc(GLES30.GL_ALWAYS, 0, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_INVERT)
        batch.solid(1f, 1f, 1f, 1f)
        emitFan(polygon, xf) { _, _ -> -1f }
        for (hole in holes) {
            if (hole.size >= 6) emitFan(hole, xf) { _, _ -> -1f }
        }
        batch.flush()
        GLES30.glColorMask(true, true, true, true)
        GLES30.glStencilFunc(GLES30.GL_NOTEQUAL, 0, 0xFF)
        GLES30.glStencilOp(GLES30.GL_KEEP, GLES30.GL_KEEP, GLES30.GL_KEEP)
        setFill()
        val pad = 1.0
        val x0 = bounds[0] - pad
        val y0 = bounds[1] - pad
        val x1 = bounds[2] + pad
        val y1 = bounds[3] + pad
        emitLocalQuad(
            transform = xf,
            ax = x0, ay = y0,
            bx = x1, by = y0,
            cx = x1, cy = y1,
            dx = x0, dy = y1,
            gradAt = ::gradAt,
        )
        batch.flush()
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glStencilMask(0xFF)
    }

    private fun emitFan(polygon: DoubleArray, xf: TemperaXf, gradAt: (Double, Double) -> Float) {
        val count = polygon.size / 2
        val x0 = polygon[0]
        val y0 = polygon[1]
        val px0 = xf.mapX(x0, y0).toFloat()
        val py0 = xf.mapY(x0, y0).toFloat()
        val g0 = gradAt(x0, y0)
        for (i in 1 until count - 1) {
            val x1 = polygon[i * 2]
            val y1 = polygon[i * 2 + 1]
            val x2 = polygon[(i + 1) * 2]
            val y2 = polygon[(i + 1) * 2 + 1]
            batch.vertex(px0, py0, 0f, 0f, g0)
            batch.vertex(xf.mapX(x1, y1).toFloat(), xf.mapY(x1, y1).toFloat(), 0f, 0f, gradAt(x1, y1))
            batch.vertex(xf.mapX(x2, y2).toFloat(), xf.mapY(x2, y2).toFloat(), 0f, 0f, gradAt(x2, y2))
        }
    }

    private fun emitLocalQuad(
        transform: TemperaXf,
        ax: Double, ay: Double,
        bx: Double, by: Double,
        cx: Double, cy: Double,
        dx: Double, dy: Double,
        gradAt: ((Double, Double) -> Float)? = null,
    ) {
        val xs = doubleArrayOf(ax, bx, cx, dx)
        val ys = doubleArrayOf(ay, by, cy, dy)
        val px = DoubleArray(4)
        val py = DoubleArray(4)
        val pg = FloatArray(4)
        for (i in 0 until 4) {
            px[i] = transform.mapX(xs[i], ys[i])
            py[i] = transform.mapY(xs[i], ys[i])
            pg[i] = gradAt?.invoke(xs[i], ys[i]) ?: -1f
        }
        val order = intArrayOf(0, 1, 2, 0, 2, 3)
        for (index in order) {
            batch.vertex(px[index].toFloat(), py[index].toFloat(), 0f, 0f, pg[index])
        }
    }

    private fun emitTransformedQuad(
        transform: TemperaXf,
        xs: DoubleArray,
        ys: DoubleArray,
        gradAt: ((Double, Double) -> Float)? = null,
    ) {
        val px = DoubleArray(4)
        val py = DoubleArray(4)
        val pg = FloatArray(4)
        for (i in 0 until 4) {
            px[i] = transform.mapX(xs[i], ys[i])
            py[i] = transform.mapY(xs[i], ys[i])
            pg[i] = gradAt?.invoke(xs[i], ys[i]) ?: -1f
        }
        val order = intArrayOf(0, 1, 2, 0, 2, 3)
        for (index in order) {
            batch.vertex(px[index].toFloat(), py[index].toFloat(), 0f, 0f, pg[index])
        }
    }

    // ─── 圆形 ────────────────────────────────────────────────────────────────

    private fun circleSegments(radius: Double): Int =
        max(16, min(96, (radius * 1.6).toInt().coerceAtLeast(16)))

    private fun drawDiscs(
        discs: List<TemperaGeometryDisc>,
        color: String,
        alpha: Double,
        gradient: TemperaGradient?,
        xf: TemperaXf,
    ) {
        if (discs.isEmpty() || alpha <= 0.001) return
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (disc in discs) {
            minX = min(minX, disc.x - disc.radius)
            maxX = max(maxX, disc.x + disc.radius)
            minY = min(minY, disc.y - disc.radius)
            maxY = max(maxY, disc.y + disc.radius)
        }
        val bounds = doubleArrayOf(minX, minY, maxX, maxY)
        val useGradient = gradient != null && gradient.colors.size > 1
        val c = TemperaColors.rgbOpaque(color)
        if (useGradient && gradient != null) {
            batch.gradient(buildStops(gradient, color), 1f, 1f, 1f, alpha.toFloat())
        } else {
            batch.solid(c[0], c[1], c[2], alpha.toFloat())
        }
        fun gradAt(x: Double, y: Double): Float = if (useGradient && gradient != null) gradientT(gradient, x, y, bounds) else -1f
        for (disc in discs) {
            val radius = max(0.5, disc.radius)
            val segments = circleSegments(radius)
            val cx = disc.x
            val cy = disc.y
            val centerPx = xf.mapX(cx, cy).toFloat()
            val centerPy = xf.mapY(cx, cy).toFloat()
            val centerG = gradAt(cx, cy)
            var prevX = cx + radius
            var prevY = cy
            var prevG = gradAt(prevX, prevY)
            for (i in 1..segments) {
                val angle = i.toDouble() / segments * PI * 2
                val nx = cx + cos(angle) * radius
                val ny = cy + sin(angle) * radius
                val ng = gradAt(nx, ny)
                batch.vertex(centerPx, centerPy, 0f, 0f, centerG)
                batch.vertex(xf.mapX(prevX, prevY).toFloat(), xf.mapY(prevX, prevY).toFloat(), 0f, 0f, prevG)
                batch.vertex(xf.mapX(nx, ny).toFloat(), xf.mapY(nx, ny).toFloat(), 0f, 0f, ng)
                prevX = nx; prevY = ny; prevG = ng
            }
        }
    }

    private fun drawRings(
        discs: List<TemperaGeometryDisc>,
        color: String,
        width: Double,
        alpha: Double,
        xf: TemperaXf,
    ) {
        if (discs.isEmpty() || alpha <= 0.001) return
        val c = TemperaColors.rgbOpaque(color)
        batch.solid(c[0], c[1], c[2], alpha.toFloat())
        for (disc in discs) {
            val outer = max(0.5, disc.radius) + width / 2
            val inner = max(0.5, disc.radius) - width / 2
            val segments = circleSegments(outer)
            if (inner <= 0.0) {
                drawRingBand(disc.x, disc.y, 0.0, outer, segments, xf)
            } else {
                drawRingBand(disc.x, disc.y, inner, outer, segments, xf)
            }
        }
    }

    private fun drawRingBand(cx: Double, cy: Double, inner: Double, outer: Double, segments: Int, xf: TemperaXf) {
        for (i in 0 until segments) {
            val a0 = i.toDouble() / segments * PI * 2
            val a1 = (i + 1).toDouble() / segments * PI * 2
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val ix0 = cx + c0 * inner; val iy0 = cy + s0 * inner
            val ox0 = cx + c0 * outer; val oy0 = cy + s0 * outer
            val ix1 = cx + c1 * inner; val iy1 = cy + s1 * inner
            val ox1 = cx + c1 * outer; val oy1 = cy + s1 * outer
            // 两个三角形组成一段环带
            batch.vertex(xf.mapX(ix0, iy0).toFloat(), xf.mapY(ix0, iy0).toFloat(), 0f, 0f, -1f)
            batch.vertex(xf.mapX(ox0, oy0).toFloat(), xf.mapY(ox0, oy0).toFloat(), 0f, 0f, -1f)
            batch.vertex(xf.mapX(ox1, oy1).toFloat(), xf.mapY(ox1, oy1).toFloat(), 0f, 0f, -1f)
            batch.vertex(xf.mapX(ix0, iy0).toFloat(), xf.mapY(ix0, iy0).toFloat(), 0f, 0f, -1f)
            batch.vertex(xf.mapX(ox1, oy1).toFloat(), xf.mapY(ox1, oy1).toFloat(), 0f, 0f, -1f)
            batch.vertex(xf.mapX(ix1, iy1).toFloat(), xf.mapY(ix1, iy1).toFloat(), 0f, 0f, -1f)
        }
    }

    // ─── 线段/折线/描边 ────────────────────────────────────────────────────────

    private fun drawLines(
        lines: List<dev.folia.domain.lyrics.tempera.TemperaGeometry.HatchLine>,
        color: String,
        width: Double,
        alpha: Double,
        xf: TemperaXf,
        join: Boolean,
    ) {
        if (lines.isEmpty() || alpha <= 0.001) return
        val c = TemperaColors.rgbOpaque(color)
        val a = alpha.toFloat()
        batch.solid(c[0], c[1], c[2], a)
        for (line in lines) {
            strokeSegment(line.x1, line.y1, line.x2, line.y2, width, c[0], c[1], c[2], a, xf)
        }
    }

    private fun drawPolyline(points: DoubleArray, color: String, width: Double, alpha: Double, xf: TemperaXf) {
        if (points.size < 4 || alpha <= 0.001) return
        val c = TemperaColors.rgbOpaque(color)
        val a = alpha.toFloat()
        batch.solid(c[0], c[1], c[2], a)
        strokePath(points, width, c[0], c[1], c[2], a, xf, closed = false)
    }

    private fun strokePolygon(polygon: DoubleArray, color: String, width: Double, alpha: Double, closed: Boolean, xf: TemperaXf) {
        if (polygon.size < 4 || alpha <= 0.001) return
        val c = TemperaColors.rgbOpaque(color)
        val a = alpha.toFloat()
        batch.solid(c[0], c[1], c[2], a)
        strokePath(polygon, width, c[0], c[1], c[2], a, xf, closed)
    }

    private fun strokePath(
        points: DoubleArray,
        width: Double,
        r: Float, g: Float, b: Float, a: Float,
        xf: TemperaXf,
        closed: Boolean,
    ) {
        val count = points.size / 2
        val segments = if (closed) count else count - 1
        for (i in 0 until segments) {
            val j = (i + 1) % count
            strokeSegment(
                points[i * 2], points[i * 2 + 1],
                points[j * 2], points[j * 2 + 1],
                width, r, g, b, a, xf,
            )
        }
        // 折角用半径 width/2 的小圆补洞（细线宽度下与 miter/round 差异不可见）。
        val radius = width / 2
        if (radius > 0.3 && count >= 3 && width >= 1.0) {
            for (i in 0 until count) {
                val x = points[i * 2]
                val y = points[i * 2 + 1]
                val segs = 8
                val centerPx = xf.mapX(x, y).toFloat()
                val centerPy = xf.mapY(x, y).toFloat()
                var prevX = x + radius
                var prevY = y
                for (s in 1..segs) {
                    val angle = s.toDouble() / segs * PI * 2
                    val nx = x + cos(angle) * radius
                    val ny = y + sin(angle) * radius
                    batch.vertex(centerPx, centerPy, 0f, 0f, -1f)
                    batch.vertex(xf.mapX(prevX, prevY).toFloat(), xf.mapY(prevX, prevY).toFloat(), 0f, 0f, -1f)
                    batch.vertex(xf.mapX(nx, ny).toFloat(), xf.mapY(nx, ny).toFloat(), 0f, 0f, -1f)
                    prevX = nx; prevY = ny
                }
            }
        }
    }

    private fun strokeSegment(
        x0: Double, y0: Double, x1: Double, y1: Double,
        width: Double,
        r: Float, g: Float, b: Float, a: Float,
        xf: TemperaXf,
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val length = Math.hypot(dx, dy)
        if (length < 1e-6 || width <= 0.0) return
        val nx = -dy / length * width / 2
        val ny = dx / length * width / 2
        batch.solid(r, g, b, a)
        // 本地空间四角，保证非等比缩放时描边宽度跟随节点变换。
        val xs = doubleArrayOf(x0 - nx, x0 + nx, x1 + nx, x1 - nx)
        val ys = doubleArrayOf(y0 - ny, y0 + ny, y1 + ny, y1 - ny)
        emitTransformedQuad(xf, xs, ys)
    }

    // ─── 图片 ────────────────────────────────────────────────────────────────

    /**
     * 画一张位图/烘焙纹理：局部矩形为 `(-srcWidth/2..srcWidth/2, -srcHeight/2..srcHeight/2)`，
     * 以 [centerX],[centerY] 为中心，可镜像翻转（负 scaleX）与旋转。
     * UV (0,0) 对应纹理首行（Bitmap 顶部）。
     */
    fun drawImage(
        textureId: Int,
        srcWidth: Double,
        srcHeight: Double,
        centerX: Double,
        centerY: Double,
        rotation: Double,
        scaleX: Double,
        scaleY: Double,
        alpha: Float,
        parent: TemperaXf,
        /**
         * false：纹理首行（v=0）在顶部，对应 Bitmap / 文字图集上传；
         * true：FBO 渲染纹理顶部在 v=1（GL 底左原点），采样时翻转 v。
         */
        flipV: Boolean = false,
    ) {
        if (alpha <= 0.001f || srcWidth <= 0.0 || srcHeight <= 0.0) return
        val xf = parent.mul(
            TemperaXf.node(
                x = centerX,
                y = centerY,
                pivotX = 0.0,
                pivotY = 0.0,
                rotation = rotation,
                scaleX = scaleX,
                scaleY = scaleY,
            ),
        )
        val hw = srcWidth / 2.0
        val hh = srcHeight / 2.0
        val xs = doubleArrayOf(-hw, hw, hw, -hw)
        val ys = doubleArrayOf(-hh, -hh, hh, hh)
        val us = floatArrayOf(0f, 1f, 1f, 0f)
        val vs = if (flipV) {
            floatArrayOf(1f, 1f, 0f, 0f)
        } else {
            floatArrayOf(0f, 0f, 1f, 1f)
        }
        val px = DoubleArray(4)
        val py = DoubleArray(4)
        for (i in 0 until 4) {
            px[i] = xf.mapX(xs[i], ys[i])
            py[i] = xf.mapY(xs[i], ys[i])
        }
        batch.imageTexture(textureId, alpha)
        val order = intArrayOf(0, 1, 2, 0, 2, 3)
        for (index in order) {
            batch.vertex(px[index].toFloat(), py[index].toFloat(), us[index], vs[index], -1f)
        }
    }

    // ─── 文本 ────────────────────────────────────────────────────────────────

    /** 单行居中/旋转文字（字素、碎片、水印）。中心锚点 (x,y) 位于 [parent] 坐标。 */
    fun drawText(
        text: String,
        fontSize: Double,
        x: Double,
        y: Double,
        rotation: Double,
        scaleX: Double,
        scaleY: Double,
        colorRgb: FloatArray,
        alpha: Float,
        parent: TemperaXf,
        typeface: Typeface,
        atlas: TemperaGlyphAtlas,
    ) {
        if (text.isEmpty() || alpha <= 0.001) return
        val glyph = atlas.obtain(text, fontSize, typeface) { batch.flush() } ?: return
        if (glyph.widthLogical <= 0f || glyph.heightLogical <= 0f) return
        val xf = parent.mul(
            TemperaXf.node(x, y, 0.0, 0.0, rotation, scaleX, scaleY),
        )
        val halfW = glyph.widthLogical / 2.0
        val halfH = glyph.heightLogical / 2.0
        batch.glyphTexture(atlas.texture, colorRgb[0], colorRgb[1], colorRgb[2], alpha)
        // 图集位图 v0 在上方：左上/右上/右下/左下
        val xs = doubleArrayOf(-halfW, halfW, halfW, -halfW)
        val ys = doubleArrayOf(-halfH, -halfH, halfH, halfH)
        val u0 = glyph.u0; val u1 = glyph.u1; val v0 = glyph.v0; val v1 = glyph.v1
        val us = floatArrayOf(u0, u1, u1, u0)
        val vs = floatArrayOf(v0, v0, v1, v1)
        val px = DoubleArray(4)
        val py = DoubleArray(4)
        for (i in 0 until 4) {
            px[i] = xf.mapX(xs[i], ys[i])
            py[i] = xf.mapY(xs[i], ys[i])
        }
        val order = intArrayOf(0, 1, 2, 0, 2, 3)
        for (index in order) {
            batch.vertex(px[index].toFloat(), py[index].toFloat(), us[index], vs[index], -1f)
        }
    }

    /**
     * 多行居中文字块（片尾的曲名/副标题）：按 [lines] 逐行画，
     * 整块以 (centerX, centerY) 为锚点，行高 [lineHeight]，行内水平居中。
     */
    fun drawWrappedText(
        lines: List<String>,
        fontSize: Double,
        lineHeight: Double,
        centerX: Double,
        centerY: Double,
        colorRgb: FloatArray,
        alpha: Float,
        parent: TemperaXf,
        typeface: Typeface,
        atlas: TemperaGlyphAtlas,
    ) {
        if (lines.isEmpty() || alpha <= 0.001) return
        val blockHeight = lineHeight * lines.size
        lines.forEachIndexed { index, line ->
            if (line.isEmpty()) return@forEachIndexed
            val glyph = atlas.obtain(line, fontSize, typeface) { batch.flush() } ?: return@forEachIndexed
            val x = centerX
            val y = centerY - blockHeight / 2 + lineHeight * (index + 0.5)
            val halfW = glyph.widthLogical / 2.0
            val halfH = glyph.heightLogical / 2.0
            batch.glyphTexture(atlas.texture, colorRgb[0], colorRgb[1], colorRgb[2], alpha)
            val xs = doubleArrayOf(x - halfW, x + halfW, x + halfW, x - halfW)
            val ys = doubleArrayOf(y - halfH, y - halfH, y + halfH, y + halfH)
            val us = floatArrayOf(glyph.u0, glyph.u1, glyph.u1, glyph.u0)
            val vs = floatArrayOf(glyph.v0, glyph.v0, glyph.v1, glyph.v1)
            val px = DoubleArray(4)
            val py = DoubleArray(4)
            for (i in 0 until 4) {
                px[i] = parent.mapX(xs[i], ys[i])
                py[i] = parent.mapY(xs[i], ys[i])
            }
            val order = intArrayOf(0, 1, 2, 0, 2, 3)
            for (i in order) {
                batch.vertex(px[i].toFloat(), py[i].toFloat(), us[i], vs[i], -1f)
            }
        }
    }

    // ─── 辅助 ────────────────────────────────────────────────────────────────

    private fun buildStops(gradient: TemperaGradient, color: String): FloatArray {
        val key = gradient.colors.joinToString(",") + "|" + color
        gradientCache[key]?.let { return it }
        val result = FloatArray(16)
        val c = TemperaColors.parse(color)
        val count = gradient.colors.size
        for (i in 0 until 4) {
            val stopColor = gradient.colors[min(i, count - 1)]
            val s = TemperaColors.parse(stopColor)
            // mixColors(stop, color, 0.5)：逐通道加权平均后四舍五入，alpha 恒 1。
            val r = ((s[0] * 255.0 + c[0] * 255.0) / 2.0).roundToInt().coerceIn(0, 255) / 255f
            val g = ((s[1] * 255.0 + c[1] * 255.0) / 2.0).roundToInt().coerceIn(0, 255) / 255f
            val b = ((s[2] * 255.0 + c[2] * 255.0) / 2.0).roundToInt().coerceIn(0, 255) / 255f
            result[i * 4] = r
            result[i * 4 + 1] = g
            result[i * 4 + 2] = b
            result[i * 4 + 3] = 1f
        }
        if (gradientCache.size > 512) gradientCache.clear()
        gradientCache[key] = result
        return result
    }

    private fun gradientT(gradient: TemperaGradient, x: Double, y: Double, bounds: DoubleArray): Float {
        val width = bounds[2] - bounds[0]
        val height = bounds[3] - bounds[1]
        val ux = if (width > 1e-9) (x - bounds[0]) / width else 0.0
        val uy = if (height > 1e-9) (y - bounds[1]) / height else 0.0
        val dx = cos(gradient.angle)
        val dy = sin(gradient.angle)
        val sx = 0.5 - dx * 0.5
        val sy = 0.5 - dy * 0.5
        return ((ux - sx) * dx + (uy - sy) * dy).toFloat()
    }

    private fun boundsOf(polygon: DoubleArray): DoubleArray {
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var index = 0
        while (index < polygon.size - 1) {
            val x = polygon[index]
            val y = polygon[index + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            index += 2
        }
        return doubleArrayOf(minX, minY, maxX, maxY)
    }

    /** 凸多边形判定（允许共线），用于跳过模板 pass。 */
    private fun isConvex(polygon: DoubleArray): Boolean {
        val count = polygon.size / 2
        if (count < 3) return false
        var sign = 0
        for (i in 0 until count) {
            val j = (i + 1) % count
            val k = (i + 2) % count
            val cross = (polygon[j * 2] - polygon[i * 2]) * (polygon[k * 2 + 1] - polygon[j * 2 + 1]) -
                (polygon[j * 2 + 1] - polygon[i * 2 + 1]) * (polygon[k * 2] - polygon[j * 2])
            if (abs(cross) > 1e-9) {
                val current = if (cross > 0) 1 else -1
                if (sign == 0) sign = current else if (sign != current) return false
            }
        }
        return sign != 0
    }

}

/** 让调用处少写一层类型限定。 */
typealias TemperaGeometryDisc = dev.folia.domain.lyrics.tempera.TemperaGeometry.Disc
