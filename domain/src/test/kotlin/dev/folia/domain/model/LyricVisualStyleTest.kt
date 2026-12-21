package dev.folia.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 按词样式清单对齐上游 `usesWordSegmentation`：自动分词 / 保存分词只对这些样式生效。 */
class LyricVisualStyleTest {

    @Test
    fun `usesWordSegmentation matches upstream word styles`() {
        val wordStyles = setOf(
            LyricVisualStyle.CLASSIC,
            LyricVisualStyle.PARTITA,
            LyricVisualStyle.SONNET,
            LyricVisualStyle.TEMPERA,
            LyricVisualStyle.NEBBIA,
            LyricVisualStyle.LUMIERE,
            LyricVisualStyle.HANABI,
        )
        LyricVisualStyle.entries.forEach { style ->
            if (style in wordStyles) {
                assertTrue("$style 应按词排版", style.usesWordSegmentation)
            } else {
                assertFalse("$style 不应触发自动分词", style.usesWordSegmentation)
            }
        }
    }

    @Test
    fun `auto segmentation gate follows usesWordSegmentation`() {
        // 上游 classic / partita / sonnet / tempera / nebbia / lumiere / hanabi 都是 true；
        // 旧实现只有 HANABI，导致其余六个的自动分词与保存分词都不生效。
        assertTrue(LyricVisualStyle.CLASSIC.usesWordSegmentation)
        assertTrue(LyricVisualStyle.PARTITA.usesWordSegmentation)
        assertTrue(LyricVisualStyle.SONNET.usesWordSegmentation)
        assertTrue(LyricVisualStyle.TEMPERA.usesWordSegmentation)
        assertTrue(LyricVisualStyle.NEBBIA.usesWordSegmentation)
        assertTrue(LyricVisualStyle.LUMIERE.usesWordSegmentation)
        assertTrue(LyricVisualStyle.HANABI.usesWordSegmentation)
        assertFalse(LyricVisualStyle.MONET.usesWordSegmentation)
        assertFalse(LyricVisualStyle.DIORAMA.usesWordSegmentation)
    }
}
