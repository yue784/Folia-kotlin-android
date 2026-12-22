package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.data.FoliaPlaylistImporter
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.Track
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeam
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeamActions
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeamModel
import dev.folia.player.ui.feature.bravais.BravaisFilterUi
import dev.folia.player.ui.feature.bravais.BravaisListPanelItem
import dev.folia.player.ui.feature.bravais.BravaisListPanelModel
import dev.folia.player.ui.feature.bravais.BravaisMenuItem
import dev.folia.player.ui.feature.bravais.BravaisScopeLabels
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.feature.playlist.AddTracksDialog
import dev.folia.player.ui.feature.playlist.PlaylistExportDialog
import dev.folia.player.ui.feature.playlist.PlaylistNameDialog
import dev.folia.player.ui.feature.playlist.PlaylistTrackEditorDialog
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.playlist.QueueSnapshot
import dev.folia.player.ui.feature.playlist.buildQueue
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaConfirmDialog
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import kotlinx.coroutines.launch

/**
 * 歌单详情 · bravais 版本。
 *
 * 「墙面永远是墙面」：从墙面点进一张歌单，仍然是这面墙翻到 collection 层（整层倾斜 −4°），
 * 缝的形态（完整 / 书脊 / 横条 / 列表面板）与集合页共用 [BravaisCollectionSeam]。
 * 歌单专属动作（添加曲目 / 管理曲目 / 导出 / 重命名 / 删除歌单）收在缝的「⋯ 更多」菜单里；
 * 删除改走确认弹窗（[FoliaConfirmDialog]），不再用 [dev.folia.player.ui.feature.playlist.PlaylistManageDialog]。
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
    /** 整列 / 单曲加入队列（MainActivity 传 `viewModel::enqueue`）。 */
    onEnqueue: (List<Track>) -> Unit = {},
    currentTrackId: String? = null,
    /** 正在播放：聚焦卡把播放键画成暂停 / 继续。 */
    isPlaying: Boolean = false,
    /** 播放队列里的曲目 id。 */
    queueTrackIds: Set<String> = emptySet(),
    /** 当前曲暂停 / 继续；null = 不切换。 */
    onTogglePlayback: (() -> Unit)? = null,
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
    var editTracksOpen by rememberSaveable { mutableStateOf(false) }
    var deleteConfirm by rememberSaveable { mutableStateOf(false) }
    // -1 = 跟随视口默认（<900 书脊 / 宽屏完整信息条）；HIDDEN = 折叠到侧边。
    var levelOverride by rememberSaveable { mutableStateOf(-1) }
    var lastOpenLevel by rememberSaveable { mutableStateOf(BravaisSeamLevel.SPINE.ordinal) }
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var filterEditing by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(playlistId) {
        viewModel.open(playlistId)
        filterQuery = ""
        filterEditing = false
        panelOpen = false
    }
    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        if (message != null) viewModel.clearMessage()
    }

    val playlist = detail
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val queue: QueueSnapshot = remember(playlist, tracksById) {
        playlist?.let { buildQueue(it.entries, tracksById) } ?: QueueSnapshot(emptyList(), emptyMap())
    }
    val allTracks = queue.tracks
    // 条目 key → 在 queue.tracks 里的下标；取反后用于聚焦卡菜单的「从歌单移除」。
    val indexToEntryKey = remember(queue) {
        queue.startIndex.entries.associate { it.value to it.key }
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
    BackHandler {
        when {
            panelOpen -> panelOpen = false
            filterEditing -> filterEditing = false
            levelOverride == BravaisSeamLevel.HIDDEN.ordinal -> levelOverride = lastOpenLevel
            else -> dismiss()
        }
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

            allTracks.isEmpty() -> FoliaEmptyState(
                message = "这张歌单还没有曲目",
                actionLabel = "添加曲目",
                onAction = { addOpen = true },
                modifier = Modifier.fillMaxSize(),
            )

            else -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val widthDp = constraints.maxWidth / density
                val heightDp = constraints.maxHeight / density
                val autoLevel = BravaisSeamSpec.defaultLevel(widthDp)
                val level = if (levelOverride < 0) autoLevel else BravaisSeamLevel.entries[levelOverride.coerceIn(0, 2)]
                val horizontal = LibraryWallLookRules.resolveSeamHorizontal(
                    wallLook.seamDirection,
                    LibraryWallLookRules.isPortraitWall(widthDp, heightDp),
                )
                val target = BravaisSeamSpec.resolveTarget(
                    surface = BravaisSurface.COLLECTION,
                    level = level,
                    viewportWidthDp = widthDp,
                    horizontal = horizontal,
                    homeWide = wallLook.homeWideSeam,
                    panelOpen = panelOpen,
                    filterOpen = filterEditing,
                )

                // 当前页过滤：只按标题 / 歌手收窄这面墙；播放仍按整列与原始下标走（队列 = buildQueue）。
                val query = filterQuery.trim()
                val indexed = remember(allTracks) { allTracks.mapIndexed { index, track -> index to track } }
                val filtered = remember(indexed, query) {
                    if (query.isEmpty()) {
                        indexed
                    } else {
                        indexed.filter { (_, track) ->
                            track.title.contains(query, ignoreCase = true) ||
                                track.displaySubtitle.contains(query, ignoreCase = true)
                        }
                    }
                }
                val items = remember(filtered) { filtered.map { (index, track) -> track.toBravaisUi(index) } }
                val totalMs = remember(allTracks) { allTracks.sumOf { it.durationMs } }
                val meta = if (query.isEmpty()) {
                    "${allTracks.size} 首 · ${formatTime(totalMs)}"
                } else {
                    "${filtered.size} / ${allTracks.size} 首"
                }
                val playId: (String) -> Unit = { id ->
                    val index = filtered.firstOrNull { it.second.id == id }?.first
                    if (index != null) onPlay(allTracks, index)
                }
                val playlistNow = playlist

                val filter = BravaisFilterUi(
                    query = filterQuery,
                    onQueryChange = { filterQuery = it },
                    matchLabel = if (query.isNotEmpty()) "${filtered.size} / ${allTracks.size}" else "",
                    editing = filterEditing,
                    onEditingChange = { filterEditing = it },
                    onClear = { filterQuery = "" },
                )
                // 菜单只放歌单动作 + 「过滤当前页」；「折叠到侧边」由缝自己追加在末尾（带分隔线）。
                val menu = buildList {
                    add(
                        BravaisMenuItem(
                            id = "filter-current",
                            label = "过滤当前页",
                            icon = FoliaIcons.ListFilter,
                            onClick = { filterEditing = true },
                        ),
                    )
                    add(
                        BravaisMenuItem(
                            id = "add-tracks",
                            label = "添加曲目",
                            icon = FoliaIcons.PlaylistAdd,
                            onClick = { addOpen = true },
                        ),
                    )
                    add(
                        BravaisMenuItem(
                            id = "manage-tracks",
                            label = "管理曲目（移动 / 移除）",
                            icon = FoliaIcons.QueueMusic,
                            onClick = { editTracksOpen = true },
                        ),
                    )
                    add(
                        BravaisMenuItem(
                            id = "export",
                            label = "导出",
                            icon = FoliaIcons.OpenInNew,
                            onClick = { exportOpen = true },
                        ),
                    )
                    add(
                        BravaisMenuItem(
                            id = "rename",
                            label = "重命名",
                            icon = FoliaIcons.EditNote,
                            onClick = { renameOpen = true },
                        ),
                    )
                    if (!playlistNow.isFavorite) {
                        add(
                            BravaisMenuItem(
                                id = "delete",
                                label = "删除歌单",
                                danger = true,
                                dividerBefore = true,
                                onClick = { deleteConfirm = true },
                            ),
                        )
                    }
                }
                val seamModel = BravaisCollectionSeamModel(
                    title = playlistNow.name,
                    meta = meta,
                    filter = filter,
                    menu = menu,
                    listLabel = "列表",
                    scopeLabels = BravaisScopeLabels(),
                )
                val seamActions = BravaisCollectionSeamActions(
                    onBack = dismiss,
                    onToggleLevel = {
                        filterEditing = false
                        val next = when (level) {
                            BravaisSeamLevel.FULL -> BravaisSeamLevel.SPINE
                            else -> BravaisSeamLevel.FULL
                        }
                        lastOpenLevel = next.ordinal
                        levelOverride = next.ordinal
                    },
                    onFold = {
                        lastOpenLevel = if (level == BravaisSeamLevel.HIDDEN) lastOpenLevel else level.ordinal
                        levelOverride = BravaisSeamLevel.HIDDEN.ordinal
                        panelOpen = false
                        filterEditing = false
                    },
                    onPlay = { if (allTracks.isNotEmpty()) onPlay(allTracks, 0) },
                    onShuffle = { if (allTracks.isNotEmpty()) onPlay(allTracks.shuffled(), 0) },
                    onEnqueue = { if (allTracks.isNotEmpty()) onEnqueue(allTracks) },
                    onOpenList = {
                        filterEditing = false
                        panelOpen = true
                    },
                )
                val panelModel = BravaisListPanelModel(
                    title = playlistNow.name,
                    meta = meta,
                    items = filtered.map { (index, track) ->
                        BravaisListPanelItem(
                            key = track.id,
                            badge = (index + 1).toString().padStart(2, '0'),
                            title = track.title,
                            subtitle = track.displaySubtitle,
                            time = formatTime(track.durationMs),
                            current = track.id == currentTrackId,
                        )
                    },
                    onClose = { panelOpen = false },
                    onPlay = { key -> playId(key) },
                )
                // 内容身份：层（歌单 id）+ 形态；过滤词 / 条目数变化不翻。
                val contentKey = "${target.variant.name}|${playlistNow.id}"

                BravaisStage(
                    items = items,
                    look = wallLook,
                    loadCover = loadCover,
                    onSelectItem = { selected -> playId(selected.id) },
                    surface = BravaisSurface.COLLECTION,
                    seamLevel = level,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = fade.value },
                    seamLabel = playlistNow.name,
                    currentCardId = currentTrackId,
                    reducedMotion = reducedMotion,
                    dynamicBackground = dynamicBackground,
                    seamTarget = target,
                    onRestoreSeam = if (level == BravaisSeamLevel.HIDDEN) {
                        { levelOverride = lastOpenLevel }
                    } else {
                        null
                    },
                    onPlayItem = { selected ->
                        if (selected.id == currentTrackId && onTogglePlayback != null) {
                            onTogglePlayback.invoke()
                        } else {
                            playId(selected.id)
                        }
                    },
                    onEnqueueItem = { selected ->
                        val index = filtered.firstOrNull { it.second.id == selected.id }?.first
                        if (index != null) onEnqueue(listOf(allTracks[index]))
                    },
                    onEnterPlayer = onOpenPlayer,
                    onBack = dismiss,
                    isPlaying = isPlaying,
                    togglesCurrent = onTogglePlayback != null,
                    // 聚焦卡的「⋯」：从歌单移除（按条目 key 定位，移除后播放队列随之更新）。
                    focusMenu = { card ->
                        val index = indexed.firstOrNull { it.second.id == card.id }?.first
                        val entryKey = index?.let { indexToEntryKey[it] }
                        if (entryKey != null) {
                            listOf(
                                BravaisMenuItem(
                                    id = "remove-from-playlist",
                                    label = "从歌单移除",
                                    icon = FoliaIcons.ListX,
                                    danger = true,
                                    onClick = { viewModel.removeEntry(playlistNow.id, entryKey) },
                                ),
                            )
                        } else {
                            emptyList()
                        }
                    },
                    seam = {
                        BravaisCollectionSeam(
                            target = target,
                            model = seamModel,
                            actions = seamActions,
                            panel = panelModel,
                            look = wallLook,
                            contentKey = contentKey,
                        )
                    },
                )
            }
        }

        if (allTracks.isNotEmpty()) {
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            )
        }
    }

    // 墙上的磁贴只有「点一下就播」；移除 / 调整顺序统一收在这个编辑面板里（两个皮肤共用同一个面板）。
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
            // 删除放在「更多」菜单里并走确认弹窗：改名弹窗里再放一个删除，容易误触。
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

    FoliaConfirmDialog(
        open = deleteConfirm && playlist != null,
        title = "删除歌单",
        description = playlist?.let { "删除「${it.name}」？删除后不能恢复。" },
        confirmText = "删除",
        danger = true,
        onConfirm = {
            val target = playlist
            deleteConfirm = false
            if (target != null) {
                viewModel.delete(target.id)
                dismiss()
            }
        },
        onDismissRequest = { deleteConfirm = false },
    )
}

/** 曲目 → 磁贴：角标是时长，标题是曲名，副标题是歌手。 */
private fun Track.toBravaisUi(index: Int, queuedIds: Set<String> = emptySet()): BravaisCardUi = BravaisCardUi(
    id = id,
    name = title,
    subtitle = displaySubtitle,
    tag = formatTime(durationMs),
    coverAlbumId = albumId,
    // 在线条目直接带远端地址：墙上优先用它，不依赖进程内的封面合成表。
    coverUrl = coverUrl,
    trackCount = 1,
    isTrack = true,
    artists = listOf(displaySubtitle),
    album = album.ifBlank { null },
    durationText = formatTime(durationMs),
    queued = id in queuedIds,
)
