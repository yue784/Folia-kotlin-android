package dev.folia.domain.recommendation

import dev.folia.domain.model.PreferenceValue
import dev.folia.domain.model.RecommendationPreference
import dev.folia.domain.model.RecommendationPreferencesEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationPreferencesTest {

    private val choice = RecommendationPreference.Choice(
        key = "mix",
        label = "比例",
        options = listOf(
            RecommendationPreference.Option("a", "A"),
            RecommendationPreference.Option("b", "B"),
        ),
        value = "a",
        defaultValue = "a",
    )

    private val ratio = RecommendationPreference.Ratio(
        key = "fresh",
        label = "新鲜度",
        min = 0f,
        max = 1f,
        defaultValue = 0.5f,
        value = 0.5f,
        snapWithin = 0.1f,
    )

    @Test
    fun `清洗丢重复 key 并夹回范围`() {
        // 选项式的值由构造器保证合法（不在选项里直接拒绝构造），这里验证「重复 key 只留第一项」
        // 与「滑杆越界夹回」。
        val duplicate = choice.copy(value = "b")
        val out = RecommendationPreferencesEditor.sanitize(listOf(duplicate, choice, ratio.copy(value = 9f)))
        assertEquals(2, out.size)
        assertEquals("b", (out[0] as RecommendationPreference.Choice).value)
        assertEquals(1f, (out[1] as RecommendationPreference.Ratio).value, 1e-4f)
    }

    @Test
    fun `滑杆吸附默认值`() {
        val near = RecommendationPreferencesEditor.sanitize(listOf(ratio.copy(value = 0.52f)))
        assertEquals(0.5f, (near[0] as RecommendationPreference.Ratio).value, 1e-4f)
        val far = RecommendationPreferencesEditor.sanitize(listOf(ratio.copy(value = 0.9f)))
        assertEquals(0.9f, (far[0] as RecommendationPreference.Ratio).value, 1e-4f)
    }

    @Test
    fun `差异只列出真正改动且合法的项`() {
        val items = listOf(choice, ratio)
        assertTrue(RecommendationPreferencesEditor.changes(items, emptyMap()).isEmpty())
        assertTrue(
            RecommendationPreferencesEditor.changes(
                items,
                mapOf("mix" to PreferenceValue.Text("a")),
            ).isEmpty(),
        )
        assertTrue(
            "非法选项不应写回",
            RecommendationPreferencesEditor.changes(
                items,
                mapOf("mix" to PreferenceValue.Text("zzz")),
            ).isEmpty(),
        )
        val changes = RecommendationPreferencesEditor.changes(
            items,
            mapOf("mix" to PreferenceValue.Text("b"), "fresh" to PreferenceValue.Number(0.8f)),
        )
        assertEquals(setOf("mix", "fresh"), changes.keys)
    }

    @Test
    fun `apply 写回并夹取`() {
        val next = RecommendationPreferencesEditor.apply(
            listOf(choice, ratio),
            mapOf("mix" to PreferenceValue.Text("b"), "fresh" to PreferenceValue.Number(5f)),
        )
        assertEquals("b", (next[0] as RecommendationPreference.Choice).value)
        assertEquals(1f, (next[1] as RecommendationPreference.Ratio).value, 1e-4f)
    }

    @Test
    fun `本端偏好从设置读取并给出调参快照`() {
        val defaults = LocalRecommendationPreferences.tuning(emptyMap())
        assertEquals(LocalRecommendationPreferences.Mix.BALANCED, defaults.mix)
        assertEquals(30, defaults.dailySize)
        assertEquals(20, defaults.fmSize)

        val custom = LocalRecommendationPreferences.tuning(
            mapOf(
                LocalRecommendationPreferences.MIX to "discover",
                LocalRecommendationPreferences.DAILY_SIZE to "50",
                LocalRecommendationPreferences.FM_SIZE to "30",
            ),
        )
        assertEquals(LocalRecommendationPreferences.Mix.DISCOVER, custom.mix)
        assertEquals(50, custom.dailySize)
        assertEquals(30, custom.fmSize)

        // 坏值回落默认
        val broken = LocalRecommendationPreferences.tuning(
            mapOf(
                LocalRecommendationPreferences.MIX to "???",
                LocalRecommendationPreferences.DAILY_SIZE to "999",
                LocalRecommendationPreferences.FM_SIZE to "999",
            ),
        )
        assertEquals(LocalRecommendationPreferences.Mix.BALANCED, broken.mix)
        assertEquals(30, broken.dailySize)
        assertEquals(20, broken.fmSize)
    }

    @Test
    fun `本端偏好面板项与改成设置键`() {
        val prefs = LocalRecommendationPreferences.preferences(emptyMap())
        assertEquals(3, prefs.items.size)
        val settings = LocalRecommendationPreferences.settingsOf(
            mapOf(
                LocalRecommendationPreferences.MIX to PreferenceValue.Text("familiar"),
                LocalRecommendationPreferences.DAILY_SIZE to PreferenceValue.Text("20"),
                LocalRecommendationPreferences.FM_SIZE to PreferenceValue.Text("10"),
            ),
        )
        assertEquals("familiar", settings[LocalRecommendationPreferences.MIX])
        assertEquals("20", settings[LocalRecommendationPreferences.DAILY_SIZE])
        assertEquals("10", settings[LocalRecommendationPreferences.FM_SIZE])
        assertFalse(settings.isEmpty())
    }
}
