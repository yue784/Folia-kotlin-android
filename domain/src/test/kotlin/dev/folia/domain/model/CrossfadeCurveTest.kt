package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 交叉淡化曲线的验收：等功率（功率守恒）、端点、进度映射、配置解析。
 *
 * 关键不变量：任意进度下 `gainOut² + gainIn² ≈ 1`。这条一旦破，交界处不是凹陷就是爆音。
 */
class CrossfadeCurveTest {

    @Test
    fun `endpoints are exact`() {
        // progress=0：旧曲满、新曲零；progress=1：反之。
        assertEquals(1f, CrossfadeCurve.gainOut(0f), 1e-6f)
        assertEquals(0f, CrossfadeCurve.gainIn(0f), 1e-6f)
        assertEquals(0f, CrossfadeCurve.gainOut(1f), 1e-6f)
        assertEquals(1f, CrossfadeCurve.gainIn(1f), 1e-6f)
    }

    @Test
    fun `midpoint is equal power not half amplitude`() {
        // 中点两路都应是 0.707(=√½)，不是线性的 0.5——这正是等功率与线性淡化的区别。
        val mid = 0.5f
        assertEquals(0.7071f, CrossfadeCurve.gainOut(mid), 1e-3f)
        assertEquals(0.7071f, CrossfadeCurve.gainIn(mid), 1e-3f)
    }

    @Test
    fun `power is conserved across the whole curve`() {
        // 扫 0..1，任意点的两路功率和都≈1（等功率的核心保证）。
        var p = 0f
        while (p <= 1f) {
            val power = CrossfadeCurve.gainOut(p) * CrossfadeCurve.gainOut(p) +
                CrossfadeCurve.gainIn(p) * CrossfadeCurve.gainIn(p)
            assertEquals("power at p=$p", 1f, power, 2e-3f)
            p += 0.01f
        }
    }

    @Test
    fun `gainOut monotonically decreases and gainIn increases`() {
        var prevOut = CrossfadeCurve.gainOut(0f)
        var prevIn = CrossfadeCurve.gainIn(0f)
        var p = 0.05f
        while (p <= 1f) {
            val out = CrossfadeCurve.gainOut(p)
            val inn = CrossfadeCurve.gainIn(p)
            assertTrue("out should not rise at p=$p", out <= prevOut + 1e-6f)
            assertTrue("in should not fall at p=$p", inn >= prevIn - 1e-6f)
            prevOut = out; prevIn = inn
            p += 0.05f
        }
    }

    @Test
    fun `progress clamps out of range inputs`() {
        assertEquals(0f, CrossfadeCurve.progress(-100L, 5000L), 1e-6f)
        assertEquals(1f, CrossfadeCurve.progress(9000L, 5000L), 1e-6f)
        assertEquals(0.5f, CrossfadeCurve.progress(2500L, 5000L), 1e-6f)
    }

    @Test
    fun `zero or negative duration means instant switch`() {
        // 时长为 0 视为瞬切：进度直接到头（旧曲归零、新曲满），不会除零。
        assertEquals(1f, CrossfadeCurve.progress(0L, 0L), 1e-6f)
        assertEquals(1f, CrossfadeCurve.progress(100L, -10L), 1e-6f)
    }

    @Test
    fun `transition config parses settings with defaults`() {
        val defaults = TransitionConfig.fromSettings(emptyMap())
        assertFalse("过渡默认关闭", defaults.enabled)
        // 缺键 = 从没打开过设置页，与 SettingsSchema 的默认值一致：智能过渡。
        assertEquals(TransitionMode.AUTO, defaults.mode)
        assertEquals(5_000L, defaults.durationMs)
        assertTrue(defaults.playbackFade)

        val custom = TransitionConfig.fromSettings(
            mapOf(
                "automix_enabled" to "true",
                "transition_mode" to "automix",
                "crossfade_max_seconds" to "8",
                "playback_fade" to "false",
            ),
        )
        assertTrue(custom.enabled)
        assertEquals(TransitionMode.AUTOMIX, custom.mode)
        assertEquals(8_000L, custom.durationMs)
        assertFalse(custom.playbackFade)
        assertEquals(8_000L, custom.effectiveCrossfadeMs)
    }

    @Test
    fun `unknown transition key falls back to crossfade`() {
        // 枚举层面的兜底仍是淡入淡出：读到坏值时不猜「智能」，也不静音。
        assertEquals(TransitionMode.CROSSFADE, TransitionMode.fromKey("nope"))
        assertEquals(TransitionMode.CROSSFADE, TransitionMode.fromKey(null))
    }

    @Test
    fun `effective crossfade is zero when disabled and clamped when enabled`() {
        assertEquals(0L, TransitionConfig(enabled = false, durationMs = 5000L).effectiveCrossfadeMs)
        // 低于下限夹到 1s，高于上限夹到 25s。
        assertEquals(1_000L, TransitionConfig(enabled = true, durationMs = 200L).effectiveCrossfadeMs)
        assertEquals(25_000L, TransitionConfig(enabled = true, durationMs = 99_000L).effectiveCrossfadeMs)
    }
}
