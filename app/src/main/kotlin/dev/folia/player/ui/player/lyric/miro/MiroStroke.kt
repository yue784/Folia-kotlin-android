package dev.folia.player.ui.player.lyric.miro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath.Pt
import dev.folia.player.ui.player.lyric.nebbia.NebbiaPreload
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 米偌的手写笔画层（上游 `fontStrokes/strokeWriteTiming.ts` + `strokeWriteCanvas.ts` +
 * `strokeWriteSource.ts` 的 Android 等价实现）。
 *
 * 上游笔画来自受限的推理字形服务（轮廓 + 笔刷权重）；本端没有也不集成那套权重，
 * 改用本仓库已有的 AnimCJK 笔顺中线（`assets/nebbia/strokes.bin`，与雾笺共用）：
 *  - 是否手写沿用上游 `isModelChar`（汉字 / 平假名 / 片假名 / 々 / ー）；
 *  - 字的书写窗口 `clamp(字时长, 0.3s, 1.0s)`、整字进度按每笔长度（至少 0.04em）分配、
 *    缓出立方缓动、坐标映射（`FONT_EM = 0.78`、`BASELINE = 0.8`）与上游一致；
 *  - 直接沿每一笔的中线用圆头笔刷（`strokeWidth = perEm * 0.085`）逐笔描出笔画，
 *    写完的笔保持描线，不再跳回填充字体；本端无笔刷宽度数据，统一取 em 的 8.5%。
 */
internal class MiroStrokeSource(context: Context) {

    private val data = NebbiaPreload.strokes(context)
    private val cache = HashMap<Int, List<List<Pt>>?>()

    /** 与上游 `fontStrokesRaster.isModelChar` 同一范围；非模型字返回 null（走普通淡入）。 */
    fun polylines(char: String): List<List<Pt>>? {
        if (!isModelChar(char)) return null
        val cp = char.codePointAt(0)
        if (cache.containsKey(cp)) return cache[cp]
        val polys = data?.polylines(cp)?.takeIf { it.isNotEmpty() && it.any { stroke -> stroke.isNotEmpty() } }
        cache[cp] = polys
        return polys
    }

    companion object {
        fun isModelChar(ch: String): Boolean {
            if (ch.length != 1) return false
            val cp = ch[0].code
            return cp in 0x4E00..0x9FFF ||
                cp in 0x3041..0x3096 ||
                cp in 0x30A1..0x30FA ||
                cp == 0x30FC ||
                cp == 0x3005
        }
    }
}

internal class MiroStrokeRenderer {

    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        style = Paint.Style.FILL
    }
    /** 圆头笔刷直接沿笔画中线描画，不裁切字体字形。 */
    private val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val strokePath = Path()

    private data class GlyphKey(val char: String, val typeface: Typeface, val fontPx: Float)
    private class GlyphLayout(
        val baselineFromMiddle: Float,
        val txOffset: Float,
        val tyOffset: Float,
        val weights: FloatArray,
        val total: Float,
        val lengths: FloatArray,
    )
    private val layoutCache = HashMap<GlyphKey, GlyphLayout>(128)

    /**
     * 按整字进度 [progress]（已缓动 0..1）写出 [char] 的已写笔画部分。
     * 返回 true 表示已处理（调用方跳过普通 fillText）；返回 false 表示退回落。
     *
     * 坐标与上游一致：当前画布已平移到行锚点并缩放到页动效，[glyphX] 是字形左缘，
     * 基线与文字中间对齐（`textBaseline = middle`，即 [middleY] 为垂直中心）。
     */
    fun drawPartial(
        canvas: Canvas,
        char: String,
        glyphX: Float,
        middleY: Float,
        fontPx: Float,
        inkColor: Int,
        opacity: Float,
        progress: Float,
        typeface: Typeface,
        polylines: List<List<Pt>>,
    ): Boolean {
        if (progress <= 0f) return true
        val layout = layoutFor(char, typeface, fontPx, polylines)
        val perEm = fontPx / FONT_EM
        val baseline = middleY + layout.baselineFromMiddle
        val tx = glyphX + layout.txOffset
        val ty = middleY + layout.tyOffset

        // 每笔按长度分时间；太短的笔至少占 0.04em（上游 MIN_STROKE_EM）。
        val at = progress.coerceIn(0f, 1f) * layout.total
        var before = 0f
        strokePath.rewind()
        for (i in polylines.indices) {
            val w = layout.weights[i]
            val strokeProgress = if (w > 0f) {
                ((at - before) / w).coerceIn(0f, 1f)
            } else if (progress > 0f && at >= before) {
                1f
            } else {
                0f
            }
            before += w
            if (strokeProgress <= 0f) continue
            appendPolyline(strokePath, polylines[i], tx, ty, perEm, strokeProgress, layout.lengths[i])
        }
        if (strokePath.isEmpty) return true

        brushPaint.color = inkColor
        brushPaint.alpha = (opacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        brushPaint.strokeWidth = perEm * BRUSH_EM
        canvas.drawPath(strokePath, brushPaint)
        return true
    }

    /** 字形度量、笔位与每笔长度只随字/字体/字号变化，缓存起来避免每帧重复 measureText 与距离累加。 */
    private fun layoutFor(
        char: String,
        typeface: Typeface,
        fontPx: Float,
        polylines: List<List<Pt>>,
    ): GlyphLayout {
        val key = GlyphKey(char, typeface, fontPx)
        layoutCache[key]?.let { return it }
        val perEm = fontPx / FONT_EM
        glyphPaint.typeface = typeface
        glyphPaint.textSize = fontPx
        glyphPaint.letterSpacing = 0f
        val measure = glyphPaint.measureText(char)
        val fm = glyphPaint.fontMetrics
        val baselineFromMiddle = -(fm.ascent + fm.descent) / 2f
        val txOffset = measure * 0.5f - 0.5f * perEm
        val tyOffset = baselineFromMiddle - BASELINE * perEm
        val lengths = FloatArray(polylines.size)
        val weights = FloatArray(polylines.size)
        var total = 0f
        for (i in polylines.indices) {
            val len = lengthEm(polylines[i])
            lengths[i] = len
            val w = max(len, MIN_STROKE_EM)
            weights[i] = w
            total += w
        }
        val layout = GlyphLayout(baselineFromMiddle, txOffset, tyOffset, weights, total, lengths)
        if (layoutCache.size >= 256) layoutCache.clear()
        layoutCache[key] = layout
        return layout
    }

    private fun lengthEm(poly: List<Pt>): Float {
        if (poly.size < 2) return 0f
        var total = 0.0
        for (i in 1 until poly.size) {
            total += hypot(poly[i].x - poly[i - 1].x, poly[i].y - poly[i - 1].y)
        }
        return total.toFloat()
    }

    private fun appendPolyline(
        path: Path,
        poly: List<Pt>,
        tx: Float,
        ty: Float,
        perEm: Float,
        progress: Float,
        length: Float,
    ) {
        if (poly.isEmpty()) return
        path.moveTo(tx + poly[0].x.toFloat() * perEm, ty + poly[0].y.toFloat() * perEm)
        if (poly.size == 1) {
            path.lineTo(tx + poly[0].x.toFloat() * perEm + 0.01f, ty + poly[0].y.toFloat() * perEm)
            return
        }
        val target = length * progress
        var walked = 0f
        for (i in 1 until poly.size) {
            val ax = poly[i - 1].x.toFloat()
            val ay = poly[i - 1].y.toFloat()
            val bx = poly[i].x.toFloat()
            val by = poly[i].y.toFloat()
            val seg = hypot(bx - ax, by - ay)
            if (seg <= 0f) continue
            if (walked + seg >= target) {
                val k = ((target - walked) / seg).coerceIn(0f, 1f)
                path.lineTo(
                    tx + (ax + (bx - ax) * k) * perEm,
                    ty + (ay + (by - ay) * k) * perEm,
                )
                break
            }
            walked += seg
            path.lineTo(tx + bx * perEm, ty + by * perEm)
        }
    }

    private companion object {
        const val FONT_EM = 0.78f
        const val BASELINE = 0.8f
        const val MIN_STROKE_EM = 0.04f
        const val BRUSH_EM = 0.085f
    }
}
