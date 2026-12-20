package dev.folia.player.ui.player.lyric.lumiere

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import dev.folia.domain.lyrics.lumiere.LUMIERE_MAX_WORD_SCALE
import dev.folia.domain.lyrics.lumiere.LumiereTextMeasurer
import dev.folia.domain.lyrics.lumiere.lumiereGraphemes
import dev.folia.gl.GlTextAtlas
import kotlin.math.ceil
import kotlin.math.max

/**
 * 绘光的排版测量：用 `Paint.measureText` 逐字量宽，字距按 `letterSpacing × 字号` 线性加。
 *
 * 上游走 `@chenglou/pretext`；这里用等价的逐字累加（每个字后面都带字距，含最后一个字），
 * 与 Canvas 逐字绘制时的位置一致，排版结果不会有累积漂移。
 */
class LumierePaintMeasurer(
    private val typeface: Typeface,
    private val letterSpacing: Double,
) : LumiereTextMeasurer {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        isSubpixelText = true
    }
    private val cache = HashMap<String, Double>()
    private var cachedSize = -1f

    override fun spacing(px: Double): Double = letterSpacing * px

    override fun natural(text: String, px: Double): Double {
        if (text.isEmpty()) return 0.0
        val gap = spacing(px)
        var width = 0.0
        for (grapheme in lumiereGraphemes(text)) width += measure(grapheme, px) + gap
        return width
    }

    override fun advance(char: String, px: Double): Double = measure(char, px)

    private fun measure(text: String, px: Double): Double {
        val size = max(px, 1.0).toFloat()
        if (size != cachedSize) {
            paint.textSize = size
            cachedSize = size
            cache.clear()
        }
        cache[text]?.let { return it }
        val width = paint.measureText(text).toDouble()
        cache[text] = width
        return width
    }
}

/**
 * 字形栅格：把单个字素按 `字号 × MAX_WORD_SCALE` 画成一张白色位图，交给 [GlTextAtlas] 打包。
 *
 * 与上游 `glyphLine.ts` 同一条路（Canvas 画白字、着色靠顶点色）。按最大字号栅格、使用时只缩小，
 * 放大的词不会糊；条目水平/垂直都按字心对齐，字可以绕自己的中心转。
 */
class LumiereGlyphRaster(
    private val atlas: GlTextAtlas,
    private val typeface: Typeface,
    private val letterSpacing: Double,
) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        color = Color.WHITE
        isSubpixelText = true
    }

    private class EntryMetrics(
        val key: String,
        val size: Float,
        val pad: Int,
        val left: Int,
        val baseline: Int,
        val width: Int,
        val height: Int,
    )

    // 按图集 generation 失效的条目缓存：命中时不再逐帧建 key 字符串 / Rect / getTextBounds。
    private var entryCacheGen = -1
    private val entryCache = HashMap<String, GlTextAtlas.Entry>()
    private var entryMetricsSize = -1.0
    private val entryMetrics = HashMap<String, EntryMetrics>()

    private var outlineCacheGen = -1
    private val outlineCache = HashMap<String, GlTextAtlas.Entry>()
    private var outlineMetricsSize = -1.0
    private var outlineMetricsStroke = -1f
    private var outlineMetricsFill = -1
    private val outlineMetrics = HashMap<String, EntryMetrics>()

    /** 栅格字号（设备像素）。 */
    fun rasterFontPx(heroPx: Double): Double = heroPx * LUMIERE_MAX_WORD_SCALE

    /**
     * 取（或新建）一个字素条目。
     *
     * @param fontPx 栅格字号（应当总是 [rasterFontPx] 的结果）
     * @return null 表示图集已满，调用方应清空后重试
     */
    fun entry(char: String, fontPx: Double): GlTextAtlas.Entry? {
        if (char.trim().isEmpty()) return null
        if (entryCacheGen != atlas.generation) {
            entryCacheGen = atlas.generation
            entryCache.clear()
        }
        entryCache[char]?.let { return it }
        val size = max(fontPx, 6.0)
        if (size != entryMetricsSize) {
            entryMetricsSize = size
            entryMetrics.clear()
        }
        val m = entryMetrics.getOrPut(char) {
            paint.textSize = size.toFloat()
            val bounds = Rect()
            paint.getTextBounds(char, 0, char.length, bounds)
            val pad = max(2, ceil(size * 0.06).toInt())
            EntryMetrics(
                key = "lumiere|${size.toInt()}|$char|${typeface.hashCode()}",
                size = size.toFloat(),
                pad = pad,
                left = bounds.left,
                baseline = pad - bounds.top,
                width = max(1, bounds.width()) + pad * 2,
                height = max(1, bounds.height()) + pad * 2,
            )
        }
        if (m.width <= 0 || m.height <= 0) return null
        val entry = atlas.obtain(m.key, m.width, m.height) { canvas, _ ->
            paint.textSize = m.size
            canvas.drawText(char, (m.pad - m.left).toFloat(), m.baseline.toFloat(), paint)
        } ?: return null
        entryCache[char] = entry
        return entry
    }

    /**
     * 取（或新建）一个**空心**字素条目（背景歌词碎片用）：细描边 + 很淡的填充。
     * 与 [entry] 同一套图集，key 前缀不同。
     */
    fun outlineEntry(char: String, fontPx: Double, outlineWidth: Double, fillAlpha: Double): GlTextAtlas.Entry? {
        if (char.trim().isEmpty()) return null
        val size = max(fontPx, 6.0)
        if (outlineCacheGen != atlas.generation) {
            outlineCacheGen = atlas.generation
            outlineCache.clear()
        }
        outlineCache[char]?.let { return it }
        val stroke = outlineWidth.toFloat() * size.toFloat()
        val fillAlphaInt = (fillAlpha.coerceIn(0.0, 1.0) * 255).toInt()
        if (size != outlineMetricsSize || stroke != outlineMetricsStroke || fillAlphaInt != outlineMetricsFill) {
            outlineMetricsSize = size
            outlineMetricsStroke = stroke
            outlineMetricsFill = fillAlphaInt
            outlineMetrics.clear()
        }
        val m = outlineMetrics.getOrPut(char) {
            paint.textSize = size.toFloat()
            val bounds = Rect()
            paint.getTextBounds(char, 0, char.length, bounds)
            val pad = max(2, ceil(size * 0.06 + stroke).toInt())
            EntryMetrics(
                key = "lumiere-outline|${size.toInt()}|$char|$outlineWidth",
                size = size.toFloat(),
                pad = pad,
                left = bounds.left,
                baseline = pad - bounds.top,
                width = max(1, bounds.width()) + pad * 2,
                height = max(1, bounds.height()) + pad * 2,
            )
        }
        if (m.width <= 0 || m.height <= 0) return null
        val entry = atlas.obtain(m.key, m.width, m.height) { canvas, _ ->
            paint.textSize = m.size
            paint.style = Paint.Style.FILL
            paint.alpha = fillAlphaInt
            canvas.drawText(char, (m.pad - m.left).toFloat(), m.baseline.toFloat(), paint)
            paint.alpha = 255
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            canvas.drawText(char, (m.pad - m.left).toFloat(), m.baseline.toFloat(), paint)
            paint.style = Paint.Style.FILL
        } ?: return null
        outlineCache[char] = entry
        return entry
    }
}

/** 主题字体：上游用 `resolveThemeFontStack` + weight 500；Android 侧用系统 medium 字面。 */
fun lumiereTypeface(weight: Int = 500): Typeface = when {
    weight >= 700 -> Typeface.create("sans-serif", Typeface.BOLD)
    weight >= 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
    else -> Typeface.create("sans-serif", Typeface.NORMAL)
}

/** 给 [GlTextAtlas] 用的文字画笔（字距由排版处理，这里不加）。 */
internal fun lumiereGlyphPaint(textSizePx: Float, typeface: Typeface): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        textSize = textSizePx
        color = Color.WHITE
        isSubpixelText = true
    }
