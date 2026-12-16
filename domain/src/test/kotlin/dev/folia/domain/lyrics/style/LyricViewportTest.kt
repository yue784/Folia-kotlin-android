package dev.folia.domain.lyrics.style

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 横竖屏度量 [LyricViewport] 的纯逻辑测试。
 *
 * 数值对着 LyricStage 的真实内容框：竖屏 345×632、横屏 788×253。
 */
class LyricViewportTest {

    @Test
    fun `phone portrait is narrow and applies width compact`() {
        val vp = LyricViewport.PHONE_PORTRAIT
        assertTrue(vp.portrait)
        assertFalse(vp.landscape)
        assertTrue(vp.narrowPortrait)
        assertFalse(vp.shortLandscape)
        assertEquals(0.72f, vp.portraitCompact, 0.001f)
        assertEquals(345f / 520f, vp.horizontalCompact, 0.001f)
        assertEquals(1f, vp.landscapeHeightCompact, 0.001f)
    }

    @Test
    fun `phone landscape is short and applies height compact only`() {
        val vp = LyricViewport.PHONE_LANDSCAPE
        assertTrue(vp.landscape)
        assertTrue(vp.shortLandscape)
        assertFalse(vp.narrowPortrait)
        assertEquals(1f, vp.portraitCompact, 0.001f)
        assertEquals(1f, vp.horizontalCompact, 0.001f)
        assertEquals(0.62f, vp.landscapeHeightCompact, 0.004f)
    }

    @Test
    fun `wide tablet landscape is not compact`() {
        val vp = LyricViewport(1100f, 620f)
        assertTrue(vp.landscape)
        assertFalse(vp.shortLandscape)
        assertEquals(1f, vp.landscapeHeightCompact, 0.001f)
        assertEquals(1f, vp.compact, 0.001f)
    }

    @Test
    fun `compact never goes below its floor on tiny boxes`() {
        val tiny = LyricViewport(120f, 90f)
        // 横屏：横向字宽按宽度走，不额外收幅；纵向按高度收到下限。
        assertEquals(1f, tiny.horizontalCompact, 0.001f)
        assertEquals(0.62f, tiny.landscapeHeightCompact, 0.001f)
        assertEquals(0.78f, tiny.compact, 0.001f)
        val tinyPortrait = LyricViewport(120f, 400f)
        assertEquals(0.72f, tinyPortrait.portraitCompact, 0.001f)
        assertEquals(0.62f, tinyPortrait.horizontalCompact, 0.001f)
        assertEquals(0.86f, tinyPortrait.compact, 0.001f)
    }

    @Test
    fun `fit scale is limited by the tightest axis`() {
        val vp = LyricViewport(788f, 253f)
        // 宽度富余、高度只够一半 → 按高度收。
        assertEquals(0.5f, vp.fitScale(320f, 506f), 0.001f)
        // 高度富余、宽度超了一点 → 按宽度收。
        assertEquals(0.8f, vp.fitScale(985f, 100f), 0.001f)
        // 都放得下 → 1。
        assertEquals(1f, vp.fitScale(300f, 120f), 0.001f)
    }

    @Test
    fun `fit scale respects the floor and ignores non-positive input`() {
        val vp = LyricViewport(100f, 100f)
        assertEquals(0.55f, vp.fitScale(1000f, 1000f, minScale = 0.55f), 0.001f)
        assertEquals(1f, vp.fitScale(0f, 0f), 0.001f)
        assertEquals(1f, vp.fitScale(-1f, 50f), 0.001f)
    }
}
