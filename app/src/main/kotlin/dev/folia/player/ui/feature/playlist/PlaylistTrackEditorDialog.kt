package dev.folia.player.ui.feature.playlist

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 歌单曲目管理：移动顺序、移除条目。
 *
 * 为什么单独做成一个面板而不是只在列表行上挂菜单：
 *  - 墙面皮肤下面没有「行」——磁贴点一下就是播放，没有位置放次要操作；
 *  - 即使网格版有行尾菜单，几十首的歌单逐条点开也难用。
 * 两个皮肤共用这一个编辑态面板（它只负责「整理」，不是浏览界面，所以不需要第二套皮）。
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = FoliaSpacing.sm, vertical = FoliaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FoliaIconButton(FoliaIcons.Close, "完成", onDismiss)
                Column(Modifier.weight(1f).padding(horizontal = FoliaSpacing.sm)) {
                    Text(
                        text = "管理曲目",
                        color = colors.primary,
                        fontSize = FoliaType.headline,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${playlist.entries.size} 首 · 上下移动决定播放顺序",
                        color = colors.textTertiary,
                        fontSize = FoliaType.hint,
                    )
                }
            }

            if (playlist.entries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("歌单里还没有曲目", color = colors.textTertiary, fontSize = FoliaType.row)
                }
                return@Column
            }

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

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                    ) {
                        Text(
                            text = "${index + 1}",
                            color = colors.textTertiary,
                            fontSize = FoliaType.tag,
                            modifier = Modifier.width(20.dp),
                        )
                        FoliaCover(
                            key = coverUrl ?: track?.albumId,
                            load = {
                                if (coverUrl != null) {
                                    RemoteCoverLoader.load(coverUrl, 120)
                                } else {
                                    track?.albumId?.takeIf { it >= 0 }?.let { loadCover(it, 120) }
                                }
                            },
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(FoliaRadius.md)),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = title,
                                color = colors.primary,
                                fontSize = FoliaType.row,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitle,
                                color = colors.textTertiary,
                                fontSize = FoliaType.tag,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        FoliaIconButton(
                            icon = FoliaIcons.KeyboardArrowUp,
                            contentDescription = "上移",
                            onClick = { onMove(index, index - 1) },
                            enabled = index > 0,
                            size = 32.dp,
                            iconSize = 18.dp,
                        )
                        FoliaIconButton(
                            icon = FoliaIcons.KeyboardArrowDown,
                            contentDescription = "下移",
                            onClick = { onMove(index, index + 1) },
                            enabled = index < playlist.entries.lastIndex,
                            size = 32.dp,
                            iconSize = 18.dp,
                        )
                        FoliaIconButton(
                            icon = FoliaIcons.Close,
                            contentDescription = "从歌单移除",
                            onClick = { onRemove(ref.key) },
                            size = 32.dp,
                            iconSize = 16.dp,
                            tint = colors.error,
                        )
                    }
                }
                item { Spacer(Modifier.height(FoliaSpacing.xxl)) }
            }
        }
    }
}
