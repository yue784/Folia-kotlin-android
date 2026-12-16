package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 花火分词：与上游 `utils/lyrics/wordSegmentation.ts` 的 `segmentLyricWords` 行为一致。
 *
 * 本端没有保存分词 / icu-folia 预切，走自动分词；安卓上是 ICU 词典，桌面 JVM 退回双字启发式。
 * 两种环境下都要求：分段无损拼回原文、标点 / 空白不是词、标点并进前一个词。
 */
class HanabiWordSegmentationTest {

    private fun line(text: String, words: List<HanabiWord> = emptyList()): HanabiLine =
        HanabiLine(start = 0.0, end = 4.0, text = text, words = words)

    @Test
    fun `自动分词无损覆盖原文且给出词粒度分段`() {
        val text = "夜空に光る星たち。"
        val segments = HanabiWordSegmentation.segmentTextWords(text)
        assertEquals(text, segments.joinToString("") { it.text })
        assertTrue("中文/日文应当切成多段：${segments.map { it.text }}", segments.size > 1)
        val last = segments.last()
        assertEquals("。", last.text)
        assertFalse("标点不应是词", last.isWordLike)
        assertTrue("歌词里的汉字应是词", segments.any { it.isWordLike && it.text.length >= 2 })
    }

    @Test
    fun `空白与拉丁词按词切分`() {
        val text = "hold on, tonight"
        val segments = HanabiWordSegmentation.segmentTextWords(text)
        assertEquals(text, segments.joinToString("") { it.text })
        val words = segments.filter { it.isWordLike }.map { it.text }
        assertEquals(listOf("hold", "on", "tonight"), words)
    }

    @Test
    fun `保存的手动分词优先于预切与自动分词`() {
        val text = "夜空に光る"
        val manual = listOf("夜空", "に", "光る")
        val auto = listOf("夜空に", "光る")
        val segments = HanabiWordSegmentation.segmentLyricWords(
            HanabiLine(start = 0.0, end = 4.0, text = text, words = emptyList(), wordSegments = manual, autoWordSegments = auto),
        )
        assertEquals(manual, segments.map { it.text })
        assertEquals(text, segments.joinToString("") { it.text })
    }

    @Test
    fun `手动分词拼不回原文时退回预切分词`() {
        val text = "夜空に光る"
        val auto = listOf("夜空に", "光る")
        val segments = HanabiWordSegmentation.segmentLyricWords(
            HanabiLine(
                start = 0.0, end = 4.0, text = text, words = emptyList(),
                wordSegments = listOf("夜空", "光"), autoWordSegments = auto,
            ),
        )
        assertEquals(auto, segments.map { it.text })
    }

    @Test
    fun `保存分词的边界空白拆成独立段`() {
        val text = " hold on "
        val segments = HanabiWordSegmentation.segmentLyricWords(
            HanabiLine(
                start = 0.0, end = 4.0, text = text, words = emptyList(),
                wordSegments = listOf(" hold", " on "),
            ),
        )
        assertEquals(text, segments.joinToString("") { it.text })
        assertEquals(listOf(" ", "hold", " ", "on", " "), segments.map { it.text })
        assertFalse(segments[0].isWordLike)
        assertTrue(segments[1].isWordLike)
    }

    @Test
    fun `没有保存分词时退回自动分词`() {
        val text = "hold on, tonight"
        val segments = HanabiWordSegmentation.segmentLyricWords(
            HanabiLine(start = 0.0, end = 4.0, text = text, words = emptyList()),
        )
        assertEquals(text, segments.joinToString("") { it.text })
        assertEquals(listOf("hold", "on", "tonight"), segments.filter { it.isWordLike }.map { it.text })
    }

    @Test
    fun `没有逐字时间时切行用分词并标点并入前一个词`() {
        val text = "夜空に光る星たち。"
        val segments = HanabiProgramCompiler.segmentHanabiLine(line(text))
        assertTrue("应当切出多个词", segments.size > 1)
        assertEquals(0, segments.first().startOffset)
        assertEquals(text.length, segments.last().endOffset)
        for (index in 1 until segments.size) {
            assertEquals(segments[index - 1].endOffset, segments[index].startOffset)
        }
        // 「。」并入前一个词：最后一段以「。」结尾，且没有单独的标点段。
        assertTrue(segments.last().endOffset - segments.last().startOffset >= 2)
        assertEquals(text, text.substring(segments.first().startOffset, segments.last().endOffset))
        // 时间按偏移线性分配。
        assertTrue(kotlin.math.abs(segments.first().startTime - 0.0) < 1e-9)
        assertTrue(kotlin.math.abs(segments.last().endTime - 4.0) < 1e-9)
    }
}
