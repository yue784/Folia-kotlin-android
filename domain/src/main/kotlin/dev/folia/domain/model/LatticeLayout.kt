package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/**
 * 队列拼贴（Lattice）的墙面形态与无限队列墙几何 —— 纯计算。
 *
 * 逐条移植 major：
 * - `components/wall/layout.ts`（周期格子、实例定位、视口裁剪、展开块重排、步进候选）；
 * - `components/wall/wallNavigation.ts`（方向键选卡、最近卡）；
 * - 模板与展开让位表复用 [BravaisWall.template] / [BravaisReflow.reflow]（与 major
 *   `blockTemplates.ts` / `blockReflows.ts` 同源数据）。
 *
 * 单位统一为世界 dp（与 Compose 的 layout 单位一致）。
 */

/**
 * 队列拼贴的墙面形态（设置项 `lattice_wall_form`）：
 * - [POSTER]：海报墙（默认）。无限周期格子上的拼贴海报，点开原地长成 6×6；
 * - [RADIO]：电台墙。正中一张大方卡，两边沿弧逐张缩小、倾斜、下沉（几何见 [RadioWall]）。
 */
enum class LatticeWallForm(val id: String) {
    POSTER("poster"),
    RADIO("radio"),
    ;

    companion object {
        fun fromId(id: String?): LatticeWallForm = entries.firstOrNull { it.id == id } ?: POSTER
    }
}

/** 「按下播放后进入哪个视图」（设置项 `playback_entry_view`）。 */
enum class PlaybackEntryView(val id: String) {
    /** 播放页（默认）。 */
    PLAYER("player"),

    /** 队列拼贴（海报墙 / 电台墙）。 */
    LATTICE("lattice"),

    /** 停在原地，只出声。 */
    STAY("stay"),
    ;

    companion object {
        fun fromId(id: String?): PlaybackEntryView = entries.firstOrNull { it.id == id } ?: PLAYER
    }
}

/** 墙面的度量：一格边长与格缝（major `WallMetrics`）。 */
data class WallMetrics(
    val cellSize: Float = LatticeQueueLayout.CELL_SIZE,
    val gap: Float = LatticeQueueLayout.GAP,
)

/** 世界坐标里的一个矩形范围（major `Bounds`）。 */
data class WallBounds(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
)

/** 方向键移动方向（major `WallDirection`）。 */
enum class WallDirection { UP, DOWN, LEFT, RIGHT }

/** 展开块重排后的一个矩形（按 instanceId 索引）。 */
data class ReflowTile(
    val instanceId: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

/**
 * 墙上画出的一张海报（major `QueueInstance`）。
 * 一首歌在一格里可能有多个座位；`cellSlot` 是它在一格里的座位，`repeatX/Y` 是哪一份周期。
 */
data class QueueInstance(
    val instanceId: String,
    val queueIndex: Int,
    val cellSlot: Int,
    val repeatX: Int,
    val repeatY: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

/** 周期单元：一块 12×8 格的矩形，装下一轮队列的所有座位（major `LatticeGeometry`）。 */
data class LatticeGeometry(
    val blocksPerRow: Int,
    val blockRows: Int,
    val cellSlots: Int,
    val cellWidth: Float,
    val cellHeight: Float,
    val blockWidth: Float,
    val blockHeight: Float,
)

object LatticeQueueLayout {

    const val CELL_SIZE = 128f
    const val GAP = 8f

    /** 一次为视口构建的海报上限：极端缩小也不至于卡住一帧。 */
    const val MAX_RENDERED_INSTANCES = 400

    /** 周期单元的横向偏好：低于 1 会让队列纵向比横向更早复读，读起来像条纹。 */
    private const val FIELD_ASPECT = 2.2f

    /** 方向导航的判分（major `pickAdjacentRect`）。 */
    private data class Axis(
        val alongX: Boolean,
        val alongSign: Int,
    )

    private fun axisOf(direction: WallDirection): Axis = when (direction) {
        WallDirection.RIGHT -> Axis(alongX = true, alongSign = 1)
        WallDirection.LEFT -> Axis(alongX = true, alongSign = -1)
        WallDirection.DOWN -> Axis(alongX = false, alongSign = 1)
        WallDirection.UP -> Axis(alongX = false, alongSign = -1)
    }

    fun overlaps(first: WallBounds, second: WallBounds): Boolean =
        first.left < second.right &&
            first.right > second.left &&
            first.top < second.bottom &&
            first.bottom > second.top

    fun toBounds(tile: QueueInstance): WallBounds = WallBounds(
        left = tile.x,
        right = tile.x + tile.width,
        top = tile.y,
        bottom = tile.y + tile.height,
    )

    fun getPitch(metrics: WallMetrics): Float = metrics.cellSize + metrics.gap

    fun geometry(totalEntries: Int, metrics: WallMetrics): LatticeGeometry {
        val pitch = getPitch(metrics)
        val blockWidth = BravaisMetrics.BLOCK_COLS * pitch
        val blockHeight = BravaisMetrics.BLOCK_ROWS * pitch
        val blocks = max(1, ceil(max(0, totalEntries).toFloat() / BravaisMetrics.SLOTS_PER_BLOCK).toInt())
        val blocksPerRow = if (blocks <= 1) {
            1
        } else {
            max(
                1,
                round(sqrt(FIELD_ASPECT * blocks * BravaisMetrics.BLOCK_ROWS / BravaisMetrics.BLOCK_COLS)).toInt(),
            )
        }
        val blockRows = ceil(blocks.toFloat() / blocksPerRow).toInt()
        return LatticeGeometry(
            blocksPerRow = blocksPerRow,
            blockRows = blockRows,
            cellSlots = blocksPerRow * blockRows * BravaisMetrics.SLOTS_PER_BLOCK,
            cellWidth = blocksPerRow * blockWidth,
            cellHeight = blockRows * blockHeight,
            blockWidth = blockWidth,
            blockHeight = blockHeight,
        )
    }

    /**
     * 在无界块坐标（绝对列、行）和块内槽位上的那张海报。
     * 模板按块在周期里的位置选，所以格子是周期的；周期只贡献一个平移。
     */
    private fun buildInstance(
        geometry: LatticeGeometry,
        totalEntries: Int,
        absoluteColumn: Int,
        absoluteRow: Int,
        slotIndex: Int,
        metrics: WallMetrics,
    ): QueueInstance {
        val repeatX = Math.floorDiv(absoluteColumn, geometry.blocksPerRow)
        val repeatY = Math.floorDiv(absoluteRow, geometry.blockRows)
        val localColumn = absoluteColumn - repeatX * geometry.blocksPerRow
        val localRow = absoluteRow - repeatY * geometry.blockRows
        val cellSlot = (localRow * geometry.blocksPerRow + localColumn) * BravaisMetrics.SLOTS_PER_BLOCK + slotIndex
        val slot = BravaisWall.template(localColumn, localRow)[slotIndex]
        val pitch = getPitch(metrics)
        return QueueInstance(
            instanceId = "$cellSlot:$repeatX:$repeatY",
            queueIndex = cellSlot % totalEntries,
            cellSlot = cellSlot,
            repeatX = repeatX,
            repeatY = repeatY,
            x = repeatX * geometry.cellWidth + localColumn * geometry.blockWidth + slot.x * pitch,
            y = repeatY * geometry.cellHeight + localRow * geometry.blockHeight + slot.y * pitch,
            width = slot.cols * pitch - metrics.gap,
            height = slot.rows * pitch - metrics.gap,
        )
    }

    /** 实例所在的绝对块坐标（方向导航一步步跨过它）。 */
    fun instanceBlock(geometry: LatticeGeometry, instance: QueueInstance): Triple<Int, Int, Int> {
        val blockInCell = Math.floorDiv(instance.cellSlot, BravaisMetrics.SLOTS_PER_BLOCK)
        val column = instance.repeatX * geometry.blocksPerRow + (blockInCell % geometry.blocksPerRow)
        val row = instance.repeatY * geometry.blockRows + Math.floorDiv(blockInCell, geometry.blocksPerRow)
        val slotIndex = instance.cellSlot % BravaisMetrics.SLOTS_PER_BLOCK
        return Triple(column, row, slotIndex)
    }

    /** 指定块坐标与槽位上的海报；块坐标可以为负。 */
    fun locateInstanceAt(
        geometry: LatticeGeometry,
        totalEntries: Int,
        absoluteColumn: Int,
        absoluteRow: Int,
        slotIndex: Int,
        metrics: WallMetrics,
    ): QueueInstance? {
        if (totalEntries <= 0 || slotIndex < 0 || slotIndex >= BravaisMetrics.SLOTS_PER_BLOCK) return null
        return buildInstance(geometry, totalEntries, absoluteColumn, absoluteRow, slotIndex, metrics)
    }

    /** 某首歌离世界坐标点最近的一张副本（一首歌在一格里可能有多个座位）。 */
    fun locateNearestInstance(
        geometry: LatticeGeometry,
        totalEntries: Int,
        queueIndex: Int,
        pointX: Float,
        pointY: Float,
        metrics: WallMetrics,
    ): QueueInstance? {
        if (totalEntries <= 0 || queueIndex < 0 || queueIndex >= totalEntries) return null

        var best: QueueInstance? = null
        var bestDistance = Float.POSITIVE_INFINITY

        var cellSlot = queueIndex
        while (cellSlot < geometry.cellSlots) {
            val blockInCell = Math.floorDiv(cellSlot, BravaisMetrics.SLOTS_PER_BLOCK)
            val localColumn = blockInCell % geometry.blocksPerRow
            val localRow = Math.floorDiv(blockInCell, geometry.blocksPerRow)
            val slotIndex = cellSlot % BravaisMetrics.SLOTS_PER_BLOCK
            val base = buildInstance(geometry, totalEntries, localColumn, localRow, slotIndex, metrics)
            val repeatX = round((pointX - base.x - base.width / 2f) / geometry.cellWidth).toInt()
            val repeatY = round((pointY - base.y - base.height / 2f) / geometry.cellHeight).toInt()
            val candidate = buildInstance(
                geometry,
                totalEntries,
                repeatX * geometry.blocksPerRow + localColumn,
                repeatY * geometry.blockRows + localRow,
                slotIndex,
                metrics,
            )
            val dx = candidate.x + candidate.width / 2f - pointX
            val dy = candidate.y + candidate.height / 2f - pointY
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                best = candidate
            }
            cellSlot += totalEntries
        }

        return best
    }

    /** 与视口相交的海报：开销随屏幕内容增长，与队列长度无关。 */
    fun layoutLattice(
        geometry: LatticeGeometry,
        totalEntries: Int,
        bounds: WallBounds,
        overscan: Float,
        metrics: WallMetrics,
    ): List<QueueInstance> {
        if (totalEntries <= 0 || geometry.blockWidth <= 0f || geometry.blockHeight <= 0f) return emptyList()

        val view = WallBounds(
            left = bounds.left - overscan,
            right = bounds.right + overscan,
            top = bounds.top - overscan,
            bottom = bounds.bottom + overscan,
        )
        val fromColumn = floor(view.left / geometry.blockWidth).toInt()
        val toColumn = floor(view.right / geometry.blockWidth).toInt()
        val fromRow = floor(view.top / geometry.blockHeight).toInt()
        val toRow = floor(view.bottom / geometry.blockHeight).toInt()
        val result = ArrayList<QueueInstance>()

        for (row in fromRow..toRow) {
            for (column in fromColumn..toColumn) {
                for (slotIndex in 0 until BravaisMetrics.SLOTS_PER_BLOCK) {
                    val instance = buildInstance(geometry, totalEntries, column, row, slotIndex, metrics)
                    if (!overlaps(toBounds(instance), view)) continue
                    result += instance
                    if (result.size >= MAX_RENDERED_INSTANCES) return result
                }
            }
        }

        return result
    }

    /**
     * 展开 [active] 时它所在块里全部卡片的新矩形；块的占位不变，
     * 块外不动，块内按让位表重排。
     */
    fun layoutExpandedBlock(
        geometry: LatticeGeometry,
        totalEntries: Int,
        active: QueueInstance,
        metrics: WallMetrics,
    ): Map<String, ReflowTile> {
        val result = HashMap<String, ReflowTile>()
        if (totalEntries <= 0) return result

        val (blockColumn, blockRow, blockSlot) = instanceBlock(geometry, active)
        val localColumn = blockColumn - active.repeatX * geometry.blocksPerRow
        val localRow = blockRow - active.repeatY * geometry.blockRows
        val reflow = BravaisReflow.reflow(localColumn, localRow, blockSlot) ?: return result

        val pitch = getPitch(metrics)
        val originX = active.repeatX * geometry.cellWidth + localColumn * geometry.blockWidth
        val originY = active.repeatY * geometry.cellHeight + localRow * geometry.blockHeight
        val blockInCell = localRow * geometry.blocksPerRow + localColumn

        for (slotIndex in 0 until BravaisMetrics.SLOTS_PER_BLOCK) {
            val slot = reflow[slotIndex]
            val cellSlot = blockInCell * BravaisMetrics.SLOTS_PER_BLOCK + slotIndex
            result["$cellSlot:${active.repeatX}:${active.repeatY}"] = ReflowTile(
                instanceId = "$cellSlot:${active.repeatX}:${active.repeatY}",
                x = originX + slot.x * pitch,
                y = originY + slot.y * pitch,
                width = slot.cols * pitch - metrics.gap,
                height = slot.rows * pitch - metrics.gap,
            )
        }

        return result
    }

    /** [from] 所在块及周围八块里的全部海报：方向键一步可能落到的候选。 */
    fun locateStepCandidates(
        geometry: LatticeGeometry,
        totalEntries: Int,
        from: QueueInstance,
        metrics: WallMetrics,
    ): List<QueueInstance> {
        val (originColumn, originRow, _) = instanceBlock(geometry, from)
        val candidates = ArrayList<QueueInstance>()
        for (row in originRow - 1..originRow + 1) {
            for (column in originColumn - 1..originColumn + 1) {
                for (slotIndex in 0 until BravaisMetrics.SLOTS_PER_BLOCK) {
                    val candidate = locateInstanceAt(geometry, totalEntries, column, row, slotIndex, metrics)
                    if (candidate != null) candidates += candidate
                }
            }
        }
        return candidates
    }

    /** 方向导航的判分：候选必须整张在行进方向前面；越近越好，横向错开与不在一条带上都扣分。 */
    private fun <T> pickAdjacentRect(
        source: WallBounds,
        candidates: List<Pair<T, WallBounds>>,
        direction: WallDirection,
        metrics: WallMetrics,
    ): T? {
        val axis = axisOf(direction)
        val missPenalty = metrics.cellSize + metrics.gap
        var best: T? = null
        var bestScore = Float.POSITIVE_INFINITY
        var bestCross = Float.POSITIVE_INFINITY

        fun center(rect: WallBounds, along: Boolean): Float =
            if (along == axis.alongX) (rect.left + rect.right) / 2f else (rect.top + rect.bottom) / 2f

        for ((value, rect) in candidates) {
            val step = if (axis.alongSign == 1) {
                if (axis.alongX) rect.left - source.right else rect.top - source.bottom
            } else {
                if (axis.alongX) source.left - rect.right else source.top - rect.bottom
            }
            if (step < 0f) continue

            val overlap = if (axis.alongX) {
                min(source.bottom, rect.bottom) - max(source.top, rect.top)
            } else {
                min(source.right, rect.right) - max(source.left, rect.left)
            }
            val score = step + if (overlap > 0f) 0f else -overlap * 2f + missPenalty
            val crossDelta = abs(center(rect, !axis.alongX) - center(source, !axis.alongX))
            if (score < bestScore || (score == bestScore && crossDelta < bestCross)) {
                bestScore = score
                bestCross = crossDelta
                best = value
            }
        }

        return best
    }

    /**
     * 一步方向键应落到哪张海报：在 [candidates] 中按 `pickAdjacentRect` 打分。
     * 展开块里的海报已被重排，有 [rendered] 覆盖矩形时按实际绘制的矩形导航。
     */
    fun pickAdjacentInstance(
        from: QueueInstance,
        direction: WallDirection,
        candidates: List<QueueInstance>,
        metrics: WallMetrics,
        rendered: Map<String, ReflowTile> = emptyMap(),
    ): QueueInstance? {
        fun drawn(instance: QueueInstance, rect: ReflowTile?): WallBounds = if (rect != null) {
            WallBounds(rect.x, rect.x + rect.width, rect.y, rect.y + rect.height)
        } else {
            toBounds(instance)
        }
        val source = drawn(from, rendered[from.instanceId])
        val scored = candidates
            .filter { it.instanceId != from.instanceId }
            .map { it to drawn(it, rendered[it.instanceId]) }
        return pickAdjacentRect(source, scored, direction, metrics)
    }

    /** 方向键一步：扫描当前块及周围八块。 */
    fun findAdjacentInstance(
        from: QueueInstance,
        direction: WallDirection,
        geometry: LatticeGeometry,
        totalEntries: Int,
        metrics: WallMetrics,
        rendered: Map<String, ReflowTile> = emptyMap(),
    ): QueueInstance? {
        if (totalEntries <= 0) return null
        return pickAdjacentInstance(
            from = from,
            direction = direction,
            candidates = locateStepCandidates(geometry, totalEntries, from, metrics),
            metrics = metrics,
            rendered = rendered,
        )
    }

    /** 还没聚焦任何卡时，从画面上现有的海报里找离点最近的那张作为焦点起点。 */
    fun <T : Any> findNearestInstance(instances: List<T>, pointX: Float, pointY: Float, rectOf: (T) -> ReflowTile): T? {
        var best: T? = null
        var bestDistance = Float.POSITIVE_INFINITY
        for (instance in instances) {
            val rect = rectOf(instance)
            val dx = rect.x + rect.width / 2f - pointX
            val dy = rect.y + rect.height / 2f - pointY
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                best = instance
            }
        }
        return best
    }
}
