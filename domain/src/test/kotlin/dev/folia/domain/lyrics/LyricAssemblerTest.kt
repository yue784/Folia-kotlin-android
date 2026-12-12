package dev.folia.domain.lyrics

import dev.folia.domain.model.TimedLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 歌词装配器的规格验收：在线行级歌词 → 带逐字时间轴的 [ParsedLyrics]。
 */
class LyricAssemblerTest {

    @Test
    fun `行级歌词被铺成单调递增的逐字轴`() {
        val lines = listOf(
            TimedLine(0, "hello world"),
            TimedLine(2_000, "second line"),
        )
        val parsed = LyricAssembler.fromTimedLines(lines)

        assertEquals(2, parsed.lines.size)
        assertTrue(parsed.isWordByWord)
        val words = parsed.lines.first().words
        assertTrue("应铺出逐字: ${words.size}", words.size >= 2)
        // 逐字起点单调不减，且落在行区间内。
        var prev = Long.MIN_VALUE
        for (w in words) {
            assertTrue(w.startMs >= prev)
            assertTrue(w.startMs >= 0)
            assertTrue(w.endMs >= w.startMs)
            prev = w.startMs
        }
    }

    @Test
    fun `全局偏移同时作用于行与逐字`() {
        val lines = listOf(TimedLine(1_000, "abc"))
        val parsed = LyricAssembler.fromTimedLines(lines, offsetMs = 500)
        val line = parsed.lines.single()
        assertEquals(1_500L, line.startMs)
        assertEquals(1_500L, line.words.first().startMs)
    }

    @Test
    fun `已有逐字的行不被覆盖`() {
        val words = listOf(
            ParsedLyricWord("你", 0, 100),
            ParsedLyricWord("好", 100, 200),
        )
        val line = ParsedLyricLine(0, 200, "你好", words = words)
        assertEquals(line, LyricAssembler.estimateWords(line))
    }

    @Test
    fun `行级歌词补字`() {
        val line = ParsedLyricLine(0, 1_000, "ab cd")
        val filled = LyricAssembler.estimateWords(line)
        assertTrue(filled.words.isNotEmpty())
    }

    @Test
    fun `空歌词返回空结果`() {
        val parsed = LyricAssembler.fromTimedLines(emptyList())
        assertTrue(parsed.lines.isEmpty())
    }
}
