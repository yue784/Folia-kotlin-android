package dev.folia.gl

/**
 * 极简 shelf（货架）装箱器，用于把文字/RLE 片段排进一张固定尺寸的图集。
 *
 * 为什么自己写而不是引依赖：文字图集的排布规则要与"图集只增不改"的纹理上传配合，
 * 需求就是「给定一个矩形，找一块不重叠的位置」，shelf 算法 60 行足够，且可以
 * 在 JVM 单测里完整验证（没有 GL / Android 依赖）。
 *
 * 规则（与常见 shelf packer 一致）：
 *  - 每个货架有固定高度，物品按行优先放；
 *  - 放不下就开新货架，新货架从已用高度往下排；
 *  - 物品四周留 [paddingPx]，避免线性过滤把相邻字形吸过来。
 */
class ShelfPacker(
    val width: Int,
    val height: Int,
    val paddingPx: Int = 1,
) {
    data class Slot(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
    )

    private class Shelf(val y: Int, val height: Int) {
        var cursorX: Int = 0
    }

    private val shelves = ArrayList<Shelf>()
    private var usedHeight = 0

    /** 已占用的总高度，调试/测试用。 */
    val packedHeight: Int get() = usedHeight

    fun reset() {
        shelves.clear()
        usedHeight = 0
    }

    /**
     * 尝试放一个 [w]×[h] 的矩形，返回含 padding 后的内容区域（不含 padding）。
     * 图集空间不足时返回 null，调用方负责重建/清空图集。
     */
    fun pack(w: Int, h: Int): Slot? {
        if (w <= 0 || h <= 0) return null
        val outerW = w + paddingPx * 2
        val outerH = h + paddingPx * 2
        if (outerW > width || outerH > height) return null

        for (shelf in shelves) {
            if (outerH <= shelf.height && shelf.cursorX + outerW <= width) {
                val x = shelf.cursorX + paddingPx
                val y = shelf.y + paddingPx
                shelf.cursorX += outerW
                return Slot(x, y, w, h)
            }
        }

        if (usedHeight + outerH > height) return null
        val shelf = Shelf(y = usedHeight, height = outerH)
        shelves += shelf
        usedHeight += outerH
        val x = paddingPx
        val y = shelf.y + paddingPx
        shelf.cursorX = outerW
        return Slot(x, y, w, h)
    }
}
