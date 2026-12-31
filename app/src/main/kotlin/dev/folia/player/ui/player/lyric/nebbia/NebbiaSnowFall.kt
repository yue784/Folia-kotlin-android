package dev.folia.player.ui.player.lyric.nebbia

import kotlin.math.roundToInt

/** 融雪窗外下的两层雪（上游 `nebbiaSnowFall.ts`）。 */
class NebbiaSnowFall(private val rows: Int) {
    private class Falling(
        var x: Double, var y: Double, val r: Double, var rot: Double, val spin: Double,
        val row: Int, val vy: Double, val sa: Double, val sf: Double, val sp: Double,
    )

    private val layers = arrayOf(ArrayList<Falling>(), ArrayList<Falling>())
    private var w = 0.0
    private var h = 0.0
    private var k = 1.0

    val count: Int get() = layers[0].size + layers[1].size

    fun resize(width: Double, height: Double) {
        w = width
        h = height
        k = height / 1000.0
        layers[0].clear()
        layers[1].clear()
    }

    /** 走 dt 秒：amount 雪量，wind 车速；onBottom 在雪落出下沿时回调（窗底积雪晶）。 */
    fun step(dt: Double, amount: Double, wind: Double, onBottom: ((Double, Double) -> Unit)? = null) {
        val slant = slantOf(wind)
        val area = w * h / (1280.0 * 720.0)
        for (li in 0 until 2) {
            val spec = LAYERS[li]
            val list = layers[li]
            val want = (spec.n * amount * area).roundToInt().coerceAtLeast(0)
            while (list.size < want) list.add(make(li, Math.random() * h))
            if (list.size > want) while (list.size > want) list.removeAt(list.size - 1)
            val m = 20 * k
            for (f in list) {
                f.y += f.vy * dt
                f.x += f.vy * slant * dt
                f.rot += f.spin * dt
                if (f.y > h + m) {
                    onBottom?.invoke(f.x, f.r)
                    val fresh = make(li, -m)
                    f.x = fresh.x; f.y = fresh.y; f.rot = fresh.rot
                }
                if (f.x < -m) f.x += w + 2 * m else if (f.x > w + m) f.x -= w + 2 * m
            }
        }
    }

    private fun make(li: Int, y: Double): Falling {
        val spec = LAYERS[li]
        return Falling(
            x = Math.random() * w, y = y, r = rand(spec.r0, spec.r1) * k,
            rot = Math.random() * 2 * Math.PI, spin = rand(-0.6, 0.6),
            row = Math.floor(Math.random() * rows).toInt(),
            vy = rand(spec.vy0, spec.vy1) * k,
            sa = rand(spec.sway0, spec.sway1) * k,
            sf = rand(0.8, 1.6), sp = Math.random() * 2 * Math.PI,
        )
    }

    /** 排进 out（从第 0 片起）：远层在前（先画、在底下）。 */
    fun pack(out: FloatArray, t: Double) {
        var o = 0
        for (li in 0 until 2) {
            val spec = LAYERS[li]
            for (f in layers[li]) {
                out[o] = (f.x + Math.sin(t * f.sf + f.sp) * f.sa).toFloat()
                out[o + 1] = f.y.toFloat()
                out[o + 2] = f.r.toFloat()
                out[o + 3] = f.rot.toFloat()
                out[o + 4] = 0f
                out[o + 5] = f.row.toFloat()
                out[o + 6] = spec.alpha.toFloat()
                out[o + 7] = spec.p.toFloat()
                out[o + 8] = 1f
                out[o + 9] = 1f
                o += FLAKE_FLOATS
            }
        }
    }

    private companion object {
        const val FLAKE_FLOATS = 10
        class LayerSpec(val n: Int, val r0: Double, val r1: Double, val vy0: Double, val vy1: Double,
                        val alpha: Double, val p: Double, val sway0: Double, val sway1: Double)
        val LAYERS = arrayOf(
            LayerSpec(240, 0.9, 1.7, 45.0, 75.0, 0.3, 0.2, 1.0, 3.0),
            LayerSpec(70, 2.0, 3.2, 95.0, 140.0, 0.5, 0.55, 2.0, 5.0),
        )
        fun rand(a: Double, b: Double): Double = a + Math.random() * (b - a)
    }
}

/** 车速带的风：比车速涨得快（上游 `nebbiaSnowFall.ts`）。 */
fun slantOf(wind: Double): Double = -0.45 * maxOf(0.0, wind * (1 + 0.5 * (wind - 1)))
