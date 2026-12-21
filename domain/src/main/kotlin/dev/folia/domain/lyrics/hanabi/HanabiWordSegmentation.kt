package dev.folia.domain.lyrics.hanabi

import dev.folia.domain.lyrics.LyricWordSegmentation

/**
 * 上游 `utils/lyrics/wordSegmentation.ts` 的花火侧薄封装。
 *
 * 真正的分词实现已抽到公共的 [LyricWordSegmentation]，与 Classic / Partita / Sonnet /
 * Tempera / Nebbia / Lumiere 共用同一优先级（保存分词 → icu-folia 预切 → 自动分词）。
 * 保留本对象只是为了让花火既有调用点与测试不回归。
 */
object HanabiWordSegmentation {

    /** 上游 `isWordLikeText`。 */
    fun isWordLikeText(text: String): Boolean = LyricWordSegmentation.isWordLikeText(text)

    /** 上游 `hasLetters`。 */
    fun hasLetters(text: String): Boolean = LyricWordSegmentation.hasLetters(text)

    /** 自动分词（icu-folia → ICU → 启发式）。 */
    fun segmentTextWords(text: String): List<LyricWordSegmentation.Segment> =
        LyricWordSegmentation.segmentTextWords(text)

    /** 上游 `segmentsFromBoundaries`。 */
    fun segmentsFromBoundaries(boundaries: List<String>): List<LyricWordSegmentation.Segment> =
        LyricWordSegmentation.segmentsFromBoundaries(boundaries)

    /** 上游 `isValidWordSegmentation`。 */
    fun isValidWordSegmentation(text: String, boundaries: List<String>?): Boolean =
        LyricWordSegmentation.isValidWordSegmentation(text, boundaries)

    /** 上游 `splitEdgeWhitespace`。 */
    fun splitEdgeWhitespace(boundaries: List<String>): List<String> =
        LyricWordSegmentation.splitEdgeWhitespace(boundaries)

    /** 一行歌词的词切分：手动分词 → icu-folia 预切 → 自动分词。 */
    fun segmentLyricWords(line: HanabiLine): List<LyricWordSegmentation.Segment> =
        LyricWordSegmentation.segmentLyricWords(line.text, line.wordSegments, line.autoWordSegments)
}
