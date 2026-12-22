package dev.folia.player.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.lyrics.beatfx.SmartBeatSettings
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetKeys
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.Track
import dev.folia.domain.model.forMode
import dev.folia.domain.playerpanel.CapsuleForm
import dev.folia.domain.playerpanel.CapsuleGeometry
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.account.AccountViewModel
import dev.folia.player.ui.feature.capsule.PlayerCapsule
import dev.folia.player.ui.feature.playerpanel.AudioConsoleSheet
import dev.folia.player.ui.feature.playerpanel.PanelAccountTab
import dev.folia.player.ui.feature.playerpanel.PanelControlsTab
import dev.folia.player.ui.feature.playerpanel.PanelCoverTab
import dev.folia.player.ui.feature.playerpanel.PanelHandle
import dev.folia.player.ui.feature.playerpanel.PanelLocalTab
import dev.folia.player.ui.feature.playerpanel.LyricSettingsSheet
import dev.folia.player.ui.feature.playerpanel.LyricSettingsTab
import dev.folia.player.ui.feature.playerpanel.PanelMetrics
import dev.folia.player.ui.feature.playerpanel.PanelNaviTab
import dev.folia.player.ui.feature.playerpanel.PanelQueueTab
import dev.folia.player.ui.feature.playerpanel.PanelSongHeader
import dev.folia.player.ui.feature.playerpanel.PanelTab
import dev.folia.player.ui.feature.playerpanel.ScratchpadSheet
import dev.folia.player.ui.feature.playerpanel.UnifiedPanel
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.insets.safePadding
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.player.lyric.LyricStage
import dev.folia.player.ui.player.lyric.NextSong
import dev.folia.player.ui.player.monet.MonetBackdrop
import dev.folia.player.tone.ToneViewModel
import dev.folia.player.ui.player.monet.MonetLyricsViewModel
import dev.folia.player.ui.player.monet.rememberCustomBackground
import dev.folia.player.ui.player.monet.rememberMonetCover
import dev.folia.player.ui.screen.command.LocalPanelSurface
import dev.folia.player.ui.screen.command.PanelAction
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.themepark.ThemeQuickEditorSheet
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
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
    val scratchpadNotes by viewModel.scratchpadNotes.collectAsStateWithLifecycle()
    val scratchpadTags by viewModel.scratchpadTags.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val sleepDeadline by viewModel.sleepDeadline.collectAsStateWithLifecycle()
    val hanabiBeats by viewModel.hanabiBeats.collectAsStateWithLifecycle()
    val temperaDrumHits by viewModel.temperaDrumHits.collectAsStateWithLifecycle()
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
    val hudRemaining by hudViewModel.remaining.collectAsStateWithLifecycle()

    var consoleOpen by rememberSaveable { mutableStateOf(false) }
    var themeEditorOpen by rememberSaveable { mutableStateOf(false) }
    // 歌词与外观设置弹层当前落点（null = 关闭；由两个步进选择层的「更多设置」打开）。
    var lyricSettingsTab by rememberSaveable { mutableStateOf<String?>(null) }
    var scratchpadOpen by rememberSaveable { mutableStateOf(false) }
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
    var formName by rememberSaveable { mutableStateOf(CapsuleForm.REST.name) }
    var bottomOffset by rememberSaveable { mutableStateOf(0f) }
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
    val showScratchpadHandle = settings["scratchpad_show_handle"] != "false"
    val scratchpadStyle = settings["scratchpad_handle_style"] ?: "strip"
    val scratchpadPosition = (settings["scratchpad_handle_position"]?.toFloatOrNull() ?: 0.5f).coerceIn(0f, 1f)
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
            PlayerControlSlotAction.LIKE -> Triple(
                viewModel.canLike(snapshot.currentTrack),
                snapshot.currentTrack?.id?.let { favoriteIds.contains(it) } == true,
                {
                    val id = snapshot.currentTrack?.id
                    if (id != null) viewModel.toggleFavorite(id)
                },
            )
            PlayerControlSlotAction.SLEEP_TIMER -> Triple(true, false, { openTab(PanelTab.CONTROLS) })
            PlayerControlSlotAction.LOCATE -> Triple(true, false, { openTab(PanelTab.QUEUE) })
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
    val monetLyricsViewModel: MonetLyricsViewModel = hiltViewModel()
    val monetLyricsState by monetLyricsViewModel.state.collectAsStateWithLifecycle()
    val monetLyricsReady = monetLyricsState as? MonetLyricsViewModel.State.Ready
    LaunchedEffect(track?.id) { monetLyricsViewModel.load(track) }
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

    // ---- 屏幕几何（横竖屏 / 紧凑档 / 分栏）----
    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp.toFloat()
    val heightDp = configuration.screenHeightDp.toFloat()

    // 底部档位带迟滞（944 进 / 976 出），避免 960 附近来回跳。
    var lastBottomTier by remember { mutableStateOf<PanelGeometry.BottomLayout?>(null) }
    val bottomTier = PanelGeometry.resolveBottomLayout(widthDp, lastBottomTier)
    SideEffect { lastBottomTier = bottomTier }
    val compactTier = bottomTier == PanelGeometry.BottomLayout.COMPACT
    val baseBottomDp = PanelGeometry.capsuleBaseBottom(bottomTier)

    // 面板永远是覆盖式弹层（对齐 major `PanelShell`）：视觉层 / 歌词 / 胶囊都按整窗宽适配，
    // 只有面板自身的宽度与落点随窗口档位变化。
    val layout = remember(widthDp, heightDp, compactTier, selectedTab) {
        PanelGeometry.resolve(
            windowWidth = widthDp,
            windowHeight = heightDp,
            hasHandle = true,
            docked = compactTier,
            narrowTab = selectedTab.narrow,
        )
    }
    val maxPanelHeight: Dp = PanelMetrics.maxHeight(heightDp, layout, baseBottomDp)

    // 生效主题
    val baseTheme = resolveTheme(themeMode)
    val activeTheme = overrideDualTheme?.forMode(isDark = baseTheme.isDark, id = activeSource.name.lowercase())
        ?: baseTheme
    val isDaylight = !activeTheme.isDark
    val themeSource = activeSource
    val transparentBackground = settings["transparent_player_background"] == "true"
    val monetVisuals = remember(settings) { MonetVisuals.fromSettings(settings) }
    val smartBeat = remember(settings) { SmartBeatSettings.fromSettings(settings) }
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

    var preMuteVolume by rememberSaveable { mutableStateOf(0.6f) }
    val muted = volume <= 0.001f
    val reducedMotion = settings["reduce_motion_ui_micro_motion"].asBool() ||
        settings["reduce_motion_follow_system"].asBool()

    LaunchedEffect(settings["player_bottom_bar_offset"]) {
        val saved = settings["player_bottom_bar_offset"]?.toFloatOrNull()
        if (saved != null && bottomOffset == 0f) bottomOffset = saved
    }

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
    val capsuleExpandedHeight = CapsuleGeometry.expandedHeight(
        CapsuleGeometry.HEADER_ROW,
        CapsuleGeometry.PROGRESS_ROW,
    )
    val capsuleHeightDp = CapsuleGeometry.contentHeight(form, capsuleExpandedHeight)
    // 胶囊外层上限 544（含左右内边距：紧凑 12 / 桌面 16），在整窗底部居中。
    val capsuleSidePad = CapsuleGeometry.capsuleSidePad(compactTier)
    val capsuleMaxWidthDp = minOf(CapsuleGeometry.CAPSULE_OUTER_MAX, widthDp)
    // 面板圆钮此刻是否挂在胶囊右端（紧凑档，且圆钮要显示）：胶囊要为它留 40dp 槽位。
    val handleDocked = compactTier
    val showPanelHandle = !hidePanelButton && (!panelOpen || showPanelClose)
    val reserveCompanion = handleDocked && showPanelHandle

    Surface(modifier = Modifier.fillMaxSize(), color = surfaceColor) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = if (hudActive) -1f else 1f },
        ) {
            // ---- z-0 视觉层：背景与歌词始终铺满整屏（面板只是盖在上面的浮层）----
            val monetCover = rememberMonetCover(track, viewModel::loadCover)
            Box(modifier = Modifier.fillMaxSize()) {
                if (!transparentBackground && lyricStyle != LyricVisualStyle.STILL &&
                    lyricStyle != LyricVisualStyle.TUNE
                ) {
                    val customBackground = rememberCustomBackground(monetVisuals.customBackgroundUri)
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
                Box(modifier = Modifier.fillMaxSize()) {
                    LyricStage(
                        lyrics = monetLyricsReady?.lyrics,
                        positionMs = lyricFallbackPosition,
                        playing = snapshot.status == PlaybackStatus.PLAYING,
                        audioClock = viewModel.lyricClock,
                        style = lyricStyle,
                        visuals = monetVisuals,
                        styleSettings = lyricStyleSettings,
                        intensity = animationIntensity,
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
            }

            // 点面板外的空白关闭面板（覆盖态：横竖屏一致）
            if (panelOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .foliaTap { panelOpen = false },
                )
            }
            if (autoHideChrome && !panelOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(autoHideChrome) {
                            detectTapGestures { chromeVisible = !chromeVisible }
                        },
                )
            }

            // ---- 顶部 Chrome（仅返回键；与 major 一致，命令在面板手柄 / 胶囊快捷行）----
            if (chromeVisible || !autoHideChrome || alwaysShowBack) {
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
                        onRepeatMode = viewModel::setRepeatMode,
                        onOpenConsole = { consoleOpen = true },
                        sleepDeadline = sleepDeadline,
                        onStartSleep = viewModel::startSleepTimer,
                        onCancelSleep = viewModel::cancelSleepTimer,
                        themeSource = themeSource,
                        hasCustomTheme = customTheme != null,
                        onSelectThemeSource = { source -> themeViewModel.selectSource(source) },
                        onOpenThemeEditor = { themeEditorOpen = true },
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
                        onSelectBackgroundLayout = { layout ->
                            settingsViewModel.set(
                                MonetKeys.BACKGROUND_LAYOUT,
                                if (layout == MonetBackgroundLayout.FULL_OVERLAY) "full" else "half",
                            )
                        },
                        onOpenLyricStyleSettings = { lyricSettingsTab = LyricSettingsTab.STYLE.name },
                        onOpenBackgroundSettings = { lyricSettingsTab = LyricSettingsTab.BACKGROUND.name },
                        automixEnabled = settings["automix_enabled"] == "true",
                        onToggleAutomix = { on ->
                            settingsViewModel.set("automix_enabled", on.toString())
                        },
                        audioEffectsOn = audioEffectsOn,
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
                }
            }

            val panelBottom = if (compactTier) {
                baseBottomDp + capsuleHeightDp + PanelGeometry.DOCK_SURFACE_ABOVE_CAPSULE
            } else {
                baseBottomDp + if (layout.short) PanelGeometry.SHORT_HAND_ROOM else PanelGeometry.HAND_ROOM
            }
            val panelEnd = if (compactTier) {
                CapsuleGeometry.dockCapsuleRight(widthDp)
            } else {
                CapsuleGeometry.dockEdgePad(widthDp)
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
                    .padding(end = panelEnd.dp, bottom = panelBottom.dp),
                header = panelHeader,
                content = panelContent,
            )

            // ---- 底部整窗：胶囊居中 + 面板外圆钮（紧凑档挂胶囊右端）----
            Box(modifier = Modifier.fillMaxSize()) {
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
                    hidePanelButton = true,
                    reserveCompanion = reserveCompanion,
                    alwaysShowSwitchButtons = alwaysShowSwitch,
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
                                end = CapsuleGeometry.dockEdgePad(widthDp).dp,
                                bottom = baseBottomDp.dp,
                            )
                    }
                    PanelHandle(
                        isOpen = panelOpen,
                        onToggle = { panelOpen = !panelOpen },
                        onOpenCommandPalette = onOpenCommands,
                        docked = docked,
                        modifier = handleModifier,
                    )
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
                    smartBeat = smartBeat,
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
                    tagState = scratchpadTags,
                    onAddTag = viewModel::addTag,
                    onRemoveTag = viewModel::removeTag,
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

            pickerSide?.let { side ->
                PlayerControlSlotPicker(
                    side = side,
                    current = if (side == PlayerControlSlotSide.PRIMARY) primaryAction else secondaryAction,
                    other = if (side == PlayerControlSlotSide.PRIMARY) secondaryAction else primaryAction,
                    repeatMode = snapshot.repeatMode,
                    bottomPadding = (capsuleHeightDp + baseBottomDp + FoliaSpacing.sm.value + bottomOffset).dp,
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

/**
 * 便签把手：贴在播放页左缘的一小截「纸边」。
 *
 * 三档样式（设置 `scratchpad_handle_style`）：strip 短条 / line 竖线 / dot 圆点 / shapes 菱形。
 * 纵向位置由 `scratchpad_handle_position`（0..1）映射到画面中部 ±120dp。
 */
@Composable
private fun ScratchpadHandle(
    style: String,
    position: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val offsetY = FoliaSize.scratchpadTravel * (position - 0.5f)
    Box(
        modifier
            .offset(y = offsetY)
            .size(width = FoliaSize.scratchpadWidth, height = FoliaSize.scratchpadHeight)
            .foliaClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when (style) {
            "line" -> Box(
                Modifier
                    .size(width = FoliaSize.scratchpadLine, height = FoliaSize.touchTarget - FoliaSpacing.sm)
                    .clip(RoundedCornerShape(FoliaSize.panelLine))
                    .background(colors.primary.copy(alpha = 0.34f)),
            )
            "dot" -> Box(
                Modifier
                    .size(FoliaSpacing.sm)
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = 0.72f)),
            )
            "shapes" -> Box(
                Modifier
                    .size(FoliaSpacing.sm + FoliaSize.panelLine)
                    .graphicsLayer { rotationZ = 45f }
                    .background(colors.accent.copy(alpha = 0.72f), RoundedCornerShape(FoliaSize.capsuleLineRadius)),
            )
            else -> Box(
                Modifier
                    .size(width = FoliaSize.scratchpadStripWidth, height = FoliaSpacing.xs)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(colors.primary.copy(alpha = 0.34f)),
            )
        }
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
    PanelTab.LOCAL -> PanelAction.TAB_LOCAL
    PanelTab.NAVI -> PanelAction.TAB_NAVI
    PanelTab.CONTROLS -> PanelAction.TAB_CONTROLS
    PanelTab.QUEUE -> PanelAction.TAB_QUEUE
    PanelTab.ACCOUNT -> PanelAction.TAB_ACCOUNT
}
