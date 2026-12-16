package dev.folia.domain.lyrics.hanabi

import dev.folia.domain.lyrics.hanabi.HanabiParagraphs.StructureLine
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 上游 `hanabiProgram.ts` + `program.ts` 的移植：歌词 → 段落 → 镜头 → 预设。
 *
 * 纯函数，不碰渲染；同样的歌词与种子永远得到同样的程序。
 */

data class HanabiSlice(
    val lineIndex: Int,
    /** 行内文字偏移（UTF-16），[startOffset, endOffset)。 */
    val startOffset: Int,
    val endOffset: Int,
)

data class HanabiShot(
    val id: String,
    val kind: String,
    /** 覆盖的文字（一般一段）；间奏镜头为空。 */
    val slices: List<HanabiSlice>,
    val startTime: Double,
    val endTime: Double,
    val lyricEndTime: Double,
    val isBridge: Boolean,
    /** 借用哪个预设的文字处理。 */
    val typography: String? = null,
    val block: BlockStyle? = null,
    val enter: EnterFx? = null,
    val burst: BurstKind? = null,
    val textHidden: Boolean = false,
)

data class HanabiTransitionOut(
    val kind: HanabiTransitions.Kind,
    val startTime: Double,
    val endTime: Double,
)

data class HanabiProgramParagraph(
    val id: String,
    val index: Int,
    val kind: ParagraphKind,
    val startTime: Double,
    val endTime: Double,
    /** 最后一行唱完的时刻（纯间奏段为段落结束）。 */
    val lyricEndTime: Double,
    val lineIndices: List<Int>,
    val lines: List<HanabiLine>,
    val shots: List<HanabiShot>,
    val transitionOut: HanabiTransitionOut?,
)

data class HanabiProgram(
    val version: Int = 1,
    val seed: String,
    /** 没有歌词，整首都是间奏镜头。 */
    val instrumental: Boolean,
    val duration: Double,
    /** 最后一行唱完的时刻（片尾卡从这里开始）；纯音乐为 null。 */
    val lyricEndTime: Double?,
    val paragraphs: List<HanabiProgramParagraph>,
    val chorus: List<HanabiChorusSpan>,
)

data class HanabiParams(
    /** 行与行之间空隙不少于这么多秒出间奏镜头。 */
    val bridgeGap: Double = 3.0,
    /** 一行超过这么多个字就在词边界切成两三个镜头。 */
    val maxChars: Int = 18,
    /** 一行长于这么多秒也切开。 */
    val maxLineSeconds: Double = 6.0,
)

object HanabiProgramCompiler {

    private const val INSTRUMENTAL_DURATION = 480.0
    private const val INSTRUMENTAL_PARAGRAPH = 28.0
    private const val BRIDGE_SHOT = 7.0
    private const val BRIDGE_SPLIT = 10.0
    private const val BRIDGE_TAIL = 0.6
    private const val MAX_PIECES = 3
    private const val RECENT = 6

    private val MOODS_BY_KIND: Map<ParagraphKind, List<ParagraphMood>?> = mapOf(
        ParagraphKind.CHORUS to listOf(ParagraphMood.LOUD, ParagraphMood.NEUTRAL),
        ParagraphKind.LIFT to listOf(ParagraphMood.LOUD, ParagraphMood.NEUTRAL),
        ParagraphKind.VERSE to listOf(ParagraphMood.NEUTRAL, ParagraphMood.QUIET),
        ParagraphKind.BREATH to listOf(ParagraphMood.QUIET, ParagraphMood.NEUTRAL),
        ParagraphKind.OUTRO to listOf(ParagraphMood.QUIET, ParagraphMood.NEUTRAL),
        ParagraphKind.BREAK to null,
    )

    // ─── 分词与切片 ─────────────────────────────────────────────────────

    data class LocatedWord(val word: HanabiWord, val start: Int, val end: Int)

    /** 逐字时间里的词在文本里的位置；对不上返回 null。 */
    private fun locateWords(line: HanabiLine): List<LocatedWord>? {
        val text = line.text
        val located = ArrayList<LocatedWord>()
        var cursor = 0
        for (word in line.words) {
            if (word.text.isEmpty()) continue
            val index = text.indexOf(word.text, cursor)
            if (index < 0) return null
            located += LocatedWord(word, index, index + word.text.length)
            cursor = index + word.text.length
        }
        return located.ifEmpty { null }
    }

    data class Segment(val startOffset: Int, val endOffset: Int, val startTime: Double, val endTime: Double)

    /**
     * 把一行切成词（切长行的边界）：有逐字时间就用逐字时间的词；
     * 否则用上游同款 `segmentLyricWords`（ICU 词粒度）分词，时间按文字偏移在整行里线性分配，
     * 空白与标点并进前一个词。
     */
    fun segmentHanabiLine(line: HanabiLine): List<Segment> {
        val text = line.text
        val located = locateWords(line)
        if (located != null && located.size >= 2) {
            return located.map { Segment(it.start, it.end, it.word.start, it.word.end) }
        }
        val pieces = HanabiWordSegmentation.segmentLyricWords(line)
            .map { Segment(it.index, it.index + it.text.length, 0.0, 0.0) }
        val merged = ArrayList<Segment>()
        for (piece in pieces) {
            val last = merged.lastOrNull()
            val slice = text.substring(piece.startOffset, piece.endOffset)
            if (last != null && !HanabiWordSegmentation.hasLetters(slice)) {
                merged[merged.size - 1] = last.copy(endOffset = piece.endOffset)
            } else {
                merged += piece
            }
        }
        val length = max(text.length, 1)
        fun timeAt(offset: Int) = line.start + (line.end - line.start) * (offset.toDouble() / length)
        return merged.map { Segment(it.startOffset, it.endOffset, timeAt(it.startOffset), timeAt(it.endOffset)) }
    }

    /** 一行在 [startOffset, endOffset) 这段文字上的切片：词按偏移裁开，时间按比例分配。 */
    fun sliceLine(line: HanabiLine, startOffset: Int, endOffset: Int): HanabiLine {
        val text = line.text
        val start = max(0, min(startOffset, text.length))
        val end = max(start, min(endOffset, text.length))
        if (start == 0 && end == text.length) return line
        val located = locateWords(line) ?: listOf(LocatedWord(HanabiWord(text, line.start, line.end), 0, text.length))
        val words = ArrayList<HanabiWord>()
        for (item in located) {
            val from = max(item.start, start)
            val to = min(item.end, end)
            if (to <= from) continue
            val span = max(item.end - item.start, 1)
            val duration = item.word.end - item.word.start
            words += HanabiWord(
                text = text.substring(from, to),
                start = item.word.start + duration * ((from - item.start).toDouble() / span),
                end = item.word.start + duration * ((to - item.start).toDouble() / span),
            )
        }
        val fullText = text.substring(start, end)
        if (words.isEmpty()) {
            val length = max(text.length, 1)
            fun timeAt(offset: Int) = line.start + (line.end - line.start) * (offset.toDouble() / length)
            words += HanabiWord(fullText, timeAt(start), timeAt(end))
        }
        return line.copy(
            text = fullText,
            words = words,
            start = words.first().start,
            end = words.last().end,
        )
    }

    /** 镜头的文字：切片拼成一行（跨行的切片之间加一个空格）。间奏返回 null。 */
    fun shotLine(lines: Map<Int, HanabiLine>, slices: List<HanabiSlice>): HanabiLine? {
        val parts = slices.mapNotNull { slice ->
            val line = lines[slice.lineIndex] ?: return@mapNotNull null
            sliceLine(line, slice.startOffset, slice.endOffset).takeIf { it.text.trim().isNotEmpty() }
        }
        if (parts.isEmpty()) return null
        if (parts.size == 1) return parts.first()
        val words = ArrayList<HanabiWord>()
        parts.forEachIndexed { index, part ->
            if (index > 0) {
                val gapAt = words.last().end
                words += HanabiWord(" ", gapAt, max(gapAt, part.start))
            }
            words += part.words
        }
        return parts.first().copy(
            text = words.joinToString("") { it.text },
            words = words,
            start = parts.first().start,
            end = parts.maxOf { it.end },
        )
    }

    private fun visibleLength(text: String) = text.codePoints().toArray().count { Character.isWhitespace(it).not() }

    data class LinePiece(val slice: HanabiSlice, val startTime: Double, val lyricEndTime: Double)

    /** 一行 → 1–3 段：超过 maxChars 个字或 maxLineSeconds 秒时，在最接近等分处的词边界切开。 */
    fun splitLine(unified: StructureLine, params: HanabiParams): List<LinePiece> {
        val line = unified.line
        val text = line.text
        val whole = listOf(LinePiece(HanabiSlice(unified.sourceIndex, 0, text.length), line.start, unified.renderEndTime))
        val count = visibleLength(text)
        val duration = line.end - line.start
        val maxChars = max(4, params.maxChars)
        val maxSeconds = max(1.0, params.maxLineSeconds)
        if (count <= maxChars && duration <= maxSeconds) return whole
        val segments = segmentHanabiLine(line)
        val pieces = min(MAX_PIECES, min(segments.size, max(2, ceil(max(count.toDouble() / maxChars, duration / maxSeconds)).toInt())))
        if (pieces < 2) return whole
        // 可切的位置：第 j 个词之后（下一个词的起点）。
        val cuts = ArrayList<Int>()
        var after = -1
        for (k in 1 until pieces) {
            val target = text.length.toDouble() * k / pieces
            var best = -1
            for (j in after + 1..segments.size - 1 - (pieces - k)) {
                val offset = segments[j + 1].startOffset
                if (best < 0 || abs(offset - target) < abs(segments[best + 1].startOffset - target)) best = j
            }
            if (best < 0) break
            cuts += best
            after = best
        }
        if (cuts.isEmpty()) return whole
        val bounds = listOf(-1) + cuts + listOf(segments.size - 1)
        val result = ArrayList<LinePiece>()
        for (k in 0 until bounds.size - 1) {
            val first = segments[bounds[k] + 1]
            val last = segments[bounds[k + 1]]
            val isFirst = k == 0
            val isLast = k == bounds.size - 2
            result += LinePiece(
                slice = HanabiSlice(
                    lineIndex = unified.sourceIndex,
                    startOffset = if (isFirst) 0 else first.startOffset,
                    endOffset = if (isLast) text.length else segments[bounds[k + 1] + 1].startOffset,
                ),
                startTime = if (isFirst) line.start else first.startTime,
                lyricEndTime = if (isLast) unified.renderEndTime else last.endTime,
            )
        }
        return result
    }

    data class PlannedShot(
        val slices: List<HanabiSlice>,
        /** 该行上的第几个镜头；间奏为 null。 */
        val slot: String?,
        val startTime: Double,
        val endTime: Double,
        val lyricEndTime: Double,
        val isBridge: Boolean,
    )

    /**
     * 镜头的时间：一段一个镜头，从它的第一个字开始（段首镜头从段落开始），到下一个镜头开始为止，首尾相接；
     * 行后的空隙不少于 bridgeGap 时，镜头在唱完后 0.6 秒收住，空隙交给间奏镜头。
     */
    fun planShots(lines: List<StructureLine>, paragraphStart: Double, paragraphEnd: Double, params: HanabiParams): List<PlannedShot> {
        val pieces = lines.flatMap { line ->
            splitLine(line, params).mapIndexed { index, piece -> piece to "s$index" }
        }
        val shots = ArrayList<PlannedShot>()
        var cursor = if (pieces.isNotEmpty()) min(paragraphStart, pieces.first().first.startTime) else paragraphStart
        pieces.forEachIndexed { index, (piece, slot) ->
            val start = cursor
            val nextStart = max(pieces.getOrNull(index + 1)?.first?.startTime ?: paragraphEnd, start + 0.05)
            val lyricEnd = piece.lyricEndTime
            if (index < pieces.size - 1 && nextStart - lyricEnd >= params.bridgeGap) {
                val end = max(start + 0.05, lyricEnd + BRIDGE_TAIL)
                shots += PlannedShot(listOf(piece.slice), slot, start, end, lyricEnd, false)
                shots += PlannedShot(emptyList(), null, end, nextStart, nextStart, true)
            } else {
                val end = if (index < pieces.size - 1) nextStart else max(nextStart, lyricEnd)
                shots += PlannedShot(listOf(piece.slice), slot, start, end, min(lyricEnd, end), false)
            }
            cursor = shots.last().endTime
        }
        if (pieces.isEmpty() && paragraphEnd > paragraphStart) {
            shots += PlannedShot(emptyList(), null, paragraphStart, paragraphEnd, paragraphEnd, true)
        }
        return shots
    }

    // ─── 选预设 ─────────────────────────────────────────────────────────

    data class Chain(var recent: List<String> = emptyList(), var family: String? = null)

    /**
     * 选预设：全部预设 → 间奏偏向的族 → 段落性质对应的 mood → 避开最近用过的与上一个的族；
     * 每一步筛空了就不收。
     */
    fun castShot(
        seed: String,
        paragraphIndex: Int,
        shotIndex: Int,
        kind: ParagraphKind,
        isBridge: Boolean,
        chain: Chain,
    ): String {
        var candidates: List<String> = HanabiCatalog.kinds
        fun narrow(keep: (String) -> Boolean) {
            val next = candidates.filter(keep)
            if (next.isNotEmpty()) candidates = next
        }
        if (isBridge) narrow { HanabiCatalog.profileOf(it).family in HanabiCatalog.BRIDGE_FAMILIES }
        MOODS_BY_KIND[kind]?.let { moods -> narrow { HanabiCatalog.profileOf(it).mood in moods } }
        narrow { it !in chain.recent }
        chain.family?.let { family -> narrow { HanabiCatalog.profileOf(it).family != family } }
        val random = HanabiRandom.rng("$seed:$paragraphIndex:$shotIndex:hanabi-cast")
        return candidates[(random() * candidates.size).toInt().coerceIn(0, candidates.size - 1)]
    }

    fun advanceChain(chain: Chain, kind: String) {
        chain.recent = (chain.recent + kind).takeLast(RECENT)
        chain.family = HanabiCatalog.profileOf(kind).family
    }

    /** 镜头的文字处理：排版组件指向的预设的 text，再套上色块与入场组件。 */
    fun shotText(shot: HanabiShot): TextSpec {
        val text = HanabiCatalog.profileOf(shot.typography ?: shot.kind).text
        val block = shot.block ?: text.block
        val enter = shot.enter ?: text.enter
        return if (block == text.block && enter == text.enter) text else text.copy(block = block, enter = enter)
    }

    fun resolveShotProfile(shot: HanabiShot): HanabiProfile {
        val base = HanabiCatalog.profileOf(shot.kind)
        val text = shotText(shot)
        val burst = if (shot.burst != null && shot.burst != base.burst?.kind) {
            HanabiCatalog.burstPreset(shot.burst, base.burst?.colors ?: listOf(0, 1, 2))
        } else {
            base.burst
        }
        if (text == base.text && burst == base.burst) return base
        return base.copy(text = text, burst = burst)
    }

    // ─── 整首编译 ───────────────────────────────────────────────────────

    private data class ParagraphPlan(
        val lines: List<StructureLine>,
        val kind: ParagraphKind,
        val startTime: Double,
        val endTime: Double,
        val lyricEndTime: Double,
    )

    /** 段落最后一个镜头后面空隙够长时，镜头在唱完后收住，剩下的交给间奏镜头。 */
    private fun closeTail(shots: List<PlannedShot>, endTime: Double, params: HanabiParams): List<PlannedShot> {
        val last = shots.lastOrNull() ?: return shots
        if (last.isBridge || endTime - last.lyricEndTime < params.bridgeGap) return shots
        val end = max(last.startTime + 0.05, last.lyricEndTime + BRIDGE_TAIL)
        return shots.dropLast(1) + last.copy(endTime = end) +
            PlannedShot(emptyList(), null, end, endTime, endTime, true)
    }

    /** 把过长的间奏镜头等分成约 BRIDGE_SHOT 秒的几段。 */
    private fun splitLongBridges(shots: List<PlannedShot>): List<PlannedShot> = shots.flatMap { shot ->
        val length = shot.endTime - shot.startTime
        if (!shot.isBridge || length <= BRIDGE_SPLIT) return@flatMap listOf(shot)
        val count = max(2, (length / BRIDGE_SHOT).roundToInt())
        (0 until count).map { index ->
            val startTime = shot.startTime + length * index / count
            val endTime = if (index == count - 1) shot.endTime else shot.startTime + length * (index + 1) / count
            PlannedShot(emptyList(), null, startTime, endTime, endTime, true)
        }
    }

    private data class LyricPlan(
        val plans: List<ParagraphPlan>,
        val lyricEndTime: Double,
        val programEnd: Double,
    )

    /** 有歌词时的段落计划：可选的前奏段 + 分段结果，首尾相接铺到 programEnd。 */
    private fun planLyricParagraphs(lines: List<HanabiLine>, params: HanabiParams, duration: Double?): LyricPlan {
        val structure = HanabiParagraphs.buildStructureLines(lines)
        val drafts = HanabiParagraphs.draftParagraphs(structure, HanabiParagraphs.resolveGapThreshold(lines))
        val lyricEndTime = structure.maxOf { it.renderEndTime }
        val programEnd = max(lyricEndTime, duration ?: 0.0)
        val firstStart = structure.first().line.start
        val plans = ArrayList<ParagraphPlan>()
        // 前奏够长时单独成一个间奏段：开头就有烟花一路升空，第一句不从空画面开始。
        val intro = firstStart >= params.bridgeGap
        if (intro) plans += ParagraphPlan(emptyList(), ParagraphKind.BREAK, 0.0, firstStart, firstStart)
        drafts.forEachIndexed { index, draft ->
            val next = drafts.getOrNull(index + 1)
            plans += ParagraphPlan(
                lines = draft.lines,
                kind = HanabiParagraphs.classifyParagraph(draft.lines, index, drafts.size),
                startTime = if (index == 0 && !intro) min(0.0, firstStart) else draft.lines.first().line.start,
                endTime = next?.lines?.first()?.line?.start ?: programEnd,
                lyricEndTime = draft.lines.last().renderEndTime,
            )
        }
        return LyricPlan(plans, lyricEndTime, programEnd)
    }

    /** 纯音乐的段落计划：duration 等分成约 INSTRUMENTAL_PARAGRAPH 秒的段落。 */
    private fun planInstrumentalParagraphs(duration: Double): List<ParagraphPlan> {
        val count = max(1, (duration / INSTRUMENTAL_PARAGRAPH).roundToInt())
        return (0 until count).map { index ->
            val startTime = duration * index / count
            val endTime = if (index == count - 1) duration else duration * (index + 1) / count
            ParagraphPlan(emptyList(), ParagraphKind.BREAK, startTime, endTime, endTime)
        }
    }

    /**
     * 编译整首歌。lines 按时间排序；seed 缺省 "hanabi"。
     * 纯函数：同样的输入得到逐字段相同的程序。
     */
    fun compile(
        lines: List<HanabiLine>,
        seed: String = "hanabi",
        params: HanabiParams = HanabiParams(),
        duration: Double? = null,
    ): HanabiProgram {
        val instrumental = lines.isEmpty()
        val lyric = if (instrumental) null else planLyricParagraphs(lines, params, duration)
        val instrumentalDuration = max(1.0, if (duration != null && duration > 0) duration else INSTRUMENTAL_DURATION)
        val plans = lyric?.plans ?: planInstrumentalParagraphs(instrumentalDuration)

        val chain = Chain()
        var previousTransition: HanabiTransitions.Kind? = null
        val paragraphs = plans.mapIndexed { index, plan ->
            val planned = splitLongBridges(closeTail(planShots(plan.lines, plan.startTime, plan.endTime, params), plan.endTime, params))
            val shots = planned.mapIndexed { shotIndex, shot ->
                val kind = castShot(seed, index, shotIndex, plan.kind, shot.isBridge, chain)
                advanceChain(chain, kind)
                HanabiShot(
                    id = "p$index-hb$shotIndex",
                    kind = kind,
                    slices = shot.slices,
                    startTime = shot.startTime,
                    endTime = shot.endTime,
                    lyricEndTime = shot.lyricEndTime,
                    isBridge = shot.isBridge,
                )
            }
            val next = plans.getOrNull(index + 1)
            var transitionOut: HanabiTransitionOut? = null
            if (next != null) {
                val kind = HanabiTransitions.choose(seed, index, previousTransition)
                previousTransition = kind
                val gap = next.startTime - plan.lyricEndTime
                transitionOut = HanabiTransitionOut(
                    kind = kind,
                    startTime = max(plan.startTime, plan.endTime - HanabiTransitions.duration(kind, gap)),
                    endTime = plan.endTime,
                )
            }
            val lineIndices = shots.flatMap { it.slices }.map { it.lineIndex }.distinct().sorted()
            HanabiProgramParagraph(
                id = "hanabi-p$index",
                index = index,
                kind = plan.kind,
                startTime = plan.startTime,
                endTime = plan.endTime,
                lyricEndTime = plan.lyricEndTime,
                lineIndices = lineIndices,
                lines = lineIndices.map { lines[it] },
                shots = shots,
                transitionOut = transitionOut,
            )
        }

        return HanabiProgram(
            version = 1,
            seed = seed,
            instrumental = instrumental,
            duration = lyric?.programEnd ?: instrumentalDuration,
            lyricEndTime = lyric?.lyricEndTime,
            paragraphs = paragraphs,
            chorus = HanabiParagraphs.chorusSpans(lines),
        )
    }

    /** 时刻 time 所在的段落序号（第一段之前算第一段，最后一段之后算最后一段）。 */
    fun paragraphIndexAt(program: HanabiProgram, time: Double): Int {
        for (index in program.paragraphs.indices.reversed()) {
            if (time >= program.paragraphs[index].startTime) return index
        }
        return 0
    }
}
