package dev.folia.player.ui.player.lyric.diorama

import dev.folia.domain.lyrics.diorama.DioramaConst
import dev.folia.domain.lyrics.diorama.VisibleLineEntry

/**
 * 邻行文字栅格缓存的 GL 线程版（上游 `dioramaLineRasterCache.ts`）。
 *
 * 上游在 React effect 里用 rAF 每帧最多栅格 [DioramaConst.NEIGHBOR_RASTER_BUDGET] 行，避免切歌时
 * 一次性栅格所有新行的卡顿。本端没有 rAF，直接把 [sync] 放到 GL 渲染帧里调用，行为一致：
 *  - fontSpec / linesEpoch 变化 → dispose 全部纹理并重建；
 *  - 不再需要的行 → dispose；
 *  - missing 的行按插入序每帧最多建 2 个，新行从雾里淡入，延迟数帧不可见。
 *
 * 纹理在 GL 线程创建/删除；context 重建时 [disposeAll] 后重建。
 */
internal class DioramaLineRasterCache(
    private val rasterizer: DioramaTextRasterizer,
    private val maxAnisotropy: Float,
) {
    data class Raster(
        val textureId: Int,
        val advancePx: Double,
        val fontPx: Int,
        val canvasWidthPx: Int,
        val canvasHeightPx: Int,
    ) {
        /** 整行的世界宽度（上游 worldWidth = advancePx * LINE_FONT_SIZE / fontPx）。 */
        val worldWidth: Double get() = advancePx * (DioramaConst.LINE_FONT_SIZE / fontPx)
        /** 每像素世界单位（plane 几何用）。 */
        val worldPerPx: Double get() = DioramaConst.LINE_FONT_SIZE / fontPx
        val planeWidth: Double get() = canvasWidthPx * worldPerPx
        val planeHeight: Double get() = canvasHeightPx * worldPerPx
    }

    private val rasters = LinkedHashMap<Int, Raster>()
    private var fontKey: String? = null
    private var epochKey: Int = -1
    private var lastVisible: List<VisibleLineEntry>? = null
    private var lastGlobal = -1
    private var pending = false

    /** 预取目标（当前窗口前再一行）：空闲帧提前栅格，换行时该行进入可见窗口即可直接命中。 */
    private var lookaheadIndex = -1
    private var lookaheadText: String = ""

    fun setLookahead(index: Int, text: String) {
        if (index == lookaheadIndex && text == lookaheadText) return
        lookaheadIndex = index
        lookaheadText = text
        // 触发下一帧重新检查 wanted/缺失（不直接在此删旧，sync 统一处理）。
        lastVisible = null
    }

    /** 每帧同步缓存；返回是否有新增（渲染器据此决定是否重排）。 */
    fun sync(
        visibleLines: List<VisibleLineEntry>,
        globalIndex: Int,
        fontKeyNow: String,
        linesEpoch: Int,
    ): Boolean {
        if (fontKey != fontKeyNow || epochKey != linesEpoch) {
            disposeAll()
            fontKey = fontKeyNow
            epochKey = linesEpoch
            pending = true
            lastVisible = null
        }
        // 稳态快路径：可见窗口、读头、字体/行 epoch 都没变且上一轮已补齐 → 什么都不做。
        if (!pending && visibleLines === lastVisible && globalIndex == lastGlobal) return false

        val wanted = LinkedHashSet<Int>()
        for (entry in visibleLines) {
            if (entry.line.fullText.isNotEmpty() && entry.index != globalIndex) wanted.add(entry.index)
        }
        val prefetchValid = lookaheadIndex >= 0 && lookaheadIndex != globalIndex &&
            lookaheadText.isNotEmpty() && visibleLines.none { it.index == lookaheadIndex }
        if (prefetchValid) wanted.add(lookaheadIndex)

        // 丢弃不再需要的（原地删，避免每帧建 stale/filter 列表）。
        val it = rasters.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key !in wanted) {
                DioramaGl.deleteTexture(e.value.textureId)
                it.remove()
            }
        }

        var built = 0
        var stillMissing = false
        for (index in wanted) {
            if (rasters.containsKey(index)) continue
            if (built >= DioramaConst.NEIGHBOR_RASTER_BUDGET) {
                stillMissing = true
                break
            }
            val text = if (index == lookaheadIndex && visibleLines.none { it.index == index }) {
                lookaheadText
            } else {
                var found: String? = null
                for (entry in visibleLines) {
                    if (entry.index == index) { found = entry.line.fullText; break }
                }
                found
            } ?: continue
            if (text.isEmpty()) continue
            val bmp = rasterizer.rasterLine(text)
            val textureId = DioramaGl.uploadTextBitmap(bmp.bitmap, maxAnisotropy)
            bmp.bitmap.recycle()
            rasters[index] = Raster(
                textureId = textureId,
                advancePx = bmp.advancePx,
                fontPx = bmp.fontPx,
                canvasWidthPx = bmp.canvasWidthPx,
                canvasHeightPx = bmp.canvasHeightPx,
            )
            built += 1
        }
        pending = stillMissing
        lastVisible = visibleLines
        lastGlobal = globalIndex
        return built > 0
    }

    /** 离场行同步补建（上游 ensureOutgoing）：不占每帧预算，避免 units→plane 的闪烁。 */
    fun ensureOutgoing(index: Int, visibleLines: List<VisibleLineEntry>) {
        if (rasters.containsKey(index)) return
        val entry = visibleLines.firstOrNull { it.index == index } ?: return
        if (entry.line.fullText.isEmpty()) return
        val bmp = rasterizer.rasterLine(entry.line.fullText)
        val textureId = DioramaGl.uploadTextBitmap(bmp.bitmap, maxAnisotropy)
        bmp.bitmap.recycle()
        rasters[index] = Raster(
            textureId = textureId,
            advancePx = bmp.advancePx,
            fontPx = bmp.fontPx,
            canvasWidthPx = bmp.canvasWidthPx,
            canvasHeightPx = bmp.canvasHeightPx,
        )
    }

    fun get(index: Int): Raster? = rasters[index]

    fun disposeAll() {
        rasters.values.forEach { DioramaGl.deleteTexture(it.textureId) }
        rasters.clear()
        pending = false
        lastVisible = null
    }
}
