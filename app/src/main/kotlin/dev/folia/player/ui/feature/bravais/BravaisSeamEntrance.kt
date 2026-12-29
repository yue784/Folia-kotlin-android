package dev.folia.player.ui.feature.bravais

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import dev.folia.domain.model.BravaisMotion
import kotlinx.coroutines.delay

/**
 * 上游 bravais CSS 关键帧的 Compose 基础件。
 *
 * 关键帧都只写起点（终点就是元素自己的样子）；这里统一用 0 → 1 的一次性进度
 * 表达 `animation: … backwards`，挂载时播一次、播完停在终态。
 * 降低动态效果时按上游统一退化为 180ms `ease-out` 纯淡入（海报整张也是这一条）。
 */
private val SeamEntranceEase: Easing = seamEasing(floatArrayOf(0.2f, 0.7f, 0.25f, 1f))
private val SeamReducedEase: Easing = seamEasing(BravaisMotion.EASE_OUT_CSS)

/** 挂载时播一次的入场进度；[reduced] 时退化为 180ms 纯淡入、忽略延迟。 */
@Composable
internal fun rememberSeamEntrance(
    durationMs: Int,
    delayMs: Int = 0,
    easing: Easing = SeamEntranceEase,
    reduced: Boolean = false,
    skip: Boolean = false,
): State<Float> {
    val duration = if (skip) 0 else if (reduced) BravaisMotion.REDUCED_FADE_MS else durationMs
    val delay = if (skip || reduced) 0 else delayMs
    val curve = if (reduced) SeamReducedEase else easing
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delay > 0) delay(delay.toLong())
        progress.animateTo(1f, tween(duration, easing = curve))
    }
    return progress.asState()
}

/**
 * 自一侧滑入 + 淡入（边缘恢复标签 `bravais-seam-tab-in-left/right`、
 * 面包屑 `bravais-seam-crumb-in`、表单错误 `bravais-seam-rise-in`）。
 * 降级只淡入，不位移。
 */
internal fun Modifier.seamSlideIn(
    progress: State<Float>,
    fromX: Dp = Dp.Unspecified,
    fromY: Dp = Dp.Unspecified,
    reduced: Boolean = false,
): Modifier = graphicsLayer {
    val p = progress.value.coerceIn(0f, 1f)
    alpha = p
    if (!reduced) {
        if (fromX != Dp.Unspecified) translationX = fromX.toPx() * (1f - p)
        if (fromY != Dp.Unspecified) translationY = fromY.toPx() * (1f - p)
    }
}

/**
 * 边缘恢复标签滑入（`bravais-seam-tab-in-left/right`）：从屏幕边缘按自身宽度 ±100% 滑进来。
 * 降级只淡入。
 */
internal fun Modifier.seamEdgeTabIn(
    progress: State<Float>,
    onLeft: Boolean,
    reduced: Boolean = false,
): Modifier = graphicsLayer {
    val p = progress.value.coerceIn(0f, 1f)
    alpha = p
    if (!reduced) translationX = size.width * (if (onLeft) -1f else 1f) * (1f - p)
}

/** 纯淡入（`bravais-album-fade-in`）。 */
internal fun Modifier.seamFadeIn(progress: State<Float>): Modifier = graphicsLayer {
    alpha = progress.value.coerceIn(0f, 1f)
}

/**
 * 细线从中间长出（`bravais-seam-section-rule-in` scaleY / `bravais-seam-section-row-rule-in` scaleX）。
 * 降级只淡入。
 */
internal fun Modifier.seamRuleIn(
    progress: State<Float>,
    vertical: Boolean,
    reduced: Boolean = false,
): Modifier = graphicsLayer {
    val p = progress.value.coerceIn(0f, 1f)
    if (reduced) {
        alpha = p
    } else if (vertical) {
        scaleY = p
    } else {
        scaleX = p
    }
}

/**
 * 缩放 + 位移 + 淡入（专辑封面 `bravais-album-cover-in`、胶带 `bravais-album-tape-in`）。
 * 降级只淡入。
 */
internal fun Modifier.seamScaleIn(
    progress: State<Float>,
    fromScale: Float,
    fromY: Dp = Dp.Unspecified,
    reduced: Boolean = false,
): Modifier = graphicsLayer {
    val p = progress.value.coerceIn(0f, 1f)
    alpha = p
    if (!reduced) {
        val scale = fromScale + (1f - fromScale) * p
        scaleX = scale
        scaleY = scale
        if (fromY != Dp.Unspecified) translationY = fromY.toPx() * (1f - p)
    }
}
