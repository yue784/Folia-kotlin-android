package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 倾斜几何与倾斜时的相机让位、排开口，逐行移植 major：
 * - `src/library/suites/bravais/bravaisFrame.ts`（posterSafeArea / rotateAround / reanchorLift / tiltPivotX /
 *   liftForPivotShift / tiltEdgeRoom / seamPlanEdge / seamTiltInsets / getTiltReach / wallHintSpan / wallHintRowSpan）
 * - `src/library/suites/bravais/bravaisTiltReveal.ts`
 * - `src/components/wall/seamPlan.ts`（blockSeamPlan / blockSeamPlanY / planPosterOpening）
 *
 * 角度单位是度；屏幕 / 世界距离单位是 dp（与 [BravaisFrame] 同一口径）。
 */
object BravaisTiltGeometry {
    /** 海报倾斜安全边距（屏幕 px，major `SAFE_MARGIN_PX` = 14，dp 口径约 5）。 */
    const val SAFE_MARGIN = 5f

    /** 倾斜让位迭代次数与容差（`ITERATIONS = 8`、`TOLERANCE_PX = 0.5`）。 */
    const val REVEAL_ITERATIONS = 8
    const val REVEAL_TOLERANCE = 0.5f

    /** 选块边界时「离基线距离」相对「相机移动」的权重（`SEAM_LINE_DISTANCE_WEIGHT = 0.15`）。 */
    const val SEAM_LINE_DISTANCE_WEIGHT = 0.15f

    data class Point(val x: Float, val y: Float)

    /** 屏幕上的一点绕支点转 deg 度（与 CSS rotate 同向：y 轴朝下，正 = 顺时针）。 */
    fun rotateAround(x: Float, y: Float, pivotX: Float, pivotY: Float, deg: Float): Point {
        val radians = deg * Math.PI / 180.0
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        val dx = x - pivotX
        val dy = y - pivotY
        return Point(pivotX + dx * c - dy * s, pivotY + dx * s + dy * c)
    }

    data class PosterSafeArea(val scale: Float, val offsetY: Float)

    /**
     * 海报跟着整层倾斜时，内容按这个比例缩小、上下挪 offsetY，让四个角都落在屏幕里（留 SAFE_MARGIN）。
     * 算的是海报落定的样子（缝的左缘贴着视口边、绕右缘半高转），与此刻的平移无关；不倾斜时是 1 / 0。
     */
    fun posterSafeArea(width: Float, height: Float, deg: Float): PosterSafeArea {
        if (abs(deg) < 0.01f || width <= 0f || height <= 0f) return PosterSafeArea(1f, 0f)
        val radians = deg * Math.PI / 180.0
        val c = cos(radians)
        val s = sin(radians)
        val half = height / 2.0

        fun rangeFor(scale: Float): Pair<Double, Double> {
            var low = Double.NEGATIVE_INFINITY
            var high = Double.POSITIVE_INFINITY
            fun bound(coefficient: Double, constant: Double, minValue: Double, maxValue: Double) {
                if (abs(coefficient) < 1e-9) {
                    if (constant < minValue || constant > maxValue) low = Double.POSITIVE_INFINITY
                    return
                }
                val a = (minValue - constant) / coefficient
                val b = (maxValue - constant) / coefficient
                low = max(low, min(a, b))
                high = min(high, max(a, b))
            }
            for (rx in doubleArrayOf(-scale * width.toDouble(), 0.0)) {
                for (extra in doubleArrayOf(0.0, scale * height.toDouble())) {
                    val base = extra - half
                    bound(-s, width + rx * c - base * s, SAFE_MARGIN.toDouble(), Double.POSITIVE_INFINITY)
                    bound(c, half + rx * s + base * c, SAFE_MARGIN.toDouble(), (height - SAFE_MARGIN).toDouble())
                }
            }
            return low to high
        }

        var lo = 0.5
        var hi = 1.0
        val full = rangeFor(1f)
        if (full.first <= full.second) {
            lo = 1.0
        } else {
            for (step in 0 until 24) {
                val mid = (lo + hi) / 2.0
                val range = rangeFor(mid.toFloat())
                if (range.first <= range.second) lo = mid else hi = mid
            }
        }
        val range = rangeFor(lo.toFloat())
        val centred = (1.0 - lo) * height / 2.0
        val offsetY = if (range.first.isFinite()) {
            min(max(centred, range.first), range.second)
        } else {
            centred
        }
        return PosterSafeArea(lo.toFloat(), offsetY.toFloat())
    }

    /** 倾斜的支点此刻在屏幕上的 x（缝的右缘）；没倾斜、没有竖的缝时是 null。 */
    fun tiltPivotX(
        center: BravaisWorldPoint,
        anchorX: Float?,
        anchorY: Float?,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        openWidth: Float,
        contentWidth: Float,
        tiltDeg: Float,
        poster: Boolean = false,
        liftY: Float = 0f,
    ): Float? {
        if (abs(tiltDeg) < 0.001f || anchorX == null || anchorY != null) return null
        val frame = BravaisFrameGeometry.compute(
            center = center,
            anchorX = anchorX,
            anchorY = anchorY,
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            scale = scale,
            openWidth = openWidth,
            contentWidth = contentWidth,
            poster = poster,
            liftY = liftY,
        )
        return frame.tiltPivotX
    }

    /** 支点横着挪了 shift（屏幕 px）时两半墙要垫的那一段。 */
    fun liftForPivotShift(shift: Float, deg: Float): Float =
        shift * sin(deg * Math.PI / 180.0).toFloat()

    /**
     * 倾斜着把缝的锚点换到 nextAnchorX（相机不动）时，两半墙要垫的那一段（computeBravaisFrame 的 liftY）：
     * 支点跟着缝，锚点一换支点横着挪了 Δ，整面墙随之平移 (I − R)·(Δ, 0)：顺着纸的竖向是 −Δ·sin。
     * 垫上 Δ·sin 墙就留在原地，再由调用方补间到 0（reanchorLift）。没倾斜、没有竖的缝时是 0。
     */
    fun reanchorLift(
        center: BravaisWorldPoint,
        anchorX: Float?,
        anchorY: Float?,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        openWidth: Float,
        contentWidth: Float,
        tiltDeg: Float,
        nextAnchorX: Float?,
        poster: Boolean = false,
    ): Float {
        val before = tiltPivotX(center, anchorX, anchorY, viewWidth, viewHeight, scale, openWidth, contentWidth, tiltDeg, poster)
        val after = tiltPivotX(center, nextAnchorX, anchorY, viewWidth, viewHeight, scale, openWidth, contentWidth, tiltDeg, poster)
        return if (before == null || after == null) 0f else liftForPivotShift(after - before, tiltDeg)
    }

    /** 倾斜的缝（不是海报）离视口左右边要多留的距离（屏幕 px）。 */
    fun tiltEdgeRoom(viewHeight: Float, deg: Float): Float =
        if (abs(deg) < 0.001f) 0f else (viewHeight / 2f) * abs(sin(deg * Math.PI / 180.0).toFloat())

    /**
     * 排一道 openWidth 宽的缝时离视口左右边留多少：平常的边距，倾斜着再加 tiltEdgeRoom。
     * 视口窄到放不下「开口 + 两边都多留」时不多留，回到平常的边距。
     */
    fun seamPlanEdge(viewWidth: Float, viewHeight: Float, openWidth: Float, tiltDeg: Float, edge: Float): Float {
        val room = tiltEdgeRoom(viewHeight, tiltDeg)
        return if (viewWidth >= openWidth + 2f * (edge + room)) edge + room else edge
    }

    data class TiltInsets(val top: Float, val bottom: Float)

    /**
     * 倾斜的缝（信息条、书脊、首页窄缝）里内容上下各要缩进多少（屏幕 px）：缝绕右缘、视口半高转过去之后，
     * 内容那一列的四个角仍落在视口的上下缘之内。随角度连续变化（0° 时是 0）。
     */
    fun seamTiltInsets(width: Float, height: Float, deg: Float): TiltInsets {
        if (abs(deg) < 0.001f || width <= 0f || height <= 0f) return TiltInsets(0f, 0f)
        val radians = deg * Math.PI / 180.0
        val c = cos(radians)
        val s = sin(radians)
        val half = height / 2.0
        val lift = min(0.0, -width * s)
        val drop = max(0.0, -width * s)
        return TiltInsets(
            top = max(0.0, half - (half + lift) / c).toFloat(),
            bottom = max(0.0, half - (half - drop) / c).toFloat(),
        )
    }

    data class TiltReach(val left: Float, val right: Float, val top: Float, val bottom: Float)

    /**
     * 倾斜时视口在「没倾斜的屏幕坐标」里的外接框，相对 [0, 宽] × [0, 高] 各边挪了多少
     * （px，往外为正、往里为负）：视口四个角按倾斜反转回去。
     */
    fun getTiltReach(viewWidth: Float, viewHeight: Float, pivotX: Float, pivotY: Float, deg: Float): TiltReach {
        if (abs(deg) < 0.001f) return TiltReach(0f, 0f, 0f, 0f)
        val corners = listOf(
            rotateAround(0f, 0f, pivotX, pivotY, -deg),
            rotateAround(viewWidth, 0f, pivotX, pivotY, -deg),
            rotateAround(0f, viewHeight, pivotX, pivotY, -deg),
            rotateAround(viewWidth, viewHeight, pivotX, pivotY, -deg),
        )
        val minX = corners.minOf { it.x }
        val maxX = corners.maxOf { it.x }
        val minY = corners.minOf { it.y }
        val maxY = corners.maxOf { it.y }
        return TiltReach(
            left = -minX,
            right = maxX - viewWidth,
            top = -minY,
            bottom = maxY - viewHeight,
        )
    }

    /** 空墙说明（BravaisWallHint）占的横向区间：缝两侧较宽的一边，一样宽时取右边；缝不在屏上时整个视口。 */
    fun wallHintSpan(frame: BravaisFrame, viewWidth: Float): Pair<Float, Float> {
        if (!frame.seamVisible || frame.axis != BravaisSeamAxis.X) return 0f to viewWidth
        val seamLeft = min(viewWidth, max(0f, frame.seamLeft))
        val seamRight = min(viewWidth, max(0f, frame.seamLeft + frame.seamWidth))
        val rightRoom = viewWidth - seamRight
        return if (rightRoom >= seamLeft) seamRight to rightRoom else 0f to seamLeft
    }

    /** 空墙说明占的纵向区间：横向的缝上下较高的一边（一样高时取下边）；竖缝或缝不在屏上时整个视口高。 */
    fun wallHintRowSpan(frame: BravaisFrame, viewHeight: Float): Pair<Float, Float> {
        if (!frame.seamVisible || frame.axis != BravaisSeamAxis.Y) return 0f to viewHeight
        val seamTop = min(viewHeight, max(0f, frame.seamTop))
        val seamBottom = min(viewHeight, max(0f, frame.seamTop + frame.seamHeight))
        val below = viewHeight - seamBottom
        return if (below >= seamTop) seamBottom to below else 0f to seamTop
    }

    // —— 倾斜时的相机让位（bravaisTiltReveal.ts）——

    data class Rect(val x: Float, val y: Float, val width: Float, val height: Float)

    data class Box(val left: Float, val right: Float, val top: Float, val bottom: Float)

    data class RevealInput(
        val rect: Rect,
        /** 此刻的帧输入（含视图中心、锚点、开口、倾斜）；只换 center 重算。 */
        val center: BravaisWorldPoint,
        val anchorX: Float?,
        val anchorY: Float?,
        val viewWidth: Float,
        val viewHeight: Float,
        val scale: Float,
        val openWidth: Float,
        val contentWidth: Float,
        val edge: Float = BravaisFrameGeometry.SEAM_EDGE_MARGIN,
        val poster: Boolean = false,
        val tiltDeg: Float = 0f,
        val liftY: Float = 0f,
        /** 缝张开后的宽度（屏幕 px；开口补间中按张开后的算）。 */
        val seamWidth: Float,
        /** 磁贴四周留的屏幕边距。 */
        val pad: Float,
        /** 磁贴底边要高过的距离（播放条安全区）。 */
        val bottomInset: Float,
    )

    /** 世界矩形按此刻的帧画到屏幕上（含两半墙的让位与倾斜）后的外接框。 */
    fun tiltedScreenBox(rect: Rect, input: RevealInput, center: BravaisWorldPoint = input.center): Box {
        val drawn = BravaisFrameGeometry.compute(
            center = center,
            anchorX = input.anchorX,
            anchorY = input.anchorY,
            viewWidth = input.viewWidth,
            viewHeight = input.viewHeight,
            scale = input.scale,
            openWidth = input.openWidth,
            contentWidth = input.contentWidth,
            edge = input.edge,
            poster = input.poster,
            liftY = input.liftY,
        )
        val half = if (input.anchorX != null && rect.x + rect.width / 2f < input.anchorX) drawn.first else drawn.second
        val xs = FloatArray(4)
        val ys = FloatArray(4)
        val corners = listOf(
            rect.x to rect.y,
            rect.x + rect.width to rect.y,
            rect.x to rect.y + rect.height,
            rect.x + rect.width to rect.y + rect.height,
        )
        corners.forEachIndexed { index, (x, y) ->
            val corner = rotateAround(
                x * drawn.scale + half.x,
                y * drawn.scale + half.y,
                drawn.tiltPivotX,
                drawn.tiltPivotY,
                input.tiltDeg,
            )
            xs[index] = corner.x
            ys[index] = corner.y
        }
        return Box(xs.min(), xs.max(), ys.min(), ys.max())
    }

    /** 外接框要挪多少才落进 [low, high]；比区间还大时居中。 */
    fun shiftInto(start: Float, end: Float, low: Float, high: Float): Float {
        if (end - start > high - low) return (low + high) / 2f - (start + end) / 2f
        if (start < low) return low - start
        if (end > high) return high - end
        return 0f
    }

    private data class SolveResult(val center: BravaisWorldPoint, val fits: Boolean)

    private fun solve(input: RevealInput, center: BravaisWorldPoint, lockX: Boolean): SolveResult {
        val cosValue = cos(input.tiltDeg * Math.PI / 180.0).toFloat()
        var current = center
        var fits = false
        for (step in 0 until REVEAL_ITERATIONS) {
            val box = tiltedScreenBox(input.rect, input, current)
            val neededX = shiftInto(box.left, box.right, input.pad, input.viewWidth - input.pad)
            val shiftX = if (lockX) 0f else neededX
            val shiftY = shiftInto(box.top, box.bottom, input.pad, input.viewHeight - input.bottomInset)
            fits = abs(neededX) < REVEAL_TOLERANCE && abs(shiftY) < REVEAL_TOLERANCE
            if (abs(shiftX) < REVEAL_TOLERANCE && abs(shiftY) < REVEAL_TOLERANCE) break
            current = BravaisWorldPoint(
                x = current.x - shiftX / input.scale,
                y = current.y - shiftY / (input.scale * max(cosValue, 0.1f)),
            )
        }
        return SolveResult(current, fits)
    }

    /**
     * 整层倾斜着时让 rect 完整可见的视图中心，从 input.center 出发挪得最少；已经可见时原样返回。
     * 能把缝保持整条张开时优先那样（往回走时缝重新张开），放不下才挤窄它。
     */
    fun resolveTiltedRevealCenter(input: RevealInput): BravaisWorldPoint {
        val free = solve(input, input.center, false).center
        if (input.anchorX == null) return free
        val need = input.seamWidth / 2f +
            seamPlanEdge(
                viewWidth = input.viewWidth,
                viewHeight = input.viewHeight,
                openWidth = input.seamWidth,
                tiltDeg = if (input.poster) 0f else input.tiltDeg,
                edge = if (input.poster) 0f else BravaisFrameGeometry.SEAM_EDGE_MARGIN,
            )
        val lineX = input.viewWidth / 2f
        val openLow = input.anchorX - (input.viewWidth - need - lineX) / input.scale
        val openHigh = input.anchorX + (lineX - need) / input.scale
        val openX = min(openHigh, max(openLow, free.x))
        if (abs(openX - free.x) < REVEAL_TOLERANCE / input.scale) return free
        val open = solve(input, BravaisWorldPoint(openX, free.y), true)
        return if (open.fits) open.center else free
    }

    /**
     * 没倾斜时的最小显影让位（major `revealRect.resolveRevealCenter`）：把世界矩形完整移进屏幕，
     * 缝开着且两者都放得下时尽量让缝留在屏内；竖缝按两半墙的让位偏移算 x），横缝按上下偏移算 y。
     * `centered` 时把矩形放到屏幕中间（定位用）。底部让出 `bottomInset`（播放条安全区）。
     */
    fun resolveRevealCenter(
        rect: Rect,
        center: BravaisWorldPoint,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        anchorX: Float?,
        anchorY: Float? = null,
        seamWidth: Float,
        pad: Float = 24f,
        bottomInset: Float = pad,
        centered: Boolean = false,
    ): BravaisWorldPoint {
        val lineX = viewWidth / 2f
        val hasSeam = anchorX != null && seamWidth > 1f
        val splitPad = (BravaisMetrics.GAP / 2f) * scale * min(1f, seamWidth / 16f)
        val split = seamWidth / 2f + splitPad
        val rectCenterX = rect.x + rect.width / 2f
        val offset = if (anchorX != null && rectCenterX < anchorX) -split else split
        val leftOffset = if (hasSeam) offset else 0f
        val fitLow = rect.x + rect.width - (viewWidth - pad - lineX - (if (hasSeam) leftOffset else 0f)) / scale
        val fitHigh = rect.x - (pad - lineX - (if (hasSeam) leftOffset else 0f)) / scale
        val wantX = if (centered) rectCenterX - (viewWidth / 2f - lineX - (if (hasSeam) leftOffset else 0f)) / scale else center.x
        val x: Float
        if (hasSeam) {
            val need = seamWidth / 2f + BravaisFrameGeometry.SEAM_EDGE_MARGIN
            val seamLow = anchorX!! - (viewWidth - need - lineX) / scale
            val seamHigh = anchorX + (lineX - need) / scale
            val low = maxOf(fitLow, seamLow)
            val high = minOf(fitHigh, seamHigh)
            x = if (low <= high) wantX.coerceIn(low, high)
            else wantX.coerceIn(minOf(fitLow, fitHigh), maxOf(fitLow, fitHigh))
        } else {
            x = wantX.coerceIn(minOf(fitLow, fitHigh), maxOf(fitLow, fitHigh))
        }

        val hasRowSeam = anchorY != null && seamWidth > 1f
        val rectCenterY = rect.y + rect.height / 2f
        val offsetY = if (anchorY != null && rectCenterY < anchorY) -split else split
        val half = viewHeight / 2f
        val yLow = rect.y + rect.height - (half - bottomInset - (if (hasRowSeam) offsetY else 0f)) / scale
        val yHigh = rect.y - (pad - half - (if (hasRowSeam) offsetY else 0f)) / scale
        val wantY = if (centered) rectCenterY - ((pad + viewHeight - bottomInset) / 2f - half - (if (hasRowSeam) offsetY else 0f)) / scale else center.y
        val y: Float
        if (hasRowSeam) {
            val need = seamWidth / 2f + BravaisFrameGeometry.SEAM_EDGE_MARGIN
            val seamLow = anchorY!! - (viewHeight - need - half) / scale
            val seamHigh = anchorY + (half - need) / scale
            val low = maxOf(yLow, seamLow)
            val high = minOf(yHigh, seamHigh)
            y = if (low <= high) wantY.coerceIn(low, high)
            else if (yLow <= yHigh) wantY.coerceIn(yLow, yHigh)
            else rectCenterY
        } else {
            y = if (yLow <= yHigh) wantY.coerceIn(yLow, yHigh) else rectCenterY
        }
        return BravaisWorldPoint(x, y)
    }

    // —— 排开口：选块边界与相机最小让位（seamPlan.ts / bravaisFrame.planPosterOpening）——

    /** 要张开的开口：锚点与让位后的相机。 */
    data class OpeningPlan(val anchorX: Float?, val anchorY: Float?, val center: BravaisWorldPoint)

    private data class AxisPlan(val at: Float, val camera: Float, val shift: Float)

    private fun planOnAxis(
        camera: Float,
        openWidth: Float,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        blockSpan: Float,
        prefer: Float?,
        edge: Float,
        axis: BravaisSeamAxis,
    ): AxisPlan {
        val line = if (axis == BravaisSeamAxis.X) viewWidth / 2f else viewHeight / 2f
        val extent = if (axis == BravaisSeamAxis.X) viewWidth else viewHeight
        val need = openWidth / 2f + edge
        val base = ((camera + BravaisMetrics.GAP / 2f) / blockSpan).roundToInt()
        // seamPlan.seamOffset = (blockSpan - 块尺寸 + gap) / 2；墙的块距等于块尺寸时 = gap / 2。
        val blockSize = if (axis == BravaisSeamAxis.X) BravaisMetrics.blockWidth else BravaisMetrics.blockHeight
        val offset = (blockSpan - blockSize + BravaisMetrics.GAP) / 2f
        fun boundary(index: Int): Float = index * blockSpan - offset
        val candidates = if (prefer != null) {
            listOf(prefer)
        } else {
            listOf(boundary(base - 1), boundary(base), boundary(base + 1))
        }
        var best: AxisPlan? = null
        var bestScore = Float.POSITIVE_INFINITY
        for (at in candidates) {
            val screen = line + (at - camera) * scale
            val fit = max(need, min(extent - need, screen))
            val nextCamera = at - (fit - line) / scale
            val shift = abs(nextCamera - camera) * scale
            val score = shift + abs(fit - line) * SEAM_LINE_DISTANCE_WEIGHT
            if (best == null || score < bestScore) {
                best = AxisPlan(at, nextCamera, shift)
                bestScore = score
            }
        }
        return best!!
    }

    /**
     * 竖缝：在相机周围（或沿用 preferX）几个块边界里挑，每个移到屏幕上只需最小相机让位就能容下整条开口，
     * 按「让位 + 权重 × 离基线距离」打分。
     */
    fun blockSeamPlan(
        cameraX: Float,
        openWidth: Float,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        edge: Float = BravaisFrameGeometry.SEAM_EDGE_MARGIN,
        preferX: Float? = null,
        blockWidth: Float = BravaisMetrics.blockWidth,
    ): OpeningPlan {
        val plan = planOnAxis(cameraX, openWidth, viewWidth, viewHeight, scale, blockWidth, preferX, edge, BravaisSeamAxis.X)
        return OpeningPlan(anchorX = plan.at, anchorY = null, center = BravaisWorldPoint(plan.camera, 0f))
    }

    /** 横缝：blockSeamPlan 的行版本（openWidth 是开口高度）。 */
    fun blockSeamPlanY(
        cameraX: Float,
        cameraY: Float,
        openWidth: Float,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        edge: Float = BravaisFrameGeometry.SEAM_EDGE_MARGIN,
        preferY: Float? = null,
        blockHeight: Float = BravaisMetrics.blockHeight,
    ): OpeningPlan {
        val plan = planOnAxis(cameraY, openWidth, viewWidth, viewHeight, scale, blockHeight, preferY, edge, BravaisSeamAxis.Y)
        return OpeningPlan(anchorX = null, anchorY = plan.at, center = BravaisWorldPoint(cameraX, plan.camera))
    }

    /**
     * 歌手海报的相机：裂开的那条块边界（锚点）放到屏幕上 width / 2 的位置，缝的左缘正好贴着视口左边，
     * 左半面墙整个推出画面，右半面从缝的右缘（加半个 GAP）开始。preferX 给出时沿用那条块边界。
     */
    fun planPosterOpening(
        center: BravaisWorldPoint,
        viewWidth: Float,
        scale: Float,
        width: Float,
        preferX: Float? = null,
    ): OpeningPlan {
        val offset = (width / 2f - viewWidth / 2f) / scale
        val anchorX = preferX ?: BravaisFrameGeometry.nearestSeamBoundaryX(center.x + offset)
        return OpeningPlan(
            anchorX = anchorX,
            anchorY = null,
            center = BravaisWorldPoint(anchorX - offset, center.y),
        )
    }

    /** 排这一层的开口（`planOpening`）：横缝走 blockSeamPlanY；海报走 planPosterOpening；其余走竖缝的 blockSeamPlan。 */
    fun planOpening(
        center: BravaisWorldPoint,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        width: Float,
        preferAnchorX: Float? = null,
        preferAnchorY: Float? = null,
        poster: Boolean = false,
        axis: BravaisSeamAxis = BravaisSeamAxis.X,
        tiltDeg: Float = 0f,
    ): OpeningPlan {
        if (axis == BravaisSeamAxis.Y && !poster) {
            return blockSeamPlanY(
                cameraX = center.x,
                cameraY = center.y,
                openWidth = width,
                viewWidth = viewWidth,
                viewHeight = viewHeight,
                scale = scale,
                preferY = preferAnchorY,
            )
        }
        if (poster) {
            return planPosterOpening(
                center = center,
                viewWidth = viewWidth,
                scale = scale,
                width = width,
                preferX = preferAnchorX,
            )
        }
        val plan = blockSeamPlan(
            cameraX = center.x,
            openWidth = width,
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            scale = scale,
            preferX = preferAnchorX,
            edge = seamPlanEdge(viewWidth, viewHeight, width, tiltDeg, BravaisFrameGeometry.SEAM_EDGE_MARGIN),
        )
        return OpeningPlan(
            anchorX = plan.anchorX,
            anchorY = null,
            center = BravaisWorldPoint(plan.center.x, center.y),
        )
    }
}
