package dev.folia.domain.lyrics

import kotlin.math.max
import kotlin.math.min

/**
 * 字素级时间轴与行渲染提示（上游 `src/utils/lyrics/graphemeTiming.ts` + `renderHints.ts` 的 Kotlin 移植）。
 *
 * 时间统一用毫秒 Long（上游秒 Float）。字素切分用 Unicode 码点近似（见 `LyricTiming` 的说明）：
 * CJK 一码点一字，代理对不拆开，与上游 `Intl.Segmenter` 在中日韩文本上行为一致。
 */
object LyricGraphemeTiming {

    /** 一个字素的显示窗口（上游 `GraphemeTiming`）。 */
    data class GraphemeTiming(
        val char: String,
        val startMs: Long,
        val endMs: Long,
        /** 所属词下标；整行均分时为 -1。 */
        val wordIndex: Int = -1,
    )

    /**
     * 把行展示文本按字素铺开，词级时间回映射到整行（上游 `buildLineGraphemeTimeline`）：
     *  - 无词表：整行均分（`buildEvenGraphemeTimings`，末字恰在 endMs 结束）；
     *  - 有词表：在字素序列里按序匹配每个词（`findGraphemeSequence`），词内按字素均分
     *    （[ParsedLyricWord] 无 syllables，等价上游 `buildWordGraphemeTimings` 的无音节分支）；
     *    词与词之间的空格 / 粘连标点找不到归属，标记为零时长窗口（start == end == 词起点），
     *    交给 [adjustCladdaghTimeline] 平滑；行尾未被任何词覆盖的字素挂到最后一个已解析时刻。
     */
    fun buildLineGraphemeTimeline(line: ParsedLyricLine): List<GraphemeTiming> {
        val lineGraphemes = splitGraphemes(line.text)
        if (lineGraphemes.isEmpty()) return emptyList()

        if (line.words.isEmpty()) {
            return buildEvenGraphemeTimings(lineGraphemes, line.startMs, line.endMs)
        }

        val timeline = arrayOfNulls<GraphemeTiming>(lineGraphemes.size)
        var cursor = 0
        var lastResolvedMs = line.startMs

        line.words.forEachIndexed { wordIndex, word ->
            val wordGraphemes = splitGraphemes(word.text)
            if (wordGraphemes.isEmpty()) return@forEachIndexed

            val matchedStart = findGraphemeSequence(lineGraphemes, wordGraphemes, cursor)
            val start = if (matchedStart >= 0) matchedStart else cursor
            val end = minOf(start + wordGraphemes.size, lineGraphemes.size)

            // 词前的间隙字素：零时长窗口，挂在词起点上（上游 graphemeTiming.ts:109-115）。
            for (gapIndex in cursor until start) {
                timeline[gapIndex] = GraphemeTiming(
                    char = lineGraphemes[gapIndex],
                    startMs = word.startMs,
                    endMs = word.startMs,
                    wordIndex = wordIndex,
                )
            }

            val wordSpan = (word.endMs - word.startMs).coerceAtLeast(0L)
            val unit = wordSpan.toFloat() / max(wordGraphemes.size, 1)
            for (localIndex in 0 until end - start) {
                val charStart = word.startMs + (unit * localIndex).toLong()
                val charEnd = if (localIndex == wordGraphemes.size - 1) {
                    word.endMs
                } else {
                    word.startMs + (unit * (localIndex + 1)).toLong()
                }
                timeline[start + localIndex] = GraphemeTiming(
                    char = lineGraphemes[start + localIndex],
                    startMs = charStart,
                    endMs = maxOf(charEnd, charStart),
                    wordIndex = wordIndex,
                )
                lastResolvedMs = maxOf(lastResolvedMs, charEnd)
            }

            cursor = maxOf(cursor, end)
        }

        // 剩余未覆盖字素（行尾标点等）：零时长挂在最后已解析时刻（上游 graphemeTiming.ts:136-144）。
        val result = ArrayList<GraphemeTiming>(lineGraphemes.size)
        for (index in lineGraphemes.indices) {
            result += timeline[index] ?: GraphemeTiming(
                char = lineGraphemes[index],
                startMs = lastResolvedMs,
                endMs = lastResolvedMs,
            )
        }
        return result
    }

    /**
     * 把零时长字素窗口按 60ms/字借时平滑（上游 `adjustCladdaghTimeline`）：
     * 连续的零时长段如果不足 `count*60ms`，从相邻已计时的字素两端偷时间补足，再均分到段内。
     * 返回新列表，不修改入参。
     */
    fun adjustCladdaghTimeline(
        timeline: List<GraphemeTiming>,
        lineStartMs: Long,
        lineEndMs: Long,
    ): List<GraphemeTiming> {
        if (timeline.isEmpty()) return timeline
        val adjusted = timeline.toMutableList()
        val n = adjusted.size
        var i = 0

        while (i < n) {
            if (adjusted[i].startMs != adjusted[i].endMs) {
                i += 1
                continue
            }
            var j = i
            while (j < n && adjusted[j].startMs == adjusted[j].endMs) {
                j += 1
            }
            val gapCount = j - i
            var gapStart = if (i > 0) adjusted[i - 1].endMs else lineStartMs
            var gapEnd = if (j < n) adjusted[j].startMs else lineEndMs

            val minNeeded = gapCount * 60L // 60ms per character
            var duration = gapEnd - gapStart

            if (duration < minNeeded) {
                val deficit = minNeeded - duration
                if (i > 0 && j < n) {
                    val half = deficit / 2
                    val prevDuration = (adjusted[i - 1].endMs - adjusted[i - 1].startMs).coerceAtLeast(0L)
                    val prevSteal = minOf(half, maxOf(0L, prevDuration - 40L))

                    val nextDuration = (adjusted[j].endMs - adjusted[j].startMs).coerceAtLeast(0L)
                    val nextSteal = minOf(deficit - prevSteal, maxOf(0L, nextDuration - 40L))

                    gapStart -= prevSteal
                    gapEnd += nextSteal

                    adjusted[i - 1] = adjusted[i - 1].copy(endMs = gapStart)
                    adjusted[j] = adjusted[j].copy(startMs = gapEnd)
                } else if (i > 0) {
                    val prevDuration = (adjusted[i - 1].endMs - adjusted[i - 1].startMs).coerceAtLeast(0L)
                    val prevSteal = minOf(deficit, maxOf(0L, prevDuration - 40L))
                    gapStart -= prevSteal
                    adjusted[i - 1] = adjusted[i - 1].copy(endMs = gapStart)
                } else if (j < n) {
                    val nextDuration = (adjusted[j].endMs - adjusted[j].startMs).coerceAtLeast(0L)
                    val nextSteal = minOf(deficit, maxOf(0L, nextDuration - 40L))
                    gapEnd += nextSteal
                    adjusted[j] = adjusted[j].copy(startMs = gapEnd)
                }
                duration = gapEnd - gapStart
            }

            val gapUnit = if (duration > 0) duration.toDouble() / gapCount else 0.0
            for (k in i until j) {
                val idxInGap = k - i
                adjusted[k] = adjusted[k].copy(
                    startMs = (gapStart + gapUnit * idxInGap).toLong(),
                    endMs = (gapStart + gapUnit * (idxInGap + 1)).toLong(),
                )
            }
            i = j
        }
        return adjusted
    }

    // ---- 行渲染提示（上游 `renderHints.ts`）----

    /** 行长分档：micro < 100ms、short < 180ms，其余 normal。 */
    enum class TimingClass { NORMAL, SHORT, MICRO }

    enum class LineTransitionMode { NORMAL, FAST, NONE }

    enum class WordRevealMode { NORMAL, FAST, INSTANT }

    /** 上游 `LineRenderHints`。全部字段毫秒化（上游秒）。 */
    data class LineRenderHints(
        val rawDurationMs: Long,
        val timingClass: TimingClass,
        /** 视觉器可以为本行保留 active/pass/退场润色窗口的最晚时刻（不是硬时间线）。 */
        val renderEndMs: Long,
        val lineTransitionMode: LineTransitionMode,
        val wordRevealMode: WordRevealMode,
    )

    /**
     * `buildLineRenderHints`（`renderHints.ts:148-177`）。[lastWordEndMs] 传最后一词的
     * endMs（无词表时传行 endMs），对应上游 `getLastWordEndTime`。
     */
    fun buildLineRenderHints(
        startMs: Long,
        endMs: Long,
        lastWordEndMs: Long = endMs,
    ): LineRenderHints {
        val rawDurationMs = max(endMs - startMs, 0L)
        val timingClass = when {
            rawDurationMs < 100L -> TimingClass.MICRO // MICRO_LINE_DURATION_THRESHOLD = 0.10
            rawDurationMs < 180L -> TimingClass.SHORT // SHORT_LINE_DURATION_THRESHOLD = 0.18
            else -> TimingClass.NORMAL
        }
        val transitionMode = when (timingClass) {
            TimingClass.MICRO -> LineTransitionMode.NONE
            TimingClass.SHORT -> LineTransitionMode.FAST
            TimingClass.NORMAL -> LineTransitionMode.NORMAL
        }
        val revealMode = when (timingClass) {
            TimingClass.MICRO -> WordRevealMode.INSTANT
            TimingClass.SHORT -> WordRevealMode.FAST
            TimingClass.NORMAL -> WordRevealMode.NORMAL
        }
        return LineRenderHints(
            rawDurationMs = rawDurationMs,
            timingClass = timingClass,
            renderEndMs = buildRenderEndMs(startMs, endMs, lastWordEndMs, rawDurationMs, transitionMode, revealMode),
            lineTransitionMode = transitionMode,
            wordRevealMode = revealMode,
        )
    }

    // MICRO_LINE_RENDER_FLOOR = 0.067s
    private const val MICRO_LINE_RENDER_FLOOR_MS = 67L

    /** `buildLineRenderEndTime`（`renderHints.ts:118-137`）。 */
    private fun buildRenderEndMs(
        startMs: Long,
        endMs: Long,
        lastWordEndMs: Long,
        rawDurationMs: Long,
        transitionMode: LineTransitionMode,
        revealMode: WordRevealMode,
    ): Long {
        if (transitionMode == LineTransitionMode.NONE) {
            return max(endMs, startMs + MICRO_LINE_RENDER_FLOOR_MS)
        }
        val durSec = max(rawDurationMs, 120L) // max(rawDuration, 0.12) 的下限，毫秒
        val enterMs = when (transitionMode) {
            LineTransitionMode.FAST -> clamp(durSec * 0.45, 45.0, 60.0).toLong()
            else -> min(420.0, max(220.0, durSec * 0.34)).toLong()
        }
        val exitMs = when (transitionMode) {
            LineTransitionMode.FAST -> clamp(durSec * 0.22, 30.0, 40.0).toLong()
            else -> min(320.0, max(180.0, durSec * 0.18)).toLong()
        }
        val holdMs = if (revealMode == WordRevealMode.INSTANT) 0L else if (transitionMode == LineTransitionMode.FAST) 30L else 60L
        val linePassStart = maxOf(lastWordEndMs, startMs) + holdMs
        val exitStart = if (transitionMode == LineTransitionMode.FAST) {
            maxOf(startMs + enterMs + 10, linePassStart, endMs - exitMs)
        } else {
            maxOf(linePassStart, endMs - exitMs)
        }
        return maxOf(endMs, exitStart + exitMs)
    }

    private fun clamp(value: Double, min: Double, max: Double): Double =
        minOf(maxOf(value, min), max)

    private fun buildEvenGraphemeTimings(
        graphemes: List<String>,
        startMs: Long,
        endMs: Long,
        wordIndex: Int = -1,
    ): List<GraphemeTiming> {
        if (graphemes.isEmpty()) return emptyList()
        val duration = max(endMs - startMs, 0L)
        val unit = duration.toDouble() / graphemes.size
        return graphemes.mapIndexed { index, char ->
            GraphemeTiming(
                char = char,
                startMs = startMs + (unit * index).toLong(),
                endMs = if (index == graphemes.size - 1) endMs else startMs + (unit * (index + 1)).toLong(),
                wordIndex = wordIndex,
            )
        }
    }

    /** `findGraphemeSequence`（`graphemeTiming.ts:57-71`）：在源序列里找目标词的字素序列，找不到返回 -1。 */
    private fun findGraphemeSequence(source: List<String>, target: List<String>, fromIndex: Int): Int {
        if (target.isEmpty()) return fromIndex
        for (index in fromIndex..source.size - target.size) {
            var matched = true
            for (targetIndex in target.indices) {
                if (source[index + targetIndex] != target[targetIndex]) {
                    matched = false
                    break
                }
            }
            if (matched) return index
        }
        return -1
    }

    /** Unicode 码点级字素切分（与 `SemanticLayout.splitGraphemes` 同一近似）。 */
    private fun splitGraphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val result = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            result += text.substring(i, i + count)
            i += count
        }
        return result
    }
}
