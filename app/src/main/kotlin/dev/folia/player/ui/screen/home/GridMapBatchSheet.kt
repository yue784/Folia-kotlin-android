package dev.folia.player.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.DirectorySelection
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.batchKey
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCheckbox
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 目录页的批量面板（对应 major `GridMapBatchPanel.tsx` + `GridMapBatchItemList.tsx`）：
 * 标题 / 已选摘要、三态「全选」、逐条复选清单、播放 / 入队 / 建歌单。
 *
 * 手机端把 major 的左侧切面板换成 [FoliaSheet]（safeDrawing 内、竖屏横屏都不溢出），
 * 行用 kit 的 [FoliaListRow] + [FoliaCheckbox]（半选态用 kit 的 `indeterminate`），
 * 动作走 [FoliaPillButton]。major 的「从曲库删除」需要删除管线，本端没有，故不画。
 */
@Composable
internal fun GridMapBatchSheet(
    open: Boolean,
    title: String,
    descriptors: List<LibraryCollectionDescriptor.Local>,
    selection: DirectorySelection,
    trackCount: Int,
    onDismiss: () -> Unit,
    onToggleAll: () -> Unit,
    onToggleItem: (String) -> Unit,
    onClear: () -> Unit,
    onPlay: () -> Unit,
    onEnqueue: () -> Unit,
    onCreatePlaylist: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val selectedCount = descriptors.count { selection.contains(it.batchKey()) }
    val partial = selectedCount > 0 && selectedCount < descriptors.size
    val allSelected = descriptors.isNotEmpty() && selectedCount == descriptors.size
    val canUseTracks = trackCount > 0

    FoliaSheet(
        open = open,
        onDismissRequest = onDismiss,
        title = title,
        subtitle = if (descriptors.isEmpty()) {
            "当前没有可选择的卡片"
        } else {
            "已选 $selectedCount / ${descriptors.size} 张 · $trackCount 首曲目"
        },
        size = FoliaSheetSize.M,
        fill = true,
        footer = {
            FoliaPillButton(
                text = "播放",
                icon = FoliaIcons.PlayArrow,
                kind = FoliaPillKind.Primary,
                compact = true,
                enabled = canUseTracks,
                contentDescription = "播放选中的 $trackCount 首",
                onClick = onPlay,
            )
            FoliaPillButton(
                text = "入队",
                icon = FoliaIcons.PlaylistAdd,
                kind = FoliaPillKind.Glass,
                compact = true,
                enabled = canUseTracks,
                contentDescription = "把选中的 $trackCount 首加入队列",
                onClick = onEnqueue,
            )
            FoliaPillButton(
                text = "建歌单",
                icon = FoliaIcons.Add,
                kind = FoliaPillKind.Glass,
                compact = true,
                enabled = canUseTracks,
                contentDescription = "把选中的 $trackCount 首建成歌单",
                onClick = onCreatePlaylist,
            )
        },
    ) {
        // 三态「全选」：全选 / 半选 / 未选（major `GridMapBatchPanel` 的 allSelectionState）。
        FoliaListRow(
            title = "全选",
            leading = {
                FoliaCheckbox(
                    checked = allSelected,
                    indeterminate = partial,
                    onCheckedChange = null,
                    contentDescription = "全选",
                )
            },
            trailing = {
                // 触控端补一颗显式「清空」（major 在命令面板里；面板里靠取消全选也能清）。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${descriptors.size} 张",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    FoliaPillButton(
                        text = "清空",
                        kind = FoliaPillKind.Bare,
                        compact = true,
                        enabled = selection.keys.isNotEmpty(),
                        contentDescription = "清空选中",
                        onClick = onClear,
                    )
                }
            },
            onClick = onToggleAll,
            enabled = descriptors.isNotEmpty(),
            minHeight = 48.dp,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.line),
        )
        if (descriptors.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "没有匹配的卡片",
                    color = colors.primary.copy(alpha = 0.45f),
                    fontSize = 13.sp,
                )
            }
        } else {
            FoliaListGroup(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(descriptors, key = { it.batchKey() }) { descriptor ->
                        val key = descriptor.batchKey()
                        val selected = selection.contains(key)
                        FoliaListRow(
                            title = descriptor.name,
                            subtitle = directorySubtitle(descriptor),
                            leading = {
                                FoliaCheckbox(
                                    checked = selected,
                                    onCheckedChange = null,
                                    contentDescription = if (selected) "取消选择 ${descriptor.name}" else "选择 ${descriptor.name}",
                                )
                            },
                            onClick = { onToggleItem(key) },
                        )
                    }
                }
            }
        }
    }
}
