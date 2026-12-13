package dev.folia.gl

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * quad 顶点写出：坐标系为左上原点、y 向下，旋转正方向与 Canvas 一致（顺时针）。
 */
class SpriteGeometryTest {

    private fun readXy(out: FloatArray, vertex: Int): Pair<Float, Float> {
        val i = vertex * SpriteGeometry.FLOATS_PER_VERTEX
        return out[i] to out[i + 1]
    }

    private fun readUv(out: FloatArray, vertex: Int): Pair<Float, Float> {
        val i = vertex * SpriteGeometry.FLOATS_PER_VERTEX
        return out[i + 2] to out[i + 3]
    }

    @Test
    fun `无旋转时四角位置正确`() {
        val out = FloatArray(SpriteGeometry.VERTICES_PER_QUAD * SpriteGeometry.FLOATS_PER_VERTEX)
        SpriteGeometry.writeQuad(
            out = out,
            offset = 0,
            cx = 100f,
            cy = 50f,
            halfW = 20f,
            halfH = 10f,
            rotationRad = 0f,
            u0 = 0f,
            v0 = 0f,
            u1 = 1f,
            v1 = 1f,
            r = 1f,
            g = 1f,
            b = 1f,
            a = 1f,
        )
        // 三角形绕序：TL, TR, BL / TR, BR, BL
        assertEquals(80f to 40f, readXy(out, 0))
        assertEquals(120f to 40f, readXy(out, 1))
        assertEquals(80f to 60f, readXy(out, 2))
        assertEquals(120f to 40f, readXy(out, 3))
        assertEquals(120f to 60f, readXy(out, 4))
        assertEquals(80f to 60f, readXy(out, 5))

        assertEquals(0f to 0f, readUv(out, 0))
        assertEquals(1f to 0f, readUv(out, 1))
        assertEquals(0f to 1f, readUv(out, 2))
    }

    @Test
    fun `旋转九十度 顺时针 后换轴`() {
        val out = FloatArray(SpriteGeometry.VERTICES_PER_QUAD * SpriteGeometry.FLOATS_PER_VERTEX)
        SpriteGeometry.writeQuad(
            out = out,
            offset = 0,
            cx = 0f,
            cy = 0f,
            halfW = 10f,
            halfH = 5f,
            rotationRad = (Math.PI / 2).toFloat(),
            u0 = 0f,
            v0 = 0f,
            u1 = 1f,
            v1 = 1f,
            r = 1f,
            g = 1f,
            b = 1f,
            a = 1f,
        )
        // 顺时针 90°：局部左上 (-10,-5) → (5,-10)，右上 (10,-5) → (5,10)
        val (x0, y0) = readXy(out, 0)
        assertEquals(5f, x0, 1e-4f)
        assertEquals(-10f, y0, 1e-4f)
        val (x1, y1) = readXy(out, 1)
        assertEquals(5f, x1, 1e-4f)
        assertEquals(10f, y1, 1e-4f)
    }

    @Test
    fun `offset 递进可连续写多个 quad`() {
        val quadFloats = SpriteGeometry.VERTICES_PER_QUAD * SpriteGeometry.FLOATS_PER_VERTEX
        val out = FloatArray(quadFloats * 2)
        val next = SpriteGeometry.writeQuad(
            out, 0, 0f, 0f, 1f, 1f, 0f, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f,
        )
        assertEquals(quadFloats, next)
        val after = SpriteGeometry.writeQuad(
            out, next, 5f, 5f, 1f, 1f, 0f, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f,
        )
        assertEquals(quadFloats * 2, after)
    }
}
