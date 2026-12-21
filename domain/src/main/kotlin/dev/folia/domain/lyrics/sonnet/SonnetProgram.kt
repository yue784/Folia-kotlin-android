package dev.folia.domain.lyrics.sonnet

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.LyricLayoutUnit
import dev.folia.domain.lyrics.style.SemanticLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 歌词 → 段落 → 镜头 的编译（上游 `sonnetProgram.ts` 的最小忠实移植）。
 *
 * 只依赖歌词时间与文本，不碰画布尺寸：转屏时重排的是排版，不是节目。
 * 所有随机都由 `seed` 决定，同一首歌两次编译逐字段一致。
 */
object SonnetProgramCompiler {

    /** 段落切分：行数上限、时长上限（上游 `MAX_PARAGRAPH_LINES` / `MAX_PARAGRAPH_SECONDS`）。 */
    private const val MAX_PARAGRAPH_LINES = 6
    private const val MAX_PARAGRAPH_SECONDS = 18.0
    private const val MAX_SHOT_LINES = 4
    private const val MAX_SHOT_SECONDS = 6.0

    fun compile(lyrics: ParsedLyrics, seed: String): SonnetProgram {
        val raw = lyrics.lines
            .filter { it.text.isNotBlank() }
            .sortedBy { it.startMs }
        if (raw.isEmpty()) {
            return SonnetProgram(seed, emptyList(), emptyList(), null)
        }

        val lines = raw.mapIndexed { index, line ->
            val nextStart = raw.getOrNull(index + 1)?.startMs?.let { it / 1000.0 }
            compileLine(line, nextStart)
        }
        val paragraphs = buildParagraphs(lines, seed)
        return SonnetProgram(
            seed = seed,
            lines = lines,
            paragraphs = paragraphs,
            lyricEnd = paragraphs.lastOrNull()?.end,
        )
    }

    // ─── 行与语义段 ──────────────────────────────────────────────

    private fun compileLine(line: ParsedLyricLine, nextStart: Double?): SonnetLine {
        val start = line.startMs / 1000.0
        val end = line.endMs / 1000.0
        val lastWordEnd = (line.words.lastOrNull()?.endMs ?: line.endMs) / 1000.0
        val renderEnd = LyricGraphemeTiming.buildLineRenderHints(
            startMs = line.startMs,
            endMs = line.endMs,
            lastWordEndMs = (lastWordEnd * 1000).toLong(),
        ).renderEndMs / 1000.0
        // 上游 `renderEndTime = min(getLineRenderEndTime, 下一行 startTime)`：
        // 行尾永远不能越过下一行，否则间奏会被算进上一句。
        val capped = if (nextStart != null) min(renderEnd, nextStart) else renderEnd

        // 商籁的排版单位是「解析器给出的词」（与上游 `segmentLyricWords` 同一粒度），
        // 不做云阶那种 CJK 语义合词：原版一屏里「有 / 轻 / 狂 / 有人 / 在」的逐词大字
        // 正是靠这个粒度撑起来的；合词后会变成两三字一块，观感完全不同。
        // 标点仍然贴到前一个词上。
        // 上游 `segmentLyricWords` 用 ICU 词粒度 + icu-folia（中文 jieba / 日文 BudouX），
        // 并优先采用用户保存的分词 / icu-folia 预切（见 `LyricWordSegmentation`）：
        // 「不会有人总是过得去」应切成「不会有|人|总是|过得|去」而不是逐字。
        // 引擎未就绪退回 ICU / 启发式；仍拿不到多段时退回逐词（解析器给的词）。
        val icuUnits = icuWordSegments(line)?.let { SemanticLayout.buildSegmentedUnits(line, it) }
        val units = (icuUnits ?: SemanticLayout.buildPostLyricLayoutUnits(line, semantic = false, sticky = true))
            .ifEmpty {
                listOf(
                    LyricLayoutUnit(
                        text = line.text,
                        words = line.words,
                        startMs = line.startMs,
                        endMs = line.endMs,
                    ),
                )
            }
        val segments = units.map { unit -> toSegment(unit) }
        return SonnetLine(
            start = start,
            end = end,
            renderEnd = max(end, capped),
            text = line.text,
            segments = segments,
            isChorus = line.isChorus || line.songPart?.contains("chorus", true) == true,
            songPart = line.songPart,
        )
    }

    private fun toSegment(unit: LyricLayoutUnit): SonnetSegment {
        val glyphs = ArrayList<SonnetGlyph>(unit.text.length)
        if (unit.words.isNotEmpty()) {
            for (word in unit.words) {
                val chars = word.text.codePoints().toArray().map { String(Character.toChars(it)) }
                if (chars.isEmpty()) continue
                val span = max(1L, word.endMs - word.startMs)
                chars.forEachIndexed { index, ch ->
                    glyphs += SonnetGlyph(
                        char = ch,
                        start = (word.startMs + span * index / chars.size) / 1000.0,
                        end = (word.startMs + span * (index + 1) / chars.size) / 1000.0,
                    )
                }
            }
        }
        if (glyphs.isEmpty()) {
            val chars = unit.text.codePoints().toArray().map { String(Character.toChars(it)) }
            val span = max(1L, unit.endMs - unit.startMs)
            chars.forEachIndexed { index, ch ->
                glyphs += SonnetGlyph(
                    char = ch,
                    start = (unit.startMs + span * index / max(1, chars.size)) / 1000.0,
                    end = (unit.startMs + span * (index + 1) / max(1, chars.size)) / 1000.0,
                )
            }
        }
        val wordLike = unit.text.any { it.isLetterOrDigit() }
        return SonnetSegment(
            text = unit.text,
            start = unit.startMs / 1000.0,
            end = unit.endMs / 1000.0,
            glyphs = glyphs,
            wordLike = wordLike,
        )
    }

    // ─── 段落 ────────────────────────────────────────────────────

    private fun buildParagraphs(lines: List<SonnetLine>, seed: String): List<SonnetParagraph> {
        // 上游 `resolveSonnetParagraphGapThreshold`：用「下一行起点 - 上一行渲染结束」的
        // 正间隙中位数 ×2.5，夹在 1.25..3.5；没有正间隙时中位数 0.5。
        val gaps = lines.drop(1).mapIndexedNotNull { index, line ->
            val prev = lines[index]
            (line.start - min(prev.renderEnd, line.start)).takeIf { it > 0 }
        }
        val threshold = (medianOr(gaps, 0.5) * 2.5).coerceIn(1.25, 3.5)

        val groups = ArrayList<List<Int>>()
        var current = ArrayList<Int>()
        lines.indices.forEach { index ->
            if (index > 0) {
                val previous = lines[index - 1]
                val line = lines[index]
                val metadataChanged = previous.songPart != null && line.songPart != null &&
                    previous.songPart != line.songPart
                val gap = line.start - min(previous.renderEnd, line.start)
                if (metadataChanged || gap >= threshold) {
                    if (current.isNotEmpty()) groups += current
                    current = ArrayList()
                }
            }
            current += index
        }
        if (current.isNotEmpty()) groups += current

        val expanded = ArrayList<List<Int>>()
        groups.forEach { group -> expanded += splitOversized(group, lines) }

        var previousShot: SonnetShotKind? = null
        var previousTransition: SonnetTransitionKind? = null
        return expanded.mapIndexed { index, indices ->
            val kind = classifyParagraph(lines, indices, index == expanded.lastIndex)
            val paragraphLines = indices.map { lines[it] }
            val start = paragraphLines.first().start
            val end = paragraphLines.last().renderEnd
            val shots = buildShots(paragraphLines, indices, kind, seed, index, previousShot)
            previousShot = shots.lastOrNull()?.kind ?: previousShot
            val nextStart = expanded.getOrNull(index + 1)?.let { lines[it.first()].start }
            val transitionKind = chooseWithoutRepeat(
                SonnetTransitionKind.entries,
                "$seed:$index:transition",
                previousTransition,
            )
            if (index < expanded.lastIndex) previousTransition = transitionKind
            val gap = if (nextStart != null) nextStart - end else 0.0
            val duration = if (nextStart != null) {
                min(0.3, max(0.16, if (gap > 0) gap * 0.5 else 0.2))
            } else {
                0.0
            }
            SonnetParagraph(
                kind = kind,
                start = start,
                end = end,
                lines = paragraphLines,
                shots = shots,
                transition = transitionKind,
                transitionDuration = duration,
            )
        }
    }

    /** 上游 `splitOversizedDraft`：超过 6 行或 18 秒，在 2..n-2 的最大间隙处切。 */
    private fun splitOversized(indices: List<Int>, lines: List<SonnetLine>): List<List<Int>> {
        val output = ArrayList<List<Int>>()
        var remaining = indices
        var guard = 0
        while (remaining.size > MAX_PARAGRAPH_LINES ||
            (remaining.size > 1 && lines[remaining.last()].renderEnd - lines[remaining.first()].start > MAX_PARAGRAPH_SECONDS)
        ) {
            if (guard++ > 1000) break
            val candidates = (2 until remaining.size - 1).map { offset ->
                val line = lines[remaining[offset]]
                val previous = lines[remaining[offset - 1]]
                offset to (line.start - previous.renderEnd)
            }.filter { !it.second.isNaN() }
            val splitIndex = max(
                1,
                candidates.maxByOrNull { it.second }?.first ?: min(4, remaining.size - 1),
            )
            output += remaining.subList(0, splitIndex)
            remaining = remaining.subList(splitIndex, remaining.size)
        }
        output += remaining
        return output
    }

    private fun classifyParagraph(
        lines: List<SonnetLine>,
        indices: List<Int>,
        isLast: Boolean,
    ): SonnetParagraphKind {
        if (indices.any { lines[it].isChorus || lines[it].songPart?.contains("chorus", true) == true ||
                lines[it].songPart?.contains("副歌") == true }
        ) {
            return SonnetParagraphKind.CHORUS
        }
        if (indices.any { line ->
                val part = lines[line].songPart
                part != null && (part.contains("bridge", true) || part.contains("break", true) ||
                    part.contains("間奏") || part.contains("ブリッジ"))
            }
        ) {
            return SonnetParagraphKind.BREAK
        }
        if (isLast) return SonnetParagraphKind.OUTRO
        val duration = lines[indices.last()].renderEnd - lines[indices.first()].start
        val segmentCount = indices.sumOf { lines[it].segments.count { segment -> segment.wordLike } }
        val punctuationCount = indices.sumOf { line ->
            Regex("[!?！？…]").findAll(lines[line].text).count()
        }
        if (duration <= 3.5 || segmentCount <= 3) return SonnetParagraphKind.BREATH
        if (punctuationCount >= 2 || segmentCount / max(duration, 1.0) > 2.5) return SonnetParagraphKind.LIFT
        return SonnetParagraphKind.VERSE
    }

    // ─── 镜头 ────────────────────────────────────────────────────

    private fun buildShots(
        paragraphLines: List<SonnetLine>,
        lineIndices: List<Int>,
        kind: SonnetParagraphKind,
        seed: String,
        paragraphIndex: Int,
        previousKind: SonnetShotKind?,
    ): List<SonnetShot> {
        val groups = ArrayList<List<Int>>()
        var current = ArrayList<Int>()
        paragraphLines.indices.forEach { local ->
            val line = paragraphLines[local]
            val durationSoFar = if (current.isEmpty()) 0.0 else line.renderEnd - paragraphLines[current.first()].start
            if (current.isNotEmpty() && (current.size + 1 > MAX_SHOT_LINES || durationSoFar > MAX_SHOT_SECONDS)) {
                groups += current
                current = ArrayList()
            }
            current += local
        }
        if (current.isNotEmpty()) groups += current

        var previous = previousKind
        return groups.mapIndexed { shotIndex, group ->
            val first = paragraphLines[group.first()]
            val last = paragraphLines[group.last()]
            val signature = group.joinToString("|") { paragraphLines[it].text }
            var shotKind = chooseWithoutRepeat(
                SonnetShotKind.ALL,
                "$seed:$paragraphIndex:$shotIndex:$signature",
                previous,
            )
            // 上游两条修正：breath 段首镜且实词少 → tableau；chorus 段的 tableau → impact。
            val wordCount = group.sumOf { paragraphLines[it].segments.count { s -> s.wordLike } }
            if (shotIndex == 0 && kind == SonnetParagraphKind.BREATH && wordCount <= 2) {
                shotKind = SonnetShotKind.QUIET_TABLEAU
            }
            if (kind == SonnetParagraphKind.CHORUS && shotKind == SonnetShotKind.QUIET_TABLEAU) {
                shotKind = SonnetShotKind.TYPE_IMPACT
            }
            previous = shotKind

            val random = SonnetRandom.hash("$seed:$paragraphIndex:$shotIndex:camera")
            val zoomRandom = (((random ushr 16) and 255L) / 255.0)
            val zoomBase = when (shotKind) {
                SonnetShotKind.POSTER_BLOCKS -> 1.02
                SonnetShotKind.QUIET_TABLEAU -> 1.12
                else -> 1.22
            }
            val zoomSpan = when (shotKind) {
                SonnetShotKind.POSTER_BLOCKS -> 0.16
                SonnetShotKind.QUIET_TABLEAU -> 0.20
                else -> 0.26
            }
            SonnetShot(
                kind = shotKind,
                start = first.start,
                end = last.renderEnd,
                lineIndices = group.map { lineIndices[it] },
                offsetX = ((((random and 255L) / 255.0)) - 0.5) * 0.18,
                offsetY = (((((random ushr 8) and 255L) / 255.0)) - 0.5) * 0.14,
                zoom = zoomBase + zoomRandom * zoomSpan,
                rotation = (((((random ushr 24) and 255L) / 255.0)) - 0.5) * 0.08,
            )
        }
    }

    private fun <T> chooseWithoutRepeat(choices: List<T>, seed: String, previous: T?): T {
        val start = (SonnetRandom.hash(seed) % choices.size.toLong()).toInt()
        for (offset in choices.indices) {
            val candidate = choices[(start + offset) % choices.size]
            if (candidate != previous) return candidate
        }
        return choices[start]
    }

    /**
     * 词切分：走公共 [dev.folia.domain.lyrics.LyricWordSegmentation.segmentLyricWords]
     * （保存分词 → icu-folia 预切 → icu-folia/ICU/启发式自动分词），中文为词、日文为文节。
     * 返回 null 表示这行没有分出多于一段（单字/空行），调用方会退回逐词。
     */
    private fun icuWordSegments(line: ParsedLyricLine): List<String>? {
        if (line.text.isEmpty()) return null
        val hasSavedSplit = dev.folia.domain.lyrics.LyricWordSegmentation.isValidWordSegmentation(
            line.text,
            line.wordSegments,
        ) || dev.folia.domain.lyrics.LyricWordSegmentation.isValidWordSegmentation(
            line.text,
            line.autoWordSegments,
        )
        val segments = dev.folia.domain.lyrics.LyricWordSegmentation.segmentLyricWords(line)
            .map { it.text }
            .filter { it.isNotBlank() }
        if (segments.isEmpty()) return null
        // 默认分词在桌面/无引擎环境可能把整句当一个词：退回逐词；保存分词 / 预切即使只给一段也要照用。
        return if (!hasSavedSplit && segments.size <= 1 && line.text.length > 1) null else segments
    }

    private fun medianOr(values: List<Double>, fallback: Double): Double {
        if (values.isEmpty()) return fallback
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2 else sorted[middle]
    }
}
