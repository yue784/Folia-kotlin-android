package dev.folia.domain.lyrics.tempera

/** 渐变填充参数（上游 `TemperaGradientFill`）：四色色带 + 角度（本地空间）。 */
data class TemperaGradient(val colors: List<String>, val angle: Double)

/**
 * 静态图形命令（上游 `temperaShapes.ts` 的 Pixi Graphics 工厂，纯数据版）。
 *
 * 每个节点只描述一次画完的静态几何；播放时渲染层只改 transform 与 alpha，从不重算几何。
 * 坐标语义与 Pixi Graphics 一致：[TemperaDrawNode.pivotX/pivotY] 与
 * [TemperaDrawNode.positionX/positionY] 同 Pixi 的 pivot/position。
 */
sealed interface TemperaShape {
    data class PolygonFill(
        val polygon: DoubleArray,
        val holes: List<DoubleArray>,
        val color: String,
        val alpha: Double,
        val gradient: TemperaGradient?,
    ) : TemperaShape

    data class PolygonOutline(
        val polygon: DoubleArray,
        val color: String,
        val width: Double,
        val alpha: Double,
    ) : TemperaShape

    data class Hatch(
        val lines: List<TemperaGeometry.HatchLine>,
        val color: String,
        val width: Double,
        val alpha: Double,
    ) : TemperaShape

    data class DiscsFill(
        val discs: List<TemperaGeometry.Disc>,
        val color: String,
        val alpha: Double,
        val gradient: TemperaGradient?,
    ) : TemperaShape

    data class Rings(
        val discs: List<TemperaGeometry.Disc>,
        val color: String,
        val width: Double,
        val alpha: Double,
    ) : TemperaShape

    data class Lines(
        val lines: List<TemperaGeometry.HatchLine>,
        val color: String,
        val width: Double,
        val alpha: Double,
    ) : TemperaShape

    data class Polyline(
        val points: DoubleArray,
        val color: String,
        val width: Double,
        val alpha: Double,
    ) : TemperaShape

    data class ConcentricDiamonds(
        val cx: Double,
        val cy: Double,
        val rx: Double,
        val ry: Double,
        val rings: Int,
        val color: String,
        val alpha: Double,
    ) : TemperaShape

    data class CrossMarks(
        val marks: List<TemperaGeometry.DecorMark>,
        val color: String,
        val width: Double,
        val alpha: Double,
    ) : TemperaShape

    data class SquareMarks(
        val marks: List<TemperaGeometry.DecorMark>,
        val color: String,
        val alpha: Double,
    ) : TemperaShape
}

/** 一个 Graphics 节点：图形 + pixi 的 position/pivot。 */
data class TemperaDrawNode(
    val shape: TemperaShape,
    val positionX: Double = 0.0,
    val positionY: Double = 0.0,
    val pivotX: Double = 0.0,
    val pivotY: Double = 0.0,
)

/** 倾斜子组（海报类构图把子节点放在局部坐标里）。 */
data class TemperaGroupTransform(
    val rotation: Double,
    val x: Double,
    val y: Double,
    /** 顶层容器子节点下标（组创建即 addChild）。 */
    val order: Int = 0,
)

/** 上游 `temperaShapes.ts` 的工厂函数。 */
object TemperaShapes {

    fun boundsCenter(polygon: DoubleArray): DoubleArray {
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var index = 0
        while (index < polygon.size) {
            minX = kotlin.math.min(minX, polygon[index])
            maxX = kotlin.math.max(maxX, polygon[index])
            minY = kotlin.math.min(minY, polygon[index + 1])
            maxY = kotlin.math.max(maxY, polygon[index + 1])
            index += 2
        }
        return doubleArrayOf((minX + maxX) / 2, (minY + maxY) / 2)
    }

    private fun discsCenter(discs: List<TemperaGeometry.Disc>): DoubleArray {
        if (discs.isEmpty()) return doubleArrayOf(0.0, 0.0)
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        discs.forEach { disc ->
            minX = kotlin.math.min(minX, disc.x - disc.radius)
            maxX = kotlin.math.max(maxX, disc.x + disc.radius)
            minY = kotlin.math.min(minY, disc.y - disc.radius)
            maxY = kotlin.math.max(maxY, disc.y + disc.radius)
        }
        return doubleArrayOf((minX + maxX) / 2, (minY + maxY) / 2)
    }

    fun drawPolygonFill(
        polygon: DoubleArray,
        color: String,
        alpha: Double = 1.0,
        gradient: TemperaGradient? = null,
    ): TemperaDrawNode = TemperaDrawNode(
        TemperaShape.PolygonFill(
            polygon = polygon,
            holes = emptyList(),
            color = color,
            alpha = alpha,
            gradient = gradient?.takeIf { it.colors.size > 1 },
        ),
    )

    /** 抠洞的填充多边形：洞是真透明（露出下层背景），因此需要模板/三角剖分。 */
    fun drawPolygonFillWithHoles(
        polygon: DoubleArray,
        holes: List<DoubleArray>,
        color: String,
        alpha: Double = 1.0,
        gradient: TemperaGradient? = null,
    ): TemperaDrawNode = TemperaDrawNode(
        TemperaShape.PolygonFill(
            polygon = polygon,
            holes = holes.filter { it.size >= 6 },
            color = color,
            alpha = alpha,
            gradient = gradient?.takeIf { it.colors.size > 1 },
        ),
    )

    fun drawPolygonOutline(
        polygon: DoubleArray,
        color: String,
        width: Double,
        alpha: Double = 1.0,
    ): TemperaDrawNode = TemperaDrawNode(TemperaShape.PolygonOutline(polygon, color, width, alpha))

    /** 凸多边形内平行排线；节点以形状中心为 pivot 与 position，便于水平缩放张开。 */
    fun drawHatchFill(
        polygon: DoubleArray,
        spec: TemperaGeometry.HatchSpec,
        color: String,
        alpha: Double = 1.0,
    ): TemperaDrawNode {
        val lines = TemperaGeometry.buildHatchLines(polygon, spec)
        val center = boundsCenter(polygon)
        return TemperaDrawNode(
            shape = TemperaShape.Hatch(lines, color, spec.width, alpha),
            positionX = center[0],
            positionY = center[1],
            pivotX = center[0],
            pivotY = center[1],
        )
    }

    fun drawDiscs(
        discs: List<TemperaGeometry.Disc>,
        color: String,
        alpha: Double = 1.0,
        gradient: TemperaGradient? = null,
    ): TemperaDrawNode {
        val center = discsCenter(discs)
        return TemperaDrawNode(
            shape = TemperaShape.DiscsFill(discs, color, alpha, gradient?.takeIf { it.colors.size > 1 }),
            positionX = center[0],
            positionY = center[1],
            pivotX = center[0],
            pivotY = center[1],
        )
    }

    fun drawRings(
        discs: List<TemperaGeometry.Disc>,
        color: String,
        width: Double,
        alpha: Double = 1.0,
    ): TemperaDrawNode {
        val center = discsCenter(discs)
        return TemperaDrawNode(
            shape = TemperaShape.Rings(discs, color, width, alpha),
            positionX = center[0],
            positionY = center[1],
            pivotX = center[0],
            pivotY = center[1],
        )
    }

    fun drawLines(
        lines: List<TemperaGeometry.HatchLine>,
        color: String,
        width: Double,
        alpha: Double = 1.0,
    ): TemperaDrawNode = TemperaDrawNode(TemperaShape.Lines(lines, color, width, alpha))

    fun drawPolyline(
        points: DoubleArray,
        color: String,
        width: Double,
        alpha: Double = 1.0,
    ): TemperaDrawNode = TemperaDrawNode(TemperaShape.Polyline(points, color, width, alpha))

    /** 同心 45° 菱形框，奇偶交替线宽，最外圈最粗。 */
    fun drawConcentricDiamonds(
        cx: Double,
        cy: Double,
        rx: Double,
        ry: Double,
        rings: Int,
        color: String,
        alpha: Double = 1.0,
    ): TemperaDrawNode = TemperaDrawNode(
        shape = TemperaShape.ConcentricDiamonds(cx, cy, rx, ry, rings, color, alpha),
        positionX = cx,
        positionY = cy,
        pivotX = cx,
        pivotY = cy,
    )

    fun drawCrossMarks(
        marks: List<TemperaGeometry.DecorMark>,
        color: String,
        width: Double,
        alpha: Double = 1.0,
    ): TemperaDrawNode = TemperaDrawNode(TemperaShape.CrossMarks(marks, color, width, alpha))

    fun drawSquareMarks(
        marks: List<TemperaGeometry.DecorMark>,
        color: String,
        alpha: Double = 1.0,
    ): TemperaDrawNode = TemperaDrawNode(TemperaShape.SquareMarks(marks, color, alpha))
}
