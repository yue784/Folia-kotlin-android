@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.folia.player.ui.screen.lattice

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.color.HexColor
import dev.folia.domain.locator.LocateAnswer
import dev.folia.domain.locator.LocateRequest
import dev.folia.domain.locator.LocateStep
import dev.folia.domain.locator.resolveLocateStep
import dev.folia.domain.model.BravaisLayoutStyle
import dev.folia.domain.model.BravaisScalePolicy
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LatticeLayout
import dev.folia.domain.model.RadioCardRole
import dev.folia.domain.model.RadioMetrics
import dev.folia.domain.model.RadioWall
import dev.folia.domain.model.LatticeWallForm
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.TimedLine
import dev.folia.domain.model.Track
import dev.folia.player.state.locator.LocalPlayingSongLocator
import dev.folia.player.state.locator.LocatorPages
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.GridLocateButton
import dev.folia.player.ui.kit.GridLocateUi
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.screen.home.HomePlayerBar
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.player.lyric.wordColoredLine
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalFoliaWordColors
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMotion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 队列拼贴（Lattice）—— 契约 18 号 §4.6 / 20 号 §4.3。
 *
 * 播放页的第三种视图：把**当前队列**铺成一面墙（或一张电台卡）。两种拼贴样式都保留：
 *   - [LatticeWallForm.POSTER]「海报浮卡」：双列错落海报墙；**当前播放的那张卡直接把歌词
 *     渲染在自己的卡面上**（不另起浮层、不离开墙），点别的卡就换那一张变成播放页；
 *   - [LatticeWallForm.WALL]「歌词墙」：**直接复用歌单墙 / 歌曲墙那一面 bravais 墙**
 *     （[BravaisStage]：2D 自由拖动 + 捏合、随机大小磁贴、无限拼贴），只是不画书脊；
 *     当前卡在块内让位展开，展开卡上叠歌词层。
 *
 * 两种样式都是「卡即播放页」：墙不动，歌词长在当前卡上。
 */
@Composable
fun LatticeScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    lyricsViewModel: LatticeLyricsViewModel = hiltViewModel(),
    wallLookViewModel: LibraryWallLookViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    onOpenPlayer: () -> Unit = {},
) {
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    // 私人 FM 会话：非 null 时这面墙固定是电台形态（原版「私人 FM 下总是它」）。
    val fm by viewModel.fm.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val lyrics by lyricsViewModel.state.collectAsStateWithLifecycle()
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current

    val form = if (fm != null) LatticeWallForm.RADIO else LatticeWallForm.fromId(settings["lattice_wall_form"])
    // sonnet `autoFocusOnSongChange`（`lattice_auto_focus_on_song_change`，默认开）：
    // 关掉后切歌不再把镜头拽到正在播的那张卡，也不替用户展开它。
    val followPlayingSong = settings["lattice_auto_focus_on_song_change"] != "false"
    val vignette = settings["lattice_vignette"] != "false"
    val tint = settings["lattice_poster_tint"] != "false"
    val tintIntensity = settings["lattice_poster_tint_intensity"]?.toFloatOrNull() ?: 0.5f
    // 「自定义叠色」打开时用用户选的色，否则用主题强调色（对应 Lattice.tsx 的
    // `uses-custom-poster-tint` 分支与 `--lattice-poster-tint-color`）。
    val tintColor = if (settings["lattice_poster_tint_custom_color"] == "true") {
        HexColor.parse(settings["lattice_poster_tint_color"] ?: HexColor.FALLBACK)
            ?.let { Color(0xFF000000.toInt() or it) }
            ?: FoliaTheme.colors.accent
    } else {
        FoliaTheme.colors.accent
    }
    val badgeCurrentOnly = settings["lattice_badge_current_only"] == "true"

    val currentTrack = snapshot.currentTrack
    val currentIndex = currentTrack?.let { current ->
        queue.indexOfFirst { it.id == current.id }
    } ?: -1

    // 全局定位器：墙（歌词墙）由 Stage 应答并展开卡片；海报浮卡 / 电台 / 空队列在这里应答并驱动各自的回位。
    val locator = LocalPlayingSongLocator.current
    val locatePageKey = LocatorPages.LATTICE_QUEUE
    val locateRequest = locator?.request
    var posterRevealIndex by remember { mutableStateOf<Int?>(null) }
    var posterRevealNonce by remember { mutableStateOf(0) }
    var radioReturnNonce by remember { mutableStateOf(0) }
    val locateUi = if (currentTrack?.id != null) {
        GridLocateUi(
            isHere = queue.any { it.id == currentTrack.id },
            isSeeking = locateRequest?.collectionKey == locatePageKey,
            title = if (form == LatticeWallForm.RADIO) "回到正在播放" else "在这一页定位正在播放的歌",
            onClick = { locator?.locatePlayingSongOnPage(locatePageKey) },
        )
    } else {
        null
    }
    LaunchedEffect(locateRequest, locatePageKey, form, queue, currentTrack?.id) {
        // 歌词墙：有卡片时由 BravaisStage 统一应答（resolveLocateStep + revealCard）。
        if (queue.isNotEmpty() && form == LatticeWallForm.WALL) return@LaunchedEffect
        val req = locateRequest ?: return@LaunchedEffect
        if (req.collectionKey != locatePageKey) return@LaunchedEffect
        val here = queue.any { it.id == req.songKey }
        when (val step = resolveLocateStep(
            isHere = here,
            isFiltered = false,
            waits = req.waits,
            cardsStillArriving = false,
            hasReadFailed = false,
        )) {
            is LocateStep.Answer -> {
                if (step.answer == LocateAnswer.HERE) {
                    when (form) {
                        LatticeWallForm.POSTER -> {
                            posterRevealIndex = queue.indexOfFirst { it.id == req.songKey }
                            posterRevealNonce += 1
                        }

                        LatticeWallForm.RADIO -> radioReturnNonce += 1
                        LatticeWallForm.WALL -> Unit
                    }
                }
                locator.answerLocateRequest(req.nonce, step.answer)
            }

            LocateStep.Unfilter, LocateStep.Wait -> Unit
        }
    }

    // 歌词只跟当前曲目走：浮卡与歌词墙都把歌词渲染在「当前那张卡」上，没有额外浮层。
    LaunchedEffect(currentTrack?.id) {
        lyricsViewModel.load(currentTrack)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.background),
    ) {
        if (queue.isEmpty()) {
            LatticeEmpty(onBack = onBack)
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wDp = maxWidth.value
                val hDp = maxHeight.value
                when (form) {
                    LatticeWallForm.POSTER -> PosterWall(
                        queue = queue,
                        currentIndex = currentIndex,
                        currentTrackId = currentTrack?.id,
                        positionMs = snapshot.positionMs,
                        lyrics = lyrics,
                        wDp = wDp,
                        loadCover = viewModel::loadCover,
                        tint = tint,
                        tintIntensity = tintIntensity,
                        tintColor = tintColor,
                        badgeCurrentOnly = badgeCurrentOnly,
                        reducedMotion = reducedMotion,
                        revealIndex = posterRevealIndex,
                        revealNonce = posterRevealNonce,
                        onCardClick = { index, isCurrent ->
                            if (isCurrent) {
                                viewModel.togglePlayback()
                            } else {
                                viewModel.playQueue(queue, index)
                            }
                        },
                        onMoveToNext = viewModel::moveToNext,
                        onMoveToEnd = viewModel::moveToEnd,
                        onRemove = viewModel::removeAt,
                    )

                    // 「歌词墙」就是歌单墙 / 歌曲墙那一面 bravais 墙本身：2D 自由拖动 + 捏合、
                    // 卡片大小随机、无限拼贴；唯一差别是不画中间的书脊（seam 传空 + HIDDEN）。
                    // 队列曲目作为 isTrack 磁贴喂进去；展开卡上叠歌词层。
                    LatticeWallForm.WALL -> LatticeBravaisWall(
                        queue = queue,
                        currentTrackId = currentTrack?.id,
                        positionMs = snapshot.positionMs,
                        durationMs = snapshot.durationMs.takeIf { it > 0 }
                            ?: currentTrack?.durationMs ?: 0L,
                        isPlaying = snapshot.status == PlaybackStatus.PLAYING,
                        lyrics = lyrics,
                        loadCover = viewModel::loadCover,
                        wallLook = wallLook,
                        reducedMotion = reducedMotion,
                        followPlayingSong = followPlayingSong,
                        locateRequest = locateRequest,
                        locatePageKey = locatePageKey,
                        onLocateAnswer = { nonce, answer -> locator?.answerLocateRequest(nonce, answer) },
                        // 点卡：别的卡切过去；**已展开的当前卡再点一次 = 暂停 / 继续**
                        // （sonnet PosterWall `onCardClick(index, isCurrent)`：isCurrent 时 togglePlayback）。
                        // 原来这里无条件 playQueue，等于把用户刚按下的暂停又重播了一遍。
                        onSelect = { selected ->
                            if (selected.id == currentTrack?.id) {
                                viewModel.togglePlayback()
                            } else {
                                // 用 tag（队列位置，`%02d`）定位，而不是拿 id 反查：
                                // 队列里同一首歌可以出现两次（重复入队），indexOfFirst 永远
                                // 命中前面那份，点后面那个副本就会「跳到别处播」。
                                val index = selected.tag.toIntOrNull()
                                    ?.minus(1)
                                    ?.takeIf { it in queue.indices && queue[it].id == selected.id }
                                    ?: queue.indexOfFirst { it.id == selected.id }
                                if (index >= 0) viewModel.playQueue(queue, index)
                            }
                        },
                        onToggle = viewModel::togglePlayback,
                        onPrevious = viewModel::previous,
                        onNext = viewModel::next,
                        onSeek = viewModel::seekTo,
                        onOpenPlayer = onOpenPlayer,
                    )

                    LatticeWallForm.RADIO -> RadioWall(
                        queue = queue,
                        currentIndex = currentIndex,
                        wDp = wDp,
                        hDp = hDp,
                        loadCover = viewModel::loadCover,
                        tint = tint,
                        tintIntensity = tintIntensity,
                        tintColor = tintColor,
                        reducedMotion = reducedMotion,
                        isFm = fm != null,
                        wrapsAround = snapshot.repeatMode == RepeatMode.ALL,
                        isPlaying = snapshot.status == PlaybackStatus.PLAYING,
                        lyrics = lyrics,
                        positionMs = snapshot.positionMs,
                        returnToNowNonce = radioReturnNonce,
                        onSelect = { index -> viewModel.playQueue(queue, index) },
                        onToggle = viewModel::togglePlayback,
                    )
                }
            }
        }

        if (vignette && queue.isNotEmpty()) {
            LatticeVignette()
        }

        // 浮卡：只在「海报浮卡」形态下用 —— 墙不离开，在中央长出一张更大的卡。
        // 「歌词墙」形态里，展开卡本身就在 bravais 墙的槽位里（见 LatticeBravaisWall），没有这一层。
        LatticeChrome(
            title = if (fm != null) "私人 FM" else "队列",
            subtitle = buildString {
                append("${queue.size} 首")
                if (currentIndex >= 0) append(" · 第 ${currentIndex + 1} 首")
            },
            form = form,
            isPlaying = snapshot.status == PlaybackStatus.PLAYING,
            onBack = onBack,
            onToggle = viewModel::togglePlayback,
            onShuffle = viewModel::shuffle,
            onSwitchForm = { next ->
                // 电台形态是私人 FM 强制选的；用户手选别的拼贴 = 想回到普通队列，先把 FM 结束掉。
                if (fm != null) viewModel.stopPersonalFm()
                settingsViewModel.set("lattice_wall_form", next.id)
            },
            canOperate = queue.isNotEmpty(),
            onStopFm = if (fm != null) viewModel::stopPersonalFm else null,
        )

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
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(top = 64.dp, start = FoliaSpacing.md, end = FoliaSpacing.md)
                    .clip(RoundedCornerShape(FoliaRadius.lg))
                    .background(FoliaTheme.colors.surfaceVariant.copy(alpha = 0.92f))
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            ) {
                Text(
                    text = message,
                    color = FoliaTheme.colors.primary,
                    fontSize = FoliaType.row,
                )
            }
        }

        if (queue.isNotEmpty()) {
            // 全应用同一套底部胶囊（含右端的墙面工具面板）。这里已经在队列页上，
            // 所以面板里不画「去队列拼贴」那一格。
            HomePlayerBar(
                onOpenPlayer = onOpenPlayer,
                showQueueDestination = false,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = FoliaSpacing.md, vertical = FoliaSpacing.sm),
            )
            // major `LatticeFocusButton` 放在右下工具按钮上方（`WallToolsButton.above`）：
            // 本屏底部胶囊内嵌 40dp 工具挂件，定位钮与它右缘对齐、抬到胶囊上方 12dp。
            locateUi?.let { ui ->
                val density = LocalDensity.current
                val layoutDirection = LocalLayoutDirection.current
                val cutoutRight = with(density) {
                    WindowInsets.displayCutout.getRight(density, layoutDirection).toDp()
                }
                GridLocateButton(
                    ui = ui,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 20.dp + cutoutRight, bottom = 76.dp),
                )
            }
        }
    }
}

/* ------------------------------------------------------------------------------------------------
 * 海报墙
 * ---------------------------------------------------------------------------------------------- */

@Composable
private fun PosterWall(
    queue: List<Track>,
    currentIndex: Int,
    currentTrackId: String?,
    positionMs: Long,
    lyrics: LatticeLyricsState,
    wDp: Float,
    loadCover: suspend (Long, Int) -> android.graphics.Bitmap?,
    tint: Boolean,
    tintIntensity: Float,
    tintColor: Color,
    badgeCurrentOnly: Boolean,
    reducedMotion: Boolean,
    revealIndex: Int?,
    revealNonce: Int,
    onCardClick: (Int, Boolean) -> Unit,
    onMoveToNext: (Int) -> Unit,
    onMoveToEnd: (Int) -> Unit,
    onRemove: (Int) -> Unit,
) {
    val gridState = rememberLazyStaggeredGridState()
    val columns = LatticeLayout.columnsFor(wDp)
    // 进入时把当前曲目滚到眼前；只做一次，避免用户手滑后又被拽回来。
    LaunchedEffect(Unit) {
        if (currentIndex > 0) gridState.scrollToItem(currentIndex.coerceAtMost(queue.lastIndex))
    }
    // 页面定位（Lattice 定位按钮 / 命令）：滚到正在播放的那张海报。
    LaunchedEffect(revealNonce) {
        if (revealNonce <= 0 || queue.isEmpty()) return@LaunchedEffect
        val index = revealIndex ?: return@LaunchedEffect
        if (index >= 0) gridState.animateScrollToItem(index.coerceIn(0, queue.lastIndex))
    }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 68.dp,
            bottom = 132.dp,
        ),
        verticalItemSpacing = 12.dp,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(queue, key = { index, _ -> "$index:${queue.size}" }) { index, track ->
            val isCurrent = track.id == currentTrackId
            val appear = remember(track.id) { Animatable(if (reducedMotion) 1f else 0f) }
            LaunchedEffect(track.id) {
                if (!reducedMotion) {
                    appear.animateTo(1f, tween(durationMillis = 300, delayMillis = index.coerceAtMost(7) * 18))
                }
            }
            Box(
                Modifier
                    .padding(top = if (index % 2 == 1) LatticeLayout.STAGGER.dp else 0.dp)
                    .graphicsLayer {
                        rotationZ = if (reducedMotion) 0f else LatticeLayout.tiltFor(index % columns)
                        alpha = appear.value
                        translationY = (1f - appear.value) * 20f
                    },
            ) {
                PosterCard(
                    track = track,
                    index = index,
                    isCurrent = isCurrent,
                    positionMs = if (isCurrent) positionMs else 0L,
                    lyrics = if (isCurrent) lyrics else LatticeLyricsState.Idle,
                    badgeCurrentOnly = badgeCurrentOnly,
                    tint = tint,
                    tintIntensity = tintIntensity,
                    tintColor = tintColor,
                    loadCover = loadCover,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f / LatticeLayout.POSTER_ASPECT),
                    onClick = { onCardClick(index, isCurrent) },
                    onMoveToNext = { onMoveToNext(index) },
                    onMoveToEnd = { onMoveToEnd(index) },
                    onRemove = { onRemove(index) },
                )
            }
        }
    }
}

@Composable
private fun PosterCard(
    track: Track,
    index: Int,
    isCurrent: Boolean,
    positionMs: Long,
    lyrics: LatticeLyricsState,
    badgeCurrentOnly: Boolean,
    tint: Boolean,
    tintIntensity: Float,
    tintColor: Color,
    loadCover: suspend (Long, Int) -> android.graphics.Bitmap?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMoveToNext: () -> Unit,
    onMoveToEnd: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxSize()) {
    // 拼贴块里的卡有大有小：小卡只留序号，中卡一行标题，大卡才排标题 + 歌手。
    val cardWidthDp = maxWidth.value
    val compact = maxHeight < 120.dp
    val micro = maxHeight < 76.dp || maxWidth < 68.dp
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(FoliaRadius.xl))
            .background(FoliaTheme.colors.surfaceVariant)
            .then(
                if (isCurrent) {
                    Modifier.border(
                        width = if (micro) 1.5.dp else 2.dp,
                        color = FoliaTheme.colors.accent,
                        shape = RoundedCornerShape(FoliaRadius.xl),
                    )
                } else {
                    Modifier.border(1.dp, FoliaTheme.colors.line2, RoundedCornerShape(FoliaRadius.xl))
                },
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = { menu = true },
            ),
    ) {
        FoliaCover(
            key = track.albumId,
            load = { if (track.albumId >= 0) loadCover(track.albumId, 512) else null },
            modifier = Modifier.fillMaxSize(),
            contentDescription = track.title,
        )
        // 海报叠色（lattice_poster_tint）：把强调色按强度压在封面上，统一整面墙的色调。
        if (tint) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(tintColor.copy(alpha = (tintIntensity * 0.34f).coerceIn(0f, 0.34f))),
            )
        }
        // 底部压暗，保证白字可读（与 bravais 海报同一条思路）。
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.42f to Color.Transparent,
                        0.72f to Color.Black.copy(alpha = 0.35f),
                        1f to Color.Black.copy(alpha = 0.82f),
                    ),
                ),
        )
        // 当前卡就是这一面墙上的「播放页」：先给中段再压一层暗，好让卡面上的歌词压得住封面。
        if (isCurrent && !micro && lyrics is LatticeLyricsState.Ready) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.04f to Color.Black.copy(alpha = 0.10f),
                            0.40f to Color.Black.copy(alpha = 0.46f),
                            0.64f to Color.Transparent,
                        ),
                    ),
            )
        }
        // 歌词直接画在这张卡自己的卡面上（与 sonnet 的 LatticePoster 同一做法）：
        // 不弹浮层、不离开墙，当前曲目一换歌词就跟着换到下一张卡。
        // 位置对齐 sonnet 的卡面排版：左右 14、上让开序号、下让开标题块（标题 3 行 + 歌手）。
        if (isCurrent && !micro) {
            LatticePosterLyrics(
                lyrics = lyrics,
                positionMs = positionMs,
                compact = compact,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = 14.dp,
                        end = 14.dp,
                        top = 34.dp,
                        bottom = if (compact) 34.dp else 78.dp,
                    ),
            )
        }
        // 序号（wall.css `.lattice-poster-badge`：top/left 14、padding 5×8、11px/800、0.12em、底 62%）。
        if (!badgeCurrentOnly || isCurrent) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 14.dp)
                    .background(
                        Color.Black.copy(alpha = if (isCurrent) 0.78f else 0.62f),
                    )
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "%02d".format(index + 1),
                    color = if (isCurrent) FoliaTheme.colors.accent else Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.32.sp,
                )
            }
        }
        if (!micro) {
            // `.lattice-poster-copy`：left/right/bottom 17、gap 5、clamp(22,2vw,36)·0.96/-0.045em、
            // 3 行（紧凑卡 2 行），歌手 13/78%。字号同时按卡宽收，窄卡不挤。
            val copyPad = (cardWidthDp * 0.10f).coerceIn(8f, 17f)
            val compactTitleMin = if (compact) 11f else 12f
            val titleSize = minOf(22f, cardWidthDp * 0.115f)
                .coerceAtLeast(compactTitleMin)
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = copyPad.dp, end = copyPad.dp, bottom = copyPad.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = track.title,
                    color = Color.White,
                    fontSize = titleSize.sp,
                    lineHeight = (titleSize * 0.96f).sp,
                    letterSpacing = (-0.045f * titleSize).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = if (compact) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (track.artist.isNotBlank()) {
                    Text(
                        text = track.artist,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = minOf(13f, cardWidthDp * 0.075f).coerceAtLeast(8f).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (isCurrent) {
            if (micro) {
                // 小卡放不下「正在播放」，用一个角上的圆点表示。
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(FoliaTheme.colors.accent),
                )
            } else if (!compact) {
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(FoliaSpacing.sm)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(FoliaTheme.colors.accent)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = FoliaIcons.PlayArrow,
                        contentDescription = "正在播放",
                        tint = FoliaTheme.colors.onAccent,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "正在播放",
                        color = FoliaTheme.colors.onAccent,
                        fontSize = FoliaType.tag,
                    )
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("下一首播放") }, onClick = { menu = false; onMoveToNext() })
            DropdownMenuItem(text = { Text("移到队尾") }, onClick = { menu = false; onMoveToEnd() })
            DropdownMenuItem(text = { Text("从队列移除") }, onClick = { menu = false; onRemove() })
        }
        }
    }
}

/**
 * 浮卡（海报墙）上的歌词层：直接绘制在**当前播放那张卡自己的卡面**上。
 *
 * 与 sonnet 的 `LatticePoster` 一致 —— 卡不离开墙，也不另起浮层；只有 `isCurrent` 的那张
 * 把封面中段让给歌词：当前行加粗提亮，上下各留一行淡出。小卡退化成只显示当前行。
 */
@Composable
private fun LatticePosterLyrics(
    lyrics: LatticeLyricsState,
    positionMs: Long,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    when (lyrics) {
        is LatticeLyricsState.Ready -> {
            val lines = lyrics.lines
            if (lines.isEmpty()) return
            val active = lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
            BoxWithConstraints(modifier) {
                // 同一套预算拟合（sonnet resolveLatticeTypography）：卡窄 / 矮时字自动收小。
                // 卡面上只留当前行 + 上下各一行，所以预算按 3.4 行算。
                val base = minOf(maxHeight.value / 3.4f, maxWidth.value / 9.5f)
                    .coerceIn(10f, 22f)
                val lineHeight = base * 1.2f
                val gap = maxOf(6f, base * 0.49f)
                val previous = if (compact) null else lines.getOrNull(active - 1)
                val next = lines.getOrNull(active + 1)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart),
                    verticalArrangement = Arrangement.spacedBy(gap.dp),
                ) {
                    if (previous != null) {
                        PosterLyricLine(
                            text = previous.text,
                            size = base * 0.72f,
                            alpha = 0.52f,
                            lineHeight = lineHeight * 0.72f,
                        )
                    }
                    PosterLyricLine(
                        text = lines[active].text,
                        size = base,
                        alpha = 1f,
                        lineHeight = lineHeight,
                        active = true,
                        maxLines = if (compact) 1 else 2,
                    )
                    if (next != null) {
                        PosterLyricLine(
                            text = next.text,
                            size = base * 0.72f,
                            alpha = 0.72f,
                            lineHeight = lineHeight * 0.72f,
                        )
                    }
                }
            }
        }

        is LatticeLyricsState.Loading -> if (!compact) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.8f),
                strokeWidth = 2.dp,
                modifier = modifier.size(20.dp),
            )
        }

        else -> Unit
    }
}

@Composable
private fun PosterLyricLine(
    text: String,
    size: Float,
    alpha: Float,
    lineHeight: Float,
    active: Boolean = false,
    maxLines: Int = 1,
) {
    val wordColors = LocalFoliaWordColors.current
    val colored = remember(text, wordColors, alpha) {
        wordColoredLine(text, Color.White, wordColors, enabled = wordColors.isNotEmpty(), alpha = alpha)
    }
    Text(
        text = colored,
        style = TextStyle(
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.75f),
                offset = Offset(0f, 1f),
                blurRadius = 6f,
            ),
        ),
        color = Color.White.copy(alpha = alpha),
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
}

/* ------------------------------------------------------------------------------------------------
 * 歌词墙：块状拼贴 + 原地展开
 *
 * 直接搬 sonnet 的队列拼贴：12 列 × 8 行的块，块内 12 张卡按模板铺满，尺寸天然有大有小。
 * 展开时不是浮起来盖住邻卡，而是把这一块重新排布（6×6 + 11 张让位），墙本身不动。
 * 展开卡与浮卡共用 [LatticeExpandedCard]，只是走 compact 排版。
 * ---------------------------------------------------------------------------------------------- */

/**
 * 「歌词墙」= 歌单墙 / 歌曲墙那一面 bravais 墙本身。
 *
 * 直接复用 [BravaisStage]：2D 自由拖动 + 捏合缩放、12 格块内随机大小的磁贴、无限拼贴。
 * 与首页 / 集合页唯一的差别：`seamLevel = HIDDEN` + `seam` 传空，中间不画书脊，墙铺满整屏；
 * 曲目卡点击就地展开（块内让位），展开卡上叠一层歌词（[expandedOverlay]）。
 */
@Composable
private fun LatticeBravaisWall(
    queue: List<Track>,
    currentTrackId: String?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    lyrics: LatticeLyricsState,
    loadCover: suspend (Long, Int) -> android.graphics.Bitmap?,
    wallLook: dev.folia.domain.model.LibraryWallLookState,
    reducedMotion: Boolean,
    followPlayingSong: Boolean,
    locateRequest: LocateRequest?,
    locatePageKey: String?,
    onLocateAnswer: (Int, LocateAnswer) -> Unit,
    onSelect: (BravaisCardUi) -> Unit,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val items = remember(queue) {
        queue.mapIndexed { index, track ->
            BravaisCardUi(
                id = track.id,
                name = track.title,
                subtitle = track.artist,
                tag = "%02d".format(index + 1),
                coverAlbumId = track.albumId,
                // 在线曲目直接带远端地址：墙上优先用它，不再依赖进程内的封面登记表
                // （冷启动恢复的队列没登记过，只给 albumId 会整面墙空白）。
                coverUrl = track.coverUrl,
                trackCount = 1,
                isTrack = true,
            )
        }
    }
    BravaisStage(
        items = items,
        look = wallLook,
        loadCover = loadCover,
        onSelectItem = onSelect,
        surface = BravaisSurface.COLLECTION,
        seamLevel = BravaisSeamLevel.HIDDEN,
        // 队列拼贴用 Lattice 自己的档位（sonnet PosterWall.getScale：0.52 / 0.64 / 0.76，
        // 短边 < 480 压回 0.52），比首页 / 集合页那套大 15%，卡片与展开卡的控件才是网页的尺寸。
        scalePolicy = BravaisScalePolicy.LATTICE,
        // 队列拼贴要的是「贴纸墙」那种错落：模板哈希选、撞邻顺移、块内落位再移位。
        // 首页书脊和集合页仍是 GRID（默认），两面墙的排布不该被这里带走。
        layoutStyle = BravaisLayoutStyle.SCATTER,
        modifier = Modifier.fillMaxSize(),
        currentCardId = currentTrackId,
        reducedMotion = reducedMotion,
        dynamicBackground = false,
        expandedOverlay = { cardId, worldScale ->
            if (cardId == currentTrackId) {
                LatticeWallLyrics(lyrics = lyrics, positionMs = positionMs, worldScale = worldScale)
            }
        },
        // 展开卡底部的 transport + 进度条（sonnet `.lattice-poster-controls` 里的 `LatticePlaybackControls`）。
        expandedChrome = { cardId, worldScale ->
            if (cardId == currentTrackId) {
                LatticeWallChrome(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    isPlaying = isPlaying,
                    worldScale = worldScale,
                    onToggle = onToggle,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onSeek = onSeek,
                    onOpenPlayer = onOpenPlayer,
                )
            }
        },
        autoExpandCardId = currentTrackId,
        followPlayingSong = followPlayingSong,
        locateRequest = locateRequest,
        locatePageKey = locatePageKey,
        locateCardsStillArriving = false,
        locateHasReadFailed = false,
        onLocateAnswer = onLocateAnswer,
        seam = {},
    )
}

/* ------------------------------------------------------------------------------------------------
 * 展开卡上的播放控件（sonnet `LatticePlaybackControls` + `LatticeChrome.css`）
 *
 * 尺寸全部照抄手机档（卡在世界坐标里是 6×6 格 = 808px，与网页同尺寸）：
 *   按钮 86×86 / 圆角 20 / 图标 30、行内 gap 4、行高 86、行与进度条 gap 16、
 *   时间读数 20px 等宽、进度条 2px 轨道（命中 86）、右侧留 28。
 * ---------------------------------------------------------------------------------------------- */

@Composable
private fun LatticeWallChrome(
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    /** 墙的缩放：卡里一切都是世界 dp，屏幕尺寸 = 世界 dp × 它。可点尺寸按它反算。 */
    worldScale: Float,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ChromeIconButton(
                icon = if (isPlaying) FoliaIcons.Pause else FoliaIcons.PlayArrow,
                description = if (isPlaying) "暂停" else "播放",
                worldScale = worldScale,
                onClick = onToggle,
            )
            ChromeIconButton(
                icon = FoliaIcons.SkipPrevious,
                description = "上一首",
                worldScale = worldScale,
                onClick = onPrevious,
            )
            ChromeIconButton(
                icon = FoliaIcons.SkipNext,
                description = "下一首",
                worldScale = worldScale,
                onClick = onNext,
            )
            // `.lattice-chrome-time`：等宽、20px、不透明度 .6，贴着右侧那颗箭头。
            // 用 weight 而不是前面塞一个 Spacer(weight)：时间文字是这一行唯一可以压缩的东西，
            // weight 让它先让位、超了省略，行宽永远不会超出卡片。
            Text(
                text = "${formatTime(positionMs)} / ${formatTime(durationMs)}",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 20.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            ChromeIconButton(
                icon = FoliaIcons.OpenInNew,
                description = "打开播放页",
                worldScale = worldScale,
                onClick = onOpenPlayer,
                dimmed = true,
            )
        }
        // `.lattice-progress`：右侧让出 28，轨道 2px、方形端点、白色 20% 打底。
        Box(Modifier.fillMaxWidth().padding(end = 28.dp)) {
            LatticeSeekBar(
                progress = positionMs.toFloat() / safeDuration,
                onSeekFraction = { fraction ->
                    onSeek((safeDuration * fraction).toLong())
                },
            )
        }
    }
}

/**
 * 屏幕上的最小可点尺寸（Material 的 48dp）：卡里是世界单位，按缩放反算回去。
 *
 * 必须有上限。缩到最小时 worldScale ≈ 0.23，48dp 要 205 世界 dp，四颗按钮就是 820，
 * 比整张卡（808）还宽——控制条会被撑破、文字和按钮一起溢出卡外（"错位"就是这个）。
 * 96 = 86 的 1.12 倍，够 0.52 档拿到 48dp，又不至于把一行撑爆。
 */
private fun touchWorldDp(worldScale: Float, visualDp: Float) =
    maxOf(visualDp, (48f / worldScale.coerceAtLeast(0.01f)).coerceAtMost(96f))

@Composable
private fun ChromeIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    worldScale: Float,
    onClick: () -> Unit,
    dimmed: Boolean = false,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 两层：外层是命中区（屏幕上至少 48dp），内层仍是 86 世界 dp 的视觉块——按下反馈
    // 只在内层可见范围内出现，外观与 sonnet 一致，手指却不用瞄准 37dp 的方块。
    Box(
        modifier = Modifier
            .size(touchWorldDp(worldScale, 86f).dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = description,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(86.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    if (pressed) Color.White.copy(alpha = 0.16f) else Color.Transparent,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = Color.White.copy(alpha = if (dimmed) 0.65f else 1f),
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

/**
 * 进度条：2px 轨道 + 同色填充，无圆点（sonnet `edgeStyle="square"`）。
 *
 * 命中高度保持 36 世界 dp，不按 48 屏幕 dp 抬：它是一条整行宽的横条，纵向容错要求低；
 * 抬到 92 会把轨道往下压 28，挤掉上方歌词层的底边——按钮才是必须按 48 兜底的那类控件。
 */
@Composable
private fun LatticeSeekBar(
    progress: Float,
    onSeekFraction: (Float) -> Unit,
) {
    var scrub by remember { mutableStateOf<Float?>(null) }
    val shown = (scrub ?: progress).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    var last = (down.position.x / width).coerceIn(0f, 1f)
                    scrub = last
                    drag(down.id) { change ->
                        last = (change.position.x / width).coerceIn(0f, 1f)
                        scrub = last
                        change.consume()
                    }
                    scrub = null
                    onSeekFraction(last)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(Color.White.copy(alpha = 0.20f)),
        )
        Box(
            Modifier
                .fillMaxWidth(shown)
                .height(2.dp)
                .background(Color.White),
        )
    }
}

/**
 * 画在 bravais 展开卡上的歌词层 —— 与 sonnet `createLatticeLyricRuntime` 的排版同一套数：
 *
 *  · 字号 24–64，按「当前行 + 前后各两行」的预算拟合（`resolveLatticeTypography`），文字左对齐、
 *    左侧留 `字号 × 0.6`；
 *  · 当前行垂直锚在歌词区的 46%，上一行在上方 `gap`（`max(18, 字号×0.49)`）处，后面两行依次向下；
 *  · 非当前行缩放 0.72（再远一档 ×0.9）、透明度 .52（未到）/ .72（将到）。
 *
 * 这里的单位都是**世界**坐标：整面墙由 graphicsLayer 统一缩放，卡片内部和网页一样跟着缩。
 */
@Composable
private fun LatticeWallLyrics(
    lyrics: LatticeLyricsState,
    positionMs: Long,
    worldScale: Float,
) {
    when (lyrics) {
        is LatticeLyricsState.Ready -> {
            val lines = lyrics.lines
            if (lines.isEmpty()) return
            val active = lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // 预算拟合：7.42 行字号高（3 上行 + 2 历史行 ×0.72 + 当前行 + 两条 gap + 上下留白），
                // 宽度上按「3 个汉字宽」留余量，长句不溢出。
                val base = minOf(maxHeight.value / 7.42f, maxWidth.value / 9.5f)
                    .coerceIn(24f, 64f)
                val pad = base * 0.6f
                val lineHeight = base * 1.18f
                val gap = maxOf(18f, base * 0.49f)
                val previous = lines.getOrNull(active - 1)
                val upcoming = (1..2).mapNotNull { lines.getOrNull(active + it) }
                if (upcoming.isEmpty() && previous == null) {
                    // 只有一行歌词：直接居中，不摆那一串空行。词色同样从当前主题读取。
                    val wordColors = LocalFoliaWordColors.current
                    val colored = remember(lines[active].text, wordColors) {
                        wordColoredLine(
                            lines[active].text,
                            Color.White,
                            wordColors,
                            enabled = wordColors.isNotEmpty(),
                        )
                    }
                    Text(
                        text = colored,
                        color = Color.White,
                        fontSize = base.sp,
                        lineHeight = lineHeight.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = pad.dp, end = pad.dp),
                    )
                    return@BoxWithConstraints
                }
                val contextHeight = lineHeight * 0.72f
                val top = if (previous != null) {
                    maxHeight.value * 0.46f - lineHeight / 2f - contextHeight - gap
                } else {
                    maxHeight.value * 0.46f - lineHeight / 2f
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = top.coerceAtLeast(0f).dp)
                        .padding(start = pad.dp, end = pad.dp),
                    verticalArrangement = Arrangement.spacedBy(gap.dp),
                ) {
                    if (previous != null) {
                        LyricLine(
                            text = previous.text,
                            size = base * 0.72f,
                            alpha = 0.52f,
                            lineHeight = lineHeight * 0.72f,
                        )
                    }
                    LyricLine(
                        text = lines[active].text,
                        size = base,
                        alpha = 1f,
                        lineHeight = lineHeight,
                        active = true,
                    )
                    upcoming.forEachIndexed { index, line ->
                        val step = index + 1
                        LyricLine(
                            text = line.text,
                            size = base * 0.72f * (0.9f).pow(step - 1),
                            alpha = maxOf(0.36f, 0.72f - (step - 1) * 0.18f),
                            lineHeight = lineHeight * 0.72f * (0.9f).pow(step - 1),
                        )
                    }
                }
            }
        }

        is LatticeLyricsState.Loading -> CircularProgressIndicator(
            color = Color.White.copy(alpha = 0.8f),
            strokeWidth = 4.dp,
            modifier = Modifier.size(48.dp),
        )

        is LatticeLyricsState.Empty -> Text(
            text = lyrics.message,
            color = Color.White.copy(alpha = 0.56f),
            fontSize = 26.sp,
            textAlign = TextAlign.Start,
        )

        else -> Unit
    }
}

@Composable
private fun LyricLine(
    text: String,
    size: Float,
    alpha: Float,
    lineHeight: Float,
    active: Boolean = false,
    align: TextAlign = TextAlign.Start,
) {
    val wordColors = LocalFoliaWordColors.current
    val colored = remember(text, wordColors, alpha) {
        wordColoredLine(text, Color.White, wordColors, enabled = wordColors.isNotEmpty(), alpha = alpha)
    }
    Text(
        text = colored,
        color = Color.White.copy(alpha = alpha),
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        textAlign = align,
        maxLines = if (active) 2 else 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

/* ------------------------------------------------------------------------------------------------
 * 电台
 * ---------------------------------------------------------------------------------------------- */

@Composable
internal fun RadioWall(
    queue: List<Track>,
    currentIndex: Int,
    wDp: Float,
    hDp: Float,
    loadCover: suspend (Long, Int) -> android.graphics.Bitmap?,
    tint: Boolean,
    tintIntensity: Float,
    tintColor: Color,
    reducedMotion: Boolean,
    /** 私人 FM：接下来的歌背面朝上（轮到了才翻开），背景那行字也换成「私人 FM」。 */
    isFm: Boolean,
    /** 列表循环：两边按播放顺序绕过队头队尾。 */
    wrapsAround: Boolean,
    /** 正在播（正中那张的圆键显示暂停 / 播放）。 */
    isPlaying: Boolean = true,
    /** 正中那张卡面上的歌词（与浮卡同一套数据；只画正在播的那张）。 */
    lyrics: LatticeLyricsState = LatticeLyricsState.Idle,
    positionMs: Long = 0L,
    /** 定位命中时递增：回到正在播放那张（对应 major `RadioWall` 的 `backToNow`）。 */
    returnToNowNonce: Int = 0,
    onSelect: (Int) -> Unit,
    onToggle: () -> Unit,
) {
    val metrics = remember(wDp, hDp) { RadioWall.metrics(wDp, hDp) }
    val range = remember(queue.size, currentIndex, wrapsAround) {
        RadioWall.browseRange(queue.size, currentIndex, wrapsAround)
    }
    val step = remember(metrics) { RadioWall.stepPx(metrics) }
    val scope = rememberCoroutineScope()

    // 浏览：离正在播那张走了几格。换歌 / 换队列回到 0（和原版一致：镜头跟着正在播的那张）。
    val browseAnim = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    val browse = browseAnim.value
    LaunchedEffect(queue.size, currentIndex) {
        if (!dragging) browseAnim.snapTo(0f)
    }
    LaunchedEffect(returnToNowNonce) {
        if (returnToNowNonce <= 0) return@LaunchedEffect
        dragging = false
        if (reducedMotion) browseAnim.snapTo(0f) else browseAnim.animateTo(0f, spring(0.85f, 380f))
    }

    // 这次打开以来播过的歌：倒回去点一首听过的之后，它后面那些也算听过，仍然正面朝上。
    var seen by remember(queue.size) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(queue.getOrNull(currentIndex)?.id) {
        val id = queue.getOrNull(currentIndex)?.id ?: return@LaunchedEffect
        if (id !in seen) seen = seen + id
    }

    fun indexAt(offset: Int): Int? {
        if (queue.isEmpty()) return null
        if (wrapsAround) return ((currentIndex + offset) % queue.size + queue.size) % queue.size
        val index = currentIndex + offset
        return index.takeIf { it in queue.indices }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(metrics, step, range, queue.size, currentIndex, wrapsAround) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                        scope.launch { browseAnim.stop() }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val raw = browseAnim.value - dragAmount / step
                        // 拖出两头只跟三成，松手弹回（原版 RUBBER_BAND）。
                        val clamped = when {
                            raw < range.first -> range.first - (range.first - raw) * 0.3f
                            raw > range.last -> range.last + (raw - range.last) * 0.3f
                            else -> raw
                        }
                        scope.launch { browseAnim.snapTo(clamped) }
                    },
                    onDragEnd = {
                        dragging = false
                        val target = browseAnim.value.roundToInt().coerceIn(range.first, range.last).toFloat()
                        scope.launch {
                            if (reducedMotion) browseAnim.snapTo(target) else browseAnim.animateTo(target, spring(0.85f, 380f))
                        }
                    },
                    onDragCancel = {
                        dragging = false
                        val target = browseAnim.value.roundToInt().coerceIn(range.first, range.last).toFloat()
                        scope.launch { browseAnim.animateTo(target, spring(0.85f, 380f)) }
                    },
                )
            },
    ) {
        RadioBackdrop(
            metrics = metrics,
            anchorOffset = if (currentIndex >= 0) 0f - browse else null,
            accent = FoliaTheme.colors.accent,
            ink = FoliaTheme.colors.primary,
        )

        // 这一行摆哪些卡：平时左二右三，浏览到哪边就多摆到视野之外。
        val first = min(floor(browse).toInt(), 0) - RadioWall.BROWSE_REACH
        val last = max(ceil(browse).toInt(), 0) + RadioWall.BROWSE_REACH
        val cards = (first..last).mapNotNull { offset ->
            val index = indexAt(offset) ?: return@mapNotNull null
            val role = when {
                offset == 0 -> RadioCardRole.NOW
                offset < 0 -> RadioCardRole.PLAYED
                else -> RadioCardRole.UPCOMING
            }
            Triple(offset, index, role)
        }.sortedByDescending { abs(it.first - browse) }

        // 台线：侧卡从下沿顺着自己的「向下」垂一根线落到电台带上，末端一点——卡像刻度盘上的一个个台。
        // 画在卡下面（先摆上去、再让卡盖住线头），正中那张的 drop 为 0，不画。
        val tickInk = FoliaTheme.colors.primary
        val tickAccent = FoliaTheme.colors.accent
        Canvas(Modifier.fillMaxSize()) {
            (first..last).forEach { offset ->
                val rect = RadioWall.cardRect(offset - browse, metrics)
                if (!RadioWall.inView(rect, wDp, hDp)) return@forEach
                val drop = RadioWall.stationDrop(rect, metrics)
                if (drop < 0.5f) return@forEach
                val theta = Math.toRadians(rect.rotate.toDouble())
                val downX = -sin(theta).toFloat()
                val downY = cos(theta).toFloat()
                val bx = rect.centerX + downX * rect.height / 2f
                val by = rect.centerY + downY * rect.height / 2f
                drawLine(
                    color = tickInk.copy(alpha = 0.20f),
                    start = Offset(bx.dp.toPx(), by.dp.toPx()),
                    end = Offset((bx + downX * drop).dp.toPx(), (by + downY * drop).dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
                drawCircle(
                    color = tickAccent.copy(alpha = 0.45f),
                    radius = 1.6.dp.toPx(),
                    center = Offset((bx + downX * drop).dp.toPx(), (by + downY * drop).dp.toPx()),
                )
            }
        }

        cards.forEach { (offset, index, role) ->
            val track = queue.getOrNull(index) ?: return@forEach
            val slot = offset - browse
            val rect = RadioWall.cardRect(slot, metrics)
            if (!RadioWall.inView(rect, wDp, hDp)) return@forEach
            val isCurrent = index == currentIndex
            val backside = isFm && role == RadioCardRole.UPCOMING && track.id !in seen
            Box(
                Modifier
                    .offset(rect.x.dp, rect.y.dp)
                    .size(rect.width.dp, rect.height.dp)
                    // 倾角是这套布局的几何（越往外越斜），不是动画：减动效也不该把它抹平。
                    .graphicsLayer { rotationZ = rect.rotate }
                    .clip(RoundedCornerShape(18.dp))
                    .background(FoliaTheme.colors.surfaceVariant)
                    .then(
                        if (isCurrent) Modifier.border(2.dp, FoliaTheme.colors.accent, RoundedCornerShape(18.dp))
                        else Modifier,
                    )
                    .foliaTap { if (isCurrent) onToggle() else onSelect(index) },
            ) {
                if (backside) {
                    RadioCardBack(track)
                } else {
                    FoliaCover(
                        key = track.albumId,
                        load = { if (track.albumId >= 0) loadCover(track.albumId, 512) else null },
                        modifier = Modifier.fillMaxSize(),
                        contentDescription = track.title,
                    )
                    if (tint) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(
                                    tintColor.copy(alpha = (tintIntensity * 0.34f).coerceIn(0f, 0.34f)),
                                ),
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.55f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.82f),
                                ),
                            ),
                    )
                    // 正中那张卡就是这一面墙的「播放页」：中段让给歌词，标题块仍在底部
                    // （与浮卡当前卡同一做法：卡不离开墙，歌词直接写在卡面上）。
                    if (isCurrent) {
                        if (lyrics is LatticeLyricsState.Ready) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.02f to Color.Black.copy(alpha = 0.14f),
                                            0.34f to Color.Black.copy(alpha = 0.50f),
                                            0.68f to Color.Transparent,
                                        ),
                                    ),
                            )
                        }
                        RadioCardLyrics(
                            lyrics = lyrics,
                            positionMs = positionMs,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 20.dp, end = 20.dp, top = 58.dp, bottom = 62.dp),
                        )
                    }
                    Column(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(FoliaSpacing.sm),
                    ) {
                        Text(
                            text = track.title,
                            color = Color.White,
                            fontSize = FoliaType.rowEmphasis,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = track.artist,
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = FoliaType.hint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isCurrent) {
                    // 正中那张自带一个播放 / 暂停的小圆键：点卡身也能切换，但这里更像「正在播的那张」。
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(FoliaSpacing.xs)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.42f))
                            .foliaClickable(onClick = onToggle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) FoliaIcons.Pause else FoliaIcons.PlayArrow,
                            contentDescription = if (isPlaying) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        Text(
            text = if (isFm) "私人 FM" else "播放队列",
            color = FoliaTheme.colors.primary.copy(alpha = 0.07f),
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = FoliaSpacing.lg, bottom = FoliaSpacing.lg),
        )
    }
}

/**
 * 电台正中那张卡面上的歌词：当前行加粗提亮，上下各留一行淡出。
 *
 * 与浮卡（[LatticePosterLyrics]）同一套排版预算，只是垂直居中——电台卡是中景，
 * 底下还有标题块，歌词压在中段最稳。卡小（两侧浏览过去时）只留当前行。
 */
@Composable
private fun RadioCardLyrics(
    lyrics: LatticeLyricsState,
    positionMs: Long,
    modifier: Modifier = Modifier,
) {
    if (lyrics !is LatticeLyricsState.Ready) return
    val lines = lyrics.lines
    if (lines.isEmpty()) return
    val active = lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
    BoxWithConstraints(modifier) {
        val compact = maxWidth.value < 220f
        val base = minOf(maxWidth.value / 9.4f, maxHeight.value / 5.6f).coerceIn(11f, 26f)
        val lineHeight = base * 1.22f
        val gap = maxOf(5f, base * 0.42f)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.CenterStart),
            verticalArrangement = Arrangement.spacedBy(gap.dp),
        ) {
            if (!compact) {
                lines.getOrNull(active - 1)?.let { line ->
                    PosterLyricLine(
                        text = line.text,
                        size = base * 0.68f,
                        alpha = 0.45f,
                        lineHeight = lineHeight * 0.68f,
                    )
                }
            }
            PosterLyricLine(
                text = lines[active].text,
                size = base,
                alpha = 1f,
                lineHeight = lineHeight,
                active = true,
                maxLines = if (compact) 2 else 3,
            )
            if (!compact) {
                lines.getOrNull(active + 1)?.let { line ->
                    PosterLyricLine(
                        text = line.text,
                        size = base * 0.72f,
                        alpha = 0.66f,
                        lineHeight = lineHeight * 0.72f,
                    )
                }
            }
        }
    }
}

/** 背面朝上的卡：两道打码条表示「这里是一行字」，长度按曲名 / 歌手的字数。 */
@Composable
private fun RadioCardBack(track: Track) {
    val (titlePct, artistPct) = remember(track.title, track.artist) {
        RadioWall.redactionWidths(track.title, track.artist)
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(FoliaTheme.colors.surfaceVariant)
            .padding(FoliaSpacing.sm),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Box(
            Modifier
                .fillMaxWidth(titlePct / 100f)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(FoliaTheme.colors.primary.copy(alpha = 0.16f)),
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth(artistPct / 100f)
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(FoliaTheme.colors.primary.copy(alpha = 0.10f)),
        )
    }
}

/**
 * 电台背景：与卡牌那一圈同心的电波、电台带（每张卡的台线落在上面）、上半屏的几道轨道、
 * 正中卡上方的调频刻度与指针。纯装饰，不参与命中。
 */
@Composable
private fun RadioBackdrop(
    metrics: RadioMetrics,
    /** 正在播那张在轨道上的位置（浏览时为负）；null = 没有正在播的。 */
    anchorOffset: Float?,
    accent: Color,
    ink: Color,
) {
    val wave = remember(metrics) { RadioWall.waveCenter(metrics) }
    val station = remember(metrics) { RadioWall.stationRadius(metrics) }
    val upper = remember(metrics) { RadioWall.upperRings(metrics) }
    Canvas(Modifier.fillMaxSize()) {
        val cx = wave.first.dp.toPx()
        val cy = wave.second.dp.toPx()
        fun radius(dp: Float) = dp.dp.toPx()
        // 六道电波（原版 WAVE_SCALES）：隔一道虚线，最外两道更淡。
        val scales = floatArrayOf(0.62f, 0.78f, 0.9f, 1.12f, 1.26f, 1.44f)
        scales.forEachIndexed { index, scale ->
            val alpha = if (scale > 1f) 0.10f else 0.14f
            drawCircle(
                color = ink.copy(alpha = alpha),
                radius = radius(metrics.radius * scale),
                center = Offset(cx, cy),
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = if (index % 2 == 1) {
                        PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 10.dp.toPx()))
                    } else {
                        null
                    },
                ),
            )
        }
        // 上半屏的几道轨道：给「信号」留的构图，比电波更淡。
        upper.forEach { r ->
            drawCircle(
                color = ink.copy(alpha = 0.07f),
                radius = radius(r),
                center = Offset(cx, cy),
                style = Stroke(1.dp.toPx()),
            )
        }
        // 电台带：每张卡的台线落在这道弧上。
        drawCircle(
            color = accent.copy(alpha = 0.30f),
            radius = radius(station),
            center = Offset(cx, cy),
            style = Stroke(1.dp.toPx()),
        )

        // 调频刻度：正中那张卡上方一段，两端渐隐。
        val cardTop = metrics.centerY - metrics.nowSize / 2f
        val dialRadius = cy - (cardTop - 47f).dp.toPx() - 6.dp.toPx()
        val dialHalf = min(metrics.width * 0.2f, 300f).dp.toPx()
        val solid = dialHalf * 0.56f
        var angle = -28f
        var tick = 0
        while (angle <= 28f) {
            val rad = Math.toRadians(angle.toDouble())
            val x = cx + sin(rad).toFloat() * dialRadius
            val y = cy - cos(rad).toFloat() * dialRadius
            val distance = abs((x - cx) / density)
            val alpha = when {
                distance <= solid -> 0.34f
                distance >= dialHalf -> 0f
                else -> 0.34f * (1f - (distance - solid) / (dialHalf - solid))
            }
            val length = if (tick % 4 == 0) 9.dp.toPx() else 5.dp.toPx()
            if (alpha > 0f) {
                drawLine(
                    color = ink.copy(alpha = alpha),
                    start = Offset(x, y),
                    end = Offset(x, y + length),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            angle += 1.8f
            tick += 1
        }

        // 指针：绕电波圆心转到正在播那张的正上方，出窗就淡掉。
        if (anchorOffset != null) {
            val rect = RadioWall.cardRect(anchorOffset, metrics)
            val dx = rect.centerX - metrics.centerX
            val pivot = cy - (cardTop - 12f).dp.toPx()
            val needleAngle = if (pivot <= 0f) 0f else asin((dx * density / pivot).coerceIn(-1f, 1f))
            val bottom = (cardTop - 14f).dp.toPx()
            // 原版指针长度是卡上方空白的 55%（48–128），但手机上那段空白很浅，全画出来会压到卡面；
            // 这里收到 40–72dp，指向刻度就够。
            val length = max(40.dp.toPx(), min(72.dp.toPx(), cardTop.dp.toPx() * 0.3f))
            val x = cx + sin(needleAngle) * pivot
            drawLine(
                color = accent.copy(alpha = 0.7f),
                start = Offset(x, bottom),
                end = Offset(x, bottom - length),
                strokeWidth = 1.5.dp.toPx(),
            )
        }
    }
}

/* ------------------------------------------------------------------------------------------------
 * Chrome / 底部条 / 暗角
 * ---------------------------------------------------------------------------------------------- */

@Composable
private fun LatticeChrome(
    title: String,
    subtitle: String,
    form: LatticeWallForm,
    isPlaying: Boolean,
    canOperate: Boolean,
    onBack: () -> Unit,
    onToggle: () -> Unit,
    onShuffle: () -> Unit,
    onSwitchForm: (LatticeWallForm) -> Unit,
    /** 私人 FM 会话里才有：退出电台，回到普通队列。 */
    onStopFm: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = FoliaSpacing.sm, vertical = FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .foliaClickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = FoliaIcons.ArrowBack,
                contentDescription = "返回",
                tint = FoliaTheme.colors.primary,
            )
        }
        Column(Modifier.weight(1f).padding(start = FoliaSpacing.xs)) {
            Text(
                text = title,
                color = FoliaTheme.colors.primary,
                fontSize = FoliaType.rowEmphasis,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = FoliaTheme.colors.textTertiary,
                fontSize = FoliaType.tag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canOperate) {
            IconPlate(onClick = onShuffle) {
                Icon(FoliaIcons.Shuffle, contentDescription = "打乱队列", tint = FoliaTheme.colors.primary)
            }
            IconPlate(onClick = onToggle) {
                Icon(
                    imageVector = if (isPlaying) FoliaIcons.Pause else FoliaIcons.PlayArrow,
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    tint = FoliaTheme.colors.primary,
                )
            }
        }
        Box {
            IconPlate(onClick = { menu = true }) {
                Icon(FoliaIcons.MoreVert, contentDescription = "更多", tint = FoliaTheme.colors.primary)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                // 两种拼贴都可选：海报浮卡 / 歌词墙。
                LatticeWallForm.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(if (option == form) "· ${option.label()}" else option.label()) },
                        onClick = {
                            menu = false
                            onSwitchForm(option)
                        },
                    )
                }
                if (onStopFm != null) {
                    DropdownMenuItem(
                        text = { Text("退出私人 FM") },
                        onClick = {
                            menu = false
                            onStopFm()
                        },
                    )
                }
            }
        }
    }
}

private fun LatticeWallForm.label(): String = when (this) {
    LatticeWallForm.POSTER -> "海报浮卡"
    LatticeWallForm.WALL -> "歌词墙"
    LatticeWallForm.RADIO -> "电台"
}

@Composable
private fun IconPlate(onClick: () -> Unit, content: @Composable () -> Unit) {    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .foliaClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** 拼贴暗角（`lattice_vignette`）：四周压暗，中心留亮，让海报墙有"灯光打在墙上"的层次。 */
@Composable
private fun LatticeVignette() {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        val brush = remember(w, h) {
            Brush.radialGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                center = androidx.compose.ui.geometry.Offset(w / 2f, h * 0.42f),
                radius = maxOf(w, h) * 0.72f,
            )
        }
        Box(Modifier.fillMaxSize().background(brush))
    }
}

@Composable
private fun LatticeEmpty(onBack: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = FoliaIcons.Album,
                contentDescription = null,
                tint = FoliaTheme.colors.primary.copy(alpha = 0.2f),
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(FoliaSpacing.md))
            Text(
                text = "队列是空的",
                color = FoliaTheme.colors.primary.copy(alpha = 0.6f),
                fontSize = FoliaType.rowEmphasis,
            )
            Spacer(Modifier.height(FoliaSpacing.sm))
            Text(
                text = "回首页挑一首，它会排在这里",
                color = FoliaTheme.colors.textTertiary,
                fontSize = FoliaType.hint,
            )
            Spacer(Modifier.height(FoliaSpacing.lg))
            Text(
                text = "返回",
                color = FoliaTheme.colors.accent,
                fontSize = FoliaType.row,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .foliaClickable(onClick = onBack)
                    .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
            )
        }
    }
}
