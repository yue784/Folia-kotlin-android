package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.Track
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.bravais.BravaisWallLocateState
import dev.folia.player.ui.feature.bravais.WallLocateButton
import dev.folia.player.ui.feature.capsule.PlayerCapsule
import dev.folia.player.ui.feature.chrome.LocalAppChrome
import dev.folia.player.ui.feature.playlist.PlaylistViewModel
import dev.folia.player.ui.feature.playlist.toPlaylistEntryRef
import dev.folia.player.ui.feature.walltools.WallToolsActionEntry
import dev.folia.player.ui.feature.walltools.WallToolsButton
import dev.folia.player.ui.feature.walltools.WallToolsDock
import dev.folia.player.ui.feature.walltools.WallToolsHelpRow
import dev.folia.player.ui.feature.walltools.WallToolsStandaloneButton
import dev.folia.player.ui.feature.walltools.WallToolsToggleEntry
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaBackdrop
import dev.folia.player.ui.kit.FoliaGlassBox
import dev.folia.player.ui.kit.FoliaSlotPicker
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.SubtitleSettings
import dev.folia.player.ui.feature.playerpanel.LyricSettingsSheet
import dev.folia.player.ui.feature.playerpanel.LyricSettingsTab
import dev.folia.player.ui.player.CapsuleBoundsHolder
import dev.folia.player.ui.player.LyricStylePickerSheet
import dev.folia.player.ui.player.LyricsTimelineSheet
import dev.folia.player.ui.player.monet.MonetLyricsViewModel
import dev.folia.player.ui.player.lyrics.rememberLyricClock
import dev.folia.player.ui.player.CapsuleSlotActions
import dev.folia.player.ui.player.CapsuleSlots
import dev.folia.player.ui.player.PlayerControlSlotSide
import dev.folia.player.ui.player.buildCapsuleSlots
import dev.folia.player.ui.player.controlSlotIcon
import dev.folia.player.ui.player.swapOrAssignSlot
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 底部播放胶囊 + 墙面工具面板 —— **全应用唯一的一套**。
 *
 * 与 major 的对应关系：`FloatingPlayerControls`（紧凑胶囊）挂在 App 层的 `AppOverlays` 上，
 * 任何一屏都在场；右下角的墙面工具按钮（`WallToolsButton`：独立 48dp 圆钮 + 左滑打开命令面板）
 * 与它上方的定位按钮、以及面板（`WallToolsButton`）与队列浮岛（`WallToolsQueueIsland`）是同一套。
 * 本端由各屏在自己的底部位置调用这个组件，但**组件自己是自足的**：播放器状态、墙面外观、主题生成、
 * 歌单保存、导航动作全部在内部取，调用方不需要（也不能）再传一套配置。
 *
 * 两种形态（[HomePlayerBarToolsMode]）：
 * - [HomePlayerBarToolsMode.Embedded]（默认，网格首页 / 集合页 / Lattice）：工具按钮继续作为播放胶囊
 *   右端的 40dp 挂件（sonnet 紧凑档的 docked 形态）；面板锚在胶囊右上方。其它页面保持原样。
 * - [HomePlayerBarToolsMode.Standalone]（Bravais 墙）：右下角独立 48dp 圆形工具按钮（点按开面板、向左滑
 *   打开命令面板），其正上方 40dp 圆形定位按钮（有当前曲且这一层参与定位时由 [wallLocate] 决定显示/点亮）。
 *   面板与浮岛整体让开定位按钮（底距 = 胶囊底 + 工具钮 48 + 间距 16 + 定位钮 40 + 12）。
 *
 * 取到的东西：
 * - `PlayerViewModel`：当前曲、队列、音量、队列重排（`reorder`）；
 * - `LibraryWallLookViewModel` + `SettingsViewModel`：「透光」三档与「海报聚焦叠色」开关、灯光；
 * - `ThemeViewModel`：快捷排第二格「主题」（为当前歌曲生成封面取色主题，对应 major `generate-theme`）；
 * - `PlaylistViewModel`：队列浮岛「存为本地歌单」；
 * - [LocalAppChrome]：应用外壳给的导航动作（打开设置 / 去队列拼贴 / 进播放页 / 命令面板）。
 *
 * [showWallLook] 只影响面板里那行「墙面外观」：网格主题没有墙，传 false 让这一行不出现，
 * 其余（快捷格、音量、叠色）照旧 —— 面板本身在任何一屏都完整可用。
 *
 * 面板与队列浮岛的开合状态集中在这里（`rememberSaveable`），不在 Dock 里：Dock 只在面板打开时进组合。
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
    /** Lattice 在队列页上时的去处格：主页（major `LatticeFocusButton` destination）。 */
    onGoHome: (() -> Unit)? = null,
    /** 面板附加行（Lattice 独有的「墙面形态」「切歌时自动聚焦」）。 */
    extraActions: List<WallToolsActionEntry> = emptyList(),
    extraToggles: List<WallToolsToggleEntry> = emptyList(),
    /** 覆盖默认的「操作提示」行（Lattice 用自己的帮助文案）。 */
    helpRowsOverride: List<WallToolsHelpRow>? = null,
    /** 工具按钮形态：网格 / Lattice 用内嵌（默认）；Bravais 墙传 [HomePlayerBarToolsMode.Standalone]。 */
    wallToolsMode: HomePlayerBarToolsMode = HomePlayerBarToolsMode.Embedded,
    /**
     * 定位正在播放的共享状态（仅 [HomePlayerBarToolsMode.Standalone] 用）：由屏幕创建后同时交给
     * `BravaisStage` 与这里 —— Stage 写「当前曲在不在墙上」并把镜头定位过去，这里画工具按钮上方的定位钮。
     * null = 不画定位按钮。
     */
    wallLocate: BravaisWallLocateState? = null,
    /**
     * 队列只读（外部舞台正在播放时只能点歌、不能编辑）：隐藏保存 / 清空 / 行动作 / 拖拽，浮岛头部挂锁。
     * 本端目前没有 major 的 `activePlaybackContext === 'stage'` 等价状态，保留给宿主接线；默认 false。
     */
    queueReadOnly: Boolean = false,
    /** 宿主窗口的背景录制句柄（玻璃胶囊 / 账户钮据此画真实模糊）；null = 退回兜底底色。 */
    backdrop: FoliaBackdrop? = null,
) {
    val chrome = LocalAppChrome.current
    val playerViewModel: PlayerViewModel = hiltViewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val wallLookViewModel: LibraryWallLookViewModel = hiltViewModel()
    val themeViewModel: ThemeViewModel = hiltViewModel()
    val playlistViewModel: PlaylistViewModel = hiltViewModel()

    // 本栏只订离散值（当前曲 / 队列下标 / 音量等）：整份 snapshot 每 50ms 发一次进度，
    // 直接 collect 会让整个工具条连同收起状态的面板 20Hz 重组。进度只落在内部播放条子组合里。
    val currentTrack by remember(playerViewModel) {
        playerViewModel.snapshot.map { it.currentTrack }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playerViewModel.snapshot.value.currentTrack)
    val queueIndex by remember(playerViewModel) {
        playerViewModel.snapshot.map { it.queueIndex }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playerViewModel.snapshot.value.queueIndex)
    val queue by playerViewModel.queue.collectAsStateWithLifecycle()
    val volume by playerViewModel.volume.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val themeGeneration by themeViewModel.generation.collectAsStateWithLifecycle()

    // 结构快照（清零进度）+ 独立进度 State：进度每 50ms 只推动胶囊里的进度条，不重组本栏与面板。
    val snapshotState = playerViewModel.snapshot.collectAsStateWithLifecycle()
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
    val positionState = remember { derivedStateOf { snapshotState.value.positionMs } }
    val favoriteIds by playerViewModel.favoriteIds.collectAsStateWithLifecycle()

    // 面板与队列浮岛的开合都提到这里：Dock 只在面板打开时进组合，状态放它里面会在关闭时丢掉。
    // 队列开合对应 major 的 `wallToolsQueueIslandOpen` 偏好——关掉面板再打开，浮岛仍随面板一起出现。
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    var pickerSide by remember { mutableStateOf<PlayerControlSlotSide?>(null) }
    // 歌词按钮的实际作用：时间轴弹层 / 字幕设置 / 歌词样式选择器（与播放页同一套弹层）。
    var timelineOpen by rememberSaveable { mutableStateOf(false) }
    var lyricSettingsTab by rememberSaveable { mutableStateOf<String?>(null) }
    var stylePickerOpen by rememberSaveable { mutableStateOf(false) }
    val monetLyricsViewModel: MonetLyricsViewModel = hiltViewModel()
    val monetLyricsState by monetLyricsViewModel.state.collectAsStateWithLifecycle()
    val monetLyricsReady = monetLyricsState as? MonetLyricsViewModel.State.Ready
    LaunchedEffect(currentTrack?.id) { monetLyricsViewModel.load(currentTrack) }
    val hasLyrics = monetLyricsReady?.lyrics?.lines?.isNotEmpty() == true
    val capsuleBounds = remember { CapsuleBoundsHolder() }
    var pickerAnchor by remember { mutableStateOf(Rect.Zero) }
    val posterTint = settings[POSTER_TINT_KEY] != "false"
    // 墙面灯光（`lattice_lights_on`，默认开）：与 MainActivity 放进 LocalWallLights 的是同一个键。
    val lightsOn = settings[WALL_LIGHTS_KEY] != "false"
    val hasCurrent = currentTrack != null

    // 胶囊槽位 / 快捷栏（与播放页共用同一套解析）。
    val primaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_PRIMARY],
        PlayerControlSlotAction.DEFAULT_PRIMARY,
    )
    val secondaryAction = PlayerControlSlotAction.resolve(
        settings[PlayerControlSlotAction.KEY_SECONDARY],
        PlayerControlSlotAction.DEFAULT_SECONDARY,
    )
    val openCommands: () -> Unit = { chrome?.openSearch?.invoke() }
    val openSettings: () -> Unit = { chrome?.openSettings?.invoke() }
    val openQueue: () -> Unit = { chrome?.openQueue?.invoke() }
    val slotActions = CapsuleSlotActions(
        onToggleLoop = playerViewModel::cycleRepeatMode,
        onPrevious = playerViewModel::previous,
        onNext = playerViewModel::next,
        onShuffle = playerViewModel::shuffle,
        canShuffle = queue.size > 1 && !queueReadOnly,
        onLike = { track -> playerViewModel.toggleFavorite(track.id) },
        canLike = playerViewModel::canLike,
        // 非播放页的「打开界面」动作统一交给命令面板（对齐上游把槽位动作转成 invokeCommandById）。
        onOpenVolume = openCommands,
        onOpenQueue = openCommands,
        onOpenSongWall = openQueue,
        songWallEnabled = showQueueDestination,
        onOpenSleepTimer = openCommands,
        onLocate = {},
        locateEnabled = false,
        onToggleTimeline = { timelineOpen = true },
        hasLyrics = hasLyrics,
        onMarkMoment = {},
        canMarkMoment = false,
        onAddToPlaylist = openCommands,
        onOpenSubtitles = { lyricSettingsTab = LyricSettingsTab.SUBTITLE.name },
        onOpenLyricStyle = { stylePickerOpen = true },
    )
    val capsuleSlots: CapsuleSlots = buildCapsuleSlots(
        snapshot = snapshot,
        favoriteIds = favoriteIds,
        settings = settings,
        actions = slotActions,
        touch = true,
    )

    val standalone = wallToolsMode == HomePlayerBarToolsMode.Standalone
    // 横屏挖孔安全区：独立形态下按钮列在胶囊右边，这里把屏宽两侧的 displayCutout 让出来
    // （胶囊与工具按钮一起让；面板/浮岛用同一份「右留白」对齐，见 Dock 的 endInset）。
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val cutoutRightDp = with(density) {
        WindowInsets.displayCutout.getRight(density, layoutDirection).toDp()
    }
    // 独立模式下定位按钮是否真的画出来：Stage 写的 visible（当前曲存在且这一层参与定位）。
    val locateShown = standalone && wallLocate?.visible == true
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // 面板底边到屏幕底边的距离：
    // - 内嵌：胶囊 56 + 底留白 8 + 间距 24 = 88（原有行为）；
    // - 独立：底留白 8 + 工具钮 48 + 间距 16，上面若画着定位钮再让 12 + 40。
    //   （major `.lattice-tools-stack { bottom: 64px }` / `.has-above { bottom: 116px }` 相对按钮根节点。）
    val dockBottom: Dp = if (standalone) {
        navBottom + STANDALONE_BUTTON_BOTTOM + ToolButtonSize + STACK_GAP_ABOVE_BUTTON +
            if (locateShown) LocateGap + LocateButtonSize else 0.dp
    } else {
        navBottom + DOCK_BOTTOM
    }

    // 内嵌形态的工具按钮：40dp，占胶囊右端挂件位（网格页 / Lattice 保持原样）。
    val embeddedTrailing: (@Composable () -> Unit)? = if (standalone) {
        null
    } else {
        {
            WallToolsButton(
                open = toolsOpen,
                onClick = { toolsOpen = !toolsOpen },
            )
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            // 横屏挖孔：把左右安全区让出来（竖屏 / 无挖孔时为 0，不改变原布局）。
            .then(
                if (standalone) {
                    Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                } else {
                    Modifier
                },
            ),
        // 底对齐：独立模式下工具钮与胶囊底边对齐（定位钮往上面长），内嵌模式等价于原来的居中。
        verticalAlignment = Alignment.Bottom,
    ) {
        HomePlayerBarPlayback(
            playerViewModel = playerViewModel,
            snapshot = snapshot,
            positionState = positionState,
            slots = capsuleSlots,
            settings = settings,
            onOpenPlayer = onOpenPlayer,
            onOpenCommands = openCommands,
            onSlotLongPress = {
                pickerAnchor = capsuleBounds.bounds
                pickerSide = it
            },
            forceExpanded = pickerSide != null,
            onBoundsChange = {
                capsuleBounds.bounds = it
                if (pickerSide != null) pickerAnchor = it
            },
            companion = embeddedTrailing,
            backdrop = backdrop,
            modifier = Modifier.weight(1f),
        )
        if (onOpenAccount != null) {
            Spacer(Modifier.width(10.dp))
            AccountOrb(
                avatarUrl = accountAvatarUrl,
                signedIn = accountSignedIn,
                onClick = onOpenAccount,
                backdrop = backdrop,
                // 40dp 圆钮在 56dp 胶囊里竖直居中（底对齐 + 上移 8），行高变高（独立模式带定位钮）时仍跟着胶囊。
                modifier = Modifier.offset(y = (-8).dp),
            )
        }
        if (standalone) {
            Spacer(Modifier.width(12.dp))
            Column(
                // 与 major `.lattice-tools.has-above` 一样右对齐（align-items: flex-end）：定位钮与工具钮右缘对齐。
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(LocateGap),
            ) {
                wallLocate?.takeIf { locateShown }?.let { locate ->
                    WallLocateButton(
                        isHere = locate.isHere,
                        onClick = { locate.locate() },
                        backdrop = backdrop,
                    )
                }
                WallToolsStandaloneButton(
                    open = toolsOpen,
                    onClick = { toolsOpen = !toolsOpen },
                    backdrop = backdrop,
                    onSlide = {
                        // 向左滑：收起面板、打开命令面板（major `openCommandPalette`）。
                        toolsOpen = false
                        chrome?.openSearch?.invoke()
                    },
                )
            }
        }
    }

    pickerSide?.let { side ->
        FoliaSlotPicker(
            title = if (side == PlayerControlSlotSide.PRIMARY) "左侧按钮" else "右侧按钮",
            current = if (side == PlayerControlSlotSide.PRIMARY) primaryAction else secondaryAction,
            other = if (side == PlayerControlSlotSide.PRIMARY) secondaryAction else primaryAction,
            iconFor = { action ->
                controlSlotIcon(
                    action,
                    snapshot.repeatMode,
                    liked = snapshot.currentTrack?.id?.let { favoriteIds.contains(it) } == true,
                )
            },
            labelFor = { it.label },
            onSelect = { action ->
                swapOrAssignSlot(side, action, primaryAction, secondaryAction, settingsViewModel::set)
                pickerSide = null
            },
            onOpenSettings = {
                pickerSide = null
                openSettings()
            },
            onDismiss = { pickerSide = null },
            anchorBounds = pickerAnchor,
        )
    }

    if (timelineOpen) {
        val timelineClock = rememberLyricClock(
            positionMs = snapshotState.value.positionMs,
            playing = snapshotState.value.status == PlaybackStatus.PLAYING,
            audioClock = playerViewModel.lyricClock,
        )
        LyricsTimelineSheet(
            lyrics = monetLyricsReady?.lyrics,
            clock = timelineClock,
            onSeek = { playerViewModel.seekTo(it) },
            onDismiss = { timelineOpen = false },
        )
    }

    if (stylePickerOpen) {
        val currentStyle = remember(settings) { LyricVisualStyle.fromKey(settings[LyricStyleKeys.STYLE]) }
        LyricStylePickerSheet(
            current = currentStyle,
            onSelect = { style -> settingsViewModel.set(LyricStyleKeys.STYLE, style.key) },
            onOpenMore = {
                stylePickerOpen = false
                lyricSettingsTab = LyricSettingsTab.STYLE.name
            },
            onDismiss = { stylePickerOpen = false },
        )
    }

    lyricSettingsTab?.let { tab ->
        val initial = LyricSettingsTab.entries.firstOrNull { it.name == tab } ?: LyricSettingsTab.STYLE
        val lyricStyle = remember(settings) { LyricVisualStyle.fromKey(settings[LyricStyleKeys.STYLE]) }
        val monetVisuals = remember(settings) { MonetVisuals.fromSettings(settings) }
        val styleSettings = remember(settings) { LyricStyleSettings.fromSettings(settings) }
        val subtitleSettings = remember(settings) { SubtitleSettings.fromSettings(settings) }
        LyricSettingsSheet(
            initialTab = initial,
            visuals = monetVisuals,
            style = lyricStyle,
            styleSettings = styleSettings,
            onSetting = settingsViewModel::set,
            onDismiss = { lyricSettingsTab = null },
            subtitle = subtitleSettings,
        )
    }

    if (toolsOpen) {
        // 队列行的「下一首播放 / 移到末尾 / 移除 / 清空」与拖拽重排全部走 PlayerViewModel
        // （`reorder` 已在 PlayerViewModel 暴露；点行播放走 `playQueueAt` = QueueController.playAt，
        // 注意不能用曲库下标的 `playAt`，也不该用会重装队列的 `playQueue`）。
        val canSaveQueue = !queueReadOnly && hasCurrent && queue.any { it.toPlaylistEntryRef() != null }
        val saveQueueAsPlaylist: (String) -> Unit = { name ->
            val refs = queue.mapNotNull { it.toPlaylistEntryRef() }
            if (refs.isNotEmpty()) {
                playlistViewModel.createWithEntries(name, refs)
            }
        }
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
            currentIndex = queueIndex,
            canShuffle = !queueReadOnly && queue.size > 1,
            hasCurrent = hasCurrent,
            onDismiss = { toolsOpen = false },
            onShuffle = playerViewModel::shuffle,
            onPlayAt = playerViewModel::playQueueAt,
            onMoveToNext = playerViewModel::moveToNext,
            onMoveToEnd = playerViewModel::moveToEnd,
            onRemoveAt = playerViewModel::removeAt,
            onMove = playerViewModel::reorder,
            onClearQueue = playerViewModel::clearQueue,
            onOpenPlayer = onOpenPlayer,
            onOpenQueue = if (showQueueDestination) chrome?.openQueue else null,
            onGoHome = onGoHome,
            extraActions = extraActions,
            extraToggles = extraToggles,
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
            themeBusy = themeGeneration.generating,
            canGenerateTheme = hasCurrent,
            onGenerateTheme = { themeViewModel.generateCurrentSongTheme() },
            canSaveQueue = canSaveQueue,
            onSaveQueueAsPlaylist = if (canSaveQueue) saveQueueAsPlaylist else null,
            queueReadOnly = queueReadOnly,
            helpRows = helpRowsOverride ?: if (showWallLook) WALL_HELP_ROWS else PANEL_HELP_ROWS,
            bottomInset = dockBottom,
            // 与独立形态工具的右缘对齐：默认 16 + 右侧挖孔安全区（Popup 是独立窗口，拿不到宿主 insets）。
            endInset = 16.dp + cutoutRightDp,
        )
    }
}

/**
 * 播放条本体：全应用统一的一套底部胶囊（与播放页同一个 [PlayerCapsule]，非播放页路径）。
 * 进度只由 [positionState] 推进，结构快照 [snapshot] 已清零进度；外层工具区 / 面板不跟着重组。
 */
@Composable
private fun HomePlayerBarPlayback(
    playerViewModel: PlayerViewModel,
    snapshot: PlaybackSnapshot,
    positionState: androidx.compose.runtime.State<Long>,
    slots: CapsuleSlots,
    settings: Map<String, String>,
    onOpenPlayer: () -> Unit,
    onOpenCommands: () -> Unit,
    onSlotLongPress: (PlayerControlSlotSide) -> Unit,
    forceExpanded: Boolean,
    onBoundsChange: (Rect) -> Unit,
    modifier: Modifier = Modifier,
    companion: (@Composable () -> Unit)? = null,
    backdrop: FoliaBackdrop? = null,
) {
    var offset by remember { mutableStateOf(settings["player_bottom_bar_offset"]?.toFloatOrNull() ?: 0f) }
    PlayerCapsule(
        track = snapshot.currentTrack,
        snapshot = snapshot,
        positionState = positionState,
        loadCover = playerViewModel::loadCover,
        onPlayPause = playerViewModel::togglePlayback,
        onNext = playerViewModel::next,
        onPrevious = playerViewModel::previous,
        onSeek = playerViewModel::seekTo,
        onOpenCommands = onOpenCommands,
        onTapCapsule = onOpenPlayer,
        isPlayerScreen = false,
        autoExpandOnPause = false,
        forceExpanded = forceExpanded,
        primarySlot = slots.primary,
        secondarySlot = slots.secondary,
        quickActions = slots.quickActions,
        onQuickAction = { slot -> if (slot.enabled) slot.onClick() },
        onSlotLongPress = onSlotLongPress,
        hideProgress = settings["hide_player_progress_bar"] == "true",
        alwaysShowSwitchButtons = settings["always_show_track_switch_buttons"] == "true",
        companion = companion,
        initialOffsetDp = offset,
        onOffsetSettled = { offset = it },
        onBoundsChange = onBoundsChange,
        backdrop = backdrop,
        modifier = modifier,
    )
}

/**
 * HomePlayerBar 的墙面工具按钮形态。
 *
 * - [Embedded]：40dp 图标钮塞在播放胶囊右端挂件位（网格首页 / 集合页 / Lattice；原行为）。
 * - [Standalone]：右下角独立 48dp 圆形工具钮 + 正上方 40dp 定位钮（Bravais 墙；对齐 major 的
 *   `SlideActionButton` 非 docked 形态与 `.lattice-tools.has-above`）。
 */
enum class HomePlayerBarToolsMode { Embedded, Standalone }

/** 与 Lattice 页面读同一个键（`Lattice.tsx` 的 `lattice_poster_tint`，默认开）。 */
private const val POSTER_TINT_KEY = "lattice_poster_tint"

/** 墙面灯光（sonnet `LATTICE_LIGHTS_ON_KEY`，默认开）。 */
private const val WALL_LIGHTS_KEY = "lattice_lights_on"

/**
 * 内嵌形态：面板底边到胶囊**底边**的距离。
 *
 * = 胶囊高 56 + 底留白 8 + 间距 24。前两项（64）只是「面板底边贴到胶囊顶边」，
 * 真机上因为胶囊的圆角与投影，视觉上会压住胶囊上半截，所以再抬 24dp 留出缝。
 */
private val DOCK_BOTTOM = 88.dp

// 独立形态的数值（对齐 major WallToolsButton.css / bottomDock.css）：
// 工具钮 48、距屏幕底（HomePlayerBar 调用方的底留白）8、定位钮 40、与工具钮间距 12、
// 面板/浮岛到按钮根的间距 16。
private val STANDALONE_BUTTON_BOTTOM = 8.dp
private val ToolButtonSize = 48.dp
private val LocateButtonSize = 40.dp
private val LocateGap = 12.dp
private val STACK_GAP_ABOVE_BUTTON = 16.dp

/**
 * 「操作提示」的行：这一端是纯触屏，右边标签放的是手势而不是键位（sonnet 的 kbd）。
 * 只写本端真实有的交互 —— 墙的单指拖动 / 双指捏合、点按展开、定位钮、左滑工具钮开命令面板。
 */
private val WALL_HELP_ROWS = listOf(
    WallToolsHelpRow("移动墙面", "单指拖动"),
    WallToolsHelpRow("缩放墙面", "双指捏合"),
    WallToolsHelpRow("展开 / 播放", "点按卡片"),
    WallToolsHelpRow("定位正在播放", "点按定位钮"),
    WallToolsHelpRow("打开命令面板", "左滑工具钮"),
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
    backdrop: FoliaBackdrop? = null,
) {
    val colors = FoliaTheme.colors
    val avatar by produceState<Bitmap?>(initialValue = null, key1 = avatarUrl) {
        // 头像只有远端 URL：直接走共享 CoverRepository（D4 同一份缓存/去重）。
        value = avatarUrl?.takeIf { it.isNotBlank() }?.let { CoverRepository.loadUrl(it, 128) }
    }
    // 与 `SlideActionButton` 同一档：`backdrop-blur-md` + 暗 `bg-black/40` / 日 `bg-white/70`。
    FoliaGlassBox(
        backdrop = backdrop,
        blurRadius = FoliaPanelColors.ROUND_BLUR_DP.dp,
        fill = if (colors.isDark) {
            FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.ROUND_ALPHA_DARK)
        } else {
            FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.ROUND_ALPHA_LIGHT)
        },
        fallbackFill = if (colors.isDark) FoliaPanelColors.solidDark else FoliaPanelColors.solidLight,
        shape = CircleShape,
        borderColor = if (signedIn) colors.accent.copy(alpha = 0.55f) else {
            if (colors.isDark) FoliaPanelColors.edgeDark else FoliaPanelColors.edgeLight
        },
        borderWidth = 1.dp,
        shadowElevation = 8.dp,
        shadowColor = Color.Black.copy(alpha = 0.24f),
        modifier = modifier.size(ORB_SIZE).foliaClickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
}

private val ORB_SIZE = 40.dp
