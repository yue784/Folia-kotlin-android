package dev.folia.player.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.player.ui.feature.playerpanel.lyricStyleIcon
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 歌词样式选择器弹层（对齐上游 `visualizer-picker` / `PickerSurfaceView`）：
 *
 * - 标题「选择可视化」（上游 `commandPalette.commands.visualizer-picker.title`），右上显示
 *   「当前：xxx」（`commandPalette.pickerCurrent`）；
 * - 列表行 = 36dp 图标列（accent 色 20dp 字形）+ 名称 + 一句说明 + 当前项 Check，全部走
 *   `FoliaListGroup` / `FoliaListRow` 与 `FoliaType` 字体 token；
 * - 点一项立刻切换并保持打开（可以来回对比）；底部右侧 quiet 按钮「更多选项」进歌词与外观
 *   设置的「歌词样式」页签调细节参数。
 *
 * 列表在弹窗里自己滚动；短横屏 / 挖孔 / 手势安全区由 [FoliaSheet] 底座统一处理。
 */
@Composable
fun LyricStylePickerSheet(
    current: LyricVisualStyle,
    onSelect: (LyricVisualStyle) -> Unit,
    onOpenMore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "选择可视化",
        headerActions = {
            Text(
                text = "当前：${current.label}",
                color = colors.textSecondary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        size = FoliaSheetSize.M,
        fill = true,
        autoFocus = false,
        footer = {
            FoliaButton(
                onClick = onOpenMore,
                text = "更多选项",
                variant = FoliaButtonVariant.Quiet,
            )
        },
    ) {
        val styles = LyricVisualStyle.entries
        FoliaListGroup(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(styles.size, key = { styles[it].key }) { index ->
                    val style = styles[index]
                    val selected = style == current
                    FoliaListRow(
                        title = style.label,
                        subtitle = style.hint,
                        onClick = { onSelect(style) },
                        titleWeight = FontWeight.Medium,
                        leading = {
                            Box(
                                modifier = Modifier.size(FoliaSize.pickerGlyph),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = lyricStyleIcon(style),
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(FoliaSize.slotIcon),
                                )
                            }
                        },
                        trailing = if (selected) {
                            {
                                Icon(
                                    imageVector = FoliaIcons.Check,
                                    contentDescription = "当前样式",
                                    tint = colors.accent,
                                    modifier = Modifier.size(FoliaSize.panelTabIcon),
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}
