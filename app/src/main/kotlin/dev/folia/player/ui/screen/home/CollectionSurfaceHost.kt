package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.navigation.CollectionOrigin
import dev.folia.domain.model.Track
import dev.folia.domain.model.collectionKey
import dev.folia.domain.navigation.BravaisCrumbsInput
import dev.folia.domain.navigation.buildBravaisCrumbs
import dev.folia.domain.sorting.LocalSortField
import dev.folia.domain.sorting.SortDirection
import dev.folia.domain.sorting.sortLocalTracks
import dev.folia.player.state.collection.CollectionNavController
import dev.folia.player.state.collection.LocalCollections
import dev.folia.player.state.collection.OnlineCollectionViewModel
import dev.folia.player.state.collection.resolveTracks
import dev.folia.player.state.collection.toHomeCard
import dev.folia.player.ui.feature.hexgrid.view.PolaroidLayout
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaLoadingState
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 集合导航栈的渲染宿主：栈顶是什么，就画哪套 surface。
 *
 * 对应 sonnet `GridViewOverlayHost.tsx:141-142`：
 * ```ts
 * const transitionSurface = selectedCollection?.type === 'artist' ? 'artist' : 'collection';
 * ```
 * 即**同一个栈**装所有集合，只有 `type === 'artist'` 走歌手页，其余走集合页。
 *
 * 这里是「二级/三级菜单」真正落地的地方：
 * - 首页卡 → `openRoot`（栈 = [卡]）→ 本宿主画集合页；
 * - 集合页里点歌手 → `push(artist)` → 本宿主画歌手页；
 * - 歌手页里点专辑 → `push(album)` → 回到集合页形态，但栈深 +1；
 * - 返回 → `nav.back()` 逐层弹；栈空 → [onExit] 回上一屏（首页 / 搜索 / 播放页）。
 *
 * **在线歌单也走这里**：曲目由 [OnlineCollectionViewModel] 现拉，再交给同一套渲染。
 * 主题只决定画面（网格 / 墙面），不决定读取方式，也不再有第三套「在线歌单列表页」。
 */
@Composable
fun CollectionSurfaceHost(
    nav: CollectionNavController,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: (List<Track>, Int) -> Unit,
    /** 在线集合里点一首：曲目不在本地曲库，要换回平台歌走取流通道。 */
    onPlayOnline: (OnlineSong) -> Unit = {},
    /** 整张在线歌单起播（不是单曲）：点任意一首都把整单交给播放器，切歌由引擎懒解析。 */
    onPlayOnlineQueue: (List<OnlineSong>, Int) -> Unit = { _, _ -> },
    /** 整张在线歌单入队（「加入队列」按钮）。 */
    onEnqueueOnline: (List<OnlineSong>) -> Unit = {},
    /** 随机播放整个集合（信息面板的随机键）。 */
    onPlayShuffled: ((List<Track>) -> Unit)? = null,
    /** 整个集合加入队列（信息面板的入队键）。 */
    onEnqueue: ((List<Track>) -> Unit)? = null,
    onExit: () -> Unit,
    currentTrackId: String? = null,
    /** 正在播放（聚焦卡把播放键画成暂停 / 继续）。 */
    isPlaying: Boolean = false,
    /** 播放队列里的曲目 id（聚焦卡显示「✓ 已在队列」）。 */
    queueTrackIds: Set<String> = emptySet(),
    /** 当前曲暂停 / 继续；null = 不切换（播放键仍是立即播放）。 */
    onTogglePlayback: (() -> Unit)? = null,
    /** 网格主题的账户键（登录 / 头像）；墙面主题由竖栏承担，传 null。 */
    onOpenAccount: (() -> Unit)? = null,
    accountAvatarUrl: String? = null,
    accountSignedIn: Boolean = false,
    /** 当前资料库 suite 是否为 bravais：决定集合页用哪套皮（墙面 / 六边形）。 */
    isBravais: Boolean = false,
    onOpenPlayer: () -> Unit = {},
    /** 打开命令面板：集合页标题长按的出口（命令面板里的集合作用域靠它才够得着）。 */
    onOpenCommands: (() -> Unit)? = null,
    reducedMotion: Boolean = false,
    dynamicBackground: Boolean = true,
    reduceTransitionOverlay: Boolean = false,
    onlineViewModel: OnlineCollectionViewModel = hiltViewModel(),
) {
    val top = nav.top
    // 每层一个保存槽（契约 10 §5.6 存储键的 Compose 侧落地）：push 进下一层时，本层的相机与
    // 焦点位置（`rememberSaveable` 里的 HexGridCameraState）被暂存，pop 回来原样恢复。
    // 没有它，「歌手页 → 专辑 → 返回」会回到简介卡而不是离开时的位置。
    val layerStates = rememberSaveableStateHolder()

    // 栈被清空（面包屑点到根、或最后一层返回）：退出集合页面。
    if (top == null) {
        LaunchedEffect(nav) { onExit() }
        return
    }

    // ---- 在线集合：一个读取入口，两套主题共用 ----
    val online = top as? LibraryCollectionDescriptor.Online
    val onlineKey = online?.let { "${it.providerId}:${it.id}" }
    LaunchedEffect(onlineKey) {
        if (online != null) onlineViewModel.load(online.providerId, online.id)
    }
    val onlineState by onlineViewModel.state.collectAsStateWithLifecycle()
    if (onlineKey != null) {
        // 读取中就画整套 loading（两个主题同一句），不要再让用户先看到「没有歌」。
        if (onlineState.loading || onlineState.key != onlineKey) {
            Box(modifier = Modifier.fillMaxSize().background(FoliaTheme.colors.background)) {
                FoliaLoadingState(label = "正在读取歌单…")
            }
            return
        }
        if (onlineState.error != null) {
            Box(modifier = Modifier.fillMaxSize().background(FoliaTheme.colors.background)) {
                FoliaEmptyState(
                    message = onlineState.error ?: "歌单读取失败",
                    actionLabel = "重试",
                    onAction = {
                        online?.let { onlineViewModel.reload(it.providerId, it.id) }
                    },
                )
            }
            return
        }
    }

    val trackPool = if (online != null) onlineState.tracks else tracks
    val resolved = if (online != null) onlineState.tracks else top.resolveTracks(tracks)
    // 本地排序跨渲染器共用（sonnet `useLocalTrackSortStore` 被 GridView 与 TUI 同时读；
    // 本端 TUI 已移除，仍保留在宿主统一排序，两套 renderer 消费同一顺序）：
    // 命令面板只在 hex 集合页发布入口。
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val sortField = LocalSortField.fromId(settings["local_track_sort_field"])
    val sortDirection = SortDirection.fromId(settings["local_track_sort_direction"])
    // 只有文件夹形态（含虚拟「全部歌曲」）参与排序；专辑保留音轨序，歌单保留自定义序。
    // 在线歌单按平台给的顺序，不参与本地排序。
    // 网格外观设置（集合 / 歌手共用一份；square 只在 fullBleed 下生效）。
    val gridFullBleed = settings["grid_view_full_bleed_cover"] == "true"
    val gridSquareCards = settings["grid_view_square_card"] == "true" && gridFullBleed
    val gridMinCardScale = (settings["grid_view_min_card_scale"]?.toFloatOrNull()
        ?: FoliaHexGrid.minScaleDefault).coerceIn(FoliaHexGrid.minScaleMin, FoliaHexGrid.minScaleMax)
    val gridMinCardOpacity = (settings["grid_view_min_card_opacity"]?.toFloatOrNull()
        ?: FoliaHexGrid.minOpacityDefault).coerceIn(FoliaHexGrid.minOpacityMin, FoliaHexGrid.minOpacityMax)
    val gridLayoutMode = if (gridFullBleed) PolaroidLayout.FULL_BLEED else PolaroidLayout.POLAROID
    val ordered = remember(resolved, sortField, sortDirection, top.type) {
        if (top.type == LocalCollections.TYPE_FOLDER && online == null) {
            sortLocalTracks(resolved, sortField, sortDirection)
        } else {
            resolved
        }
    }
    val orderedCard = remember(top, ordered, onlineState) {
        val base = top.toHomeCard()
        top.toHomeCard().copy(
            trackIds = ordered.map { it.id },
            trackCount = if (online != null) ordered.size else top.trackCount ?: ordered.size,
            coverUrl = (top as? LibraryCollectionDescriptor.Online)?.coverUrl,
            // 在线歌单的信息面板用打开时补到的真实简介；补不到时保留首页投影的短摘要。
            description = if (online != null && !onlineState.description.isNullOrBlank()) {
                onlineState.description.orEmpty()
            } else {
                base.description
            },
        )
    }
    // 封面通道：**全工程只此一条**。传入的 `loadCover` 就是统一 CoverLoader
    // （在线合成 id → 远端，本地专辑 id → MediaStore），主题层不再各自拼装。
    // 之前这里按 online 再包一层 `onlineViewModel.cover(...)`，正是"每个主题一套"的来源。
    // 点卡：在线集合换回平台歌，并把**整单**交给播放器（此前只播点中的那一首）。
    val playAt: (List<Track>, Int) -> Unit = { list, index ->
        if (online != null) {
            val songs = list.mapNotNull { onlineViewModel.songOf(it.id) }
            if (songs.isNotEmpty()) {
                onPlayOnlineQueue(songs, index.coerceIn(0, songs.lastIndex))
            }
        } else {
            onPlay(list, index)
        }
    }
    // 「加入队列 / 随机」对在线集合同样可用：整批换回平台歌后交给同一套入队逻辑。
    val enqueueAt: ((List<Track>) -> Unit)? = when {
        online != null -> { list ->
            val songs = list.mapNotNull { onlineViewModel.songOf(it.id) }
            if (songs.isNotEmpty()) onEnqueueOnline(songs)
        }
        else -> onEnqueue
    }
    val shuffleAt: ((List<Track>) -> Unit)? = when {
        online != null -> { list ->
            val songs = list.mapNotNull { onlineViewModel.songOf(it.id) }.shuffled()
            if (songs.isNotEmpty()) onPlayOnlineQueue(songs, 0)
        }
        else -> onPlayShuffled
    }
    val back: () -> Unit = {
        if (!nav.back()) onExit()
    }
    // major `gridHostTransitions.beforeBack`：只有「首页打开的根集合」返回时才武装飞回首页卡；
    // 嵌套层返回不做返程飞行（本端无嵌套落点采集层）。
    val allowReturnFlight = nav.depth <= 1 && nav.snapshot?.origin == CollectionOrigin.HOME

    // 面包屑（契约 04 §3.2）：算在 domain，宿主只负责传参；展开状态属于视图，留在这一层。
    var crumbsExpanded by rememberSaveable { mutableStateOf(false) }
    val trail = nav.crumbs
    val crumbs = remember(trail, nav.depth, top.collectionKey, crumbsExpanded) {
        buildBravaisCrumbs(
            BravaisCrumbsInput(
                rootLabel = "书库",
                depth = nav.depth,
                trail = trail,
                layerKey = top.collectionKey,
                currentLabel = top.name,
                expanded = crumbsExpanded,
            ),
        )
    }

    layerStates.SaveableStateProvider(top.collectionKey) {
        // Bravais 的歌手页也走 BravaisCollectionScreen（海报 -10° / 收纳 / 收藏）；网格主题仍用专门的歌手页。
        when {
        top.type == LocalCollections.TYPE_ARTIST && !isBravais -> ArtistCollectionScreen(
            descriptor = top,
            tracks = resolved,
            albums = LocalCollections.albumsOf(top.songIdsOfLocal(), tracks),
            loadCover = loadCover,
            onBack = back,
            onPlay = onPlay,
            onOpenAlbum = { album -> nav.push(album) },
            currentTrackId = currentTrackId,
            onEnqueue = onEnqueue?.let { enqueue -> { songs -> enqueue(songs) } },
            // 网格外观设置透传：之前没传，歌手页永远停在默认 FULL_BLEED/0.45/0.4，设置对歌手页无效。
            minCardScale = gridMinCardScale,
            minCardOpacity = gridMinCardOpacity,
            squareCards = gridSquareCards,
            layoutMode = gridLayoutMode,
            // 底部共享播放条（与首页/集合同一个 HomePlayerBar；不另造）。
            onOpenPlayer = onOpenPlayer,
            onOpenAccount = onOpenAccount,
            accountAvatarUrl = accountAvatarUrl,
            accountSignedIn = accountSignedIn,
            // 标题长按 = 命令面板（与集合/目录/首页同一触屏入口）。
            onOpenCommands = onOpenCommands,
            allowReturnFlight = allowReturnFlight,
            allowNestedFlight = nav.depth > 1,
            // 「全部歌曲」：压一层只含该歌手曲目的 folder 集合（sonnet `openAllSongs`）。
            onOpenAllSongs = {
                nav.push(
                    LibraryCollectionDescriptor.Local(
                        id = "artist-all:${top.id}",
                        name = "全部歌曲",
                        type = LocalCollections.TYPE_FOLDER,
                        songIds = top.songIdsOfLocal(),
                        description = top.name,
                        trackCount = resolved.size,
                        coverAlbumId = (top as? LibraryCollectionDescriptor.Local)?.coverAlbumId ?: -1L,
                    ),
                )
            },
        )

        isBravais -> {
            // 整墙入场只在从搜索页 / 播放页打开根集合这一次（major `isSourceOrigin` + 深度 0→1）：读一次即消费，
            // 切后台回来、旋转 / 分屏重组都不重播（pending 只在控制器内存里）。
            val entranceOnMount = nav.entrancePending && nav.depth == 1
            LaunchedEffect(top.collectionKey, entranceOnMount) {
                if (entranceOnMount) nav.consumeEntrance()
            }
            BravaisCollectionScreen(
                card = orderedCard,
                tracks = trackPool,
                loadCover = loadCover,
                onBack = back,
                onPlay = playAt,
                onEnqueue = { list -> enqueueAt?.invoke(list) },
                onOpenPlayer = onOpenPlayer,
                layerKey = top.collectionKey,
                entranceOnMount = entranceOnMount,
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                queueTrackIds = queueTrackIds,
                onTogglePlayback = onTogglePlayback,
            reducedMotion = reducedMotion,
            dynamicBackground = dynamicBackground,
            reduceTransitionOverlay = reduceTransitionOverlay,
            crumbs = crumbs,
                // depth 0 = 整个关掉（回书库）；其余保留 N 层。
                onPopTo = { depth -> nav.popTo(depth) },
                onExpandCrumbs = { crumbsExpanded = true },
                crumbsExpanded = crumbsExpanded,
            )
        }
        else -> {
            CollectionScreen(
                card = orderedCard,
                tracks = trackPool,
                loadCover = loadCover,
                onBack = back,
                onPlay = playAt,
                currentTrackId = currentTrackId,
                // 在线曲目没有本地歌手 / 专辑实体，不提供这两条跳转。
                onOpenArtist = if (online != null) {
                    null
                } else {
                    { artist: LibraryCollectionDescriptor -> nav.push(artist) }
                },
                onOpenAlbum = if (online != null) {
                    null
                } else {
                    { album: LibraryCollectionDescriptor -> nav.push(album) }
                },
                onPlayShuffled = shuffleAt,
                onEnqueue = enqueueAt,
                onOpenCommands = onOpenCommands,
                onOpenPlayer = onOpenPlayer,
                onOpenAccount = onOpenAccount,
                accountAvatarUrl = accountAvatarUrl,
                accountSignedIn = accountSignedIn,
                // 当前曲的播放钮（停在原处时变暂停/继续）：与宿主同一份播放状态，不另建。
                isPlaying = isPlaying,
                onTogglePlayback = onTogglePlayback,
                allowReturnFlight = allowReturnFlight,
                allowNestedFlight = nav.depth > 1,
            )
        }
        }
    }
}

/** 栈顶若是本地集合，取它的 songIds；否则空（在线集合的曲目由资源层另取）。 */
private fun LibraryCollectionDescriptor.songIdsOfLocal(): List<String> =
    (this as? LibraryCollectionDescriptor.Local)?.songIds ?: emptyList()
