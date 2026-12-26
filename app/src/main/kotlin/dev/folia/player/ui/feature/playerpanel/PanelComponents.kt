package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 面板专用小件（对齐 major `panelTab/shell/` 下的 `PanelIconButton` / `PanelRow` /
 * `GroupLine` / `FactList` / `EmptyState`）。
 *
 * 全部由现有 kit 组件拼装：不写自定义绘制，只在 [FoliaIconButton] 之上补面板的圆角与尺寸约定。
 */

/** major `PanelIconButton`：s 28 / m 32 / l 40；圆角 8（l 为 10）；filled 铺 `fill` 底；图标色 t2。 */
@Composable
fun PanelIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 32.dp,
    iconSize: Dp = 17.dp,
    filled: Boolean = false,
    tint: Color? = null,
) {
    val colors = FoliaTheme.colors
    FoliaIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = size,
        iconSize = iconSize,
        tint = tint ?: colors.textSecondary,
        container = if (filled) colors.fill else Color.Transparent,
        corner = if (size >= 40.dp) 10.dp else 8.dp,
        minTouchTarget = false,
    )
}

/** 面板图标按钮常用尺寸。 */
object PanelSize {
    val s: Dp = 28.dp
    val m: Dp = 32.dp
    val l: Dp = 40.dp
}

/**
 * major `PanelRow`：左侧名字（可带一行提示）+ 右侧控件，最小高 44dp。
 * 名字列 `flex-[1_1_72px]`（14/20），提示 12/16 t3；右侧控件靠右、gap 6。
 */
@Composable
fun PanelRow(
    label: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = colors.primary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (hint != null) {
                Text(
                    text = hint,
                    color = colors.textTertiary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                trailing()
            }
        }
    }
}

/** major `GroupLine`：左右缩进 4、上下 8、1px 发丝线。 */
@Composable
fun PanelGroupLine(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .height(1.dp)
            .background(FoliaTheme.colors.line),
    )
}

/** major `FactList` 的一行事实。 */
data class PanelFact(val label: String, val value: String, val mono: Boolean = false)

/**
 * major `FactList`：左名右值，行高 18、字 12、名 t3、值 t2 右对齐截断；
 * 左右缩进 4、底部 6。
 */
@Composable
fun PanelFactList(facts: List<PanelFact>, modifier: Modifier = Modifier) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .padding(bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        facts.forEach { fact ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = fact.label,
                    color = colors.textTertiary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                )
                Text(
                    text = fact.value,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = if (fact.mono) FontFamily.Monospace else null,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** major `EmptyState`：最小高 180，图标 28，文案 13/20 t2 居中（最大宽 264）。 */
@Composable
fun PanelEmptyState(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp)
            .padding(horizontal = 8.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.textTertiary,
            modifier = Modifier.size(28.dp),
        )
        Text(
            text = message,
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 264.dp),
        )
    }
}

/** 面板里 28dp 的小图标按钮（队列行 / 头部动作）。 */
@Composable
fun PanelSmallIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    PanelIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = PanelSize.s,
        iconSize = 15.dp,
        tint = tint,
    )
}

/** 面板里的 quiet 文字钮（major `Button variant="quiet"`：24 高、圆角 6、左右 6、12sp t2）。 */
@Composable
fun PanelQuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FoliaButton(
        onClick = onClick,
        modifier = modifier,
        text = text,
        variant = FoliaButtonVariant.Quiet,
        enabled = enabled,
    )
}

/** 面板底部按钮（major `PanelButton`：32 高、圆角 8、fill 底、13sp、图标 14）。 */
@Composable
fun PanelButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    FoliaButton(
        onClick = onClick,
        modifier = modifier,
        text = text,
        icon = icon,
        variant = FoliaButtonVariant.Fill,
        enabled = enabled,
    )
}

/** 面板里的开关行（major `AppearanceSection` 末行：min-h 44、gap 12、py 6，label 14/20）。 */
@Composable
fun PanelToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            color = FoliaTheme.colors.primary,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.weight(1f),
        )
        FoliaToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

/** 面板行标题（13/20 强调）。 */
@Composable
fun PanelHeaderLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = FoliaTheme.colors.textSecondary,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** 1dp 发丝线。 */
@Composable
fun PanelHairline(modifier: Modifier = Modifier, color: Color = FoliaTheme.colors.line) {
    Box(modifier = modifier.fillMaxWidth().height(FoliaSize.panelLine).background(color))
}

/**
 * 圆形来源色点（major `SourceDot`：直径 8；有色实心 + 内描边，无色虚线边）。
 * 用 Box + clip + border 表达，不手绘 Canvas。
 */
@Composable
fun PanelSourceDot(color: Color?, modifier: Modifier = Modifier) {
    val colors = FoliaTheme.colors
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color ?: Color.Transparent)
            .border(
                width = 1.dp,
                color = if (color != null) colors.line2 else colors.textTertiary,
                shape = CircleShape,
            ),
    )
}

/**
 * 控制页的快捷格（major `controls/QuickTile.tsx`）：
 *
 * - 最小高 64、圆角 10、左右 10、上 10 下 9；图标行在上（图标 18 + 可选右上箭头 14），名字在下（12/16）；
 * - 开着（[lit]）：`raise` 底 + 1dp 投影、主文字色、图标强调色；
 * - 关着：`fill` 底、次文字色、图标三级文字色；
 * - [open] 为 true 时右上角带一颗 14dp 箭头（`ChevronRight`，70% 次文字色）；
 * - 按下轻度缩放（[foliaClickable]），禁用整体 40%（由外层控制 enabled）。
 */
@Composable
fun PanelQuickTile(
    icon: ImageVector,
    label: String,
    lit: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    open: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(shape)
            .then(
                if (lit) {
                    Modifier
                        .shadow(
                            elevation = 1.dp,
                            shape = shape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = 0.20f),
                            spotColor = Color.Black.copy(alpha = 0.20f),
                        )
                        .background(colors.raise)
                } else {
                    Modifier.background(colors.fill)
                },
            )
            .foliaClickable(enabled = enabled, onClick = onClick)
            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 9.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (lit) colors.accent else colors.textTertiary,
                modifier = Modifier.size(18.dp),
            )
            if (open) {
                Icon(
                    imageVector = FoliaIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textSecondary.copy(alpha = 0.70f),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            color = if (lit) colors.primary else colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
