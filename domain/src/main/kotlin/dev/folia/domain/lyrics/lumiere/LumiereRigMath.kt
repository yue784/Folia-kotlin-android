package dev.folia.domain.lyrics.lumiere

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tan

/**
 * 上游 `src/components/visualizer/lumiere/light/rig.ts` 的 Kotlin 移植：光束的解析与强度的 CPU 算法。
 *
 * 着色器（`LumiereLightField`）与这里用同一个公式：字与浮尘的亮度按 CPU 这一份算，光场按 GLSL 那一份画，
 * 两边一致，光柱扫到哪里，哪里的字就亮。改一边要改另一边。
 */

/** 光场一次最多画几束光（uniform 数组的长度）。 */
const val LUMIERE_MAX_BEAMS = 6

/** 低频把光束抬亮的上限（低频打满时亮 15%）。 */
const val LUMIERE_AUDIO_GAIN = 0.15

/** 解析到某一时刻、换算到高度单位的光束。 */
class ResolvedBeam(
    val ox: Double,
    val oy: Double,
    val dx: Double,
    val dy: Double,
    val halfWidth: Double,
    val tanSpread: Double,
    val softness: Double,
    val length: Double,
    val intensity: Double,
    val streaks: Double,
    val streakFreq: Double,
    val streakPhase: Double,
    val core: Double,
    val r: Double,
    val g: Double,
    val b: Double,
    /** 窗影：图样编号（0 = 没有）、密度、透光比例、滚动相位。 */
    val goboPattern: Int,
    val goboFreq: Double,
    val goboDuty: Double,
    val goboPhase: Double,
    /** 色散程度。 */
    val spectrum: Double,
    /** 射程（高度单位），0 = 一直延伸。 */
    val reach: Double,
)

/** 驱动一束光的整体参数。 */
class LightDrive(
    /** 0..1，整体亮度倍率（光位的进场 / 退场、调参的光强都乘在这里）。 */
    val intensity: Double,
    /** 音频低频 0..1（已乘过调参的音频响应），推光束亮度。 */
    val bass: Double,
    /** 光色（0..1）。 */
    val color: Rgb,
    /** 镜头开始后的秒数（光束的 reveal 按它算）；不给视为早已开始。 */
    val local: Double? = null,
)

/** 低频 → 光束亮度倍率：取 1.5 次方，弱的起伏几乎不动，只有重拍才抬起来。 */
fun audioLift(bass: Double): Double = 1.0 + LUMIERE_AUDIO_GAIN * max(0.0, bass).pow(1.5)

private fun Double.pow(exponent: Double): Double = Math.pow(this, exponent)

private fun oscillate(osc: Oscillation?, time: Double): Double =
    if (osc == null) 0.0 else osc.amplitude * sin((time / max(osc.period, 0.001) + osc.phase) * kotlin.math.PI * 2.0)

fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
    val t = min(1.0, max(0.0, (x - edge0) / (edge1 - edge0)))
    return t * t * (3.0 - 2.0 * t)
}

/** 把光位的声明解析成某一时刻的光束数组（最多 [LUMIERE_MAX_BEAMS] 束）。 */
fun resolveBeams(rig: LightRig, time: Double, aspect: Double, drive: LightDrive): List<ResolvedBeam> =
    rig.beams.take(LUMIERE_MAX_BEAMS).map { beam ->
        val angle = beam.angle + oscillate(beam.sway, time)
        val pulse = 1.0 + oscillate(beam.pulse, time)
        val tint = beam.tint ?: Rgb.WHITE
        val reveal = if (beam.reveal != null && drive.local != null) {
            0.06 + 0.94 * smoothstep(0.0, 1.0, drive.local / beam.reveal)
        } else {
            1.0
        }
        ResolvedBeam(
            ox = beam.x * aspect,
            oy = beam.y,
            dx = cos(angle),
            dy = sin(angle),
            halfWidth = beam.width / 2.0,
            tanSpread = tan(beam.spread),
            softness = beam.softness,
            length = beam.length * reveal,
            intensity = beam.intensity * pulse * drive.intensity * audioLift(drive.bass),
            streaks = beam.streaks,
            streakFreq = beam.streakFreq,
            streakPhase = time * beam.streakSpeed,
            core = beam.core,
            r = tint.r * drive.color.r,
            g = tint.g * drive.color.g,
            b = tint.b * drive.color.b,
            goboPattern = beam.gobo?.pattern?.id ?: 0,
            goboFreq = beam.gobo?.frequency ?: 0.0,
            goboDuty = beam.gobo?.duty ?: 1.0,
            goboPhase = (beam.gobo?.drift ?: 0.0) * time,
            spectrum = beam.spectrum ?: 0.0,
            reach = beam.reach ?: 0.0,
        )
    }

// ─── 与 GLSL 一致的噪声（Dave Hoskins 的 hash11，不用 sin，单精度下两边差得不多） ───────

private fun fract(value: Double): Double = value - floor(value)

fun hash11(input: Double): Double {
    var p = fract(input * 0.1031)
    p *= p + 33.33
    p *= p + p
    return fract(p)
}

fun valueNoise1(x: Double): Double {
    val i = floor(x)
    val f = x - i
    val u = f * f * (3.0 - 2.0 * f)
    return hash11(i) * (1.0 - u) + hash11(i + 1.0) * u
}

/** GLSL 的 hash12（Dave Hoskins）。 */
fun hash12(x: Double, y: Double): Double {
    var a = fract(x * 0.1031)
    var b = fract(y * 0.1031)
    var c = fract(x * 0.1031)
    val d = a * (b + 33.33) + b * (c + 33.33) + c * (a + 33.33)
    a += d
    b += d
    c += d
    return fract((a + b) * c)
}

fun valueNoise2(x: Double, y: Double): Double {
    val ix = floor(x)
    val iy = floor(y)
    val fx = x - ix
    val fy = y - iy
    val ux = fx * fx * (3.0 - 2.0 * fx)
    val uy = fy * fy * (3.0 - 2.0 * fy)
    val a = hash12(ix, iy)
    val b = hash12(ix + 1.0, iy)
    val c = hash12(ix, iy + 1.0)
    val d = hash12(ix + 1.0, iy + 1.0)
    return (a * (1.0 - ux) + b * ux) * (1.0 - uy) + (c * (1.0 - ux) + d * ux) * uy
}

/** 透光条：fract(x) 落在 [0, duty) 里为 1，边缘柔化。 */
private fun band(x: Double, duty: Double): Double {
    val f = fract(x)
    return 1.0 - smoothstep(duty - 0.06, duty + 0.06, f) + smoothstep(1.0 - 0.06, 1.0, f)
}

/** 窗影的影子里仍透过的散射光（全黑的条纹像条形码）。 */
const val LUMIERE_GOBO_LEAK = 0.12

private fun goboPattern(pattern: Int, frequency: Double, duty: Double, phase: Double, u: Double, v: Double): Double = when (pattern) {
    1 -> min(1.0, band(u * frequency * 0.5 + phase, duty))
    2 -> smoothstep(duty * 0.5, duty * 0.5 + 0.08, abs(u))
    3 -> min(1.0, band(u * frequency * 0.5 + v * frequency * 0.8 + phase, duty)) *
        min(1.0, band(u * frequency * 0.5 - v * frequency * 0.8 - phase, duty))
    4 -> smoothstep(duty - 0.12, duty + 0.12, valueNoise2(u * frequency, v * frequency * 0.6 + phase))
    else -> 1.0
}

/** 窗影图样在截面坐标 (u, v) 上的透光率（GLSL 里的 goboMask 与此相同）。 */
fun goboMask(pattern: Int, frequency: Double, duty: Double, phase: Double, u: Double, v: Double): Double =
    if (pattern > 0) LUMIERE_GOBO_LEAK + (1.0 - LUMIERE_GOBO_LEAK) * goboPattern(pattern, frequency, duty, phase, u, v) else 1.0

/** 一束光在点 (x, y)（高度单位）处的强度（不含烟雾与颜色）。GLSL 里的 beamMask 与此相同。 */
fun beamMask(beam: ResolvedBeam, x: Double, y: Double): Double {
    val px = x - beam.ox
    val py = y - beam.oy
    val along = px * beam.dx + py * beam.dy
    if (along <= 0.0) return 0.0
    val signedPerp = px * -beam.dy + py * beam.dx
    val perp = abs(signedPerp)
    // 取绝对值：会聚的光束过了焦点再散开。
    val half = abs(beam.halfWidth + along * beam.tanSpread) + 1e-4
    val s = perp / half
    val edge = smoothstep(1.0, 1.0 - max(beam.softness, 0.02), s)
    if (edge <= 0.0) return 0.0
    val signed = s * sign(signedPerp)
    val streak = 1.0 - beam.streaks + beam.streaks * valueNoise1(signed * beam.streakFreq + beam.streakPhase)
    val core = 1.0 - beam.core + beam.core * (1.0 - s * s)
    val falloff = exp(-along / max(beam.length, 0.001))
    val gobo = if (beam.goboPattern > 0) {
        goboMask(beam.goboPattern, beam.goboFreq, beam.goboDuty, beam.goboPhase, signed, along)
    } else {
        1.0
    }
    // 射程末端的收尾随光束宽度变长：宽光束一刀切会变成方头。
    val reach = if (beam.reach > 0.0) 1.0 - smoothstep(beam.reach - max(0.04, half * 2.5), beam.reach, along) else 1.0
    // 从光源处平滑渐起：光源背后没有光，光源处的光束又有宽度，不渐起就会在光源处留一条硬直边。
    val start = smoothstep(0.0, abs(beam.halfWidth) * 2.0 + 0.01, along)
    return edge * streak * core * falloff * gobo * reach * start * beam.intensity
}

/** 所有光束在 (x, y) 处的总强度（高度单位坐标）。 */
fun lightAt(beams: List<ResolvedBeam>, x: Double, y: Double): Double {
    var sum = 0.0
    for (beam in beams) sum += beamMask(beam, x, y)
    return sum
}

/** 与着色器相同的柔和压缩（着色器按最大通道压，这里只有标量强度），避免交叠处爆白。 */
fun compressLight(value: Double): Double = 1.0 - exp(-value)

// ─── 两套光位之间的交叉渐变 ─────────────────────────────────────────────

private fun lerp(a: Double, b: Double, k: Double) = a + (b - a) * k

private fun fadeCaustic(caustic: CausticSpec?, k: Double): CausticSpec? = caustic?.copy(
    inBeam = caustic.inBeam * k,
    floor = caustic.floor?.copy(strength = caustic.floor.strength * k),
)

/**
 * 两套光位之间的烟雾与眩光（光束另算：两套都进光场，按强度交叉渐变）。
 * 移植自上游 `scene.ts` 的 `blendRig`：光源位置走自己的缓动曲线（glareK），
 * 焦散与干涉前半段是旧的（渐弱）、后半段是新的（渐强）。
 */
fun blendLumiereRig(from: LightRig, to: LightRig, k: Double, glareK: Double): LightRig = LightRig(
    beams = emptyList(),
    fog = FogSpec(
        density = lerp(from.fog.density, to.fog.density, k),
        tyndallBase = lerp(from.fog.tyndallBase, to.fog.tyndallBase, k),
        scale = lerp(from.fog.scale, to.fog.scale, k),
        driftX = lerp(from.fog.driftX, to.fog.driftX, k),
        driftY = lerp(from.fog.driftY, to.fog.driftY, k),
        warp = lerp(from.fog.warp, to.fog.warp, k),
        ambient = lerp(from.fog.ambient, to.fog.ambient, k),
    ),
    glare = when {
        from.glare != null && to.glare != null -> GlareSpec(
            x = lerp(from.glare.x, to.glare.x, glareK),
            y = lerp(from.glare.y, to.glare.y, glareK),
            radius = lerp(from.glare.radius, to.glare.radius, glareK),
            intensity = lerp(from.glare.intensity, to.glare.intensity, glareK),
            streak = lerp(from.glare.streak, to.glare.streak, glareK),
        )
        k < 0.5 -> from.glare?.copy(intensity = from.glare.intensity * (1 - k * 2))
        else -> to.glare?.copy(intensity = to.glare.intensity * (k * 2 - 1))
    },
    caustic = fadeCaustic(if (k < 0.5) from.caustic else to.caustic, if (k < 0.5) 1 - k * 2 else k * 2 - 1),
    wave = if (k < 0.5) {
        from.wave?.copy(strength = from.wave.strength * (1 - k * 2))
    } else {
        to.wave?.copy(strength = to.wave.strength * (k * 2 - 1))
    },
)
