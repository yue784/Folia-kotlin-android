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
        assertEquals(1.5f, visuals.fontScale, 0.001f)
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
        // 上游 MonetTuning 范围 0.7..1.5。
        assertEquals(1.5f, MonetVisuals.fromSettings(mapOf(MonetKeys.LYRIC_FONT_SCALE to "9")).fontScale, 0.001f)
        assertEquals(0.7f, MonetVisuals.fromSettings(mapOf(MonetKeys.LYRIC_FONT_SCALE to "0.1")).fontScale, 0.001f)
    }

    @Test
    fun `默认值与上游 DEFAULT_MONET_TUNING 一致`() {
        val v = MonetVisuals.DEFAULT
        assertEquals(MonetBackgroundLayout.FULL_OVERLAY, v.backgroundLayout)
        assertEquals(1.2f, v.fontScale, 0.001f)
        assertEquals(6f, v.backgroundBlurPx, 0.001f)
        assertEquals(0.74f, v.backgroundOverlayOpacity, 0.001f)
        assertEquals(0f, v.backgroundGrayscale, 0.001f)
        assertEquals(1.05f, v.backgroundSaturation, 0.001f)
        assertEquals(0.34f, v.backgroundWash, 0.001f)
        assertEquals(MonetPortraitStyle.SQUARE, v.portraitStyle)
        assertEquals(MonetPortraitSource.COVER, v.portraitSource)
        assertEquals(MonetAudioStyle.BAR, v.audioStyle)
        assertEquals(MonetChromeVisibility.AUTO, v.descriptionVisibility)
        assertEquals(MonetChromeVisibility.AUTO, v.portraitHangerVisibility)
        assertFalse(v.mirrorLayout)
        assertFalse(v.showRomanization)
        assertTrue(v.showTranslation)
    }

    @Test
    fun `莫奈新键逐项解析`() {
        val v = MonetVisuals.fromSettings(
            mapOf(
                MonetKeys.MIRROR_LAYOUT to "true",
                MonetKeys.KEYWORD_COLORING to "false",
                MonetKeys.DESCRIPTION_VISIBILITY to "always",
                MonetKeys.CUSTOM_DESCRIPTION to "  " + "字".repeat(150) + "  ",
                MonetKeys.PORTRAIT_SOURCE to "none",
                MonetKeys.PORTRAIT_STYLE to "rectangular",
                MonetKeys.PORTRAIT_HANGER_VISIBILITY to "hidden",
                MonetKeys.AUDIO_STYLE to "line",
                MonetKeys.BACKGROUND_BLUR to "18",
                MonetKeys.BACKGROUND_OVERLAY_OPACITY to "0.4",
                MonetKeys.BACKGROUND_GRAYSCALE to "0.75",
                MonetKeys.BACKGROUND_SATURATION to "1.8",
                MonetKeys.BACKGROUND_WASH to "0.2",
                MonetKeys.PORTRAIT_OFFSET_X to "-80",
            ),
        )
        assertTrue(v.mirrorLayout)
        assertFalse(v.keywordColoringEnabled)
        assertEquals(MonetChromeVisibility.ALWAYS, v.descriptionVisibility)
        assertTrue(v.showDescription)
        assertEquals(MonetVisuals.CUSTOM_DESCRIPTION_MAX_LENGTH, v.customDescription.length)
        assertEquals(MonetPortraitSource.NONE, v.portraitSource)
        assertEquals(MonetPortraitStyle.RECTANGULAR, v.portraitStyle)
        assertEquals(MonetChromeVisibility.HIDDEN, v.portraitHangerVisibility)
        assertFalse(v.showPortraitDragHanger)
        assertEquals(MonetAudioStyle.LINE, v.audioStyle)
        assertEquals(18f, v.backgroundBlurPx, 0.001f)
        assertEquals(0.4f, v.backgroundOverlayOpacity, 0.001f)
        assertEquals(0.75f, v.backgroundGrayscale, 0.001f)
        assertEquals(1.8f, v.backgroundSaturation, 0.001f)
        assertEquals(0.2f, v.backgroundWash, 0.001f)
        assertEquals(-80f, v.portraitOffsetX, 0.001f)
    }

    @Test
    fun `旧显隐键关闭时一律隐藏`() {
        val v = MonetVisuals.fromSettings(mapOf(MonetKeys.SHOW_DESCRIPTION to "false"))
        assertEquals(MonetChromeVisibility.HIDDEN, v.descriptionVisibility)
        assertFalse(v.showDescription)
        val h = MonetVisuals.fromSettings(
            mapOf(MonetKeys.SHOW_PORTRAIT_HANGER to "false", MonetKeys.PORTRAIT_HANGER_VISIBILITY to "always"),
        )
        assertEquals(MonetChromeVisibility.HIDDEN, h.portraitHangerVisibility)
    }

    @Test
    fun `新数值键越界夹紧`() {
        val v = MonetVisuals.fromSettings(
            mapOf(
                MonetKeys.BACKGROUND_BLUR to "999",
                MonetKeys.BACKGROUND_OVERLAY_OPACITY to "-1",
                MonetKeys.BACKGROUND_GRAYSCALE to "5",
                MonetKeys.BACKGROUND_SATURATION to "9",
                MonetKeys.BACKGROUND_WASH to "2",
                MonetKeys.PORTRAIT_OFFSET_X to "500",
            ),
        )
        assertEquals(60f, v.backgroundBlurPx, 0.001f)
        assertEquals(0f, v.backgroundOverlayOpacity, 0.001f)
        assertEquals(1f, v.backgroundGrayscale, 0.001f)
        assertEquals(2f, v.backgroundSaturation, 0.001f)
        assertEquals(1f, v.backgroundWash, 0.001f)
        assertEquals(0f, v.portraitOffsetX, 0.001f)
    }

    @Test
    fun `字体键解析`() {
        assertEquals(MonetLyricFontStyle.SERIF, MonetLyricFontStyle.fromKey("serif"))
        assertEquals(MonetLyricFontStyle.SANS, MonetLyricFontStyle.fromKey("sans"))
        assertEquals(MonetLyricFontStyle.MONO, MonetLyricFontStyle.fromKey("mono"))
        assertEquals(MonetLyricFontStyle.SERIF, MonetLyricFontStyle.fromKey(null))
    }

    @Test
    fun `自定义肖像与渲染分辨率键解析`() {
        val custom = MonetVisuals.fromSettings(
            mapOf(
                MonetKeys.PORTRAIT_SOURCE to "custom",
                MonetKeys.PORTRAIT_IMAGE to "content://example/portrait",
                MonetKeys.RENDER_SCALE to "1.5",
            ),
        )
        assertEquals(MonetPortraitSource.CUSTOM, custom.portraitSource)
        assertEquals("content://example/portrait", custom.portraitImageUri)
        assertEquals("1.5", custom.renderScale)

        // 上游 resolveMonetPortraitCover：自定义来源但图为空时回退封面。
        val missing = MonetVisuals.fromSettings(mapOf(MonetKeys.PORTRAIT_SOURCE to "custom"))
        assertEquals(MonetPortraitSource.COVER, missing.portraitSource)
        assertEquals(null, missing.portraitImageUri)

        val invalid = MonetVisuals.fromSettings(mapOf(MonetKeys.RENDER_SCALE to "3"))
        assertEquals("global", invalid.renderScale)
    }
}
