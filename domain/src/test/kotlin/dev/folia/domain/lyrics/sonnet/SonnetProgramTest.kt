package dev.folia.domain.lyrics.sonnet

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.ParsedLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SonnetProgramTest {

    private fun line(start: Long, end: Long, text: String, words: List<ParsedLyricWord> = emptyList()) =
        ParsedLyricLine(startMs = start, endMs = end, text = text, words = words)

    @Test
    fun `compiles paragraphs and shots with valid time ranges`() {
        val lyrics = ParsedLyrics(
            lines = listOf(
                line(0, 2_000, "海风吹过远方"),
                line(3_000, 5_000, "夜色落在窗台上"),
            ),
            isWordByWord = false,
        )
        val program = SonnetProgramCompiler.compile(lyrics, "test")
        assertEquals(2, program.lines.size)
        assertTrue(program.paragraphs.isNotEmpty())
        program.paragraphs.forEach { paragraph ->
            assertTrue(paragraph.shots.isNotEmpty())
            paragraph.shots.forEach { shot ->
                assertTrue(shot.end >= shot.start)
                assertTrue(shot.lineIndices.all { it in program.lines.indices })
                assertTrue(shot.zoom > 0)
            }
        }
        program.lines.forEach { line ->
            assertTrue(line.segments.isNotEmpty())
            line.segments.forEach { segment ->
                assertTrue(segment.glyphs.isNotEmpty())
                segment.glyphs.forEach { glyph ->
                    assertTrue(glyph.end >= glyph.start)
                }
            }
        }
    }

    @Test
    fun `render end never passes the next line start`() {
        val lyrics = ParsedLyrics(
            lines = listOf(
                line(0, 30_000, "很长的一句"),
                line(31_000, 33_000, "下一句"),
            ),
            isWordByWord = false,
        )
        val program = SonnetProgramCompiler.compile(lyrics, "cap")
        assertTrue(program.lines[0].renderEnd <= 31.0)
    }

    @Test
    fun `long gaps split paragraphs`() {
        val lyrics = ParsedLyrics(
            lines = listOf(
                line(0, 2_000, "第一段"),
                line(20_000, 22_000, "第二段"),
            ),
            isWordByWord = false,
        )
        val program = SonnetProgramCompiler.compile(lyrics, "gap")
        assertTrue(program.paragraphs.size >= 2)
    }

    @Test
    fun `compilation is deterministic`() {
        val lyrics = ParsedLyrics(
            lines = listOf(
                line(0, 2_000, "海风吹过远方"),
                line(2_500, 4_500, "夜色落在窗台上"),
                line(5_000, 7_000, "灯火一盏一盏亮起"),
            ),
            isWordByWord = false,
        )
        val first = SonnetProgramCompiler.compile(lyrics, "seed")
        val second = SonnetProgramCompiler.compile(lyrics, "seed")
        assertEquals(first, second)
    }

    @Test
    fun `word timings feed glyph timings`() {
        val words = listOf(
            ParsedLyricWord("海风", 0, 600),
            ParsedLyricWord("吹过", 600, 1_200),
        )
        val lyrics = ParsedLyrics(
            lines = listOf(line(0, 1_200, "海风吹过", words)),
            isWordByWord = true,
        )
        val program = SonnetProgramCompiler.compile(lyrics, "words")
        val glyphs = program.lines.single().segments.flatMap { it.glyphs }
        assertEquals("海风吹过", glyphs.joinToString("") { it.char })
        assertTrue(glyphs.zipWithNext().all { (a, b) -> b.start >= a.start })
        assertFalse(glyphs.first().start < 0.0)
    }

    @Test
    fun `saved segmentation controls sonnet segments`() {
        val text = "星光落在海面"
        val chars = text.mapIndexed { i, c -> ParsedLyricWord(c.toString(), i * 100L, i * 100L + 99L) }
        val lyrics = ParsedLyrics(
            lines = listOf(
                ParsedLyricLine(
                    startMs = 0,
                    endMs = 1_000,
                    text = text,
                    words = chars,
                    wordSegments = listOf("星光", "落在", "海面"),
                ),
            ),
            isWordByWord = false,
        )
        val program = SonnetProgramCompiler.compile(lyrics, "seg")
        assertEquals(listOf("星光", "落在", "海面"), program.lines.single().segments.map { it.text })
    }

    @Test
    fun `saved single segment keeps the whole line as one sonnet segment`() {
        val text = "星光落在海面"
        val chars = text.mapIndexed { i, c -> ParsedLyricWord(c.toString(), i * 100L, i * 100L + 99L) }
        val lyrics = ParsedLyrics(
            lines = listOf(
                ParsedLyricLine(
                    startMs = 0,
                    endMs = 1_000,
                    text = text,
                    words = chars,
                    wordSegments = listOf(text),
                ),
            ),
            isWordByWord = false,
        )
        val program = SonnetProgramCompiler.compile(lyrics, "whole")
        assertEquals(listOf(text), program.lines.single().segments.map { it.text })
    }

    @Test
    fun `autoWordSegments drives sonnet when no saved split`() {
        val text = "星光落在海面"
        val chars = text.mapIndexed { i, c -> ParsedLyricWord(c.toString(), i * 100L, i * 100L + 99L) }
        val lyrics = ParsedLyrics(
            lines = listOf(
                ParsedLyricLine(
                    startMs = 0,
                    endMs = 1_000,
                    text = text,
                    words = chars,
                    autoWordSegments = listOf("星光", "落在", "海面"),
                ),
            ),
            isWordByWord = false,
        )
        val program = SonnetProgramCompiler.compile(lyrics, "auto")
        assertEquals(listOf("星光", "落在", "海面"), program.lines.single().segments.map { it.text })
    }

    @Test
    fun `transition scene seed matches upstream paragraph id`() {
        val lyrics = ParsedLyrics(
            lines = listOf(
                line(0, 2_000, "第一段"),
                line(20_000, 22_000, "第二段"),
            ),
            isWordByWord = false,
        )
        val program = SonnetProgramCompiler.compile(lyrics, "demo")
        assertTrue(program.paragraphs.size >= 2)
        // 上游 hashSonnetSeed(`${program.seed}:${paragraph.id}:transition-frame`)，id = sonnet-p${index}。
        assertEquals(2351658163L, SonnetTransitions.sceneSeed(program, 0))
        assertEquals(2173421990L, SonnetTransitions.sceneSeed(program, 1))
        assertEquals(0L, SonnetTransitions.sceneSeed(program, program.paragraphs.size))
    }
}
