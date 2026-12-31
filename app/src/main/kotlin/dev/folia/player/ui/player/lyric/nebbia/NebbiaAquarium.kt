package dev.folia.player.ui.player.lyric.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaSceneParams
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** 一拍：序号、力度、是不是小节第一拍（上游 `nebbiaBeatCursor.ts`）。 */
data class NebbiaBeatHit(val index: Int, val gain: Double, val down: Boolean)

/** 节拍事件（与上游 `BeatFxEvent` 对应；kt 暂无节拍表时为空）。 */
data class NebbiaBeatEvent(val t: Double, val rhythmic: Boolean = true, val impact: Double = 1.0, val downbeat: Boolean = false)

/** 每帧走过的拍（上游 `nebbiaBeatCursor.ts`）。 */
class NebbiaBeatCursor {
    private var events: List<NebbiaBeatEvent>? = null
    private var cursor = 0
    private var lastT = Double.NEGATIVE_INFINITY
    private val hits = ArrayList<NebbiaBeatHit>()

    fun step(events: List<NebbiaBeatEvent>?, t: Double): List<NebbiaBeatHit> {
        hits.clear()
        if (events == null) {
            this.events = null
            return hits
        }
        val jumped = events !== this.events || t < lastT || t - lastT > 0.5
        lastT = t
        if (jumped) {
            this.events = events
            var lo = 0
            var hi = events.size
            while (lo < hi) {
                val m = (lo + hi) ushr 1
                if (events[m].t <= t) lo = m + 1 else hi = m
            }
            cursor = lo
            return hits
        }
        while (cursor < events.size && events[cursor].t <= t) {
            val e = events[cursor]
            if (e.rhythmic) hits.add(NebbiaBeatHit(cursor, max(0.35, e.impact), e.downbeat))
            cursor++
        }
        return hits
    }
}

/** 跟拍的水草弹簧（上游 `nebbiaWeedSway.ts`）。 */
class NebbiaWeedSway {
    private val omega = 2.0 * PI * 2.0
    private val damp = 2.0 * 0.3 * omega
    private val kickV = omega * 1.25
    private val step = 1.0 / 120.0
    private val spacing = 6
    private val history = FloatArray(spacing * 3 + 1)
    private var head = 0
    private var x = 0.0
    private var v = 0.0
    private var side = 1.0
    private var carry = 0.0

    fun kick(amount: Double) {
        side = -side
        v = side * amount * kickV
    }

    fun step(dt: Double, out: FloatArray) {
        carry += min(dt, 0.1)
        while (carry >= step) {
            carry -= step
            v += (-omega * omega * x - damp * v) * step
            x += v * step
            head = (head + 1) % history.size
            history[head] = x.toFloat()
        }
        val n = history.size
        for (k in 0 until 4) out[k] = history[(head - k * spacing + n * 2) % n]
    }
}

private const val MAX_JELLIES = 24
private const val MAX_BURSTS = 12
private const val TOP = -0.35
private const val BOTTOM = 1.35
private const val OWN_WITH_BEATS = 0.4
private const val WEAK_BEAT = 0.6
private const val OWN_EASE = 1.5
private const val BURST_LIFE = 6.0
private const val SPOT_GROW = 0.45
private const val SPOT_ATTACK = 0.06
private const val SPOT_DECAY = 0.25

private fun rand(n: Double): Double {
    val x = sin(n * 91.7 + 47.3) * 43758.5453
    return x - kotlin.math.floor(x)
}

private data class Jelly(
    var xf: Double, var y: Double, val depth: Double, val rate: Double,
    var phase: Double, val rise: Double, val hue: Double,
    var kick: Double = 0.0, var kickFrom: Double = 0.0, var kickAge: Double = 10.0,
    var seed: Double,
)

private fun spawnJelly(i: Int, seed: Double, y: Double): Jelly = Jelly(
    xf = rand(seed * 3.1 + i),
    y = y,
    depth = rand(seed * 5.7 + i * 1.3),
    rate = 1.6 + 0.9 * rand(seed * 2.3 + i),
    phase = rand(seed + i * 7.3) * 2.0 * PI,
    rise = 0.012 + 0.012 * rand(seed * 9.1 + i),
    hue = rand(seed * 4.4 + i * 11.0),
    seed = seed,
)

private fun kickLevel(j: Jelly): Double =
    if (j.kickAge < 0.07) j.kickFrom + (j.kick - j.kickFrom) * j.kickAge / 0.07
    else j.kick * exp(-(j.kickAge - 0.07) / 0.3)

private val VIVID = arrayOf(
    floatArrayOf(1f, 0.35f, 0.72f),
    floatArrayOf(0.35f, 0.8f, 1f),
    floatArrayOf(0.72f, 0.5f, 1f),
    floatArrayOf(1f, 0.72f, 0.35f),
)

/** 水母逐帧运动（上游 `nebbiaJellies.ts`）。 */
private class NebbiaJellies {
    private val list = Array(MAX_JELLIES) { i ->
        spawnJelly(i, (i + 1).toDouble(), TOP + rand(i * 13.7) * (BOTTOM - TOP))
    }
    private var palette = arrayOf(
        floatArrayOf(1f, 0.81f, 0.54f),
        floatArrayOf(0.54f, 0.8f, 1f),
        floatArrayOf(0.8f, 0.54f, 1f),
    )
    private var own = 1.0

    fun setPalette(la: FloatArray, lb: FloatArray, lc: FloatArray) {
        palette = arrayOf(la, lb, lc)
    }

    fun step(
        out: NebbiaAquaUniforms, dt: Double, time: Double, aspect: Double,
        params: NebbiaSceneParams, fired: List<NebbiaBeatHit>, strength: Double,
    ) {
        val count = params.jellies.coerceIn(0, MAX_JELLIES)
        val target = if (strength > 0) OWN_WITH_BEATS else 1.0
        own += Math.signum(target - own) * min(Math.abs(target - own), dt * (1 - OWN_WITH_BEATS) / OWN_EASE)
        for (i in 0 until count) {
            var j = list[i]
            j.phase += dt * j.rate
            val swim = max(0.0, sin(j.phase))
            for (beat in fired) {
                if (strength <= 0) break
                j.kickFrom = kickLevel(j)
                j.kick = max(j.kickFrom, beat.gain * strength * if (beat.down) 1.0 else WEAK_BEAT)
                j.kickAge = 0.0
            }
            j.kickAge += dt
            val kick = kickLevel(j)
            j.y -= dt * (j.rise * (1 + 0.9 * swim * own) + 0.06 * kick)
            if (j.y < TOP) j = spawnJelly(i, j.seed + MAX_JELLIES, BOTTOM).also { list[i] = it }
            val x = (j.xf + 0.02 * sin(time * 0.15 + j.hue * 10)) * (aspect + 0.2) - 0.1
            val o = i * 4
            out.jelly[o] = x.toFloat()
            out.jelly[o + 1] = j.y.toFloat()
            out.jelly[o + 2] = ((0.03 + 0.055 * j.depth) * params.jellySize).toFloat()
            out.jelly[o + 3] = min(1.3, max(swim.pow3() * own, kick)).toFloat()
            val vivid = VIVID[(kotlin.math.floor(j.hue * 4) % 4).toInt()]
            val theme = palette[(kotlin.math.floor((j.hue * 3.7 % 1) * 3).toInt()).coerceIn(0, 2)]
            val shade = 0.45 + 0.55 * j.depth
            for (c in 0 until 3) out.jellyColor[o + c] = ((vivid[c] * 0.65 + theme[c] * 0.35) * shade).toFloat()
            out.jellyColor[o + 3] = j.phase.toFloat()
        }
        out.jellyCount = count
    }
}

private fun Double.pow3(): Double = this * this * this

/** 水族箱每帧 uniform 与跟拍运动（上游 `nebbiaAquarium.ts`）。 */
class NebbiaAquarium {
    private val jellies = NebbiaJellies()
    private val cursor = NebbiaBeatCursor()
    private val weed = NebbiaWeedSway()
    private val out = NebbiaAquaUniforms(
        jelly = FloatArray(MAX_JELLIES * 4),
        jellyColor = FloatArray(MAX_JELLIES * 4),
        jellyCount = 0,
        bubbles = 0.6,
        sway = FloatArray(4),
        bursts = FloatArray(MAX_BURSTS * 4),
        burstCount = 0,
        beatRows = 0.0,
        weedIdle = 1.0,
    )
    private var spotKick = 0.0
    private var spotFrom = 0.0
    private var spotAge = 10.0
    private var nextBurst = 0

    fun setPalette(la: FloatArray, lb: FloatArray, lc: FloatArray) = jellies.setPalette(la, lb, lc)

    /** 聚光灯跟拍放大倍数（上游 `spotScale`）。 */
    fun spotScale(): Double = 1.0 + SPOT_GROW * spotLevel()

    fun step(
        dt: Double, time: Double, aspect: Double, params: NebbiaSceneParams,
        palette: NebbiaPalette, beats: NebbiaAquaBeats? = null,
    ): NebbiaAquaUniforms {
        jellies.setPalette(palette.la, palette.lb, palette.lc)
        val fired = cursor.step(beats?.events, beats?.heard ?: 0.0)
        jellies.step(out, dt, time, aspect, params, fired, beats?.jelly ?: 0.0)
        out.bubbles = params.bubbles
        for (hit in fired) {
            val weedStrength = beats?.weed ?: 0.0
            val bubbleStrength = beats?.bubble ?: 0.0
            if (weedStrength > 0) weed.kick(hit.gain * weedStrength * if (hit.down) 1.0 else 0.7)
            val spotStrength = beats?.spot ?: 0.0
            if (spotStrength > 0) {
                spotFrom = spotLevel()
                spotKick = max(spotFrom, min(1.5, hit.gain * spotStrength * if (hit.down) 1.0 else 0.7))
                spotAge = 0.0
            }
            if (bubbleStrength > 0) {
                val o = nextBurst * 4
                out.bursts[o] = (0.17 + rand(hit.index.toDouble()) * max(0.0, aspect - 0.34)).toFloat()
                out.bursts[o + 1] = time.toFloat()
                out.bursts[o + 2] = min(1.0, hit.gain * bubbleStrength * if (hit.down) 1.0 else 0.75).toFloat()
                out.bursts[o + 3] = (rand(hit.index * 3.3 + 1) * 100).toFloat()
                nextBurst = (nextBurst + 1) % MAX_BURSTS
            }
        }
        out.beatRows = if (beats != null && beats.bubble > 0) 1.0 else 0.0
        spotAge += dt
        weed.step(dt, out.sway)
        val idle = if (beats != null && beats.weed > 0) 0.0 else 1.0
        out.weedIdle += (idle - out.weedIdle) * (1 - exp(-dt / 0.6))
        var n = 0
        for (i in 0 until MAX_BURSTS) {
            val age = time - out.bursts[i * 4 + 1]
            if (out.bursts[i * 4 + 2] > 0 && age >= 0 && age < BURST_LIFE) n = i + 1
            else out.bursts[i * 4 + 2] = 0f
        }
        out.burstCount = n
        return out
    }

    private fun spotLevel(): Double {
        val a = spotAge
        return if (a < SPOT_ATTACK) spotFrom + (spotKick - spotFrom) * a / SPOT_ATTACK
        else spotKick * exp(-(a - SPOT_ATTACK) / SPOT_DECAY)
    }
}

/** 舞潮踏拍的三项强度（上游 `NebbiaAquaBeats`）。 */
data class NebbiaAquaBeats(
    val events: List<NebbiaBeatEvent>? = null,
    val heard: Double = 0.0,
    val jelly: Double = 0.0,
    val weed: Double = 0.0,
    val bubble: Double = 0.0,
    val spot: Double = 0.0,
)
