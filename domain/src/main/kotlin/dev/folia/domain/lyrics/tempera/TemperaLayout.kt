package dev.folia.domain.lyrics.tempera

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 排版后的逐字放置（上游 `TemperaGlyphPlacement`）。 */
data class TemperaGlyphPlacement(
    val char: String,
    val lineIndex: Int,
    val segmentIndex: Int,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val startTime: Double,
    val endTime: Double,
    var settleTime: Double,
    val fontSize: Double,
    /** 来自主题的关键词色；保持色相不参与反色。 */
    val color: String?,
    val enterX: Double,
    val enterY: Double,
    val enterRotation: Double,
    val enterScale: Double,
    /** 该字的入场方式；按词统一，一个词整体落地。 */
    val enterStyle: TemperaEnterStyle,
    /** 唱后舒展：完成时刻与该字的力臂。 */
    var releaseTime: Double,
    var trackingX: Double,
    var trackingY: Double,
)

/**
 * 拼贴排版（上游 `temperaLayout.ts`）：
 * 编译期分词得到的词经测量后在镜头区域内贪心折行（每行预算带 seeded 抖动），
 * 再给每行/每词加种子化的缩进、基线偏移与旋转，读序清楚但看起来是拼出来的。
 */
object TemperaLayout {

    data class LayoutOptions(
        /** 该镜头各歌词行的段；外层每个数组是一行。 */
        val lines: List<List<TemperaSegment>>,
        val shotKind: TemperaShotKind,
        val width: Double,
        val height: Double,
        val baseFontSize: Double,
        val fontFamily: String,
        val fontWeight: Int,
        val seed: Long,
        /** 与 [lines] 同形的关键词色。 */
        val segmentColors: List<List<String?>>? = null,
        /** 0..1 入场节奏拉伸；null 用默认 0.5。 */
        val settleStretch: Double? = null,
    )

    private data class LayoutRegion(
        val centerX: Double,
        val centerY: Double,
        val width: Double,
        val height: Double,
        val align: TemperaRegionAlign,
        val rotation: Double,
        val fontScale: Double,
    )

    private data class LayoutRow(
        val words: List<TemperaMeasure.WordUnit>,
        val width: Double,
        val height: Double,
    )

    private const val MIN_SETTLE_SECONDS = 0.34
    private const val DEFAULT_SETTLE_STRETCH = 0.5

    fun isLayoutSegment(segment: TemperaSegment): Boolean = segment.text.trim().isNotEmpty()

    private fun resolveRegion(shotKind: TemperaShotKind, width: Double, height: Double): LayoutRegion {
        val region = TemperaProfiles.profile(shotKind).region
        return LayoutRegion(
            centerX = region.cx * width,
            centerY = region.cy * height,
            width = region.w * width,
            height = region.h * height,
            align = region.align,
            rotation = region.rotation,
            fontScale = region.fontScale,
        )
    }

    private fun resolveEnterVector(shotKind: TemperaShotKind, fontSize: Double): Pair<Double, Double> {
        val enter = TemperaProfiles.profile(shotKind).enter
        return (enter.x * fontSize) to (enter.y * fontSize)
    }

    private fun resolveWordScales(segments: List<TemperaSegment>, seed: Long, lineIndex: Int): List<Double> {
        val lengths = segments.map { if (it.isWordLike) it.graphemes.size else 0 }
        val maxLength = max(0, lengths.maxOrNull() ?: 0)
        val heroCandidates = lengths.mapIndexedNotNull { index, length ->
            if (length > 0 && length >= maxLength - 1) index else null
        }
        val heroIndex = if (heroCandidates.isNotEmpty()) {
            val pick = floor(TemperaRandom.hash01(seed, lineIndex, 101) * heroCandidates.size).toInt() %
                heroCandidates.size
            heroCandidates[pick]
        } else {
            -1
        }
        return segments.indices.map { index ->
            if (index == heroIndex) {
                1.34 + TemperaRandom.hash01(seed, lineIndex * 31 + index, 103) * 0.26
            } else {
                0.7 + TemperaRandom.hash01(seed, lineIndex * 31 + index, 107) * 0.16
            }
        }
    }

    private fun packRows(words: List<TemperaMeasure.WordUnit>, maxWidth: Double, seed: Long): List<LayoutRow> {
        val rows = ArrayList<LayoutRow>()
        var current = ArrayList<TemperaMeasure.WordUnit>()
        var currentWidth = 0.0
        fun budgetFor(rowIndex: Int) = maxWidth * (0.72 + TemperaRandom.hash01(seed, rowIndex, 109) * 0.28)
        fun flush() {
            if (current.isEmpty()) return
            rows += LayoutRow(current.toList(), currentWidth, 0.0)
            current = ArrayList()
            currentWidth = 0.0
        }

        words.forEach { word ->
            val newLine = current.isNotEmpty() && word.lineIndex != current[0].lineIndex
            val advance = if (current.isEmpty()) word.width else word.width + word.leadingGap
            if (newLine || (current.isNotEmpty() && currentWidth + advance > budgetFor(rows.size))) flush()
            currentWidth += if (current.isEmpty()) word.width else advance
            current += word
        }
        flush()
        return rows
    }

    /**
     * 分词只是用来挑字号，不是用来把字隔开：只有源文本在该处真有空白才留真空，
     * 其余分词边界（CJK 词界）只给一道光学细缝。
     */
    private fun buildWordUnits(
        ctx: TemperaMeasure.MeasureContext,
        lines: List<List<TemperaSegment>>,
        fontSize: Double,
        seed: Long,
    ): List<TemperaMeasure.WordUnit> = lines.flatMapIndexed { lineIndex, segments ->
        val scales = resolveWordScales(segments, seed, lineIndex)
        var previousEnd: Int? = null
        segments.flatMapIndexed { segmentIndex, segment ->
            val unit = TemperaMeasure.buildWordUnit(ctx, segment, lineIndex, segmentIndex, fontSize, scales[segmentIndex])
            if (unit == null) return@flatMapIndexed emptyList()
            val previous = previousEnd
            val spaced = previous != null && segment.startOffset > previous
            val leading = if (previous == null) 0.0 else fontSize * (if (spaced) 0.26 else 0.035)
            previousEnd = segment.endOffset
            listOf(unit.copy(leadingGap = leading))
        }
    }

    private fun applyGlyphTiming(
        placements: List<TemperaGlyphPlacement>,
        settleStretch: Double?,
    ): List<TemperaGlyphPlacement> {
        if (placements.isEmpty()) return placements
        val stretch = if (settleStretch != null && settleStretch.isFinite()) {
            min(1.0, max(0.0, settleStretch))
        } else {
            DEFAULT_SETTLE_STRETCH
        }
        val lineSpans = HashMap<Int, Double>()
        placements.forEach { placement ->
            val current = lineSpans[placement.lineIndex] ?: 0.0
            lineSpans[placement.lineIndex] = max(current, placement.endTime)
        }
        val lineStarts = HashMap<Int, Double>()
        placements.forEach { placement ->
            val current = lineStarts[placement.lineIndex] ?: Double.POSITIVE_INFINITY
            lineStarts[placement.lineIndex] = min(current, placement.startTime)
        }

        val shotLyricEnd = placements.fold(0.0) { latest, p -> max(latest, p.endTime) }
        placements.forEach { placement ->
            val reach = max(0.0, shotLyricEnd - placement.startTime - MIN_SETTLE_SECONDS)
            placement.settleTime = placement.startTime + MIN_SETTLE_SECONDS + reach * stretch
        }
        val centerX = placements.sumOf { it.x } / placements.size
        val centerY = placements.sumOf { it.y } / placements.size
        placements.forEach { placement ->
            val span = max(
                0.5,
                (lineSpans[placement.lineIndex] ?: placement.endTime) -
                    (lineStarts[placement.lineIndex] ?: placement.startTime),
            )
            placement.releaseTime = max(placement.endTime, placement.settleTime) + span
            placement.trackingX = placement.x - centerX
            placement.trackingY = placement.y - centerY
        }
        return placements
    }

    // 保留与上游同构的主流程；测量上下文由调用方提供（便于注入 Android 测量器）。
    private fun resolveWithContext(
        options: LayoutOptions,
        region: LayoutRegion,
        ctx: TemperaMeasure.MeasureContext,
    ): List<TemperaGlyphPlacement> {
        // Fit 循环：放不下就按比例缩，最多 4 次。
        var fontSize = max(14.0, options.baseFontSize * region.fontScale)
        var rows: List<LayoutRow> = emptyList()
        var blockHeight = 0.0
        for (attempt in 0 until 4) {
            val words = buildWordUnits(ctx, options.lines, fontSize, options.seed)
            rows = packRows(words, region.width, options.seed)
            rows = rows.mapIndexed { rowIndex, row ->
                val tallest = row.words.maxOf { it.scale }
                // 紧行距：字块读起来是一整块，不是散开的几行。
                row.copy(height = fontSize * tallest * (1.02 + TemperaRandom.hash01(options.seed, rowIndex, 113) * 0.1))
            }
            blockHeight = rows.sumOf { it.height }
            val maxRowWidth = max(1.0, rows.maxOfOrNull { it.width } ?: 1.0)
            val fit = min(
                1.0,
                min(
                    if (blockHeight > region.height) region.height / blockHeight else 1.0,
                    if (maxRowWidth > region.width) region.width / maxRowWidth else 1.0,
                ),
            )
            if (fit >= 0.999) break
            fontSize *= fit
        }

        val base = resolveEnterVector(options.shotKind, fontSize)
        val baseAngle = atan2(base.second, base.first)
        val baseMagnitude = hypot(base.first, base.second)
        val placements = ArrayList<TemperaGlyphPlacement>()
        var cursorY = region.centerY - blockHeight / 2

        rows.forEachIndexed { rowIndex, row ->
            val rowCenterY = cursorY + row.height / 2
            cursorY += row.height
            // 行与行错开并轻微倾斜，这是层叠拼贴观感的来源。
            val drift = (TemperaRandom.hash01(options.seed, rowIndex, 127) - 0.5) * region.width * 0.06
            val rowRotation = (TemperaRandom.hash01(options.seed, rowIndex, 131) - 0.5) * 0.06
            val rowLeft = when (region.align) {
                TemperaRegionAlign.CENTER -> region.centerX - row.width / 2 + drift
                TemperaRegionAlign.LEFT -> region.centerX - region.width / 2 + kotlin.math.abs(drift) * 0.6
                TemperaRegionAlign.RIGHT -> region.centerX + region.width / 2 - row.width - kotlin.math.abs(drift) * 0.6
            }
            val rowCenterX = rowLeft + row.width / 2

            var cursorX = rowLeft
            row.words.forEachIndexed { wordIndex, word ->
                val salt = rowIndex * 37 + wordIndex
                // 每个词一种入场样式：邻词各异，但同一个词不会拆成几种手势。
                val enterStyle = TemperaEnterStyle.pick(
                    floor(TemperaRandom.hash01(options.seed, salt, 193) * TemperaEnterStyle.entries.size).toInt(),
                )
                val wordRotation = (TemperaRandom.hash01(options.seed, salt, 137) - 0.5) * 0.07
                val wordShiftY = (TemperaRandom.hash01(options.seed, salt, 139) - 0.5) * fontSize * 0.09
                val wordLeft = cursorX + (if (wordIndex == 0) 0.0 else word.leadingGap)
                cursorX = wordLeft + word.width
                val wordCenterX = wordLeft + word.width / 2
                val wordCenterY = rowCenterY + wordShiftY
                val glyphSize = fontSize * word.scale

                word.glyphs.forEachIndexed { glyphIndex, glyph ->
                    if (glyph.char.trim().isEmpty()) return@forEachIndexed
                    val localX = wordLeft + glyph.offset + glyph.width / 2
                    val rotatedWord = rotateAround(localX, wordCenterY, wordCenterX, wordCenterY, wordRotation)
                    val rotatedRow = rotateAround(rotatedWord[0], rotatedWord[1], rowCenterX, rowCenterY, rowRotation)
                    val finalPoint = rotateAround(
                        rotatedRow[0],
                        rotatedRow[1],
                        region.centerX,
                        region.centerY,
                        region.rotation,
                    )

                    // 逐字入场：镜头的基准方向扇形散开并重新缩放，不会有两个字沿完全同一条向量到达。
                    val glyphSalt = salt * 53 + glyphIndex
                    val spread = (TemperaRandom.hash01(options.seed, glyphSalt, 149) - 0.5) * 1.7
                    val magnitude = baseMagnitude * (0.55 + TemperaRandom.hash01(options.seed, glyphSalt, 151) * 1.05)
                    val angle = baseAngle + spread
                    placements += TemperaGlyphPlacement(
                        char = glyph.char,
                        lineIndex = word.lineIndex,
                        segmentIndex = word.segmentIndex,
                        x = finalPoint[0],
                        y = finalPoint[1],
                        rotation = region.rotation + rowRotation + wordRotation,
                        startTime = glyph.startTime,
                        endTime = glyph.endTime,
                        settleTime = glyph.endTime,
                        fontSize = glyphSize,
                        color = options.segmentColors?.getOrNull(word.lineIndex)?.getOrNull(word.segmentIndex),
                        enterX = cos(angle) * magnitude,
                        enterY = sin(angle) * magnitude,
                        enterRotation = (TemperaRandom.hash01(options.seed, glyphSalt, 157) - 0.5) * 0.7,
                        enterScale = 0.6 + TemperaRandom.hash01(options.seed, glyphSalt, 163) * 0.3,
                        enterStyle = enterStyle,
                        releaseTime = 0.0,
                        trackingX = 0.0,
                        trackingY = 0.0,
                    )
                }
            }
        }

        return applyGlyphTiming(placements, options.settleStretch)
    }

    /**
     * 解析入口：与上游同名同参，但测量器由调用方（app 层）经 [TemperaMeasure] 注入，
     * 避免 domain 依赖 Android Paint。
     */
    fun resolveWithMeasurer(
        options: LayoutOptions,
        measurer: TemperaMeasure.TextMeasurer,
    ): List<TemperaGlyphPlacement> {
        val region = resolveRegion(options.shotKind, options.width, options.height)
        val ctx = TemperaMeasure.MeasureContext(options.fontFamily, options.fontWeight, measurer)
        return resolveWithContext(options, region, ctx)
    }
}
