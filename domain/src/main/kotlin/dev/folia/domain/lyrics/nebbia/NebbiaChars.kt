package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.LyricWordSegmentation
import dev.folia.domain.lyrics.ParsedLyricLine
import kotlin.math.max

/**
 * 上游 `src/components/visualizer/nebbia/nebbiaChars.ts` 的移植：把 [ParsedLyricLine] 整理成雾笺要写的逐字序列。
 *
 * 时间来自已有的 [LyricGraphemeTiming]（逐字时间轴）；词分组走公共分词
 * （保存分词 → icu-folia 预切 → 自动分词），与上游 `groupWords` 一致。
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
                writeEnd = line.endMs / 1000.0,
            )
        }

    /**
     * 词的分组：走公共 [LyricWordSegmentation.segmentLyricWords]（保存分词 → icu-folia 预切 →
     * 自动分词），再按 UTF-16 偏移把段对到字素下标；纯空白段不成词，没有覆盖到的字素逐个成词。
     */
    private fun groupWords(
        line: ParsedLyricLine,
        graphemes: List<String>,
        chars: List<NebbiaChar>,
    ): List<List<Int>> {
        if (graphemes.isEmpty()) return emptyList()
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

        val segments = LyricWordSegmentation.segmentLyricWords(
            line.text,
            line.wordSegments,
            line.autoWordSegments,
        )
        if (segments.isEmpty()) return singleCharWords(chars)

        val out = ArrayList<List<Int>>()
        val covered = BooleanArray(graphemes.size)
        for (segment in segments) {
            if (segment.text.trim().isEmpty()) continue
            val from = indexAt(segment.index)
            val to = indexAt(segment.index + segment.text.length - 1)
            val run = ArrayList<Int>(to - from + 1)
            for (k in from..to) {
                if (k !in chars.indices || chars[k].ch.isBlank()) continue
                run.add(k)
                covered[k] = true
            }
            if (run.isNotEmpty()) out.add(run)
        }
        // 分词覆盖不到的尾部/空洞字素逐个成词，保证不丢字。
        for (k in graphemes.indices) {
            if (!covered[k] && chars.getOrNull(k)?.ch?.isNotBlank() == true) out.add(listOf(k))
        }
        return out.ifEmpty { singleCharWords(chars) }
    }

    private fun singleCharWords(chars: List<NebbiaChar>): List<List<Int>> =
        chars.indices.filter { chars[it].ch.isNotBlank() }.map { listOf(it) }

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
