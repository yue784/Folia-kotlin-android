package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 胶囊按钮外观：
 * - [Primary]：实心 primary 底 + background 字（集合信息面板的「播放全部」）；
 * - [Glass]：10% 主色底 + 主文字色（网格首页动作、集合页的次要动作）；
 * - [Danger]：红 10% 底 + 红字（删除 / 移除）；
 * - [Bare]：无底、次文字色（一行里的轻动作）。
 */
enum class FoliaPillKind { Primary, Glass, Danger, Bare }

/**
 * 网格主题与通用面板里的胶囊形按钮（对应 major 网格页里反复出现的
 * `rounded-full px-3 py-1.5 text-xs font-medium` / 信息面板的 `py-3 font-bold` 等按钮）。
 *
 * 为什么放进 kit：这些按钮在网格首页、集合信息面板、曲目侧栏、目录批量面板里反复出现，
 * 形状、高度、字重和禁用态必须是一份实现；各屏自己写 `Box + clickable + background`
 * 会让同一颗钮在四个地方长出四种尺寸（这也是「禁止自绘控件」要挡住的）。
 *
 * - 小号（[compact]）高 28dp：首页动作行的 `h-7` / 二级胶囊；
 * - 标准高 40dp：信息面板、搜索栏右侧；
 * - 文字 12sp / SemiBold（major 的 `text-xs font-semibold`）；
 * - 默认保证 44dp 触控热区（触屏必需），需要精确排版时传 `minTouchTarget = false`；
 * - 禁用整体 0.40（major `disabled:opacity-40`），键盘/读屏语义为 Button。
 */
@Composable
fun FoliaPillButton(
    text: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    kind: FoliaPillKind = FoliaPillKind.Glass,
    compact: Boolean = false,
    enabled: Boolean = true,
    /** 选中态（首页动作里的激活项 / 主题格）：底色加深一档。 */
    selected: Boolean = false,
    contentDescription: String? = null,
    minTouchTarget: Boolean = true,
    fontSize: TextUnit = 12.sp,
    height: Dp = if (compact) 28.dp else 40.dp,
    horizontalPadding: Dp = if (compact) 12.dp else 16.dp,
    iconSize: Dp = if (compact) 14.dp else 16.dp,
) {
    if (text == null && icon == null) return
    val colors = FoliaTheme.colors
    val iconOnly = text == null
    val container = when (kind) {
        FoliaPillKind.Primary -> colors.primary
        FoliaPillKind.Glass -> colors.primary.copy(alpha = if (selected) 0.16f else 0.10f)
        FoliaPillKind.Danger -> Color(0xFFEF4444).copy(alpha = 0.10f)
        FoliaPillKind.Bare -> Color.Transparent
    }
    val contentColor = when (kind) {
        FoliaPillKind.Primary -> colors.background
        FoliaPillKind.Glass -> if (selected) colors.primary else colors.primary.copy(alpha = 0.86f)
        FoliaPillKind.Danger -> Color(0xFFEF4444)
        FoliaPillKind.Bare -> colors.textSecondary
    }
    val touchHeight = if (minTouchTarget) maxOf(height, 44.dp) else height
    Box(
        modifier = modifier
            .height(touchHeight)
            .alpha(if (enabled) 1f else 0.40f)
            .clip(RoundedCornerShape(percent = 50))
            .foliaClickable(enabled = enabled, onClick = onClick)
            .semantics {
                role = Role.Button
                if (contentDescription != null) this.contentDescription = contentDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(height)
                .then(if (iconOnly) Modifier.width(height) else Modifier)
                .clip(RoundedCornerShape(percent = 50))
                .background(container)
                .padding(horizontal = if (iconOnly) 0.dp else horizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(iconSize),
                )
            }
            if (text != null) {
                Text(
                    text = text,
                    color = contentColor,
                    fontSize = fontSize,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 纯图标圆钮：Grid 页头、卡片角标与侧栏里常见的 `w-7 h-7` / `w-9 h-9` 圆钮。
 * 复用 [FoliaIconButton] 的按压与语义，只把默认形态设成圆形。
 */
@Composable
fun FoliaCircleIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 36.dp,
    iconSize: Dp = 15.dp,
    tint: Color? = null,
    container: Color = Color.Transparent,
    minTouchTarget: Boolean = true,
) {
    FoliaIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = size,
        iconSize = iconSize,
        tint = tint,
        container = container,
        circular = true,
        minTouchTarget = minTouchTarget,
    )
}
