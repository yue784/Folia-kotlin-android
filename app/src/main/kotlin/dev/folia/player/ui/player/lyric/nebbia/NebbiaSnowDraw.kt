package dev.folia.player.ui.player.lyric.nebbia

import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** 雪窗雪花的水珠/冰芯打包（上游 `nebbiaSnowDraw.ts` + `nebbiaInkIce.ts`）。 */
object NebbiaSnowDraw {
    const val FLAKE_FLOATS = 10
    const val ICE_FLOATS = 6
    private const val APPROACH_Z = 5
    private const val STAGES = NebbiaSnowFlakes.STAGES

    fun packFlake(f: NebbiaSnow.Flake, out: FloatArray, o: Int) {
        var x = f.x
        var y = f.y
        var r = f.r
        var scx = 1.0
        var scy = 1.0
        var alpha = 0.92
        var focus = 1.0
        val p = min(1.0, f.age / f.app)
        if (p < 1) {
            val q = Math.pow(1 - p, 1.2)
            val bend = sin(Math.PI * p) * f.curl
            val fl = f.fa * q
            x += f.ox * q - f.oy * bend + sin(f.age * f.ff + f.fp) * fl
            y += f.oy * q + f.ox * bend + cos(f.age * f.ff * 0.7 + f.fp) * fl
            val s = 1 / (1 + (APPROACH_Z - 1) * (1 - p))
            r *= s
            focus = (s - 1.0 / APPROACH_Z) / (1 - 1.0 / APPROACH_Z)
            alpha *= min(1.0, p / 0.15) * (0.35 + 0.65 * focus)
        } else {
            val e = exp(-(f.age - f.app) * 14)
            scx = 1 + 0.07 * e
            scy = 1 - 0.08 * e
            y -= f.r * 0.1 * f.melt
        }
        out[o] = x.toFloat()
        out[o + 1] = y.toFloat()
        out[o + 2] = r.toFloat()
        out[o + 3] = f.rot.toFloat()
        out[o + 4] = min(f.melt * (STAGES - 1), STAGES - 1.001).toFloat()
        out[o + 5] = f.kind.row.toFloat()
        out[o + 6] = alpha.toFloat()
        out[o + 7] = focus.toFloat()
        out[o + 8] = scx.toFloat()
        out[o + 9] = scy.toFloat()
    }

    fun grow(buf: FloatArray, needed: Int, start: Int): FloatArray {
        if (buf.size >= needed * FLAKE_FLOATS) return buf
        val next = FloatArray((needed * 1.5).toInt() * FLAKE_FLOATS)
        // 上游是 JS 的 `next.set(buf.subarray(0, start * n))`：旧缓冲比 start 段短时只搬现有部分，不越界。
        val copy = min(buf.size, start * FLAKE_FLOATS)
        if (copy > 0) System.arraycopy(buf, 0, next, 0, copy)
        return next
    }

    fun packFlakes(flakes: List<NebbiaSnow.Flake>, buf: FloatArray, start: Int = 0): FloatArray {
        var out = grow(buf, start + flakes.size, start)
        for (i in flakes.indices) packFlake(flakes[i], out, (start + i) * FLAKE_FLOATS)
        return out
    }

    fun packCrystals(crystals: List<NebbiaSnow.Flake>, count: Int, buf: FloatArray, start: Int): Pair<FloatArray, Int> {
        val n = min(count, crystals.size)
        val out = grow(buf, start + n, start)
        for (i in 0 until n) packFlake(crystals[i], out, (start + i) * FLAKE_FLOATS)
        return out to n
    }

    fun packIce(
        drops: List<NebbiaSnowWater.WaterDrop>,
        radius: (NebbiaSnowWater.WaterDrop) -> Double,
        beads: List<NebbiaSnowFlakes.Kind>,
        buf: FloatArray, start: Int,
    ): Pair<FloatArray, Int> {
        var n = 0
        for (d in drops) if (d.ice > 0 && !d.dead) n++
        var out = grow(buf, start + n, start)
        var o = start * FLAKE_FLOATS
        for (d in drops) {
            if (!(d.ice > 0) || d.dead) continue
            val kind = beads[(kotlin.math.floor(d.rot * 10).toInt() % beads.size + beads.size) % beads.size]
            val r = radius(d)
            out[o] = d.x.toFloat()
            out[o + 1] = (d.y + r * (0.42 + 0.2 * d.sy)).toFloat()
            out[o + 2] = (r * 1.05).toFloat()
            out[o + 3] = (d.rot + d.tilt).toFloat()
            out[o + 4] = min((1 - d.ice) * (STAGES - 1), STAGES - 1.001).toFloat()
            out[o + 5] = kind.row.toFloat()
            out[o + 6] = (0.9 * min(1.0, d.ice * 5)).toFloat()
            out[o + 7] = 1f
            out[o + 8] = (1 + d.sx * 0.5).toFloat()
            out[o + 9] = (1 + d.sy * 0.5).toFloat()
            o += FLAKE_FLOATS
        }
        return out to n
    }

    fun packInkIce(ice: List<Float>, beads: List<NebbiaSnowFlakes.Kind>, buf: FloatArray, start: Int): Pair<FloatArray, Int> {
        val n = ice.size / ICE_FLOATS
        val out = grow(buf, start + n, start)
        for (i in 0 until n) {
            val q = i * ICE_FLOATS
            val o = (start + i) * FLAKE_FLOATS
            val frozen = ice[q + 3]
            out[o] = ice[q]
            out[o + 1] = ice[q + 1]
            out[o + 2] = ice[q + 2]
            out[o + 3] = ice[q + 4]
            out[o + 4] = minOf((1 - frozen.toDouble()) * (STAGES - 1), STAGES - 1.001).toFloat()
            out[o + 5] = beads[(kotlin.math.floor(kotlin.math.abs(ice[q + 4]).toDouble() * 10).toInt() % beads.size + beads.size) % beads.size].row.toFloat()
            out[o + 6] = (0.9 * minOf(1.0, frozen.toDouble() * 5) * ice[q + 5]).toFloat()
            out[o + 7] = 1f
            out[o + 8] = 1f
            out[o + 9] = 1f
        }
        return out to n
    }

    private fun cos(x: Double): Double = kotlin.math.cos(x)
}
