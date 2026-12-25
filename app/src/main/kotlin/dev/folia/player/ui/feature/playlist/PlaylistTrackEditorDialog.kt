package dev.folia.player.ui.feature.playlist

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetButton
import dev.folia.player.ui.kit.FoliaSheetButtonVariant
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 歌单曲目管理：移动顺序、移除条目。
 *
 * 为什么单独做成一个面板而不是只在列表行上挂菜单：
 *  - 墙面皮肤下面没有「行」——磁贴点一下就是播放，没有位置放次要操作；
 *  - 即使网格版有行尾菜单，几十首的歌单逐条点开也难用。
 * 两个皮肤共用这一个编辑态面板（它只负责「整理」，不是浏览界面，所以不需要第二套皮）。
 *
 * 窗口按 major `FoliaPlaylistOrderDialog`（`size="l"`、`body="fill"`、列表卡片 + 行内 32 图标钮），
 * 编辑即时生效，底部「完成」与右上角 X / 系统返回都关闭。
 */
@Composable
fun PlaylistTrackEditorDialog(
    playlist: FoliaPlaylist,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onMove: (from: Int, to: Int) -> Unit,
    onRemove: (entryKey: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }

    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "管理曲目",
        subtitle = "${playlist.entries.size} 首 · 上下移动决定播放顺序",
        size = FoliaSheetSize.L,
        fill = true,
        closeLabel = "完成",
        footer = {
            FoliaSheetButton(
                text = "完成",
                onClick = onDismiss,
                variant = FoliaSheetButtonVariant.Primary,
            )
        },
    ) {
        if (playlist.entries.isEmpty()) {
            FoliaEmptyState(message = "歌单里还没有曲目")
            return@FoliaSheet
        }

        FoliaListGroup(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(
                    playlist.entries,
                    key = { _, entry -> entry.ref.key },
                ) { index, entry ->
                    val ref = entry.ref
                    val track = (ref as? PlaylistEntryRef.Local)?.let { tracksById[it.trackId] }
                    val coverUrl = (ref as? PlaylistEntryRef.Online)?.coverUrl
                    val title = when (ref) {
                        is PlaylistEntryRef.Local -> track?.title ?: "（曲库中找不到这首）"
                        is PlaylistEntryRef.Online -> ref.title.ifBlank { "未知歌曲" }
                    }
                    val subtitle = when (ref) {
                        is PlaylistEntryRef.Local -> track?.artist.orEmpty()
                        is PlaylistEntryRef.Online -> ref.artist.ifBlank { ref.providerId }
                    }

                    FoliaListRow(
                        title = title,
                        subtitle = subtitle,
                        titleWeight = FontWeight.Medium,
                        leading = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${index + 1}",
                                    color = colors.textTertiary,
                                    fontSize = FoliaType.tag,
                                    modifier = Modifier.width(20.dp),
                                )
                                FoliaCover(
                                    key = coverUrl ?: track?.albumId,
                                    // 在线条目（只有 URL）走共享 CoverRepository；本地条目仍走
                                    // loadCover → AppCoverLoader → 同一份 CoverRepository（D4）。
                                    load = {
                                        if (coverUrl != null) {
                                            CoverRepository.load(track?.albumId ?: -1L, coverUrl, 120)
                                        } else {
                                            track?.albumId?.takeIf { it >= 0 }?.let { loadCover(it, 120) }
                                        }
                                    },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(FoliaRadius.md)),
                                )
                            }
                        },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FoliaIconButton(
                                    icon = FoliaIcons.KeyboardArrowUp,
                                    contentDescription = "上移",
                                    onClick = { onMove(index, index - 1) },
                                    enabled = index > 0,
                                    size = 32.dp,
                                    iconSize = 18.dp,
                                    minTouchTarget = false,
                                )
                                FoliaIconButton(
                                    icon = FoliaIcons.KeyboardArrowDown,
                                    contentDescription = "下移",
                                    onClick = { onMove(index, index + 1) },
                                    enabled = index < playlist.entries.lastIndex,
                                    size = 32.dp,
                                    iconSize = 18.dp,
                                    minTouchTarget = false,
                                )
                                FoliaIconButton(
                                    icon = FoliaIcons.Close,
                                    contentDescription = "从歌单移除",
                                    onClick = { onRemove(ref.key) },
                                    size = 32.dp,
                                    iconSize = 16.dp,
                                    tint = colors.error,
                                    minTouchTarget = false,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}
