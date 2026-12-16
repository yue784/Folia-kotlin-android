package dev.folia.domain.lyrics.hanabi

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine

/**
 * 花火编译用的歌词行（上游 `types.ts` 的 `Line` 子集），时间统一为秒。
 *
 * 上游 `Line` 还有 translation / romanization / blockIndex 等字段；花火只消费
 * 文本、逐词时间、段落标记与副歌标记，其余不参与编译。
 */
data class HanabiWord(
    val text: String,
    val start: Double,
    val end: Double,
)

data class HanabiLine(
    val start: Double,
    val end: Double,
    val text: String,
    val words: List<HanabiWord>,
    /** 段落标记（TTML `songPart`），如 "chorus"。 */
    val songPart: String? = null,
    val isChorus: Boolean = false,
    /** 用户/解析器给的段落编号（上游 `Line.blockIndex`）。 */
    val blockIndex: Int? = null,
    /** 用户保存的手动分词（上游 `Line.wordSegments`）。 */
    val wordSegments: List<String>? = null,
    /** icu-folia 预切分词（上游 `Line.autoWordSegments`）。 */
    val autoWordSegments: List<String>? = null,
) {
    /** 视觉结束时刻（上游 `getLineRenderEndTime`）。 */
    val renderEnd: Double get() = LyricGraphemeTiming.buildLineRenderHints(
        startMs = (start * 1000).toLong(),
        endMs = (end * 1000).toLong(),
        lastWordEndMs = ((words.lastOrNull()?.end ?: end) * 1000).toLong(),
    ).renderEndMs / 1000.0
}

fun ParsedLyricLine.toHanabiLine(): HanabiLine = HanabiLine(
    start = startMs / 1000.0,
    end = endMs / 1000.0,
    text = text,
    words = words.map { HanabiWord(it.text, it.startMs / 1000.0, it.endMs / 1000.0) },
    songPart = songPart,
    isChorus = isChorus,
    wordSegments = wordSegments,
    autoWordSegments = autoWordSegments,
)

fun List<ParsedLyricLine>.toHanabiLines(): List<HanabiLine> = map { it.toHanabiLine() }
