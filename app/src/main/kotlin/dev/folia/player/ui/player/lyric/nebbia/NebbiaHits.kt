package dev.folia.player.ui.player.lyric.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaLaidLine
import dev.folia.domain.lyrics.nebbia.NebbiaRandom
import dev.folia.domain.lyrics.nebbia.NebbiaScene
import kotlin.math.min

/** 一颗落定的雨点（移植上游 `Hit`）。 */
private class NebbiaHit(
    val t: Double,
    val x: Double,
    val y: Double,
    val r: Double,
    val big: Boolean,
    val sat: List<DoubleArray>?,
    val seed: Double,
)

/**
 * 雨点打在玻璃上（移植上游 `nebbiaHits.ts`，没有接人声轨的版本）：
 *  - 小雨点：每 20 毫秒一格，按这一格的密度以泊松速率落下；每格的随机数只由歌和格号决定；
 *  - 大雨点：每个词开唱处六成砸一颗，溅出一圈小水珠，躲开正在唱的那句；整首一次排好。
 */
class NebbiaHits(private val seed: Int) {

    private val big = ArrayList<NebbiaHit>()
    private val small = ArrayList<NebbiaHit>()
    private var lastBucket = -1

    /** 排好整首的大雨点；W、H 是 dp。大小按 1 倍排、画的时候再乘。 */
    fun buildBig(laid: List<NebbiaLaidLine>, words: List<List<List<Int>>>, width: Double, height: Double) {
        big.clear()
        small.clear()
        lastBucket = -1
        val rnd = NebbiaRandom.rng(NebbiaRandom.mixSeed(seed, 911))
        val k = min(width, height) / 720
        fun add(t: Double, line: NebbiaLaidLine?) {
            val rect = line?.let { NebbiaScene.lineRect(it) }
            var x = 0.0
            var y = 0.0
            for (tries in 0 until 8) {
                x = width * (0.03 + 0.94 * rnd())
                y = height * (0.03 + 0.94 * rnd())
                if (rect == null || x < rect.x0 - 20 || x > rect.x1 + 20 || y < rect.y0 - 20 || y > rect.y1 + 20) break
            }
            val r = (7 + rnd() * 6) * k
            val satCount = 4 + Math.floor(rnd() * 5).toInt()
            val sat = ArrayList<DoubleArray>(satCount)
            repeat(satCount) {
                val a = rnd() * 6.28
                val d = r * (1.5 + rnd() * 1.4)
                sat += doubleArrayOf(kotlin.math.cos(a) * d, kotlin.math.sin(a) * d * 0.85 + r * 0.2, (1 + rnd() * 1.6) * k)
            }
            big += NebbiaHit(t, x, y, r, true, sat, rnd() * 100)
        }
        laid.forEachIndexed { li, line ->
            for (w in words.getOrNull(li) ?: emptyList()) {
                if (w.isEmpty()) continue
                val t = line.chars[w[0]].t
                if (rnd() < 0.6) add(t, line)
            }
        }
        big.sortBy { it.t }
    }

    /** 补上新到的格子里的小雨点；拖进度时只补最近 life 秒。 */
    fun advance(t: Double, energy: Double, density: Double, life: Double, width: Double, height: Double) {
        val bucket = Math.floor(t / BUCKET).toInt()
        if (bucket < lastBucket || bucket - lastBucket > life / BUCKET) {
            small.clear()
            lastBucket = bucket - Math.ceil(life / BUCKET).toInt()
        }
        if (density > 0) {
            val k = min(width, height) / 720
            val rate = (0.15 + 7 * energy * energy) * density * BUCKET
            var b = lastBucket + 1
            while (b <= bucket) {
                val rnd = NebbiaRandom.rng(NebbiaRandom.mixSeed(seed + b, 0x5ad1))
                if (rnd() >= rate) {
                    b += 1
                    continue
                }
                small += NebbiaHit(
                    t = (b + rnd()) * BUCKET,
                    x = width * (0.03 + 0.94 * rnd()),
                    y = height * (0.03 + 0.94 * rnd()),
                    r = (2 + rnd() * 3.5) * k,
                    big = false,
                    sat = null,
                    seed = rnd() * 100,
                )
                b += 1
            }
        }
        lastBucket = bucket
        while (small.isNotEmpty() && small[0].t < t - life) small.removeAt(0)
    }

    /** 画还活着的雨点：清点进遮罩，水珠进 motion。`size` 乘大雨点的半径和溅开的距离。 */
    fun draw(
        ctx: NebbiaSegments,
        motion: NebbiaGlassMotion,
        t: Double,
        refog: Double,
        beadHold: Double,
        size: Double,
        maskScale: Double,
    ) {
        val fogT = refog * 0.3
        val life = 0.4 + fogT + beadHold * 0.5 + refog
        var lo = 0
        var hi = big.size
        while (lo < hi) {
            val m = (lo + hi) / 2
            if (big[m].t < t - life) lo = m + 1 else hi = m
        }
        val k = maskScale
        ctx.setTransform(k.toFloat(), 0f, 0f, k.toFloat(), 0f, 0f)
        fun one(h: NebbiaHit, s: Double) {
            val r = h.r * s
            val age = t - h.t
            val v = 1 - smooth(clamp((age - 0.4) / fogT))
            val bv = 1 - smooth(clamp((age - 0.4 - beadHold * 0.5) / refog))
            if (h.big && v > 0.002) {
                for (j in 0 until 7) {
                    val a = h.seed + j * 0.9
                    val d = r * 0.3
                    val x = h.x + kotlin.math.cos(a) * d
                    val y = h.y + kotlin.math.sin(a * 1.3) * d
                    ctx.moveTo(x.toFloat(), y.toFloat())
                    ctx.lineTo((x + 0.1).toFloat(), y.toFloat())
                }
                ctx.stroke((r * 1.3).toFloat(), v.toFloat())
            }
            if (bv > 0.01) {
                val sq = kotlin.math.exp(-age / 0.05)
                motion.put(h.x, h.y + r * 0.1, r * 0.9 * (0.6 + 0.4 * bv), bv, 1 + 0.5 * sq, 1 - 0.35 * sq)
                h.sat?.forEach { s0 ->
                    val out = clamp(age / 0.08)
                    motion.put(h.x + s0[0] * s * out, h.y + s0[1] * s * out, s0[2] * (0.55 + 0.45 * bv), bv * out)
                }
            }
        }
        if (size > 0) {
            var i = lo
            while (i < big.size && big[i].t <= t) {
                if (big[i].r * size >= 1) one(big[i], size)
                i += 1
            }
        }
        for (h in small) if (h.t <= t) one(h, 1.0)
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
    }

    companion object {
        /** 一格 20 毫秒。 */
        const val BUCKET = 1.0 / 50

        fun lifeOf(refog: Double, beadHold: Double): Double = 0.4 + refog * 0.3 + beadHold * 0.5 + refog
    }
}

private fun clamp(value: Double, minValue: Double = 0.0, maxValue: Double = 1.0): Double =
    kotlin.math.max(minValue, kotlin.math.min(maxValue, value))

private fun smooth(t: Double): Double = t * t * (3 - 2 * t)
