package dev.folia.domain.lyrics.lumiere

import dev.folia.domain.lyrics.hanabi.HanabiLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 绘光的词形/字号层级由公共分词驱动：保存的 `wordSegments` 应改变 `lumiereBuildWords` 的分词区间。 */
class LumiereWordSegmentationTest {

    private fun line(text: String, wordSegments: List<String>? = null, auto: List<String>? = null) =
        HanabiLine(
            start = 0.0,
            end = 4.0,
            text = text,
            words = emptyList(),
            wordSegments = wordSegments,
            autoWordSegments = auto,
        )

    @Test
    fun `saved segmentation drives lumiere word spans`() {
        val text = "星光落在海面"
        val words = lumiereBuildWords(line(text, wordSegments = listOf("星光", "落在", "海面")), lumiereGraphemes(text))
        assertEquals(listOf("星光", "落在", "海面"), words.map { it.text })
        assertEquals(listOf(0 to 2, 2 to 4, 4 to 6), words.map { it.start to it.end })
        assertTrue(words.all { !it.blank })
    }

    @Test
    fun `autoWordSegments drives lumiere when no saved split`() {
        val text = "星光落在海面"
        val words = lumiereBuildWords(line(text, auto = listOf("星光", "落在", "海面")), lumiereGraphemes(text))
        assertEquals(listOf("星光", "落在", "海面"), words.map { it.text })
    }

    @Test
    fun `punctuation pieces are blank and keep grapheme offsets`() {
        val text = "雨落，在窗上"
        val segments = listOf("雨", "落", "，", "在", "窗", "上")
        val words = lumiereBuildWords(line(text, wordSegments = segments), lumiereGraphemes(text))
        assertEquals(text, words.joinToString("") { it.text })
        val punctuation = words.single { it.text == "，" }
        assertTrue(punctuation.blank)
        assertFalse(words.first { it.text == "雨" }.blank)
        assertEquals(2 to 3, punctuation.start to punctuation.end)
    }
}
