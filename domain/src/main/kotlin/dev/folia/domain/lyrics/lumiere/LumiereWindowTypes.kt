package dev.folia.domain.lyrics.lumiere

import dev.folia.domain.lyrics.LyricWordSegmentation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 歌词窗口的折行与槽位（纯函数）。移植自上游 `text/lineWrap.ts` / `text/windowSlots.ts` /
 * `text/windowTypes.ts` / `text/wordStyle.ts`。
 *
 * 上游用 `@chenglou/pretext` 做 rich-inline 断行；这里用等价的贪心填行 + 一次两行均衡重试，
 * 行宽与字位仍按逐字 advance 分摊，视觉结果一致而不引入 JS 依赖。
 *
 * 坐标：排版内部用**逻辑像素**（相对整块中心），槽位偏移用**高度单位**（除以画面高度即为比例）。
 */

/** 画框里放字的范围（高度单位，x 从左、y 从上）。 */
data class FrameBand(val left: Double, val right: Double, val top: Double, val bottom: Double)

/** 画框四角括号的边距（逻辑像素）。 */
fun lumiereFrameInsets(width: Double, height: Double): Pair<Double, Double> =
    max(30.0, width * 0.065) to max(30.0, height * 0.085)

private const val FRAME_CLEARANCE_X = 0.04
private const val FRAME_CLEARANCE_TOP = 0.035

/**
 * 底部给共享字幕（翻译 / 下一句）让出的高度（高度单位）。
 * 与上游一致：字幕上沿约在 0.83，再留 0.03 给漂移、绕行与运镜推近。
 */
private const val SUBTITLE_CLEARANCE = 0.2

fun lumiereFrameBand(width: Double, height: Double): FrameBand {
    val (padX, padY) = lumiereFrameInsets(width, height)
    val left = padX / height + FRAME_CLEARANCE_X
    return FrameBand(
        left = left,
        right = width / height - left,
        top = padY / height + FRAME_CLEARANCE_TOP,
        bottom = max(padY / height + FRAME_CLEARANCE_TOP + 0.2, 1.0 - SUBTITLE_CLEARANCE),
    )
}

/** 单行（单列）最多整体缩小到这个比例；再小就折成两行（两列）。 */
const val LUMIERE_SINGLE_MIN_FIT = 0.8

/** 最多折成几行 / 几列。 */
const val LUMIERE_MAX_LINES = 2

/** 行距（横排两行的行心距）与列距（竖排两列的列心距），以字号为单位。 */
const val LUMIERE_ROW_PITCH = 1.6
const val LUMIERE_COLUMN_PITCH = 1.6

/** 字形纹理按这个倍率画，放大的词只缩小不放大。 */
const val LUMIERE_MAX_WORD_SCALE = 1.5

/**
 * 文字测量。由 app 层用 `Paint` 实现（domain 不依赖 Android）；每次建场景一个，按（字号、文字）缓存。
 */
interface LumiereTextMeasurer {
    /** 字距（逻辑像素）。 */
    fun spacing(px: Double): Double

    /** 不折行的自然宽度：每个字后面都带字距，含最后一个字（与画布逐字宽度一致）。 */
    fun natural(text: String, px: Double): Double

    /** 单字的横向宽度（不含字距）。 */
    fun advance(char: String, px: Double): Double
}

/** 排版里的一个字。 */
class FlowGlyph(
    val char: String,
    /** 所在词的字号倍率。 */
    val scale: Double,
    /** 画布量出的横向宽度（已按字号倍率缩放）。 */
    val advance: Double,
    /** 竖排时直立（中日韩字、全角符号），否则侧转 90°。 */
    val upright: Boolean,
    /** 词的错落（逻辑像素，横排上下、竖排左右）。 */
    val jag: Double,
)

/** 一行在某种朝向、某种折法下的排版：每个字相对整块中心的位置、光斑路径、整块尺寸（逻辑像素，未缩放）。 */
class LineVariant(
    val points: List<Vec2>,
    /** 追字光斑沿着走的点：行心线（横排）或列心线（竖排）上，按阅读顺序。 */
    val spots: List<Vec2>,
    /** 沿行方向的长度（最长一行 / 一列）与垂直于行方向的厚度。 */
    val along: Double,
    val across: Double,
    /** 几行（几列）。 */
    val lines: Int,
    /** 字面实际占的宽高（以整块中心对称取，逻辑像素）。 */
    val inkWidth: Double,
    val inkHeight: Double,
)

/** 一行的四种排版：[朝向 0 横 / 1 竖][0 单行 / 1 折行]。 */
class LineFlow(val variants: Array<Array<LineVariant>>) {
    operator fun get(orient: Int): Array<LineVariant> = variants[orient]
}

/** 断行的原子单位：一个词，带上黏着它的标点；太长的词拆成单字。 */
private class Unit(val start: Int, var end: Int, val text: String, val px: Double)

private sealed class Piece {
    class Word(val unit: Unit) : Piece()
    class Space(val start: Int, val end: Int) : Piece()
}

/** 前置标点黏后一个词，其余标点黏前一个词。注意 `[` 在字符类里必须转义，否则整条正则非法。 */
private val OPENING_PUNCT = Regex("^[(\\[{（【《「『〈〔［“‘]+$")

private fun isSpace(glyph: FlowGlyph): Boolean = glyph.char.trim().isEmpty()

private fun textOf(glyphs: List<FlowGlyph>, start: Int, end: Int): String =
    buildString { for (i in start until end) append(glyphs[i].char) }

/**
 * 断行：把 pieces 按 [maxWidth] 贪心填行，最多 [lineLimit] 行。
 * 返回每行宽度与每个 piece 落在哪一行。
 */
private class RowLayout(val rowOfPiece: IntArray, val widths: DoubleArray)

private fun breakIntoRows(
    pieces: List<Piece>,
    pieceWidth: (Piece) -> Double,
    maxWidth: Double,
    lineLimit: Int,
): RowLayout {
    val rowOfPiece = IntArray(pieces.size)
    val widths = ArrayList<Double>()
    var row = 0
    var width = 0.0
    var hasContent = false
    for (index in pieces.indices) {
        val piece = pieces[index]
        val w = pieceWidth(piece)
        if (hasContent && width + w > maxWidth && row < lineLimit - 1) {
            widths += width
            row += 1
            width = 0.0
            hasContent = false
        }
        rowOfPiece[index] = row
        width += w
        if (piece is Piece.Word) hasContent = true
    }
    widths += width
    return RowLayout(rowOfPiece, widths.toDoubleArray())
}

/** 在某种朝向下排一行（四种版式之一）。 */
private fun buildVariant(
    measurer: LumiereTextMeasurer,
    glyphs: List<FlowGlyph>,
    pieces: List<Piece>,
    advances: DoubleArray,
    heroPx: Double,
    orient: Int,
    lineLimit: Int,
    limitPx: Double,
): LineVariant {
    val gapWidth = run {
        val px = heroPx
        max(0.0, measurer.natural("a a", px) - measurer.natural("aa", px))
    }
    fun pieceWidth(piece: Piece): Double = when (piece) {
        is Piece.Space -> gapWidth
        is Piece.Word -> {
            var sum = 0.0
            for (i in piece.unit.start until piece.unit.end) sum += advances[i]
            sum
        }
    }

    val total = pieces.sumOf { pieceWidth(it) }
    var layout = breakIntoRows(pieces, ::pieceWidth, limitPx, lineLimit)
    // 两行均衡：目标行宽 = (总宽 + 最宽的词) / 2 + 一个词间距。
    if (lineLimit > 1 && layout.widths.size == 1 && pieces.size > 1 && total > limitPx * 0.9) {
        val widest = pieces.filterIsInstance<Piece.Word>().maxOfOrNull { pieceWidth(it) } ?: total
        var target = (total + widest) / 2 + gapWidth
        var balanced = breakIntoRows(pieces, ::pieceWidth, target, lineLimit)
        if (balanced.widths.size > lineLimit) {
            target = total / 2 + widest + gapWidth
            balanced = breakIntoRows(pieces, ::pieceWidth, target, lineLimit)
        }
        if (balanced.widths.size in 2..lineLimit) layout = balanced
    }

    val count = layout.widths.size
    val rowOfGlyph = IntArray(glyphs.size) { -1 }
    val offsetOfGlyph = DoubleArray(glyphs.size)

    // 逐 piece 落到行内的偏移。
    val cursor = DoubleArray(count)
    pieces.forEachIndexed { pieceIndex, piece ->
        val row = layout.rowOfPiece[pieceIndex]
        when (piece) {
            is Piece.Space -> {
                // 空白字：落在词间距中间（行首则落在行首）。
                for (i in piece.start until piece.end) {
                    rowOfGlyph[i] = row
                    offsetOfGlyph[i] = cursor[row] + gapWidth / 2
                }
                cursor[row] += gapWidth
            }
            is Piece.Word -> {
                val unit = piece.unit
                val extent = pieceWidth(piece)
                val occupied = extent
                val ratio = if (extent > 0) occupied / extent else 0.0
                var inner = cursor[row]
                for (i in unit.start until unit.end) {
                    val advance = advances[i] * ratio
                    rowOfGlyph[i] = row
                    offsetOfGlyph[i] = inner + advance / 2
                    inner += advance
                }
                cursor[row] += occupied
            }
        }
    }
    // 行尾、行首剩下的空白：跟着前一个字（没有就后一个）。
    for (index in glyphs.indices) {
        if (rowOfGlyph[index] != -1) continue
        if (index > 0 && rowOfGlyph[index - 1] != -1) {
            rowOfGlyph[index] = rowOfGlyph[index - 1]
            offsetOfGlyph[index] = offsetOfGlyph[index - 1] + advances[index - 1] / 2
        }
    }
    for (index in glyphs.indices.reversed()) {
        if (rowOfGlyph[index] != -1) continue
        rowOfGlyph[index] = if (index + 1 < glyphs.size && rowOfGlyph[index + 1] != -1) rowOfGlyph[index + 1] else 0
        offsetOfGlyph[index] = if (index + 1 < glyphs.size) max(0.0, offsetOfGlyph[index + 1] - advances[index + 1] / 2) else 0.0
    }

    val along = layout.widths.maxOrNull() ?: 0.0
    val pitch = (if (orient == 0) LUMIERE_ROW_PITCH else LUMIERE_COLUMN_PITCH) * heroPx
    val points = ArrayList<Vec2>(glyphs.size)
    val spots = ArrayList<Vec2>(glyphs.size)
    var inkX = 0.0
    var inkY = 0.0
    glyphs.forEachIndexed { index, glyph ->
        val r = rowOfGlyph[index]
        val size = heroPx * glyph.scale
        if (orient == 0) {
            val x = offsetOfGlyph[index] - layout.widths[r] / 2
            val rowY = (r - (count - 1) / 2.0) * pitch
            points += Vec2(x, rowY + (1 - glyph.scale) * heroPx * 0.32 + glyph.jag)
            spots += Vec2(x, rowY)
            if (glyph.char.trim().isNotEmpty()) {
                inkX = max(inkX, abs(x) + advances[index] / 2)
                inkY = max(inkY, abs(points.last().y) + size / 2)
            }
        } else {
            val columnX = ((count - 1) / 2.0 - r) * pitch
            val y = offsetOfGlyph[index] - layout.widths[r] / 2
            points += Vec2(columnX + glyph.jag * 0.8, y)
            spots += Vec2(columnX, y)
            if (glyph.char.trim().isNotEmpty()) {
                inkX = max(inkX, abs(points.last().x) + size / 2)
                inkY = max(inkY, abs(y) + advances[index] / 2)
            }
        }
    }
    return LineVariant(
        points = points,
        spots = spots,
        along = along,
        across = (count - 1) * pitch + heroPx,
        lines = count,
        inkWidth = inkX * 2,
        inkHeight = inkY * 2,
    )
}

/** 太长的单位（一个词就超过行长上限）拆成单字，标点仍黏在前一个字上。 */
private fun splitLongUnits(
    glyphs: List<FlowGlyph>,
    pieces: List<Piece>,
    advances: DoubleArray,
    limit: Double,
    heroPx: Double,
): List<Piece> {
    val out = ArrayList<Piece>(pieces.size)
    for (piece in pieces) {
        if (piece !is Piece.Word) {
            out += piece
            continue
        }
        val unit = piece.unit
        var extent = 0.0
        for (i in unit.start until unit.end) extent += advances[i]
        if (extent <= limit || unit.end - unit.start < 2) {
            out += piece
            continue
        }
        for (index in unit.start until unit.end) {
            val char = glyphs[index].char
            val last = out.lastOrNull()
            if (last is Piece.Word && !char.first().isLetterOrDigit()) {
                last.unit.end = index + 1
                continue
            }
            out += Piece.Word(Unit(index, index + 1, char, heroPx * glyphs[index].scale))
        }
    }
    return out
}

/**
 * 排出一行的四种版式（横 / 竖 × 单行 / 两行）。
 *
 * @param limits 横排行长、竖排列长的上限（逻辑像素）：只用来决定哪些词长到必须拆字。
 */
fun lumiereFlowLine(
    measurer: LumiereTextMeasurer,
    glyphs: List<FlowGlyph>,
    words: List<LumiereWord>,
    heroPx: Double,
    limits: Pair<Double, Double>,
): LineFlow {
    val pieces = buildPieces(glyphs, words, heroPx)

    // 横排逐字宽度：每段的自然宽度按画布宽度分摊到字上。
    val horizontal = DoubleArray(glyphs.size)
    var cursor = 0
    for (word in words) {
        val start = max(cursor, min(glyphs.size, word.start))
        val end = min(glyphs.size, word.end)
        if (end > start) {
            val px = heroPx * glyphs[start].scale
            val text = textOf(glyphs, start, end)
            val width = measurer.natural(text, px)
            var canvas = 0.0
            for (i in start until end) canvas += glyphs[i].advance
            for (i in start until end) {
                horizontal[i] = if (canvas > 0) width * glyphs[i].advance / canvas else width / (end - start)
            }
        }
        cursor = max(cursor, end)
    }
    // 没被词覆盖的字用单字宽度。
    for (i in glyphs.indices) if (horizontal[i] <= 0.0) horizontal[i] = glyphs[i].advance
    // 竖排逐字长度：直立的字占一个字号（加字距），侧转的拉丁字母、数字占它的横排宽度。
    val vertical = DoubleArray(glyphs.size) { index ->
        if (glyphs[index].upright) heroPx * glyphs[index].scale * (1 + measurer.spacing(1.0) / max(heroPx, 1e-6)) else horizontal[index]
    }

    fun variant(orient: Int, lineLimit: Int): LineVariant {
        val advances = if (orient == 0) horizontal else vertical
        val limit = if (orient == 0) limits.first else limits.second
        val split = splitLongUnits(glyphs, pieces, advances, limit, heroPx)
        return buildVariant(measurer, glyphs, split, advances, heroPx, orient, lineLimit, limit)
    }

    return LineFlow(
        arrayOf(
            arrayOf(variant(0, 1), variant(0, LUMIERE_MAX_LINES)),
            arrayOf(variant(1, 1), variant(1, LUMIERE_MAX_LINES)),
        ),
    )
}

/** 把分词切成 pieces：词两端的空白单独成段，没被分词覆盖的字各成一段。 */
private fun buildPieces(glyphs: List<FlowGlyph>, words: List<LumiereWord>, heroPx: Double): List<Piece> {
    class Range(val start: Int, val end: Int, val word: Boolean)

    val ranges = ArrayList<Range>()
    var cursor = 0
    for (word in words) {
        val start = max(cursor, min(glyphs.size, word.start))
        val end = min(glyphs.size, word.end)
        for (index in cursor until start) ranges += Range(index, index + 1, false)
        if (end > start) ranges += Range(start, end, !word.blank)
        cursor = max(cursor, end)
    }
    for (index in cursor until glyphs.size) ranges += Range(index, index + 1, false)

    // 先拆出首尾空白，再决定这个 range 是词还是标点。
    class Span(val start: Int, val end: Int, val kind: Int) // 0 word, 1 punct, 2 space

    val spans = ArrayList<Span>()
    for (range in ranges) {
        var start = range.start
        var end = range.end
        val lead = ArrayList<Span>()
        val tail = ArrayList<Span>()
        while (start < end && isSpace(glyphs[start])) lead += Span(start, ++start, 2)
        while (end > start && isSpace(glyphs[end - 1])) tail.add(0, Span(end - 1, end--, 2))
        spans += lead
        if (end > start) spans += Span(start, end, if (range.word) 0 else 1)
        spans += tail
    }

    val pieces = ArrayList<Piece>()
    var pendingOpen: Span? = null
    fun pxOf(index: Int): Double = heroPx * glyphs[index].scale
    spans.forEachIndexed { index, span ->
        if (span.kind == 2) {
            pendingOpen?.let {
                pieces += Piece.Word(Unit(it.start, it.end, textOf(glyphs, it.start, it.end), pxOf(it.start)))
            }
            pendingOpen = null
            pieces += Piece.Space(span.start, span.end)
            return@forEachIndexed
        }
        val previous = pieces.lastOrNull()
        val next = spans.getOrNull(index + 1)
        if (span.kind == 1) {
            val text = textOf(glyphs, span.start, span.end)
            if (OPENING_PUNCT.matches(text) && next != null && next.kind != 2) {
                pendingOpen = pendingOpen?.let { Span(it.start, span.end, 1) } ?: span
                return@forEachIndexed
            }
            if (pendingOpen == null && previous is Piece.Word && previous.unit.end == span.start) {
                previous.unit.end = span.end
                return@forEachIndexed
            }
        }
        val start = pendingOpen?.start ?: span.start
        pendingOpen = null
        pieces += Piece.Word(Unit(start, span.end, textOf(glyphs, span.start, span.end), pxOf(span.start)))
    }
    pendingOpen?.let {
        pieces += Piece.Word(Unit(it.start, it.end, textOf(glyphs, it.start, it.end), pxOf(it.start)))
    }
    return pieces
}

/** 在缩放 scale 下，沿行长度 along 放进 budget 要再缩多少（不放大）。 */
fun lumiereFitScale(along: Double, budget: Double, scale: Double = 1.0): Double =
    min(1.0, budget / max(scale * along, 1e-6))

/** 这一行在缩放 scale 下要不要折：单行缩到 SINGLE_MIN_FIT 仍放不下，且折得开。 */
fun lumiereShouldWrap(flow: Array<LineVariant>, budget: Double, scale: Double): Boolean =
    flow[1].lines > 1 && scale * flow[0].along * LUMIERE_SINGLE_MIN_FIT > budget

/** 把中心 center 放进 [lo, hi]：整块长 extent，放不下时居中。 */
fun lumiereClampInto(center: Double, extent: Double, lo: Double, hi: Double): Double {
    if (extent >= hi - lo) return (lo + hi) / 2
    return min(hi - extent / 2, max(lo + extent / 2, center))
}

// ─── 槽位 ──────────────────────────────────────────────────────────────

/** 一行在某个槽位上的落点（高度单位；rotation 为弧度、wrap 0..1）。 */
data class LumiereSlot(
    val dx: Double,
    val dy: Double,
    val scale: Double,
    val alpha: Double,
    /** 朝向：0 横排，1 竖排。 */
    val orient: Double,
    val rotation: Double,
    /** 0 单行，1 折成两行（两列）。 */
    val wrap: Double,
)

/**
 * 纵横交错时一行的自由落点：上一行（−1）在上半圈、下一行（+1）在下半圈，角度与远近按种子；
 * 横竖都可能，横排的行倾斜得多一些。更远的位置（±2）沿同一方向再推出去、透明。
 */
fun lumiereFreePlacements(random: () -> Double, region: Region, nextAlpha: Double): Map<Int, LumiereSlot> {
    fun placement(upper: Boolean, alpha: Double): LumiereSlot {
        val angle = if (upper) PI * (1.12 + random() * 0.76) else PI * (0.12 + random() * 0.76)
        val rx = region.w * (0.24 + random() * 0.22)
        val ry = region.h * (0.3 + random() * 0.18)
        val vertical = random() < 0.5
        return LumiereSlot(
            dx = cos(angle) * rx,
            dy = sin(angle) * ry,
            scale = 0.5 + random() * 0.2,
            alpha = alpha,
            orient = if (vertical) 1.0 else 0.0,
            rotation = (random() - 0.5) * (if (vertical) 0.3 else 0.7),
            wrap = 0.0,
        )
    }
    fun farther(slot: LumiereSlot) = slot.copy(dx = slot.dx * 1.45, dy = slot.dy * 1.45, scale = slot.scale * 0.85, alpha = 0.0)
    val previous = placement(true, 0.9)
    val next = placement(false, nextAlpha)
    return mapOf(-1 to previous, 1 to next, -2 to farther(previous), 2 to farther(next))
}

private class StackGap(
    val previous: Double,
    val next: Double,
    val farPrevious: Double,
    val farNext: Double,
)

private val STACK_GAP_VERTICAL = StackGap(previous = 0.95, next = 0.88, farPrevious = 0.78, farNext = 0.7)
private val STACK_GAP_HORIZONTAL = StackGap(previous = 0.93, next = 0.735, farPrevious = 0.56, farNext = 0.56)

/**
 * 横排、竖排两种排版的固定槽位（相对文字区中心，高度单位）。relative = 行号 − 当前行号。
 * 邻行按实际厚度排开（竖排看宽度、横排看高度），折成两列 / 两行的行不会压到旁边的行。
 */
fun lumiereFixedSlot(
    typography: WindowTypography,
    relative: Int,
    region: Region,
    fontH: Double,
    nextAlpha: Double,
    across: (offset: Int, scale: Double) -> Double,
): LumiereSlot {
    fun slot(dx: Double, dy: Double, scale: Double, alpha: Double, orient: Double) =
        LumiereSlot(dx, dy, scale, alpha, orient, 0.0, 0.0)

    val vertical = typography == WindowTypography.VERTICAL
    val orient = if (vertical) 1.0 else 0.0
    if (relative == 0) return slot(0.0, 0.0, 1.0, 1.0, orient)
    val previous = relative < 0
    val far = abs(relative) > 1
    val nearScale = if (vertical) 0.58 else 0.52
    val scale = if (far) (if (vertical) 0.48 else 0.44) else nearScale
    val gap = if (vertical) STACK_GAP_VERTICAL else STACK_GAP_HORIZONTAL
    val sign = if (previous) -1.0 else 1.0
    var offset = across(0, 1.0) / 2 + (if (previous) gap.previous else gap.next) * fontH
    if (far) offset += across(sign.toInt(), nearScale) + (if (previous) gap.farPrevious else gap.farNext) * fontH
    offset += across(relative, scale) / 2
    val alpha = if (previous) (if (far) 0.0 else 0.9) else (if (far) 0.0 else nextAlpha)
    if (vertical) {
        // 竖排从右往左读：上一行在右、下一行在左。
        return slot(-sign * offset, sign * (if (far) 0.07 else 0.03), scale, alpha, orient)
    }
    return slot(sign * region.w * (if (far) 0.24 else 0.16), sign * offset, scale, alpha, orient)
}

/** 纵横交错时邻行与当前行之间至少留的空隙（以字号为单位）。 */
const val LUMIERE_CROSSED_CLEARANCE = 0.5

/** 堆叠轴：横排与纵横交错时各行上下排开（y），竖排时左右排开（x）。 */
fun lumiereStackX(kind: WindowTypography): Double = if (kind == WindowTypography.VERTICAL) 1.0 else 0.0

/**
 * 当前行为 c、排版为 kind 时第 index 行背离当前行的方向（堆叠轴上的 ±1，当前行为 0）：
 * 横排与纵横交错时上一行在上、下一行在下；竖排右起，上一行在右、下一行在左。
 */
fun lumiereAwayOf(index: Int, c: Int, kind: WindowTypography): Double {
    val side = when {
        index == c -> 0.0
        index < c -> -1.0
        else -> 1.0
    }
    return side * (if (kind == WindowTypography.VERTICAL) -1.0 else 1.0)
}

fun lumiereSameSlot(a: LumiereSlot, b: LumiereSlot): Boolean =
    a.dx == b.dx && a.dy == b.dy && a.scale == b.scale && a.alpha == b.alpha &&
        a.orient == b.orient && a.rotation == b.rotation && a.wrap == b.wrap

// ─── 词的样式 ──────────────────────────────────────────────────────────

/** 分词结果的一段（字素区间 [start, end)）。 */
data class LumiereWord(
    val text: String,
    val start: Int,
    val end: Int,
    /** 空白、标点、符号：不算词。 */
    val blank: Boolean,
)

/** 常见的虚词、代词与助词：单字时小一号。 */
private val FUNCTION_WORDS: Set<String> =
    "的了在把是我你他她它们和与也就都着过吗呢吧啊呀哦被让给从向到这那之而又很".map { it.toString() }.toSet()

private val MINOR_LATIN = setOf(
    "a", "an", "the", "of", "to", "in", "on", "at", "me", "my", "with",
    "and", "or", "is", "i", "you", "it", "by", "for",
)

/** 每个词的字号倍率（与 [words] 一一对应）。按种子确定。 */
fun lumiereWordScales(words: List<LumiereWord>, seed: String, rng: () -> Double): List<Double> {
    fun lengthOf(word: LumiereWord) = word.end - word.start
    fun minor(word: LumiereWord): Boolean = word.blank ||
        (lengthOf(word) == 1 && FUNCTION_WORDS.contains(word.text)) ||
        MINOR_LATIN.contains(word.text.lowercase())

    // 重点词：最长的实词；一样长取靠后的（句尾的词更像落点）。
    var key = -1
    words.forEachIndexed { index, word ->
        if (minor(word)) return@forEachIndexed
        if (key < 0 || lengthOf(word) >= lengthOf(words[key])) key = index
    }
    return words.mapIndexed { index, word ->
        val jitter = rng()
        // 空白保持原宽（缩小会把英文的词挤在一起）；标点与符号才算小字。
        if (word.blank && word.text.trim().isEmpty()) 1.0
        else if (index == key && words.size > 1) 1.45
        else if (minor(word)) 0.62
        else 0.85 + jitter * 0.35
    }
}

/**
 * 错落：每个词在行的垂直方向上的错位（以字号为单位；横排时上下、竖排时左右）。
 * 重点词不动，小字错得多，其余按种子上下跳。
 */
fun lumiereWordJags(words: List<LumiereWord>, scales: List<Double>, rng: () -> Double): List<Double> {
    val keyScale = scales.maxOrNull() ?: 1.0
    return words.mapIndexed { index, _ ->
        val offset = (rng() - 0.5) * 2
        val scale = scales.getOrElse(index) { 1.0 }
        if (scale == keyScale && words.size > 1) 0.0 else offset * (if (scale < 0.7) 0.32 else 0.2)
    }
}

/**
 * 把一行切成词（字素区间）。走公共 [LyricWordSegmentation.segmentLyricWords]
 * （保存分词 → icu-folia 预切 → 自动分词）：用户保存的精细分词、以及 icu-folia 的中文词粒度
 * 都会改变词形/字号层级。时间仍由 `lumiereBuildWords` 之外的逐词时间轴单独映射。
 */
fun lumiereBuildWords(line: dev.folia.domain.lyrics.hanabi.HanabiLine, graphemes: List<String>): List<LumiereWord> {
    if (graphemes.isEmpty()) return emptyList()
    val segments = LyricWordSegmentation.segmentLyricWords(line.text, line.wordSegments, line.autoWordSegments)
    if (segments.isEmpty()) {
        return listOf(LumiereWord(line.text, 0, graphemes.size, blank = false))
    }
    val starts = ArrayList<Int>(graphemes.size)
    var offset = 0
    for (g in graphemes) {
        starts += offset
        offset += g.length
    }
    fun indexAt(unit: Int): Int {
        var k = 0
        while (k + 1 < starts.size && starts[k + 1] <= unit) k += 1
        return k
    }
    val words = ArrayList<LumiereWord>(segments.size)
    for (segment in segments) {
        if (segment.text.isEmpty()) continue
        val length = lumiereGraphemes(segment.text).size
        if (length == 0) continue
        val start = indexAt(segment.index)
        val end = min(start + length, graphemes.size)
        if (end > start) {
            words += LumiereWord(segment.text, start, end, blank = !segment.isWordLike)
        }
    }
    if (words.isEmpty()) return listOf(LumiereWord(line.text, 0, graphemes.size, blank = false))
    return words
}

/** 逐字的点亮窗口（秒）。 */
data class LumiereGlyphTiming(val start: Double, val end: Double)

fun lumiereClamp01(value: Double): Double = min(1.0, max(0.0, value))

fun lumiereSmooth(value: Double): Double {
    val t = lumiereClamp01(value)
    return t * t * (3 - 2 * t)
}

fun lumiereEaseInOutCubic(value: Double): Double {
    val t = lumiereClamp01(value)
    return if (t < 0.5) 4 * t * t * t else 1 - Math.pow(-2 * t + 2, 3.0) / 2
}

/** 换位用更柔的正弦缓动：两端的减速比三次曲线平缓，叠在漂移上不会有「停住」的感觉。 */
fun lumiereEaseInOutSine(value: Double): Double = (1 - cos(PI * lumiereClamp01(value))) / 2

fun lumiereLerp(a: Double, b: Double, k: Double): Double = a + (b - a) * k

fun lumiereLerpPoint(a: Vec2, b: Vec2, k: Double): Vec2 = Vec2(lumiereLerp(a.x, b.x, k), lumiereLerp(a.y, b.y, k))

/** 0 = 还没唱到，1 = 已唱完。字的时长太短时至少给 80ms，点亮不至于一闪而过。 */
fun lumiereGlyphProgress(timing: LumiereGlyphTiming, time: Double): Double =
    lumiereClamp01((time - timing.start) / max(timing.end - timing.start, 0.08))

/** 点亮瞬间的闪点：attack 秒平滑升起，之后按 decay 秒指数衰减。 */
fun lumiereFlashEnvelope(timing: LumiereGlyphTiming, time: Double, decay: Double = 0.5, attack: Double = 0.15): Double {
    val age = time - timing.start
    if (age <= 0) return 0.0
    if (age < attack) return lumiereSmooth(age / attack)
    return Math.exp(-(age - attack) / decay)
}

/** 行内是否直立（中日韩、全角符号）。 */
fun lumiereIsUpright(char: String): Boolean {
    if (char.isEmpty()) return true
    val cp = char.codePointAt(0)
    // CJK 统一表意文字、假名、谚文、全角标点。
    return (cp in 0x2E80..0x9FFF) || (cp in 0xAC00..0xD7AF) || (cp in 0xF900..0xFAFF) ||
        (cp in 0xFF00..0xFFEF) || (cp in 0x3000..0x303F) || (cp in 0x20000..0x2FA1F)
}

/** 浮点取模（与 JS 的 `%` 同语义）。 */
internal fun lumiereJsMod(value: Double, divisor: Double): Double = value - divisor * floor(value / divisor)

/** 字素切分（Unicode 码点级，与 `LyricGraphemeTiming` 同一近似）。 */
fun lumiereGraphemes(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val out = ArrayList<String>(text.length)
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val count = Character.charCount(cp)
        out += text.substring(i, i + count)
        i += count
    }
    return out
}
