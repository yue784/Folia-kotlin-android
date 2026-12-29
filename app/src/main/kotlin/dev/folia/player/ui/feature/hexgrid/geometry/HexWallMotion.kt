package dev.folia.player.ui.feature.hexgrid.geometry

import dev.folia.domain.model.GridMorph
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * 网格墙的惯性物理与转场几何——**纯 Kotlin，禁止 Compose / Android 依赖**。
 *
 * 对照基准 `chthollyphile/folia-major` v0.8.6：
 * - `motion-dom/src/animation/generators/inertia.ts`：`dragTransition = { power: 0.16, timeConstant: 220 }`
 *   的精确积分：`amplitude = power × velocity`，`target = origin + amplitude`，
 *   `value(t) = target − amplitude·e^(−t/timeConstant)`，越界由 spring(500, 10) 接住；
 * - `motion-dom/src/gestures/drag/utils/constraints.ts`：`dragElastic = 0.05`
 *   的越界跟手：`min + (point − min) × elastic`；
 * - `src/library/suites/grid/transitions/morphGeometry.ts`：`collectionMorphFlyIn`；
 * - `src/library/suites/grid/transitions/morphScatter.ts`：`scatterPush`。
 *
 * 这些函数只描述数值，不持有状态、不订阅快照，可独立单测。
 */
object HexWallMotion {
    /** Framer `dragElastic = 0.05`（GridView.tsx:1793 / ArtistGridView.tsx:1445 / GridMap.tsx:1071）。 */
    const val DRAG_ELASTIC = 0.05f

    /** Framer `dragTransition.power = 0.16`（秒，决定惯性总距离 = power × velocity）。 */
    const val DRAG_POWER_SECONDS = 0.16f

    /** Framer `dragTransition.timeConstant = 220`（毫秒，决定衰减快慢）。 */
    const val DRAG_TIME_CONSTANT_MS = 220f

    /** Framer 越界接住的 `bounceStiffness` / `bounceDamping`。 */
    const val BOUNCE_STIFFNESS = 500f
    const val BOUNCE_DAMPING = 10f

    /** Framer `restDelta = 0.5`（px）；`minSpeed = 40px/s`、`maxSpeed = 4000px/s`（05 号动效参数表 M36）。 */
    const val REST_DELTA_PX = 0.5f
    const val MIN_FLING_VELOCITY_PX = 40f
    const val MAX_FLING_VELOCITY_PX = 4000f

    /** 拖拽速度采样窗（ms）。 */
    const val VELOCITY_SAMPLE_WINDOW_MS = 100

    /** 焦点提交节流（GridView.tsx:881 / 1806）。 */
    const val FOCUS_COMMIT_DELAY_MS = 180
    const val DRAG_END_DELAY_MS = 50
    const val DRAG_COMMIT_DELAY_MS = 140
    const val WHEEL_COMMIT_DELAY_MS = 240

    /** 相机居中 spring(220, 28)；滚轮/惯性目标 spring(560, 48, 0.65)。 */
    const val CENTER_SPRING_STIFFNESS = 220f
    const val CENTER_SPRING_DAMPING = 28f
    const val WHEEL_SPRING_STIFFNESS = 560f
    const val WHEEL_SPRING_DAMPING = 48f
    const val WHEEL_SPRING_MASS = 0.65f

    /** 二级页签 / 一级组激活胶囊 spring(460, 36, 0.9)。 */
    const val TAB_SPRING_STIFFNESS = 460f
    const val TAB_SPRING_DAMPING = 36f
    const val TAB_SPRING_MASS = 0.9f

    /** Framer `applyConstraints`：越界部分按 elastic 跟手（ζ 线性插值）。 */
    fun applyConstraints(value: Float, min: Float, max: Float, elastic: Float = DRAG_ELASTIC): Float = when {
        value < min -> min + (value - min) * elastic
        value > max -> max + (value - max) * elastic
        else -> value
    }

    /** 惯性最终位移幅度 `power × velocity`（速度按 maxSpeed 夹取）。 */
    fun inertiaAmplitude(velocityPxPerSec: Float): Float =
        DRAG_POWER_SECONDS * velocityPxPerSec.coerceIn(-MAX_FLING_VELOCITY_PX, MAX_FLING_VELOCITY_PX)

    /** 惯性终点 `origin + amplitude`（timeConstant 只改变到达它的曲线，不改变落点）。 */
    fun inertiaTarget(origin: Float, amplitude: Float): Float = origin + amplitude

    /** 惯性在 `elapsedMs` 时相对终点的偏移 `−amplitude·e^(−t/τ)`。 */
    fun inertiaDelta(elapsedMs: Float, amplitude: Float): Float =
        -amplitude * exp(-elapsedMs / DRAG_TIME_CONSTANT_MS)

    /** 惯性在 `elapsedMs` 时的位置。 */
    fun inertiaPosition(origin: Float, amplitude: Float, elapsedMs: Float): Float =
        inertiaTarget(origin, amplitude) + inertiaDelta(elapsedMs, amplitude)

    /** 惯性在 `elapsedMs` 时的速度（px/s）：`−delta/τ × 1000`。 */
    fun inertiaVelocity(elapsedMs: Float, amplitude: Float): Float =
        (-inertiaDelta(elapsedMs, amplitude) / DRAG_TIME_CONSTANT_MS) * 1000f

    /** Framer `restDelta` 判定：剩余位移 ≤ 0.5px 即停。 */
    fun inertiaDone(elapsedMs: Float, amplitude: Float): Boolean =
        abs(inertiaDelta(elapsedMs, amplitude)) <= REST_DELTA_PX

    /** 越界回弹弹簧的阻尼比（stiffness 500 / damping 10，mass = 1）。 */
    val bounceSpringDampingRatio: Float = BOUNCE_DAMPING / (2f * sqrt(BOUNCE_STIFFNESS))

    /** 单卡径向推进入场（morphGeometry.ts `collectionMorphFlyIn`）。 */
    data class FlyIn(
        val x: Float,
        val y: Float,
        val rotate: Float = 0f,
        /** 秒。 */
        val delay: Float,
    )

    /** 返回时其余卡片散开（morphScatter.ts `scatterPush`）。 */
    data class ScatterPush(
        val x: Float,
        val y: Float,
        /** 度。 */
        val rotate: Float,
        /** 毫秒。 */
        val delay: Float,
    )

    /**
     * 入场：从远端中心卡为原点，沿径向推进 [reach]，错峰上限 0.32s，不倾斜。
     * `normalized = min(distance / (spacing × 14), 1)`，smoothstep 后给延迟。
     */
    fun flyInOf(
        cardX: Float,
        cardY: Float,
        originX: Float,
        originY: Float,
        spacing: Float,
        reach: Float,
        seed: Float,
    ): FlyIn {
        val dx = cardX - originX
        val dy = cardY - originY
        val distance = hypot(dx, dy)
        val dirX = if (distance > 1f) dx / distance else 0f
        val dirY = if (distance > 1f) dy / distance else -1f
        val normalized = minOf(distance / (maxOf(spacing, 1f) * 14f), 1f)
        val eased = normalized * normalized * (3f - 2f * normalized)
        return FlyIn(
            x = dirX * reach,
            y = dirY * reach,
            rotate = GridMorph.ROTATE_DEG,
            delay = GridMorph.cascadeDelayS(eased, seed),
        )
    }

    /**
     * 散开：卡片离开正在飞回的那一张，沿径向推出 [reach]，按距离错峰（最近的先走，上限 70ms），
     * 并按确定性种子微微倾斜 ±1.6°..3.2°。
     */
    fun scatterPushOf(
        cardX: Float,
        cardY: Float,
        originX: Float,
        originY: Float,
        reach: Float,
        farthest: Float,
        seed: Float,
    ): ScatterPush {
        val dx = cardX - originX
        val dy = cardY - originY
        val distance = hypot(dx, dy)
        val dirX = if (distance > 1f) dx / distance else 0f
        val dirY = if (distance > 1f) dy / distance else -1f
        val angle = (if (seed < 0.5f) -1f else 1f) * (1.6f + ((seed * 7f) % 1f) * 1.6f)
        return ScatterPush(
            x = dirX * reach,
            y = dirY * reach,
            rotate = angle,
            delay = minOf(distance / maxOf(farthest, 1f), 1f) * GridMorph.SCATTER_STAGGER_MS,
        )
    }
}
