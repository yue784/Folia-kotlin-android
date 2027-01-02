package dev.folia.domain.lyrics.style

import dev.folia.domain.model.WordColor

/**
 * 上游 `components/visualizer/wordColoring.ts` 的移植：主题里的关键词着色。
 *
 * 两种用法，对应上游两个入口：
 *  - [resolve]：给**一个词**定色（classic / partita 的 `GlowWord` 用）。默认匹配模式是
 *    「目标短语包含这个词」——主题里写「灯火阑珊」，逐词排出来的「灯火」就能取到色。
 *  - [buildRanges]：给**一整行的字符区间**定色（卡登扎、提尔这类按字符扫色的样式用）。
 *
 * 颜色统一用 `0xAARRGGBB` 的 Long（与 [dev.folia.domain.model.FoliaTheme] 一致），
 * 这样纯 JVM 单测能直接断言数值。
 */
object WordColoring {

    private val CJK = Regex("[\\u4e00-\\u9fa5\\u3040-\\u30ff\\uac00-\\ud7af]")
    private val NON_WORD = Regex("""[^\w]""")
    private val WORD = Regex("""\w+""")

    /** 上游 `WordColorCjkMatchMode`。 */
    enum class CjkMatchMode {
        /** 目标的短语包含这个词（默认）。 */
        TARGET_CONTAINS_TOKEN,

        /** 互相包含。 */
        BIDIRECTIONAL_CONTAINS,

        /** 完全相等。 */
        EXACT,
    }

    data class Matcher(
        val color: Long,
        val cjkPhrases: List<String>,
        val englishWords: List<String>,
        val priority: Int,
    )

    data class ColorRange(
        val startOffset: Int,
        val endOffset: Int,
        val color: Long,
        val priority: Int,
    )

    private fun isCjk(text: String) = CJK.containsMatchIn(text)

    private fun normalizeToken(text: String) = text.lowercase().replace(NON_WORD, "")

    /** 上游 `prepareWordColorMatchers`：每条主题词色先判语言，再决定按短语还是按单词匹配。 */
    fun prepareMatchers(wordColors: List<WordColor>, enabled: Boolean = true): List<Matcher> {
        if (!enabled || wordColors.isEmpty()) return emptyList()
        return wordColors.mapNotNull { entry ->
            val target = entry.word.trim()
            if (target.isEmpty()) return@mapNotNull null
            if (isCjk(target)) {
                Matcher(
                    color = entry.color,
                    cjkPhrases = listOf(target),
                    englishWords = emptyList(),
                    // 上游用目标长度作优先级：越长的短语越具体，重叠时它赢。
                    priority = target.length,
                )
            } else {
                val words = target.split(Regex("""\s+""")).map(::normalizeToken).filter { it.isNotEmpty() }
                if (words.isEmpty()) return@mapNotNull null
                Matcher(
                    color = entry.color,
                    cjkPhrases = emptyList(),
                    englishWords = words,
                    priority = words.maxOf { it.length },
                )
            }
        }
    }

    private fun overlaps(a: ColorRange, b: ColorRange) =
        a.startOffset < b.endOffset && b.startOffset < a.endOffset

    /**
     * 上游 `selectNonOverlappingRanges`：按「优先级高 → 起点靠前 → 终点靠前」挑，
     * 已经被挑中的区间与它重叠就丢掉。
     */
    private fun selectNonOverlapping(ranges: List<ColorRange>): List<ColorRange> {
        val selected = ArrayList<ColorRange>()
        ranges
            .sortedWith(compareByDescending<ColorRange> { it.priority }.thenBy { it.startOffset }.thenBy { it.endOffset })
            .forEach { range ->
                if (selected.none { overlaps(it, range) }) selected += range
            }
        return selected.sortedWith(compareBy({ it.startOffset }, { it.endOffset }))
    }

    /** 上游 `buildWordColorRangesFromMatchers`：把短语与英文单词都摊成行内字符区间。 */
    fun buildRanges(lineText: String, matchers: List<Matcher>): List<ColorRange> {
        if (lineText.isEmpty() || matchers.isEmpty()) return emptyList()
        val ranges = ArrayList<ColorRange>()
        val englishColor = HashMap<String, Pair<Long, Int>>()

        matchers.forEach { matcher ->
            matcher.cjkPhrases.forEach { target ->
                var cursor = 0
                while (cursor < lineText.length) {
                    val start = lineText.indexOf(target, cursor)
                    if (start < 0) break
                    ranges += ColorRange(
                        startOffset = start,
                        endOffset = start + target.length,
                        color = matcher.color,
                        priority = matcher.priority,
                    )
                    cursor = start + maxOf(target.length, 1)
                }
            }
            matcher.englishWords.forEach { word ->
                val current = englishColor[word]
                if (current == null || matcher.priority > current.second) {
                    englishColor[word] = matcher.color to matcher.priority
                }
            }
        }

        if (englishColor.isNotEmpty()) {
            WORD.findAll(lineText).forEach { match ->
                val hit = englishColor[normalizeToken(match.value)] ?: return@forEach
                ranges += ColorRange(
                    startOffset = match.range.first,
                    endOffset = match.range.last + 1,
                    color = hit.first,
                    priority = hit.second,
                )
            }
        }

        return selectNonOverlapping(ranges)
    }

    fun buildRanges(
        lineText: String,
        wordColors: List<WordColor>,
        enabled: Boolean = true,
    ): List<ColorRange> = buildRanges(lineText, prepareMatchers(wordColors, enabled))

    /**
     * 上游 `resolveWordColor`：给一个词定色，没命中就用 `fallback`。
     *
     * 注意 CJK 与非 CJK 的匹配是两套：CJK 按子串，英文按「整词命中」，
     * 因为英文按子串会把 `he` 配到 `the` 上。
     */
    fun resolve(
        wordText: String,
        wordColors: List<WordColor>,
        fallback: Long,
        enabled: Boolean = true,
        cjkMatchMode: CjkMatchMode = CjkMatchMode.TARGET_CONTAINS_TOKEN,
    ): Long {
        if (!enabled || wordColors.isEmpty()) return fallback
        val current = wordText.trim()
        if (current.isEmpty()) return fallback

        val matched = wordColors.firstOrNull { entry ->
            val target = entry.word.trim()
            if (target.isEmpty()) return@firstOrNull false
            if (isCjk(current)) {
                when (cjkMatchMode) {
                    CjkMatchMode.EXACT -> target == current
                    CjkMatchMode.BIDIRECTIONAL_CONTAINS ->
                        target.contains(current) || current.contains(target)
                    CjkMatchMode.TARGET_CONTAINS_TOKEN -> target.contains(current)
                }
            } else {
                val targetWords = target.split(Regex("""\s+""")).map(::normalizeToken).filter { it.isNotEmpty() }
                val normalized = normalizeToken(current)
                normalized.isNotEmpty() && targetWords.contains(normalized)
            }
        }
        return matched?.color ?: fallback
    }

    /** 一个要着色的 token 在整行原文里的字符区间（`[startOffset, endOffset)`）。 */
    data class TokenSpan(
        val key: String,
        val startOffset: Int,
        val endOffset: Int,
        val timed: Boolean = true,
    )

    /**
     * 上游 `resolveTokenColorMap`：按 token 的字符区间找第一个相交的着色区间。
     *
     * 与 `resolve` 的区别：这里判断的是**区间相交**而不是「目标包含整个 token」。
     * 因此关键词比 token 短（例子：关键词「光」、token「星光」）也能命中；英文仍由
     * [buildRanges] 保证整词匹配。Classic / Partita / Cadenza / Sonnet 这类按词绘制、
     * 词文本来自分词结果的样式用它，避免按词切分比关键词粗时整行写着色。
     *
     * 颜色区间与 token 都按起点排序，所以一次线性扫描就够（`rangeIndex` 不回退）。
     */
    fun resolveTokenColorMap(
        tokens: List<TokenSpan>,
        ranges: List<ColorRange>,
    ): Map<String, Long> {
        if (tokens.isEmpty() || ranges.isEmpty()) return emptyMap()
        val colors = LinkedHashMap<String, Long>()
        var rangeIndex = 0
        tokens.forEach { token ->
            if (!token.timed) return@forEach
            while (rangeIndex < ranges.size && ranges[rangeIndex].endOffset <= token.startOffset) {
                rangeIndex += 1
            }
            val range = ranges.getOrNull(rangeIndex) ?: return@forEach
            val tokenRange = ColorRange(token.startOffset, token.endOffset, range.color, range.priority)
            if (overlaps(range, tokenRange)) colors[token.key] = range.color
        }
        return colors
    }

    /**
     * 把按出现顺序排列的显示词文本对回整行原文的字符区间（找不到的词是 null）。
     *
     * 只给「有词文本、没有字符偏移」的样式用：Classic / Partita / Cadenza / Sonnet 的分词
     * 结果保留整行字符，按顺序 `indexOf` 即可还原每个 token 的 `[start, end)`。
     */
    fun locateSequential(lineText: String, texts: List<String>): List<IntRange?> {
        val out = ArrayList<IntRange?>(texts.size)
        var cursor = 0
        for (raw in texts) {
            if (raw.isEmpty()) {
                out += null
                continue
            }
            var matched = raw
            var at = lineText.indexOf(matched, cursor)
            if (at < 0) {
                val trimmed = raw.trim()
                if (trimmed.isNotEmpty()) {
                    at = lineText.indexOf(trimmed, cursor)
                    if (at >= 0) matched = trimmed
                }
            }
            if (at < 0) {
                out += null
                continue
            }
            out += at until (at + matched.length)
            cursor = at + matched.length
        }
        return out
    }

    /** 给定一串词色区间与一个 token 的字符区间，返回第一个相交区间的颜色；无命中返回 null。 */
    fun colorOfSpan(ranges: List<ColorRange>, startOffset: Int, endOffset: Int): Long? {
        if (ranges.isEmpty() || endOffset <= startOffset) return null
        return ranges.firstOrNull { it.startOffset < endOffset && startOffset < it.endOffset }?.color
    }

    /** [IntRange] 版 [colorOfSpan]；区间按闭区间处理。 */
    fun colorOfSpan(ranges: List<ColorRange>, span: IntRange?): Long? {
        if (span == null) return null
        return colorOfSpan(ranges, span.first, span.last + 1)
    }

    /**
     * 上游 `utils/colorMix.ts` 的 `resolveGlowColorStrength`：压掉暗色的浑浊光晕，
     * 中间亮度淡入（按 HSV 明度而非亮度，饱和关键词色也能干净发光）。
     */
    fun resolveGlowColorStrength(r: Int, g: Int, b: Int): Float {
        val value = maxOf(r, g, b).toFloat()
        val progress = ((value - 110f) / 50f).coerceIn(0f, 1f)
        return progress * progress * (3f - 2f * progress)
    }
}
