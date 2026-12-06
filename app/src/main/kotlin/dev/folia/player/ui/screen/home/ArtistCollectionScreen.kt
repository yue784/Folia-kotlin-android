package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.player.ui.feature.hexgrid.geometry.ArtistGridCardBox
import dev.folia.player.ui.feature.hexgrid.geometry.buildArtistGridCoords
import dev.folia.player.ui.feature.hexgrid.geometry.resolveArtistGridCardBox
import dev.folia.player.ui.feature.hexgrid.state.rememberHexGridCamera
import dev.folia.player.ui.feature.hexgrid.view.HexGridItemUi
import dev.folia.player.ui.feature.hexgrid.view.HexGridView
import dev.folia.player.ui.feature.hexgrid.view.HexItemKind
import dev.folia.player.ui.feature.hexgrid.view.PolaroidLayout
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.screen.command.ArtistAction
import dev.folia.player.ui.screen.command.LocalArtistSurface
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatTime
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 歌手页（artist surface · 契约 02 §2）。
 *
 * 与 sonnet `artist/ArtistGridView.tsx` 同构：**六边形空间画布**，不是线性滚动。
 * 墙上混排四类节点（`buildArtistGridCoords`）：
 *
 * ```
 *            热门歌曲（z ≤ −1，最多 10 张）
 *   头像(0)        简介(1)
 *            专辑（z ≥ 1）
 * ```
 *
 * 相机、拖拽、焦点、惯性全部由 [HexGridView] 承担；本页只负责：
 * 组条目、算尺寸（[resolveArtistGridCardBox]）、chrome（返回 / 加入队列 / 全部歌曲 /
 * 标题胶囊）、信息面板、简介全文弹窗，以及两枚随相机漂移的分区水印字。
 *
 * ## 与 sonnet 的差异（登记，非缩水）
 * - 键盘快捷键（`useArtistGridShortcuts`）不接：本端是纯触摸端，无外接键盘；
 * - 「编辑实体」（`onEditEntity`）不给：安卓本地库是 MediaStore 直读，没有可编辑的实体记录；
 * - 移形换影的封面飞行（morph fly-in）依赖跨页面封面快照，属转场系统（契约 20），此处按普通级联入场。
 */
@Composable
fun ArtistCollectionScreen(
    descriptor: LibraryCollectionDescriptor,
    tracks: List<Track>,
    albums: List<LibraryCollectionDescriptor>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onOpenAlbum: (LibraryCollectionDescriptor) -> Unit,
    currentTrackId: String? = null,
    /** 「加入队列」：把热门歌曲整体入队；null = 不画这颗按钮。 */
    onEnqueue: ((List<Track>) -> Unit)? = null,
    /** 「全部歌曲」：压一层只含该歌手曲目的集合页；null = 不画这颗按钮。 */
    onOpenAllSongs: (() -> Unit)? = null,
    minCardScale: Float = FoliaHexGrid.minScaleDefault,
    minCardOpacity: Float = FoliaHexGrid.minOpacityDefault,
    squareCards: Boolean = false,
    layoutMode: PolaroidLayout = PolaroidLayout.FULL_BLEED,
) {
    val colors = FoliaTheme.colors
    val coverAlbumId = (descriptor as? LibraryCollectionDescriptor.Local)?.coverAlbumId ?: -1L
    val camera = rememberHexGridCamera("artist:${descriptor.id}")
    var showFullBio by rememberSaveable { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = showFullBio || showInfo) {
        if (showFullBio) showFullBio = false else showInfo = false
    }
    BackHandler(enabled = !showFullBio && !showInfo, onBack = onBack)

    // 歌手页作用域：把「这一屏能做什么」发布给命令面板（播放 / 随机 / 入队 / 全部歌曲 / 信息面板）。
    // 页面离开即撤销，命令随之消失——不留点了没反应的条目。
    val artistScope = LocalArtistSurface.current
    val artistToken = remember(descriptor) { Any() }
    DisposableEffect(artistScope, artistToken) {
        onDispose { artistScope?.detach(artistToken) }
    }

    // 热门歌曲最多 10 首（`artistInfo.topSongs` 的口径）；其余走「全部歌曲」。
    val topSongs = remember(tracks) { tracks.take(10) }
    val statsLine = remember(descriptor, tracks, albums) {
        buildList {
            add("${descriptor.trackCount ?: tracks.size} 首歌")
            add("${descriptor.albumCount ?: albums.size} 张专辑")
        }.joinToString(" • ")
    }

    LaunchedEffect(
        artistScope,
        artistToken,
        descriptor,
        topSongs,
        tracks,
        statsLine,
        showInfo,
        onEnqueue,
        onOpenAllSongs,
    ) {
        val canEnqueue = onEnqueue != null && topSongs.isNotEmpty()
        val canOpenAll = onOpenAllSongs != null
        artistScope?.attach(
            token = artistToken,
            title = descriptor.name,
            detail = statsLine,
            available = buildSet {
                if (topSongs.isNotEmpty()) {
                    add(ArtistAction.PLAY_TOP)
                    add(ArtistAction.SHUFFLE_PLAY)
                }
                if (canEnqueue) add(ArtistAction.ENQUEUE_TOP)
                if (canOpenAll) add(ArtistAction.OPEN_ALL_SONGS)
                add(ArtistAction.TOGGLE_INFO)
            },
            currentKey = if (showInfo) "info" else "",
            handler = { action ->
                when (action) {
                    ArtistAction.PLAY_TOP -> onPlay(topSongs, 0)
                    ArtistAction.SHUFFLE_PLAY -> {
                        val shuffled = tracks.shuffled()
                        if (shuffled.isNotEmpty()) onPlay(shuffled, 0)
                    }
                    ArtistAction.ENQUEUE_TOP -> onEnqueue?.invoke(topSongs)
                    ArtistAction.OPEN_ALL_SONGS -> onOpenAllSongs?.invoke()
                    ArtistAction.TOGGLE_INFO -> showInfo = !showInfo
                }
            },
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        val viewportWidthDp = maxWidth.value
        val box = remember(viewportWidthDp, squareCards) {
            resolveArtistGridCardBox(viewportWidthDp).let { if (squareCards) it.squared() else it }
        }

        val items = remember(topSongs, albums, descriptor, coverAlbumId, box) {
            buildList {
                add(
                    HexGridItemUi(
                        id = "artist-avatar:${descriptor.id}",
                        name = descriptor.name,
                        coverAlbumId = coverAlbumId,
                        kind = HexItemKind.AVATAR,
                        widthDp = box.avatarSize,
                        heightDp = box.avatarSize,
                    ),
                )
                add(
                    HexGridItemUi(
                        id = "artist-bio:${descriptor.id}",
                        name = descriptor.name,
                        subtitle = descriptor.description?.lineSequence()?.firstOrNull().orEmpty(),
                        longText = descriptor.description.orEmpty(),
                        footnote = statsLine,
                        kind = HexItemKind.BIO,
                        widthDp = box.bioWidth,
                        heightDp = box.bioHeight,
                    ),
                )
                topSongs.forEach { track ->
                    add(
                        HexGridItemUi(
                            id = track.id,
                            name = track.title,
                            subtitle = track.artist,
                            detail = track.album,
                            durationText = formatTime(track.durationMs),
                            coverAlbumId = track.albumId,
                            isTrack = true,
                        ),
                    )
                }
                albums.forEach { album ->
                    add(
                        HexGridItemUi(
                            id = album.id,
                            name = album.name,
                            subtitle = album.description.orEmpty(),
                            coverAlbumId = (album as? LibraryCollectionDescriptor.Local)?.coverAlbumId ?: -1L,
                        ),
                    )
                }
            }
        }

        val coords = remember(topSongs.size, albums.size, box) {
            buildArtistGridCoords(topSongs.size, albums.size, box.spacingX, box.spacingY)
        }

        // ---- 背景：封面的重度模糊（`scale-110 blur-[30px]`，日 0.18 / 夜 0.12）----
        if (coverAlbumId >= 0) {
            FoliaCover(
                key = "artist-bg-$coverAlbumId",
                load = { loadCover(coverAlbumId, 256) },
                modifier = Modifier
                    .fillMaxSize()
                    .blur(30.dp),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.background.copy(alpha = if (colors.isDark) 0.88f else 0.82f)),
            )
        }

        // ---- 画布 ----
        HexGridView(
            items = items,
            camera = camera,
            loadCover = loadCover,
            onSelect = { index ->
                when {
                    index == 1 -> showFullBio = true
                    index >= 2 && index < 2 + topSongs.size -> {
                        val track = topSongs[index - 2]
                        val globalIndex = tracks.indexOfFirst { it.id == track.id }
                        onPlay(tracks, if (globalIndex >= 0) globalIndex else 0)
                    }
                    index >= 2 + topSongs.size -> {
                        albums.getOrNull(index - 2 - topSongs.size)?.let(onOpenAlbum)
                    }
                }
            },
            emptyMessage = "这位歌手还没有可展示的歌曲",
            modifier = Modifier.fillMaxSize(),
            layoutMode = layoutMode,
            currentId = currentTrackId,
            minCardScale = minCardScale,
            minCardOpacity = minCardOpacity,
            coordsOverride = coords,
            boxOverride = box.envelope(),
            initialFocusIndex = 1,
        )

        // ---- 分区水印字：随相机漂移（`opacity-[0.06]` 的 serif 大字）----
        val density = LocalDensity.current
        val watermarkStyle = androidx.compose.ui.text.TextStyle(
            color = colors.primary.copy(alpha = 0.06f),
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Serif,
            letterSpacing = 6.sp,
        )
        Text(
            text = "热门歌曲",
            style = watermarkStyle,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.Center)
                .offset {
                    IntOffset(
                        ((-box.spacingX * 2.55f) * density.density + camera.dragX).roundToInt(),
                        ((-box.spacingY * 0.42f) * density.density + camera.dragY).roundToInt(),
                    )
                },
        )
        Text(
            text = "专辑",
            style = watermarkStyle,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.Center)
                .offset {
                    IntOffset(
                        ((box.spacingX * 0.45f) * density.density + camera.dragX).roundToInt(),
                        ((box.spacingY * 0.52f) * density.density + camera.dragY).roundToInt(),
                    )
                },
        )

        // ---- Header：返回 + 加入队列 + 全部歌曲 ----
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(FoliaSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.md),
        ) {
            FoliaIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                circular = true,
                container = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f),
            )
            if (onEnqueue != null) {
                ArtistHeaderPill(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    label = "加入热门歌曲",
                    expanded = viewportWidthDp >= 640f,
                    enabled = topSongs.isNotEmpty(),
                    onClick = { onEnqueue(topSongs) },
                )
            }
            if (onOpenAllSongs != null) {
                ArtistHeaderPill(
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    label = "全部歌曲",
                    expanded = viewportWidthDp >= 640f,
                    enabled = tracks.isNotEmpty(),
                    onClick = onOpenAllSongs,
                )
            }
        }

        // ---- 标题胶囊：点开左侧信息面板 ----
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 20.dp)
                .widthIn(max = 240.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.background.copy(alpha = if (colors.isDark) 0.42f else 0.30f))
                .foliaTap { showInfo = !showInfo }
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = descriptor.name,
                color = colors.primary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "歌手",
                color = colors.primary.copy(alpha = 0.5f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }

        ArtistInfoPanel(
            visible = showInfo,
            name = descriptor.name,
            coverAlbumId = coverAlbumId,
            loadCover = loadCover,
            stats = statsLine,
            description = descriptor.description.orEmpty(),
            onClose = { showInfo = false },
        )

        if (showFullBio) {
            ArtistBioDialog(
                name = descriptor.name,
                description = descriptor.description.orEmpty(),
                aliases = descriptor.description?.lineSequence()?.firstOrNull().orEmpty(),
                onDismiss = { showFullBio = false },
            )
        }
    }
}

/** 方卡开关（`squareGridCardBox` 的歌手页等价：只改卡与间距，头像/简介尺寸不动）。 */
private fun ArtistGridCardBox.squared(): ArtistGridCardBox {
    val side = sqrt(cardWidth * cardHeight).roundToInt().toFloat()
    return copy(
        cardWidth = side,
        cardHeight = side,
        spacingX = spacingX * (side / cardWidth),
        spacingY = spacingY * (side / cardHeight),
    )
}

/** 左上角胶囊按钮（`ArtistHeaderPillButton`：窄屏 40dp 圆、宽屏带字）。 */
@Composable
private fun ArtistHeaderPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    expanded: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .height(40.dp)
            .then(if (expanded) Modifier else Modifier.width(40.dp))
            .clip(RoundedCornerShape(percent = 50))
            .background(if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f))
            .foliaClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (expanded) 14.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) Arrangement.spacedBy(6.dp) else Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = colors.primary.copy(alpha = if (enabled) 0.9f else 0.4f),
            modifier = Modifier.size(16.dp),
        )
        if (expanded) {
            Text(
                text = label,
                color = colors.primary.copy(alpha = if (enabled) 0.9f else 0.4f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** 左侧切入信息面板（`ArtistGridInfoCutInPanel`）：封面 + 统计 + 简介。 */
@Composable
private fun ArtistInfoPanel(
    visible: Boolean,
    name: String,
    coverAlbumId: Long,
    loadCover: suspend (Long, Int) -> Bitmap?,
    stats: String,
    description: String,
    onClose: () -> Unit,
) {
    val colors = FoliaTheme.colors
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(FoliaMotion.unfoldMs)) +
            slideInHorizontally(tween(FoliaMotion.unfoldMs)) { -it / 3 },
        exit = fadeOut(tween(FoliaMotion.fastMs)) +
            slideOutHorizontally(tween(FoliaMotion.fastMs)) { -it / 3 },
    ) {
        Column(
            modifier = Modifier
                .statusBarsPadding()
                .padding(start = FoliaSpacing.lg, top = 96.dp, bottom = 24.dp)
                .width(320.dp)
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(colors.card.copy(alpha = if (colors.isDark) 0.82f else 0.90f))
                .border(1.dp, colors.line2, RoundedCornerShape(24.dp))
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    color = colors.primary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FoliaIconButton(
                    icon = Icons.Filled.Close,
                    contentDescription = "关闭",
                    onClick = onClose,
                    size = 28.dp,
                    iconSize = 16.dp,
                    tint = colors.textSecondary,
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surfaceVariant),
            ) {
                if (coverAlbumId >= 0) {
                    FoliaCover(
                        key = "artist-info-$coverAlbumId",
                        load = { loadCover(coverAlbumId, 512) },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Album,
                        contentDescription = null,
                        tint = colors.primary.copy(alpha = 0.2f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(64.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stats,
                color = colors.primary.copy(alpha = 0.55f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (description.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = description,
                    color = colors.primary.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}

/** 简介全文弹窗（`showFullBio`）：黑幕 + 卡片，点空白关闭。 */
@Composable
private fun ArtistBioDialog(
    name: String,
    description: String,
    aliases: String,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.60f))
            .foliaTap(onClick = onDismiss)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(colors.card.copy(alpha = if (colors.isDark) 0.94f else 0.98f))
                .border(1.dp, colors.line2, RoundedCornerShape(24.dp))
                .foliaTap { }
                .padding(28.dp),
        ) {
            Text(
                text = "BIOGRAPHY",
                color = colors.primary.copy(alpha = 0.4f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = name,
                color = colors.primary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            if (aliases.isNotBlank() && aliases != name) {
                Text(
                    text = aliases,
                    color = colors.primary.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = description.ifBlank { "这位歌手还没有留下简介。" },
                color = colors.primary.copy(alpha = 0.8f),
                fontSize = 14.sp,
                lineHeight = 22.sp,
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            )
        }
    }
}
