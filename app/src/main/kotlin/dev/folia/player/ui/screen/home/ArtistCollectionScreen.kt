package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.player.ui.feature.hexgrid.geometry.ArtistGridCardBox
import dev.folia.player.ui.feature.hexgrid.geometry.buildArtistGridCoords
import dev.folia.player.ui.feature.hexgrid.geometry.fitGridViewCardBoxToViewport
import dev.folia.player.ui.feature.hexgrid.geometry.resolveArtistGridCardBox
import dev.folia.player.ui.feature.hexgrid.state.rememberHexGridCamera
import dev.folia.player.ui.feature.hexgrid.view.HexEntranceStyle
import dev.folia.player.ui.feature.hexgrid.view.HexGridItemUi
import dev.folia.player.ui.feature.hexgrid.view.HexGridView
import dev.folia.player.ui.feature.hexgrid.view.HexItemKind
import dev.folia.player.ui.feature.hexgrid.view.PolaroidLayout
import dev.folia.player.ui.feature.morph.LocalMorphFlight
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.foliaBackdropSource
import dev.folia.player.ui.kit.rememberFoliaBackdrop
import dev.folia.player.ui.screen.command.ArtistAction
import dev.folia.player.ui.screen.command.LocalArtistSurface
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.util.formatTime
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 歌手页（artist surface · 契约 02 §2；major `grid/artist/ArtistGridView.tsx`）。
 *
 * 与 major 同构：**六边形空间画布**，不是线性滚动。墙上四类节点（`buildArtistGridCoords`）：
 *
 * ```
 *            热门歌曲（z ≤ −1，最多 10 张）
 *   头像(0)        简介(1)
 *            专辑（z ≥ 1）
 * ```
 *
 * 本页只负责：组条目、算尺寸（[resolveArtistGridCardBox]）、chrome（返回 / 热门歌曲加入队列 /
 * 全部歌曲 / 标题开合信息面板 / 错误重试）、左切信息面板（[GridArtistInfoPanel]）、
 * 右下「查看专辑」列表、简介全文（[GridArtistBioSheet]），以及两枚随相机漂移的分区水印字。
 * 相机、拖拽、焦点、惯性全部由 [HexGridView] 承担。
 *
 * 与 major 的差异（均因本端没有对应数据/能力，未画假按钮）：
 * - 键盘快捷键、Escape 阶梯、命令面板筛选与「编辑歌手实体」不接：纯触摸端，且本地库是
 *   MediaStore 直读聚合，没有可编辑的实体记录；
 * - 本地歌手是同步聚合数据：没有热门度排序（取曲序前 10）、没有分页/后台加载；
 *   [loadError] + [onReload] 只是给宿主预留的错误/重载入口，默认不画；
 * - 别名（`aliases`）与歌手简介在本地聚合里没有来源，简介卡副题留空、正文用占位文案；
 * - 移形换影：从首页歌手卡进入时飞行落到头像（index 0）；简介卡延迟淡入，其余卡径向就位；
 *   进入按 major `ArtistGridView.tsx` 的根淡入 300ms；顶层从首页进入的返程走 400ms 页面淡出 +
 *   其余卡散开、飞行回首页卡；嵌套 push 的返程飞行依赖卡片采集，本端暂无采集层，返回直接回退。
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
    /** 「热门歌曲加入队列」：把热门歌曲整体入队；null = 不画这颗按钮。 */
    onEnqueue: ((List<Track>) -> Unit)? = null,
    /** 「全部歌曲」：压一层只含该歌手曲目的集合页；null = 不画这颗按钮。 */
    onOpenAllSongs: (() -> Unit)? = null,
    minCardScale: Float = FoliaHexGrid.minScaleDefault,
    minCardOpacity: Float = FoliaHexGrid.minOpacityDefault,
    squareCards: Boolean = false,
    /** 默认相纸卡（major `gridViewFullBleedCover` 默认 false）；宿主按设置传入，见 `CollectionSurfaceHost`。 */
    layoutMode: PolaroidLayout = PolaroidLayout.POLAROID,
    /** 歌手数据读取失败时的文案；null = 正常（本地聚合为同步数据，默认不进入错误态）。 */
    loadError: String? = null,
    /** 「重试」：仅在 [loadError] 非空时画在右上角；null = 不画。 */
    onReload: (() -> Unit)? = null,
    /** 标题长按 = 打开命令面板（触摸端没有 Ctrl+K）；null = 不接。 */
    onOpenCommands: (() -> Unit)? = null,
    /** 底部共享播放条（与首页/集合/目录同一个 HomePlayerBar）；打开播放页。 */
    onOpenPlayer: () -> Unit = {},
    /** 播放条右端账户钮；null = 不画。 */
    onOpenAccount: (() -> Unit)? = null,
    accountAvatarUrl: String? = null,
    accountSignedIn: Boolean = false,
    /** 顶层从首页打开的这一层允许返程飞回首页卡（major `gridHostTransitions.beforeBack`）。 */
    allowReturnFlight: Boolean = false,
    /** 栈深 > 1 的嵌套层返回允许返程飞回上一层中心卡（`armNestedExit`）；目录/搜索入口不开。 */
    allowNestedFlight: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val coverAlbumId = (descriptor as? LibraryCollectionDescriptor.Local)?.coverAlbumId ?: -1L
    val description = descriptor.description.orEmpty()
    val camera = rememberHexGridCamera("artist:${descriptor.id}")
    var showFullBio by rememberSaveable { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var showAlbums by rememberSaveable { mutableStateOf(false) }

    val reducedMorph = LocalReducedMorph.current
    val morph = LocalMorphFlight.current
    val heroBounds = remember { mutableStateOf<Rect?>(null) }
    var pageExiting by remember { mutableStateOf(false) }
    var scatterNonce by remember(camera) { mutableIntStateOf(0) }
    val performBack: () -> Unit = performBack@ {
        if (pageExiting) return@performBack
        val hero = heroBounds.value
        val canFlyBack = allowReturnFlight || allowNestedFlight
        val flying = canFlyBack && !reducedMorph && hero != null && coverAlbumId >= 0 &&
            morph?.armExit(coverAlbumId, hero, nested = allowNestedFlight) == true
        if (flying) {
            // 立刻退页：导航根保留本屏 400ms 淡出并让来屏同时淡入，散开与返程飞行并行。
            pageExiting = true
            scatterNonce += 1
        }
        onBack()
    }

    // 返回键阶梯按 major：简介全文 → 专辑列表 → 信息面板 → 退出歌手页。
    BackHandler(enabled = showFullBio || showAlbums || showInfo) {
        when {
            showFullBio -> showFullBio = false
            showAlbums -> showAlbums = false
            else -> showInfo = false
        }
    }
    BackHandler(enabled = !showFullBio && !showAlbums && !showInfo, onBack = performBack)

    // 歌手页作用域：把「这一屏能做什么」发布给命令面板（播放 / 随机 / 入队 / 全部歌曲 / 信息面板）。
    // 页面离开即撤销，命令随之消失——不留点了没反应的条目。
    val artistScope = LocalArtistSurface.current
    val artistToken = remember(descriptor) { Any() }
    DisposableEffect(artistScope, artistToken) {
        onDispose { artistScope?.detach(artistToken) }
    }

    // 热门歌曲最多 10 首（`artistInfo.topSongs` 的口径）；其余走「全部歌曲」。
    val topSongs = remember(tracks) { tracks.take(10) }
    val trackCount = descriptor.trackCount ?: tracks.size
    val albumCount = descriptor.albumCount ?: albums.size
    val statsLine = "$trackCount 首歌 • $albumCount 张专辑"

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

    val backdrop = rememberFoliaBackdrop()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .foliaBackdropSource(backdrop),
        ) {
        val viewportWidthDp = this@BoxWithConstraints.maxWidth.value
        val viewportHeightDp = this@BoxWithConstraints.maxHeight.value
        val tier = resolveGridArtistHeaderTier(viewportWidthDp)
        // major：方卡只在全出血封面下生效（`gridViewSquareCards && fullBleedCover`）。
        val useSquareCards = squareCards && layoutMode == PolaroidLayout.FULL_BLEED
        // 横竖屏比例适配：800×360 这类矮视口把歌手页的**整只异构卡盒**（头像/简介/卡/间距/衰减）
        // 按焦点卡 ≤ 视口高 70% 等比缩小；坐标由缩放后的 spacing 重新生成，卡尺寸与坐标一致。
        // 与集合页共用同一个 fit 公式（HexGridView 对 boxOverride 不再二次缩放，避免错位）。
        val box = remember(viewportWidthDp, viewportHeightDp, useSquareCards) {
            val raw = resolveArtistGridCardBox(viewportWidthDp).let { if (useSquareCards) it.squared() else it }
            val envelope = raw.envelope()
            val fitted = fitGridViewCardBoxToViewport(envelope, viewportHeightDp, FoliaHexGrid.centerScale)
            val factor = if (envelope.cardHeight > 0f) fitted.cardHeight / envelope.cardHeight else 1f
            if (factor >= 0.9999f) {
                raw
            } else {
                raw.copy(
                    cardWidth = raw.cardWidth * factor,
                    cardHeight = raw.cardHeight * factor,
                    spacingX = raw.spacingX * factor,
                    spacingY = raw.spacingY * factor,
                    maxDistance = raw.maxDistance * factor,
                    lodStart = raw.lodStart * factor,
                    lodEnd = raw.lodEnd * factor,
                    avatarSize = raw.avatarSize * factor,
                    bioWidth = raw.bioWidth * factor,
                    bioHeight = raw.bioHeight * factor,
                )
            }
        }

        // major 的网格条目顺序：0 头像、1 简介、2.. 热门歌曲、之后专辑。
        val items = remember(topSongs, albums, descriptor, coverAlbumId, box, statsLine) {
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
                        longText = description,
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

        // ---- 背景：第一首热门歌曲封面的重度模糊（major `scale-110 blur-[30px]`，日 0.18 / 夜 0.12）----
        val backgroundAlbumId = topSongs.firstOrNull()?.albumId?.takeIf { it >= 0 } ?: coverAlbumId
        if (backgroundAlbumId >= 0) {
            FoliaCover(
                key = "artist-bg-$backgroundAlbumId",
                load = { loadCover(backgroundAlbumId, 256) },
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

        val errorText = loadError?.takeIf { it.isNotBlank() }
        if (errorText != null) {
            // 读取失败：与集合页同一句「加载失败：…」，重试在右上角胶囊上。
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "加载失败：$errorText",
                    color = colors.primary.copy(alpha = 0.40f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        } else {
            // ---- 画布 ----
            HexGridView(
                items = items,
                camera = camera,
                loadCover = loadCover,
                onSelect = { index ->
                    when {
                        // 简介卡：只有已聚焦时才会走到 onSelect；没有简介就不展开（major 的 showFullBio 条件）。
                        index == 1 -> if (description.isNotBlank()) showFullBio = true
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
                // major ArtistGridView：头像（0）是移形换影落点、也是径向原点；简介（1）独立淡入。
                entranceStyle = HexEntranceStyle.ARTIST,
                radialOriginIndex = 0,
                morphLandingIndex = 0,
                scatterNonce = scatterNonce,
                onHeroBounds = { rect -> heroBounds.value = rect },
            )

            // ---- 分区水印字：随相机漂移（`opacity-[0.06]` 的 serif 大字；`text-2xl md:text-3xl`）----
            val density = LocalDensity.current
            val watermarkFontSize = if (viewportWidthDp >= 768f) 30.sp else 24.sp
            val watermarkStyle = TextStyle(
                color = colors.primary.copy(alpha = 0.06f),
                fontSize = watermarkFontSize,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Serif,
                // tracking-[0.25em]：字距随字号走。
                letterSpacing = if (viewportWidthDp >= 768f) 7.5.sp else 6.sp,
            )
            // major `artistGrid.popularSongs` / `artistGrid.artistAlbums`（`white-space: nowrap`）：
            // 水印是世界坐标里的大字，宽度可能超过视口，用 unbounded 量出全文再由 Box 居中。
            Text(
                text = "时下流行 / POPULAR",
                style = watermarkStyle,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.Center)
                    .wrapContentWidth(unbounded = true)
                    .offset {
                        IntOffset(
                            ((-box.spacingX * 2.55f) * density.density + camera.dragX).roundToInt(),
                            ((-box.spacingY * 0.42f) * density.density + camera.dragY).roundToInt(),
                        )
                    },
            )
            Text(
                text = "歌手专辑 / ALBUMS",
                style = watermarkStyle,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.Center)
                    .wrapContentWidth(unbounded = true)
                    .offset {
                        IntOffset(
                            ((box.spacingX * 0.45f) * density.density + camera.dragX).roundToInt(),
                            ((box.spacingY * 0.52f) * density.density + camera.dragY).roundToInt(),
                        )
                    },
            )
        }

        // ---- 顶部叠层：返回 / 热门歌曲加入队列 / 全部歌曲 / 居中标题 / 重试 ----
        GridArtistHeader(
            artistName = descriptor.name,
            wide = tier.wide,
            expandedPills = tier.expandedPills,
            showInfo = showInfo,
            onBack = performBack,
            onToggleInfo = { showInfo = !showInfo },
            onOpenCommands = onOpenCommands,
            onEnqueueTop = onEnqueue?.let { enqueue -> { enqueue(topSongs) } },
            enqueueEnabled = topSongs.isNotEmpty(),
            onOpenAllSongs = onOpenAllSongs,
            allSongsEnabled = tracks.isNotEmpty(),
            onRetry = if (errorText != null) onReload else null,
            modifier = Modifier.align(Alignment.TopStart),
        )

        // ---- 左侧切入信息面板：窄屏按「视口宽 − 32」收窄；顶部让位给标题胶囊 ----
        val panelWidth = (this@BoxWithConstraints.maxWidth - 32.dp).coerceAtLeast(0.dp).coerceAtMost(320.dp)
        GridArtistInfoPanel(
            visible = showInfo,
            artistName = descriptor.name,
            coverAlbumId = coverAlbumId,
            loadCover = loadCover,
            trackCount = trackCount,
            albumCount = albumCount,
            description = description,
            panelWidth = panelWidth,
            onClose = { showInfo = false },
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(start = 16.dp, top = tier.infoPanelTop, end = 16.dp, bottom = 80.dp),
        )

        // ---- 右下「查看专辑」（major `GridListSearchButton`：列表 / 搜索专辑）----
        if (albums.isNotEmpty() && errorText == null) {
            FoliaPillButton(
                text = if (tier.expandedPills) "查看专辑" else null,
                icon = FoliaIcons.List,
                kind = FoliaPillKind.Glass,
                contentDescription = "查看专辑",
                onClick = { showAlbums = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    // 让出底部共享播放条（8 + 56 + 8 = 72）；与集合页的右下列表按钮同一高度基准。
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 80.dp),
            )
        }

        }
        // 底部共享播放条（major 的应用级浮动播放器）：与首页/集合同一个组件，不另造。
        HomePlayerBar(
            onOpenPlayer = onOpenPlayer,
            backdrop = backdrop,
            showWallLook = false,
            onOpenAccount = onOpenAccount,
            accountAvatarUrl = accountAvatarUrl,
            accountSignedIn = accountSignedIn,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }

    // ---- 弹层（kit 弹窗统一走 safeDrawing，竖屏横屏都不溢出）----
    GridArtistAlbumSheet(
        open = showAlbums,
        albums = albums,
        loadCover = loadCover,
        onDismiss = { showAlbums = false },
        onOpenAlbum = onOpenAlbum,
    )
    GridArtistBioSheet(
        open = showFullBio,
        artistName = descriptor.name,
        description = description,
        onDismiss = { showFullBio = false },
    )
}

/**
 * 方卡开关（`squareGridCardBox` 的歌手页等价：只改卡与间距，头像/简介尺寸不动）。
 * 与 major `gridCardLayout.ts` 一致：边长与两个轴的间距都取整，保证同一环上的卡仍落在同一格。
 */
private fun ArtistGridCardBox.squared(): ArtistGridCardBox {
    val side = sqrt(cardWidth * cardHeight).roundToInt().toFloat()
    return copy(
        cardWidth = side,
        cardHeight = side,
        spacingX = (spacingX * (side / cardWidth)).roundToInt().toFloat(),
        spacingY = (spacingY * (side / cardHeight)).roundToInt().toFloat(),
    )
}
