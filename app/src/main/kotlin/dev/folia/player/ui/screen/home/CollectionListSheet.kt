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
 * 共享可搜索列表 Sheet 的一行（D14 去重）：把集合描述符的展示字段与封面取值收成一份，
 * 由 [CollectionListSheet] 统一渲染 `FoliaListRow` + 40dp `FoliaCover`。
 *
 * [key] 是 LazyColumn 的稳定 key；[coverKey] 是 `FoliaCover` 的重新加载 key；
 * [coverAlbumId] 为 -1 时不请求封面（显示占位色）。
 */
internal data class CollectionListEntry(
    val key: Any,
    val title: String,
    val subtitle: String?,
    val coverKey: String,
    val coverAlbumId: Long,
)

/**
 * 可搜索集合列表 Sheet（D14 去重）：目录页的「列表 / 筛选」与歌手页的「查看专辑」原先各写了一份
 * `FoliaSheet + FoliaSearchField + FoliaListGroup/FoliaListRow + 40dp FoliaCover`，现在只保留这一份。
 *
 * 只负责外壳与行渲染；搜索词、过滤后的 [items]、空态文案与行投影仍由调用方决定：
 * - 目录页的筛选词同时作用于墙面与批选面板，且每次输入都要回写调用方持有的 `query`，所以过滤由
 *   `DirectoryScreen` 完成，这里只渲染它传进来的 `visibleDescriptors`；
 * - 歌手页每次打开都从空搜索开始（`LaunchedEffect(open)` 清空），过滤只在歌手自己的专辑列表内做；
 * - 空态要区分「本来没有数据」与「筛选没有命中」，由调用方算出 [emptyText] 传入。
 *
 * 点击语义与原来两处一致：先 [onDismiss] 再 [onOpen]；搜索框尾部清空钮只在 `query` 非空时出现。
 */
@Composable
internal fun <T> CollectionListSheet(
    open: Boolean,
    title: String,
    subtitle: String?,
    items: List<T>,
    query: String,
    onQueryChange: (String) -> Unit,
    searchPlaceholder: String,
    emptyText: String,
    row: (T) -> CollectionListEntry,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onDismiss: () -> Unit,
    onOpen: (T) -> Unit,
    clearContentDescription: String = "清空搜索",
) {
    val colors = FoliaTheme.colors
    val clearTrailing: (@Composable () -> Unit)? = if (query.isNotEmpty()) {
        {
            FoliaCircleIconButton(
                icon = FoliaIcons.Close,
                contentDescription = clearContentDescription,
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
            placeholder = searchPlaceholder,
            autoFocus = true,
            trailing = clearTrailing,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = emptyText,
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
                    items(items, key = { row(it).key }) { item ->
                        val entry = row(item)
                        FoliaListRow(
                            title = entry.title,
                            subtitle = entry.subtitle,
                            leading = {
                                FoliaCover(
                                    key = entry.coverKey,
                                    load = {
                                        if (entry.coverAlbumId >= 0) {
                                            loadCover(entry.coverAlbumId, 96)
                                        } else {
                                            null
                                        }
                                    },
                                    contentDescription = entry.title,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                            },
                            onClick = {
                                onDismiss()
                                onOpen(item)
                            },
                        )
                    }
                }
            }
        }
    }
}
