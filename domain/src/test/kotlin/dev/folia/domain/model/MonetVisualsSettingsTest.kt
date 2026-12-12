package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 设置表 → 视觉参数的解析：默认、逐项覆盖、非法值回落。 */
class MonetVisualsSettingsTest {

    @Test
    fun `空设置表得到默认值`() {
        val visuals = MonetVisuals.fromSettings(emptyMap())
        assertEquals(MonetVisuals.DEFAULT, visuals)
        assertEquals(MonetLyricFontStyle.SERIF, visuals.lyricFontStyle)
        assertTrue(visuals.backgroundDriftEnabled)
    }

    @Test
    fun `逐项覆盖`() {
        val visuals = MonetVisuals.fromSettings(
            mapOf(
                MonetKeys.LYRIC_FONT_STYLE to "mono",
                MonetKeys.LYRIC_FONT_SCALE to "1.6",
                MonetKeys.SHOW_ROMANIZATION to "false",
                MonetKeys.SHOW_TRANSLATION to "false",
                MonetKeys.BACKGROUND_LAYOUT to "full",
                MonetKeys.BACKGROUND_DRIFT to "false",
                MonetKeys.BACKGROUND_DRIFT_STRENGTH to "0.9",
                MonetKeys.BACKGROUND_STREAKS to "false",
                MonetKeys.SHOW_AUDIO_VISUALIZATION to "false",
            ),
        )
        assertEquals(MonetLyricFontStyle.MONO, visuals.lyricFontStyle)
        assertEquals(1.6f, visuals.fontScale, 0.001f)
        assertFalse(visuals.showRomanization)
        assertFalse(visuals.showTranslation)
        assertEquals(MonetBackgroundLayout.FULL_OVERLAY, visuals.backgroundLayout)
        assertFalse(visuals.backgroundDriftEnabled)
        assertEquals(0.9f, visuals.backgroundDriftStrength, 0.001f)
        assertFalse(visuals.backgroundStreaksEnabled)
        assertFalse(visuals.showAudioVisualization)
    }

    @Test
    fun `非法值回落默认`() {
        val visuals = MonetVisuals.fromSettings(
            mapOf(
                MonetKeys.LYRIC_FONT_STYLE to "comic",
                MonetKeys.LYRIC_FONT_SCALE to "not-a-number",
                MonetKeys.BACKGROUND_LAYOUT to "diagonal",
                // 超范围的值要夹到区间内，而不是原样透传。
                MonetKeys.BACKGROUND_DRIFT_STRENGTH to "4.2",
            ),
        )
        assertEquals(MonetLyricFontStyle.SERIF, visuals.lyricFontStyle)
        assertEquals(MonetVisuals.DEFAULT.fontScale, visuals.fontScale, 0.001f)
        assertEquals(MonetVisuals.DEFAULT.backgroundLayout, visuals.backgroundLayout)
        assertEquals(1f, visuals.backgroundDriftStrength, 0.001f)
    }

    @Test
    fun `字号越界被夹紧`() {
        assertEquals(1.9f, MonetVisuals.fromSettings(mapOf(MonetKeys.LYRIC_FONT_SCALE to "9")).fontScale, 0.001f)
        assertEquals(0.7f, MonetVisuals.fromSettings(mapOf(MonetKeys.LYRIC_FONT_SCALE to "0.1")).fontScale, 0.001f)
    }

    @Test
    fun `字体键解析`() {
        assertEquals(MonetLyricFontStyle.SERIF, MonetLyricFontStyle.fromKey("serif"))
        assertEquals(MonetLyricFontStyle.SANS, MonetLyricFontStyle.fromKey("sans"))
        assertEquals(MonetLyricFontStyle.MONO, MonetLyricFontStyle.fromKey("mono"))
        assertEquals(MonetLyricFontStyle.SERIF, MonetLyricFontStyle.fromKey(null))
    }
}
