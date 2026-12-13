package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import kotlin.math.max
import kotlin.math.min

/**
 * 上游 `src/components/visualizer/nebbia/nebbiaChars.ts` 的移植：把 [ParsedLyricLine] 整理成雾笺要写的逐字序列。
 *
 * 时间来自已有的 [LyricGraphemeTiming]（逐字时间轴），词分组优先用解析器给的词级时间；
 * 行尾渲染时刻用同一套 `buildLineRenderHints`，与上游 `getLineRenderEndTime` 对齐。
 *
 * M1 范围说明：这里只产出「字 + 时间 + 词分组」。上游还做两件事，留到字形阶段（M3）随图标/笔顺一起接：
 *  - emoji → lucide 图标记号（`icon:<名字>`），
 *  - 句尾按概率画一个主题图标（doodle）。
 * 两者都需要图标数据，且只影响个别字，纳入排版单测时反而会掩盖布局本身的错误。
 */
object NebbiaChars {

    /** 构建整首歌的逐字序列。[seed] 只用于将来句尾涂鸦的选择，M1 未使用。 */
    fun buildNebbiaLines(lines: List<ParsedLyricLine>, seed: String): List<NebbiaSourceLine> =
        lines.mapIndexed { index, line ->
            val timeline = LyricGraphemeTiming.buildLineGraphemeTimeline(line)
            val chars = timeline.map {
                NebbiaChar(
                    ch = it.char,
                    t = it.startMs / 1000.0,
                    d = max(0L, it.endMs - it.startMs) / 1000.0,
                )
            }
            val graphemes = timeline.map { it.char }
            val words = groupWords(line, graphemes, chars)
            val lastWordEnd = line.words.lastOrNull()?.endMs ?: line.endMs
            val renderEnd = LyricGraphemeTiming.buildLineRenderHints(
                startMs = line.startMs,
                endMs = line.endMs,
                lastWordEndMs = lastWordEnd,
            ).renderEndMs
            NebbiaSourceLine(
                chars = chars,
                words = words,
                t = line.startMs / 1000.0,
                end = max(line.startMs, renderEnd) / 1000.0,
                next = lines.getOrNull(index + 1)?.startMs?.div(1000.0)
                    ?: Double.POSITIVE_INFINITY,
            )
        }

    /**
     * 词的分组：有词表时按字素序列逐词匹配（同上游 `groupWords` 的 `indexAt` 思路），
     * 词表没覆盖到的尾部字素逐个成词，保证不丢字；没有词表时每个非空字素单独成词。
     */
    private fun groupWords(
        line: ParsedLyricLine,
        graphemes: List<String>,
        chars: List<NebbiaChar>,
    ): List<List<Int>> {
        if (line.words.isEmpty()) return singleCharWords(chars)

        val out = ArrayList<List<Int>>()
        var cursor = 0
        for (word in line.words) {
            val wordGraphemes = splitGraphemes(word.text)
            if (wordGraphemes.isEmpty()) continue
            val matched = findSequence(graphemes, wordGraphemes, cursor)
            val start = if (matched >= 0) matched else cursor
            val end = min(start + wordGraphemes.size, graphemes.size)
            val run = ArrayList<Int>(end - start)
            for (k in start until end) {
                if (chars[k].ch.isBlank()) continue
                run.add(k)
            }
            if (run.isNotEmpty()) out.add(run)
            cursor = max(cursor, end)
        }
        for (k in cursor until graphemes.size) {
            if (chars[k].ch.isNotBlank()) out.add(listOf(k))
        }
        return out
    }

    private fun singleCharWords(chars: List<NebbiaChar>): List<List<Int>> =
        chars.indices.filter { chars[it].ch.isNotBlank() }.map { listOf(it) }

    private fun findSequence(source: List<String>, target: List<String>, from: Int): Int {
        if (target.isEmpty()) return from
        for (start in from..source.size - target.size) {
            var matched = true
            for (j in target.indices) {
                if (source[start + j] != target[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return start
        }
        return -1
    }

    /** Unicode 码点级字素切分（与 `LyricGraphemeTiming` / `SemanticLayout` 同一近似）。 */
    fun splitGraphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val result = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            result.add(text.substring(i, i + count))
            i += count
        }
        return result
    }
}
