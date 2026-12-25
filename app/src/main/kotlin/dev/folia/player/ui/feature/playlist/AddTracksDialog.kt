package dev.folia.player.ui.feature.playlist

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.model.onlineEntryOf
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaCheckbox
import dev.folia.player.ui.kit.FoliaChipRow
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaListGroup
import dev.folia.player.ui.kit.FoliaListRow
import dev.folia.player.ui.kit.FoliaLoadingState
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetButton
import dev.folia.player.ui.kit.FoliaSheetButtonVariant
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 从曲库或在线音源往歌单里加歌。
 *
 * 歌单详情页必须有这个入口：否则「新建歌单」只能建出空壳，用户唯一的加歌途径是
 * 去搜索结果里逐首点「加入歌单」，等于把歌单功能做成了只读展示。
 *
 * 两个来源共用一份选择集：本地曲目与在线曲目可以混选，确认时一次性提交
 * （[PlaylistEntryRef] 已经是跨来源的稳定身份，界面不必分两次写）。
 * 已在歌单里的曲目仍然列出但不可选——直接过滤掉会让人以为「曲库里没有这首歌」。
 *
 * 窗口按 major 的 `ThemedDialog size="m" fill`（600 宽、列表自己滚、底部固定「取消 / 添加」）；
 * 来源切换用 [FoliaSegmented]，音源用 [FoliaChipRow]，列表行与勾选用 [FoliaListRow] / [FoliaCheckbox]。
 */
@Composable
fun AddTracksDialog(
    tracks: List<Track>,
    existingKeys: Set<String>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onlineState: OnlineSearchState,
    onSelectOnlineProvider: (String) -> Unit,
    onSearchOnline: (providerId: String, query: String) -> Unit,
    onConfirm: (List<PlaylistEntryRef>) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(TAB_LOCAL) }
    var localQuery by rememberSaveable { mutableStateOf("") }
    var onlineQuery by rememberSaveable { mutableStateOf("") }
    val selected = remember { mutableStateListOf<PlaylistEntryRef>() }

    val localRows = remember(tracks, localQuery) {
        val keyword = localQuery.trim()
        if (keyword.isEmpty()) {
            tracks
        } else {
            tracks.filter { track ->
                track.title.contains(keyword, ignoreCase = true) ||
                    track.artist.contains(keyword, ignoreCase = true) ||
                    track.album.contains(keyword, ignoreCase = true)
            }
        }
    }

    fun toggle(ref: PlaylistEntryRef) {
        val index = selected.indexOfFirst { it.key == ref.key }
        if (index >= 0) selected.removeAt(index) else selected.add(ref)
    }

    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "添加曲目",
        subtitle = if (tab == TAB_LOCAL) "从本地曲库里挑，可多选" else "搜索在线歌曲，可多选",
        size = FoliaSheetSize.M,
        fill = true,
        closeLabel = "取消",
        footer = {
            FoliaSheetButton(text = "取消", onClick = onDismiss)
            FoliaSheetButton(
                text = if (selected.isEmpty()) "添加" else "添加 ${selected.size} 首",
                onClick = { onConfirm(selected.toList()) },
                variant = FoliaSheetButtonVariant.Primary,
                enabled = selected.isNotEmpty(),
            )
        },
    ) {
        // 来源切换：本地 / 在线。两个来源各自保留自己的关键词，来回切不丢输入。
        FoliaSegmented(
            options = listOf(TAB_LOCAL, TAB_ONLINE),
            selected = tab,
            onSelect = { tab = it },
            label = { if (it == TAB_LOCAL) "本地" else "在线" },
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = FoliaSpacing.sm),
        )

        when (tab) {
            TAB_LOCAL -> LocalSource(
                query = localQuery,
                onQueryChange = { localQuery = it },
                tracks = tracks,
                rows = localRows,
                selected = selected,
                existingKeys = existingKeys,
                loadCover = loadCover,
                onToggleLocal = { trackId -> toggle(PlaylistEntryRef.Local(trackId)) },
            )

            else -> OnlineSource(
                state = onlineState,
                query = onlineQuery,
                onQueryChange = { onlineQuery = it },
                selected = selected,
                existingKeys = existingKeys,
                onSelectProvider = onSelectOnlineProvider,
                onSearch = { onSearchOnline(onlineState.providerId, onlineQuery) },
                onToggleOnline = { song -> toggle(onlineEntryOf(song)) },
            )
        }
    }
}

private const val TAB_LOCAL = 0
private const val TAB_ONLINE = 1

@Composable
private fun LocalSource(
    query: String,
    onQueryChange: (String) -> Unit,
    tracks: List<Track>,
    rows: List<Track>,
    selected: List<PlaylistEntryRef>,
    existingKeys: Set<String>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onToggleLocal: (String) -> Unit,
) {
    FoliaTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = "搜索标题 / 歌手 / 专辑",
        leadingIcon = FoliaIcons.Search,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = FoliaSpacing.sm),
    )

    if (rows.isEmpty()) {
        FoliaEmptyState(
            message = if (tracks.isEmpty()) "本地曲库是空的" else "没有匹配的曲目",
        )
        return
    }

    FoliaListGroup(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows, key = { it.id }) { track ->
                val ref = PlaylistEntryRef.Local(track.id)
                PickRow(
                    coverKey = track.albumId,
                    loadCover = {
                        track.albumId.takeIf { it >= 0 }?.let { loadCover(it, 120) }
                    },
                    title = track.title,
                    subtitle = track.displaySubtitle,
                    already = ref.key in existingKeys,
                    picked = selected.any { it.key == ref.key },
                    onToggle = { onToggleLocal(track.id) },
                )
            }
        }
    }
}

@Composable
private fun OnlineSource(
    state: OnlineSearchState,
    query: String,
    onQueryChange: (String) -> Unit,
    selected: List<PlaylistEntryRef>,
    existingKeys: Set<String>,
    onSelectProvider: (String) -> Unit,
    onSearch: () -> Unit,
    onToggleOnline: (OnlineSong) -> Unit,
) {
    if (state.providers.isEmpty()) {
        FoliaEmptyState(
            message = "没有可用的在线音源。先去设置里登录网易云 / QQ 音乐等平台，再回来加歌。",
        )
        return
    }

    // 音源选择：换了音源就用同一关键词再搜一次，不用用户再点一下。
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "搜索在线歌曲",
            leadingIcon = FoliaIcons.Search,
            onDone = onSearch,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        FoliaButton(
            text = "搜索",
            variant = FoliaButtonVariant.Primary,
            enabled = query.isNotBlank() && !state.loading,
            onClick = onSearch,
        )
    }

    when {
        state.loading -> FoliaLoadingState(label = "搜索中…")

        state.error != null -> FoliaEmptyState(message = state.error)

        !state.searched -> FoliaEmptyState(message = "输入关键词，搜索这个平台上的歌")

        state.results.isEmpty() -> FoliaEmptyState(message = "没有搜到")

        else -> FoliaListGroup(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(
                    state.results,
                    key = { "${it.sourceRef.providerId}:${it.sourceRef.mediaId}" },
                ) { song ->
                    val ref = onlineEntryOf(song)
                    val coverUrl = song.album?.coverUrl?.takeIf { it.isNotBlank() }
                    PickRow(
                        coverKey = coverUrl ?: song.id,
                        // 在线搜索结果只有远端 URL（没有本地专辑 id）：直接走共享 CoverRepository
                        // （D4 同一份缓存/去重，与首页、集合墙、详情页的同一 URL 命中同一 key）。
                        loadCover = { coverUrl?.let { CoverRepository.loadUrl(it, 120) } },
                        title = song.name,
                        subtitle = song.artistText.ifBlank { "未知歌手" },
                        already = ref.key in existingKeys,
                        picked = selected.any { it.key == ref.key },
                        onToggle = { onToggleOnline(song) },
                    )
                }
            }
        }
    }
}

/**
 * 一行可选曲目（本地与在线共用）。
 *
 * 封面用 [coverKey] 做缓存键：本地是专辑 id，在线是远端地址——
 * 两者都是「同一张图」的稳定标识，FoliaCover 只认 key 变化决定要不要重新取。
 * 已在歌单的行不响应点击、不画勾选圈，只在尾部写明「已在歌单」。
 */
@Composable
private fun PickRow(
    coverKey: Any,
    loadCover: suspend () -> Bitmap?,
    title: String,
    subtitle: String,
    already: Boolean,
    picked: Boolean,
    onToggle: () -> Unit,
) {
    val colors = FoliaTheme.colors
    FoliaListRow(
        title = title,
        subtitle = subtitle,
        titleColor = if (already) colors.textTertiary else null,
        leading = {
            FoliaCover(
                key = coverKey,
                load = loadCover,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(FoliaRadius.md)),
            )
        },
        trailing = {
            if (already) {
                Text("已在歌单", color = colors.textTertiary, fontSize = FoliaType.tag)
            } else {
                FoliaCheckbox(checked = picked, onCheckedChange = { onToggle() })
            }
        },
        onClick = if (already) null else onToggle,
    )
}
