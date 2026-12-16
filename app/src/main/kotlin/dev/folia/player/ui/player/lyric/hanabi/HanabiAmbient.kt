package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.BurstEvent
import dev.folia.domain.lyrics.hanabi.BurstKind
import dev.folia.domain.lyrics.hanabi.BurstSpec
import dev.folia.domain.lyrics.hanabi.HanabiBurst
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.HanabiPalette
import dev.folia.domain.lyrics.hanabi.HanabiRandom
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 环境层（上游 `mg/ambient.ts`）：整单元一份，按屏幕坐标画、自己做视差。
 *
 * back = 薄烟、远处星点（缓慢闪烁）、远方的小烟花；front = 上升的火星、前景散景。
 * 每个点在自己的视差层里随 rise 下移，并在纵向 [−margin, height + margin) 里无缝循环，
 * 所以上升多少屏也不会空。远方小烟花用 [HanabiBurst] 的闭式解，按种子排在整个单元的时间里。
 */
class HanabiAmbient(
    private val textures: IntArray,
    private val width: Double,
    private val height: Double,
    private val seed: String,
    private val palette: HanabiPalette,
    private val startTime: Double,
    private val endTime: Double,
    densityIn: Double,
    private val distantBursts: Double,
    private val unit: Double,
) {

    private class Dot(
        val x: Double,
        val y0: Double,
        val size: Double,
        val alpha: Double,
        val parallax: Double,
        val speed: Double,
        val freq: Double,
        val phase: Double,
        val sway: Double,
        val texture: Int,
        val tint: Int,
    )

    private val density = densityIn.coerceIn(0.0, 2.0)
    private val rng = HanabiRandom.rng("$seed:ambient")
    private val margin = unit * 0.36
    private val span = height + margin * 2

    private val stars: List<Dot>
    private val smoke: List<Dot>
    private val embers: List<Dot>
    private val bokeh: List<Dot>

    init {
        val starTint = HanabiColor.mix(HanabiEase.WHITE, palette.glow, 0.25)
        stars = List(Math.round(110 * density).toInt()) {
            val bright = rng() < 0.08
            val depth = rng()
            val x = rng() * width
            val y0 = rng() * span
            val size = unit * if (bright) 0.012 + rng() * 0.01 else 0.002 + rng() * 0.004
            val alpha = if (bright) 0.7 else 0.2 + rng() * 0.55
            val parallax = AMBIENT_PARALLAX_STARS_FAR + depth * (AMBIENT_PARALLAX_STARS_NEAR - AMBIENT_PARALLAX_STARS_FAR)
            val freq = 0.15 + rng() * 0.7
            val phase = rng() * HanabiEase.TAU
            Dot(
                x, y0, size, alpha, parallax, 0.0, freq, phase, 0.0,
                if (bright) HanabiTextures.TEX_STAR4 else HanabiTextures.TEX_DOT,
                if (bright) HanabiColor.mix(HanabiEase.WHITE, palette.glow, 0.4) else starTint,
            )
        }
        smoke = List(Math.round(5 * min(1.5, density)).toInt()) { i ->
            val x = width * (0.1 + rng() * 0.8)
            val y0 = rng() * span
            val size = unit * (0.6 + rng() * 0.5) * SMOKE_CROP
            val alpha = 0.035 + rng() * 0.035
            val freq = 0.03 + rng() * 0.04
            val phase = rng() * HanabiEase.TAU
            val sway = unit * (0.05 + rng() * 0.08)
            Dot(
                x, y0, size, alpha, AMBIENT_PARALLAX_SMOKE, 0.0, freq, phase, sway,
                HanabiTextures.TEX_GLOW,
                HanabiColor.mix(tintedSpark(palette, i), 0x9aa0b4, 0.6),
            )
        }
        embers = List(Math.round(40 * density).toInt()) { i ->
            val x = rng() * width
            val y0 = rng() * span
            val size = unit * (0.012 + rng() * 0.016)
            val alpha = 0.55 + rng() * 0.45
            val parallax = AMBIENT_PARALLAX_EMBERS + rng() * 0.1
            val speed = unit * (0.05 + rng() * 0.12)
            val freq = 0.4 + rng() * 0.9
            val phase = rng() * HanabiEase.TAU
            val sway = unit * (0.008 + rng() * 0.02)
            Dot(
                x, y0, size, alpha, parallax, speed, freq, phase, sway,
                HanabiTextures.TEX_GLOW,
                HanabiColor.mix(HanabiEase.GOLD, tintedSpark(palette, i), 0.3),
            )
        }
        bokeh = List(Math.round(6 * density).toInt()) { i ->
            val x = rng() * width
            val y0 = rng() * span
            val size = unit * (0.08 + rng() * 0.1)
            val alpha = 0.06 + rng() * 0.08
            val speed = unit * (0.01 + rng() * 0.02)
            val freq = 0.1 + rng() * 0.2
            val phase = rng() * HanabiEase.TAU
            Dot(
                x, y0, size, alpha, AMBIENT_PARALLAX_BOKEH, speed, freq, phase, unit * 0.02,
                HanabiTextures.TEX_GLOW,
                tintedSpark(palette, i + 2),
            )
        }
    }

    // ─── 远方小烟花 ────────────────────────────────────────────────────

    class DistantBurst(val at: Double, val x: Double, val y0: Double, val event: BurstEvent)

    private class DistantEntry(val burst: DistantBurst, val plan: HanabiBurst.Plan)

    private val distantMax = Math.round(240 * min(1.5, density)).toInt()
    private val distantPlans = HashMap<Int, DistantEntry>()

    private val distantActive = ArrayList<HanabiBurst.Plan>(2)
    private var distantOffsetY = 0.0

    private fun distantBurstAt(k: Int): DistantBurst {
        val salt = HanabiEase.hanabiHashUnsigned(seed) % 9973
        fun h(i: Int): Double = HanabiEase.hash01(k * 17.0 + i, salt + 0.37)
        val at = startTime + (k + 0.1 + h(1) * 0.8) / distantBursts
        val kind = DISTANT_KINDS[(Math.floor(h(2) * DISTANT_KINDS.size).toInt() % DISTANT_KINDS.size + DISTANT_KINDS.size) % DISTANT_KINDS.size]
        val x = width * (0.06 + h(3) * 0.88)
        val y0 = span * h(4)
        val event = BurstEvent(
            x = x,
            y = 0.0,
            at = at,
            seed = "$seed:distant:$k",
            scale = 1.0,
            squash = 0.35 + h(6) * 0.65,
            rotation = (h(7) - 0.5) * 0.8,
            spec = BurstSpec(
                kind = kind,
                count = 26 + Math.floor(h(5) * 20).toInt(),
                radius = 0.045 + h(8) * 0.045,
                duration = DISTANT_DURATION * (0.75 + h(9) * 0.25),
                colors = listOf(
                    Math.floor(h(10) * 5).toInt(),
                    Math.floor(h(11) * 5).toInt(),
                    Math.floor(h(12) * 5).toInt(),
                ),
                trail = 0.3 + h(13) * 0.4,
                twinkle = h(14) * 0.6,
            ),
        )
        return DistantBurst(at, x, y0, event)
    }

    private fun seedTag(): String = seed

    /** time 时可能在燃烧的远方小烟花序号范围 [first, last]。 */
    private fun distantRange(time: Double): Pair<Int, Int> {
        if (distantBursts <= 0) return 0 to -1
        val count = max(0.0, Math.floor((endTime - startTime) * distantBursts)).toInt()
        val first = max(0, (Math.floor((time - DISTANT_DURATION - startTime) * distantBursts).toInt() - 1))
        val last = min(count - 1, Math.floor((time - startTime) * distantBursts).toInt())
        return first to last
    }

    // ─── 绘制 ──────────────────────────────────────────────────────────

    /** 屏幕坐标里画一个点；超出画面（含半宽）的不画。 */
    private fun place(
        dot: Dot,
        x: Double,
        y: Double,
        size: Double,
        alpha: Double,
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        u0: Float = 0f,
        v0: Float = 0f,
        u1: Float = 1f,
        v1: Float = 1f,
    ) {
        if (alpha <= 0.004 || y <= -size || y >= height + size) return
        val scale = matrix.scale
        if (size <= 0.05) return
        batch.quad(
            textures[dot.texture],
            matrix.applyX(x, y), matrix.applyY(x, y),
            size / 2 * scale, size / 2 * scale,
            matrix.rotation,
            u0, v0, u1, v1,
            ((dot.tint shr 16) and 255) / 255f,
            ((dot.tint shr 8) and 255) / 255f,
            (dot.tint and 255) / 255f,
            alpha.coerceIn(0.0, 1.0).toFloat(),
        )
    }

    /** 后方：星点、薄烟、远方小烟花。 */
    fun drawBack(time: Double, rise: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        batch.blend(false)
        // 上游 back 子序：烟 → 星 → 远方烟花。
        for (dot in smoke) {
            val y = HanabiEase.parallaxY(dot.y0, rise, dot.parallax, -time * unit * 0.01, height, margin)
            val x = dot.x + sin(time * dot.freq * HanabiEase.TAU + dot.phase) * dot.sway
            val inset = ((1 - SMOKE_CROP) / 2).toFloat()
            place(
                dot, x, y, dot.size * (1 + 0.1 * sin(time * 0.2 + dot.phase)), dot.alpha,
                batch, matrix, inset, inset, 1f - inset, 1f - inset,
            )
        }
        for (dot in stars) {
            val y = HanabiEase.parallaxY(dot.y0, rise, dot.parallax, 0.0, height, margin)
            val twinkle = 0.55 + 0.45 * sin(time * dot.freq * HanabiEase.TAU + dot.phase)
            place(dot, dot.x, y, dot.size * (0.85 + 0.3 * twinkle), dot.alpha * twinkle, batch, matrix)
        }
        drawDistant(time, rise, batch, matrix)
    }

    /** 前方：上升的火星、前景散景。 */
    fun drawFront(time: Double, rise: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        batch.blend(false)
        // 上游 front 子序：散景 → 上升火星。
        for (dot in bokeh) {
            val y = HanabiEase.parallaxY(dot.y0, rise, dot.parallax, -time * dot.speed, height, margin)
            val x = dot.x + sin(time * dot.freq * HanabiEase.TAU + dot.phase) * dot.sway
            place(dot, x, y, dot.size, dot.alpha * (0.8 + 0.2 * sin(time * 0.5 + dot.phase)), batch, matrix)
        }
        for (dot in embers) {
            val y = HanabiEase.parallaxY(dot.y0, rise, dot.parallax, -time * dot.speed, height, margin)
            val x = dot.x + sin(time * dot.freq * HanabiEase.TAU + dot.phase) * dot.sway
            val flicker = if (HanabiEase.hash01(Math.floor(time * 14 + dot.phase * 10), dot.phase) < 0.25) 0.35 else 1.0
            // 越往上越暗：像飘起来慢慢燃尽的火星。
            val fade = 0.35 + 0.65 * HanabiEase.clamp01(y / height)
            place(dot, x, y, dot.size * (0.8 + 0.4 * flicker), dot.alpha * flicker * fade, batch, matrix)
        }
    }

    private fun drawDistant(time: Double, rise: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (distantBursts <= 0 || distantMax <= 0) return
        val (first, last) = distantRange(time)
        if (last < first) return
        distantPlans.keys.removeAll { it < first || it > last }
        var distantUsed = 0
        for (k in first..last) {
            val entry = distantPlans.getOrPut(k) {
                val burst = distantBurstAt(k)
                DistantEntry(burst, HanabiBurst.plan(burst.event, palette, unit, min(1.5, density)))
            }
            if (time < entry.plan.at || time > entry.plan.end) continue
            // 上游逐朵单独 drawBursts：每朵用自己的视差 offsetY，并共享同一份远景点数预算。
            distantOffsetY = HanabiEase.parallaxY(entry.burst.y0, rise, AMBIENT_PARALLAX_DISTANT, 0.0, height, margin)
            distantActive.clear()
            distantActive += entry.plan
            val budget = distantMax - distantUsed
            if (budget <= 0) break
            val demand = HanabiBurst.demand(distantActive, time)
            val keeper = HanabiBurst.keepRatio(demand, budget)
            val normal = distantSink(batch, matrix)
            batch.blend(false)
            val sparks = HanabiBurst.Emitter(budget, normal)
            HanabiBurst.drawSparks(distantActive, time, keeper, sparks)
            distantUsed += sparks.used
            if (budget - sparks.used > 0) {
                batch.blend(true)
                val flashes = HanabiBurst.Emitter(budget - sparks.used, distantSink(batch, matrix))
                HanabiBurst.drawFlashes(distantActive, time, flashes)
                distantUsed += flashes.used
            }
            batch.blend(false)
        }
    }

    /** 远方小烟花的精灵：整体跟着这个点的视差点下移，远处压到 0.6 的不透明度。 */
    private fun distantSink(batch: HanabiBatch, matrix: HanabiMatrix) = object : HanabiBurst.SparkSink {
        override fun emit(
            texture: Int,
            x: Double,
            y: Double,
            w: Double,
            h: Double,
            rotation: Double,
            alpha: Double,
            tint: Int,
        ): Boolean {
            val scale = matrix.scale
            val py = y + distantOffsetY
            batch.quad(
                textures[texture],
                matrix.applyX(x, py), matrix.applyY(x, py),
                w / 2 * scale, h / 2 * scale,
                rotation + matrix.rotation,
                0f, 0f, 1f, 1f,
                ((tint shr 16) and 255) / 255f,
                ((tint shr 8) and 255) / 255f,
                (tint and 255) / 255f,
                (min(1.0, alpha) * 0.6).toFloat(),
            )
            return true
        }
    }

    private companion object {
        /** 各层的视差系数：远处 0.2–0.6，前景 1.2–1.5。 */
        const val AMBIENT_PARALLAX_STARS_NEAR = 0.42
        const val AMBIENT_PARALLAX_STARS_FAR = 0.2
        const val AMBIENT_PARALLAX_SMOKE = 0.3
        const val AMBIENT_PARALLAX_DISTANT = 0.55
        const val AMBIENT_PARALLAX_EMBERS = 1.25
        const val AMBIENT_PARALLAX_BOKEH = 1.45

        /** 薄烟只用 glow 纹理中间这一块（边长比例）。 */
        const val SMOKE_CROP = 0.8
        const val DISTANT_DURATION = 2.6

        val DISTANT_KINDS = listOf(
            BurstKind.KIKU, BurstKind.BOTAN, BurstKind.RING, BurstKind.YANAGI, BurstKind.SENRIN,
            BurstKind.KAMURO, BurstKind.STROBE, BurstKind.KIKU, BurstKind.BOTAN,
        )

        fun tintedSpark(palette: HanabiPalette, i: Int): Int {
            val sparks = palette.sparks
            if (sparks.isEmpty()) return HanabiEase.WHITE
            return sparks[((i % sparks.size) + sparks.size) % sparks.size]
        }
    }
}
