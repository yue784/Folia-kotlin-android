package dev.folia.player.ui.player.monet

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.player.ui.player.lyrics.CharTimeline
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 字符时间轴：逐字数据优先、行级均分退化、空行兜底。
 *
 * 这张表驱动「逐字点亮 + 弹跳」：每个字在自己的 [CharTimeline.startAt] 时刻点亮，
 * 所以这里只断言起止时刻，不再测「扫到第几个像素」。
 */
class CharTimelineTest {

    private fun line(
        startMs: Long,
        endMs: Long,
        text: String,
        words: List<ParsedLyricWord> = emptyList(),
    ) = ParsedLyricLine(startMs = startMs, endMs = endMs, text = text, words = words)

    @Test
    fun `无逐字数据时按行时长均分`() {
        val timeline = CharTimeline.of(line(0, 3_000, "一二三"))
        assertEquals("一二三", timeline.text)
        // 0~1000「一」，1000~2000「二」，2000~3000「三」。
        assertEquals(0L, timeline.startAt(0))
        assertEquals(1_000L, timeline.endAt(0))
        assertEquals(1_000L, timeline.startAt(1))
        assertEquals(2_000L, timeline.endAt(1))
        assertEquals(2_000L, timeline.startAt(2))
        assertEquals(3_000L, timeline.endAt(2))
    }

    @Test
    fun `逐字数据优先于行级均分`() {
        // 「一二」整行 0~4000，但逐字给出「一」只有 500ms：应按逐字走。
        val timeline = CharTimeline.of(
            line(
                0, 4_000, "一二",
                words = listOf(
                    ParsedLyricWord("一", 0, 500),
                    ParsedLyricWord("二", 500, 4_000),
                ),
            ),
        )
        assertEquals(0L, timeline.startAt(0))
        assertEquals(500L, timeline.endAt(0))
        assertEquals(500L, timeline.startAt(1))
        assertEquals(4_000L, timeline.endAt(1))
    }

    @Test
    fun `词内多字仍按字均分`() {
        val timeline = CharTimeline.of(
            line(0, 1_000, "ab", words = listOf(ParsedLyricWord("ab", 0, 1_000))),
        )
        // 一个词两个字均分 500ms。
        assertEquals(0L, timeline.startAt(0))
        assertEquals(500L, timeline.endAt(0))
        assertEquals(500L, timeline.startAt(1))
        assertEquals(1_000L, timeline.endAt(1))
    }

    @Test
    fun `空行不会崩`() {
        val timeline = CharTimeline.of(line(0, 1_000, ""))
        assertEquals("", timeline.text)
        // 越界一律兜底成 0，调用方不必自己判空。
        assertEquals(0L, timeline.startAt(0))
        assertEquals(0L, timeline.endAt(0))
    }
}
