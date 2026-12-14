package dev.folia.domain.lyrics.tempera

import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * 镜头级云台（上游 `temperaCamera.ts`）：在镜头起止关键帧之间插值，再叠确定性的呼吸浮动。
 * 它从不跟踪单个字。
 */
object TemperaCamera {

    fun clamp01(value: Double): Double = if (value < 0.0) 0.0 else if (value > 1.0) 1.0 else value

    fun easeInOut(value: Double): Double {
        val t = clamp01(value)
        return if (t < 0.5) 4 * t * t * t else 1 - (-2 * t + 2).pow(3) / 2
    }

    private fun lerp(from: Double, to: Double, amount: Double): Double = from + (to - from) * amount

    /**
     * 求镜头路径在某进度处的帧；progress 在行间空隙里可以略微超过 1，
     * 让镜头继续缓漂而不是冻住。
     */
    fun resolveFrame(shot: TemperaShot, progress: Double): TemperaCameraFrame {
        val clamped = clamp01(progress)
        // 常量速度与缓动各半，镜头中段不会停住。
        val eased = clamped * 0.5 + easeInOut(clamped) * 0.5
        val overshoot = kotlin.math.max(0.0, progress - 1) * 0.35
        val amount = eased + overshoot
        val start = shot.camera
        val end = shot.cameraEnd
        return TemperaCameraFrame(
            x = lerp(start.x, end.x, amount),
            y = lerp(start.y, end.y, amount),
            scale = lerp(start.zoom, end.zoom, amount),
            rotation = lerp(start.rotation, end.rotation, amount),
        )
    }

    const val BREATH_MAX_OFFSET = 0.006
    const val BREATH_MAX_SCALE = 0.002
    const val BREATH_MAX_ROTATION = 0.0015

    /** 确定性的手持呼吸浮动：不可公度的几层正弦叠加，按绝对时间求值。 */
    fun resolveBreath(time: Double, phase: Double = 0.0): TemperaCameraFrame {
        val tau = time * Math.PI * 2
        return TemperaCameraFrame(
            x = (sin(tau * 0.13 + phase) * 0.65 + sin(tau * 0.31 + phase * 1.7) * 0.35) * BREATH_MAX_OFFSET,
            y = (cos(tau * 0.11 + phase * 2.3) * 0.65 + sin(tau * 0.29 + phase * 0.9) * 0.35) * BREATH_MAX_OFFSET,
            scale = sin(tau * 0.09 + phase * 1.3) * BREATH_MAX_SCALE,
            rotation = sin(tau * 0.07 + phase * 2.9) * BREATH_MAX_ROTATION,
        )
    }

    /** 歌词揭开完成后才把呼吸权重爬上来，避免行中突然出现浮动。 */
    fun resolveBreathWeight(time: Double, revealDoneTime: Double, rampDuration: Double = 1.2): Double {
        if (rampDuration <= 0.0) return if (time >= revealDoneTime) 1.0 else 0.0
        return easeInOut(clamp01((time - revealDoneTime) / rampDuration))
    }
}
