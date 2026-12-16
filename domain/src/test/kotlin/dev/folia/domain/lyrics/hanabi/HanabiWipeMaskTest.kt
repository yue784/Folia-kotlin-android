package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 花火 wipe 蒙版几何：单字显露四边形与凸四边形裁剪（含 UV 插值）。 */
class HanabiWipeMaskTest {

    @Test
    fun `reveal 为零时不生成蒙版`() {
        assertNull(HanabiWipeMask.maskQuad(0.0, 0.0, 0.0, 20.0, 10.0, 0.0))
    }

    @Test
    fun `满 reveal 的蒙版覆盖字宽加余量且法线半高为字号倍数`() {
        val quad = HanabiWipeMask.maskQuad(cx = 100.0, cy = 50.0, angle = 0.0, advance = 20.0, size = 10.0, reveal = 1.0)
        assertNotNull(quad)
        val q = quad!!
        val along = 20.0 + 10.0 * 0.2 * 2
        val minX = q.filterIndexed { i, _ -> i % 2 == 0 }.minOrNull()!!
        val maxX = q.filterIndexed { i, _ -> i % 2 == 0 }.maxOrNull()!!
        val minY = q.filterIndexed { i, _ -> i % 2 == 1 }.minOrNull()!!
        val maxY = q.filterIndexed { i, _ -> i % 2 == 1 }.maxOrNull()!!
        assertEquals(100.0 - along / 2, minX, 1e-9)
        assertEquals(100.0 + along / 2, maxX, 1e-9)
        assertEquals(50.0 - 10.0 * 0.85, minY, 1e-9)
        assertEquals(50.0 + 10.0 * 0.85, maxY, 1e-9)
    }

    @Test
    fun `半 reveal 的蒙版从左端长到中线`() {
        val q = HanabiWipeMask.maskQuad(0.0, 0.0, 0.0, 20.0, 10.0, 0.5)!!
        val minX = q.filterIndexed { i, _ -> i % 2 == 0 }.minOrNull()!!
        val maxX = q.filterIndexed { i, _ -> i % 2 == 0 }.maxOrNull()!!
        assertEquals(-12.0, minX, 1e-9)
        assertEquals(0.0, maxX, 1e-9)
    }

    @Test
    fun `完全在蒙版内的字格原样保留且 UV 不变`() {
        val clip = HanabiWipeMask.maskQuad(0.0, 0.0, 0.0, 100.0, 40.0, 1.0)!!
        val qx = doubleArrayOf(-5.0, 5.0, 5.0, -5.0)
        val qy = doubleArrayOf(-5.0, -5.0, 5.0, 5.0)
        val qu = floatArrayOf(0f, 1f, 1f, 0f)
        val qv = floatArrayOf(0f, 0f, 1f, 1f)
        val c = HanabiWipeMask.clipQuad(qx, qy, qu, qv, clip)
        assertNotNull(c)
        assertEquals(4, c!!.size)
        for (i in 0 until 4) {
            assertEquals(qx[i], c.xs[i], 1e-9)
            assertEquals(qy[i], c.ys[i], 1e-9)
            assertEquals(qu[i], c.us[i], 1e-6f)
            assertEquals(qv[i], c.vs[i], 1e-6f)
        }
    }

    @Test
    fun `蒙版只覆盖字格左半时裁掉右半并插值 UV`() {
        // 字格 x∈[-10,10]，蒙版只到 x=0。
        val clip = HanabiWipeMask.maskQuad(-10.0, 0.0, 0.0, 20.0, 40.0, 0.5)!!
        val qx = doubleArrayOf(-10.0, 10.0, 10.0, -10.0)
        val qy = doubleArrayOf(-5.0, -5.0, 5.0, 5.0)
        val qu = floatArrayOf(0f, 1f, 1f, 0f)
        val qv = floatArrayOf(0f, 0f, 1f, 1f)
        val c = HanabiWipeMask.clipQuad(qx, qy, qu, qv, clip)
        assertNotNull(c)
        assertTrue("应裁成多边形：${c!!.size}", c.size >= 4)
        val maxX = c.xs.max()
        assertTrue("裁剪后不应越过蒙版右缘：$maxX", maxX <= 0.0 + 1e-9)
        // 右缘两点的 u 应在 0.5 附近。
        for (i in 0 until c.size) {
            if (abs(c.xs[i] - 0.0) < 1e-6) {
                assertEquals(0.5f, c.us[i], 1e-4f)
            }
        }
    }

    @Test
    fun `完全在蒙版外时返回空`() {
        val clip = HanabiWipeMask.maskQuad(100.0, 0.0, 0.0, 10.0, 10.0, 1.0)!!
        val qx = doubleArrayOf(-5.0, 5.0, 5.0, -5.0)
        val qy = doubleArrayOf(-5.0, -5.0, 5.0, 5.0)
        val c = HanabiWipeMask.clipQuad(qx, qy, floatArrayOf(0f, 1f, 1f, 0f), floatArrayOf(0f, 0f, 1f, 1f), clip)
        assertNull(c)
    }
}
