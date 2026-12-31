package dev.folia.player.ui.player.lyric.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaRandom
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** 凝露玻璃的雾上细水珠（上游 `nebbiaCondensation.ts`）。 */
class NebbiaCondensation {
    private class Droplet(
        var x: Double, var y: Double, val r: Double, val sy: Double,
        var born: Double, val life: Double, var full: Boolean = false,
    )

    private var list = emptyList<Droplet>()
    private var inst = FloatArray(0)
    private val rng = NebbiaRandom.rng(9191)
    private var w = 0.0
    private var h = 0.0
    var time = 0.0
    private var sinceUpdate = 0.0
    private var lastSize = -1.0
    private var lastCount = -1
    private var dirty = true
    /** 上一次 instances() 改没改实例：没改时水珠纹理不用重画。 */
    var changed = true
        private set
    private var cells = emptyList<MutableList<Int>>()
    private var cellOf = IntArray(0)
    private var gw = 1
    private var wetAt = Double.NEGATIVE_INFINITY

    fun build(width: Double, height: Double) {
        w = width
        h = height
        time = 0.0
        wetAt = Double.NEGATIVE_INFINITY
        val n = (width * height / AREA_PER_DROP * MAX_DEW).roundToInt()
        list = List(n) { spawn(rng() * FIRST_FILL) }
        inst = FloatArray(n * 6)
        gw = (width / CELL).toInt() + 1
        val gh = (height / CELL).toInt() + 1
        cells = List(gw * gh) { ArrayList<Int>() }
        cellOf = IntArray(n)
        list.forEachIndexed { i, d ->
            val c = cellAt(d.x, d.y)
            cellOf[i] = c
            cells[c].add(i)
        }
        dirty = true
    }

    private fun cellAt(x: Double, y: Double): Int {
        val gh = cells.size / gw
        return min(gw - 1, max(0, floor(x / CELL).toInt())) +
            min(gh - 1, max(0, floor(y / CELL).toInt())) * gw
    }

    fun touchInk(sweeps: List<Float>, wet: List<Float>, size: Double) {
        if (sweeps.isNotEmpty()) wipe(sweeps, 0.0, size)
        if (wet.isEmpty() || time - wetAt < UPDATE_EVERY) return
        wetAt = time
        wipe(wet, 2.0, size)
    }

    /** 擦掉挨着这些线段（每段 5 个数：x0、y0、x1、y1、宽）的小水珠。 */
    fun wipe(segs: List<Float>, pad: Double, size: Double = 1.0) {
        val gh = cells.size / gw
        var p = 0
        while (p + 4 < segs.size) {
            val m = segs[p + 4] / 2.0 + pad + 5 * size
            val x0 = max(0, floor((min(segs[p], segs[p + 2]) - m) / CELL).toInt())
            val x1 = min(gw - 1, floor((max(segs[p], segs[p + 2]) + m) / CELL).toInt())
            val y0 = max(0, floor((min(segs[p + 1], segs[p + 3]) - m) / CELL).toInt())
            val y1 = min(gh - 1, floor((max(segs[p + 1], segs[p + 3]) + m) / CELL).toInt())
            for (gy in y0..y1) for (gx in x0..x1) {
                for (i in cells[gx + gy * gw]) {
                    val d = list[i]
                    if (i >= lastCount || d.born > time + REGROW_MIN * 0.5 ||
                        segDist(d.x, d.y, segs, p) >= segs[p + 4] / 2.0 + pad + d.r * size
                    ) continue
                    if (d.born <= time) d.full = false
                    d.born = time + REGROW_MIN + rng() * REGROW_SPAN
                }
            }
            p += 5
        }
    }

    private fun spawn(born: Double): Droplet {
        val y = h * (1 - rng().pow(1.4))
        val low = y / max(1.0, h)
        val r = if (rng() < 0.06 + 0.08 * low) 3 + rng() * (0.55 + 0.7 * low)
        else 1.2 + rng().pow(1.5) * (1.35 + 0.4 * low)
        return Droplet(x = rng() * w, y = y, r = r, sy = 1 + rng() * 0.2, born = born, life = LIFE_MIN + rng() * LIFE_SPAN)
    }

    /** 返回这一帧的水珠实例数组与有效个数（每颗 6 个数）。 */
    fun instances(dt: Double, dew: Double = 1.0, size: Double = 1.0): Pair<FloatArray, Int> {
        val out = inst
        val step = min(dt, 0.1)
        time += step
        sinceUpdate += step
        val now = time
        val n = min(list.size, (list.size * dew / MAX_DEW).roundToInt())
        val resized = size != lastSize
        var changed = dirty || resized || n != lastCount
        if (!changed && sinceUpdate < UPDATE_EVERY) {
            this.changed = false
            return out to n * 6
        }
        sinceUpdate = 0.0
        if (resized) for (d in list) d.full = false
        val mutable = list.toMutableList()
        for (i in 0 until n) {
            var d = mutable[i]
            if (now - d.born > GROW + d.life + FADE) {
                d = spawn(now + rng() * 3)
                mutable[i] = d
                val c = cellAt(d.x, d.y)
                val old = cells[cellOf[i]]
                old.remove(i)
                cells[c].add(i)
                cellOf[i] = c
            }
            val age = now - d.born
            val full = age >= GROW && age <= GROW + d.life
            if (full && d.full) continue
            val grow = min(1.0, max(0.0, age / GROW))
            val fade = min(1.0, max(0.0, (GROW + d.life + FADE - age) / FADE))
            val r = d.r * size * sqrt(grow) * sqrt(fade)
            val fw = if (r < 0.5) 0.0 else r * 8
            val o = i * 6
            out[o] = d.x.toFloat()
            out[o + 1] = d.y.toFloat()
            out[o + 2] = fw.toFloat()
            out[o + 3] = (fw * d.sy).toFloat()
            out[o + 4] = (fw / 100.0).toFloat()
            out[o + 5] = 1f
            d.full = full
            changed = true
        }
        if (changed) list = mutable
        lastSize = size
        lastCount = n
        dirty = false
        this.changed = changed
        return out to n * 6
    }

    private companion object {
        const val AREA_PER_DROP = 81.0
        const val MAX_DEW = 1.5
        const val FIRST_FILL = 10.0
        const val GROW = 6.0
        const val FADE = 4.0
        const val LIFE_MIN = 12.5
        const val LIFE_SPAN = 25.0
        const val UPDATE_EVERY = 0.05
        const val CELL = 24.0
        const val REGROW_MIN = 2.0
        const val REGROW_SPAN = 4.0

        fun segDist(x: Double, y: Double, segs: List<Float>, p: Int): Double {
            val ax = segs[p].toDouble()
            val ay = segs[p + 1].toDouble()
            val dx = segs[p + 2] - ax
            val dy = segs[p + 3] - ay
            val l2 = dx * dx + dy * dy
            val u = if (l2 > 0) max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / l2)) else 0.0
            return kotlin.math.hypot(x - ax - dx * u, y - ay - dy * u)
        }
        fun Double.roundToInt(): Int = kotlin.math.round(this).toInt()
    }
}
