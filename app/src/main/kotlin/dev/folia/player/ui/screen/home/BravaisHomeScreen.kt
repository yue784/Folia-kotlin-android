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
import dev.folia.player.ui.feature.bravais.BravaisCardAction
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisHomeSurface
import dev.folia.player.ui.feature.bravais.BravaisSection
import dev.folia.player.ui.feature.playlist.PlaylistActionsHost
import dev.folia.player.ui.kit.FoliaEmptyState
import dev.folia.player.ui.kit.FoliaLoadingState
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme

/**
 * Bravais 首页（suite 级 screen）：墙面 + 缝 + 悬浮播放条。
 *
 * 这是 bravais 的唯一入口，**只有这里注入 [LibraryWallLookViewModel]**；
 * grid 首页与外壳 Composable 完全不碰 Wall Look（契约 11 号 B1）。
 * 空态 / 加载复用 kit 的 [FoliaEmptyState]，不再各写一套。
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
    /** 打开登录窗口（侧栏底部的人形图标）。 */
    onOpenLogin: () -> Unit = {},
    /** 「⋯」更多 = 命令面板（含目录 / 扫描 / 播放页 / 设置）。 */
    onOpenCommands: () -> Unit = {},
    /** 「播放队列」= 队列拼贴（Lattice）。 */
    onOpenQueue: () -> Unit = {},
    /** 「探索」页签的去向：探索页是独立一屏，不上墙。 */
    onOpenExplore: () -> Unit = {},
    /** 歌单墙「新建」成功后进详情。 */
    onOpenPlaylist: (String) -> Unit = {},
    nowPlayingAlbumId: Long? = null,
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
) {
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val ready = content as? HomeContent.Ready
    val cardsBySection = ready?.toBravaisSections().orEmpty()
    val isEmpty = content == HomeContent.Empty || (ready != null && ready.isEmpty())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.background),
    ) {
        PlaylistActionsHost(onCreated = onOpenPlaylist) { playlistActions ->
            BravaisHomeSurface(
                cardsBySection = cardsBySection,
                radioCards = ready?.radio?.map { it.toBravaisUi() }.orEmpty(),
                wallLook = wallLook,
                loadCover = loadCover,
                onSelectCard = { selected ->
                    when (selected.action) {
                        BravaisCardAction.NEW_PLAYLIST -> playlistActions.create()
                        BravaisCardAction.IMPORT_PLAYLIST -> playlistActions.importPlaylist()
                        BravaisCardAction.OPEN -> {
                            val card = ready?.allCards()?.firstOrNull { it.id == selected.id }
                            // 歌单卡不是本地集合：它没有 trackIds（详情页现拉），进集合会是一片空。
                            val playlistId = card?.playlistId
                            when {
                                card == null -> Unit
                                playlistId != null -> onOpenPlaylist(playlistId)
                                else -> onOpenCollection(card)
                            }
                        }
                    }
                },
                onOpenSearch = { onOpenSearch("") },
                onOpenSettings = onOpenSettings,
                onOpenPlayer = onOpenPlayer,
                onOpenLogin = onOpenLogin,
                onOpenCommands = onOpenCommands,
                onOpenQueue = onOpenQueue,
                onOpenExplore = onOpenExplore,
                onCreatePlaylist = playlistActions.create,
                onImportPlaylist = playlistActions.importPlaylist,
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

/** 数据投影：state 层的 HomeCard → feature 的 BravaisCardUi（feature 不认 state 类型）。 */
private fun HomeContent.Ready.toBravaisSections(): Map<BravaisSection, List<BravaisCardUi>> = mapOf(
    BravaisSection.PLAYLISTS to foliaCards.map { it.toBravaisUi() },
    BravaisSection.ALBUMS to albums.map { it.toBravaisUi() },
    BravaisSection.FOLDERS to folders.map { it.toBravaisUi() },
    BravaisSection.ARTISTS to artists.map { it.toBravaisUi() },
)

private fun HomeContent.Ready.allCards(): List<HomeCard> =
    foliaCards + radio + folders + albums + artists

private fun HomeContent.Ready.isEmpty(): Boolean =
    foliaCards.isEmpty() && folders.isEmpty() && albums.isEmpty() && artists.isEmpty() && radio.isEmpty()

private fun HomeCard.toBravaisUi(): BravaisCardUi = BravaisCardUi(
    id = id,
    name = name,
    subtitle = description.ifBlank { type.bravaisLabel() },
    tag = type.bravaisLabel(),
    coverAlbumId = coverAlbumId,
    coverUrl = coverUrl,
    trackCount = trackCount,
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
