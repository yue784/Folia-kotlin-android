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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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
 * 歌手页的「查看专辑」列表（对应 major `ArtistGridView` 的 `GridListSearchButton` + `SidePanelList`
 * 与 `CollectionListItem`）：右下按钮打开，按 major 的标题（`artistGrid.artistAlbums`，
 * 即「歌手专辑 / ALBUMS」）列出该歌手的专辑，顶部搜索框对应其 `searchAlbums`；点一行进专辑集合。
 *
 * 手机端把 major 的右侧侧栏换成 [FoliaSheet]（safeDrawing 内、竖屏横屏都不溢出），
 * 行用 kit 的 [FoliaListRow]（封面 + 名称 + 曲目数），不自己画列表行。
 */
@Composable
internal fun GridArtistAlbumSheet(
    open: Boolean,
    albums: List<LibraryCollectionDescriptor>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onDismiss: () -> Unit,
    onOpenAlbum: (LibraryCollectionDescriptor) -> Unit,
) {
    val colors = FoliaTheme.colors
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
    val clearTrailing: (@Composable () -> Unit)? = if (query.isNotEmpty()) {
        {
            FoliaCircleIconButton(
                icon = FoliaIcons.Close,
                contentDescription = "清空搜索",
                onClick = { query = "" },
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
        title = "歌手专辑 / ALBUMS",
        subtitle = if (albums.isEmpty()) "还没有专辑" else "${albums.size} 张专辑",
        size = FoliaSheetSize.M,
        fill = true,
        autoFocus = false,
        closeLabel = "关闭",
    ) {
        FoliaSearchField(
            value = query,
            onValueChange = { query = it },
            onSubmit = {},
            placeholder = "搜索专辑...",
            autoFocus = true,
            trailing = clearTrailing,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(FoliaSpacing.sm))
        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (albums.isEmpty()) "这位歌手还没有专辑" else "没有匹配的专辑",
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
                    items(filtered, key = { it.id }) { album ->
                        val coverAlbumId =
                            (album as? LibraryCollectionDescriptor.Local)?.coverAlbumId ?: -1L
                        FoliaListRow(
                            title = album.name,
                            subtitle = "${album.trackCount ?: 0} 首",
                            leading = {
                                FoliaCover(
                                    key = "artist-album-$coverAlbumId-${album.id}",
                                    load = { if (coverAlbumId >= 0) loadCover(coverAlbumId, 96) else null },
                                    contentDescription = album.name,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                            },
                            onClick = {
                                onDismiss()
                                onOpenAlbum(album)
                            },
                        )
                    }
                }
            }
        }
    }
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
