@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.folia.player.ui.screen.lattice

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.color.HexColor
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LatticeLayout
import dev.folia.domain.model.LatticeRadioTile
import dev.folia.domain.model.LatticeWallForm
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.TimedLine
import dev.folia.domain.model.Track
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.state.suite.LibraryWallLookViewModel
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMotion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.pow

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
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val lyrics by lyricsViewModel.state.collectAsStateWithLifecycle()
    val wallLook by wallLookViewModel.state.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current

    val form = LatticeWallForm.fromId(settings["lattice_wall_form"])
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
                        onSelect = { selected ->
                            val index = queue.indexOfFirst { it.id == selected.id }
                            if (index >= 0) viewModel.playQueue(queue, index)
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
                        onSelect = { index -> viewModel.playQueue(queue, index) },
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
            title = "队列",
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
                settingsViewModel.set("lattice_wall_form", next.id)
            },
            canOperate = queue.isNotEmpty(),
        )

        if (queue.isNotEmpty()) {
            LatticeNowPlayingBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                current = currentTrack,
                isPlaying = snapshot.status == PlaybackStatus.PLAYING,
                loadCover = viewModel::loadCover,
                onOpenPlayer = onOpenPlayer,
                onToggle = viewModel::togglePlayback,
            )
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

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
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
                        imageVector = Icons.Filled.PlayArrow,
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
    Text(
        text = text,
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
        expandedChrome = { cardId ->
            if (cardId == currentTrackId) {
                LatticeWallChrome(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    isPlaying = isPlaying,
                    onToggle = onToggle,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onSeek = onSeek,
                    onOpenPlayer = onOpenPlayer,
                )
            }
        },
        autoExpandCardId = currentTrackId,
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
                icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                description = if (isPlaying) "暂停" else "播放",
                onClick = onToggle,
            )
            ChromeIconButton(
                icon = Icons.Filled.SkipPrevious,
                description = "上一首",
                onClick = onPrevious,
            )
            ChromeIconButton(
                icon = Icons.Filled.SkipNext,
                description = "下一首",
                onClick = onNext,
            )
            Spacer(Modifier.weight(1f))
            // `.lattice-chrome-time`：等宽、20px、不透明度 .6，贴着右侧那颗箭头。
            Text(
                text = "${formatTime(positionMs)} / ${formatTime(durationMs)}",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 20.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(8.dp))
            ChromeIconButton(
                icon = Icons.AutoMirrored.Filled.OpenInNew,
                description = "打开播放页",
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

@Composable
private fun ChromeIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    dimmed: Boolean = false,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier = Modifier
            .size(86.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (pressed) Color.White.copy(alpha = 0.16f) else Color.Transparent,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = description,
                onClick = onClick,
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

/** 进度条：2px 轨道 + 同色填充，无圆点（sonnet `edgeStyle="square"`）；命中高度 36。 */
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
                    // 只有一行歌词：直接居中，不摆那一串空行。
                    Text(
                        text = lines[active].text,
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
    Text(
        text = text,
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
private fun RadioWall(
    queue: List<Track>,
    currentIndex: Int,
    wDp: Float,
    hDp: Float,
    loadCover: suspend (Long, Int) -> android.graphics.Bitmap?,
    tint: Boolean,
    tintIntensity: Float,
    tintColor: Color,
    reducedMotion: Boolean,
    onSelect: (Int) -> Unit,
) {
    val safeCurrent = currentIndex.coerceAtLeast(0)
    val tiles = remember(queue.size, safeCurrent, wDp, hDp) {
        LatticeLayout.radio(queue.size, safeCurrent, wDp, hDp)
    }
    Box(Modifier.fillMaxSize()) {
        tiles.forEach { tile ->
            val track = queue.getOrNull(tile.index) ?: return@forEach
            val scale by animateFloatAsState(
                targetValue = tile.scale,
                animationSpec = tween(if (reducedMotion) 0 else 260),
                label = "radio-scale",
            )
            Box(
                Modifier
                    .graphicsLayer {
                        translationX = tile.centerX - tile.width / 2f
                        translationY = tile.centerY - tile.height / 2f
                        scaleX = scale
                        scaleY = scale
                        alpha = tile.alpha
                    }
                    .width(tile.width.dp)
                    .height(tile.height.dp)
                    .clip(RoundedCornerShape(FoliaRadius.xl))
                    .background(FoliaTheme.colors.surfaceVariant)
                    .then(
                        if (tile.offset == 0) {
                            Modifier.border(2.dp, FoliaTheme.colors.accent, RoundedCornerShape(FoliaRadius.xl))
                        } else {
                            Modifier
                        },
                    )
                    .foliaTap { onSelect(tile.index) },
            ) {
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
                                tintColor.copy(
                                    alpha = (tintIntensity * 0.34f).coerceIn(0f, 0.34f),
                                ),
                            ),
                    )
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.5f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.8f),
                            ),
                        ),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(FoliaSpacing.md),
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
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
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
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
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
            )
            Text(
                text = subtitle,
                color = FoliaTheme.colors.textTertiary,
                fontSize = FoliaType.tag,
            )
        }
        if (canOperate) {
            IconPlate(onClick = onShuffle) {
                Icon(Icons.Filled.Shuffle, contentDescription = "打乱队列", tint = FoliaTheme.colors.primary)
            }
            IconPlate(onClick = onToggle) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    tint = FoliaTheme.colors.primary,
                )
            }
        }
        Box {
            IconPlate(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "更多", tint = FoliaTheme.colors.primary)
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

@Composable
private fun LatticeNowPlayingBar(
    modifier: Modifier = Modifier,
    current: Track?,
    isPlaying: Boolean,
    loadCover: suspend (Long, Int) -> android.graphics.Bitmap?,
    onOpenPlayer: () -> Unit,
    onToggle: () -> Unit,
) {
    if (current == null) return
    Row(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm)
            .clip(RoundedCornerShape(percent = 50))
            .background(FoliaTheme.colors.surface.copy(alpha = if (FoliaTheme.colors.isDark) 0.92f else 0.95f))
            .border(1.dp, FoliaTheme.colors.line2, RoundedCornerShape(percent = 50))
            .foliaTap(onClick = onOpenPlayer)
            .padding(FoliaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(FoliaRadius.md))
                .background(FoliaTheme.colors.surfaceVariant),
        ) {
            FoliaCover(
                key = current.albumId,
                load = { if (current.albumId >= 0) loadCover(current.albumId, 128) else null },
                modifier = Modifier.fillMaxSize(),
                contentDescription = current.title,
            )
            if (current.albumId < 0) {
                Icon(
                    imageVector = Icons.Filled.Album,
                    contentDescription = null,
                    tint = FoliaTheme.colors.primary.copy(alpha = 0.2f),
                    modifier = Modifier.align(Alignment.Center).size(20.dp),
                )
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = FoliaSpacing.sm)) {
            Text(
                text = current.title,
                color = FoliaTheme.colors.primary,
                fontSize = FoliaType.queueTitle,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = current.artist,
                color = FoliaTheme.colors.textTertiary,
                fontSize = FoliaType.queueSubtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(FoliaTheme.colors.primary.copy(alpha = 0.1f))
                .foliaClickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "暂停" else "播放",
                tint = FoliaTheme.colors.primary,
            )
        }
    }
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
            .statusBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Filled.Album,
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
