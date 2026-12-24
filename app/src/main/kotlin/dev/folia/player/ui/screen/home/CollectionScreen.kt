package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.locator.LocateAnswer
import dev.folia.domain.locator.LocateStep
import dev.folia.domain.locator.resolveLocateStep
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.domain.sorting.LocalSortField
import dev.folia.domain.sorting.SortDirection
import dev.folia.player.state.collection.LocalCollections
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.state.locator.LocalPlayingSongLocator
import dev.folia.player.ui.kit.GridLocateButton
import dev.folia.player.ui.kit.GridLocateUi
import dev.folia.player.ui.feature.hexgrid.state.rememberHexGridCamera
import dev.folia.player.ui.feature.hexgrid.view.HexGridChrome
import dev.folia.player.ui.feature.hexgrid.view.HexGridItemUi
import dev.folia.player.ui.feature.hexgrid.view.HexGridView
import dev.folia.player.ui.feature.hexgrid.view.PolaroidLayout
import dev.folia.player.ui.feature.morph.LocalMorphFlight
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.screen.command.GridAction
import dev.folia.player.ui.screen.command.LocalGridSurface
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.util.formatTime
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 集合页（契约 10 号 §9.1）：一张首页卡打开后的 **hex 六边形网格墙**（tracks 模式，
 * fullBleed 卡），替换原 LazyColumn 列表占位（§14）。
 *
 * - 相机 / 焦点由 [rememberHexGridCamera]（StateHolder）持有，按 card.id 恢复（§11）；
 * - 卡片点击路由（§7.5）：焦点卡点击 = 从该曲起播；非焦点卡点击 = 居中；
 * - Chrome：返回（左）· 标题/副标题（中）· 播放全部（右上，本地形态的同步胶囊槽位）；
 * - 文案沿用现有中文硬编码风格（§13.2 D6 i18n 提取为全局后续项）。
 */
@Composable
fun CollectionScreen(
    card: HomeCard,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    /** 正在播放的曲目 id：对应卡勾描边（契约 21 号 §4.3）。 */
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
    /** 整个集合加入队列（契约 02 §1.6「入队」）。 */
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
    /** 这一层在全局定位器里的页面 key（集合的 `collectionKey`；null = 不参与页面定位）。 */
    locatePageKey: String? = null,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    // 网格视觉参数（契约 21 号 §3 / 23 号主页组）：全出血封面、方形卡、最小缩放与透明度。
    val fullBleed = settings["grid_view_full_bleed_cover"] == "true"
    val squareCards = settings["grid_view_square_card"] == "true"
    val minCardScale = settings["grid_view_min_card_scale"]?.toFloatOrNull() ?: 0.62f
    val minCardOpacity = settings["grid_view_min_card_opacity"]?.toFloatOrNull() ?: 0.7f
    val layoutMode = if (fullBleed) PolaroidLayout.FULL_BLEED else PolaroidLayout.POLAROID
    // 排序规则只有一份：宿主（CollectionSurfaceHost）按设置排好再传 card.trackIds 进来，
    // 这里只读设置用于「发布给命令面板的当前值」，不再排第二遍。supportsSort 决定发布哪些排序命令，
    // 与 sonnet `supportsLocalTrackSorting`（只有文件夹形态，含虚拟「全部歌曲」）同一门槛。
    val sortField = LocalSortField.fromId(settings["local_track_sort_field"])
    val sortDirection = SortDirection.fromId(settings["local_track_sort_direction"])
    val supportsSort = card.type == HomeCardType.FOLDER || card.type == HomeCardType.ALL_SONGS
    val resolved = remember(card.trackIds, tracks) {
        card.trackIds.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
    }
    // 全局定位器：网格页无搜索过滤，卡片已完整 → 直接按是否在列中回答；命中时让六边形网格平滑居中。
    val locator = LocalPlayingSongLocator.current
    val locateRequest = locator?.request
    var revealIndex by remember(card.id) { mutableStateOf<Int?>(null) }
    var revealNonce by remember(card.id) { mutableStateOf(0) }
    LaunchedEffect(locateRequest, locatePageKey, resolved) {
        val req = locateRequest ?: return@LaunchedEffect
        val page = locatePageKey ?: return@LaunchedEffect
        if (req.collectionKey != page) return@LaunchedEffect
        val index = resolved.indexOfFirst { it.id == req.songKey }
        when (val step = resolveLocateStep(
            isHere = index >= 0,
            isFiltered = false,
            waits = req.waits,
            cardsStillArriving = false,
            hasReadFailed = false,
        )) {
            is LocateStep.Answer -> {
                if (step.answer == LocateAnswer.HERE && index >= 0) {
                    revealIndex = index
                    revealNonce += 1
                }
                locator.answerLocateRequest(req.nonce, step.answer)
            }

            LocateStep.Unfilter, LocateStep.Wait -> Unit
        }
    }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val cutoutRightDp: Dp = with(density) {
        WindowInsets.displayCutout.getRight(density, layoutDirection).toDp()
    }
    // §5.6 / §11：相机与焦点状态放状态持有者，按集合键恢复，不放 rememberSaveable 散件。
    val camera = rememberHexGridCamera(card.id)
    // Cut-in 信息面板（契约 02 §1.5）：默认收起，点标题展开；返回键先收面板再退页面。
    var infoOpen by remember(card.id) { mutableStateOf(false) }

    BackHandler {
        if (infoOpen) infoOpen = false else onBack()
    }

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

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.background),
    ) {
        val panelWidth = minOf(320.dp, maxWidth * 0.86f)
        if (resolved.isEmpty()) {
            EmptyCollection()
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
                    currentId = currentTrackId,
                    onOpenArtist = onOpenArtist?.let { open ->
                        { id -> resolved.firstOrNull { it.id == id }?.let { open(LocalCollections.artistOf(it, tracks)) } }
                    },
                    onOpenAlbum = onOpenAlbum?.let { open ->
                        { id -> resolved.firstOrNull { it.id == id }?.let { open(LocalCollections.albumOf(it, tracks)) } }
                    },
                    layoutMode = layoutMode,
                    minCardScale = minCardScale,
                    minCardOpacity = minCardOpacity,
                    squareCards = squareCards,
                    revealIndex = revealIndex,
                    revealNonce = revealNonce,
                )
            }
            HexGridChrome(
                onTitleClick = { infoOpen = !infoOpen },
                onTitleLongClick = onOpenCommands,
                titlePanelOpen = infoOpen,
                title = card.name,
                subtitle = sectionLabel(card) +
                    (if (card.description.isNotEmpty() && card.description != card.name) " · ${card.description}" else ""),
                onBack = onBack,
                trailing = if (resolved.isNotEmpty()) {
                    {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                        ) {
                            // 专辑页的歌手入口（契约 01 §6 三级菜单）。
                            val artistName = resolved.first().artist
                            if (onOpenArtist != null && card.type == HomeCardType.ALBUM && artistName.isNotBlank()) {
                                ArtistPill(
                                    name = artistName,
                                    onClick = {
                                        onOpenArtist(LocalCollections.artistOf(resolved.first(), tracks))
                                    },
                                )
                            }
                            PlayAllPill(onPlayAll = { onPlay(resolved, 0) })
                        }
                    }
                } else {
                    null
                },
            )

            // Cut-in 信息面板：left-6 top-24 w-80，滑入 + 缩放（0.35s / [0.16,1,0.3,1]）。
            AnimatedVisibility(
                visible = infoOpen,
                enter = fadeIn(tween(350, easing = panelEase)) +
                    slideInHorizontally(tween(350, easing = panelEase)) { -60 } +
                    scaleIn(tween(350, easing = panelEase), initialScale = 0.95f),
                exit = fadeOut(tween(200)) +
                    slideOutHorizontally(tween(200)) { -60 },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    // 横屏挖孔：信息面板贴左时让出左侧挖孔。
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
                    .padding(start = 24.dp, top = 56.dp),
            ) {
                CollectionInfoPanel(
                    card = card,
                    tracks = resolved,
                    loadCover = loadCover,
                    onPlayAll = { onPlay(resolved, 0) },
                    onShuffleAll = { onPlayShuffled?.invoke(resolved) ?: onPlay(resolved.shuffled(), 0) },
                    onEnqueue = { onEnqueue?.invoke(resolved) },
                    onOpenArtist = if (onOpenArtist != null && card.type == HomeCardType.ALBUM) {
                        { onOpenArtist(LocalCollections.artistOf(resolved.first(), tracks)) }
                    } else {
                        null
                    },
                    modifier = Modifier.width(panelWidth),
                )
            }

            // 底部播放条：与首页 / 墙面主题同一个组件（设计稿那条「时间 · 细线 · 白圆键」）。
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
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            )

            // 网格集合页的定位钮（major GridView 悬浮在右下、播放条上方；避开右侧挖孔与导航栏）。
            if (currentTrackId != null && locatePageKey != null) {
                GridLocateButton(
                    ui = GridLocateUi(
                        isHere = resolved.any { it.id == currentTrackId },
                        isSeeking = locateRequest?.collectionKey == locatePageKey,
                        onClick = { locator?.locatePlayingSongOnPage(locatePageKey) },
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp + cutoutRightDp, bottom = 88.dp),
                )
            }
        }
    }
}

private val panelEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** 右上「歌手」胶囊：专辑页进入歌手页的入口（契约 01 §6 三级菜单）。 */
@Composable
private fun ArtistPill(name: String, onClick: () -> Unit) {
    Row(
        Modifier
            .widthIn(max = 160.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(FoliaTheme.colors.primary.copy(alpha = 0.1f))
            .foliaClickable(onClick = onClick)
            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
    ) {
        Icon(
            imageVector = FoliaIcons.Person,
            contentDescription = null,
            tint = FoliaTheme.colors.primary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = name,
            color = FoliaTheme.colors.primary,
            fontSize = FoliaType.row,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 右上「播放全部」胶囊（本地集合形态，占 §9.1 的同步/重试槽位）。 */
@Composable
private fun PlayAllPill(onPlayAll: () -> Unit) {    Row(
        Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(FoliaTheme.colors.primary.copy(alpha = 0.1f))
            .foliaClickable(onClick = onPlayAll)
            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.xs),
    ) {
        Icon(
            imageVector = FoliaIcons.PlayArrow,
            contentDescription = null,
            tint = FoliaTheme.colors.primary,
        )
        Text(
            text = "播放全部",
            color = FoliaTheme.colors.primary,
            fontSize = FoliaType.row,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** 空集合（原列表版的空态延续）。 */
@Composable
private fun EmptyCollection() {
    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "这个集合里还没有歌",
            color = FoliaTheme.colors.primary.copy(alpha = 0.4f),
            fontSize = FoliaType.row,
            fontWeight = FontWeight.Medium,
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
