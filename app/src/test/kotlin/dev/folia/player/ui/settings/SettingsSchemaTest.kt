package dev.folia.player.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置表的自检（不做 UI 断言，只守住三条会悄悄烂掉的约束）：
 *
 * 1. **id 不重复**：同一个键被两条 spec 声明时，写值会互相覆盖，症状是"改 A 却动了 B"；
 * 2. **不适用必须写原因**：`unavailable = ""` 会让折叠组里出现一条没有解释的空行；
 * 3. **刚接线的三项不能被误标成不适用**：入队行为 / 播放淡入 / 首页位置记忆现在是真生效的，
 *    一旦有人把它们塞回"不适用"组，就是把自己实现过的功能又藏起来。
 */
class SettingsSchemaTest {

    private val specs = SettingsSchema.pages.flatMap { it.specs }

    @Test
    fun ids_are_unique_across_pages() {
        val duplicates = specs.groupBy { it.id }.filterValues { it.size > 1 }.keys
        assertTrue("重复的设置键：$duplicates", duplicates.isEmpty())
    }

    @Test
    fun every_unavailable_item_explains_itself() {
        val blank = specs.filter { it.unavailable != null && it.unavailable.isBlank() }
        assertTrue("这些项标了不适用却没写原因：${blank.map { it.id }}", blank.isEmpty())
    }

    @Test
    fun wired_items_are_not_marked_unavailable() {
        listOf(
            "queue_default_behavior", "playback_fade", "remember_home_card_position",
            // 歌词页四项此前标不适用，现在都已接线（本地匹配 / 来源偏好 / 逐字开关 / 本地在线优先）。
            "auto_use_best_lyric", "lyric_match_priority", "keep_provider_word_timing", "local_lyrics_priority",
            // 字幕页此前整组标不适用，现在共享底部字幕层与字幕页签都已接线。
            "hide_player_translation_subtitle", "subtitle_overlay_opacity", "subtitle_overlay_background",
            "subtitle_upcoming_lyrics_blur", "subtitle_font_scale", "subtitle_content_mode",
            // 性能诊断浮层已接线（实时 FPS + 堆内存，共用全局帧时钟）。
            "perf_diagnostics",
        ).forEach { id ->
            val spec = specs.firstOrNull { it.id == id }
            assertNotNull("缺少设置项 $id", spec)
            assertNull("$id 已经接线，不应标成不适用", spec!!.unavailable)
        }
    }

    @Test
    fun grid_card_specs_use_major_defaults_and_are_rendered_by_the_grid_group() {
        // 默认值取 major `HEX_CARD_MIN_SCALE_DEFAULT` / `HEX_CARD_MIN_OPACITY_DEFAULT`。
        val scale = specs.firstOrNull { it.id == "grid_view_min_card_scale" }
        assertNotNull("缺少网格最小缩放", scale)
        assertEquals("0.45", scale!!.default)
        assertEquals(0.2f, scale.min, 0.0001f)
        assertEquals(1.1f, scale.max, 0.0001f)

        val opacity = specs.firstOrNull { it.id == "grid_view_min_card_opacity" }
        assertNotNull("缺少网格最小透明度", opacity)
        assertEquals("0.4", opacity!!.default)
        assertEquals(0f, opacity.min, 0.0001f)
        assertEquals(1f, opacity.max, 0.0001f)

        val style = specs.firstOrNull { it.id == "grid3d_card_style" }
        assertNotNull("缺少首页卡片样式", style)
        assertEquals("card", style!!.default)
        assertNull("首页卡片样式已接线（image/card），不应标不适用", style.unavailable)

        // 这五项由 HomeAndPlaylistPage 的网格卡片组画，必须都在 schema 里（供搜索）且被排除出通用列表。
        val custom = setOf(
            "grid3d_card_style", "grid_view_full_bleed_cover", "grid_view_square_card",
            "grid_view_min_card_scale", "grid_view_min_card_opacity",
        )
        assertEquals(custom, SettingsSchema.customRenderedSpecIds)
        custom.forEach { id -> assertTrue("customRenderedSpecIds 里的 $id 不存在于 schema", specs.any { it.id == id }) }
    }

    @Test
    fun home_tab_visibility_defaults_to_visible() {
        // 默认必须"看得见"：新增的可见性开关如果默认 false，升级后首页会突然少三栏。
        listOf(
            "show_home_tab_folders",
            "show_home_tab_albums",
            "show_home_tab_artists",
            "show_home_directory_entry",
        ).forEach { id ->
            val spec = specs.firstOrNull { it.id == id }
            assertNotNull("缺少设置项 $id", spec)
            assertEquals("$id 的默认值应为 true", "true", spec!!.default)
        }
    }

    @Test
    fun subtitle_specs_match_upstream_defaults_and_ranges() {
        val hidden = specs.firstOrNull { it.id == "hide_player_translation_subtitle" }
        assertNotNull("缺少隐藏底部字幕层开关", hidden)
        assertEquals("false", hidden!!.default)

        val opacity = specs.firstOrNull { it.id == "subtitle_overlay_opacity" }
        assertNotNull("缺少字幕透明度", opacity)
        assertEquals("0.6", opacity!!.default)
        assertEquals(0.2f, opacity.min, 0.0001f)
        assertEquals(1f, opacity.max, 0.0001f)
        assertEquals(0.05f, opacity.step, 0.0001f)

        val scale = specs.firstOrNull { it.id == "subtitle_font_scale" }
        assertNotNull("缺少字幕缩放", scale)
        assertEquals("1.0", scale!!.default)
        assertEquals(0.85f, scale.min, 0.0001f)
        assertEquals(1.4f, scale.max, 0.0001f)
        assertEquals(0.05f, scale.step, 0.0001f)

        listOf("subtitle_overlay_background", "subtitle_upcoming_lyrics_blur").forEach { id ->
            val spec = specs.firstOrNull { it.id == id }
            assertNotNull("缺少字幕开关 $id", spec)
            assertEquals("$id 的默认值应为 true", "true", spec!!.default)
        }

        val contentMode = specs.firstOrNull { it.id == "subtitle_content_mode" }
        assertNotNull("缺少副字幕内容档", contentMode)
        assertEquals("translation", contentMode!!.default)
    }

    @Test
    fun every_page_belongs_to_a_listed_group() {
        SettingsSchema.pages.forEach { page ->
            assertTrue(
                "「${page.title}」的分组 ${page.group} 不在侧栏分组里",
                page.group in SettingsSchema.groups,
            )
        }
    }
}
