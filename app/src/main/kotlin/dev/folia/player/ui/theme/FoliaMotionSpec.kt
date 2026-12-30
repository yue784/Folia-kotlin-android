package dev.folia.player.ui.theme

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable

/**
 * 全站控件微动效的统一时长入口，对齐上游 `kitMotionTokens(reduced)`：
 * 「降低控件微动效」打开时，所有 kit 动画时长与延迟归零（瞬时到位），
 * 而不是每个控件各写一份 `if (reduced) 0 else ...`。
 *
 * 注意：`LocalReducedMotion` 已由根组合结合「跟随系统」「静态模式」统一解析，
 * 这里直接读它即可，不重复解释设置项。
 */
@Composable
fun <T> foliaMotionSpec(
    durationMillis: Int,
    easing: Easing = FoliaEase.out,
    delayMillis: Int = 0,
): FiniteAnimationSpec<T> = foliaMotionSpecOf(
    reduced = LocalReducedMotion.current,
    durationMillis = durationMillis,
    easing = easing,
    delayMillis = delayMillis,
)

/** 供 `LaunchedEffect` / `Animatable.animateTo` 等非 Composable 上下文使用的纯函数版本。 */
fun <T> foliaMotionSpecOf(
    reduced: Boolean,
    durationMillis: Int,
    easing: Easing = FoliaEase.out,
    delayMillis: Int = 0,
): FiniteAnimationSpec<T> = tween(
    durationMillis = if (reduced) 0 else durationMillis,
    delayMillis = if (reduced) 0 else delayMillis,
    easing = easing,
)
