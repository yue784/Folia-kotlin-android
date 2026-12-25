package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import android.widget.Toast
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
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.model.onlineEntryOf
import dev.folia.domain.navigation.BravaisCrumb
import dev.folia.domain.sorting.LocalSortField
import dev.folia.domain.sorting.SortDirection
import dev.folia.domain.sorting.sortLocalTracks
import dev.folia.domain.locator.LocateStep
import dev.folia.domain.locator.resolveLocateStep
import dev.folia.player.state.locator.LocalPlayingSongLocator
import dev.folia.player.state.collection.OnlineCollectionViewModel
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeam
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeamActions
import dev.folia.player.ui.feature.bravais.BravaisCollectionSeamModel
import dev.folia.player.ui.feature.bravais.BravaisFilterUi
import dev.folia.player.ui.feature.bravais.BravaisListPanelItem
import dev.folia.player.ui.feature.bravais.BravaisListPanelModel
import dev.folia.player.ui.feature.bravais.BravaisMenuItem
import dev.folia.player.ui.feature.bravais.BravaisMetaReloadUi
import dev.folia.player.ui.feature.bravais.BravaisPanelSortUi
import dev.folia.player.ui.feature.bravais.BravaisPosterKind
import dev.folia.player.ui.feature.bravais.BravaisPosterSong
import dev.folia.player.ui.feature.bravais.BravaisPosterUi
import dev.folia.player.ui.feature.bravais.BravaisScopeLabels
import dev.folia.player.ui.feature.bravais.BravaisSeamFormUi
import dev.folia.player.ui.feature.bravais.BravaisSeamPlaylistOption
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.player.ui.feature.scratchpad.LocalScratchpadHost
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.kit.GridLocateUi
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaSelectOption
import dev.folia.player.ui.search.PlaylistPickerDialog
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import kotlinx.coroutines.launch

/**
 * 集合页 · bravais 版本（契约 13 号 §7）。
 *
 * **点歌单不切主题**：这一屏仍是 bravais 的墙，只是从 home 层翻到 collection 层，
 * 整层倾斜 −4°（[BravaisSurface.COLLECTION]）。缝的形态（竖完整 300 / 竖书脊 64 / 横完整 212 / 横书脊 52 /
 * 列表面板 / 缝内表单）由 [BravaisSeamSpec.resolveTarget] 按视口、等级、方向与过滤 / 面板 / 折叠状态算出来，
 * 内容由 [BravaisCollectionSeam] 按 [dev.folia.domain.model.BravaisSeamTarget] 排版。
 *
 * 本组件负责：缝等级（含折叠 HIDDEN）、列表面板开合、当前页过滤、本地文件夹排序、在线集合重新拉取、
 * 「加入歌单」缝内表单，以及这些状态到缝模型 / 动作 / Stage 聚焦卡动作的投影。播放 / 随机 / 入队按**未过滤**的
 * 整列走，列表行与聚焦卡按原下标定位。
 *
 * 聚焦卡右上角的「收藏到速记簿 / 收藏到歌单」：集合里的曲目都能做（本地曲目写本地引用、在线曲目写在线引用）；
 * 未传上层回调时复用应用现有的 `ScratchpadSheet` / `PlaylistPickerDialog`，不另造弹窗。
 *
 * 与 grid 的 [CollectionScreen] 并列：两者只共享 `card / tracks / onBack / onPlay` 这组参数，
 * 谁也不 import 谁的内部实现。
 */
@Composable
fun BravaisCollectionScreen(
    card: HomeCard,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenPlayer: () -> Unit,
    /** 整列加入队列（缝上的「加入队列」与聚焦卡的单曲入队）；默认什么都不做。 */
    onEnqueue: (List<Track>) -> Unit = {},
    /** 正在播放的曲目 id：对应磁贴勾描边（契约 18 号 §5.1 `.is-current`）。 */
    currentTrackId: String? = null,
    /** 正在播放：聚焦卡把播放键画成暂停 / 继续。 */
    isPlaying: Boolean = false,
    /** 播放队列里的曲目 id：聚焦卡显示「✓ 已在队列」。 */
    queueTrackIds: Set<String> = emptySet(),
    /** 当前曲暂停 / 继续；null = 不切换。 */
    onTogglePlayback: (() -> Unit)? = null,
    /** 「降低拼贴动态」 / 「禁用首页动态背景」：与首页墙面同一套开关。 */
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    /** 「降低转场覆盖动画」：进出层不再淡入淡出，直接切换。 */
    reduceTransitionOverlay: Boolean = dev.folia.player.ui.theme.LocalReducedTransitionOverlay.current,
    /** 面包屑（契约 04 §3.2）：多级集合时由宿主算好后传进来，单层时为空。 */
    crumbs: List<BravaisCrumb> = emptyList(),
    /** 面包屑点击：退到第 N 层（0 = 回书库）。 */
    onPopTo: (Int) -> Unit = {},
    /** 面包屑「…」展开。 */
    onExpandCrumbs: () -> Unit = {},
    /** 这一层在全局定位器里的页面 key（集合的 `collectionKey`；null = 不参与应答 / 不显示定位钮）。 */
    locatePageKey: String? = null,
    /** 「收藏到速记簿」：null = 屏幕内复用 ScratchpadSheet；上层可接管（主线程回调）。 */
    onCollectTrack: ((Track) -> Unit)? = null,
    /** 「收藏到歌单」：null = 屏幕内复用 PlaylistPickerDialog。 */
    onSaveToPlaylist: ((Track) -> Unit)? = null,
    /** 在线集合的重新拉取：null = 屏幕内调 OnlineCollectionViewModel.reload。 */
    onReload: (() -> Unit)? = null,
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel(),
    onlineCollectionViewModel: OnlineCollectionViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val playlists by playlistViewModel.summaries.collectAsStateWithLifecycle()
    val playlistMessage by playlistViewModel.message.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteIds.collectAsStateWithLifecycle()
    val onlineState by onlineCollectionViewModel.state.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val density = LocalDensity.current.density
    // 全局定位器：请求经 Stage 统一 resolveLocateStep 应答；页面按钮只问这一页。
    val locator = LocalPlayingSongLocator.current
    val locateRequest = locator?.request
    // B10：列表面板单击定位（清过滤 + 展开墙卡 + 居中），双击播放。
    var locateCardId by remember { mutableStateOf<String?>(null) }
    var locateNonce by remember { mutableStateOf(0) }
    // B10 墙 ↔ 列表悬停联动：墙上 hover 的卡 / 列表 hover 的行。
    var linkedKey by remember { mutableStateOf<String?>(null) }
    var wallHoverKey by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            linkedKey = null
            wallHoverKey = null
        }
    }
    // 加入歌单 / 新建歌单的结果提示走同一个 PlaylistViewModel 的一次性 message。
    LaunchedEffect(playlistMessage) {
        playlistMessage?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        if (playlistMessage != null) playlistViewModel.clearMessage()
    }

    // 本地文件夹（含「全部歌曲」）用本地排序，与网格 / 命令面板共用同一对设置键。
    val sortable = card.type == HomeCardType.FOLDER || card.type == HomeCardType.ALL_SONGS
    val sortField = LocalSortField.fromId(settings["local_track_sort_field"])
    val sortDirection = SortDirection.fromId(settings["local_track_sort_direction"])
    val resolved = remember(card.trackIds, tracks, sortable, sortField, sortDirection) {
        val base = card.trackIds.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
        if (sortable) sortLocalTracks(base, sortField, sortDirection) else base
    }
    val totalMs = remember(resolved) { resolved.sumOf { it.durationMs } }
    val collectionEmpty = resolved.isEmpty()
    // 页面定位钮（HomePlayerBar 上方）：只在有当前曲时出现；是否点亮 = 当前曲在不在这张集合里。
    val locateUi = if (locatePageKey != null && currentTrackId != null) {
        GridLocateUi(
            isHere = resolved.any { it.id == currentTrackId },
            isSeeking = locateRequest?.collectionKey == locatePageKey,
            onClick = { locator?.locatePlayingSongOnPage(locatePageKey) },
        )
    } else {
        null
    }
    // 在线曲目按需拉一次该平台的已喜欢列表，聚焦卡的喜欢按钮才点亮真实状态。
    LaunchedEffect(resolved) { resolved.forEach(playerViewModel::ensureLikesLoaded) }
    // 在线集合（平台歌单 / 每日推荐）的曲目 id → 可写回歌单的 OnlineSong；本地集合为空。
    val isOnline = card.providerId != null
    val onlineSongIds = remember(card.providerId, tracks) {
        if (card.providerId == null) {
            emptySet()
        } else {
            tracks.mapNotNullTo(HashSet()) { track -> track.id.takeIf { onlineCollectionViewModel.songOf(it) != null } }
        }
    }
    val trackRefOf: (Track) -> PlaylistEntryRef? = { track ->
        if (isOnline) {
            onlineCollectionViewModel.songOf(track.id)?.let { onlineEntryOf(it) }
        } else {
            PlaylistEntryRef.Local(track.id)
        }
    }

    // -1 = 跟随视口默认（<900 书脊 / 宽屏完整信息条）；HIDDEN = 折叠到侧边。
    var levelOverride by rememberSaveable { mutableStateOf(-1) }
    // 折叠 / 重开时恢复的上一档（SPINE / FULL）。
    var lastOpenLevel by rememberSaveable { mutableStateOf(BravaisSeamLevel.SPINE.ordinal) }
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var filterEditing by rememberSaveable { mutableStateOf(false) }
    // 空集合没有 Stage 可应答：匹配这一页的请求在这里按同一套 resolveLocateStep 作答。
    LaunchedEffect(locateRequest, locatePageKey, collectionEmpty) {
        if (!collectionEmpty) return@LaunchedEffect
        val req = locateRequest ?: return@LaunchedEffect
        val page = locatePageKey ?: return@LaunchedEffect
        if (req.collectionKey != page) return@LaunchedEffect
        when (val step = resolveLocateStep(
            isHere = false,
            isFiltered = false,
            waits = req.waits,
            cardsStillArriving = false,
            hasReadFailed = false,
        )) {
            is LocateStep.Answer -> locator?.answerLocateRequest(req.nonce, step.answer)
            LocateStep.Unfilter -> {
                filterQuery = ""
                filterEditing = false
            }

            LocateStep.Wait -> Unit
        }
    }
    // 「加入歌单」缝内表单（major pick-playlist）：pickCreating = 展开新建歌单输入框。
    var pickOpen by rememberSaveable { mutableStateOf(false) }
    var pickCreating by rememberSaveable { mutableStateOf(false) }
    // 收藏到速记簿 / 收藏到歌单（屏幕内兜底时用）。
    val scratchpadHost = LocalScratchpadHost.current

    // 进/出层交接（契约 18 号 §4.6 D6）：Lattice 不在本期，先按允许的降级做整层淡入淡出。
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
        if (pickOpen && pickCreating) {
            pickCreating = false
        } else {
            pickOpen = false
            pickCreating = false
        }
    }
    // 左上角返回（Stage 的圆形返回）：表单开着先撤销表单，否则离开这一层。
    val stageBack: () -> Unit = {
        if (pickOpen) cancelForm() else dismiss()
    }

    BackHandler {
        when {
            pickOpen -> cancelForm()
            panelOpen -> panelOpen = false
            filterEditing -> filterEditing = false
            levelOverride == BravaisSeamLevel.HIDDEN.ordinal -> levelOverride = lastOpenLevel
            else -> dismiss()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.background),
    ) {
        if (resolved.isEmpty()) {
            FoliaEmptyState(
                message = "这个歌单还没有曲目",
                actionLabel = null,
                onAction = dismiss,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val widthDp = constraints.maxWidth / density
                val heightDp = constraints.maxHeight / density
                // 专辑 / 歌手：默认展开到完整海报（−10° poster 缝），用户仍可收起成书脊看墙。
                val posterLayer = card.type == HomeCardType.ALBUM || card.type == HomeCardType.ARTIST
                val seamSurface = if (posterLayer) BravaisSurface.ARTIST else BravaisSurface.COLLECTION
                val autoLevel = if (posterLayer) BravaisSeamLevel.FULL else BravaisSeamSpec.defaultLevel(widthDp)
                val level = if (levelOverride < 0) autoLevel else BravaisSeamLevel.entries[levelOverride.coerceIn(0, 2)]
                val horizontal = LibraryWallLookRules.resolveSeamHorizontal(
                    wallLook.seamDirection,
                    LibraryWallLookRules.isPortraitWall(widthDp, heightDp),
                )
                val target = BravaisSeamSpec.resolveTarget(
                    surface = seamSurface,
                    level = level,
                    viewportWidthDp = widthDp,
                    horizontal = horizontal,
                    homeWide = wallLook.homeWideSeam,
                    formOpen = pickOpen,
                    panelOpen = panelOpen,
                    filterOpen = filterEditing,
                    poster = posterLayer,
                )
                // 列表面板真正在场时才做墙 ↔ 列表悬停联动（打开表单 / 折叠 / 换层都清掉）。
                val listLinkedActive = panelOpen && !pickOpen &&
                    target.variant == BravaisSeamVariant.PANEL
                LaunchedEffect(listLinkedActive) {
                    if (!listLinkedActive) {
                        linkedKey = null
                        wallHoverKey = null
                    }
                }
                val collectionRefs: List<PlaylistEntryRef> = resolved.mapNotNull(trackRefOf)

                // 当前页过滤：只按标题 / 歌手收窄这面墙，不发请求；播放仍按未过滤的整列与原始下标走。
                val query = filterQuery.trim()
                val indexed = remember(resolved) { resolved.mapIndexed { index, track -> index to track } }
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
                val items = remember(filtered, queueTrackIds, isOnline, onlineSongIds) {
                    filtered.map { (_, track) ->
                        track.toBravaisUi(
                            queuedIds = queueTrackIds,
                            // 本地曲目都能收藏到歌单；在线曲目只有在能还原出平台歌（写回在线引用）时才给按钮，不假装本地。
                            canSaveToPlaylist = !isOnline || track.id in onlineSongIds,
                        )
                    }
                }
                val meta = if (query.isEmpty()) {
                    "${resolved.size} 首 · ${formatTime(totalMs)}"
                } else {
                    "${filtered.size} / ${resolved.size} 首"
                }
                val playId: (String) -> Unit = { id ->
                    val index = filtered.firstOrNull { it.second.id == id }?.first
                    if (index != null) onPlay(resolved, index)
                }
                // 专辑 / 歌手海报：封面、歌手、热门曲目（前 4 首）都来自当前集合的真实数据。
                val posterUi: BravaisPosterUi? = if (posterLayer) {
                    BravaisPosterUi(
                        kind = if (card.type == HomeCardType.ALBUM) BravaisPosterKind.ALBUM else BravaisPosterKind.ARTIST,
                        coverAlbumId = card.coverAlbumId,
                        coverUrl = card.coverUrl,
                        loadCover = loadCover,
                        artists = card.description,
                        songs = resolved.take(4).mapIndexed { index, track ->
                            BravaisPosterSong(
                                key = track.id,
                                title = track.title,
                                subtitle = track.displaySubtitle,
                                onClick = { onPlay(resolved, index) },
                            )
                        },
                    )
                } else {
                    null
                }

                // 聚焦卡快捷动作：先问上层回调；没给就复用应用现有的 Sheet / 歌单选择器。
                val collect: (Track) -> Unit = { track ->
                    if (onCollectTrack != null) onCollectTrack.invoke(track) else scratchpadHost?.collect(listOf(track))
                }
                val saveTrackToPlaylist: (Track) -> Unit = { track ->
                    if (onSaveToPlaylist != null) {
                        onSaveToPlaylist.invoke(track)
                    } else {
                        scratchpadHost?.playlistAddTarget = when {
                            isOnline -> onlineCollectionViewModel.songOf(track.id)?.let { PlaylistAddTarget.Online(it) }
                            else -> PlaylistAddTarget.Local(track)
                        }
                    }
                }

                val filter = BravaisFilterUi(
                    query = filterQuery,
                    onQueryChange = { filterQuery = it },
                    matchLabel = if (query.isNotEmpty()) "${filtered.size} / ${resolved.size}" else "",
                    editing = filterEditing,
                    onEditingChange = { filterEditing = it },
                    onClear = { filterQuery = "" },
                )
                // 菜单只放「过滤当前页」与「加入歌单」；「折叠到侧边」由缝自己追加在末尾（带分隔线）。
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
                            id = "add-to-playlist",
                            label = "加入歌单",
                            icon = FoliaIcons.Star,
                            dividerBefore = true,
                            disabled = collectionRefs.isEmpty(),
                            onClick = {
                                pickCreating = false
                                pickOpen = true
                            },
                        ),
                    )
                }
                val seamModel = BravaisCollectionSeamModel(
                    title = card.name,
                    meta = meta,
                    crumbs = crumbs,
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
                        lastOpenLevel = if (level == BravaisSeamLevel.HIDDEN) lastOpenLevel else level.ordinal
                        levelOverride = BravaisSeamLevel.HIDDEN.ordinal
                        panelOpen = false
                        filterEditing = false
                    },
                    onPopTo = onPopTo,
                    onExpandCrumbs = onExpandCrumbs,
                    onPlay = { if (resolved.isNotEmpty()) onPlay(resolved, 0) },
                    onShuffle = { if (resolved.isNotEmpty()) onPlay(resolved.shuffled(), 0) },
                    onEnqueue = { if (resolved.isNotEmpty()) onEnqueue(resolved) },
                    onOpenList = {
                        filterEditing = false
                        panelOpen = true
                    },
                )
                val panelModel = BravaisListPanelModel(
                    title = card.name,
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
                    onLocate = { key ->
                        filterQuery = ""
                        panelOpen = false
                        locateCardId = key
                        locateNonce += 1
                    },
                    highlightKey = if (listLinkedActive) wallHoverKey ?: linkedKey else null,
                    onHover = { key -> linkedKey = key },
                )
                // 在线集合 / 每日推荐：元数据行就是「重新拉取」按钮（major BravaisSeamMetaLine 的 reload）。
                // 走 refresh（保留旧曲目、不整屏 loading），缝不卸载；失败保留旧内容并结束 pending。
                val onlineKey = card.providerId?.let { "$it:${card.id}" }
                val reloadUi = if (isOnline) {
                    BravaisMetaReloadUi(
                        label = "重新拉取",
                        pending = onlineState.refreshing && onlineState.key == onlineKey,
                        enabled = !(onlineState.refreshing && onlineState.key == onlineKey),
                        onReload = {
                            if (onReload != null) {
                                onReload.invoke()
                            } else {
                                card.providerId?.let { providerId ->
                                    onlineCollectionViewModel.refresh(providerId, card.id)
                                }
                            }
                        },
                    )
                } else {
                    null
                }
                // 本地文件夹列表面板的排序工具（major `.bravais-panel-tools`）。
                val sortUi = if (sortable) {
                    BravaisPanelSortUi(
                        field = sortField.id,
                        options = LocalSortField.entries.map { FoliaSelectOption(it.id, it.label) },
                        ascending = sortDirection == SortDirection.ASC,
                        directionLabel = if (sortDirection == SortDirection.ASC) "升序" else "降序",
                        onField = { settingsViewModel.set("local_track_sort_field", it) },
                        onToggleDirection = {
                            settingsViewModel.set("local_track_sort_direction", sortDirection.reversed().id)
                        },
                    )
                } else {
                    null
                }
                // 缝内的「加入歌单」表单（major pick-playlist）：选中歌单 / 新建歌单都把整列可播放曲目写进去。
                val formUi: BravaisSeamFormUi? = if (pickOpen) {
                    BravaisSeamFormUi.PickPlaylist(
                        title = "加入歌单",
                        cancelLabel = "取消",
                        onCancel = cancelForm,
                        playlists = playlists.map { BravaisSeamPlaylistOption(id = it.id, name = it.name, detail = "${it.entryCount} 首") },
                        creating = pickCreating,
                        createLabel = "新建歌单…",
                        placeholder = "输入歌单名",
                        submitLabel = "创建",
                        emptyLabel = "还没有歌单",
                        onPick = { playlistId ->
                            pickOpen = false
                            pickCreating = false
                            if (collectionRefs.isNotEmpty()) playlistViewModel.addEntries(playlistId, collectionRefs)
                        },
                        onStartCreate = { pickCreating = true },
                        onCreate = { name ->
                            pickOpen = false
                            pickCreating = false
                            playlistViewModel.create(name) { id ->
                                if (collectionRefs.isNotEmpty()) playlistViewModel.addEntries(id, collectionRefs)
                            }
                        },
                    )
                } else {
                    null
                }
                // 内容身份：层（集合卡 id）+ 形态；过滤词 / 元数据变化不翻。
                val contentKey = "${target.variant.name}|${card.id}"

                BravaisStage(
                    items = items,
                    look = wallLook,
                    loadCover = loadCover,
                    onSelectItem = { selected -> playId(selected.id) },
                    surface = seamSurface,
                    seamLevel = level,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = fade.value },
                    seamLabel = card.name,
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
                    // 折叠（hidden）时边缘标签点一下恢复上一档；被拖出屏（collapsed）时交给 Stage 在当前视口重开。
                    onRestoreSeam = if (level == BravaisSeamLevel.HIDDEN) {
                        { levelOverride = lastOpenLevel }
                    } else {
                        null
                    },
                    onPlayItem = { selected ->
                        // 正在播放的那一首：播放键是暂停 / 继续（宿主给了开关时）。
                        if (selected.id == currentTrackId && onTogglePlayback != null) {
                            onTogglePlayback.invoke()
                        } else {
                            playId(selected.id)
                        }
                    },
                    onEnqueueItem = { selected ->
                        val index = filtered.firstOrNull { it.second.id == selected.id }?.first
                        if (index != null) onEnqueue(listOf(resolved[index]))
                    },
                    onCollectItem = { selected ->
                        filtered.firstOrNull { it.second.id == selected.id }?.second?.let(collect)
                    },
                    onSaveToPlaylistItem = { selected ->
                        filtered.firstOrNull { it.second.id == selected.id }?.second?.let(saveTrackToPlaylist)
                    },
                    likedCardIds = favoriteIds,
                    canLikeItem = { selected ->
                        filtered.firstOrNull { it.second.id == selected.id }?.second?.let(playerViewModel::canLike) == true
                    },
                    onLikeItem = { selected ->
                        filtered.firstOrNull { it.second.id == selected.id }?.second?.let(playerViewModel::toggleFavorite)
                    },
                    onEnterPlayer = onOpenPlayer,
                    onBack = stageBack,
                    isPlaying = isPlaying,
                    togglesCurrent = onTogglePlayback != null,
                    seam = {
                        BravaisCollectionSeam(
                            target = target,
                            model = seamModel,
                            actions = seamActions,
                            panel = panelModel,
                            look = wallLook,
                            contentKey = contentKey,
                            form = formUi,
                            metaReload = reloadUi,
                            sort = sortUi,
                            poster = posterUi,
                        )
                    },
                )
            }
        }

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

/**
 * 曲目 → 磁贴：角标是时长，标题是曲名，副标题是歌手；聚焦卡右上角给「收藏到速记簿 / 收藏到歌单」。
 * [canSaveToPlaylist] 由调用方判定（在线集合只有能还原平台歌时才给，本地集合都能给）。
 */
private fun Track.toBravaisUi(
    queuedIds: Set<String> = emptySet(),
    canSaveToPlaylist: Boolean = true,
): BravaisCardUi = BravaisCardUi(
    // id 保持曲目 id：墙上「正在播放」按它对齐；集合内曲目 id 唯一。
    id = id,
    name = title,
    subtitle = displaySubtitle,
    tag = formatTime(durationMs),
    coverAlbumId = albumId,
    // 在线条目带远端封面地址：墙上优先用它，不依赖进程内登记表。
    coverUrl = coverUrl,
    trackCount = 1,
    isTrack = true,
    artists = listOf(displaySubtitle),
    album = album.ifBlank { null },
    durationText = formatTime(durationMs),
    queued = id in queuedIds,
    // 速记簿按曲目 id 存，本端 / 在线曲目都能写；收藏到歌单是否可做见参数。
    canCollect = true,
    canSaveToPlaylist = canSaveToPlaylist,
)
