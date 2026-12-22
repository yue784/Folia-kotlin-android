package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 面板里的紧凑参数控件（对应 sonnet `shared/QuickControlChip.tsx`）：
 *
 * - [FoliaQuickChip]：28dp 短文字胶囊（当前值 / 循环切换值），平时淡底 `fill`，展开时 `fill2`；
 * - [FoliaQuickToggle]：28dp 方形图标开关，开着时抬起一层（`raise` + 1dp 投影）且图标用强调色。
 *
 * 两种和 [dev.folia.player.ui.feature.playerpanel.QuickTile] 同色系：颜色全部读主题，亮暗自动跟随。
 */
@Composable
fun FoliaQuickChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    expanded: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaRadius.md)
    Box(
        modifier = modifier
            .height(28.dp)
            .clip(shape)
            .background(if (expanded) colors.fill2 else colors.fill)
            .foliaClickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = when {
                !enabled -> colors.textTertiary.copy(alpha = 0.5f)
                expanded -> colors.primary
                else -> colors.textSecondary
            },
            fontSize = FoliaType.hint,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun FoliaQuickToggle(
    icon: ImageVector,
    active: Boolean,
    contentDescription: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: androidx.compose.ui.unit.Dp = 14.dp,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaRadius.md)
    val base = modifier
        .size(28.dp)
        .clip(shape)
    val surface = if (active) {
        base
            .shadow(1.dp, shape, clip = false)
            .background(colors.raise)
    } else {
        base.background(colors.fill)
    }
    Box(
        modifier = surface
            .foliaClickable(enabled = enabled, onClick = onToggle)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Switch
                selected = active
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                !enabled -> colors.textTertiary.copy(alpha = 0.4f)
                active -> colors.accent
                else -> colors.textTertiary
            },
            modifier = Modifier.size(iconSize),
        )
    }
}
