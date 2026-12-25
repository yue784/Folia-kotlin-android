package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 歌手页的「查看专辑」列表（对应 major `ArtistGridView` 的 `GridListSearchButton` + `SidePanelList`
 * 与 `CollectionListItem`）：右下按钮打开，按 major 的标题（`artistGrid.artistAlbums`，
 * 即「歌手专辑 / ALBUMS」）列出该歌手的专辑，顶部搜索框对应其 `searchAlbums`；点一行进专辑集合。
 *
 * 列表外壳与行渲染统一走共享 [CollectionListSheet]（D14 去重）：手机端把 major 的右侧侧栏换成
 * `FoliaSheet`（safeDrawing 内、竖屏横屏都不溢出），行用 kit 的 `FoliaListRow`（封面 + 名称 + 曲目数）。
 * 本函数只负责歌手侧的搜索状态（每次打开清空）、过滤与行投影（专辑名 / 首数 / 封面 key）。
 */
@Composable
internal fun GridArtistAlbumSheet(
    open: Boolean,
    albums: List<LibraryCollectionDescriptor>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onDismiss: () -> Unit,
    onOpenAlbum: (LibraryCollectionDescriptor) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    // 每次打开都从空搜索开始（major 每次开侧栏也是一张干净列表）。
    LaunchedEffect(open) {
        if (open) query = ""
    }
    val keyword = query.trim()
    val filtered = remember(albums, keyword) {
        if (keyword.isEmpty()) {
            albums
        } else {
            albums.filter { it.name.contains(keyword, ignoreCase = true) }
        }
    }

    CollectionListSheet(
        open = open,
        title = "歌手专辑 / ALBUMS",
        subtitle = if (albums.isEmpty()) "还没有专辑" else "${albums.size} 张专辑",
        items = filtered,
        query = query,
        onQueryChange = { query = it },
        searchPlaceholder = "搜索专辑...",
        emptyText = if (albums.isEmpty()) "这位歌手还没有专辑" else "没有匹配的专辑",
        row = { album ->
            val coverAlbumId =
                (album as? LibraryCollectionDescriptor.Local)?.coverAlbumId ?: -1L
            CollectionListEntry(
                key = album.id,
                title = album.name,
                subtitle = "${album.trackCount ?: 0} 首",
                coverKey = "artist-album-$coverAlbumId-${album.id}",
                coverAlbumId = coverAlbumId,
            )
        },
        loadCover = loadCover,
        onDismiss = onDismiss,
        onOpen = onOpenAlbum,
        clearContentDescription = "清空搜索",
    )
}

/**
 * 简介全文弹窗（对应 major `ArtistGridView` 的 `showFullBio`）：半透明遮罩 + 居中卡片，
 * 顶部小字 `Biography`、歌手名、全文。Android 用 kit 的 [FoliaSheet]（遮罩/安全区/关闭/返回统一由
 * kit 处理），内容保留 major 的 BIOGRAPHY 眉题与正文排版。
 */
@Composable
internal fun GridArtistBioSheet(
    open: Boolean,
    artistName: String,
    description: String,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaSheet(
        open = open,
        onDismissRequest = onDismiss,
        title = artistName,
        size = FoliaSheetSize.M,
        closeLabel = "关闭",
    ) {
        Text(
            text = "BIOGRAPHY",
            color = colors.primary.copy(alpha = 0.40f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = description,
            color = colors.primary.copy(alpha = 0.80f),
            fontSize = 14.sp,
            lineHeight = 22.sp,
        )
    }
}
