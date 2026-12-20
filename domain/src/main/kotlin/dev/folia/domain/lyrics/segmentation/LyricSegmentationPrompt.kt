package dev.folia.domain.lyrics.segmentation

import dev.folia.domain.lyrics.MiniJson

/**
 * 上游 `shared/lyricSegmentationPrompt.mjs` 的 Kotlin 移植：
 * 分词系统提示词、把歌词编号成 user 内容，以及把模型回答对齐/hold 回原文的校验。
 *
 * 校验是这里最值钱的部分：模型常把空白「顺手规整」（丢尾空格、全角空格折半角），
 * 但切分点通常是对的。所以不信模型返回的文字，只信它的分界：在原文上按非空白字符逐个
 * 消费每段的「非空白内容」，原文自己的空白落在哪就留在哪（[realignSegmentsToText]）。
 * 只有非空白内容都对不上（改写/翻译/漏字）才判该行失败——那一行退回默认分词即可。
 */
object LyricSegmentationPrompt {

    /** 纯文本兜底格式的分隔符；与上游 `SEGMENTATION_DELIMITER` 一致。 */
    const val DELIMITER = "/"

    private const val MAX_DIAGNOSTIC_CHARS = 160

    private val SYSTEM_PROMPT: String = """
        You segment song lyrics into words for a typography engine.

        You receive numbered lyric lines. For each line, split it into the units a human reader would
        treat as single words, and return them in order.

        Hard rules, in priority order:
        1. Lossless. Concatenating one line’s segments must reproduce that line character for character,
           including every space, punctuation mark and symbol. Never add, drop, reorder or normalise a
           character. Never translate, romanise, or correct spelling.
        2. Same count. Return exactly one segment array per input line, in the same order.
        3. Split at meaning, not at characters. For Chinese, Japanese and Korean, group characters into
           real words and set phrases (不知道 / 孤独的 / キラキラ), not one character per segment.
           Keep verb–complement and noun–suffix pairs together when they read as one word.
        4. One word per segment. A segment carries a single content word plus the grammatical tail glued
           to it. If a segment still holds a second noun, verb or adjective, split it again. Spaces are
           not the only split points: a Japanese or Chinese line usually has none and still needs one
           segment per word. Returning a whole clause, or a whole line, as one segment is a failure.
        5. Japanese specifically: split before every content word, and keep each content word together
           with the okurigana, auxiliaries and particles that follow it (見えない / ように / 集めたい /
           けど). Sentence-final particles (よ / ね / さ) attach to what precedes them.
        6. Keep space-delimited words whole for Latin scripts, and keep contractions such as it’s or
           don’t in one segment.
        7. Attach trailing punctuation to the segment it follows (世界。 not 世界 + 。). A bracket or quote
           stays in one segment with the text it wraps ((拼图女孩) not ( + 拼图女孩 + )). A space belongs
           to the segment that precedes it.
        8. The "N. " prefix on each input line is numbering added by this request. It is NOT part of the
           lyric. Never include it in a segment.

        Examples. Given:
          1. 把回忆拼好给你
          2. It’s unbelievable, isn’t it?
          3. いっぱいあるんだよ欲しいもの
          4. 見えないようにさ 隠しても
        answer exactly:
          {"lines": [["把", "回忆", "拼好", "给", "你"], ["It’s ", "unbelievable, ", "isn’t ", "it?"], ["いっぱい", "あるんだよ", "欲しい", "もの"], ["見えない", "ように", "さ ", "隠しても"]]}

        Respond with JSON only: {"lines": [["seg", "seg"], ["seg"]]}. No prose, no code fence.
    """.trimIndent()

    /** 系统提示词（上游 `buildSegmentationSystemPrompt`）。 */
    fun systemPrompt(): String = SYSTEM_PROMPT

    /** 编号歌词块（上游 `buildSegmentationSourcePrompt`）：编号能让模型漏行一眼可见。 */
    fun buildSourcePrompt(lines: List<String>): String {
        val numbered = lines.mapIndexed { index, text -> "${index + 1}. $text" }.joinToString("\n")
        return "Segment these ${lines.size} lyric lines.\n\n$numbered"
    }

    /** 用户复制到模型站点用的完整提示（上游 `buildSegmentationManualPrompt`）。 */
    fun buildManualPrompt(lines: List<String>): String = listOf(
        SYSTEM_PROMPT,
        "",
        "If you cannot produce JSON, answer with ${lines.size} plain lines instead, separating words",
        "with \"$DELIMITER\" and nothing else.",
        "",
        buildSourcePrompt(lines),
    ).joinToString("\n")

    /** 去掉模型偶尔包上的 ```json 代码围栏（上游 `stripCodeFence`）。 */
    fun stripCodeFence(text: String?): String {
        val trimmed = text.orEmpty().trim()
        if (!trimmed.startsWith("```")) return trimmed
        return trimmed
            .replace(Regex("^```(?:json)?[ \\t]*\\n?"), "")
            .replace(Regex("\\n?```$"), "")
    }

    /**
     * 把用户粘贴/模型返回的整段文本解析成「每行一个分段数组」，供 [parseSegmentationResponse]
     * 做真实对齐。接受 `{"lines":[[...]]}`、裸数组，以及手动提示里允许的纯文本兜底格式
     * （每行用 [DELIMITER] 分隔，行数与歌词行数一致时）。结构不对返回 null。
     */
    fun parseSegmentationRowsText(raw: String, expectedLines: Int): List<List<String>?>? {
        val text = stripCodeFence(raw)
        if (text.isEmpty()) return null
        val parsed = runCatching { MiniJson.parse(text) }.getOrNull()
        val rowsAny = when (parsed) {
            is List<*> -> parsed
            is Map<*, *> -> parsed["lines"]
            else -> null
        }
        if (rowsAny is List<*>) {
            return rowsAny.map { row ->
                (row as? List<*>)?.map { it?.toString() ?: "" }
            }
        }
        // 纯文本兜底：每行用 `/` 分隔。
        val plain = raw.lines().map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        if (plain.size != expectedLines) return null
        return plain.map { line -> line.split(DELIMITER) }
    }

    private fun isJsWhitespace(char: Char): Boolean = when (char.code) {
        0x0009, 0x000A, 0x000B, 0x000C, 0x000D, 0x0020,
        0x00A0, 0x1680, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000,
        0xFEFF -> true
        in 0x2000..0x200A -> true
        else -> false
    }

    private fun isBlankJs(text: String): Boolean = text.all { isJsWhitespace(it) }

    /**
     * 把模型给的切分点真实对齐回原文（上游 `realignSegmentsToText`）。
     *
     * 返回 null 表示非空白内容确实对不上（改写 / 翻译 / 漏字）；否则返回的每一段都是
     * [text] 的子串，拼起来逐字符等于 [text]。
     */
    fun realignSegmentsToText(boundaries: List<String>, text: String): List<String>? {
        if (boundaries.joinToString("") == text) return boundaries

        val slices = ArrayList<String>(boundaries.size)
        var cursor = 0

        for (boundary in boundaries) {
            val wanted = boundary.filterNot { isJsWhitespace(it) }
            // 纯空白的一段没有自己的内容：它周围的段会自然带走原文对应位置的空白。
            if (wanted.isEmpty()) continue

            val start = cursor
            var matched = 0
            while (cursor < text.length && matched < wanted.length) {
                val char = text[cursor]
                if (isJsWhitespace(char)) {
                    cursor += 1
                    continue
                }
                if (char != wanted[matched]) return null
                matched += 1
                cursor += 1
            }
            if (matched < wanted.length) return null
            slices += text.substring(start, cursor)
        }

        if (slices.isEmpty()) return null
        // 原文剩下的只能是空白，归到最后一段。
        val tail = text.substring(cursor)
        if (!isBlankJs(tail)) return null
        slices[slices.size - 1] = slices.last() + tail
        return slices
    }

    private fun firstDifference(expected: String, got: String): Int {
        val limit = minOf(expected.length, got.length)
        for (index in 0 until limit) {
            if (expected[index] != got[index]) return index
        }
        return if (expected.length == got.length) -1 else limit
    }

    private fun clip(text: String): String =
        if (text.length > MAX_DIAGNOSTIC_CHARS) text.take(MAX_DIAGNOSTIC_CHARS) + "…" else text

    data class ParseResult(
        /** 与输入行一一对应的边界；某行模型答错时为 null（该行保持默认分词）。 */
        val boundaries: List<List<String>?>,
        /** 每行失败的诊断信息（用于日志）。 */
        val rejections: List<String>,
    )

    /**
     * 把「已解析成字符串数组的模型回答」对齐成每行的边界（上游 `parseSegmentationResponse`）。
     *
     * [rows] 中某行不是数组时用 null 占位；整张回答结构不对（null / 行数不符）抛
     * [IllegalArgumentException]，因为那时行与歌词的映射已不可信；全部行都答错也抛。
     * 个别行答错不抛：那一行退回默认分词，其余行仍然生效。
     */
    fun parseSegmentationResponse(rows: List<List<String>?>?, lines: List<String>): ParseResult {
        if (rows == null) throw IllegalArgumentException("Segmentation response had no \"lines\" array")
        if (rows.size != lines.size) {
            throw IllegalArgumentException("Segmentation response had ${rows.size} lines, expected ${lines.size}")
        }

        val boundaries = ArrayList<List<String>?>(rows.size)
        val rejections = ArrayList<String>()

        rows.forEachIndexed { index, row ->
            if (row == null) {
                boundaries += null
                rejections += "line ${index + 1} was not an array"
                return@forEachIndexed
            }
            val realigned = realignSegmentsToText(row, lines[index])
            if (realigned != null) {
                boundaries += realigned
                return@forEachIndexed
            }
            val got = row.joinToString("")
            val at = firstDifference(lines[index], got)
            boundaries += null
            rejections += "line ${index + 1} does not reproduce the original text (first difference at character ${at + 1});" +
                " expected ${clip(lines[index])} got ${clip(got)}"
        }

        if (rejections.size == rows.size) {
            throw IllegalArgumentException(
                "Segmentation reproduced none of the lines. First problem: ${rejections.firstOrNull().orEmpty()}",
            )
        }
        return ParseResult(boundaries = boundaries, rejections = rejections)
    }
}
