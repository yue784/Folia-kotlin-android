package dev.folia.domain.lyrics.hanabi

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 上游 `text/animations.ts` 的移植：17 种入场、9 种强调、7 种退场，以及入场 / 退场时间表。
 * 全是纯函数。位移以字号为单位（dx = 1 即挪一个字号），旋转为弧度；幅度统一乘 motion。
 */
object HanabiAnimations {

    const val STAMP_IMPACT = 0.5

    private val ENTER_DURATION = mapOf(
        EnterFx.POP to 0.45, EnterFx.DROP to 0.62, EnterFx.RISE to 0.6, EnterFx.SPIN to 0.62,
        EnterFx.WIPE to 0.42, EnterFx.TYPE to 0.12, EnterFx.SCRAMBLE to 0.75, EnterFx.STRETCH to 0.55,
        EnterFx.ELASTIC to 0.85, EnterFx.SPLIT to 0.5, EnterFx.SPIRAL to 0.85, EnterFx.FLIP to 0.55,
        EnterFx.GLITCH to 0.6, EnterFx.STAMP to 0.5, EnterFx.WAVE to 0.75, EnterFx.ZOOM to 0.6,
        EnterFx.BURST to 0.75,
    )

    /** 字「到位」大致在入场的哪个比例（字底色块在这时出现）。 */
    private val ENTER_ARRIVAL = mapOf(
        EnterFx.POP to 0.0, EnterFx.DROP to 0.4, EnterFx.RISE to 0.3, EnterFx.SPIN to 0.2,
        EnterFx.WIPE to 0.0, EnterFx.TYPE to 0.0, EnterFx.SCRAMBLE to 0.0, EnterFx.STRETCH to 0.1,
        EnterFx.ELASTIC to 0.1, EnterFx.SPLIT to 0.3, EnterFx.SPIRAL to 0.45, EnterFx.FLIP to 0.15,
        EnterFx.GLITCH to 0.0, EnterFx.STAMP to 0.35, EnterFx.WAVE to 0.3, EnterFx.ZOOM to 0.25,
        EnterFx.BURST to 0.3,
    )

    fun enterDuration(fx: EnterFx): Double = ENTER_DURATION[fx] ?: 0.5
    fun enterArrival(fx: EnterFx): Double = ENTER_ARRIVAL[fx] ?: 0.0

    fun clamp01(v: Double) = if (v <= 0) 0.0 else if (v >= 1) 1.0 else v

    private fun easeOutCubic(t: Double) = 1 - (1 - t) * (1 - t) * (1 - t)
    private fun easeInCubic(t: Double) = t * t * t
    private fun easeInQuad(t: Double) = t * t
    private fun easeOutQuad(t: Double) = 1 - (1 - t) * (1 - t)
    private fun easeOutExpo(t: Double) = if (t >= 1) 1.0 else 1 - 2.0.pow(-10 * t)
    private fun easeOutBack(t: Double, s: Double = 1.70158) = 1 + (s + 1) * (t - 1).pow(3) + s * (t - 1).pow(2)
    private fun easeInBack(t: Double, s: Double = 1.70158) = (s + 1) * t * t * t - s * t * t
    fun easeInOutCubic(t: Double) = if (t < 0.5) 4 * t * t * t else 1 - (-2 * t + 2).pow(3) / 2

    private fun dampedCos(q: Double, freq: Double, decay: Double) = exp(-decay * q) * cos(freq * q) * (1 - q)
    private fun dampedSin(q: Double, freq: Double, decay: Double) = exp(-decay * q) * sin(freq * q) * (1 - q)

    /** 整数哈希 → 0..1（乱码、故障逐帧取值用）。 */
    fun hash01(a: Int, b: Int = 0): Double {
        var h = imul(a xor 0x9e3779b9.toInt(), 0x85ebca6b.toInt()) xor
            imul(b + 0x632be5ab.toInt(), 0xc2b2ae35.toInt())
        h = h xor (h ushr 15)
        h = imul(h, 0x2c1b3c6d)
        h = h xor (h ushr 12)
        h = imul(h, 0x297a2d39)
        h = h xor (h ushr 15)
        return (h.toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }

    /** 与 JS `Math.imul` 相同：32 位乘法的低 32 位。 */
    private fun imul(a: Int, b: Int): Int = (a.toLong() * b.toLong()).toInt()

    /** 一个字在这一帧的姿态；复用同一实例，避免每帧分配。 */
    class Pose {
        var dx = 0.0
        var dy = 0.0
        var scaleX = 1.0
        var scaleY = 1.0
        var rotation = 0.0
        var alpha = 1.0
        var skew = 0.0
        /** ≥ 0 时显示乱码字形表里的第几个（取模），-1 = 原字。 */
        var scramble = -1
        /** glitch：红 / 青两层分色错开的距离（字号单位）。 */
        var rgbSplit = 0.0
        /** 模糊近似 0..1（用放大的半透明重影表现）。 */
        var blur = 0.0
        /** split：两半字的分离量 0..1。 */
        var split = 0.0
        /** flip：翻到背面时用强调色着色。 */
        var backside = false
        /** wipe：沿行方向显露的比例 0..1。 */
        var reveal = 1.0

        fun reset(): Pose {
            dx = 0.0; dy = 0.0; scaleX = 1.0; scaleY = 1.0; rotation = 0.0; alpha = 1.0; skew = 0.0
            scramble = -1; rgbSplit = 0.0; blur = 0.0; split = 0.0; backside = false; reveal = 1.0
            return this
        }

        fun copyFrom(other: Pose): Pose {
            dx = other.dx; dy = other.dy; scaleX = other.scaleX; scaleY = other.scaleY
            rotation = other.rotation; alpha = other.alpha; skew = other.skew; scramble = other.scramble
            rgbSplit = other.rgbSplit; blur = other.blur; split = other.split; backside = other.backside
            reveal = other.reveal
            return this
        }

        fun applyMotion(motion: Double): Pose {
            if (motion == 1.0) return this
            dx *= motion
            dy *= motion
            rotation *= motion
            skew *= motion
            rgbSplit *= motion
            scaleX = 1 + (scaleX - 1) * motion
            scaleY = 1 + (scaleY - 1) * motion
            return this
        }
    }

    /** 被唱到时的强调，叠加在入场 / 退场之上。 */
    class Sing {
        var dx = 0.0
        var dy = 0.0
        var scale = 1.0
        var scaleX = 1.0
        var scaleY = 1.0
        var rotation = 0.0
        /** 0..1：字色向闪光色混合（瞬时）。 */
        var flash = 0.0
        /** 0..1：光晕层的强度。 */
        var glow = 0.0
        /** 0..1：字色向强调色混合（唱过后保持）。 */
        var color = 0.0

        fun reset(): Sing {
            dx = 0.0; dy = 0.0; scale = 1.0; scaleX = 1.0; scaleY = 1.0; rotation = 0.0
            flash = 0.0; glow = 0.0; color = 0.0
            return this
        }
    }

    class FxContext(
        val index: Int,
        val count: Int,
        val rand: DoubleArray,
        val toCenterX: Double,
        val toCenterY: Double,
        val dirX: Double,
        val dirY: Double,
        var time: Double,
        val motion: Double,
        val slideDistance: Double,
    )

    /** 入场：p = 这个字的入场进度 0..1；p = 1 时回到静止姿态。 */
    fun enterPose(fx: EnterFx, p: Double, ctx: FxContext, out: Pose): Pose {
        out.reset()
        if (p >= 1) return out
        val q = clamp01(p)
        val r0 = ctx.rand[0]
        val r1 = ctx.rand[1]
        val r2 = ctx.rand[2]
        when (fx) {
            EnterFx.POP -> {
                val s = easeOutBack(q, 2.4)
                out.scaleX = s
                out.scaleY = s
                out.scaleY = s * (1 + 0.14 * dampedSin(q, 14.0, 3.0))
                out.scaleX = s * (1 - 0.1 * dampedSin(q, 14.0, 3.0))
                out.rotation = (r0 - 0.5) * 0.7 * (1 - easeOutCubic(q))
                out.dy = 0.25 * (1 - easeOutCubic(q))
                out.alpha = clamp01(q * 6)
            }
            EnterFx.DROP -> {
                if (q < 0.48) {
                    val f = q / 0.48
                    out.dy = -2.4 * (1 - f * f)
                    out.scaleY = 1 + 0.3 * f
                    out.scaleX = 1 - 0.12 * f
                } else {
                    val f = (q - 0.48) / 0.52
                    out.dy = -0.32 * abs(sin(f * PI * 2)) * exp(-3 * f) * (1 - f)
                    out.scaleY = 1 - 0.3 * dampedCos(f, 16.0, 4.0)
                    out.scaleX = 1 + 0.22 * dampedCos(f, 16.0, 4.0)
                }
                out.alpha = clamp01(q * 7)
            }
            EnterFx.RISE -> {
                val f = clamp01(q / 0.58)
                val e = easeOutCubic(f)
                out.dy = 1.7 * (1 - e)
                if (q < 0.58) {
                    out.scaleY = 1 + 0.55 * (1 - e)
                    out.scaleX = 1 - 0.28 * (1 - e)
                } else {
                    val g = (q - 0.58) / 0.42
                    out.scaleY = 1 - 0.2 * dampedSin(g, 11.0, 2.5)
                    out.scaleX = 1 + 0.16 * dampedSin(g, 11.0, 2.5)
                    out.dy += 0.08 * dampedSin(g, 11.0, 2.5)
                }
                out.alpha = clamp01(q * 4)
            }
            EnterFx.SPIN -> {
                val e = easeOutBack(q, 1.9)
                out.rotation = -2.6 * (1 - e) * (if (r0 < 0.5) 1 else -1)
                out.scaleX = 0.15 + 0.85 * e
                out.scaleY = out.scaleX
                out.dx = -0.7 * (1 - easeOutCubic(q)) * ctx.dirX
                out.dy = -0.7 * (1 - easeOutCubic(q)) * ctx.dirY - 0.3 * sin(PI * q) * (1 - q)
                out.alpha = clamp01(q * 4)
            }
            EnterFx.WIPE -> {
                val e = easeOutCubic(q)
                out.reveal = easeOutCubic(clamp01(q / 0.8))
                out.dx = -0.35 * (1 - e) * ctx.dirX
                out.dy = -0.35 * (1 - e) * ctx.dirY
                out.skew = -0.3 * (1 - e)
                out.alpha = clamp01(q * 8)
            }
            EnterFx.TYPE -> {
                out.alpha = if (q > 0) 1.0 else 0.0
                val s = 1 + 0.3 * (1 - clamp01(q / 0.6)).pow(2)
                out.scaleX = s
                out.scaleY = s
            }
            EnterFx.SCRAMBLE -> {
                out.alpha = clamp01(q * 8)
                if (q < 0.72) {
                    val frame = floor(ctx.time * 22).toInt()
                    out.scramble = floor(hash01(frame, floor(r0 * 1e6).toInt()) * 1e6).toInt()
                    out.dy = (hash01(frame + 7, floor(r1 * 1e6).toInt()) - 0.5) * 0.12
                    out.alpha *= 0.75 + 0.25 * hash01(frame + 13, 1)
                } else {
                    val s = 1 + 0.16 * (1 - (q - 0.72) / 0.28).pow(2)
                    out.scaleX = s
                    out.scaleY = s
                }
            }
            EnterFx.STRETCH -> {
                val k = (1 - q).pow(3)
                out.scaleX = 1 + 2 * k - 0.16 * dampedSin(q, 13.0, 3.0)
                out.scaleY = 1 - 0.72 * k + 0.12 * dampedSin(q, 13.0, 3.0)
                out.dx = -1.4 * k * ctx.dirX
                out.dy = -1.4 * k * ctx.dirY
                out.alpha = clamp01(q * 5)
            }
            EnterFx.ELASTIC -> {
                val angle = r0 * PI * 2
                val spring = exp(-4.2 * q) * cos(q * PI * 4.5) * (1 - q)
                out.dx = cos(angle) * 1.6 * spring
                out.dy = sin(angle) * 1.6 * spring
                out.rotation = (r1 - 0.5) * 0.8 * spring
                out.scaleX = 1 + 0.18 * abs(spring)
                out.scaleY = 1 - 0.12 * abs(spring)
                out.alpha = clamp01(q * 5)
            }
            EnterFx.SPLIT -> {
                out.split = 1 - easeOutExpo(clamp01(q / 0.8))
                if (q > 0.8) {
                    val g = (q - 0.8) / 0.2
                    out.scaleX = 1 + 0.1 * dampedSin(g, 10.0, 2.0)
                    out.scaleY = 1 - 0.08 * dampedSin(g, 10.0, 2.0)
                }
                out.alpha = clamp01(q * 5)
            }
            EnterFx.SPIRAL -> {
                val e = easeOutCubic(q)
                val radius = 3.4 * (1 - e)
                val angle = r0 * PI * 2 + PI * 2.5 * (1 - e)
                out.dx = cos(angle) * radius
                out.dy = sin(angle) * radius * 0.8
                out.rotation = -PI * 2 * (1 - e) * (if (r1 < 0.5) 1 else -1)
                val s = 0.25 + 0.75 * easeOutBack(q, 1.5)
                out.scaleX = s
                out.scaleY = s
                out.alpha = clamp01(q * 3)
            }
            EnterFx.FLIP -> {
                val phi = PI * 2.5 * (1 - easeOutCubic(q))
                out.scaleX = cos(phi)
                out.backside = out.scaleX < 0
                out.scaleY = 1 + 0.08 * sin(phi)
                out.dy = -0.3 * sin(PI * q) * (1 - q)
                out.alpha = clamp01(q * 6)
            }
            EnterFx.GLITCH -> {
                if (q < 0.8) {
                    val frame = floor(ctx.time * 24).toInt()
                    val seed = floor(r0 * 1e6).toInt()
                    val intensity = 1 - q / 0.8
                    val h1 = hash01(frame, seed)
                    val h2 = hash01(frame, seed + 1)
                    val h3 = hash01(frame, seed + 2)
                    val h4 = hash01(frame, seed + 3)
                    out.dx = if (h2 > 0.35) (h1 - 0.5) * 0.9 * intensity else 0.0
                    out.rgbSplit = (0.05 + 0.13 * h3) * intensity
                    out.skew = if (h4 > 0.7) (h1 - 0.5) * 0.9 * intensity else 0.0
                    out.scaleX = if (h2 > 0.82) 1 + 0.4 * intensity else 1.0
                    out.alpha = clamp01(q * 10) * (if (hash01(frame, seed + 4) > 0.18) 1.0 else 0.25)
                }
            }
            EnterFx.STAMP -> {
                if (q < STAMP_IMPACT) {
                    val f = q / STAMP_IMPACT
                    val s = 2.6 - 1.6 * easeInQuad(f)
                    out.scaleX = s
                    out.scaleY = s
                    out.rotation = (r0 - 0.5) * 0.35 * (1 - f)
                    out.alpha = clamp01(f * 2.2)
                } else {
                    val f = (q - STAMP_IMPACT) / (1 - STAMP_IMPACT)
                    out.scaleX = 1 + 0.22 * dampedCos(f, 17.0, 4.0)
                    out.scaleY = 1 - 0.22 * dampedCos(f, 17.0, 4.0)
                }
            }
            EnterFx.WAVE -> {
                val k = (1 - q).pow(1.5)
                out.dy = 1.1 * k * cos(q * PI * 3)
                out.rotation = 0.4 * k * sin(q * PI * 3)
                out.scaleY = 1 + 0.18 * k * sin(q * PI * 3 + 0.6)
                out.alpha = clamp01(q * 4)
            }
            EnterFx.ZOOM -> {
                val e = easeOutExpo(q)
                val k = 1.8 * (1 - e)
                val s = 1 + k * 1.5
                out.scaleX = s
                out.scaleY = s
                out.dx = -ctx.toCenterX * k
                out.dy = -ctx.toCenterY * k
                out.blur = (1 - q).pow(1.4)
                out.alpha = clamp01(q * 3.5)
            }
            EnterFx.BURST -> {
                val e = easeOutBack(q, 1.8)
                out.dx = ctx.toCenterX * (1 - e)
                out.dy = ctx.toCenterY * (1 - e)
                val s = 0.2 + 0.8 * easeOutBack(clamp01(q * 1.3), 1.6)
                out.scaleX = s
                out.scaleY = s
                out.rotation = (r2 - 0.5) * 4 * (1 - easeOutCubic(q))
                out.alpha = clamp01(q * 6)
            }
        }
        return out.applyMotion(ctx.motion)
    }

    /** 退场：p = 这个字的退场进度 0..1；p = 1 时 alpha 一定为 0。 */
    fun exitPose(fx: ExitFx, p: Double, ctx: FxContext, out: Pose): Pose {
        out.reset()
        if (p <= 0) return out
        val q = clamp01(p)
        val r0 = ctx.rand[0]
        val r1 = ctx.rand[1]
        val r2 = ctx.rand[2]
        when (fx) {
            ExitFx.ASCEND -> {
                val e = easeInCubic(q)
                val dip = if (q < 0.22) sin((q / 0.22) * PI) * 0.12 else 0.0
                out.dy = dip - 2.8 * e
                out.dx = (r0 - 0.5) * 0.7 * e
                out.rotation = (r1 - 0.5) * 0.5 * e
                out.scaleY = 1 + 0.45 * e
                out.scaleX = 1 - 0.22 * e
                out.alpha = 1 - easeInQuad(q)
            }
            ExitFx.SCATTER -> {
                var ox = -ctx.toCenterX + (r0 - 0.5) * 2
                var oy = -ctx.toCenterY + (r1 - 0.5) * 2
                val len = sqrt(ox * ox + oy * oy).takeIf { it > 0 } ?: 1.0
                ox /= len
                oy /= len
                val e = easeOutCubic(q)
                val dist = 2.4 + r2 * 1.8
                out.dx = ox * dist * e
                out.dy = oy * dist * e
                out.rotation = (r1 - 0.5) * 3.2 * e
                val s = 1 - 0.65 * e
                out.scaleX = s
                out.scaleY = s
                out.alpha = 1 - q.pow(1.6)
            }
            ExitFx.SHRINK -> {
                val s = if (q < 0.2) 1 + 0.16 * sin((q / 0.2) * PI / 2) else 1.16 * (1 - easeInBack((q - 0.2) / 0.8, 1.4))
                val c = maxOf(0.0, s)
                out.scaleX = c
                out.scaleY = c
                out.rotation = (r0 - 0.5) * 0.9 * q
                out.alpha = if (q > 0.8) (1 - q) / 0.2 else 1.0
            }
            ExitFx.SLIDE -> {
                val e = easeInBack(q, 1.6)
                val dist = ctx.slideDistance
                out.dx = ctx.dirX * dist * e
                out.dy = ctx.dirY * dist * e
                out.scaleX = 1 + 0.45 * easeInQuad(q) * abs(ctx.dirX)
                out.scaleY = 1 + 0.45 * easeInQuad(q) * abs(ctx.dirY)
                out.skew = -0.45 * easeInQuad(q) * (if (ctx.dirX >= 0) 1 else -1)
                out.alpha = 1 - clamp01((q - 0.45) / 0.55).pow(1.5)
            }
            ExitFx.DISSOLVE -> {
                val frame = floor(ctx.time * 20).toInt()
                val flicker = hash01(frame, floor(r0 * 1e6).toInt())
                out.alpha = (1 - q).pow(1.3) * (1 - 0.45 * q * flicker)
                val s = 1 + 0.14 * easeOutQuad(q)
                out.scaleX = s
                out.scaleY = s
                out.dy = -0.35 * easeOutQuad(q)
                out.blur = q
            }
            ExitFx.FALL -> {
                val e = easeInQuad(q)
                out.dy = 3 * e
                out.dx = 0.28 * sin(q * PI * 2 + r0 * 6) * q
                out.rotation = (r1 - 0.5) * 1.2 * e
                out.scaleY = 1 + 0.4 * e
                out.scaleX = 1 - 0.25 * e
                out.alpha = 1 - q.pow(1.6)
            }
            ExitFx.BLINK -> {
                val on = q < 0.14 || (q >= 0.24 && q < 0.4) || (q >= 0.5 && q < 0.6) ||
                    (q >= 0.7 && q < 0.76) || (q >= 0.82 && q < 0.85)
                out.alpha = if (on && q < 1) 1.0 else 0.0
                val s = 1 + (if (on) 0.05 * q else 0.0)
                out.scaleX = s
                out.scaleY = s
            }
        }
        if (q >= 1) out.alpha = 0.0
        return out.applyMotion(ctx.motion)
    }

    /** 强调：u = 被唱到后过了多少秒（< 0 为还没唱到），duration = 这个字被唱的时长。 */
    fun singPose(fx: SingFx, u: Double, duration: Double, rand: Double, motion: Double, out: Sing): Sing {
        out.reset()
        if (u < 0 || fx == SingFx.NONE) return out
        val hold = maxOf(duration, 0.12)
        val envelope = clamp01(u / 0.08) * (1 - clamp01((u - hold) / 0.35))
        when (fx) {
            SingFx.BOUNCE -> {
                val t = 0.3
                if (u < t) out.dy = -0.26 * sin((u / t) * PI)
                else if (u < t + 0.16) out.dy = -0.06 * sin(((u - t) / 0.16) * PI)
                val land = u - t
                if (land >= 0 && land < 0.3) {
                    val f = land / 0.3
                    out.scaleY = 1 - 0.14 * dampedCos(f, 14.0, 3.0)
                    out.scaleX = 1 + 0.1 * dampedCos(f, 14.0, 3.0)
                } else if (u < t) {
                    out.scaleY = 1 + 0.08 * sin((u / t) * PI)
                }
            }
            SingFx.FLASH -> {
                out.flash = exp(-u / 0.16)
                out.scale = 1 + 0.2 * exp(-u / 0.1) * clamp01(u / 0.03)
            }
            SingFx.SWELL -> {
                out.scale = 1 + 0.24 * easeOutBack(clamp01(u / 0.18), 2.0) * (1 - clamp01((u - hold) / 0.35))
            }
            SingFx.SHAKE -> {
                val decay = exp(-maxOf(0.0, u - hold) / 0.08)
                val k = clamp01(u / 0.04) * decay * (if (u < hold + 0.4) 1.0 else 0.0)
                out.dx = 0.06 * sin(u * 61 + rand * 9) * k
                out.dy = 0.04 * sin(u * 47 + rand * 5) * k
                out.rotation = 0.08 * sin(u * 53 + rand * 7) * k
            }
            SingFx.JUMP -> {
                val t = 0.42
                if (u < t) {
                    val f = u / t
                    out.dy = -0.5 * sin(f * PI)
                    out.rotation = (if (rand < 0.5) 1.0 else -1.0) * 0.22 * sin(f * PI * 2) * (1 - f)
                    out.scaleY = 1 + 0.2 * sin(f * PI) * (1 - f)
                    out.scaleX = 1 - 0.12 * sin(f * PI) * (1 - f)
                } else if (u < t + 0.35) {
                    val f = (u - t) / 0.35
                    out.scaleY = 1 - 0.2 * dampedCos(f, 13.0, 3.0)
                    out.scaleX = 1 + 0.16 * dampedCos(f, 13.0, 3.0)
                }
            }
            SingFx.GLOW -> {
                out.glow = envelope
                out.flash = 0.35 * envelope
                out.scale = 1 + 0.07 * envelope
            }
            SingFx.UNDERLINE -> {
                out.dy = -0.05 * envelope
            }
            SingFx.COLOR -> {
                out.color = clamp01(u / 0.1)
                out.scale = 1 + 0.14 * exp(-u / 0.12) * clamp01(u / 0.03)
            }
            SingFx.NONE -> Unit
        }
        if (motion != 1.0) {
            out.dx *= motion
            out.dy *= motion
            out.rotation *= motion
            out.scale = 1 + (out.scale - 1) * motion
            out.scaleX = 1 + (out.scaleX - 1) * motion
            out.scaleY = 1 + (out.scaleY - 1) * motion
        }
        return out
    }

    /** 叠加：enter ∘ exit（位移相加、缩放相乘、透明度相乘，特殊字段取非静止的一方）。 */
    fun combine(a: Pose, b: Pose, out: Pose): Pose {
        out.dx = a.dx + b.dx
        out.dy = a.dy + b.dy
        out.scaleX = a.scaleX * b.scaleX
        out.scaleY = a.scaleY * b.scaleY
        out.rotation = a.rotation + b.rotation
        out.alpha = a.alpha * b.alpha
        out.skew = a.skew + b.skew
        out.scramble = if (a.scramble >= 0) a.scramble else b.scramble
        out.rgbSplit = a.rgbSplit + b.rgbSplit
        out.blur = maxOf(a.blur, b.blur)
        out.split = maxOf(a.split, b.split)
        out.backside = a.backside || b.backside
        out.reveal = minOf(a.reveal, b.reveal)
        return out
    }

    // ─── 时间表 ────────────────────────────────────────────────────────

    class EnterSchedule(val start: DoubleArray, val duration: Double, val landed: DoubleArray)

    /** 入场的先后次序：阅读顺序；scramble / glitch 打乱；zoom / burst 从中间往两边。 */
    fun enterOrder(fx: EnterFx, count: Int, rng: () -> Double): IntArray {
        val order = IntArray(count) { it }
        if (fx == EnterFx.SCRAMBLE || fx == EnterFx.GLITCH) {
            for (i in count - 1 downTo 1) {
                val j = floor(rng() * (i + 1)).toInt()
                val tmp = order[i]
                order[i] = order[j]
                order[j] = tmp
            }
            val rank = IntArray(count)
            order.forEachIndexed { k, glyph -> rank[glyph] = k }
            return rank
        }
        if (fx == EnterFx.ZOOM || fx == EnterFx.BURST) {
            val mid = (count - 1) / 2.0
            return IntArray(count) { index -> Math.round(abs(index - mid) * 2).toInt() / 2 }
        }
        return order
    }

    /** burst 几乎同时炸开，stamp 一个一个砸得慢一点。 */
    private fun staggerFactor(fx: EnterFx): Double = when (fx) {
        EnterFx.BURST -> 0.35
        EnterFx.ZOOM -> 0.6
        EnterFx.STAMP -> 1.35
        EnterFx.TYPE -> 1.0
        else -> 1.0
    }

    /**
     * 入场时间表。ranks[i] = 第 i 个字的出场名次（空白字为 -1，名次可以并列）。
     * 最后一个字入场完成不晚于 deadline：先压缩 stagger，还不够再压缩单字时长（不短于 0.1 秒）。
     */
    fun scheduleEnter(fx: EnterFx, ranks: IntArray, enterAt: Double, stagger: Double, deadline: Double): EnterSchedule {
        val maxRank = ranks.maxOrNull()?.coerceAtLeast(0) ?: 0
        var step = maxOf(0.0, stagger) * staggerFactor(fx)
        var duration = enterDuration(fx)
        val available = deadline - enterAt
        if (step * maxRank + duration > available) {
            step = if (maxRank > 0) maxOf(0.0, minOf(step, (available - duration) / maxRank)) else 0.0
            if (step * maxRank + duration > available) {
                val ratio = maxOf(0.0, available) / (step * maxRank + duration)
                step *= ratio
                duration = maxOf(0.1, duration * ratio)
                if (step * maxRank + duration > available) {
                    step = if (maxRank > 0) maxOf(0.0, (available - duration) / maxRank) else 0.0
                }
            }
        }
        val start = DoubleArray(ranks.size) { i -> if (ranks[i] < 0) Double.NaN else enterAt + ranks[i] * step }
        val landed = DoubleArray(start.size) { i -> start[i] + duration }
        return EnterSchedule(start, duration, landed)
    }

    class ExitSchedule(val start: DoubleArray, val end: DoubleArray)

    /** 退场时间表：逐字错开，全部在 exitAt + exitDuration 前走完。 */
    fun scheduleExit(ranks: IntArray, exitAt: Double, exitDuration: Double): ExitSchedule {
        val maxRank = ranks.maxOrNull()?.coerceAtLeast(0) ?: 0
        val total = maxOf(0.001, exitDuration)
        val step = if (maxRank > 0) minOf(0.05, (total * 0.4) / maxRank) else 0.0
        val each = total - step * maxRank
        val start = DoubleArray(ranks.size) { i -> if (ranks[i] < 0) Double.NaN else exitAt + ranks[i] * step }
        val end = DoubleArray(start.size) { i -> start[i] + each }
        return ExitSchedule(start, end)
    }

    /** stamp 落定时整组的震动（像素）。 */
    fun stampShake(time: Double, impacts: DoubleArray, amplitude: Double): DoubleArray {
        var x = 0.0
        var y = 0.0
        for (i in impacts.indices) {
            val tau = time - impacts[i]
            if (tau < 0 || tau > 0.45) continue
            val k = amplitude * exp(-tau / 0.085)
            x += k * sin(tau * 96 + i * 1.7)
            y += k * 0.8 * sin(tau * 77 + i * 2.3 + 1)
        }
        return doubleArrayOf(x, y)
    }

    /** atan2 包装：只在给色块 / 色带算行方向时用。 */
    fun angleOf(sinSum: Double, cosSum: Double): Double = atan2(sinSum, cosSum)
}
