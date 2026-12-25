package dev.folia.player.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaSheetButton
import dev.folia.player.ui.kit.FoliaSheetButtonVariant
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.FoliaThemedDialog
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/** 歌单超过这么多个才出搜索框（对齐 major `PlaylistSelectionDialog` 的 `SEARCH_THRESHOLD`）。 */
private const val PLAYLIST_SEARCH_THRESHOLD = 6

/**
 * 「加入歌单」选择器。
 *
 * 只负责选目标 / 起名字，不负责写入：写入走 [dev.folia.player.ui.feature.playlist.PlaylistViewModel]，
 * 由它统一给出「已加入 / 已在歌单里」的结果。这样搜索页、集合页、播放页三个入口
 * 不需要各自再写一遍去重逻辑。
 *
 * 「已在」不再在列表上逐项判断：摘要不含条目，为了显示这两个字去读每张歌单的全部条目
 * 会让弹窗卡一下。重复由仓储的唯一索引兜底，结果通过一次性提示告诉用户。
 *
 * 形态对齐 major `PlaylistSelectionDialog` / `AddToPlaylistHost`：`m` 弹窗，标题 + 要加入的歌名，
 * 歌单多时顶部搜索；歌单是卡片列表（「我喜欢的音乐」红心、其余封面/占位图标 + 首数 + 加号），
 * 底部整宽「新建歌单」；新建时就地换成单行输入 + 底部「取消 / 创建」（只有这一张歌单时直接进新建）。
 */
@Composable
fun PlaylistPickerDialog(
    title: String,
    playlists: List<FoliaPlaylistSummary>,
    onAdd: (playlistId: String) -> Unit,
    onCreate: (name: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    var creating by rememberSaveable { mutableStateOf(playlists.isEmpty()) }
    var name by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val fieldFocus = remember { FocusRequester() }
    val trimmed = name.trim()
    val keyword = query.trim()
    val shown = if (keyword.isEmpty()) {
        playlists
    } else {
        playlists.filter { it.name.contains(keyword, ignoreCase = true) }
    }
    val fieldLabel = "歌单名称"

    LaunchedEffect(creating) {
        if (creating) runCatching { fieldFocus.requestFocus() }
    }

    fun submit() {
        if (trimmed.isNotEmpty()) onCreate(trimmed)
    }

    FoliaThemedDialog(
        open = true,
        onDismissRequest = onDismiss,
        title = if (creating) "新建歌单" else "加入歌单",
        description = if (creating) null else title,
        size = FoliaSheetSize.M,
        autoFocus = false,
        footer = {
            FoliaSheetButton(
                text = "取消",
                onClick = onDismiss,
            )
            if (creating) {
                FoliaSheetButton(
                    text = "创建",
                    onClick = { submit() },
                    variant = FoliaSheetButtonVariant.Primary,
                    enabled = trimmed.isNotEmpty(),
                )
            }
        },
    ) {
        if (creating) {
            FoliaTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = fieldLabel,
                height = 36.dp,
                onDone = { submit() },
                contentDescription = fieldLabel,
                focusRequester = fieldFocus,
            )
        } else {
            Column(Modifier.fillMaxWidth()) {
                if (playlists.size > PLAYLIST_SEARCH_THRESHOLD) {
                    FoliaTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索歌单",
                        leadingIcon = FoliaIcons.Search,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = FoliaSpacing.sm),
                    )
                }
                if (shown.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (keyword.isEmpty()) "还没有歌单" else "没有匹配的歌单",
                            color = colors.textTertiary,
                            fontSize = FoliaType.row,
                        )
                    }
                } else {
                    FoliaListGroup(modifier = Modifier.fillMaxWidth()) {
                        shown.forEach { playlist ->
                            FoliaListRow(
                                title = playlist.name,
                                subtitle = "${playlist.entryCount} 首",
                                titleWeight = if (playlist.isFavorite) FontWeight.SemiBold else FontWeight.Normal,
                                leading = { PlaylistThumb(playlist) },
                                trailing = {
                                    Icon(
                                        imageVector = FoliaIcons.Add,
                                        contentDescription = null,
                                        tint = colors.textTertiary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                onClick = { onAdd(playlist.id) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(FoliaSpacing.sm))
                FoliaButton(
                    text = "新建歌单",
                    icon = FoliaIcons.Add,
                    variant = FoliaButtonVariant.Fill,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        query = ""
                        creating = true
                    },
                )
            }
        }
    }
}

/** 歌单缩略图：「我喜欢的音乐」是红心，其它有远端封面就取，没有就用列表图标占位（对齐 major `Thumb`）。 */
@Composable
private fun PlaylistThumb(playlist: FoliaPlaylistSummary) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(FoliaRadius.md)
    if (playlist.isFavorite) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(shape)
                .background(colors.accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = FoliaIcons.Favorite,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
        }
        return
    }
    val coverUrl = playlist.coverUrl?.takeIf { it.isNotBlank() }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(shape)
            .background(colors.fill2),
        contentAlignment = Alignment.Center,
    ) {
        if (coverUrl != null) {
            FoliaCover(
                key = coverUrl,
                // 只有远端 URL（无本地专辑 id）：直接走共享 CoverRepository（D4 同一份缓存）。
                load = { CoverRepository.loadUrl(coverUrl, 120) },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = FoliaIcons.QueueMusic,
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
