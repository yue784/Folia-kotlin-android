package dev.folia.domain.lyrics

import kotlin.math.abs
import kotlin.math.max

/**
 * OpenSubsonic `getLyricsBySongId` 结构化歌词（上游 `utils/lyrics/navidromeStructuredLyrics.ts`）。
 *
 * 数据层把 JSON 转成这些毫秒单位的模型，纯逻辑解析收在领域层：
 *  - `cueLine[].cue[]` 逐字时间 → `ParsedLyricWord`，行时间加 `offset`；
 *  - 仅行级同步歌词按 LRC 同款估算行尾并铺逐字（重复时间戳直接拒绝）；
 *  - 行级重复时间内的内嵌翻译/罗马音（`line[index+1]` 同 start）拆出来；
 *  - 集合里 `kind = translation / pronunciation` 轨道按时间配对补到主轨。
 */
data class StructuredLyricLine(
    val startMs: Long? = null,
    val value: String = "",
)

data class StructuredLyricCue(
    val startMs: Long? = null,
    val endMs: Long? = null,
    val value: String = "",
)

data class StructuredLyricCueLine(
    val index: Int,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val value: String = "",
    val agentId: String? = null,
    val cue: List<StructuredLyricCue> = emptyList(),
)

data class StructuredLyricAgent(
    val id: String,
    val role: String? = null,
)

data class StructuredLyric(
    val displayTitle: String? = null,
    val displayArtist: String? = null,
    val kind: String? = null,
    val synced: Boolean = false,
    val offsetMs: Long? = null,
    val line: List<StructuredLyricLine> = emptyList(),
    val cueLine: List<StructuredLyricCueLine> = emptyList(),
    val agents: List<StructuredLyricAgent> = emptyList(),
)

object NavidromeStructuredLyrics {

    private const val ALTERNATE_MATCH_WINDOW_MS = 1_000L

    fun parseCollection(items: List<StructuredLyric>): ParsedLyrics? {
        val main = selectPreferred(items, "main") ?: return null
        val parsed = parse(main) ?: return null
        val startTimes = parsed.lines.map { it.startMs }
        val translationEntries = trackEntries(selectPreferred(items, "translation"))
        val pronunciationEntries = trackEntries(selectPreferred(items, "pronunciation"))
        val translations = align(startTimes, translationEntries)
        val romanizations = align(startTimes, pronunciationEntries)
        val merged = parsed.lines.mapIndexed { index, line ->
            line.copy(
                translation = translations[index] ?: line.translation,
                romanization = romanizations[index] ?: line.romanization,
            )
        }
        return parsed.copy(lines = merged)
    }

    fun parse(lyrics: StructuredLyric): ParsedLyrics? {
        val cueLines = pickMainCueLines(lyrics)
            .filter { cueLine -> cueLine.cue.any { it.startMs != null } }
        if (cueLines.isEmpty()) return parseLineLyrics(lyrics)

        val lines = cueLines.mapIndexed { lineIndex, cueLine ->
            val cues = cueLine.cue
            val start = adjusted(cueLine.startMs, lyrics)
                ?: adjusted(cues.firstOrNull()?.startMs, lyrics)
                ?: 0L
            val nextLineStart = adjusted(cueLines.getOrNull(lineIndex + 1)?.startMs, lyrics)
            val explicitEnd = adjusted(cueLine.endMs, lyrics)
            val fallbackLineEnd = explicitEnd ?: nextLineStart ?: (start + 5_000L)
            val words = ArrayList<ParsedLyricWord>()
            cues.forEachIndexed { wordIndex, cue ->
                val wordStart = adjusted(cue.startMs, lyrics) ?: return@forEachIndexed
                val nextWordStart = adjusted(cues.getOrNull(wordIndex + 1)?.startMs, lyrics)
                val wordEnd = max(
                    adjusted(cue.endMs, lyrics) ?: nextWordStart ?: fallbackLineEnd,
                    wordStart + 1,
                )
                words += ParsedLyricWord(cue.value, wordStart, wordEnd)
            }
            val end = max(explicitEnd ?: words.lastOrNull()?.endMs ?: fallbackLineEnd, start + 1)
            val alternates = findInlineAlternates(lyrics, cueLine)
            ParsedLyricLine(
                startMs = start,
                endMs = end,
                text = cueLine.value.ifEmpty { words.joinToString("") { it.text } },
                translation = alternates.translation,
                romanization = alternates.romanization,
                words = words,
            )
        }
        return ParsedLyrics(lines = lines, isWordByWord = lines.any { it.words.isNotEmpty() })
    }

    private fun pickMainCueLines(lyrics: StructuredLyric): List<StructuredLyricCueLine> {
        val mainAgentIds = lyrics.agents.filter { it.role == "main" }.map { it.id }.toSet()
        val byIndex = LinkedHashMap<Int, StructuredLyricCueLine>()
        for (cueLine in lyrics.cueLine) {
            val existing = byIndex[cueLine.index]
            val incomingMain = !cueLine.agentId.isNullOrEmpty() && cueLine.agentId in mainAgentIds
            val existingMain = !existing?.agentId.isNullOrEmpty() && existing.agentId in mainAgentIds
            if (existing == null || (incomingMain && !existingMain)) {
                byIndex[cueLine.index] = cueLine
            }
        }
        return byIndex.values.sortedWith(compareBy({ it.index }, { it.startMs ?: 0L }))
    }

    private fun adjusted(value: Long?, lyrics: StructuredLyric): Long? {
        if (value == null) return null
        return value + (lyrics.offsetMs ?: 0L)
    }

    private fun parseLineLyrics(lyrics: StructuredLyric): ParsedLyrics? {
        if (!lyrics.synced || hasEnhancedLineTiming(lyrics)) return null
        val timed = trackEntries(lyrics)
        if (timed.isEmpty()) return null
        val duplicate = timed.indices.any { index ->
            index > 0 && timed[index].first == timed[index - 1].first
        }
        if (duplicate) return null
        val lines = timed.mapIndexed { index, (start, text) ->
            val end = max(
                LyricTiming.estimateLrcLineEndMs(text, start, timed.getOrNull(index + 1)?.first),
                start + 1,
            )
            ParsedLyricLine(
                startMs = start,
                endMs = end,
                text = text,
                words = LyricTiming.buildTimedWords(text, start, end),
            )
        }
        return ParsedLyrics(lines = lines, isWordByWord = false)
    }

    private fun trackEntries(lyrics: StructuredLyric?): List<Pair<Long, String>> {
        if (lyrics == null) return emptyList()
        return lyrics.line.mapNotNull { line ->
            val start = adjusted(line.startMs, lyrics) ?: return@mapNotNull null
            val text = line.value.trim()
            if (text.isEmpty()) null else start to text
        }.sortedBy { it.first }
    }

    private fun hasNonEmptyLines(lyrics: StructuredLyric): Boolean =
        lyrics.line.any { it.value.trim().isNotEmpty() }

    private fun hasCueTiming(lyrics: StructuredLyric): Boolean =
        lyrics.cueLine.any { cueLine -> cueLine.cue.any { it.startMs != null } }

    private fun hasEnhancedLineTiming(lyrics: StructuredLyric): Boolean =
        lyrics.line.any { LyricFormatDetection.detect(it.value) == LyricFormat.ENHANCED_LRC }

    private fun selectPreferred(items: List<StructuredLyric>, kind: String): StructuredLyric? {
        val candidates = items.filter { it.kind == kind && hasNonEmptyLines(it) }
        if (kind == "main") {
            val fallbackCandidates = items.filter { hasNonEmptyLines(it) }
            return candidates.firstOrNull(::hasCueTiming)
                ?: candidates.firstOrNull(::hasEnhancedLineTiming)
                ?: candidates.firstOrNull { it.synced }
                ?: candidates.firstOrNull()
                ?: items.firstOrNull { hasNonEmptyLines(it) && hasCueTiming(it) }
                ?: fallbackCandidates.firstOrNull(::hasEnhancedLineTiming)
                ?: fallbackCandidates.firstOrNull { it.synced }
                ?: fallbackCandidates.firstOrNull()
        }
        return candidates.firstOrNull { it.synced } ?: candidates.firstOrNull()
    }

    private fun findInlineAlternates(
        lyrics: StructuredLyric,
        cueLine: StructuredLyricCueLine,
    ): Alternates {
        val mainLine = lyrics.line.getOrNull(cueLine.index) ?: return Alternates()
        val alternates = ArrayList<String>()
        var index = cueLine.index + 1
        val cueIndexes = lyrics.cueLine.map { it.index }.toSet()
        while (
            index < lyrics.line.size &&
            lyrics.line[index].startMs == mainLine.startMs &&
            index !in cueIndexes
        ) {
            val value = lyrics.line[index].value.trim()
            if (value.isNotEmpty() && value != cueLine.value.trim()) alternates += value
            index++
        }
        if (alternates.isEmpty()) return Alternates()
        if (alternates.size == 1) return Alternates(translation = alternates[0])
        val romanizationCandidates = if (hasCjkScript(mainLine.value)) {
            alternates.filter(::isRomanizationCandidate)
        } else {
            emptyList()
        }
        val romanization = romanizationCandidates.singleOrNull()
        val translation = alternates.firstOrNull { it != romanization }
        return Alternates(translation = translation, romanization = romanization)
    }

    private data class Alternates(
        val translation: String? = null,
        val romanization: String? = null,
    )

    private fun align(startTimes: List<Long>, entries: List<Pair<Long, String>>): List<String?> {
        val result = arrayOfNulls<String>(startTimes.size)
        if (startTimes.isEmpty() || entries.isEmpty()) return result.toList()
        data class Candidate(val line: Int, val entry: Int, val diff: Long)

        val candidates = ArrayList<Candidate>()
        startTimes.forEachIndexed { line, start ->
            entries.forEachIndexed { entry, (entryStart, _) ->
                val diff = abs(entryStart - start)
                if (diff < ALTERNATE_MATCH_WINDOW_MS) candidates += Candidate(line, entry, diff)
            }
        }
        candidates.sortWith(compareBy({ it.diff }, { it.line }, { it.entry }))
        val lineTaken = BooleanArray(startTimes.size)
        val entryTaken = BooleanArray(entries.size)
        candidates.forEach { candidate ->
            if (lineTaken[candidate.line] || entryTaken[candidate.entry]) return@forEach
            lineTaken[candidate.line] = true
            entryTaken[candidate.entry] = true
            result[candidate.line] = entries[candidate.entry].second
        }
        return result.toList()
    }

    private fun hasCjkScript(text: String): Boolean =
        text.any { ch ->
            ch in '\u3400'..'\u9fff' || ch in '\uf900'..'\ufaff' || ch in '\u3040'..'\u30ff' || ch in '\uac00'..'\ud7af'
        }

    private fun isRomanizationCandidate(text: String): Boolean {
        val lyricText = text.replace(Regex("\\[[^\\]]*]|<[^>]*>"), "")
        val letters = lyricText.count { it in 'A'..'Z' || it in 'a'..'z' || it in '\u00c0'..'\u024f' }
        val nonWhitespace = lyricText.count { !it.isWhitespace() }
        return letters >= 2 && letters.toDouble() / max(nonWhitespace, 1) >= 0.45 && !hasCjkScript(text)
    }
}
