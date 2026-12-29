package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 墙面平移的物理与滚轮输入，逐行移植 major：
 * - `src/components/wall/wallPanMotion.ts`
 * - `src/components/wall/useWallPointerPan.ts`（拖动阈值与边缘余量）
 * - `node_modules/motion-dom/dist/es/animation/generators/inertia.mjs`（framer `inertia`）
 *
 * 与旧 Kotlin 实现的区别：framer 的惯性是 `amplitude = power * velocity`、`target = origin + amplitude`、
 * `delta(t) = -amplitude * e^(-t/τ)`、`value = target + delta`（落定条件 `|delta| <= restDelta`），
 * 不是「投影距离 v·τ/(1−power) + 1−e^(−t/τ)」。
 */
object WallPanMotion {
    /** 拖动松手后的惯性（framer `inertia`）：速度上限、投射系数与时间常数。 */
    const val MIN_INERTIA_SPEED_PX_S = 40.0
    const val MAX_INERTIA_SPEED_PX_S = 4000.0
    const val INERTIA_POWER = 0.3
    const val INERTIA_TIME_CONSTANT_MS = 280.0
    const val INERTIA_REST_DELTA = 0.5

    /** 最后一次移动距松手超过这么久（ms）算停住了再松手，不滑行。 */
    const val STALE_RELEASE_MS = 80.0

    /** framer `inertia` 的越界回弹默认参数（接弹簧）。 */
    const val INERTIA_BOUNCE_DAMPING = 10.0
    const val INERTIA_BOUNCE_STIFFNESS = 500.0

    /** 手指 / 鼠标移动超过它（px）才算拖动（`DRAG_THRESHOLD_PX`）。 */
    const val DRAG_THRESHOLD_PX = 7.0

    /** 裁剪边缘余量（屏幕 px，`CULL_EDGE_MARGIN_PX`）。 */
    const val CULL_EDGE_MARGIN_PX = 180.0

    /** 两次 wheel 之间隔得比这短就算同一次手势（`WHEEL_LATCH_MS`）。 */
    const val WHEEL_LATCH_MS = 160.0

    /** 锁定期间光标挪开超过这么多才算换了目标（`LATCH_MOVE_PX`）。 */
    const val LATCH_MOVE_PX = 4.0

    /** 鼠标滚轮的平滑与判别参数（`WALL_WHEEL_SMOOTHING`）。 */
    const val WHEEL_TIME_CONSTANT_MS = 80.0
    const val WHEEL_REST_DISTANCE_PX = 0.5
    const val WHEEL_MAX_FRAME_MS = 50.0
    const val WHEEL_LINE_HEIGHT_PX = 16.0
    const val WHEEL_MIN_NOTCH_PX = 50.0
    const val WHEEL_GESTURE_GAP_MS = 120.0

    enum class WallWheelSource { WHEEL, TRACKPAD }

    /** 惯性生成器的状态（`state.value` / `state.done`）。 */
    data class InertiaState(val value: Double, val done: Boolean)

    /**
     * framer `inertia()` 的完整模型（`keyframes: [origin]`，可带 `modifyTarget` 与 min/max 越界接弹簧）。
     * 墙面的用法（`useWallPointerPan`）：`InertiaGenerator(origin = 0.0, velocity = 松手速度, power = 0.3,
     * timeConstant = 280, restDelta = 0.5)`，`next(t)` 的值就是相对起点的已走位移。
     */
    class InertiaGenerator(
        origin: Double,
        velocity: Double,
        power: Double = INERTIA_POWER,
        timeConstant: Double = INERTIA_TIME_CONSTANT_MS,
        bounceDamping: Double = INERTIA_BOUNCE_DAMPING,
        bounceStiffness: Double = INERTIA_BOUNCE_STIFFNESS,
        modifyTarget: ((Double) -> Double)? = null,
        min: Double? = null,
        max: Double? = null,
        restDelta: Double = INERTIA_REST_DELTA,
        restSpeed: Double? = null,
    ) {
        private val origin = origin
        private val timeConstant = timeConstant
        private val restDelta = restDelta
        private val bounceDamping = bounceDamping
        private val bounceStiffness = bounceStiffness
        private val restSpeed = restSpeed
        private val min = min
        private val max = max
        private val amplitude0 = power * velocity
        private val ideal = origin + amplitude0
        private val target = modifyTarget?.invoke(ideal) ?: ideal
        private val amplitude = if (target != ideal) target - origin else amplitude0

        private var state = InertiaState(origin, false)
        private var timeReachedBoundary: Double? = null
        private var spring: WallReflowMotion.SpringGenerator? = null

        private fun calcDelta(t: Double): Double = -amplitude * exp(-t / timeConstant)

        private fun isOutOfBounds(v: Double): Boolean = (min != null && v < min) || (max != null && v > max)

        private fun nearestBoundary(v: Double): Double {
            if (min == null) return max!!
            if (max == null) return min
            return if (abs(min - v) < abs(max - v)) min else max
        }

        private fun applyFriction(t: Double) {
            val delta = calcDelta(t)
            val done = abs(delta) <= restDelta
            state = InertiaState(if (done) target else target + delta, done)
        }

        private fun checkCatchBoundary(t: Double) {
            if (!isOutOfBounds(state.value)) return
            timeReachedBoundary = t
            val boundary = nearestBoundary(state.value)
            spring = WallReflowMotion.SpringGenerator(
                origin = state.value,
                target = boundary,
                stiffness = bounceStiffness,
                damping = bounceDamping,
                // friction 曲线 target + calcDelta(t) 的导数换算成 px/s
                initialVelocity = (-calcDelta(t) / timeConstant) * 1000.0,
                restDeltaOverride = restDelta,
                restSpeedOverride = restSpeed,
            )
        }

        init {
            checkCatchBoundary(0.0)
        }

        /** framer `next(t)`：t 是毫秒，返回该时刻的值与是否落定。 */
        fun next(t: Double): InertiaState {
            var hasUpdatedFrame = false
            if (spring == null && timeReachedBoundary == null) {
                hasUpdatedFrame = true
                applyFriction(t)
                checkCatchBoundary(t)
            }
            val boundary = timeReachedBoundary
            if (boundary != null && t >= boundary) {
                val reached = spring!!.next(t - boundary)
                state = InertiaState(reached.value, reached.done)
                return state
            }
            if (!hasUpdatedFrame) applyFriction(t)
            return state
        }

        /** 结束时（t 足够大）落定的目标位移。 */
        fun targetValue(): Double = target
    }

    /** 松手速度（px/s）是否够滑行。 */
    fun canCoast(speedPxS: Double): Boolean = speedPxS >= MIN_INERTIA_SPEED_PX_S

    /**
     * 松手时创建墙面惯性生成器：速度先夹到上限 `maxSpeed`，`origin` 为 0（位移），`velocity` 是夹过的速度。
     * 与 `useWallPointerPan` 的 `animate(0, velocity * power, { type: 'inertia', velocity, power, timeConstant, restDelta })` 同一模型。
     */
    fun createInertia(speedPxS: Double): InertiaGenerator {
        val velocity = min(speedPxS, MAX_INERTIA_SPEED_PX_S)
        return InertiaGenerator(
            origin = 0.0,
            velocity = velocity,
            power = INERTIA_POWER,
            timeConstant = INERTIA_TIME_CONSTANT_MS,
            restDelta = INERTIA_REST_DELTA,
        )
    }

    /**
     * 一次惯性总共滑多远（px）：`amplitude = power * velocity`（速度夹到上限），即
     * framer `inertia` 的终点 `target = origin + amplitude`。速度不够滑行时是 0。
     */
    fun projectedDistance(speedPxS: Double): Double {
        if (!canCoast(speedPxS)) return 0.0
        return min(speedPxS, MAX_INERTIA_SPEED_PX_S) * INERTIA_POWER
    }

    /**
     * 指数衰减下、经过 [elapsedMs] 后已经走过的位移（px）：
     * `amplitude * (1 − e^(−t/τ))`（`target + calcDelta(t)`），对应旧接口的 `total * distanceFraction`。
     */
    fun inertiaDistance(speedPxS: Double, elapsedMs: Double): Double {
        if (!canCoast(speedPxS) || elapsedMs <= 0.0) return 0.0
        val velocity = min(speedPxS, MAX_INERTIA_SPEED_PX_S)
        val amplitude = velocity * INERTIA_POWER
        return amplitude * (1.0 - exp(-elapsedMs / INERTIA_TIME_CONSTANT_MS))
    }

    /** 时刻 [elapsedMs] 的剩余量是否已小于 restDelta（framer 的落定条件）。 */
    fun inertiaDone(speedPxS: Double, elapsedMs: Double): Boolean {
        if (!canCoast(speedPxS)) return true
        val velocity = min(speedPxS, MAX_INERTIA_SPEED_PX_S)
        val amplitude = velocity * INERTIA_POWER
        return abs(-amplitude * exp(-elapsedMs / INERTIA_TIME_CONSTANT_MS)) <= INERTIA_REST_DELTA
    }

    /** 旧接口名：指数衰减下经过 [elapsedMs] 后已走过的比例（0..1）。 */
    fun distanceFraction(elapsedMs: Double): Double {
        if (elapsedMs <= 0.0) return 0.0
        return 1.0 - exp(-elapsedMs / INERTIA_TIME_CONSTANT_MS)
    }

    /**
     * 滚轮来源的判别器（每面墙一个，带一次手势的记忆），逐条移植 `createWallWheelClassifier`：
     * 1. deltaMode 为行 / 页：鼠标滚轮；
     * 2. 像素模式下两轴同时有增量，或单轴增量小于 minNotchPx：触控板；
     * 3. 同一次手势（相邻事件间隔不超过 gestureGapMs）里一旦出现过触控板式的事件，整次手势都按触控板算；
     * 4. 其余（单轴、步长不小于 minNotchPx）：鼠标滚轮。
     */
    class WallWheelClassifier {
        private var lastTime = Double.NEGATIVE_INFINITY
        private var gesture: WallWheelSource? = null

        fun classify(deltaMode: Int, deltaX: Double, deltaY: Double, timeStampMs: Double): WallWheelSource {
            val sameGesture = timeStampMs - lastTime <= WHEEL_GESTURE_GAP_MS
            lastTime = timeStampMs
            if (!sameGesture) gesture = null
            if (deltaMode != 0) {
                gesture = WallWheelSource.WHEEL
                return WallWheelSource.WHEEL
            }
            val x = abs(deltaX)
            val y = abs(deltaY)
            val singleAxis = (x == 0.0) != (y == 0.0)
            if (!singleAxis || max(x, y) < WHEEL_MIN_NOTCH_PX || gesture == WallWheelSource.TRACKPAD) {
                gesture = WallWheelSource.TRACKPAD
                return WallWheelSource.TRACKPAD
            }
            gesture = WallWheelSource.WHEEL
            return WallWheelSource.WHEEL
        }
    }

    fun createWallWheelClassifier(): WallWheelClassifier = WallWheelClassifier()

    /** 把一次滚轮事件换成相机要走的屏幕位移（px）：按行 / 页换算；Shift + 竖向滚轮改走横向。 */
    fun wallWheelDelta(
        deltaMode: Int,
        deltaX: Double,
        deltaY: Double,
        shiftKey: Boolean,
        viewportHeight: Double,
    ): Pair<Double, Double> {
        val unit = when (deltaMode) {
            1 -> WHEEL_LINE_HEIGHT_PX
            2 -> viewportHeight
            else -> 1.0
        }
        val horizontalFromShift = shiftKey && deltaX == 0.0
        val dx = (if (horizontalFromShift) deltaY else deltaX) * unit
        val dy = (if (horizontalFromShift) 0.0 else deltaY) * unit
        return dx to dy
    }

    /** 平滑滚轮的一帧：这一帧该走的位移与之后的剩余。 */
    data class WheelStep(
        val stepX: Double,
        val stepY: Double,
        val pendingX: Double,
        val pendingY: Double,
    )

    /**
     * 平滑滚轮的一帧：剩余位移 (pendingX, pendingY) 经过 dtMs 后这一帧该走多少（指数趋近，
     * 剩余不到 restDistancePx 时一次走完）。剩余为 0 时动画结束。
     */
    fun stepWallWheel(pendingX: Double, pendingY: Double, dtMs: Double): WheelStep {
        val dt = min(max(dtMs, 0.0), WHEEL_MAX_FRAME_MS)
        val factor = 1.0 - exp(-dt / WHEEL_TIME_CONSTANT_MS)
        var stepX = pendingX * factor
        var stepY = pendingY * factor
        val afterX = pendingX - stepX
        val afterY = pendingY - stepY
        if (hypot(afterX, afterY) < WHEEL_REST_DISTANCE_PX) {
            stepX = pendingX
            stepY = pendingY
            return WheelStep(stepX, stepY, 0.0, 0.0)
        }
        return WheelStep(stepX, stepY, afterX, afterY)
    }
}
