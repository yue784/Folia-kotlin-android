package dev.folia.domain.lyrics.tempera

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 段落边界转场帧（上游 `temperaTransitions.ts`）。
 *
 * 每个转场都由大图形或镜头引导，沿镜头的 flowAngle 运动：出镜段落与入镜段落朝同一方向走，
 * 边界读起来是一段连续运动而不是硬切。镜头之间的切换不需要转场（由构图直接交接）。
 */
object TemperaTransitions {

    val IDLE_FRAME = TemperaTransitionFrame(
        x = 0.0,
        y = 0.0,
        scale = 1.0,
        rotation = 0.0,
        alpha = 1.0,
        blur = 0.0,
        wipe = 0.0,
        wipeAngle = 0.0,
    )

    /**
     * 解析边界的一侧：[exit] 把出镜构图沿流向推得更远，[enter] 让入镜构图从上游到达，
     * 换场前后屏幕上的运动方向不变。
     */
    fun resolveEffectFrame(
        kind: TemperaTransitionKind,
        exiting: Boolean,
        progress: Double,
        flowAngle: Double,
    ): TemperaTransitionFrame {
        val linear = TemperaEasing.clamp01(progress)
        val eased = TemperaEasing.easeInOut(linear)
        val flowX = cos(flowAngle)
        val flowY = sin(flowAngle)

        when (kind) {
            TemperaTransitionKind.BLOCK_WIPE -> {
                // 场景保持完全不透明、不动；一块全屏色块沿流向扫过，在全覆盖之下完成换场。
                // 0..2 连续扫掠：0..1 扫入，1..2 扫离，色块中途不折返。
                return IDLE_FRAME.copy(
                    wipe = if (exiting) eased else 1 + eased,
                    wipeAngle = flowAngle,
                )
            }

            TemperaTransitionKind.CAMERA_PAN -> {
                val travel = 0.5
                // 透明度一直保持到构图几乎完全出画，滑动中段不会露空屏。
                val offset = if (exiting) eased * travel else -(1 - eased) * travel
                val alpha = if (exiting) {
                    1 - TemperaEasing.clamp01((linear - 0.72) / 0.28)
                } else {
                    TemperaEasing.clamp01(linear / 0.3)
                }
                return IDLE_FRAME.copy(
                    x = flowX * offset,
                    y = flowY * offset,
                    scale = 1 + (if (exiting) eased else 1 - eased) * 0.03,
                    alpha = alpha,
                    wipeAngle = flowAngle,
                )
            }

            TemperaTransitionKind.SHAPE_CARRY -> {
                // 构图沿流向继续漂移，同时轻微膨胀变虚，像被下一组图形拉出焦外。
                val drift = (if (exiting) eased else eased - 1) * 0.09
                val away = if (exiting) eased else 1 - eased
                return IDLE_FRAME.copy(
                    x = flowX * drift,
                    y = flowY * drift,
                    scale = 1 + away * 0.07,
                    alpha = if (exiting) {
                        1 - TemperaEasing.clamp01((linear - 0.55) / 0.45)
                    } else {
                        TemperaEasing.clamp01(linear / 0.45)
                    },
                    blur = away * 6,
                    wipeAngle = flowAngle,
                )
            }
        }
    }

    fun resolveExitFrame(paragraph: TemperaParagraph, time: Double, enabled: Boolean): TemperaTransitionFrame {
        val transition = paragraph.transitionOut
        if (!enabled || transition == null || time < transition.startTime) return IDLE_FRAME
        val progress = (time - transition.startTime) / max(transition.endTime - transition.startTime, 0.001)
        val flowAngle = paragraph.shots.lastOrNull()?.flowAngle ?: 0.0
        return resolveEffectFrame(transition.kind, exiting = true, progress = progress, flowAngle = flowAngle)
    }

    fun resolveEnterFrame(
        kind: TemperaTransitionKind?,
        timeSinceStart: Double,
        duration: Double,
        enabled: Boolean,
        flowAngle: Double,
    ): TemperaTransitionFrame {
        if (!enabled || kind == null || timeSinceStart < 0 || timeSinceStart > duration) return IDLE_FRAME
        return resolveEffectFrame(
            kind,
            exiting = false,
            progress = timeSinceStart / max(duration, 0.001),
            flowAngle = flowAngle,
        )
    }
}
