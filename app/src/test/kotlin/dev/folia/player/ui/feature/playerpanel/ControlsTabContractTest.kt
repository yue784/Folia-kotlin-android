package dev.folia.player.ui.feature.playerpanel

import dev.folia.domain.model.HudProjection
import dev.folia.domain.model.ThemeSource
import dev.folia.player.ui.settings.SettingsSchema
import dev.folia.player.ui.settings.SettingKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 契约 06 §9.6 的数值钉子：controls 页签四字段（主题来源 / HUD / 透明背景 / 亮暗）。
 *
 * 这些值和 sonnet 一一对应，改错不会编译失败，只会让开关悄悄失效：
 *  - HUD 倒计时必须是 5 秒、键名必须是 sonnet 那个（换端不丢状态）；
 *  - 透明背景的键必须与 sonnet `transparent_player_background` 同名、默认关闭；
 *  - 主题来源三档顺序必须是 默认 / AI / 自定义（sonnet `ThemeSourceRow` 的排列）。
 */
class ControlsTabContractTest {

    @Test
    fun `HUD 投影倒计时 5 秒且键名与 sonnet 一致`() {
        assertEquals(5, HudProjection.COUNTDOWN_SECONDS)
        assertEquals("folia_hdr_projection", HudProjection.STORAGE_KEY)
        // 安卓 screenBrightness 的合法上界就是 1f（顶满）。
        assertEquals(1f, HudProjection.BRIGHTNESS_MAX, 0.0001f)
    }

    @Test
    fun `主题来源三档顺序与 sonnet 一致`() {
        assertEquals(
            listOf(ThemeSource.DEFAULT, ThemeSource.SONG, ThemeSource.CUSTOM),
            ThemeSource.entries.toList(),
        )
    }

    @Test
    fun `播放页设置含透明背景开关且默认关闭`() {
        val page = SettingsSchema.pages.firstOrNull { it.id == "player" }
        assertNotNull("播放页设置必须存在", page)
        val spec = page!!.specs.firstOrNull { it.id == "transparent_player_background" }
        assertNotNull("透明背景必须是真实设置项（面板里的开关写同一个键）", spec)
        assertEquals(SettingKind.TOGGLE, spec!!.kind)
        assertEquals("false", spec.default)
        assertTrue(
            "透明背景不应依赖其他项才可见",
            spec.visible(emptyMap()),
        )
    }
}
