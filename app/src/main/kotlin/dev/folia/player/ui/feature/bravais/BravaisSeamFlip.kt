package dev.folia.player.ui.feature.bravais

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import dev.folia.domain.model.BravaisMotion
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 缝里一块内容的整块翻牌（对齐 major `BravaisSeamFlip`）：
 * - [flipKey] 变了，旧内容先绕轴转出到 90°（160ms `ease-in`，期间 inert / 不可点、不进无障碍树），
 *   到 90° 换成新内容再从 −90° 转回 0°（240ms `[.2,.7,.25,1]`）；同一 key 下的数据更新就地刷新。
 * - 转出途中 key 又变了不重来，转到 90° 时换成最新的（[targetKey] 只用作触发，落地读最新值）。
 * - 降级（reduced transitions）换成 90ms 淡出 + 90ms 淡入，不旋转。
 */
@Composable
internal fun BravaisSeamFlip(
    flipKey: Any,
    modifier: Modifier = Modifier,
    axis: BravaisSeamFlipAxis = BravaisSeamFlipAxis.Y,
    content: @Composable () -> Unit,
) {
    val reduced = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    )
    val latestReduced = rememberUpdatedState(reduced)
    val latestContent = rememberUpdatedState(content)
    val density = LocalDensity.current.density

    var shownKey by remember { mutableStateOf(flipKey) }
    var shownContent by remember { mutableStateOf<@Composable () -> Unit>(content) }
    var phase by remember { mutableStateOf(FlipPhase.IDLE) }
    var targetKey by remember { mutableStateOf(flipKey) }
    val progress = remember { Animatable(1f) }

    // 同一 key 下内容就地更新（对应 major `if (shownKey === flipKey) shownChildrenRef.current = children`）；
    // 目标键通过状态流通知单次动画循环，避免转出途中 key 变化打断、重来。
    SideEffect {
        if (shownKey == flipKey && phase == FlipPhase.IDLE) shownContent = content
        targetKey = flipKey
    }

    LaunchedEffect(Unit) {
        snapshotFlow { targetKey }.distinctUntilChanged().collect { target ->
            if (target == shownKey) return@collect
            val isReduced = latestReduced.value
            phase = FlipPhase.OUT
            progress.snapTo(1f)
            progress.animateTo(
                0f,
                tween(
                    durationMillis = if (isReduced) BravaisMotion.REDUCED_FADE_HALF_MS else BravaisMotion.SEAM_BLOCK_FLIP_OUT_MS,
                    easing = seamEasing(BravaisMotion.SEAM_FLIP_OUT_EASE),
                ),
            )
            // 转到 90° 时换成此刻最新的 key / 内容。
            shownKey = targetKey
            shownContent = latestContent.value
            phase = FlipPhase.IN
            progress.snapTo(0f)
            progress.animateTo(
                1f,
                tween(
                    durationMillis = if (isReduced) BravaisMotion.REDUCED_FADE_HALF_MS else BravaisMotion.SEAM_BLOCK_FLIP_IN_MS,
                    easing = seamEasing(
                        if (isReduced) BravaisMotion.EASE_OUT_CSS else BravaisMotion.SEAM_FLIP_IN_EASE,
                    ),
                ),
            )
            phase = FlipPhase.IDLE
        }
    }

    val flipping = shownKey != flipKey
    Box(
        modifier = modifier
            .then(if (flipping) Modifier.semantics { invisibleToUser() } else Modifier)
            .graphicsLayer {
                val p = progress.value.coerceIn(0f, 1f)
                if (latestReduced.value) {
                    alpha = p
                } else {
                    val degrees = if (phase == FlipPhase.IN) -90f * (1f - p) else 90f * (1f - p)
                    if (axis == BravaisSeamFlipAxis.X) rotationX = degrees else rotationY = degrees
                    cameraDistance = BravaisMotion.SEAM_PERSPECTIVE_PX * density
                    transformOrigin = TransformOrigin.Center
                }
            },
    ) {
        if (flipping) shownContent() else content()
    }
}

private enum class FlipPhase { IDLE, OUT, IN }

/**
 * 同一块内容换了样子（首页页签缩成一个字、局部重排）时淡入新的样子（对齐 major `useBravaisSeamFade`）：
 * 只动 opacity，首次挂载不播，key 变化才播 180ms `ease-out`。
 */
@Composable
internal fun BravaisSeamFade(
    fadeKey: Any,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(1f) }
    val firstRun = remember { booleanArrayOf(true) }
    LaunchedEffect(fadeKey) {
        if (firstRun[0]) {
            firstRun[0] = false
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(1f, tween(BravaisMotion.SEAM_FADE_MS, easing = seamEasing(BravaisMotion.EASE_OUT_CSS)))
    }
    Box(modifier = modifier.graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }) {
        content()
    }
}
