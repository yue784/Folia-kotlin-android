package dev.folia.player.ui.feature.hexgrid.geometry

import kotlin.math.abs

/**
 * 六边形凸包约束（修复"拖到包围盒角只剩一片背景"）。
 *
 * [computeDragBounds] 给出的是**矩形包围盒**，而六边形螺旋的四个角是空的：
 * 相机会被 clamp 到 (maxX, maxY) 这种"有 x 有 y、但没有这张卡"的位置，
 * 此时 `renderRing` 邻域里只有极少数真实卡片。实测 92 首、400x888dp 屏：
 * 左上/左下角只剩 **3 张**，看起来就是"划过去只剩背景"。
 *
 * 这里把相机位移约束到"卡片集合的外接六边形"内（半径 = 最大环 [maxRing]），
 * 使任何可达位置周围都有卡：
 * - 实测四角恢复到 16~17 张，全采样最小 14 张，无空白位置；
 * - 半径**不内缩**——最外圈卡（cube 半径 == maxRing）仍能精确居中，
 *   92 首里 92 首都可拖到正中心，不会被"框住"。
 */
class HexHull(
    /** 相机可落到的最大环半径（= 卡片集合的最大环，不内缩）。 */
    val maxRing: Float,
    val spacingX: Float,
    val spacingY: Float,
) {
    /**
     * 把相机位移收进六边形内，写入 [out]（长度 2：dragX, dragY），零分配。
     * drag 是屏幕位移，世界坐标 = −drag；世界点转立方体坐标后按最大分量等比缩回。
     */
    fun clampDragInto(dragX: Float, dragY: Float, out: FloatArray) {
        val wx = -dragX
        val wy = -dragY
        val z = wy / spacingY
        val x = (wx - z * spacingX / 2f) / spacingX
        val y = -x - z
        val rad = maxOf(abs(x), abs(y), abs(z))
        if (rad <= maxRing || rad == 0f) {
            out[0] = dragX
            out[1] = dragY
            return
        }
        val k = maxRing / rad
        val cz = z * k
        val nx = x * k * spacingX + cz * spacingX / 2f
        val ny = cz * spacingY
        out[0] = -nx
        out[1] = -ny
    }

    /** 便捷版（返回 Pair，供非热路径使用，如居中计算）。 */
    fun clampDrag(dragX: Float, dragY: Float): Pair<Float, Float> {
        val out = FloatArray(2)
        clampDragInto(dragX, dragY, out)
        return out[0] to out[1]
    }

    companion object {
        /** 从坐标集合的最大环构造。半径取最大环本身，最外圈卡才能精确居中。 */
        fun of(coords: List<HexGridCoord>, spacingX: Float, spacingY: Float): HexHull {
            var r = 0
            for (c in coords) {
                val m = maxOf(abs(c.cube.x), abs(c.cube.y), abs(c.cube.z))
                if (m > r) r = m
            }
            return HexHull(maxRing = r.toFloat(), spacingX = spacingX, spacingY = spacingY)
        }
    }
}
