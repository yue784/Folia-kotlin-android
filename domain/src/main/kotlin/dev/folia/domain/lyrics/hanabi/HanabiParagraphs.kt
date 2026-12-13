package dev.folia.domain.lyrics.hanabi

import kotlin.math.max
import kotlin.math.min

/**
 * 上游 `src/components/visualizer/paragraphStructure.ts` 的移植（绘光 / 花火 / 蛋彩共用）：
 * 空隙中位数 × 2.5 定阈值、元数据变化切段、超限段落在最大空隙处切开、按副歌标记 / 时长 / 词数 / 标点分类。
 */
object HanabiParagraphs {

    data class Params(
        /** 段落切分阈值 = 相邻行空隙中位数 × multiplier，钳在 [min, max] 秒。 */
        val gapMultiplier: Double = 2.5,
        val gapMin: Double = 1.25,
        val gapMax: Double = 3.5,
        /** 超过行数或时长的段落在最大空隙处切开。 */
        val maxLines: Int = 6,
        val maxDuration: Double = 18.0,
        /** 超限段落的左半部分也继续切。 */
        val recursiveSplit: Boolean = true,
    )

    data class StructureLine(
        val sourceIndex: Int,
        val line: HanabiLine,
        /** 视觉结束时间（不越过下一行开始）。 */
        val renderEndTime: Double,
    )

    enum class Boundary(val key: String) {
        SONG_START("song-start"), TIME_GAP("time-gap"), METADATA("metadata"),
        DURATION_CAP("duration-cap"), LINE_CAP("line-cap"), INTRO("intro"), INSTRUMENTAL("instrumental"),
    }

    data class Draft(val lines: List<StructureLine>, val boundary: Boundary)

    /** 编译用的行：视觉结束时间可以超出 endTime，但不越过下一行开始。 */
    fun buildStructureLines(lines: List<HanabiLine>): List<StructureLine> =
        lines.mapIndexed { index, line ->
            StructureLine(
                sourceIndex = index,
                line = line,
                renderEndTime = max(
                    line.start,
                    min(line.renderEnd, lines.getOrNull(index + 1)?.start ?: Double.POSITIVE_INFINITY),
                ),
            )
        }

    fun resolveGapThreshold(lines: List<HanabiLine>, params: Params = Params()): Double {
        val gaps = lines.drop(1).mapIndexedNotNull { index, line ->
            val prev = lines[index]
            val gap = line.start - min(prev.renderEnd, line.start)
            if (gap > 0) gap else null
        }
        return clamp(median(gaps) * params.gapMultiplier, params.gapMin, params.gapMax)
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.5
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2
        } else {
            sorted[middle]
        }
    }

    fun metadataChanged(previous: HanabiLine, next: HanabiLine): Boolean =
        (previous.blockIndex != null && next.blockIndex != null && previous.blockIndex != next.blockIndex) ||
            (previous.songPart != null && next.songPart != null && previous.songPart != next.songPart)

    /** 超过行数或时长的段落在最大空隙处切开；recursiveSplit 时左半部分也继续切。 */
    fun splitOversizedDraft(draft: Draft, params: Params): List<Draft> {
        val output = ArrayList<Draft>()
        var remaining = draft.lines
        var boundary = draft.boundary
        var guard = 0
        while (remaining.size > params.maxLines ||
            (remaining.size > 1 && remaining.last().renderEndTime - remaining.first().line.start > params.maxDuration)
        ) {
            if (guard++ > 1000) break
            val candidates = remaining.subList(2, max(2, remaining.size - 1)).mapIndexed { offset, line ->
                (offset + 2) to (line.line.start - remaining[offset + 1].renderEndTime)
            }
            val valid = candidates.filter { !it.second.isNaN() }
            val rawSplit = valid.maxByOrNull { it.second }?.first ?: min(4, remaining.size - 1)
            val splitIndex = max(1, rawSplit)
            val head = Draft(remaining.subList(0, splitIndex), boundary)
            if (params.recursiveSplit) output += splitOversizedDraft(head, params) else output += head
            remaining = remaining.subList(splitIndex, remaining.size)
            boundary = if (output.last().lines.size >= params.maxLines) Boundary.LINE_CAP else Boundary.DURATION_CAP
        }
        output += Draft(remaining, boundary)
        return output
    }

    /** 自动分段：元数据变化或空隙超过阈值处切开，再按上限切开超长的段落。 */
    fun draftParagraphs(lines: List<StructureLine>, threshold: Double, params: Params = Params()): List<Draft> {
        val drafts = ArrayList<Draft>()
        var current = Draft(emptyList(), Boundary.SONG_START)
        lines.forEachIndexed { index, line ->
            val previous = lines.getOrNull(index - 1)
            val gap = if (previous != null) line.line.start - previous.renderEndTime else 0.0
            val boundary = when {
                previous != null && metadataChanged(previous.line, line.line) -> Boundary.METADATA
                previous != null && gap >= threshold -> Boundary.TIME_GAP
                else -> null
            }
            if (boundary != null && current.lines.isNotEmpty()) {
                drafts += splitOversizedDraft(current, params)
                current = Draft(emptyList(), boundary)
            }
            current = current.copy(lines = current.lines + line)
        }
        if (current.lines.isNotEmpty()) drafts += splitOversizedDraft(current, params)
        return drafts
    }

    /** 一行里「像词」的片段数（上游 `segmentLyricWords(...).filter(isWordLike)`）。 */
    fun countWordLike(line: HanabiLine): Int =
        if (line.words.isEmpty()) {
            if (line.text.isBlank()) 0 else 1
        } else {
            line.words.count { word -> word.text.any { it.isLetterOrDigit() } }
        }

    /** 段落性质：副歌标记 → 间奏标记 → 最后一段是尾声 → 短或词少是换气 → 标点多或词密是上扬 → 其余是主歌。 */
    fun classifyParagraph(lines: List<StructureLine>, index: Int, total: Int): ParagraphKind {
        if (lines.any { it.line.isChorus || Regex("chorus|副歌", RegexOption.IGNORE_CASE).containsMatchIn(it.line.songPart ?: "") }) {
            return ParagraphKind.CHORUS
        }
        if (lines.any { Regex("bridge|break|間奏|ブリッジ", RegexOption.IGNORE_CASE).containsMatchIn(it.line.songPart ?: "") }) {
            return ParagraphKind.BREAK
        }
        if (index == total - 1) return ParagraphKind.OUTRO
        val duration = lines.last().renderEndTime - lines.first().line.start
        val segmentCount = lines.sumOf { countWordLike(it.line) }
        val punctuationCount = lines.sumOf { line -> line.line.text.count { it in "!?！？…" } }
        if (duration <= 3.5 || segmentCount <= 3) return ParagraphKind.BREATH
        if (punctuationCount >= 2 || segmentCount / max(duration, 1.0) > 2.5) return ParagraphKind.LIFT
        return ParagraphKind.VERSE
    }

    /** 副歌时段：相邻副歌行并起来（空隙 < 1.5 秒）。 */
    fun chorusSpans(lines: List<HanabiLine>): List<HanabiChorusSpan> {
        val spans = ArrayList<HanabiChorusSpan>()
        lines.forEachIndexed { index, line ->
            if (!line.isChorus) return@forEachIndexed
            val next = lines.getOrNull(index + 1)
            val endTime = if (next != null) max(line.start, next.start) else line.renderEnd
            val last = spans.lastOrNull()
            if (last != null && line.start - last.endTime < 1.5) {
                last.endTime = max(last.endTime, endTime)
            } else {
                spans += HanabiChorusSpan(line.start, endTime)
            }
        }
        return spans
    }
}

data class HanabiChorusSpan(var startTime: Double, var endTime: Double)

/** 副歌权重 0..1：段前 0.5 秒亮起、段后 0.9 秒收回。 */
fun hanabiChorusWeight(spans: List<HanabiChorusSpan>, time: Double): Double {
    var weight = 0.0
    for (span in spans) {
        if (time < span.startTime - 0.5) break
        if (time > span.endTime + 0.9) continue
        val rampIn = smooth((time - (span.startTime - 0.5)) / 0.8)
        val rampOut = 1 - smooth((time - (span.endTime - 0.2)) / 1.1)
        weight = max(weight, min(rampIn, rampOut))
    }
    return weight
}

/** 全屏 bloom 强度（base 0.45 + 副歌 0.9 × 权重）。 */
fun hanabiScreenBloomStrength(bloom: Double, chorusBloom: Double, chorusWeight: Double): Double =
    max(0.0, bloom) * 0.45 + max(0.0, chorusBloom) * 0.9 * chorusWeight
