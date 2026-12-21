package dev.folia.domain.lyrics.tempera

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.ParsedLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 凝彩：行上的保存分词 / icu-folia 预切必须进入 `TemperaSourceLine` 并驱动段切分，
 * 且缓存指纹能看到分词变化（否则重分词后节目不重编译）。
 */
class TemperaSegmentationTest {

    private fun line(text: String, wordSegments: List<String>? = null, auto: List<String>? = null) =
        ParsedLyricLine(
            startMs = 0,
            endMs = 2_000,
            text = text,
            words = text.mapIndexed { i, c -> ParsedLyricWord(c.toString(), i * 100L, i * 100L + 99L) },
            wordSegments = wordSegments,
            autoWordSegments = auto,
        )

    @Test
    fun `saved segmentation drives tempera segments`() {
        val lyrics = ParsedLyrics(
            lines = listOf(line("星光落在海面", wordSegments = listOf("星光", "落在", "海面"))),
            isWordByWord = false,
        )
        val program = TemperaProgramCompiler.compile(lyrics, "seg")
        val segments = program.paragraphs.flatMap { it.lines }.first { it.sourceIndex == 0 }.segments
        assertEquals(listOf("星光", "落在", "海面"), segments.map { it.text })
    }

    @Test
    fun `sourceLine keeps both segmentation fields`() {
        val source = TemperaProgramCompiler.sourceLine(
            0,
            line("星光落在海面", wordSegments = listOf("星", "光落在", "海面"), auto = listOf("星光", "落在", "海面")),
        )
        assertEquals(listOf("星", "光落在", "海面"), source.wordSegments)
        assertEquals(listOf("星光", "落在", "海面"), source.autoWordSegments)
    }

    @Test
    fun `wordSegmentationKey sees saved split changes`() {
        val a = TemperaProgramCompiler.sourceLine(0, line("星光落在海面", wordSegments = listOf("星光", "落在", "海面")))
        val b = TemperaProgramCompiler.sourceLine(0, line("星光落在海面", wordSegments = listOf("星", "光落", "在海面")))
        val keyA = dev.folia.domain.lyrics.LyricWordSegmentation.wordSegmentationKey(a.wordSegments, a.autoWordSegments)
        val keyB = dev.folia.domain.lyrics.LyricWordSegmentation.wordSegmentationKey(b.wordSegments, b.autoWordSegments)
        assertEquals("2,2,2", keyA)
        assertTrue(keyA != keyB)
    }
}
