package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath.Pt
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 字形几何的规格验收（上游 `nebbiaGlyphs.ts` 的纯数学部分）。
 *
 * 这三件事一旦偏了，画面会整体走形：太短的笔画要不要留、细分后端点是否对齐、
 * 手写变形的幅度是否仍然收在字格里。
 */
class NebbiaGlyphTest {

    @Test
    fun `量弧长时丢掉单点和过短的笔画`() {
        val g = NebbiaGlyphMath.measure(
            listOf(
                listOf(Pt(0.0, 0.0), Pt(1.0, 0.0)),          // 长度 1，保留
                listOf(Pt(0.5, 0.5)),                        // 单点，丢
                listOf(Pt(0.2, 0.2), Pt(0.201, 0.2)),        // 长度 0.001 <= 0.005，丢
            ),
        )
        assertEquals(1, g!!.strokes.size)
        assertEquals(1.0, g.total, 1e-9)
        assertEquals(listOf(0.0, 1.0), g.strokes[0].cum)
    }

    @Test
    fun `全是无效笔画时返回 null`() {
        assertNull(NebbiaGlyphMath.measure(emptyList()))
        assertNull(NebbiaGlyphMath.measure(listOf(listOf(Pt(0.1, 0.1)))))
    }

    @Test
    fun `Catmull-Rom 细分保留首尾端点`() {
        val pts = listOf(Pt(0.0, 0.0), Pt(0.5, 0.4), Pt(1.0, 0.0))
        val out = NebbiaGlyphMath.catmull(pts, 4)
        assertEquals((pts.size - 1) * 4 + 1, out.size)
        assertEquals(pts.first(), out.first())
        assertEquals(pts.last(), out.last())
        // 少于三个点原样返回。
        assertEquals(2, NebbiaGlyphMath.catmull(pts.take(2), 4).size)
    }

    @Test
    fun `沿笔画取点与法线`() {
        val g = NebbiaGlyphMath.measure(listOf(listOf(Pt(0.0, 0.0), Pt(1.0, 0.0))))!!
        val st = g.strokes[0]
        val mid = NebbiaGlyphMath.pointAt(st, 0.5)
        assertEquals(0.5, mid.x, 1e-9)
        assertEquals(0.0, mid.y, 1e-9)
        // 水平笔画的方向是 (1,0)，法线是 (-0,1)。
        assertEquals(0.0, mid.nx, 1e-9)
        assertEquals(1.0, mid.ny, 1e-9)
        // 超出末端夹到最后一点，不越界。
        val end = NebbiaGlyphMath.pointAt(st, 10.0)
        assertEquals(1.0, end.x, 1e-9)
    }

    @Test
    fun `变形不改笔画数且收在字格里`() {
        val base = pairGlyph()
        val warped = NebbiaGlyphMath.warp(base, deterministicRandom(), 0.6)
        assertEquals(base.strokes.size, warped.strokes.size)
        assertTrue("变形后总长应变化但仍有长度：${warped.total}", warped.total > 0.0)
        assertTrue(
            "变形幅度过大：总长 ${warped.total} 对比 ${base.total}",
            warped.total in base.total * 0.6..base.total * 1.4,
        )
        for (st in warped.strokes) {
            for (p in st.pts) {
                assertTrue("点越出字格：(${p.x}, ${p.y})", p.x in -0.06..1.06 && p.y in -0.06..1.06)
            }
        }
    }

    @Test
    fun `变形为 0 时原样返回`() {
        val base = pairGlyph()
        assertTrue(base === NebbiaGlyphMath.warp(base, deterministicRandom(), 0.0))
    }

    @Test
    fun `变形是确定的`() {
        val base = pairGlyph()
        val a = NebbiaGlyphMath.warp(base, deterministicRandom(), 0.6)
        val b = NebbiaGlyphMath.warp(base, deterministicRandom(), 0.6)
        assertEquals(a.strokes.size, b.strokes.size)
        for (i in a.strokes.indices) {
            assertEquals(a.strokes[i].pts.size, b.strokes[i].pts.size)
            for (j in a.strokes[i].pts.indices) {
                assertEquals(a.strokes[i].pts[j].x, b.strokes[i].pts[j].x, 0.0)
                assertEquals(a.strokes[i].pts[j].y, b.strokes[i].pts[j].y, 0.0)
            }
        }
    }

    @Test
    fun `细分后相邻点间距不出现跳变`() {
        val base = pairGlyph()
        val warped = NebbiaGlyphMath.warp(base, deterministicRandom(), 0.6)
        for (st in warped.strokes) {
            val cum = st.cum
            for (i in 1 until cum.size) {
                val seg = cum[i] - cum[i - 1]
                assertTrue("第 $i 段长度为负", seg >= 0.0)
                assertTrue("第 $i 段过长：$seg", seg < 0.6)
            }
            assertTrue("累计弧长应等于笔画长度", abs(cum.last() - st.len) < 1e-9)
        }
    }

    // ---- fixture ----

    private fun pairGlyph(): NebbiaGlyphMath.Glyph = NebbiaGlyphMath.measure(
        listOf(
            listOf(Pt(0.2, 0.2), Pt(0.5, 0.18), Pt(0.8, 0.2)),
            listOf(Pt(0.25, 0.75), Pt(0.75, 0.8)),
        ),
    )!!

    /** 固定序列的伪随机，避免测试依赖上游 RNG 的具体实现。 */
    private fun deterministicRandom(): () -> Double {
        var s = 123456789
        return {
            s = s * 1103515245 + 12345
            ((s ushr 16) and 0x7fff) / 32768.0
        }
    }

    @Test
    fun `两点间距离与弧长一致`() {
        val g = NebbiaGlyphMath.measure(listOf(listOf(Pt(0.0, 0.0), Pt(0.3, 0.4))))!!
        assertEquals(hypot(0.3, 0.4), g.total, 1e-9)
    }
}
