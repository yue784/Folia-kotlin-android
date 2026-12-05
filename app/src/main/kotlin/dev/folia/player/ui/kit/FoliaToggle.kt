package dev.folia.player.ui.kit

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 通用开关（对应 kit/Toggle，契约 19 号 §4.2）：
 * 跑道 48×24、内边距 4、拇指 16×16，开启态固定灰蓝 rgba(114,119,134)，关闭态 primary 15%。
 * 移动 220ms ease-out；禁用时 overall 0.4。
 */
@Composable
fun FoliaToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = FoliaTheme.colors
    val trackColor = if (checked) TOGGLE_ON_COLOR else colors.primary.copy(alpha = 0.15f)
    val alpha = if (enabled) 1f else 0.4f
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) FoliaSize.toggleTravel else 0.dp,
        animationSpec = tween(FoliaMotion.moveMs, easing = FoliaEase.out),
        label = "toggleThumb",
    )

    Box(
        modifier = modifier
            .size(width = FoliaSize.toggleWidth, height = FoliaSize.toggleHeight)
            .clip(FoliaRadius.pill)
            .background(trackColor.copy(alpha = trackColor.alpha * alpha))
            .foliaClickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(FoliaSize.togglePadding),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = thumbOffset)
                .size(FoliaSize.toggleThumb)
                .clip(CircleShape)
                .background(colors.knob.copy(alpha = alpha)),
        )
    }
}

/** 开启态固定灰蓝（Toggle.tsx:39 `rgba(114,119,134,1)`，不跟随强调色）。 */
private val TOGGLE_ON_COLOR = Color(0xFF727786)
