package dev.folia.domain.lyrics

import dev.folia.domain.model.TimedLine

/**
 * 把「行级」歌词补成「逐字」歌词，并把在线歌词的 `TimedLine` 装配成渲染层要的 [ParsedLyrics]。
 *
 * 复用 [LyricTiming] 的估算规则（与上游 `estimatedLineTiming.ts` 一致），因此：
 *  - 本地 lrc/在线歌词本身没有逐字时间时，也能得到一条平滑扫过的逐字轴；
 *  - qrc/yrc/krc/ttml 自带逐字的，直接原样保留（[estimateWords] 遇非空 words 不覆盖）。
 */
object LyricAssembler {

    /** 行级歌词 → 逐字：已有逐字数据则原样返回，否则按权重铺开。 */
    fun estimateWords(line: ParsedLyricLine): ParsedLyricLine =
        if (line.words.isNotEmpty()) {
            line
        } else {
            line.copy(words = LyricTiming.buildTimedWords(line.text, line.startMs, line.endMs))
        }

    /**
     * 在线歌词（只有行级时间）装配成 [ParsedLyrics]，并套用全局时间轴偏移 [offsetMs]。
     *
     * 行尾先按 `estimateLrcLineEndMs` 推，再铺逐字，保证「扫过速度」自然、间奏不粘字。
     */
    fun fromTimedLines(lines: List<TimedLine>, offsetMs: Long = 0L): ParsedLyrics {
        if (lines.isEmpty()) return ParsedLyrics(emptyList(), isWordByWord = false)
        val sorted = lines.sortedBy { it.timeMs }
        val out = ArrayList<ParsedLyricLine>(sorted.size)
        for (i in sorted.indices) {
            val start = sorted[i].timeMs + offsetMs
            val nextStart = sorted.getOrNull(i + 1)?.let { it.timeMs + offsetMs }
            val end = LyricTiming.estimateLrcLineEndMs(sorted[i].text, start, nextStart)
            out += ParsedLyricLine(
                startMs = start,
                endMs = end,
                text = sorted[i].text,
                words = LyricTiming.buildTimedWords(sorted[i].text, start, end),
            )
        }
        return ParsedLyrics(out, isWordByWord = true)
    }

    /** 对整段歌词（含逐字时间）施加时间轴偏移。 */
    fun offset(lines: List<ParsedLyricLine>, offsetMs: Long): List<ParsedLyricLine> {
        if (offsetMs == 0L) return lines
        return lines.map { line ->
            line.copy(
                startMs = line.startMs + offsetMs,
                endMs = line.endMs + offsetMs,
                words = line.words.map { it.copy(startMs = it.startMs + offsetMs, endMs = it.endMs + offsetMs) },
            )
        }
    }

    /** 补齐所有行的逐字数据（本端渲染需要每行都有 words 才能做扫色）。 */
    fun withEstimatedWords(lines: List<ParsedLyricLine>): List<ParsedLyricLine> = lines.map(::estimateWords)
}
