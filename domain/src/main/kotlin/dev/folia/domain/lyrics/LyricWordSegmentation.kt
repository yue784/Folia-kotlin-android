package dev.folia.domain.lyrics

import dev.folia.domain.lyrics.icuFolia.IcuFolia
import java.text.BreakIterator
import java.util.Locale

/**
 * 上游 `utils/lyrics/wordSegmentation.ts` 的公共移植：**所有**按词排版的歌词样式共用的
 * 词切分入口（Hanabi / Classic / Partita / Sonnet / Tempera / Nebbia / Lumiere）。
 *
 * 优先级与上游一致：用户保存的 `wordSegments` → icu-folia 预切的 `autoWordSegments` →
 * 自动分词（icu-folia → ICU 词典分词 → 确定性启发式）。拼不回原文的旧分词自动忽略。
 *
 * 与上游一样，分段保留原文的全部字符（包括空白），`index` 是该段在整行里的 UTF-16 偏移；
 * 保存分词的边缘空白会拆成独立段（[splitEdgeWhitespace]），形状与自动分词一致。
 */
object LyricWordSegmentation {

    data class Segment(
        val text: String,
        /** 在整行文本里的 UTF-16 偏移（与上游 `Intl.Segmenter` 的 code unit index 一致）。 */
        val index: Int,
        val isWordLike: Boolean,
    )

    /** 上游 JS 正则 `/^[\s\p{P}\p{S}]+$/u` 与 `/^\s+$/u` 的逐码点复刻。 */
    private fun isJsWhitespace(codePoint: Int): Boolean = when (codePoint) {
        0x0009, 0x000A, 0x000B, 0x000C, 0x000D, 0x0020,
        0x00A0, 0x1680, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000,
        0xFEFF -> true
        in 0x2000..0x200A -> true
        else -> false
    }

    private fun isJsPunctuationOrSymbol(codePoint: Int): Boolean {
        val type = Character.getType(codePoint)
        return type == Character.CONNECTOR_PUNCTUATION.toInt() ||
            type == Character.DASH_PUNCTUATION.toInt() ||
            type == Character.START_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.OTHER_PUNCTUATION.toInt() ||
            type == Character.MATH_SYMBOL.toInt() ||
            type == Character.CURRENCY_SYMBOL.toInt() ||
            type == Character.MODIFIER_SYMBOL.toInt() ||
            type == Character.OTHER_SYMBOL.toInt()
    }

    /** `/^[\s\p{P}\p{S}]+$/u.test(text)`：空串为 false。 */
    private fun isPunctuationOnly(text: String): Boolean {
        if (text.isEmpty()) return false
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            if (!isJsWhitespace(codePoint) && !isJsPunctuationOrSymbol(codePoint)) return false
            index += Character.charCount(codePoint)
        }
        return true
    }

    /** 上游 `isWordLikeText`：不是「纯空白 / 标点 / 符号」。 */
    fun isWordLikeText(text: String): Boolean = !isPunctuationOnly(text)

    /** 上游 `hasLetters = /[\p{L}\p{N}]/u`：含有字母或数字。 */
    fun hasLetters(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            if (Character.isLetter(codePoint)) return true
            when (Character.getType(codePoint).toInt()) {
                Character.DECIMAL_DIGIT_NUMBER.toInt(),
                Character.LETTER_NUMBER.toInt(),
                Character.OTHER_NUMBER.toInt(),
                -> return true
            }
            index += Character.charCount(codePoint)
        }
        return false
    }

    /**
     * 安卓上的 `BreakIterator.getWordInstance(CHINESE)` 与浏览器 `Intl.Segmenter` 同为 ICU 词典分词；
     * 桌面 JVM 不带中文词典，会把整句当一个词。启动时探测一次，探测失败才退回确定性的
     * 「双字 + 虚词单字」启发式，保证桌面测试也能得到细粒度分段。
     */
    private val icuChineseAvailable: Boolean by lazy {
        runCatching {
            val probe = "灯火一盏一盏亮起"
            val iterator = BreakIterator.getWordInstance(Locale.SIMPLIFIED_CHINESE)
            iterator.setText(probe)
            var start = iterator.first()
            var end = iterator.next()
            var count = 0
            while (end != BreakIterator.DONE) {
                if (end > start) count += 1
                start = end
                end = iterator.next()
            }
            count > 1
        }.getOrDefault(false)
    }

    private val SINGLE_CHAR_WORDS = setOf(
        '的', '了', '是', '在', '和', '就', '都', '也', '不', '很', '又', '还', '而', '与',
        '或', '及', '等', '把', '被', '让', '给', '对', '从', '到', '向', '这', '那', '哪',
        '谁', '啊', '呀', '吧', '呢', '吗', '哦', '嗯',
    )

    private fun isCjkCodePoint(cp: Int): Boolean = when (cp) {
        in 0x4E00..0x9FA5,
        in 0x3040..0x30FF,
        in 0xAC00..0xD7AF,
        in 0x3400..0x4DBF,
        in 0xF900..0xFAFF,
        -> true
        else -> false
    }

    private fun segmentByBreakIterator(text: String): List<Segment> {
        val iterator = BreakIterator.getWordInstance(Locale.SIMPLIFIED_CHINESE)
        iterator.setText(text)
        val pieces = ArrayList<Segment>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            val segment = text.substring(start, end)
            if (segment.isNotEmpty()) pieces += Segment(segment, start, isWordLikeText(segment))
            start = end
            end = iterator.next()
        }
        return pieces
    }

    /** 桌面 jvm 无中文词典时的确定性启发式（与 `TemperaProgram` / `SemanticLayout` 同一规则）。 */
    private fun segmentHeuristic(text: String): List<Segment> {
        if (text.isEmpty()) return emptyList()
        val pieces = ArrayList<Segment>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            val start = i
            when {
                isCjkCodePoint(cp) -> {
                    val single = text[i] in SINGLE_CHAR_WORDS
                    val nextIsCjk = i + count < text.length && isCjkCodePoint(text.codePointAt(i + count))
                    val nextSingle = nextIsCjk && text[i + count] in SINGLE_CHAR_WORDS
                    if (single || !nextIsCjk || nextSingle) {
                        i += count
                    } else {
                        val second = Character.charCount(text.codePointAt(i + count))
                        i += count + second
                    }
                }

                Character.isWhitespace(cp) -> {
                    i += count
                    while (i < text.length && Character.isWhitespace(text.codePointAt(i))) {
                        i += Character.charCount(text.codePointAt(i))
                    }
                }

                Character.isLetterOrDigit(cp) -> {
                    i += count
                    while (i < text.length) {
                        val c = text.codePointAt(i)
                        if (!Character.isLetterOrDigit(c) || isCjkCodePoint(c)) break
                        i += Character.charCount(c)
                    }
                }

                else -> {
                    i += count
                    while (i < text.length) {
                        val c = text.codePointAt(i)
                        if (isCjkCodePoint(c) || Character.isLetterOrDigit(c) || Character.isWhitespace(c)) break
                        i += Character.charCount(c)
                    }
                }
            }
            val segment = text.substring(start, i)
            pieces += Segment(segment, start, isWordLikeText(segment))
        }
        return pieces
    }

    /** 自动分词：icu-folia → ICU 词典分词 → 确定性启发式。 */
    fun segmentTextWords(text: String): List<Segment> {
        if (text.isEmpty()) return emptyList()
        IcuFolia.segment(text)?.let { boundaries ->
            val segments = segmentsFromBoundaries(boundaries)
            if (segments.joinToString("") { it.text } == text) return segments
        }
        if (icuChineseAvailable) {
            val result = runCatching { segmentByBreakIterator(text) }.getOrNull()
            if (result != null && result.joinToString("") { it.text } == text) return result
        }
        return segmentHeuristic(text)
    }

    /** 上游 `segmentsFromBoundaries`：把裸边界拼回带偏移与 isWordLike 的分段。 */
    fun segmentsFromBoundaries(boundaries: List<String>): List<Segment> {
        var cursor = 0
        return boundaries.map { text ->
            val part = Segment(text, cursor, isWordLikeText(text))
            cursor += text.length
            part
        }
    }

    /** 上游 `isValidWordSegmentation`：边界拼回去必须与原文逐字符一致，否则视为过期数据忽略。 */
    fun isValidWordSegmentation(text: String, boundaries: List<String>?): Boolean =
        !boundaries.isNullOrEmpty() && boundaries.joinToString("") == text

    /**
     * 上游 `splitEdgeWhitespace`：把保存的分词边界两端的空白拆成独立段，
     * 让下游拿到的形状与 `Intl.Segmenter` 一致（空白自成一段）。段内空白与标点保持原样。
     */
    fun splitEdgeWhitespace(boundaries: List<String>): List<String> {
        val out = ArrayList<String>(boundaries.size + 4)
        for (boundary in boundaries) {
            var leadEnd = 0
            while (leadEnd < boundary.length) {
                val cp = boundary.codePointAt(leadEnd)
                if (!isJsWhitespace(cp)) break
                leadEnd += Character.charCount(cp)
            }
            var trailStart = boundary.length
            while (trailStart > leadEnd) {
                val cp = boundary.codePointBefore(trailStart)
                if (!isJsWhitespace(cp)) break
                trailStart -= Character.charCount(cp)
            }
            if (leadEnd >= trailStart) {
                // 整段都是空白：保持原样（空串直接丢弃，与上游 filter(Boolean) 一致）。
                if (boundary.isNotEmpty()) out += boundary
                continue
            }
            if (leadEnd > 0) out += boundary.substring(0, leadEnd)
            out += boundary.substring(leadEnd, trailStart)
            if (trailStart < boundary.length) out += boundary.substring(trailStart)
        }
        return out
    }

    /**
     * 一行歌词的词切分（上游 `segmentLyricWords(line)`）：手动分词 → icu-folia 预切 → 自动分词。
     * 传入的是歌词行的三个字段，供 `ParsedLyricLine` / `HanabiLine` 等不同模型共用。
     */
    fun segmentLyricWords(
        text: String,
        wordSegments: List<String>?,
        autoWordSegments: List<String>?,
    ): List<Segment> {
        if (wordSegments != null && isValidWordSegmentation(text, wordSegments)) {
            return segmentsFromBoundaries(splitEdgeWhitespace(wordSegments))
        }
        if (autoWordSegments != null && isValidWordSegmentation(text, autoWordSegments)) {
            return segmentsFromBoundaries(autoWordSegments)
        }
        return segmentTextWords(text)
    }

    /** 一行歌词的词切分（`ParsedLyricLine` 便捷重载）。 */
    fun segmentLyricWords(line: ParsedLyricLine): List<Segment> =
        segmentLyricWords(line.text, line.wordSegments, line.autoWordSegments)

    /**
     * 上游 `getWordSegmentationKey`：给排版/程序缓存用的分词指纹。
     *
     * 用各段长度而不是文本：边界拼起来必然等于整行文本（文本本身已在缓存键里），
     * 长度序列就能唯一确定切分；`a` 前缀阻止预切与同形状的保存分词撞键。
     */
    fun wordSegmentationKey(wordSegments: List<String>?, autoWordSegments: List<String>?): String {
        if (!wordSegments.isNullOrEmpty()) return wordSegments.joinToString(",") { it.length.toString() }
        if (!autoWordSegments.isNullOrEmpty()) return "a" + autoWordSegments.joinToString(",") { it.length.toString() }
        return ""
    }

    /** 一行歌词的分词指纹（`ParsedLyricLine` 便捷重载）。 */
    fun wordSegmentationKey(line: ParsedLyricLine): String =
        wordSegmentationKey(line.wordSegments, line.autoWordSegments)

    /** 是否有汉字 / 假名（用于按需预热 icu-folia；拉丁歌词按空格即可分词）。 */
    fun containsHanKana(text: String): Boolean =
        text.any { ch ->
            when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> true
                else -> false
            }
        }

    fun lyricsContainHanKana(lines: List<ParsedLyricLine>): Boolean =
        lines.any { it.text.isNotBlank() && containsHanKana(it.text) }
}
