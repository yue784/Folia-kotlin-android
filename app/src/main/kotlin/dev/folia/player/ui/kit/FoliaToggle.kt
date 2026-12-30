package dev.folia.player.ui.kit

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaEase
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.foliaMotionSpec

/** 开关尺寸。Regular 是设置 kit 的 40×24；Compact 是墙面工具面板的 30×18（major `.lattice-tools-toggle`）。 */
enum class FoliaToggleSize { Regular, Compact }

/**
 * 通用开关（对应 major `settings/kit/Toggle.tsx` 与墙面 `.lattice-tools-toggle`）。
 *
 * - Regular：跑道 40×24、拇指 18、行程 16、内边距 3；开 accent、关 track；按下拇指加宽到 22。
 * - Compact：跑道 30×18、拇指 12、行程 12、边框 1px currentColor（关 42%、开满色），开 accent 底。
 * - 动效 move 220ms（Compact 160ms）；禁用整体 .40；语义 role=Switch + toggleable（读屏报开/关）。
 */
@Composable
fun FoliaToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: FoliaToggleSize = FoliaToggleSize.Regular,
    contentDescription: String? = null,
) {
    val colors = FoliaTheme.colors
    val compact = size == FoliaToggleSize.Compact
    val trackWidth = if (compact) 30.dp else 40.dp
    val trackHeight = if (compact) 18.dp else 24.dp
    val thumbSize = if (compact) 12.dp else 18.dp
    val travel = if (compact) 12.dp else 16.dp
    val inset = 3.dp
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    // 按下时拇指变宽并回收一点行程（只给 Regular；Compact 没有按压形变）。
    val thumbWidth by animateDpAsState(
        targetValue = if (!compact && pressed && enabled) 22.dp else thumbSize,
        animationSpec = foliaMotionSpec(FoliaMotion.fastMs, FoliaEase.out),
        label = "toggleThumbWidth",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) {
            if (!compact && pressed && enabled) travel - 4.dp else travel
        } else {
            0.dp
        },
        animationSpec = foliaMotionSpec(if (compact) 160 else FoliaMotion.moveMs, FoliaEase.out),
        label = "toggleThumbOffset",
    )

    val trackColor = when {
        compact -> if (checked) colors.accent else Color.Transparent
        checked -> colors.accent
        else -> colors.track
    }
    val borderColor = when {
        compact -> if (checked) colors.primary else colors.primary.copy(alpha = 0.42f)
        else -> Color.Transparent
    }
    val knobColor = when {
        compact -> if (checked) colors.onAccent else colors.primary.copy(alpha = 0.42f)
        checked -> colors.onAccent
        else -> colors.knob
    }

    Box(
        modifier = modifier
            .size(width = trackWidth, height = trackHeight)
            .alpha(if (enabled) 1f else 0.40f)
            .clip(CircleShape)
            .background(trackColor)
            .then(if (compact) Modifier.border(1.dp, borderColor, CircleShape) else Modifier)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interaction,
                indication = null,
                onValueChange = onCheckedChange,
            )
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            )
            .padding(inset),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(width = thumbWidth, height = thumbSize)
                .then(
                    if (compact) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            elevation = 2.dp,
                            shape = CircleShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = 0.30f),
                            spotColor = Color.Black.copy(alpha = 0.30f),
                        )
                    },
                )
                .clip(CircleShape)
                .background(knobColor),
        )
    }
}
