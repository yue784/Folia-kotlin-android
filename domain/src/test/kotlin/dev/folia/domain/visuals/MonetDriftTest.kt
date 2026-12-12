package dev.folia.domain.visuals

import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetVisuals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 莫奈漂移算法与调参模型的规格验收。
 *
 * 关键约束（与上游 `monetBackgroundDrift.ts` 一致）：
 *  - 采样数 = 156 + 1（含首尾）；
 *  - 三通道归一化到 ±1，位移/缩放预算才精确；
 *  - 轨道首尾闭合（0 与 1 处姿态一致），循环无缝；
 *  - 位移为 0 时只有最小缩放，不抖动。
 */
class MonetDriftTest {

    private fun track(strength: Float) = MonetDrift.build(strength)

    @Test
    fun `采样点数含首尾共157个`() {
        assertEquals(157, track(0.5f).sampleCount)
    }

    @Test
    fun `一圈时长为240秒`() {
        assertEquals(240_000L, track(0.5f).durationMs)
    }

    @Test
    fun `强度1时最大位移为百分之3点4`() {
        assertEquals(3.4f, track(1f).travelPercent, 1e-4f)
    }

    @Test
    fun `最小缩放必须盖住边缘`() {
        val t = track(1f)
        // 必须严格大于 1 + 2*位移/100，否则平移会把图片边缘拖进画面。
        val geometricMin = 1f + (t.travelPercent / 100f) * 2f
        assertTrue(t.minScale > geometricMin)
    }

    @Test
    fun `强度0时无位移且缩放为最小`() {
        val t = track(0f)
        assertEquals(0f, t.travelPercent, 1e-6f)
        val pose = t.poseAt(0.37f)
        assertEquals(0f, pose.translateXPercent, 1e-6f)
        assertEquals(0f, pose.translateYPercent, 1e-6f)
        assertEquals(t.minScale, pose.scale, 1e-6f)
    }

    @Test
    fun `轨道首尾闭合可无缝循环`() {
        val t = track(0.8f)
        val start = t.poseAt(0f)
        val end = t.poseAt(1f)
        assertEquals(start.translateXPercent, end.translateXPercent, 1e-3f)
        assertEquals(start.translateYPercent, end.translateYPercent, 1e-3f)
        assertEquals(start.scale, end.scale, 1e-3f)
    }

    @Test
    fun `位移不超过预算`() {
        val t = track(1f)
        var maxAbs = 0f
        for (i in 0..100) {
            val pose = t.poseAt(i / 100f)
            maxAbs = maxOf(maxAbs, abs(pose.translateXPercent), abs(pose.translateYPercent))
        }
        assertTrue("位移应被夹在预算内: $maxAbs", maxAbs <= t.travelPercent + 1e-3f)
    }

    @Test
    fun `相同强度结果确定`() {
        val a = track(0.5f).poseAt(0.42f)
        val b = track(0.5f).poseAt(0.42f)
        assertEquals(a, b)
    }

    @Test
    fun `调参模型默认值与上游一致`() {
        val v = MonetVisuals.DEFAULT
        assertEquals(MonetBackgroundLayout.HALF_PANE_GRADIENT, v.backgroundLayout)
        assertTrue(v.backgroundDriftEnabled)
        assertEquals(0.5f, v.backgroundDriftStrength, 1e-6f)
        assertTrue(v.backgroundStreaksEnabled)
        assertTrue(v.keywordColoringEnabled)
        assertEquals(1.2f, v.fontScale, 1e-6f)
        assertTrue(v.showAudioVisualization)
        // 智能动感预留位默认关闭。
        assertFalse(v.beatReactive)
        assertEquals(0f, v.beatIntensity, 1e-6f)
    }
}
