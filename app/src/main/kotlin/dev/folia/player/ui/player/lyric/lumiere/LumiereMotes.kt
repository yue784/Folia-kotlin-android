package dev.folia.player.ui.player.lyric.lumiere

import dev.folia.domain.lyrics.lumiere.LumiereRng
import dev.folia.domain.lyrics.lumiere.MotesSpec
import dev.folia.domain.lyrics.lumiere.ResolvedBeam
import dev.folia.domain.lyrics.lumiere.Rgb
import dev.folia.domain.lyrics.lumiere.compressLight
import dev.folia.domain.lyrics.lumiere.lightAt
import dev.folia.gl.GlFlexBatch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.cos

/**
 * 浮尘与前景散景。移植自上游 `light/motes.ts`。
 *
 * 位置是 (种子, t) 的闭式函数：基点 + 漂移 × t + 两个正弦叠成的涡动，按画面取模回绕，
 * 不做逐帧积分，所以与播放历史无关。亮度按光场的 CPU 公式取：进了光束才亮，出光束就熄。
 */
class LumiereMotes(
    private val widthPx: Int,
    private val heightPx: Int,
    seed: String,
    spec: MotesSpec,
    private val texture: Int,
) {

    private class Mote(
        val bx: Double,
        val by: Double,
        val depth: Double,
        val size: Double,
        val phaseA: Double,
        val phaseB: Double,
        val freqA: Double,
        val freqB: Double,
        val twinklePhase: Double,
        val twinkleFreq: Double,
    )

    private val aspect = if (heightPx > 0) widthPx.toDouble() / heightPx else 1.0
    private val driftX = spec.driftX
    private val driftY = spec.driftY
    private val swirl = spec.swirl
    private val swirlPeriod = spec.swirlPeriod
    private val twinkleAmount = spec.twinkle
    private val ambient = spec.ambient
    private val gain = spec.gain
    private val margin = 0.08

    private val motes: List<Mote>

    init {
        val rng = LumiereRng(seed)
        val list = ArrayList<Mote>(spec.count)
        repeat(spec.count) {
            val depth = rng.next()
            list += Mote(
                bx = rng.next() * (aspect + margin * 2) - margin,
                by = rng.next() * (1 + margin * 2) - margin,
                depth = depth,
                size = spec.sizeMin + (spec.sizeMax - spec.sizeMin) * depth * depth,
                phaseA = rng.next() * PI * 2,
                phaseB = rng.next() * PI * 2,
                freqA = 0.6 + rng.next() * 0.8,
                freqB = 0.5 + rng.next() * 0.9,
                twinklePhase = rng.next() * PI * 2,
                twinkleFreq = 0.8 + rng.next() * 2.2,
            )
        }
        motes = list
    }

    /** 画进 [batch]（加色混合由调用方先切好）。 */
    fun draw(batch: GlFlexBatch, time: Double, beams: List<ResolvedBeam>, color: Rgb, intensity: Double) {
        if (intensity <= 0.002) return
        val omega = (PI * 2) / max(swirlPeriod, 0.1)
        val h = heightPx.toDouble()
        for (mote in motes) {
            val speed = 0.45 + mote.depth * 0.9
            val swirlAmount = swirl * (0.5 + mote.depth)
            val x = wrap(mote.bx + driftX * speed * time + swirlAmount * sin(time * omega * mote.freqA + mote.phaseA), -margin, aspect + margin)
            val y = wrap(mote.by + driftY * speed * time + swirlAmount * cos(time * omega * mote.freqB + mote.phaseB), -margin, 1 + margin)
            val lit = compressLight(lightAt(beams, x, y)) * gain
            val twinkle = 1 - twinkleAmount + twinkleAmount * (0.5 + 0.5 * sin(time * mote.twinkleFreq * PI * 2 + mote.twinklePhase))
            val alpha = min(1.0, (lit + ambient) * twinkle * intensity)
            if (alpha <= 0.004) continue
            val px = mote.size * h
            batch.quad(
                textureId = texture,
                cx = x * h,
                cy = y * h,
                halfW = px / 2,
                halfH = px / 2,
                r = color.r.toFloat(),
                g = color.g.toFloat(),
                b = color.b.toFloat(),
                a = alpha.toFloat(),
            )
        }
    }

    private fun wrap(value: Double, minValue: Double, maxValue: Double): Double {
        val span = maxValue - minValue
        return minValue + (((value - minValue) % span) + span) % span
    }
}
