package dev.folia.domain.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 帧几何（bravaisFrame.computeBravaisFrame / seamPlan 的纯数据部分）。
 *
 * major 0.8.4 起缝有两个方向：
 * - 竖缝（axis = X）：缝开在块列边界上，锚点是世界 x；墙分左右两半（first = 左、second = 右）；
 * - 横缝（axis = Y，「信息条横向」/ 竖屏默认）：缝开在块行边界上，锚点是世界 y；墙分上下两半
 *   （first = 上、second = 下），缝是一道横跨视口的横条。
 *
 * **缝骑在世界坐标上**：拖墙时锚点不动、相机动，缝在屏幕上跟着移；靠近视口边缘时开口被挤窄，
 * 出屏即合拢（collapsed），侧边出现一枚竖排标签（横条时固定在左侧）。
 * 倾斜只在竖缝且张开时存在：绕缝右缘 + 视口半高；横缝不倾斜。
 *
 * 单位一律是屏幕 dp；调用方（Compose）乘 density 转 px。
 */

/** 视图中心（世界 dp）：屏幕 = 世界 × scale + 相机位移。 */
data class BravaisWorldPoint(val x: Float, val y: Float)

/** 一半墙的世界层平移（dp）。竖缝时 first=左 / second=右，横缝时 first=上 / second=下。 */
data class BravaisHalfTransform(val x: Float, val y: Float)

/**
 * 一帧要写到屏幕上的几何（纯计算）。
 * - [first] / [second]：两半墙世界层的 transform（含让开半个开口 + pad）；
 * - [seamScreenX] / [seamScreenY]：缝中心线的屏幕坐标（未收窄时的中线）；
 * - [seamLeft] / [seamTop]：缝的左上角（竖缝 top=0；横缝 left=0）；
 * - [seamWidth] / [seamHeight]：**实际画出来的**开口（竖缝是宽、横缝是高），被视口挤窄后的值；
 * - [tiltPivotX] / [tiltPivotY]：整层倾斜 pivot（竖缝：缝右缘 + 视口半高；横缝不倾斜，为 0）；
 * - [contentOpacity]：缝内容的透明度（开口比排版宽度窄时淡出）；
 * - [collapsed]：本该张开却被挤到屏外、已合拢（边缘标签出现）；
 * - [collapsedSideLeft]：竖缝收起时缝在哪一侧（true = 左边）；横缝恒为 true（标签贴左）。
 */
data class BravaisFrame(
    val scale: Float,
    val axis: BravaisSeamAxis,
    val first: BravaisHalfTransform,
    val second: BravaisHalfTransform,
    val seamScreenX: Float,
    val seamScreenY: Float,
    val seamLeft: Float,
    val seamTop: Float,
    val seamWidth: Float,
    val seamHeight: Float,
    val tiltPivotX: Float,
    val tiltPivotY: Float,
    val seamVisible: Boolean,
    val contentOpacity: Float = 1f,
    val collapsed: Boolean = false,
    val collapsedSideLeft: Boolean = true,
    ) {
    /** 竖缝时第一半是左半墙，横缝时是上半墙。 */
    val firstIsLeftOrTop: Boolean get() = true

    // 旧调用点的兼容别名（竖缝）：新代码请直接用 first / second。
    @Deprecated("用 first.x", ReplaceWith("first.x"))
    val leftX: Float get() = first.x

    @Deprecated("用 second.x", ReplaceWith("second.x"))
    val rightX: Float get() = second.x

    @Deprecated("用 first.y", ReplaceWith("first.y"))
    val layerY: Float get() = first.y
}

object BravaisFrameGeometry {
    /** 缝的中线相对块左缘的偏移（seamPlan.seamOffset = gap / 2）。 */
    private const val SEAM_OFFSET = BravaisMetrics.GAP / 2f

    /** 开口与视口边之间留的边距（seamPlan.SEAM_EDGE_MARGIN = 14 屏幕 px，约 5dp）。 */
    const val SEAM_EDGE_MARGIN = 5f

    /** 离 [x] 最近的块列边界（世界 dp）：`round((x + gap/2) / blockWidth) * blockWidth - gap/2`。 */
    fun nearestSeamBoundaryX(x: Float): Float {
        val blockWidth = BravaisMetrics.blockWidth
        val index = ((x + SEAM_OFFSET) / blockWidth).roundToInt()
        return index * blockWidth - SEAM_OFFSET
    }

    /** 离 [y] 最近的块行边界（世界 dp），横缝用（major `nearestSeamBoundaryY`）。 */
    fun nearestSeamBoundaryY(y: Float): Float {
        val blockHeight = BravaisMetrics.blockHeight
        val index = ((y + SEAM_OFFSET) / blockHeight).roundToInt()
        return index * blockHeight - SEAM_OFFSET
    }

    /** 一个 slot 属于第一半还是第二半：竖缝按 x 与锚点比，横缝按 y 与锚点比。 */
    fun isFirstHalf(
        x: Float,
        y: Float,
        anchorX: Float?,
        anchorY: Float?,
        axis: BravaisSeamAxis,
    ): Boolean = when (axis) {
        BravaisSeamAxis.X -> anchorX != null && x < anchorX
        BravaisSeamAxis.Y -> anchorY != null && y < anchorY
    }

    /**
     * 计算一帧。
     *
     * [anchorX] / [anchorY]：按 [axis] 取哪一个；null 或开口 [openWidth] ≤ 0 时缝合拢。
     * [contentWidth] 是内容排版宽度（翻转不重排）；[cameraOpenWidth] 是相机让位用的开口（与 openWidth 可不同步）。
     */
    fun compute(
        center: BravaisWorldPoint,
        anchorX: Float?,
        viewWidth: Float,
        viewHeight: Float,
        scale: Float,
        openWidth: Float,
        contentWidth: Float = openWidth,
        edge: Float = SEAM_EDGE_MARGIN,
        cameraOpenWidth: Float = openWidth,
        axis: BravaisSeamAxis = BravaisSeamAxis.X,
        anchorY: Float? = null,
    ): BravaisFrame {
        val cameraX = viewWidth / 2f - center.x * scale
        val cameraY = viewHeight / 2f - center.y * scale
        val anchor = if (axis == BravaisSeamAxis.X) anchorX else anchorY
        val closed = BravaisFrame(
            scale = scale,
            axis = axis,
            first = BravaisHalfTransform(cameraX, cameraY),
            second = BravaisHalfTransform(cameraX, cameraY),
            seamScreenX = viewWidth / 2f,
            seamScreenY = viewHeight / 2f,
            seamLeft = viewWidth / 2f,
            seamTop = viewHeight / 2f,
            seamWidth = 0f,
            seamHeight = 0f,
            tiltPivotX = 0f,
            tiltPivotY = 0f,
            seamVisible = false,
            contentOpacity = 0f,
        )
        if (anchor == null || (openWidth <= 0f && cameraOpenWidth <= 0f)) return closed

        if (axis == BravaisSeamAxis.Y) {
            val seamScreenY = viewHeight / 2f + (anchor - center.y) * scale
            val room = min(seamScreenY, viewHeight - seamScreenY) - edge
            val height = max(0f, min(openWidth, room * 2f))
            val cameraHeight = max(0f, min(cameraOpenWidth, room * 2f))
            val collapsed = openWidth > 1f && height < 2f
            val opacity = ((height / max(contentWidth, 1f) - 0.35f) / 0.65f).coerceIn(0f, 1f)
            val pad = (BravaisMetrics.GAP / 2f) * scale * min(1f, cameraHeight / 16f)
            return BravaisFrame(
                scale = scale,
                axis = BravaisSeamAxis.Y,
                first = BravaisHalfTransform(cameraX, cameraY - cameraHeight / 2f - pad),
                second = BravaisHalfTransform(cameraX, cameraY + cameraHeight / 2f + pad),
                seamScreenX = viewWidth / 2f,
                seamScreenY = seamScreenY,
                seamLeft = 0f,
                seamTop = seamScreenY - height / 2f,
                seamWidth = viewWidth,
                seamHeight = height,
                tiltPivotX = 0f,
                tiltPivotY = 0f,
                seamVisible = height >= 1f,
                contentOpacity = opacity,
                collapsed = collapsed,
                collapsedSideLeft = true,
            )
        }

        // 竖缝：缝的屏幕中心 = lineX + (锚点 − 视图中心) × scale。
        val seamScreenX = viewWidth / 2f + (anchor - center.x) * scale
        val room = min(seamScreenX, viewWidth - seamScreenX) - edge
        val width = max(0f, min(openWidth, room * 2f))
        val cameraWidth = max(0f, min(cameraOpenWidth, room * 2f))
        val collapsed = openWidth > 1f && width < 2f
        val opacity = ((width / max(contentWidth, 1f) - 0.35f) / 0.65f).coerceIn(0f, 1f)
        val pad = (BravaisMetrics.GAP / 2f) * scale * min(1f, cameraWidth / 16f)
        return BravaisFrame(
            scale = scale,
            axis = BravaisSeamAxis.X,
            first = BravaisHalfTransform(cameraX - cameraWidth / 2f - pad, cameraY),
            second = BravaisHalfTransform(cameraX + cameraWidth / 2f + pad, cameraY),
            seamScreenX = seamScreenX,
            seamScreenY = viewHeight / 2f,
            seamLeft = seamScreenX - width / 2f,
            seamTop = 0f,
            seamWidth = width,
            seamHeight = viewHeight,
            tiltPivotX = seamScreenX + width / 2f,
            tiltPivotY = viewHeight / 2f,
            seamVisible = width >= 1f,
            contentOpacity = opacity,
            collapsed = collapsed,
            collapsedSideLeft = seamScreenX < viewWidth / 2f,
        )
    }

    /** 竖缝的 slot 归属（旧调用点）：等价于 isFirstHalf(x, y, anchorX, null, X)。 */
    fun isLeftHalf(slotX: Float, anchorX: Float?): Boolean = isFirstHalf(slotX, 0f, anchorX, null, BravaisSeamAxis.X)
}
