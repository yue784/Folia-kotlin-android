package dev.folia.domain.lyrics.tune

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** 一个字素在像素字体里的落位（上游 `lyrics.ts` 的 `Letter`）。 */
data class TuneLetter(
    val char: String,
    val offset: Int,
    val glyph: TuneGlyph,
    val startTime: Double,
    /** 在整行原文里的 UTF-16 偏移（关键词着色用）；时间轴与文本对不上时为 -1。 */
    val at: Int,
)

/** 预处理后的行：字素时间轴已展开、宽度已排好（上游 `Prepared`）。 */
data class TunePreparedLine(
    val index: Int,
    val start: Double,
    val end: Double,
    val width: Int,
    val letters: List<TuneLetter>,
)

/**
 * 一条横幅：行被折行后的某一段，加上车道规划结果（上游 `planLyrics` 里的 `Banner`）。
 * 用普通类保持引用身份——歌词层按这个对象缓存贴图。
 */
class TuneBanner(
    val index: Int,
    val start: Double,
    val end: Double,
    val width: Int,
    val letters: List<TuneLetter>,
    val spawn: Double,
    val y: Int,
    val lane: Int,
) {
    /** 唱段结束时的左边缘；此后按共享速度向右漂出。 */
    var exit: Double = 0.0
}

/** 车道规划结果（上游 `planLyrics` 的返回值）。 */
class TuneLyricPlan(
    val items: List<TuneBanner>,
    val byIndex: Map<Int, List<TuneBanner>>,
    val speed: Double,
    val height: Int,
    val lanes: Int,
)

/** 某一时刻一条横幅的位置：左边缘（小数格）、已唱字素数（非当前行 -1）、未唱透明度。 */
data class TuneLyricLayout(
    val item: TuneBanner,
    val left: Double,
    val lit: Int,
    val light: Double,
)

/**
 * 像素歌词的预处理、折行、车道规划与逐帧排布
 * （上游 `src/components/visualizer/tune/lyrics.ts` 的 1:1 移植）。
 *
 * 时间统一用**秒（Double）**，与上游公式逐项对齐。
 */
object TuneLyrics {

    private const val CATCH_UP = 0.6
    /** 每屏宽度的滑入秒数：最快时（smoothstep 中段）每秒两屏。 */
    private const val GLIDE = 0.75
    /** 同车道相邻横幅被推挤时保留的间隔（格）。 */
    private const val GAP = 4.0

    private val CLOSING = Regex("[，。、！？：；,.!?:;)\\]}）】」』》〉…~〜ーっッ]")
    // 注意：Java 正则的字符类里 `[` 必须转义（上游 JS 直接写 `[([{…]` 合法）。
    private val OPENING = Regex("[\\[\\({（【「『《〈]")

    private fun isWide(char: String): Boolean = (char.codePointAt(0)) >= 0x2E80

    /** 上游 `prepareLyrics`：跳过纯省略号/空白行，把字素时间轴映射成像素字形序列。 */
    fun prepareLyrics(lines: List<ParsedLyricLine>, font: TunePixelFont): List<TunePreparedLine> {
        val result = ArrayList<TunePreparedLine>()
        lines.forEachIndexed { index, line ->
            if (TuneChar.isOnlyEllipsisOrSpace(line.text)) return@forEachIndexed
            var width = 0
            var cursor = 0
            val letters = ArrayList<TuneLetter>()
            for (timing in LyricGraphemeTiming.buildLineGraphemeTimeline(line)) {
                val char = timing.char
                val found = line.text.indexOf(char, cursor)
                if (found >= 0) cursor = found + char.length
                // 先合成 NFC：分解写的 é / ộ 在字体里是一个字形，单独的标记不是。
                val nfc = Normalizer.normalize(char, Normalizer.Form.NFC)
                var i = 0
                while (i < nfc.length) {
                    val cp = nfc.codePointAt(i)
                    val c = String(Character.toChars(cp))
                    i += Character.charCount(cp)
                    val glyph = font.glyph(c)
                    val offset = width
                    width += glyph.width
                    letters += TuneLetter(
                        char = c,
                        offset = offset,
                        glyph = glyph,
                        startTime = timing.startMs / 1000.0,
                        at = found,
                    )
                }
            }
            result += TunePreparedLine(
                index = index,
                start = line.startMs / 1000.0,
                end = line.endMs / 1000.0,
                width = width,
                letters = letters,
            )
        }
        return result
    }

    private fun breakable(letters: List<TuneLetter>, i: Int): Boolean {
        val before = letters[i - 1].char
        val after = letters[i].char
        if (TuneChar.isSpaceString(after) || CLOSING.containsMatchIn(after) || OPENING.containsMatchIn(before)) return false
        return TuneChar.isSpaceString(before) || isWide(before) || isWide(after)
    }

    /** 一行比屏幕宽时拆成若干宽度相近的横幅，在空格或 CJK 字之间断开（上游 `wrapLine`）。 */
    fun wrapLine(line: TunePreparedLine, max: Int): List<TunePreparedLine> {
        if (line.width <= max || line.letters.size < 2 || max < 1) return listOf(line)
        val cuts = ArrayList<Int>()
        var from = 0
        while (from < line.letters.size - 1 && line.width - line.letters[from].offset > max) {
            val rest = line.width - line.letters[from].offset
            val ideal = line.letters[from].offset + rest / ceil(rest.toDouble() / max)
            var best = -1
            var i = from + 1
            while (i < line.letters.size) {
                val offset = line.letters[i].offset
                if (offset - line.letters[from].offset > max) break
                if (breakable(line.letters, i) &&
                    (best < 0 || abs(offset - ideal) < abs(line.letters[best].offset - ideal))
                ) best = i
                i += 1
            }
            if (best < 0) {
                // 没有可断点：在最后一个仍装得下的字形后切。
                best = from + 1
                while (best + 1 < line.letters.size && line.letters[best + 1].offset - line.letters[from].offset <= max) best += 1
            }
            cuts += best
            from = best
        }
        val bounds = ArrayList<Int>(cuts.size + 2)
        bounds += 0
        bounds += cuts
        bounds += line.letters.size
        val out = ArrayList<TunePreparedLine>()
        for (k in 0 until bounds.size - 1) {
            val end = bounds[k + 1]
            var start = bounds[k]
            while (start < end && TuneChar.isSpaceString(line.letters[start].char)) start += 1
            var stop = end
            while (stop > start && TuneChar.isSpaceString(line.letters[stop - 1].char)) stop -= 1
            if (start == stop) continue
            val left = line.letters[start].offset
            val slice = line.letters.subList(start, stop).map { it.copy(offset = it.offset - left) }
            val last = slice[slice.size - 1]
            out += TunePreparedLine(
                index = line.index,
                start = if (k != 0) slice[0].startTime else line.start,
                end = if (end < line.letters.size) line.letters[end].startTime else line.end,
                width = last.offset + last.glyph.width,
                letters = slice,
            )
        }
        return out
    }

    private fun marginOf(cols: Int): Int = max(2, TuneMath.jsRound(cols * 0.04))

    private fun smooth(k: Double): Double = k * k * (3 - 2 * k)

    /**
     * 所有车道共用同一速度。车道仍忙的行晚入场，并在开口前滑入正位；同车道前方的横幅被推挤（[layoutLyrics]），
     * 所以没有行会被遮住或重叠。`top` 是歌词可用的第一行（有和声行时在它下方）。
     */
    fun planLyrics(song: List<TunePreparedLine>, grid: TuneGrid, height: Int, top: Int = 0): TuneLyricPlan {
        val cols = grid.cols
        val rows = grid.rows
        val margin = marginOf(cols)
        val first = max(ceil(rows * 0.06).toInt(), top)
        val band = max(0, floor(rows * 0.35).toInt() - first)
        val lanes = max(1, min(3, floor((band + 2).toDouble() / (height + 2)).toInt()))
        val pitch = max(height + 1, floor(band.toDouble() / lanes).toInt())
        val available = DoubleArray(lanes) { Double.NEGATIVE_INFINITY }
        val banners = song.flatMap { wrapLine(it, cols - 2 * margin) }
        val total = banners.sumOf { (it.width + 8).toDouble() }
        val span = if (banners.isNotEmpty()) banners.last().start - banners.first().start + 8 else 8.0
        val speed = min(cols * 3 / 13.0, max(cols / 13.0, total * 1.15 / span / lanes))
        val items = ArrayList<TuneBanner>(banners.size)
        for (line in banners) {
            // 提前入场到「唱段开始时装得下的横幅已整条在屏上」。
            val lead = max(0.3 * cols, min((line.width + margin).toDouble(), cols.toDouble()))
            val desired = line.start - lead / speed
            var lane = 0
            for (l in 1 until lanes) {
                if (available[l] < available[lane]) lane = l
            }
            val spawn = max(desired, available[lane])
            val y = first + lane * pitch + max(0, floor((pitch - height) / 2.0).toInt())
            val item = TuneBanner(
                index = line.index,
                start = line.start,
                end = line.end,
                width = line.width,
                letters = line.letters,
                spawn = spawn,
                y = y,
                lane = lane,
            )
            // 滑入一旦完成，就按「提前 `late` 格入场」继续前进：车道上后一条与它保持规划好的间距。
            val after = spawn + (line.width + 8) / speed
            available[lane] = min(after, max(after - lateOf(item, cols, speed) / speed, item.start))
            // 必须加速的行在唱段结束后不能向右跳回。
            item.exit = sungLeft(item, item.end, cols, speed)
            items += item
        }
        val byIndex = LinkedHashMap<Int, MutableList<TuneBanner>>()
        for (item in items) byIndex.getOrPut(item.index) { ArrayList() }.add(item)
        return TuneLyricPlan(items = items, byIndex = byIndex, speed = speed, height = height, lanes = lanes)
    }

    /** 车道让行晚入场时，唱段开始那一刻它比原位靠右多少格。 */
    private fun lateOf(item: TuneBanner, cols: Int, speed: Double): Double {
        val margin = marginOf(cols)
        return max(0.0, cols - (item.start - item.spawn) * speed - max(margin.toDouble(), (cols - item.width - margin).toDouble()))
    }

    /** 滑入到 `now` 已经走了多少格：在唱段开始时结束，距离越远耗时越长。 */
    private fun caughtUp(item: TuneBanner, now: Double, cols: Int, speed: Double): Double {
        val late = lateOf(item, cols, speed)
        val glide = max(CATCH_UP, late / cols * GLIDE)
        return late * smooth(min(1.0, max(0.0, (now - item.start + glide) / glide)))
    }

    /** `now` 时刻横幅的左边缘：漂入（迟到则滑入）、唱段锚定、然后漂出。 */
    private fun leftOf(item: TuneBanner, now: Double, cols: Int, speed: Double): Double {
        if (now < item.start) return cols - (now - item.spawn) * speed - caughtUp(item, now, cols, speed)
        if (now < item.end) return sungLeft(item, now, cols, speed)
        return item.exit - (now - item.end) * speed
    }

    /** 即使窄视口装不下整行，也让正在唱的字留在屏内；随时间绝不右移，起点就是漂入中的横幅位置。 */
    fun sungLeft(item: TuneBanner, now: Double, cols: Int, speed: Double): Double {
        val drift = cols - (now - item.spawn) * speed - caughtUp(item, now, cols, speed)
        val duration = max(0.001, item.end - item.start)
        val progress = min(1.0, max(0.0, (now - item.start) / (duration * 0.9)))
        // 宽度超过屏宽 30% 的横幅在唱段内继续左滑，让行尾进入视野。
        val target = if (item.width > cols * 0.3) cols * 0.7 - (item.width - cols * 0.3) * progress else Double.POSITIVE_INFINITY
        val letter = item.letters.getOrNull(sungCount(item, now) - 1) ?: item.letters[0]
        val right = cols - letter.offset - letter.glyph.width
        return max(-letter.offset.toDouble(), minOf(drift, target, right.toDouble()))
    }

    private fun sungCount(item: TuneBanner, now: Double): Int {
        var count = 0
        while (count < item.letters.size && item.letters[count].startTime <= now) count += 1
        return count
    }

    /** `now` 时刻在屏上的横幅（当前正在唱的一条排最前）；每条车道保持间隔 GAP 的顺序。 */
    fun layoutLyrics(plan: TuneLyricPlan, cols: Int, now: Double, active: Int): List<TuneLyricLayout> {
        // 正在唱的是当前行里已经开始唱的最后一段。
        val parts = plan.byIndex[active] ?: emptyList()
        var current: TuneBanner? = null
        for (part in parts) {
            if (current == null || part.start <= now) current = part
        }
        class MutableEntry(val item: TuneBanner, var left: Double)
        val lanes = List(plan.lanes) { ArrayList<MutableEntry>() }
        for (item in plan.items) {
            val left = leftOf(item, now, cols, plan.speed)
            // 早已离开或还没靠近屏幕：既不显示也不推挤。
            if (left > 2.0 * cols || left + item.width < -cols) continue
            lanes[item.lane] += MutableEntry(item, left)
        }
        val layout = ArrayList<TuneLyricLayout>()
        for (lane in lanes) {
            // 滑入中的横幅推挤它前方的（左侧）横幅；被推的横幅此后随两者漂移保持新间距。
            // 只有在屏幕内的横幅才推：屏幕外规划间距尚不成立（迟到横幅的滑入还没开始）。
            for (i in lane.size - 2 downTo 0) {
                if (lane[i + 1].left < cols) lane[i].left = min(lane[i].left, lane[i + 1].left - lane[i].item.width - GAP)
            }
            for (entry in lane) {
                val left = entry.left
                val item = entry.item
                if (left >= cols || left + item.width < 0) continue
                val sung = item.index == active
                val lit = if (sung && item.start <= now) sungCount(item, now) else -1
                val light = if (sung) 0.5 else 0.3
                val layoutEntry = TuneLyricLayout(item = item, left = left, lit = lit, light = light)
                if (item === current) layout.add(0, layoutEntry) else layout.add(layoutEntry)
            }
        }
        return layout
    }

    /** 清掉每条横幅背后的条带（两侧各多 `pad` 格），让场景字符不会从字形里透出来。 */
    fun clearLyrics(grid: TuneGrid, layout: List<TuneLyricLayout>, height: Int, pad: Int) {
        for (entry in layout) {
            val item = entry.item
            val padStart = floor(entry.left).toInt() - pad
            val padEnd = ceil(entry.left + item.width).toInt() + pad
            for (row in item.y - 1 until item.y + height + 1) {
                if (row < 0 || row >= grid.rows) continue
                val startCol = max(0, padStart)
                val endCol = min(grid.cols, padEnd)
                val start = (row * grid.cols + startCol) * 4
                val end = (row * grid.cols + endCol) * 4
                if (end > start) java.util.Arrays.fill(grid.data, start, end, 0.toByte())
            }
        }
    }
}
