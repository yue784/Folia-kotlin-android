package dev.folia.player.ui.screen.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.folia.domain.model.isBravaisActive
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeContent
import dev.folia.player.state.home.HomeViewModel
import dev.folia.player.state.home.LocalSection
import dev.folia.player.ui.feature.home.GridHomeScreen
import dev.folia.player.ui.state.suite.LibrarySuiteViewModel

/**
 * 首页外壳：**按生效的 suite 分流**，两套 surface 并列。
 *
 * - grid → [GridHomeScreen]（网格首页：一级组 / 二级页 / 滑轨 / 搜索 / 速记簿，数据全走共享的 HomeViewModel）；
 * - bravais → [BravaisHomeScreen]（墙面 + 竖栏 + 瀑布墙）。
 *
 * 分流只发生在这一层，且外壳**不订阅任何 suite 专属参数**：
 * Wall Look 只被 BravaisHomeScreen 订阅，grid 分支的代码路径碰不到它（契约 B1 / B2）。
 * 媒体权限放在外壳：换 suite 不该重新问一次权限。
 * Bravais 分支的调用参数保持不变；grid 首页的新参数（搜索历史 / 页签记忆 / 卡片样式）都在
 * GridHomeScreen 内部从共享的 HomeViewModel / SettingsViewModel 取，不再往这一层加签名。
 */
@Composable
fun HomeScreen(
    homeViewModel: HomeViewModel = hiltViewModel(),
    suiteViewModel: LibrarySuiteViewModel = hiltViewModel(),
    playerViewModel: dev.folia.player.ui.PlayerViewModel = hiltViewModel(),
    onOpenSettings: () -> Unit,
    onOpenCommands: () -> Unit = {},
    onOpenSearch: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenCollection: (HomeCard) -> Unit,
    /** 打开 Folia 歌单详情（歌单卡不再是本地集合）。 */
    onOpenPlaylist: (String) -> Unit = {},
    /** 打开探索页（推荐）。 */
    onOpenExplore: () -> Unit = {},
    /** 打开目录页（GridMap 的"地图"入口，仅 grid 分支）。 */
    onOpenDirectory: () -> Unit = {},
    /** 打开登录窗口（首页空态里的登录引导）。 */
    onOpenLogin: () -> Unit = {},
    /** 打开播放队列（bravais 缝工具格的"队列"）。 */
    onOpenQueue: () -> Unit = {},
    /** 「降低拼贴动态」：只影响 bravais 墙，不影响控件微动效。 */
    reducedMotion: Boolean = false,
    /** 「禁用首页动态背景」：关掉墙的倾斜。 */
    dynamicBackground: Boolean = true,
    /** 本地页签可见集（设置 `show_home_tab_*`）；空集按全部处理，避免把页签全关掉后卡死在空页。 */
    visibleSections: Set<LocalSection> = LocalSection.entries.toSet(),
    /** 「地图」入口（设置 `show_home_directory_entry`）。 */
    showDirectoryEntry: Boolean = true,
    /** 已登录账号的头像（网格主题右下角账户钮）；空 = 人形图标。 */
    accountAvatarUrl: String? = null,
    /** 有没有已登录的平台：账户钮据此换描边。 */
    accountSignedIn: Boolean = false,
) {
    val content by homeViewModel.content.collectAsStateWithLifecycle()
    val scanning by homeViewModel.scanning.collectAsStateWithLifecycle()
    val activeSuite by suiteViewModel.active.collectAsStateWithLifecycle()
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
            onOpenCommands = onOpenCommands,
            onOpenQueue = onOpenQueue,
            onOpenExplore = onOpenExplore,
            onOpenDirectory = onOpenDirectory,
            onOpenPlaylist = onOpenPlaylist,
            nowPlayingAlbumId = nowPlayingAlbumId,
            reducedMotion = reducedMotion,
            dynamicBackground = dynamicBackground,
        )
    } else {
        GridHomeScreen(
            homeViewModel = homeViewModel,
            onOpenSettings = onOpenSettings,
            onOpenCommands = onOpenCommands,
            onOpenSearch = onOpenSearch,
            onOpenPlayer = onOpenPlayer,
            onOpenCollection = onOpenCollection,
            onOpenPlaylist = onOpenPlaylist,
            onOpenExplore = onOpenExplore,
            onOpenDirectory = onOpenDirectory,
            onOpenLogin = onOpenLogin,
            onRefresh = homeViewModel::refreshLibrary,
            visibleSections = visibleSections,
            showDirectoryEntry = showDirectoryEntry,
            accountAvatarUrl = accountAvatarUrl,
            accountSignedIn = accountSignedIn,
        )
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
