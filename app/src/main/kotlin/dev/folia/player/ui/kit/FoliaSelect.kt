package dev.folia.player.ui.kit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaTheme

/** 下拉的一个选项（值 + 显示名）。值的相等性是选项的唯一标识。 */
data class FoliaSelectOption(val value: String, val label: String)

/**
 * 紧凑下拉（对应 major `settings/kit/Select.tsx` → `CustomSelect` 的 compact 形态）。
 *
 * - 触发钮：高 32、圆角 8、`pl 12 pr 8`、13sp；底 `fill`，展开时 `fill2`；ChevronDown 16 展开转 180°；
 *   禁用整体 .40；最小宽 136 / 最大 240。
 * - 菜单：圆角 10、底 `menu`、1px `line2` 描边、阴影 14dp；最大高 320、宽 160–320；
 *   选项行高 30、圆角 6、左右 10、13sp；选中底 accent 12%（浅）/18%（深）+ 右侧勾 14；
 *   选中**不加粗**；选项之间留 2dp；禁用行不可点。
 *
 * 与 major 的差异：菜单由 Compose `DropdownMenu` 承载（安卓原生弹层，自动避让屏幕边缘），
 * 不做 portal 到 body 的那层玻璃。
 */
@Composable
fun FoliaSelect(
    value: String,
    options: List<FoliaSelectOption>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onOpen: (() -> Unit)? = null,
    preferAbove: Boolean = false,
) {
    val colors = FoliaTheme.colors
    var open by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.value == value } ?: options.firstOrNull()
    val triggerShape = RoundedCornerShape(8.dp)

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .widthIn(min = FoliaControl.selectMinWidth, max = FoliaControl.selectMaxWidth)
                .height(32.dp)
                .alpha(if (enabled && options.isNotEmpty()) 1f else 0.40f)
                .clip(triggerShape)
                .background(if (open) colors.fill2 else colors.fill)
                .foliaClickable(enabled = enabled && options.isNotEmpty()) {
                    onOpen?.invoke()
                    open = true
                }
                .semantics {
                    role = Role.DropdownList
                    if (contentDescription != null) this.contentDescription = contentDescription
                }
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = selected?.label ?: "—",
                color = colors.primary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = FoliaIcons.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(if (open) 180f else 0f),
            )
        }

        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier
                .widthIn(min = 160.dp, max = 320.dp)
                .heightIn(max = 320.dp),
            shape = RoundedCornerShape(10.dp),
            containerColor = colors.menu,
            border = BorderStroke(FoliaControl.hairline, colors.line2),
            shadowElevation = 14.dp,
        ) {
            options.forEach { option ->
                val isSelected = option.value == value
                // 行高 30 + 行间 2；外层 Box 负责 2dp 间隔，内层 Row 保持 30 高。
                Box(modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                when {
                                    isSelected -> colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f)
                                    else -> Color.Transparent
                                },
                            )
                            .foliaTap(enabled = enabled) {
                                open = false
                                if (!isSelected) onSelect(option.value)
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = option.label,
                            color = colors.primary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = FoliaIcons.Check,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
