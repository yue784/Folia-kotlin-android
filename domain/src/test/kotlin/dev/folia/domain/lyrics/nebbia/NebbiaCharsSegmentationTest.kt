package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import org.junit.Assert.assertEquals
import org.junit.Test

/** 雾笺的词分组走公共分词：保存的 `wordSegments` 应直接决定 `words` 的字符下标分组。 */
class NebbiaCharsSegmentationTest {

    private fun line(text: String, wordSegments: List<String>? = null, auto: List<String>? = null) =
        ParsedLyricLine(
            startMs = 0,
            endMs = 3_000,
            text = text,
            words = text.mapIndexed { i, c -> ParsedLyricWord(c.toString(), i * 100L, i * 100L + 99L) },
            wordSegments = wordSegments,
            autoWordSegments = auto,
        )

    @Test
    fun `saved segmentation groups nebbia words`() {
        val source = NebbiaChars.buildNebbiaLines(
            listOf(line("我会在你身边", wordSegments = listOf("我会", "在", "你身边"))),
            "test",
        ).single()
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4, 5)), source.words)
    }

    @Test
    fun `autoWordSegments groups nebbia words when no saved split`() {
        val source = NebbiaChars.buildNebbiaLines(
            listOf(line("我会在你身边", auto = listOf("我会", "在", "你身边"))),
            "test",
        ).single()
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4, 5)), source.words)
    }

    @Test
    fun `punctuation and whitespace never lose characters`() {
        val source = NebbiaChars.buildNebbiaLines(
            listOf(line("雨落，在窗上", wordSegments = listOf("雨", "落", "，", "在", "窗", "上"))),
            "test",
        ).single()
        // 每个非空字恰好出现在一个词里（标点可以作为独立词，但不能丢字或重复）。
        val flat = source.words.flatten()
        assertEquals(flat.size, flat.toSet().size)
        assertEquals((0 until source.chars.size).filter { source.chars[it].ch.isNotBlank() }, flat.sorted())
        assertEquals(0, source.words.count { it.isEmpty() })
    }
}
