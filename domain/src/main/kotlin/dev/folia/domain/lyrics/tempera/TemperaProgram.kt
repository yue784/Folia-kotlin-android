package dev.folia.domain.lyrics.tempera

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * 凝彩的节目编译（上游 `temperaProgram.ts` 逐函数转写）。
 *
 * 输入歌词行、输出「段落 → 镜头」的确定性时间轴：同一首歌、同一 seed 两次编译逐字段一致，
 * 任意 seek 都只需按时间查段落/镜头，不依赖播放历史。
 */
object TemperaProgramCompiler {

    private val CHORUS_PART = Regex("chorus|副歌", RegexOption.IGNORE_CASE)
    private val BREAK_PART = Regex("bridge|break|間奏|ブリッジ", RegexOption.IGNORE_CASE)

    /**
     * 上游 JS Unicode 正则 `/^[\s\p{P}\p{S}]+$/u` 与 `/^\s+$/u` 的逐码点复刻。
     *
     * 不能用 `Pattern.compile(..., Pattern.UNICODE_CHARACTER_CLASS)`：在设备上它会让本对象的静态
     * 初始化抛 `ExceptionInInitializerError`，随后整个编译器类报 `NoClassDefFoundError`，凝彩节目
     * 永远编译失败退回兜底文字。JS 的 `\s` 按 ECMAScript WhiteSpace + LineTerminator 集合匹配，
     * `\p{P}` / `\p{S}` 按 Unicode 通用类别的标点与符号类匹配。
     */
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

    /** `/^\s+$/u.test(text)`：空串为 false。 */
    private fun isWhitespaceOnly(text: String): Boolean {
        if (text.isEmpty()) return false
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            if (!isJsWhitespace(codePoint)) return false
            index += Character.charCount(codePoint)
        }
        return true
    }

    /** 上游 `SINGLE_HAN_GLUE_MAX_SECONDS`：单汉字粘连最多把 chunk 撑到这么久。 */
    private const val SINGLE_HAN_GLUE_MAX_SECONDS = 3.2

    /** 上游 `BRIDGE_MIN_GAP` / `BRIDGE_MAX_LENGTH`。 */
    private const val BRIDGE_MIN_GAP = 1.2
    private const val BRIDGE_MAX_LENGTH = 5.0

    // ─── 输入转换 ────────────────────────────────────────────────

    /** `ParsedLyricLine` → 凝彩编译行（`blockIndex` 本端解析模型没有，置 null）。 */
    fun sourceLine(index: Int, line: ParsedLyricLine): TemperaSourceLine =
        TemperaSourceLine(
            sourceIndex = index,
            startTime = line.startMs / 1000.0,
            endTime = line.endMs / 1000.0,
            fullText = line.text,
            isChorus = line.isChorus,
            songPart = line.songPart,
            blockIndex = null,
            words = line.words.map { word ->
                TemperaSourceWord(
                    text = word.text,
                    startTime = word.startMs / 1000.0,
                    endTime = word.endMs / 1000.0,
                )
            },
        )

    /** 从解析结果直接编译；[lines] 保留调用方顺序，`sourceIndex` 即列表下标。 */
    fun compile(
        lyrics: ParsedLyrics,
        seed: String = "tempera",
        wholeLineLyrics: Boolean = false,
    ): TemperaProgram = compileLines(
        lines = lyrics.lines.mapIndexed { index, line -> sourceLine(index, line) },
        seed = seed,
        wholeLineLyrics = wholeLineLyrics,
    )

    /** 乐器曲的虚拟行（上游 `VisualizerTempera.tsx` 的 `virtualLines`，60 条 `♪`）。 */
    fun virtualLines(): List<TemperaSourceLine> = List(60) { i ->
        TemperaSourceLine(
            sourceIndex = i,
            startTime = i * 8.0,
            endTime = i * 8.0 + 6.0,
            fullText = "♪",
            isChorus = false,
            songPart = null,
            blockIndex = null,
            words = emptyList(),
        )
    }

    // ─── 行渲染结束时间（上游 `renderHints.ts` 的秒制精确转写） ────────────

    /**
     * `getLineRenderEndTime(line)`。上游在秒上做浮点运算；本端已有毫秒版
     * [dev.folia.domain.lyrics.LyricGraphemeTiming.buildLineRenderHints]，但会先把中间量截断到毫秒，
     * 这里按上游原文用秒重算，保证节目时间轴逐位一致。
     */
    fun lineRenderEndTime(line: TemperaSourceLine): Double {
        val rawDuration = max(line.endTime - line.startTime, 0.0)
        val timingClass = when {
            rawDuration < 0.10 -> 0 // micro
            rawDuration < 0.18 -> 1 // short
            else -> 2 // normal
        }
        if (timingClass == 0) {
            // none：Math.max(endTime, startTime + MICRO_LINE_RENDER_FLOOR)
            return max(line.endTime, line.startTime + 0.067)
        }
        val fast = timingClass == 1
        val enterDuration = if (fast) {
            temperaClamp(rawDuration * 0.45, 0.045, 0.06)
        } else {
            min(0.42, max(0.22, max(rawDuration, 0.12) * 0.34))
        }
        val exitDuration = if (fast) {
            temperaClamp(rawDuration * 0.22, 0.03, 0.04)
        } else {
            min(0.32, max(0.18, max(rawDuration, 0.12) * 0.18))
        }
        // micro 之外 revealMode 永远不是 instant。
        val linePassHold = if (fast) 0.03 else 0.06
        val lastWordEnd = line.words.lastOrNull()?.endTime ?: line.endTime
        val linePassStart = max(lastWordEnd, line.startTime) + linePassHold
        val exitStart = if (fast) {
            maxOf(line.startTime + enterDuration + 0.01, linePassStart, line.endTime - exitDuration)
        } else {
            maxOf(linePassStart, line.endTime - exitDuration)
        }
        return max(line.endTime, exitStart + exitDuration)
    }

    // ─── 字素时间线（上游 `graphemeTiming.ts` 的秒制精确转写） ─────────────

    /**
     * `splitLyricGraphemes`：按「扩展字素簇」切分，对应上游 `Intl.Segmenter(..., { granularity: 'grapheme' })`。
     * Android/JVM 的 `BreakIterator.getCharacterInstance` 走 ICU 字素规则（组合符、代理对、ZWJ 不拆）；
     * 若结果无法原样重建文本，退回码点切分。
     */
    fun splitGraphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val segmented = runCatching {
            val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
            iterator.setText(text)
            val pieces = ArrayList<String>(text.length)
            var start = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE) {
                pieces += text.substring(start, end)
                start = end
                end = iterator.next()
            }
            pieces
        }.getOrNull()
        if (segmented != null && segmented.joinToString("") == text) return segmented
        return splitCodePoints(text)
    }

    /** 按 Unicode 码点切分（上游装饰碎片用的 `Array.from(pool)`）。 */
    fun splitCodePoints(text: String): List<String> {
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

    private fun buildEvenTimings(
        graphemes: List<String>,
        startTime: Double,
        endTime: Double,
    ): List<TemperaGrapheme> {
        if (graphemes.isEmpty()) return emptyList()
        val duration = max(endTime - startTime, 0.0)
        val unit = duration / graphemes.size
        return graphemes.mapIndexed { index, char ->
            TemperaGrapheme(
                char = char,
                start = startTime + unit * index,
                end = if (index == graphemes.size - 1) endTime else startTime + unit * (index + 1),
            )
        }
    }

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

    /** `buildLineGraphemeTimeline(line)`：把词级时间映回整行字素（秒）。 */
    fun buildLineGraphemeTimeline(line: TemperaSourceLine): List<TemperaGrapheme> {
        val lineGraphemes = splitGraphemes(line.fullText)
        if (lineGraphemes.isEmpty()) return emptyList()
        if (line.words.isEmpty()) {
            return buildEvenTimings(lineGraphemes, line.startTime, line.endTime)
        }

        val timeline = arrayOfNulls<TemperaGrapheme>(lineGraphemes.size)
        var cursor = 0
        var lastResolvedTime = line.startTime

        line.words.forEach { word ->
            val wordGraphemes = splitGraphemes(word.text)
            if (wordGraphemes.isEmpty()) return@forEach

            val matchedStart = findGraphemeSequence(lineGraphemes, wordGraphemes, cursor)
            val start = if (matchedStart >= 0) matchedStart else cursor
            val end = min(start + wordGraphemes.size, lineGraphemes.size)

            for (gapIndex in cursor until start) {
                timeline[gapIndex] = TemperaGrapheme(
                    char = lineGraphemes[gapIndex],
                    start = word.startTime,
                    end = word.startTime,
                )
            }

            val wordTimings = buildEvenTimings(wordGraphemes, word.startTime, word.endTime)
            for (localIndex in 0 until end - start) {
                val timing = wordTimings.getOrNull(localIndex)
                    ?: buildEvenTimings(
                        listOfNotNull(wordGraphemes.getOrNull(localIndex)),
                        word.startTime,
                        word.endTime,
                    ).firstOrNull()
                if (timing == null) continue
                timeline[start + localIndex] = TemperaGrapheme(
                    char = lineGraphemes[start + localIndex],
                    start = timing.start,
                    end = timing.end,
                )
                lastResolvedTime = max(lastResolvedTime, timing.end)
            }

            cursor = max(cursor, end)
        }

        return List(lineGraphemes.size) { index ->
            timeline[index] ?: TemperaGrapheme(
                char = lineGraphemes[index],
                start = lastResolvedTime,
                end = lastResolvedTime,
            )
        }
    }

    // ─── 词切分（上游 `wordSegmentation.ts`） ─────────────────────────────

    private data class WordPiece(val segment: String, val index: Int, val isWordLike: Boolean)

    private fun isWordLikeText(text: String): Boolean = !isPunctuationOnly(text)

    /**
     * 安卓上的 `BreakIterator.getWordInstance(CHINESE)` 与浏览器 `Intl.Segmenter` 同为 ICU 词典分词；
     * 桌面 JVM 不带中文词典，会把整句当一个词。启动时探测一次，探测失败才退回
     * `SemanticLayout` 同款的「双字 + 虚词单字」启发式，保证桌面测试也能得到细粒度分段。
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

    private fun segmentByBreakIterator(text: String): List<WordPiece> {
        val iterator = BreakIterator.getWordInstance(Locale.SIMPLIFIED_CHINESE)
        iterator.setText(text)
        val pieces = ArrayList<WordPiece>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            val segment = text.substring(start, end)
            if (segment.isNotEmpty()) {
                pieces += WordPiece(segment, start, isWordLikeText(segment))
            }
            start = end
            end = iterator.next()
        }
        return pieces
    }

    /** 桌面 jvm 无中文词典时的确定性启发式（与 `SemanticLayout.segmentWords` 同一规则）。 */
    private fun segmentHeuristic(text: String): List<WordPiece> {
        if (text.isEmpty()) return emptyList()
        val pieces = ArrayList<WordPiece>()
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

                cp == ' '.code || cp == '\t'.code || cp == '\n'.code || cp == '\r'.code ||
                    cp == '\u00A0'.code || Character.isWhitespace(cp) -> {
                    i += count
                    while (i < text.length) {
                        val c = text.codePointAt(i)
                        if (!(c == ' '.code || c == '\t'.code || c == '\n'.code || c == '\r'.code ||
                                c == '\u00A0'.code || Character.isWhitespace(c))
                        ) break
                        i += Character.charCount(c)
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
            pieces += WordPiece(segment, start, isWordLikeText(segment))
        }
        return pieces
    }

    /** `segmentLyricWords`（本端没有用户保存的分词 / icu-folia 预切，直接走自动切分）。 */
    private fun segmentLyricWords(text: String): List<WordPiece> {
        if (text.isEmpty()) return emptyList()
        if (icuChineseAvailable) {
            val result = runCatching { segmentByBreakIterator(text) }.getOrNull()
            if (result != null && result.joinToString("") { it.segment } == text) return result
        }
        return segmentHeuristic(text)
    }

    // ─── 字素 → 渲染段（上游 `buildTemperaSegments`） ─────────────────────

    /**
     * 产出无损的逐词段，并把标点向前粘到前一个词：
     * 标点没有自己的时间（解析词不覆盖它，字素时间线把它零时长钉在**下一个**词起点），
     * 合并时只移动这些零时长字素到前一段的末尾，让逗号跟它前面的词一起出现。
     */
    fun buildTemperaSegments(line: TemperaSourceLine): List<TemperaSegment> {
        if (line.fullText.isEmpty()) return emptyList()
        val timeline = buildLineGraphemeTimeline(line)
        var cursor = 0
        val ranges = splitGraphemes(line.fullText).map { grapheme ->
            val range = cursor to cursor + grapheme.length
            cursor = range.second
            range
        }
        val parts = segmentLyricWords(line.fullText)
        val segments = parts.mapIndexed { index, part ->
            val startOffset = part.index
            val endOffset = parts.getOrNull(index + 1)?.index ?: line.fullText.length
            val indices = ranges.mapIndexedNotNull { rangeIndex, range ->
                if (range.second > startOffset && range.first < endOffset) rangeIndex else null
            }
            val graphemes = indices.mapNotNull { graphemeIndex -> timeline.getOrNull(graphemeIndex) }
            TemperaSegment(
                text = line.fullText.substring(startOffset, endOffset),
                startOffset = startOffset,
                endOffset = endOffset,
                graphemes = graphemes,
                startTime = graphemes.firstOrNull()?.start ?: line.startTime,
                endTime = graphemes.lastOrNull()?.end ?: line.endTime,
                isWordLike = part.isWordLike,
            )
        }

        val sticky = ArrayList<TemperaSegment>()
        for (segment in segments) {
            val previous = sticky.lastOrNull()
            if (previous != null && !segment.isWordLike && !isWhitespaceOnly(segment.text)) {
                val tail = previous.endTime
                val merged = segment.graphemes.map { grapheme ->
                    if (grapheme.end > grapheme.start) grapheme
                    else TemperaGrapheme(grapheme.char, tail, tail)
                }
                var endTime = previous.endTime
                for (grapheme in merged) endTime = max(endTime, grapheme.end)
                sticky[sticky.lastIndex] = previous.copy(
                    text = previous.text + segment.text,
                    endOffset = segment.endOffset,
                    graphemes = previous.graphemes + merged,
                    endTime = endTime,
                )
            } else {
                sticky += segment.copy(graphemes = segment.graphemes.toList())
            }
        }
        return sticky
    }

    // ─── 段落 / 镜头编译 ────────────────────────────────────────────

    private data class ParagraphDraft(
        val lines: List<TemperaCompiledLine>,
        val boundary: TemperaParagraphBoundary,
    )

    private data class ShotChunk(
        val lineIndex: Int,
        val segmentStart: Int,
        val segmentEnd: Int,
        val startTime: Double,
        val endTime: Double,
        val lyricEndTime: Double,
    )

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.5
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        } else {
            sorted[middle]
        }
    }

    /** 上游 `resolveTemperaParagraphGapThreshold`：正间隙中位数 ×2.5，夹在 1.25..3.5。 */
    fun resolveParagraphGapThreshold(lines: List<TemperaSourceLine>): Double {
        val gaps = lines.drop(1).mapIndexedNotNull { index, line ->
            val previousEnd = lineRenderEndTime(lines[index])
            val gap = line.startTime - min(previousEnd, line.startTime)
            if (gap > 0) gap else null
        }
        return temperaClamp(median(gaps) * 2.5, 1.25, 3.5)
    }

    private fun metadataChanged(previous: TemperaSourceLine, next: TemperaSourceLine): Boolean =
        (previous.blockIndex != null && next.blockIndex != null && previous.blockIndex != next.blockIndex) ||
            (previous.songPart != null && next.songPart != null && previous.songPart != next.songPart)

    private fun splitOversizedDraft(draft: ParagraphDraft): List<ParagraphDraft> {
        val output = ArrayList<ParagraphDraft>()
        var remaining = draft.lines
        var boundary = draft.boundary
        var loopGuard = 0
        while (remaining.size > 6 ||
            (remaining.size > 1 && (remaining.last().renderEndTime - remaining.first().line.startTime) > 18.0)
        ) {
            if (loopGuard++ > 1000) break
            val candidates = (2 until remaining.size - 1).mapNotNull { offset ->
                val line = remaining[offset]
                val previous = remaining[offset - 1]
                val gap = line.line.startTime - previous.renderEndTime
                if (gap.isNaN()) null else offset to gap
            }
            val rawSplitIndex = candidates.maxByOrNull { it.second }?.first
                ?: min(4, remaining.size - 1)
            val splitIndex = max(1, rawSplitIndex)
            val head = remaining.subList(0, splitIndex).toList()
            output += ParagraphDraft(head, boundary)
            remaining = remaining.subList(splitIndex, remaining.size).toList()
            boundary = if (head.size >= 6) TemperaParagraphBoundary.LINE_CAP else TemperaParagraphBoundary.DURATION_CAP
        }
        output += ParagraphDraft(remaining, boundary)
        return output
    }

    private fun classifyParagraph(
        lines: List<TemperaCompiledLine>,
        index: Int,
        total: Int,
    ): TemperaParagraphKind {
        if (lines.any { it.line.isChorus || CHORUS_PART.containsMatchIn(it.line.songPart ?: "") }) {
            return TemperaParagraphKind.CHORUS
        }
        if (lines.any { BREAK_PART.containsMatchIn(it.line.songPart ?: "") }) {
            return TemperaParagraphKind.BREAK
        }
        if (index == total - 1) return TemperaParagraphKind.OUTRO
        val duration = lines.last().renderEndTime - lines.first().line.startTime
        val segmentCount = lines.sumOf { line -> line.segments.count { it.isWordLike } }
        val punctuationCount = lines.sumOf { line ->
            line.line.fullText.count { it == '!' || it == '?' || it == '！' || it == '？' || it == '…' }
        }
        if (duration <= 3.5 || segmentCount <= 3) return TemperaParagraphKind.BREATH
        if (punctuationCount >= 2 || segmentCount / max(duration, 1.0) > 2.5) return TemperaParagraphKind.LIFT
        return TemperaParagraphKind.VERSE
    }

    private fun isRenderableSegment(segment: TemperaSegment): Boolean =
        segment.text.trim().isNotEmpty() && segment.graphemes.isNotEmpty()

    /** 单汉字词（上游 `SINGLE_HAN = /^\p{Script=Han}$/u`）。 */
    private fun isSingleHanWord(segment: TemperaSegment): Boolean {
        if (!segment.isWordLike) return false
        val text = segment.text
        if (text.isEmpty()) return false
        val first = text.codePointAt(0)
        if (Character.charCount(first) != text.length) return false
        return Character.UnicodeScript.of(first) == Character.UnicodeScript.HAN
    }

    private fun buildShotChunks(
        lines: List<TemperaCompiledLine>,
        seed: String,
        paragraphIndex: Int,
        wholeLineLyrics: Boolean,
    ): List<ShotChunk> {
        val chunks = ArrayList<ShotChunk>()
        lines.forEach { line ->
            val usable = line.segments.mapIndexedNotNull { index, segment ->
                if (isRenderableSegment(segment)) index to segment else null
            }
            if (usable.isEmpty()) return@forEach

            if (wholeLineLyrics) {
                val first = usable.first()
                val last = usable.last()
                chunks += ShotChunk(
                    lineIndex = line.sourceIndex,
                    segmentStart = first.first,
                    segmentEnd = last.first + 1,
                    startTime = first.second.startTime,
                    endTime = max(last.second.endTime, first.second.startTime + 0.2),
                    lyricEndTime = max(last.second.endTime, first.second.startTime + 0.2),
                )
                return@forEach
            }

            var segmentStart = usable.first().first
            var startTime = usable.first().second.startTime
            var words = 0
            usable.forEachIndexed { order, (segmentIndex, segment) ->
                words += 1
                val chunkSeed = TemperaRandom.hash("$seed:$paragraphIndex:${line.sourceIndex}:${chunks.size}")
                val target = 2 + kotlin.math.floor(TemperaRandom.hash01(chunkSeed, 1, 179) * 3).toInt()
                val spent = segment.endTime - startTime
                val isLast = order == usable.size - 1
                if (!isLast && words < target && spent < 2.2) return@forEachIndexed

                val next = usable.getOrNull(order + 1)
                if (!isLast && spent < SINGLE_HAN_GLUE_MAX_SECONDS && next != null &&
                    isSingleHanWord(segment) && isSingleHanWord(next.second) &&
                    next.second.startOffset == segment.endOffset
                ) {
                    return@forEachIndexed
                }

                chunks += ShotChunk(
                    lineIndex = line.sourceIndex,
                    segmentStart = segmentStart,
                    segmentEnd = segmentIndex + 1,
                    startTime = startTime,
                    endTime = max(segment.endTime, startTime + 0.2),
                    lyricEndTime = max(segment.endTime, startTime + 0.2),
                )
                if (next != null) {
                    segmentStart = next.first
                    startTime = next.second.startTime
                    words = 0
                }
            }
        }
        // 平铺时间轴：每个镜头持续到下一个镜头开始；lyricEndTime 保持不平铺。
        return chunks.mapIndexed { index, chunk ->
            chunk.copy(
                endTime = max(chunk.startTime + 0.2, chunks.getOrNull(index + 1)?.startTime ?: chunk.endTime),
            )
        }
    }

    private fun buildCameraKeys(
        kind: TemperaShotKind,
        seed: Long,
        flowAngle: Double,
    ): Pair<TemperaCameraKey, TemperaCameraKey> {
        val jitterX = (TemperaRandom.hash01(seed, 1, 11) - 0.5) * 0.02
        val jitterY = (TemperaRandom.hash01(seed, 2, 23) - 0.5) * 0.02
        val jitterZoom = TemperaRandom.hash01(seed, 3, 37) * 0.025
        val jitterRotation = (TemperaRandom.hash01(seed, 4, 51) - 0.5) * 0.012
        val camera = TemperaProfiles.profile(kind).camera
        val travelX = kotlin.math.cos(flowAngle) * camera.travel
        val travelY = kotlin.math.sin(flowAngle) * camera.travel
        val start = TemperaCameraKey(
            x = -travelX / 2 + jitterX,
            y = -travelY / 2 + jitterY,
            zoom = camera.zoomStart + jitterZoom,
            rotation = jitterRotation,
        )
        val end = TemperaCameraKey(
            x = travelX / 2 + jitterX,
            y = travelY / 2 + jitterY,
            zoom = camera.zoomEnd + jitterZoom,
            rotation = -jitterRotation,
        )
        return start to end
    }

    private fun buildDecorFragments(pool: String, count: Int, seed: Long): List<TemperaDecorFragment> {
        // 上游这里用 `Array.from(pool)`（码点）而不是字素簇，与歌词行时间线的切分规则不同。
        val chars = splitCodePoints(pool).filter { char ->
            // 上游：`char.trim().length > 0 && !PUNCTUATION_ONLY.test(char)`；空白本身也在 PUNCTUATION_ONLY 集合内。
            !isPunctuationOnly(char)
        }
        if (chars.isEmpty() || count <= 0) return emptyList()
        return List(count) { index ->
            val charIndex = (kotlin.math.floor(TemperaRandom.hash01(seed, index, 13) * chars.size).toInt()) % chars.size
            val onLeft = TemperaRandom.hash01(seed, index, 29) > 0.5
            val edge = 0.03 + TemperaRandom.hash01(seed, index, 41) * 0.13
            TemperaDecorFragment(
                char = chars[charIndex],
                x = if (onLeft) edge else 1 - edge,
                y = 0.08 + TemperaRandom.hash01(seed, index, 53) * 0.84,
                rotation = (TemperaRandom.hash01(seed, index, 67) - 0.5) * 0.5,
                scale = 0.26 + TemperaRandom.hash01(seed, index, 71) * 0.2,
            )
        }
    }

    private fun buildDecorWatermark(
        pool: List<String>,
        seed: Long,
        allowed: Boolean,
    ): TemperaDecorWatermark? {
        val words = pool.map { it.trim() }.filter { it.isNotEmpty() && it.length <= 12 }
        if (!allowed || words.isEmpty() || TemperaRandom.hash01(seed, 4, 107) > 0.62) return null
        val wordIndex = (kotlin.math.floor(TemperaRandom.hash01(seed, 5, 109) * words.size).toInt()) % words.size
        return TemperaDecorWatermark(
            text = words[wordIndex],
            x = 0.28 + TemperaRandom.hash01(seed, 6, 113) * 0.44,
            y = 0.26 + TemperaRandom.hash01(seed, 7, 127) * 0.48,
            rotation = (TemperaRandom.hash01(seed, 8, 131) - 0.5) * 0.5,
            scale = 2.6 + TemperaRandom.hash01(seed, 9, 137) * 1.9,
        )
    }

    private fun buildDecorSpec(
        paragraphKind: TemperaParagraphKind,
        shotKind: TemperaShotKind,
        seedKey: String,
        fragmentPool: String,
        watermarkPool: List<String>,
        previousMotif: TemperaDecorMotif?,
    ): TemperaDecorSpec {
        val seed = TemperaRandom.hash(seedKey)
        val motif = TemperaRandom.chooseWithoutRepeat(TemperaDecorMotif.ALL, seedKey, previousMotif)
        val profile = TemperaProfiles.profile(shotKind)
        val sparse = profile.mood == TemperaMood.QUIET ||
            paragraphKind == TemperaParagraphKind.BREAK ||
            paragraphKind == TemperaParagraphKind.OUTRO
        return TemperaDecorSpec(
            motif = motif,
            // 只取浅对角；过陡的排线在后处理颗粒落下后看起来像噪点。
            hatchAngle = (TemperaRandom.hash01(seed, 1, 83) - 0.5) * (Math.PI / 2),
            crossCount = 1 + kotlin.math.floor(TemperaRandom.hash01(seed, 2, 89) * 3).toInt(),
            scribbleSeed = TemperaRandom.mix(seed, 97),
            fragments = if (sparse) {
                buildDecorFragments(
                    fragmentPool,
                    3 + kotlin.math.floor(TemperaRandom.hash01(seed, 3, 101) * 3).toInt(),
                    seed,
                )
            } else {
                emptyList()
            },
            watermark = buildDecorWatermark(watermarkPool, seed, profile.mood != TemperaMood.LOUD),
        )
    }

    private fun resolveFlowAngle(previous: Double?, seed: Long): Double {
        if (previous == null) {
            val sign = if (TemperaRandom.hash01(seed, 6, 71) > 0.5) 1.0 else -1.0
            return sign * Math.PI / 2 + (TemperaRandom.hash01(seed, 8, 79) - 0.5) * 0.4
        }
        val axis = (if (kotlin.math.sin(previous) >= 0) 1.0 else -1.0) * Math.PI / 2
        return previous + (axis - previous) * 0.3 + (TemperaRandom.hash01(seed, 7, 73) - 0.5) * 0.5
    }

    private fun buildShots(
        lines: List<TemperaCompiledLine>,
        songLines: List<TemperaCompiledLine>,
        kind: TemperaParagraphKind,
        paragraphIndex: Int,
        seed: String,
        previousKind: TemperaShotKind?,
        previousMotif: TemperaDecorMotif?,
        previousFlow: Double?,
        wholeLineLyrics: Boolean,
    ): List<TemperaShot> {
        var lastKind = previousKind
        var lastMotif = previousMotif
        var lastFlow = previousFlow
        val paragraphEnd = lines.lastOrNull()?.renderEndTime ?: 0.0
        val chunks = buildShotChunks(lines, seed, paragraphIndex, wholeLineLyrics)
        val byIndex = lines.associateBy { it.sourceIndex }

        return chunks.mapIndexed { shotIndex, chunk ->
            val line = byIndex[chunk.lineIndex]
            val sliceSegments = line?.segments?.let { segments ->
                if (chunk.segmentStart in 0..segments.size && chunk.segmentEnd in chunk.segmentStart..segments.size) {
                    segments.subList(chunk.segmentStart, chunk.segmentEnd)
                } else {
                    emptyList()
                }
            } ?: emptyList()
            val sliceText = sliceSegments.joinToString("") { it.text }
            val wordCount = sliceSegments.count { it.isWordLike }
            val sparse = kind == TemperaParagraphKind.BREATH ||
                (kind != TemperaParagraphKind.CHORUS && wordCount <= 2)
            val moods = when {
                sparse -> listOf(TemperaMood.QUIET)
                kind == TemperaParagraphKind.CHORUS -> listOf(TemperaMood.NEUTRAL, TemperaMood.LOUD)
                else -> listOf(TemperaMood.QUIET, TemperaMood.NEUTRAL, TemperaMood.LOUD)
            }
            val shotKind = TemperaRandom.chooseWithoutRepeat(
                TemperaProfiles.candidates(moods),
                "$seed:$paragraphIndex:$shotIndex:$sliceText",
                lastKind,
            )
            lastKind = shotKind

            val cameraSeed = TemperaRandom.hash("$seed:$paragraphIndex:$shotIndex:camera")
            val flowAngle = resolveFlowAngle(lastFlow, cameraSeed)
            lastFlow = flowAngle
            val (cameraStart, cameraEnd) = buildCameraKeys(shotKind, cameraSeed, flowAngle)

            val outsideSlice = lines.flatMap { item ->
                if (item.sourceIndex == chunk.lineIndex) {
                    item.segments.filterIndexed { index, _ ->
                        index < chunk.segmentStart || index >= chunk.segmentEnd
                    }
                } else {
                    item.segments
                }
            }
            val decorPool = if (outsideSlice.isNotEmpty()) {
                outsideSlice
            } else {
                songLines.flatMap { item ->
                    if (item.sourceIndex == chunk.lineIndex) emptyList() else item.segments
                }
            }
            val fragmentPool = decorPool.joinToString("") { it.text }
            val watermarkPool = decorPool.filter { it.isWordLike }.map { it.text }
            val decor = buildDecorSpec(
                kind,
                shotKind,
                "$seed:$paragraphIndex:$shotIndex:decor",
                fragmentPool,
                watermarkPool,
                lastMotif,
            )
            lastMotif = decor.motif

            TemperaShot(
                id = "p$paragraphIndex-s$shotIndex",
                kind = shotKind,
                startTime = chunk.startTime,
                // 收尾镜头持续到段落自己的渲染尾巴结束。
                endTime = if (shotIndex == chunks.size - 1) max(chunk.endTime, paragraphEnd) else chunk.endTime,
                lyricEndTime = chunk.lyricEndTime,
                slices = listOf(
                    TemperaShotSlice(
                        lineIndex = chunk.lineIndex,
                        segmentStart = chunk.segmentStart,
                        segmentEnd = chunk.segmentEnd,
                    ),
                ),
                isBridge = false,
                camera = cameraStart,
                cameraEnd = cameraEnd,
                flowAngle = flowAngle,
                decor = decor,
            )
        }
    }

    private fun buildBridgeShots(
        paragraphKind: TemperaParagraphKind,
        paragraphIndex: Int,
        seed: String,
        fragmentPool: String,
        gapStart: Double,
        gapEnd: Double,
        previousKind: TemperaShotKind?,
        previousMotif: TemperaDecorMotif?,
        previousFlow: Double?,
    ): List<TemperaShot> {
        val gap = gapEnd - gapStart
        if (gap < BRIDGE_MIN_GAP) return emptyList()
        val count = min(3, max(1, ceil(gap / BRIDGE_MAX_LENGTH).toInt()))
        val step = gap / count
        var lastKind = previousKind
        var lastMotif = previousMotif
        var lastFlow = previousFlow

        return List(count) { index ->
            val shotKind = TemperaRandom.chooseWithoutRepeat(
                TemperaProfiles.candidates(listOf(TemperaMood.QUIET, TemperaMood.NEUTRAL)),
                "$seed:$paragraphIndex:bridge$index",
                lastKind,
            )
            lastKind = shotKind
            val cameraSeed = TemperaRandom.hash("$seed:$paragraphIndex:bridge$index:camera")
            val flowAngle = resolveFlowAngle(lastFlow, cameraSeed)
            lastFlow = flowAngle
            val (cameraStart, cameraEnd) = buildCameraKeys(shotKind, cameraSeed, flowAngle)
            val decor = buildDecorSpec(
                paragraphKind,
                shotKind,
                "$seed:$paragraphIndex:bridge$index:decor",
                fragmentPool,
                emptyList(),
                lastMotif,
            )
            lastMotif = decor.motif
            TemperaShot(
                id = "p$paragraphIndex-b$index",
                kind = shotKind,
                startTime = gapStart + step * index,
                endTime = gapStart + step * (index + 1),
                // 桥接镜头没有歌词，图形节奏铺满整个间奏。
                lyricEndTime = gapStart + step * (index + 1),
                slices = emptyList(),
                isBridge = true,
                camera = cameraStart,
                cameraEnd = cameraEnd,
                flowAngle = flowAngle,
                decor = decor,
            )
        }
    }

    /** `compileTemperaProgram(lines, seed, { wholeLineLyrics })`。 */
    fun compileLines(
        lines: List<TemperaSourceLine>,
        seed: String = "tempera",
        wholeLineLyrics: Boolean = false,
    ): TemperaProgram {
        val compiled = lines.mapIndexed { sourceIndex, line ->
            val nextStart = lines.getOrNull(sourceIndex + 1)?.startTime ?: Double.POSITIVE_INFINITY
            // 视觉尾巴可以超出署名的行尾，但绝不越进下一行。
            val renderEndTime = max(
                line.startTime,
                min(lineRenderEndTime(line), nextStart),
            )
            TemperaCompiledLine(
                sourceIndex = sourceIndex,
                line = line,
                renderEndTime = renderEndTime,
                segments = buildTemperaSegments(line),
            )
        }
        val paragraphGapThreshold = resolveParagraphGapThreshold(lines)
        val drafts = ArrayList<ParagraphDraft>()
        var current = ParagraphDraft(emptyList(), TemperaParagraphBoundary.SONG_START)

        compiled.forEachIndexed { index, line ->
            val previous = compiled.getOrNull(index - 1)
            val gap = if (previous != null) line.line.startTime - previous.renderEndTime else 0.0
            val boundary = when {
                previous != null && metadataChanged(previous.line, line.line) -> TemperaParagraphBoundary.METADATA
                previous != null && gap >= paragraphGapThreshold -> TemperaParagraphBoundary.TIME_GAP
                else -> null
            }
            if (boundary != null && current.lines.isNotEmpty()) {
                drafts += splitOversizedDraft(current)
                current = ParagraphDraft(emptyList(), boundary)
            }
            current = current.copy(lines = current.lines + line)
        }
        if (current.lines.isNotEmpty()) drafts += splitOversizedDraft(current)

        val resolvedSeed = seed
        var previousShot: TemperaShotKind? = null
        var previousMotif: TemperaDecorMotif? = null
        var previousFlow: Double? = null
        var previousTransition: TemperaTransitionKind? = null
        val paragraphs = drafts.mapIndexed { index, draft ->
            val kind = classifyParagraph(draft.lines, index, drafts.size)
            val lyricShots = buildShots(
                draft.lines,
                compiled,
                kind,
                index,
                resolvedSeed,
                previousShot,
                previousMotif,
                previousFlow,
                wholeLineLyrics,
            )
            previousShot = lyricShots.lastOrNull()?.kind ?: previousShot
            previousMotif = lyricShots.lastOrNull()?.decor?.motif ?: previousMotif
            previousFlow = lyricShots.lastOrNull()?.flowAngle ?: previousFlow
            val next = drafts.getOrNull(index + 1)
            val endTime = draft.lines.last().renderEndTime
            val gap = if (next != null) next.lines.first().line.startTime - endTime else 0.0
            val bridgeShots = if (next != null) {
                buildBridgeShots(
                    kind,
                    index,
                    resolvedSeed,
                    draft.lines.joinToString("") { it.line.fullText },
                    endTime,
                    next.lines.first().line.startTime,
                    previousShot,
                    previousMotif,
                    previousFlow,
                )
            } else {
                emptyList()
            }
            val shots = lyricShots + bridgeShots
            previousShot = shots.lastOrNull()?.kind ?: previousShot
            previousMotif = shots.lastOrNull()?.decor?.motif ?: previousMotif
            previousFlow = shots.lastOrNull()?.flowAngle ?: previousFlow
            val transitionKind = if (next != null) {
                TemperaRandom.chooseWithoutRepeat(
                    TemperaTransitionKind.ALL,
                    "$resolvedSeed:$index:transition",
                    previousTransition,
                )
            } else {
                null
            }
            if (transitionKind != null) previousTransition = transitionKind
            // 足够长让图形接住切点，但最多吃掉出镜段落尾巴 ~0.3s。
            val transitionDuration = if (next != null) {
                min(1.0, max(0.35, max(gap, 0.0) + 0.3))
            } else {
                0.0
            }
            val transitionEndTime = next?.lines?.first()?.line?.startTime ?: endTime
            TemperaParagraph(
                id = "tempera-p$index",
                kind = kind,
                boundary = draft.boundary,
                startTime = draft.lines.first().line.startTime,
                endTime = endTime,
                lines = draft.lines,
                shots = shots,
                transitionOut = if (transitionKind != null) {
                    TemperaTransition(
                        kind = transitionKind,
                        startTime = max(draft.lines.first().line.startTime, transitionEndTime - transitionDuration),
                        endTime = transitionEndTime,
                    )
                } else {
                    null
                },
            )
        }

        // 下一段的开场构图在上一段转场期间就开始搭建：只把镜头的时钟提前，字素时间不动。
        val adjusted = paragraphs.mapIndexed { index, paragraph ->
            val incoming = paragraph.shots.firstOrNull()
            val transition = paragraphs.getOrNull(index - 1)?.transitionOut
            if (incoming == null || transition == null || transition.kind == TemperaTransitionKind.BLOCK_WIPE) {
                paragraph
            } else {
                val newStart = min(
                    incoming.startTime,
                    max(transition.startTime, paragraphs[index - 1].endTime),
                )
                if (newStart == incoming.startTime) {
                    paragraph
                } else {
                    paragraph.copy(
                        shots = listOf(incoming.copy(startTime = newStart)) + paragraph.shots.drop(1),
                    )
                }
            }
        }

        return TemperaProgram(
            version = 1,
            seed = resolvedSeed,
            paragraphGapThreshold = paragraphGapThreshold,
            paragraphs = adjusted,
        )
    }

    /** 倒序找最后一个 `startTime <= time` 的段落；早于第一段时返回 0。 */
    fun findParagraphIndexAtTime(program: TemperaProgram, time: Double): Int {
        for (index in program.paragraphs.indices.reversed()) {
            if (time >= program.paragraphs[index].startTime) return index
        }
        return 0
    }
}
