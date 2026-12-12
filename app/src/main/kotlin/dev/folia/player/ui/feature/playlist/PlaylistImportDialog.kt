package dev.folia.player.ui.feature.playlist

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 导入方式选择：本地文件，还是从在线平台直接转存。
 *
 * 单独一个弹窗而不是两个并列按钮：歌单墙上的位置有限，两个入口各占一张磁贴
 * 会让「导入」这件事看起来像两件事。
 */
@Composable
fun PlaylistImportChoiceDialog(
    onLocal: () -> Unit,
    onOnline: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(FoliaRadius.window))
                .background(colors.surface)
                .padding(FoliaSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            Text(
                "导入歌单",
                color = colors.primary,
                fontSize = FoliaType.rowEmphasis,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "本地文件支持 .folia / .m3u / .m3u8；也可以直接把平台账号里的歌单转存过来。",
                color = colors.textTertiary,
                fontSize = FoliaType.hint,
            )
            ChoiceRow(
                title = "从本地文件导入",
                subtitle = ".folia / .m3u / .m3u8",
                onClick = onLocal,
            )
            ChoiceRow(
                title = "从在线音源导入",
                subtitle = "网易云 / QQ 音乐 / 酷狗等平台的歌单",
                onClick = onOnline,
            )
        }
    }
}

@Composable
private fun ChoiceRow(title: String, subtitle: String, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(FoliaRadius.md))
            .background(colors.fill)
            .foliaClickable(onClick = onClick)
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
    ) {
        Text(title, color = colors.primary, fontSize = FoliaType.row)
        Text(subtitle, color = colors.textTertiary, fontSize = FoliaType.tag)
    }
}

/**
 * 在线歌单导入：选平台 → 列出该账号的歌单 → 点一张转存为 Folia 私有歌单。
 *
 * 转存后与平台脱钩（条目自带显示快照），平台歌单被删、账号退出都不影响这张歌单。
 */
@Composable
fun OnlineImportDialog(
    state: OnlineImportState,
    onSelectProvider: (String) -> Unit,
    onImport: (OnlinePlaylist) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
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
                FoliaIconButton(FoliaIcons.Close, "取消", onDismiss)
                Column(Modifier.weight(1f).padding(horizontal = FoliaSpacing.sm)) {
                    Text(
                        text = "从在线音源导入",
                        color = colors.primary,
                        fontSize = FoliaType.headline,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "转存后与平台脱钩，歌名和封面都会保留",
                        color = colors.textTertiary,
                        fontSize = FoliaType.hint,
                    )
                }
            }

            if (state.providers.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(FoliaSpacing.xl), contentAlignment = Alignment.Center) {
                    Text(
                        "还没有可导入的在线音源。先去设置里登录平台。",
                        color = colors.textTertiary,
                        fontSize = FoliaType.row,
                    )
                }
                return@Column
            }

            if (state.providers.size > 1) {
                LazyRow(
                    Modifier.fillMaxWidth().padding(vertical = FoliaSpacing.xs),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = FoliaSpacing.md),
                    horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
                ) {
                    items(state.providers, key = { it.id }) { provider ->
                        ProviderPill(
                            text = provider.name,
                            active = provider.id == state.providerId,
                            onClick = { onSelectProvider(provider.id) },
                        )
                    }
                }
            }

            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("正在读取歌单…", color = colors.textTertiary, fontSize = FoliaType.row)
                }

                state.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.error, color = colors.textSecondary, fontSize = FoliaType.row)
                }

                state.playlists.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("这个账号下没有歌单", color = colors.textTertiary, fontSize = FoliaType.row)
                }

                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(state.playlists, key = { "${it.providerId}:${it.id}" }) { playlist ->
                        OnlinePlaylistRow(
                            playlist = playlist,
                            importing = state.importingId == playlist.id,
                            locked = state.importingId != null,
                            onImport = { onImport(playlist) },
                        )
                    }
                    item { Spacer(Modifier.height(FoliaSpacing.xxl)) }
                }
            }
        }
    }
}

@Composable
private fun ProviderPill(text: String, active: Boolean, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    Text(
        text = text,
        color = if (active) colors.onAccent else colors.textSecondary,
        fontSize = FoliaType.row,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (active) colors.accent else colors.fill)
            .foliaClickable(onClick = onClick)
            .padding(horizontal = FoliaSpacing.md, vertical = 6.dp),
    )
}

@Composable
private fun OnlinePlaylistRow(
    playlist: OnlinePlaylist,
    importing: Boolean,
    locked: Boolean,
    onImport: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val coverUrl = playlist.coverUrl?.takeIf { it.isNotBlank() }
    Row(
        Modifier
            .fillMaxWidth()
            .foliaClickable(enabled = !locked, onClick = onImport)
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaCover(
            key = coverUrl ?: playlist.id,
            load = { coverUrl?.let { RemoteCoverLoader.load(it, 160) } },
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(FoliaRadius.md)),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        Column(Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = colors.primary,
                fontSize = FoliaType.row,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    if (playlist.trackCount > 0) append("${playlist.trackCount} 首")
                    playlist.creator?.takeIf { it.isNotBlank() }?.let {
                        if (isNotEmpty()) append(" · ")
                        append(it)
                    }
                },
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(FoliaSpacing.sm))
        FoliaTextButton(
            text = if (importing) "导入中…" else "导入",
            enabled = !locked,
            color = colors.onAccent,
            container = colors.accent,
            onClick = onImport,
        )
    }
}
