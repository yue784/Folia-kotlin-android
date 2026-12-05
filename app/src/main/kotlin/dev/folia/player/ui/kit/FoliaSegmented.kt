package dev.folia.player.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 通用分段控件（对应 sonnet settings kit 的 `Segmented.tsx`）。
 *
 * 形态照 `Segmented.tsx:128/150/169` 逐条对齐：
 * 容器 32dp 高、8dp 圆角、2dp 内边距、`fill` 底；
 * 选项 28dp 高、6dp 圆角、左右留白 12dp（不铺满）/ 6dp（铺满）；
 * **选中底为 `--st-raise`、字为 `--st-t1`**（不是白底黑字）。
 *
 * 用途：资料库界面切换、透光档位、每块窗数、信息条方向。**不要再手写「Row + clickable + 圆点」**
 * 冒充单选（契约 11 号 B4）。
 */
@Composable
fun <T> FoliaSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** true = 每个选项等分整宽（Sonnet `fill`），false = 按内容宽度排列。 */
    fill: Boolean = true,
    /** 每个选项前置的内容（图标 / 色点）；传了就画在文字左边。 */
    leading: (@Composable (T) -> Unit)? = null,
    /** 单个选项是否可用（主题来源里「AI / 自定义」没就绪时置灰占位，不整格消失）。 */
    optionEnabled: (T) -> Boolean = { true },
    /** 只画 [leading] 不画文字（Sonnet `iconOnly`，亮暗切换那两个太阳/月亮）。 */
    iconOnly: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val containerShape = RoundedCornerShape(FoliaControl.segmentRadius)
    val itemShape = RoundedCornerShape(FoliaControl.segmentItemRadius)
    Row(
        modifier = modifier
            .heightIn(min = FoliaControl.segmentHeight)
            .clip(containerShape)
            .background(colors.fill)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(FoliaControl.segmentInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val active = option == selected
            val background by animateColorAsState(
                targetValue = if (active) colors.raise else Color.Transparent,
                animationSpec = tween(FoliaMotion.fastMs),
                label = "segmentBackground",
            )
            val foreground by animateColorAsState(
                targetValue = if (active) colors.primary else colors.textSecondary,
                animationSpec = tween(FoliaMotion.fastMs),
                label = "segmentForeground",
            )
            val itemModifier = if (fill) {
                Modifier.weight(1f)
            } else {
                Modifier
            }
            val itemOn = enabled && optionEnabled(option)
            Box(
                modifier = itemModifier
                    // 固定 28dp（Segmented.tsx:150 `h-7`），不能写 fillMaxHeight()：
                    // 在非滚动父容器里 fillMaxHeight 会取父约束的最大高度，把分段控件
                    // 撑满整屏（调音页曾因此把下面两个面板挤成 0 高）。
                    .height(FoliaControl.segmentItemHeight)
                    .clip(itemShape)
                    .background(background)
                    .alpha(if (itemOn) 1f else 0.35f)
                    .foliaClickable(enabled = itemOn) { onSelect(option) }
                    .padding(
                        horizontal = if (fill) {
                            FoliaControl.segmentItemPaddingHFill
                        } else {
                            FoliaControl.segmentItemPaddingH
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    leading?.invoke(option)
                    if (!iconOnly) {
                        Text(
                            text = label(option),
                            color = foreground,
                            fontSize = FoliaType.row,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
