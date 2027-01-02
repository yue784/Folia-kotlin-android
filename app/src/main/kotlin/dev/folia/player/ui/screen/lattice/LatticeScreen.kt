package dev.folia.player.ui.screen.lattice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LatticeWallForm
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.SubtitleSettings
import dev.folia.domain.model.WordColor
import dev.folia.domain.model.forMode
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.bravais.LocalBravaisHandoffIncoming
import dev.folia.player.ui.feature.bravais.rememberBravaisWallLocateState
import dev.folia.player.ui.feature.chrome.LocalAppChrome
import dev.folia.player.ui.feature.walltools.WallToolsActionEntry
import dev.folia.player.ui.feature.walltools.WallToolsHelpRow
import dev.folia.player.ui.feature.walltools.WallToolsToggleEntry
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.foliaBackdropSource
import dev.folia.player.ui.kit.rememberFoliaBackdrop
import dev.folia.player.ui.player.CapsuleSlotActions
import dev.folia.player.ui.screen.home.HomePlayerBar
import dev.folia.player.ui.screen.home.HomePlayerBarToolsMode
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.settings.ThemeViewModel
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalWallLights
import dev.folia.player.ui.theme.resolveTheme
import kotlin.math.roundToInt

/**
 * 队列拼贴墙（对齐 major `Lattice.tsx`）：
 * 两态形态（海报墙 / 电台墙），根层负责背景、噪点、暗角、灯光与交接期的透明。
 * 底部胶囊、工具面板与定位钮是全应用同一套 [HomePlayerBar]（与 Bravais 墙同样用独立工具钮形态）。
 */
@Composable
fun LatticeScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    lyricsViewModel: LatticeLyricsViewModel = hiltViewModel(),
    themeViewModel: ThemeViewModel = hiltViewModel(),
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    onOpenPlayer: () -> Unit = {},
    onGoHome: (() -> Unit)? = null,
) {
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val snapshotState = viewModel.snapshot.collectAsStateWithLifecycle()
    // 与 HomePlayerBar / PlayerScreen 一致：结构快照清零进度，进度单独走 positionState。
    // 进度 50ms 一跳只推动控制条/进度条，不重组整页与两面墙。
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
    val fm by viewModel.fm.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val lyricsState by lyricsViewModel.state.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val realtime = viewModel.realtimeFrame

    // 主题：与播放页同一套解析（基础明暗 + 双主题覆盖 + 生成主题来源）。
    val themeMode by themeViewModel.mode.collectAsStateWithLifecycle()
    val activeSource by themeViewModel.activeSource.collectAsStateWithLifecycle()
    val overrideDualTheme by themeViewModel.overrideDualTheme.collectAsStateWithLifecycle()
    val generation by themeViewModel.generation.collectAsStateWithLifecycle()
    val baseTheme = resolveTheme(themeMode)
    val activeTheme = overrideDualTheme
        ?.forMode(isDark = baseTheme.isDark, id = activeSource.name.lowercase())
        ?: baseTheme

    val reducedMotion = LocalReducedMotion.current
    val lightsOn = LocalWallLights.current
    val incoming = LocalBravaisHandoffIncoming.current
    val chrome = LocalAppChrome.current

    // ---- 设置（对应 Lattice.tsx 根上的那些开关）----
    val form = if (fm != null) LatticeWallForm.RADIO else LatticeWallForm.fromId(settings["lattice_wall_form"])
    val isRadio = form == LatticeWallForm.RADIO
    val isDaylight = !activeTheme.isDark
    val vignette = settings["lattice_vignette"] != "false"
    val tintEnabled = settings["lattice_poster_tint"] != "false"
    val tintUseCustomColor = settings["lattice_poster_tint_custom_color"] == "true"
    val tintIntensity = settings["lattice_poster_tint_intensity"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.5f
    val fallbackAccent = activeTheme.accent.toComposeColor()
    val tintColor = if (tintUseCustomColor) {
        parseTintHex(settings["lattice_poster_tint_color"], fallbackAccent)
    } else {
        fallbackAccent
    }
    val badgeCurrentOnly = settings["lattice_badge_current_only"] == "true"
    val autoFocus = settings["lattice_auto_focus_on_song_change"] != "false"

    // ---- 歌词 / 词色 / 字幕（LatticeLyrics 的输入）----
    val subtitleSettings = remember(settings) { SubtitleSettings.fromSettings(settings) }
    val keywordColoringEnabled = remember(settings) { MonetVisuals.fromSettings(settings).keywordColoringEnabled }
    val wordColors: List<WordColor> = activeTheme.wordColors
    val parsedLyrics = (lyricsState as? LatticeLyricsState.Ready)?.lyrics
    val lyricsEmpty = lyricsState is LatticeLyricsState.Empty

    val currentTrack = snapshot.currentTrack
    val currentIndex = currentTrack?.let { current -> queue.indexOfFirst { it.id == current.id } } ?: -1
    val currentTile = remember(queue, currentIndex) {
        if (currentIndex in queue.indices) {
            buildLatticeTiles(queue, currentIndex).firstOrNull { it.section == LatticeTileSection.NOW }
        } else {
            null
        }
    }
    val tiles = remember(queue, currentIndex) { buildLatticeTiles(queue, currentIndex) }

    // 歌词只跟当前曲目走。
    LaunchedEffect(currentTrack?.id) { lyricsViewModel.load(currentTrack) }

    // 连续音频时钟：给逐字歌词 / 进度读数用的逐帧 State。
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(viewModel) {
        while (true) {
            withFrameNanos {
                val next = viewModel.lyricClock.positionMs()
                if (next != clock.longValue) clock.longValue = next
            }
        }
    }

    // 定位：与 Bravais 墙同一个共享状态（HomePlayerBar 画按钮，两面墙读 attempt 定位）。
    val locateState = rememberBravaisWallLocateState()
    locateState.visible = currentTrack != null && queue.isNotEmpty()
    locateState.isHere = currentTrack != null && queue.any { it.id == currentTrack.id }
    val locateNonce = locateState.attempt

    val playing = snapshot.status == PlaybackStatus.PLAYING

    // 回调统一用稳定引用：LatticeScreen 重组时不连累整面墙跟着重组。
    val onPlay: (LatticeTileUi) -> Unit = remember(viewModel) {
        { tile -> viewModel.playQueueAt(tile.queueIndex) }
    }
    val onTogglePlayback: () -> Unit = remember(viewModel) { { viewModel.togglePlayback() } }
    val onSeek: (Long) -> Unit = remember(viewModel) { { ms -> viewModel.seekTo(ms) } }
    val openPlayerLatest = rememberUpdatedState(onOpenPlayer)
    val onOpenPlayerStable: () -> Unit = remember { { openPlayerLatest.value() } }
    val backLatest = rememberUpdatedState(onBack)
    val onBackStable: () -> Unit = remember { { backLatest.value() } }
    val playingLatest = rememberUpdatedState(playing)
    val loadCoverStable = remember(viewModel) { viewModel::loadCover }
    // 展开中的当前卡双击 = 只「继续播」，从不暂停。
    val onPlayFromWallResumeOnly: (LatticeTileUi) -> Unit = remember(viewModel) {
        { if (!playingLatest.value) viewModel.togglePlayback() }
    }
    // 双击已有动作（Lattice.tsx `wall.onPlayFromWall`）：正在播那张只「继续播」，从不暂停；其余卡播放。
    val onPlayFromWall: (LatticeTileUi) -> Unit = remember(viewModel) {
        { tile ->
            if (tile.section == LatticeTileSection.NOW) {
                if (!playingLatest.value) viewModel.togglePlayback()
            } else {
                viewModel.playQueueAt(tile.queueIndex)
            }
        }
    }

    // 电台墙可见且在播时开启实时频谱采样，离开时关掉。
    DisposableEffect(isRadio, playing) {
        viewModel.setBeatVisualizerActive(isRadio && playing)
        onDispose { viewModel.setBeatVisualizerActive(false) }
    }

    // 展开卡控制条的槽位动作（与 HomePlayerBar 的槽位接法保持同一套；面板类动作统一走命令面板）。
    val openCommands: () -> Unit = { chrome?.openSearch?.invoke() }
    val slotActions = remember(queue.size, favoriteIds, parsedLyrics != null, chrome, locateState) {
        CapsuleSlotActions(
            onToggleLoop = viewModel::cycleRepeatMode,
            onPrevious = viewModel::previous,
            onNext = viewModel::next,
            onShuffle = viewModel::shuffle,
            canShuffle = queue.size > 1,
            onLike = { viewModel.toggleFavorite(it.id) },
            canLike = viewModel::canLike,
            onOpenVolume = openCommands,
            onOpenQueue = openCommands,
            onOpenSongWall = openCommands,
            songWallEnabled = false,
            onOpenSleepTimer = openCommands,
            onLocate = { locateState.locate() },
            locateEnabled = currentTrack != null,
            onToggleTimeline = openCommands,
            hasLyrics = parsedLyrics != null,
            onMarkMoment = {},
            canMarkMoment = false,
            onAddToPlaylist = openCommands,
            onOpenSubtitles = openCommands,
            onOpenLyricStyle = openCommands,
        )
    }

    // Lattice 独有的面板条目（major `LatticeFocusButton`）：墙面形态 + 切歌时自动聚焦。
    val extraActions = remember(isRadio, fm != null) {
        listOf(
            WallToolsActionEntry(
                icon = FoliaIcons.GalleryHorizontal,
                label = "墙面形态",
                value = if (isRadio) "电台墙" else "海报墙",
                enabled = fm == null,
                keepOpen = true,
                onClick = {
                    if (fm == null) {
                        settingsViewModel.set("lattice_wall_form", if (isRadio) "poster" else "radio")
                    }
                },
            ),
        )
    }
    val extraToggles = remember(isRadio, autoFocus) {
        if (isRadio) {
            emptyList()
        } else {
            listOf(
                WallToolsToggleEntry(
                    icon = FoliaIcons.Focus,
                    label = "切歌时自动聚焦",
                    checked = autoFocus,
                    onToggle = { next ->
                        settingsViewModel.set("lattice_auto_focus_on_song_change", if (next) "true" else "false")
                    },
                ),
            )
        }
    }
    // 帮助文案对照 major `LatticeFocusButton.tsx` + zh-CN（`home.latticeHelp*` / `home.latticeRadioHelp*`）。
    val helpRows = remember(isRadio) {
        if (isRadio) {
            listOf(
                WallToolsHelpRow("单击一张卡把它带到正中，双击正中那张播放（私人 FM 下仍在电台里播放）", "返回"),
                WallToolsHelpRow("← →、拖动或滚轮浏览卡片，Enter 播放正中那张"),
                WallToolsHelpRow("退出 Lattice", "Ctrl + B"),
            )
        } else {
            listOf(
                WallToolsHelpRow("Enter 展开选中歌曲，再次 Enter 播放", "返回"),
                WallToolsHelpRow("方向键移动选中，双指捏合或 +/- 缩放（0 复位）"),
                WallToolsHelpRow("打开命令面板以进行操作", "S"),
                WallToolsHelpRow("退出 Lattice", "Ctrl + B"),
            )
        }
    }

    val backdrop = rememberFoliaBackdrop()
    val baseBackground = activeTheme.background.toComposeColor()
    // wall.css `.is-daylight.is-lights-out` 根节点 `box-shadow: inset 0 0 0 100vmax rgb(0 0 0 / 92%)`：
    // 压暗的是卡与卡之间的缝（根背景），卡片自身的熄灯层由两面墙各自画。
    val rootBackground = if (incoming) {
        Color.Transparent
    } else if (!lightsOn) {
        lerp(baseBackground, Color.Black, 0.92f)
    } else {
        baseBackground
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(rootBackground),
    ) {
        Box(Modifier.fillMaxSize().foliaBackdropSource(backdrop)) {
            // 海报墙有两团氛围光；电台墙只换底色（氛围都在 RadioBackdrop 里）。噪点两种形态都有。
            // 切换形态时淡入淡出，避免氛围光突然闪灭。
            val ambientAlpha by animateFloatAsState(
                targetValue = if (!isRadio && !incoming) 1f else 0f,
                animationSpec = tween(240),
                label = "lattice-ambient-alpha",
            )
            if (ambientAlpha > 0.001f) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = ambientAlpha }) {
                    LatticeAmbientLight(activeTheme)
                }
            }
            if (!incoming) {
                LatticeNoise(isDaylight = isDaylight)
            }

            if (queue.isEmpty()) {
                LatticeEmpty()
            } else {
                // 与上游 Lattice.tsx 一致：两形态直接切换；跨屏过渡由 MainActivity 的
                // 逐格翻牌交接（Bravais ↔ Lattice）与墙自身入场波次承接，不再叠一层 crossfade。
                when (form) {
                    LatticeWallForm.POSTER -> LatticePosterWall(
                        tiles = tiles,
                        currentTile = currentTile,
                        currentTrack = currentTrack,
                        snapshotState = snapshotState,
                        positionState = positionState,
                        clock = clock,
                        settings = settings,
                        activeTheme = activeTheme,
                        subtitleSettings = subtitleSettings,
                        lyrics = parsedLyrics,
                        wordColors = wordColors,
                        keywordColoringEnabled = keywordColoringEnabled,
                        reducedMotion = reducedMotion,
                        favoriteIds = favoriteIds,
                        slotActions = slotActions,
                        wallLook = wallLook,
                        locateState = locateState,
                        loadCover = loadCoverStable,
                        // 点卡：切到队列里的那一首（不重建队列；FM 期间也不打断电台续歌）。
                        onPlay = onPlay,
                        onPlayFromWall = onPlayFromWall,
                        onToggleFavorite = { id -> viewModel.toggleFavorite(id) },
                        onTogglePlayback = onTogglePlayback,
                        onSeek = onSeek,
                        onOpenPlayer = onOpenPlayerStable,
                        onBack = onBackStable,
                        modifier = Modifier.fillMaxSize(),
                    )

                    LatticeWallForm.RADIO -> LatticeRadioWall(
                        tiles = tiles,
                        currentTile = currentTile,
                        currentTrack = currentTrack,
                        snapshotState = snapshotState,
                        positionState = positionState,
                        clock = clock,
                        settings = settings,
                        activeTheme = activeTheme,
                        subtitleSettings = subtitleSettings,
                        lyrics = parsedLyrics,
                        wordColors = wordColors,
                        keywordColoringEnabled = keywordColoringEnabled,
                        reducedMotion = reducedMotion,
                        isDaylight = isDaylight,
                        lightsOn = lightsOn,
                        posterTintEnabled = tintEnabled,
                        posterTintUseCustomColor = tintUseCustomColor,
                        posterTintColor = tintColor,
                        posterTintIntensity = tintIntensity,
                        isFm = fm != null,
                        // 私人 FM 的下一首属于电台，永远遮住；普通队列才看设置（Lattice.tsx `hidesUpcoming`）。
                        hidesUpcoming = fm != null || settings["lattice_radio_hide_upcoming"] == "true",
                        // 列表循环时队尾接回队首；FM 永不绕圈（Lattice.tsx `wrapsAround`）。
                        wrapsAround = fm == null && snapshot.repeatMode == RepeatMode.ALL,
                        favoriteIds = favoriteIds,
                        slotActions = slotActions,
                        realtime = realtime,
                        loadCover = loadCoverStable,
                        onPlay = onPlay,
                        onPlayFromWall = onPlayFromWall,
                        onPlayFromWallResumeOnly = onPlayFromWallResumeOnly,
                        onTogglePlayback = onTogglePlayback,
                        onSeek = onSeek,
                        onOpenPlayer = onOpenPlayerStable,
                        onBack = onBackStable,
                        playing = playing,
                        locateNonce = locateNonce,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // 交接翻进期间先不画暗角与顶部 chrome，免得盖住离开侧正在翻出的卡面。
            if (!incoming) {
                if (vignette && queue.isNotEmpty()) {
                    LatticeVignette(isDaylight = isDaylight)
                }

                val topPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                LatticeBackButton(
                    onBack = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 16.dp, top = topPad + 14.dp),
                )
            }
        }

        // 私人 FM 起播失败（未登录 / 会员 / 网络）：说明一句就收，不让它一直压在墙上。
        fm?.error?.let { message ->
            LaunchedEffect(message) {
                kotlinx.coroutines.delay(4000)
                viewModel.clearFmError()
            }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp, start = FoliaSpacing.md, end = FoliaSpacing.md)
                    .background(
                        color = FoliaTheme.colors.surfaceVariant.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(FoliaRadius.lg),
                    )
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            ) {
                Text(
                    text = message,
                    color = FoliaTheme.colors.primary,
                    fontSize = FoliaType.row,
                    textAlign = TextAlign.Center,
                )
            }
        }

        if (queue.isNotEmpty()) {
            // 全应用同一套底部胶囊 + 工具面板（与 Bravais 墙一样：独立 48dp 工具钮 + 上方定位钮）。
            // 已经在队列页上，所以面板里不画「去队列拼贴」那一格，去处格换「主页」。
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                backdrop = backdrop,
                showQueueDestination = false,
                wallToolsMode = HomePlayerBarToolsMode.Standalone,
                wallLocate = locateState,
                onGoHome = onGoHome,
                extraActions = extraActions,
                extraToggles = extraToggles,
                helpRowsOverride = helpRows,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
            )
        }
    }
}

/* ------------------------------------------------------------------------------------------------
 * 根层装饰（对齐 Lattice.css 的 `.lattice-root` 背景 / 噪点 / 暗角）
 * ---------------------------------------------------------------------------------------------- */

/** 两团氛围光：左上强调色、右下次色（`radial-gradient(circle at …)`）。底色由根节点背景承担。 */
@Composable
private fun LatticeAmbientLight(theme: DomainFoliaTheme) {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        fun farthestCorner(cx: Float, cy: Float): Float {
            val dx = maxOf(cx, w - cx)
            val dy = maxOf(cy, h - cy)
            return kotlin.math.hypot(dx, dy)
        }
        // wall.css：accent 16% → 透明 @29%；secondary 20% → 透明 @32%。
        val accent = theme.accent.toComposeColor()
        val c1 = Offset(w * 0.14f, h * 0.12f)
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to accent.copy(alpha = 0.16f),
                    0.29f to accent.copy(alpha = 0f),
                    1f to accent.copy(alpha = 0f),
                ),
                center = c1,
                radius = farthestCorner(c1.x, c1.y),
            ),
        )
        val secondary = theme.secondary.toComposeColor()
        val c2 = Offset(w * 0.86f, h * 0.82f)
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to secondary.copy(alpha = 0.20f),
                    0.32f to secondary.copy(alpha = 0f),
                    1f to secondary.copy(alpha = 0f),
                ),
                center = c2,
                radius = farthestCorner(c2.x, c2.y),
            ),
        )
    }
}

/** 噪点层：一块随机灰度小图平铺 + soft-light（`.lattice-root::after`）。 */
@Composable
private fun LatticeNoise(isDaylight: Boolean) {
    val noise = remember {
        val size = 128
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val rng = java.util.Random(LATTICE_SEED)
        for (i in pixels.indices) {
            val v = 96 + rng.nextInt(96)
            pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        bitmap.asImageBitmap()
    }
    val alpha = if (isDaylight) 0.07f else 0.13f
    Canvas(Modifier.fillMaxSize()) {
        val tile = 128.dp.toPx().coerceAtLeast(16f)
        val dst = tile.roundToInt()
        var y = 0
        while (y < size.height.toInt()) {
            var x = 0
            while (x < size.width.toInt()) {
                drawImage(
                    image = noise,
                    dstOffset = IntOffset(x, y),
                    dstSize = IntSize(dst, dst),
                    alpha = alpha,
                    blendMode = BlendMode.Softlight,
                    filterQuality = FilterQuality.Low,
                )
                x += dst
            }
            y += dst
        }
    }
}

/** 暗角：中心透明到边缘压暗（`.has-vignette::before`）。 */
@Composable
private fun LatticeVignette(isDaylight: Boolean) {
    Canvas(Modifier.fillMaxSize()) {
        val radius = kotlin.math.hypot(size.width, size.height) / 2f
        val edge = if (isDaylight) 0.16f else 0.52f
        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to Color.Black.copy(alpha = 0f),
                    0.78f to Color.Black.copy(alpha = 0f),
                    1f to Color.Black.copy(alpha = edge),
                ),
                center = Offset(size.width / 2f, size.height / 2f),
                radius = radius,
            ),
        )
    }
}

/** 空队列（`.lattice-empty`）：居中两行说明，无图标。 */
@Composable
private fun LatticeEmpty() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Text(
            text = "队列是空的",
            color = FoliaTheme.colors.primary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.72.sp,
        )
        Text(
            text = "开始播放任意歌曲后，队列会在这里铺开。",
            color = FoliaTheme.colors.primary.copy(alpha = 0.5f),
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 9.dp),
        )
    }
}

private const val LATTICE_SEED = 0x5A17CEL
