package dev.folia.domain.lyrics.hanabi

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 花火 wipe 入场的多边形蒙版（上游 `text/lyricText.ts` 的 `wipeMask`）。
 *
 * 上游给每个可见字画一块沿基线方向、按 `pose.reveal` 由左向右显露的矩形，把这组矩形合成一张
 * 蒙版，挂在**整个 masked 容器**（阴影 / 描边 / 光晕 / 特效 / 主层共五层）上。这里提供两部分
 * 纯几何：生成单字蒙版四边形，以及把任意带 UV 的凸四边形裁剪到该蒙版内（Sutherland–Hodgman），
 * 供渲染层替代之前「只裁字格本身」的近似。
 */
object HanabiWipeMask {

    /** 蒙版沿法线方向的半高（字号倍数，上游 `-size * 0.85 .. size * 0.85`）。 */
    const val NORMAL_HALF = 0.85

    /** 沿基线方向两侧的余量（字号倍数，上游 `size * 0.2`）。 */
    const val MARGIN = 0.2

    /**
     * 单个字的蒙版四边形（场景坐标，8 个数：左上 → 右上 → 右下 → 左下）。
     *
     * @param cx/cy 字心（`rig.x + pose.dx * size`, `rig.y + pose.dy * size`）
     * @param angle 基线角度（`rig.angle`）
     * @param advance 字形步进宽度（像素，`glyph.advance`）
     * @param size 字号（像素）
     * @param reveal 沿行方向显露的比例 0..1
     * @return reveal 为 0 时退化为空，返回 null
     */
    fun maskQuad(
        cx: Double,
        cy: Double,
        angle: Double,
        advance: Double,
        size: Double,
        reveal: Double,
    ): DoubleArray? {
        val rv = reveal.coerceIn(0.0, 1.0)
        val along = advance + size * MARGIN * 2
        val t0 = -along / 2
        val t1 = t0 + along * rv
        if (t1 <= t0 + 1e-9) return null
        val tx = cos(angle)
        val ty = sin(angle)
        val nx = -ty
        val ny = tx
        val n0 = -size * NORMAL_HALF
        val n1 = size * NORMAL_HALF
        return doubleArrayOf(
            cx + tx * t0 + nx * n0, cy + ty * t0 + ny * n0,
            cx + tx * t1 + nx * n0, cy + ty * t1 + ny * n0,
            cx + tx * t1 + nx * n1, cy + ty * t1 + ny * n1,
            cx + tx * t0 + nx * n1, cy + ty * t0 + ny * n1,
        )
    }

    /** 裁剪后的带 UV 凸多边形（三角形扇用）。 */
    class Clipped(
        val xs: DoubleArray,
        val ys: DoubleArray,
        val us: FloatArray,
        val vs: FloatArray,
    ) {
        val size: Int get() = xs.size
    }

    private class Vertex(val x: Double, val y: Double, val u: Float, val v: Float)

    /**
     * 把带 UV 的凸四边形裁剪到凸四边形蒙版内。
     *
     * @param qx/qy 4 个角的屏幕坐标（任意绕向）
     * @param qu/qv 对应角的纹理 UV
     * @param clip 8 个数的蒙版四边形（同 [maskQuad] 的顺序）
     * @return 裁剪后的凸多边形；完全在蒙版外时返回 null
     */
    fun clipQuad(
        qx: DoubleArray,
        qy: DoubleArray,
        qu: FloatArray,
        qv: FloatArray,
        clip: DoubleArray,
    ): Clipped? {
        // 蒙版绕向：与面积同号的叉积一侧为内侧。
        var area2 = 0.0
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            area2 += clip[i * 2] * clip[j * 2 + 1] - clip[j * 2] * clip[i * 2 + 1]
        }
        val sign = if (area2 >= 0.0) 1.0 else -1.0

        var pts = ArrayList<Vertex>(8)
        for (i in 0 until 4) pts.add(Vertex(qx[i], qy[i], qu[i], qv[i]))
        for (edge in 0 until 4) {
            if (pts.isEmpty()) return null
            val a = edge * 2
            val b = ((edge + 1) % 4) * 2
            val ax = clip[a]
            val ay = clip[a + 1]
            val ex = clip[b] - ax
            val ey = clip[b + 1] - ay
            fun side(p: Vertex): Double = sign * (ex * (p.y - ay) - ey * (p.x - ax))
            val out = ArrayList<Vertex>(pts.size + 1)
            var prev = pts[pts.size - 1]
            var prevD = side(prev)
            for (cur in pts) {
                val curD = side(cur)
                val prevIn = prevD >= -1e-9
                val curIn = curD >= -1e-9
                if (prevIn != curIn) {
                    val denom = prevD - curD
                    if (abs(denom) > 1e-12) {
                        val t = (prevD / denom).coerceIn(0.0, 1.0)
                        out.add(
                            Vertex(
                                prev.x + (cur.x - prev.x) * t,
                                prev.y + (cur.y - prev.y) * t,
                                (prev.u + (cur.u - prev.u) * t).toFloat(),
                                (prev.v + (cur.v - prev.v) * t).toFloat(),
                            ),
                        )
                    }
                }
                if (curIn) out.add(cur)
                prev = cur
                prevD = curD
            }
            pts = out
        }
        if (pts.size < 3) return null
        val n = pts.size
        val xs = DoubleArray(n)
        val ys = DoubleArray(n)
        val us = FloatArray(n)
        val vs = FloatArray(n)
        for (i in 0 until n) {
            val p = pts[i]
            xs[i] = p.x
            ys[i] = p.y
            us[i] = p.u
            vs[i] = p.v
        }
        return Clipped(xs, ys, us, vs)
    }
}
