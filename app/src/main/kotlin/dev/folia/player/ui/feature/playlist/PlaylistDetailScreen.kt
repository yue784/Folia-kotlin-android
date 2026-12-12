package dev.folia.player.ui.feature.playlist

import android.graphics.Bitmap
import android.widget.Toast
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.data.FoliaPlaylistImporter
import dev.folia.domain.ponder.PonderAnchorIds
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.player.integration.OnlineCoverStore
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.feature.ponder.ponderAnchor
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 歌单详情：本地与在线条目混排，点任意一行从那一行开始整单播放。
 *
 * 混排能播，是因为引擎的队列本来就按每条 Track 的 uri 分流（本地 `content://`、
 * 在线 `folia-online://`），不需要为歌单再造一条「先本地后在线」的假队列。
 */
@Composable
fun PlaylistDetailScreen(
    playlistId: String,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    viewModel: PlaylistViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val onlineSearch by viewModel.onlineSearch.collectAsStateWithLifecycle()

    var renameOpen by rememberSaveable { mutableStateOf(false) }
    var addOpen by rememberSaveable { mutableStateOf(false) }
    var manageOpen by rememberSaveable { mutableStateOf(false) }
    var editTracksOpen by rememberSaveable { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<FoliaPlaylistEntry?>(null) }

    LaunchedEffect(playlistId) { viewModel.open(playlistId) }
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        if (message != null) viewModel.clearMessage()
    }

    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val playlist = detail
    val queue = remember(playlist, tracksById) {
        playlist?.let { buildQueue(it.entries, tracksById) } ?: QueueSnapshot(emptyList(), emptyMap())
    }

    val exportFolia = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri: Uri? ->
        if (uri != null && playlist != null) {
            viewModel.exportTo(uri, playlist, FoliaPlaylistImporter.ExportFormat.FOLIA)
        }
    }
    val exportM3u = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri: Uri? ->
        if (uri != null && playlist != null) {
            viewModel.exportTo(uri, playlist, FoliaPlaylistImporter.ExportFormat.M3U)
        }
    }
    var exportOpen by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.sm, vertical = FoliaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaIconButton(FoliaIcons.ArrowBack, "返回", onBack)
            Column(Modifier.weight(1f).padding(horizontal = FoliaSpacing.sm)) {
                Text(
                    text = playlist?.name ?: "歌单",
                    color = colors.primary,
                    fontSize = FoliaType.headline,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append("${playlist?.entryCount ?: 0} 首")
                        playlist?.origin?.let { append(" · 来自 ${it.providerId}") }
                    },
                    color = colors.textTertiary,
                    fontSize = FoliaType.hint,
                )
            }
            // 「我喜欢的音乐」不能删，但曲目照样要能整理：入口一律给，删不删由菜单判断。
            if (playlist != null) {
                FoliaIconButton(FoliaIcons.MoreVert, "更多", onClick = { manageOpen = true })
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = FoliaSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaTextButton(
                text = "播放全部",
                onClick = {
                    if (queue.tracks.isNotEmpty()) onPlay(queue.tracks, 0)
                },
                enabled = queue.tracks.isNotEmpty(),
                color = colors.onAccent,
                container = colors.accent,
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            FoliaTextButton(text = "添加", onClick = { addOpen = true }, enabled = playlist != null)
            Spacer(Modifier.weight(1f))
            FoliaTextButton(text = "导出", onClick = { exportOpen = true }, enabled = playlist != null)
        }

        if (busy) {
            Text(
                text = "处理中…",
                color = colors.textTertiary,
                fontSize = FoliaType.hint,
                modifier = Modifier.padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
            )
        }

        if (playlist == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在读取歌单…", color = colors.textTertiary, fontSize = FoliaType.row)
            }
        } else if (playlist.entries.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(FoliaSpacing.xl), contentAlignment = Alignment.Center) {
                Text(
                    "歌单还是空的。点上面的「添加」从本地曲库挑歌，或在搜索结果里「加入歌单」。",
                    color = colors.textTertiary,
                    fontSize = FoliaType.row,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().ponderAnchor(PonderAnchorIds.PLAYLIST_LIST),
            ) {
                itemsIndexed(playlist.entries, key = { _, entry -> entry.ref.key }) { index, entry ->
                    val start = queue.startIndex[entry.ref.key]
                    PlaylistRow(
                        entry = entry,
                        track = (entry.ref as? PlaylistEntryRef.Local)?.let { tracksById[it.trackId] },
                        loadCover = loadCover,
                        onPlay = {
                            if (start != null) onPlay(queue.tracks, start)
                        },
                        onMenu = { menuFor = entry },
                    )
                }
                item { Spacer(Modifier.height(FoliaSpacing.xxl)) }
            }
        }
    }

    if (manageOpen && playlist != null) {
        PlaylistManageDialog(
            canDelete = !playlist.isFavorite,
            onAdd = { addOpen = true },
            onManageTracks = { editTracksOpen = true },
            onExport = { exportOpen = true },
            onRename = { renameOpen = true },
            onDelete = {
                viewModel.delete(playlist.id)
                onBack()
            },
            onDismiss = { manageOpen = false },
        )
    }

    if (editTracksOpen && playlist != null) {
        PlaylistTrackEditorDialog(
            playlist = playlist,
            tracks = tracks,
            loadCover = loadCover,
            onMove = { from, to -> viewModel.moveEntry(playlist.id, from, to) },
            onRemove = { key -> viewModel.removeEntry(playlist.id, key) },
            onDismiss = { editTracksOpen = false },
        )
    }

    if (renameOpen && playlist != null) {
        PlaylistNameDialog(
            title = "重命名歌单",
            initial = playlist.name,
            confirmText = "保存",
            onConfirm = { name ->
                viewModel.rename(playlist.id, name)
                renameOpen = false
            },
            // 删除歌单在「更多」菜单里：改名弹窗里再放一个删除，容易误触。
            onDelete = null,
            onDismiss = { renameOpen = false },
        )
    }

    if (addOpen && playlist != null) {
        // 每次打开都重读音源清单：设置里可能刚登录了某个平台。
        LaunchedEffect(Unit) { viewModel.prepareOnlineSearch() }
        AddTracksDialog(
            tracks = tracks,
            existingKeys = playlist.entries.map { it.ref.key }.toSet(),
            loadCover = loadCover,
            onlineState = onlineSearch,
            onSelectOnlineProvider = { providerId ->
                viewModel.searchOnline(providerId, onlineSearch.query)
            },
            onSearchOnline = { providerId, query -> viewModel.searchOnline(providerId, query) },
            onConfirm = { refs ->
                addOpen = false
                viewModel.addEntries(playlist.id, refs)
            },
            onDismiss = { addOpen = false },
        )
    }

    if (exportOpen && playlist != null) {
        PlaylistExportDialog(
            onFolia = {
                exportOpen = false
                exportFolia.launch("${playlist.name}.folia")
            },
            onM3u = {
                exportOpen = false
                exportM3u.launch("${playlist.name}.m3u")
            },
            onDismiss = { exportOpen = false },
        )
    }

    menuFor?.let { entry ->
        val index = playlist?.entries?.indexOf(entry) ?: -1
        AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text("条目操作", color = colors.primary, fontSize = FoliaType.rowEmphasis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(FoliaSpacing.xs)) {
                    FoliaTextButton(
                        text = "上移",
                        enabled = index > 0,
                        onClick = {
                            playlist?.let { viewModel.moveEntry(it.id, index, index - 1) }
                            menuFor = null
                        },
                    )
                    FoliaTextButton(
                        text = "下移",
                        enabled = index >= 0 && index < (playlist?.entries?.lastIndex ?: -1),
                        onClick = {
                            playlist?.let { viewModel.moveEntry(it.id, index, index + 1) }
                            menuFor = null
                        },
                    )
                    FoliaTextButton(
                        text = "从歌单移除",
                        color = colors.error,
                        onClick = {
                            playlist?.let { viewModel.removeEntry(it.id, entry.ref.key) }
                            menuFor = null
                        },
                    )
                }
            },
            confirmButton = {
                FoliaTextButton(text = "取消", onClick = { menuFor = null })
            },
        )
    }
}

internal data class QueueSnapshot(
    val tracks: List<Track>,
    /** 条目 key → 在 [tracks] 里的下标。 */
    val startIndex: Map<String, Int>,
)

internal fun buildQueue(
    entries: List<FoliaPlaylistEntry>,
    tracksById: Map<String, Track>,
): QueueSnapshot {
    val tracks = ArrayList<Track>(entries.size)
    val index = HashMap<String, Int>(entries.size)
    entries.forEach { entry ->
        val track = when (val ref = entry.ref) {
            is PlaylistEntryRef.Local -> tracksById[ref.trackId]
            is PlaylistEntryRef.Online -> {
                val cover = ref.coverUrl?.takeIf { it.isNotBlank() }
                Track(
                    id = "online:${ref.providerId}:${ref.mediaId}",
                    uri = OnlineTrackUri.build(
                        providerId = ref.providerId,
                        mediaId = ref.mediaId,
                        extra = ref.providerData,
                        meta = OnlineTrackUri.Meta(
                            title = ref.title,
                            artist = ref.artist,
                            album = ref.album,
                            durationMs = ref.durationMs,
                        ),
                    ),
                    title = ref.title.ifBlank { "未知歌曲" },
                    artist = ref.artist.ifBlank { "未知歌手" },
                    album = ref.album,
                    durationMs = ref.durationMs,
                    albumId = cover?.let(OnlineCoverStore::albumIdFor) ?: -1L,
                    coverUrl = cover,
                )
            }
        } ?: return@forEach
        index[entry.ref.key] = tracks.size
        tracks += track
    }
    return QueueSnapshot(tracks, index)
}

@Composable
private fun PlaylistRow(
    entry: FoliaPlaylistEntry,
    track: Track?,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: () -> Unit,
    onMenu: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val ref = entry.ref
    val title = when (ref) {
        is PlaylistEntryRef.Local -> track?.title ?: "（曲库中找不到这首）"
        is PlaylistEntryRef.Online -> ref.title.ifBlank { "未知歌曲" }
    }
    val subtitle = when (ref) {
        is PlaylistEntryRef.Local -> track?.artist.orEmpty()
        is PlaylistEntryRef.Online -> ref.artist.ifBlank { ref.providerId }
    }
    val coverUrl = (ref as? PlaylistEntryRef.Online)?.coverUrl

    Row(
        Modifier
            .fillMaxWidth()
            .foliaClickable(onClick = onPlay)
            .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaCover(
            key = coverUrl ?: track?.albumId,
            load = {
                if (coverUrl != null) {
                    RemoteCoverLoader.load(coverUrl, 160)
                } else {
                    track?.albumId?.takeIf { it >= 0 }?.let { loadCover(it, 160) }
                }
            },
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(FoliaRadius.md)),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.primary,
                fontSize = FoliaType.row,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ref is PlaylistEntryRef.Online) {
                    Text(
                        text = ref.providerId,
                        color = colors.accent,
                        fontSize = FoliaType.tag,
                    )
                    Text(" · ", color = colors.textTertiary, fontSize = FoliaType.tag)
                }
                Text(
                    text = subtitle,
                    color = colors.textTertiary,
                    fontSize = FoliaType.tag,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        FoliaIconButton(FoliaIcons.MoreVert, "条目操作", onClick = onMenu, size = 32.dp)
    }
}
