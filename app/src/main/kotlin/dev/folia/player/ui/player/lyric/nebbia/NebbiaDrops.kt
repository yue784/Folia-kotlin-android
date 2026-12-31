package dev.folia.player.ui.player.lyric.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaRandom
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 水珠的惯性（移植上游 `nebbiaDropSpring.ts`）：玻璃跟车身一震，水珠像挂在弹簧上先被甩开、再阻尼回弹。
 * 每颗水珠相对玻璃的偏移是一个弹簧阻尼振子；大水珠重、弹簧软，小水珠被玻璃粘住不动。
 * 按几个半径各算一个振子，中间插值。
 */
class NebbiaDropSpring {

    private val u = Array(RADII.size) { DoubleArray(2) }
    private val v = Array(RADII.size) { DoubleArray(2) }
    private var last = -1.0

    fun step(now: Double, frozen: Boolean, shakeAt: (Double) -> DoubleArray) {
        val from = last
        last = now
        if (frozen || from < 0 || now <= from) return
        var t = max(from, now - 0.1)
        while (t < now) {
            val h = min(STEP, now - t)
            val g0 = shakeAt(t - STEP)
            val g1 = shakeAt(t)
            val g2 = shakeAt(t + STEP)
            for (axis in 0..1) {
                val acc = -GAIN * GLASS * (g2[axis] - 2 * g1[axis] + g0[axis]) / (STEP * STEP)
                for (i in RADII.indices) {
                    val w = FREQ[i] * PI * 2
                    val a = acc - 2 * ZETA * w * v[i][axis] - w * w * u[i][axis]
                    v[i][axis] += a * h
                    u[i][axis] += v[i][axis] * h
                }
            }
            t += h
        }
    }

    /** 半径 r 的水珠这一帧相对玻璃的偏移 [dx, dy] 和顺着甩动方向的拉长量。 */
    fun offset(r: Double): DoubleArray {
        var i = 0
        while (i < RADII.size - 2 && r > RADII[i + 1]) i += 1
        val f = clamp((r - RADII[i]) / (RADII[i + 1] - RADII[i]))
        val free = clamp((r - PIN_R) / (FREE_R - PIN_R))
        val dx = (u[i][0] + (u[i + 1][0] - u[i][0]) * f) * free
        val dy = (u[i][1] + (u[i + 1][1] - u[i][1]) * f) * free
        val stretch = clamp((kotlin.math.abs(dy) - kotlin.math.abs(dx) * 0.5) / max(r, 1.0) * 0.12, -0.25, 0.35)
        return doubleArrayOf(dx, dy, stretch)
    }

    private companion object {
        val RADII = doubleArrayOf(1.5, 3.0, 5.0, 8.0)
        val FREQ = doubleArrayOf(11.0, 8.0, 5.5, 3.6)
        const val ZETA = 0.18
        const val GLASS = 0.35
        const val GAIN = 3.0
        const val PIN_R = 2.5
        const val FREE_R = 6.0
        const val STEP = 1.0 / 480
    }
}

/** 雾上的一颗凝结水珠（上游 `FieldDrop`）。 */
private class FieldDrop(
    var x: Double,
    var y: Double,
    val w: Double,
    val h: Double,
    val phase: Double,
    val hx: Double,
    val hy: Double,
) {
    var fall: Fall? = null
    var smear: Smear? = null
}

private class Fall(
    val t0: Double,
    val y0: Double,
    val len: Double,
    val dur: Double,
    val trail: Trail,
)

/** 水珠流下来留下的水痕。 */
class Trail(
    val x: Double,
    val y0: Double,
    var y1: Double,
    val w: Double,
    var end: Double?,
    val seed: Double,
)

/** 水珠被甩过的一段。 */
class Smear(
    val x: Double,
    val y: Double,
    val w: Double,
) {
    var ax = 0.0
    var ay = 0.0
    var bx = 0.0
    var by = 0.0
    var end: Double? = null
    var gone = false
}

/**
 * 玻璃上的水珠和颠簸（移植上游 `nebbiaDrops.ts`）。
 *
 * 水珠照 raindrop-fx 的做法：每颗是一张法线贴图精灵，实例 6 个数（中心 x、y，宽、高，size，alpha）；
 * 精灵只有中间约 1/4 宽能过合成阈值，所以看得见半径 r 的水珠，四边形是 8r。
 */
class NebbiaGlassMotion {

    /** 这一帧要画进水珠纹理的实例（擦痕边、下淌、雨点）。 */
    val drops = ArrayList<Float>(4096)
    val trails = ArrayList<Trail>()
    val smears = ArrayList<Smear>()

    private var fieldDrops = ArrayList<FieldDrop>()
    private val bumps = ArrayList<Bump>()
    private var nextBump = 0.0
    private val rng = NebbiaRandom.rng(777)
    private var now = 0.0
    private var height = 0.0
    private var lastTrigger = Double.NEGATIVE_INFINITY
    private val spring = NebbiaDropSpring()

    var bump = 1.0

    private class Bump(val t: Double, val a: Double)

    /** 雾上的凝结水珠：下半部分略多略大。 */
    fun buildField(width: Double, height: Double) {
        val rnd = NebbiaRandom.rng(4242)
        val n = Math.round(width * height / 2200 * FIXED_FIELD_DROPS).toInt()
        fieldDrops = ArrayList(n)
        for (i in 0 until n) {
            val big = rnd() < 0.12
            val w = if (big) 40 + rnd() * 34 else 14 + Math.pow(rnd(), 1.4) * 22
            val sp = rnd() * 0.25
            val x = rnd() * width
            val y = height * (1 - Math.pow(rnd(), 1.25))
            fieldDrops += FieldDrop(x, y, w * (1 + sp * 0.5), w * (1 + sp), rnd() * 6.28, x, y)
        }
        trails.clear()
        smears.clear()
        this.height = height
    }

    /** 每帧开头：清空实例，按时间偶尔颠一下。 */
    fun beginFrame(now: Double, paused: Boolean) {
        this.now = now
        drops.clear()
        spring.step(now, paused) { shakeAt(it) }
        if (paused || bump <= 0 || FIXED_BUMP_RATE <= 0) return
        if (now > nextBump) {
            if (nextBump > 0) trigger(now, 0.5 + rng() * 0.7)
            nextBump = now + (3 + rng() * 9) / FIXED_BUMP_RATE
        }
    }

    /** 颠一下：越大的水珠越容易被震落。 */
    fun trigger(now: Double, a: Double) {
        bumps += Bump(now, a)
        while (bumps.isNotEmpty() && now - bumps[0].t > 3) bumps.removeAt(0)
        val fallShare = clamp((now - lastTrigger) / 7.5)
        lastTrigger = now
        for (d in fieldDrops) {
            if (d.fall != null || d.w < 26) continue
            if (rng() < FIXED_BUMP_FALL * a * fallShare * (d.w - 24) / 45) {
                d.smear?.let { if (it.end == null) it.end = now }
                d.smear = null
                val trail = Trail(d.x, d.y - d.h * 0.05, d.y, d.w, null, rng() * 100)
                d.fall = Fall(
                    t0 = now + rng() * 0.12,
                    y0 = d.y,
                    len = (30 + rng() * 150) * d.w / 50,
                    dur = 1 + rng() * 2.2,
                    trail = trail,
                )
                trails += trail
            }
        }
    }

    /** 这一帧的车身颠簸能量（上游 `nebbiaDrops.ts` 的 `jolt()`）。 */
    fun jolt(): Double {
        var e = 0.0
        for (b in bumps) {
            val dt = now - b.t
            if (dt >= 0) e += b.a * exp(-dt * 6)
        }
        return e * bump
    }

    /** 这一帧的车身位移（dp）。 */
    fun shake(): DoubleArray = shakeAt(now)

    private fun shakeAt(t: Double): DoubleArray {
        var x = 0.0
        var y = 0.0
        for (b in bumps) {
            val dt = t - b.t
            if (dt < 0) continue
            val k = b.a * bump
            y += k * 7 * exp(-dt * 4.5) * sin(dt * PI * 2 * 3.8)
            x += k * 2 * exp(-dt * 5.5) * sin(dt * PI * 2 * 2.7 + 1.2) * (1 - exp(-dt * 60))
        }
        return doubleArrayOf(x, y)
    }

    private fun wobble(phase: Double): Double {
        var w = 0.0
        for (b in bumps) {
            val dt = now - b.t
            if (dt >= 0) w += b.a * bump * 0.07 * exp(-dt * 3.2) * sin(dt * PI * 2 * 7 + phase)
        }
        return w
    }

    /** 放一颗水珠：r 是看得见的半径，sx / sy 压扁拉长。 */
    fun put(x: Double, y: Double, r: Double, alpha: Double, sx: Double = 1.0, sy: Double = 1.0) {
        if (r < 0.5 || alpha <= 0.01) return
        val off = spring.offset(r)
        val wb = wobble(x * 0.05 + y * 0.03) - off[2]
        val w = r * 8 * sx * (1 + wb)
        val h = r * 8 * sy * (1 - wb)
        drops += (x + off[0]).toFloat()
        drops += (y + off[1]).toFloat()
        drops += w.toFloat()
        drops += h.toFloat()
        drops += (w / 100).toFloat()
        drops += min(1.0, alpha).toFloat()
    }

    /** 雾上水珠这一帧的实例：晃动，掉落中的往下走走停停并拉长。 */
    fun fieldInstances(out: ArrayList<Float>) {
        out.clear()
        for (d in fieldDrops) {
            var x = d.x
            var y = d.y
            var stretch = 0.0
            val fall = d.fall
            if (fall != null) {
                val tr = fall.trail
                val u = clamp((now - fall.t0) / fall.dur)
                y = fall.y0 + fall.len * (u - sin(u * 6 * PI) / (6 * PI))
                x = tr.x + sin(y * 0.07 + tr.seed) * 1.4 + sin(y * 0.021 + tr.seed * 2) * 2.2 + windDrift(y - tr.y0)
                stretch = 0.4 * (1 - cos(u * 6 * PI)) * if (u < 1) 1.0 else 0.0
                tr.y1 = y
                if (u >= 1) {
                    tr.end = now
                    d.fall = null
                    if (y - d.h / 8 > height) {
                        d.x = d.hx
                        d.y = d.hy
                    } else {
                        d.x = x
                        d.y = y
                    }
                }
            }
            val off = spring.offset(d.w / 8)
            if (d.fall == null) trackSmear(d, off[0], off[1])
            val wb = wobble(d.phase) - off[2]
            out += (x + off[0]).toFloat()
            out += (y + off[1]).toFloat()
            out += (d.w * (1 + wb)).toFloat()
            out += (d.h * (1 - wb + stretch)).toFloat()
            out += (d.w / 100).toFloat()
            out += 1f
        }
    }

    private fun trackSmear(d: FieldDrop, dx: Double, dy: Double) {
        val far = hypot(dx, dy)
        var m = d.smear
        if (far < SMEAR_REST) {
            if (m != null && m.end == null) m.end = now
            return
        }
        if (m?.gone == true) m = null
        if (m == null) {
            if (far < SMEAR_MIN) return
            m = Smear(d.x, d.y, d.w).also {
                d.smear = it
                smears += it
            }
        }
        m.end = null
        if (dy < m.ay) { m.ax = dx; m.ay = dy }
        if (dy > m.by) { m.bx = dx; m.by = dy }
    }

    private companion object {
        const val FIXED_FIELD_DROPS = 0.5
        const val FIXED_BUMP_RATE = 1.0
        const val FIXED_BUMP_FALL = 0.5
        const val SMEAR_MIN = 0.6
        const val SMEAR_REST = 0.3
    }
}

/** 风把下淌的水珠往后推；上游 `wind` 为 0，所以始终竖直。 */
fun windDrift(dy: Double): Double = 0.0

private fun clamp(value: Double, minValue: Double = 0.0, maxValue: Double = 1.0): Double =
    max(minValue, min(maxValue, value))
