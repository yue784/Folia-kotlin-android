package dev.folia.player.ui.player

import kotlin.math.roundToInt
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.lyrics.beatfx.SmartBeatSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.forMode
import dev.folia.domain.model.Track
import dev.folia.domain.playerpanel.CapsuleForm
import dev.folia.domain.playerpanel.CapsuleGeometry
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.capsule.PlayerCapsule
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.feature.playerpanel.PanelAccountTab
import dev.folia.player.ui.feature.playerpanel.PanelControlsTab
import dev.folia.player.ui.feature.playerpanel.PanelCoverTab
import dev.folia.player.ui.feature.playerpanel.PanelLocalTab
import dev.folia.player.ui.feature.playerpanel.PanelLyricsTab
import dev.folia.player.ui.feature.playerpanel.PanelMetrics
import dev.folia.player.ui.feature.playerpanel.PanelNaviTab
import dev.folia.player.ui.feature.playerpanel.PanelPlaceholderTab
import dev.folia.player.ui.feature.playerpanel.PanelQueueTab
import dev.folia.player.ui.account.AccountViewModel
import dev.folia.player.ui.feature.playerpanel.AudioConsoleSheet
import dev.folia.player.ui.feature.playerpanel.PanelTab
import dev.folia.player.ui.screen.command.LocalPanelSurface
import dev.folia.player.ui.screen.command.PanelAction
import dev.folia.player.ui.feature.playerpanel.ScratchpadSheet
import dev.folia.player.ui.feature.playerpanel.UnifiedPanel
import dev.folia.player.ui.insets.safePadding
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.player.monet.MonetBackdrop
import dev.folia.player.ui.player.monet.rememberCustomBackground
import dev.folia.player.ui.player.lyric.LyricStage
import dev.folia.player.ui.player.lyric.NextSong
import dev.folia.player.ui.player.monet.MonetLyricsViewModel
import dev.folia.player.ui.player.monet.rememberMonetCover
import dev.folia.domain.model.PlaybackStatus
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.resolveTheme
import kotlinx.coroutines.delay
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 全屏播放页（契约 17 号 §0 骨架）：`Box { 视觉层; Chrome; 面板; 胶囊 }`。
 *
 * 视觉层（歌词 / 背景）按约定后置，这里是纯色占位；Chrome 与面板、胶囊互不依赖，
 * 三者都只经 [PlayerViewModel] 单向取数。
 */
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    onOpenCommands: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onBack: () -> Unit = {},
    /** 「歌曲墙」槽位：队列拼贴页。 */
    onOpenWall: () -> Unit = {},
    /** 外部（命令面板 `playback-equalizer`）要求打开调音台的一次性请求。 */
    openConsole: Boolean = false,
    /** 请求已消费：把外部的置位回填掉，避免下次进播放页又弹一次。 */
    onConsoleOpened: () -> Unit = {},
    accountViewModel: AccountViewModel = hiltViewModel(),
    /** 亮暗与主题名：控制页签的「主题」那两行（与设置页同一实例）。 */
    themeViewModel: ThemeViewModel = hiltViewModel(),
    /** HUD 投影：横屏 + 最亮 + 镜像的唯一状态源（Activity 作用域，与 MainActivity 共用）。 */
    hudViewModel: HudProjectionViewModel = hiltViewModel(),
) {
    // 播放快照里的 positionMs 每 50ms 变一次（交叉淡化时 16ms）。整页直接读取整个快照会让
    // PlayerScreen（含歌词层、面板、控件）每秒重组 20–60 次，帧预算被整棵子树吃掉。
    // 这里把快照只读成「结构字段」：进度清零后的副本在结构不变时与原值相等，derivedStateOf
    // 不会通知重组；进度另外以 State 交给进度条/歌词层，只在各自作用域读取。
    val snapshotState = viewModel.snapshot.collectAsStateWithLifecycle()
    val snapshot by remember {
        derivedStateOf {
            val live = snapshotState.value
            if (live.positionMs == 0L && live.bufferedPositionMs == 0L) {
                live
            } else {
                live.copy(positionMs = 0L, bufferedPositionMs = 0L)
            }
        }
    }
    // 进度条 / 胶囊需要连续位置：只创建 State 对象，不在播放页组合阶段读值。
    val playerPositionState = remember {
        derivedStateOf { snapshotState.value.positionMs }
    }
    // 歌词层的快照兜底位置：有统一音频时钟时播放中位置由它驱动，不需要 20Hz 重组歌词层；
    // 只在暂停（含暂停中拖动进度）时跟随快照位置，避免播放中每次快照都触发歌词层重组。
    val lyricFallbackPosition by remember {
        derivedStateOf {
            val live = snapshotState.value
            if (live.status == PlaybackStatus.PLAYING) 0L else live.positionMs
        }
    }
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val volume by viewModel.volume.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val scratchpadNotes by viewModel.scratchpadNotes.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val sleepDeadline by viewModel.sleepDeadline.collectAsStateWithLifecycle()
    val hanabiBeats by viewModel.hanabiBeats.collectAsStateWithLifecycle()
    val temperaDrumHits by viewModel.temperaDrumHits.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    // 智能动感：实时频谱。默认开；关闭后连采样都不做（音频线程零额外开销）。
    // 不在这里 collect：50 fps 的帧会把整页一起重组，交给 LiveBeatVisualizer 自己订阅。
    val beatVisualizerOn = settings["beat_visualizer"] != "false"
    // 只在播放页可见时采样：离开页面立刻停，后台不再跑 FFT。
    DisposableEffect(beatVisualizerOn) {
        viewModel.setBeatVisualizerActive(beatVisualizerOn)
        onDispose { viewModel.setBeatVisualizerActive(false) }
    }
    val accountState by accountViewModel.state.collectAsStateWithLifecycle()
    val themeMode by themeViewModel.mode.collectAsStateWithLifecycle()
    val overrideDualTheme by themeViewModel.overrideDualTheme.collectAsStateWithLifecycle()
    val activeSource by themeViewModel.activeSource.collectAsStateWithLifecycle()
    val customTheme by themeViewModel.customTheme.collectAsStateWithLifecycle()
    val hudActive by hudViewModel.active.collectAsStateWithLifecycle()
    val hudRemaining by hudViewModel.remaining.collectAsStateWithLifecycle()
    // 调音台是 Sheet（契约 06 §4），不是页签；速记簿同理（附决策 3）。
    var consoleOpen by rememberSaveable { mutableStateOf(false) }
    var scratchpadOpen by rememberSaveable { mutableStateOf(false) }
    // 命令面板打开调音台：请求为真时开一次，然后立刻消费。
    LaunchedEffect(openConsole) {
        if (openConsole) {
            consoleOpen = true
            onConsoleOpened()
        }
    }

    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var tabName by rememberSaveable { mutableStateOf(PanelTab.COVER.name) }
    var formName by rememberSaveable { mutableStateOf(CapsuleForm.REST.name) }
    var bottomOffset by rememberSaveable { mutableStateOf(0f) }
    // 控制槽定制（契约 20 号 §4.1）：长按槽位打开原地更换浮层。
    var pickerSide by remember { mutableStateOf<PlayerControlSlotSide?>(null) }
    val primaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_PRIMARY],
        PlayerControlSlotAction.DEFAULT_PRIMARY,
    )
    val secondaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_SECONDARY],
        PlayerControlSlotAction.DEFAULT_SECONDARY,
    )
    val hideProgress = settings["hide_player_progress_bar"] == "true"
    val hidePanelButton = settings["hide_player_right_panel_button"] == "true"
    val alwaysShowSwitch = settings["always_show_track_switch_buttons"] == "true"
    val showPanelClose = settings["show_open_panel_close_button"] != "false"
    // 便签把手（设置 `scratchpad_show_handle` / `_style` / `_position`）：贴在播放页左缘，点开便签页签。
    val showScratchpadHandle = settings["scratchpad_show_handle"] != "false"
    val scratchpadStyle = settings["scratchpad_handle_style"] ?: "strip"
    val scratchpadPosition = (settings["scratchpad_handle_position"]?.toFloatOrNull() ?: 0.5f).coerceIn(0f, 1f)
    // `auto_hide_player_chrome`：播放中 3s 后收起顶部 Chrome，点空白再唤出。
    val autoHideChrome = settings["auto_hide_player_chrome"] == "true"
    val alwaysShowBack = settings["always_show_player_back_button"] == "true"
    var chromeVisible by remember { mutableStateOf(true) }
    LaunchedEffect(autoHideChrome, panelOpen, snapshot.status) {
        if (autoHideChrome && !panelOpen) {
            chromeVisible = true
            delay(3000)
            chromeVisible = false
        } else {
            chromeVisible = true
        }
    }

    // 换槽位：选到另一个槽位正在用的动作时，两个槽位互换（与 sonnet 一致）。
    fun assignSlot(side: PlayerControlSlotSide, action: PlayerControlSlotAction) {
        val current = if (side == PlayerControlSlotSide.PRIMARY) primaryAction else secondaryAction
        if (action == current) return
        if (side == PlayerControlSlotSide.PRIMARY) {
            if (action == secondaryAction) {
                settingsViewModel.set(PlayerControlSlotAction.KEY_SECONDARY, primaryAction.key)
            }
            settingsViewModel.set(PlayerControlSlotAction.KEY_PRIMARY, action.key)
        } else {
            if (action == primaryAction) {
                settingsViewModel.set(PlayerControlSlotAction.KEY_PRIMARY, secondaryAction.key)
            }
            settingsViewModel.set(PlayerControlSlotAction.KEY_SECONDARY, action.key)
        }
    }

    /** 动作 → 胶囊槽位的按钮描述（可用性按当前播放状态判定）。 */
    fun slotUi(action: PlayerControlSlotAction): ControlSlotUi {
        fun openTab(tab: PanelTab) {
            tabName = tab.name
            panelOpen = true
        }
        val (enabled, active, onClick) = when (action) {
            PlayerControlSlotAction.LOOP -> Triple(
                true,
                snapshot.repeatMode != RepeatMode.OFF,
                { viewModel.cycleRepeatMode() },
            )
            PlayerControlSlotAction.PREV -> Triple(snapshot.hasPrevious, false, { viewModel.previous() })
            PlayerControlSlotAction.NEXT -> Triple(snapshot.hasNext, false, { viewModel.next() })
            PlayerControlSlotAction.SHUFFLE -> Triple(true, false, { viewModel.shuffle() })
            PlayerControlSlotAction.VOLUME -> Triple(true, false, { openTab(PanelTab.CONTROLS) })
            PlayerControlSlotAction.QUEUE -> Triple(true, false, { openTab(PanelTab.QUEUE) })
            PlayerControlSlotAction.SONG_WALL -> Triple(true, false, onOpenWall)
            // 喜爱：本地曲目写本地收藏，能写收藏的平台（飞牛）写回 NAS；
            // 其余在线平台没有写接口，这里压暗——点了亮一下、重启就灭才是更糟的体验。
            PlayerControlSlotAction.LIKE -> Triple(
                viewModel.canLike(snapshot.currentTrack),
                snapshot.currentTrack?.id?.let { favoriteIds.contains(it) } == true,
                {
                    val id = snapshot.currentTrack?.id
                    if (id != null) viewModel.toggleFavorite(id)
                },
            )
            // 睡眠定时：打开「控制」页签的睡眠行（15 / 30 / 60 分与关闭），不在胶囊里直接起表。
            PlayerControlSlotAction.SLEEP_TIMER -> Triple(true, false, { openTab(PanelTab.CONTROLS) })
            // 定位当前曲：打开「播放列表」页签，队列里会高亮当前曲。
            PlayerControlSlotAction.LOCATE -> Triple(true, false, { openTab(PanelTab.QUEUE) })
            // 歌词时间轴：歌词层按范围后置，仍无底层能力——保持压暗，等歌词层落地再接。
            PlayerControlSlotAction.LYRICS_TIMELINE -> Triple(false, false, {})
        }
        val liked = action == PlayerControlSlotAction.LIKE &&
            snapshot.currentTrack?.id?.let { favoriteIds.contains(it) } == true
        return ControlSlotUi(
            action = action,
            icon = controlSlotIcon(action, snapshot.repeatMode, liked = liked),
            active = active,
            enabled = enabled,
            onClick = onClick,
        )
    }

    val track = snapshot.currentTrack
    // 莫奈歌词轨：复用既有本地/在线歌词数据源，加载带逐字时间轴的 ParsedLyrics。
    val monetLyricsViewModel: MonetLyricsViewModel = hiltViewModel()
    val monetLyricsState by monetLyricsViewModel.state.collectAsStateWithLifecycle()
    // 歌词与 seed 必须取自同一首：切歌解析期间保留上一首的 Ready，避免 stage 拿到
    // 旧歌词 + 新 songKey 重编译，或直接拿到 null 让整段画面消失。
    val monetLyricsReady = monetLyricsState as? MonetLyricsViewModel.State.Ready
    LaunchedEffect(track?.id) { monetLyricsViewModel.load(track) }
    // 实时频谱只拿 State 对象、不在组合阶段读值：背景 / 封面卡 / 歌词各自在绘制或图层阶段读，
    // 这样 50fps 的频谱不会把整个播放页重组一遍。
    val realtimeFrames = viewModel.realtimeFrame.collectAsState()
    // 条件页签（契约 06 §2.1）：本地曲目给「文件夹」，Navidrome 已登录给「在线」。
    val isLocalTrack = track != null && !track.uri.startsWith("http")
    val tabs = remember(accountState.navidrome.signedIn, isLocalTrack) {
        PanelTab.visible(
            navidromeSignedIn = accountState.navidrome.signedIn,
            localTrack = isLocalTrack,
        )
    }
    // 页签可能因为条件变化消失（例如登出后 navi 不在列表里）：回落到第一页而不是留空。
    val selectedTab = tabs.firstOrNull { it.name == tabName } ?: tabs.first()

    // 面板作用域：命令面板据此给出「打开 / 收起面板、切到某一页、开调音台、开速记簿」。
    // 页签命令只按当前可见的 [tabs] 发布——登出后不会留下「切到在线页」这种死条目。
    val panelScope = LocalPanelSurface.current
    val panelToken = remember { Any() }
    DisposableEffect(panelScope, panelToken) {
        onDispose { panelScope?.detach(panelToken) }
    }
    LaunchedEffect(panelScope, panelToken, panelOpen, tabs, selectedTab) {
        panelScope?.attach(
            token = panelToken,
            title = "播放页面板",
            detail = selectedTab.label,
            available = buildSet {
                add(if (panelOpen) PanelAction.CLOSE else PanelAction.OPEN)
                tabs.forEach { tab -> panelActionOf(tab)?.let { add(it) } }
                add(PanelAction.OPEN_CONSOLE)
                add(PanelAction.OPEN_SCRATCHPAD)
            },
            currentKey = if (panelOpen) "visible" else "",
            handler = { action ->
                when (action) {
                    PanelAction.OPEN -> panelOpen = true
                    PanelAction.CLOSE -> panelOpen = false
                    PanelAction.TAB_COVER -> { tabName = PanelTab.COVER.name; panelOpen = true }
                    PanelAction.TAB_LOCAL -> { tabName = PanelTab.LOCAL.name; panelOpen = true }
                    PanelAction.TAB_NAVI -> { tabName = PanelTab.NAVI.name; panelOpen = true }
                    PanelAction.TAB_CONTROLS -> { tabName = PanelTab.CONTROLS.name; panelOpen = true }
                    PanelAction.TAB_QUEUE -> { tabName = PanelTab.QUEUE.name; panelOpen = true }
                    PanelAction.TAB_ACCOUNT -> { tabName = PanelTab.ACCOUNT.name; panelOpen = true }
                    PanelAction.OPEN_CONSOLE -> consoleOpen = true
                    PanelAction.OPEN_SCRATCHPAD -> scratchpadOpen = true
                }
            },
        )
    }

    val form = runCatching { CapsuleForm.valueOf(formName) }.getOrDefault(CapsuleForm.REST)

    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp.toFloat()
    val heightDp = configuration.screenHeightDp.toFloat()
    val docked = PanelGeometry.isDock(widthDp)
    val isLandscape = widthDp > heightDp
    val layout = remember(widthDp, heightDp, docked) {
        PanelGeometry.resolve(widthDp, heightDp, hasHandle = true, docked = docked)
    }
    val maxPanelHeight = PanelGeometry.maxHeight(heightDp, layout).dp

    // 生效主题：与 FoliaThemeRoot 同一数据源——主题乐园保存的自定义/AI 双主题按明暗选
    // light/dark 派生，没有才回落内置主题。词色、图标、字体、动效强度、主题名都从这里取，
    // 保证「换主题 = 全换」，而不是只换 FoliaColors 那几个基础色。
    val baseTheme = resolveTheme(themeMode)
    val activeTheme = overrideDualTheme?.forMode(isDark = baseTheme.isDark, id = activeSource.name.lowercase())
        ?: baseTheme
    val isDaylight = !activeTheme.isDark
    // 主题来源直接读仓库的真实生效态；AI 没有主题时由 UI 的 optionEnabled 置灰，不画假控件。
    val themeSource = activeSource
    val transparentBackground = settings["transparent_player_background"] == "true"
    // 莫奈视觉参数：歌词页签写、这里读，键与解析规则集中在 MonetVisuals.fromSettings。
    val monetVisuals = remember(settings) { MonetVisuals.fromSettings(settings) }
    // 智能动感：全局模式 + 逐效果设置（旧版全局开关在新键缺席时自动折叠）。
    val smartBeat = remember(settings) { SmartBeatSettings.fromSettings(settings) }
    // 歌词样式：莫奈 / 流光 / 静止 / 倾诉。样式自己的调参在 LyricStyleSettings。
    val lyricStyle = remember(settings) { LyricVisualStyle.fromKey(settings[LyricStyleKeys.STYLE]) }

    // 雾笺与花火的版面要几十到几百毫秒：下一首的歌词先解析好，程序 / 版面再提前烤好，
    // 混合过渡切过去时就不用先空一屏等排版。绘光的程序编译便宜，但歌词同样要提前到。
    val nextTrack = remember(queue, track) {
        val i = if (track == null) -1 else queue.indexOfFirst { it.id == track.id }
        if (i >= 0 && i + 1 < queue.size) queue[i + 1] else null
    }
    val prefetchedLyrics by monetLyricsViewModel.prefetched.collectAsStateWithLifecycle()
    // 所有样式都预取下一首：解析成本远低于切歌时现取，且不会占主线程。
    LaunchedEffect(nextTrack?.id) {
        nextTrack?.let { monetLyricsViewModel.prefetch(it) }
    }
    val nextSong = remember(nextTrack, prefetchedLyrics) {
        val nt = nextTrack
        val ly = nt?.let { prefetchedLyrics[it.id] }
        if (nt != null && ly != null) {
            NextSong(nt.id, ly, nt.title, nt.artist, nt.album, nt.durationMs)
        } else {
            null
        }
    }
    val lyricStyleSettings = remember(settings) { LyricStyleSettings.fromSettings(settings) }

    // 控制页静音：静音前记住原音量，取消静音时还原（sonnet `toggleMute` 同语义）。
    var preMuteVolume by rememberSaveable { mutableStateOf(0.6f) }
    val muted = volume <= 0.001f

    val reducedMotion = settings["reduce_motion_ui_micro_motion"].asBool() ||
        settings["reduce_motion_follow_system"].asBool()

    // 胶囊纵向偏移：读到持久化值后恢复一次（之后由用户拖拽驱动）。
    LaunchedEffect(settings["player_bottom_bar_offset"]) {
        val saved = settings["player_bottom_bar_offset"]?.toFloatOrNull()
        if (saved != null && bottomOffset == 0f) bottomOffset = saved
    }

    // 「播放页背景透明」要连窗口底色一起让开：只把 Surface 设透明，下面仍是 windowBackground 的深色。
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val windowBackground = FoliaTheme.colors.background
    DisposableEffect(transparentBackground, windowBackground, activity) {
        val window = activity?.window
        if (transparentBackground) {
            window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        } else {
            window?.setBackgroundDrawable(ColorDrawable(windowBackground.toArgb()))
        }
        onDispose {
            // 离开播放页必须还原，否则首页 / 设置页会透出桌面。
            window?.setBackgroundDrawable(ColorDrawable(windowBackground.toArgb()))
        }
    }

    // 透明背景：Surface 让开 + 窗口底色让开（下方 DisposableEffect），透出桌面/壁纸。
    val surfaceColor = if (transparentBackground) Color.Transparent else FoliaTheme.colors.background
    Surface(modifier = Modifier.fillMaxSize(), color = surfaceColor) {
        // HUD 投影：整屏左右镜像（画面经挡风玻璃反射回来才是正的，sonnet 同语义）。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = if (hudActive) -1f else 1f },
        ) {
            // z-0 视觉层（契约 17 号 §0）：莫奈背景 + 律动条，都在 Chrome 与面板之下。
            val monetCover = rememberMonetCover(track, viewModel::loadCover)
            Box(modifier = Modifier.fillMaxSize()) {
                // 莫奈背景：透明背景开关打开时让开窗口，交给桌面壁纸。
                // 「静止」与「调谐」在上游不挂背景渲染器（`background: false`），这里同样不画。
                if (!transparentBackground && lyricStyle != LyricVisualStyle.STILL &&
                    lyricStyle != LyricVisualStyle.TUNE
                ) {
                    // 自定义背景图（设置里挑的相册图）；未设置时为 null，回落到封面。
                    val customBackground = rememberCustomBackground(monetVisuals.customBackgroundUri)
                    // 商籁在上游叠在共享背景上（默认为整幅封面取色背景），不是莫奈默认的
                    // 「左半图右渐变」。这里只给商籁切换背景布局，其余样式保持用户设置。
                    val stageVisuals = if (lyricStyle == LyricVisualStyle.SONNET ||
                        lyricStyle == LyricVisualStyle.TEMPERA
                    ) {
                        monetVisuals.copy(backgroundLayout = MonetBackgroundLayout.FULL_OVERLAY)
                    } else {
                        monetVisuals
                    }
                    MonetBackdrop(
                        cover = monetCover,
                        customImage = customBackground,
                        visuals = stageVisuals,
                        frames = realtimeFrames,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // 歌词层：按设置分发到莫奈 / 流光 / 静止 / 倾诉，叠加在背景之上、控件之下。
                LyricStage(
                    lyrics = monetLyricsReady?.lyrics,
                    positionMs = lyricFallbackPosition,
                    playing = snapshot.status == PlaybackStatus.PLAYING,
                    audioClock = viewModel.lyricClock,
                    style = lyricStyle,
                    visuals = monetVisuals,
                    styleSettings = lyricStyleSettings,
                    intensity = activeTheme.animationIntensity,
                    title = track?.title.orEmpty(),
                    artist = track?.artist.orEmpty(),
                    album = track?.album.orEmpty(),
                    colors = FoliaTheme.colors,
                    wordColors = activeTheme.wordColors,
                    onSeek = { viewModel.seekTo(it) },
                    songKey = monetLyricsReady?.trackId ?: track?.id.orEmpty(),
                    nextSong = nextSong,
                    beatsMs = hanabiBeats.beatsMs,
                    downbeatsMs = hanabiBeats.downbeatsMs,
                    durationMs = track?.durationMs ?: 0L,
                    realtime = realtimeFrames,
                    coverUrl = track?.coverUrl,
                    albumId = track?.albumId ?: -1L,
                    loadCover = viewModel::loadCover,
                    drumHits = temperaDrumHits,
                    fontWeight = activeTheme.fontWeight,
                    lyricsIcons = activeTheme.lyricsIcons,
                    transparentBackground = transparentBackground,
                    themeName = activeTheme.name,
                    themeDescription = activeTheme.description,
                    fontStyle = activeTheme.fontStyle,
                    coverImage = monetCover,
                    onPortraitOffsetChange = { value ->
                        settingsViewModel.set(
                            dev.folia.domain.model.MonetKeys.PORTRAIT_OFFSET_X,
                            value.roundToInt().toString(),
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
                    smartBeat = smartBeat,
                )
            }

            // 点空白关闭面板（在 Chrome 之下、面板之上）
            if (panelOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .foliaTap {
                            panelOpen = false
                        },
                )
            }

            // 自动隐藏时，点画面空白处唤出 / 收起 Chrome（胶囊与面板各自消费自己的点击）。
            if (autoHideChrome && !panelOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(autoHideChrome) {
                            detectTapGestures {
                                chromeVisible = !chromeVisible
                            }
                        },
                )
            }
            if (chromeVisible || !autoHideChrome) {
                PlayerChrome(onBack = onBack, onOpenCommands = onOpenCommands)
            } else if (alwaysShowBack) {
                // 控件已自动隐藏，但用户要求返回键常驻：只留左上角一枚。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safePadding(top = true)
                        .padding(top = 6.dp)
                        .padding(horizontal = FoliaSpacing.sm, vertical = FoliaSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FoliaIconButton(
                        icon = FoliaIcons.ArrowBack,
                        contentDescription = "返回",
                        onClick = onBack,
                    )
                }
            }

            UnifiedPanel(
                visible = panelOpen,
                layout = layout,
                maxHeight = maxPanelHeight,
                tabs = tabs,
                selected = selectedTab,
                onSelect = { tabName = it.name },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .safePadding(right = true, bottom = true)
                    .padding(
                        end = FoliaSpacing.lg,
                        bottom = PanelMetrics.bottomInset(layout) + FoliaSpacing.sm,
                    ),
                header = {
                    PanelSongHeader(
                        track = track,
                        loadCover = viewModel::loadCover,
                        onOpenConsole = { consoleOpen = true },
                        showClose = showPanelClose,
                        onClose = { panelOpen = false },
                        liked = track?.id?.let { favoriteIds.contains(it) } == true,
                        onToggleLike = { track?.id?.let(viewModel::toggleFavorite) },
                    )
                },
                content = { tab ->
                    when (tab) {
                        PanelTab.COVER -> PanelCoverTab(
                            track = track,
                            loadCover = viewModel::loadCover,
                        )

                        PanelTab.CONTROLS -> PanelControlsTab(
                            volume = volume,
                            onVolume = viewModel::setVolume,
                            muted = muted,
                            onToggleMute = {
                                if (volume <= 0.001f) {
                                    viewModel.setVolume(preMuteVolume.coerceAtLeast(0.05f))
                                } else {
                                    preMuteVolume = volume
                                    viewModel.setVolume(0f)
                                }
                            },
                            repeatMode = snapshot.repeatMode,
                            onRepeatMode = viewModel::setRepeatMode,
                            onShuffle = viewModel::shuffle,
                            onOpenAppearance = onOpenSettings,
                            onOpenConsole = { consoleOpen = true },
                            sleepDeadline = sleepDeadline,
                            onStartSleep = viewModel::startSleepTimer,
                            onCancelSleep = viewModel::cancelSleepTimer,
                            themeSource = themeSource,
                            hasCustomTheme = customTheme != null,
                            onSelectThemeSource = { source -> themeViewModel.selectSource(source) },
                            onOpenThemeEditor = onOpenSettings,
                            themeName = activeTheme.name,
                            isDaylight = isDaylight,
                            onSelectDaylight = { daylight ->
                                themeViewModel.setMode(if (daylight) ThemeMode.LIGHT else ThemeMode.DARK)
                            },
                            hudActive = hudActive,
                            hudRemaining = hudRemaining,
                            onToggleHud = hudViewModel::toggle,
                            transparentBackground = transparentBackground,
                            onToggleTransparentBackground = { on ->
                                settingsViewModel.set("transparent_player_background", on.toString())
                            },
                        )

                        PanelTab.QUEUE -> PanelQueueTab(
                            queue = queue,
                            currentIndex = snapshot.queueIndex,
                            noteIds = scratchpadNotes.keys,
                            loadCover = viewModel::loadCover,
                            onPlayAt = { index -> viewModel.playQueue(queue, index) },
                            onMoveToNext = viewModel::moveToNext,
                            onMoveToEnd = viewModel::moveToEnd,
                            onRemoveAt = viewModel::removeAt,
                            onShuffle = viewModel::shuffle,
                            onClear = viewModel::clearQueue,
                            onOpenWall = onOpenWall,
                            onOpenScratchpad = { scratchpadOpen = true },
                        )

                        PanelTab.ACCOUNT -> PanelAccountTab(snapshot = snapshot)

                        PanelTab.LOCAL -> PanelLocalTab(
                            track = track,
                            trackCount = tracks.size,
                            scanning = scanning,
                            onRefresh = viewModel::refreshLibrary,
                        )

                        PanelTab.NAVI -> PanelNaviTab(onSearchOnline = onOpenSearch)

                        // 歌词与 AI 导演两个条件页签在本端恒不可见（PanelTab.visible），
                        // 分支保留只是为了让 when 穷尽：真接上内容时不用再改结构。
                        PanelTab.ONLINE_LYRICS -> PanelLyricsTab(
                            visuals = monetVisuals,
                            style = lyricStyle,
                            styleSettings = lyricStyleSettings,
                            onSetting = { key, value -> settingsViewModel.set(key, value) },
                            smartBeat = smartBeat,
                        )

                        PanelTab.AI_DIRECTOR -> PanelPlaceholderTab(
                            title = tab.label,
                            gap = "无 AI 服务",
                        )
                    }
                },
            )

            // 面板外圆形开关（契约 06 §5 / 附决策 4）：贴右缘、在胶囊上方。
            // 点一下开关面板，长按进命令面板——两个动作都不用先打开面板。
            if (!hidePanelButton) {
                PlayerPanelToggle(
                    open = panelOpen,
                    onToggle = { panelOpen = !panelOpen },
                    onLongPress = onOpenCommands,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .safePadding(right = true, bottom = true)
                        .padding(
                            end = FoliaSpacing.lg,
                            // 贴在胶囊上沿：胶囊展开 / 快控时也跟得上（与槽位浮层同一算法）。
                            bottom = CapsuleGeometry.contentHeight(
                                form,
                                CapsuleGeometry.expandedHeight(30f, 22f),
                            ).dp + 12.dp + bottomOffset.dp,
                        ),
                )
            }

            if (consoleOpen) {
                AudioConsoleSheet(
                    snapshot = snapshot,
                    onDismiss = { consoleOpen = false },
                )
            }

            if (scratchpadOpen) {
                ScratchpadSheet(
                    track = track,
                    tracks = tracks,
                    notes = scratchpadNotes,
                    noteFlow = viewModel::noteFlow,
                    onSave = viewModel::saveNote,
                    onDismiss = { scratchpadOpen = false },
                )
            }

            if (showScratchpadHandle && !panelOpen && track != null) {
                ScratchpadHandle(
                    style = scratchpadStyle,
                    position = scratchpadPosition,
                    onClick = { scratchpadOpen = true },
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }

            PlayerCapsule(
                form = form,
                track = track,
                snapshot = snapshot,
                positionState = playerPositionState,
                loadCover = viewModel::loadCover,
                onTapForm = {
                    formName = if (form == CapsuleForm.REST) {
                        CapsuleForm.EXPANDED.name
                    } else {
                        CapsuleForm.REST.name
                    }
                },
                onPlayPause = viewModel::togglePlayback,
                onNext = viewModel::next,
                onPrevious = viewModel::previous,
                onSeek = viewModel::seekTo,
                onCycleRepeat = viewModel::cycleRepeatMode,
                onShuffle = viewModel::shuffle,
                onOpenPanel = { panelOpen = true },
                // 快捷行最右：命令面板（sonnet `open-command-palette`）。与右上角那颗是同一个动作，
                // 但一颗在顶栏、一颗在指尖，不是重复入口——顶栏会随控件自动隐藏。
                onOpenCommands = onOpenCommands,
                reducedMotion = reducedMotion,
                initialOffsetDp = bottomOffset,
                onOffsetSettled = { value ->
                    bottomOffset = value
                    settingsViewModel.set("player_bottom_bar_offset", value.toString())
                },
                primarySlot = slotUi(primaryAction),
                secondarySlot = slotUi(secondaryAction),
                onSlotLongPress = { pickerSide = it },
                hideProgress = hideProgress,
                // 右侧面板开关已经独立成面板外的圆钮（契约 06 §5），胶囊里不再画第二颗。
                hidePanelButton = true,
                alwaysShowSwitchButtons = alwaysShowSwitch,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .safePadding(bottom = true)
                    .widthIn(
                        max = if (docked) {
                            CapsuleGeometry.dockCapsuleWidth(widthDp).dp
                        } else {
                            560.dp
                        },
                    )
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (docked) {
                            CapsuleGeometry.dockEdgePad(widthDp).dp
                        } else {
                            FoliaSpacing.lg
                        },
                        vertical = FoliaSpacing.sm,
                    ),
            )

            // 槽位更换浮层：停在胶囊上方，高度按当前形态算，再叠上用户拖出来的偏移。
            pickerSide?.let { side ->
                val capsuleHeight = CapsuleGeometry.contentHeight(
                    form,
                    CapsuleGeometry.expandedHeight(30f, 22f),
                )
                PlayerControlSlotPicker(
                    side = side,
                    current = if (side == PlayerControlSlotSide.PRIMARY) primaryAction else secondaryAction,
                    other = if (side == PlayerControlSlotSide.PRIMARY) secondaryAction else primaryAction,
                    repeatMode = snapshot.repeatMode,
                    bottomPadding = capsuleHeight.dp + 20.dp + bottomOffset.dp,
                    onSelect = { action ->
                        assignSlot(side, action)
                        pickerSide = null
                    },
                    onOpenSettings = {
                        pickerSide = null
                        onOpenSettings()
                    },
                    onDismiss = { pickerSide = null },
                )
            }
        }
    }
}

/** 顶部 Chrome（返回 / 命令面板），独立于视觉层（契约 17 号 §0 硬规则 3）。调音入口在面板头部。 */
@Composable
private fun PlayerChrome(onBack: () -> Unit, onOpenCommands: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 契约 22 号 §3.3：播放页左上返回键 margin-top = top + 6px。
            .safePadding(top = true)
            .padding(top = 6.dp)
            .padding(horizontal = FoliaSpacing.sm, vertical = FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaIconButton(
            icon = FoliaIcons.ArrowBack,
            contentDescription = "返回",
            onClick = onBack,
        )
        Text(
            text = "正在播放",
            color = FoliaTheme.colors.primary,
            fontSize = FoliaType.headline,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = FoliaSpacing.sm),
        )
        FoliaIconButton(
            icon = FoliaIcons.Bolt,
            contentDescription = "命令面板",
            onClick = onOpenCommands,
        )
    }
}

/** 面板顶部歌曲行（`FOLDED_PX` 行高 40dp）。 */
@Composable
private fun PanelSongHeader(
    track: Track?,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onOpenConsole: () -> Unit,
    showClose: Boolean,
    onClose: () -> Unit,
    /** 当前曲是否已收藏（sonnet `SongActions` 的心形键）。 */
    liked: Boolean = false,
    onToggleLike: () -> Unit = {},
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaCover(
            key = if (!track?.coverUrl.isNullOrBlank()) track?.coverUrl else track?.albumId,
            load = {
                val current = track
                val coverUrl = current?.coverUrl
                when {
                    current == null -> null
                    // 在线歌的 albumId 是合成值，MediaStore 查不到：优先走远端封面。
                    !coverUrl.isNullOrBlank() -> RemoteCoverLoader.load(coverUrl, 80)
                    else -> loadCover(current.albumId, 80)
                }
            },
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(FoliaRadius.md)),
            contentDescription = track?.title,
            placeholder = sampleCoverFor(track?.albumId),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track?.title ?: "未在播放",
                color = colors.primary,
                fontSize = FoliaType.row,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track?.displaySubtitle ?: "—",
                color = colors.textSecondary,
                fontSize = FoliaType.hint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 收藏（sonnet `SongActions` 的心形键）：PlayerViewModel 有真实收藏存储，不再是假按钮。
        FoliaIconButton(
            icon = if (liked) FoliaIcons.Favorite else FoliaIcons.FavoriteBorder,
            contentDescription = if (liked) "取消收藏" else "收藏",
            onClick = onToggleLike,
            size = 28.dp,
            iconSize = 16.dp,
            tint = if (liked) colors.accent else colors.textSecondary,
        )
        // 调音的唯一常驻入口放在面板头部：播放页右上角那枚已按需求撤掉，
        // 但调音不是"面板里的一个页签"，它是整页，所以入口要独立于页签存在。
        FoliaIconButton(
            icon = FoliaIcons.Tune,
            contentDescription = "调音",
            onClick = onOpenConsole,
            size = 28.dp,
            iconSize = 16.dp,
            tint = colors.textSecondary,
        )
        if (showClose) {
            FoliaIconButton(
                icon = FoliaIcons.Close,
                contentDescription = "关闭面板",
                onClick = onClose,
                size = 28.dp,
                iconSize = 16.dp,
                tint = colors.textSecondary,
            )
        }
    }
}

private fun String?.asBool(): Boolean = this == "true"

/**
 * 面板外圆形开关（契约 06 §5 / 附决策 4）。
 *
 * sonnet 的 `PanelHandle` 是贴在右缘、与控制条同基线的圆钮：点击开合面板，
 * 另一个入口进命令面板。kt 原来只有面板内底部的一条横把手，收起后没有任何东西
 * 指向"面板还在那里"，所以收到面板外。
 */
@Composable
private fun PlayerPanelToggle(
    open: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (open) colors.accent else colors.window.copy(alpha = 0.86f))
            .border(1.dp, if (open) colors.accent else colors.line2, CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onToggle() },
                    onLongPress = { onLongPress() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = FoliaIcons.Tune,
            contentDescription = if (open) "收起面板" else "打开面板（长按命令）",
            tint = if (open) colors.onAccent else colors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}


/**
 * 便签把手：贴在播放页左缘的一小截「纸边」。
 *
 * 三档样式（设置 `scratchpad_handle_style`）：strip 短条 / line 竖线 / dot 圆点 / shapes 菱形。
 * 纵向位置由 `scratchpad_handle_position`（0..1）映射到画面中部 ±120dp——贴边的把手不该跑到
 * 系统栏或胶囊底下去。
 */
@Composable
private fun ScratchpadHandle(
    style: String,
    position: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val offsetY = ((position - 0.5f) * 240f).dp
    Box(
        modifier
            .offset(y = offsetY)
            .size(width = 24.dp, height = 48.dp)
            .foliaClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when (style) {
            "line" -> Box(
                Modifier
                    .size(width = 2.dp, height = 40.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(colors.primary.copy(alpha = 0.34f)),
            )
            "dot" -> Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = 0.72f)),
            )
            "shapes" -> Box(
                Modifier
                    .size(9.dp)
                    .graphicsLayer { rotationZ = 45f }
                    .background(colors.accent.copy(alpha = 0.72f), RoundedCornerShape(2.dp)),
            )
            else -> Box(
                Modifier
                    .size(width = 26.dp, height = 4.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.primary.copy(alpha = 0.34f)),
            )
        }
    }
}

/** 从任意 Context 往上找到宿主 Activity（窗口底色 / 亮度 / 方向都要它）。 */
private fun Context.findActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** 页签 → 面板动作（歌词 / AI 导演不在本端，返回 null 即不进命令面板）。 */
private fun panelActionOf(tab: PanelTab): PanelAction? = when (tab) {
    PanelTab.COVER -> PanelAction.TAB_COVER
    PanelTab.LOCAL -> PanelAction.TAB_LOCAL
    PanelTab.NAVI -> PanelAction.TAB_NAVI
    PanelTab.CONTROLS -> PanelAction.TAB_CONTROLS
    PanelTab.QUEUE -> PanelAction.TAB_QUEUE
    PanelTab.ACCOUNT -> PanelAction.TAB_ACCOUNT
    PanelTab.ONLINE_LYRICS, PanelTab.AI_DIRECTOR -> null
}
