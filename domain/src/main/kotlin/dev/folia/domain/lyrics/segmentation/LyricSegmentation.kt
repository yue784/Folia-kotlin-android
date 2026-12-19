package dev.folia.domain.lyrics.segmentation

import dev.folia.domain.lyrics.ParsedLyricLine

/**
 * 每首歌分词记录的数据形态（对应上游 `types/lyricSegmentation.ts` 与
 * `utils/lyrics/lyricSegmentationRecord.ts`）。
 *
 * 记录以 `songKey` 归档，内部用「行 key → 该行的词边界数组」索引；边界数组拼起来必须与该行
 * 原文逐字符一致，否则视为过期数据忽略（[LyricSegmentation.isValidBoundaries]）。
 */
enum class LyricSegmentationSource(val wire: String) {
    AI("ai"),
    MANUAL("manual");

    companion object {
        fun fromWire(value: String?): LyricSegmentationSource? =
            entries.firstOrNull { it.wire == value }
    }
}

data class LyricSegmentationRecord(
    val songKey: String,
    val updatedAt: Long,
    val source: LyricSegmentationSource,
    /**
     * 行 key（[LyricSegmentation.lineKey]）→ 该行的词边界数组。
     * 未出现的行保持默认分词（ICU）。
     */
    val lines: Map<String, List<String>>,
    val version: Int = RECORD_VERSION,
) {
    companion object {
        const val RECORD_VERSION = 1
    }
}

/**
 * 上游 `lyricSegmentationRecord.ts` 的纯逻辑部分：行 key、校验、把记录贴到歌词行、计数。
 */
object LyricSegmentation {

    /**
     * 行身份：`startMs|fullText`。
     *
     * 刻意不用行下标：歌词来源或时间轴偏移一变，同一句的时间就不同，记录自然对不上——
     * 正是想要的（给另一份歌词做的分词不该错位贴到这份上）。
     * 上游是 `${Math.round(startTime * 1000)}|${fullText}`；本端 [ParsedLyricLine.startMs] 已是毫秒。
     */
    fun lineKey(startMs: Long, text: String): String = "$startMs|$text"

    fun lineKey(line: ParsedLyricLine): String = lineKey(line.startMs, line.text)

    /** 边界拼回去必须与原文逐字符一致（上游 `isValidWordSegmentation`）。 */
    fun isValidBoundaries(text: String, boundaries: List<String>?): Boolean =
        !boundaries.isNullOrEmpty() && boundaries.joinToString("") == text

    /**
     * 把保存的分词记录贴到仍匹配的歌词行上（上游 `applyLyricWordSegmentation`）。
     *
     * 没有任何一行命中时返回原列表（同一引用），调用方可据此免去一次刷新。
     */
    fun apply(lines: List<ParsedLyricLine>, record: LyricSegmentationRecord?): List<ParsedLyricLine> {
        if (record == null || record.lines.isEmpty()) return lines
        var changed = false
        val out = lines.map { line ->
            val boundaries = record.lines[lineKey(line)]
            if (!isValidBoundaries(line.text, boundaries)) {
                line
            } else {
                changed = true
                line.copy(wordSegments = boundaries)
            }
        }
        return if (changed) out else lines
    }

    /** 记录命中的行数（上游 `countAppliedSegmentationLines`）。 */
    fun countApplied(lines: List<ParsedLyricLine>, record: LyricSegmentationRecord?): Int {
        if (record == null) return 0
        return lines.count { line -> isValidBoundaries(line.text, record.lines[lineKey(line)]) }
    }

    /** 旧记录按 key 取边界；对不上原文时返回 null。 */
    fun boundariesOf(line: ParsedLyricLine, record: LyricSegmentationRecord?): List<String>? {
        val boundaries = record?.lines?.get(lineKey(line)) ?: return null
        return if (isValidBoundaries(line.text, boundaries)) boundaries else null
    }
}
