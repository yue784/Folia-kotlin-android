package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Track
import dev.folia.domain.model.onlineEntryOf
import dev.folia.domain.sorting.LocalSortField
import dev.folia.domain.sorting.SortDirection
import dev.folia.player.state.collection.LocalCollections
import dev.folia.player.state.collection.OnlineCollectionViewModel
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.hexgrid.state.rememberHexGridCamera
import dev.folia.player.ui.feature.hexgrid.view.GridSyncPill
import dev.folia.player.ui.feature.hexgrid.view.HexGridChrome
import dev.folia.player.ui.feature.hexgrid.view.HexGridItemUi
import dev.folia.player.ui.feature.hexgrid.view.HexGridView
import dev.folia.player.ui.feature.hexgrid.view.PolaroidLayout
import dev.folia.player.ui.feature.morph.LocalMorphFlight
import dev.folia.player.ui.feature.playlist.PlaylistAddTarget
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaConfirmDialog
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.search.PlaylistPickerDialog
import dev.folia.player.ui.screen.command.GridAction
import dev.folia.player.ui.screen.command.LocalGridSurface
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime

/**
 * 集合页（hex 六边形网格墙，major `grid/collection/GridView.tsx` 的 tracks 模式）：
 *
 * - **背景**：集合封面重度模糊（`scale-110 blur-[30px]`，日 0.18 / 夜 0.12），由统一 `loadCover` 取图；
 * - **卡片**：见 `PolaroidCard`（播放/入队按帧渐显、悬浮收藏、编辑移除、当前曲暂停/继续）；
 * - **Chrome**：返回 / 单胶囊标题（点开合 Cut-in、长按开命令面板）/ 右上只在后台刷新时出同步胶囊；
 * - **信息面板**：左 `top-24 w-80`，底部按播放条收底（[CollectionInfoPanel]）；
 * - **曲目侧栏**：右下 48dp 列表圆钮开合（上方 40dp 定位正在播放），行播放/入队/收藏/编辑移除；
 * - **返回阶梯**：侧栏 → 信息面板 → 编辑模式 → 退出（major 的 Escape 阶梯 + 编辑模式）；
 * - 窄视口（< 640dp）信息面板与侧栏互斥且收窄（不挡完墙），宽视口两者可同时开（major 左右各一）。
 *
 * 数据只走既有接口：`tracks` 与 `card.trackIds` 由宿主给（[CollectionSurfaceHost] 已按设置排好），
 * 在线集合的重新拉取走 [OnlineCollectionViewModel]（与宿主同一份）、播放/暂停走 [PlayerViewModel]、
 * 收藏到歌单走 [PlaylistViewModel]、封面走宿主传入的统一 `loadCover`；不另建读取或缓存。
 *
 * 与 major 的已知差异（能力/数据不足，均不画假按钮）：
 * - 集合内搜索（major 由命令面板过滤器承担）本端没有滤镜通道，未接；
 * - 不可播放徽标 / 来源标签：`Track` 没有下架/不可用/来源字段；
 * - 信息面板的订阅星、播放量、创建者头像昵称、每日推荐控件、重扫/整理标签/设置封面/导出：
 *   本端 `HomeCard` / `Track` 没有对应数据或写链路，缺回调即隐藏（改名/删除/编辑/移除由
 *   `onRenameCollection` / `onDeleteCollection` / `onEditCollection` / `onRemoveTrack` 由宿主接线）。
 */
@Composable
fun CollectionScreen(
    card: HomeCard,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    /** 正在播放的曲目 id：对应卡勾描边（契约 21 号 §4.3）；null = 读 PlayerViewModel。 */
    currentTrackId: String? = null,
    /**
     * 曲目所属歌手的入口（契约 01 §6 三级菜单）：专辑页里点歌手名 → 压一层歌手页。
     * null = 不提供入口（首页卡/文件夹/歌单打开时不需要）。不改变任何既有行为。
     */
    onOpenArtist: ((LibraryCollectionDescriptor) -> Unit)? = null,
    /** 曲目卡专辑行 → 压一层专辑集合（PolaroidCard 的 album 链接）。 */
    onOpenAlbum: ((LibraryCollectionDescriptor) -> Unit)? = null,
    /** 随机播放整个集合（契约 02 §1.6：播放全部右半的随机）。 */
    onPlayShuffled: ((List<Track>) -> Unit)? = null,
    /** 整个集合加入队列（契约 02 §1.6「入队」）；单曲入队也走它。null = 不画入队按钮。 */
    onEnqueue: ((List<Track>) -> Unit)? = null,
    /**
     * 打开命令面板（标题长按）。集合页的排序 / 信息面板 / 随机播放都在面板里，
     * 没有这条入口，那些命令就只能是"登记过但点不到"，所以入口必须真实存在。
     */
    onOpenCommands: (() -> Unit)? = null,
    /** 打开播放页：底部播放条整条可点（与首页、墙面主题同一个组件）。 */
    onOpenPlayer: () -> Unit = {},
    /** 打开登录 / 账户窗口：网格主题固定在右下角的那枚头像键。 */
    onOpenAccount: (() -> Unit)? = null,
    accountAvatarUrl: String? = null,
    accountSignedIn: Boolean = false,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    // ---- 以下为带默认值的可选参数（宿主接线前也能工作，全部向后兼容）----
    /** 正在播放；null = 读 PlayerViewModel 的 playback snapshot（与宿主同一份）。 */
    isPlaying: Boolean? = null,
    /** 当前曲暂停 / 继续；null = 用 PlayerViewModel.togglePlayback（仅「留在原处」模式生效）。 */
    onTogglePlayback: (() -> Unit)? = null,
    /** 「收藏到速记簿」：null = 屏幕内复用 ScratchpadSheet（同一份存储）。 */
    onCollectTrack: ((Track) -> Unit)? = null,
    /** 「收藏到歌单」：null = 屏幕内复用 PlaylistPickerDialog（同一份 PlaylistViewModel）。 */
    onSaveToPlaylist: ((Track) -> Unit)? = null,
    /** 整个集合收进速记簿；null = 信息面板不画这颗（本端没有整批速记的数据接口）。 */
    onCollectAll: ((List<Track>) -> Unit)? = null,
    /** 整个集合收藏到歌单；null = 屏幕内走 PlaylistPickerDialog（写入本地 / 在线引用）。 */
    onSaveAllToPlaylist: ((List<Track>) -> Unit)? = null,
    /** 改名（歌单/文件夹/集合）；null = 信息面板不画铅笔。 */
    onRenameCollection: ((String) -> Unit)? = null,
    /** 重新拉取（在线集合）；null = 在线集合走 OnlineCollectionViewModel.refresh。 */
    onReloadCollection: (() -> Unit)? = null,
    /** 编辑实体信息；null = 信息面板不画「编辑信息」。 */
    onEditCollection: (() -> Unit)? = null,
    /** 删除集合（确认后调用）；null = 信息面板不画删除。 */
    onDeleteCollection: (() -> Unit)? = null,
    /** 从集合移除单曲（「管理曲目」编辑模式下卡面/侧栏出现移除钮）；null = 不进编辑模式。 */
    onRemoveTrack: ((Track) -> Unit)? = null,
    playerViewModel: PlayerViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
    onlineCollectionViewModel: OnlineCollectionViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    // 网格视觉参数（契约 21 号 §3 / 23 号主页组）：全出血封面、方形卡、最小缩放与透明度。
    val fullBleed = settings["grid_view_full_bleed_cover"] == "true"
    val layoutMode = if (fullBleed) PolaroidLayout.FULL_BLEED else PolaroidLayout.POLAROID
    // major：方卡只在全出血下生效（HomePage.tsx:189-193）；相纸卡要留标签高度，不能被压方。
    val squareCards = settings["grid_view_square_card"] == "true" && fullBleed
    // 衰减出厂值取 FoliaHexGrid（0.45 / 0.4），不再写 0.62 / 0.7 的旧回落。
    val minCardScale = settings["grid_view_min_card_scale"]?.toFloatOrNull() ?: FoliaHexGrid.minScaleDefault
    val minCardOpacity = settings["grid_view_min_card_opacity"]?.toFloatOrNull() ?: FoliaHexGrid.minOpacityDefault
    // 排序规则只有一份：宿主（CollectionSurfaceHost）按设置排好再传 card.trackIds 进来，
    // 这里只读设置用于「发布给命令面板的当前值」与侧栏排序控件，不再排第二遍。supportsSort 决定
    // 发布哪些排序命令 + 侧栏排序菜单，与 host 的口径一致（宿主按描述符类型 folder 排序；虚拟「全部歌曲」
    // 的描述符类型也是 folder，因此 FOLDER + ALL_SONGS 都算）。
    val sortField = LocalSortField.fromId(settings["local_track_sort_field"])
    val sortDirection = SortDirection.fromId(settings["local_track_sort_direction"])
    val supportsSort = card.type == HomeCardType.FOLDER || card.type == HomeCardType.ALL_SONGS

    val resolved = remember(card.trackIds, tracks) {
        val byId = tracks.associateBy { it.id }
        card.trackIds.mapNotNull { id -> byId[id] }
    }
    // 播放 / 当前曲 / 队列状态：宿主传了就认宿主的，没传就读同一台 PlayerViewModel（不另建状态）。
    val snapshot by playerViewModel.snapshot.collectAsStateWithLifecycle()
    val currentId = currentTrackId ?: snapshot.currentTrack?.id
    val playing = isPlaying
        ?: (snapshot.status == PlaybackStatus.PLAYING || snapshot.status == PlaybackStatus.PREPARING)
    // major useGridStayPlayback：只有「播放后留在原处」时当前曲的播放钮才变暂停/继续。
    val playbackEntry = settings["playback_entry_view"]
    val stayMode = playbackEntry == null || playbackEntry == "stay"
    val togglePlayback: (() -> Unit)? = if (stayMode) {
        onTogglePlayback ?: { playerViewModel.togglePlayback() }
    } else {
        null
    }
    val currentIndex = resolved.indexOfFirst { it.id == currentId }

    // 在线集合的重新拉取（与 CollectionSurfaceHost 同一个 OnlineCollectionViewModel 实例）。
    val providerId = card.providerId
    val isOnline = providerId != null
    val onlineKey = providerId?.let { "$it:${card.id}" }
    val onlineState by onlineCollectionViewModel.state.collectAsStateWithLifecycle()
    val reloading = isOnline && onlineState.refreshing && onlineState.key == onlineKey
    val reload: (() -> Unit)? = when {
        onReloadCollection != null -> onReloadCollection
        else -> providerId?.let { id -> { onlineCollectionViewModel.refresh(id, card.id) } }
    }

    // 收藏到速记簿 / 收藏到歌单：先问宿主回调；没给就屏幕内复用应用现有的 Sheet / 歌单选择器。
    var collectTrackTarget by remember { mutableStateOf<Track?>(null) }
    var saveTarget by remember { mutableStateOf<PlaylistAddTarget?>(null) }
    var saveAllOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val collectTrackAction: (Track) -> Unit = { track ->
        val hostCollect = onCollectTrack
        if (hostCollect != null) hostCollect(track) else collectTrackTarget = track
    }
    val saveTrackAction: (Track) -> Unit = { track ->
        val hostSave = onSaveToPlaylist
        if (hostSave != null) {
            hostSave(track)
        } else {
            saveTarget = when {
                providerId != null -> onlineCollectionViewModel.songOf(track.id)?.let { PlaylistAddTarget.Online(it) }
                else -> PlaylistAddTarget.Local(track)
            }
        }
    }
    // 整个集合收藏到歌单（信息面板）：宿主没接管时也走同一个 PlaylistPickerDialog / PlaylistViewModel。
    val addAllToPlaylist: (String) -> Unit = { playlistId ->
        if (isOnline) {
            val refs = resolved.mapNotNull { track ->
                onlineCollectionViewModel.songOf(track.id)?.let { song -> onlineEntryOf(song) }
            }
            if (refs.isNotEmpty()) playlistViewModel.addEntries(playlistId, refs)
        } else {
            playlistViewModel.addLocalTracks(playlistId, resolved.map { it.id })
        }
    }
    val playlists by playlistViewModel.summaries.collectAsStateWithLifecycle()
    val playlistMessage by playlistViewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(playlistMessage) {
        playlistMessage?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        if (playlistMessage != null) playlistViewModel.clearMessage()
    }

    // §5.6 / §11：相机与焦点状态放状态持有者，按集合键恢复，不放 rememberSaveable 散件。
    val camera = rememberHexGridCamera(card.id)
    // Cut-in 信息面板（契约 02 §1.5）：默认收起，点标题展开；返回键先收面板再退页面。
    var infoOpen by remember(card.id) { mutableStateOf(false) }
    // 曲目侧栏：右下「列表」圆钮开合；返回键先关侧栏再关信息面板（major Escape 阶梯）。
    var sidePanelOpen by remember(card.id) { mutableStateOf(false) }
    // 编辑模式：卡面/侧栏出现移除钮（需要 onRemoveTrack）。
    var editMode by remember(card.id) { mutableStateOf(false) }
    // 定位正在播放 / 侧栏滚到聚焦行：序号递增触发（同一下标重复点也生效）。
    var locateNonce by remember(card.id) { mutableIntStateOf(0) }
    var revealNonce by remember(card.id) { mutableIntStateOf(0) }
    // 删除动作（确认框在页面层弹；null = 没有删除能力，面板不画删除钮）。
    val deleteAction = onDeleteCollection

    // 返回阶梯：1) 曲目侧栏 → 2) 信息面板 → 3) 编辑模式 → 4) 退出（major Escape 阶梯 + 编辑模式）。
    // 系统返回键与左上 40dp 返回圆钮走同一条阶梯：major 的圆钮是 onDone（直接退出）、系统 Escape 才是
    // 阶梯；Android 上两条返回路径若行为不同会让人以为按钮坏了，这里统一成阶梯。
    val backLadder: () -> Unit = {
        when {
            sidePanelOpen -> sidePanelOpen = false
            infoOpen -> infoOpen = false
            editMode -> editMode = false
            else -> onBack()
        }
    }
    BackHandler(onBack = backLadder)

    // 命令面板的集合作用域（契约 11 §1.4）：把「这一屏能做什么 + 现在是什么值」发布出去，
    // 排序 / 信息面板 / 随机播放因此有了不依赖按钮的入口；离屏即撤，不留死条目。
    val gridScope = LocalGridSurface.current
    val pageToken = remember(card.id) { Any() }
    DisposableEffect(gridScope, pageToken) {
        onDispose { gridScope?.detach(pageToken) }
    }
    SideEffect {
        if (gridScope != null) {
            val available = buildSet {
                // 空集合不发布信息面板 / 随机播放：那一屏只有空态，命令点了不会有任何反应。
                if (resolved.isNotEmpty()) add(GridAction.TOGGLE_INFO_PANEL)
                if (resolved.size > 1) add(GridAction.SHUFFLE_PLAY)
                if (supportsSort) {
                    add(GridAction.SORT_FILE_NAME)
                    add(GridAction.SORT_MODIFIED_DATE)
                    add(GridAction.SORT_ALBUM_TRACK)
                    add(GridAction.TOGGLE_SORT_DIRECTION)
                }
            }
            val handler: (GridAction) -> Unit = { action ->
                when (action) {
                    GridAction.SORT_FILE_NAME -> settingsViewModel.set("local_track_sort_field", LocalSortField.FILE_NAME.id)
                    GridAction.SORT_MODIFIED_DATE -> settingsViewModel.set("local_track_sort_field", LocalSortField.MODIFIED.id)
                    GridAction.SORT_ALBUM_TRACK -> settingsViewModel.set("local_track_sort_field", LocalSortField.ALBUM_TRACK.id)
                    GridAction.TOGGLE_SORT_DIRECTION ->
                        settingsViewModel.set("local_track_sort_direction", sortDirection.reversed().id)
                    GridAction.TOGGLE_INFO_PANEL -> infoOpen = !infoOpen
                    GridAction.SHUFFLE_PLAY ->
                        onPlayShuffled?.invoke(resolved) ?: onPlay(resolved.shuffled(), 0)
                }
            }
            gridScope.attach(
                token = pageToken,
                collectionName = card.name,
                trackCount = resolved.size,
                available = available,
                sortField = sortField,
                sortDirection = sortDirection,
                infoPanelOpen = infoOpen,
                handler = handler,
            )
        }
    }

    val bgAlbumId = card.coverAlbumId.takeIf { it >= 0 }
        ?: resolved.firstOrNull()?.albumId?.takeIf { it >= 0 }
        ?: -1

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        // ---- 背景：集合封面的重度模糊（major `GridView.tsx:1650-1659`：scale-110 blur-[30px]，日 0.18 / 夜 0.12）----
        if (bgAlbumId >= 0) {
            FoliaCover(
                key = "grid-collection-bg:$bgAlbumId",
                load = { loadCover(bgAlbumId, 256) },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.1f
                        scaleY = 1.1f
                    }
                    .blur(30.dp),
            )
            // 等价 major 的 opacity：图上盖一层底色，夜间留 12%、日间留 18%。
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.background.copy(alpha = if (colors.isDark) 0.88f else 0.82f)),
            )
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            // 面板的视口适配：窄视口（< 640dp）收窄到 80% 视口宽；宽视口用 major 的 320dp 宽。
            // 两个 320dp 面板并列需要 320×2 + 24×2 + 中间 16 = 704dp；不足时互斥（否则会叠在一起）。
            val narrow = maxWidth < 640.dp
            val panelsExclusive = maxWidth < 704.dp
            val panelWidth = if (narrow) minOf(320.dp, maxWidth * 0.80f) else 320.dp
            val sideInset = if (narrow) 12.dp else 24.dp
            // Chrome 占据顶部（20dp 起，单胶囊最高约 90dp）：面板在窄视口多让一点，避免压住标题。
            val panelTop = if (narrow) 112.dp else 96.dp

            if (resolved.isEmpty()) {
                FoliaEmptyState(
                    message = "这个集合里还没有歌",
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // 曲目 → feature 自有 UI 模型（§13.2 D2：feature 不依赖 state 层类型）。
                val items = remember(resolved) {
                    resolved.map { track ->
                        HexGridItemUi(
                            id = track.id,
                            name = track.title,
                            subtitle = track.displaySubtitle,
                            detail = track.album,
                            durationText = formatTime(track.durationMs),
                            coverAlbumId = track.albumId,
                            // 在线歌的远端封面直传：合成 id 失效时仍能出图。
                            coverUrl = track.coverUrl,
                            isTrack = true,
                        )
                    }
                }
                val enqueueTrack: ((Track) -> Unit)? = onEnqueue?.let { enqueue ->
                    { track: Track -> enqueue(listOf(track)) }
                }
                val shuffleAction: () -> Unit = {
                    onPlayShuffled?.invoke(resolved) ?: onPlay(resolved.shuffled(), 0)
                }

                // 移形换影的落点：把网格容器实测矩形交给飞行层（契约 18 号 §4.5 D9）。
                val morph = LocalMorphFlight.current
                Box(
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { morph?.land(it.boundsInRoot()) },
                ) {
                    HexGridView(
                        items = items,
                        camera = camera,
                        loadCover = loadCover,
                        onSelect = { index -> onPlay(resolved, index) },
                        emptyMessage = "这个集合里还没有歌",
                        currentId = currentId,
                        onOpenArtist = onOpenArtist?.let { open ->
                            { id ->
                                resolved.firstOrNull { it.id == id }?.let { track ->
                                    open(LocalCollections.artistOf(track, tracks))
                                }
                            }
                        },
                        onOpenAlbum = onOpenAlbum?.let { open ->
                            { id ->
                                resolved.firstOrNull { it.id == id }?.let { track ->
                                    open(LocalCollections.albumOf(track, tracks))
                                }
                            }
                        },
                        layoutMode = layoutMode,
                        minCardScale = minCardScale,
                        minCardOpacity = minCardOpacity,
                        squareCards = squareCards,
                        // 当前曲暂停/继续（major useGridStayPlayback）：只有留在原处时播放键才变暂停/继续。
                        isPlaying = playing,
                        onTogglePlayback = togglePlayback,
                        // 单曲入队 / 收进速记簿 / 收藏到歌单 / 编辑模式移除：缺回调的那一颗不画。
                        onAddQueue = enqueueTrack?.let { enqueue ->
                            { index -> resolved.getOrNull(index)?.let { enqueue(it) } }
                        },
                        onCollect = { index -> resolved.getOrNull(index)?.let(collectTrackAction) },
                        onSaveToPlaylist = { index -> resolved.getOrNull(index)?.let(saveTrackAction) },
                        isEditMode = editMode,
                        onRemoveTrack = onRemoveTrack?.let { remove ->
                            { index -> resolved.getOrNull(index)?.let { remove(it) } }
                        },
                        // 集合页按 major：点卡只居中，播放走右下播放钮（焦点卡点击不再直接起播）。
                        openWhenFocusedOnCardClick = false,
                        locateIndex = currentIndex.takeIf { it >= 0 },
                        locateNonce = locateNonce,
                    )
                }

                HexGridChrome(
                    onTitleClick = {
                        // 放不下两个面板时信息面板与侧栏互斥；够宽时按 major 左右独立。
                        if (!infoOpen && panelsExclusive) sidePanelOpen = false
                        infoOpen = !infoOpen
                    },
                    onTitleLongClick = onOpenCommands,
                    titlePanelOpen = infoOpen,
                    title = card.name,
                    subtitle = card.description.takeIf { it.isNotBlank() && it != card.name }
                        ?: sectionLabel(card),
                    onBack = backLadder,
                    // 右上角只有后台同步/重试胶囊（major 没有「歌手 / 播放全部」）：本端在线集合的
                    // 重新拉取在信息面板里触发，刷新期间这里显示禁用态的「同步中」。
                    trailing = if (isOnline && reloading) {
                        {
                            GridSyncPill(
                                label = "同步中",
                                onClick = {},
                                retrying = true,
                            )
                        }
                    } else {
                        null
                    },
                )

                // ---- 面板 / FAB 层：先扣掉 safeDrawing（状态栏、横屏挖孔、手势区、输入法）----
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    // 右下：列表圆钮（48dp，major GridListSearchButton 的点击动作）+ 上方定位正在播放（40dp）。
                    // 位置在播放条上方 8dp（播放条 = 8 + 56 + 8 = 72，safe 底已含导航条）。
                    val glassContainer = if (colors.isDark) {
                        Color.Black.copy(alpha = 0.40f)
                    } else {
                        Color.White.copy(alpha = 0.70f)
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 80.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (currentIndex >= 0) {
                            // 定位正在播放：当前曲在本页才亮（major isHere）；点了卡面居中 + 侧栏滚到那一行。
                            FoliaCircleIconButton(
                                icon = FoliaIcons.Crosshair,
                                contentDescription = "定位正在播放",
                                onClick = {
                                    locateNonce += 1
                                    revealNonce += 1
                                },
                                modifier = Modifier.shadow(8.dp, CircleShape),
                                size = 40.dp,
                                iconSize = 18.dp,
                                tint = colors.accent,
                                container = glassContainer,
                            )
                        }
                        FoliaCircleIconButton(
                            icon = FoliaIcons.List,
                            contentDescription = "曲目列表",
                            onClick = {
                                if (!sidePanelOpen) {
                                    if (panelsExclusive) infoOpen = false
                                    sidePanelOpen = true
                                }
                            },
                            modifier = Modifier.shadow(12.dp, CircleShape),
                            size = 48.dp,
                            iconSize = 20.dp,
                            tint = colors.primary,
                            container = glassContainer,
                        )
                    }

                    // ---- Cut-in 信息面板：left-6 top-24 w-80，底部按播放条收底 ----
                    AnimatedVisibility(
                        visible = infoOpen,
                        enter = fadeIn(tween(350, easing = gridPanelEase)) +
                            slideInHorizontally(tween(350, easing = gridPanelEase)) { -it / 3 } +
                            scaleIn(tween(350, easing = gridPanelEase), initialScale = 0.95f),
                        exit = fadeOut(tween(350, easing = gridPanelEase)) +
                            slideOutHorizontally(tween(350, easing = gridPanelEase)) { -it / 3 } +
                            scaleOut(tween(350, easing = gridPanelEase), targetScale = 0.95f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = sideInset, top = panelTop, bottom = 80.dp)
                            .width(panelWidth),
                    ) {
                        CollectionInfoPanel(
                            card = card,
                            tracks = resolved,
                            loadCover = loadCover,
                            onPlayAll = { onPlay(resolved, 0) },
                            onShuffleAll = shuffleAction,
                            onEnqueue = onEnqueue?.let { enqueue -> { enqueue(resolved) } },
                            onOpenArtist = if (card.type == HomeCardType.ALBUM && resolved.isNotEmpty()) {
                                onOpenArtist?.let { open ->
                                    { open(LocalCollections.artistOf(resolved.first(), tracks)) }
                                }
                            } else {
                                null
                            },
                            onCollectAll = onCollectAll?.let { collectAll -> { collectAll(resolved) } },
                            // 收藏到歌单：宿主接管时交宿主；否则屏内走同一个歌单选择器（真实写入）。
                            onSaveAllToPlaylist = {
                                val hostSave = onSaveAllToPlaylist
                                if (hostSave != null) hostSave(resolved) else saveAllOpen = true
                            },
                            onReload = reload,
                            reloading = reloading,
                            onRename = onRenameCollection,
                            onToggleEditMode = if (onRemoveTrack != null) {
                                { editMode = !editMode }
                            } else {
                                null
                            },
                            onEditCollection = onEditCollection,
                            editingCollection = editMode,
                            onDelete = if (deleteAction != null) {
                                { confirmDelete = true }
                            } else {
                                null
                            },
                        )
                    }

                    // ---- 曲目侧栏：right-6 top-24 w-80，底部按播放条收底 ----
                    GridTrackPanel(
                        open = sidePanelOpen,
                        onClose = { sidePanelOpen = false },
                        title = card.name,
                        tracks = resolved,
                        loadCover = loadCover,
                        focusedIndex = camera.focusedIndex,
                        onPlay = { index -> onPlay(resolved, index) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = sideInset, top = panelTop, bottom = 80.dp)
                            .width(panelWidth),
                        onLocate = if (currentIndex >= 0) {
                            {
                                locateNonce += 1
                                revealNonce += 1
                            }
                        } else {
                            null
                        },
                        isPlayingHere = currentIndex >= 0,
                        revealNonce = revealNonce,
                        onCollect = collectTrackAction,
                        onEnqueue = enqueueTrack,
                        isEditMode = editMode,
                        onRemove = onRemoveTrack,
                        sort = if (supportsSort) {
                            GridTrackSortUi(
                                field = sortField,
                                direction = sortDirection,
                                onDirectionChange = {
                                    settingsViewModel.set("local_track_sort_direction", sortDirection.reversed().id)
                                },
                                onFieldChange = { field ->
                                    settingsViewModel.set("local_track_sort_field", field.id)
                                },
                            )
                        } else {
                            null
                        },
                    )
                }
            }
        }

        // 底部播放条：与首页 / 墙面主题同一个组件（设计稿那条「时间 · 细线 · 白圆键」）。
        if (resolved.isNotEmpty()) {
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                // 网格集合页同样没有墙。
                showWallLook = false,
                onOpenAccount = onOpenAccount,
                accountAvatarUrl = accountAvatarUrl,
                accountSignedIn = accountSignedIn,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }

    // 「收藏到速记簿 / 收藏到歌单」：复用应用现有 Sheet / 选择器（与 Bravais 同一份实现）。
    CollectionActionDialogs(
        collectTrack = collectTrackTarget,
        onDismissCollect = { collectTrackTarget = null },
        saveTarget = saveTarget,
        onDismissSave = { saveTarget = null },
        tracks = tracks,
        playerViewModel = playerViewModel,
        playlistViewModel = playlistViewModel,
    )

    // 整个集合「收藏到歌单」：同一个 PlaylistPickerDialog，写入本地 id 或在线引用。
    if (saveAllOpen) {
        PlaylistPickerDialog(
            title = "「${card.name}」的 ${resolved.size} 首",
            playlists = playlists,
            onAdd = { playlistId ->
                addAllToPlaylist(playlistId)
                saveAllOpen = false
            },
            onCreate = { name ->
                playlistViewModel.create(name) { id -> addAllToPlaylist(id) }
                saveAllOpen = false
            },
            onDismiss = { saveAllOpen = false },
        )
    }

    // 删除确认（major 两个 ConfirmDialog 的等价）：确认后才调用宿主的删除动作。
    if (confirmDelete && deleteAction != null) {
        FoliaConfirmDialog(
            open = true,
            title = "删除「${card.name}」？",
            description = "删除后无法恢复。",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                confirmDelete = false
                deleteAction.invoke()
            },
            onDismissRequest = { confirmDelete = false },
        )
    }
}

private fun sectionLabel(card: HomeCard): String = when (card.type) {
    HomeCardType.ALL_SONGS -> "全部歌曲"
    HomeCardType.FOLDER -> "文件夹"
    HomeCardType.ALBUM -> "专辑"
    HomeCardType.ARTIST -> "歌手"
    HomeCardType.PLAYLIST -> "歌单"
    HomeCardType.ONLINE_PLAYLIST -> "在线歌单"
    HomeCardType.ONLINE_DAILY -> "每日推荐"
    HomeCardType.ONLINE_ALBUM -> "专辑"
    HomeCardType.PERSONAL_FM -> "私人 FM"
}
