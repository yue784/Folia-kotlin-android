package dev.folia.domain.lyrics.miro

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.LyricTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.monet.MonetLyricsMath
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.SubtitleContentMode
import dev.folia.domain.model.WordColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

/**
 * 米偌的页时序、手写时间轴、译文互换与字幕轨（上游 `components/visualizer/miro/miroTiming.ts` +
 * `fontStrokes/strokeWriteTiming.ts` + `scenes/engine/lyricPhase.ts`）。
 *
 * 时间统一用毫秒 Double：上游按秒浮点算，转成毫秒保持同样的浮点比例，
 * 又不用在每次运算里来回换算。`Infinity` 沿用 `Double.POSITIVE_INFINITY`。
 *
 * 与上游的已知差异（本端数据模型没有 `estimatedWordTiming` / `syllables` /
 * `alternateTexts`）：
 *  - `hasWordTiming` 只走上游的「与估算词轴逐项比对」分支：词轴与
 *    [LyricTiming.buildTimedWords] 完全一致就视为估算轴（整行均分），否则视为真实字轴；
 *  - `swapLine` 的译文轴没有 syllables 可借，译文行改走整行均分的书写节奏；
 *  - 字幕轨只读 `translation` / `romanization` 直字段（无 `alternateTexts`）。
 */
object MiroTiming {

    /** 上游 `miroPage`：一句一页的显示窗口与入场/退场时长。 */
    data class Page(
        val startMs: Double,
        val endMs: Double,
        val enterMs: Double,
        val exitMs: Double,
        val durationMs: Double,
    )

    /** 上游 `miroPageMotion` 的返回值。 */
    data class PageMotion(val opacity: Float, val lift: Float, val zoom: Float)

    /** 上游 `miroTiming` 展开后的一个字形。 */
    data class Glyph(
        val char: String,
        /** 命中主题词色时的 ARGB（0xAARRGGBB）；未命中为 null。 */
        val color: Long?,
        val startTimeMs: Double,
        val durationMs: Double,
    )

    private const val WRITE_MIN_MS = 300.0
    private const val WRITE_MAX_MS = 1000.0

    private fun clamp01(n: Double): Double = if (n.isNaN()) 0.0 else min(1.0, maxOf(0.0, n))

    private fun ease(n: Double): Double = 0.5 - 0.5 * cos(PI * clamp01(n))

    /** JS 的 `a / b`：分母为 0 时给 ±Infinity（0/0 取 0），避免 Kotlin 的 NaN 传进 opacity。 */
    private fun div(a: Double, b: Double): Double = when {
        b != 0.0 -> a / b
        a > 0.0 -> Double.POSITIVE_INFINITY
        a < 0.0 -> Double.NEGATIVE_INFINITY
        else -> 0.0
    }

    /** 上游 `resolveWriteWindowEnd`：一个字开始后写 clamp(字时长, 0.3, 1.0) 秒。 */
    fun resolveWriteWindowEnd(startMs: Double, endMs: Double): Double =
        startMs + min(WRITE_MAX_MS, maxOf(WRITE_MIN_MS, endMs - startMs))

    /** 上游 `miroPage`。 */
    fun page(line: ParsedLyricLine, nextStartMs: Double = Double.POSITIVE_INFINITY): Page {
        val start = line.startMs.toDouble()
        val endTime = line.endMs.toDouble()
        val end = if (nextStartMs <= endTime + 600.0) nextStartMs else endTime
        val span = maxOf(0.0, end - start)
        return Page(
            startMs = start,
            endMs = end,
            enterMs = min(1000.0 / 6.0, span * 0.3),
            exitMs = min(160.0, span * 0.22),
            durationMs = maxOf(1.0, min(nextStartMs, endTime) - start),
        )
    }

    /** 上游 `miroPageMotion`：入场/退场淡入淡出、起笔上浮、缓慢推近。 */
    fun pageMotion(page: Page, timeMs: Double, still: Boolean = false): PageMotion {
        val elapsed = timeMs - page.startMs
        val visible = elapsed >= 0.0 && timeMs < page.endMs
        val opacity = if (!visible) {
            0f
        } else {
            (ease(div(elapsed, page.enterMs)) * ease(div(page.endMs - timeMs, page.exitMs))).toFloat()
        }
        val lift = if (still) {
            0f
        } else {
            val k = 1.0 - clamp01(elapsed * 3.0 / 1000.0)
            (24.0 * k * k * k).toFloat()
        }
        val zoom = if (still) 1f else (0.94 + 0.1 * clamp01(div(elapsed, page.durationMs))).toFloat()
        return PageMotion(opacity = opacity, lift = lift, zoom = zoom)
    }

    /**
     * 上游 `hasWordTiming`：词轴非空且与本端估算词轴不一致，才算真实逐词轴。
     * （本端解析器无 `estimatedWordTiming` 标记，只能做逐项比对；真实词轴极少与估算完全相等。）
     */
    fun hasWordTiming(line: ParsedLyricLine): Boolean {
        if (line.words.isEmpty()) return false
        val estimated = LyricTiming.buildTimedWords(line.text, line.startMs, line.endMs)
        if (estimated.size != line.words.size) return true
        for (i in line.words.indices) {
            val word = line.words[i]
            val e = estimated[i]
            if (word.text != e.text || word.startMs != e.startMs || word.endMs != e.endMs) return true
        }
        return false
    }

    /**
     * 上游 `miroTiming`：把一行铺成逐字素的起笔时间、书写时长与词色。
     * [wordColors] 为 null 时不做词色匹配（关键字着色关闭）。
     */
    fun timing(
        line: ParsedLyricLine,
        nextStartMs: Double = Double.POSITIVE_INFINITY,
        wordColors: List<WordColor>? = null,
    ): Pair<Page, List<Glyph>> {
        val page = page(line, nextStartMs)
        val start = line.startMs.toDouble()
        val end = min(line.endMs.toDouble(), nextStartMs)
        val span = maxOf(0.0, end - start)
        val finish = min(
            end - min(80.0, span * 0.12),
            page.endMs - page.exitMs - min(40.0, span * 0.05),
        )
        val latestStart = finish - min(120.0, span * 0.4)
        val timed = hasWordTiming(line)
        val source = if (timed) line else line.copy(words = emptyList())
        val raw = LyricGraphemeTiming.buildLineGraphemeTimeline(source)
        if (raw.isEmpty()) return page to emptyList()

        // 书写遍占一行 84% 的时长；空格也计入节拍，短语之间保留停顿。
        val overlap = maxOf(1.35, raw.size * 0.22)
        val step = min(span * 0.84, finish - start) / (raw.size - 1 + overlap)
        val ranges = WordColoring.buildRanges(
            lineText = raw.joinToString("") { it.char },
            wordColors = wordColors.orEmpty(),
            enabled = wordColors != null,
        )
        var offset = 0
        var index = 0
        val glyphs = ArrayList<Glyph>(raw.size)
        for (i in raw.indices) {
            val g = raw[i]
            while (index < ranges.size && ranges[index].endOffset <= offset) index++
            val range = ranges.getOrNull(index)
            offset += g.char.length
            val color = if (range != null && range.startOffset < offset) range.color else null
            val startTime = if (timed) {
                maxOf(start, min(g.startMs.toDouble(), latestStart))
            } else {
                start + i * step
            }
            val writeTime = if (timed) {
                maxOf(
                    resolveWriteWindowEnd(startTime, g.endMs.toDouble()) - startTime,
                    min(1000.0, span * overlap / raw.size),
                )
            } else {
                step * overlap
            }
            val duration = maxOf(1.0, min(writeTime, finish - startTime))
            glyphs += Glyph(
                char = g.char,
                color = color,
                startTimeMs = startTime,
                durationMs = duration,
            )
        }
        return page to glyphs
    }

    /** 上游 `readableMiroText`：至少含一个字母或数字（过滤 "//" 之类的占位）。 */
    private val READABLE = Regex("[\\p{L}\\p{N}]")

    fun readableMiroText(text: String): Boolean = READABLE.containsMatchIn(text)

    /**
     * 上游 `swapMiroLine`：主歌词与译文互换。
     * 译文可读且不同于原文时，主行换成译文、原主行文本放进下方字幕；
     * 本端没有译文音节轴，词表置空（整行均分书写）。
     */
    fun swapLine(line: ParsedLyricLine, nextStartMs: Double?): ParsedLyricLine {
        val text = line.translation?.trim()
        if (text.isNullOrEmpty() || !readableMiroText(text) || text == line.text.trim()) return line
        val endMs = if (nextStartMs != null && nextStartMs.isFinite()) {
            min(line.endMs, nextStartMs.toLong())
        } else {
            line.endMs
        }
        return line.copy(
            text = text,
            words = emptyList(),
            endMs = endMs,
            translation = line.text,
        )
    }

    /** 上游 `lines = swapTranslation ? original.map((item, i) => swapMiroLine(item, original[i+1]?.startTime)) : original`。 */
    fun swapLines(original: List<ParsedLyricLine>, swapTranslation: Boolean): List<ParsedLyricLine> {
        if (!swapTranslation) return original
        return original.mapIndexed { i, item ->
            swapLine(item, original.getOrNull(i + 1)?.startMs?.toDouble())
        }
    }

    /**
     * 上游 `computeLyricPhase(lines, time).lineIndex`：时间落在哪一行（最后一个已开始的行；
     * 第一行之前返回 -1）。间奏/尾奏仍返回上一行，页动效按 `page.end` 自行淡出。
     */
    fun lineIndexAt(lines: List<ParsedLyricLine>, timeMs: Double): Int {
        if (lines.isEmpty()) return -1
        if (timeMs < lines[0].startMs) return -1
        var low = 0
        var high = lines.size - 1
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (lines[middle].startMs <= timeMs) low = middle else high = middle - 1
        }
        return low
    }

    /**
     * 上游 `resolveLyricSubtitleTracks(line, hideTranslationSubtitle ? 'none' : mode, readableMiroText)`。
     * 本端 `SubtitleSettings.visible == false` 对应隐藏开关打开 / 内容档为「不显示」/ 旧 off 档。
     */
    fun subtitleTracks(
        line: ParsedLyricLine,
        contentMode: SubtitleContentMode,
        visible: Boolean,
    ): List<MonetLyricsMath.MonetSubtitleTrack> {
        if (!visible) return emptyList()
        val mode = when (contentMode) {
            SubtitleContentMode.NONE -> MonetLyricsMath.SubtitleMode.NONE
            SubtitleContentMode.TRANSLATION -> MonetLyricsMath.SubtitleMode.TRANSLATION
            SubtitleContentMode.ROMANIZATION -> MonetLyricsMath.SubtitleMode.ROMANIZATION
            SubtitleContentMode.BOTH -> MonetLyricsMath.SubtitleMode.BOTH
        }
        return MonetLyricsMath.resolveMonetSubtitleTracks(line, mode)
            .filter { readableMiroText(it.text) }
    }
}
