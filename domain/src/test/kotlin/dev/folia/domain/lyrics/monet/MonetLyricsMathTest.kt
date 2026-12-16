package dev.folia.domain.lyrics.monet

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.monet.MonetLyricsMath.MonetLineStatus
import dev.folia.domain.lyrics.monet.MonetLyricsMath.SubtitleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 莫奈纯逻辑层与上游 `monetLyricsModel.ts` / `monetLyricMotion.ts` 的规格对照。 */
class MonetLyricsMathTest {

    @Test
    fun `大屏缩放只在 1536 到 2200 之间线性放大`() {
        assertEquals(1f, MonetLyricsMath.resolveMonetLargeScreenScale(1536f), 1e-5f)
        assertEquals(1f, MonetLyricsMath.resolveMonetLargeScreenScale(800f), 1e-5f)
        assertEquals(1.16f, MonetLyricsMath.resolveMonetLargeScreenScale(2200f), 1e-5f)
        assertEquals(1.16f, MonetLyricsMath.resolveMonetLargeScreenScale(3000f), 1e-5f)
        assertEquals(
            1f + (1868f - 1536f) / (2200f - 1536f) * 0.16f,
            MonetLyricsMath.resolveMonetLargeScreenScale(1868f),
            1e-4f,
        )
    }

    @Test
    fun `clamp 字号按 vw 且落在 min max rem 之间`() {
        // 窄屏：打满最小值 1.5rem = 24px
        assertEquals(24f, MonetLyricsMath.resolveClampFontPx(1.5f, 3f, 2.8f, 320f), 1e-4f)
        // 中屏：3vw 当道
        assertEquals(1080f * 0.03f, MonetLyricsMath.resolveClampFontPx(1f, 3f, 4f, 1080f), 1e-3f)
        // 宽屏：封顶 maxRem
        assertEquals(4f * 16f, MonetLyricsMath.resolveClampFontPx(1f, 3f, 4f, 4000f), 1e-4f)
    }

    @Test
    fun `扫色边缘柔化与扫色终点`() {
        assertEquals(6f, MonetLyricsMath.resolveMonetSweepEdgeSoftness(8f), 1e-4f)
        assertEquals(16f, MonetLyricsMath.resolveMonetSweepEdgeSoftness(60f), 1e-4f)
        assertEquals(9f, MonetLyricsMath.resolveMonetSweepEdgeSoftness(20f), 1e-4f)
        assertEquals(0f, MonetLyricsMath.resolveMonetSweepEnd(0f, 100f, 10f), 1e-4f)
        // filled + soft * clamp(filled/full)
        assertEquals(55f, MonetLyricsMath.resolveMonetSweepEnd(50f, 100f, 10f), 1e-4f)
        assertEquals(110f, MonetLyricsMath.resolveMonetSweepEnd(100f, 100f, 10f), 1e-4f)
    }

    @Test
    fun `光晕包络先升到峰值再拖尾淡出`() {
        val start = 1000L
        val end = 2000L
        val lineEnd = 3000L
        assertEquals(0f, MonetLyricsMath.resolveMonetGlow(1000L, start, end, lineEnd), 1e-5f)
        // rise = (end-start)*1.18 = 1180 → peak = 2180
        assertTrue(MonetLyricsMath.resolveMonetGlow(1500L, start, end, lineEnd) > 0f)
        assertEquals(1f, MonetLyricsMath.resolveMonetGlow(2180L, start, end, lineEnd), 1e-4f)
        val afterPeak = MonetLyricsMath.resolveMonetGlow(2600L, start, end, lineEnd)
        assertTrue(afterPeak in 0f..1f)
        // tail = max(lineEnd, end+1050) = 3050 → 过了尾端归零
        assertEquals(0f, MonetLyricsMath.resolveMonetGlow(3050L, start, end, lineEnd), 1e-5f)
        assertEquals(0f, MonetLyricsMath.resolveMonetGlow(4000L, start, end, lineEnd), 1e-5f)
    }

    @Test
    fun `扫色宽度按字素时间插值`() {
        val offsets = floatArrayOf(0f, 10f, 20f, 30f)
        // 无字素时间 → 按整词线性映射宽度
        assertEquals(0f, MonetLyricsMath.resolveMonetFillWidth(0L, 1000L, 2000L, offsets, emptyList()), 1e-4f)
        assertEquals(15f, MonetLyricsMath.resolveMonetFillWidth(1500L, 1000L, 2000L, offsets, emptyList()), 1e-3f)
        assertEquals(30f, MonetLyricsMath.resolveMonetFillWidth(2500L, 1000L, 2000L, offsets, emptyList()), 1e-4f)
    }

    @Test
    fun `tone 各状态参数与上游一致`() {
        val active = MonetLyricsMath.resolveTone(MonetLineStatus.ACTIVE, 0)
        assertEquals(1f, active.alpha, 1e-5f)
        assertEquals(1f, active.scale, 1e-5f)
        assertEquals(0f, active.blur, 1e-5f)
        assertEquals(0.34f, active.baseAlpha, 1e-5f)

        val waiting1 = MonetLyricsMath.resolveTone(MonetLineStatus.WAITING, 1)
        assertEquals(0.72f, waiting1.alpha, 1e-5f)
        assertEquals(0.72f, waiting1.scale, 1e-5f)
        assertEquals(0.7f, waiting1.blur, 1e-5f)
        assertEquals(0.46f, waiting1.baseAlpha, 1e-5f)

        val waiting3 = MonetLyricsMath.resolveTone(MonetLineStatus.WAITING, 3)
        assertEquals(0.36f, waiting3.alpha, 1e-5f)
        assertEquals(0.68f, waiting3.scale, 1e-4f)
        assertEquals(1.8f + 0.8f, waiting3.blur, 1e-4f)

        val passed1 = MonetLyricsMath.resolveTone(MonetLineStatus.PASSED, -1)
        assertEquals(0.52f, passed1.alpha, 1e-5f)
        assertEquals(0.72f, passed1.scale, 1e-5f)
        assertEquals(1.1f, passed1.blur, 1e-4f)
        assertEquals(0.36f, passed1.baseAlpha, 1e-5f)

        val passed5 = MonetLyricsMath.resolveTone(MonetLineStatus.PASSED, -5)
        assertEquals(0.28f, passed5.alpha, 1e-5f)
        assertEquals(0.68f, passed5.scale, 1e-5f)
    }

    @Test
    fun `颜色混合忽略输入 alpha 使用输出 alpha`() {
        val from = 0xFFFF0000L // 红 @1
        val to = 0x800000FFL // 蓝 @0.5
        // 上游 mixColors 默认 alpha=1：只混 RGB
        val mid = MonetLyricsMath.mixColors(from, to, 0.5f)
        assertEquals(0xFF800080L, mid)
        val half = MonetLyricsMath.mixColors(from, to, 1f, 0.88f)
        assertEquals(0xE00000FFL, half)
        // resolveFillColor 结果不透明（上游 mixColors 默认 alpha=1）
        val fill = MonetLyricsMath.resolveFillColor(from, to, 0.25f)
        assertEquals(0xFF, (fill shr 24) and 0xFF)
    }

    @Test
    fun `词状态与行状态边界`() {
        assertEquals(MonetLineStatus.WAITING, MonetLyricsMath.resolveMonetWordStatus(999L, 1000L, 2000L))
        assertEquals(MonetLineStatus.ACTIVE, MonetLyricsMath.resolveMonetWordStatus(1000L, 1000L, 2000L))
        assertEquals(MonetLineStatus.ACTIVE, MonetLyricsMath.resolveMonetWordStatus(2000L, 1000L, 2000L))
        assertEquals(MonetLineStatus.PASSED, MonetLyricsMath.resolveMonetWordStatus(2001L, 1000L, 2000L))

        val line = ParsedLyricLine(startMs = 1000L, endMs = 2000L, text = "x")
        assertEquals(MonetLineStatus.PASSED, MonetLyricsMath.resolveMonetLineStatus(line, 0, 2, 500L))
        assertEquals(MonetLineStatus.ACTIVE, MonetLyricsMath.resolveMonetLineStatus(line, 2, 2, 500L))
        assertEquals(MonetLineStatus.WAITING, MonetLyricsMath.resolveMonetLineStatus(line, 3, 2, 500L))
        assertEquals(MonetLineStatus.PASSED, MonetLyricsMath.resolveMonetLineStatus(line, 3, 2, 2500L))
    }

    @Test
    fun `副字幕模式与轨道过滤`() {
        assertEquals(SubtitleMode.NONE, MonetLyricsMath.resolveSubtitleMode(false, false))
        assertEquals(SubtitleMode.TRANSLATION, MonetLyricsMath.resolveSubtitleMode(false, true))
        assertEquals(SubtitleMode.ROMANIZATION, MonetLyricsMath.resolveSubtitleMode(true, false))
        assertEquals(SubtitleMode.BOTH, MonetLyricsMath.resolveSubtitleMode(true, true))

        val line = ParsedLyricLine(
            startMs = 0L, endMs = 1000L, text = "t",
            translation = "  翻译  ", romanization = "romaji",
        )
        val both = MonetLyricsMath.resolveMonetSubtitleTracks(line, SubtitleMode.BOTH)
        assertEquals(listOf("romanization", "translation"), both.map { it.role })
        assertEquals("翻译", both[1].text)
        // 相同文本去重
        val same = line.copy(translation = "romaji")
        assertEquals(listOf("romaji"), MonetLyricsMath.resolveMonetSubtitleTracks(same, SubtitleMode.BOTH).map { it.text })
        // 占位符号被过滤
        val dash = line.copy(translation = "—")
        assertTrue(MonetLyricsMath.resolveMonetSubtitleTracks(dash, SubtitleMode.TRANSLATION).isEmpty())
        assertTrue(MonetLyricsMath.resolveMonetSubtitleTracks(line, SubtitleMode.NONE).isEmpty())
    }

    @Test
    fun `可见条目只取当前行前后两行`() {
        val lines = (0 until 10).map { i ->
            ParsedLyricLine(startMs = i * 1000L, endMs = i * 1000L + 900L, text = "l$i")
        }
        val entries = MonetLyricsMath.buildVisibleLineEntries(lines, activeIndex = 5, timeMs = 5_500L)
        assertEquals((3..7).toList(), entries.map { it.lineIndex })
        assertEquals(listOf(-2, -1, 0, 1, 2), entries.map { it.offset })
        assertEquals(MonetLineStatus.ACTIVE, entries.first { it.lineIndex == 5 }.status)
        assertEquals(MonetLineStatus.PASSED, entries.first { it.lineIndex == 4 }.status)
        assertEquals(MonetLineStatus.WAITING, entries.first { it.lineIndex == 6 }.status)

        val scroll = MonetLyricsMath.buildScrollableLineEntries(lines, anchorIndex = 0, activeIndex = 0, timeMs = 0L)
        assertEquals((0..4).toList(), scroll.map { it.lineIndex })
    }

    @Test
    fun `默认行度量常量与公式`() {
        assertEquals(1.18f, MonetLyricsMath.defaultLineHeight(20f) / 20f, 1e-5f)
        assertEquals(8f, MonetLyricsMath.textPaddingTop(20f), 1e-5f)
        assertEquals(14f, MonetLyricsMath.textPaddingBottom(20f), 1e-5f)
        assertEquals(100f * 0.34f, MonetLyricsMath.textPaddingBottom(100f), 1e-5f)
        assertEquals(16f * 1.28f, MonetLyricsMath.subtitleDefaultLineHeight(16f), 1e-5f)
        assertEquals(16f * 0.88f, MonetLyricsMath.subtitleTrackFontPx(16f, true), 1e-5f)
        assertEquals(16f * 0.25f, MonetLyricsMath.subtitlePaddingTop(16f, true), 1e-5f)
        assertEquals(7.2f, MonetLyricsMath.subtitlePaddingTop(16f, false), 1e-5f)
    }

    @Test
    fun `字素拆分保留 CJK 与组合字符`() {
        val parts = MonetLyricsMath.splitGraphemes("你a")
        assertEquals(listOf("你", "a"), parts)
        assertNotNull(parts)
        assertTrue(MonetLyricsMath.isReadableSubtitleText("hello"))
        assertTrue(
            MonetLyricsMath.resolveMonetSubtitleTracks(
                ParsedLyricLine(0, 100, "x", translation = ""), SubtitleMode.TRANSLATION,
            ).isEmpty(),
        )
    }
}
