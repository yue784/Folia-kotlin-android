package dev.folia.domain.playerpanel

/**
 * 弹层定位（对齐 major `modal/settings/kit/popoverPlace.ts` 的 `placePopover`）——纯数值，单位 px。
 *
 * 输入锚点（触发按钮）、弹层实际高度、容器（面板玻璃外壳）在窗口坐标里的矩形；
 * 输出弹层相对窗口的 `left / top` 与可用的 `maxHeight`。
 *
 * - 默认放在锚点下方 `gap` 处；下方放不下且上方更宽裕时翻到上方；
 * - `fill = true` 时横向铺满容器（两侧各留 `gutter`），与上游 `QuickEffectPicker` 一致；
 * - 上方 / 下方都放不下时选更宽裕的一侧，并把 `maxHeight` 交给层内滚动。
 */
object PopoverPlacement {
    /** 锚点与弹层之间的缝（`POPOVER_GAP`）。 */
    const val GAP = 6f
    /** 弹层离容器边缘的留白（`POPOVER_GUTTER`）。 */
    const val GUTTER = 8f

    data class Box(val left: Float, val top: Float, val width: Float, val height: Float) {
        val right: Float get() = left + width
        val bottom: Float get() = top + height
    }

    enum class Side { UNDER, OVER }

    data class Place(val side: Side, val left: Float, val top: Float, val maxHeight: Float)

    /** 锚点下方 / 上方到容器内留白的可用高度。 */
    data class Rooms(val under: Float, val over: Float) {
        val max: Float get() = maxOf(under, over)
    }

    fun rooms(
        anchor: Box,
        container: Box,
        gap: Float = GAP,
        gutter: Float = GUTTER,
    ): Rooms = Rooms(
        under = (container.bottom - gutter - (anchor.bottom + gap)).coerceAtLeast(0f),
        over = (anchor.top - gap - (container.top + gutter)).coerceAtLeast(0f),
    )

    fun place(
        anchor: Box,
        layerHeight: Float,
        container: Box,
        fill: Boolean = true,
        gap: Float = GAP,
        gutter: Float = GUTTER,
    ): Place {
        val rooms = rooms(anchor, container, gap, gutter)
        val roomUnder = rooms.under
        val roomOver = rooms.over
        val side = if (layerHeight <= roomUnder || (layerHeight > roomOver && roomUnder >= roomOver)) {
            Side.UNDER
        } else {
            Side.OVER
        }
        val maxHeight = if (side == Side.UNDER) roomUnder else roomOver
        val top = if (side == Side.UNDER) {
            anchor.bottom + gap
        } else {
            anchor.top - gap - layerHeight.coerceAtMost(maxHeight)
        }
        val left = if (fill) {
            container.left + gutter
        } else {
            val maxLeft = container.right - gutter - anchor.width
            (anchor.left).coerceIn(container.left + gutter, maxOf(container.left + gutter, maxLeft))
        }
        return Place(side = side, left = left, top = top, maxHeight = maxHeight)
    }

    /** `fill` 模式下的弹层宽度：容器宽减两侧留白。 */
    fun fillWidth(container: Box, gutter: Float = GUTTER): Float =
        (container.width - 2 * gutter).coerceAtLeast(0f)
}
