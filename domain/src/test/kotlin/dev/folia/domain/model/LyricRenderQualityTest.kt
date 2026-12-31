package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 歌词画布分辨率与抗锯齿（上游 `lyricRenderQuality.ts`）的纯函数回归。 */
class LyricRenderQualityTest {

    @Test
    fun `scaleFactor 只认合法挡位`() {
        assertEquals(0.5, LyricRenderQuality(scale = "0.5").scaleFactor, 0.0)
        assertEquals(0.75, LyricRenderQuality(scale = "0.75").scaleFactor, 0.0)
        assertEquals(1.0, LyricRenderQuality(scale = "1").scaleFactor, 0.0)
        assertEquals(1.5, LyricRenderQuality(scale = "1.5").scaleFactor, 0.0)
        assertEquals(2.0, LyricRenderQuality(scale = "2").scaleFactor, 0.0)
        // 非法值落回 1
        assertEquals(1.0, LyricRenderQuality(scale = "3").scaleFactor, 0.0)
        assertEquals(1.0, LyricRenderQuality(scale = "garbage").scaleFactor, 0.0)
    }

    @Test
    fun `resolveAntialias auto 用样式默认，on-off 强制`() {
        val on = LyricRenderQuality(antialias = "on")
        val off = LyricRenderQuality(antialias = "off")
        val auto = LyricRenderQuality(antialias = "auto")
        assertTrue(on.resolveAntialias(styleDefault = false))
        assertFalse(off.resolveAntialias(styleDefault = true))
        assertTrue(auto.resolveAntialias(styleDefault = true))
        assertFalse(auto.resolveAntialias(styleDefault = false))
    }

    @Test
    fun `resolvePixelRatio 超采样封顶且不低于基础密度`() {
        val q = LyricRenderQuality(scale = "2")
        // 2× 屏再超采样 2× 会被封到 3
        assertEquals(3.0, q.resolvePixelRatio(base = 2.0), 0.0)
        // 1.5× 屏 × 2 = 3，恰好到上限
        assertEquals(3.0, q.resolvePixelRatio(base = 1.5), 0.0)
        assertEquals(2.0, q.resolvePixelRatio(base = 1.0), 0.0)
        // 缩小档不封顶也不抬底
        val down = LyricRenderQuality(scale = "0.5")
        assertEquals(1.0, down.resolvePixelRatio(base = 2.0), 0.0)
        assertEquals(0.5, down.resolvePixelRatio(base = 1.0), 0.0)
        // 非法基础密度按 1 处理，再乘上倍率
        assertEquals(2.0, q.resolvePixelRatio(base = 0.0), 0.0)
        assertEquals(2.0, q.resolvePixelRatio(base = Double.NaN), 0.0)
    }

    @Test
    fun `fromSettings 丢弃非法值`() {
        assertEquals("1", LyricRenderQuality.fromSettings(mapOf("lyric_render_scale" to "9")).scale)
        assertEquals("1.5", LyricRenderQuality.fromSettings(mapOf("lyric_render_scale" to "1.5")).scale)
        // 存档里的 global 只出现在样式覆盖上，全局读成 1
        assertEquals("1", LyricRenderQuality.fromSettings(mapOf("lyric_render_scale" to "global")).scale)
        assertEquals("off", LyricRenderQuality.fromSettings(mapOf("lyric_antialias" to "off")).antialias)
        assertEquals("auto", LyricRenderQuality.fromSettings(mapOf("lyric_antialias" to "weird")).antialias)
        assertEquals("auto", LyricRenderQuality.fromSettings(emptyMap()).antialias)
    }

    @Test
    fun `resolve 样式覆盖优先于全局`() {
        val global = LyricRenderQuality(scale = "1.5", antialias = "on")
        val resolved = LyricRenderQuality.resolve(global, overrideScale = "0.75", overrideAntialias = "off")
        assertEquals("0.75", resolved.scale)
        assertEquals("off", resolved.antialias)

        // 覆盖是 global 时跟随全局
        val follow = LyricRenderQuality.resolve(global, overrideScale = "global", overrideAntialias = "global")
        assertEquals("1.5", follow.scale)
        assertEquals("on", follow.antialias)

        // 抗锯齿覆盖只有 on/off 有效，其它（如 auto）跟随全局
        val fallback = LyricRenderQuality.resolve(global, overrideScale = "global", overrideAntialias = "auto")
        assertEquals("on", fallback.antialias)
    }
}
