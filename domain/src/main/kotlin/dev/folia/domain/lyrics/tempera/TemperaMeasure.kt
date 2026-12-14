package dev.folia.domain.lyrics.tempera

import kotlin.math.max

/**
 * 文本测量（上游 `temperaMeasure.ts`，pretext 换成可注入的字宽回调）。
 *
 * 缓存跨镜头/跨歌曲共享：key 含完整字体规格（weight size family|text），同一字素反复出现
 * （fit 循环最多重测 4 次，一段多个镜头）都能命中；上限 20000 条按 FIFO 淘汰。
 */
object TemperaMeasure {

    private const val MEASURE_CACHE_LIMIT = 20000

    /** 渲染层注入的测量器：返回文本在给定字号下的宽度（逻辑 px）。 */
    fun interface TextMeasurer {
        fun measure(text: String, fontSize: Double, fontFamily: String, fontWeight: Int): Double
    }

    data class MeasureContext(
        val fontFamily: String,
        val fontWeight: Int,
        val measurer: TextMeasurer,
    )

    private val measureCache = object : LinkedHashMap<String, Double>(1024, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Double>?): Boolean =
            size > MEASURE_CACHE_LIMIT
    }

    private fun readCache(key: String): Double? = synchronized(measureCache) { measureCache[key] }

    private fun writeCache(key: String, width: Double) {
        synchronized(measureCache) {
            if (measureCache.size >= MEASURE_CACHE_LIMIT) {
                val oldest = measureCache.keys.firstOrNull()
                if (oldest != null) measureCache.remove(oldest)
            }
            measureCache[key] = width
        }
    }

    fun clearCache() {
        synchronized(measureCache) { measureCache.clear() }
    }

    fun measureText(ctx: MeasureContext, text: String, fontSize: Double): Double {
        val fontSpec = "${ctx.fontWeight} ${formatFontSize(fontSize)}px ${ctx.fontFamily}"
        val key = "$fontSpec|$text"
        readCache(key)?.let { return it }
        val measured = runCatching {
            ctx.measurer.measure(text, fontSize, ctx.fontFamily, ctx.fontWeight)
        }.getOrNull() ?: (text.length * fontSize * 0.6)
        val width = max(fontSize * 0.08, measured)
        writeCache(key, width)
        return width
    }

    private fun formatFontSize(fontSize: Double): String =
        if (fontSize == fontSize.toLong().toDouble()) fontSize.toLong().toString() else fontSize.toString()

    /** 空白字素宽 0.3 字号；其余按整字测量。 */
    fun measureGrapheme(ctx: MeasureContext, char: String, fontSize: Double): Double =
        if (char.trim().isEmpty()) fontSize * 0.3 else measureText(ctx, char, fontSize)

    data class WordGlyph(
        val char: String,
        val startTime: Double,
        val endTime: Double,
        /** 从词左缘到该字左缘的步进。 */
        val offset: Double,
        val width: Double,
    )

    data class WordUnit(
        val lineIndex: Int,
        val segmentIndex: Int,
        val text: String,
        /** 源文本偏移，用来区分真实空格与分词边界。 */
        val startOffset: Int,
        val endOffset: Int,
        /** 该词前要插入的水平间距（像素）。 */
        val leadingGap: Double,
        /** 相对镜头基准字号的倍率；层次对比在这里。 */
        val scale: Double,
        val width: Double,
        val glyphs: List<WordGlyph>,
        val startTime: Double,
        val endTime: Double,
    )

    /**
     * 测量一个词并把它的字素放进整形后的宽度里：逐字步进之和永远等于整词测得的宽度。
     * 返回 null 表示该段没有可画字素。
     */
    fun buildWordUnit(
        ctx: MeasureContext,
        segment: TemperaSegment,
        lineIndex: Int,
        segmentIndex: Int,
        fontSize: Double,
        scale: Double,
    ): WordUnit? {
        val glyphs = segment.graphemes.filter { it.char.isNotEmpty() }
        if (glyphs.isEmpty()) return null
        val scaledSize = fontSize * scale
        val raw = glyphs.map { grapheme -> measureGrapheme(ctx, grapheme.char, scaledSize) }
        val rawTotal = raw.sum()
        val shaped = measureText(ctx, segment.text.replace(Regex("\\s+$"), ""), scaledSize)
        // 整形差值按比例摊到每个字，而不是只挪某一个字。
        val correction = if (rawTotal > 0) shaped / rawTotal else 1.0
        var offset = 0.0
        val placed = glyphs.mapIndexed { index, grapheme ->
            val width = raw[index] * correction
            val glyph = WordGlyph(
                char = grapheme.char,
                startTime = grapheme.start,
                endTime = grapheme.end,
                offset = offset,
                width = width,
            )
            offset += width
            glyph
        }
        return WordUnit(
            lineIndex = lineIndex,
            segmentIndex = segmentIndex,
            text = segment.text,
            startOffset = segment.startOffset,
            endOffset = segment.endOffset,
            leadingGap = 0.0,
            scale = scale,
            width = offset,
            glyphs = placed,
            startTime = placed.first().startTime,
            endTime = placed.last().endTime,
        )
    }
}
