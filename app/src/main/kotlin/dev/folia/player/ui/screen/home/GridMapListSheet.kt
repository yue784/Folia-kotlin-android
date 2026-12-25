package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import dev.folia.domain.model.LibraryCollectionDescriptor

/**
 * 目录页的列表 / 筛选视图（对应 major `GridMap` 的 `GridListSearchButton` + `SidePanelList`）：
 * 右下「列表」按钮打开，顶部搜索框过滤（对应命令面板的筛选词），
 * 列表行就是当前筛选后的卡片集合；点一行进对应集合。
 *
 * 筛选词由调用方持有：它同时过滤墙面与批量面板（major 的「可见 → 筛选 → 选中」作用域），
 * 这里不另存一份筛选状态。列表外壳与行渲染统一走共享 [CollectionListSheet]（D14 去重），
 * 本函数只提供目录侧的行投影（[directoryDescriptorKey] / [directorySubtitle]）与空态文案。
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
    CollectionListSheet(
        open = open,
        title = title,
        subtitle = subtitle,
        items = descriptors,
        query = query,
        onQueryChange = onQueryChange,
        searchPlaceholder = "搜索专辑 / 歌手",
        emptyText = if (query.isBlank()) "曲库里还没有专辑或歌手" else "没有匹配的卡片",
        row = { descriptor ->
            CollectionListEntry(
                key = directoryDescriptorKey(descriptor),
                title = descriptor.name,
                subtitle = directorySubtitle(descriptor),
                coverKey = "directory-list-${directoryDescriptorKey(descriptor)}",
                coverAlbumId = descriptor.coverAlbumId,
            )
        },
        loadCover = loadCover,
        onDismiss = onDismiss,
        onOpen = onOpenCollection,
        clearContentDescription = "清空筛选",
    )
}
