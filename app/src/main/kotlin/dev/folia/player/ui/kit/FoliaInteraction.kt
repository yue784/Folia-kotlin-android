package dev.folia.player.ui.kit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.foliaMotionSpec

/** 按压微缩：对齐原版全站按钮的 `active:scale-[0.97]`（不是 0.92，0.92 会「弹」）。 */
private const val PRESS_SCALE = 0.97f

/**
 * 统一按压反馈（原版无 ripple，只有极轻的瞬时缩放）：
 * 按下缩到 [PRESS_SCALE]，松手回弹，120ms、ease-out。禁用时不响应也不缩放。
 *
 * **只给按钮尺寸的控件用**（图标钮、文字钮、chip、开关、页签、取色格）。
 * 整块容器（遮罩、弹层、面板、海报卡、列表行、胶囊主体）请用 [foliaTap]，
 * 否则整块内容跟着缩会像「整页被按下去」。
 */
@Composable
fun Modifier.foliaClickable(
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) PRESS_SCALE else 1f,
        animationSpec = foliaMotionSpec(FoliaMotion.fastMs, FoliaEase.out),
        label = "pressScale",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

/**
 * 无按压缩放、无涟漪的点击：给整块容器用（遮罩、弹层、面板、整张卡、列表行）。
 * 大块内容跟着缩会像整页被按下去，这里只取点击语义。
 */
@Composable
fun Modifier.foliaTap(
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return clickable(
        interactionSource = interaction,
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )
}
