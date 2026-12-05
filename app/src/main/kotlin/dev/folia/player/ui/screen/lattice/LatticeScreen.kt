@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.folia.player.ui.screen.lattice

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.model.LatticeLayout
import dev.folia.domain.model.LatticeRadioTile
import dev.folia.domain.color.HexColor
import dev.folia.domain.model.LatticeWallForm
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Track
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMotion

/**
 * 队列拼贴（Lattice）—— 契约 18 号 §4.6 / 20 号 §4.3。
 *
 * 播放页的第三种视图：把**当前队列**铺成一面海报墙（或一张电台卡）。
 *   - 数据只读：不重排队列、不偷偷改播放状态；点卡才发"从这首起播"的意图；
 *   - 壁面用原生布局（LazyVerticalStaggeredGrid / Box 摆位），没有任何 Canvas 自绘；
 *   - 设置消费：`lattice_wall_form` / `lattice_vignette` / `lattice_poster_tint*` /
 *     `lattice_badge_current_only`（契约 23 号播放页组）。
 *
 * 与 sonnet 的差异：sonnet 的 Lattice 是"无限拼贴平面 + 相机拖拽 + 翻牌交接 + 歌词层"；
 * 这里按契约允许的降级做成**可滚动的海报墙**（触屏上比无限平面更好操作），
 * 交接仍是整层淡入淡出（见 `BravaisMotion.HANDOFF_*`）。
 */
@Composable
fun LatticeScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    onBack: () -> Unit = {},
    onOpenPlayer: () -> Unit = {},
) {
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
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

    val currentIndex = snapshot.currentTrack?.let { current ->
        queue.indexOfFirst { it.id == current.id }
    } ?: -1

    BackHandler(onBack = onBack)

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
                        currentTrackId = snapshot.currentTrack?.id,
                        wDp = wDp,
                        loadCover = viewModel::loadCover,
                        tint = tint,
                        tintIntensity = tintIntensity,
                        tintColor = tintColor,
                        badgeCurrentOnly = badgeCurrentOnly,
                        reducedMotion = reducedMotion,
                        onPlay = { index -> viewModel.playQueue(queue, index) },
                        onOpenCurrent = onOpenPlayer,
                        onMoveToNext = viewModel::moveToNext,
                        onMoveToEnd = viewModel::moveToEnd,
                        onRemove = viewModel::removeAt,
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
                current = snapshot.currentTrack,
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
    wDp: Float,
    loadCover: suspend (Long, Int) -> android.graphics.Bitmap?,
    tint: Boolean,
    tintIntensity: Float,
    tintColor: Color,
    badgeCurrentOnly: Boolean,
    reducedMotion: Boolean,
    onPlay: (Int) -> Unit,
    onOpenCurrent: () -> Unit,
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
                    badgeCurrentOnly = badgeCurrentOnly,
                    tint = tint,
                    tintIntensity = tintIntensity,
                    tintColor = tintColor,
                    loadCover = loadCover,
                    onClick = {
                        if (isCurrent) onOpenCurrent() else onPlay(index)
                    },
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
    badgeCurrentOnly: Boolean,
    tint: Boolean,
    tintIntensity: Float,
    tintColor: Color,
    loadCover: suspend (Long, Int) -> android.graphics.Bitmap?,
    onClick: () -> Unit,
    onMoveToNext: () -> Unit,
    onMoveToEnd: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f / LatticeLayout.POSTER_ASPECT)
            .clip(RoundedCornerShape(FoliaRadius.xl))
            .background(FoliaTheme.colors.surfaceVariant)
            .then(
                if (isCurrent) {
                    Modifier.border(2.dp, FoliaTheme.colors.accent, RoundedCornerShape(FoliaRadius.xl))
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
        if (!badgeCurrentOnly || isCurrent) {
            Text(
                text = "%02d".format(index + 1),
                color = Color.White.copy(alpha = 0.62f),
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(FoliaSpacing.sm),
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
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
            if (track.artist.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.artist,
                    color = Color.White.copy(alpha = 0.66f),
                    fontSize = FoliaType.hint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isCurrent) {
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
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("下一首播放") }, onClick = { menu = false; onMoveToNext() })
            DropdownMenuItem(text = { Text("移到队尾") }, onClick = { menu = false; onMoveToEnd() })
            DropdownMenuItem(text = { Text("从队列移除") }, onClick = { menu = false; onRemove() })
        }
    }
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
                DropdownMenuItem(
                    text = { Text(if (form == LatticeWallForm.POSTER) "切换为电台" else "切换为海报墙") },
                    onClick = {
                        menu = false
                        onSwitchForm(
                            if (form == LatticeWallForm.POSTER) LatticeWallForm.RADIO else LatticeWallForm.POSTER,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun IconPlate(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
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
