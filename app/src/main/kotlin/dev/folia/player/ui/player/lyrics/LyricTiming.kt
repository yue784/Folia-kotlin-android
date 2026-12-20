package dev.folia.player.ui.player.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.playback.AudioClock
import kotlin.math.abs

/**
 * 各歌词样式共用的时间/切分工具。
 *
 * 这些函数原先长在莫奈歌词轨里；做第二、第三个样式时发现每个都要同一套「快照时钟 +
 * 二分行定位 + 行内字素时间」，于是提到这里。样式只负责画，不再各写一份二分。
 */

/** 二分找最后一个 `startMs <= clock` 的行；时钟早于第一行时返回 -1。 */
internal fun findLineIndex(lines: List<ParsedLyricLine>, clock: Long): Int {
    var lo = 0
    var hi = lines.lastIndex
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].startMs <= clock) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

/** 一行的「显示结束」时刻：下一行开始之前（最后一行用自身 endMs）。 */
internal fun lineRenderEnd(lines: List<ParsedLyricLine>, index: Int): Long {
    val line = lines.getOrNull(index) ?: return 0L
    return lines.getOrNull(index + 1)?.startMs ?: line.endMs
}

/**
 * 逐帧推进的歌词时钟。
 *
 * 注入 [audioClock]（全应用统一的连续音频时钟）时每帧直接读它：引擎按 50ms 采样并做平滑
 * 修正，读侧拿到的是连续时间，不受播放器快照的离散刷新影响。
 *
 * 没有统一时钟（预览 / 截图测试）时退回「快照锚定 + 逐帧外推」：
 *  - 快照更新**不再重启**外推循环（旧实现每次 50ms 快照都重启，既丢掉一帧，又把已经外推
 *    出去的时间拽回快照值）；
 *  - 只有暂停中 seek 或偏差超过 [CLOCK_RESYNC_MS] 的大跳（seek / 切歌）才重锚。
 *
 * 返回 `State<Long>` 而不是解包后的值：调用方应在绘制 / 图层阶段读取它，
 * 这样每帧只重绘、不重组。
 */
@Composable
internal fun rememberLyricClock(
    positionMs: Long,
    playing: Boolean,
    audioClock: AudioClock? = null,
): State<Long> {
    val state = remember { mutableStateOf(positionMs) }
    LaunchedEffect(audioClock, playing) {
        state.value = audioClock?.positionMs() ?: positionMs
        if (!playing) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (audioClock != null) {
                    state.value = audioClock.positionMs()
                } else if (last != 0L) {
                    state.value += (now - last) / 1_000_000L
                }
                last = now
            }
        }
    }
    // 没有统一音频时钟时（预览 / 截图测试）才用快照兜底「暂停中 seek」与「大跳」：
    // 播放中的小幅滞后交给上面的逐帧外推。有 audioClock 时快照位置完全不用——否则每次
    // 状态翻转（暂停→播放）或调用方把 positionMs 置零做节流，都会把时钟短暂拽回快照值。
    LaunchedEffect(positionMs, audioClock) {
        if (audioClock != null) return@LaunchedEffect
        if (!playing) {
            state.value = positionMs
        } else if (abs(positionMs - state.value) > CLOCK_RESYNC_MS) {
            state.value = positionMs
        }
    }
    return state
}

/** 快照与逐帧外推值偏差超过它才视为 seek / 切歌（与 LyricPlaybackClock 同语义）。 */
private const val CLOCK_RESYNC_MS = 350L

/**
 * 行内字符时间轴：把 `ParsedLyricWord` 的时间按字均分到每个 UTF-16 单元。
 *
 * LRC 多数字幕只有行级时间，增强 LRC / QRC / TTML 才有逐字；没有逐字时按行时长均分，
 * 视觉上等同均匀推进——这也是上游 `graphemeTimings` 在没有逐字数据时的退化行为。
 */
internal class CharTimeline(
    val text: String,
    private val starts: LongArray,
    private val ends: LongArray,
) {
    fun startAt(index: Int): Long = starts.getOrElse(index) { 0L }

    fun endAt(index: Int): Long = ends.getOrElse(index) { 0L }

    companion object {
        fun of(line: ParsedLyricLine, renderEnd: Long = line.endMs): CharTimeline {
            if (line.words.isEmpty()) {
                val text = line.text
                val starts = LongArray(text.length)
                val ends = LongArray(text.length)
                val span = (renderEnd - line.startMs).coerceAtLeast(1L)
                val n = text.length.coerceAtLeast(1)
                for (i in text.indices) {
                    starts[i] = line.startMs + span * i / n
                    ends[i] = line.startMs + span * (i + 1) / n
                }
                return CharTimeline(text, starts, ends)
            }
            val sb = StringBuilder()
            val starts = ArrayList<Long>()
            val ends = ArrayList<Long>()
            for (word in line.words) {
                val span = (word.endMs - word.startMs).coerceAtLeast(1L)
                val n = word.text.length.coerceAtLeast(1)
                for (i in word.text.indices) {
                    starts += word.startMs + span * i / n
                    ends += word.startMs + span * (i + 1) / n
                }
                sb.append(word.text)
            }
            return CharTimeline(sb.toString(), starts.toLongArray(), ends.toLongArray())
        }
    }
}

/** 一个可独立点亮/动画的最小单位。`charStart` 是它在整行文本里的起始下标。 */
internal data class LyricToken(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val charStart: Int,
)

/** 一行拆成的 token 序列 + 原文。拉丁字母/数字/撇号连成一个 token，CJK 逐字。 */
internal class LyricTokens(
    val text: String,
    val tokens: List<LyricToken>,
) {
    companion object {
        fun of(line: ParsedLyricLine, renderEnd: Long = line.endMs): LyricTokens {
            val timeline = CharTimeline.of(line, renderEnd)
            val text = timeline.text
            val tokens = ArrayList<LyricToken>(text.length)
            var i = 0
            while (i < text.length) {
                val c = text[i]
                // 连续的拉丁字母 / 数字 / 撇号当作一个 token：英文歌词按字母弹跳会很碎。
                if (isLatinWordChar(c) && c.code < 0x3000) {
                    var j = i
                    while (j < text.length && isLatinWordChar(text[j]) && text[j].code < 0x3000) j++
                    tokens += LyricToken(
                        text = text.substring(i, j),
                        startMs = timeline.startAt(i),
                        endMs = timeline.endAt(j - 1),
                        charStart = i,
                    )
                    i = j
                } else {
                    tokens += LyricToken(
                        text = text.substring(i, i + 1),
                        startMs = timeline.startAt(i),
                        endMs = timeline.endAt(i),
                        charStart = i,
                    )
                    i++
                }
            }
            return LyricTokens(text, tokens)
        }

        private fun isLatinWordChar(c: Char): Boolean =
            c.isLetterOrDigit() || c == '\'' || c == '’'
    }
}

/**
 * 逐字入场进度：0 = 还没出现（**不绘制**），1 = 已就位。
 *
 * 字不是「先摆好再变亮」，而是快到它时才存在：提前 [leadMs] 开始、[durMs] 内
 * 从右侧压扁着飞进来展开。返回 easeOutCubic，前段快、后段收。
 */
internal fun charEnter(
    now: Long,
    startMs: Long,
    leadMs: Long = 60L,
    durMs: Float = 420f,
): Float {
    val raw = ((now - startMs + leadMs) / durMs).coerceIn(0f, 1f)
    val inv = 1f - raw
    return 1f - inv * inv * inv
}

/**
 * 确定性伪随机：同一条歌词每次进画面都长在同一个位置。
 *
 * 用 `sin` 哈希而不是 `Random`——后者每次重组都换，词句会在屏幕上乱跳。
 */
internal fun seededRandom(seed: Long, offset: Int): Float {
    val x = kotlin.math.sin(seed * 1000.0 + offset) * 10000.0
    return (x - kotlin.math.floor(x)).toFloat()
}
