package dev.folia.domain.lyrics.tempera

import kotlin.math.pow
import kotlin.math.sign

/**
 * 凝彩的缓动原语（上游 `temperaMotionEasing.ts`）。
 *
 * 拆成独立文件，让入场样式与逐字求解器共用而不互相依赖。
 */
object TemperaEasing {

    fun clamp01(value: Double): Double = if (value < 0.0) 0.0 else if (value > 1.0) 1.0 else value

    private fun cubicCoordinate(point1: Double, point2: Double, time: Double): Double {
        val inverse = 1 - time
        return 3 * inverse * inverse * time * point1 +
            3 * inverse * time * time * point2 +
            time * time * time
    }

    /** CSS 风格 cubic-bezier：先 12 次二分解 x 曲线，再采样 y。 */
    fun resolveCubicBezier(
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        value: Double,
    ): Double {
        val target = clamp01(value)
        if (target == 0.0 || target == 1.0) return target
        var low = 0.0
        var high = 1.0
        var parameter = target
        repeat(12) {
            val x = cubicCoordinate(x1, x2, parameter)
            if (x < target) low = parameter else high = parameter
            parameter = (low + high) / 2
        }
        return cubicCoordinate(y1, y2, parameter)
    }

    /** 长而柔的减速：起步果断，尾巴长拖。 */
    fun easyEnter(value: Double): Double = resolveCubicBezier(0.22, 1.0, 0.36, 1.0, value)

    fun easeInOut(value: Double): Double = resolveCubicBezier(0.62, 0.0, 0.32, 1.0, value)

    /** 收尾带一点过冲缩放（c = 1.42）。 */
    fun easeSoftBack(value: Double): Double {
        val t = clamp01(value)
        val c = 1.42
        val tm = t - 1.0
        return 1 + (c + 1) * tm.pow(3) + c * tm.pow(2)
    }

    /** 供样式内部使用的 sign：`Math.sign(x || 1)`。 */
    internal fun signOrOne(value: Double): Double = if (value == 0.0) 1.0 else sign(value)
}
