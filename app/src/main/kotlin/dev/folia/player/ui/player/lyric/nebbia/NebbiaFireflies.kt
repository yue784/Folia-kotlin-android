package dev.folia.player.ui.player.lyric.nebbia

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** 凝露玻璃上的萤虫（上游 `nebbiaFireflies.ts`）。 */
class NebbiaFireflies {
    private class Fly(
        var x: Double, var y: Double, val r: Double,
        val app: Double, val ox: Double, val oy: Double, val zig: Double, val zf: Double, val fp: Double,
        val hold: Double, val leave: Double, val dir: Double, val far: Double,
        var age: Double, var crawl: Double,
        val blink: Double, val bp: Double, val tint: Int,
        var px: Double, var py: Double, var head: Double,
    )

    private val flies = ArrayList<Fly>()
    private var out = FloatArray(0)
    private var w = 0.0
    private var h = 0.0
    private var k = 1.0
    private var spawnAcc = 0.0
    private var palette: Array<FloatArray> = arrayOf(
        floatArrayOf(1f, 0.81f, 0.54f),
        floatArrayOf(0.54f, 0.8f, 1f),
        floatArrayOf(0.8f, 0.54f, 1f),
        floatArrayOf(1f, 0.68f, 0.32f),
        floatArrayOf(1f, 0.95f, 0.85f),
    )

    fun setPalette(la: FloatArray, lb: FloatArray, lc: FloatArray) {
        val theme = arrayOf(la, lb, lc).map { c ->
            val m = max(max(c[0], c[1]), max(c[2], 0.05f))
            floatArrayOf(c[0] / m, c[1] / m, c[2] / m)
        }
        palette = arrayOf(theme[0], theme[1], theme[2], palette[3], palette[4])
    }

    fun resize(width: Double, height: Double) {
        if (width == w && height == h) return
        val first = w == 0.0
        val sx = width / (if (w == 0.0) width else w)
        val sy = height / (if (h == 0.0) height else h)
        w = width
        h = height
        k = height / 1000.0
        if (first) {
            val want = (COUNT * width * height / (1280.0 * 720.0)).roundToInt()
            for (i in 0 until want) {
                val f = spawn()
                f.age = rnd() * (f.app + f.hold + f.leave)
                f.px = Double.NaN
                f.py = Double.NaN
                flies.add(f)
            }
            return
        }
        for (f in flies) {
            f.x *= sx
            f.y *= sy
            f.px *= sx
            f.py *= sy
        }
    }

    private fun spawn(): Fly {
        val a = rnd() * TAU
        val d = rand(80.0, 220.0) * k
        val x = rnd() * w
        val y = rnd() * h
        val ox = cos(a) * d
        val oy = sin(a) * d - rand(0.0, 50.0) * k
        val app = rand(1.5, 3.0)
        val blink = rand(3.0, 6.0)
        val flashes = 5 + floor(rnd() * 6).toInt()
        val r = (if (rnd() < 0.3) rand(4.5, 6.0) else rand(2.5, 4.5)) * k
        return Fly(
            x = x, y = y, r = r,
            app = app, ox = ox, oy = oy, zig = rand(12.0, 30.0) * k, zf = rand(1.2, 2.2), fp = rnd() * TAU,
            hold = blink * (flashes - 1 + GLOW_END + 0.05), leave = rand(0.8, 1.4),
            dir = rnd() * TAU, far = rand(120.0, 260.0) * k, age = 0.0,
            crawl = rnd() * TAU, blink = blink, bp = (1 - (app / blink) % 1) % 1,
            tint = floor(rnd() * 5).toInt().coerceIn(0, 4),
            px = x + ox, py = y + oy, head = atan2(-oy, -ox),
        )
    }

    /** 往前走 dt 秒，排好实例：返回 [数据, 只数]。 */
    fun step(dt: Double): Pair<FloatArray, Int> {
        if (w == 0.0 || h == 0.0) return out to 0
        val want = COUNT * w * h / (1280.0 * 720.0)
        val life = 3.35 + HOLD_AVG
        spawnAcc += dt * want / life
        while (spawnAcc >= 1) {
            spawnAcc -= 1
            flies.add(spawn())
        }
        var n = 0
        for (f in flies) {
            f.age += dt
            if (f.age < f.app + f.hold + f.leave) {
                flies[n++] = f
            }
        }
        while (flies.size > n) flies.removeAt(flies.size - 1)
        if (out.size < n * FLOATS) out = FloatArray((n * 1.5).toInt().coerceAtLeast(1) * FLOATS)
        for (i in 0 until n) pack(flies[i], i * FLOATS, dt)
        return out to n
    }

    private fun pack(f: Fly, o: Int, dt: Double) {
        var x = f.x
        var y = f.y
        var sc = 1.0
        var alpha = 0.92
        var focus = 1.0
        var flap = 0.0
        val p = min(1.0, f.age / f.app)
        val lt = (f.age - f.app - f.hold) / f.leave
        if (p < 1) {
            val c = TAU * 2.5
            val pe = clamp(p + 0.85 * (sin(c * p + f.fp) - sin(f.fp) * (1 - p) - sin(c + f.fp) * p) / c)
            val q = (1 - pe) * (1 - pe)
            val len = hypot(f.ox, f.oy).let { if (it > 0) it else 1.0 }
            val nx = -f.oy / len
            val ny = f.ox / len
            val z = f.zig * (1 - pe) * (sin(f.age * f.zf * TAU + f.fp) + 0.5 * sin(f.age * f.zf * 2.7 * TAU + f.fp * 2))
            x += f.ox * q + nx * z
            y += f.oy * q + ny * z
            sc = 0.7 + 0.3 * p
            alpha *= 0.45 + 0.55 * p
            focus = p
            flap = (0.6 + 0.4 * kotlin.math.abs(sin(f.age * 47 + f.fp))) * (1 - p.pow4)
        } else if (lt < 0) {
            val st = f.age - f.app
            val go = smooth(clamp((sin(st * 0.9 + f.fp) - 0.2) / 0.4))
            f.crawl += (rnd() - 0.5) * 0.78 * sqrt(dt)
            f.x += cos(f.crawl) * 7 * k * go * dt
            f.y += sin(f.crawl) * 7 * k * go * dt
            x = f.x
            y = f.y
            flap = 0.35 * max(0.0, sin(st * 1.7 + f.fp * 3) - 0.94) / 0.06 * kotlin.math.abs(sin(st * 40))
        } else {
            val d = lt * lt * f.far
            val wv = f.zig * 0.6 * lt * sin(f.age * f.zf * TAU + f.fp)
            x += cos(f.dir) * d - sin(f.dir) * wv
            y += sin(f.dir) * d + cos(f.dir) * wv
            sc = 1 - 0.3 * lt
            focus = 1 - lt
            alpha *= 1 - lt.pow(1.5)
            flap = 0.6 + 0.4 * kotlin.math.abs(sin(f.age * 47 + f.fp))
        }
        val mx = x - f.px
        val my = y - f.py
        if (mx * mx + my * my > 0.0025 * k * k) {
            val target = atan2(my, mx)
            f.head += atan2(sin(target - f.head), cos(target - f.head)) * min(1.0, dt * 10)
        }
        f.px = x
        f.py = y
        val u = (f.age / f.blink + f.bp) % 1
        val glow = if (u < 0.15) smooth(u / 0.15)
        else if (u < GLOW_END) 1 - smooth((u - 0.15) / (GLOW_END - 0.15))
        else 0.0
        out[o] = x.toFloat()
        out[o + 1] = y.toFloat()
        out[o + 2] = (f.r * sc).toFloat()
        out[o + 3] = alpha.toFloat()
        out[o + 4] = focus.toFloat()
        out[o + 5] = (if (lt < 0) 1.0 else 1 - lt).toFloat()
        out[o + 6] = f.head.toFloat()
        out[o + 7] = flap.toFloat()
        out[o + 8] = (glow * (if (lt < 0) 1.0 else 1 - lt)).toFloat()
        val c = palette[f.tint]
        out[o + 9] = c[0]
        out[o + 10] = c[1]
        out[o + 11] = c[2]
    }

    private companion object {
        const val FLOATS = 12
        const val COUNT = 100.0
        const val TAU = 2.0 * Math.PI
        const val GLOW_END = 0.4
        const val HOLD_AVG = 4.5 * (7.5 - 1 + GLOW_END + 0.05)
        fun rnd(): Double = Math.random()
        fun rand(a: Double, b: Double): Double = a + Math.random() * (b - a)
        fun clamp(t: Double): Double = max(0.0, min(1.0, t))
        fun smooth(t: Double): Double = t * t * (3 - 2 * t)
        fun Double.roundToInt(): Int = kotlin.math.round(this).toInt()
        val Double.pow4: Double get() = this * this * this * this
        fun Double.pow(x: Double): Double = Math.pow(this, x)
    }
}
