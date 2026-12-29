package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * 块内让位（聚焦卡展开时 6×6 重排）的弹簧与曲线，逐行移植 major 的两份真源：
 * - `src/components/wall/wallReflowMotion.ts`
 * - `node_modules/motion-dom/dist/es/animation/generators/spring.mjs`
 * - `node_modules/motion-dom/dist/es/animation/generators/utils/calc-duration.mjs`
 *
 * 让位弹簧 mass 1 / stiffness 300 / damping 34（阻尼比 ≈0.98，几乎临界阻尼、不过冲）。
 * 进度曲线以位移 distance 走到静止的时长为准，把弹簧归一化进度按 4ms 均匀采样成折线（`linear()`），
 * 逐帧推算位置时按同一组点线性插值，与 CSS 逐点一致。
 */
object WallReflowMotion {
    /** 让位弹簧（`WALL_REFLOW_SPRING`）。 */
    const val STIFFNESS = 300f
    const val DAMPING = 34f
    const val MASS = 1f

    /** 采样 `linear()` 缓动的间隔（毫秒）。 */
    const val CURVE_STEP_MS = 4

    /** framer `calcGeneratorDuration` 的默认参数（wallReflowSettleMs 用 timeStep = 1）。 */
    const val MAX_GENERATOR_DURATION_MS = 20_000

    /** 弹簧生成的采样状态：此刻的值与是否落定。 */
    data class SpringState(val value: Double, val done: Boolean)

    /**
     * framer `spring()` 的解析解生成器（`keyframes: [origin, target]`，初始速度 0）。
     * 只实现物理参数分支（stiffness / damping / mass），restSpeed / restDelta 按位移是否 < 5（granular）取默认阈值。
     */
    class SpringGenerator(
        val origin: Double,
        val target: Double,
        stiffness: Double,
        damping: Double,
        mass: Double = 1.0,
        initialVelocity: Double = 0.0,
        restDeltaOverride: Double? = null,
        restSpeedOverride: Double? = null,
    ) {
        private val delta = target - origin
        /** spring.mjs: velocity = -millisecondsToSeconds(options.velocity || 0)。 */
        private val velocity = -initialVelocity / 1000.0
        private val dampingRatio = damping / (2.0 * sqrt(stiffness * mass))
        /** rad/ms */
        private val undampedAngularFreq = sqrt(stiffness / mass) / 1000.0
        private val decay = dampingRatio * undampedAngularFreq
        private val granular = abs(delta) < 5.0
        private val restSpeed = restSpeedOverride ?: if (granular) 0.01 else 2.0
        private val restDelta = restDeltaOverride ?: if (granular) 0.005 else 0.5

        private val resolveSpring: (Double) -> Double
        private val resolveVelocity: (Double) -> Double

        init {
            require(dampingRatio > 0.0) { "spring damping must be > 0" }
            if (dampingRatio < 1.0) {
                val angularFreq = undampedAngularFreq * sqrt(1.0 - dampingRatio * dampingRatio)
                val a = (velocity + decay * delta) / angularFreq
                val sinC = decay * a + delta * angularFreq
                val cosC = decay * delta - a * angularFreq
                resolveSpring = { t ->
                    target - exp(-decay * t) * (a * kotlin.math.sin(angularFreq * t) + delta * kotlin.math.cos(angularFreq * t))
                }
                resolveVelocity = { t ->
                    exp(-decay * t) * (sinC * kotlin.math.sin(angularFreq * t) + cosC * kotlin.math.cos(angularFreq * t))
                }
            } else if (dampingRatio == 1.0) {
                val c = velocity + undampedAngularFreq * delta
                resolveSpring = { t ->
                    target - exp(-undampedAngularFreq * t) * (delta + c * t)
                }
                resolveVelocity = { t ->
                    exp(-undampedAngularFreq * t) * (undampedAngularFreq * c * t - velocity)
                }
            } else {
                val dampedAngularFreq = undampedAngularFreq * sqrt(dampingRatio * dampingRatio - 1.0)
                resolveSpring = { t ->
                    val envelope = exp(-decay * t)
                    val freqForT = min(dampedAngularFreq * t, 300.0)
                    target - (envelope *
                        ((velocity + decay * delta) * sinh(freqForT) + dampedAngularFreq * delta * cosh(freqForT))) /
                        dampedAngularFreq
                }
                resolveVelocity = { t ->
                    val envelope = exp(-decay * t)
                    val freqForT = min(dampedAngularFreq * t, 300.0)
                    val p = (velocity + decay * delta) / dampedAngularFreq
                    val sinhC = decay * p - delta * dampedAngularFreq
                    val coshC = decay * delta - p * dampedAngularFreq
                    envelope * (sinhC * sinh(freqForT) + coshC * cosh(freqForT))
                }
            }
        }

        /** 与 spring.mjs 的 `next(t)` 同义：t 是毫秒。 */
        fun next(tMs: Double): SpringState {
            val current = resolveSpring(tMs)
            val currentVelocity = resolveVelocity(tMs) * 1000.0
            val done = abs(currentVelocity) <= restSpeed && abs(target - current) <= restDelta
            return SpringState(if (done) target else current, done)
        }

        fun valueAt(tMs: Double): Double = resolveSpring(tMs)
    }

    /** 让位弹簧（关键帧 `[0, distance]`）。 */
    fun reflowGenerator(distance: Double): SpringGenerator = SpringGenerator(
        origin = 0.0,
        target = distance,
        stiffness = STIFFNESS.toDouble(),
        damping = DAMPING.toDouble(),
        mass = MASS.toDouble(),
    )

    /**
     * framer `calcGeneratorDuration(generator, timeStep, maxDuration)`：按 timeStep 步进直到 `state.done`，
     * 返回累计时长；超上限返回 [Double.POSITIVE_INFINITY]。
     */
    fun calcGeneratorDuration(
        next: (Double) -> SpringState,
        timeStep: Double = 50.0,
        maxDuration: Int = MAX_GENERATOR_DURATION_MS,
    ): Int {
        var duration = 0.0
        var state = next(duration)
        while (!state.done && duration < maxDuration) {
            duration += timeStep
            state = next(duration)
        }
        return if (duration >= maxDuration) Int.MAX_VALUE else duration.roundToInt()
    }

    /** framer 用让位弹簧把位移 distance（世界单位）走到静止的毫秒数（timeStep = 1）。 */
    fun wallReflowSettleMs(distance: Float): Int {
        val span = max(abs(distance).toDouble(), 1.0)
        val generator = reflowGenerator(span)
        return calcGeneratorDuration({ t -> generator.next(t) }, timeStep = 1.0)
    }

    /** 一条按弹簧采样的让位曲线：时长、CSS `linear()`、按同一组点插值的进度函数。 */
    class WallReflowCurve(
        /** 把位移 distance 走到静止的毫秒数（`durationMs`）。 */
        val durationMs: Int,
        /** 归一化进度采样点（首点 0、末点 1，5 位小数）。 */
        val points: FloatArray,
        /** CSS `linear(...)` 缓动写法。 */
        val css: String,
    ) {
        /** 按同一组点线性插值（逐帧推算位置用，与 CSS 逐点一致）。 */
        fun ease(progress: Float): Float {
            if (progress <= 0f) return points[0]
            if (progress >= 1f) return 1f
            val position = progress * (points.size - 1)
            val index = floor(position).toInt().coerceIn(0, points.size - 2)
            val from = points[index]
            return from + (points[index + 1] - from) * (position - index)
        }
    }

    /** 以位移 distance 走到静止的时长为准，把弹簧归一化进度均匀采样成折线（首点 0、末点 1）。 */
    fun createWallReflowCurve(distance: Float): WallReflowCurve {
        val span = max(abs(distance).toDouble(), 1.0)
        val durationMs = wallReflowSettleMs(span.toFloat())
        val generator = reflowGenerator(span)
        val count = max((durationMs.toDouble() / CURVE_STEP_MS).roundToInt(), 2) + 1
        val points = FloatArray(count) { index ->
            if (index == count - 1) {
                1f
            } else {
                val t = durationMs * index.toDouble() / (count - 1)
                val value = generator.next(t).value / span
                // Math.round(value * 1e5) / 1e5
                (kotlin.math.round(value * 1e5) / 1e5).toFloat()
            }
        }
        val css = "linear(" + points.joinToString(", ") { formatPoint(it) } + ")"
        return WallReflowCurve(durationMs = durationMs, points = points, css = css)
    }

    /** CSS 里的点序：整数写整数（与 JS 的 Number.toString 一致）。 */
    private fun formatPoint(value: Float): String {
        val double = value.toDouble()
        return if (double == double.toLong().toDouble()) double.toLong().toString() else value.toString()
    }
}

/**
 * bravais 的让位曲线（`bravaisReflowMotion.ts`）：按块宽（BLOCK_COLS × getPitch − gap = 1624）算出的让位弹簧曲线。
 * 磁贴外框的让位与底板挖洞按这条曲线的逐帧位置走（`useBravaisReflowDriver`）。
 */
object BravaisReflowMotion {
    /** 距离 = BLOCK_COLS * getPitch(BRAVAIS_METRICS) - gap = 12 * 136 - 8 = 1624。 */
    const val REFLOW_DISTANCE = BravaisMetrics.BLOCK_COLS * BravaisMetrics.PITCH - BravaisMetrics.GAP

    /** 块内让位的落定时长（毫秒，= wallReflowSettleMs(1624)，测试断言在 600–700）。 */
    val REFLOW_CURVE: WallReflowMotion.WallReflowCurve = WallReflowMotion.createWallReflowCurve(REFLOW_DISTANCE)

    val REFLOW_MS: Int get() = REFLOW_CURVE.durationMs

    /** 归一化进度（0..1）对应的弹簧进度。 */
    fun ease(progress: Float): Float = REFLOW_CURVE.ease(progress)
}
