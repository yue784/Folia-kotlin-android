package dev.folia.domain.model

import dev.folia.domain.lyrics.style.SubtitleLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 共享底部字幕设置：默认值、范围钳制、内容档派生与总开关。
 *
 * 这些值错一处，播放页字幕就会跟着错：不透明度越界会让整层看不见，旧配置没迁移会让
 * 原本开着翻译的用户升级后突然没字幕，`none` / `off` 没拦下会画出空层。
 */
class SubtitleSettingsTest {

    @Test
    fun `defaults follow upstream`() {
        val settings = SubtitleSettings.DEFAULT
        assertFalse(settings.hidden)
        assertEquals(SubtitleContentMode.TRANSLATION, settings.contentMode)
        assertEquals(SubtitleLayout.DEFAULT, settings.layout)
        assertEquals(0.6f, settings.opacity, 0.0001f)
        assertTrue(settings.background)
        assertTrue(settings.upcomingBlur)
        assertEquals(1f, settings.fontScale, 0.0001f)
        assertTrue(settings.visible)
        assertTrue(settings.showsTranslation)
        assertFalse(settings.showsRomanization)
    }

    @Test
    fun `fromSettings derives content mode from legacy switches when new key absent`() {
        assertEquals(
            SubtitleContentMode.TRANSLATION,
            SubtitleSettings.fromSettings(emptyMap()).contentMode,
        )
        // 旧配置只关掉翻译、没开罗马音：两边都不显示，对应「不显示」档。
        assertEquals(
            SubtitleContentMode.NONE,
            SubtitleSettings.fromSettings(mapOf(MonetKeys.SHOW_TRANSLATION to "false")).contentMode,
        )
        assertEquals(
            SubtitleContentMode.ROMANIZATION,
            SubtitleSettings.fromSettings(
                mapOf(
                    MonetKeys.SHOW_TRANSLATION to "false",
                    MonetKeys.SHOW_ROMANIZATION to "true",
                ),
            ).contentMode,
        )
        assertEquals(
            SubtitleContentMode.BOTH,
            SubtitleSettings.fromSettings(
                mapOf(
                    MonetKeys.SHOW_TRANSLATION to "true",
                    MonetKeys.SHOW_ROMANIZATION to "true",
                ),
            ).contentMode,
        )
        assertEquals(
            SubtitleContentMode.NONE,
            SubtitleSettings.fromSettings(
                mapOf(
                    MonetKeys.SHOW_TRANSLATION to "false",
                    MonetKeys.SHOW_ROMANIZATION to "false",
                ),
            ).contentMode,
        )
    }

    @Test
    fun `fromSettings prefers explicit content mode over legacy switches`() {
        val settings = SubtitleSettings.fromSettings(
            mapOf(
                SubtitleKeys.CONTENT_MODE to "romanization",
                MonetKeys.SHOW_TRANSLATION to "true",
                MonetKeys.SHOW_ROMANIZATION to "false",
            ),
        )
        assertEquals(SubtitleContentMode.ROMANIZATION, settings.contentMode)
        assertFalse(settings.showsTranslation)
        assertTrue(settings.showsRomanization)
    }

    @Test
    fun `opacity and font scale are clamped to upstream ranges`() {
        val tooSmall = SubtitleSettings.fromSettings(
            mapOf(SubtitleKeys.OPACITY to "0.01", SubtitleKeys.FONT_SCALE to "0.1"),
        )
        assertEquals(SubtitleKeys.MIN_OPACITY, tooSmall.opacity, 0.0001f)
        assertEquals(SubtitleKeys.MIN_FONT_SCALE, tooSmall.fontScale, 0.0001f)

        val tooBig = SubtitleSettings.fromSettings(
            mapOf(SubtitleKeys.OPACITY to "5", SubtitleKeys.FONT_SCALE to "9"),
        )
        assertEquals(SubtitleKeys.MAX_OPACITY, tooBig.opacity, 0.0001f)
        assertEquals(SubtitleKeys.MAX_FONT_SCALE, tooBig.fontScale, 0.0001f)

        val garbage = SubtitleSettings.fromSettings(
            mapOf(SubtitleKeys.OPACITY to "NaN", SubtitleKeys.FONT_SCALE to "abc"),
        )
        assertEquals(SubtitleKeys.DEFAULT_OPACITY, garbage.opacity, 0.0001f)
        assertEquals(SubtitleKeys.DEFAULT_FONT_SCALE, garbage.fontScale, 0.0001f)
    }

    @Test
    fun `visibility is blocked by hidden flag none mode and off layout`() {
        assertFalse(SubtitleSettings.DEFAULT.copy(hidden = true).visible)
        assertFalse(SubtitleSettings.DEFAULT.copy(contentMode = SubtitleContentMode.NONE).visible)
        assertFalse(SubtitleSettings.DEFAULT.copy(layout = "off").visible)
        assertEquals(SubtitleLayout.DEFAULT, SubtitleSettings.DEFAULT.copy(layout = "off").effectiveLayout)
    }

    @Test
    fun `content mode maps both directions and flags`() {
        assertTrue(SubtitleContentMode.BOTH.showsTranslation)
        assertTrue(SubtitleContentMode.BOTH.showsRomanization)
        assertEquals(SubtitleContentMode.of(true, true), SubtitleContentMode.BOTH)
        assertEquals(SubtitleContentMode.of(false, true), SubtitleContentMode.ROMANIZATION)
        assertEquals(SubtitleContentMode.of(true, false), SubtitleContentMode.TRANSLATION)
        assertEquals(SubtitleContentMode.of(false, false), SubtitleContentMode.NONE)
        SubtitleContentMode.entries.forEach { mode ->
            assertEquals(mode, SubtitleContentMode.fromKey(mode.key))
        }
    }
}
