package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.GridMorph
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.PlaylistEntryRef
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
import dev.folia.player.ui.feature.scratchpad.LocalScratchpadHost
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaConfirmDialog
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaSearchField
import dev.folia.player.ui.kit.foliaBackdropSource
import dev.folia.player.ui.kit.rememberFoliaBackdrop
import dev.folia.player.ui.search.PlaylistPickerDialog
import dev.folia.player.ui.screen.command.GridAction
import dev.folia.player.ui.screen.command.LocalGridSurface
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.theme.FoliaGridMotion
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.util.formatTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 集合页（hex 六边形网格墙，major `grid/collection/GridView.tsx` 的 tracks 模式）：
 *
 * - **背景**：集合封面重度模糊（`scale-110 blur-[30px]`，日 0.18 / 夜 0.12），由统一 `loadCover` 取图；
 * - **卡片**：见 `PolaroidCard`（播放/入队按帧渐显、悬浮收藏、编辑移除、当前曲暂停/继续）；
 * - **Chrome**：返回 / 单胶囊标题（点开合 Cut-in、长按开命令面板）/ 右上只在后台刷新时出同步胶囊；
 * - **信息面板**：左 `top-24 w-80`，底部按播放条收底（[CollectionInfoPanel]）；
 * - **曲目侧栏**：右下 48dp 列表圆钮开合（上方 40dp 定位正在播放），行播放/入队/收藏/编辑移除；
 * - **集合内过滤**：顶部居中 `FoliaSearchField` 浮层（右下搜索圆钮 / 列表圆钮左滑打开），
 *   过滤词按集合 `rememberSaveable`、默认空；过滤后的列表就是墙、信息面板计数、侧栏与
 *   「播放全部/随机/入队/收藏」的作用范围（major `useCollectionView` 的 `contextActionTracks`）；
 *   显示匹配数 / 清除（先清空再关闭）、过滤后无命中出空态；返回键先收过滤再退。
 *   不做 major 命令面板的 `--play` / `--add` 语法，也不改 CommandPalette（差异登记）。
 * - **返回阶梯**：过滤 → 侧栏 → 信息面板 → 编辑模式 → 退出（major 的 Escape 阶梯 + 过滤 + 编辑模式）；
 * - 窄视口（< 640dp）信息面板与侧栏互斥且收窄（不挡完墙），宽视口两者可同时开（major 左右各一）。
 *
 * 数据只走既有接口：`tracks` 与 `card.trackIds` 由宿主给（[CollectionSurfaceHost] 已按设置排好），
 * 在线集合的重新拉取走 [OnlineCollectionViewModel]（与宿主同一份）、播放/暂停走 [PlayerViewModel]、
 * 收藏到歌单走 [PlaylistViewModel]、封面走宿主传入的统一 `loadCover`；不另建读取或缓存。
 * Folia 歌单详情墙（[GridPlaylistScreen]）也复用本屏：歌单的改名/删除/加曲/调序/导出/移除由宿主
 * 回调 `onRenameCollection` / `onDeleteCollection` / `onAddTracks` / `onEditOrder` /
 * `onExportCollection` / `onRemoveTrack` 接入；缺回调就不画对应按钮。
 *
 * 与 major 的已知差异（能力/数据不足，均不画假按钮）：
 * - 过滤只按歌名/歌手/专辑名匹配，不带 major 命令面板的 `--play` / `--add` 动作语法；
 * - 不可播放徽标 / 来源标签：`Track` 没有下架/不可用/来源字段；
 * - 信息面板的订阅星、播放量、创建者头像昵称、每日推荐控件：本端 `HomeCard` / `Track`
 *   没有对应数据（创建者字段仅在首页在线卡上有）；重扫/整理标签/设置封面/编辑实体等写链路缺失，
 *   缺回调即隐藏。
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
    /** 「收藏到速记簿」：null = 直接写入全局速记簿宿主（同一份存储）。 */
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
    /**
     * 每首曲目 → 写入歌单的条目类型（Folia 歌单详情墙混排本地/在线条目时用）。
     * null = 按集合类型推断（在线集合查 OnlineCollectionViewModel，本地集合用本地引用）。
     * 写回歌单（单曲/整批「收藏到歌单」）时用它保住在线条目的在线引用，不降级成本地 id。
     */
    playlistEntryTargetFor: ((Track) -> PlaylistAddTarget?)? = null,
    /** 歌单加曲（Folia 歌单详情墙）；null = 信息面板不画「加入曲目」。 */
    onAddTracks: (() -> Unit)? = null,
    /** 管理曲目顺序（Folia 歌单详情墙的 PlaylistTrackEditorDialog）；null = 信息面板不画「调整顺序」。 */
    onEditOrder: (() -> Unit)? = null,
    /** 导出歌单（Folia 歌单详情墙）；null = 信息面板不画「导出歌单」。 */
    onExportCollection: (() -> Unit)? = null,
    /**
     * 顶层从首页打开的这一层允许返程飞回首页卡（major `gridHostTransitions.beforeBack`：
     * `depth <= 1 && origin === 'home' && lastHome`）。
     */
    allowReturnFlight: Boolean = false,
    /** 栈深 > 1 的嵌套层返回允许返程飞回上一层中心卡（`armNestedExit`）；目录/搜索入口不开。 */
    allowNestedFlight: Boolean = false,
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
    // 集合内过滤（major `useCollectionView` + `matchTrackIndexes`）：过滤后的列表就是墙、信息面板、
    // 曲目侧栏与「播放全部/随机/入队/收藏」的作用范围（contextActionTracks）。过滤词按集合记住，默认空。
    var filterQuery by rememberSaveable(card.id) { mutableStateOf("") }
    var filterOpen by rememberSaveable(card.id) { mutableStateOf(false) }
    // 只有「进入本层后的第一次组合」跳过镜头复位（相机另有恢复记录，返回本层/旋转时不该被拉回 0）；
    // 这个标记故意不 rememberSaveable：恢复时它回到 false，正好让首次运行只做初始化、不复位镜头。
    var filterInitialized by remember(card.id) { mutableStateOf(false) }
    val filterFocus = remember { FocusRequester() }
    // 只有用户主动打开过滤时才请求焦点（恢复出的过滤浮层不自动弹键盘）。
    var filterFocusPending by remember { mutableStateOf(false) }
    val normalizedQuery = filterQuery.trim()
    val visibleTracks = remember(resolved, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            resolved
        } else {
            // 与 major `getTrackSearchText` 同口径：歌名 / 歌手 / 专辑名（不匹配网格项的展示名）。
            resolved.filter { track ->
                track.title.contains(normalizedQuery, ignoreCase = true) ||
                    track.artist.contains(normalizedQuery, ignoreCase = true) ||
                    track.album.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }
    // 播放 / 当前曲 / 队列状态：宿主传了就认宿主的，没传就读同一台 PlayerViewModel（不另建状态）。
    // 只订离散字段（当前曲 id + 是否在播）：引擎播放中每 50ms 发一次进度，直接 collect 整份
    // snapshot 会让整页 20Hz 重组（全屏 30dp 模糊背景、六边形墙、侧栏与所有按钮全部重算）。
    val observedPlayback by remember(playerViewModel) {
        playerViewModel.snapshot
            .map { snapshot ->
                CollectionPlaybackMarker(
                    currentId = snapshot.currentTrack?.id,
                    playing = snapshot.status == PlaybackStatus.PLAYING ||
                        snapshot.status == PlaybackStatus.PREPARING,
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playerViewModel.snapshot.value.toCollectionMarker())
    val currentId = currentTrackId ?: observedPlayback.currentId
    val playing = isPlaying ?: observedPlayback.playing
    // major useGridStayPlayback：只有「播放后留在原处」时当前曲的播放钮才变暂停/继续。
    val playbackEntry = settings["playback_entry_view"]
    val stayMode = playbackEntry == null || playbackEntry == "stay"
    val togglePlayback: (() -> Unit)? = remember(stayMode, onTogglePlayback, playerViewModel) {
        if (stayMode) onTogglePlayback ?: { playerViewModel.togglePlayback() } else null
    }
    // 当前曲在当前可见（过滤后）列表里的下标：定位按钮、当前描边与侧栏高亮都用它。
    val currentIndex = visibleTracks.indexOfFirst { it.id == currentId }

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

    // 收藏到速记簿 / 收藏到歌单：先问宿主回调；没给就直接写入全局速记簿宿主 / 弹出歌单选择器。
    val scratchpadHost = LocalScratchpadHost.current
    var saveTarget by remember { mutableStateOf<PlaylistAddTarget?>(null) }
    var saveAllOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val collectTrackAction: (Track) -> Unit = remember(onCollectTrack, scratchpadHost) {
        { track ->
            val hostCollect = onCollectTrack
            if (hostCollect != null) hostCollect(track) else scratchpadHost?.collect(listOf(track))
        }
    }
    val saveTrackAction: (Track) -> Unit = remember(onSaveToPlaylist, playlistEntryTargetFor, providerId, onlineCollectionViewModel) {
        { track ->
            val hostSave = onSaveToPlaylist
            if (hostSave != null) {
                hostSave(track)
            } else {
                // Folia 歌单混排本地/在线条目：宿主给了条目目标就按条目原类型写回（保住在线引用）；
                // 否则按集合类型推断（在线集合查 OnlineCollectionViewModel，本地集合用本地引用）。
                val entryTarget = playlistEntryTargetFor?.invoke(track)
                saveTarget = entryTarget ?: when {
                    providerId != null -> onlineCollectionViewModel.songOf(track.id)?.let { PlaylistAddTarget.Online(it) }
                    else -> PlaylistAddTarget.Local(track)
                }
            }
        }
    }
    // 整个集合收藏到歌单（信息面板）：宿主没接管时也走同一个 PlaylistPickerDialog / PlaylistViewModel。
    // 作用范围 = 当前可见（过滤后）列表，与 major 的 contextActionTracks 一致。
    val addAllToPlaylist: (String) -> Unit = { playlistId ->
        if (isOnline) {
            val refs = visibleTracks.mapNotNull { track ->
                onlineCollectionViewModel.songOf(track.id)?.let { song -> onlineEntryOf(song) }
            }
            if (refs.isNotEmpty()) playlistViewModel.addEntries(playlistId, refs)
        } else if (playlistEntryTargetFor != null) {
            val resolver = playlistEntryTargetFor
            val refs = visibleTracks.mapNotNull { track ->
                when (val target = resolver.invoke(track)) {
                    is PlaylistAddTarget.Local -> PlaylistEntryRef.Local(target.track.id)
                    is PlaylistAddTarget.Online -> onlineEntryOf(target.song)
                    null -> null
                }
            }
            if (refs.isNotEmpty()) playlistViewModel.addEntries(playlistId, refs)
        } else {
            playlistViewModel.addLocalTracks(playlistId, visibleTracks.map { it.id })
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
    // 定位正在播放 / 过滤后复位 / 侧栏滚到聚焦行：序号递增触发（同一下标重复点也生效）。
    // 过滤词变化与「定位」共用一条居中指令通道（HexGridView 的 locateIndex/locateNonce）。
    var centerIndex by remember(card.id) { mutableIntStateOf(0) }
    var centerNonce by remember(card.id) { mutableIntStateOf(0) }
    var revealNonce by remember(card.id) { mutableIntStateOf(0) }
    // 定位请求的目标行（过滤复位=0、定位正在播放=当前曲下标）；侧栏按它滚，不再依赖
    // focusedIndex 的滞后提交（居中 spring 跑完才写 focusedIndex，之前会先滚到旧行）。
    var revealTargetIndex by remember(card.id) { mutableIntStateOf(0) }
    // 删除动作（确认框在页面层弹；null = 没有删除能力，面板不画删除钮）。
    val deleteAction = onDeleteCollection

    val bgAlbumId = card.coverAlbumId.takeIf { it >= 0 }
        ?: resolved.firstOrNull()?.albumId?.takeIf { it >= 0 }
        ?: -1
    // 移形换影：去程落点由 HexGridView 的中心卡上报，返程起飞在真实退出前用同一矩形武装；
    // 用状态容器而非 by mutableStateOf 保存矩形，避免拖拽帧的高频回调触发整屏重组。
    val morph = LocalMorphFlight.current
    val reducedMorph = LocalReducedMorph.current
    val heroBounds = remember { mutableStateOf<Rect?>(null) }
    // 曲目 180° 翻出：宿主移除前先让卡在墙上播完 460ms 动画。
    val removingIdsState = remember { mutableStateOf(emptySet<String>()) }
    val removingIds by removingIdsState
    val removeScope = rememberCoroutineScope()
    // 页面根的淡入/淡出统一由导航根的双层交接承担，避免与新屏淡入叠成双重黑场。
    // 这里只保留「返程已武装」防重入标记与其余卡散开的触发序号。
    var pageExiting by remember { mutableStateOf(false) }
    var scatterNonce by remember(camera) { mutableIntStateOf(0) }

    // 过滤词变化（首次进入/恢复除外）把镜头复位到下标 0（major `GridView.tsx:993-1005`：
    // 过滤词变了就 centerOnIndex(0)）。清空过滤同样复位。
    LaunchedEffect(normalizedQuery) {
        if (!filterInitialized) {
            filterInitialized = true
        } else {
            centerIndex = 0
            revealTargetIndex = 0
            centerNonce += 1
            revealNonce += 1
        }
    }
    // 搜索入口：打开/聚焦过滤浮层时收起两侧面板（浮层在顶部居中，窄视口会压住面板）。
    val openFilter: () -> Unit = {
        sidePanelOpen = false
        infoOpen = false
        if (filterOpen) {
            runCatching { filterFocus.requestFocus() }
        } else {
            filterOpen = true
            filterFocusPending = true
        }
    }
    val openFilterLatest = rememberUpdatedState(openFilter)
    // 浮层刚出现时输入框还没进组合，requestFocus 要等它挂上后再发（打开时聚焦；恢复时不抢焦点）。
    LaunchedEffect(filterOpen, filterFocusPending) {
        if (filterOpen && filterFocusPending) {
            runCatching { filterFocus.requestFocus() }
            filterFocusPending = false
        }
    }

    // 返回阶梯：1) 过滤（先收过滤）→ 2) 曲目侧栏 → 3) 信息面板 → 4) 编辑模式 → 5) 退出
    // （major Escape 阶梯 + 编辑模式；过滤在 major 里是最先被 Escape 清掉的一层）。
    // 系统返回键与左上 40dp 返回圆钮走同一条阶梯：major 的圆钮是 onDone（直接退出）、系统 Escape 才是
    // 阶梯；Android 上两条返回路径若行为不同会让人以为按钮坏了，这里统一成阶梯。
    val backLadder: () -> Unit = backLadder@ {
        when {
            filterOpen || filterQuery.isNotEmpty() -> {
                // 清掉过滤并关掉浮层：返回后回到完整墙，不留下看不见的过滤状态。
                filterQuery = ""
                filterOpen = false
            }
            sidePanelOpen -> sidePanelOpen = false
            infoOpen -> infoOpen = false
            editMode -> editMode = false
            else -> {
                if (pageExiting) return@backLadder
                // major `gridHostTransitions.beforeBack`：退出前量好正在离开的中心卡，武装返程飞行。
                val hero = heroBounds.value
                val centered = visibleTracks.getOrNull(camera.focusedIndex.coerceIn(0, visibleTracks.lastIndex))
                val coverAlbumId = centered?.albumId?.takeIf { it >= 0 } ?: bgAlbumId
                // 顶层回首页：飞回起飞的那张首页卡；嵌套层返回上一级：飞回上一层中心卡（armNestedExit）。
                val canFlyBack = allowReturnFlight || allowNestedFlight
                val flying = canFlyBack && !reducedMorph && hero != null && coverAlbumId >= 0 &&
                    morph?.armExit(coverAlbumId, hero, nested = allowNestedFlight) == true
                if (flying) {
                    // 立刻退页：导航根保留本屏 400ms 淡出并让首页同时淡入，返程飞行与散开并行。
                    pageExiting = true
                    scatterNonce += 1
                }
                onBack()
            }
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
                // 过滤后列表即作用范围：只剩一首时随机没有意义（与 major contextTracks 一致）。
                if (visibleTracks.size > 1) add(GridAction.SHUFFLE_PLAY)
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
                        onPlayShuffled?.invoke(visibleTracks) ?: onPlay(visibleTracks.shuffled(), 0)
                }
            }
            gridScope.attach(
                token = pageToken,
                collectionName = card.name,
                trackCount = visibleTracks.size,
                available = available,
                sortField = sortField,
                sortDirection = sortDirection,
                infoPanelOpen = infoOpen,
                handler = handler,
            )
        }
    }

    val backdrop = rememberFoliaBackdrop()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .foliaBackdropSource(backdrop),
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
                // 只塑形当前可见（过滤后）列表：过滤后的列表就是墙的作用范围（major contextActionTracks）。
                val items = remember(visibleTracks) {
                    visibleTracks.map { track ->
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
                val enqueueTrack: ((Track) -> Unit)? = remember(onEnqueue) {
                    onEnqueue?.let { enqueue -> { track: Track -> enqueue(listOf(track)) } }
                }
                val shuffleAction: () -> Unit = remember(visibleTracks, onPlayShuffled, onPlay) {
                    { onPlayShuffled?.invoke(visibleTracks) ?: onPlay(visibleTracks.shuffled(), 0) }
                }
                // 过滤后一首都没有：墙换成空态（Chrome / 过滤浮层仍在；FAB 隐藏，符合 major
                // `displayTracks.length > 0` 才画列表按钮）。
                val filteredEmpty = visibleTracks.isEmpty()
                val selectIndex: (Int) -> Unit = remember(visibleTracks, onPlay) {
                    { index -> onPlay(visibleTracks, index) }
                }
                val togglePlaybackOnCard: (() -> Unit)? = togglePlayback
                val addQueueAt: ((Int) -> Unit)? = remember(enqueueTrack, visibleTracks) {
                    enqueueTrack?.let { enqueue ->
                        { index -> visibleTracks.getOrNull(index)?.let { enqueue(it) } }
                    }
                }
                val collectAt: (Int) -> Unit = remember(visibleTracks, collectTrackAction) {
                    { index -> visibleTracks.getOrNull(index)?.let(collectTrackAction) }
                }
                val saveAt: (Int) -> Unit = remember(visibleTracks, saveTrackAction) {
                    { index -> visibleTracks.getOrNull(index)?.let(saveTrackAction) }
                }
                val removeAt: ((Int) -> Unit)? = remember(onRemoveTrack, visibleTracks, removeScope, removingIdsState) {
                    onRemoveTrack?.let { remove ->
                        { index ->
                            val track = visibleTracks.getOrNull(index) ?: return@let
                            if (track.id in removingIdsState.value) return@let
                            removingIdsState.value += track.id
                            removeScope.launch {
                                // major `playTrackRemovalAnimation`：卡在 460ms 翻出结束后才从数据里移除。
                                delay(GridMorph.TRACK_REMOVAL_MS.toLong())
                                remove(track)
                                removingIdsState.value -= track.id
                            }
                        }
                    }
                }
                val hexOpenArtist: ((String) -> Unit)? = remember(onOpenArtist, visibleTracks, tracks) {
                    onOpenArtist?.let { open ->
                        { id ->
                            visibleTracks.firstOrNull { it.id == id }?.let { track ->
                                open(LocalCollections.artistOf(track, tracks))
                            }
                        }
                    }
                }
                val hexOpenAlbum: ((String) -> Unit)? = remember(onOpenAlbum, visibleTracks, tracks) {
                    onOpenAlbum?.let { open ->
                        { id ->
                            visibleTracks.firstOrNull { it.id == id }?.let { track ->
                                open(LocalCollections.albumOf(track, tracks))
                            }
                        }
                    }
                }
                val closePanel: () -> Unit = remember(card.id) { { sidePanelOpen = false } }
                val panelLocate: (() -> Unit)? = remember(card.id, currentIndex) {
                    if (currentIndex >= 0) {
                        {
                            centerIndex = currentIndex
                            revealTargetIndex = currentIndex
                            centerNonce += 1
                            revealNonce += 1
                        }
                    } else {
                        null
                    }
                }
                val panelSort: GridTrackSortUi? = remember(supportsSort, sortField, sortDirection, settingsViewModel) {
                    if (supportsSort) {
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
                    }
                }

                if (filteredEmpty) {
                    FoliaEmptyState(
                        message = "没有匹配「$normalizedQuery」的曲目",
                        actionLabel = "清除筛选",
                        onAction = { filterQuery = "" },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    HexGridView(
                        items = items,
                        camera = camera,
                        loadCover = loadCover,
                        onSelect = selectIndex,
                        emptyMessage = "这个集合里还没有歌",
                        currentId = currentId,
                        onOpenArtist = hexOpenArtist,
                        onOpenAlbum = hexOpenAlbum,
                        layoutMode = layoutMode,
                        minCardScale = minCardScale,
                        minCardOpacity = minCardOpacity,
                        squareCards = squareCards,
                        // 当前曲暂停/继续（major useGridStayPlayback）：只有留在原处时播放键才变暂停/继续。
                        isPlaying = playing,
                        onTogglePlayback = togglePlaybackOnCard,
                        // 单曲入队 / 收进速记簿 / 收藏到歌单 / 编辑模式移除：缺回调的那一颗不画。
                        onAddQueue = addQueueAt,
                        onCollect = collectAt,
                        onSaveToPlaylist = saveAt,
                        isEditMode = editMode,
                        onRemoveTrack = removeAt,
                        removingIds = removingIds,
                        // 集合页按 major：点卡只居中，播放走右下播放钮（焦点卡点击不再直接起播）。
                        openWhenFocusedOnCardClick = false,
                        // 过滤词变化 / 定位正在播放共用这条居中指令（过滤后复位到 0）。
                        locateIndex = centerIndex,
                        locateNonce = centerNonce,
                        // 返程散开触发（其余卡沿径向推出）。
                        scatterNonce = scatterNonce,
                        // 中心卡实测矩形：内部已交给飞行层做去程落点，这里记下供退出时武装返程。
                        onHeroBounds = { rect -> heroBounds.value = rect },
                    )
                }

                HexGridChrome(
                    onTitleClick = {
                        // 浮层与面板不叠：开信息面板先收起过滤浮层（过滤词保留，仍作用于当前墙）。
                        if (filterOpen) filterOpen = false
                        // 放不下两个面板时信息面板与侧栏互斥；够宽时按 major 左右独立。
                        if (!infoOpen && panelsExclusive) sidePanelOpen = false
                        infoOpen = !infoOpen
                    },
                    onTitleLongClick = onOpenCommands,
                    titlePanelOpen = infoOpen,
                    title = card.name,
                    // 过滤中把匹配数写进副标题：过滤浮层被收起时仍能看出「现在看的是筛过的集合」。
                    subtitle = buildString {
                        // 标题下副行保持短摘要（「平台 · N 首」）；真实简介在信息面板里展示。
                        append(
                            card.summary.takeIf { it.isNotBlank() && it != card.name }
                                ?: card.description.takeIf { it.isNotBlank() && it != card.name }
                                ?: sectionLabel(card),
                        )
                        if (normalizedQuery.isNotEmpty()) {
                            append(" · 筛选 ${visibleTracks.size}/${resolved.size} 首")
                        }
                    },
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
                    // 右下：列表圆钮（48dp；左滑 = 打开过滤）+ 搜索圆钮（40dp，触屏对 major 左滑的显式入口）
                    // + 上方定位正在播放（40dp）。位置在播放条上方 8dp（播放条 = 8 + 56 + 8 = 72，
                    // safe 底已含导航条）。过滤后无命中时整组隐藏（major 列表按钮只在有曲目时画）。
                    if (!filteredEmpty) {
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
                                        centerIndex = currentIndex
                                        revealTargetIndex = currentIndex
                                        centerNonce += 1
                                        revealNonce += 1
                                    },
                                    modifier = Modifier.shadow(8.dp, CircleShape),
                                    size = 40.dp,
                                    iconSize = 18.dp,
                                    tint = colors.accent,
                                    container = glassContainer,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FoliaCircleIconButton(
                                    icon = FoliaIcons.Search,
                                    contentDescription = "筛选当前集合",
                                    onClick = openFilter,
                                    modifier = Modifier.shadow(8.dp, CircleShape),
                                    size = 40.dp,
                                    iconSize = 18.dp,
                                    tint = colors.primary,
                                    container = glassContainer,
                                )
                                // 列表圆钮：左滑（水平拖动）打开过滤（major GridListSearchButton 的左滑动作）。
                                // 在 Initial pass 识别并消费，按钮自己的点击不会同时触发。
                                Box(
                                    modifier = Modifier.pointerInput(Unit) {
                                        val triggerPx = 36.dp.toPx()
                                        awaitEachGesture {
                                            val down = awaitFirstDown(
                                                requireUnconsumed = false,
                                                pass = PointerEventPass.Initial,
                                            )
                                            var triggered = false
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                if (!triggered && change.pressed) {
                                                    val dx = change.position.x - down.position.x
                                                    val dy = change.position.y - down.position.y
                                                    if (dx <= -triggerPx && abs(dx) > abs(dy) * 1.2f) {
                                                        triggered = true
                                                        openFilterLatest.value()
                                                    }
                                                }
                                                if (triggered) change.consume()
                                                if (!change.pressed) break
                                            }
                                        }
                                    },
                                ) {
                                    FoliaCircleIconButton(
                                        icon = FoliaIcons.List,
                                        contentDescription = "曲目列表（左滑筛选）",
                                        onClick = {
                                            if (!sidePanelOpen) {
                                                // 浮层与面板不叠：开侧栏先收起过滤浮层（过滤词保留）。
                                                if (filterOpen) filterOpen = false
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
                            }
                        }
                    }

                    // ---- Cut-in 信息面板：left-6 top-24 w-80，底部按播放条收底 ----
                    AnimatedVisibility(
                        visible = infoOpen,
                        enter = FoliaGridMotion.leftPanelEnter(),
                        exit = FoliaGridMotion.leftPanelExit(),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = sideInset, top = panelTop, bottom = 80.dp)
                            .width(panelWidth),
                    ) {
                        CollectionInfoPanel(
                            card = card,
                            // 过滤后列表即作用范围（major contextActionTracks）：面板计数、播放全部、
                            // 随机、入队、收藏与专辑艺人都按可见列表算。
                            tracks = visibleTracks,
                            loadCover = loadCover,
                            onPlayAll = { onPlay(visibleTracks, 0) },
                            onShuffleAll = shuffleAction,
                            onEnqueue = onEnqueue?.let { enqueue -> { enqueue(visibleTracks) } },
                            onOpenArtist = if (card.type == HomeCardType.ALBUM && visibleTracks.isNotEmpty()) {
                                onOpenArtist?.let { open ->
                                    { open(LocalCollections.artistOf(visibleTracks.first(), tracks)) }
                                }
                            } else {
                                null
                            },
                            onCollectAll = onCollectAll?.let { collectAll -> { collectAll(visibleTracks) } },
                            // 收藏到歌单：宿主接管时交宿主；否则屏内走同一个歌单选择器（真实写入）。
                            onSaveAllToPlaylist = {
                                val hostSave = onSaveAllToPlaylist
                                if (hostSave != null) hostSave(visibleTracks) else saveAllOpen = true
                            },
                            onReload = reload,
                            reloading = reloading,
                            onAddTracks = onAddTracks,
                            onEditOrder = onEditOrder,
                            onExportCollection = onExportCollection,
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
                        onClose = closePanel,
                        title = card.name,
                        // 侧栏与墙用同一份过滤后列表：过滤状态在墙与侧栏一致。
                        tracks = visibleTracks,
                        loadCover = loadCover,
                        focusedIndex = camera.focusedIndex,
                        onPlay = selectIndex,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = sideInset, top = panelTop, bottom = 80.dp)
                            .width(panelWidth),
                        onLocate = panelLocate,
                        isPlayingHere = currentIndex >= 0,
                        revealNonce = revealNonce,
                        revealIndex = revealTargetIndex,
                        onCollect = collectTrackAction,
                        onEnqueue = enqueueTrack,
                        isEditMode = editMode,
                        onRemove = onRemoveTrack,
                        sort = panelSort,
                    )

                    // ---- 集合内过滤浮层：顶部居中（major `top-24 left-1/2 w-[min(28rem,calc(100%-2rem))]`）----
                    // 输入框走 kit 的 FoliaSearchField；右侧显示匹配数 + 清除（先清空、再关闭，与 major 一致）。
                    // 放在面板/侧栏之后画：窄视口浮在面板顶部之上，不被面板盖住。
                    AnimatedVisibility(
                        visible = filterOpen,
                        enter = FoliaGridMotion.searchPanelEnter(),
                        exit = FoliaGridMotion.searchPanelExit(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = panelTop, start = 16.dp, end = 16.dp)
                            .widthIn(max = 448.dp)
                            .fillMaxWidth(),
                    ) {
                        FoliaSearchField(
                            value = filterQuery,
                            onValueChange = { filterQuery = it },
                            // IME 搜索只收键盘，过滤词保留（清空 / 关闭由 trailing 的 X 与返回键负责）。
                            onSubmit = {},
                            modifier = Modifier
                                .fillMaxWidth()
                                .shadow(16.dp, RoundedCornerShape(percent = 50)),
                            placeholder = "筛选当前集合（歌名 / 歌手 / 专辑）",
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (normalizedQuery.isNotEmpty()) {
                                            "${visibleTracks.size} / ${resolved.size} 首"
                                        } else {
                                            "${resolved.size} 首"
                                        },
                                        color = colors.primary.copy(alpha = 0.5f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        modifier = Modifier.padding(end = 2.dp),
                                    )
                                    FoliaCircleIconButton(
                                        icon = FoliaIcons.Close,
                                        contentDescription = if (normalizedQuery.isNotEmpty()) "清除筛选" else "关闭筛选",
                                        onClick = {
                                            // major：先清空、再关闭（两次点按）；返回键一步清掉并关闭。
                                            if (normalizedQuery.isNotEmpty()) filterQuery = "" else filterOpen = false
                                        },
                                        size = 28.dp,
                                        iconSize = 13.dp,
                                        tint = colors.primary.copy(alpha = 0.6f),
                                    )
                                }
                            },
                            // 不自动聚焦：由上面的 filterFocusPending 在「用户打开」时请求（恢复出的浮层不弹键盘）。
                            focusRequester = filterFocus,
                            container = colors.background.copy(alpha = 0.85f),
                            border = colors.primary.copy(alpha = 0.12f),
                            focusedBorder = colors.accent.copy(alpha = 0.55f),
                            contentDescription = "筛选当前集合",
                        )
                    }
                }
            }
        }

        }
        // 底部播放条：与首页 / 墙面主题同一个组件（设计稿那条「时间 · 细线 · 白圆键」）。
        if (resolved.isNotEmpty()) {
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                backdrop = backdrop,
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

    // 「收藏到歌单」：复用应用的歌单选择器（与 Bravais 同一份实现）。
    CollectionActionDialogs(
        saveTarget = saveTarget,
        onDismissSave = { saveTarget = null },
        playlistViewModel = playlistViewModel,
    )

    // 整个集合「收藏到歌单」：同一个 PlaylistPickerDialog，写入本地 id 或在线引用。
    if (saveAllOpen) {
        PlaylistPickerDialog(
            title = "「${card.name}」的 ${visibleTracks.size} 首",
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

/** 集合页真正依赖的播放态：当前曲 id + 是否在播（进度跳动不参与重组）。 */
private data class CollectionPlaybackMarker(
    val currentId: String?,
    val playing: Boolean,
)

private fun PlaybackSnapshot.toCollectionMarker(): CollectionPlaybackMarker =
    CollectionPlaybackMarker(
        currentId = currentTrack?.id,
        playing = status == PlaybackStatus.PLAYING || status == PlaybackStatus.PREPARING,
    )
