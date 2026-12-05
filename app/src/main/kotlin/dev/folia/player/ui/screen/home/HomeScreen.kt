package dev.folia.player.ui.screen.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.folia.domain.model.isBravaisActive
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeContent
import dev.folia.player.state.home.HomeTab
import dev.folia.player.state.home.HomeViewModel
import dev.folia.player.state.home.LocalSection
import dev.folia.player.ui.feature.home.GridSlider
import dev.folia.player.ui.feature.home.HomeHeader
import dev.folia.player.ui.feature.home.LocalSectionTabs
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.state.suite.LibrarySuiteViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 首页外壳：**按生效的 suite 分流**，两套 surface 并列。
 *
 * - grid → [GridHome]（10 号已落地，本轮不动画面）；
 * - bravais → [BravaisHomeScreen]（墙面 + 竖栏 + 瀑布墙）。
 *
 * 分流只发生在这一层，且外壳**不 import 任何 suite 专属参数**：
 * Wall Look 只被 BravaisHomeScreen 订阅，grid 分支的代码路径碰不到它（契约 B1 / B2）。
 * 媒体权限放在外壳：换 suite 不该重新问一次权限。
 */
@Composable
fun HomeScreen(
    homeViewModel: HomeViewModel = hiltViewModel(),
    suiteViewModel: LibrarySuiteViewModel = hiltViewModel(),
    playerViewModel: dev.folia.player.ui.PlayerViewModel = hiltViewModel(),
    /** 登录态：首页账号胶囊按它切形态。与登录窗口共用同一个 Activity 级实例。 */
    authViewModel: dev.folia.player.ui.auth.OnlineAuthViewModel = hiltViewModel(),
    onOpenSettings: () -> Unit,
    onOpenCommands: () -> Unit = {},
    onOpenSearch: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenCollection: (HomeCard) -> Unit,
    /** 打开扫码登录窗口（首页账号胶囊的唯一动作）。 */
    onOpenLogin: () -> Unit,
    /** 「降低拼贴动态」：只影响 bravais 墙，不影响控件微动效。 */
    reducedMotion: Boolean = false,
    /** 「禁用首页动态背景」：关掉墙的倾斜。 */
    dynamicBackground: Boolean = true,
) {
    val content by homeViewModel.content.collectAsStateWithLifecycle()
    val scanning by homeViewModel.scanning.collectAsStateWithLifecycle()
    val activeSuite by suiteViewModel.active.collectAsStateWithLifecycle()
    val authUser by authViewModel.user.collectAsStateWithLifecycle()
    // 正在播放的曲目（跨页共享同一个 Activity 级 PlayerViewModel）：墙上/卡流上勾「正在播放」。
    // 只订阅「专辑 id 的变化」，播放进度的高频快照不会让首页整页重组。
    val nowPlayingAlbumFlow = remember(playerViewModel) {
        playerViewModel.snapshot
            .map { it.currentTrack?.albumId?.takeIf { id -> id >= 0 } }
            .distinctUntilChanged()
    }
    val nowPlayingAlbumId by nowPlayingAlbumFlow.collectAsStateWithLifecycle(initialValue = null)

    val context = LocalContext.current
    val permission = rememberAudioPermission()
    var granted by rememberSaveable { mutableStateOf(hasPermission(context, permission)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) homeViewModel.refreshLibrary()
    }
    LaunchedEffect(granted) {
        if (granted) homeViewModel.refreshLibrary() else launcher.launch(permission)
    }

    if (isBravaisActive(activeSuite)) {
        BravaisHomeScreen(
            content = content,
            scanning = scanning,
            loadCover = homeViewModel::loadCover,
            onRefresh = homeViewModel::refreshLibrary,
            onOpenSettings = onOpenSettings,
            onOpenSearch = onOpenSearch,
            onOpenPlayer = onOpenPlayer,
            onOpenCollection = onOpenCollection,
            onOpenLogin = onOpenLogin,
            nowPlayingAlbumId = nowPlayingAlbumId,
            reducedMotion = reducedMotion,
            dynamicBackground = dynamicBackground,
        )
    } else {
        GridHome(
            content = content,
            scanning = scanning,
            loadCover = homeViewModel::loadCover,
            onRefresh = homeViewModel::refreshLibrary,
            onOpenSettings = onOpenSettings,
            onOpenSearch = onOpenSearch,
            onOpenPlayer = onOpenPlayer,
            onOpenCollection = onOpenCollection,
            authUser = authUser,
            onOpenLogin = onOpenLogin,
            showAccount = authViewModel.available,
        )
    }
}

/** grid 首页（原有画面，未改结构）。 */
@Composable
private fun GridHome(
    content: HomeContent,
    scanning: Boolean,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCommands: () -> Unit = {},
    onOpenSearch: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenCollection: (HomeCard) -> Unit,
    nowPlayingAlbumId: Long? = null,
    authUser: dev.folia.domain.model.OnlineAuthUser? = null,
    onOpenLogin: () -> Unit = {},
    showAccount: Boolean = true,
) {
    var activeTab by rememberSaveable { mutableStateOf(HomeTab.LOCAL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    Surface(modifier = Modifier.fillMaxSize(), color = FoliaTheme.colors.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            HomeHeader(
                activeTab = activeTab,
                onTabSelected = { activeTab = it },
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                // PC runSearch：提交后把首页让给搜索结果页；词随行走。
                onSearchSubmit = { onOpenSearch(searchQuery.trim()) },
                onOpenSettings = onOpenSettings,
                onOpenCommands = onOpenCommands,
                scanning = scanning,
                authUser = authUser,
                onOpenLogin = onOpenLogin,
                showAccount = showAccount,
            )

            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (val state = content) {
                    HomeContent.Loading -> Unit
                    HomeContent.Empty -> EmptyLibrary(scanning = scanning, onRetry = onRefresh)
                    is HomeContent.Ready -> HomeBody(
                        activeTab = activeTab,
                        ready = state,
                        loadCover = loadCover,
                        onOpenCollection = onOpenCollection,
                        nowPlayingAlbumId = nowPlayingAlbumId,
                    )
                }
            }

            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(FoliaSpacing.sm),
            )
        }
    }
}

/** 首页主体：本地 section 页签 + 对应卡片滑轨；section 与焦点分别记忆（PC localMusicState）。 */
private data class LocalSectionState(
    val section: LocalSection = LocalSection.FOLDERS,
    val folderIndex: Int = 0,
    val albumIndex: Int = 0,
    val artistIndex: Int = 0,
) {
    val focusedIndex: Int
        get() = when (section) {
            LocalSection.FOLDERS -> folderIndex
            LocalSection.ALBUMS -> albumIndex
            LocalSection.ARTISTS -> artistIndex
        }

    fun withFocused(index: Int): LocalSectionState = when (section) {
        LocalSection.FOLDERS -> copy(folderIndex = index)
        LocalSection.ALBUMS -> copy(albumIndex = index)
        LocalSection.ARTISTS -> copy(artistIndex = index)
    }

    fun withSection(next: LocalSection): LocalSectionState = copy(section = next)
}

/** Bundle 可保存投影（普通 data class 不能直接进 rememberSaveable，会抛 IllegalArgumentException）。 */
private val LocalSectionStateSaver = Saver<LocalSectionState, List<Int>>(
    save = { listOf(it.section.ordinal, it.folderIndex, it.albumIndex, it.artistIndex) },
    restore = { saved ->
        LocalSectionState(
            section = LocalSection.entries[saved[0]],
            folderIndex = saved[1],
            albumIndex = saved[2],
            artistIndex = saved[3],
        )
    },
)

@Composable
private fun HomeBody(
    activeTab: HomeTab,
    ready: HomeContent.Ready,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onOpenCollection: (HomeCard) -> Unit,
    nowPlayingAlbumId: Long? = null,
) {
    var sectionState by rememberSaveable(stateSaver = LocalSectionStateSaver) { mutableStateOf(LocalSectionState()) }

    Column(Modifier.fillMaxSize()) {
        // 二级 section 页签：仅本地页签（PC GridViewTabs；GridMap「全部专辑」入口本轮不做，差异表 H2）。
        if (activeTab == HomeTab.LOCAL) {
            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                LocalSectionTabs(
                    active = sectionState.section,
                    onSelect = { sectionState = sectionState.withSection(it) },
                )
            }
        }

        val cards: List<HomeCard> = when (activeTab) {
            HomeTab.FOLIA -> ready.foliaCards
            HomeTab.LOCAL -> when (sectionState.section) {
                LocalSection.FOLDERS -> ready.folders
                LocalSection.ALBUMS -> ready.albums
                LocalSection.ARTISTS -> ready.artists
            }
        }
        val emptyMessage = when (activeTab) {
            HomeTab.FOLIA -> "还没有歌单"
            HomeTab.LOCAL -> sectionState.section.emptyMessage
        }

        Box(Modifier.weight(1f)) {
            GridSlider(
                cards = cards,
                focusedIndex = sectionState.focusedIndex,
                onFocusedIndexChange = { sectionState = sectionState.withFocused(it) },
                onSelect = { card, _ -> onOpenCollection(card) },
                loadCover = loadCover,
                emptyMessage = emptyMessage,
                nowPlayingAlbumId = nowPlayingAlbumId,
            )
        }
    }
}

/** 空 / 正在扫描（PC LocalGrid3DView isEmptyLibrary）。 */
@Composable
private fun EmptyLibrary(
    scanning: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(FoliaSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FoliaSpacing.lg, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = Icons.Filled.LibraryMusic,
            contentDescription = null,
            tint = FoliaTheme.colors.primary.copy(alpha = 0.6f),
            modifier = Modifier.size(64.dp),
        )
        Text(
            text = if (scanning) "正在扫描媒体库…" else "媒体库里没有找到音乐",
            color = FoliaTheme.colors.primary.copy(alpha = 0.6f),
            fontSize = FoliaType.rowEmphasis,
            fontWeight = FontWeight.Medium,
        )
        if (!scanning) {
            Text(
                text = "重新扫描",
                color = FoliaTheme.colors.primary,
                fontSize = FoliaType.row,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .background(FoliaTheme.colors.primary.copy(alpha = 0.1f), RoundedCornerShape(percent = 50))
                    .foliaClickable(onClick = onRetry)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun rememberAudioPermission(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    Manifest.permission.READ_MEDIA_AUDIO
} else {
    Manifest.permission.READ_EXTERNAL_STORAGE
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
