package dev.folia.domain.lyrics.nebbia

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 上游 `nebbiaGlyphs.ts` / `nebbiaSkeleton.ts` 的数据结构与几何算法。
 *
 * 字形 = 按书写顺序的几笔中线，em 坐标 0..1、y 向下。数据来源由宿主提供：
 * AnimCJK 笔顺（`nebbia-strokes`）优先，没有时退回字体骨架追踪（Android Canvas 实现）。
 * 这一个文件只做纯数学：量弧长、Catmull-Rom 细分、手写变形、沿笔画取点。
 */
object NebbiaGlyphMath {

    data class Pt(val x: Double, val y: Double)

    data class Stroke(val pts: List<Pt>, val cum: List<Double>, val len: Double)

    data class Glyph(val strokes: List<Stroke>, val total: Double)

    /** 量出每一笔的累计弧长；太短的笔画（< 0.005 em）丢掉。 */
    fun measure(polys: List<List<Pt>>): Glyph? {
        var total = 0.0
        val strokes = ArrayList<Stroke>(polys.size)
        for (poly in polys) {
            if (poly.size <= 1) continue
            val cum = DoubleArray(poly.size)
            cum[0] = 0.0
            for (i in 1 until poly.size) {
                cum[i] = cum[i - 1] + hypot(poly[i].x - poly[i - 1].x, poly[i].y - poly[i - 1].y)
            }
            val len = cum[cum.size - 1]
            if (len <= 0.005) continue
            total += len
            strokes += Stroke(poly, cum.toList(), len)
        }
        return if (strokes.isEmpty()) null else Glyph(strokes, total)
    }

    /** Catmull-Rom 细分，稀疏的中线点变成顺滑曲线（上游 `catmull`）。 */
    fun catmull(pts: List<Pt>, n: Int): List<Pt> {
        if (pts.size < 3) return pts
        val out = ArrayList<Pt>((pts.size - 1) * n + 1)
        for (i in 0 until pts.size - 1) {
            val p0 = pts[max(0, i - 1)]
            val p1 = pts[i]
            val p2 = pts[i + 1]
            val p3 = pts[min(pts.size - 1, i + 2)]
            for (k in 0 until n) {
                val t = k.toDouble() / n
                val t2 = t * t
                val t3 = t2 * t
                fun at(j: Int): Double = 0.5 * (
                    2 * p1.component(j) +
                        (-p0.component(j) + p2.component(j)) * t +
                        (2 * p0.component(j) - 5 * p1.component(j) + 4 * p2.component(j) - p3.component(j)) * t2 +
                        (-p0.component(j) + 3 * p1.component(j) - 3 * p2.component(j) + p3.component(j)) * t3
                    )
                out += Pt(at(0), at(1))
            }
        }
        out += pts[pts.size - 1]
        return out
    }

    private fun Pt.component(index: Int): Double = if (index == 0) x else y

    /**
     * 手写变形（上游 `warpGlyph`）：整字有点斜、有点扁或瘦、带一点弯；每一笔各自偏一点、转一点、长短不一，
     * 沿笔画还有一点手抖。笔画多的字每笔偏移收小，部件位置还对。
     */
    fun warp(g: Glyph, rnd: () -> Double, j: Double): Glyph {
        if (j <= 0) return g
        fun r(): Double = rnd() * 2 - 1
        val shear = r() * 0.16 * j
        val sx = 1 + r() * 0.1 * j
        val sy = 1 + r() * 0.1 * j
        val bx = r() * 0.035 * j
        val by = r() * 0.035 * j
        val px = rnd() * 6.28
        val py = rnd() * 6.28
        fun whole(p: Pt): Pt {
            var u = (p.x - 0.5) * sx
            var v = (p.y - 0.5) * sy
            u += v * shear
            u += bx * kotlin.math.sin(v * Math.PI * 1.6 + px)
            v += by * kotlin.math.sin(u * Math.PI * 1.6 + py)
            return Pt(u + 0.5, v + 0.5)
        }
        val sj = clamp(8.0 / g.strokes.size, 0.35, 1.0)
        val polys = g.strokes.map { st ->
            val pts = st.pts
            val n = pts.size
            var cx = 0.0
            var cy = 0.0
            for (p in pts) { cx += p.x; cy += p.y }
            cx /= n
            cy /= n
            val rot = r() * 0.09 * j * sj
            val len = 1 + r() * 0.1 * j * sj
            val ox = r() * 0.022 * j * sj
            val oy = r() * 0.022 * j * sj
            val cr = kotlin.math.cos(rot)
            val sr = kotlin.math.sin(rot)
            val x0 = pts[0].x
            val y0 = pts[0].y
            val tremor = 0.006 * j
            val tf = 18 + rnd() * 14
            val tp = rnd() * 6.28
            pts.mapIndexed { i, p ->
                var u = x0 + (p.x - x0) * len
                var v = y0 + (p.y - y0) * len
                val du = u - cx
                val dv = v - cy
                u = cx + du * cr - dv * sr + ox
                v = cy + du * sr + dv * cr + oy
                val a = pts[max(0, i - 1)]
                val b = pts[min(n - 1, i + 1)]
                val tx = b.x - a.x
                val ty = b.y - a.y
                val tl = hypot(tx, ty).let { if (it == 0.0) 1.0 else it }
                val k = kotlin.math.sin(st.cum[i] * tf + tp) * tremor
                whole(Pt(u - ty / tl * k, v + tx / tl * k))
            }
        }
        return measure(polys) ?: g
    }

    /** 折线上弧长 s 处的点和法线（上游 `pointAt`）。 */
    fun pointAt(st: Stroke, s: Double): PointAt {
        val pts = st.pts
        var i = 1
        while (i < pts.size - 1 && st.cum[i] < s) i += 1
        val a = pts[i - 1]
        val b = pts[i]
        val l = max(1e-6, st.cum[i] - st.cum[i - 1])
        val k = clamp((s - st.cum[i - 1]) / l, 0.0, 1.0)
        val dx = (b.x - a.x) / l
        val dy = (b.y - a.y) / l
        return PointAt(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k, -dy, dx)
    }

    data class PointAt(val x: Double, val y: Double, val nx: Double, val ny: Double)

    fun clamp(value: Double, minValue: Double = 0.0, maxValue: Double = 1.0): Double =
        max(minValue, min(maxValue, value))
}

/** 字形来源：有笔顺数据就返回中线，没有返回 null（由调用方退回骨架或当作空格）。 */
fun interface NebbiaGlyphSource {
    fun glyph(ch: String): NebbiaGlyphMath.Glyph?
}
