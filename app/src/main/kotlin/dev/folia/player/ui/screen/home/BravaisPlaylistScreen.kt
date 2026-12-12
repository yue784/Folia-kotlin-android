package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisSeam
import dev.folia.player.ui.feature.bravais.BravaisSeamActions
import dev.folia.player.ui.feature.bravais.BravaisSeamModel
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.feature.playlist.AddTracksDialog
import dev.folia.player.ui.feature.playlist.PlaylistExportDialog
import dev.folia.player.ui.feature.playlist.PlaylistManageDialog
import dev.folia.player.ui.feature.playlist.PlaylistNameDialog
import dev.folia.player.ui.feature.playlist.PlaylistTrackEditorDialog
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.playlist.QueueSnapshot
import dev.folia.player.ui.feature.playlist.buildQueue
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import dev.folia.data.FoliaPlaylistImporter
import kotlinx.coroutines.launch

/**
 * 歌单详情 · bravais 版本。
 *
 * 「墙面永远是墙面」：从墙面点进一张歌单，仍然是这面墙翻到 collection 层（整层倾斜 −4°），
 * 缝从书脊展开成信息条。不切回网格的列表页 —— 那会让人以为进了另一个 App。
 *
 * 与 grid 的 `PlaylistDetailScreen` 并列：两者共享 `playlistId / tracks / onPlay` 这组参数与
 * `buildQueue`（队列构建属于数据语义，不属于皮肤），谁也不 import 谁的界面实现。
 */
@Composable
fun BravaisPlaylistScreen(
    playlistId: String,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenPlayer: () -> Unit,
    currentTrackId: String? = null,
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    reduceTransitionOverlay: Boolean =
        dev.folia.player.ui.theme.LocalReducedTransitionOverlay.current,
    viewModel: PlaylistViewModel = hiltViewModel(),
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val onlineSearch by viewModel.onlineSearch.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val density = LocalDensity.current.density

    var addOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var renameOpen by rememberSaveable { mutableStateOf(false) }
    var manageOpen by rememberSaveable { mutableStateOf(false) }
    var editTracksOpen by rememberSaveable { mutableStateOf(false) }
    var levelOverride by rememberSaveable { mutableStateOf(-1) }

    LaunchedEffect(playlistId) { viewModel.open(playlistId) }
    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        if (message != null) viewModel.clearMessage()
    }

    val playlist = detail
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val queue: QueueSnapshot = remember(playlist, tracksById) {
        playlist?.let { buildQueue(it.entries, tracksById) } ?: QueueSnapshot(emptyList(), emptyMap())
    }
    val items = remember(queue.tracks) {
        queue.tracks.mapIndexed { index, track -> track.toBravaisUi(index) }
    }

    // 进出层交接：与集合页同一套降级（Lattice 不在本期，整层淡入淡出）。
    val scope = rememberCoroutineScope()
    val fade = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (reduceTransitionOverlay) fade.snapTo(1f)
        else fade.animateTo(1f, tween(BravaisMotion.HANDOFF_IN_MS))
    }
    val dismiss: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                if (reduceTransitionOverlay) fade.snapTo(0f)
                else fade.animateTo(0f, tween(BravaisMotion.HANDOFF_OUT_MS))
                onBack()
            }
        }
    }
    BackHandler(onBack = dismiss)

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.background),
    ) {
        when {
            playlist == null -> FoliaEmptyState(
                message = "正在读取歌单…",
                actionLabel = null,
                onAction = dismiss,
                modifier = Modifier.fillMaxSize(),
            )

            queue.tracks.isEmpty() -> FoliaEmptyState(
                message = "这张歌单还没有曲目",
                actionLabel = "添加曲目",
                onAction = { addOpen = true },
                modifier = Modifier.fillMaxSize(),
            )

            else -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val widthDp = constraints.maxWidth / density
                val autoLevel = BravaisSeamSpec.defaultLevel(widthDp)
                val level = if (levelOverride < 0) autoLevel else BravaisSeamLevel.entries[levelOverride]
                val totalMs = queue.tracks.sumOf { it.durationMs }
                // 空歌单也要能点「添加」——上面那个空态是唯一入口时，返回键之外没有别的出路。
                val entries = playlist.entries

                BravaisStage(
                    items = items,
                    look = wallLook,
                    loadCover = loadCover,
                    onSelectItem = { selected ->
                        val index = items.indexOfFirst { it.id == selected.id }
                        if (index >= 0) onPlay(queue.tracks, index)
                    },
                    surface = BravaisSurface.COLLECTION,
                    seamLevel = level,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = fade.value },
                    seamLabel = playlist.name,
                    currentCardId = currentTrackId,
                    reducedMotion = reducedMotion,
                    dynamicBackground = dynamicBackground,
                    seam = {
                        BravaisSeam(
                            model = BravaisSeamModel(
                                variant = BravaisSeamSpec.variant(BravaisSurface.COLLECTION, level),
                                title = playlist.name,
                                meta = "${entries.size} 首 · ${formatTime(totalMs)}",
                                crumbs = emptyList(),
                            ),
                            actions = BravaisSeamActions(
                                onBack = dismiss,
                                onToggleLevel = {
                                    levelOverride = when (level) {
                                        BravaisSeamLevel.FULL -> BravaisSeamLevel.SPINE.ordinal
                                        else -> BravaisSeamLevel.FULL.ordinal
                                    }
                                },
                                onPlay = { onPlay(queue.tracks, 0) },
                                onShuffle = { onPlay(queue.tracks.shuffled(), 0) },
                                onMore = { manageOpen = true },
                            ),
                            compact = level == BravaisSeamLevel.SPINE,
                            bottomInset = if (level == BravaisSeamLevel.SPINE) 84.dp else 96.dp,
                            seeThrough = wallLook.look != LibraryWallLook.SOLID,
                            seamClear = wallLook.seamClear,
                            contentKey = "${playlist.id}/${level.name}/${entries.size}",
                        )
                    },
                )
            }
        }

        if (queue.tracks.isNotEmpty()) {
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            )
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
                dismiss()
            },
            onDismiss = { manageOpen = false },
        )
    }

    // 墙上的磁贴只有「点一下就播」，没有地方挂次要操作；
    // 移除 / 调整顺序统一收在这个编辑面板里（两个皮肤共用同一个面板）。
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

    if (addOpen && playlist != null) {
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

    if (renameOpen && playlist != null) {
        PlaylistNameDialog(
            title = "重命名歌单",
            initial = playlist.name,
            confirmText = "保存",
            onConfirm = { name -> viewModel.rename(playlist.id, name) },
            // 删除放在「更多」菜单里：改名弹窗里再放一个删除，容易误触。
            onDelete = null,
            onDismiss = { renameOpen = false },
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
}

/** 曲目 → 磁贴：角标是时长，标题是曲名，副标题是歌手。 */
private fun Track.toBravaisUi(index: Int): BravaisCardUi = BravaisCardUi(
    id = id,
    name = title,
    subtitle = displaySubtitle,
    tag = formatTime(durationMs),
    coverAlbumId = albumId,
    // 在线条目直接带远端地址：墙上优先用它，不依赖进程内的封面合成表。
    coverUrl = coverUrl,
    trackCount = 1,
    isTrack = true,
)
