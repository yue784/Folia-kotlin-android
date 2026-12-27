package dev.folia.domain.lyrics

import java.util.Base64
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * 本地/在线歌词的文本解析。逐条照搬上游 `parserCore.ts`：
 * `parseLRC` / `parseEnhancedLRC` / `parseVTT` / `parseQRC` / `parseYRC` / `parseKRC`，
 * 以及它们共用的 `parseTimedTextEntries` / `findTranslationsForSortedStartTimes`。
 *
 * 与上游的差异只有时间单位：上游内部用秒（Float），这里用毫秒（Long），换算在
 * `timestampToMs` 一处完成。KRC 内嵌的 `[language:...]` 容器（罗马音 type 0 / 翻译 type 1）
 * 由 [MiniJson] 解析，外部翻译/罗马音仍可叠加。
 */
object LyricParsers {

    // ---- 上游正则（逐字照抄）----
    private val GLOBAL_LRC_TIME_REGEX = Regex("\\[(\\d{2,3}):(\\d{2})[.:](\\d{2,3})]")
    private val GLOBAL_ANGLE_TIME_REGEX = Regex("<(\\d{2,3}):(\\d{2})[.:](\\d{2,3})>")
    private val LRC_LINE_TIME_REGEX = Regex("^\\[(\\d{2,3}):(\\d{2})[.:](\\d{2,3})]")
    private val LEADING_LRC_TAGS_REGEX = Regex("^((?:\\[(?:\\d{2,3}):(?:\\d{2})[.:](?:\\d{2,3})])+)(.*)$")
    private val LRC_METADATA_REGEX = Regex("^\\[(ti|ar):([^\\]]*)]$", RegexOption.IGNORE_CASE)
    private val QRC_LINE_REGEX = Regex("^\\[(\\d+),(\\d+)](.*)")
    private val YRC_WORD_REGEX = Regex("\\((\\d+),(\\d+),(\\d+)\\)([^(]*)")
    private val QRC_TAG_REGEX = Regex("\\((\\d+),(\\d+)(?:,\\d+)?\\)")
    private val KRC_WORD_REGEX = Regex("<(\\d+),(\\d+)(?:,\\d+)?>([^<]*)")
    private val VTT_TIMING_LINE_REGEX =
        Regex("^((?:\\d{2}:)?\\d{2}:\\d{2}\\.\\d{3})\\s*-->\\s*((?:\\d{2}:)?\\d{2}:\\d{2}\\.\\d{3})(?:\\s+.*)?$")

    private const val ALTERNATE_TRACK_MATCH_WINDOW_MS = 1_000L

    // 上游 `normalizeLrcLineHeads`：只把「行首」的时间戳归一成标准 `[mm:ss.xx]`，
    // 双括号 `[[mm:ss.xx]]` 拆成单括号、整秒 `[mm:ss]` 补 `.00`；正文里的时钟不当作词时间戳。
    private val DOUBLE_BRACKET_LINE_HEAD_REGEX =
        Regex("^[ \\t]*\\[\\[(\\d{2,3}:\\d{2}(?:[.:]\\d{2,3})?)]](?!])", RegexOption.MULTILINE)
    private val WHOLE_SECOND_LINE_HEAD_REGEX =
        Regex("^[ \\t]*\\[(\\d{2,3}:\\d{2})](?!])", RegexOption.MULTILINE)

    /** 归一 LRC 每行行首的时间戳（上游 `lrcTimestamp.ts` 的 `normalizeLrcLineHeads`）。 */
    fun normalizeLrcLineHeads(text: String): String {
        val single = DOUBLE_BRACKET_LINE_HEAD_REGEX.replace(text) { match -> "[${match.groupValues[1]}]" }
        return WHOLE_SECOND_LINE_HEAD_REGEX.replace(single) { match -> "[${match.groupValues[1]}.00]" }
    }

    private data class TimedEntry(val startMs: Long, val endMs: Long?, val text: String)
    private data class DraftWord(val text: String, val startMs: Long, val endMs: Long?)
    private data class DraftLine(
        val words: List<DraftWord>,
        val startMs: Long,
        val endMs: Long?,
        val text: String,
    )
    private data class TimestampMarker(val timeMs: Long, val index: Int, val endIndex: Int)

    // ---- 入口 ----

    /** 按 [format] 分派解析；[translation] / [romanization] 为对应的 `.t.lrc` 内容。 */
    fun parse(
        content: String,
        format: LyricFormat,
        translation: String = "",
        romanization: String = "",
    ): ParsedLyrics = when (format) {
        LyricFormat.LRC -> parseLrc(content, translation, romanization)
        LyricFormat.ENHANCED_LRC -> parseEnhancedLrc(content, translation, romanization)
        LyricFormat.VTT -> parseVtt(content, translation, romanization)
        LyricFormat.QRC -> parseQrc(content, translation, romanization)
        LyricFormat.YRC -> parseYrc(content, translation, romanization)
        LyricFormat.KRC -> parseKrc(content, translation, romanization)
        LyricFormat.TTML -> TtmlLyricParser.parse(content)
    }

    // ---- LRC ----

    fun parseLrc(content: String, translation: String = "", romanization: String = ""): ParsedLyrics {
        val rawEntries = ArrayList<TimedEntry>()
        var isSorted = true
        var lastStart = Long.MIN_VALUE

        content.removePrefix("\uFEFF").split(Regex("\\r?\\n")).forEach { rawLine ->
            val entry = parseSimpleTimedTextEntry(normalizeLrcLineHeads(rawLine))
            if (entry == null || entry.text.isEmpty()) return@forEach
            if (entry.startMs < lastStart) isSorted = false
            lastStart = entry.startMs
            rawEntries.add(entry)
        }

        val sorted = if (isSorted) rawEntries else rawEntries.sortedBy { it.startMs }
        val transEntries = parseTimedTextEntries(translation)
        val romanEntries = parseTimedTextEntries(romanization)
        val translations = findTranslations(sorted.map { it.startMs }, transEntries)
        val romanizations = findTranslations(sorted.map { it.startMs }, romanEntries)

        val lines = sorted.mapIndexed { index, current ->
            val next = sorted.getOrNull(index + 1)
            val endMs = LyricTiming.estimateLrcLineEndMs(current.text, current.startMs, next?.startMs)
            ParsedLyricLine(
                startMs = current.startMs,
                endMs = endMs,
                text = current.text,
                translation = translations[index],
                romanization = romanizations[index],
                words = LyricTiming.buildTimedWords(current.text, current.startMs, endMs),
            )
        }
        return ParsedLyrics(lines = lines, isWordByWord = false)
    }

    private fun parseSimpleTimedTextEntry(line: String): TimedEntry? {
        val match = LEADING_LRC_TAGS_REGEX.matchEntire(line) ?: return null
        val firstTag = LRC_LINE_TIME_REGEX.find(match.groupValues[1]) ?: return null
        val text = match.groupValues[2].trim()
        if (text.isEmpty()) return null
        val g = firstTag.groupValues
        return TimedEntry(timestampToMs(g[1], g[2], g[3]), null, text)
    }

    // ---- 增强 LRC ----

    fun parseEnhancedLrc(content: String, translation: String = "", romanization: String = ""): ParsedLyrics {
        val drafts = ArrayList<DraftLine>()
        val transEntries = parseTimedTextEntries(translation)
        val romanEntries = parseTimedTextEntries(romanization)
        var isSorted = true
        var lastStart = Long.MIN_VALUE

        content.removePrefix("\uFEFF").split(Regex("\\r?\\n")).forEach { rawLine ->
            val line = normalizeLrcLineHeads(rawLine.trim())
            if (line.isEmpty()) return@forEach
            if (parseMetadataLine(line)) return@forEach

            val lineTag = LRC_LINE_TIME_REGEX.find(line)
            val body = if (lineTag != null) line.substring(lineTag.range.last + 1) else line

            val angleDraft = maybeBuildPreciseLineDraft(body, GLOBAL_ANGLE_TIME_REGEX, body.contains('<'))
            if (angleDraft != null) {
                if (angleDraft.startMs < lastStart) isSorted = false
                lastStart = angleDraft.startMs
                drafts.add(angleDraft)
                return@forEach
            }

            val bracketDraft = maybeBuildPreciseLineDraft(line, GLOBAL_LRC_TIME_REGEX, line.indexOf('[', 1) != -1)
            if (bracketDraft != null) {
                if (bracketDraft.startMs < lastStart) isSorted = false
                lastStart = bracketDraft.startMs
                drafts.add(bracketDraft)
                return@forEach
            }

            val simple = parseSimpleTimedTextEntry(line)
            if (simple != null) {
                if (simple.startMs < lastStart) isSorted = false
                lastStart = simple.startMs
                drafts.add(DraftLine(emptyList(), simple.startMs, null, simple.text))
            }
        }

        val sorted = if (isSorted) drafts else drafts.sortedBy { it.startMs }
        val translations = findTranslations(sorted.map { it.startMs }, transEntries)
        val romanizations = findTranslations(sorted.map { it.startMs }, romanEntries)

        val lines = sorted.mapIndexed { index, draft ->
            var lineEnd = max(draft.endMs ?: sorted.getOrNull(index + 1)?.startMs ?: (draft.startMs + 5_000), draft.startMs + 1)
            val words = if (draft.words.isNotEmpty()) {
                draft.words.mapIndexed { wi, word ->
                    val nextWordStart = draft.words.getOrNull(wi + 1)?.startMs
                    val fallbackEnd = nextWordStart ?: lineEnd
                    val end = max(word.endMs ?: fallbackEnd, word.startMs + 1)
                    ParsedLyricWord(word.text, word.startMs, end)
                }
            } else {
                LyricTiming.buildTimedWords(draft.text, draft.startMs, lineEnd)
            }
            if (words.isNotEmpty()) lineEnd = max(lineEnd, words.last().endMs)
            ParsedLyricLine(
                startMs = draft.startMs,
                endMs = lineEnd,
                text = draft.text,
                translation = translations[index],
                romanization = romanizations[index],
                words = words,
            )
        }
        return ParsedLyrics(lines = lines, isWordByWord = sorted.any { it.words.isNotEmpty() })
    }

    // ---- VTT ----

    fun parseVtt(content: String, translation: String = "", romanization: String = ""): ParsedLyrics {
        val entries = parseVttEntries(content)
        val transEntries = parseVttEntries(translation)
        val romanEntries = parseVttEntries(romanization)
        val translations = findTranslations(entries.map { it.startMs }, transEntries)
        val romanizations = findTranslations(entries.map { it.startMs }, romanEntries)

        val lines = entries.mapIndexed { index, current ->
            val next = entries.getOrNull(index + 1)
            val fallbackEnd = next?.startMs ?: (current.startMs + 5_000)
            val endMs = max(current.endMs ?: fallbackEnd, current.startMs + 100)
            ParsedLyricLine(
                startMs = current.startMs,
                endMs = endMs,
                text = current.text,
                translation = translations[index],
                romanization = romanizations[index],
                words = LyricTiming.buildTimedWords(current.text, current.startMs, endMs),
            )
        }
        return ParsedLyrics(lines = lines, isWordByWord = false)
    }

    private fun parseVttEntries(vtt: String): List<TimedEntry> {
        val normalized = vtt.removePrefix("\uFEFF").replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return emptyList()

        val blocks = normalized.split(Regex("\\n{2,}"))
        val entries = ArrayList<TimedEntry>()

        blocks.forEach { block ->
            val lines = block.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty() || lines[0] == "WEBVTT" || lines[0].startsWith("NOTE") ||
                lines[0] == "STYLE" || lines[0] == "REGION"
            ) {
                return@forEach
            }
            val timingIndex = lines.indexOfFirst { VTT_TIMING_LINE_REGEX.matches(it) }
            if (timingIndex == -1) return@forEach
            val timing = VTT_TIMING_LINE_REGEX.matchEntire(lines[timingIndex]) ?: return@forEach
            val text = stripVttCueText(lines.drop(timingIndex + 1).joinToString(" "))
            if (text.isEmpty()) return@forEach
            entries.add(
                TimedEntry(
                    startMs = parseVttTimestamp(timing.groupValues[1]),
                    endMs = parseVttTimestamp(timing.groupValues[2]),
                    text = text,
                ),
            )
        }

        return entries.sortedBy { it.startMs }
    }

    private fun parseVttTimestamp(value: String): Long {
        val parts = value.trim().split(":")
        var hours = 0
        var minutes = 0
        var seconds = 0.0
        when (parts.size) {
            3 -> { hours = parts[0].toInt(); minutes = parts[1].toInt(); seconds = parts[2].toDouble() }
            2 -> { minutes = parts[0].toInt(); seconds = parts[1].toDouble() }
            else -> seconds = parts.getOrElse(0) { "0" }.toDouble()
        }
        return ((hours * 3600 + minutes * 60 + seconds) * 1000).roundToLong()
    }

    private fun stripVttCueText(text: String): String = text
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("\\s+"), " ")
        .trim()

    // ---- QRC ----

    fun parseQrc(content: String, translation: String = "", romanization: String = ""): ParsedLyrics {
        val transEntries = parseQrcTrackEntries(translation)
        val romanEntries = parseQrcTrackEntries(romanization)
        val raw = ArrayList<ParsedLyricLine>()
        var isSorted = true
        var lastStart = Long.MIN_VALUE

        content.removePrefix("\uFEFF").split(Regex("\\r?\\n")).forEach { rawLine ->
            val lineMatch = QRC_LINE_REGEX.matchEntire(rawLine) ?: return@forEach
            val lineStartMs = lineMatch.groupValues[1].toLong()
            val lineDurationMs = lineMatch.groupValues[2].toLong()
            val rest = lineMatch.groupValues[3]
            val lineEndMs = lineStartMs + lineDurationMs

            val tags = ArrayList<Pair<Long, Long>>() // start, duration
            val tagRanges = ArrayList<IntRange>()
            QRC_TAG_REGEX.findAll(rest).forEach { m ->
                tags.add(m.groupValues[1].toLong() to m.groupValues[2].toLong())
                tagRanges.add(m.range)
            }
            if (tags.isEmpty()) return@forEach

            // textChunks: 标签之间的文本（首尾 + 每个标签前段）
            val chunks = ArrayList<String>()
            var cursor = 0
            tagRanges.forEach { range ->
                chunks.add(rest.substring(cursor, range.first))
                cursor = range.last + 1
            }
            chunks.add(rest.substring(cursor))

            val prefersLeading = chunks.first().trim().isNotEmpty() && chunks.last().trim().isEmpty()
            val prefersTrailing = chunks.first().trim().isEmpty() && chunks.last().trim().isNotEmpty()

            val words = ArrayList<ParsedLyricWord>()
            var fullText = ""
            tags.forEachIndexed { index, (tagStart, tagDuration) ->
                val leading = chunks.getOrNull(index) ?: ""
                val trailing = chunks.getOrNull(index + 1) ?: ""
                val text = when {
                    prefersLeading -> leading
                    prefersTrailing -> trailing
                    trailing.trim().isNotEmpty() && leading.trim().isEmpty() -> trailing
                    leading.trim().isNotEmpty() && trailing.trim().isEmpty() -> leading
                    else -> if (trailing.length >= leading.length) trailing else leading
                }
                if (text.isEmpty()) return@forEach
                words.add(ParsedLyricWord(text, tagStart, tagStart + tagDuration))
                fullText += text
            }

            if (words.isNotEmpty()) {
                if (lineStartMs < lastStart) isSorted = false
                lastStart = lineStartMs
                raw.add(ParsedLyricLine(lineStartMs, lineEndMs, fullText, words = words))
            }
        }

        val sorted = if (isSorted) raw else raw.sortedBy { it.startMs }
        val translations = findTranslations(sorted.map { it.startMs }, transEntries)
        val romanizations = findTranslations(sorted.map { it.startMs }, romanEntries)
        val lines = sorted.mapIndexed { i, line ->
            line.copy(translation = translations[i], romanization = romanizations[i])
        }
        return ParsedLyrics(lines = lines, isWordByWord = true)
    }

    private fun parseQrcTrackEntries(track: String): List<TimedEntry> {
        if (track.trim().isEmpty()) return emptyList()
        val qrcLines = parseQrc(track).lines
        if (qrcLines.isNotEmpty()) {
            return qrcLines.map { TimedEntry(it.startMs, null, it.text) }
        }
        return parseTimedTextEntries(track)
    }

    // ---- YRC ----

    fun parseYrc(content: String, translation: String = "", romanization: String = ""): ParsedLyrics {
        val transEntries = parseTimedTextEntries(translation)
        val romanEntries = parseTimedTextEntries(romanization)
        val raw = ArrayList<ParsedLyricLine>()
        var isSorted = true
        var lastStart = Long.MIN_VALUE

        content.removePrefix("\uFEFF").split(Regex("\\r?\\n")).forEach { rawLine ->
            val lineMatch = QRC_LINE_REGEX.matchEntire(rawLine) ?: return@forEach
            val lineStartMs = lineMatch.groupValues[1].toLong()
            val lineDurationMs = lineMatch.groupValues[2].toLong()
            val rest = lineMatch.groupValues[3]
            val lineEndMs = lineStartMs + lineDurationMs

            val words = ArrayList<ParsedLyricWord>()
            var fullText = ""
            YRC_WORD_REGEX.findAll(rest).forEach { m ->
                val wordStartMs = m.groupValues[1].toLong()
                val wordDurationMs = m.groupValues[2].toLong()
                val text = m.groupValues[4]
                words.add(ParsedLyricWord(text, wordStartMs, wordStartMs + wordDurationMs))
                fullText += text
            }

            if (words.isNotEmpty()) {
                if (lineStartMs < lastStart) isSorted = false
                lastStart = lineStartMs
                raw.add(ParsedLyricLine(lineStartMs, lineEndMs, fullText, words = words))
            }
        }

        val sorted = if (isSorted) raw else raw.sortedBy { it.startMs }
        val translations = findTranslations(sorted.map { it.startMs }, transEntries)
        val romanizations = findTranslations(sorted.map { it.startMs }, romanEntries)
        val lines = sorted.mapIndexed { i, line ->
            line.copy(translation = translations[i], romanization = romanizations[i])
        }
        return ParsedLyrics(lines = lines, isWordByWord = true)
    }

    // ---- KRC ----

    /**
     * Kugou KRC：与 QRC/YRC 同构，逐字标签是 `<相对毫秒,时长,?>`，且**相对行起点**。
     *
     * 内嵌 `[language:base64-json]` 容器：`content[].type == 0` 是罗马音、`type == 1` 是翻译，
     * `lyricContent` 按行下标给出（元素是字符串或字符串数组，数组按字拼接）。内嵌缺失时
     * 再用外部 `.t.lrc` 按时间配对。
     */
    fun parseKrc(content: String, translation: String = "", romanization: String = ""): ParsedLyrics {
        val transEntries = parseTimedTextEntries(translation)
        val romanEntries = parseTimedTextEntries(romanization)
        val embedded = parseKrcLanguageTag(content)
        val raw = ArrayList<ParsedLyricLine>()
        var isSorted = true
        var lastStart = Long.MIN_VALUE

        content.removePrefix("\uFEFF").split(Regex("\\r?\\n")).forEach { rawLine ->
            val lineMatch = QRC_LINE_REGEX.matchEntire(rawLine) ?: return@forEach
            val lineStartMs = lineMatch.groupValues[1].toLong()
            val lineDurationMs = lineMatch.groupValues[2].toLong()
            val rest = lineMatch.groupValues[3]
            val lineEndMs = lineStartMs + lineDurationMs

            val words = ArrayList<ParsedLyricWord>()
            var fullText = ""
            KRC_WORD_REGEX.findAll(rest).forEach { m ->
                val offsetMs = m.groupValues[1].toLong()
                val wordDurationMs = m.groupValues[2].toLong()
                val text = m.groupValues[3]
                val wordStartMs = lineStartMs + offsetMs
                words.add(ParsedLyricWord(text, wordStartMs, wordStartMs + wordDurationMs))
                fullText += text
            }

            val trimmed = rest.trim()
            if (words.isEmpty() && trimmed.isNotEmpty() && !trimmed.startsWith("[") && !trimmed.startsWith("<")) {
                words.addAll(LyricTiming.buildTimedWords(trimmed, lineStartMs, lineEndMs))
                fullText = trimmed
            }

            if (words.isNotEmpty()) {
                if (lineStartMs < lastStart) isSorted = false
                lastStart = lineStartMs
                raw.add(ParsedLyricLine(lineStartMs, lineEndMs, fullText, words = words))
            }
        }

        val sorted = if (isSorted) raw else raw.sortedBy { it.startMs }
        val translations = findTranslations(sorted.map { it.startMs }, transEntries)
        val romanizations = findTranslations(sorted.map { it.startMs }, romanEntries)
        val lines = sorted.mapIndexed { i, line ->
            line.copy(
                translation = embedded.translations.getOrNull(i)?.takeIf { it.isNotBlank() } ?: translations[i],
                romanization = embedded.romanizations.getOrNull(i)?.takeIf { it.isNotBlank() } ?: romanizations[i],
            )
        }
        return ParsedLyrics(lines = lines, isWordByWord = true)
    }

    private data class KrcLanguageTracks(
        val romanizations: List<String> = emptyList(),
        val translations: List<String> = emptyList(),
    )

    private val KRC_LANGUAGE_REGEX = Regex("\\[language:([^\\]]*)]")

    /** 解 `[language:base64-json]`：失败/缺失按空轨处理（与上游一样不阻断主歌词）。 */
    private fun parseKrcLanguageTag(content: String): KrcLanguageTracks {
        val match = KRC_LANGUAGE_REGEX.find(content) ?: return KrcLanguageTracks()
        return runCatching {
            var clean = match.groupValues[1].trim()
            while (clean.length % 4 != 0) clean += "="
            val json = MiniJson.parse(String(Base64.getDecoder().decode(clean), Charsets.UTF_8))
            val root = (json as? Map<*, *>) ?: return KrcLanguageTracks()
            val tracks = root["content"] as? List<*> ?: return KrcLanguageTracks()
            fun track(type: Long): List<String> {
                val entry = tracks.firstOrNull { (it as? Map<*, *>)?.get("type") == type } as? Map<*, *>
                    ?: return emptyList()
                val rows = entry["lyricContent"] as? List<*> ?: return emptyList()
                return rows.map { row ->
                    when (row) {
                        is List<*> -> row.joinToString("") { it?.toString().orEmpty() }.trim()
                        else -> row?.toString().orEmpty().trim()
                    }
                }
            }
            KrcLanguageTracks(romanizations = track(0L), translations = track(1L))
        }.getOrDefault(KrcLanguageTracks())
    }

    // ---- 共用：翻译/注音按时间配对 ----

    /**
     * 照搬 `findTranslationsForSortedStartTimes`：在 ±1s 窗口内按时间差贪心配对，每行每项至多用一次。
     * 时间参数为毫秒；窗口 = 1000ms。
     */
    private fun findTranslations(startTimes: List<Long>, entries: List<TimedEntry>): List<String?> {
        val result = arrayOfNulls<String>(startTimes.size)
        if (startTimes.isEmpty() || entries.isEmpty()) return result.toList()

        data class Candidate(val line: Int, val entry: Int, val diff: Long)
        val candidates = ArrayList<Candidate>()
        startTimes.forEachIndexed { line, start ->
            var e = lowerBoundByStartTime(entries, start - ALTERNATE_TRACK_MATCH_WINDOW_MS)
            while (e < entries.size && entries[e].startMs < start + ALTERNATE_TRACK_MATCH_WINDOW_MS) {
                val diff = abs(entries[e].startMs - start)
                if (diff < ALTERNATE_TRACK_MATCH_WINDOW_MS) {
                    candidates.add(Candidate(line, e, diff))
                }
                e++
            }
        }

        candidates.sortWith(compareBy({ it.diff }, { it.line }, { it.entry }))
        val lineTaken = BooleanArray(startTimes.size)
        val entryTaken = BooleanArray(entries.size)
        candidates.forEach { c ->
            if (lineTaken[c.line] || entryTaken[c.entry]) return@forEach
            lineTaken[c.line] = true
            entryTaken[c.entry] = true
            result[c.line] = entries[c.entry].text
        }
        return result.toList()
    }

    private fun lowerBoundByStartTime(entries: List<TimedEntry>, timeMs: Long): Int {
        var low = 0
        var high = entries.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (entries[mid].startMs < timeMs) low = mid + 1 else high = mid
        }
        return low
    }

    // ---- 共用：时间戳与草稿 ----

    /** `[mm:ss.xx]` / `[mm:ss.xxx]` / `[mm:ss:xx]` → 毫秒。ffraction 按十进制小数（`0.xx` 秒）。 */
    private fun timestampToMs(minute: String, second: String, fraction: String): Long {
        val min = minute.toLong()
        val sec = second.toLong()
        val fracMs = ("0.$fraction").toDouble() * 1000
        return min * 60_000 + sec * 1_000 + fracMs.roundToLong()
    }

    /** 解析作为翻译/注音来源的简单 LRC（容错：带多时间戳的行会拆成多条）。 */
    private fun parseTimedTextEntries(content: String): List<TimedEntry> {
        val entries = ArrayList<TimedEntry>()
        var isSorted = true
        var lastStart = Long.MIN_VALUE

        content.removePrefix("\uFEFF").split(Regex("\\r?\\n")).forEach { rawLine ->
            val line = normalizeLrcLineHeads(rawLine.trim())
            if (line.isEmpty()) return@forEach
            if (parseMetadataLine(line)) return@forEach

            val lineTag = LRC_LINE_TIME_REGEX.find(line)
            val body = if (lineTag != null) line.substring(lineTag.range.last + 1) else line
            val angleDraft = maybeBuildPreciseLineDraft(body, GLOBAL_ANGLE_TIME_REGEX, body.contains('<'))
            val bracketDraft = if (angleDraft != null) null
            else maybeBuildPreciseLineDraft(line, GLOBAL_LRC_TIME_REGEX, line.indexOf('[', 1) != -1)

            val entry = when {
                angleDraft != null -> TimedEntry(angleDraft.startMs, angleDraft.endMs, angleDraft.text)
                bracketDraft != null -> TimedEntry(bracketDraft.startMs, bracketDraft.endMs, bracketDraft.text)
                else -> parseSimpleTimedTextEntry(line)
            }
            if (entry == null || entry.text.isEmpty()) return@forEach
            if (entry.startMs < lastStart) isSorted = false
            lastStart = entry.startMs
            entries.add(entry)
        }

        return if (isSorted) entries else entries.sortedBy { it.startMs }
    }

    private fun parseMetadataLine(line: String): Boolean =
        LRC_METADATA_REGEX.matchEntire(line) != null

    private fun maybeBuildPreciseLineDraft(content: String, pattern: Regex, enabled: Boolean): DraftLine? {
        if (!enabled) return null
        val markers = pattern.findAll(content).map { m ->
            val g = m.groupValues
            TimestampMarker(
                timeMs = timestampToMs(g[1], g[2], g[3]),
                index = m.range.first,
                endIndex = m.range.last + 1,
            )
        }.toList()
        return buildPreciseLineDraft(content, markers)
    }

    private fun buildPreciseLineDraft(content: String, markers: List<TimestampMarker>): DraftLine? {
        if (markers.size < 2) return null
        val words = ArrayList<DraftWord>()
        var fullText = ""

        for (index in 0 until markers.size - 1) {
            val current = markers[index]
            val next = markers[index + 1]
            val segment = content.substring(current.endIndex, next.index).replace("\r", "")
            fullText += segment
            if (segment.trim().isEmpty()) continue
            words.add(DraftWord(segment, current.timeMs, next.timeMs))
        }

        val trailing = content.substring(markers.last().endIndex).replace("\r", "")
        fullText += trailing
        if (trailing.trim().isNotEmpty()) {
            words.add(DraftWord(trailing, markers.last().timeMs, null))
        }

        if (fullText.trim().isEmpty()) return null

        return DraftLine(
            words = words,
            startMs = words.firstOrNull()?.startMs ?: markers.first().timeMs,
            endMs = words.lastOrNull()?.endMs,
            text = fullText,
        )
    }
}
