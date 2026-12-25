package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

// 弹窗里的列表行与列表卡片（对应 major `PlaylistSelectionDialog` / `FoliaPlaylistOrderDialog` 的行与 `st-card` 列表）。

/**
 * 弹窗内列表的卡片底座（对应 major `st-card ... rounded-xl bg-[--st-card] shadow-[0_0_0_1px_var(--st-line)]`）。
 *
 * 圆角 12、`card` 底、1px `line` 描边，内部行自己给左右 12 的内边距。
 */
@Composable
fun FoliaListGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.line, shape),
        content = content,
    )
}

/**
 * 弹窗内的一行（对应 major `st-row ... min-h-14 gap-3 px-3 py-2`）：
 * 可选前置内容 + 标题（13sp/20）+ 可选副标题（12sp/18，`textSecondary`）+ 可选尾部内容。
 *
 * 整行可点用 [onClick]（走无按压形变的 [foliaTap]，列表行不跟着缩放）；禁用时整体降到 0.6。
 * 行本身不画分隔线——弹窗里的选择/列表按 major 不加线；需要线的场景由调用方自己给分隔。
 */
@Composable
fun FoliaListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    minHeight: Dp = 56.dp,
    titleColor: Color? = null,
    titleWeight: FontWeight = FontWeight.Normal,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.foliaTap(enabled = enabled, onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.6f)
            .heightIn(min = minHeight)
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(FoliaSpacing.md))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor ?: colors.primary,
                fontSize = FoliaType.row,
                lineHeight = FoliaType.rowLineHeight,
                fontWeight = titleWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = FoliaType.hint,
                    lineHeight = FoliaType.hintLineHeight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(FoliaSpacing.sm))
            trailing()
        }
    }
}

/**
 * 通用勾选指示（对应 major `OrderCheck`：16dp 圆角 5、选中 accent 底 + 勾、未选 1.5px `line2` 内描边）。
 *
 * [onCheckedChange] 为 null 时只画不响应（整行/外层负责点击）；非空时自己是 Role.Checkbox。
 * 用于多选列表（添加曲目）和需要勾选语义的控件。
 */
@Composable
fun FoliaCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
    /** 半选（部分条目已选，对应 major 批选全选的 `mixed`）：accent 20% 底 + accent 60% 边 + 减号。 */
    indeterminate: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(5.dp)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(18.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(shape)
            .background(
                when {
                    checked -> colors.accent
                    indeterminate -> colors.accent.copy(alpha = 0.20f)
                    else -> Color.Transparent
                },
            )
            .border(
                1.5.dp,
                when {
                    checked -> colors.accent
                    indeterminate -> colors.accent.copy(alpha = 0.60f)
                    else -> colors.line2
                },
                shape,
            )
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(
                        value = checked,
                        enabled = enabled,
                        role = Role.Checkbox,
                        interactionSource = interaction,
                        indication = null,
                        onValueChange = onCheckedChange,
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            indeterminate -> Icon(
                imageVector = Icons.Default.Remove,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(12.dp),
            )
            checked -> Icon(
                imageVector = FoliaIcons.Check,
                contentDescription = null,
                tint = colors.onAccent,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}
