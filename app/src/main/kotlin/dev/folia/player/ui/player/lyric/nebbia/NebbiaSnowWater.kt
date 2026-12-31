package dev.folia.player.ui.player.lyric.nebbia

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** 雪窗玻璃上的水（上游 `nebbiaSnowWater.ts` + `nebbiaSnowGrid.ts` + `nebbiaSnowTrails.ts`）。 */
class NebbiaSnowWater {
    class WaterDrop(
        var x: Double, var y: Double, var vx: Double, var vy: Double,
        var mass: Double, var density: Double,
        var sx: Double, var sy: Double,
        var resist: Double, var shift: Double, var nextMotion: Double,
        var lastTx: Double, var lastTy: Double, var nextTrail: Double,
        var parent: WaterDrop?, var dead: Boolean = false,
        var pin: Pair<Double, Double>?,
        var wipe: FogWipe?, var awake: Boolean, var cell: Int,
        var wokeMass: Double, var wokeX: Double, var wokeY: Double,
        var still: Double, var ice: Double, var iceV: Double, var rot: Double, var speck: Boolean,
        var iceDur: Double, var slid: Double, var tilt: Double,
    )

    class FogWipe(val pts: ArrayList<Double>, var w: Double, var end: Double?)

    private class Grid(var gw: Int = 1, var gh: Int = 1, var size: Double = 30.0) {
        var cells: ArrayList<ArrayList<WaterDrop>> = ArrayList()
        fun reset(w: Double, h: Double, cellSize: Double) {
            size = cellSize
            gw = (w / size).toInt() + 1
            gh = (h / size).toInt() + 1
            cells = ArrayList<ArrayList<WaterDrop>>(gw * gh).apply { repeat(gw * gh) { add(ArrayList()) } }
        }
        private fun gx(x: Double) = min(gw - 1, max(0, floor(x / size).toInt()))
        private fun gy(y: Double) = min(gh - 1, max(0, floor(y / size).toInt()))
        fun place(d: WaterDrop) {
            if (cells.isEmpty()) return
            val c = gx(d.x) + gy(d.y) * gw
            if (c == d.cell) return
            unplace(d)
            cells[c].add(d)
            d.cell = c
        }
        fun unplace(d: WaterDrop) {
            if (d.cell < 0) return
            val a = cells[d.cell]
            val j = a.indexOf(d)
            if (j >= 0) {
                a[j] = a[a.size - 1]
                a.removeAt(a.size - 1)
            }
            d.cell = -1
        }
        fun alongSegments(segs: List<Float>, pad: Double, reach: Double, radius: (WaterDrop) -> Double, hit: (WaterDrop) -> Unit) {
            var p = 0
            while (p + 4 < segs.size) {
                val hw = segs[p + 4] / 2.0
                val m = hw + pad + reach
                val x0 = gx(min(segs[p], segs[p + 2]) - m)
                val x1 = gx(max(segs[p], segs[p + 2]) + m)
                val y0 = gy(min(segs[p + 1], segs[p + 3]) - m)
                val y1 = gy(max(segs[p + 1], segs[p + 3]) + m)
                for (gy in y0..y1) for (gx in x0..x1) {
                    for (d in cells[gx + gy * gw]) {
                        if (!d.dead && segDist(d.x, d.y, segs, p) < hw + pad + radius(d)) hit(d)
                    }
                }
                p += 5
            }
        }
        fun at(x: Double, y: Double, extra: Double, radius: (WaterDrop) -> Double): WaterDrop? {
            if (cells.isEmpty()) return null
            val cx = gx(x)
            val cy = gy(y)
            for (gy in max(0, cy - 1)..min(gh - 1, cy + 1)) for (gx in max(0, cx - 1)..min(gw - 1, cx + 1)) {
                for (d in cells[gx + gy * gw]) if (!d.dead && hypot(d.x - x, d.y - y) < radius(d) + extra) return d
            }
            return null
        }
    }

    private class Trails {
        val list = ArrayList<FogWipe>()
        fun clear() = list.clear()
        fun track(wipe: FogWipe?, x: Double, y: Double, w: Double): FogWipe {
            if (wipe == null) {
                val n = FogWipe(arrayListOf(x, y), w, null)
                list.add(n)
                return n
            }
            wipe.w = max(wipe.w * 0.98, w)
            val p = wipe.pts
            if (hypot(x - p[p.size - 2], y - p[p.size - 1]) > 3.0) {
                p.add(x)
                p.add(y)
            }
            return wipe
        }
        fun draw(ctx: NebbiaSegments, time: Double, hold: Double, refog: Double) {
            ctx.setTransform(0.5f, 0f, 0f, 0.5f, 0f, 0f)
            for (i in list.indices.reversed()) {
                val wp = list[i]
                val u = if (wp.end == null) 1.0 else 1 - smooth(clamp((time - wp.end!! - hold * 0.5) / (refog * 0.6)))
                if (u <= 0.002) {
                    list.removeAt(i)
                    continue
                }
                val p = wp.pts
                if (p.size < 4) continue
                ctx.moveTo(p[0].toFloat(), p[1].toFloat())
                var j = 2
                while (j < p.size) {
                    ctx.lineTo(p[j].toFloat(), p[j + 1].toFloat())
                    j += 2
                }
                ctx.stroke(wp.w.toFloat(), (u * 0.5).toFloat())
            }
            ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
        }
    }

    val drops = ArrayList<WaterDrop>()
    private val trails = Trails()
    private var woken = ArrayList<WaterDrop>()
    /** 水珠纹理：这回改没改；有没有要立刻重画的；上次重画的时刻；最大的水珠看得见的半径。 */
    var changed = true
        private set
    private var urgent = true
    private var fieldAt = Double.NEGATIVE_INFINITY
    private var maxR = 40.0
    private val grid = Grid()
    private var w = 1.0
    private var h = 1.0
    private var k = 1.0
    private var time = 0.0
    private var specks = 0
    private var frozen = 0
    var slip = 0.0
    var stick = 1600.0
    var evapTau = 150.0
    var evapEdge = 2.6
    var maxSize = 72.0

    fun resize(width: Double, height: Double) {
        if (width == w && height == h) return
        w = width
        h = height
        k = height / 1000.0
        grid.reset(width, height, 70 * k * 0.3)
        drops.clear()
        trails.clear()
        woken = ArrayList()
        urgent = true
        maxR = 40 * k
    }

    fun spawn(x: Double, y: Double, size: Double, density: Double = 1.0, spread: Double = 0.5): WaterDrop {
        val d = WaterDrop(
            x = x, y = y, vx = 0.0, vy = 0.0, mass = (size * density) * (size * density),
            density = density, sx = spread, sy = spread,
            resist = 0.0, shift = 0.0, nextMotion = 0.0,
            lastTx = x, lastTy = y, nextTrail = rand(20.0, 30.0) * k,
            parent = null, pin = null, wipe = null, awake = false, cell = -1,
            wokeMass = 0.0, wokeX = 0.0, wokeY = 0.0,
            still = 0.0, ice = 0.0, iceV = 1.0, rot = Math.random() * Math.PI * 2,
            speck = false, iceDur = 1.0, slid = 0.0, tilt = 0.0,
        )
        drops.add(d)
        grid.place(d)
        wake(d)
        return d
    }

    fun wake(d: WaterDrop) {
        if (!d.awake && !d.dead) {
            d.awake = true
            d.wokeMass = d.mass
            d.wokeX = d.x
            d.wokeY = d.y
            woken.add(d)
        }
    }

    fun grew(d: WaterDrop) {
        if (d.mass > d.wokeMass * 1.05) wake(d)
    }

    fun kill(d: WaterDrop) {
        d.dead = true
        urgent = true
    }

    fun sizeX(d: WaterDrop): Double = (d.sx + 1) * sqrt(max(0.0, d.mass)) / d.density
    private fun sizeY(d: WaterDrop): Double = (d.sy + 1) * sqrt(max(0.0, d.mass)) / d.density

    fun step(dt: Double) {
        if (dt <= 0) return
        time += dt
        val spread = Math.pow(0.01, dt)
        for (i in drops.indices) if (!drops[i].dead) move(drops[i], dt, spread)
        collide()
        var specks = 0
        var frozen = 0
        for (d in drops) {
            if (d.speck) specks++ else if (d.ice > 0) frozen++
        }
        this.specks = specks
        this.frozen = frozen
        for (i in drops.indices.reversed()) {
            val d = drops[i]
            if (!d.dead) continue
            endWipe(d)
            grid.unplace(d)
            drops[i] = drops[drops.size - 1]
            drops.removeAt(drops.size - 1)
        }
    }

    private fun move(d: WaterDrop, dt: Double, spread: Double) {
        d.mass = min(d.mass, massCap(d))
        d.mass -= (evapEdge * k * sqrt(max(0.0, d.mass)) + d.mass / evapTau) * dt * (1 - 0.85 * d.ice)
        if (d.mass <= 0) {
            d.dead = true
            return
        }
        d.sx *= spread
        d.sy *= spread
        val pin = d.pin
        if (pin != null) {
            d.x = pin.first
            d.y = pin.second
            d.vx = 0.0
            d.vy = 0.0
            d.still = 0.0
            return
        }
        if (freeze(d, dt)) return
        if (d.vy == 0.0 && d.mass < stick * k * k) {
            if (d.wipe != null) endWipe(d)
            return
        }
        if (time >= d.nextMotion) {
            d.nextMotion = time + rand(0.1, 0.4)
            val maxResist = Math.pow(30 + 40 * (1 - slip), 2.0) * k * k * 4
            d.resist = Math.random() * 2400 * k * maxResist
            d.shift = Math.random() * rand(0.0, 0.1)
            if (d.mass < stick * k * k) d.resist = max(d.resist, 2 * 2400 * k * d.mass)
        }
        val acc = (2400 * k * d.mass - d.resist) / d.mass
        d.vy = max(0.0, d.vy + acc * dt)
        d.vx = d.vy * d.shift
        d.x += d.vx * dt
        d.y += d.vy * dt
        d.sy = max(d.sy, 0.3 * 2 * Math.atan(d.vy * 0.005) / Math.PI)
        if (d.y > h + 100) {
            d.dead = true
            return
        }
        grid.place(d)
        if (d.vy > 8 * k) {
            d.wipe = trails.track(d.wipe, d.x, d.y, sizeX(d) * 0.3)
            wake(d)
            urgent = true
        } else endWipe(d)
        if (hypot(d.x - d.lastTx, d.y - d.lastTy) > d.nextTrail) split(d)
    }

    private fun freeze(d: WaterDrop, dt: Double): Boolean {
        val p = ICE
        if (d.speck) {
            d.ice = 1.0
            return true
        }
        if (d.ice == 0.0) {
            if (p.off || d.vy > 0 || sizeX(d) / 4 < p.minR * k) {
                d.still = 0.0
                return false
            }
            d.still += dt
            val scale = iceSizeScale(sizeX(d) / 4, k)
            if (d.still < p.freezeAfter * scale || frozen >= p.maxIce) return false
            frozen++
            d.ice = 1e-3
            d.iceV = rand(0.65, 1.35)
            d.iceDur = max(1.0, p.freezeDur * scale)
        }
        if (d.ice < 1) d.mass = min(massCap(d), d.mass * Math.pow(max(0.25, p.grow), 2 * dt / d.iceDur))
        d.ice = min(1.0, d.ice + dt / d.iceDur)
        if (d.ice < SLIDE_AT) {
            d.vx = 0.0
            d.vy = 0.0
            return true
        }
        val v = p.slide * k * d.iceV * min(1.0, (d.ice - SLIDE_AT) / 0.15)
        d.vy += (v - d.vy) * min(1.0, dt * 2)
        d.vx = sin(time * 0.7 + d.rot * 5) * d.vy * 0.15
        d.x += d.vx * dt
        d.y += d.vy * dt
        if (d.y > h + 100) {
            d.dead = true
            return true
        }
        d.slid += d.vy * dt
        val over = sizeX(d) / 4 / k - p.spinR
        val amp = if (over > 0) p.spin * min(1.0, over / 6) else 0.0
        d.tilt += (amp * sin(d.slid / (14 * k) + d.rot * 3) - d.tilt) * min(1.0, dt * 3)
        grid.place(d)
        if (abs(d.x - d.wokeX) + abs(d.y - d.wokeY) > k) wake(d) else grew(d)
        if (d.vy * FIELD_EVERY > 0.25 * k) urgent = true
        if (hypot(d.x - d.lastTx, d.y - d.lastTy) > d.nextTrail && d.mass > 300 * k * k && specks < p.maxIce * SPECKS_PER_ICE) {
            val t = spawn(d.x + rand(-1.5, 1.5) * k, d.y - sizeX(d) / 4, sizeX(d) * rand(0.18, 0.3), 1.0, 0.0)
            t.speck = true
            t.ice = 1.0
            t.parent = d
            d.mass -= t.mass
            d.lastTx = d.x
            d.lastTy = d.y
            d.nextTrail = rand(10.0, 18.0) * k
            specks++
        }
        return true
    }

    private fun split(d: WaterDrop) {
        if (d.mass < 1000 * k * k) return
        val w = sizeX(d)
        val h = sizeY(d)
        val t = spawn(d.x + rand(-5.0, 5.0) * k, d.y - h / 4, w * rand(0.3, 0.5), 0.2, 0.0)
        t.sx = 0.1
        t.sy = d.vy * 0.01 * 0.6
        t.parent = d
        d.mass -= t.mass
        d.lastTx = d.x
        d.lastTy = d.y
        d.nextTrail = rand(20.0, 30.0) * k
    }

    private fun endWipe(d: WaterDrop) {
        if (d.wipe != null && d.wipe?.end == null) d.wipe?.end = time
        d.wipe = null
    }

    private fun collide() {
        val list = woken
        woken = ArrayList()
        for (d in list) {
            d.awake = false
            if (d.dead) continue
            val cx = floor(d.x / grid.size).toInt()
            val cy = floor(d.y / grid.size).toInt()
            val md = mergeDistance(d)
            var stop = false
            for (gy in cy - 1..cy + 1) {
                if (stop) break
                for (gx in cx - 1..cx + 1) {
                    if (stop) break
                    if (gx < 0 || gy < 0 || gx >= grid.gw || gy >= grid.gh) continue
                    for (o in grid.cells[gx + gy * grid.gw]) {
                        if (o === d || o.dead || o.parent === d || d.parent === o ||
                            (d.parent != null && d.parent === o.parent)
                        ) continue
                        if (hypot(d.x - o.x, d.y - o.y) >= md + mergeDistance(o)) continue
                        val big: WaterDrop
                        val small: WaterDrop
                        if (d.mass >= o.mass) {
                            big = d; small = o
                        } else {
                            big = o; small = d
                        }
                        val m = big.mass + small.mass
                        big.vx = (big.vx * big.mass + small.vx * small.mass) / m
                        big.vy = (big.vy * big.mass + small.vy * small.mass) / m
                        big.density = (big.density * big.mass + small.density * small.mass) / m
                        big.mass = min(m, massCap(big))
                        big.ice = if (big.ice > 0) (big.ice * (m - small.mass) + small.ice * small.mass) / m else 0.0
                        if (big.ice < 1e-3) big.ice = 0.0
                        big.speck = big.speck && small.speck
                        small.dead = true
                        urgent = true
                        wake(big)
                        if (small === d) {
                            stop = true
                            break
                        }
                    }
                }
            }
        }
    }

    fun absorb(segs: List<Float>, pad: Double) {
        grid.alongSegments(segs, pad, maxR, { sizeX(it) / 4 }) { kill(it) }
    }

    fun near(x: Double, y: Double, extra: Double): WaterDrop? = grid.at(x, y, extra) { sizeX(it) / 4 }

    private fun massCap(d: WaterDrop): Double = (maxSize * k * d.density) * (maxSize * k * d.density)
    private fun mergeDistance(d: WaterDrop): Double = sizeX(d) * (1 + d.sx) * 0.16

    fun drawFog(ctx: NebbiaSegments, hold: Double, refog: Double) = trails.draw(ctx, time, hold, refog)

    /** 水珠实例（x、y、宽、高、折射强度、alpha），没变到要重画时 changed 为 false。 */
    fun instances(out: ArrayList<Float>): ArrayList<Float> {
        changed = urgent || time - fieldAt >= FIELD_EVERY
        if (!changed) return out
        urgent = false
        fieldAt = time
        out.clear()
        var mr = 0.0
        for (d in drops) {
            val s = sqrt(max(0.0, d.mass)) / d.density
            val w = (d.sx + 1) * s
            val hh = (d.sy + 1) * s
            if (w < 2 || d.dead) continue
            out.add(d.x.toFloat())
            out.add(d.y.toFloat())
            out.add((w * 2).toFloat())
            out.add((hh * 2).toFloat())
            out.add((w / 50).toFloat())
            out.add(1f)
            mr = max(mr, w / 4)
        }
        maxR = mr + 2 * k
        return out
    }

    private companion object {
        const val FIELD_EVERY = 0.05
        const val SLIDE_AT = 0.3
        const val SPECKS_PER_ICE = 1.5
        class IceParams(
            val freezeAfter: Double = 1.5, val freezeDur: Double = 3.0, val slide: Double = 3.0,
            val minR: Double = 2.5, val grow: Double = 0.75, val spinR: Double = 7.5,
            val spin: Double = 0.35, val maxIce: Int = 200, val off: Boolean = false,
        )
        val ICE = IceParams()
        fun iceSizeScale(r: Double, k: Double): Double = 1 + ln(max(1.0, r / (max(0.5, ICE.minR) * k)))
        fun rand(a: Double, b: Double): Double = a + Math.random() * (b - a)
        fun clamp(t: Double): Double = max(0.0, min(1.0, t))
        fun smooth(t: Double): Double = t * t * (3 - 2 * t)
        fun segDist(x: Double, y: Double, segs: List<Float>, p: Int): Double {
            val ax = segs[p].toDouble()
            val ay = segs[p + 1].toDouble()
            val dx = segs[p + 2] - ax
            val dy = segs[p + 3] - ay
            val l2 = dx * dx + dy * dy
            val u = if (l2 > 0) max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / l2)) else 0.0
            return hypot(x - ax - dx * u, y - ay - dy * u)
        }
    }
}
