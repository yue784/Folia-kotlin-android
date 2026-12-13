package dev.folia.gl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 对齐上游 `src/utils/lyricRenderQuality.ts` 的纯函数行为。
 * 这些数值直接决定 GL 表面的分辨率与 MSAA，错一位就是全样式画面糊/爆显存。
 */
class GlRenderQualityTest {

    @Test
    fun `normalize 只接受五个合法倍率`() {
        assertEquals(0.5f, GlRenderQuality.normalize("0.5", "auto").scale, 0f)
        assertEquals(0.75f, GlRenderQuality.normalize("0.75", "auto").scale, 0f)
        assertEquals(1f, GlRenderQuality.normalize("1", "auto").scale, 0f)
        assertEquals(1.5f, GlRenderQuality.normalize("1.5", "auto").scale, 0f)
        assertEquals(2f, GlRenderQuality.normalize("2", "auto").scale, 0f)

        // 不在清单里的值一律回默认，不做区间夹取（上游 isLyricRenderScale 是白名单）。
        assertEquals(1f, GlRenderQuality.normalize("1.2", "auto").scale, 0f)
        assertEquals(1f, GlRenderQuality.normalize("4", "auto").scale, 0f)
        assertEquals(1f, GlRenderQuality.normalize(null, null).scale, 0f)
        assertEquals(1f, GlRenderQuality.normalize("abc", "nope").scale, 0f)
    }

    @Test
    fun `normalize 抗锯齿只认 auto on off`() {
        assertEquals(GlAntialias.AUTO, GlRenderQuality.normalize("1", "auto").antialias)
        assertEquals(GlAntialias.ON, GlRenderQuality.normalize("1", "on").antialias)
        assertEquals(GlAntialias.OFF, GlRenderQuality.normalize("1", "off").antialias)
        assertEquals(GlAntialias.AUTO, GlRenderQuality.normalize("1", "always").antialias)
    }

    @Test
    fun `resolvePixelRatio 放大不超过上限 缩小如实生效`() {
        // 1× 基准、1.5× 放大 → 1.5
        assertEquals(1.5f, GlRenderQuality.resolvePixelRatio(1f, 1.5f), 1e-6f)
        // 2× 屏再放大 2× 会被上限 3 卡住
        assertEquals(3f, GlRenderQuality.resolvePixelRatio(2f, 2f), 1e-6f)
        // 基准本身已超过上限时不再往上加
        assertEquals(4f, GlRenderQuality.resolvePixelRatio(4f, 2f), 1e-6f)
        // 缩小照样生效
        assertEquals(0.5f, GlRenderQuality.resolvePixelRatio(1f, 0.5f), 1e-6f)
        // 非法基准按 1 处理
        assertEquals(1f, GlRenderQuality.resolvePixelRatio(0f, 1f), 1e-6f)
        assertEquals(1f, GlRenderQuality.resolvePixelRatio(Float.NaN, 1f), 1e-6f)
    }

    @Test
    fun `resolveAntialias auto 跟随样式默认`() {
        assertTrue(GlRenderQuality.resolveAntialias(GlAntialias.AUTO, styleDefault = true))
        assertFalse(GlRenderQuality.resolveAntialias(GlAntialias.AUTO, styleDefault = false))
        assertTrue(GlRenderQuality.resolveAntialias(GlAntialias.ON, styleDefault = false))
        assertFalse(GlRenderQuality.resolveAntialias(GlAntialias.OFF, styleDefault = true))
    }

    @Test
    fun `默认值与上游一致`() {
        assertEquals(1f, GlRenderQuality.DEFAULT.scale, 0f)
        assertEquals(GlAntialias.AUTO, GlRenderQuality.DEFAULT.antialias)
        assertEquals(3f, GlRenderQuality.MAX_PIXEL_RATIO, 0f)
        assertEquals("lyric_render_quality", GlRenderQuality.STORAGE_KEY)
    }
}
