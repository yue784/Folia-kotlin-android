package dev.folia.player.ui.player.lyric.lumiere

import dev.folia.domain.lyrics.lumiere.LumiereRng
import dev.folia.domain.lyrics.lumiere.ResolvedBeam
import dev.folia.domain.lyrics.lumiere.Rgb
import dev.folia.domain.lyrics.lumiere.StarfallSpec
import dev.folia.domain.lyrics.lumiere.compressLight
import dev.folia.domain.lyrics.lumiere.lightAt
import dev.folia.gl.GlFlexBatch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 星空点亮。移植自上游 `light/starfall.ts`。
 *
 * 镜头开始时全黑，数百个光点从画面顶部上方倾泻而下（带拖尾，落定前减速），落定的一瞬闪一下，
 * 之后留在原处成为闪烁的星空（上密下疏）。开场之后还有持续的光雨：稀疏的光点沿光柱附近落下，
 * 进了光束更亮。全部是 (种子, t) 的闭式函数。
 */
class LumiereStarfall(
    private val widthPx: Int,
    private val heightPx: Int,
    seed: String,
    private val spec: StarfallSpec,
    private val dotTex: Int,
    private val starTex: Int,
    private val streakTex: Int,
) {

    private class Star(
        val x: Double,
        val y: Double,
        val fromY: Double,
        val delay: Double,
        val fall: Double,
        val size: Double,
        val bright: Boolean,
        val twinklePhase: Double,
        val twinkleFreq: Double,
    )

    private class Drop(
        val x: Double,
        val period: Double,
        val phase: Double,
        val size: Double,
        val sway: Double,
    )

    private val aspect = if (heightPx > 0) widthPx.toDouble() / heightPx else 1.0
    private val stars: List<Star>
    private val drops: List<Drop>
    private val trailXs = DoubleArray(4)
    private val trailYs = DoubleArray(4)

    init {
        val rng = LumiereRng("$seed:starfall")
        stars = List(spec.stars) {
            val bright = rng.next() < 0.08
            Star(
                x = rng.next() * aspect,
                // 上密下疏。
                y = 0.02 + Math.pow(rng.next(), 1.7) * 0.9,
                fromY = -0.05 - rng.next() * 0.25,
                // 倾泻：大多数在开场前段落下，少数拖到后段。
                delay = spec.opening * (0.02 + 0.7 * Math.pow(rng.next(), 1.4)),
                fall = 0.45 + rng.next() * 0.7,
                size = if (bright) 0.018 + rng.next() * 0.02 else 0.003 + rng.next() * 0.006,
                bright = bright,
                twinklePhase = rng.next() * PI * 2,
                twinkleFreq = 0.4 + rng.next() * 1.8,
            )
        }
        drops = List(spec.rain) {
            // 横向：集中在画面中线（光柱）附近，近似正态。
            val spread = (rng.next() + rng.next() + rng.next() - 1.5) / 1.5
            Drop(
                x = aspect * (0.5 + spread * spec.rainSpread * 0.5),
                period = (1.25 / max(spec.rainSpeed, 0.01)) * (0.7 + rng.next() * 0.6),
                phase = rng.next(),
                size = 0.003 + rng.next() * 0.005,
                sway = (rng.next() - 0.5) * 0.02,
            )
        }
    }

    /**
     * @param local 镜头开始后的秒数（开场按它算）
     * @param time 绝对时刻（闪烁、光雨按它算）
     */
    fun draw(
        batch: GlFlexBatch,
        local: Double,
        time: Double,
        beams: List<ResolvedBeam>,
        color: Rgb,
        fade: Double,
    ) {
        if (fade <= 0.002) return
        val h = heightPx.toDouble()

        // 先画拖尾、再画光点：拖尾在点下面，与上游的 container 顺序一致。
        for (star in stars) {
            val progress = (local - star.delay) / star.fall
            if (progress <= 0) continue
            val eased = easeOutCubic(progress)
            val y = star.fromY + (star.y - star.fromY) * eased
            val speed = if (progress < 1) ((star.y - star.fromY) * 3 * (1 - progress) * (1 - progress)) / star.fall else 0.0
            val landedAt = star.delay + star.fall
            val flash = if (local >= landedAt) exp(-(local - landedAt) / 0.25) else 0.0
            val twinkle = 0.55 + 0.45 * sin(time * star.twinkleFreq * PI * 2 + star.twinklePhase)
            val lit = compressLight(lightAt(beams, star.x, y))
            val base = if (progress < 1) 0.9 else (if (star.bright) 0.7 else 0.45) * twinkle
            val alpha = clamp01((base + lit * 0.8 + flash) * spec.brightness * fade)
            drawTrail(batch, star.x * h, y * h, min(0.25, speed * 0.09) * h, max(1.5, star.size * (1 + flash * 1.5) * h * 0.7), alpha * 0.6, color, speed)
        }
        for (drop in drops) {
            val cycle = jsFract(time / drop.period + drop.phase)
            val y = -0.1 + cycle * 1.25
            val x = drop.x + sin(time * 0.7 + drop.phase * 6) * drop.sway
            val lit = compressLight(lightAt(beams, x, y))
            val rainIn = clamp01((local - spec.opening * 0.6) / 1.5)
            val edge = clamp01(cycle / 0.08) * clamp01((1 - cycle) / 0.15)
            val alpha = clamp01((0.18 + lit * 1.1) * edge * rainIn * fade * spec.brightness)
            val speed = 1.25 / drop.period
            drawTrail(batch, x * h, y * h, min(0.25, speed * 0.09) * h, max(1.5, drop.size * h * 0.7), alpha * 0.6, color, speed)
        }

        for (star in stars) {
            val progress = (local - star.delay) / star.fall
            if (progress <= 0) continue
            val eased = easeOutCubic(progress)
            val y = star.fromY + (star.y - star.fromY) * eased
            val landedAt = star.delay + star.fall
            val flash = if (local >= landedAt) exp(-(local - landedAt) / 0.25) else 0.0
            val twinkle = 0.55 + 0.45 * sin(time * star.twinkleFreq * PI * 2 + star.twinklePhase)
            val lit = compressLight(lightAt(beams, star.x, y))
            val base = if (progress < 1) 0.9 else (if (star.bright) 0.7 else 0.45) * twinkle
            val alpha = clamp01((base + lit * 0.8 + flash) * spec.brightness * fade)
            if (alpha <= 0.004) continue
            drawPoint(batch, if (star.bright) starTex else dotTex, star.x * h, y * h, star.size * (1 + flash * 1.5) * h, alpha, color)
        }
        for (drop in drops) {
            val cycle = jsFract(time / drop.period + drop.phase)
            val y = -0.1 + cycle * 1.25
            val x = drop.x + sin(time * 0.7 + drop.phase * 6) * drop.sway
            val lit = compressLight(lightAt(beams, x, y))
            val rainIn = clamp01((local - spec.opening * 0.6) / 1.5)
            val edge = clamp01(cycle / 0.08) * clamp01((1 - cycle) / 0.15)
            val alpha = clamp01((0.18 + lit * 1.1) * edge * rainIn * fade * spec.brightness)
            if (alpha <= 0.004) continue
            drawPoint(batch, dotTex, x * h, y * h, drop.size * h, alpha, color)
        }
    }

    private fun drawPoint(batch: GlFlexBatch, texture: Int, cx: Double, cy: Double, sizePx: Double, alpha: Double, color: Rgb) {
        batch.quad(
            textureId = texture,
            cx = cx,
            cy = cy,
            halfW = sizePx / 2,
            halfH = sizePx / 2,
            r = color.r.toFloat(),
            g = color.g.toFloat(),
            b = color.b.toFloat(),
            a = alpha.toFloat(),
        )
    }

    private fun drawTrail(
        batch: GlFlexBatch,
        x: Double,
        y: Double,
        length: Double,
        thickness: Double,
        alpha: Double,
        color: Rgb,
        speed: Double,
    ) {
        if (speed <= 0.05 || alpha <= 0.004 || length <= 0.5) return
        val half = max(0.75, thickness / 2)
        val topY = y - length
        trailXs[0] = x - half
        trailXs[1] = x + half
        trailXs[2] = x + half
        trailXs[3] = x - half
        trailYs[0] = topY
        trailYs[1] = topY
        trailYs[2] = y
        trailYs[3] = y
        batch.quadPoints(
            textureId = streakTex,
            xs = trailXs,
            ys = trailYs,
            u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f,
            r = color.r.toFloat(),
            g = color.g.toFloat(),
            b = color.b.toFloat(),
            a = alpha.toFloat(),
        )
    }

    private fun easeOutCubic(value: Double): Double {
        val t = clamp01(value)
        val u = 1 - t
        return 1 - u * u * u
    }

    private fun clamp01(value: Double): Double = min(1.0, max(0.0, value))

    private fun jsFract(value: Double): Double = value - kotlin.math.floor(value)

    /** 主光柱在开场的什么时刻点亮（相对镜头开始，秒）。 */
    companion object {
        fun ignition(spec: StarfallSpec): Double = spec.opening * 0.45
    }
}
