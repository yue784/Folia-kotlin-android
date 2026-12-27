package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaTheme

/** 按钮外观：fill（淡底）、primary（强调色）、quiet（无底小字）。对应 major `Button.tsx`。 */
enum class FoliaButtonVariant { Fill, Primary, Quiet }

/**
 * 通用按钮（对应 major `settings/kit/Button.tsx`）。
 *
 * - 文本 / primary：高 32、圆角 8、左右 12、13sp、图标 14、gap 6；
 * - quiet：高 24、圆角 6、左右 6、12sp；
 * - 纯图标：32×32（quiet 24×24），由 [contentDescription] 命名；
 * - 按压缩放 0.97，禁用整体 .40（fill 纯图标禁用不保留空底）；语义 Role.Button。
 */
@Composable
fun FoliaButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: ImageVector? = null,
    variant: FoliaButtonVariant = FoliaButtonVariant.Fill,
    enabled: Boolean = true,
    contentDescription: String? = null,
    /** 覆盖按钮文字 / 图标颜色（如贡献者场景的薄荷色动作钮）；null 时按 [variant] 取默认色。 */
    contentColor: Color? = null,
    /** 覆盖图标尺寸（默认 14dp，与上游 `Button.tsx` 的 `size={14}` 一致）。 */
    iconSize: Dp = 14.dp,
    /** 覆盖文字字号（默认按 variant 取 13/12sp）。 */
    textSize: TextUnit? = null,
) {
    if (text == null && icon == null) return
    val colors = FoliaTheme.colors
    val iconOnly = text == null
    val quiet = variant == FoliaButtonVariant.Quiet
    val buttonHeight = if (quiet) 24.dp else 32.dp
    val corner = if (quiet) 6.dp else 8.dp
    val horizontalPadding = if (quiet) 6.dp else 12.dp
    val fontSize = if (quiet) 12.sp else 13.sp
    val container = when (variant) {
        FoliaButtonVariant.Fill -> colors.fill
        FoliaButtonVariant.Primary -> colors.accent
        FoliaButtonVariant.Quiet -> Color.Transparent
    }
    val resolvedContentColor = contentColor ?: when (variant) {
        FoliaButtonVariant.Fill -> if (iconOnly) colors.textSecondary else colors.primary
        FoliaButtonVariant.Primary -> colors.onAccent
        FoliaButtonVariant.Quiet -> colors.textSecondary
    }
    val hideEmptyFill = iconOnly && variant == FoliaButtonVariant.Fill && !enabled

    Box(
        modifier = modifier
            .height(buttonHeight)
            .then(if (iconOnly) Modifier.width(buttonHeight) else Modifier)
            .alpha(if (enabled) 1f else 0.40f)
            .clip(RoundedCornerShape(corner))
            .background(if (hideEmptyFill) Color.Transparent else container)
            .foliaClickable(enabled = enabled, onClick = onClick)
            .semantics {
                role = Role.Button
                if (contentDescription != null) this.contentDescription = contentDescription
            }
            .padding(horizontal = if (iconOnly) 0.dp else horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = resolvedContentColor,
                    modifier = Modifier.size(iconSize),
                )
            }
            if (text != null) {
                Text(
                    text = text,
                    color = resolvedContentColor,
                    fontSize = textSize ?: fontSize,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 旧文字按钮的兼容入口（调用点遍布设置 / 播放 / 歌单页）。
 *
 * 默认值已对齐 major `Button.tsx`：高 32（verticalPadding 7 + 18 行高）、圆角 8、左右 12、
 * 13sp、fill 底、禁用 .40。仍支持调用方自定义 [color]/[container]/[corner]/padding；
 * 传 `container = Color.Transparent` 即 quiet 观感。新代码优先用 [FoliaButton]。
 */
@Composable
fun FoliaTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color? = null,
    container: Color = Color.Unspecified,
    corner: Dp = 8.dp,
    horizontalPadding: Dp = 12.dp,
    verticalPadding: Dp = 7.dp,
    fontWeight: FontWeight = FontWeight.Medium,
) {
    val colors = FoliaTheme.colors
    val resolvedColor = color ?: colors.primary
    val resolvedContainer = if (container == Color.Unspecified) colors.fill else container
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.40f)
            .clip(RoundedCornerShape(corner))
            .background(resolvedContainer)
            .foliaClickable(enabled = enabled, onClick = onClick)
            .padding(PaddingValues(horizontal = horizontalPadding, vertical = verticalPadding)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = resolvedColor,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = fontWeight,
        )
    }
}
