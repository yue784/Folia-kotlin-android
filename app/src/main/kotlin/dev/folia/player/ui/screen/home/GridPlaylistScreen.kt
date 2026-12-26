package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.data.FoliaPlaylistImporter
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.model.toOnlineSong
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.ui.feature.hexgrid.view.HexGridChrome
import dev.folia.player.ui.feature.playlist.AddTracksDialog
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistExportDialog
import dev.folia.player.ui.feature.playlist.PlaylistTrackEditorDialog
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.playlist.QueueSnapshot
import dev.folia.player.ui.feature.playlist.buildQueue
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaLoadingState
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 网格主题的 Folia 歌单详情墙：把歌单详情接到六边形集合墙（[CollectionScreen]）。
 *
 * 与墙面皮肤（`BravaisPlaylistScreen`）共用同一份数据/写入链路（PlaylistViewModel / buildQueue / 弹窗），不另建读取或缓存：
 * - `PlaylistViewModel`：`detail` 读取、改名、删除、加曲（`addEntries`）、移除（`removeEntry`）、
 *   调序（`moveEntry`）、导出（`exportTo`）、在线搜索（`prepareOnlineSearch` / `searchOnline`）；
 * - `buildQueue`（`PlaylistQueue.kt`）：条目 → 可播放队列（本地引用查曲库，在线条目用快照现造 Track）；
 * - `AddTracksDialog` / `PlaylistTrackEditorDialog` / `PlaylistExportDialog` 与列表皮肤同一套弹窗；
 * - 速记簿沿用 [CollectionScreen] 的全局 `LocalScratchpadHost` 兜底、收藏到歌单沿用 `PlaylistPickerDialog`，
 *   写回歌单时用 `playlistEntryTargetFor` 保住在线条目的在线引用。
 *
 * 歌单专属动作通过 CollectionScreen 的可选回调接入：改名、删除（确认后回退）、加入曲目、调整顺序、
 * 导出 .folia / M3U、重新拉取、移除曲目（「管理曲目」编辑模式）。「我喜欢的音乐」不提供删除。
 * 详情未就绪 / 没有可播放曲目时显示同一套 Chrome 的返回与空态（添加曲目 / 管理曲目）。
 */
@Composable
fun GridPlaylistScreen(
    playlistId: String,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onEnqueue: ((List<Track>) -> Unit)? = null,
    onOpenPlayer: () -> Unit = {},
    currentTrackId: String? = null,
    isPlaying: Boolean = false,
    onTogglePlayback: (() -> Unit)? = null,
    onOpenCommands: (() -> Unit)? = null,
    onOpenAccount: (() -> Unit)? = null,
    accountAvatarUrl: String? = null,
    accountSignedIn: Boolean = false,
    viewModel: PlaylistViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val context = LocalContext.current
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val onlineSearch by viewModel.onlineSearch.collectAsStateWithLifecycle()
    // 只认当前 playlistId 的详情：VM 里可能还留着上一张歌单。
    val playlist = detail?.takeIf { it.id == playlistId }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    // 与列表皮肤同一个队列规则：本地引用查曲库、在线条目用条目快照现造 Track；本地缺失条目跳过。
    val queue = remember(playlist, tracksById) {
        playlist?.let { buildQueue(it.entries, tracksById) } ?: QueueSnapshot(emptyList(), emptyMap())
    }
    // 条目 key ↔ 队列下标：buildQueue 会跳过缺失的本地条目，不能直接拿 entries 下标当队列下标。
    val entryKeyByIndex: List<String?> = remember(queue) {
        val keys = arrayOfNulls<String>(queue.tracks.size)
        queue.startIndex.forEach { (key, index) -> if (index in keys.indices) keys[index] = key }
        keys.toList()
    }
    // 曲目 → 歌单条目 key（移除/写回歌单用）；同一首歌在歌单里不重复（仓储按条目 key 去重）。
    val keyForTrack: (Track) -> String? = { track ->
        entryKeyByIndex.getOrNull(queue.tracks.indexOfFirst { it.id == track.id })
    }
    // 曲目 → 写回歌单的条目目标：本地条目保持本地引用，在线条目用 toOnlineSong() 保持在线引用。
    val targetForTrack: (Track) -> PlaylistAddTarget = { track ->
        val key = keyForTrack(track)
        val ref = playlist?.entries?.firstOrNull { it.ref.key == key }?.ref
        when (ref) {
            is PlaylistEntryRef.Online -> PlaylistAddTarget.Online(ref.toOnlineSong())
            else -> PlaylistAddTarget.Local(track)
        }
    }

    var addOpen by rememberSaveable(playlistId) { mutableStateOf(false) }
    var editTracksOpen by rememberSaveable(playlistId) { mutableStateOf(false) }
    var exportOpen by rememberSaveable(playlistId) { mutableStateOf(false) }
    // 删除成功（detail 变空）后才回退：删除失败（如「我喜欢的音乐」）留在原页并出提示。
    var deleteRequested by rememberSaveable(playlistId) { mutableStateOf(false) }

    LaunchedEffect(playlistId) { viewModel.open(playlistId) }
    LaunchedEffect(addOpen) { if (addOpen) viewModel.prepareOnlineSearch() }
    // 详情未就绪 / 空歌单时 CollectionScreen 不在组合里：由本屏负责把 PlaylistViewModel 的一次性提示
    // 弹出来（墙在时由 CollectionScreen 的同一个 effect 处理，避免两条 Toast）。
    val wallShown = playlist != null && queue.tracks.isNotEmpty()
    if (!wallShown) {
        LaunchedEffect(message) {
            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            if (message != null) viewModel.clearMessage()
        }
    }
    LaunchedEffect(playlist, deleteRequested) {
        if (deleteRequested && playlist == null) {
            deleteRequested = false
            onBack()
        }
    }

    val exportFolia = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val current = playlist
        if (uri != null && current != null) {
            viewModel.exportTo(uri, current, FoliaPlaylistImporter.ExportFormat.FOLIA)
        }
    }
    val exportM3u = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri ->
        val current = playlist
        if (uri != null && current != null) {
            viewModel.exportTo(uri, current, FoliaPlaylistImporter.ExportFormat.M3U)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        // 先判空再用（用 if/else 而不是 when，让可空局部值稳定地收窄成非空）。
        val loaded = playlist
        if (loaded == null) {
            FoliaLoadingState(label = "正在读取歌单…", modifier = Modifier.fillMaxSize())
            HexGridChrome(title = "歌单", subtitle = "", onBack = onBack)
        } else if (queue.tracks.isEmpty()) {
            // 空歌单 / 条目都找不到可播放曲目：与列表皮肤同一口径，保留返回与添加入口。
            val entriesEmpty = loaded.entries.isEmpty()
            FoliaEmptyState(
                message = if (entriesEmpty) "这张歌单还没有曲目" else "这张歌单里没有可播放的曲目",
                actionLabel = if (entriesEmpty) "添加曲目" else "管理曲目",
                onAction = {
                    if (entriesEmpty) addOpen = true else editTracksOpen = true
                },
                modifier = Modifier.fillMaxSize(),
            )
            HexGridChrome(
                title = loaded.name,
                subtitle = playlistSubtitle(loaded.origin?.providerId),
                onBack = onBack,
            )
        } else {
            val current = loaded
                val card = remember(current, queue) {
                    HomeCard(
                        id = current.id,
                        name = current.name,
                        type = HomeCardType.PLAYLIST,
                        // 条目顺序 = 队列顺序；CollectionScreen 按 trackIds 解析（本地/在线混排都在 queue.tracks 里）。
                        trackIds = queue.tracks.map { it.id },
                        trackCount = queue.tracks.size,
                        description = current.origin?.providerId?.takeIf { it.isNotBlank() }
                            ?.let { "来自 $it" }
                            .orEmpty(),
                        playlistId = current.id,
                    )
                }
                CollectionScreen(
                    card = card,
                    // 集合页的曲库输入 = 歌单队列（本地曲目是曲库 Track，在线条目是 buildQueue 造的 Track）。
                    tracks = queue.tracks,
                    loadCover = loadCover,
                    onBack = onBack,
                    onPlay = onPlay,
                    currentTrackId = currentTrackId,
                    onPlayShuffled = null,
                    onEnqueue = onEnqueue,
                    onOpenCommands = onOpenCommands,
                    onOpenPlayer = onOpenPlayer,
                    onOpenAccount = onOpenAccount,
                    accountAvatarUrl = accountAvatarUrl,
                    accountSignedIn = accountSignedIn,
                    isPlaying = isPlaying,
                    onTogglePlayback = onTogglePlayback,
                    // 写回歌单时保住条目原类型（在线条目仍写在线引用）。
                    playlistEntryTargetFor = targetForTrack,
                    onRenameCollection = { name -> viewModel.rename(playlistId, name) },
                    onReloadCollection = { viewModel.refreshDetail(playlistId) },
                    // 「我喜欢的音乐」不能删：不传回调，信息面板就不画删除钮（与列表皮肤一致）。
                    onDeleteCollection = if (!current.isFavorite) {
                        {
                            deleteRequested = true
                            viewModel.delete(playlistId)
                        }
                    } else {
                        null
                    },
                    // 「管理曲目」编辑模式：卡面 / 侧栏的移除钮按条目 key 写回 PlaylistViewModel。
                    onRemoveTrack = { track ->
                        keyForTrack(track)?.let { key -> viewModel.removeEntry(playlistId, key) }
                    },
                    onAddTracks = { addOpen = true },
                    onEditOrder = { editTracksOpen = true },
                    onExportCollection = { exportOpen = true },
                    // 与宿主共用同一个 PlaylistViewModel：改名/删除/加曲的提示由同一个 message 流回到页面。
                    playlistViewModel = viewModel,
                )
        }
    }

    if (playlist != null) {
        val current = playlist
        if (editTracksOpen) {
            PlaylistTrackEditorDialog(
                playlist = current,
                tracks = tracks,
                loadCover = loadCover,
                onMove = { from, to -> viewModel.moveEntry(current.id, from, to) },
                onRemove = { key -> viewModel.removeEntry(current.id, key) },
                onDismiss = { editTracksOpen = false },
            )
        }
        if (exportOpen) {
            PlaylistExportDialog(
                onFolia = {
                    exportOpen = false
                    exportFolia.launch("${current.name}.folia")
                },
                onM3u = {
                    exportOpen = false
                    exportM3u.launch("${current.name}.m3u")
                },
                onDismiss = { exportOpen = false },
            )
        }
        if (addOpen) {
            AddTracksDialog(
                tracks = tracks,
                existingKeys = current.entries.map { it.ref.key }.toSet(),
                loadCover = loadCover,
                onlineState = onlineSearch,
                onSelectOnlineProvider = { providerId ->
                    viewModel.searchOnline(providerId, onlineSearch.query)
                },
                onSearchOnline = { providerId, query -> viewModel.searchOnline(providerId, query) },
                onConfirm = { refs ->
                    addOpen = false
                    viewModel.addEntries(current.id, refs)
                },
                onDismiss = { addOpen = false },
            )
        }
    }
}

/** 歌单页 Chrome 的副标题：导入来源优先，否则就是「歌单」（与首页 Folia 歌单卡第二行同源）。 */
private fun playlistSubtitle(providerId: String?): String =
    providerId?.takeIf { it.isNotBlank() }?.let { "来自 $it" } ?: "歌单"
