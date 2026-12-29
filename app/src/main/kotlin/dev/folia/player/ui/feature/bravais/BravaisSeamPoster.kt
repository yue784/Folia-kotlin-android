package dev.folia.player.ui.feature.bravais

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.insets.LocalPhoneInsets
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaMenu
import dev.folia.player.ui.kit.FoliaMenuAnchor
import dev.folia.player.ui.kit.FoliaMenuEntry
import dev.folia.player.ui.kit.FoliaMenuStyle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay

/** 海报种类（major `BravaisSeamAlbumPoster` / `BravaisSeamPoster`）：专辑与歌手各一幅。 */
enum class BravaisPosterKind { ALBUM, ARTIST }

/** 海报上可点播的热门曲目（歌手海报的前三首，major `BravaisSeamPoster` 的 topSongs）。 */
data class BravaisPosterSong(
    val key: String,
    val title: String,
    val subtitle: String = "",
    val onClick: () -> Unit,
)

/**
 * 海报内容（宿主投影）：封面、歌手 / 专辑名、简介与可点的热门曲目。
 * 颜色与构图按 major 的凝彩专辑海报（浅色点阵纸 + 斜贴封面 + 深色块大标题 + 强调色下划线），
 * 色板取不到封面主色时用 major 的 fallback 值（米色纸 / 藏青块 / 橙红强调）。
 */
data class BravaisPosterUi(
    val kind: BravaisPosterKind,
    val coverAlbumId: Long = -1L,
    val coverUrl: String? = null,
    val loadCover: suspend (Long, Int) -> Bitmap? = { _, _ -> null },
    val artists: String = "",
    val songs: List<BravaisPosterSong> = emptyList(),
)

private val PosterPaper = Color(0xFFEFE9DC)
private val PosterInk = Color(0xFF141210)
internal val PosterBlock = Color(0xFF22305F)
private val PosterAccent = Color(0xFFE4462B)
private val PosterTitle = Color(0xFFECDCAE)
private val PosterExtrude = listOf(
    Color(0xFFB9A679),
    Color(0xFF8A7C5B),
    Color(0xFF4A4560),
    Color(0xFF18224A),
)
private val PosterTape = Color(0xFFD6D4CC)

/**
 * 专辑 / 歌手海报（major `BravaisSeamAlbumPoster` / `BravaisSeamPoster` 的 Compose 版）。
 *
 * 整条缝换成一张凝彩海报：上半浅色点阵纸（封面斜贴、一条胶带、墨色硬阴影、竖排碎字），
 * 一道斜线网纹切开纸与深色块，色块上是小标签、奶油色立体大标题、强调色下划线、歌手 / 元数据、
 * 一句简介与播放全部 / 随机 / 入队 / 列表 / ⋯ 更多。倾斜（−10°）由 [BravaisStage] 按 `surface = ARTIST` 整层给出。
 *
 * 海报不走 [BravaisSeamShell]（纸色与安全区自己画）；按钮 / 图标 / 菜单全部复用缝里的公共零件，不另画控件。
 * 挂载时按上游 `bravaisAlbumPoster.css` 逐元素播一次入场（纸 / 封面 / 胶带 / 标题词 / 下划线 / 底部信息），
 * 降低动态效果时整张只做 180ms 淡入。
 */
@Composable
internal fun BravaisSeamPoster(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    poster: BravaisPosterUi,
    look: LibraryWallLookState,
) {
    val insets = LocalPhoneInsets.current
    val density = LocalDensity.current
    val coverFlight = LocalBravaisCoverFlight.current
    val reduceMotion = LocalReducedMotion.current
    // 封面飞行（major `BravaisSeamAlbumPoster`）：从墙上被点那张磁贴飞来，自己的封面先藏着，落地露出；
    // 卸载（返回）时从海报飞回墙上原来那一格（等上一层墙重新挂载量到那一格再起飞）。
    DisposableEffect(poster.coverAlbumId, poster.coverUrl) {
        val from = coverFlight.takeSource(
            coverUrl = poster.coverUrl,
            coverAlbumId = poster.coverAlbumId,
            reduced = reduceMotion,
        )
        if (from != null) {
            coverFlight.start(
                BravaisCoverFlightState.Flight(
                    coverUrl = from.coverUrl ?: poster.coverUrl,
                    coverAlbumId = if (from.coverAlbumId >= 0L) from.coverAlbumId else poster.coverAlbumId,
                    from = from.quad,
                    target = { coverFlight.posterQuad },
                    durationMs = BravaisMotion.COVER_FLIGHT_MS,
                    landing = BravaisCoverFlightState.Landing.SWAP,
                ),
            )
        }
        onDispose {
            val backKey = from?.cardKey ?: coverFlight.takeBackOrigin()?.cardKey
            val flyFrom = coverFlight.posterQuad ?: from?.quad
            if (!reduceMotion && backKey != null && flyFrom != null && (poster.coverUrl != null || poster.coverAlbumId >= 0L)) {
                coverFlight.noteBackOrigin(
                    BravaisCoverFlightState.BackOrigin(
                        cardKey = backKey,
                        slotKey = null,
                        coverUrl = poster.coverUrl,
                        coverAlbumId = poster.coverAlbumId,
                        coverQuad = flyFrom,
                    ),
                )
                coverFlight.start(
                    BravaisCoverFlightState.Flight(
                        coverUrl = poster.coverUrl,
                        coverAlbumId = poster.coverAlbumId,
                        from = flyFrom,
                        target = { coverFlight.tileQuads[backKey] },
                        durationMs = BravaisMotion.COVER_BACK_FLIGHT_MS,
                        landing = BravaisCoverFlightState.Landing.FADE,
                        waitForTargetMs = BravaisMotion.COVER_BACK_WAIT_MS + BravaisMotion.COVER_READY_GRACE_MS,
                    ),
                )
            } else {
                coverFlight.clearFlight()
            }
        }
    }
    val safeStart = with(density) { insets.left.toDp() }
    val safeEnd = with(density) { insets.right.toDp() }
    val safeTop = with(density) { insets.top.toDp() }
    val safeBottom = with(density) { insets.bottom.toDp() }
    val reduced = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    ) || !look.collectionTilt
    // 上游 `bravaisAlbumPoster.css` 的挂载入场；降低动态效果时整张只做 180ms 淡入。
    val easeOut = seamEasing(BravaisMotion.EASE_OUT_CSS)
    val reducedEnter = rememberSeamEntrance(BravaisMotion.REDUCED_FADE_MS, reduced = false)
    val paperEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_PAPER_MS,
        easing = seamEasing(BravaisMotion.ALBUM_PAPER_EASE),
        reduced = reduced,
    )
    val hatchEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_HATCH_MS,
        delayMs = BravaisMotion.ALBUM_HATCH_DELAY_MS,
        easing = easeOut,
        reduced = reduced,
    )
    val ghostEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_GHOST_MS,
        delayMs = BravaisMotion.ALBUM_GHOST_DELAY_MS,
        easing = easeOut,
        reduced = reduced,
    )
    val coverEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_COVER_MS,
        delayMs = BravaisMotion.ALBUM_COVER_DELAY_MS,
        easing = seamEasing(BravaisMotion.ALBUM_COVER_EASE),
        reduced = reduced,
    )
    val tapeEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_TAPE_MS,
        delayMs = BravaisMotion.ALBUM_TAPE_DELAY_MS,
        easing = seamEasing(BravaisMotion.ALBUM_TAPE_EASE),
        reduced = reduced,
    )
    val scrapEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_SCRAP_MS,
        delayMs = BravaisMotion.ALBUM_SCRAP_DELAY_MS,
        easing = easeOut,
        reduced = reduced,
    )
    val kickerEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_KICKER_MS,
        delayMs = BravaisMotion.ALBUM_KICKER_DELAY_MS,
        easing = seamEasing(BravaisMotion.ALBUM_KICKER_EASE),
        reduced = reduced,
    )
    val wordEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_WORD_MS,
        delayMs = BravaisMotion.ALBUM_WORD_DELAY_MS,
        easing = seamEasing(BravaisMotion.ALBUM_WORD_EASE),
        reduced = reduced,
    )
    val extrudeEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_TITLE_MS,
        delayMs = BravaisMotion.ALBUM_TITLE_DELAY_MS,
        easing = easeOut,
        reduced = reduced,
    )
    val underlineEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_UNDERLINE_MS,
        delayMs = BravaisMotion.ALBUM_UNDERLINE_DELAY_MS,
        easing = seamEasing(BravaisMotion.ALBUM_UNDERLINE_EASE),
        reduced = reduced,
    )
    val topEnter = rememberSeamEntrance(
        BravaisMotion.ALBUM_POSTER_TOP_MS,
        delayMs = BravaisMotion.ALBUM_POSTER_TOP_DELAY_MS,
        easing = easeOut,
        reduced = reduced,
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(PosterBlock)
            .then(if (reduced) Modifier.seamFadeIn(reducedEnter) else Modifier),
    ) {
        val w = maxWidth
        val h = maxHeight
        val divider = h * 0.46f
        val hatch = 16.dp

        // ---- 底子：浅色点阵纸（上）+ 斜线网纹带 + 深色色块（下） ----
        Canvas(modifier = Modifier.fillMaxSize()) {
            // `bravais-album-paper-in`：纸从整张（斜切 0）收到斜边（±10dp）。
            val slant = 10.dp.toPx() * (if (reduced) 1f else paperEnter.value)
            val paperPath = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width, divider.toPx() + slant)
                lineTo(0f, divider.toPx() - slant)
                close()
            }
            drawPath(paperPath, PosterPaper)
            // 纸上的点阵（9dp 间距，墨色 20%）
            val step = 9.dp.toPx()
            val dot = 1.0.dp.toPx()
            clipPath(paperPath) {
                var y = step / 2f
                while (y < divider.toPx() + slant) {
                    var x = step / 2f
                    while (x < size.width) {
                        drawCircle(PosterInk.copy(alpha = 0.20f), radius = dot, center = Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
        }
        // 斜线网纹带 + 色块点阵（`bravais-album-hatch` / `bravais-album-dots`）：480ms 后淡入。
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .seamFadeIn(hatchEnter),
        ) {
            val slant = 10.dp.toPx() * (if (reduced) 1f else paperEnter.value)
            val band = Path().apply {
                moveTo(0f, divider.toPx() - slant)
                lineTo(size.width, divider.toPx() + slant)
                lineTo(size.width, divider.toPx() + slant + hatch.toPx())
                lineTo(0f, divider.toPx() - slant + hatch.toPx())
                close()
            }
            clipPath(band) {
                val slope = kotlin.math.tan(Math.toRadians(-58.0)).toFloat()
                var x = -size.height
                while (x < size.width + size.height) {
                    drawLine(
                        color = PosterInk,
                        start = Offset(x, size.height),
                        end = Offset(x + size.height / slope * -1f, 0f),
                        strokeWidth = 2.dp.toPx(),
                    )
                    x += 9.dp.toPx()
                }
            }
            // 色块右下角的点阵（纸色 18%）
            val blockDots = 10.dp.toPx()
            var by = divider.toPx() + hatch.toPx() + 12.dp.toPx()
            while (by < size.height) {
                var bx = size.width * 0.45f
                while (bx < size.width) {
                    drawCircle(PosterPaper.copy(alpha = 0.18f), radius = 1.4.dp.toPx(), center = Offset(bx, by))
                    bx += blockDots
                }
                by += blockDots
            }
        }

        // 水印大字（`bravais-album-ghost`）：520ms 后 600ms 淡入
        val ghost = posterArtistsTitle(model.title).takeLast(1)
        Text(
            text = ghost,
            color = PosterPaper.copy(alpha = 0.10f),
            fontSize = (h.value * 0.34f).coerceIn(120f, 360f).sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 10.dp, y = 6.dp)
                .seamFadeIn(ghostEnter),
        )

        // ---- 内容：安全区内的顶栏 / 封面 / 标题 / 信息 / 动作（倾斜时按 `posterSafeArea` 整体缩进） ----
        val posterSafe = LocalBravaisPosterSafeArea.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = posterSafe.scale
                    scaleY = posterSafe.scale
                    translationY = posterSafe.offsetY * this@graphicsLayer.density
                    // major `.bravais-poster-ui`：transform-origin: 100% 0（右上角，靠缝的右缘）。
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
                }
                .padding(start = safeStart + 20.dp, end = safeEnd + 20.dp, top = safeTop + 10.dp, bottom = safeBottom + 14.dp),
        ) {
            // 顶栏（纸面）：返回 + 面包屑 + 过滤入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp)
                    .seamFadeIn(topEnter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SeamIconButton(
                    icon = FoliaIcons.ChevronLeft,
                    contentDescription = "返回",
                    onClick = actions.onBack,
                    size = 32.dp,
                    iconSize = 16.dp,
                    tint = PosterInk,
                    container = PosterInk.copy(alpha = 0.08f),
                    circular = true,
                )
                SeamCrumbs(
                    crumbs = model.crumbs,
                    onPopTo = actions.onPopTo,
                    onExpand = actions.onExpandCrumbs,
                    expanded = model.crumbsExpanded,
                    modifier = Modifier.weight(1f),
                    color = PosterInk,
                )
                model.filter?.let { filter ->
                    SeamActionButton(
                        text = filter.placeholder,
                        icon = FoliaIcons.ListFilter,
                        onClick = { filter.onEditingChange(true) },
                        color = PosterInk,
                        height = 32.dp,
                        fontSize = 12.sp,
                        iconSize = 13.dp,
                        horizontalPadding = 8.dp,
                    )
                }
            }

            // 封面区（纸面）：斜贴的封面（硬阴影 + 胶带）+ 右侧竖排碎字
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val coverSize = minOf(w * 0.56f, h * 0.32f).coerceIn(88.dp, 260.dp)
                    PosterCover(
                        poster = poster,
                        size = coverSize,
                        reducedMotion = reduced,
                        coverEnter = coverEnter,
                        tapeEnter = tapeEnter,
                        coverFlight = coverFlight,
                    )
                    if (w > 300.dp) {
                        VerticalText(
                            text = model.title,
                            color = PosterInk.copy(alpha = 0.85f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 16.sp,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .heightIn(max = coverSize * 1.15f)
                                .seamFadeIn(scrapEnter),
                        )
                    }
                }
            }

            // 标题块（深色块）：小标签 + 立体大字 + 强调色下划线
            Text(
                text = if (poster.kind == BravaisPosterKind.ALBUM) "专辑" else "歌手",
                color = PosterPaper,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.7.sp,
                modifier = Modifier
                    .graphicsLayer { rotationZ = -2f }
                    .clip(RoundedCornerShape(2.dp))
                    .background(PosterInk)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .seamSlideIn(
                        kickerEnter,
                        fromY = BravaisMotion.ALBUM_KICKER_FROM_Y.dp,
                        reduced = reduced,
                    ),
            )
            val titleSize = (w.value * 0.9f / (model.title.length.coerceAtLeast(2) + 1.4f)).coerceIn(24f, 76f)
            PosterTitle(
                title = model.title,
                size = titleSize,
                wordEnter = wordEnter,
                extrudeEnter = extrudeEnter,
                reduced = reduced,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            )
            Box(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth(0.5f)
                    .height(9.dp)
                    .graphicsLayer { rotationZ = -1f }
                    .background(PosterAccent)
                    .seamRuleIn(underlineEnter, vertical = false, reduced = reduced),
            )

            // 歌手 / 元数据 / 简介（最多一行）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (poster.artists.isNotBlank()) {
                    Text(
                        text = poster.artists,
                        color = PosterPaper,
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = albumBottomEnter(0, reduced),
                    )
                }
                if (model.meta.isNotBlank()) {
                    BravaisSeamFlipText(
                        flipKey = model.meta,
                        modifier = albumBottomEnter(1, reduced),
                    ) {
                        Text(
                            text = model.meta,
                            color = PosterPaper.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.78.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                model.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        text = description,
                        color = PosterPaper.copy(alpha = 0.62f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = albumBottomEnter(2, reduced),
                    )
                }
                model.status?.takeIf { it.isNotBlank() }?.let { status ->
                    BravaisSeamFlipText(
                        flipKey = status,
                        modifier = albumBottomEnter(3, reduced),
                    ) {
                        Text(
                            text = status,
                            color = PosterPaper.copy(alpha = 0.62f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 歌手海报的热门三首（可点播）；专辑海报没有这一块。
                if (poster.songs.isNotEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth().then(albumBottomEnter(3, reduced))) {
                        poster.songs.take(3).forEachIndexed { index, song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .foliaClickable(onClick = song.onClick)
                                    .padding(horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = (index + 1).toString().padStart(2, '0'),
                                    color = PosterPaper.copy(alpha = 0.45f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Text(
                                    text = song.title,
                                    color = PosterPaper,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                    }
                }
            }

            // 动作行：播放全部｜随机、加入队列、列表、⋯ 更多（全部复用缝的 chrome 按钮）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .then(albumBottomEnter(3, reduced)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SeamPlayScope(
                    labels = model.scopeLabels,
                    onPlay = actions.onPlay,
                    onShuffle = actions.onShuffle,
                    color = PosterPaper,
                )
                SeamActionButton(
                    text = model.scopeLabels.enqueue,
                    icon = FoliaIcons.PlaylistAdd,
                    onClick = actions.onEnqueue,
                    color = PosterPaper,
                    height = 44.dp,
                    fontSize = 15.sp,
                )
                val listLabel = model.listLabel
                val openList = actions.onOpenList
                if (listLabel != null && openList != null) {
                    SeamIconButton(
                        icon = FoliaIcons.List,
                        contentDescription = listLabel,
                        onClick = openList,
                        size = 44.dp,
                        iconSize = 18.dp,
                        tint = PosterPaper,
                    )
                }
                PosterMoreMenu(model = model, actions = actions)
            }
            // 缝底的操作结果提示（major 集合菜单的 notice 也在海报动作格下方）。
            BravaisSeamNoticeView(
                notice = model.notice,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                color = PosterPaper,
            )
        }
    }
}

/** 海报底部信息 / 动作行的依次升起（`bravais-album-bottom > *`：560/620/680/740ms）。 */
@Composable
private fun albumBottomEnter(index: Int, reduced: Boolean): Modifier {
    val enter = rememberSeamEntrance(
        durationMs = BravaisMotion.ALBUM_BOTTOM_MS,
        delayMs = 560 + 60 * index.coerceAtMost(3),
        easing = seamEasing(BravaisMotion.ALBUM_KICKER_EASE),
        reduced = reduced,
    )
    return Modifier.seamSlideIn(enter, fromY = BravaisMotion.ALBUM_KICKER_FROM_Y.dp, reduced = reduced)
}

@Composable
private fun PosterCover(
    poster: BravaisPosterUi,
    size: Dp,
    reducedMotion: Boolean,
    coverEnter: State<Float>,
    tapeEnter: State<Float>,
    coverFlight: BravaisCoverFlightState,
) {
    val coverUrl = poster.coverUrl?.takeIf { it.isNotBlank() }
    Box(
        modifier = Modifier
            .size(size)
            .onGloballyPositioned { coords ->
                val r = coords.boundsInWindow()
                if (r.width > 0f && r.height > 0f) {
                    coverFlight.posterQuad = r.toFlightQuad(if (reducedMotion) 0f else -4f)
                }
            }
            .graphicsLayer {
                rotationZ = if (reducedMotion) 0f else -4f
            }
            .seamScaleIn(
                coverEnter,
                fromScale = BravaisMotion.ALBUM_COVER_FROM_SCALE,
                fromY = BravaisMotion.ALBUM_COVER_FROM_Y.dp,
                reduced = reducedMotion,
            ),
    ) {
        // 墨色硬阴影（offset 12,12）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset(x = 12.dp, y = 12.dp)
                .background(PosterInk),
        )
        // 封面本体
        FoliaCover(
            key = coverUrl ?: poster.coverAlbumId,
            // URL/本地分支收进共享入口（D4）：CoverRepository 内部按来源分流并命中同一份缓存。
            load = {
                if (poster.coverAlbumId < 0 && coverUrl == null) {
                    null
                } else {
                    CoverRepository.load(poster.coverAlbumId, coverUrl, 512)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (coverFlight.posterHidden) 0f else 1f },
            contentDescription = null,
            placeholder = PosterBlock,
        )
        // 胶带（顶部一条半透明灰）
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-12).dp)
                .fillMaxWidth(0.30f)
                .height(24.dp)
                .graphicsLayer { rotationZ = 3f }
                .background(PosterTape.copy(alpha = 0.80f))
                .seamScaleIn(tapeEnter, fromScale = BravaisMotion.ALBUM_TAPE_FROM_SCALE, reduced = reducedMotion),
        )
    }
}

/** 奶油色立体大标题：四层错开的墨色残影 + 主字（major `bravais-album-title` 的 text-shadow 阶梯）。 */
@Composable
private fun PosterTitle(
    title: String,
    size: Float,
    wordEnter: State<Float>,
    extrudeEnter: State<Float>,
    reduced: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.graphicsLayer {
            val p = wordEnter.value.coerceIn(0f, 1f)
            alpha = p
            if (!reduced) {
                translationX = (-0.5f * size).dp.toPx() * (1f - p)
                translationY = (0.35f * size).dp.toPx() * (1f - p)
                rotationZ = -8f * (1f - p)
            }
        },
    ) {
        // 四层错开残影对应 `bravais-album-extrude-in`（640ms 后 420ms 浮现）。
        PosterExtrude.forEachIndexed { index, color ->
            val shift = size * 0.025f * (index + 1)
            Text(
                text = title,
                color = color,
                fontSize = size.sp,
                lineHeight = (size * 1.02f).sp,
                letterSpacing = (-0.02f * size).sp,
                fontWeight = FontWeight.Black,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .offset(x = shift.dp, y = shift.dp)
                    .seamFadeIn(extrudeEnter),
            )
        }
        Text(
            text = title,
            color = PosterTitle,
            fontSize = size.sp,
            lineHeight = (size * 1.02f).sp,
            letterSpacing = (-0.02f * size).sp,
            fontWeight = FontWeight.Black,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 海报上的「⋯ 更多」：模型菜单 + 末尾的「折叠到侧边」（与缝里的动作格同一个 FoliaMenu）。 */
@Composable
private fun PosterMoreMenu(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        SeamIconButton(
            icon = FoliaIcons.MoreHoriz,
            contentDescription = "更多",
            onClick = { open = !open },
            size = 44.dp,
            iconSize = 18.dp,
            tint = PosterPaper,
            container = if (open) PosterPaper.copy(alpha = 0.16f) else Color.Transparent,
        )
        FoliaMenu(
            expanded = open,
            onDismiss = { open = false },
            entries = buildList {
                model.menu.forEach { item ->
                    add(
                        FoliaMenuEntry(
                            id = item.id,
                            label = item.label,
                            icon = item.icon,
                            danger = item.danger,
                            disabled = item.disabled,
                            checked = item.pressed,
                            dividerBefore = item.dividerBefore,
                            onClick = {
                                open = false
                                item.onClick()
                            },
                        ),
                    )
                }
                add(
                    FoliaMenuEntry(
                        id = "hide",
                        label = "折叠到侧边",
                        dividerBefore = model.menu.isNotEmpty(),
                        onClick = {
                            open = false
                            actions.onFold()
                        },
                    ),
                )
            },
            style = FoliaMenuStyle.BravaisSeam,
            anchor = FoliaMenuAnchor.BelowEnd,
            anchorHeight = 44.dp,
            minWidth = 180.dp,
        )
    }
}

/** 海报标题的兜底清洗（与其它标题一致：去首尾空白）。 */
private fun posterArtistsTitle(title: String): String = title.trim().ifBlank { "·" }
