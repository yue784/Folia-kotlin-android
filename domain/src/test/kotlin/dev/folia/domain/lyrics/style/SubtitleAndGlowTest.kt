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

    @Test
    fun `行数编辑按上游规则升降行并保留预览选择`() {
        // 单行翻译 → 双行：补到当前句下面。
        assertEquals("current+translation", SubtitleLayout.withRowCount("translation", 2))
        // 双行 → 单行：保留第一条翻译或罗马音，所以回到 translation。
        assertEquals("translation", SubtitleLayout.withRowCount("current+translation", 1))
        assertEquals("romanization", SubtitleLayout.withRowCount("current+romanization", 1))
        // 三行 → 双行保留前两行；only 后缀跟着行内容一起保留。
        assertEquals("current+romanization", SubtitleLayout.withRowCount("current+romanization+translation", 2))
        assertEquals("current+translation|only", SubtitleLayout.withRowCount("translation|only", 2))
        // 单行原词 → 三行：第一行保持 current，后面先补 next 再补还没出现的翻译。
        assertEquals("current+next+translation", SubtitleLayout.withRowCount("current", 3))
        // 非法 / 空值从默认档位起步。
        assertEquals("current+translation", SubtitleLayout.withRowCount(null, 2))
        assertEquals("current+translation+romanization", SubtitleLayout.withRowCount("bogus", 3))
    }

    @Test
    fun `逐行改内容时首行与后续行不会重复显示同一内容`() {
        // 当前句 + 翻译，把首行改成翻译 → 第二行让给还没出现的罗马音。
        assertEquals("translation+romanization", SubtitleLayout.withRow("current+translation", 0, SubtitleLayout.Row.TRANSLATION))
        // 改后续行直接替换。
        assertEquals("current+romanization", SubtitleLayout.withRow("current+translation", 1, SubtitleLayout.Row.ROMANIZATION))
        // 首行不接受 next，后续行不接受 current：原样返回。
        assertEquals("current+translation", SubtitleLayout.withRow("current+translation", 0, SubtitleLayout.Row.NEXT))
        assertEquals("current+translation", SubtitleLayout.withRow("current+translation", 1, SubtitleLayout.Row.CURRENT))
        // 越界行号原样返回。
        assertEquals("current+translation", SubtitleLayout.withRow("current+translation", 2, SubtitleLayout.Row.NEXT))
    }

    @Test
    fun `预览后续歌词开关只改 only 后缀`() {
        assertEquals("translation|only", SubtitleLayout.withUpcomingPreview("translation", false))
        assertEquals("translation", SubtitleLayout.withUpcomingPreview("translation|only", true))
        assertEquals("current+next|only", SubtitleLayout.withUpcomingPreview("current+next", false))
        assertFalse(SubtitleLayout.previewsUpcoming("current+next|only"))
        assertTrue(SubtitleLayout.previewsUpcoming("current+next"))
        assertEquals(3, SubtitleLayout.rowCount("current+romanization+translation"))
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
