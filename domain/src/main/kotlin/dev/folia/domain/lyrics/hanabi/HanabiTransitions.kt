package dev.folia.domain.lyrics.hanabi

import kotlin.math.abs
import kotlin.math.min

/**
 * 上游 `hanabiTransitions.ts` 的移植：段落转场（上升 ascend、闪白 flash、开花 bloom）。
 * 纯数据：给定阶段与进度，算出容器的不透明度、缩放、模糊、纵向位移与旋转。
 */
object HanabiTransitions {

    enum class Kind(val key: String) { ASCEND("ascend"), FLASH("flash"), BLOOM("bloom") }

    enum class Phase { ENTER, EXIT }

    data class Frame(
        val alpha: Double = 1.0,
        val scale: Double = 1.0,
        /** 模糊强度（逻辑像素）。 */
        val blur: Double = 0.0,
        /** 纵向位移（画面高度的比例，向下为正）。 */
        val y: Double = 0.0,
        /** 绕画面中心的旋转（弧度）。 */
        val rotation: Double = 0.0,
    )

    val KINDS = listOf(Kind.ASCEND, Kind.FLASH, Kind.BLOOM)

    /** 两端速度、加速度都为 0 的缓动。 */
    fun easeSeptic(value: Double): Double {
        val t = clamp(value, 0.0, 1.0)
        return t * t * t * t * (35 + t * (-84 + t * (70 - 20 * t)))
    }

    /** 从静止起步、到 1 时正好变成匀速；超过 1 接着匀速走。 */
    private fun launch(p: Double): Double =
        if (p <= 0) 0.0 else if (p >= 1) 1 + 2 * (p - 1) else p * p * p * (2 - p)

    /** 段落边界处的时长；gap 为两段之间的空隙。 */
    fun duration(kind: Kind, gap: Double): Double = if (kind == Kind.FLASH) {
        min(0.5, maxOf(0.28, if (gap > 0) gap * 0.4 else 0.35))
    } else {
        min(1.1, maxOf(0.5, if (gap > 0) gap * 0.6 else 0.8))
    }

    private val ENTER_CLAMP: Map<Kind, Pair<Double, Double>> = mapOf(
        Kind.FLASH to (0.2 to 0.45),
        Kind.ASCEND to (0.4 to 0.9),
        Kind.BLOOM to (0.4 to 0.9),
    )

    /** 进入阶段的时长：上一段转场窗口长度钳在 enterClamp 里。 */
    fun enterDuration(kind: Kind, startTime: Double, endTime: Double): Double {
        val (lo, hi) = ENTER_CLAMP.getValue(kind)
        return maxOf(lo, min(hi, endTime - startTime))
    }

    fun resolveFrame(kind: Kind, phase: Phase, progress: Double): Frame {
        val p = maxOf(0.0, if (phase == Phase.EXIT) progress else min(1.0, progress))
        when (kind) {
            Kind.ASCEND -> if (phase == Phase.EXIT) {
                val e = launch(p)
                return Frame(
                    y = 0.32 * e,
                    blur = 10 * min(e, 1.0),
                    alpha = 1 - 0.7 * easeSeptic((p - 0.5) / 0.5),
                    rotation = 0.55 * e,
                )
            } else {
                val k = launch(1 - p)
                return Frame(y = -0.26 * k, blur = 10 * k, alpha = 1 - 0.7 * k, rotation = -0.5 * k)
            }
            Kind.FLASH -> {
                val near = if (phase == Phase.EXIT) easeSeptic(p) else 1 - easeSeptic(p)
                return Frame(
                    scale = 1 + 0.05 * near,
                    blur = 9 * near * near,
                    alpha = 1 - 0.55 * near * near,
                    rotation = (if (phase == Phase.EXIT) 0.12 else -0.12) * near,
                )
            }
            Kind.BLOOM -> if (phase == Phase.EXIT) {
                val e = easeSeptic(p)
                return Frame(scale = 1 + 0.18 * e, blur = 5 * e, alpha = 1 - e, rotation = 0.3 * e)
            } else {
                val k = 1 - easeSeptic(p)
                return Frame(scale = 1 - 0.08 * k, blur = 4 * k, alpha = 1 - k, rotation = -0.25 * k)
            }
        }
    }

    /** 选转场：上升占一半，另一半在闪白 / 开花里挑；不与上一次相同。 */
    fun choose(seed: String, paragraphIndex: Int, previous: Kind?): Kind {
        var hash = 0
        for (ch in "$seed:$paragraphIndex:hanabi-transition") {
            hash = hash * 31 + ch.code
        }
        val roll = abs(hash)
        if (previous != Kind.ASCEND && roll % 2 == 0) return Kind.ASCEND
        val choices = KINDS.filter { it != previous && it != Kind.ASCEND }
        return choices[(roll shr 1) % choices.size]
    }
}
