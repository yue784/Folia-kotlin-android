package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.min

/**
 * 队列拼贴（Lattice）布局 —— 契约 18 号 §4.6 / 20 号 §4.3，纯计算。
 *
 * 三种形态（设置项 `lattice_wall_form`）：
 *  - [LatticeWallForm.WALL]：海报墙 / 歌词墙（默认）。12 列密排的拼贴块（几何见 [LatticeWall]），
 *    点开的卡原地长成 6×6、同块邻卡重新让位，墙本身不离开 —— 与 sonnet 的队列拼贴一致。
 *  - [LatticeWallForm.POSTER]：浮卡拼贴。双列（宽屏多列）错落网格，点当前卡在墙中央浮起一张大卡。
 *  - [LatticeWallForm.RADIO]：电台。当前卡居中，左右各露一张，其余藏到屏外；
 *    对应 sonnet `radio/RadioWall` 的"环形卡"在触屏上的降级（一次只正视一张）。
 *
 * 这里只算「卡片落在哪、多大、多亮」，不含任何配色与交互；UI 只按结果摆位。
 */
enum class LatticeWallForm(val id: String) {
    POSTER("poster"),
    WALL("wall"),
    RADIO("radio"),
    ;

    companion object {
        fun fromId(id: String?): LatticeWallForm = entries.firstOrNull { it.id == id } ?: WALL
    }
}

/** 「按下播放后进入哪个视图」（设置项 `playback_entry_view`，sonnet `PlaybackEntryView`）。 */
enum class PlaybackEntryView(val id: String) {
    /** 播放页（默认）。 */
    PLAYER("player"),

    /** 队列拼贴（歌词墙：卡片在墙里原地展开）。 */
    LATTICE("lattice"),

    /** 停在原地，只出声。 */
    STAY("stay"),
    ;

    companion object {
        fun fromId(id: String?): PlaybackEntryView = entries.firstOrNull { it.id == id } ?: PLAYER
    }
}

/** 海报墙的一张卡（单位 dp，相对内容区左上角）。 */
data class LatticeTile(
    /** 队列下标；同一首可能因无限拼贴出现多次，UI 用 (index, 副本序号) 作 key。 */
    val index: Int,
    val column: Int,
    val row: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    /** 列错落带来的固定倾角（度），奇偶列相反，幅度 ±[LatticeLayout.MAX_TILT]。 */
    val tiltDeg: Float,
)

/** 电台形态的一张卡：相对屏幕中心的偏移、缩放与透明度。 */
data class LatticeRadioTile(
    val index: Int,
    val offset: Int,
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val scale: Float,
    val alpha: Float,
)

object LatticeLayout {

    /** 海报宽高比（高 / 宽）：3:4 略竖，接近实体唱片封套。 */
    const val POSTER_ASPECT = 1.36f

    /** 列错落的基础幅度（dp）。 */
    const val STAGGER = 28f

    /** 列倾角上限（度）——只是"贴得随意"的一点点，不夸张。 */
    const val MAX_TILT = 1.6f

    /** 手机竖屏两列；平板三列；再宽四列（与 grid 的最小卡宽一致）。 */
    fun columnsFor(viewportWidthDp: Float): Int = when {
        viewportWidthDp < 600f -> 2
        viewportWidthDp < 1000f -> 3
        else -> 4
    }

    /** 列倾角：偶数列右倾、奇数列左倾，幅度随列宽微调。 */
    fun tiltFor(column: Int): Float =
        if (column % 2 == 0) MAX_TILT else -MAX_TILT

    /**
     * 海报墙布局。
     *
     * @param count 队列长度
     * @param viewportWidthDp 内容区宽度（已扣掉安全区）
     * @param margin 左右留白
     * @param gutter 卡间距
     * @param columns 列数，默认按宽度推
     */
    fun poster(
        count: Int,
        viewportWidthDp: Float,
        margin: Float = 16f,
        gutter: Float = 12f,
        columns: Int = columnsFor(viewportWidthDp),
    ): List<LatticeTile> {
        if (count <= 0 || viewportWidthDp <= 0f) return emptyList()
        val cols = columns.coerceAtLeast(1)
        val colWidth = ((viewportWidthDp - margin * 2f - gutter * (cols - 1)) / cols).coerceAtLeast(1f)
        val height = colWidth * POSTER_ASPECT
        // 每列自己的"已用高度"：奇数列先垫一段错落，读完两列时高度天然不齐。
        val used = FloatArray(cols) { if (it % 2 == 1) STAGGER else 0f }
        return List(count) { i ->
            val column = i % cols
            val row = i / cols
            val y = used[column]
            used[column] = y + height + gutter
            LatticeTile(
                index = i,
                column = column,
                row = row,
                x = margin + column * (colWidth + gutter),
                y = y,
                width = colWidth,
                height = height,
                tiltDeg = tiltFor(column),
            )
        }
    }

    /** 海报墙的内容总高（最矮的一列也算满，保证最后一张不被截断）。 */
    fun posterContentHeight(
        count: Int,
        viewportWidthDp: Float,
        margin: Float = 16f,
        gutter: Float = 12f,
        columns: Int = columnsFor(viewportWidthDp),
    ): Float {
        val tiles = poster(count, viewportWidthDp, margin, gutter, columns)
        if (tiles.isEmpty()) return 0f
        return tiles.maxOf { it.y + it.height } + margin
    }

    /** 电台形态视野半径：中心左右各 2 张。 */
    const val RADIO_VISIBLE_EACH_SIDE = 2

    /**
     * 电台布局：围绕 [current] 取前后各 [RADIO_VISIBLE_EACH_SIDE] 张（循环），
     * 越远越小越淡。返回顺序按 offset 升序（左 → 右）。
     */
    fun radio(
        count: Int,
        current: Int,
        viewportWidthDp: Float,
        viewportHeightDp: Float,
    ): List<LatticeRadioTile> {
        if (count <= 0) return emptyList()
        val center = current.coerceIn(0, count - 1)
        val cardWidth = min(viewportWidthDp * 0.62f, 340f).coerceAtLeast(120f)
        val cardHeight = cardWidth * POSTER_ASPECT
        val spacing = cardWidth * 0.72f
        val cx = viewportWidthDp / 2f
        val cy = viewportHeightDp / 2f
        return (-RADIO_VISIBLE_EACH_SIDE..RADIO_VISIBLE_EACH_SIDE).map { offset ->
            // 队列两端循环：第 -1 张就是最后一首。
            val index = ((center + offset) % count + count) % count
            val distance = abs(offset)
            LatticeRadioTile(
                index = index,
                offset = offset,
                centerX = cx + offset * spacing,
                centerY = cy + distance * 16f,
                width = cardWidth,
                height = cardHeight,
                scale = 1f - distance * 0.16f,
                alpha = 1f - distance * 0.3f,
            )
        }
    }

    /**
     * 电台形态点哪张算选中：看点击点离各卡中心最近的可见卡。
     * 返回队列下标；点太远（超过卡宽一半）返回 null，交给"点空白"处理。
     */
    fun radioHit(
        tiles: List<LatticeRadioTile>,
        x: Float,
        y: Float,
    ): Int? = tiles
        .filter { abs(x - it.centerX) <= it.width * it.scale / 2f && abs(y - it.centerY) <= it.height * it.scale / 2f }
        .minByOrNull { abs(x - it.centerX) }
        ?.index
}
