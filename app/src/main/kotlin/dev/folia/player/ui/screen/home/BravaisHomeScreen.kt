package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.state.home.HomeContent
import dev.folia.player.state.home.LOCAL_ALL_SONGS_ID
import dev.folia.player.ui.feature.bravais.BravaisCardKind
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisHomeGroup
import dev.folia.player.ui.feature.bravais.BravaisHomeSection
import dev.folia.player.ui.feature.bravais.BravaisHomeShortcut
import dev.folia.player.ui.feature.bravais.BravaisHomeSurface
import dev.folia.player.ui.feature.bravais.BravaisHomeTool
import dev.folia.player.ui.feature.bravais.BravaisMenuItem
import dev.folia.player.ui.feature.playlist.PlaylistActions
import dev.folia.player.ui.feature.playlist.PlaylistActionsHost
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaLoadingState
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme

/**
 * Bravais 首页（suite 级 screen）：墙面 + 缝 + 悬浮播放条。
 *
 * 首页两级页签（major `BravaisHome.tsx`）：
 * - 一级组：Folia（聚合歌单）/ 在线（在线歌单 + 推荐）/ 本地（文件夹 / 专辑 / 歌手）；
 * - 二级：在线 = 歌单 / 推荐；本地 = 文件夹 / 专辑 / 歌手；Folia 只有歌单一页。
 *
 * 这里只做数据投影（[HomeCard] → [BravaisHomeGroup] 与 [BravaisCardUi]）和宿主回调接线；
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
    /** 「目录」：本地的目录页（GridMap）。 */
    onOpenDirectory: () -> Unit = {},
    /** 歌单墙「新建」成功后进详情。 */
    onOpenPlaylist: (String) -> Unit = {},
    nowPlayingAlbumId: Long? = null,
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val ready = content as? HomeContent.Ready
    val isEmpty = content == HomeContent.Empty || (ready != null && ready.isEmpty())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.background),
    ) {
        PlaylistActionsHost(onCreated = onOpenPlaylist) { playlistActions ->
            val groups = buildGroups(
                ready = ready,
                actions = playlistActions,
                onRefresh = onRefresh,
                onOpenExplore = onOpenExplore,
                onOpenDirectory = onOpenDirectory,
                onOpenCollection = onOpenCollection,
            )
            BravaisHomeSurface(
                groups = groups,
                wallLook = wallLook,
                loadCover = loadCover,
                onSelectCard = { selected ->
                    val card = ready?.allCards()?.firstOrNull { it.id == selected.id }
                    // 歌单卡不是本地集合：它没有 trackIds（详情页现拉），进集合会是一片空。
                    val playlistId = card?.playlistId
                    when {
                        card == null -> Unit
                        playlistId != null -> onOpenPlaylist(playlistId)
                        else -> onOpenCollection(card)
                    }
                },
                onOpenSearch = onOpenSearch,
                onOpenSettings = onOpenSettings,
                onOpenPlayer = onOpenPlayer,
                onOpenLogin = onOpenLogin,
                onOpenQueue = onOpenQueue,
                onOpenCommands = onOpenCommands,
                scan = if (scanning) "正在扫描媒体库…" else null,
                nowPlayingAlbumId = nowPlayingAlbumId,
                reducedMotion = reducedMotion,
                dynamicBackground = dynamicBackground,
            )
        }

        when {
            content == HomeContent.Loading -> FoliaLoadingState(
                label = "正在读取曲库…",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 40.dp),
            )

            isEmpty -> FoliaEmptyState(
                message = if (scanning) "正在扫描媒体库…" else "媒体库里没有找到音乐",
                actionLabel = if (scanning) null else "重新扫描",
                onAction = onRefresh,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 40.dp),
            )
        }

        // 底部胶囊 + 墙面工具面板是全应用同一套组件，内部自己取播放器 / 墙面外观 / 叠色与导航动作。
        HomePlayerBar(
            onOpenPlayer = onOpenPlayer,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
        )
    }
}

/** 数据投影：state 层的 HomeCard → feature 的 BravaisHomeGroup / BravaisCardUi。 */
private fun buildGroups(
    ready: HomeContent.Ready?,
    actions: PlaylistActions,
    onRefresh: () -> Unit,
    onOpenExplore: () -> Unit,
    onOpenDirectory: () -> Unit,
    onOpenCollection: (HomeCard) -> Unit,
): List<BravaisHomeGroup> {
    if (ready == null) return emptyList()
    val foliaCards = ready.foliaCards
    val onlineCards = ready.onlineCards
    val radioCards = ready.radio
    val foliaUi = foliaCards.map { it.toBravaisUi() }
    val onlineUi = onlineCards.map { it.toBravaisUi() }
    val radioUi = radioCards.map { it.toBravaisUi() }
    val folderUi = ready.folders.map { it.toBravaisUi() }
    val albumUi = ready.albums.map { it.toBravaisUi() }
    val artistUi = ready.artists.map { it.toBravaisUi() }

    val allSongsCard = ready.folders.firstOrNull { it.id == LOCAL_ALL_SONGS_ID }
    // Folia 的收藏歌单：major 里「我喜欢的音乐」是首页的直达入口（Folia 组）。
    val favoritePlaylistCard = foliaCards.firstOrNull { it.description == "收藏歌单" }
    val personalFmCard = radioCards.firstOrNull { it.type == HomeCardType.PERSONAL_FM }
    val dailyCard = radioCards.firstOrNull { it.type == HomeCardType.ONLINE_DAILY }

    val groups = buildList {
        // Folia：聚合歌单（本地 Folia 歌单；在线歌单在「在线」组）。
        add(
            BravaisHomeGroup(
                key = "folia",
                label = "Folia",
                short = "F",
                cards = mapOf("folia" to foliaUi),
                shortcuts = buildList {
                    if (favoritePlaylistCard != null) {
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
                menu = listOf(
                    BravaisMenuItem(id = "home-folia-refresh", label = "刷新", icon = FoliaIcons.Refresh, onClick = onRefresh),
                ),
                emptyStatus = "还没有歌单",
            ),
        )
        // 在线：歌单 / 推荐 两个二级页；探索作为直达入口（探索页是独立一屏）。
        // 组始终在：没有在线数据时缝里给空状态，直达里仍保留「探索」入口。
        add(
            BravaisHomeGroup(
                key = "online",
                label = "在线",
                short = "在",
                sections = listOf(
                    BravaisHomeSection(key = "playlist", label = "歌单", short = "歌"),
                    BravaisHomeSection(key = "radio", label = "推荐", short = "推"),
                ),
                cards = mapOf(
                    "playlist" to onlineUi,
                    "radio" to radioUi,
                ),
                shortcuts = buildList {
                    if (personalFmCard != null) {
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
                    if (dailyCard != null) {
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
                },
                pageTools = listOf(
                    BravaisHomeTool(id = "online-refresh", label = "刷新", icon = FoliaIcons.Refresh, onClick = onRefresh),
                ),
                emptyStatus = "还没有在线内容",
            ),
        )
        // 本地：文件夹 / 专辑 / 歌手 三行；直达「全部歌曲」。
        add(
            BravaisHomeGroup(
                key = "local",
                label = "本地",
                short = "本",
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
                    if (allSongsCard != null) {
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
                    BravaisHomeTool(id = "local-directory", label = "目录", icon = FoliaIcons.FolderTree, onClick = onOpenDirectory),
                    BravaisHomeTool(id = "local-refresh", label = "刷新", icon = FoliaIcons.Refresh, onClick = onRefresh),
                ),
                emptyStatus = "还没有本地音乐",
            ),
        )
    }
    return groups
}

private fun HomeContent.Ready.allCards(): List<HomeCard> =
    foliaCards + onlineCards + radio + folders + albums + artists

private fun HomeContent.Ready.isEmpty(): Boolean =
    foliaCards.isEmpty() && onlineCards.isEmpty() && folders.isEmpty() && albums.isEmpty() && artists.isEmpty() && radio.isEmpty()

/** 数据投影：HomeCard → 缝里的卡片（kind / 歌手 / 专辑 / 时长 / 特殊集合等展示字段）。 */
private fun HomeCard.toBravaisUi(): BravaisCardUi = BravaisCardUi(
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
)

private fun HomeCardType.bravaisLabel(): String = when (this) {
    HomeCardType.ALL_SONGS -> "全部"
    HomeCardType.FOLDER -> "文件夹"
    HomeCardType.ALBUM -> "专辑"
    HomeCardType.ARTIST -> "歌手"
    HomeCardType.PLAYLIST -> "歌单"
    HomeCardType.ONLINE_PLAYLIST -> "在线"
    HomeCardType.PERSONAL_FM -> "私人 FM"
    HomeCardType.ONLINE_DAILY -> "每日推荐"
}

private fun HomeCardType.bravaisKind(): BravaisCardKind = when (this) {
    HomeCardType.ALL_SONGS, HomeCardType.FOLDER -> BravaisCardKind.FOLDER
    HomeCardType.ALBUM -> BravaisCardKind.ALBUM
    HomeCardType.ARTIST -> BravaisCardKind.ARTIST
    HomeCardType.PLAYLIST -> BravaisCardKind.PLAYLIST
    HomeCardType.ONLINE_PLAYLIST, HomeCardType.PERSONAL_FM, HomeCardType.ONLINE_DAILY -> BravaisCardKind.ONLINE
}
