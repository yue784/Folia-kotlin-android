package dev.folia.domain.lyrics.tempera

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** 场景之上的画框层纯数据（上游 `temperaOverlay.ts`）：角标与段落转场的擦除块。 */
object TemperaOverlay {

    const val CORNER_MARK_WIDTH = 1.5
    const val CORNER_MARK_ALPHA = 0.5

    /** 四角的 L 形套准角标线段；颜色取主题主色（由渲染层着色）。 */
    fun cornerMarkSegments(width: Double, height: Double, showCornerMarks: Boolean): List<TemperaGeometry.HatchLine> {
        if (!showCornerMarks) return emptyList()
        val paddingX = max(28.0, width * 0.045)
        val paddingY = max(28.0, height * 0.045)
        return listOf(
            TemperaGeometry.HatchLine(paddingX, paddingY + 14, paddingX, paddingY),
            TemperaGeometry.HatchLine(paddingX, paddingY, paddingX + 14, paddingY),
            TemperaGeometry.HatchLine(width - paddingX - 14, height - paddingY, width - paddingX, height - paddingY),
            TemperaGeometry.HatchLine(width - paddingX, height - paddingY, width - paddingX, height - paddingY - 14),
        )
    }

    /** 擦除块某一帧的几何与变换：多边形在本地坐标（绕中心），整体平移并旋转 angle。 */
    data class WipeFrame(
        val visible: Boolean,
        val polygon: DoubleArray,
        val x: Double,
        val y: Double,
        val rotation: Double,
    )

    /**
     * 沿 `angle` 滑动的一块满屏色块；`travel` 0..2，1 时恰好盖满画面（转场允许切换的瞬间）。
     * 本地多边形两端带同向 V 形缺口，保持菱形语言。
     */
    fun resolveWipe(travel: Double, angle: Double, width: Double, height: Double): WipeFrame {
        val span = hypot(width, height)
        val notch = span * 0.08
        val length = span + notch * 2
        val start = -span / 2 - notch
        val end = start + length
        val half = span / 2
        val polygon = doubleArrayOf(
            start, -half,
            end, -half,
            end + notch, 0.0,
            end, half,
            start, half,
            start + notch, 0.0,
        )
        val visible = travel > 0.001 && travel < 1.999
        val offset = (travel - 1) * length
        return WipeFrame(
            visible = visible,
            polygon = polygon,
            x = width / 2 + cos(angle) * offset,
            y = height / 2 + sin(angle) * offset,
            rotation = angle,
        )
    }
}
