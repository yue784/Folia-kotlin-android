package dev.folia.domain.model

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/**
 * bravais 墙面几何与透光面（契约 12 号 §2 / §3 / §7，纯计算）。
 *
 * 源码依据（sonnet 侧）：
 * - `components/wall/blockTemplates.ts`：一块 = 12×8 格、12 个 slot 的模板（4 套 × 4 种镜像 = 16 种朝向）；
 * - `components/wall/wallSlots.ts`：slot 世界坐标 = 块坐标 × 12 格 + 模板偏移，宽高 = 格数 × pitch − GAP；
 * - `components/wall/startTile.ts`：无限拼贴的周期与起点偏移（内容在整块周期上循环）；
 * - `components/wall/blockReservedSlots.ts`：部分透明档每块扣下 k 个 slot 当窗（哈希定序 + 固定洗牌）；
 * - `library/suites/bravais/bravaisLook.ts`：每个 slot 的面（content / wall / window / heading）。
 *
 * 这里**不出现**「砖块」概念：墙就是这张 slot 网格 + 纯色底（契约 12 号 §2 的勘误）。
 */
object BravaisMetrics {
    /** 一格（bravaisConstants.BRAVAIS_METRICS.cellSize）。 */
    const val CELL = 128f

    /** 格缝（同上 gap）。 */
    const val GAP = 8f

    const val BLOCK_COLS = 12
    const val BLOCK_ROWS = 8
    const val SLOTS_PER_BLOCK = 12

    /** 相邻两格的间距 = cellSize + gap。 */
    const val PITCH = CELL + GAP

    /** 一块（12×8 格）的世界尺寸（dp）。 */
    val blockWidth: Float = BLOCK_COLS * PITCH
    val blockHeight: Float = BLOCK_ROWS * PITCH

    /** 朝向数 = 4 套模板 × 4 种镜像。 */
    const val ORIENTATION_COUNT = 16

    /**
     * 相机基准档（对齐 major `bravaisConstants.getBravaisScale` / `PosterWall.getScale`）：
     * - [BravaisScalePolicy.BRAVAIS]：首页 / 集合页 0.52 / 0.64 / 0.76（major 0.8.4 与 Lattice 同档）；
     * - [BravaisScalePolicy.LATTICE]：队列拼贴 0.52 / 0.64 / 0.76，短边 < 480 压回 0.52。
     */
    fun scaleFor(
        viewportWidthDp: Float,
        viewportHeightDp: Float,
        policy: BravaisScalePolicy = BravaisScalePolicy.BRAVAIS,
    ): Float = when (policy) {
        BravaisScalePolicy.BRAVAIS -> when {
            viewportWidthDp < 640f -> 0.52f
            viewportWidthDp < 1100f -> 0.64f
            else -> 0.76f
        }
        // 只看宽度会把手机横屏（宽 700~900）判进桌面档：磁贴大 23%，可见范围反而小一截。
        // 短边压回竖屏档（PosterWall.tsx 的 `Math.min(width, height) < 480`）。
        BravaisScalePolicy.LATTICE -> {
            val byWidth = when {
                viewportWidthDp < 640f -> 0.52f
                viewportWidthDp < 1100f -> 0.64f
                else -> 0.76f
            }
            if (min(viewportWidthDp, viewportHeightDp) < 480f) min(byWidth, 0.52f) else byWidth
        }
    }

    /** 只给宽度时的便捷重载（bravais 档，不看短边）。 */
    fun scaleFor(viewportWidthDp: Float): Float =
        scaleFor(viewportWidthDp, Float.MAX_VALUE, BravaisScalePolicy.BRAVAIS)

    /** 整层倾斜角（bravaisConstants.BRAVAIS_TILT_DEG）：home 不转，集合 −4°，海报 −10°。 */
    const val TILT_HOME = 0f
    const val TILT_COLLECTION = -4f
    const val TILT_POSTER = -10f
}

/** 模板里一个 slot 的矩形（单位：格）。 */
data class BravaisSlotRect(val x: Int, val y: Int, val cols: Int, val rows: Int)

/** 墙上的一个槽位（单位：世界 dp）。卡片就画在这里——它不是浮在墙上的独立一层。 */
data class BravaisSlot(
    val key: String,
    val column: Int,
    val row: Int,
    val slotIndex: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
) {
    val centerX: Float get() = x + width / 2f
    val centerY: Float get() = y + height / 2f

    /** 占用的格数（cols × rows；`wallSlots.toWallSlot` 的 area）：有限墙 rank 评分按它奖励大格。 */
    val area: Int
        get() {
            val cols = round((width + BravaisMetrics.GAP) / BravaisMetrics.PITCH).toInt()
            val rows = round((height + BravaisMetrics.GAP) / BravaisMetrics.PITCH).toInt()
            return cols * rows
        }
}

/** 磁贴的面（bravaisLook.BravaisTileKind）。卡片只是其中一种面。 */
enum class BravaisTileKind { CONTENT, WALL, WINDOW, HEADING }

/** 相机基准档的取数来源：首页 / 集合页一套，队列拼贴（Lattice）一套，两边数值本就不同。 */
enum class BravaisScalePolicy { BRAVAIS, LATTICE }

/**
 * 墙面的排布风格。只决定「哪一块用哪套模板、块内哪个格放第几首」，不改变槽位几何本身
 * （模板集合仍是那 4 套 × 4 镜像）。
 *
 * - [GRID]：sonnet 原版。模板按 `column + row × 2` 线性递推，块内 slot 序号与序列序号一一对应。
 *   首页书脊、歌单 / 专辑 / 本地网格都用它——那几面墙是「书脊」，需要可预期的对齐。
 * - [SCATTER]：队列拼贴（Lattice）专用。模板哈希化 + 撞左邻 / 上邻顺移 + 块内落位移位，
 *   块与块之间不再按 4×2 周期复读同一套图案，同一首歌也不会总落在同一种形状的格子上。
 *
 * 加这个开关是因为上一轮把 SCATTER 直接写进了共用实现，首页和集合页跟着变了——那两面墙
 * 的排布本来就该是稳定的。
 */
enum class BravaisLayoutStyle { GRID, SCATTER }

/**
 * 世界层 transform（bravaisFrame.computeBravaisFrame 的纯数据部分）：
 * 屏幕 = 世界 × scale + (x, y)，再绕 (pivotX, pivotY) 转 tiltDeg。
 *
 * 墙（底板）与磁贴**共用这一份**——契约 12 号 B8 禁止把它们拆成两层各算各的。
 */
data class BravaisWorldTransform(
    val scale: Float,
    val x: Float,
    val y: Float,
    val tiltDeg: Float = 0f,
    val tiltPivotX: Float = 0f,
    val tiltPivotY: Float = 0f,
) {
    fun screenX(worldX: Float): Float = worldX * scale + x

    fun screenY(worldY: Float): Float = worldY * scale + y
}

/** 无限拼贴的周期（startTile.getWrapPeriod）：一个周期里有几个块、每块几个可用 slot。 */
data class BravaisWrapPeriod(val blocksPerRow: Int, val blockRows: Int, val perBlock: Int)

object BravaisWall {
    /** 4 套模板（blockTemplates.TEMPLATES）：每套正好铺满 12×8 的块，没有空隙、没有重叠。 */
    private val TEMPLATES: List<List<BravaisSlotRect>> = listOf(
        listOf(
            BravaisSlotRect(0, 0, 3, 2),
            BravaisSlotRect(3, 0, 6, 4),
            BravaisSlotRect(9, 0, 3, 2),
            BravaisSlotRect(0, 2, 3, 2),
            BravaisSlotRect(9, 2, 3, 4),
            BravaisSlotRect(0, 4, 4, 4),
            BravaisSlotRect(4, 4, 2, 2),
            BravaisSlotRect(6, 4, 3, 2),
            BravaisSlotRect(4, 6, 2, 2),
            BravaisSlotRect(6, 6, 2, 2),
            BravaisSlotRect(8, 6, 2, 2),
            BravaisSlotRect(10, 6, 2, 2),
        ),
        listOf(
            BravaisSlotRect(0, 0, 2, 3),
            BravaisSlotRect(2, 0, 2, 3),
            BravaisSlotRect(4, 0, 2, 3),
            BravaisSlotRect(6, 0, 6, 4),
            BravaisSlotRect(0, 3, 6, 2),
            BravaisSlotRect(6, 4, 2, 4),
            BravaisSlotRect(8, 4, 2, 4),
            BravaisSlotRect(10, 4, 2, 2),
            BravaisSlotRect(0, 5, 2, 3),
            BravaisSlotRect(2, 5, 2, 3),
            BravaisSlotRect(4, 5, 2, 3),
            BravaisSlotRect(10, 6, 2, 2),
        ),
        listOf(
            BravaisSlotRect(0, 0, 6, 4),
            BravaisSlotRect(6, 0, 6, 3),
            BravaisSlotRect(6, 3, 4, 3),
            BravaisSlotRect(10, 3, 2, 2),
            BravaisSlotRect(0, 4, 4, 2),
            BravaisSlotRect(4, 4, 2, 2),
            BravaisSlotRect(10, 5, 2, 3),
            BravaisSlotRect(0, 6, 2, 2),
            BravaisSlotRect(2, 6, 2, 2),
            BravaisSlotRect(4, 6, 2, 2),
            BravaisSlotRect(6, 6, 2, 2),
            BravaisSlotRect(8, 6, 2, 2),
        ),
        listOf(
            BravaisSlotRect(0, 0, 2, 2),
            BravaisSlotRect(2, 0, 2, 2),
            BravaisSlotRect(4, 0, 4, 3),
            BravaisSlotRect(8, 0, 2, 4),
            BravaisSlotRect(10, 0, 2, 4),
            BravaisSlotRect(0, 2, 2, 3),
            BravaisSlotRect(2, 2, 2, 2),
            BravaisSlotRect(4, 3, 4, 3),
            BravaisSlotRect(2, 4, 2, 2),
            BravaisSlotRect(8, 4, 4, 4),
            BravaisSlotRect(0, 5, 2, 3),
            BravaisSlotRect(2, 6, 6, 2),
        ),
    )

    private val MIX_X = 0x9e3779b1u.toInt()
    private val MIX_Y = 0x85ebca6bu.toInt()
    private val MIX_FOLD = 0x2c1b3c6du.toInt()

    private const val RESERVED_SEED = 0x5bd1e995

    /** 两个与 MIX_X/MIX_Y 不同的盐：让「选模板」「选镜像」「块内移位」三件事互不同步。 */
    private const val MIX_SALT_A = 0x1f3d5b7
    private const val MIX_SALT_B = 0x6a09e66
    private val RESERVED_X = 0x27d4eb2du.toInt()
    private val RESERVED_Y = 0x165667b1u.toInt()
    private val RESERVED_A = 0x85ebca6bu.toInt()
    private val RESERVED_B = 0xc2b2ae35u.toInt()

    /** 与 JS 的 `%` 一致：结果符号跟除数（负数块坐标也要落回 0..n−1）。 */
    private fun mod(value: Int, size: Int): Int = ((value % size) + size) % size

    private fun mixBlockCoords(column: Int, row: Int): UInt {
        var value = (column * MIX_X) xor (row * MIX_Y)
        value = (value xor (value ushr 15)) * MIX_FOLD
        value = value xor (value ushr 12)
        return value.toUInt()
    }

    /**
     * 一块的朝向（blockTemplates.getBlockOrientation）。
     *
     * - [BravaisLayoutStyle.GRID]：原版。模板按 `column + row × 2` 递推，相邻块必然不同；
     *   横向每 4 块、纵向每 2 块重来一遍——这是「书脊」需要的稳定性。
     * - [BravaisLayoutStyle.SCATTER]：模板哈希选、撞上左邻 / 上邻就顺移一位，镜像另换一组盐
     *   （免得镜像跟着模板同步变化，那反而更像规则纹理）。
     */
    fun orientation(column: Int, row: Int, style: BravaisLayoutStyle = BravaisLayoutStyle.GRID): Int {
        val template = when (style) {
            BravaisLayoutStyle.GRID -> mod(column + row * 2, TEMPLATES.size)
            BravaisLayoutStyle.SCATTER -> templateIndex(column, row)
        }
        val reflection = when (style) {
            BravaisLayoutStyle.GRID -> (mixBlockCoords(column, row) % 4u).toInt()
            BravaisLayoutStyle.SCATTER -> (mixBlockCoords(row - MIX_SALT_A, column + MIX_SALT_B) % 4u).toInt()
        }
        return template * 4 + reflection
    }

    private fun rawTemplate(column: Int, row: Int): Int =
        (mixBlockCoords(column, row) % TEMPLATES.size.toUInt()).toInt()

    /** 哈希选模板，撞上左邻 / 上邻就顺移一位（最多试满一圈）。 */
    private fun templateIndex(column: Int, row: Int): Int {
        var index = rawTemplate(column, row)
        repeat(TEMPLATES.size) {
            val clashLeft = column > 0 && index == rawTemplate(column - 1, row)
            val clashUp = row > 0 && index == rawTemplate(column, row - 1)
            if (!clashLeft && !clashUp) return index
            index = (index + 1) % TEMPLATES.size
        }
        return index
    }

    /** 模板套 + 镜像后的 12 个矩形（blockTemplates 的 4 种镜像：原样 / 左右翻 / 上下翻 / 双向翻）。 */
    fun template(column: Int, row: Int, style: BravaisLayoutStyle = BravaisLayoutStyle.GRID): List<BravaisSlotRect> {
        val orientation = orientation(column, row, style)
        val raw = TEMPLATES[orientation / 4]
        return when (orientation % 4) {
            0 -> raw
            1 -> raw.map { BravaisSlotRect(BravaisMetrics.BLOCK_COLS - it.x - it.cols, it.y, it.cols, it.rows) }
            2 -> raw.map { BravaisSlotRect(it.x, BravaisMetrics.BLOCK_ROWS - it.y - it.rows, it.cols, it.rows) }
            else -> raw.map {
                BravaisSlotRect(
                    BravaisMetrics.BLOCK_COLS - it.x - it.cols,
                    BravaisMetrics.BLOCK_ROWS - it.y - it.rows,
                    it.cols,
                    it.rows,
                )
            }
        }
    }

    /** 一块的 12 个 slot（世界 dp）。 */
    fun blockSlots(column: Int, row: Int, style: BravaisLayoutStyle = BravaisLayoutStyle.GRID): List<BravaisSlot> {
        val originX = column * BravaisMetrics.blockWidth
        val originY = row * BravaisMetrics.blockHeight
        return template(column, row, style).mapIndexed { index, rect ->
            val x = originX + rect.x * BravaisMetrics.PITCH
            val y = originY + rect.y * BravaisMetrics.PITCH
            BravaisSlot(
                key = "$column,$row,$index",
                column = column,
                row = row,
                slotIndex = index,
                x = x,
                y = y,
                width = rect.cols * BravaisMetrics.PITCH - BravaisMetrics.GAP,
                height = rect.rows * BravaisMetrics.PITCH - BravaisMetrics.GAP,
            )
        }
    }

    // ---- 部分透明档的结构窗（blockReservedSlots） ----

    private fun hashBlock(column: Int, row: Int): UInt {
        var value = (column * RESERVED_X) xor (row * RESERVED_Y) xor RESERVED_SEED
        value = (value xor (value ushr 15)) * RESERVED_A
        value = (value xor (value ushr 13)) * RESERVED_B
        return (value xor (value ushr 16)).toUInt()
    }

    /** mulberry32：一个够用的确定性 PRNG，只为跑一遍 Fisher–Yates。 */
    private fun mulberry32(seed: UInt): () -> Double {
        var state = seed.toInt()
        return {
            state += 0x6d2b79f5
            var t = (state xor (state ushr 15)) * (1 or state)
            t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
            ((t xor (t ushr 14)).toUInt().toDouble()) / 4294967296.0
        }
    }

    /**
     * 这一块的 slot 固定洗牌（与 k 无关）：k 每加一，只多扣一个 slot，不会整块重排。
     */
    fun slotShuffle(column: Int, row: Int): List<Int> {
        val order = MutableList(BravaisMetrics.SLOTS_PER_BLOCK) { it }
        val random = mulberry32(hashBlock(column, row))
        for (index in order.size - 1 downTo 1) {
            val swap = (random() * (index + 1)).toInt()
            val value = order[index]
            order[index] = order[swap]
            order[swap] = value
        }
        return order
    }

    /** 被扣下当窗的 slot 序号（洗牌的前 k 个）。 */
    fun reservedSlots(column: Int, row: Int, count: Int): List<Int> =
        if (count <= 0) emptyList() else slotShuffle(column, row).take(count)

    fun reservedMask(column: Int, row: Int, count: Int): BooleanArray {
        val mask = BooleanArray(BravaisMetrics.SLOTS_PER_BLOCK)
        reservedSlots(column, row, count).forEach { mask[it] = true }
        return mask
    }

    // ---- 无限拼贴（startTile） ----

    private const val FIELD_ASPECT = 2.2f

    fun wrapPeriod(itemCount: Int, reservedPerBlock: Int): BravaisWrapPeriod {
        val perBlock = BravaisMetrics.SLOTS_PER_BLOCK - reservedPerBlock.coerceIn(0, 6)
        val blocks = maxOf(1, ceil(maxOf(0, itemCount).toFloat() / perBlock).toInt())
        val blocksPerRow = if (blocks <= 1) {
            1
        } else {
            maxOf(
                1,
                round(
                    sqrt(
                        FIELD_ASPECT * blocks * BravaisMetrics.BLOCK_ROWS / BravaisMetrics.BLOCK_COLS,
                    ),
                ).toInt(),
            )
        }
        return BravaisWrapPeriod(blocksPerRow = blocksPerRow, blockRows = ceil(blocks.toFloat() / blocksPerRow).toInt(), perBlock = perBlock)
    }

    /**
     * 这个 slot 在循环序列里的位置（不含起点偏移）；窗位 / 空墙返回 null。
     * 每个周期都包含每一项至少一次，所以墙永远不会「没有内容」。
     */
    fun wrapIndex(
        slot: BravaisSlot,
        itemCount: Int,
        reservedPerBlock: Int,
        style: BravaisLayoutStyle = BravaisLayoutStyle.GRID,
    ): Int? {
        if (itemCount <= 0) return null
        val mask = if (reservedPerBlock > 0) reservedMask(slot.column, slot.row, reservedPerBlock) else null
        if (mask != null && mask[slot.slotIndex]) return null
        var within = 0
        if (mask != null) {
            for (index in 0 until slot.slotIndex) if (!mask[index]) within += 1
        } else {
            within = slot.slotIndex
        }
        val period = wrapPeriod(itemCount, reservedPerBlock)
        val blockInPeriod = mod(slot.row, period.blockRows) * period.blocksPerRow + mod(slot.column, period.blocksPerRow)
        // 块内再循环移位：同一首在不同块里落在不同形状的格子上。
        // 不加这层的话，某首歌在每一块里都占同一个序号，整墙看久了就是「这首总在大卡、那首总在小卡」。
        // 移位按块坐标哈希取，块内是双射（不会两首挤进同一格），所以最近槽位 / 起点对齐都仍然成立。
        // 只有队列拼贴吃这一层：书脊 / 集合页的块内落位要和索引一一对应，错开会让「第 N 首在第三块」
        // 这种位置关系失去意义。
        val seatShift = if (style == BravaisLayoutStyle.SCATTER) {
            (mixBlockCoords(slot.column + MIX_SALT_B, slot.row - MIX_SALT_A) % period.perBlock.toUInt()).toInt()
        } else {
            0
        }
        return (blockInPeriod * period.perBlock + (within + seatShift) % period.perBlock) % itemCount
    }

    /** 让 [start] 显示第 0 项所需的偏移（起点的循环位置取负）。 */
    fun startWrapOffset(
        start: BravaisSlot?,
        itemCount: Int,
        reservedPerBlock: Int,
        style: BravaisLayoutStyle = BravaisLayoutStyle.GRID,
    ): Int {
        if (start == null) return 0
        val index = wrapIndex(start, itemCount, reservedPerBlock, style) ?: return 0
        return mod(-index, itemCount)
    }

    /** 这个 slot 此刻该显示的条目下标（null = 空墙 / 窗）。 */
    fun itemIndex(
        slot: BravaisSlot,
        itemCount: Int,
        reservedPerBlock: Int,
        wrapOffset: Int,
        style: BravaisLayoutStyle = BravaisLayoutStyle.GRID,
    ): Int? {
        val index = wrapIndex(slot, itemCount, reservedPerBlock, style) ?: return null
        return mod(index + wrapOffset, itemCount)
    }

    /**
     * 第 [itemIndex] 项在墙上、离世界点 ([nearX], [nearY]) 最近的那个副本。
     *
     * 无限墙的每一项在每个周期里出现一次。这里先把「最近的周期副本」定出来（视点换算到
     * 第几个周期），再在该周期的所有块里找显示这一项的 slot；返回的 slot 与 `blockSlots`
     * 生成的是同一个（key 能直接对上展开卡的槽位），可以拿它的中心去摆相机。
     *
     * 用途：进队列拼贴时把镜头带到正在播的那首上（sonnet `useLatticePlaybackFocus`
     * 的 `layout.nearest(...)`），而不是停在打开时的原点。
     */
    fun nearestSlotFor(
        itemIndex: Int,
        itemCount: Int,
        reservedPerBlock: Int,
        nearX: Float,
        nearY: Float,
        style: BravaisLayoutStyle = BravaisLayoutStyle.GRID,
    ): BravaisSlot? {
        if (itemCount <= 0 || itemIndex !in 0 until itemCount) return null
        val reserved = reservedPerBlock.coerceIn(0, 6)
        val period = wrapPeriod(itemCount, reserved)
        val periodWidth = BravaisMetrics.blockWidth * period.blocksPerRow
        val periodHeight = BravaisMetrics.blockHeight * period.blockRows
        val cycleColumn = floor(nearX / periodWidth).toInt()
        val cycleRow = floor(nearY / periodHeight).toInt()

        // 要扫 3×3 个周期，不是视点所在的那一个：视点贴着周期边界时，最近的副本完全可能在
        // 隔壁周期里（块内移位之后 slot 不再和坐标线性对应，这个边界更容易踩到）。
        var best: BravaisSlot? = null
        var bestDistance = Float.MAX_VALUE
        for (cycleX in -1..1) {
            for (cycleY in -1..1) {
                for (row in 0 until period.blockRows) {
                    for (column in 0 until period.blocksPerRow) {
                        val blockColumn = column + (cycleColumn + cycleX) * period.blocksPerRow
                        val blockRow = row + (cycleRow + cycleY) * period.blockRows
                        blockSlots(blockColumn, blockRow, style).forEach { slot ->
                            if (wrapIndex(slot, itemCount, reserved, style) != itemIndex) return@forEach
                            val dx = slot.centerX - nearX
                            val dy = slot.centerY - nearY
                            val distance = dx * dx + dy * dy
                            if (distance < bestDistance) {
                                bestDistance = distance
                                best = slot
                            }
                        }
                    }
                }
            }
        }
        return best
    }

    // ---- 面（bravaisLook） ----

    /** 没有内容时：结构窗是窗，其余是空画框（无限墙不会出现「加载中整面透」）。 */
    fun tileKind(hasItem: Boolean, reserved: Boolean): BravaisTileKind = when {
        hasItem -> BravaisTileKind.CONTENT
        reserved -> BravaisTileKind.WINDOW
        else -> BravaisTileKind.WALL
    }

    /** 全透明档：内容磁贴不画封面、只留标题（也是窗）。 */
    fun isSeeThrough(look: LibraryWallLook, kind: BravaisTileKind): Boolean =
        look == LibraryWallLook.CLEAR && kind == BravaisTileKind.CONTENT

    /** 底板在它上面挖洞（窗，或全透明档里透着的内容磁贴）。 */
    fun isPlateHole(kind: BravaisTileKind, seeThrough: Boolean): Boolean =
        kind == BravaisTileKind.WINDOW || seeThrough

    /** 透光档才画块底板；实色档的墙面就是根节点底色。 */
    fun drawsPlates(look: LibraryWallLook): Boolean = look != LibraryWallLook.SOLID
}
