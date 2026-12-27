package dev.folia.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 对齐上游 `PreviewPlaceholder.ts` 的内置预览样歌数据。 */
class PreviewPlaceholderTest {

    @Test
    fun defaultMatchesMajorSample() {
        val s = PreviewPlaceholder.DEFAULT
        assertEquals("default", s.id)
        assertEquals("神文之诗", s.title)
        assertEquals(14_400L, s.loopDurationMs)
        assertEquals(6_000L, PreviewPlaceholder.posterTimeMs(s))
        assertEquals(4, s.lyrics.lines.size)
        assertTrue(s.lyrics.isWordByWord)

        val first = s.lyrics.lines[0]
        assertEquals(700L, first.startMs)
        assertEquals(3_600L, first.endMs)
        assertEquals("詩情を持たずとも、あなたを現実へと導くその神文の詩を紡ぐ。", first.text)
        assertEquals("编织那没有诗意，却能将你带到现实的神文之诗。", first.translation)
        assertEquals("Shijō o motazu tomo, anata o genjitsu e to michibiku sono shinbun no shi o tsumugu.", first.romanization)
        assertEquals(first.text.length, first.words.size)
        assertEquals("詩", first.words.first().text)
        assertEquals(700L, first.words.first().startMs)
        assertEquals(3_600L, first.words.last().endMs)

        val second = s.lyrics.lines[1]
        assertEquals(4_200L, second.startMs)
        assertEquals(7_200L, second.endMs)
        assertEquals("Weave that prosaic divine poem that leads you to reality.", second.text)
        assertEquals(listOf("Weave", "that", "prosaic", "divine", "poem", "that", "leads", "you", "to", "reality."), second.words.map { it.text })
        assertEquals(4_200L, second.words.first().startMs)
        assertEquals(7_200L, second.words.last().endMs)

        val last = s.lyrics.lines[3]
        assertEquals(11_500L, last.startMs)
        assertEquals(14_400L, last.endMs)
        assertEquals("Biānzhī nà méiyǒu shīyì, què néng jiāng nǐ dài dào xiànshí de shénwén zhī shī.", last.romanization)
    }

    @Test
    fun reservedMatchesMajorSample() {
        val s = PreviewPlaceholder.RESERVED
        assertEquals("reserved", s.id)
        assertEquals("野芝麻", s.title)
        assertEquals(13_600L, s.loopDurationMs)
        assertEquals(4, s.lyrics.lines.size)
        assertEquals("You and the others who think", s.lyrics.lines[0].text)
        assertEquals("一切冰冷的事物。", s.lyrics.lines[3].text)
        assertEquals("all that is cold.", s.lyrics.lines[3].translation)
    }
}
