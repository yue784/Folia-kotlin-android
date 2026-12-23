package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 通用菜单的视觉风格。数值对齐 major：
 * - [Kit]：设置 kit 的 `Menu` / `Popover`（32 高、圆角 6、容器圆角 10、`--st-menu` 底）；
 * - [BravaisHome]：首页缝「⋯」菜单（`bravaisHome.css .bravais-seam-menu.is-home`）；
 * - [BravaisSeam]：集合缝「⋯ 更多」（`bravaisCollection.css .bravais-seam-menu`）；
 * - [BravaisFocus]：聚焦卡「⋯」（`bravaisCollection.css .bravais-focus-menu`，黑玻璃 + 白字）。
 */
enum class FoliaMenuStyle { Kit, BravaisHome, BravaisSeam, BravaisFocus }

/** 菜单锚点：相对父布局（按钮所在 Box）的哪一处弹出。 */
enum class FoliaMenuAnchor { BelowStart, BelowEnd, AboveStart, AboveEnd, AboveCenter, BelowCenter }

/**
 * 菜单里的一项（对齐 major `MenuItem`）：
 * [icon] 在左、[label] 伸缩、[danger] 危险色、[dividerBefore] 前插分隔线、[disabled] 不可点。
 */
data class FoliaMenuEntry(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
    val danger: Boolean = false,
    val disabled: Boolean = false,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 锚定菜单（对应 major kit `Menu` / Bravais 的 `bravais-seam-menu` / `bravais-focus-menu`）。
 *
 * 用 Compose `Popup` 承载：系统级浮层，不受父布局裁剪、自动避开屏幕边缘、点外部 / 返回键关闭。
 * **必须作为触发按钮的直接子节点放在同一个 Box 里**——`Popup` 以父布局为锚点。
 *
 * @param above 兼容旧调用：等价于 [anchor] 取 Above*；[anchor] 非空时以它为准。
 * @param anchorHeight 触发按钮高度（dp）：菜单与锚点之间留 6/8dp 间隙，按 major 的偏移算。
 * @param menuWidth 固定菜单宽度（首页工具菜单 = 工具格宽 + 12）；null = 由内容与 [minWidth]/[maxWidth] 决定。
 */
@Composable
fun FoliaMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    entries: List<FoliaMenuEntry>,
    modifier: Modifier = Modifier,
    style: FoliaMenuStyle = FoliaMenuStyle.Kit,
    anchor: FoliaMenuAnchor = FoliaMenuAnchor.BelowStart,
    above: Boolean = false,
    anchorHeight: Dp = 36.dp,
    minWidth: Dp = 176.dp,
    maxWidth: Dp = 280.dp,
    menuWidth: Dp? = null,
) {
    if (!expanded || entries.isEmpty()) return
    val colors = FoliaTheme.colors
    val isFocus = style == FoliaMenuStyle.BravaisFocus
    val isBravais = style != FoliaMenuStyle.Kit

    val shape = when (style) {
        FoliaMenuStyle.Kit -> RoundedCornerShape(10.dp)
        FoliaMenuStyle.BravaisHome -> RoundedCornerShape(12.dp)
        FoliaMenuStyle.BravaisSeam -> RoundedCornerShape(12.dp)
        FoliaMenuStyle.BravaisFocus -> RoundedCornerShape(14.dp)
    }
    val container = when (style) {
        FoliaMenuStyle.Kit -> colors.menu
        // bg 92% + text 8%：不透光的深/浅菜单底（fb8）。
        FoliaMenuStyle.BravaisHome, FoliaMenuStyle.BravaisSeam ->
            androidx.compose.ui.graphics.lerp(colors.background, colors.primary, 0.08f)
        FoliaMenuStyle.BravaisFocus -> Color.Black.copy(alpha = 0.55f)
    }
    val ring = when (style) {
        FoliaMenuStyle.Kit -> colors.line2
        FoliaMenuStyle.BravaisHome, FoliaMenuStyle.BravaisSeam -> colors.primary.copy(alpha = 0.14f)
        FoliaMenuStyle.BravaisFocus -> Color.Transparent
    }
    val textColor = if (isFocus) Color.White else colors.primary
    val padding = when (style) {
        FoliaMenuStyle.Kit -> 4.dp
        FoliaMenuStyle.BravaisHome -> 4.dp
        FoliaMenuStyle.BravaisSeam -> 6.dp
        FoliaMenuStyle.BravaisFocus -> 6.dp
    }
    val itemHeight = if (style == FoliaMenuStyle.Kit) 32.dp else null
    val itemRadius = when (style) {
        FoliaMenuStyle.Kit -> 6.dp
        FoliaMenuStyle.BravaisHome -> 9.dp
        FoliaMenuStyle.BravaisSeam, FoliaMenuStyle.BravaisFocus -> 10.dp
    }
    val itemPadH = when (style) {
        FoliaMenuStyle.Kit -> 10.dp
        FoliaMenuStyle.BravaisHome -> 6.dp
        FoliaMenuStyle.BravaisSeam, FoliaMenuStyle.BravaisFocus -> 10.dp
    }
    val itemPadV = when (style) {
        FoliaMenuStyle.Kit -> 0.dp
        FoliaMenuStyle.BravaisHome -> 7.dp
        FoliaMenuStyle.BravaisSeam, FoliaMenuStyle.BravaisFocus -> 8.dp
    }
    val itemFont = when (style) {
        FoliaMenuStyle.Kit -> 13.sp
        FoliaMenuStyle.BravaisHome -> 12.sp
        FoliaMenuStyle.BravaisSeam, FoliaMenuStyle.BravaisFocus -> 13.sp
    }
    val iconSize = when (style) {
        FoliaMenuStyle.Kit -> 15.dp
        FoliaMenuStyle.BravaisHome -> 14.dp
        else -> 15.dp
    }
    val gap = if (isBravais && style != FoliaMenuStyle.BravaisHome) 8.dp else 6.dp

    val resolvedAnchor = when {
        !above -> anchor
        anchor == FoliaMenuAnchor.BelowStart || anchor == FoliaMenuAnchor.BelowEnd -> FoliaMenuAnchor.AboveStart
        else -> FoliaMenuAnchor.AboveEnd
    }
    // 与锚点的间距：kit 6dp；Bravais 缝 6/8dp；聚焦卡 6dp。
    val spacing = when (style) {
        FoliaMenuStyle.Kit -> 6.dp
        FoliaMenuStyle.BravaisHome -> 8.dp
        FoliaMenuStyle.BravaisSeam -> 6.dp
        FoliaMenuStyle.BravaisFocus -> 6.dp
    }
    val popupAlignment = when (resolvedAnchor) {
        FoliaMenuAnchor.BelowStart -> Alignment.TopStart
        FoliaMenuAnchor.BelowEnd -> Alignment.TopEnd
        FoliaMenuAnchor.BelowCenter -> Alignment.TopCenter
        FoliaMenuAnchor.AboveStart -> Alignment.BottomStart
        FoliaMenuAnchor.AboveEnd -> Alignment.BottomEnd
        FoliaMenuAnchor.AboveCenter -> Alignment.BottomCenter
    }
    val yOffset = if (resolvedAnchor.name.startsWith("Above")) -(anchorHeight + spacing) else anchorHeight + spacing

    Popup(
        alignment = popupAlignment,
        offset = IntOffset(0, with(androidx.compose.ui.platform.LocalDensity.current) { yOffset.roundToPx() }),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = modifier
                .then(if (menuWidth != null) Modifier.widthIn(min = menuWidth, max = menuWidth) else Modifier.widthIn(min = minWidth, max = maxWidth))
                .shadow(
                    elevation = if (style == FoliaMenuStyle.Kit) 14.dp else 12.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.34f),
                    spotColor = Color.Black.copy(alpha = 0.34f),
                )
                .clip(shape)
                .background(container)
                .then(if (ring != Color.Transparent) Modifier.border(1.dp, ring, shape) else Modifier)
                .padding(padding),
        ) {
            entries.forEachIndexed { index, entry ->
                if (entry.dividerBefore && index > 0) {
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(if (isFocus) Color.White.copy(alpha = 0.14f) else textColor.copy(alpha = if (style == FoliaMenuStyle.Kit) 0.08f else 0.14f)),
                    )
                }
                val enabled = !entry.disabled
                val alpha = if (enabled) 1f else if (style == FoliaMenuStyle.Kit) 0.40f else 0.35f
                val itemColor = when {
                    !enabled -> textColor.copy(alpha = alpha)
                    entry.danger -> androidx.compose.ui.graphics.lerp(Color(0xFFF87171), textColor, 0.2f)
                    else -> textColor
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (itemHeight != null) Modifier.height(itemHeight) else Modifier.defaultMinSize(minHeight = 0.dp))
                        .clip(RoundedCornerShape(itemRadius))
                        .foliaClickable(enabled = enabled, onClick = entry.onClick)
                        .padding(horizontal = itemPadH, vertical = itemPadV),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (entry.icon != null) {
                        Icon(
                            imageVector = entry.icon,
                            contentDescription = null,
                            tint = itemColor.copy(alpha = if (entry.icon != null && style == FoliaMenuStyle.BravaisHome) 0.75f else 1f),
                            modifier = Modifier.size(iconSize),
                        )
                        Spacer(Modifier.width(gap))
                    }
                    Text(
                        text = entry.label,
                        color = itemColor,
                        fontSize = itemFont,
                        fontWeight = if (style == FoliaMenuStyle.Kit) FontWeight.Normal else FontWeight.SemiBold,
                        lineHeight = (itemFont.value * 1.25f).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

