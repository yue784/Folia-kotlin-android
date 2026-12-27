package dev.folia.data.online

import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.model.TimedLine

/** LRC 时间戳：`[mm:ss]` / `[mm:ss.xx]` / `[mm:ss:xx]`。 */
private val LRC_TIMESTAMP = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")

/**
 * LRC 文本 → 时间轴。
 *
 * 一行多个时间戳时展开成多行（副歌复用同一句），最后按时间排序。
 * 平台之间只有「歌词放在哪个字段」不同，时间轴格式是同一套，所以解析收在这里，
 * 酷狗与网易云共用。
 */
internal fun parseLrcLines(text: String): List<TimedLine> {
    val lines = ArrayList<TimedLine>()
    text.lineSequence().forEach { rawLine ->
        // 行首的双括号 / 整秒时间戳先归一（与解析器共用同一套规则）。
        val line = LyricParsers.normalizeLrcLineHeads(rawLine)
        val stamps = LRC_TIMESTAMP.findAll(line).toList()
        if (stamps.isEmpty()) return@forEach
        val content = line.substring(stamps.last().range.last + 1).trim()
        if (content.isEmpty()) return@forEach
        stamps.forEach { match ->
            val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
            val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
            val fractionRaw = match.groupValues[3]
            val fraction = when (fractionRaw.length) {
                0 -> 0L
                1 -> fractionRaw.toLong() * 100
                2 -> fractionRaw.toLong() * 10
                else -> fractionRaw.take(3).toLong()
            }
            lines += TimedLine(minutes * 60_000 + seconds * 1000 + fraction, content)
        }
    }
    return lines.sortedBy { it.timeMs }
}
