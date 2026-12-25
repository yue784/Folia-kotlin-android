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
import androidx.compose.runtime.DisposableEffect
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
import dev.folia.data.FoliaPlaylistImporter
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.model.toOnlineSong
import dev.folia.domain.locator.LocateStep
import dev.folia.domain.locator.resolveLocateStep
import dev.folia.player.state.locator.LocalPlayingSongLocator
import dev.folia.player.state.locator.LocatorPages
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.kit.GridLocateUi
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeam
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeamActions
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeamModel
import dev.folia.player.ui.feature.bravais.BravaisDeleteModeUi
import dev.folia.player.ui.feature.bravais.BravaisEnterDeleteUi
import dev.folia.player.ui.feature.bravais.BravaisFilterUi
import dev.folia.player.ui.feature.bravais.BravaisListPanelItem
import dev.folia.player.ui.feature.bravais.BravaisListPanelModel
import dev.folia.player.ui.feature.bravais.BravaisMenuItem
import dev.folia.player.ui.feature.bravais.BravaisScopeLabels
import dev.folia.player.ui.feature.bravais.BravaisSeamFormUi
import dev.folia.player.ui.feature.bravais.BravaisSeamPlaylistOption
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.feature.scratchpad.LocalScratchpadHost
import dev.folia.player.ui.feature.playlist.AddTracksDialog
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistExportDialog
import dev.folia.player.ui.feature.playlist.PlaylistTrackEditorDialog
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.playlist.QueueSnapshot
import dev.folia.player.ui.feature.playlist.buildQueue
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.search.PlaylistPickerDialog
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import kotlinx.coroutines.launch

/**
 * 歌单详情 · bravais 版本。
 *
 * 「墙面永远是墙面」：从墙面点进一张歌单，仍然是这面墙翻到 collection 层（整层倾斜 −4°），
 * 缝的形态（完整 / 书脊 / 横条 / 列表面板 / 缝内表单）与集合页共用 [BravaisCollectionSeam]。
 *
 * 歌单专属动作（添加曲目 / 管理曲目 / 加入歌单 / 导出 / 重命名 / 删除歌单 / 移除歌曲）收在缝的「⋯ 更多」菜单里：
 * - 重命名 / 删除歌单 / 加入歌单走 **缝内表单**（major `BravaisSeamFormView`），不弹全屏或对话框；
 * - 移除歌曲是 **删除模式**（major `useBravaisDeleteMode`）：进入时打开列表面板，墙与列表上的 × 只记进草稿，
 *   面板模式栏里撤销 / 重做，完成或退出时整批写进歌单（[PlaylistViewModel.removeEntries]）；
 * - 聚焦卡右上角的「收藏到速记簿 / 收藏到歌单」复用应用现有 `ScratchpadSheet` / `PlaylistPickerDialog`。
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
    /** 「收藏到速记簿」：null = 屏幕内复用 ScratchpadSheet；上层可接管（主线程回调）。 */
    onCollectTrack: ((Track) -> Unit)? = null,
    /** 「收藏到歌单」：null = 屏幕内复用 PlaylistPickerDialog（按条目类型写入本地 / 在线引用）。 */
    onSaveToPlaylist: ((Track) -> Unit)? = null,
    viewModel: PlaylistViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel(),
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val detailLoadedId by viewModel.detailLoadedId.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val removalCommit by viewModel.removalCommit.collectAsStateWithLifecycle()
    LaunchedEffect(removalCommit) {
        val pending = removalCommit
        if (pending != null && !pending.failed) {
            kotlinx.coroutines.delay(5000)
            viewModel.dismissRemovalCommit()
        }
    }
    val onlineSearch by viewModel.onlineSearch.collectAsStateWithLifecycle()
    val playlists by viewModel.summaries.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteIds.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val density = LocalDensity.current.density
    // 全局定位器：歌单页的页面 key 与描述符 key 同源（LocatorPages.playlistKey）。
    val locator = LocalPlayingSongLocator.current
    val locateRequest = locator?.request
    val locatePageKey = remember(playlistId) { LocatorPages.playlistKey(playlistId) }
    // B10：列表面板单击定位（清过滤 + 展开墙卡 + 居中），双击播放。
    var locateCardId by remember { mutableStateOf<String?>(null) }
    var locateNonce by remember { mutableStateOf(0) }
    // B10 墙 ↔ 列表悬停联动。
    var linkedKey by remember { mutableStateOf<String?>(null) }
    var wallHoverKey by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            linkedKey = null
            wallHoverKey = null
        }
    }

    var addOpen by rememberSaveable { mutableStateOf(false) }
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    var editTracksOpen by rememberSaveable { mutableStateOf(false) }
    // 缝内表单：null / "rename" / "delete" / "pick"（加入歌单；formCreating = 展开新建输入框）。
    var form by rememberSaveable { mutableStateOf<String?>(null) }
    var formCreating by rememberSaveable { mutableStateOf(false) }
    // 删除模式（bravaisDeleteSession）：草稿里的条目 key 按移出先后；undone 是撤销掉还能重做的。
    var deleteActive by rememberSaveable { mutableStateOf(false) }
    var panelWasOpenBeforeDelete by remember { mutableStateOf(false) }
    var removedKeys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var undoneKeys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    // 已经退出、写入还没回来的那一批：继续在墙与列表上藏着，写入回来才放开。
    var committingKeys by remember { mutableStateOf(arrayListOf<String>()) }
    // 收藏到速记簿 / 收藏到歌单（屏幕内兜底时用）。
    val scratchpadHost = LocalScratchpadHost.current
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
        form = null
        formCreating = false
        deleteActive = false
        removedKeys = arrayListOf()
        undoneKeys = arrayListOf()
        committingKeys = arrayListOf()
    }
    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        if (message != null) viewModel.clearMessage()
    }

    val playlist = detail
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }

    // 在线歌单：按需拉一次已喜欢列表，聚焦卡的喜欢按钮才显示真实状态。
    LaunchedEffect(tracksById) { tracksById.values.forEach(playerViewModel::ensureLikesLoaded) }
    val queue: QueueSnapshot = remember(playlist, tracksById) {
        playlist?.let { buildQueue(it.entries, tracksById) } ?: QueueSnapshot(emptyList(), emptyMap())
    }
    val allTracks = queue.tracks
    val stagePresent = playlist != null && allTracks.isNotEmpty()
    // 定位钮：有当前曲才出现；点亮 = 当前曲在歌单里；等回答 = 正在被问的是这一页。
    val locateUi = if (currentTrackId != null) {
        GridLocateUi(
            isHere = allTracks.any { it.id == currentTrackId },
            isSeeking = locateRequest?.collectionKey == locatePageKey,
            onClick = { locator?.locatePlayingSongOnPage(locatePageKey) },
        )
    } else {
        null
    }
    // Stage 没挂出来（读取中 / 空歌单 / 读取失败）时，按同一套 resolveLocateStep 在这里作答。
    LaunchedEffect(locateRequest, locatePageKey, stagePresent, detailLoadedId, playlistId) {
        if (stagePresent) return@LaunchedEffect
        val req = locateRequest ?: return@LaunchedEffect
        if (req.collectionKey != locatePageKey) return@LaunchedEffect
        val stillArriving = playlist == null && detailLoadedId != playlistId
        val readFailed = playlist == null && detailLoadedId == playlistId
        when (val step = resolveLocateStep(
            isHere = false,
            isFiltered = false,
            waits = req.waits,
            cardsStillArriving = stillArriving,
            hasReadFailed = readFailed,
        )) {
            is LocateStep.Answer -> locator?.answerLocateRequest(req.nonce, step.answer)
            LocateStep.Unfilter -> {
                filterQuery = ""
                filterEditing = false
            }

            LocateStep.Wait -> Unit
        }
    }
    // 条目 key → 在 queue.tracks 里的下标；取反后用于聚焦卡菜单的「从歌单移除」与删除模式 / 收藏到歌单的条目定位。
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

    // 表单取消：选歌单里展开的新建输入框先收起，再撤销整个表单（major bravaisFormModel 的 cancel）。
    val cancelForm: () -> Unit = {
        if (form == "pick" && formCreating) {
            formCreating = false
        } else {
            form = null
            formCreating = false
        }
    }

    // 退出删除模式：草稿成为一批写入；提交期间继续藏（成功时资源刷新后自然消失，失败时重新显示）。
    // 离开这一层时渲染还会淡出一小会儿，这批同样藏在 committingKeys 里，不会在淡出途中闪回来。
    val exitDeleteMode: () -> Unit = {
        if (deleteActive) {
            val batch = removedKeys.toList()
            val targetId = playlist?.id
            deleteActive = false
            removedKeys = arrayListOf()
            undoneKeys = arrayListOf()
            if (!panelWasOpenBeforeDelete) panelOpen = false
            if (targetId != null && batch.isNotEmpty()) {
                committingKeys = ArrayList(batch)
                viewModel.removeEntries(targetId, batch) {
                    val settled = batch.toSet()
                    committingKeys = ArrayList(committingKeys.filterNot { it in settled })
                }
            }
        }
    }

    val enterDeleteMode: () -> Unit = {
        if (!deleteActive && playlist != null) {
            panelWasOpenBeforeDelete = panelOpen
            panelOpen = true
            filterEditing = false
            if (levelOverride == BravaisSeamLevel.HIDDEN.ordinal) levelOverride = lastOpenLevel
            removedKeys = arrayListOf()
            undoneKeys = arrayListOf()
            deleteActive = true
        }
    }

    // 左上角返回（Stage 的圆形返回）：表单开着先撤销表单；删除模式里直接离开并写入草稿。
    val stageBack: () -> Unit = {
        when {
            form != null -> cancelForm()
            deleteActive -> {
                exitDeleteMode()
                dismiss()
            }
            else -> dismiss()
        }
    }

    BackHandler {
        when {
            form != null -> cancelForm()
            // 删除模式在面板之前退出（major Esc 阶梯的 delete-mode 一级）：先写入草稿、收起自己开的面板。
            deleteActive -> exitDeleteMode()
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
                    formOpen = form != null,
                    panelOpen = panelOpen,
                    filterOpen = filterEditing,
                )
                val listLinkedActive = panelOpen && form == null &&
                    target.variant == BravaisSeamVariant.PANEL
                LaunchedEffect(listLinkedActive) {
                    if (!listLinkedActive) {
                        linkedKey = null
                        wallHoverKey = null
                    }
                }
                val playlistNow = playlist

                // 删除模式的隐藏集合：草稿里的 + 提交中还没回来的（条目 key）。
                val hiddenKeys = remember(removedKeys, committingKeys) {
                    (removedKeys + committingKeys).toSet()
                }
                val entryKeyByTrackId = remember(allTracks, indexToEntryKey) {
                    buildMap {
                        allTracks.forEachIndexed { index, track ->
                            indexToEntryKey[index]?.let { put(track.id, it) }
                        }
                    }
                }
                // 当前页过滤：只按标题 / 歌手收窄这面墙；播放仍按未过滤的可见整列走（队列 = buildQueue 的顺序）。
                val query = filterQuery.trim()
                val visible = remember(allTracks, indexToEntryKey, hiddenKeys) {
                    allTracks.mapIndexedNotNull { index, track ->
                        val key = indexToEntryKey[index]
                        if (key != null && key in hiddenKeys) null else index to track
                    }
                }
                val playableTracks = remember(visible) { visible.map { it.second } }
                val indexed = remember(visible) { visible.mapIndexed { position, pair -> position to pair.second } }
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
                val items = remember(filtered, deleteActive, queueTrackIds) {
                    filtered.map { (_, track) ->
                        val card = track.toBravaisUi(queueTrackIds)
                        if (deleteActive) card.copy(removable = true) else card
                    }
                }
                val totalMs = remember(playableTracks) { playableTracks.sumOf { it.durationMs } }
                val meta = if (query.isEmpty()) {
                    "${playableTracks.size} 首 · ${formatTime(totalMs)}"
                } else {
                    "${filtered.size} / ${playableTracks.size} 首"
                }
                val playId: (String) -> Unit = { id ->
                    val index = playableTracks.indexOfFirst { it.id == id }
                    if (index >= 0) onPlay(playableTracks, index)
                }

                // 删除模式：按列表行 / 磁贴的 key（曲目 id）移进草稿；重复与已提交中的不再移一次。
                val removeByTrackId: (String) -> Unit = { trackId ->
                    if (deleteActive) {
                        val entryKey = entryKeyByTrackId[trackId]
                        if (entryKey != null && entryKey !in removedKeys && entryKey !in committingKeys) {
                            removedKeys = ArrayList(removedKeys + entryKey)
                            undoneKeys = arrayListOf()
                        }
                    }
                }
                val undoDelete: () -> Unit = {
                    val last = removedKeys.lastOrNull()
                    if (last != null) {
                        removedKeys = ArrayList(removedKeys.dropLast(1))
                        undoneKeys = ArrayList(undoneKeys + last)
                    }
                }
                val redoDelete: () -> Unit = {
                    val next = undoneKeys.lastOrNull()
                    if (next != null) {
                        undoneKeys = ArrayList(undoneKeys.dropLast(1))
                        removedKeys = ArrayList(removedKeys + next)
                    }
                }
                val deleteUi: BravaisDeleteModeUi? = if (deleteActive) {
                    BravaisDeleteModeUi(
                        title = "移除歌曲",
                        status = if (removedKeys.isEmpty()) {
                            "点歌曲右上角的 × 移出歌单，退出时一起写入"
                        } else {
                            "已移出 ${removedKeys.size} 首 · 退出时写入歌单"
                        },
                        doneLabel = "完成",
                        undoLabel = "撤销",
                        redoLabel = "重做",
                        canUndo = removedKeys.isNotEmpty(),
                        canRedo = undoneKeys.isNotEmpty(),
                        onRemove = removeByTrackId,
                        removeLabel = { title -> "从歌单移出「$title」" },
                        onUndo = undoDelete,
                        onRedo = redoDelete,
                        onDone = { exitDeleteMode() },
                    )
                } else {
                    null
                }
                val enterDeleteUi = BravaisEnterDeleteUi(
                    label = "移除歌曲",
                    enabled = playableTracks.isNotEmpty(),
                    onEnter = enterDeleteMode,
                )

                val filter = BravaisFilterUi(
                    query = filterQuery,
                    onQueryChange = { filterQuery = it },
                    matchLabel = if (query.isNotEmpty()) "${filtered.size} / ${playableTracks.size}" else "",
                    editing = filterEditing,
                    onEditingChange = { filterEditing = it },
                    onClear = { filterQuery = "" },
                )
                // 菜单：歌单动作 + 「过滤当前页」；「折叠到侧边」由缝自己追加在末尾（带分隔线）。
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
                    // 「我喜欢的音乐」是收藏歌单：仓储的 rename 会忽略，不给一个点了没反应的入口。
                    if (!playlistNow.isFavorite) {
                        add(
                            BravaisMenuItem(
                                id = "rename",
                                label = "重命名",
                                icon = FoliaIcons.EditNote,
                                onClick = {
                                    formCreating = false
                                    form = "rename"
                                },
                            ),
                        )
                    }
                    add(
                        BravaisMenuItem(
                            id = "add-to-playlist",
                            label = "加入歌单",
                            icon = FoliaIcons.Star,
                            disabled = playlistNow.entries.isEmpty(),
                            onClick = {
                                formCreating = false
                                form = "pick"
                            },
                        ),
                    )
                    add(
                        BravaisMenuItem(
                            id = "delete-mode",
                            label = if (deleteActive) "完成移除" else "移除歌曲",
                            icon = FoliaIcons.ListX,
                            disabled = !deleteActive && playableTracks.isEmpty(),
                            onClick = {
                                if (deleteActive) exitDeleteMode() else enterDeleteMode()
                            },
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
                    if (!playlistNow.isFavorite) {
                        add(
                            BravaisMenuItem(
                                id = "delete",
                                label = "删除歌单",
                                danger = true,
                                dividerBefore = true,
                                onClick = {
                                    formCreating = false
                                    form = "delete"
                                },
                            ),
                        )
                    }
                }
                val seamModel = BravaisCollectionSeamModel(
                    title = playlistNow.name,
                    meta = meta,
                    filter = filter,
                    status = null,
                    menu = menu,
                    listLabel = "列表",
                    scopeLabels = BravaisScopeLabels(),
                )
                val seamActions = BravaisCollectionSeamActions(
                    onBack = stageBack,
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
                        if (deleteActive) exitDeleteMode()
                        lastOpenLevel = if (level == BravaisSeamLevel.HIDDEN) lastOpenLevel else level.ordinal
                        levelOverride = BravaisSeamLevel.HIDDEN.ordinal
                        panelOpen = false
                        filterEditing = false
                    },
                    onPlay = { if (playableTracks.isNotEmpty()) onPlay(playableTracks, 0) },
                    onShuffle = { if (playableTracks.isNotEmpty()) onPlay(playableTracks.shuffled(), 0) },
                    onEnqueue = { if (playableTracks.isNotEmpty()) onEnqueue(playableTracks) },
                    onOpenList = {
                        filterEditing = false
                        panelOpen = true
                    },
                )
                val panelModel = BravaisListPanelModel(
                    title = playlistNow.name,
                    meta = meta,
                    items = filtered.map { (_, track) ->
                        BravaisListPanelItem(
                            key = track.id,
                            badge = (allTracks.indexOfFirst { it.id == track.id } + 1).coerceAtLeast(1)
                                .toString().padStart(2, '0'),
                            title = track.title,
                            subtitle = track.displaySubtitle,
                            time = formatTime(track.durationMs),
                            current = track.id == currentTrackId,
                        )
                    },
                    // 删除模式里关闭面板 = 退出并写入草稿（major useBravaisDeleteMode 的面板关闭即退出）。
                    onClose = {
                        if (deleteActive) {
                            panelOpen = false
                            exitDeleteMode()
                        } else {
                            panelOpen = false
                        }
                    },
                    onPlay = { key -> playId(key) },
                    onLocate = { key ->
                        filterQuery = ""
                        panelOpen = false
                        locateCardId = key
                        locateNonce += 1
                    },
                    highlightKey = if (listLinkedActive) wallHoverKey ?: linkedKey else null,
                    onHover = { key -> linkedKey = key },
                )

                // 缝内表单的投影（major BravaisSeamFormView 的 rename / confirm-delete / pick-playlist）。
                val formUi: BravaisSeamFormUi? = when (form) {
                    "rename" -> BravaisSeamFormUi.Rename(
                        title = "重命名歌单",
                        cancelLabel = "取消",
                        onCancel = cancelForm,
                        initial = playlistNow.name,
                        placeholder = "输入歌单名",
                        submitLabel = "保存",
                        onSubmit = { name ->
                            viewModel.rename(playlistNow.id, name)
                            form = null
                            formCreating = false
                        },
                    )

                    "delete" -> BravaisSeamFormUi.ConfirmDelete(
                        title = "删除歌单",
                        message = "删除「${playlistNow.name}」？删除后不能恢复。",
                        cancelLabel = "取消",
                        onCancel = cancelForm,
                        submitLabel = "删除",
                        onSubmit = {
                            val targetId = playlistNow.id
                            form = null
                            formCreating = false
                            viewModel.delete(targetId)
                            dismiss()
                        },
                    )

                    "pick" -> BravaisSeamFormUi.PickPlaylist(
                        title = "加入歌单",
                        cancelLabel = "取消",
                        onCancel = cancelForm,
                        // 当前歌单自己不在候选里（复制到自己只会全部重复）。
                        playlists = playlists
                            .filter { it.id != playlistNow.id }
                            .map { BravaisSeamPlaylistOption(id = it.id, name = it.name, detail = "${it.entryCount} 首") },
                        creating = formCreating,
                        createLabel = "新建歌单…",
                        placeholder = "输入歌单名",
                        submitLabel = "创建",
                        emptyLabel = "还没有歌单",
                        onPick = { targetId ->
                            val refs = playlistNow.entries.map { it.ref }
                            form = null
                            formCreating = false
                            if (refs.isNotEmpty()) viewModel.addEntries(targetId, refs)
                        },
                        onStartCreate = { formCreating = true },
                        onCreate = { name ->
                            val refs = playlistNow.entries.map { it.ref }
                            form = null
                            formCreating = false
                            viewModel.create(name) { newId ->
                                if (refs.isNotEmpty()) viewModel.addEntries(newId, refs)
                            }
                        },
                    )

                    else -> null
                }

                // 收藏到歌单的条目类型：在线条目保持在线引用（不降级成本地 id）；本地条目走本地引用。
                val saveTrackToPlaylist: (Track) -> Unit = { track ->
                    if (onSaveToPlaylist != null) {
                        onSaveToPlaylist.invoke(track)
                    } else {
                        val index = allTracks.indexOfFirst { it.id == track.id }
                        val entryKey = if (index >= 0) indexToEntryKey[index] else null
                        val ref = entryKey?.let { key -> playlistNow.entries.firstOrNull { it.ref.key == key }?.ref }
                        scratchpadHost?.playlistAddTarget = when (ref) {
                            is PlaylistEntryRef.Online -> PlaylistAddTarget.Online(ref.toOnlineSong())
                            else -> PlaylistAddTarget.Local(track)
                        }
                    }
                }
                val collect: (Track) -> Unit = { track ->
                    if (onCollectTrack != null) onCollectTrack.invoke(track) else scratchpadHost?.collect(listOf(track))
                }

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
                    localFocusCardId = locateCardId,
                    localFocusNonce = locateNonce,
                    locateRequest = locateRequest,
                    locatePageKey = locatePageKey,
                    isLocateFiltered = filterQuery.isNotBlank(),
                    onClearLocateFilter = {
                        filterQuery = ""
                        filterEditing = false
                    },
                    locateCardsStillArriving = false,
                    locateHasReadFailed = false,
                    onLocateAnswer = { nonce, answer -> locator?.answerLocateRequest(nonce, answer) },
                    linkedCardId = if (listLinkedActive) linkedKey else null,
                    onWallHover = if (listLinkedActive) {
                        { key -> wallHoverKey = key }
                    } else {
                        null
                    },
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
                        playableTracks.firstOrNull { it.id == selected.id }?.let { onEnqueue(listOf(it)) }
                    },
                    onCollectItem = { card ->
                        playableTracks.firstOrNull { it.id == card.id }?.let(collect)
                    },
                    onSaveToPlaylistItem = { card ->
                        playableTracks.firstOrNull { it.id == card.id }?.let(saveTrackToPlaylist)
                    },
                    likedCardIds = favoriteIds,
                    canLikeItem = { card ->
                        playableTracks.firstOrNull { it.id == card.id }?.let(playerViewModel::canLike) == true
                    },
                    onLikeItem = { card ->
                        playableTracks.firstOrNull { it.id == card.id }?.let(playerViewModel::toggleFavorite)
                    },
                    // 删除模式：磁贴右上角的 × 也走同一份草稿（Stage 的 removable 语义：点磁贴不展开，双击照常播放）。
                    onRemoveItem = { card -> removeByTrackId(card.id) },
                    onEnterPlayer = onOpenPlayer,
                    onBack = stageBack,
                    isPlaying = isPlaying,
                    togglesCurrent = onTogglePlayback != null,
                    // 聚焦卡的「⋯」：从歌单移除（按条目 key 定位，移除后播放队列随之更新）；删除模式里不展开聚焦卡。
                    focusMenu = { card ->
                        if (deleteActive) {
                            emptyList()
                        } else {
                            val index = allTracks.indexOfFirst { it.id == card.id }
                            val entryKey = if (index >= 0) indexToEntryKey[index] else null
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
                            form = formUi,
                            deleteMode = deleteUi,
                            enterDelete = enterDeleteUi,
                        )
                    },
                )
            }
        }

        removalCommit?.let { commit ->
            androidx.compose.material3.Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 88.dp),
                action = {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            if (commit.failed) viewModel.retryLastRemoval() else viewModel.undoLastRemoval()
                        },
                    ) {
                        androidx.compose.material3.Text(if (commit.failed) "重试" else "撤销")
                    }
                },
                dismissAction = {
                    androidx.compose.material3.TextButton(onClick = { viewModel.dismissRemovalCommit() }) {
                        androidx.compose.material3.Text("关闭")
                    }
                },
            ) {
                androidx.compose.material3.Text(
                    if (commit.failed) "移出失败，可重试" else "已移出 ${commit.entries.size} 首",
                )
            }
        }

        if (allTracks.isNotEmpty()) {
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                // Bravais 墙：右下独立 48dp 工具钮 + 上方 40dp 定位钮（major 墙面布局）。
                wallToolsMode = HomePlayerBarToolsMode.Standalone,
                locate = locateUi,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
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

/** 曲目 → 磁贴：角标是时长，标题是曲名，副标题是歌手；聚焦卡右上角给「收藏到速记簿 / 收藏到歌单」。 */
private fun Track.toBravaisUi(queuedIds: Set<String> = emptySet()): BravaisCardUi = BravaisCardUi(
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
    // 歌单详情里的曲目都能收进速记簿、收藏到歌单（本地 / 在线条目写入时分别走本地与在线引用）。
    canCollect = true,
    canSaveToPlaylist = true,
)
