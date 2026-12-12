package dev.folia.domain.lyrics.style

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 字幕档位解析（上游 `subtitleOverlayLayout.ts`）与逐字素发光包络（上游 `wordGlow.ts`）的纯逻辑测试。
 * 期望值全部照源码规则，不做「差不多」的近似。
 */
class SubtitleAndGlowTest {

    // ---- 字幕档位 ----

    @Test
    fun `默认是 translation 单行`() {
        val layout = SubtitleLayout.parse(null)
        assertEquals(listOf(SubtitleLayout.Row.TRANSLATION), layout.rows)
        assertTrue(layout.previewsUpcoming)
        assertEquals(SubtitleLayout.DEFAULT, "translation")
    }

    @Test
    fun `三行档位按顺序解析并允许预览下一句`() {
        val layout = SubtitleLayout.parse("current+romanization+translation")
        assertEquals(
            listOf(
                SubtitleLayout.Row.CURRENT,
                SubtitleLayout.Row.ROMANIZATION,
                SubtitleLayout.Row.TRANSLATION,
            ),
            layout.rows,
        )
        assertTrue(layout.previewsUpcoming)
    }

    @Test
    fun `only 后缀关闭下一句预览`() {
        val layout = SubtitleLayout.parse("translation|only")
        assertEquals(listOf(SubtitleLayout.Row.TRANSLATION), layout.rows)
        assertFalse(layout.previewsUpcoming)
    }

    @Test
    fun `next 只能出现在后续行`() {
        assertEquals(listOf(SubtitleLayout.Row.CURRENT, SubtitleLayout.Row.NEXT), SubtitleLayout.parse("current+next").rows)
        // 首行是 next 非法：回落默认。
        assertEquals(SubtitleLayout.Layout.DEFAULT, SubtitleLayout.parse("next+translation"))
    }

    @Test
    fun `非法档位回落默认`() {
        assertEquals(SubtitleLayout.Layout.DEFAULT, SubtitleLayout.parse("bogus"))
        assertEquals(SubtitleLayout.Layout.DEFAULT, SubtitleLayout.parse("current+current"))
        assertEquals(SubtitleLayout.Layout.DEFAULT, SubtitleLayout.parse("current+a+b+c"))
    }

    // ---- 逐字素发光 ----

    @Test
    fun `字素时间把词时长均分`() {
        val timings = LyricStyleMath.graphemeTimings(1000L, 1600L, 3)
        assertEquals(listOf(1000L to 1200L, 1200L to 1400L, 1400L to 1600L), timings)
    }

    @Test
    fun `逐字素发光在延迟前为 0、峰值在 30 百分比、之后归零`() {
        // wordStart=0, char 从 0 开始，charDuration=100ms → duration=600ms。
        val start = 0L
        val end = 100L
        assertEquals(0f, LyricStyleMath.graphemeGlowAlpha(nowMs = -10, charStartMs = start, charEndMs = end, wordStartMs = 0), 1e-4f)
        // t=0.3*600=180ms → 峰值 1。
        assertEquals(1f, LyricStyleMath.graphemeGlowAlpha(nowMs = 180, charStartMs = start, charEndMs = end, wordStartMs = 0), 1e-3f)
        // 走完 600ms 后归 0。
        assertEquals(0f, LyricStyleMath.graphemeGlowAlpha(nowMs = 600, charStartMs = start, charEndMs = end, wordStartMs = 0), 1e-4f)
    }

    @Test
    fun `逐字素发光带上字素相对词首的延迟`() {
        // 第二个字素 charStart=200，词首 0：在 200ms 前不应亮。
        assertEquals(0f, LyricStyleMath.graphemeGlowAlpha(nowMs = 150, charStartMs = 200, charEndMs = 300, wordStartMs = 0), 1e-4f)
        // 进入后开始爬升。
        assertTrue(LyricStyleMath.graphemeGlowAlpha(nowMs = 380, charStartMs = 200, charEndMs = 300, wordStartMs = 0) > 0f)
    }
}
