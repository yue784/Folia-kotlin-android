package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 花火画质档纯函数（上游 `hanabiTuning.ts`）：满画质与降档的倍率、辉光级数。 */
class HanabiQualityTest {

    @Test
    fun `三档倍率与上游一致`() {
        assertEquals(1.0, HanabiQuality.ambientScale(HanabiRenderQuality.FULL), 1e-9)
        assertEquals(1.0, HanabiQuality.ambientScale(HanabiRenderQuality.BALANCED), 1e-9)
        assertEquals(0.6, HanabiQuality.ambientScale(HanabiRenderQuality.LOW), 1e-9)
        assertEquals(1.0, HanabiQuality.profile(HanabiRenderQuality.FULL).glowScale, 1e-9)
        assertEquals(0.7, HanabiQuality.profile(HanabiRenderQuality.BALANCED).glowScale, 1e-9)
        assertEquals(0.5, HanabiQuality.profile(HanabiRenderQuality.LOW).glowScale, 1e-9)
    }

    @Test
    fun `满画质辉光与渲染分辨率相同且不减级`() {
        val q = HanabiQuality.resolveGlowQuality(1080.0, 2400.0, 1.0, HanabiRenderQuality.FULL)
        assertEquals(1.0, q.scale, 1e-9)
        assertEquals(0, q.levelDrop)
        assertEquals(5, HanabiQuality.glowLevels(q.levelDrop))
    }

    @Test
    fun `降档时辉光分辨率变小并少降级数`() {
        val balanced = HanabiQuality.resolveGlowQuality(1080.0, 2400.0, 1.0, HanabiRenderQuality.BALANCED)
        assertTrue("balanced 应缩小辉光层：$balanced", balanced.scale < 1.0)
        assertTrue("balanced 应少降级数：$balanced", balanced.levelDrop >= 1)
        assertTrue(HanabiQuality.glowLevels(balanced.levelDrop) < HanabiQuality.GLOW_BASE_LEVELS)

        val low = HanabiQuality.resolveGlowQuality(1080.0, 2400.0, 1.0, HanabiRenderQuality.LOW)
        assertTrue("low 应比 balanced 更小：$low", low.scale <= balanced.scale)
        assertTrue("low 的辉光倍率应落在 0.375..0.5：$low", low.scale in 0.375..0.5)
        assertTrue(low.levelDrop >= balanced.levelDrop)
        assertTrue(HanabiQuality.glowLevels(low.levelDrop) < HanabiQuality.GLOW_BASE_LEVELS)
    }

    @Test
    fun `纹理池吸附与基础分辨率`() {
        assertEquals(1.0, HanabiQuality.resolveBaseResolution(0.5), 1e-9)
        assertEquals(1.5, HanabiQuality.resolveBaseResolution(1.5), 1e-9)
        assertEquals(2.0, HanabiQuality.resolveBaseResolution(3.0), 1e-9)
        assertEquals(1, HanabiQuality.nextPow2(1))
        assertEquals(1024, HanabiQuality.nextPow2(1000))
        assertEquals(1024, HanabiQuality.nextPow2(1024))
        assertEquals(2048, HanabiQuality.nextPow2(1025))
        assertEquals(1, HanabiQuality.glowLevels(99))
        // 降幅不超过 25% 时保持原分辨率（不可再降）。
        assertTrue(HanabiQuality.resolveGlowResolution(10.0, 10.0, 1.0, HanabiRenderQuality.LOW) <= 0.5)
    }
}
