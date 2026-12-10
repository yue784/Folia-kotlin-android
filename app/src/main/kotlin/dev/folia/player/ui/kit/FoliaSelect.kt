package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.icons.FoliaIcons

/** 下拉的一个选项（值 + 显示名）。值的相等性是选项的唯一标识。 */
data class FoliaSelectOption(val value: String, val label: String)

/**
 * 紧凑下拉（对应 sonnet `settings/kit/Select.tsx` → `shared/CustomSelect` 的 `compact` 形态）。
 *
 * 参数逐条取自 `CustomSelect.tsx:236-247` 与 `CustomSelectMenu.tsx:78-80,281-307`：
 * - 触发按钮：高 32dp、圆角 8dp、`pl-3 pr-2`、13sp；底色 `primary 7%`，展开时为 12%；
 * - 右侧 ChevronDown 16dp（展开转 180°）；
 * - 菜单：圆角 10dp、1px 描边、底色 `--st-menu`、垂直内边距 8dp、最大高 320dp；
 * - 选项行：高 30dp、圆角 6dp、左右 10dp、13sp；选中项底色 `accent 12%/18%` + 右侧对勾 14dp。
 *
 * 与 sonnet 的差异：菜单由 Compose `DropdownMenu` 承载（原生弹层，自动避让屏幕边缘），
 * 不做 portal 到 body 的那层玻璃——安卓上弹层本身就在窗口最上层。
 */
@Composable
fun FoliaSelect(
    value: String,
    options: List<FoliaSelectOption>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
) {
    val colors = FoliaTheme.colors
    var open by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.value == value } ?: options.firstOrNull()
    val triggerShape = RoundedCornerShape(8.dp)

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .widthIn(min = 136.dp, max = 240.dp)
                .height(32.dp)
                .clip(triggerShape)
                .background(if (open) colors.fill2 else colors.fill)
                .foliaClickable(enabled = enabled && options.isNotEmpty()) { open = true }
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = selected?.label ?: "—",
                color = colors.primary.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = FoliaIcons.KeyboardArrowDown,
                contentDescription = contentDescription,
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
                .widthIn(min = 136.dp, max = 240.dp)
                .heightIn(max = 320.dp),
            shape = RoundedCornerShape(10.dp),
            containerColor = colors.menu,
            border = BorderStroke(FoliaControl.hairline, colors.line2),
            shadowElevation = 14.dp,
        ) {
            options.forEach { option ->
                val isSelected = option.value == value
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .padding(bottom = 2.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                isSelected -> colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f)
                                else -> Color.Transparent
                            },
                        )
                        .foliaClickable {
                            open = false
                            if (!isSelected) onSelect(option.value)
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = option.label,
                        color = colors.primary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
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
