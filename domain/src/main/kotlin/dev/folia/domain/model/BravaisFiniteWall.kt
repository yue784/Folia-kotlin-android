package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 有限拼贴（major `finiteWall.ts` + `bravaisFiniteWall.ts` + `rankSlots.ts` + `seamPlan.ts` 的相机跨度），纯计算。
 *
 * 有限墙不循环，每一项至多出现一次；没用到的 slot 留作空墙（透明档是窗）。世界是装得下全部条目（扣除每块保留位之后）
 * 的最少整块，围绕 rank 原点按拼贴格的长宽比铺开，并至少覆盖当前视口。rank 在世界内按分数排序（离原点近、大格优先），
 * 严格 rank：rank i 永远落第 i 个非保留 slot。相机钳制在有内容的外框（带少量 pad），一屏装得下时锁到锚点。
 */
object BravaisFiniteWall {
    /** 有限拼贴的竖排权重与面积奖励（`rankSlots.ts`：RANK_VERTICAL_WEIGHT / RANK_AREA_WEIGHT）。 */
    const val RANK_VERTICAL_WEIGHT = 0.9

    const val RANK_AREA_WEIGHT = 0.35

    /** 有限态相机在内容外框四周留出的余量（世界 dp）。 */
    const val FINITE_CAMERA_PAD = 60f

    /** 拖动超出范围时的阻尼（`bravaisFiniteWall.rubberBand`）。 */
    const val RUBBER_BAND_RESISTANCE = 0.35f

    /** 视口（屏幕 dp）与缩放；[lineX] 是缝的基准线屏幕 x，缺省视口中线（`WallView`）。 */
    data class View(
        val width: Float,
        val height: Float,
        val scale: Float,
        val lineX: Float = width / 2f,
    )

    /** 块坐标区间，`to` 不含（`BlockRange`）。 */
    data class BlockRange(val from: Int, val to: Int)

    /** 有限世界的块范围与外框（`getFiniteWallBlocks` 的返回）。 */
    data class Blocks(
        val columns: BlockRange,
        val rows: BlockRange,
        val bounds: WallTransition.Bounds,
        val capacity: Int,
    )

    /** 有限墙的规划（`FiniteWallPlan`）。 */
    data class WallPlan(
        val columns: BlockRange,
        val rows: BlockRange,
        val bounds: WallTransition.Bounds,
        val capacity: Int,
        val order: List<BravaisSlot>,
        val rankOfSlot: Map<String, Int>,
    )

    /**
     * 有限拼贴的持久状态（`BravaisFiniteState`）：同一层跨数据更新沿用，只在进入有限态、锚点/方向变了、
     * 条目数超出容量或每块保留位变了时重新规划。
     */
    data class State(
        val origin: BravaisWorldPoint,
        val axis: BravaisSeamAxis,
        val capacity: Int,
        val reservedPerBlock: Int,
        val order: List<BravaisSlot>,
        val rankOfSlot: Map<String, Int>,
    )

    /** 有限态相机可行范围：视图中心允许落在 [minX]..[maxX] × [minY]..[maxY]。 */
    data class CameraRange(
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
        val lockedX: Boolean,
        val lockedY: Boolean,
    )

    data class Span(val min: Float, val max: Float)

    /** 规划之后缝换了方向（同一层沿用规划）时，按此刻的方向与缝的世界点算相机范围。 */
    data class Seam(val axis: BravaisSeamAxis, val anchor: BravaisWorldPoint)

    private fun jsRound(value: Double): Int = floor(value + 0.5).toInt()

    private fun centredRange(center: Double, count: Int): BlockRange {
        val from = jsRound(center - count / 2.0)
        return BlockRange(from, from + count)
    }

    private fun unionRange(first: BlockRange, second: BlockRange): BlockRange =
        BlockRange(min(first.from, second.from), max(first.to, second.to))

    /** 视口在世界里的矩形（`getViewWorldBounds`；缝放宽与 overscan 缺省为 0）。 */
    fun viewWorldBounds(
        center: BravaisWorldPoint,
        view: View,
        seamWidth: Float = 0f,
        seamHeight: Float = 0f,
        overscan: Float = 0f,
    ): WallTransition.Bounds {
        val lineX = view.lineX
        return WallTransition.Bounds(
            left = center.x - (lineX + seamWidth) / view.scale - overscan,
            right = center.x + (view.width - lineX + seamWidth) / view.scale + overscan,
            top = center.y - (view.height / 2f + seamHeight) / view.scale - overscan,
            bottom = center.y + (view.height / 2f + seamHeight) / view.scale + overscan,
        )
    }

    /**
     * 有限世界的块矩形（`getFiniteWallBlocks`）：条目数按每块可用 slot 折算整块，围绕原点按拼贴长宽比铺开，
     * 再与当前视口（[viewCenter] 缺省为 [origin]）覆盖的块范围取并集。
     */
    fun getFiniteWallBlocks(
        itemCount: Int,
        reservedPerBlock: Int,
        view: View,
        origin: BravaisWorldPoint,
        viewCenter: BravaisWorldPoint? = null,
    ): Blocks {
        val perBlock = BravaisMetrics.SLOTS_PER_BLOCK - reservedPerBlock.coerceIn(0, 6)
        val blocks = max(1, ceil(max(0, itemCount).toFloat() / perBlock).toInt())
        val geometry = BravaisWall.wrapPeriod(blocks * BravaisMetrics.SLOTS_PER_BLOCK, 0)
        val blockWidth = BravaisMetrics.blockWidth
        val blockHeight = BravaisMetrics.blockHeight

        val screen = viewWorldBounds(viewCenter ?: origin, view)
        val screenColumns = BlockRange(
            from = floor(screen.left / blockWidth).toInt(),
            to = floor(screen.right / blockWidth).toInt() + 1,
        )
        val screenRows = BlockRange(
            from = floor(screen.top / blockHeight).toInt(),
            to = floor(screen.bottom / blockHeight).toInt() + 1,
        )
        val columns = unionRange(
            centredRange(origin.x / blockWidth.toDouble(), geometry.blocksPerRow),
            screenColumns,
        )
        val rows = unionRange(
            centredRange(origin.y / blockHeight.toDouble(), geometry.blockRows),
            screenRows,
        )
        return Blocks(
            columns = columns,
            rows = rows,
            bounds = WallTransition.Bounds(
                left = columns.from * blockWidth,
                right = columns.to * blockWidth - BravaisMetrics.GAP,
                top = rows.from * blockHeight,
                bottom = rows.to * blockHeight - BravaisMetrics.GAP,
            ),
            capacity = (columns.to - columns.from) * (rows.to - rows.from) * perBlock,
        )
    }

    /** 一个 slot 的 rank 分数：越小越好（离原点近 + 大格奖励）。 */
    fun scoreWallSlot(slot: BravaisSlot, origin: BravaisWorldPoint): Double =
        abs(slot.centerX - origin.x).toDouble() +
            abs(slot.centerY - origin.y).toDouble() * RANK_VERTICAL_WEIGHT -
            sqrt(slot.area.toDouble()) * BravaisMetrics.PITCH * RANK_AREA_WEIGHT

    /** 去掉每块的保留位（结构窗不进 rank）。 */
    fun withoutReservedSlots(slots: List<BravaisSlot>, reservedPerBlock: Int): List<BravaisSlot> {
        val count = reservedPerBlock.coerceIn(0, 6)
        if (count <= 0) return slots
        return slots.filter { slot ->
            !BravaisWall.reservedMask(slot.column, slot.row, count)[slot.slotIndex]
        }
    }

    /**
     * 严格 rank 排序（`rankSlots`）：保留位不参与；按分数排，同分按世界位置（行、列、块内序号）；
     * [startSlotKey] 在候选里就钉到 rank 0。
     */
    fun rankSlots(
        candidates: List<BravaisSlot>,
        origin: BravaisWorldPoint,
        reservedPerBlock: Int = 0,
        startSlotKey: String? = null,
    ): List<BravaisSlot> {
        val open = withoutReservedSlots(candidates, reservedPerBlock)
        val sorted = open.sortedWith(
            compareBy<BravaisSlot> { scoreWallSlot(it, origin) }
                .thenBy { it.row }
                .thenBy { it.column }
                .thenBy { it.slotIndex },
        )
        val order = sorted.toMutableList()
        val startIndex = if (startSlotKey != null) order.indexOfFirst { it.key == startSlotKey } else -1
        if (startIndex > 0) {
            val start = order.removeAt(startIndex)
            order.add(0, start)
        }
        return order
    }

    fun indexRanks(order: List<BravaisSlot>): Map<String, Int> =
        order.withIndex().associate { (rank, slot) -> slot.key to rank }

    /** 块范围内所有 slot（`collectBlockRangeSlots`）：行优先，块内按模板序号。 */
    fun collectBlockRangeSlots(columns: BlockRange, rows: BlockRange): List<BravaisSlot> {
        val result = ArrayList<BravaisSlot>((rows.to - rows.from) * (columns.to - columns.from) * BravaisMetrics.SLOTS_PER_BLOCK)
        for (row in rows.from until rows.to) {
            for (column in columns.from until columns.to) {
                result += BravaisWall.blockSlots(column, row)
            }
        }
        return result
    }

    /** 规划一次有限墙（`planFiniteWall`）。 */
    fun planFiniteWall(
        itemCount: Int,
        reservedPerBlock: Int,
        view: View,
        origin: BravaisWorldPoint,
        viewCenter: BravaisWorldPoint? = null,
        startSlotKey: String? = null,
    ): WallPlan {
        val world = getFiniteWallBlocks(itemCount, reservedPerBlock, view, origin, viewCenter)
        val order = rankSlots(
            candidates = collectBlockRangeSlots(world.columns, world.rows),
            origin = origin,
            reservedPerBlock = reservedPerBlock,
            startSlotKey = startSlotKey,
        )
        return WallPlan(
            columns = world.columns,
            rows = world.rows,
            bounds = world.bounds,
            capacity = world.capacity,
            order = order,
            rankOfSlot = indexRanks(order),
        )
    }

    /** 前 [count] 个 rank 占用的外框（`getRankedContentBounds`）；没有就是 null。 */
    fun getRankedContentBounds(order: List<BravaisSlot>, count: Int): WallTransition.Bounds? {
        val used = order.take(max(0, count))
        if (used.isEmpty()) return null
        return WallTransition.Bounds(
            left = used.minOf { it.x },
            right = used.maxOf { it.x + it.width },
            top = used.minOf { it.y },
            bottom = used.maxOf { it.y + it.height },
        )
    }

    /**
     * 以缝为中心规划有限拼贴（`planBravaisFinite`）：[count] 是层的全量条目数（过滤前），
     * [anchorX] / [anchorY] 是缝的世界锚点（横缝用 anchorY）。
     */
    fun planBravaisFinite(
        count: Int,
        anchorX: Float?,
        anchorY: Float? = null,
        center: BravaisWorldPoint,
        view: View,
        reservedPerBlock: Int = 0,
        startSlotKey: String? = null,
    ): State {
        val origin = BravaisWorldPoint(anchorX ?: center.x, anchorY ?: center.y)
        val plan = planFiniteWall(
            itemCount = count,
            reservedPerBlock = reservedPerBlock,
            view = view,
            origin = origin,
            viewCenter = center,
            startSlotKey = startSlotKey,
        )
        return State(
            origin = origin,
            axis = if (anchorY != null) BravaisSeamAxis.Y else BravaisSeamAxis.X,
            capacity = plan.capacity,
            reservedPerBlock = reservedPerBlock,
            order = plan.order,
            rankOfSlot = plan.rankOfSlot,
        )
    }

    /**
     * 还能不能沿用上一次规划（`canReuseFinitePlan`）：只有缝还落在同一锚点（同方向）、每块保留位相同、
     * 条目数不超过容量时沿用；过滤词变了（条目数变少）位置不变。
     */
    fun canReuseFinitePlan(
        previous: State?,
        anchorX: Float?,
        anchorY: Float? = null,
        count: Int,
        reservedPerBlock: Int = 0,
    ): Boolean {
        if (previous == null) return false
        val sameOrigin = if (anchorY != null) {
            previous.axis == BravaisSeamAxis.Y && previous.origin.y == anchorY
        } else {
            previous.axis == BravaisSeamAxis.X && anchorX != null && previous.origin.x == anchorX
        }
        return sameOrigin && previous.reservedPerBlock == reservedPerBlock && count <= previous.capacity
    }

    /** 这个 slot 在有限拼贴里的 rank；不在世界里就是 null（墙面）。 */
    fun resolveFiniteRank(finite: State, slotKey: String): Int? = finite.rankOfSlot[slotKey]

    /** 缝在世界里的点：竖缝取锚点 x、相机 y；横缝取相机 x、锚点 y；没有缝就是相机。 */
    fun seamPointOf(anchorX: Float?, anchorY: Float?, center: BravaisWorldPoint): BravaisWorldPoint =
        BravaisWorldPoint(anchorX ?: center.x, anchorY ?: center.y)

    /**
     * 沿轴的一个相机跨度（`seamPlan.cameraSpanOnAxis`）：让整段开口留在视口里，相机中心可以落在 [min]..[max]；
     * 开口比视口还宽时只有居中的一处。
     */
    fun cameraSpanOnAxis(
        anchor: Float,
        openWidth: Float,
        view: View,
        edge: Float,
        axis: BravaisSeamAxis,
    ): Span {
        val line = if (axis == BravaisSeamAxis.X) view.lineX else view.height / 2f
        val extent = if (axis == BravaisSeamAxis.X) view.width else view.height
        val need = openWidth / 2f + edge
        val min = anchor - (extent - need - line) / view.scale
        val max = anchor + (line - need) / view.scale
        if (min <= max) return Span(min, max)
        val centred = anchor - (extent / 2f - line) / view.scale
        return Span(centred, centred)
    }

    fun getSeamCameraSpan(
        anchorX: Float,
        openWidth: Float,
        view: View,
        edge: Float = BravaisFrameGeometry.SEAM_EDGE_MARGIN,
    ): Span = cameraSpanOnAxis(anchorX, openWidth, view, edge, BravaisSeamAxis.X)

    fun getSeamCameraSpanY(
        anchorY: Float,
        openWidth: Float,
        view: View,
        edge: Float = BravaisFrameGeometry.SEAM_EDGE_MARGIN,
    ): Span = cameraSpanOnAxis(anchorY, openWidth, view, edge, BravaisSeamAxis.Y)

    /**
     * 有限态的相机可行范围（`getFiniteCameraRange`）：内容外框（前 [itemCount] 个 rank）减去缝两侧的屏宽
     * （横缝是上下的屏高）再加减 pad，装得下时锁到锚点；再与「整段缝开口留在视口里」的锚点跨度取并集。
     */
    fun getFiniteCameraRange(
        contentBounds: WallTransition.Bounds?,
        anchor: BravaisWorldPoint,
        view: View,
        seamWidth: Float,
        seamAxis: BravaisSeamAxis = BravaisSeamAxis.X,
        edge: Float = BravaisFrameGeometry.SEAM_EDGE_MARGIN,
        pad: Float = FINITE_CAMERA_PAD,
    ): CameraRange {
        val across = if (seamAxis == BravaisSeamAxis.X) seamWidth else 0f
        val down = if (seamAxis == BravaisSeamAxis.Y) seamWidth else 0f
        val leftSpan = (view.lineX - across / 2f) / view.scale
        val rightSpan = (view.width - view.lineX - across / 2f) / view.scale
        val halfHeight = (view.height / 2f - down / 2f) / view.scale
        val content = contentBounds ?: WallTransition.Bounds(anchor.x, anchor.x, anchor.y, anchor.y)

        var minX = content.left + leftSpan - pad
        var maxX = content.right - rightSpan + pad
        var minY = content.top + halfHeight - pad
        var maxY = content.bottom - halfHeight + pad
        val lockedX = minX > maxX
        val lockedY = minY > maxY
        if (lockedX) {
            minX = anchor.x
            maxX = anchor.x
        }
        if (lockedY) {
            minY = anchor.y
            maxY = anchor.y
        }
        val spanX = if (seamAxis == BravaisSeamAxis.X) {
            getSeamCameraSpan(anchor.x, seamWidth, view, edge)
        } else {
            Span(anchor.x, anchor.x)
        }
        val spanY = if (seamAxis == BravaisSeamAxis.Y) {
            getSeamCameraSpanY(anchor.y, seamWidth, view, edge)
        } else {
            Span(anchor.y, anchor.y)
        }
        return CameraRange(
            minX = min(minX, spanX.min),
            maxX = max(maxX, spanX.max),
            minY = min(minY, spanY.min),
            maxY = max(maxY, spanY.max),
            lockedX = lockedX,
            lockedY = lockedY,
        )
    }

    /**
     * 有限态的相机范围（`resolveFiniteCameraRange`）：内容外框取前 [itemCount] 个 rank；
     * 缝换了方向（[seam] 非空）时按此刻的方向与缝的世界点算，否则按规划时的。
     */
    fun resolveFiniteCameraRange(
        finite: State,
        itemCount: Int,
        view: View,
        seamWidth: Float,
        seam: Seam? = null,
        edge: Float = BravaisFrameGeometry.SEAM_EDGE_MARGIN,
    ): CameraRange = getFiniteCameraRange(
        contentBounds = getRankedContentBounds(finite.order, itemCount),
        anchor = seam?.anchor ?: finite.origin,
        view = view,
        seamWidth = seamWidth,
        seamAxis = seam?.axis ?: finite.axis,
        edge = edge,
    )

    /** 落回范围里：离 [center] 最近的范围内点。 */
    fun clampToCameraRange(center: BravaisWorldPoint, range: CameraRange): BravaisWorldPoint =
        BravaisWorldPoint(
            x = min(range.maxX, max(range.minX, center.x)),
            y = min(range.maxY, max(range.minY, center.y)),
        )

    /** 拖动时的弹性：超出范围的部分按阻尼缩短（绝对位置的映射，不累积误差）。 */
    fun rubberBand(
        value: Float,
        min: Float,
        max: Float,
        resistance: Float = RUBBER_BAND_RESISTANCE,
    ): Float = when {
        value < min -> min - (min - value) * resistance
        value > max -> max + (value - max) * resistance
        else -> value
    }

    /** 拖动中的约束（`useBravaisCamera.constrain` 的 dragging 分支）：两轴各自 elastic。 */
    fun rubberBandToRange(center: BravaisWorldPoint, range: CameraRange): BravaisWorldPoint =
        BravaisWorldPoint(
            x = rubberBand(center.x, range.minX, range.maxX),
            y = rubberBand(center.y, range.minY, range.maxY),
        )
}
