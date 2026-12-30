package dev.folia.domain.settings

import dev.folia.domain.config.ConfigCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跨端动效设置键兼容层测试。
 *
 * 对照 `chthollyphile/folia-major` 的 `useMotionSettingsStore.ts` 与
 * `useVisualizerSettingsStore.ts`：上游用 camelCase 降级键、`static_mode`
 * 以及单键 `visualizer_frame_rate`（off / 60 / 90 / 120）。
 */
class MotionSettingsKeysTest {

    @Test
    fun `normalizeKey maps upstream camelCase and static mode`() {
        assertEquals(
            "reduce_motion_collection_morph",
            MotionSettingsKeys.normalizeKey("reduce_motion_collectionMorph"),
        )
        assertEquals(
            "reduce_motion_ui_micro_motion",
            MotionSettingsKeys.normalizeKey("reduce_motion_uiMicroMotion"),
        )
        assertEquals("enable_static_mode", MotionSettingsKeys.normalizeKey("static_mode"))
        assertEquals("reduce_motion_follow_system", MotionSettingsKeys.normalizeKey("reduce_motion_follow_system"))
    }

    @Test
    fun `normalize expands upstream frame rate into local toggle and value`() {
        val on = MotionSettingsKeys.normalize(
            mapOf(
                "reduce_motion_collectionMorph" to "true",
                "static_mode" to "true",
                "visualizer_frame_rate" to "90",
            ),
        )
        assertEquals("true", on["reduce_motion_collection_morph"])
        assertEquals("true", on["enable_static_mode"])
        assertEquals("true", on["visualizer_frame_rate"])
        assertEquals("90", on["visualizer_frame_rate_value"])

        val off = MotionSettingsKeys.normalize(mapOf("visualizer_frame_rate" to "off"))
        assertEquals("false", off["visualizer_frame_rate"])
        assertEquals(null, off["visualizer_frame_rate_value"])
    }

    @Test
    fun `normalize keeps local frame rate pair and fills missing default`() {
        val local = MotionSettingsKeys.normalize(
            mapOf("visualizer_frame_rate" to "true", "visualizer_frame_rate_value" to "60"),
        )
        assertEquals("true", local["visualizer_frame_rate"])
        assertEquals("60", local["visualizer_frame_rate_value"])

        val noValue = MotionSettingsKeys.normalize(mapOf("visualizer_frame_rate" to "true"))
        assertEquals("120", noValue["visualizer_frame_rate_value"])
    }

    @Test
    fun `toMajor produces upstream keys and single frame rate`() {
        val major = MotionSettingsKeys.toMajor(
            mapOf(
                "reduce_motion_transition_overlay" to "true",
                "enable_static_mode" to "true",
                "visualizer_frame_rate" to "true",
                "visualizer_frame_rate_value" to "60",
            ),
        )
        assertEquals("true", major["reduce_motion_transitionOverlay"])
        assertEquals("true", major["static_mode"])
        assertEquals("60", major["visualizer_frame_rate"])
        assertFalse("visualizer_frame_rate_value" in major)

        val off = MotionSettingsKeys.toMajor(mapOf("visualizer_frame_rate" to "false"))
        assertEquals("off", off["visualizer_frame_rate"])

        val offWithStaleValue = MotionSettingsKeys.toMajor(
            mapOf("visualizer_frame_rate" to "false", "visualizer_frame_rate_value" to "90"),
        )
        assertEquals("off", offWithStaleValue["visualizer_frame_rate"])
    }

    @Test
    fun `roundtrip preserves motion settings in both directions`() {
        val local = mapOf(
            "reduce_motion_collection_morph" to "true",
            "reduce_motion_transition_overlay" to "false",
            "reduce_motion_ui_micro_motion" to "true",
            "reduce_motion_follow_system" to "true",
            "enable_static_mode" to "false",
            "visualizer_frame_rate" to "true",
            "visualizer_frame_rate_value" to "90",
            "home_focus_albums" to "2",
        )
        assertEquals(local, MotionSettingsKeys.normalize(MotionSettingsKeys.toMajor(local)))
        assertTrue(MotionSettingsKeys.toMajor(local)["reduce_motion_uiMicroMotion"] == "true")
    }

    @Test
    fun `config codec roundtrips major keys and frame rate`() {
        val local = mapOf(
            "reduce_motion_collection_morph" to "true",
            "enable_static_mode" to "false",
            "visualizer_frame_rate" to "true",
            "visualizer_frame_rate_value" to "60",
            "theme_preset" to "dark",
        )
        assertEquals(local, ConfigCodec.decode(ConfigCodec.encode(local)))

        val fromMajor = mapOf(
            "reduce_motion_collectionMorph" to "true",
            "static_mode" to "true",
            "visualizer_frame_rate" to "90",
        )
        val decoded = ConfigCodec.decode(ConfigCodec.encode(fromMajor))
        assertEquals("true", decoded!!["reduce_motion_collection_morph"])
        assertEquals("true", decoded["enable_static_mode"])
        assertEquals("true", decoded["visualizer_frame_rate"])
        assertEquals("90", decoded["visualizer_frame_rate_value"])
    }
}
