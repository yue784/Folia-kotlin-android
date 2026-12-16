package dev.folia.domain.lyrics

/**
 * 歌词解析结果的领域模型。
 *
 * 对应上游 `types.ts` 的 `LyricData` / `Line` / `Word`，但时间统一用**毫秒 Long**
 * （上游用秒 Float；本仓库既有 [dev.folia.domain.model.TimedLine] 也是毫秒）。
 *
 * 只保留「本地识别」需要的字段：逐字时间轴、翻译、注音。渲染层（Lattice）目前只消费
 * 行级文本，故事后可用 [toTimedLines] 降级成交付给 UI 的 `TimedLine`。
 */
data class ParsedLyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

data class ParsedLyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val translation: String? = null,
    val romanization: String? = null,
    val words: List<ParsedLyricWord> = emptyList(),
    /** 段落标记（上游 `Line.songPart`，TTML 的 `songPart` 属性），如 "chorus"。 */
    val songPart: String? = null,
    /** 副歌标记（上游 `Line.isChorus`）：songPart == "chorus"（chorusOrigin='source' 分支）。 */
    val isChorus: Boolean = false,
    /** 用户保存的手动分词边界（上游 `Line.wordSegments`）；null / 拼接不等于 [text] 时忽略。 */
    val wordSegments: List<String>? = null,
    /** icu-folia 预切分词（上游 `Line.autoWordSegments`）；手动分词无效时使用。 */
    val autoWordSegments: List<String>? = null,
)

data class ParsedLyrics(
    val lines: List<ParsedLyricLine>,
    val isWordByWord: Boolean,
)
