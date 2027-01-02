package dev.folia.domain.lyrics.style

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.monet.MonetLyricsMath
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetDisplayToken
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetLineEntry
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetLineStatus
import dev.folia.domain.model.FoliaTheme
import dev.folia.domain.model.FontStyle
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 队列拼贴展卡歌词（LatticeLyrics）的纯排版 / 时间线 / 运动逻辑，
 * 逐条移植 major `components/app/lattice/lyrics/latticeLyricLayout.ts` 与 `latticeLyricTimeline.ts`。
 *
 * 绘制（Pixi 着色器 / 模糊层）在 app 层用 Compose Canvas 等价实现；这里只算几何与数值。
 * 字号单位沿用上游的 CSS px（与 Compose dp 同量纲），颜色为 0xAARRGGBB Long。
 */
object LatticeLyricsMath {

    /** 上游 `resolveLyricTextDirection`：按第一个有方向的字母判断。 */
    private val RTL_LETTER = Regex("[\\p{IsArabic}\\p{IsHebrew}\\p{IsSyriac}\\p{IsThaana}\\p{IsNko}\\p{IsSamaritan}\\p{IsMandaic}\\p{IsAdlam}\\p{IsHanifi_Rohingya}\\p{IsYezidi}]")
    private val LETTER = Regex("\\p{L}")

    fun resolveTextDirection(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            val piece = String(Character.toChars(cp))
            index += Character.charCount(cp)
            if (!LETTER.containsMatchIn(piece)) continue
            return RTL_LETTER.containsMatchIn(piece)
        }
        return false
    }

    /** 上游 `splitMonetGraphemes`：按字素簇切分。 */
    fun splitGraphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text)
        val result = ArrayList<String>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            result += text.substring(start, end)
            start = end
            end = iterator.next()
        }
        return result
    }

    /** 上游 `showsLatticeTranslation`。 */
    fun showsTranslation(showSubtitleTranslation: Boolean, hideTranslationSubtitle: Boolean, subtitleContentMode: String): Boolean =
        showSubtitleTranslation && !hideTranslationSubtitle && subtitleContentMode != "none"

    data class TextSize(val width: Float, val height: Float)

    fun interface TextMeasure {
        fun measure(text: String, px: Float, weight: Int, style: FontStyle): TextSize
    }

    data class Typography(
        val fontPx: Float,
        val translationPx: Float,
        val fontWeight: Int,
        val translationWeight: Int,
        val fontStyle: FontStyle,
        val translationStyle: FontStyle,
        val lineHeight: Float,
        val translationLineHeight: Float,
        val padding: Float,
        val showTranslation: Boolean,
    )

    private fun normalizeWeight(value: Int?, fallback: Int): Int {
        val raw = value ?: return fallback
        return (raw.coerceIn(100, 900) / 10) * 10
    }

    /** 上游 `resolveLatticeTypography`：按固定预算二分取 24–64 之间能放下的最大字号。 */
    fun resolveTypography(
        theme: FoliaTheme,
        subtitleTheme: FoliaTheme?,
        width: Float,
        height: Float,
        showTranslation: Boolean,
        measure: TextMeasure,
    ): Typography {
        val family = theme.fontStyle
        val translationFamily = (subtitleTheme ?: theme).fontStyle
        val weight = normalizeWeight(theme.fontWeight, 600)
        val translationWeight = normalizeWeight((subtitleTheme ?: theme).fontWeight, 500)

        fun fits(size: Int): Boolean {
            val main = measure.measure("国Agyp", size.toFloat(), weight, family)
            val sub = measure.measure("国Agyp", size * 0.5f, translationWeight, translationFamily)
            val lineHeight = max(size * 1.18f, main.height + 2f)
            val budget = lineHeight * (3f + 2f * 0.72f) + size * 0.49f * 2f + size * 1.2f +
                (if (showTranslation) max(size * 0.5f * 1.35f, sub.height + 2f) * 2f + size * 0.3f else 0f)
            return budget <= height && main.width * 3f <= max(0f, width - size * 1.2f)
        }

        var fontPx = 24
        var low = 24
        var high = 64
        while (low <= high) {
            val size = (low + high) shr 1
            if (fits(size)) {
                fontPx = size
                low = size + 1
            } else {
                high = size - 1
            }
        }
        val main = measure.measure("国Agyp", fontPx.toFloat(), weight, family)
        val translationPx = fontPx * 0.5f
        val sub = measure.measure("国Agyp", translationPx, translationWeight, translationFamily)
        return Typography(
            fontPx = fontPx.toFloat(),
            translationPx = translationPx,
            fontWeight = weight,
            translationWeight = translationWeight,
            fontStyle = family,
            translationStyle = translationFamily,
            lineHeight = max(fontPx * 1.18f, main.height + 2f),
            translationLineHeight = max(translationPx * 1.35f, sub.height + 2f),
            padding = ceil(fontPx * 0.6f),
            showTranslation = showTranslation,
        )
    }

    data class Piece(
        val text: String,
        val x: Float,
        val y: Float,
        val width: Float,
        val row: Int,
        val glyphStart: Int,
        val sourceOffset: Int,
        val color: Long?,
        val token: MonetDisplayToken,
        val offsets: FloatArray,
        val tokenOffset: Float,
        val translation: Boolean,
        val rtl: Boolean,
    )

    /** 上游 `latticeColorPieces`：只为了绘制把一段按词色拆成多段；行、时钟与扫宽不变。 */
    fun colorPieces(piece: Piece, colorAt: (Int) -> Long?): List<Piece> {
        if (piece.translation || !piece.token.timed) return listOf(piece)
        var cursor = piece.sourceOffset
        val glyphs = splitGraphemes(piece.text)
        val runs = ArrayList<Piece>()
        var first = 0
        for (i in glyphs.indices) {
            val color = colorAt(cursor)
            cursor += glyphs[i].length
            if (i + 1 < glyphs.size && colorAt(cursor) == color) continue
            val origin = piece.glyphStart
            val start = piece.offsets[origin + first]
            val left = start - piece.tokenOffset
            val end = if (i + 1 == glyphs.size) {
                piece.width
            } else {
                piece.offsets[origin + i + 1] - piece.tokenOffset
            }
            runs += piece.copy(
                text = glyphs.subList(first, i + 1).joinToString(""),
                color = color,
                tokenOffset = start,
                x = piece.x + if (piece.rtl) piece.width - end else left,
                width = end - left,
            )
            first = i + 1
        }
        return runs
    }

    /** 上游 `wrapLatticeTokens`：只在 token 边界换行；超长 token 才按字素拆并保留时钟偏移。 */
    fun wrapTokens(
        tokens: List<MonetDisplayToken>,
        width: Float,
        lineHeight: Float,
        fontSize: Float,
        weight: Int,
        style: FontStyle,
        measure: TextMeasure,
        translation: Boolean = false,
        rtl: Boolean = false,
    ): List<Piece> {
        val pieces = ArrayList<Piece>()
        var x = 0f
        var row = 0
        fun widthOf(text: String): Float = measure.measure(text, fontSize, weight, style).width

        for (token in tokens) {
            val glyphs = splitGraphemes(token.text)
            val offsets = FloatArray(glyphs.size + 1)
            var prefix = StringBuilder()
            for (i in 1..glyphs.size) {
                prefix.append(glyphs[i - 1])
                offsets[i] = widthOf(prefix.toString())
            }
            val sourceOffsets = IntArray(glyphs.size + 1)
            sourceOffsets[0] = token.startOffset
            for (i in glyphs.indices) {
                sourceOffsets[i + 1] = sourceOffsets[i] + glyphs[i].length
            }
            val fullWidth = offsets.lastOrNull() ?: 0f
            if (!token.text.contains('\n') && x > 0f && x + fullWidth > width) {
                row++
                x = 0f
            }
            var first = 0
            while (first < glyphs.size) {
                if (glyphs[first] == "\n") {
                    row++
                    x = 0f
                    first++
                    continue
                }
                var last = first + 1
                while (last < glyphs.size && glyphs[last] != "\n") {
                    val candidate = glyphs.subList(first, last + 1).joinToString("")
                    if (widthOf(candidate) + x <= width) last++ else break
                }
                val text = glyphs.subList(first, last).joinToString("")
                val pieceWidth = widthOf(text)
                pieces += Piece(
                    text = text,
                    x = if (rtl) width - x - pieceWidth else x,
                    y = row * lineHeight,
                    width = pieceWidth,
                    row = row,
                    glyphStart = first,
                    sourceOffset = sourceOffsets[first],
                    color = null,
                    token = token,
                    offsets = offsets,
                    tokenOffset = offsets[first],
                    translation = translation,
                    rtl = rtl,
                )
                x += pieceWidth
                first = last
                if (first < glyphs.size && glyphs[first] != "\n") {
                    row++
                    x = 0f
                }
            }
        }
        return pieces
    }

    data class LineLayout(
        val pieces: List<Piece>,
        val rows: Int,
        val textHeight: Float,
        val width: Float,
        val rtl: Boolean,
        val height: Float,
    )

    /** 上游 `layoutLatticeLine`。 */
    fun layoutLine(
        line: ParsedLyricLine,
        type: Typography,
        width: Float,
        measure: TextMeasure,
        romanization: Boolean,
    ): LineLayout {
        val tokens = MonetLyricsMath.buildMonetDisplayTokens(line)
        val rtl = resolveTextDirection(line.text)
        val pieces = wrapTokens(
            tokens = tokens,
            width = width,
            lineHeight = type.lineHeight,
            fontSize = type.fontPx,
            weight = type.fontWeight,
            style = type.fontStyle,
            measure = measure,
            translation = false,
            rtl = rtl,
        ).toMutableList()
        val rows = (pieces.lastOrNull()?.row ?: 0) + 1
        val translation = if (type.showTranslation) {
            (if (romanization) line.romanization else line.translation).orEmpty()
        } else {
            ""
        }
        val subToken = MonetDisplayToken(
            text = translation,
            startMs = null,
            endMs = null,
            key = "translation",
            timed = false,
            startOffset = 0,
            endOffset = translation.length,
            graphemeTimings = emptyList(),
        )
        val sub = if (translation.isNotEmpty()) {
            wrapTokens(
                tokens = listOf(subToken),
                width = width,
                lineHeight = type.translationLineHeight,
                fontSize = type.translationPx,
                weight = type.translationWeight,
                style = type.translationStyle,
                measure = measure,
                translation = true,
                rtl = resolveTextDirection(translation),
            ).filter { it.row < 2 }.toMutableList()
        } else {
            mutableListOf()
        }
        val textHeight = rows * type.lineHeight
        for (index in sub.indices) {
            sub[index] = sub[index].copy(y = sub[index].y + textHeight + type.fontPx * 0.3f)
        }
        // 反向翻译保持自己的阅读顺序，但贴齐主歌词那一侧。
        val rowStarts = HashMap<Int, Float>()
        val rowEnds = HashMap<Int, Float>()
        for (piece in sub) {
            if (piece.rtl == rtl) continue
            rowStarts[piece.row] = min(rowStarts[piece.row] ?: Float.POSITIVE_INFINITY, piece.x)
            rowEnds[piece.row] = max(rowEnds[piece.row] ?: 0f, piece.x + piece.width)
        }
        for (index in sub.indices) {
            val piece = sub[index]
            if (piece.rtl == rtl) continue
            val shift = if (rtl) {
                width - (rowEnds[piece.row] ?: width)
            } else {
                -(rowStarts[piece.row] ?: 0f)
            }
            sub[index] = piece.copy(x = piece.x + shift)
        }
        val height = textHeight + if (sub.isNotEmpty()) {
            type.fontPx * 0.3f + ((sub.last().row) + 1) * type.translationLineHeight
        } else {
            0f
        }
        return LineLayout(
            pieces = pieces + sub,
            rows = rows,
            textHeight = textHeight,
            width = width,
            rtl = rtl,
            height = height,
        )
    }

    /** 上游 `resolveLatticeLongLineOffset`：超长激活行跟随当前唱到的行，不缩字号不删字。 */
    fun resolveLongLineOffset(layout: LineLayout, timeMs: Long, available: Float, lineHeight: Float): Float {
        if (layout.height <= available) return 0f
        val timed = layout.pieces.filter { !it.translation && it.token.timed }
        var active: Piece? = timed.firstOrNull()
        for (piece in timed) {
            val start = piece.token.startMs ?: Long.MAX_VALUE
            val end = piece.token.endMs ?: Long.MAX_VALUE
            if (timeMs < start) break
            val front = MonetLyricsMath.resolveMonetFillWidth(
                timeMs,
                start,
                end,
                piece.offsets,
                piece.token.graphemeTimings,
            )
            if (front >= piece.tokenOffset) active = piece
            if (timeMs <= end && front < piece.tokenOffset + piece.width) break
        }
        return min(max(0f, layout.height - available), max(0f, (active?.y ?: 0f) - available * 0.46f + lineHeight / 2f))
    }

    // ---- 时间线 ----

    /** 上游 `resolveLatticeLongLineOffset` 的调用方上下文（`findLatestActiveLineIndex`）。 */
    fun findLatestActiveLineIndex(lines: List<ParsedLyricLine>, timeMs: Long): Int {
        for (index in lines.indices.reversed()) {
            val line = lines[index]
            if (timeMs < line.startMs) continue
            val renderEnd = MonetLyricsMath.lineRenderEndMs(line)
            return if (timeMs <= renderEnd) index else -1
        }
        return -1
    }

    private fun getRecentCompletedLine(lines: List<ParsedLyricLine>, currentIndex: Int, timeMs: Long): ParsedLyricLine? {
        if (currentIndex != -1) return null
        for (index in lines.indices.reversed()) {
            val line = lines[index]
            if (timeMs > MonetLyricsMath.lineRenderEndMs(line)) return line
        }
        return null
    }

    private fun getUpcomingLine(lines: List<ParsedLyricLine>, currentIndex: Int, timeMs: Long): ParsedLyricLine? {
        if (currentIndex >= 0) return lines.getOrNull(currentIndex + 1)
        for (line in lines) {
            if (line.startMs > timeMs) return line
        }
        return null
    }

    /**
     * 上游 `buildMonetVisibleLineEntries`（带 active / upcoming / recent 锚点语义）：
     * 当前行不存在时用最近完成的行或下一行作锚点。
     */
    fun buildVisibleEntries(
        lines: List<ParsedLyricLine>,
        currentLineIndex: Int,
        timeMs: Long,
        activeLine: ParsedLyricLine?,
        recentCompletedLine: ParsedLyricLine?,
        upcomingLine: ParsedLyricLine?,
        before: Int,
        after: Int,
    ): List<MonetLineEntry> {
        if (lines.isEmpty()) return emptyList()
        fun indexOf(target: ParsedLyricLine?): Int =
            if (target == null) -1 else lines.indexOfFirst { it === target }

        val activeIndex = when {
            activeLine != null -> if (currentLineIndex >= 0) currentLineIndex else indexOf(activeLine)
            else -> -1
        }
        val upcomingIndex = indexOf(upcomingLine)
        val recentIndex = indexOf(recentCompletedLine)
        val anchorIndex = when {
            activeIndex >= 0 -> activeIndex
            upcomingIndex >= 0 -> upcomingIndex
            else -> recentIndex
        }
        if (anchorIndex < 0) return emptyList()
        val start = max(0, anchorIndex - before)
        val end = min(lines.size - 1, anchorIndex + after)
        val entries = ArrayList<MonetLineEntry>(end - start + 1)
        for (index in start..end) {
            val line = lines[index]
            entries += MonetLineEntry(
                key = "$index-${line.startMs}-${line.text}",
                lineIndex = index,
                line = line,
                offset = index - anchorIndex,
                status = MonetLyricsMath.resolveMonetLineStatus(line, index, activeIndex, timeMs),
            )
        }
        return entries
    }

    /** 上游 `createLatticeTimeline`：只在行边界或 seek 时重算可见条目。 */
    class Timeline(private val lines: List<ParsedLyricLine>) {
        private val boundaries: LongArray = lines.flatMap { listOf(it.startMs, it.endMs, MonetLyricsMath.lineRenderEndMs(it)) }
            .distinct()
            .sorted()
            .toLongArray()
        private var previousStamp = -1
        private var entries: List<MonetLineEntry> = emptyList()

        fun entriesAt(timeMs: Long): List<MonetLineEntry> {
            var low = 0
            var high = boundaries.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (boundaries[mid] <= timeMs) low = mid + 1 else high = mid
            }
            val stamp = low * 2 + if (low > 0 && boundaries[low - 1] == timeMs) 1 else 0
            if (stamp != previousStamp) {
                previousStamp = stamp
                val currentIndex = findLatestActiveLineIndex(lines, timeMs)
                entries = buildVisibleEntries(
                    lines = lines,
                    currentLineIndex = currentIndex,
                    timeMs = timeMs,
                    activeLine = lines.getOrNull(currentIndex),
                    recentCompletedLine = getRecentCompletedLine(lines, currentIndex, timeMs),
                    upcomingLine = getUpcomingLine(lines, currentIndex, timeMs),
                    before = 1,
                    after = 1,
                )
            }
            return entries
        }
    }

    // ---- 弹簧步进（latticeLyricTimeline.ts）----

    data class Spring(val stiffness: Float, val damping: Float, val mass: Float)

    data class SpringStep(val value: Float, val velocity: Float, val settled: Boolean)

    val SCROLL_SPRING = Spring(142f, 28f, 0.82f)
    val SCALE_SPRING = Spring(150f, 30f, 0.78f)

    fun stepSpring(value: Float, velocity: Float, target: Float, delta: Float, spring: Spring): SpringStep {
        val steps = max(1, ceil(delta * 120f).toInt())
        val dt = delta / steps
        var v = velocity
        var p = value
        repeat(steps) {
            v += ((target - p) * spring.stiffness - v * spring.damping) / spring.mass * dt
            p += v * dt
        }
        val settled = abs(p - target) < 0.01f && abs(v) < 0.01f
        return SpringStep(
            value = if (settled) target else p,
            velocity = if (settled) 0f else v,
            settled = settled,
        )
    }

    /** 上游 `latticeLyricResolution`：像素比取 1 或 2（向上取整后夹住）。 */
    fun resolution(dpr: Float): Float {
        if (!(dpr > 0f) || dpr == Float.POSITIVE_INFINITY) return 1f
        return min(2f, max(1f, ceil(dpr)))
    }
}
