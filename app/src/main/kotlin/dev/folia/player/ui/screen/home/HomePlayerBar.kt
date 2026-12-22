package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.LibraryWallLook
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.chrome.LocalAppChrome
import dev.folia.player.ui.feature.walltools.WallToolsButton
import dev.folia.player.ui.feature.walltools.WallToolsDock
import dev.folia.player.ui.feature.walltools.WallToolsHelpRow
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.player.FloatingPlayerControls
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 底部播放胶囊 + 墙面工具面板 —— **全应用唯一的一套**。
 *
 * 与 sonnet 的对应关系：`FloatingPlayerControls`（紧凑胶囊）在 sonnet 里挂在 App 层的
 * `AppOverlays` 上，任何一屏都在场；胶囊右端的挂件位站着 `WallToolsButton`，
 * 点开是玻璃面板（`WallToolsButton.css`）与队列浮岛（`WallToolsQueueIsland`）。
 * 本端为了不重排每一屏的底部留白，仍然由各屏在自己的底部位置调用这个组件，
 * 但**组件自己是自足的**：播放器状态、墙面外观、叠色、导航动作全部在内部取，
 * 调用方不需要（也不能）再传一套配置 —— 这样任何一屏摆上它就是同一套胶囊与面板。
 *
 * 取到的东西：
 * - `PlayerViewModel`：当前曲、队列、音量（无 NavHost，`hiltViewModel()` 落在 Activity 上，
 *   全应用是同一个实例）；
 * - `LibraryWallLookViewModel` + `SettingsViewModel`：「透光」三档与「海报聚焦叠色」开关，
 *   与设置页、命令面板写的是同一份偏好；
 * - [LocalAppChrome]：应用外壳给的导航动作（打开设置 / 去队列拼贴 / 进播放页）。
 *
 * [showWallLook] 只影响面板里那行「墙面外观」：网格主题没有墙，传 false 让这一行不出现，
 * 其余（快捷格、音量、叠色）照旧 —— 面板本身在任何一屏都完整可用。
 */
@Composable
fun HomePlayerBar(
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    /** 打开登录 / 账户窗口；null = 本屏不画账户钮（墙面主题由竖栏承担）。 */
    onOpenAccount: (() -> Unit)? = null,
    /** 已登录账号头像地址；空 = 画人形图标。 */
    accountAvatarUrl: String? = null,
    accountSignedIn: Boolean = false,
    /** 面板里是否出现「墙面外观 → 透光」这一行（只有墙面主题有墙）。 */
    showWallLook: Boolean = true,
    /** 快捷排里的「队列拼贴」格；已经在队列页上时传 false。 */
    showQueueDestination: Boolean = true,
) {
    val chrome = LocalAppChrome.current
    val playerViewModel: PlayerViewModel = hiltViewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val wallLookViewModel: LibraryWallLookViewModel = hiltViewModel()

    val snapshot by playerViewModel.snapshot.collectAsStateWithLifecycle()
    val queue by playerViewModel.queue.collectAsStateWithLifecycle()
    val volume by playerViewModel.volume.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()

    // 面板与队列浮岛的开合都提到这里：Dock 只在面板打开时进组合，状态放它里面会在关闭时丢掉。
    // 队列开合对应 major 的 `wallToolsQueueIslandOpen` 偏好——关掉面板再打开，浮岛仍随面板一起出现。
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    val posterTint = settings[POSTER_TINT_KEY] != "false"
    // 墙面灯光（`lattice_lights_on`，默认开）：与 MainActivity 放进 LocalWallLights 的是同一个键。
    val lightsOn = settings[WALL_LIGHTS_KEY] != "false"

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FloatingPlayerControls(
            track = snapshot.currentTrack,
            snapshot = snapshot,
            onToggle = playerViewModel::togglePlayback,
            onSeek = playerViewModel::seekTo,
            onOpenPlayer = onOpenPlayer,
            modifier = Modifier.weight(1f),
            trailing = {
                WallToolsButton(
                    open = toolsOpen,
                    onClick = { toolsOpen = !toolsOpen },
                )
            },
        )
        if (onOpenAccount != null) {
            Spacer(Modifier.width(10.dp))
            AccountOrb(
                avatarUrl = accountAvatarUrl,
                signedIn = accountSignedIn,
                onClick = onOpenAccount,
                modifier = Modifier.offset(y = 4.dp),
            )
        }
    }

    if (toolsOpen) {
        WallToolsDock(
            open = toolsOpen,
            queueOpen = queueOpen,
            onQueueOpenChange = { queueOpen = it },
            look = wallLook.look,
            showWallLook = showWallLook,
            posterTint = posterTint,
            volume = volume,
            // 本端音量没有独立的静音位：0 就是静音（与面板里「0% / 静音」同一个显示）。
            muted = volume <= 0f,
            queue = queue,
            currentIndex = snapshot.queueIndex,
            canShuffle = queue.size > 1,
            hasCurrent = snapshot.currentTrack != null,
            onDismiss = { toolsOpen = false },
            onShuffle = playerViewModel::shuffle,
            onPlayAt = playerViewModel::playAt,
            onMoveToNext = playerViewModel::moveToNext,
            onRemoveAt = playerViewModel::removeAt,
            onClearQueue = playerViewModel::clearQueue,
            onOpenPlayer = onOpenPlayer,
            onOpenQueue = if (showQueueDestination) chrome?.openQueue else null,
            onOpenSettings = chrome?.openSettings,
            onCycleLook = {
                // sonnet `nextWallLook`：实色 → 部分透明 → 全透明 → 实色。
                wallLookViewModel.setLook(
                    when (wallLook.look) {
                        LibraryWallLook.SOLID -> LibraryWallLook.PARTIAL
                        LibraryWallLook.PARTIAL -> LibraryWallLook.CLEAR
                        LibraryWallLook.CLEAR -> LibraryWallLook.SOLID
                    },
                )
            },
            onTogglePosterTint = {
                settingsViewModel.set(POSTER_TINT_KEY, if (posterTint) "false" else "true")
            },
            onVolumePreview = {},
            onVolumeCommit = playerViewModel::setVolume,
            onToggleMute = {
                playerViewModel.setVolume(if (volume > 0f) 0f else 1f)
            },
            lightsOn = lightsOn,
            onToggleLights = {
                settingsViewModel.set(WALL_LIGHTS_KEY, if (lightsOn) "false" else "true")
            },
            helpRows = if (showWallLook) WALL_HELP_ROWS else PANEL_HELP_ROWS,
            bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + DOCK_BOTTOM,
        )
    }
}

/** 与 Lattice 页面读同一个键（`Lattice.tsx` 的 `lattice_poster_tint`，默认开）。 */
private const val POSTER_TINT_KEY = "lattice_poster_tint"

/** 墙面灯光（sonnet `LATTICE_LIGHTS_ON_KEY`，默认开）。 */
private const val WALL_LIGHTS_KEY = "lattice_lights_on"

/**
 * 面板底边到胶囊**底边**的距离。
 *
 * = 胶囊高 56 + 底留白 8 + 间距 24。前两项（64）只是「面板底边贴到胶囊顶边」，
 * 真机上因为胶囊的圆角与投影，视觉上会压住胶囊上半截，所以再抬 24dp 留出缝。
 * （sonnet `.lattice-tools-stack { bottom: 64px }` 是相对它自己那条更矮的胶囊算的。）
 */
private val DOCK_BOTTOM = 88.dp

/**
 * 「操作提示」的行：这一端是纯触屏，右边标签放的是手势而不是键位（sonnet 的 kbd）。
 * 只写本端真实有的交互 —— 墙的单指拖动 / 双指捏合在 `BravaisStage` 的手势里，
 * 点卡片展开 / 播放见 `BravaisStage` 的 onSelectItem。
 */
private val WALL_HELP_ROWS = listOf(
    WallToolsHelpRow("移动墙面", "单指拖动"),
    WallToolsHelpRow("缩放墙面", "双指捏合"),
    WallToolsHelpRow("展开 / 播放", "点按卡片"),
    WallToolsHelpRow("展开播放队列", "点按队列格"),
)

/** 没有墙的页面（网格主题）：只留胶囊与面板自己的操作。 */
private val PANEL_HELP_ROWS = listOf(
    WallToolsHelpRow("展开播放队列", "点按队列格"),
    WallToolsHelpRow("跳转播放位置", "拖动进度条"),
)

/** 圆形账户钮：登录后显示头像，未登录显示人形图标；与播放条同一套玻璃材质。 */
@Composable
private fun AccountOrb(
    avatarUrl: String?,
    signedIn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val avatar by produceState<Bitmap?>(initialValue = null, key1 = avatarUrl) {
        value = avatarUrl?.takeIf { it.isNotBlank() }?.let { RemoteCoverLoader.load(it, 128) }
    }
    val glass = if (colors.isDark) {
        FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_DARK)
    } else {
        FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_LIGHT)
    }
    Box(
        modifier = modifier
            .size(ORB_SIZE)
            .shadow(8.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(glass)
            .border(
                1.dp,
                if (signedIn) colors.accent.copy(alpha = 0.55f) else {
                    if (colors.isDark) FoliaPanelColors.edgeDark else FoliaPanelColors.edgeLight
                },
                CircleShape,
            )
            .foliaClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = avatar
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "账户",
                modifier = Modifier.size(ORB_SIZE).clip(CircleShape),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                imageVector = FoliaIcons.Person,
                contentDescription = "账户",
                tint = colors.primary.copy(alpha = 0.72f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private val ORB_SIZE = 40.dp
