package dev.folia.player.ui.player.lyric.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaDrip
import dev.folia.domain.lyrics.nebbia.NebbiaLaidChar
import dev.folia.domain.lyrics.nebbia.NebbiaScene
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 在擦痕遮罩上画手指写的字（移植上游 `nebbiaInk.ts`）：按演唱时长一笔一笔写，笔尖前推着一颗收笔水珠，
 * 擦痕边凝出小水珠，少数笔画写完后淌下一颗水珠、留下水痕。
 *
 * 坐标一律是 dp（与上游 CSS px 等价）；遮罩线段由 [InkContext.maskScale] 换到遮罩像素。
 */
class InkContext(
    val ctx: NebbiaSegments,
    val motion: NebbiaGlassMotion,
    val strokeWidth: Double,
    val writeSpeed: Double,
    val maskScale: Double,
)

private const val PEN_TAIL = 24.0

/** 水珠流下来的水痕：宽度接近水珠本身，边缘起伏，越往上越细。 */
fun strokeTrail(
    ctx: NebbiaSegments,
    x: Double,
    y0: Double,
    y1: Double,
    width: Double,
    v: Double,
    seed: Double,
    wob: (Double) -> Double,
) {
    if (y1 - y0 < 2) return
    var y = y0
    while (y < y1) {
        val ye = min(y1, y + 5)
        val along = (y - y0) / max(1.0, y1 - y0)
        val w = width * (0.72 + 0.28 * along) * (0.85 + 0.3 * (0.5 + 0.5 * sin(y * 0.19 + seed * 3)))
        ctx.moveTo((x + wob(y)).toFloat(), y.toFloat())
        ctx.lineTo((x + wob(ye)).toFloat(), ye.toFloat())
        ctx.stroke(w.toFloat(), v.toFloat())
        y += 4
    }
}

private fun partialPath(p: NebbiaSegments, st: NebbiaGlyphMath.Stroke, l: Double) {
    val pts = st.pts
    p.moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
    for (i in 1 until pts.size) {
        if (st.cum[i] >= l) {
            val k = (l - st.cum[i - 1]) / max(1e-6, st.cum[i] - st.cum[i - 1])
            p.lineTo(
                (pts[i - 1].x + (pts[i].x - pts[i - 1].x) * k).toFloat(),
                (pts[i - 1].y + (pts[i].y - pts[i - 1].y) * k).toFloat(),
            )
            return
        }
        p.lineTo(pts[i].x.toFloat(), pts[i].y.toFloat())
    }
}

/** 字内 em 坐标 → 屏幕 dp。 */
private fun toScreen(c: NebbiaLaidChar, u: Double, v: Double): DoubleArray {
    val cs = cos(c.rot)
    val sn = sin(c.rot)
    val lx = (u - 0.5) * c.s
    val ly = (v - 0.5) * c.s
    return doubleArrayOf(c.x + cs * lx - sn * ly, c.y + sn * lx + cs * ly)
}

/** 一颗往下淌的水珠：从笔画最低处出发，走走停停，越走越小，留下一道擦开的水痕。 */
private fun drawDrip(
    ink: InkContext,
    c: NebbiaLaidChar,
    st: NebbiaGlyphMath.Stroke,
    d: NebbiaDrip,
    age: Double,
    width: Double,
    clarity: Double,
    beadV: Double,
) {
    var bx = 0.0
    var by = -1e9
    for (q in st.pts) {
        val p = toScreen(c, q.x, q.y)
        if (p[1] > by) {
            bx = p[0]
            by = p[1]
        }
    }
    by += width * c.s * 0.35
    val u = clamp(age / d.dur)
    val f = u - sin(u * 6 * PI) / (6 * PI)
    val dist = d.len * f
    val r = d.r * (1 - 0.35 * u)
    fun wob(y: Double): Double =
        sin(y * 0.07 + d.seed) * 1.6 + sin(y * 0.023 + d.seed * 2) * 2.5 + windDrift(y)

    if (dist > 1 && clarity > 0.002) {
        strokeTrail(ink.ctx, bx, by, by + dist, r * 1.5, clarity * 0.95, d.seed) { wob(it - by) }
    }
    if (beadV <= 0.002) return
    val speed = 1 - cos(u * 6 * PI)
    var y = 14 + (d.seed % 7) * 2
    while (y < dist - r * 2) {
        val x = bx + wob(y)
        val v = beadV
        if (v > 0.002) ink.motion.put(x, by + y, r * (0.3 + 0.2 * (((y + d.seed) * 0.37) % 1)), v)
        y += 18 + ((y * 7 + d.seed * 13) % 11)
    }
    val ex = bx + wob(dist)
    val ey = by + dist + r * 0.3
    if (beadV > 0.002) {
        ink.motion.put(ex, ey, r, beadV, 1.0, 1 + 0.35 * speed * if (u < 1) 1.0 else 0.0)
    }
}

/**
 * 画一个字到时刻 T：从 `c.wt` 起用 `c.wd` 秒写完。clarity 管擦痕，beadV 管擦痕边的水珠。
 * 慢慢显现的字一次画全，不带水珠。
 */
fun drawNebbiaChar(ink: InkContext, c: NebbiaLaidChar, t: Double, clarityIn: Double, beadIn: Double = clarityIn) {
    val g = c.glyph ?: return
    val fadeIn = c.appearDur > 0
    if (t < (if (fadeIn) c.t else c.wt)) return
    var clarity = clarityIn
    var beadV = beadIn
    if (fadeIn) {
        val a = smooth(clamp((t - c.t) / c.appearDur))
        clarity *= a
        beadV *= a
    }
    val wd = c.wd
    val gap = min(0.06 / ink.writeSpeed, wd * 0.08)
    val inkTime = wd - gap * (g.strokes.size - 1)
    var local = t - (if (fadeIn) c.t else c.wt)
    val k = ink.maskScale
    val cs = cos(c.rot)
    val sn = sin(c.rot)
    ink.ctx.setTransform(
        (cs * c.s * k).toFloat(),
        (sn * c.s * k).toFloat(),
        (-sn * c.s * k).toFloat(),
        (cs * c.s * k).toFloat(),
        ((c.x - c.s / 2 * (cs - sn)) * k).toFloat(),
        ((c.y - c.s / 2 * (sn + cs)) * k).toFloat(),
    )
    val thin = clamp(kotlin.math.sqrt(9.0 / g.strokes.size), 0.55, 1.0)
    val width = max(ink.strokeWidth * thin, 0.6 / (ink.maskScale * c.s))
    val drips = ArrayList<Triple<NebbiaGlyphMath.Stroke, NebbiaDrip, Double>>()
    g.strokes.forEachIndexed { si, st ->
        val dur = if (fadeIn) 0.0 else inkTime * st.len / g.total
        if (local <= 0) return@forEachIndexed
        val p = if (dur > 0) clamp(local / dur) else 1.0
        val drawn = (p * 0.4 + smooth(p) * 0.6) * st.len
        if (clarity > 0.002) {
            partialPath(ink.ctx, st, drawn)
            ink.ctx.stroke(width.toFloat(), clarity.toFloat())
        }
        if (!fadeIn) {
            for (b in c.beads[si]) {
                if (b.s > drawn) break
                val off = width / 2 + (b.r * 0.7 + b.j * 1.5) / c.s
                val pos = toScreen(c, b.x + b.nx * off, b.y + b.ny * off)
                if (beadV <= 0.002) continue
                ink.motion.put(
                    pos[0], pos[1],
                    b.r * (0.55 + 0.45 * beadV), beadV,
                    1 + b.j * 0.25, 1 + (1 - b.j) * 0.3,
                )
            }
            // 收笔水珠：笔尖推着走的水越堆越多，写到哪跟到哪；字太小就不留
            if (NebbiaScene.FIXED_END_BEAD > 0 && drawn > 0 && c.s >= NebbiaScene.FIXED_END_BEAD_MIN) {
                val e = c.ends[si]
                val u = NebbiaGlyphMath.pointAt(st, drawn)
                val v = NebbiaGlyphMath.pointAt(st, max(0.0, drawn - 2 / c.s))
                var dx = u.x - v.x
                var dy = u.y - v.y
                val dl = hypot(dx, dy).let { if (it == 0.0) 1.0 else it }
                dx /= dl
                dy /= dl
                val r = c.s * (0.031 + 0.018 * e.h) * NebbiaScene.FIXED_END_BEAD * (0.5 + 0.5 * smooth(p))
                val pos = toScreen(c, u.x + dx * r * 0.35 / c.s, u.y + (dy * r * 0.35 + r * 0.15) / c.s)
                if (beadV > 0.002) {
                    ink.motion.put(pos[0], pos[1], r * (0.6 + 0.4 * beadV), beadV, 1.0, 1.12 + e.j * 0.12)
                }
            }
            val d = c.drips.getOrNull(si)
            if (d != null && p >= 1 && local - dur > d.delay) {
                drips += Triple(st, d, local - dur - d.delay)
            }
        }
        local -= dur + if (fadeIn) 0.0 else gap
    }
    ink.ctx.setTransform(k.toFloat(), 0f, 0f, k.toFloat(), 0f, 0f)
    for ((st, d, age) in drips) drawDrip(ink, c, st, d, age, width, clarity, beadV)
    ink.ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
}

private fun clamp(value: Double, minValue: Double = 0.0, maxValue: Double = 1.0): Double =
    max(minValue, min(maxValue, value))

private fun smooth(t: Double): Double = t * t * (3 - 2 * t)
