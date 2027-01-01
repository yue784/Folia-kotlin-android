package dev.folia.player.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.BackgroundKeys
import dev.folia.domain.model.BackgroundMode
import dev.folia.domain.model.BackgroundPreferences
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetKeys
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.SoraBackgroundTuning
import dev.folia.domain.model.SubtitleSettings
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.UrlBackground
import dev.folia.domain.model.forMode
import dev.folia.domain.playerpanel.CapsuleGeometry
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.account.AccountViewModel
import dev.folia.player.ui.feature.capsule.PlayerCapsule
import dev.folia.player.ui.kit.FoliaSlotPicker
import dev.folia.player.ui.kit.foliaBackdropSource
import dev.folia.player.ui.kit.rememberFoliaBackdrop
import dev.folia.player.ui.feature.playerpanel.AudioConsoleSheet
import dev.folia.player.ui.feature.playerpanel.PanelAccountTab
import dev.folia.player.ui.feature.playerpanel.PanelControlsTab
import dev.folia.player.ui.feature.playerpanel.PanelHandle
import dev.folia.player.ui.feature.playerpanel.PanelLyricTab
import dev.folia.player.ui.feature.playerpanel.LyricPanelStatus
import dev.folia.player.ui.feature.playerpanel.LyricSettingsSheet
import dev.folia.player.ui.feature.playerpanel.LyricSettingsTab
import dev.folia.player.ui.feature.playerpanel.PanelMetrics
import dev.folia.player.ui.feature.playerpanel.PanelNaviTab
import dev.folia.player.ui.feature.playerpanel.PanelQueueTab
import dev.folia.player.ui.feature.playerpanel.PanelSongHeader
import dev.folia.player.ui.feature.playerpanel.PanelTab
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.playlist.toPlaylistEntryRef
import dev.folia.player.ui.feature.scratchpad.LocalScratchpadHost
import dev.folia.player.ui.feature.scratchpad.ScratchpadTab
import dev.folia.player.ui.feature.playerpanel.UnifiedPanel
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.insets.safePadding
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.player.lyric.LyricStage
import dev.folia.player.ui.player.lyrics.rememberLyricClock
import dev.folia.player.ui.player.lyric.NextSong
import dev.folia.player.ui.player.background.VisualizerBackdrop
import dev.folia.player.tone.ToneViewModel
import dev.folia.player.ui.player.monet.MonetLyricsViewModel
import dev.folia.player.ui.player.monet.rememberMonetCover
import dev.folia.player.ui.screen.command.LocalPanelSurface
import dev.folia.player.ui.screen.command.PanelAction
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.themepark.ThemeQuickEditorSheet
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.resolveTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 全屏播放页（契约 17 号 §0 骨架，几何与层级对齐 major 播放页）：
 *
 * ```
 * Box {
 *   视觉层（背景 + 歌词，横屏时只占左主区）
 *   顶部 Chrome（返回）
 *   右侧面板 UnifiedPanel（SongHeader / 滚动页签内容 / 底部 TabDock）
 *   面板外圆钮 PanelHandle（关闭/打开面板，左滑开命令面板）
 *   底部三形态 PlayerCapsule（竖屏贴底居中；紧凑档挂件贴胶囊右端）
 *   调音台 / 速记簿 Sheet、便签把手、槽位更换浮层
 * }
 * ```
 *
 * **横竖屏适配**（08 号 §8）：
 * - 竖屏（单列）：面板贴右下长在胶囊 / 手柄上方；窗口 < 960 进紧凑档（手柄缩进胶囊右端、面板贴胶囊右缘）；
 * - 横屏（左右分栏）：左为视觉/歌词区（主区），右为固定宽面板；胶囊与手柄在主区底部居中 / 右下。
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
    /** 音频效果链总开关（控制页「音频效果」快捷格亮起状态）。 */
    toneViewModel: ToneViewModel = hiltViewModel(),
    /** 队列页「保存为歌单」写入的播单仓库。 */
    playlistViewModel: PlaylistViewModel = hiltViewModel(),
) {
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
    val playerPositionState = remember {
        derivedStateOf { snapshotState.value.positionMs }
    }
    val lyricFallbackPosition by remember {
        derivedStateOf {
            val live = snapshotState.value
            if (live.status == PlaybackStatus.PLAYING) 0L else live.positionMs
        }
    }
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val volume by viewModel.volume.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val beatVisualizerOn = settings["beat_visualizer"] != "false"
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
    val themeGeneration by themeViewModel.generation.collectAsStateWithLifecycle()

    var consoleOpen by rememberSaveable { mutableStateOf(false) }
    var themeEditorOpen by rememberSaveable { mutableStateOf(false) }
    // 歌词与外观设置弹层当前落点（null = 关闭；由两个步进选择层的「更多设置」、字幕槽位按钮打开）。
    var lyricSettingsTab by rememberSaveable { mutableStateOf<String?>(null) }
    // 歌词时间轴弹层与歌词样式选择器（胶囊槽位 / 快捷栏的歌词按钮直接打开）。
    var timelineOpen by rememberSaveable { mutableStateOf(false) }
    var stylePickerOpen by rememberSaveable { mutableStateOf(false) }
    val scratchpadHost = LocalScratchpadHost.current
    val toneState by toneViewModel.state.collectAsStateWithLifecycle()
    val audioEffectsOn = !toneState.passthrough
    LaunchedEffect(openConsole) {
        if (openConsole) {
            consoleOpen = true
            onConsoleOpened()
        }
    }

    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var tabName by rememberSaveable { mutableStateOf(PanelTab.COVER.name) }
    var bottomOffset by rememberSaveable { mutableStateOf(0f) }
    var pickerSide by remember { mutableStateOf<PlayerControlSlotSide?>(null) }
    val capsuleBounds = remember { CapsuleBoundsHolder() }
    var pickerAnchor by remember { mutableStateOf(Rect.Zero) }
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
    // 播放页控件可见性：进入页面先显示，3 秒无动作自动收起进入沉浸式；单击屏幕切换显示 / 隐藏。
    val autoHideChrome = settings["auto_hide_player_chrome"] != "false"
    val alwaysShowBack = settings["always_show_player_back_button"] == "true"
    var chromeVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(autoHideChrome, panelOpen, chromeVisible, interactionTick) {
        if (panelOpen) {
            chromeVisible = true
        } else if (autoHideChrome && chromeVisible) {
            delay(3000)
            chromeVisible = false
        }
    }
    LaunchedEffect(autoHideChrome) {
        if (!autoHideChrome) chromeVisible = true
    }
    LaunchedEffect(chromeVisible, panelOpen, snapshot.currentTrack) {
        scratchpadHost?.handleHidden = panelOpen || !chromeVisible || snapshot.currentTrack == null
    }
    DisposableEffect(Unit) {
        onDispose { scratchpadHost?.handleHidden = false }
    }

    fun openTab(tab: PanelTab) {
        tabName = tab.name
        panelOpen = true
    }

    fun assignSlot(side: PlayerControlSlotSide, action: PlayerControlSlotAction) {
        swapOrAssignSlot(side, action, primaryAction, secondaryAction, settingsViewModel::set)
    }

    // 歌词是否可用：直接看当前曲的真实解析结果（就绪且有行），用来决定歌词时间轴按钮的可用态。
    val track = snapshot.currentTrack
    val monetLyricsViewModel: MonetLyricsViewModel = hiltViewModel()
    val monetLyricsState by monetLyricsViewModel.state.collectAsStateWithLifecycle()
    val monetLyricsReady = monetLyricsState as? MonetLyricsViewModel.State.Ready
    LaunchedEffect(track?.id) { monetLyricsViewModel.load(track) }
    val hasLyrics = monetLyricsReady?.lyrics?.lines?.isNotEmpty() == true

    val slotActions = CapsuleSlotActions(
        onToggleLoop = viewModel::cycleRepeatMode,
        onPrevious = viewModel::previous,
        onNext = viewModel::next,
        onShuffle = viewModel::shuffle,
        canShuffle = queue.size > 1,
        onLike = { track -> viewModel.toggleFavorite(track.id) },
        canLike = viewModel::canLike,
        onOpenVolume = { openTab(PanelTab.CONTROLS) },
        onOpenQueue = { openTab(PanelTab.QUEUE) },
        onOpenSongWall = onOpenWall,
        onOpenSleepTimer = { openTab(PanelTab.CONTROLS) },
        onLocate = { openTab(PanelTab.QUEUE) },
        locateEnabled = true,
        onToggleTimeline = { timelineOpen = true },
        hasLyrics = hasLyrics,
        onMarkMoment = {},
        canMarkMoment = false,
        onAddToPlaylist = onOpenCommands,
        onOpenSubtitles = { lyricSettingsTab = LyricSettingsTab.SUBTITLE.name },
        onOpenLyricStyle = { stylePickerOpen = true },
    )
    // 快捷栏（浮岛）：和两个槽位共用控件池；触屏去掉纯鼠标动作（音量），不可用项不占位，最多 8 条。
    val capsuleSlots = buildCapsuleSlots(
        snapshot = snapshot,
        favoriteIds = favoriteIds,
        settings = settings,
        actions = slotActions,
        touch = true,
    )

    val realtimeFrames = viewModel.realtimeFrame.collectAsState()
    val isLocalTrack = track != null && !track.uri.startsWith("http")
    val tabs = remember(accountState.navidrome.signedIn, isLocalTrack) {
        PanelTab.visible(
            navidromeSignedIn = accountState.navidrome.signedIn,
            localTrack = isLocalTrack,
        )
    }
    val selectedTab = tabs.firstOrNull { it.name == tabName } ?: tabs.first()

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
                    PanelAction.TAB_LYRICS -> { tabName = PanelTab.LYRICS.name; panelOpen = true }
                    PanelAction.TAB_NAVI -> { tabName = PanelTab.NAVI.name; panelOpen = true }
                    PanelAction.TAB_CONTROLS -> { tabName = PanelTab.CONTROLS.name; panelOpen = true }
                    PanelAction.TAB_QUEUE -> { tabName = PanelTab.QUEUE.name; panelOpen = true }
                    PanelAction.TAB_ACCOUNT -> { tabName = PanelTab.ACCOUNT.name; panelOpen = true }
                    PanelAction.OPEN_CONSOLE -> consoleOpen = true
                    PanelAction.OPEN_SCRATCHPAD -> scratchpadHost?.open()
                }
            },
        )
    }

    // ---- 屏幕几何（横竖屏 / 紧凑档 / 分栏 / 横屏宽面板）----
    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp.toFloat()
    val heightDp = configuration.screenHeightDp.toFloat()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    // 手机横屏（roomy）时系统栏隐藏、safePadding 归零，但挖孔仍在左右两侧：横屏面板 / 手柄单独让出右侧。
    val cutoutRightDp = with(density) { WindowInsets.displayCutout.getRight(density, layoutDirection).toDp() }
    // 矮横屏：一级位置不变（面板仍贴右下向上弹、胶囊底部居中、手柄原位置），
    // 只把面板摊宽成横向宽面板、页签改走右侧竖轨（面板位置不动）。
    val landscape = PanelGeometry.isLandscape(widthDp, heightDp)

    // 底部档位带迟滞（944 进 / 976 出），避免 960 附近来回跳。
    var lastBottomTier by remember { mutableStateOf<PanelGeometry.BottomLayout?>(null) }
    val bottomTier = PanelGeometry.resolveBottomLayout(widthDp, lastBottomTier)
    SideEffect { lastBottomTier = bottomTier }
    val compactTier = bottomTier == PanelGeometry.BottomLayout.COMPACT
    val baseBottomDp = PanelGeometry.capsuleBaseBottom(bottomTier)

    // 面板右边距（位置公式与竖屏一致；横屏侧让出右侧挖孔）。竖轨面板占满右半屏，宽度按它扣出。
    val panelEnd: Float = when {
        landscape -> CapsuleGeometry.dockEdgePad(widthDp) + cutoutRightDp.value
        compactTier -> CapsuleGeometry.dockCapsuleRight(widthDp)
        else -> CapsuleGeometry.dockEdgePad(widthDp)
    }
    // 面板永远是覆盖式弹层（对齐 major `PanelShell`）：视觉层 / 歌词 / 胶囊都按整窗宽适配，
    // 只有面板自身的宽度随窗口档位变化（横屏只占右半屏 + 竖轨）。
    val layout = remember(widthDp, heightDp, compactTier, selectedTab, landscape, panelEnd) {
        if (landscape) {
            PanelGeometry.resolveLandscape(windowWidth = widthDp, endInset = panelEnd)
        } else {
            PanelGeometry.resolve(
                windowWidth = widthDp,
                windowHeight = heightDp,
                hasHandle = true,
                docked = compactTier,
                narrowTab = selectedTab.narrow,
            )
        }
    }
    // 面板底边（位置公式与竖屏一致；手柄与面板同源）。
    val shortScreen = PanelGeometry.isShort(heightDp)
    val panelBottom: Dp = if (landscape || compactTier) {
        (baseBottomDp + PanelGeometry.HAND_ROOM + PanelGeometry.DOCK_SURFACE_ABOVE_CAPSULE).dp
    } else {
        (baseBottomDp + if (shortScreen) PanelGeometry.SHORT_HAND_ROOM else PanelGeometry.HAND_ROOM).dp
    }
    val maxPanelHeight: Dp = (heightDp.dp - layout.topMargin.dp - panelBottom).coerceAtLeast(120.dp)

    // 生效主题
    val baseTheme = resolveTheme(themeMode)
    val activeTheme = overrideDualTheme?.forMode(isDark = baseTheme.isDark, id = activeSource.name.lowercase())
        ?: baseTheme
    val isDaylight = !activeTheme.isDark
    val themeSource = activeSource
    val transparentBackground = settings["transparent_player_background"] == "true"
    val monetVisuals = remember(settings) { MonetVisuals.fromSettings(settings) }
    val lyricStyle = remember(settings) { LyricVisualStyle.fromKey(settings[LyricStyleKeys.STYLE]) }
    // 动画强度偏好（sonnet 把 theme_animation_intensity 存为全局偏好，覆盖任意主题自带的档位）。
    val animationIntensity = remember(settings["theme_animation_intensity"], activeTheme.animationIntensity) {
        when (settings["theme_animation_intensity"]) {
            "calm" -> AnimationIntensity.CALM
            "normal" -> AnimationIntensity.NORMAL
            "chaotic" -> AnimationIntensity.CHAOTIC
            else -> activeTheme.animationIntensity
        }
    }

    val nextTrack = remember(queue, track) {
        val i = if (track == null) -1 else queue.indexOfFirst { it.id == track.id }
        if (i >= 0 && i + 1 < queue.size) queue[i + 1] else null
    }
    val prefetchedLyrics by monetLyricsViewModel.prefetched.collectAsStateWithLifecycle()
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
    val subtitleSettings = remember(settings) { SubtitleSettings.fromSettings(settings) }
    val backgroundPreferences = remember(settings) { BackgroundPreferences.fromSettings(settings) }
    val soraBackgroundTuning = remember(settings) { SoraBackgroundTuning.fromSettings(settings) }
    val urlBackgroundItems = remember(settings) { UrlBackground.fromSettings(settings) }
    val urlBackgroundSelectedId = remember(settings) { UrlBackground.selectedIdFromSettings(settings) }

    var preMuteVolume by rememberSaveable { mutableStateOf(0.6f) }
    val muted = volume <= 0.001f
    // 读根组合注入的统一判定，避免播放页和全局动效开关各自解释「跟随系统」。
    val reducedMotion = LocalReducedMotion.current

    LaunchedEffect(settings["player_bottom_bar_offset"]) {
        val saved = settings["player_bottom_bar_offset"]?.toFloatOrNull()
        if (saved != null && bottomOffset == 0f) bottomOffset = saved
    }

    // 面板 / 胶囊 / 槽位浮层的背景录制：视觉层（背景 + 歌词）画完后录进图层，玻璃表面据此画真实模糊。
    val backdrop = rememberFoliaBackdrop()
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
            window?.setBackgroundDrawable(ColorDrawable(windowBackground.toArgb()))
        }
    }

    val surfaceColor = if (transparentBackground) Color.Transparent else FoliaTheme.colors.background
    // 胶囊外层上限 544（含左右内边距：紧凑 12 / 桌面 16），在整窗底部居中。
    val capsuleSidePad = CapsuleGeometry.capsuleSidePad(compactTier)
    val capsuleMaxWidthDp = minOf(CapsuleGeometry.CAPSULE_OUTER_MAX, widthDp)
    // 面板圆钮此刻是否挂在胶囊右端（紧凑档，且圆钮要显示）：胶囊要为它留 40dp 槽位。
    val handleDocked = compactTier
    val showPanelHandle = !hidePanelButton && (!panelOpen || showPanelClose)
    val reserveCompanion = handleDocked && showPanelHandle

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(surfaceColor)
            // 任何按下（点胶囊、拖进度、点空白）都算动作：重置 3 秒自动收起计时。
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) interactionTick++
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = if (hudActive) -1f else 1f },
        ) {
            // ---- z-0 视觉层：背景与歌词始终铺满整屏（面板只是盖在上面的浮层）----
            val monetCover = rememberMonetCover(track, viewModel::loadCover)
            Box(modifier = Modifier.fillMaxSize().foliaBackdropSource(backdrop)) {
                // 透明背景或样式自身不挂背景（上游 `background: false`：静止 / 调谐）时不画背景。
                if (!transparentBackground && lyricStyle != LyricVisualStyle.STILL &&
                    lyricStyle != LyricVisualStyle.TUNE
                ) {
                    VisualizerBackdrop(
                        preferences = backgroundPreferences,
                        visuals = monetVisuals,
                        soraTuning = soraBackgroundTuning,
                        urlItems = urlBackgroundItems,
                        urlSelectedId = urlBackgroundSelectedId,
                        colors = FoliaTheme.colors,
                        isDaylight = isDaylight,
                        cover = monetCover,
                        frames = realtimeFrames,
                        songKey = monetLyricsReady?.trackId ?: track?.id.orEmpty(),
                        lyricsIcons = activeTheme.lyricsIcons,
                        staticMode = false,
                        paused = snapshot.status != PlaybackStatus.PLAYING,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    LyricStage(
                        lyrics = monetLyricsReady?.lyrics,
                        positionMs = lyricFallbackPosition,
                        playing = snapshot.status == PlaybackStatus.PLAYING,
                        audioClock = viewModel.lyricClock,
                        style = lyricStyle,
                        visuals = monetVisuals,
                        styleSettings = lyricStyleSettings,
                        lyricRenderQuality = dev.folia.domain.model.LyricRenderQuality.fromSettings(settings),
                        subtitleSettings = subtitleSettings,
                        intensity = animationIntensity,
                        title = track?.title.orEmpty(),
                        artist = track?.artist.orEmpty(),
                        album = track?.album.orEmpty(),
                        colors = FoliaTheme.colors,
                        wordColors = activeTheme.wordColors,
                        onSeek = { viewModel.seekTo(it) },
                        songKey = monetLyricsReady?.trackId ?: track?.id.orEmpty(),
                        nextSong = nextSong,
                        durationMs = track?.durationMs ?: 0L,
                        realtime = realtimeFrames,
                        coverUrl = track?.coverUrl,
                        albumId = track?.albumId ?: -1L,
                        loadCover = viewModel::loadCover,
                        fontWeight = activeTheme.fontWeight,
                        lyricsIcons = activeTheme.lyricsIcons,
                        transparentBackground = transparentBackground,
                        themeName = activeTheme.name,
                        themeDescription = activeTheme.description,
                        fontStyle = activeTheme.fontStyle,
                        staticMode = settings["enable_static_mode"] == "true",
                        coverImage = monetCover,
                        onPortraitOffsetChange = { value ->
                            settingsViewModel.set(
                                dev.folia.domain.model.MonetKeys.PORTRAIT_OFFSET_X,
                                value.roundToInt().toString(),
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // 点面板外的空白关闭面板（覆盖态：横竖屏一致）
            if (panelOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .foliaTap { panelOpen = false },
                )
            }
            // 单击屏幕空白：显示 / 隐藏全部播放页 UI（隐藏时为沉浸式播放，再点一下唤回）。
            if (!panelOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures {
                                chromeVisible = !chromeVisible
                                interactionTick++
                            }
                        },
                )
            }

            // ---- 顶部 Chrome（仅返回键；与 major 一致，命令在面板手柄 / 胶囊快捷行）----
            if (chromeVisible || alwaysShowBack) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    PlayerChrome(onBack = onBack)
                }
            }

            // ---- 右侧面板（覆盖式弹层：贴右下，长在胶囊 / 手柄上方，不挤压歌词与胶囊）----
            // ---- 右侧面板（竖屏贴右下；横屏固定右侧分栏）----
            val panelHeader: @Composable (Boolean, Dp, Dp) -> Unit = { isBig, coverRoom, surfaceWidth ->
                PanelSongHeader(
                    track = track,
                    isBig = isBig,
                    coverRoom = coverRoom,
                    surfaceWidth = surfaceWidth,
                    loadCover = viewModel::loadCover,
                    liked = track?.id?.let { favoriteIds.contains(it) } == true,
                    onToggleLike = { track?.id?.let(viewModel::toggleFavorite) },
                    onShowCover = { tabName = PanelTab.COVER.name },
                    onNavigateHome = onBack,
                    onLocate = {
                        tabName = PanelTab.QUEUE.name
                        panelOpen = true
                    },
                    onOpenSettings = onOpenSettings,
                )
            }
            val panelContent: @Composable ColumnScope.(PanelTab) -> Unit = { tab ->
                when (tab) {
                    PanelTab.COVER -> Unit // 封面页签由 SongHeader 大形态承载整页。
                    PanelTab.CONTROLS -> PanelControlsTab(
                        volume = volume,
                        onVolume = viewModel::setVolume,
                        muted = muted,
                        onToggleMute = {
                            if (muted) {
                                viewModel.setVolume(preMuteVolume.coerceAtLeast(0.05f))
                            } else {
                                preMuteVolume = volume
                                viewModel.setVolume(0f)
                            }
                        },
                        repeatMode = snapshot.repeatMode,
                        onToggleLoop = viewModel::cycleRepeatMode,
                        automixEnabled = settings["automix_enabled"] == "true",
                        onToggleAutomix = { on ->
                            settingsViewModel.set("automix_enabled", on.toString())
                        },
                        audioEffectsOn = audioEffectsOn,
                        onOpenConsole = { consoleOpen = true },
                        transparentBackground = transparentBackground,
                        onToggleTransparentBackground = { on ->
                            settingsViewModel.set("transparent_player_background", on.toString())
                        },
                        lyricStyle = lyricStyle,
                        onSelectLyricStyle = { style ->
                            settingsViewModel.set(LyricStyleKeys.STYLE, style.key)
                        },
                        lyricStyleSettings = lyricStyleSettings,
                        monetVisuals = monetVisuals,
                        onSetting = settingsViewModel::set,
                        animationIntensity = animationIntensity,
                        onCycleAnimationIntensity = {
                            val next = when (animationIntensity) {
                                AnimationIntensity.CALM -> AnimationIntensity.NORMAL
                                AnimationIntensity.NORMAL -> AnimationIntensity.CHAOTIC
                                AnimationIntensity.CHAOTIC -> AnimationIntensity.CALM
                            }
                            settingsViewModel.set("theme_animation_intensity", next.name.lowercase())
                        },
                        backgroundPreferences = backgroundPreferences,
                        soraBackgroundTuning = soraBackgroundTuning,
                        onSelectBackgroundMode = { mode ->
                            settingsViewModel.set(BackgroundKeys.MODE, mode.key)
                        },
                        onOpenLyricStyleSettings = { lyricSettingsTab = LyricSettingsTab.STYLE.name },
                        onOpenBackgroundSettings = { lyricSettingsTab = LyricSettingsTab.BACKGROUND.name },
                        themeSource = themeSource,
                        hasCustomTheme = customTheme != null,
                        onSelectThemeSource = { source -> themeViewModel.selectSource(source) },
                        onOpenThemeEditor = { themeEditorOpen = true },
                        themeName = activeTheme.name,
                        isDaylight = isDaylight,
                        onSelectDaylight = { daylight ->
                            themeViewModel.setMode(if (daylight) ThemeMode.LIGHT else ThemeMode.DARK)
                        },
                        onGenerateTheme = { themeViewModel.generateCurrentSongTheme() },
                        isGeneratingTheme = themeGeneration.generating,
                        canGenerateTheme = track != null && !themeGeneration.generating,
                    )

                    PanelTab.QUEUE -> PanelQueueTab(
                        queue = queue,
                        currentIndex = snapshot.queueIndex,
                        onPlayAt = { index -> viewModel.playQueueAt(index) },
                        onMoveToNext = viewModel::moveToNext,
                        onMoveToEnd = viewModel::moveToEnd,
                        onRemoveAt = viewModel::removeAt,
                        onShuffle = viewModel::shuffle,
                        canSavePlaylist = track != null && queue.any { it.toPlaylistEntryRef() != null },
                        onSavePlaylist = { name ->
                            val refs = queue.mapNotNull { it.toPlaylistEntryRef() }
                            if (refs.isNotEmpty()) {
                                playlistViewModel.createWithEntries(name, refs)
                            }
                        },
                        onOpenScratchpad = {
                            panelOpen = false
                            scratchpadHost?.open(ScratchpadTab.QUEUE, expanded = true)
                        },
                        onOpenLattice = onOpenWall,
                    )

                    PanelTab.ACCOUNT -> PanelAccountTab(onNavigateHome = onBack)

                    PanelTab.LYRICS -> PanelLyricTab(
                        status = lyricPanelStatusOf(monetLyricsState),
                        offsetMs = settings["global_lyric_timeline_offset_ms"]
                            ?.toFloatOrNull()?.roundToInt() ?: 0,
                        localPriority = settings["local_lyrics_priority"] ?: "local",
                        formatOrder = settings["local_lyric_format_order"] ?: "lrc",
                        onOffsetChange = { value ->
                            settingsViewModel.set("global_lyric_timeline_offset_ms", value.toString())
                        },
                        onLocalPriorityChange = { value ->
                            settingsViewModel.set("local_lyrics_priority", value)
                        },
                        onFormatOrderChange = { value ->
                            settingsViewModel.set("local_lyric_format_order", value)
                        },
                        onRematch = { monetLyricsViewModel.rematch(track) },
                    )

                    PanelTab.NAVI -> PanelNaviTab(onSearchOnline = onOpenSearch)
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
                    .padding(end = panelEnd.dp, bottom = panelBottom),
                header = panelHeader,
                content = panelContent,
                backdrop = backdrop,
            )

            // ---- 底部整窗：胶囊居中 + 面板外圆钮（紧凑档挂胶囊右端）----
            // 沉浸式（chromeVisible = false）时整块收起；面板打开时始终显示。
            if (chromeVisible || panelOpen) {
            Box(modifier = Modifier.fillMaxSize()) {
                PlayerCapsule(
                    track = track,
                    snapshot = snapshot,
                    positionState = playerPositionState,
                    loadCover = viewModel::loadCover,
                    onPlayPause = viewModel::togglePlayback,
                    onNext = viewModel::next,
                    onPrevious = viewModel::previous,
                    onSeek = viewModel::seekTo,
                    onOpenCommands = onOpenCommands,
                    onTapCapsule = {},
                    isPlayerScreen = true,
                    reducedMotion = reducedMotion,
                    forceExpanded = pickerSide != null,
                    primarySlot = capsuleSlots.primary,
                    secondarySlot = capsuleSlots.secondary,
                    quickActions = capsuleSlots.quickActions,
                    onQuickAction = { slot -> if (slot.enabled) slot.onClick() },
                    onSlotLongPress = {
                        pickerAnchor = capsuleBounds.bounds
                        pickerSide = it
                    },
                    hideProgress = hideProgress,
                    reserveCompanion = reserveCompanion,
                    alwaysShowSwitchButtons = alwaysShowSwitch,
                    initialOffsetDp = bottomOffset,
                    onOffsetSettled = { value ->
                        bottomOffset = value
                        settingsViewModel.set("player_bottom_bar_offset", value.toString())
                    },
                    onBoundsChange = {
                        capsuleBounds.bounds = it
                        if (pickerSide != null) pickerAnchor = it
                    },
                    backdrop = backdrop,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .safePadding(bottom = true)
                        .widthIn(max = capsuleMaxWidthDp.dp)
                        .fillMaxWidth()
                        .padding(
                            start = capsuleSidePad.dp,
                            end = capsuleSidePad.dp,
                            bottom = baseBottomDp.dp,
                        ),
                )

                if (showPanelHandle) {
                    val docked = handleDocked
                    val handleModifier = when {
                        docked -> Modifier
                            .align(Alignment.BottomEnd)
                            .safePadding(right = true, bottom = true)
                            .padding(
                                end = (
                                    CapsuleGeometry.dockCapsuleRight(widthDp) +
                                        PanelGeometry.DOCK_HANDLE_INSET -
                                        (PanelGeometry.HANDLE_SIZE - PanelGeometry.COMPACT_COMPANION_SIZE) / 2f
                                    ).dp,
                                bottom = (
                                    baseBottomDp + CapsuleGeometry.REST_HEIGHT / 2f -
                                        PanelGeometry.HANDLE_SIZE / 2f
                                    ).dp,
                            )
                        else -> Modifier
                            .align(Alignment.BottomEnd)
                            .safePadding(right = true, bottom = true)
                            .padding(
                                end = (CapsuleGeometry.dockEdgePad(widthDp) +
                                    if (landscape) cutoutRightDp.value else 0f).dp,
                                bottom = baseBottomDp.dp,
                            )
                    }
                    PanelHandle(
                        isOpen = panelOpen,
                        onToggle = { panelOpen = !panelOpen },
                        onOpenCommandPalette = onOpenCommands,
                        docked = docked,
                        backdrop = backdrop,
                        modifier = handleModifier,
                    )
                }
            }
            }

            if (consoleOpen) {
                AudioConsoleSheet(
                    snapshot = snapshot,
                    onDismiss = { consoleOpen = false },
                )
            }

            if (themeEditorOpen) {
                ThemeQuickEditorSheet(
                    viewModel = themeViewModel,
                    isDaylight = isDaylight,
                    onDismiss = { themeEditorOpen = false },
                )
            }

            lyricSettingsTab?.let { tab ->
                val initial = LyricSettingsTab.entries.firstOrNull { it.name == tab } ?: LyricSettingsTab.STYLE
                LyricSettingsSheet(
                    initialTab = initial,
                    visuals = monetVisuals,
                    style = lyricStyle,
                    styleSettings = lyricStyleSettings,
                    onSetting = settingsViewModel::set,
                    onDismiss = { lyricSettingsTab = null },
                    subtitle = subtitleSettings,
                    backgroundPreferences = backgroundPreferences,
                    soraTuning = soraBackgroundTuning,
                    urlItems = urlBackgroundItems,
                    urlSelectedId = urlBackgroundSelectedId,
                    playerTransparent = transparentBackground,
                )
            }

            if (timelineOpen) {
                val timelineClock = rememberLyricClock(
                    positionMs = lyricFallbackPosition,
                    playing = snapshot.status == PlaybackStatus.PLAYING,
                    audioClock = viewModel.lyricClock,
                )
                LyricsTimelineSheet(
                    lyrics = monetLyricsReady?.lyrics,
                    clock = timelineClock,
                    onSeek = { viewModel.seekTo(it) },
                    onDismiss = { timelineOpen = false },
                )
            }

            if (stylePickerOpen) {
                LyricStylePickerSheet(
                    current = lyricStyle,
                    onSelect = { style -> settingsViewModel.set(LyricStyleKeys.STYLE, style.key) },
                    onOpenMore = {
                        stylePickerOpen = false
                        lyricSettingsTab = LyricSettingsTab.STYLE.name
                    },
                    onDismiss = { stylePickerOpen = false },
                )
            }

            pickerSide?.let { side ->
                FoliaSlotPicker(
                    title = if (side == PlayerControlSlotSide.PRIMARY) "左侧按钮" else "右侧按钮",
                    current = if (side == PlayerControlSlotSide.PRIMARY) primaryAction else secondaryAction,
                    other = if (side == PlayerControlSlotSide.PRIMARY) secondaryAction else primaryAction,
                    iconFor = { controlSlotIcon(it, snapshot.repeatMode, liked = false) },
                    labelFor = { it.label },
                    onSelect = { action ->
                        assignSlot(side, action)
                        pickerSide = null
                    },
                    onOpenSettings = {
                        pickerSide = null
                        onOpenSettings()
                    },
                    onDismiss = { pickerSide = null },
                    anchorBounds = pickerAnchor,
                )
            }
        }
    }
}

/** 顶部 Chrome（返回）。与 major 一致不铺标题与命令入口；命令在面板手柄 / 胶囊快捷行。 */
@Composable
private fun PlayerChrome(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .safePadding(top = true)
            .padding(top = FoliaSize.topChromeMargin)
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

private fun String?.asBool(): Boolean = this == "true"

private fun Context.findActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** 页签 → 面板动作。 */
private fun panelActionOf(tab: PanelTab): PanelAction? = when (tab) {
    PanelTab.COVER -> PanelAction.TAB_COVER
    PanelTab.LYRICS -> PanelAction.TAB_LYRICS
    PanelTab.NAVI -> PanelAction.TAB_NAVI
    PanelTab.CONTROLS -> PanelAction.TAB_CONTROLS
    PanelTab.QUEUE -> PanelAction.TAB_QUEUE
    PanelTab.ACCOUNT -> PanelAction.TAB_ACCOUNT
}

/** 歌词加载状态 → 歌词页签展示的来源 / 文件 / 格式 / 行数（只映真实解析结果）。 */
private fun lyricPanelStatusOf(state: MonetLyricsViewModel.State): LyricPanelStatus = when (state) {
    MonetLyricsViewModel.State.Idle, MonetLyricsViewModel.State.Loading ->
        LyricPanelStatus(loading = true, sourceLabel = "读取中…")
    is MonetLyricsViewModel.State.Ready -> {
        val label = when (state.origin) {
            MonetLyricsViewModel.LyricOrigin.LOCAL_FILE -> "本地文件"
            MonetLyricsViewModel.LyricOrigin.ONLINE -> "在线匹配"
            MonetLyricsViewModel.LyricOrigin.NONE -> "已加载"
        }
        val parts = buildList {
            state.sourceName?.takeIf { it.isNotBlank() }?.let(::add)
            state.format?.let(::add)
            add("${state.lyrics.lines.size} 行")
        }
        LyricPanelStatus(sourceLabel = label, detail = parts.joinToString(" · "))
    }
    is MonetLyricsViewModel.State.Empty ->
        LyricPanelStatus(sourceLabel = "无歌词", detail = state.message)
}
