package dev.folia.player.ui.feature.playlist

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaChipRow
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaLoadingState
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetButton
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.FoliaThemedDialog
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 导入方式选择：本地文件，还是从在线平台直接转存。
 *
 * 单独一个弹窗而不是两个并列按钮：歌单墙上的位置有限，两个入口各占一张磁贴
 * 会让「导入」这件事看起来像两件事。
 *
 * 按 major `ThemedDialog size="s"`：说明在上、两个选项是卡片里的列表行、底部「取消」。
 */
@Composable
fun PlaylistImportChoiceDialog(
    onLocal: () -> Unit,
    onOnline: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaThemedDialog(
        open = true,
        onDismissRequest = onDismiss,
        title = "导入歌单",
        description = "本地文件支持 .folia / .m3u / .m3u8；也可以直接把平台账号里的歌单转存过来。",
        size = FoliaSheetSize.S,
        footer = {
            FoliaSheetButton(text = "取消", onClick = onDismiss)
        },
    ) {
        FoliaListGroup(modifier = Modifier.fillMaxWidth()) {
            FoliaListRow(
                title = "从本地文件导入",
                subtitle = ".folia / .m3u / .m3u8",
                trailing = {
                    Icon(
                        imageVector = FoliaIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(16.dp),
                    )
                },
                onClick = onLocal,
            )
            FoliaListRow(
                title = "从在线音源导入",
                subtitle = "网易云 / QQ 音乐 / 酷狗等平台的歌单",
                trailing = {
                    Icon(
                        imageVector = FoliaIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(16.dp),
                    )
                },
                onClick = onOnline,
            )
        }
    }
}

/**
 * 在线歌单导入：选平台 → 列出该账号的歌单 → 点一张转存为 Folia 私有歌单。
 *
 * 转存后与平台脱钩（条目自带显示快照），平台歌单被删、账号退出都不影响这张歌单。
 *
 * 窗口按 major `ThemedDialog size="m" fill`：平台用 [FoliaChipRow]，歌单行用 [FoliaListRow]，
 * 行尾「导入」用 [FoliaButton]；导入进行中锁住其余行，防止连点。
 */
@Composable
fun OnlineImportDialog(
    state: OnlineImportState,
    onSelectProvider: (String) -> Unit,
    onImport: (OnlinePlaylist) -> Unit,
    onDismiss: () -> Unit,
) {
    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "从在线音源导入",
        subtitle = "转存后与平台脱钩，歌名和封面都会保留",
        size = FoliaSheetSize.M,
        fill = true,
        closeLabel = "取消",
    ) {
        if (state.providers.isEmpty()) {
            FoliaEmptyState(message = "还没有可导入的在线音源。先去设置里登录平台。")
            return@FoliaSheet
        }

        if (state.providers.size > 1) {
            FoliaChipRow(
                options = state.providers.map { it.id },
                selected = state.providerId,
                onSelect = onSelectProvider,
                label = { id -> state.providers.firstOrNull { it.id == id }?.name ?: id },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = FoliaSpacing.sm),
            )
        }

        when {
            state.loading -> FoliaLoadingState(label = "正在读取歌单…")

            state.error != null -> FoliaEmptyState(message = state.error)

            state.playlists.isEmpty() -> FoliaEmptyState(message = "这个账号下没有歌单")

            else -> FoliaListGroup(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(
                        state.playlists,
                        key = { "${it.providerId}:${it.id}" },
                    ) { playlist ->
                        OnlinePlaylistRow(
                            playlist = playlist,
                            importing = state.importingId == playlist.id,
                            locked = state.importingId != null,
                            onImport = { onImport(playlist) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlinePlaylistRow(
    playlist: OnlinePlaylist,
    importing: Boolean,
    locked: Boolean,
    onImport: () -> Unit,
) {
    val coverUrl = playlist.coverUrl?.takeIf { it.isNotBlank() }
    val subtitle = buildString {
        if (playlist.trackCount > 0) append("${playlist.trackCount} 首")
        playlist.creator?.takeIf { it.isNotBlank() }?.let {
            if (isNotEmpty()) append(" · ")
            append(it)
        }
    }
    FoliaListRow(
        title = playlist.name,
        subtitle = subtitle,
        leading = {
            FoliaCover(
                key = coverUrl ?: playlist.id,
                // 只有远端 URL（无本地专辑 id）：直接走共享 CoverRepository（D4 同一份缓存）。
                load = { coverUrl?.let { CoverRepository.loadUrl(it, 160) } },
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(FoliaRadius.md)),
            )
        },
        trailing = {
            FoliaButton(
                text = if (importing) "导入中…" else "导入",
                variant = FoliaButtonVariant.Primary,
                enabled = !locked,
                onClick = onImport,
            )
        },
        onClick = onImport,
        enabled = !locked,
    )
}
