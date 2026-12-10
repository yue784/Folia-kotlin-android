package dev.folia.player.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 两个新设置项的契约：键名、默认值、真实可生效（不再是「本端不适用」）。
 *
 * 默认值写错不会崩，只会让老用户升级后行为反过来——缓存从开变关、音乐从「一起响」变回
 * 「被别的应用按停」。所以这里把默认值钉住，而不是只测「项存在」。
 */
class PlaybackSettingsSchemaTest {

    @Test
    fun `缓存开关默认开且不再标注为不适用`() {
        val page = SettingsSchema.page("storage")
        assertNotNull(page)
        val spec = page!!.specs.firstOrNull { it.id == "enable_media_cache" }
        assertNotNull("storage 页应有缓存开关", spec)
        assertEquals("true", spec!!.default)
        assertNull("缓存已真正接到下载路径，不该再是本端不适用", spec.unavailable)
    }

    @Test
    fun `同时播放默认开且落在播放控制页`() {
        val page = SettingsSchema.page("playback")
        assertNotNull(page)
        val spec = page!!.specs.firstOrNull { it.id == "mix_with_other_audio" }
        assertNotNull("playback 页应有同时播放开关", spec)
        assertEquals("true", spec!!.default)
        assertNull(spec.unavailable)
    }
}
