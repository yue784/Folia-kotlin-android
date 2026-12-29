package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.player.state.home.HOME_TAG_CARD_ID_PREFIX
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardKind
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.state.home.HomeContent
import dev.folia.player.state.home.HomeHiddenRules
import dev.folia.player.state.home.HomeViewModel
import dev.folia.player.state.home.LOCAL_ALL_SONGS_ID
import dev.folia.player.state.home.ONLINE_PROVIDER_ORDER
import dev.folia.player.state.home.allHomeCards
import dev.folia.player.state.home.buildHomeTagCards
import dev.folia.player.state.home.homeCardKind
import dev.folia.player.state.home.homeLabel
import dev.folia.player.state.home.providerLabel
import androidx.compose.ui.graphics.Color
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.bravais.LocalBravaisHandoffIncoming
import dev.folia.player.ui.feature.bravais.BravaisAccountUi
import dev.folia.player.ui.feature.bravais.BravaisCardKind
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisHomeGroup
import dev.folia.player.ui.feature.bravais.BravaisHomeSection
import dev.folia.player.ui.feature.bravais.BravaisHomeShortcut
import dev.folia.player.ui.feature.bravais.BravaisHomeSurface
import dev.folia.player.ui.feature.bravais.BravaisHomeTool
import dev.folia.player.ui.feature.bravais.BravaisMenuItem
import dev.folia.player.ui.feature.bravais.BravaisWallHint
import dev.folia.player.ui.feature.bravais.rememberBravaisWallLocateState
import dev.folia.player.ui.feature.chrome.LocalAppChrome
import dev.folia.player.ui.feature.scratchpad.LocalScratchpadHost
import dev.folia.player.ui.feature.playlist.PlaylistActions
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.playlist.PlaylistActionsHost
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaLoadingState
import dev.folia.player.ui.kit.foliaBackdropSource
import dev.folia.player.ui.kit.rememberFoliaBackdrop
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Bravais 首页（suite 级 screen）：墙面 + 缝 + 悬浮播放条。
 *
 * 首页两级页签（对照 major `BravaisHome.tsx` / `homeSources.ts`）：
 * - 一级组：Folia（聚合歌单）/ 各在线平台（真实平台名，按当前有数据的 platform 拆组）/ 本地（文件夹 / 专辑 / 歌手）；
 * - 二级：在线平台 = 歌单 / 推荐（有哪类才出哪页）；本地 = 文件夹 / 专辑 / 歌手；Folia = 歌单 / 标签。
 *
 * 这里只做数据投影（[HomeCard] → [BravaisHomeGroup] 与 [BravaisCardUi]）、隐藏状态与宿主回调接线；
 * 缝的排版与开合全部由 [BravaisHomeSurface] / `BravaisHomeSeam` 负责。
 */
@Composable
fun BravaisHomeScreen(
    content: HomeContent,
    scanning: Boolean,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenCollection: (HomeCard) -> Unit,
    /** 打开登录窗口（账户入口）。 */
    onOpenLogin: () -> Unit = {},
    /** 「⋯」里的命令面板（保留已有入口）。 */
    onOpenCommands: () -> Unit = {},
    /** 「播放队列」= 队列拼贴（Lattice）。 */
    onOpenQueue: () -> Unit = {},
    /** 「探索」：在线组的直达入口。 */
    onOpenExplore: () -> Unit = {},
    /** 「目录」：本地的目录页（GridMap，批量选择复用 [DirectoryScreen]）。 */
    onOpenDirectory: () -> Unit = {},
    /** 歌单墙「新建」成功后进详情。 */
    onOpenPlaylist: (String) -> Unit = {},
    nowPlayingAlbumId: Long? = null,
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
    /** 首页目录的隐藏项（作用域 → 卡片 id）；与 HomeScreen 同一个 activity 级实例。 */
    homeViewModel: HomeViewModel = hiltViewModel(),
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val hiddenByScope by homeViewModel.hiddenByScope.collectAsStateWithLifecycle()
    val ready = content as? HomeContent.Ready
    // 首页 Chrome：定位状态同时给 Stage（写「当前曲在不在当前页」+ 展开 / 居中）与 HomePlayerBar（画定位钮）。
    val wallLocate = rememberBravaisWallLocateState()
    // 只在换歌时 recompose（不跟着播放进度刷新整面墙）。
    val playerViewModel: PlayerViewModel = hiltViewModel()
    val currentTrack by remember(playerViewModel) {
        playerViewModel.snapshot.map { it.currentTrack }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val hasCurrentSong = currentTrack != null
    val scratchpadTags by playerViewModel.scratchpadTags.collectAsStateWithLifecycle()
    val libraryTracks by homeViewModel.tracks.collectAsStateWithLifecycle()
    val queue by playerViewModel.queue.collectAsStateWithLifecycle()
    // 标签卡（Folia「标签」页）：一个标签一张；模型来自共享投影（grid 首页的标签卡同源）。
    val tagCards = remember(scratchpadTags, libraryTracks, queue) {
        buildHomeTagCards(scratchpadTags, libraryTracks, queue).map { card ->
            BravaisCardUi(
                id = card.id,
                name = card.name,
                subtitle = "${card.trackCount} 首",
                tag = "标签",
                coverAlbumId = card.coverAlbumId,
                coverUrl = card.coverUrl,
                trackCount = card.trackCount,
                kind = BravaisCardKind.PLAYLIST,
                hideable = false,
            )
        }
    }
    val scratchpadHost = LocalScratchpadHost.current
    // 首页内批量：把选中的本地集合卡（文件夹 / 专辑 / 歌手）解析成真实曲目后播放 / 入队 / 建歌单。
    val homeCardsById = remember(ready) { ready?.allHomeCards()?.associateBy { it.id }.orEmpty() }
    val tracksById = remember(libraryTracks) { libraryTracks.associateBy { it.id } }
    val selectedTracksFor: (List<String>) -> List<Track> = { ids ->
        ids.flatMap { id -> homeCardsById[id]?.trackIds.orEmpty() }
            .distinct()
            .mapNotNull { tracksById[it] }
    }
    // 左上角返回 / 菜单「回到播放页」：优先走应用外壳的 openPlayer（major `onBackToPlayer`），外壳不在时退回宿主回调。
    val appChrome = LocalAppChrome.current
    val openPlayerAction: () -> Unit = { (appChrome?.openPlayer ?: onOpenPlayer)() }

    // 空曲库 + 没有在线内容时 HomeViewModel 给 HomeContent.Empty：墙仍要有一级组（Folia / 在线 / 本地）与相应的空墙说明，
    // 所以按「全空的 Ready」投影；Loading 才不给组（由加载层承担）。
    val projectedReady = when {
        content == HomeContent.Loading -> null
        ready != null -> ready
        else -> HomeContent.Ready(
            foliaCards = emptyList(),
            folders = emptyList(),
            albums = emptyList(),
            artists = emptyList(),
        )
    }

    val backdrop = rememberFoliaBackdrop()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                if (LocalBravaisHandoffIncoming.current) Color.Transparent else FoliaTheme.colors.background,
            ),
    ) {
        Box(modifier = Modifier.fillMaxSize().foliaBackdropSource(backdrop)) {
        PlaylistActionsHost(onCreated = onOpenPlaylist) { playlistActions ->
            val groups = buildGroups(
                ready = projectedReady,
                hiddenByScope = hiddenByScope,
                actions = playlistActions,
                onRefresh = onRefresh,
                onOpenExplore = onOpenExplore,
                onOpenDirectory = onOpenDirectory,
                onOpenCollection = onOpenCollection,
                onOpenLogin = onOpenLogin,
                tagCards = tagCards,
            )
            BravaisHomeSurface(
                groups = groups,
                wallLook = wallLook,
                loadCover = loadCover,
                onSelectCard = { selected ->
                    if (selected.id.startsWith(HOME_TAG_CARD_ID_PREFIX)) {
                        // 标签卡不进本地集合：直接打开速记簿的标签视图（该标签下的曲目）。
                        scratchpadHost?.openTag(selected.id.removePrefix(HOME_TAG_CARD_ID_PREFIX))
                    } else {
                        val card = ready?.allHomeCards()?.firstOrNull { it.id == selected.id }
                        // 歌单卡不是本地集合：它没有 trackIds（详情页现拉），进集合会是一片空。
                        val playlistId = card?.playlistId
                        when {
                            card == null -> Unit
                            playlistId != null -> onOpenPlaylist(playlistId)
                            else -> onOpenCollection(card)
                        }
                    }
                },
                onToggleHidden = { selected ->
                    val card = ready?.allHomeCards()?.firstOrNull { it.id == selected.id }
                    val scope = card?.let(HomeHiddenRules::scopeOf)
                    if (card != null && scope != null) homeViewModel.toggleHidden(scope, card.id)
                },
                onOpenSearch = onOpenSearch,
                onOpenSettings = onOpenSettings,
                onOpenPlayer = openPlayerAction,
                onOpenLogin = onOpenLogin,
                onOpenQueue = onOpenQueue,
                onOpenCommands = onOpenCommands,
                scan = if (scanning) "正在扫描媒体库…" else null,
                nowPlayingAlbumId = nowPlayingAlbumId,
                reducedMotion = reducedMotion,
                dynamicBackground = dynamicBackground,
                // 「⋯」里的「有限墙模式」：切换设置「首页只用有限墙」（全局，不分页签；标签页签本来就是有限墙，不给）。
                onToggleHomeFinite = { wallLookViewModel.setHomeFinite(!wallLook.homeFinite) },
                // Chrome：定位状态 + 空墙大字（Surface 按当前组的空因算文案）+ 有当前曲时左上角返回播放页。
                wallLocate = wallLocate,
                hasCurrentSong = hasCurrentSong,
                onPlaySelectedCardIds = { ids ->
                    val tracks = selectedTracksFor(ids)
                    if (tracks.isNotEmpty()) playerViewModel.playQueue(tracks, 0)
                },
                onEnqueueSelectedCardIds = { ids ->
                    val tracks = selectedTracksFor(ids)
                    if (tracks.isNotEmpty()) playerViewModel.enqueue(tracks)
                },
                onCreatePlaylistFromCardIds = { name, ids, onResult ->
                    val tracks = selectedTracksFor(ids)
                    if (tracks.isNotEmpty()) {
                        playlistViewModel.createWithEntries(
                            name = name,
                            refs = tracks.map { PlaylistEntryRef.Local(it.id) },
                            onResult = onResult,
                        )
                    } else {
                        onResult(false)
                    }
                },
            )
        }

        when {
            content == HomeContent.Loading -> FoliaLoadingState(
                label = "正在读取曲库…",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 40.dp),
            )
        }

        }
        // 底部胶囊 + 墙面工具面板是全应用同一套组件，内部自己取播放器 / 墙面外观 / 叠色与导航动作。
        // Bravais 墙用独立工具钮（右下 48dp + 上方 40dp 定位钮），不再塞进胶囊右端。
        HomePlayerBar(
            onOpenPlayer = openPlayerAction,
            backdrop = backdrop,
            wallToolsMode = HomePlayerBarToolsMode.Standalone,
            wallLocate = wallLocate,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
        )
    }

}

/** 数据投影：state 层的 HomeCard → feature 的 BravaisHomeGroup / BravaisCardUi。 */
private fun buildGroups(
    ready: HomeContent.Ready?,
    hiddenByScope: Map<String, Set<String>>,
    actions: PlaylistActions,
    onRefresh: () -> Unit,
    onOpenExplore: () -> Unit,
    onOpenDirectory: () -> Unit,
    onOpenCollection: (HomeCard) -> Unit,
    onOpenLogin: () -> Unit,
    tagCards: List<BravaisCardUi>,
): List<BravaisHomeGroup> {
    if (ready == null) return emptyList()
    fun ui(card: HomeCard): BravaisCardUi = card.toBravaisUi(hidden = HomeHiddenRules.isHidden(card, hiddenByScope))
    fun shortcutVisible(card: HomeCard): Boolean = !HomeHiddenRules.isHidden(card, hiddenByScope)

    val foliaCards = ready.foliaCards
    val onlineCards = ready.onlineCards
    val radioCards = ready.radio
    val foliaUi = foliaCards.map(::ui)
    val folderUi = ready.folders.map(::ui)
    val albumUi = ready.albums.map(::ui)
    val artistUi = ready.artists.map(::ui)

    val allSongsCard = ready.folders.firstOrNull { it.id == LOCAL_ALL_SONGS_ID }
    // Folia 的收藏歌单：major 里「我喜欢的音乐」是首页的直达入口（Folia 组）；被隐藏时入口也不列。
    val favoritePlaylistCard = foliaCards.firstOrNull { it.id == "playlist-${FoliaPlaylist.FAVORITE_ID}" }
        ?: foliaCards.firstOrNull { it.description == "收藏歌单" }

    // 在线是否连上了：有任一平台给出歌单或推荐卡才算；一个都没有时是「还没连接在线平台」。
    val hasOnlineContent = onlineCards.isNotEmpty() || radioCards.isNotEmpty()
    val accountLabel = if (hasOnlineContent) "在线平台账户" else "连接在线平台"
    val onlineAccount = BravaisAccountUi(label = accountLabel, onClick = onOpenLogin)
    // 宽信息条里的账户入口：Folia 也画「连接在线平台」/ 在线账户（major `wideAccount`，窄缝与横条不画）。
    val wideAccount = BravaisAccountUi(label = accountLabel, onClick = onOpenLogin)

    fun onlineShortcuts(providerId: String?): List<BravaisHomeShortcut> = buildList {
        val personalFmCard = radioCards.firstOrNull {
            it.type == HomeCardType.PERSONAL_FM && (providerId == null || it.providerId == providerId)
        }
        if (personalFmCard != null && shortcutVisible(personalFmCard)) {
            add(
                BravaisHomeShortcut(
                    id = "personal-fm",
                    label = "私人 FM",
                    short = "私人FM",
                    icon = FoliaIcons.Radio,
                    onClick = { onOpenCollection(personalFmCard) },
                ),
            )
        }
        val dailyCard = radioCards.firstOrNull {
            it.type == HomeCardType.ONLINE_DAILY && (providerId == null || it.providerId == providerId)
        }
        if (dailyCard != null && shortcutVisible(dailyCard)) {
            add(
                BravaisHomeShortcut(
                    id = "daily",
                    label = "每日推荐",
                    short = "每日推荐",
                    icon = FoliaIcons.CalendarPlus,
                    onClick = { onOpenCollection(dailyCard) },
                ),
            )
        }
        add(
            BravaisHomeShortcut(
                id = "explore",
                label = "探索",
                short = "探索",
                icon = FoliaIcons.Compass,
                onClick = onOpenExplore,
            ),
        )
    }

    val localEmpty = ready.folders.isEmpty() && ready.albums.isEmpty() && ready.artists.isEmpty()

    val groups = buildList {
        // Folia：聚合歌单（本地 Folia 歌单；在线歌单在各自的平台组）。两个二级页：歌单 / 标签。
        // 标签页：本端速记簿（Scratchpad）只有按曲目的纯文本，没有标签数据源（major 的歌曲笔记标签），
        // 所以没有标签卡；保留入口并给明确空态，不静默省略（见 18 号记录缺口）。
        add(
            BravaisHomeGroup(
                key = FOLIA_GROUP_KEY,
                label = "Folia",
                sections = listOf(
                    BravaisHomeSection(
                        key = "playlist",
                        label = "歌单",
                        short = "歌",
                        // 有限墙过滤身份里的 section 段（major `BravaisHomeDirectory` 的 `section`：folia / folia-tags）。
                        wallSection = "folia",
                        emptyStatus = "还没有歌单。新建一张，或者在任何来源的歌上用「加入歌单」。",
                    ),
                    BravaisHomeSection(
                        key = "tags",
                        label = "标签",
                        short = "签",
                        wallSection = "folia-tags",
                        // 首页 Folia 的标签页签一直是有限墙（major `bounded`）。
                        bounded = true,
                        emptyStatus = if (tagCards.isEmpty()) {
                            "还没有标签。在速记簿里给一首歌加上标签，这里就会出现标签卡。"
                        } else {
                            null
                        },
                    ),
                ),
                cards = mapOf("playlist" to foliaUi, "tags" to tagCards),
                shortcuts = buildList {
                    if (favoritePlaylistCard != null && shortcutVisible(favoritePlaylistCard)) {
                        add(
                            BravaisHomeShortcut(
                                id = "favorite-playlist",
                                label = "我喜欢的音乐",
                                short = "我喜欢",
                                icon = FoliaIcons.Favorite,
                                onClick = { onOpenCollection(favoritePlaylistCard) },
                            ),
                        )
                    }
                },
                pageTools = listOf(
                    BravaisHomeTool(
                        id = "home-folia-new-playlist",
                        label = "新建歌单",
                        icon = FoliaIcons.PlaylistAdd,
                        onClick = actions.create,
                    ),
                    BravaisHomeTool(
                        id = "home-folia-import-playlist",
                        label = "导入歌单",
                        icon = FoliaIcons.QueueMusic,
                        onClick = actions.importPlaylist,
                    ),
                ),
                // 标签页只保留与速记簿有关的动作；本端没有「打开速记簿」入口，先不给歌单动作。
                pageToolsBySection = mapOf("tags" to emptyList()),
                menu = listOf(
                    BravaisMenuItem(id = "home-folia-refresh", label = "刷新", icon = FoliaIcons.Refresh, onClick = onRefresh),
                ),
                emptyStatus = "还没有歌单。新建一张，或者在任何来源的歌上用「加入歌单」。",
                wideAccount = wideAccount,
            ),
        )

        // 在线：按真实平台拆组。只有真的有歌单 / 推荐卡的平台才成组（未登录平台不造假组）；
        // 一个有内容的平台都没有时，退回一个通用的「在线」组，缝里给空状态与「连接在线平台」入口。
        val providerIds = (
            onlineCards.mapNotNull { it.providerId } +
                radioCards.mapNotNull { it.providerId } +
                ready.onlineAlbums.mapNotNull { it.providerId }
            ).filter { it.isNotBlank() }.distinct()
        if (providerIds.isEmpty()) {
            add(
                BravaisHomeGroup(
                    key = ONLINE_GROUP_KEY,
                    label = "在线",
                    sections = listOf(
                        BravaisHomeSection(key = "playlist", label = "歌单", short = "歌", layerKey = "home:playlist"),
                        BravaisHomeSection(key = "radio", label = "推荐", short = "推", layerKey = "home:radio"),
                    ),
                    cards = mapOf("playlist" to emptyList(), "radio" to emptyList()),
                    shortcuts = onlineShortcuts(null),
                    pageTools = listOf(
                        BravaisHomeTool(id = "online-refresh", label = "刷新", icon = FoliaIcons.Refresh, onClick = onRefresh),
                    ),
                    emptyStatus = "还没有在线内容",
                    wallHint = BravaisWallHint(
                        title = "还没有连接在线平台",
                        body = "点信息条里的「连接在线平台」登录，你的歌单、电台和收藏的专辑会铺满这面墙；也可以到「本地」页签扫描设备上的音乐。",
                    ),
                    account = onlineAccount,
                ),
            )
        } else {
            val ordered = providerIds.sortedWith(
                compareBy(
                    { id -> ONLINE_PROVIDER_ORDER.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it } },
                    { id -> providerLabel(id, ready.providerLabels) },
                ),
            )
            ordered.forEach { providerId ->
                val providerOnline = onlineCards.filter { it.providerId == providerId }
                val providerRadio = radioCards.filter { it.providerId == providerId }
                val providerAlbums = ready.onlineAlbums.filter { it.providerId == providerId }
                val onlineUi = providerOnline.map(::ui)
                val radioUi = providerRadio.map(::ui)
                val albumUi = providerAlbums.map(::ui)
                val label = providerLabel(providerId, ready.providerLabels)
                val groupKey = "$ONLINE_GROUP_KEY:$providerId"
                // 二级页按真实有数据的 section 出：歌单 / 推荐 / 专辑；只有一类时直接单页（key = groupKey）。
                val sections = buildList {
                    if (providerOnline.isNotEmpty()) add(BravaisHomeSection(key = "playlist", label = "歌单", short = "歌", layerKey = "home:playlist"))
                    if (providerRadio.isNotEmpty()) add(BravaisHomeSection(key = "radio", label = "推荐", short = "推", layerKey = "home:radio"))
                    if (providerAlbums.isNotEmpty()) add(BravaisHomeSection(key = "albums", label = "专辑", short = "专", layerKey = "home:albums"))
                }
                val multi = sections.size > 1
                val cards = if (multi) {
                    buildMap {
                        if (providerOnline.isNotEmpty()) put("playlist", onlineUi)
                        if (providerRadio.isNotEmpty()) put("radio", radioUi)
                        if (providerAlbums.isNotEmpty()) put("albums", albumUi)
                    }
                } else {
                    mapOf(
                        groupKey to when {
                            onlineUi.isNotEmpty() -> onlineUi
                            radioUi.isNotEmpty() -> radioUi
                            else -> albumUi
                        },
                    )
                }
                add(
                    BravaisHomeGroup(
                        key = groupKey,
                        label = label,
                        sections = if (multi) sections else emptyList(),
                        cards = cards,
                        shortcuts = onlineShortcuts(providerId),
                        // 单页组没有二级页，层身份直接取这一页的（major `home:<页签>`）。
                        layerKey = if (multi) "home:online:$providerId" else sections.single().layerKey ?: "home:$groupKey",
                        pageTools = listOf(
                            BravaisHomeTool(id = "online-refresh", label = "刷新", icon = FoliaIcons.Refresh, onClick = onRefresh),
                        ),
                        emptyStatus = if (onlineUi.isEmpty() && radioUi.isEmpty() && albumUi.isEmpty()) {
                            "$label 还没有内容"
                        } else {
                            "这个平台还没有内容"
                        },
                        account = onlineAccount,
                    ),
                )
            }
        }

        // 本地：文件夹 / 专辑 / 歌手 三行；直达「全部歌曲」。空曲库时墙上是「还没有导入本地音乐」大字。
        add(
            BravaisHomeGroup(
                key = LOCAL_GROUP_KEY,
                label = "本地",
                sections = listOf(
                    BravaisHomeSection(key = "folders", label = "文件夹", short = "文"),
                    BravaisHomeSection(key = "albums", label = "专辑", short = "专"),
                    BravaisHomeSection(key = "artists", label = "歌手", short = "歌"),
                ),
                cards = mapOf(
                    "folders" to folderUi,
                    "albums" to albumUi,
                    "artists" to artistUi,
                ),
                shortcuts = buildList {
                    if (allSongsCard != null && shortcutVisible(allSongsCard)) {
                        add(
                            BravaisHomeShortcut(
                                id = "all-songs",
                                label = "全部歌曲",
                                short = "全部歌曲",
                                icon = FoliaIcons.LibraryMusic,
                                onClick = { onOpenCollection(allSongsCard) },
                            ),
                        )
                    }
                },
                pageTools = listOf(
                    // 目录页（GridMap）：全屏六边形墙 + 批量选择（播放 / 入队 / 建歌单），宿主在 MainActivity 接好；
                    // 首页内嵌的目录树面板需要导入根 / 忽略目录 / 重扫根数据与批量动作回调，本端起没有，按现有能力复用 DirectoryScreen。
                    BravaisHomeTool(id = "local-directory", label = "目录", icon = FoliaIcons.FolderTree, onClick = onOpenDirectory),
                    BravaisHomeTool(id = "local-refresh", label = "刷新", icon = FoliaIcons.Refresh, onClick = onRefresh),
                ),
                emptyStatus = "还没有本地音乐",
                // 本端本地曲库只有 MediaStore 一条来源（没有 major 的「导入文件夹」），所以正文说的是缝里的「刷新」重新扫描。
                wallHint = if (localEmpty) {
                    BravaisWallHint(
                        title = "还没有导入本地音乐",
                        body = "在信息条里点「刷新」重新扫描，文件夹、专辑和歌手会铺满这面墙。",
                    )
                } else {
                    null
                },
            ),
        )
    }
    // 页签短形按全名推导（major `abbreviateSeamTabLabels`）：取第一个字素，撞车时取两个字素区分。
    val shorts = seamTabShorts(groups.map { it.label })
    return groups.mapIndexed { index, group -> group.copy(short = shorts[index]) }
}

private const val FOLIA_GROUP_KEY = "folia"
private const val ONLINE_GROUP_KEY = "online"
private const val LOCAL_GROUP_KEY = "local"

/** 全名的字素（中文按字、拉丁按字符）；空串给空表。 */
private fun graphemesOf(label: String): List<String> {
    val text = label.trim()
    if (text.isEmpty()) return emptyList()
    return text.codePoints().toArray().map { codePoint -> String(Character.toChars(codePoint)) }
}

private fun upperInitial(text: String): String =
    if (text.isEmpty()) "" else text.substring(0, 1).uppercase() + text.substring(1)

/**
 * 首页一级页签的一字短形（major `abbreviateSeamTabLabels`）：每个取第一个字素；撞车的几个取「首字 + 第一个
 * 分得开的位置的字」，还分不开就取前两个字素。全名留在页签的无障碍名里。
 */
private fun seamTabShorts(labels: List<String>): List<String> {
    val graphemes = labels.map(::graphemesOf)
    val shorts = graphemes.map { upperInitial(it.firstOrNull().orEmpty()) }.toMutableList()
    val collisions = shorts.indices.groupBy { shorts[it].lowercase() }.values.filter { it.size > 1 }
    for (indexes in collisions) {
        val all = indexes.map { graphemes[it] }
        val longest = all.maxOfOrNull { it.size } ?: 0
        var resolved: List<String>? = null
        for (position in 1 until longest) {
            val candidates = all.map { g -> (g.getOrNull(0) ?: "") + (g.getOrNull(position) ?: "") }
            if (candidates.map { it.lowercase() }.toSet().size == candidates.size) {
                resolved = candidates.map(::upperInitial)
                break
            }
        }
        val final = resolved ?: indexes.map { index -> upperInitial(graphemes[index].take(2).joinToString("")) }
        indexes.forEachIndexed { order, index -> shorts[index] = final[order] }
    }
    return shorts
}

/** 数据投影：HomeCard → 缝里的卡片（kind / 歌手 / 专辑 / 时长 / 特殊集合 / 隐藏状态等展示字段）。 */
private fun HomeCard.toBravaisUi(hidden: Boolean = false): BravaisCardUi = BravaisCardUi(
    id = id,
    name = name,
    subtitle = description.ifBlank { type.bravaisLabel() },
    tag = type.bravaisLabel(),
    coverAlbumId = coverAlbumId,
    coverUrl = coverUrl,
    trackCount = trackCount,
    isTrack = false,
    kind = type.bravaisKind(),
    artists = if (type == HomeCardType.ALBUM && description.isNotBlank()) {
        description.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    } else {
        emptyList()
    },
    album = if (type == HomeCardType.ALBUM) name else null,
    special = type == HomeCardType.ALL_SONGS || type == HomeCardType.PERSONAL_FM || type == HomeCardType.ONLINE_DAILY,
    hideable = HomeHiddenRules.isHideable(this),
    hidden = hidden,
    // 管理隐藏 / 只看隐藏里，隐藏卡置灰 + 半透明（浏览时它们被过滤掉，不出现）。
    dimmed = hidden,
)

/** 文案与种类来自共享首页投影（state/home/HomeProjection），grid 首页不再各写一份。 */
private fun HomeCardType.bravaisLabel(): String = homeLabel

private fun HomeCardType.bravaisKind(): BravaisCardKind = when (homeCardKind) {
    HomeCardKind.FOLDER -> BravaisCardKind.FOLDER
    HomeCardKind.ALBUM -> BravaisCardKind.ALBUM
    HomeCardKind.ARTIST -> BravaisCardKind.ARTIST
    HomeCardKind.PLAYLIST -> BravaisCardKind.PLAYLIST
    HomeCardKind.ONLINE -> BravaisCardKind.ONLINE
}
