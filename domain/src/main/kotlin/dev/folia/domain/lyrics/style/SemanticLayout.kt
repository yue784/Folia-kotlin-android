package dev.folia.domain.lyrics.style

import dev.folia.domain.lyrics.LyricWordSegmentation
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord

/**
 * 上游 `utils/lyrics/cjkSemanticLayout.ts` 的移植：把解析器给出的逐词换成**排版单元**。
 *
 * 为什么要有这一层：解析器给的是「唱出来的时间切片」，不是「读起来的一个词组」。
 * 中文歌词常见 `海风 | 吹过 | 远方` 这种切法，若直接按词排，`海风` 和 `吹过` 会被丢进两个不同的
 * 视觉层（云阶会分到两行），读起来是断的。这里先用 word 粒度重新合一次词，再把标点/缩写
 * 碎片（`It` + `’` + `s`）贴回前一个单元，排版单元才是「看起来的一个词」。
 *
 * 时间轴不动：每个单元保留它包含的原始 [ParsedLyricWord]，逐字时间仍是唯一真值。
 */
data class LyricLayoutUnit(
    val text: String,
    val words: List<ParsedLyricWord>,
    val startMs: Long,
    val endMs: Long,
    /** 由 CJK 语义合词产生（上游 `isSemantic`）。 */
    val isSemantic: Boolean = false,
    /** 贴过标点或缩写（上游 `isSticky`）。 */
    val isSticky: Boolean = false,
) {
    val startTimeSeconds: Double get() = startMs / 1000.0
}

object SemanticLayout {

    private val CJK = Regex("[\\u4e00-\\u9fa5\\u3040-\\u30ff\\uac00-\\ud7af]")
    private val APOSTROPHE_ONLY = Regex("""^['’]\s*$""")
    private val CONTRACTION_SUFFIX = Regex("""^(s|t|m|d|ll|re|ve|em)\s*$""", RegexOption.IGNORE_CASE)
    private val DIRECT_CONTRACTION = Regex("""^['’](s|t|m|d|ll|re|ve|em)\s*$""", RegexOption.IGNORE_CASE)
    private val TRAILING_APOSTROPHE = Regex("""['’]\s*$""")
    private val TRAILING_WORD_CHAR = Regex("""[\p{L}\p{N}]$""")
    private val INLINE_CONTRACTION =
        Regex("""[\p{L}\p{N}]+['’](s|t|m|d|ll|re|ve|em)""", RegexOption.IGNORE_CASE)

    /**
     * 上游 `STICKY_TRAILING_PUNCTUATION_REGEX`：能被贴到前一个单元尾部的标点与收尾括号。
     * 开引号不在里面——它属于后一个单元。
     */
    private val STICKY_TRAILING = Regex(
        """^[,.;:!?，。！？、：；）】》」』〉〕］)}\}\]"'’”’]+$""",
    )

    private fun hasCjk(text: String) = CJK.containsMatchIn(text)

    private fun stripWhitespace(text: String) = text.filterNot { it.isWhitespace() }

    fun singleWordUnits(words: List<ParsedLyricWord>): List<LyricLayoutUnit> = words.map { word ->
        LyricLayoutUnit(
            text = word.text,
            words = listOf(word),
            startMs = word.startMs,
            endMs = word.endMs,
            isSemantic = false,
        )
    }

    /**
     * 用公共分词结果（保存分词 → icu-folia 预切 → ICU/jieba）生成排版单元。
     *
     * 上游 `buildSonnetSemanticSegments` 直接用 `segmentLyricWords(line)`；本端把同一逻辑
     * 收在这里，商籁只需调这个单参数重载。返回 null 表示分词结果与逐词时间对不上。
     */
    fun buildSegmentedUnits(line: ParsedLyricLine): List<LyricLayoutUnit>? {
        if (line.words.isEmpty()) return null
        val texts = LyricWordSegmentation.segmentLyricWords(line).map { it.text }
        return buildSegmentedUnits(line, texts)
    }

    /**
     * 用调用方给的分词结果（例如 Android ICU 的 `BreakIterator`）生成排版单元。
     * 两参数重载保留给已经自行切好词的调用方；单参数重载会按行上的保存分词优先解析。
     */
    fun buildSegmentedUnits(line: ParsedLyricLine, segmentTexts: List<String>): List<LyricLayoutUnit>? {
        if (line.words.isEmpty()) return null
        // 行上带保存分词 / 预切时以它为准；否则才用调用方给的分词结果（例如旧调用方的 ICU 分词）。
        val resolvedTexts = if (hasWordSegmentationOverride(line) || hasAutoSegmentation(line)) {
            LyricWordSegmentation.segmentLyricWords(line).map { it.text }
        } else {
            segmentTexts
        }
        val segments = resolvedTexts.map { text ->
            Segment(text, text.any { it.isLetterOrDigit() })
        }
        val mapped = mapSegmentsToWords(segments, line.words) ?: return null
        return applyStickyPunctuation(mapped)
    }

    private fun hasAutoSegmentation(line: ParsedLyricLine): Boolean =
        LyricWordSegmentation.isValidWordSegmentation(line.text, line.autoWordSegments)

    /**
     * 上游 `buildPostLyricLayoutUnits(line, { semantic, sticky })`。
     *
     * 顺序是刻意的：先按语义合词，再贴标点。反过来的话标点会先粘到错误的词上。
     */
    fun buildPostLyricLayoutUnits(
        line: ParsedLyricLine,
        semantic: Boolean = true,
        sticky: Boolean = true,
    ): List<LyricLayoutUnit> {
        if (line.words.isEmpty()) return emptyList()
        val raw = if (semantic) buildCjkSemanticUnits(line) else singleWordUnits(line.words)
        return if (sticky) applyStickyPunctuation(raw) else raw
    }

    /**
     * 上游 `buildDisplayWordsFromLayoutUnits`：渲染层真正要画的词。
     *
     * 贴过标点、又不是语义单元的（`It` + `’` + `s`）合成一个词画；语义单元返回原始词，
     * 这样逐字时间还能用。
     */
    fun buildDisplayWords(units: List<LyricLayoutUnit>): List<ParsedLyricWord> =
        units.flatMap { unit ->
            if (!unit.isSticky || unit.isSemantic) {
                unit.words
            } else {
                listOf(ParsedLyricWord(unit.text, unit.startMs, unit.endMs))
            }
        }

    // ---- 语义合词 ----

    /** 上游 `buildCjkSemanticLayoutUnits`：非 CJK 行整体回落到单词元；用户保存过整行分词时拉丁行也按它切。 */
    private fun buildCjkSemanticUnits(line: ParsedLyricLine): List<LyricLayoutUnit> {
        val fallback = singleWordUnits(line.words)
        // 上游 `hasWordSegmentationOverride`：CJK 才值得重切；但用户显式保存的分词在任何文字上都优先。
        if (!hasCjk(line.text) && !hasWordSegmentationOverride(line)) return fallback
        val segments = LyricWordSegmentation.segmentLyricWords(line)
            .filter { it.text.isNotEmpty() }
            .map { Segment(it.text, it.isWordLike) }
        if (segments.isEmpty()) return fallback
        return mapSegmentsToWords(segments, line.words) ?: fallback
    }

    private fun hasWordSegmentationOverride(line: ParsedLyricLine): Boolean =
        LyricWordSegmentation.isValidWordSegmentation(line.text, line.wordSegments)

    private data class Segment(val text: String, val wordLike: Boolean)

    /**
     * 上游 `mapSegmentsToWords`：把分段结果对回解析器的词。
     *
     * 单元必须由**完整的解析词**组成（逐字时间不能切），所以当一个分段边界落在某个词的中间时，
     * 只能把这个词整体并进来——两边边界一直对不齐，就一直并，直到下一个共同边界。
     *
     * 对齐用去空白后的文本：逐词歌词常把空格粘在前一个音节上（`更 | 迭␣␣ | 都`），
     * 而分段器会把空格单列一段；按原文比会整行对不上，按去空白比才对得齐。
     */
    private fun mapSegmentsToWords(
        segments: List<Segment>,
        words: List<ParsedLyricWord>,
    ): List<LyricLayoutUnit>? {
        val keyed = segments.map { Segment(stripWhitespace(it.text), it.wordLike) }.filter { it.text.isNotEmpty() }
        val wordKeys = words.map { stripWhitespace(it.text) }
        if (keyed.joinToString("") { it.text } != wordKeys.joinToString("")) return null

        val units = ArrayList<LyricLayoutUnit>()
        var wordIndex = 0
        var segmentIndex = 0

        // 纯空白词没有字，属于前一个单元（行首的空白由第一个分段收走）。
        fun absorbWhitespaceWords() {
            while (wordIndex < words.size && wordKeys[wordIndex].isEmpty()) {
                val previous = units.lastOrNull() ?: return
                units[units.lastIndex] = previous.copy(
                    text = previous.text + words[wordIndex].text,
                    words = previous.words + words[wordIndex],
                    endMs = words[wordIndex].endMs,
                )
                wordIndex += 1
            }
        }

        while (segmentIndex < keyed.size) {
            absorbWhitespaceWords()
            val startWordIndex = wordIndex
            var segmentLength = 0
            var wordLength = 0
            var wordLike = false

            do {
                val segment = keyed[segmentIndex]
                segmentLength += segment.text.length
                wordLike = wordLike || segment.wordLike
                segmentIndex += 1
                while (wordIndex < words.size && wordLength < segmentLength) {
                    wordLength += wordKeys[wordIndex].length
                    wordIndex += 1
                }
            } while (segmentLength != wordLength && segmentIndex < keyed.size)

            val segmentWords = words.subList(startWordIndex, wordIndex).toList()
            val first = segmentWords.firstOrNull() ?: return null
            val last = segmentWords.last()
            val unitText = segmentWords.joinToString("") { it.text }

            // 整段都不是 word-like：那是标点，贴到前一个单元（行首标点自己成单元）。
            if (!wordLike && units.isNotEmpty()) {
                val previous = units.last()
                units[units.lastIndex] = previous.copy(
                    text = previous.text + unitText,
                    words = previous.words + segmentWords,
                    endMs = last.endMs,
                )
                continue
            }

            val glyphWordCount = segmentWords.count { stripWhitespace(it.text).isNotEmpty() }
            units += LyricLayoutUnit(
                text = unitText,
                words = segmentWords,
                startMs = first.startMs,
                endMs = last.endMs,
                isSemantic = wordLike && hasCjk(unitText) && glyphWordCount > 1,
            )
        }

        absorbWhitespaceWords()
        if (wordIndex != words.size || units.isEmpty()) return null
        return units
    }

    // ---- 贴标点 / 缩写 ----

    private fun canonicalOf(text: String) = text.trim()

    private fun canAttachToPrevious(text: String) = TRAILING_WORD_CHAR.containsMatchIn(text.trimEnd())

    private fun endsWithApostrophe(text: String) = TRAILING_APOSTROPHE.containsMatchIn(text.trimEnd())

    private fun isApostropheOnly(unit: LyricLayoutUnit) = APOSTROPHE_ONLY.matches(canonicalOf(unit.text))

    private fun isContractionSuffix(unit: LyricLayoutUnit) = CONTRACTION_SUFFIX.matches(canonicalOf(unit.text))

    private fun isDirectContraction(unit: LyricLayoutUnit) = DIRECT_CONTRACTION.matches(canonicalOf(unit.text))

    private fun isStickyTrailingPunctuation(unit: LyricLayoutUnit) =
        STICKY_TRAILING.matches(canonicalOf(unit.text))

    private fun hasAttachedTrailingPunctuation(unit: LyricLayoutUnit): Boolean {
        if (unit.words.size <= 1) return false
        val last = unit.words.last()
        return STICKY_TRAILING.matches(canonicalOf(last.text))
    }

    private fun hasInlineContraction(unit: LyricLayoutUnit): Boolean =
        unit.words.size > 1 && !unit.isSemantic && INLINE_CONTRACTION.containsMatchIn(unit.text)

    /** 上游 `appendUnitToStickyUnit`：文本、词、结束时间一起并过去，并打上 sticky 标记。 */
    private fun mergeInto(target: LyricLayoutUnit, unit: LyricLayoutUnit): LyricLayoutUnit = target.copy(
        text = target.text + unit.text,
        words = target.words + unit.words,
        endMs = unit.endMs,
        isSticky = true,
    )

    /**
     * 上游 `applyStickyPunctuationLayoutUnits`：四种贴法，按顺序判定。
     *
     * 1. `'` + `s` → 一起贴到前一个词（`It` `’` `s` → `It’s`）；
     * 2. `’s` → 贴到前一个以撇号结尾的词；
     * 3. `s`（在撇号后面）→ 同上；
     * 4. 收尾标点 → 贴到前一个词。
     */
    fun applyStickyPunctuation(units: List<LyricLayoutUnit>): List<LyricLayoutUnit> {
        val merged = ArrayList<LyricLayoutUnit>()
        var index = 0
        while (index < units.size) {
            val current = units[index]
            val previous = merged.lastOrNull()
            if (previous == null) {
                merged += current
                index += 1
                continue
            }

            val next = units.getOrNull(index + 1)
            if (isApostropheOnly(current) && next != null &&
                canAttachToPrevious(previous.text) && isContractionSuffix(next)
            ) {
                merged[merged.lastIndex] = mergeInto(mergeInto(previous, current), next)
                index += 2
                continue
            }

            if (isDirectContraction(current) && canAttachToPrevious(previous.text)) {
                merged[merged.lastIndex] = mergeInto(previous, current)
                index += 1
                continue
            }

            if (isContractionSuffix(current) && endsWithApostrophe(previous.text)) {
                merged[merged.lastIndex] = mergeInto(previous, current)
                index += 1
                continue
            }

            if (isStickyTrailingPunctuation(current) && canAttachToPrevious(previous.text)) {
                merged[merged.lastIndex] = mergeInto(previous, current)
                index += 1
                continue
            }

            merged += current
            index += 1
        }

        return merged.map { unit ->
            if (hasAttachedTrailingPunctuation(unit) || hasInlineContraction(unit)) {
                unit.copy(isSticky = true)
            } else {
                unit
            }
        }
    }

    /** 按字素切分。上游用 `Intl.Segmenter(grapheme)`；这里用码点，够 CJK 与拉丁文用。 */
    fun splitGraphemes(text: String): List<String> {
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
