package dev.folia.domain.lyrics.tempera

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 纯种子驱动的几何生成器（上游 `temperaHatch.ts` + `temperaCurves.ts`）。
 * 不依赖任何渲染库与随机数状态，只产出扁平数组/数据类。
 */
object TemperaGeometry {

    private const val TAU = Math.PI * 2
    private const val MAX_HATCH_LINES = 320

    data class HatchSpec(val angle: Double, val spacing: Double, val width: Double)

    data class HatchLine(val x1: Double, val y1: Double, val x2: Double, val y2: Double)

    data class DecorMark(val x: Double, val y: Double, val size: Double, val rotation: Double)

    data class Disc(val x: Double, val y: Double, val radius: Double)

    // ─── temperaHatch.ts ────────────────────────────────────────

    fun buildHatchSpec(seed: Long, salt: Int, scale: Double = 1.0): HatchSpec {
        val angleIndex = floor(TemperaRandom.hash01(seed, 1, salt.toLong()) * 4).toInt()
        val angle = doubleArrayOf(-Math.PI / 4, Math.PI / 4, -Math.PI / 3, Math.PI / 6)
            .getOrElse(angleIndex) { Math.PI / 4 }
        val density = floor(TemperaRandom.hash01(seed, 2, salt.toLong()) * 3).toInt()
        val spacing = doubleArrayOf(9.0, 13.0, 18.0).getOrElse(density) { 13.0 } * scale
        val width = max(0.8, spacing * (0.16 + TemperaRandom.hash01(seed, 3, salt.toLong()) * 0.14))
        return HatchSpec(angle, spacing, width)
    }

    fun rectPolygon(x: Double, y: Double, width: Double, height: Double): DoubleArray = doubleArrayOf(
        x, y,
        x + width, y,
        x + width, y + height,
        x, y + height,
    )

    fun circlePolygon(cx: Double, cy: Double, radius: Double, segments: Int = 28): DoubleArray {
        val count = max(6, segments)
        val points = DoubleArray(count * 2)
        for (index in 0 until count) {
            val angle = (index.toDouble() / count) * TAU
            points[index * 2] = cx + cos(angle) * radius
            points[index * 2 + 1] = cy + sin(angle) * radius
        }
        return points
    }

    fun diamondPolygon(cx: Double, cy: Double, rx: Double, ry: Double): DoubleArray = doubleArrayOf(
        cx, cy - ry,
        cx + rx, cy,
        cx, cy + ry,
        cx - rx, cy,
    )

    private fun clipToConvex(
        polygon: DoubleArray,
        ax: Double,
        ay: Double,
        dx: Double,
        dy: Double,
        span: Double,
    ): HatchLine? {
        val count = polygon.size / 2
        var cx = 0.0
        var cy = 0.0
        for (index in 0 until count) {
            cx += polygon[index * 2]
            cy += polygon[index * 2 + 1]
        }
        cx /= count
        cy /= count

        var tMin = -span
        var tMax = span
        for (index in 0 until count) {
            val x0 = polygon[index * 2]
            val y0 = polygon[index * 2 + 1]
            val x1 = polygon[((index + 1) % count) * 2]
            val y1 = polygon[((index + 1) % count) * 2 + 1]
            var nx = y1 - y0
            var ny = -(x1 - x0)
            // 用多边形质心把法线推到外侧。
            if (nx * (cx - x0) + ny * (cy - y0) > 0) {
                nx = -nx
                ny = -ny
            }
            val denominator = nx * dx + ny * dy
            val numerator = nx * (ax - x0) + ny * (ay - y0)
            if (abs(denominator) < 1e-9) {
                if (numerator > 0) return null
                continue
            }
            val t = -numerator / denominator
            if (denominator > 0) tMax = min(tMax, t) else tMin = max(tMin, t)
            if (tMin > tMax) return null
        }
        if (tMax - tMin < 0.5) return null
        return HatchLine(ax + dx * tMin, ay + dy * tMin, ax + dx * tMax, ay + dy * tMax)
    }

    /** 用平行线填满凸多边形；[coverage] 0..1 修剪两端（入场时从中心张开）。 */
    fun buildHatchLines(
        polygon: DoubleArray,
        spec: HatchSpec,
        coverage: Double = 1.0,
    ): List<HatchLine> {
        if (polygon.size < 6 || spec.spacing <= 0) return emptyList()
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        var index = 0
        while (index < polygon.size) {
            xs += polygon[index]
            ys += polygon[index + 1]
            index += 2
        }
        val minX = xs.min()
        val maxX = xs.max()
        val minY = ys.min()
        val maxY = ys.max()
        val centerX = (minX + maxX) / 2
        val centerY = (minY + maxY) / 2
        val diagonal = hypot(maxX - minX, maxY - minY)
        if (diagonal <= 0) return emptyList()

        val dx = cos(spec.angle)
        val dy = sin(spec.angle)
        // 垂直于笔画方向步进，扫满整个对角跨度。
        val px = -dy
        val py = dx
        val steps = min(MAX_HATCH_LINES / 2.0, ceil(diagonal / (spec.spacing * 2)) + 2).toInt()
        val clampedCoverage = min(1.0, max(0.0, coverage))
        val lines = ArrayList<HatchLine>()
        for (step in -steps..steps) {
            val offset = step * spec.spacing
            val clipped = clipToConvex(
                polygon,
                centerX + px * offset,
                centerY + py * offset,
                dx,
                dy,
                diagonal,
            ) ?: continue
            if (clampedCoverage >= 1) {
                lines += clipped
                continue
            }
            val midX = (clipped.x1 + clipped.x2) / 2
            val midY = (clipped.y1 + clipped.y2) / 2
            lines += HatchLine(
                midX + (clipped.x1 - midX) * clampedCoverage,
                midY + (clipped.y1 - midY) * clampedCoverage,
                midX + (clipped.x2 - midX) * clampedCoverage,
                midY + (clipped.y2 - midY) * clampedCoverage,
            )
        }
        return lines
    }

    fun buildScribblePath(
        seed: Long,
        salt: Int,
        cx: Double,
        cy: Double,
        radius: Double,
        turns: Int = 2,
    ): DoubleArray {
        val perTurn = 13
        val total = max(perTurn, perTurn * max(1, turns))
        val points = ArrayList<Double>(total * 2 + 2)
        for (index in 0..total) {
            val progress = index.toDouble() / total
            val angle = progress * TAU * max(1, turns)
            val jitterR = (TemperaRandom.hash01(seed, index, salt.toLong()) - 0.5) * radius * 0.26
            val jitterA = (TemperaRandom.hash01(seed, index, (salt + 7).toLong()) - 0.5) * 0.22
            val currentRadius = radius * (0.52 + 0.48 * progress) + jitterR
            points += cx + cos(angle + jitterA) * currentRadius
            points += cy + sin(angle + jitterA) * currentRadius * 0.82
        }
        return points.toDoubleArray()
    }

    fun buildWavyPath(
        seed: Long,
        salt: Int,
        x0: Double,
        x1: Double,
        y: Double,
        amplitude: Double,
        steps: Int = 24,
    ): DoubleArray {
        val safeSteps = max(2, steps)
        val points = ArrayList<Double>((safeSteps + 1) * 2)
        for (index in 0..safeSteps) {
            val progress = index.toDouble() / safeSteps
            val wave = sin(progress * TAU * 1.5 + TemperaRandom.hash01(seed, 0, salt.toLong()) * TAU)
            val jitter = (TemperaRandom.hash01(seed, index, salt.toLong()) - 0.5) * amplitude * 0.5
            points += x0 + (x1 - x0) * progress
            points += y + wave * amplitude + jitter
        }
        return points.toDoubleArray()
    }

    private fun buildMarkRow(
        seed: Long,
        salt: Int,
        x: Double,
        y: Double,
        count: Int,
        spacing: Double,
        size: Double,
        angle: Double,
    ): List<DecorMark> {
        val total = max(0, count)
        val dx = cos(angle)
        val dy = sin(angle)
        return List(total) { index ->
            val jitter = (TemperaRandom.hash01(seed, index, salt.toLong()) - 0.5) * spacing * 0.16
            val distance = index * spacing + jitter
            DecorMark(
                x = x + dx * distance,
                y = y + dy * distance,
                size = size * (0.82 + TemperaRandom.hash01(seed, index, (salt + 3).toLong()) * 0.36),
                rotation = (TemperaRandom.hash01(seed, index, (salt + 11).toLong()) - 0.5) * 0.3,
            )
        }
    }

    fun buildCrossRow(
        seed: Long,
        salt: Int,
        x: Double,
        y: Double,
        count: Int,
        spacing: Double,
        size: Double = 9.0,
        angle: Double = 0.0,
    ): List<DecorMark> = buildMarkRow(seed, salt, x, y, count, spacing, size, angle)

    fun buildDotRow(
        seed: Long,
        salt: Int,
        x: Double,
        y: Double,
        count: Int,
        spacing: Double,
        size: Double = 4.0,
        angle: Double = Math.PI / 2,
    ): List<DecorMark> = buildMarkRow(seed, salt, x, y, count, spacing, size, angle)

    /** 整张场景背后那层极淡纸面网点的等距点阵。 */
    fun buildDotGrid(width: Double, height: Double, spacing: Double, size: Double = 1.6): List<DecorMark> {
        if (spacing <= 0 || width <= 0 || height <= 0) return emptyList()
        val columns = min(200, ceil(width / spacing).toInt() + 1)
        val rows = min(200, ceil(height / spacing).toInt() + 1)
        val marks = ArrayList<DecorMark>(rows * columns)
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                // 隔行错开半格，点阵读起来是网点而不是网格。
                marks += DecorMark(
                    x = column * spacing + (if (row % 2 == 0) 0.0 else spacing / 2),
                    y = row * spacing,
                    size = size,
                    rotation = 0.0,
                )
            }
        }
        return marks
    }

    /** 一至三条浅浅穿过视口两端的引导线。 */
    fun buildCrossingLines(
        seed: Long,
        salt: Int,
        width: Double,
        height: Double,
        count: Int,
    ): List<HatchLine> {
        val total = min(3, max(0, count))
        return List(total) { index ->
            val anchorY = height * (0.18 + TemperaRandom.hash01(seed, index, salt.toLong()) * 0.64)
            val sign = if (TemperaRandom.hash01(seed, index, (salt + 5).toLong()) > 0.5) 1.0 else -1.0
            val angle = sign * (0.07 + TemperaRandom.hash01(seed, index, (salt + 9).toLong()) * 0.11)
            // 伸出两端很远：线层跟着构图滑动，停在画框上会明显脱节。
            val reach = width * 0.9
            HatchLine(
                x1 = -width * 0.3,
                y1 = anchorY - tan(angle) * reach,
                x2 = width * 1.3,
                y2 = anchorY + tan(angle) * reach,
            )
        }
    }

    // ─── temperaCurves.ts ───────────────────────────────────────

    /** 凸多边形：圆角贴纸板。 */
    fun roundedRectPolygon(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        radius: Double,
        cornerSegments: Int = 6,
    ): DoubleArray {
        val limit = max(0.0, min(radius, min(width, height) / 2))
        val steps = max(1, cornerSegments)
        val corners = arrayOf(
            doubleArrayOf(x + width - limit, y + limit, -Math.PI / 2),
            doubleArrayOf(x + width - limit, y + height - limit, 0.0),
            doubleArrayOf(x + limit, y + height - limit, Math.PI / 2),
            doubleArrayOf(x + limit, y + limit, Math.PI),
        )
        val points = ArrayList<Double>()
        for (corner in corners) {
            val ccx = corner[0]
            val ccy = corner[1]
            val start = corner[2]
            for (step in 0..steps) {
                val angle = start + (step.toDouble() / steps) * (Math.PI / 2)
                points += ccx + cos(angle) * limit
                points += ccy + sin(angle) * limit
            }
        }
        return points.toDoubleArray()
    }

    /** 凸多边形：椭圆。 */
    fun ellipsePolygon(cx: Double, cy: Double, rx: Double, ry: Double, segments: Int = 32): DoubleArray {
        val count = max(8, segments)
        val points = DoubleArray(count * 2)
        for (index in 0 until count) {
            val angle = (index.toDouble() / count) * TAU
            points[index * 2] = cx + cos(angle) * rx
            points[index * 2 + 1] = cy + sin(angle) * ry
        }
        return points
    }

    fun rotatePolygon(polygon: DoubleArray, cx: Double, cy: Double, angle: Double): DoubleArray {
        val c = cos(angle)
        val s = sin(angle)
        val points = DoubleArray(polygon.size)
        var index = 0
        while (index < polygon.size) {
            val dx = polygon[index] - cx
            val dy = polygon[index + 1] - cy
            points[index] = cx + dx * c - dy * s
            points[index + 1] = cy + dx * s + dy * c
            index += 2
        }
        return points
    }

    fun lobedPolygon(
        cx: Double,
        cy: Double,
        rx: Double,
        ry: Double,
        lobes: Int,
        amplitude: Double,
        segments: Int = 96,
    ): DoubleArray {
        val count = max(24, segments)
        val petals = max(1, lobes)
        val swell = max(0.0, amplitude)
        val points = DoubleArray(count * 2)
        for (index in 0 until count) {
            val angle = (index.toDouble() / count) * TAU
            val scale = (1 + cos(angle * petals) * swell) / (1 + swell)
            points[index * 2] = cx + cos(angle) * rx * scale
            points[index * 2 + 1] = cy + sin(angle) * ry * scale
        }
        return points
    }

    fun scallopBandPolygon(
        x0: Double,
        x1: Double,
        flatY: Double,
        baseY: Double,
        bumps: Int,
        segmentsPerBump: Int = 10,
    ): DoubleArray {
        val count = max(1, bumps)
        val steps = max(3, segmentsPerBump)
        val span = (x1 - x0) / count
        val radius = abs(span) / 2
        val direction = if (baseY >= flatY) 1.0 else -1.0
        val points = ArrayList<Double>()
        points += x0
        points += flatY
        points += x1
        points += flatY
        // 从右往左绕，半圆凸起顺着平边接成一条闭合路径。
        for (bump in count - 1 downTo 0) {
            val cx = x0 + span * (bump + 0.5)
            for (step in 0..steps) {
                val angle = (step.toDouble() / steps) * Math.PI
                points += cx + cos(angle) * (span / 2)
                points += baseY + direction * sin(angle) * radius
            }
        }
        return points.toDoubleArray()
    }

    fun heartPolygon(cx: Double, cy: Double, rx: Double, ry: Double, segments: Int = 64): DoubleArray {
        val count = max(16, segments)
        val raw = DoubleArray(count * 2)
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (index in 0 until count) {
            val t = (index.toDouble() / count) * TAU
            val x = sin(t) * sin(t) * sin(t) * 16
            // 取负：曲线按数学 y 向上写，构图在屏幕 y 向下空间里画。
            val y = -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t))
            raw[index * 2] = x
            raw[index * 2 + 1] = y
            minX = min(minX, x)
            maxX = max(maxX, x)
            minY = min(minY, y)
            maxY = max(maxY, y)
        }
        val halfWidth = max(1e-6, (maxX - minX) / 2)
        val halfHeight = max(1e-6, (maxY - minY) / 2)
        val midX = (minX + maxX) / 2
        val midY = (minY + maxY) / 2
        val points = DoubleArray(count * 2)
        for (index in 0 until count) {
            points[index * 2] = cx + ((raw[index * 2] - midX) / halfWidth) * rx
            points[index * 2 + 1] = cy + ((raw[index * 2 + 1] - midY) / halfHeight) * ry
        }
        return points
    }

    fun annularSectorPolygon(
        cx: Double,
        cy: Double,
        innerRadius: Double,
        outerRadius: Double,
        startAngle: Double,
        endAngle: Double,
        segments: Int = 10,
    ): DoubleArray {
        val steps = max(2, segments)
        val points = ArrayList<Double>((steps + 1) * 4)
        for (step in 0..steps) {
            val angle = startAngle + ((endAngle - startAngle) * step) / steps
            points += cx + cos(angle) * outerRadius
            points += cy + sin(angle) * outerRadius
        }
        for (step in steps downTo 0) {
            val angle = startAngle + ((endAngle - startAngle) * step) / steps
            points += cx + cos(angle) * innerRadius
            points += cy + sin(angle) * innerRadius
        }
        return points.toDoubleArray()
    }

    fun starPolygon(
        cx: Double,
        cy: Double,
        outerRadius: Double,
        innerRadius: Double,
        pointsCount: Int,
        rotation: Double = 0.0,
    ): DoubleArray {
        val tips = max(3, pointsCount)
        val polygon = DoubleArray(tips * 4)
        for (index in 0 until tips * 2) {
            val radius = if (index % 2 == 0) outerRadius else innerRadius
            val angle = rotation - Math.PI / 2 + (index.toDouble() / (tips * 2)) * TAU
            polygon[index * 2] = cx + cos(angle) * radius
            polygon[index * 2 + 1] = cy + sin(angle) * radius
        }
        return polygon
    }

    fun arcRibbonPolygon(
        x0: Double,
        x1: Double,
        y: Double,
        thickness: Double,
        sag: Double,
        steps: Int = 28,
    ): DoubleArray {
        val count = max(4, steps)
        val half = thickness / 2
        val top = ArrayList<Double>()
        val bottom = ArrayList<Double>()
        for (index in 0..count) {
            val progress = index.toDouble() / count
            val x = x0 + (x1 - x0) * progress
            val centre = y + sin(progress * Math.PI) * sag
            top += x
            top += centre - half
            bottom += x
            bottom += centre + half
        }
        val points = ArrayList<Double>(top)
        var index = bottom.size - 2
        while (index >= 0) {
            points += bottom[index]
            points += bottom[index + 1]
            index -= 2
        }
        return points.toDoubleArray()
    }

    fun buildDiscField(
        seed: Long,
        salt: Int,
        width: Double,
        height: Double,
        count: Int,
        radius: Double,
    ): List<Disc> {
        val total = max(0, count)
        if (total == 0 || width <= 0 || height <= 0) return emptyList()
        val columns = max(1, sqrt(total * (width / height)).roundToInt())
        val rows = max(1, ceil(total.toDouble() / columns).toInt())
        val cellWidth = width / columns
        val cellHeight = height / rows
        return List(total) { index ->
            val column = index % columns
            val row = index / columns
            Disc(
                x = cellWidth * (column + 0.15 + TemperaRandom.hash01(seed, index, salt.toLong()) * 0.7),
                y = cellHeight * (row + 0.15 + TemperaRandom.hash01(seed, index, (salt + 3).toLong()) * 0.7),
                radius = radius * (0.55 + TemperaRandom.hash01(seed, index, (salt + 7).toLong()) * 0.75),
            )
        }
    }
}
