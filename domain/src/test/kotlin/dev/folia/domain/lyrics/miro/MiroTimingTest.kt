package dev.folia.domain.lyrics.miro

import dev.folia.domain.lyrics.LyricTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.SubtitleContentMode
import dev.folia.domain.model.WordColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min

/** 米偌 domain 层（上游 `miroTiming.ts` / `tuning.ts`）的关键断言。 */
class MiroTimingTest {

    private fun line(
        startMs: Long,
        endMs: Long,
        text: String,
        translation: String? = null,
        words: List<ParsedLyricWord> = emptyList(),
    ) = ParsedLyricLine(
        startMs = startMs,
        endMs = endMs,
        text = text,
        translation = translation,
        words = words,
    )

    @Test
    fun pageTimingMatchesUpstream() {
        val l = line(1000, 3000, "你好")
        val page = MiroTiming.page(l, Double.POSITIVE_INFINITY)
        assertEquals(1000.0, page.startMs, 1e-6)
        assertEquals(3000.0, page.endMs, 1e-6)
        assertEquals(min(1000.0 / 6.0, 2000.0 * 0.3), page.enterMs, 1e-6)
        assertEquals(160.0, page.exitMs, 1e-6)
        assertEquals(2000.0, page.durationMs, 1e-6)

        val shortSpan = MiroTiming.page(line(0, 200, "a"), Double.POSITIVE_INFINITY)
        assertEquals(60.0, shortSpan.enterMs, 1e-6)
        assertEquals(44.0, shortSpan.exitMs, 1e-6)
    }

    @Test
    fun pageEndClampsWhenNextLineIsClose() {
        val l = line(1000, 3000, "a")
        // next <= line.endTime + 0.6s（600ms）用下一行起点兜住页尾。
        assertEquals(3500.0, MiroTiming.page(l, 3500.0).endMs, 1e-6)
        assertEquals(3600.0, MiroTiming.page(l, 3600.0).endMs, 1e-6)
        assertEquals(3000.0, MiroTiming.page(l, 3601.0).endMs, 1e-6)
        assertEquals(3000.0, MiroTiming.page(l, 5000.0).endMs, 1e-6)
    }

    @Test
    fun pageMotionFadesLiftsAndZooms() {
        val l = line(1000, 3000, "a")
        val page = MiroTiming.page(l, Double.POSITIVE_INFINITY)
        assertEquals(0f, MiroTiming.pageMotion(page, 500.0).opacity, 1e-6f)
        val start = MiroTiming.pageMotion(page, 1000.0)
        assertEquals(0f, start.opacity, 1e-6f)
        assertEquals(24f, start.lift, 1e-4f)
        assertEquals(0.94f, start.zoom, 1e-5f)
        val mid = MiroTiming.pageMotion(page, 2000.0)
        assertTrue(mid.opacity > 0.99f)
        assertEquals(0f, mid.lift, 1e-4f)
        assertEquals(0.94f + 0.1f * 0.5f, mid.zoom, 1e-5f)
        assertEquals(0f, MiroTiming.pageMotion(page, 3000.0).opacity, 1e-6f)

        val still = MiroTiming.pageMotion(page, 1000.0, still = true)
        assertEquals(0f, still.lift, 1e-6f)
        assertEquals(1f, still.zoom, 1e-6f)
    }

    @Test
    fun estimatedWordAxisIsNotTreatedAsTimed() {
        val l = line(0, 1000, "你好世界")
        // LRC 兜底填的估算词轴与 buildTimedWords 完全一致：视为整行均分。
        val estimated = LyricTiming.buildTimedWords(l.text, l.startMs, l.endMs)
        assertTrue(estimated.isNotEmpty())
        assertFalse(MiroTiming.hasWordTiming(l.copy(words = estimated)))
        // 任一词被手工微调后视为真实字轴。
        val tweaked = estimated.mapIndexed { i, word ->
            if (i == 0) word.copy(endMs = word.endMs - 10) else word
        }
        assertTrue(MiroTiming.hasWordTiming(l.copy(words = tweaked)))
        assertFalse(MiroTiming.hasWordTiming(l))
    }

    @Test
    fun timingSpreadsGlyphsAcrossLineAndAppliesWordColors() {
        val l = line(0, 2000, "你好")
        val (page, glyphs) = MiroTiming.timing(l, wordColors = listOf(WordColor("你", 0xFFFF0000)))
        assertEquals(0.0, page.startMs, 1e-6)
        assertEquals(2, glyphs.size)
        assertEquals("你", glyphs[0].char)
        assertEquals("好", glyphs[1].char)
        assertEquals(0.0, glyphs[0].startTimeMs, 1e-6)
        assertTrue(glyphs[1].startTimeMs > glyphs[0].startTimeMs)
        assertTrue(glyphs.all { it.durationMs >= 1.0 })
        assertEquals(0xFFFF0000L, glyphs[0].color)
        assertNull(glyphs[1].color)

        val (_, plain) = MiroTiming.timing(l, wordColors = null)
        assertTrue(plain.all { it.color == null })
    }

    @Test
    fun timedWordsKeepPerGlyphStartClamped() {
        val words = listOf(
            ParsedLyricWord("你", 100, 500),
            ParsedLyricWord("好", 600, 1900),
        )
        val l = line(0, 2000, "你好", words = words)
        assertTrue(MiroTiming.hasWordTiming(l))
        val (_, glyphs) = MiroTiming.timing(l)
        assertEquals(2, glyphs.size)
        assertEquals(100.0, glyphs[0].startTimeMs, 1e-6)
        assertEquals(600.0, glyphs[1].startTimeMs, 1e-6)
    }

    @Test
    fun swapTranslationReplacesMainTextAndMovesOriginalToSubtitle() {
        val l = line(0, 2000, "你好", translation = "Hello")
        val swapped = MiroTiming.swapLine(l, 1500.0)
        assertEquals("Hello", swapped.text)
        assertEquals("你好", swapped.translation)
        assertEquals(1500L, swapped.endMs)
        assertTrue(swapped.words.isEmpty())

        // 译文与原文相同 / 不可读 / 缺失：不换。
        assertEquals("你好", MiroTiming.swapLine(line(0, 1000, "你好", translation = "你好"), null).text)
        assertEquals("你好", MiroTiming.swapLine(line(0, 1000, "你好", translation = "//"), null).text)
        assertEquals("你好", MiroTiming.swapLine(line(0, 1000, "你好"), null).text)

        // swapLines 给下一行的 startTime，最后一行保持自身 endMs。
        val lines = listOf(line(0, 2000, "a", translation = "A"), line(1500, 3000, "b", translation = "B"))
        val swappedLines = MiroTiming.swapLines(lines, true)
        assertEquals("A", swappedLines[0].text)
        assertEquals(1500L, swappedLines[0].endMs)
        assertEquals("B", swappedLines[1].text)
        assertEquals(3000L, swappedLines[1].endMs)
    }

    @Test
    fun lineIndexFollowsLyricPhase() {
        val lines = listOf(line(1000, 2000, "a"), line(8000, 9000, "b"))
        assertEquals(-1, MiroTiming.lineIndexAt(lines, 500.0))
        assertEquals(0, MiroTiming.lineIndexAt(lines, 1000.0))
        assertEquals(0, MiroTiming.lineIndexAt(lines, 5000.0))
        assertEquals(1, MiroTiming.lineIndexAt(lines, 12000.0))
        assertEquals(-1, MiroTiming.lineIndexAt(emptyList(), 0.0))
    }

    @Test
    fun subtitleTracksRespectVisibilityAndMode() {
        val l = line(0, 1000, "你好", translation = "Hello")
        val both = MiroTiming.subtitleTracks(l.copy(romanization = "ni hao"), SubtitleContentMode.BOTH, true)
        assertEquals(listOf("romanization", "translation"), both.map { it.role })
        assertEquals(1, MiroTiming.subtitleTracks(l, SubtitleContentMode.TRANSLATION, true).size)
        assertTrue(MiroTiming.subtitleTracks(l, SubtitleContentMode.TRANSLATION, false).isEmpty())
        assertTrue(MiroTiming.subtitleTracks(l, SubtitleContentMode.NONE, true).isEmpty())
    }

    @Test
    fun tuningNormalizeKeepsSnowNightAndTransparentMutuallyExclusive() {
        val normalized = MiroTuning.normalize(
            snowNight = true,
            swapTranslation = true,
            transparent = true,
            keywordColors = false,
            themeColorMix = 2f,
        )
        assertFalse(normalized.snowNight)
        assertTrue(normalized.transparent)
        assertTrue(normalized.swapTranslation)
        assertFalse(normalized.keywordColors)
        assertEquals(1f, normalized.themeColorMix, 0f)

        val roomy = MiroTuning.normalize(true, false, false, true, -1f)
        assertTrue(roomy.snowNight)
        assertEquals(0f, roomy.themeColorMix, 0f)
    }

    @Test
    fun miroSettingsParseAndNormalize() {
        assertEquals("miro", LyricVisualStyle.fromKey("miro").key)
        assertEquals("米偌", LyricVisualStyle.MIRO.label)
        assertFalse(LyricVisualStyle.MIRO.usesWordSegmentation)

        val defaults = LyricStyleSettings.fromSettings(mapOf(LyricStyleKeys.STYLE to "miro"))
        assertFalse(defaults.miroSnowNight)
        assertFalse(defaults.miroSwapTranslation)
        assertFalse(defaults.miroTransparent)
        assertTrue(defaults.miroKeywordColors)
        assertEquals(1f, defaults.miroThemeColorMix, 0f)

        val conflict = LyricStyleSettings.fromSettings(
            mapOf(
                LyricStyleKeys.MIRO_SNOW_NIGHT to "true",
                LyricStyleKeys.MIRO_TRANSPARENT to "true",
            ),
        )
        // 上游 normalize：透明开启时雪夜不成立。
        assertFalse(conflict.miroSnowNight)
        assertTrue(conflict.miroTransparent)
        assertFalse(conflict.toMiroTuning().snowNight)

        val custom = LyricStyleSettings.fromSettings(
            mapOf(
                LyricStyleKeys.MIRO_SNOW_NIGHT to "true",
                LyricStyleKeys.MIRO_SWAP_TRANSLATION to "true",
                LyricStyleKeys.MIRO_KEYWORD_COLORS to "false",
                LyricStyleKeys.MIRO_THEME_COLOR_MIX to "0.35",
            ),
        )
        val tuning = custom.toMiroTuning()
        assertTrue(tuning.snowNight)
        assertTrue(tuning.swapTranslation)
        assertFalse(tuning.keywordColors)
        assertNotNull(tuning.themeColorMix)
        assertEquals(0.35f, tuning.themeColorMix, 1e-6f)
    }
}
