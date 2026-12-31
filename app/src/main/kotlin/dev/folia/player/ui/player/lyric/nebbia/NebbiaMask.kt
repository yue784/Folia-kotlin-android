package dev.folia.player.ui.player.lyric.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaLaidLine
import dev.folia.domain.lyrics.nebbia.NebbiaScene
import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 每帧收一次擦痕遮罩的线段（移植上游 `nebbiaMask.ts`）：每句按它的淡出方式算清晰度，
 * 再画雨点和被震落的水珠留下的水痕；让位时被哈气盖掉的句子，白气另画一张遮罩。
 */
class NebbiaMask(val maskScale: Double) {

    val ctx = NebbiaSegments()
    val breath = NebbiaBreathMask()
    /** 雪窗、凝露时收这一帧扫过的几段（笔尖、往下淌的水珠头）和写好的笔画，交给雪窗/凝露。 */
    val sweeps = ArrayList<Float>()
    val wet = ArrayList<Float>()
    /** 雪窗时收这一帧写字留下的水珠结的冰芯，交给雪窗画。 */
    val ice = ArrayList<Float>()
    /** 雨窗不收笔画；雪窗收冰芯。 */
    var collectInk: Boolean = false
    var collectIce: Boolean = false
    private var height = 1.0
    private var wetAt = Double.NEGATIVE_INFINITY

    fun resize(widthDp: Double, heightDp: Double) {
        height = heightDp
        breath.resize(widthDp, heightDp)
    }

    fun draw(
        laid: List<NebbiaLaidLine>,
        t: Double,
        now: Double,
        params: NebbiaSceneParams,
        motion: NebbiaGlassMotion,
        hits: NebbiaHits,
        rainSize: Double,
    ) {
        ctx.clear()
        breath.begin()
        if (collectInk) sweeps.clear()
        if (collectIce) ice.clear()
        val wetDue = collectInk && now - wetAt >= 0.05
        if (wetDue) {
            wet.clear()
            wetAt = now
        }
        val ink = InkContext(
            ctx = ctx,
            motion = motion,
            strokeWidth = params.strokeWidth,
            writeSpeed = params.writeSpeed,
            maskScale = maskScale,
            directWrite = params.directWrite,
            busSpeed = params.busSpeed,
            sweeps = if (collectInk) sweeps else null,
            wet = if (wetDue) wet else null,
            ice = if (collectIce) InkIceSink(ice, height / 1000.0, height) else null,
        )
        laid.forEachIndexed { i, line ->
            if (line.breathAt < Double.POSITIVE_INFINITY) {
                breath.drawLine(line, i, t, line.breathAt, line.breathUntil, line.breathDur, true)
            }
            if (line.appearBreathAt < Double.POSITIVE_INFINITY) {
                breath.drawLine(
                    line, i, t, line.appearBreathAt, line.appearBreathUntil,
                    NebbiaScene.FIXED_BREATH_SPREAD, false,
                )
            }
            if (t >= line.t - 0.5) drawLine(ink, line, t, params)
        }
        breath.end()
        hits.draw(ctx, motion, t, params.refog, NebbiaScene.FIXED_BEAD_HOLD, rainSize, maskScale)
        drawTrails(motion, now, params)
    }

    private fun drawLine(ink: InkContext, line: NebbiaLaidLine, t: Double, params: NebbiaSceneParams) {
        val refog = params.refog
        val beadHold = NebbiaScene.FIXED_BEAD_HOLD
        val fogAt = line.fogAt
        val yf = NebbiaScene.yieldFactor(line, t)
        val ym = NebbiaScene.yieldMask(line, t)
        // 手指抹除（fade 含 fingers）这一版按起雾处理：默认 tuning 只有 fog，不影响默认画面。
        val v = (1 - smooth(clamp((t - fogAt) / refog))) * ym
        val vb = (1 - smooth(clamp((t - fogAt - beadHold) / (refog * 3)))) * yf
        if (vb > 0.002 || v > 0.002) {
            for (c in line.chars) drawNebbiaChar(ink, c, t, v, vb)
        }
    }

    private fun drawTrails(motion: NebbiaGlassMotion, now: Double, params: NebbiaSceneParams) {
        val k = maskScale
        ctx.setTransform(k.toFloat(), 0f, 0f, k.toFloat(), 0f, 0f)
        for (i in motion.smears.indices.reversed()) {
            val m = motion.smears[i]
            val v = if (m.end == null) 1.0 else 1 - smooth(clamp((now - m.end!! - SMEAR_HOLD) / (params.refog * SMEAR_REFOG)))
            if (v <= 0.002) {
                m.gone = true
                motion.smears.removeAt(i)
                continue
            }
            ctx.moveTo((m.x + m.ax).toFloat(), (m.y + m.ay).toFloat())
            ctx.lineTo((m.x + m.bx).toFloat(), (m.y + m.by).toFloat())
            ctx.stroke((m.w * 0.14).toFloat(), (v * 0.9).toFloat())
        }
        for (i in motion.trails.indices.reversed()) {
            val tr = motion.trails[i]
            val v = if (tr.end == null) 1.0 else 1 - smooth(clamp((now - tr.end!! - params.hold) / params.refog))
            if (v <= 0.002) {
                motion.trails.removeAt(i)
                continue
            }
            if (tr.y1 - tr.y0 < 2 || tr.y0 > height) continue
            ctx.setTransform(k.toFloat(), 0f, 0f, k.toFloat(), 0f, 0f)
            fun wob(y: Double): Double =
                sin(y * 0.07 + tr.seed) * 1.4 + sin(y * 0.021 + tr.seed * 2) * 2.2
            strokeTrail(ctx, tr.x, tr.y0, tr.y1, tr.w * 0.18, v * 0.95, tr.seed) { wob(it - tr.y0) }
            var y = tr.y0 + 10 + (tr.seed % 9)
            while (y < tr.y1 - tr.w * 0.25) {
                motion.put(tr.x + wob(y), y, tr.w * (0.03 + 0.03 * (((y + tr.seed) * 0.37) % 1)), v)
                y += 16 + ((y * 7 + tr.seed * 13) % 13)
            }
        }
        ctx.setTransform(1f, 0f, 0f, 1f, 0f, 0f)
    }

    private companion object {
        const val SMEAR_HOLD = 8.0
        const val SMEAR_REFOG = 2.5
    }
}

private fun clamp(value: Double, minValue: Double = 0.0, maxValue: Double = 1.0): Double =
    max(minValue, min(maxValue, value))

private fun smooth(t: Double): Double = t * t * (3 - 2 * t)
