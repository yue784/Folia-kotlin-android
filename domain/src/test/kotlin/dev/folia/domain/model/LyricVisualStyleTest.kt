package dev.folia.domain.model

import org.junit.Assert.assertEquals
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

    @Test
    fun `手写笔画与渲染分辨率键按上游默认值与范围解析`() {
        val base = LyricStyleSettings.fromSettings(emptyMap())
        assertFalse(base.classicHandwriting)
        assertFalse(base.partitaHandwriting)
        assertFalse(base.cadenzaHandwriting)
        assertEquals(5f, base.lumiereFogOctaves, 0.001f)
        assertEquals(2, base.lumiereWindowNeighbors)
        assertTrue(base.lumiereTrails)
        assertEquals("global", base.lumiereRenderScale)
        assertEquals("global", base.cadenzaRenderScale)

        val v = LyricStyleSettings.fromSettings(
            mapOf(
                LyricStyleKeys.CLASSIC_HANDWRITING to "true",
                LyricStyleKeys.PARTITA_HANDWRITING to "true",
                LyricStyleKeys.CADENZA_HANDWRITING to "true",
                LyricStyleKeys.LUMIERE_FOG_OCTAVES to "99",
                LyricStyleKeys.LUMIERE_WINDOW_NEIGHBORS to "1",
                LyricStyleKeys.LUMIERE_TRAILS to "false",
                LyricStyleKeys.LUMIERE_RENDER_SCALE to "1.5",
                LyricStyleKeys.CADENZA_RENDER_SCALE to "0.75",
            ),
        )
        assertTrue(v.classicHandwriting)
        assertTrue(v.partitaHandwriting)
        assertTrue(v.cadenzaHandwriting)
        assertEquals(6f, v.lumiereFogOctaves, 0.001f)
        assertEquals(1, v.lumiereWindowNeighbors)
        assertFalse(v.lumiereTrails)
        assertEquals("1.5", v.lumiereRenderScale)
        assertEquals("0.75", v.cadenzaRenderScale)
    }

    @Test
    fun `SonnetTuning 映射包含纹理分辨率与后处理`() {
        val v = LyricStyleSettings.fromSettings(
            mapOf(
                LyricStyleKeys.SONNET_TEXTURE_RESOLUTION to "2.25",
                LyricStyleKeys.SONNET_POST_PROCESS_ENABLED to "true",
                LyricStyleKeys.SONNET_POST_PROCESS_GRAIN to "0.4",
                LyricStyleKeys.SONNET_POST_PROCESS_VIGNETTE to "1.2",
            ),
        )
        val tuning = v.toSonnetTuning()
        assertEquals(2.25, tuning.textureResolution, 0.001)
        assertTrue(tuning.postProcessEnabled)
        assertEquals(0.4, tuning.postProcessGrain, 0.001)
        assertEquals(1.2, tuning.postProcessVignette, 0.001)
    }
}
