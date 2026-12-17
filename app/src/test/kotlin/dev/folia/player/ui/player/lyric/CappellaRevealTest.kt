package dev.folia.player.ui.player.lyric

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CappellaRevealTest {

    private fun line(
        start: Long,
        end: Long,
        text: String,
        words: List<ParsedLyricWord>,
    ) = ParsedLyricLine(startMs = start, endMs = end, text = text, words = words)

    @Test
    fun matchedWordsRevealInOrder() {
        val line = line(
            start = 1_000L,
            end = 5_000L,
            text = "灯火 亮起",
            words = listOf(
                ParsedLyricWord("灯火", 1_000L, 2_500L),
                ParsedLyricWord("亮起", 3_000L, 4_500L),
            ),
        )
        val plan = cappellaRevealPlan(line)
        assertEquals(5, plan.characters.size)
        // 空格跟随后一个词一起出现。
        assertEquals(3_000L, plan.revealTimes[2])
        assertEquals(1_000L, plan.revealTimes[0])
        assertEquals(3_000L, plan.revealTimes[3])
        for (i in 1 until plan.revealTimes.size) {
            assertTrue(plan.revealTimes[i] >= plan.revealTimes[i - 1])
        }
    }

    @Test
    fun unmatchedWordsFallBackToUniformInsteadOfWaitingForLineEnd() {
        // TTML 词文本带换行/多空格，和折叠空白后的 line.text 对不上。
        val line = line(
            start = 2_000L,
            end = 6_000L,
            text = "夜色落在窗台上",
            words = listOf(
                ParsedLyricWord("夜 色", 2_000L, 3_000L),
                ParsedLyricWord("落 在", 3_000L, 4_000L),
            ),
        )
        val plan = cappellaRevealPlan(line)
        assertEquals(7, plan.characters.size)
        // 旧实现会全部压在 line.endMs，整行在唱的过程中一直是空的。
        assertTrue(plan.revealTimes.first() < 6_000L)
        assertTrue(plan.revealTimes.first() <= 2_000L + (6_000L - 2_000L) / 7)
        for (i in 1 until plan.revealTimes.size) {
            assertTrue(plan.revealTimes[i] >= plan.revealTimes[i - 1])
            assertTrue(plan.revealTimes[i] <= 6_000L)
        }
    }

    @Test
    fun emptyWordsStillRevealAcrossLineDuration() {
        val line = line(start = 0L, end = 1_000L, text = "abc", words = emptyList())
        val plan = cappellaRevealPlan(line)
        assertEquals(listOf(0L, 333L, 666L), plan.revealTimes.toList())
        assertTrue(plan.fadeDurationsMs.all { it >= 40 })
    }
}
