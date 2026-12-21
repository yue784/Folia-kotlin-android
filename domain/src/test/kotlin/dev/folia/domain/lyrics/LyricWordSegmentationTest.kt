package dev.folia.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 公共分词入口（`LyricWordSegmentation`）的规格验收：
 * 保存分词 → icu-folia 预切 → 自动分词的优先级、边缘空白拆分、失效回退与缓存指纹。
 */
class LyricWordSegmentationTest {

    @Test
    fun `手动分词优先于预切与自动分词`() {
        val text = "夜空に光る"
        val manual = listOf("夜空", "に", "光る")
        val auto = listOf("夜空に", "光る")
        val segments = LyricWordSegmentation.segmentLyricWords(text, manual, auto)
        assertEquals(manual, segments.map { it.text })
        assertEquals(text, segments.joinToString("") { it.text })
        assertEquals(listOf(0, 2, 3), segments.map { it.index })
        assertEquals(listOf(true, true, true), segments.map { it.isWordLike })
    }

    @Test
    fun `手动分词拼不回原文时退回预切分词`() {
        val text = "夜空に光る"
        val auto = listOf("夜空に", "光る")
        val segments = LyricWordSegmentation.segmentLyricWords(text, listOf("夜空", "光"), auto)
        assertEquals(auto, segments.map { it.text })
        assertEquals(text, segments.joinToString("") { it.text })
    }

    @Test
    fun `预切也失效时退回自动分词且无损`() {
        val text = "hold on, tonight"
        val segments = LyricWordSegmentation.segmentLyricWords(text, null, listOf("别的", "歌词"))
        assertEquals(text, segments.joinToString("") { it.text })
        assertEquals(listOf("hold", "on", "tonight"), segments.filter { it.isWordLike }.map { it.text })
        assertFalse(segments.any { it.text.isEmpty() })
    }

    @Test
    fun `保存分词的边缘空白拆成独立段`() {
        val text = " hold on "
        val segments = LyricWordSegmentation.segmentLyricWords(text, listOf(" hold", " on "), null)
        assertEquals(text, segments.joinToString("") { it.text })
        assertEquals(listOf(" ", "hold", " ", "on", " "), segments.map { it.text })
        assertEquals(listOf(0, 1, 5, 6, 8), segments.map { it.index })
        assertEquals(listOf(false, true, false, true, false), segments.map { it.isWordLike })
    }

    @Test
    fun `segmentsFromBoundaries 给出连续偏移与词性`() {
        val segments = LyricWordSegmentation.segmentsFromBoundaries(listOf("hello", " ", "world!"))
        assertEquals(listOf("hello", " ", "world!"), segments.map { it.text })
        assertEquals(listOf(0, 5, 6), segments.map { it.index })
        assertEquals(listOf(true, false, true), segments.map { it.isWordLike })
    }

    @Test
    fun `isValidWordSegmentation 要求逐字符拼回原文`() {
        assertTrue(LyricWordSegmentation.isValidWordSegmentation("把回忆拼好", listOf("把", "回忆", "拼好")))
        assertFalse(LyricWordSegmentation.isValidWordSegmentation("把回忆拼好", listOf("把", "回忆")))
        assertFalse(LyricWordSegmentation.isValidWordSegmentation("把回忆拼好", emptyList()))
        assertFalse(LyricWordSegmentation.isValidWordSegmentation("把回忆拼好", null))
    }

    @Test
    fun `分词指纹区分保存分词与预切`() {
        assertEquals("2,1,2", LyricWordSegmentation.wordSegmentationKey(listOf("夜空", "に", "光る"), null))
        assertEquals("a3,2", LyricWordSegmentation.wordSegmentationKey(null, listOf("夜空に", "光る")))
        assertEquals("", LyricWordSegmentation.wordSegmentationKey(null, null))
        assertEquals("", LyricWordSegmentation.wordSegmentationKey(emptyList(), null))
        // 保存分词存在时即使同时有预切，也以保存分词为准（与上游 getWordSegmentationKey 一致）。
        assertEquals(
            "2,1,2",
            LyricWordSegmentation.wordSegmentationKey(listOf("夜空", "に", "光る"), listOf("夜空に", "光る")),
        )
    }

    @Test
    fun `行重载读取 wordSegments 与 autoWordSegments`() {
        val line = ParsedLyricLine(
            startMs = 0,
            endMs = 2_000,
            text = "故事的结局",
            wordSegments = listOf("故事", "的结局"),
        )
        assertEquals(listOf("故事", "的结局"), LyricWordSegmentation.segmentLyricWords(line).map { it.text })
        assertEquals("2,3", LyricWordSegmentation.wordSegmentationKey(line))
        val autoOnly = line.copy(wordSegments = null, autoWordSegments = listOf("故事", "的", "结局"))
        assertEquals(listOf("故事", "的", "结局"), LyricWordSegmentation.segmentLyricWords(autoOnly).map { it.text })
        assertEquals("a2,1,2", LyricWordSegmentation.wordSegmentationKey(autoOnly))
    }

    @Test
    fun `自动分词无损覆盖原文并区分标点空白`() {
        val text = "Baby 我想你，"
        val segments = LyricWordSegmentation.segmentTextWords(text)
        assertEquals(text, segments.joinToString("") { it.text })
        assertTrue(segments.any { it.text == " " && !it.isWordLike })
        assertTrue(segments.any { it.text == "，" && !it.isWordLike })
        assertTrue(segments.any { it.text == "Baby" && it.isWordLike })
        assertTrue(segments.any { it.text.isNotEmpty() && it.isWordLike })
    }

    @Test
    fun `hasLetters 与 isWordLikeText 的边界`() {
        assertTrue(LyricWordSegmentation.hasLetters("A1"))
        assertTrue(LyricWordSegmentation.hasLetters("爱"))
        assertFalse(LyricWordSegmentation.hasLetters("，。"))
        assertFalse(LyricWordSegmentation.isWordLikeText("，。 "))
        assertTrue(LyricWordSegmentation.isWordLikeText("爱"))
        assertNull(LyricWordSegmentation.segmentTextWords("").firstOrNull())
    }
}
