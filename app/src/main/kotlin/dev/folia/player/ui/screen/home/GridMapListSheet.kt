package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaSearchField
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 目录页的列表 / 筛选视图（对应 major `GridMap` 的 `GridListSearchButton` + `SidePanelList`）：
 * 右下「列表」按钮打开，顶部 [FoliaSearchField] 过滤（对应命令面板的筛选词），
 * 列表行就是当前筛选后的卡片集合；点一行进对应集合。
 *
 * 筛选词由调用方持有：它同时过滤墙面与批量面板（major 的「可见 → 筛选 → 选中」作用域），
 * 这里只负责渲染与输入，不另存一份筛选状态。
 */
@Composable
internal fun GridMapListSheet(
    open: Boolean,
    title: String,
    subtitle: String?,
    descriptors: List<LibraryCollectionDescriptor.Local>,
    query: String,
    onQueryChange: (String) -> Unit,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onDismiss: () -> Unit,
    onOpenCollection: (LibraryCollectionDescriptor.Local) -> Unit,
) {
    val colors = FoliaTheme.colors
    val clearTrailing: (@Composable () -> Unit)? = if (query.isNotEmpty()) {
        {
            FoliaCircleIconButton(
                icon = FoliaIcons.Close,
                contentDescription = "清空筛选",
                onClick = { onQueryChange("") },
                size = 28.dp,
                iconSize = 14.dp,
                minTouchTarget = false,
            )
        }
    } else {
        null
    }

    FoliaSheet(
        open = open,
        onDismissRequest = onDismiss,
        title = title,
        subtitle = subtitle,
        size = FoliaSheetSize.M,
        fill = true,
        autoFocus = false,
        closeLabel = "关闭",
    ) {
        FoliaSearchField(
            value = query,
            onValueChange = onQueryChange,
            onSubmit = {},
            placeholder = "搜索专辑 / 歌手",
            autoFocus = true,
            trailing = clearTrailing,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        if (descriptors.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (query.isBlank()) "曲库里还没有专辑或歌手" else "没有匹配的卡片",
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
                    items(descriptors, key = { directoryDescriptorKey(it) }) { descriptor ->
                        FoliaListRow(
                            title = descriptor.name,
                            subtitle = directorySubtitle(descriptor),
                            leading = {
                                FoliaCover(
                                    key = "directory-list-${directoryDescriptorKey(descriptor)}",
                                    load = {
                                        if (descriptor.coverAlbumId >= 0) {
                                            loadCover(descriptor.coverAlbumId, 96)
                                        } else {
                                            null
                                        }
                                    },
                                    contentDescription = descriptor.name,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                            },
                            onClick = {
                                onDismiss()
                                onOpenCollection(descriptor)
                            },
                        )
                    }
                }
            }
        }
    }
}
