package dev.folia.domain.lyrics.monet

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.LyricGraphemeTiming.GraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 上游莫奈歌词轨道的纯逻辑移植：
 *  - `monetLyricMotion.ts`（发光包络 / 扫色宽度 / 行色调）
 *  - `monetLyricsModel.ts`（字号 clamp / 大屏缩放 / 扫词与显示 token / 字素偏移推算）
 *  - `monetRailLayout.ts`（行状态、可见窗口、间距常量）
 *  - `utils/lyrics/estimatedLineTiming.ts`（无逐字数据时的估算词）
 *  - `utils/lyrics/subtitleTrackStyle.ts` + `alternateText.ts`（副字幕双轨）
 *
 * 本端歌词时间是毫秒 Long，上游是秒 Float；这里统一毫秒，公式按原比例换算。
 * 颜色为 0xAARRGGBB Long，与 [dev.folia.domain.model.FoliaTheme] 一致。
 */
object MonetLyricsMath {

    // ---- monetLyricMotion.ts ----
    const val SCROLL_SPRING_STIFFNESS = 142f
    const val SCROLL_SPRING_DAMPING = 28f
    const val SCROLL_SPRING_MASS = 0.82f
    const val SCALE_SPRING_STIFFNESS = 150f
    const val SCALE_SPRING_DAMPING = 30f
    const val SCALE_SPRING_MASS = 0.78f

    // ---- monetLyricsModel.ts ----
    const val ROOT_FONT_PX = 16f
    const val RAIL_BASE_MAX_WIDTH_PX = 780f
    const val RAIL_BASE_MAX_HEIGHT_PX = 520f
    const val ROW_BASE_MAX_WIDTH_PX = 1520f
    const val PORTRAIT_BASE_MAX_PX = 430f
    const val PORTRAIT_INNER_BASE_MAX_PX = 380f
    const val ACTIVE_TEXT_LINE_LIMIT = 14
    const val INACTIVE_TEXT_LINE_LIMIT = 2
    const val TRANSLATION_LINE_LIMIT = 2
    const val LARGE_SCREEN_MIN_PX = 1536f
    const val LARGE_SCREEN_FULL_PX = 2200f
    const val LARGE_SCREEN_MAX_SCALE = 1.16f

    // ---- monetRailLayout.ts ----
    const val SUBTITLE_TRACK_STAGGER_MS = 40L
    const val ACTIVE_GAP_PX = 18f
    const val INACTIVE_GAP_PX = 14f
    const val ACTIVE_GAP_RATIO = 0.49f
    const val INACTIVE_GAP_RATIO = 0.38f
    const val RAIL_MIN_ROWS = 7
    const val SCROLL_IDLE_RESET_MS = 1800L
    const val SCROLL_STEP_PX = 72f
    const val TOUCH_STEP_PX = 52f
    const val SCROLL_BEFORE = 4
    const val SCROLL_AFTER = 4
    const val VISIBLE_BEFORE = 2
    const val VISIBLE_AFTER = 2

    // ---- subtitleTrackStyle.ts ----
    const val SECONDARY_TRACK_SIZE_FACTOR = 0.88f
    const val SECONDARY_TRACK_OPACITY = 0.82f
    const val SECONDARY_TRACK_GAP_EM = 0.25f
    const val SECONDARY_TRACK_FONT_WEIGHT_FALLBACK = 400
    const val DECOR_PARTICLE_COUNT = 10

    enum class MonetLineStatus { WAITING, ACTIVE, PASSED }

    /** 副字幕内容模式（上游 `SubtitleContentMode`）。 */
    enum class SubtitleMode { NONE, TRANSLATION, ROMANIZATION, BOTH }

    data class MonetSubtitleTrack(val role: String, val text: String)

    data class MonetDisplayToken(
        val text: String,
        val startMs: Long?,
        val endMs: Long?,
        val key: String,
        val timed: Boolean,
        val startOffset: Int,
        val endOffset: Int,
        val graphemeTimings: List<GraphemeTiming>,
    )

    data class MonetLineTone(
        val alpha: Float,
        val scale: Float,
        val blur: Float,
        val baseAlpha: Float,
        val fontWeight: Int,
        val zIndex: Int,
    )

    data class MonetLineEntry(
        val key: String,
        val lineIndex: Int,
        val line: ParsedLyricLine,
        val offset: Int,
        val status: MonetLineStatus,
    )

    // ---- 字号 / 缩放 ----

    /** 上游 `resolveMonetLargeScreenScale`（容器宽度为 dp/CSS px）。 */
    fun resolveMonetLargeScreenScale(containerWidthPx: Float): Float {
        if (containerWidthPx <= LARGE_SCREEN_MIN_PX) return 1f
        val progress = min(
            1f,
            (containerWidthPx - LARGE_SCREEN_MIN_PX) / (LARGE_SCREEN_FULL_PX - LARGE_SCREEN_MIN_PX),
        )
        return 1f + (LARGE_SCREEN_MAX_SCALE - 1f) * progress
    }

    /** 上游 `resolveClampFontPx(minRem, preferredVw, maxRem)`；viewportWidth 用逻辑 dp（≈ CSS px）。 */
    fun resolveClampFontPx(
        minRem: Float,
        preferredVw: Float,
        maxRem: Float,
        viewportWidthPx: Float,
    ): Float = min(
        maxRem * ROOT_FONT_PX,
        max(ROOT_FONT_PX * minRem, viewportWidthPx * (preferredVw / 100f)),
    )

    fun resolveLyricFontPx(viewportWidthPx: Float, fontScale: Float, largeScreenScale: Float): Float =
        resolveClampFontPx(1.34f, 2.75f, 2.28f, viewportWidthPx) * fontScale * largeScreenScale

    fun resolveInactiveFontPx(viewportWidthPx: Float, fontScale: Float, largeScreenScale: Float): Float =
        resolveClampFontPx(1.08f, 2f, 1.48f, viewportWidthPx) * fontScale * largeScreenScale

    fun resolveTranslationFontPx(
        viewportWidthPx: Float,
        fontScale: Float,
        subtitleFontScale: Float,
        largeScreenScale: Float,
    ): Float = resolveClampFontPx(0.94f, 1.28f, 1.14f, viewportWidthPx) *
        fontScale * subtitleFontScale * largeScreenScale

    /** 上游 `resolveMonetSweepEdgeSoftness`。 */
    fun resolveMonetSweepEdgeSoftness(fontPx: Float): Float = max(min(fontPx * 0.45f, 16f), 6f)

    /** 上游 `resolveMonetSweepEnd`。 */
    fun resolveMonetSweepEnd(filledWidthPx: Float, fullWidthPx: Float, edgeSoftnessPx: Float): Float {
        if (fullWidthPx <= 0f) return 0f
        val progress = min(1f, max(0f, filledWidthPx / fullWidthPx))
        return filledWidthPx + edgeSoftnessPx * progress
    }

    // ---- 运动包络 ----

    private fun clamp01(value: Float): Float = min(1f, max(0f, value))

    private fun smoothstep(value: Float): Float {
        val p = clamp01(value)
        return p * p * (3f - 2f * p)
    }

    /** 上游 `resolveMonetGlow`（毫秒）。 */
    fun resolveMonetGlow(timeMs: Long, startMs: Long, endMs: Long, lineEndMs: Long): Float {
        if (timeMs <= startMs) return 0f
        val rise = max(endMs - startMs, 1L).toFloat() * 1.18f
        val peak = startMs + rise
        val tail = max(lineEndMs, endMs + 1050L)
        if (timeMs <= peak) {
            val progress = (timeMs - startMs) / rise
            return smoothstep(progress)
        }
        val remaining = 1f - clamp01((timeMs - peak) / max(180f, tail - peak))
        return smoothstep(remaining)
    }

    /** 上游 `resolveMonetFillWidth`：offset[i] 是第 i 个字素起点的前缀宽度。 */
    fun resolveMonetFillWidth(
        timeMs: Long,
        startMs: Long,
        endMs: Long,
        offsets: FloatArray,
        timings: List<GraphemeTiming>,
    ): Float {
        val width = offsets.lastOrNull() ?: 0f
        if (timeMs <= startMs) return 0f
        if (timeMs >= endMs) return width
        val count = min(timings.size, offsets.size - 1)
        if (count > 0) {
            for (i in 0 until count) {
                val timing = timings[i]
                val timingStart = max(startMs, timing.startMs)
                val timingEnd = max(timingStart, timing.endMs)
                if (timeMs < timingStart) return offsets[i]
                if (timeMs <= timingEnd) {
                    val progress = (timeMs - timingStart).toFloat() / max(1L, timingEnd - timingStart)
                    return offsets[i] + (offsets[i + 1] - offsets[i]) * progress
                }
            }
            return offsets[count]
        }
        val index = clamp01((timeMs - startMs).toFloat() / max(1L, endMs - startMs)) * (offsets.size - 1)
        val whole = index.toInt().coerceIn(0, (offsets.size - 1).coerceAtLeast(0))
        val next = min(whole + 1, offsets.size - 1)
        return offsets[whole] + (offsets[next] - offsets[whole]) * (index - whole)
    }

    /** 上游 `resolveMonetTone`（字号 inactiveScale 版本由调用方合并进 scale）。 */
    fun resolveTone(status: MonetLineStatus, offset: Int): MonetLineTone {
        if (status == MonetLineStatus.ACTIVE) {
            return MonetLineTone(alpha = 1f, scale = 1f, blur = 0f, baseAlpha = 0.34f, fontWeight = 600, zIndex = 4)
        }
        val distance = max(abs(offset), 1)
        val waiting = status == MonetLineStatus.WAITING
        return MonetLineTone(
            alpha = if (waiting) {
                (0.72f - (distance - 1) * 0.18f).coerceIn(0.36f, 0.72f)
            } else {
                (0.52f - (distance - 1) * 0.12f).coerceIn(0.28f, 0.52f)
            },
            scale = max(0.68f, 0.72f * 0.9f.pow(distance - 1)),
            blur = if (waiting) {
                if (distance == 1) 0.7f else 1.8f + (distance - 2) * 0.8f
            } else {
                1.1f + (distance - 1) * 0.7f
            },
            baseAlpha = if (waiting) 0.46f else 0.36f,
            fontWeight = 500,
            zIndex = if (waiting) 3 - distance else 2 - distance,
        )
    }

    /** `buildPositionedEntries` 的行 tone：非激活行的 scale 乘 inactiveScale（=clamp(inactiveFontPx/lyricFontPx,0.72,0.92)）。 */
    fun resolveRailTone(
        status: MonetLineStatus,
        offset: Int,
        inactiveScale: Float,
        fontWeight: Int,
    ): MonetLineTone {
        if (status == MonetLineStatus.ACTIVE) {
            return MonetLineTone(1f, 1f, 0f, 0.34f, fontWeight, 4)
        }
        val distance = max(abs(offset), 1)
        val waiting = status == MonetLineStatus.WAITING
        val base = resolveTone(status, offset)
        val scale = (inactiveScale * 0.9f.pow(distance - 1)).coerceIn(0.68f, 0.92f)
        return base.copy(scale = scale, fontWeight = fontWeight, zIndex = if (waiting) 3 - distance else 2 - distance)
    }

    fun resolveInactiveScale(inactiveFontPx: Float, lyricFontPx: Float): Float =
        (inactiveFontPx / max(lyricFontPx, 1f)).coerceIn(0.72f, 0.92f)

    fun resolveLineGap(previousStatus: MonetLineStatus, nextStatus: MonetLineStatus, lyricFontPx: Float): Float =
        if (previousStatus == MonetLineStatus.ACTIVE || nextStatus == MonetLineStatus.ACTIVE) {
            max(ACTIVE_GAP_PX, lyricFontPx * ACTIVE_GAP_RATIO)
        } else {
            max(INACTIVE_GAP_PX, lyricFontPx * INACTIVE_GAP_RATIO)
        }

    // ---- 行 / 词状态 ----

    fun resolveMonetWordStatus(timeMs: Long, startMs: Long, endMs: Long): MonetLineStatus = when {
        timeMs < startMs -> MonetLineStatus.WAITING
        timeMs <= endMs -> MonetLineStatus.ACTIVE
        else -> MonetLineStatus.PASSED
    }

    fun resolveMonetLineStatus(
        line: ParsedLyricLine,
        index: Int,
        activeIndex: Int,
        timeMs: Long,
    ): MonetLineStatus {
        if (index == activeIndex || (activeIndex < 0 && timeMs >= line.startMs && timeMs <= line.endMs)) {
            return MonetLineStatus.ACTIVE
        }
        if (timeMs > line.endMs || (activeIndex >= 0 && index < activeIndex)) {
            return MonetLineStatus.PASSED
        }
        return MonetLineStatus.WAITING
    }

    // ---- 行渲染结束时刻 ----

    fun lineRenderEndMs(line: ParsedLyricLine): Long {
        val lastWordEnd = line.words.lastOrNull()?.endMs ?: line.endMs
        return LyricGraphemeTiming.buildLineRenderHints(line.startMs, line.endMs, lastWordEnd).renderEndMs
    }

    // ---- 估算词（estimatedLineTiming.ts）----

    private val CJK_CHAR = Regex("[\\u4e00-\\u9fa5\\u3040-\\u30ff\\uac00-\\ud7af]")
    private val PUNCT_CHAR = Regex("[，。！？、：；\"'）]")

    /** 上游 `buildTimedWords`（毫秒）。 */
    fun buildTimedWords(text: String, startMs: Long, endMs: Long): List<ParsedLyricWord> {
        val duration = max((endMs - startMs).toDouble(), 100.0)
        val rawTokens = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        data class Draft(val text: String, val weight: Double)
        val tokens = ArrayList<Draft>()
        var totalWeight = 0.0
        for (token in rawTokens) {
            if (CJK_CHAR.containsMatchIn(token)) {
                splitGraphemes(token).forEach { char ->
                    val weight = if (PUNCT_CHAR.matches(char)) 0.0 else 1.0
                    tokens += Draft(char, weight)
                    totalWeight += weight
                }
            } else {
                val weight = 1.0 + token.length * 0.15
                tokens += Draft(token, weight)
                totalWeight += weight
            }
        }
        if (totalWeight == 0.0) totalWeight = 1.0

        val activeDuration = duration * 0.9
        val timePerWeight = activeDuration / totalWeight
        var currentWordStart = startMs.toDouble()
        val words = ArrayList<ParsedLyricWord>(tokens.size)
        for (token in tokens) {
            val wordDuration = token.weight * timePerWeight
            val finalDuration = max(wordDuration, 50.0)
            words += ParsedLyricWord(
                text = token.text,
                startMs = currentWordStart.roundToLong(),
                endMs = (currentWordStart + finalDuration).roundToLong(),
            )
            if (token.weight > 0.0) {
                currentWordStart += wordDuration
            } else {
                currentWordStart += 50.0
            }
        }
        if (words.isNotEmpty()) {
            val lastWord = words.last()
            if (lastWord.endMs > endMs) {
                val span = (endMs - startMs).toDouble()
                val lastSpan = (lastWord.endMs - startMs).toDouble()
                val scale = if (lastSpan > 0.0) span / lastSpan else 1.0
                for (i in words.indices) {
                    val w = words[i]
                    words[i] = w.copy(
                        startMs = (startMs + (w.startMs - startMs) * scale).roundToLong(),
                        endMs = (startMs + (w.endMs - startMs) * scale).roundToLong(),
                    )
                }
            }
        }
        return words
    }

    /** 上游 `buildWordGraphemeTimings`（本端模型无音节，只走均分分支）。 */
    fun buildWordGraphemeTimings(word: ParsedLyricWord): List<GraphemeTiming> {
        val graphemes = splitGraphemes(word.text)
        if (graphemes.isEmpty()) return emptyList()
        val duration = max(word.endMs - word.startMs, 0L)
        val unit = duration.toDouble() / graphemes.size
        return graphemes.mapIndexed { index, char ->
            GraphemeTiming(
                char = char,
                startMs = word.startMs + (unit * index).roundToLong(),
                endMs = if (index == graphemes.size - 1) word.endMs else word.startMs + (unit * (index + 1)).roundToLong(),
            )
        }
    }

    /** 上游 `resolveMonetSweepWords`：无词表 / 整行单词时估算词，后者压回该词的时段。 */
    fun resolveMonetSweepWords(line: ParsedLyricLine): List<ParsedLyricWord> {
        if (line.words.isEmpty()) {
            return buildTimedWords(line.text, line.startMs, lineRenderEndMs(line))
        }
        val onlyWord = line.words.first()
        if (line.words.size == 1 && onlyWord.text.trim() == line.text.trim() && onlyWord.endMs > onlyWord.startMs) {
            val estimated = buildTimedWords(onlyWord.text, onlyWord.startMs, onlyWord.endMs)
            val estimatedSpan = (estimated.lastOrNull()?.endMs ?: onlyWord.startMs) - onlyWord.startMs
            if (estimated.size > 1 && estimatedSpan > 0) {
                val scale = (onlyWord.endMs - onlyWord.startMs).toDouble() / estimatedSpan
                return estimated.map { word ->
                    ParsedLyricWord(
                        text = word.text,
                        startMs = (onlyWord.startMs + (word.startMs - onlyWord.startMs) * scale).roundToLong(),
                        endMs = (onlyWord.startMs + (word.endMs - onlyWord.startMs) * scale).roundToLong(),
                    )
                }
            }
        }
        return line.words
    }

    /** 上游 `buildMonetDisplayTokens`：保留词间的空格 / 标点。 */
    fun buildMonetDisplayTokens(line: ParsedLyricLine): List<MonetDisplayToken> {
        val words = resolveMonetSweepWords(line)
        val tokens = ArrayList<MonetDisplayToken>()
        var cursor = 0
        words.forEachIndexed { index, word ->
            val matchIndex = line.text.indexOf(word.text, cursor)
            if (matchIndex < 0) return@forEachIndexed
            if (matchIndex > cursor) {
                tokens += MonetDisplayToken(
                    text = line.text.substring(cursor, matchIndex),
                    startMs = null,
                    endMs = null,
                    key = "${line.startMs}-static-$cursor",
                    timed = false,
                    startOffset = cursor,
                    endOffset = matchIndex,
                    graphemeTimings = emptyList(),
                )
            }
            val endOffset = matchIndex + word.text.length
            tokens += MonetDisplayToken(
                text = word.text,
                startMs = word.startMs,
                endMs = word.endMs,
                key = "${line.startMs}-$index-${word.startMs}",
                timed = true,
                startOffset = matchIndex,
                endOffset = endOffset,
                graphemeTimings = buildWordGraphemeTimings(word),
            )
            cursor = endOffset
        }
        if (cursor < line.text.length) {
            tokens += MonetDisplayToken(
                text = line.text.substring(cursor),
                startMs = null,
                endMs = null,
                key = "${line.startMs}-tail-$cursor",
                timed = false,
                startOffset = cursor,
                endOffset = line.text.length,
                graphemeTimings = emptyList(),
            )
        }
        return tokens.ifEmpty {
            listOf(
                MonetDisplayToken(
                    text = line.text,
                    startMs = line.startMs,
                    endMs = lineRenderEndMs(line),
                    key = "${line.startMs}-fallback-full",
                    timed = true,
                    startOffset = 0,
                    endOffset = line.text.length,
                    graphemeTimings = LyricGraphemeTiming.buildLineGraphemeTimeline(line),
                ),
            )
        }
    }

    // ---- 副字幕（alternateText.ts）----

    private val READABLE = Regex("[\\p{L}\\p{N}]")

    fun isReadableSubtitleText(text: String): Boolean = READABLE.containsMatchIn(text)

    fun resolveSubtitleMode(showRomanization: Boolean, showTranslation: Boolean): SubtitleMode = when {
        showRomanization && showTranslation -> SubtitleMode.BOTH
        showRomanization -> SubtitleMode.ROMANIZATION
        showTranslation -> SubtitleMode.TRANSLATION
        else -> SubtitleMode.NONE
    }

    /** 上游 `resolveLyricSubtitleTracks`：罗马音在前翻译在后，过滤不可读占位并去重相同文本。 */
    fun resolveMonetSubtitleTracks(line: ParsedLyricLine, mode: SubtitleMode): List<MonetSubtitleTrack> {
        if (mode == SubtitleMode.NONE) return emptyList()
        val roles = if (mode == SubtitleMode.BOTH) {
            listOf("romanization", "translation")
        } else {
            listOf(if (mode == SubtitleMode.ROMANIZATION) "romanization" else "translation")
        }
        val tracks = ArrayList<MonetSubtitleTrack>()
        for (role in roles) {
            val raw = if (role == "translation") line.translation else line.romanization
            val text = raw?.trim().orEmpty()
            if (text.isEmpty() || !isReadableSubtitleText(text)) continue
            if (tracks.any { it.text == text }) continue
            tracks += MonetSubtitleTrack(role = role, text = text)
        }
        return tracks
    }

    // ---- 可见条目（monetLyricsModel.ts buildMonetVisibleLineEntries / buildScrollableRailEntries）----

    fun buildVisibleLineEntries(
        lines: List<ParsedLyricLine>,
        activeIndex: Int,
        timeMs: Long,
        before: Int = VISIBLE_BEFORE,
        after: Int = VISIBLE_AFTER,
    ): List<MonetLineEntry> {
        if (lines.isEmpty()) return emptyList()
        val anchor = activeIndex.coerceAtLeast(0)
        val start = max(0, anchor - before)
        val end = min(lines.size - 1, anchor + after)
        val entries = ArrayList<MonetLineEntry>(end - start + 1)
        for (index in start..end) {
            val line = lines[index]
            entries += MonetLineEntry(
                key = "$index-${line.startMs}-${line.text}",
                lineIndex = index,
                line = line,
                offset = index - anchor,
                status = resolveMonetLineStatus(line, index, activeIndex, timeMs),
            )
        }
        return entries
    }

    fun buildScrollableLineEntries(
        lines: List<ParsedLyricLine>,
        anchorIndex: Int,
        activeIndex: Int,
        timeMs: Long,
    ): List<MonetLineEntry> {
        if (lines.isEmpty()) return emptyList()
        val safeAnchor = anchorIndex.coerceIn(0, lines.size - 1)
        val start = max(0, safeAnchor - SCROLL_BEFORE)
        val end = min(lines.size - 1, safeAnchor + SCROLL_AFTER)
        val entries = ArrayList<MonetLineEntry>(end - start + 1)
        for (index in start..end) {
            val line = lines[index]
            entries += MonetLineEntry(
                key = "$index-${line.startMs}-${line.text}",
                lineIndex = index,
                line = line,
                offset = index - safeAnchor,
                status = resolveMonetLineStatus(line, index, activeIndex, timeMs),
            )
        }
        return entries
    }

    // ---- 颜色 ----

    fun colorWithAlpha(color: Long, alpha: Float): Long {
        val a = (clamp01(alpha) * 255f).roundToInt().coerceIn(0, 255)
        return (a.toLong() shl 24) or (color and 0xFFFFFFL)
    }

    /** 上游 `mixColors`：只混 RGB，alpha 取入参。 */
    fun mixColors(from: Long, to: Long, amount: Float, alpha: Float = 1f): Long {
        val t = clamp01(amount)
        val a = (clamp01(alpha) * 255f).roundToInt().coerceIn(0, 255)
        val fr = ((from shr 16) and 0xFF).toFloat()
        val fg = ((from shr 8) and 0xFF).toFloat()
        val fb = (from and 0xFF).toFloat()
        val tr = ((to shr 16) and 0xFF).toFloat()
        val tg = ((to shr 8) and 0xFF).toFloat()
        val tb = (to and 0xFF).toFloat()
        val r = (fr + (tr - fr) * t).roundToInt().coerceIn(0, 255)
        val g = (fg + (tg - fg) * t).roundToInt().coerceIn(0, 255)
        val b = (fb + (tb - fb) * t).roundToInt().coerceIn(0, 255)
        return (a.toLong() shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    /** 上游 `resolveMonetFillGradient` 的单色：mixColors(baseColor, wordColor, progress)。 */
    fun resolveFillColor(baseColor: Long, wordColor: Long, progress: Float): Long =
        mixColors(baseColor, wordColor, min(progress, 1f))

    /** 行内测量文字行高时的默认比例。 */
    fun defaultLineHeight(fontPx: Float): Float = fontPx * 1.18f

    /** 行内 padding（dp/CSS px，与上游同式）。 */
    fun textPaddingTop(fontPx: Float): Float = max(fontPx * 0.16f, 8f)
    fun textPaddingBottom(fontPx: Float): Float = max(fontPx * 0.34f, 14f)

    /** 副字幕行高默认比例。 */
    fun subtitleDefaultLineHeight(fontPx: Float): Float = fontPx * 1.28f

    fun subtitlePaddingTop(fontPx: Float, isSecondary: Boolean): Float =
        if (isSecondary) fontPx * SECONDARY_TRACK_GAP_EM else max(fontPx * 0.45f, 7f)

    fun subtitlePaddingBottom(fontPx: Float): Float = max(fontPx * 0.18f, 5f)

    /** 副字幕轨道字号：第二轨 0.88。 */
    fun subtitleTrackFontPx(translationFontPx: Float, isSecondary: Boolean): Float =
        if (isSecondary) translationFontPx * SECONDARY_TRACK_SIZE_FACTOR else translationFontPx

    /** 垂直安全余量：测量行高时 ceil(glyphHeight + 2)。 */
    fun measuredLineHeight(glyphHeightPx: Float, defaultLineHeightPx: Float): Float =
        if (glyphHeightPx > 0f) max(defaultLineHeightPx, ceil(glyphHeightPx + 2f)) else defaultLineHeightPx

    /** Unicode 码点级字素切分（本仓库既有近似，与 SemanticLayout 同一实现）。 */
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
