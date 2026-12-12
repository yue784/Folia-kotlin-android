package dev.folia.player.ui.feature.playlist

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.model.onlineEntryOf
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.foliaClickable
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
    val colors = FoliaTheme.colors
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
                        text = "添加曲目",
                        color = colors.primary,
                        fontSize = FoliaType.headline,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (tab == TAB_LOCAL) "从本地曲库里挑，可多选" else "搜索在线歌曲，可多选",
                        color = colors.textTertiary,
                        fontSize = FoliaType.hint,
                    )
                }
                FoliaTextButton(
                    text = if (selected.isEmpty()) "添加" else "添加 ${selected.size} 首",
                    enabled = selected.isNotEmpty(),
                    color = colors.onAccent,
                    container = colors.accent,
                    onClick = { onConfirm(selected.toList()) },
                )
            }

            // 来源切换：本地 / 在线。两个来源各自保留自己的关键词，来回切不丢输入。
            Row(
                Modifier.padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
            ) {
                SourceTab(text = "本地", active = tab == TAB_LOCAL) { tab = TAB_LOCAL }
                SourceTab(text = "在线", active = tab == TAB_ONLINE) {
                    tab = TAB_ONLINE
                }
            }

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
}

private const val TAB_LOCAL = 0
private const val TAB_ONLINE = 1

@Composable
private fun SourceTab(text: String, active: Boolean, onClick: () -> Unit) {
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
    val colors = FoliaTheme.colors
    FoliaTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = "搜索标题 / 歌手 / 专辑",
        modifier = Modifier.padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
    )

    if (rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = if (tracks.isEmpty()) "本地曲库是空的" else "没有匹配的曲目",
                color = colors.textTertiary,
                fontSize = FoliaType.row,
            )
        }
        return
    }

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
        item { Spacer(Modifier.height(FoliaSpacing.xxl)) }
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
    val colors = FoliaTheme.colors

    if (state.providers.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(FoliaSpacing.xl), contentAlignment = Alignment.Center) {
            Text(
                text = "没有可用的在线音源。先去设置里登录网易云 / QQ 音乐等平台，再回来加歌。",
                color = colors.textTertiary,
                fontSize = FoliaType.row,
            )
        }
        return
    }

    // 音源选择：换了音源就用同一关键词再搜一次，不用用户再点一下。
    if (state.providers.size > 1) {
        LazyRow(
            Modifier.fillMaxWidth().padding(vertical = FoliaSpacing.xs),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = FoliaSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
        ) {
            items(state.providers, key = { it.id }) { provider ->
                SourceTab(
                    text = provider.name,
                    active = provider.id == state.providerId,
                    onClick = { onSelectProvider(provider.id) },
                )
            }
        }
    }

    Row(
        Modifier.padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "搜索在线歌曲",
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(FoliaSpacing.xs))
        FoliaTextButton(
            text = "搜索",
            enabled = query.isNotBlank() && !state.loading,
            color = colors.onAccent,
            container = colors.accent,
            onClick = onSearch,
        )
    }

    when {
        state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("搜索中…", color = colors.textTertiary, fontSize = FoliaType.row)
        }

        state.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(state.error, color = colors.textSecondary, fontSize = FoliaType.row)
        }

        !state.searched -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("输入关键词，搜索这个平台上的歌", color = colors.textTertiary, fontSize = FoliaType.row)
        }

        state.results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有搜到", color = colors.textTertiary, fontSize = FoliaType.row)
        }

        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(state.results, key = { "${it.sourceRef.providerId}:${it.sourceRef.mediaId}" }) { song ->
                val ref = onlineEntryOf(song)
                val coverUrl = song.album?.coverUrl?.takeIf { it.isNotBlank() }
                PickRow(
                    coverKey = coverUrl ?: song.id,
                    loadCover = { coverUrl?.let { RemoteCoverLoader.load(it, 120) } },
                    title = song.name,
                    subtitle = song.artistText.ifBlank { "未知歌手" },
                    already = ref.key in existingKeys,
                    picked = selected.any { it.key == ref.key },
                    onToggle = { onToggleOnline(song) },
                )
            }
            item { Spacer(Modifier.height(FoliaSpacing.xxl)) }
        }
    }
}

/**
 * 一行可选曲目（本地与在线共用）。
 *
 * 封面用 [coverKey] 做缓存键：本地是专辑 id，在线是远端地址——
 * 两者都是「同一张图」的稳定标识，FoliaCover 只认 key 变化决定要不要重新取。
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
    Row(
        Modifier
            .fillMaxWidth()
            .foliaClickable(enabled = !already, onClick = onToggle)
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaCover(
            key = coverKey,
            load = loadCover,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(FoliaRadius.md)),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (already) colors.textTertiary else colors.primary,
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
        when {
            already -> Text("已在歌单", color = colors.textTertiary, fontSize = FoliaType.tag)
            picked -> Box(
                Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text("✓", color = colors.onAccent, fontSize = FoliaType.tag)
            }
            else -> Box(
                Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .border(1.dp, colors.line, RoundedCornerShape(percent = 50)),
            )
        }
    }
}
