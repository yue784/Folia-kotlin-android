package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.ListPlus
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Shuffle
import dev.folia.domain.model.Track
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
fun ScratchpadFullSheet(
    env: ScratchpadEnv,
    queue: List<Track>,
    onQueueOrder: (List<Track>) -> Unit,
    onResetQueueDraft: () -> Unit,
    commentsQuery: String,
    onCommentsQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layout = LocalScratchpadLayout.current
    val colors = env.colors
    val host = env.host
    val tilt = layout.tilt
    val sheetW = layout.sheetWidth
    val sheetH = layout.sheetHeight
    val compactChrome = layout.compact || layout.short
    val tab = host.tab
    val showActionStrip = !host.showOverview && !layout.bandActionsInline && tab != ScratchpadTab.HISTORY
    val pageTop = layout.sheetBodyTop(showActionStrip)
    val pageBottom = layout.sheetBodyBottom
    val pageLeft = layout.sheetBodyLeft(pageTop, pageBottom)
    val pageRight = layout.sheetBodyRight(pageTop, pageBottom)
    val pageWidth = (pageRight - pageLeft).coerceAtLeast(80f)
    val pageHeight = (pageBottom - pageTop).coerceAtLeast(120f)
    Box(modifier.fillMaxSize()) {
        // 纱 + 纸后大构图（不转）
        Box(Modifier.fillMaxSize().background(colors.scrim))
        ScratchpadBackdrop(env)

        // 倾斜的整张纸
        Box(
            Modifier
                .offset(x = (-layout.sheetBleedX).dp, y = (-layout.sheetBleedY).dp)
                .size(sheetW.dp, sheetH.dp)
                .graphicsLayer { rotationZ = tilt }
                .background(colors.paper)
                .pointerInput(host.tab, host.showOverview) {
                    detectTapGestures { }
                },
        ) {
            if (host.showOverview) {
                ScratchpadOverview(
                    env = env,
                    queue = queue,
                    sheetWidth = sheetW,
                    onOpenPage = { target ->
                        host.selectTab(target)
                        host.showOverview = false
                    },
                    onPlayQueueIndex = { index -> env.playQueueAt(index) },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // 其它页的细纸带（贴屏幕底边、让开系统手势区）
                val otherTabs = host.slimOrder
                otherTabs.forEachIndexed { order, other ->
                    ScratchpadSlimBand(
                        tab = other,
                        count = scratchpadCount(env, other),
                        showOpen = true,
                        onClick = { host.selectTab(other) },
                        modifier = Modifier.offset(
                            x = 0.dp,
                            y = (layout.sheetBleedY + layout.sheetSlimTop(order)).dp,
                        ),
                        height = layout.sheetSlimHeight,
                        slimHeight = layout.sheetSlimHeight,
                    )
                }
                // 当前页信息条
                Box(
                    Modifier
                        .offset(x = 0.dp, y = (layout.sheetBleedY + layout.sheetBandTop).dp)
                        .width(sheetW.dp)
                        .height(layout.sheetBandHeight.dp)
                        .shadow(16.dp, clip = false)
                        .background(colors.paper),
                ) {
                    ScratchpadBandFace(
                        tab = tab,
                        index = scratchpadTabIndexLabel(tab),
                        title = tab.panelLabel,
                        count = scratchpadCount(env, tab),
                        variant = ScratchpadBandVariant.FULL,
                        link = "‹ ${ScratchpadStrings.overview}" to { host.showOverview = true },
                        showActions = layout.bandActionsInline,
                        actions = {
                            FullBandActions(
                                env = env,
                                tab = tab,
                                queue = queue,
                                onResetQueueDraft = onResetQueueDraft,
                                commentsQuery = commentsQuery,
                                onCommentsQuery = onCommentsQuery,
                                compact = false,
                            )
                        },
                    )
                }
                // 窄屏信息条里放不下操作按钮：挪到信息条下面一条横向操作条
                if (showActionStrip) {
                    Box(
                        Modifier
                            .offset(
                                x = (layout.sheetBleedX + pageLeft).dp,
                                y = (layout.sheetBleedY + layout.sheetBandBottom + 6f).dp,
                            )
                            .width(pageWidth.dp)
                            .height(layout.actionStripHeight.dp),
                    ) {
                        FullBandActions(
                            env = env,
                            tab = tab,
                            queue = queue,
                            onResetQueueDraft = onResetQueueDraft,
                            commentsQuery = commentsQuery,
                            onCommentsQuery = onCommentsQuery,
                            compact = true,
                        )
                    }
                }
                // 返回（收回面板）
                Box(
                    Modifier
                        .offset(x = layout.backLeftPaper.dp, y = (layout.sheetBleedY + layout.backTop).dp)
                        .size(layout.backSize.dp)
                        .shadow(6.dp, RoundedCornerShape(0.dp), clip = false)
                        .background(colors.ink)
                        .scratchClickable { host.collapse() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Lucide.ChevronLeft,
                        contentDescription = ScratchpadStrings.collapseCanvas,
                        tint = colors.paper,
                        modifier = Modifier.size((layout.backSize * 0.54f).dp),
                    )
                }
                // 主体
                Box(
                    Modifier
                        .offset(x = (layout.sheetBleedX + pageLeft).dp, y = (layout.sheetBleedY + pageTop).dp)
                        .size(pageWidth.dp, pageHeight.dp),
                ) {
                    when (tab) {
                        ScratchpadTab.NOTES -> ScratchpadNotesCanvas(
                            env = env,
                            modifier = Modifier.fillMaxSize(),
                        )
                        ScratchpadTab.HISTORY -> ScratchpadHistoryCanvas(
                            env = env,
                            modifier = Modifier.fillMaxSize(),
                        )
                        ScratchpadTab.QUEUE -> ScratchpadQueueCanvas(
                            env = env,
                            queue = queue,
                            onOrder = onQueueOrder,
                            modifier = Modifier.fillMaxSize(),
                        )
                        ScratchpadTab.COMMENTS -> ScratchpadCommentsSheet(
                            env = env,
                            searchQuery = commentsQuery,
                            focusTag = host.focusTag,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        // 右上角三角：问候 / 面包屑 / 总览问号（不随纸转）
        val triangleClip = remember {
            GenericShape { size, _ ->
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width, size.height)
                close()
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(layout.triangleWidth.dp, layout.triangleHeight.dp)
                .clip(triangleClip)
                .background(colors.ink)
                .padding(
                    top = (layout.safeTop + when {
                        layout.short -> 8f
                        layout.compact -> 8f
                        else -> 32f
                    }).dp,
                    end = if (compactChrome) 12.dp else 18.dp,
                ),
        ) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.End,
            ) {
                if (compactChrome) {
                    BasicText(
                        text = greetingText(long = false),
                        style = TextStyle(
                            color = colors.paper,
                            fontSize = if (layout.short) 14.sp else 17.sp,
                            fontWeight = FontWeight.Black,
                            lineHeight = if (layout.short) 16.sp else 19.sp,
                            textAlign = TextAlign.End,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    BasicText(
                        text = greetingText(long = true),
                        style = TextStyle(color = colors.paper, fontSize = 22.sp, fontWeight = FontWeight.Black, lineHeight = 25.3.sp, textAlign = TextAlign.End),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(Modifier.padding(top = 8.dp).width(36.dp).height(4.dp).background(colors.markWall))
                }
                if (host.showOverview) {
                    Row(
                        Modifier.padding(top = if (compactChrome) 4.dp else 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!compactChrome) {
                            BasicText(
                                text = ScratchpadStrings.crumbOverview,
                                style = TextStyle(color = colors.paper.copy(alpha = 0.7f), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.2.em),
                            )
                        }
                        Box(
                            Modifier
                                .padding(start = if (compactChrome) 0.dp else 8.dp)
                                .size(if (compactChrome) 24.dp else 26.dp)
                                .background(colors.paper.copy(alpha = 0.12f))
                                .scratchClickable { host.overviewHelp = !host.overviewHelp },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                text = "?",
                                style = TextStyle(color = colors.paper, fontSize = 13.sp, fontWeight = FontWeight.Black),
                            )
                        }
                    }
                } else if (!compactChrome) {
                    BasicText(
                        text = ScratchpadStrings.crumb(host.tab.panelLabel),
                        style = TextStyle(color = colors.paper.copy(alpha = 0.7f), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.2.em),
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
        if (host.showOverview && host.overviewHelp) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(
                        top = (layout.triangleHeight + 8f).dp,
                        end = if (compactChrome) 14.dp else 18.dp,
                    )
                    .width(if (compactChrome) (layout.viewportWidth - 28f).coerceAtLeast(120f).dp else 360.dp)
                    .background(colors.ink)
                    .shadow(12.dp, RoundedCornerShape(0.dp), clip = false)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                BasicText(
                    text = ScratchpadStrings.overviewHelp,
                    style = TextStyle(color = colors.paper, fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 19.2.sp),
                )
            }
        }
    }
}

@Composable
private fun FullBandActions(
    env: ScratchpadEnv,
    tab: ScratchpadTab,
    queue: List<Track>,
    onResetQueueDraft: () -> Unit,
    commentsQuery: String,
    onCommentsQuery: (String) -> Unit,
    compact: Boolean,
) {
    val colors = ScratchpadTheme.colors
    val pillHeight = if (compact) 28.dp else 32.dp
    val pillFont = if (compact) 11.sp else 12.sp
    when (tab) {
        ScratchpadTab.NOTES -> {
            var confirming by remember { mutableStateOf(false) }
            LaunchedEffect(confirming) {
                if (confirming) {
                    kotlinx.coroutines.delay(CLEAR_CONFIRM_MS)
                    confirming = false
                }
            }
            val tracks = env.entries.map { it.track }
            Row(
                Modifier
                    .then(if (compact) Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()) else Modifier)
                    .height(if (compact) 28.dp else 32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ScratchpadPill(
                    text = ScratchpadStrings.enqueueAll,
                    onClick = { env.enqueue(tracks) },
                    icon = Lucide.ListPlus,
                    solid = true,
                    enabled = tracks.isNotEmpty(),
                    height = pillHeight,
                    fontSize = pillFont,
                )
                ScratchpadPill(
                    text = ScratchpadStrings.replaceQueue,
                    onClick = { env.replaceQueue(tracks) },
                    icon = Lucide.Play,
                    enabled = tracks.isNotEmpty(),
                    height = pillHeight,
                    fontSize = pillFont,
                )
                ScratchpadPill(
                    text = ScratchpadStrings.saveAllToPlaylist,
                    onClick = { env.openPlaylistPicker(tracks, ScratchpadStrings.saveAllToPlaylist) },
                    icon = Lucide.Star,
                    enabled = tracks.isNotEmpty() && env.playlistTargets(tracks),
                    height = pillHeight,
                    fontSize = pillFont,
                )
                ScratchpadPill(
                    text = ScratchpadStrings.clear,
                    onClick = {
                        if (confirming) {
                            env.player.clearScratchpadEntries()
                            confirming = false
                        } else confirming = true
                    },
                    icon = Lucide.Trash2,
                    confirming = confirming,
                    confirmingText = ScratchpadStrings.confirmClear,
                    enabled = tracks.isNotEmpty(),
                    height = pillHeight,
                    fontSize = pillFont,
                )
            }
        }
        ScratchpadTab.HISTORY -> {
            if (!compact) {
                BasicText(
                    text = ScratchpadStrings.historyBandHint,
                    style = TextStyle(color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
                )
            }
        }
        ScratchpadTab.QUEUE -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ScratchpadPill(
                    text = ScratchpadStrings.shuffleQueue,
                    onClick = {
                        onResetQueueDraft()
                        env.player.shuffle()
                    },
                    icon = Lucide.Shuffle,
                    solid = true,
                    enabled = !env.readOnlyQueue && queue.size >= 2,
                    height = pillHeight,
                    fontSize = pillFont,
                )
            }
        }
        ScratchpadTab.COMMENTS -> {
            val rows = remember(env.comments, env.tags) { buildSongNoteRows(env.comments, env.tags) }
            val matches = if (commentsQuery.isBlank()) null else searchSongNoteKeys(rows, env.tagNames, commentsQuery)
            Row(
                Modifier
                    .then(if (compact) Modifier.fillMaxWidth() else Modifier)
                    .height(34.dp)
                    .background(Color.Transparent)
                    .border(2.dp, colors.text)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.Search, contentDescription = null, tint = colors.text.copy(alpha = 0.7f), modifier = Modifier.size(15.dp))
                BasicTextField(
                    value = commentsQuery,
                    onValueChange = onCommentsQuery,
                    singleLine = true,
                    textStyle = TextStyle(color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    cursorBrush = SolidColor(colors.mark),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {}),
                    modifier = Modifier
                        .then(if (compact) Modifier.weight(1f) else Modifier.width(210.dp))
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                                if (commentsQuery.isNotEmpty()) {
                                    onCommentsQuery("")
                                    true
                                } else false
                            } else false
                        },
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                            if (commentsQuery.isEmpty()) {
                                BasicText(
                                    text = ScratchpadStrings.searchPlaceholder,
                                    style = TextStyle(color = colors.text.copy(alpha = 0.45f), fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        }
                    },
                )
                if (matches != null) {
                    BasicText(
                        text = "${matches.size} 首",
                        style = TextStyle(color = colors.text, fontSize = 11.5.sp, fontWeight = FontWeight.Black),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 纸后大构图（不转）
// ---------------------------------------------------------------------------

@Composable
private fun ScratchpadBackdrop(env: ScratchpadEnv, modifier: Modifier = Modifier) {
    val colors = env.colors
    val word = env.host.tab.panelLabel
    val layout = LocalScratchpadLayout.current
    val textScale = min(layout.viewportWidth / 720f, layout.viewportHeight / 800f).coerceIn(0.42f, 1.1f)
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 大斜楔
            val wedge = Path().apply {
                moveTo(0f, h * 0.5f)
                lineTo(w * 0.2f, h * 0.35f)
                lineTo(w * 0.36f, h * 0.6f)
                lineTo(w * 0.12f, h)
                lineTo(0f, h)
                close()
            }
            drawPath(wedge, colors.markWall.copy(alpha = 0.07f))
            // 纸后几何体按视口等比缩放（基准 1280×800dp）
            val s = min(w / (1280f * density), h / (800f * density)).coerceIn(0.35f, 1.2f) * density
            val bigSize = 680f * s
            val big = scratchpadShapePath(ScratchpadShapeKind.CIRCLE, bigSize)
            withTransform({
                translate(left = -170f * s, top = 330f * s)
                rotate(-8f, pivot = Offset(bigSize / 2f, bigSize / 2f))
            }) {
                drawPath(big, colors.text.copy(alpha = 0.11f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * density))
            }
            val midSize = 250f * s
            val mid = scratchpadShapePath(ScratchpadShapeKind.TRI, midSize)
            withTransform({
                translate(left = 330f * s, top = 640f * s)
                rotate(14f, pivot = Offset(midSize / 2f, midSize / 2f))
            }) {
                drawPath(mid, colors.text.copy(alpha = 0.08f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * density))
            }
            val tintSize = 320f * s
            val tint = scratchpadShapePath(ScratchpadShapeKind.CHEV, tintSize)
            withTransform({
                translate(left = w - tintSize + 40f * s, top = 470f * s)
                rotate(12f, pivot = Offset(tintSize / 2f, tintSize / 2f))
            }) {
                drawPath(tint, colors.markWall.copy(alpha = 0.09f))
            }
            val smallSize = 46f * s
            val small = scratchpadShapePath(ScratchpadShapeKind.BRACKET, smallSize)
            withTransform({
                translate(left = 640f * s, top = h - 48f * s - smallSize)
                rotate(-18f, pivot = Offset(smallSize / 2f, smallSize / 2f))
            }) {
                drawPath(small, colors.text.copy(alpha = 0.12f))
            }
            // 两道斜发丝线
            withTransform({ rotate(-9f, pivot = Offset(w / 2f, h * 0.31f)) }) {
                drawLine(colors.text.copy(alpha = 0.06f), Offset(-w * 0.1f, h * 0.31f), Offset(w * 1.1f, h * 0.31f), strokeWidth = 1f * density)
            }
            withTransform({ rotate(4f, pivot = Offset(w / 2f, h * 0.76f)) }) {
                drawLine(colors.text.copy(alpha = 0.06f), Offset(-w * 0.1f, h * 0.76f), Offset(w * 1.1f, h * 0.76f), strokeWidth = 1f * density)
            }
            // 网线块
            val hatchW = 72f * s
            val hatchX = w - 40f * s - hatchW
            var x = 0f
            while (x < hatchW) {
                drawLine(
                    colors.text.copy(alpha = 0.14f),
                    Offset(hatchX + x, 300f * s),
                    Offset(hatchX + x - hatchW, 372f * s),
                    strokeWidth = 2f * s,
                )
                x += 9f * s
            }
        }
        // 竖排大字（当前页标题）
        Column(
            Modifier
                .offset(x = (22f * textScale).dp, y = (170f * textScale).dp)
                .alpha(0.045f),
        ) {
            word.forEach { ch ->
                BasicText(
                    text = ch.toString(),
                    style = TextStyle(
                        color = colors.text,
                        fontSize = (150f * textScale).sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-3f * textScale).sp,
                        lineHeight = (150f * textScale).sp,
                        fontFamily = FontFamily.SansSerif,
                    ),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 四行总览
// ---------------------------------------------------------------------------

private data class OverviewCard(
    val key: String,
    val entry: ScratchpadCanvasEntry,
    val tab: ScratchpadTab,
    val variant: ScratchpadCardVariant,
    val indexInTab: Int,
)

@Composable
private fun ScratchpadOverview(
    env: ScratchpadEnv,
    queue: List<Track>,
    sheetWidth: Float,
    onOpenPage: (ScratchpadTab) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = env.colors
    val layout = LocalScratchpadLayout.current
    val localDensity = LocalDensity.current
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var marquee by remember { mutableStateOf<ScratchpadRect?>(null) }

    val rowSpacings = remember(layout) {
        mapOf(
            ScratchpadTab.NOTES to NOTE_ROW_SPACING.forLayout(layout),
            ScratchpadTab.HISTORY to PHOTO_ROW_SPACING.forLayout(layout),
            ScratchpadTab.QUEUE to FILM_ROW_SPACING.forLayout(layout),
            ScratchpadTab.COMMENTS to CATALOG_ROW_SPACING.forLayout(layout),
        )
    }
    val rowCaps = mapOf(
        ScratchpadTab.NOTES to 10,
        ScratchpadTab.HISTORY to 8,
        ScratchpadTab.QUEUE to 10,
        ScratchpadTab.COMMENTS to 8,
    )
    val rows = remember(layout) { layout.overviewRows() }
    val cardHeight = layout.overviewCardHeight
    val dense = layout.compact || layout.short

    val notesRows = remember(env.entries, env.comments) {
        notesGroups(env.entries).flatMap { group ->
            group.entries.map { entry ->
                OverviewCard(
                    key = "notes:${entry.key}",
                    entry = ScratchpadCanvasEntry(
                        key = entry.key,
                        song = entry.track,
                        meta = listOf(entry.track.artist.ifBlank { "未知歌手" }, group.label).joinToString(" · "),
                    ),
                    tab = ScratchpadTab.NOTES,
                    variant = ScratchpadCardVariant.NOTE,
                    indexInTab = 0,
                )
            }
        }
    }
    val historyRows = remember(env.history, env.comments) {
        env.history.map { play ->
            OverviewCard(
                key = "history:${play.song.id}",
                entry = ScratchpadCanvasEntry(
                    key = play.song.id,
                    song = play.song,
                    meta = scratchpadClock(play.at),
                ),
                tab = ScratchpadTab.HISTORY,
                variant = ScratchpadCardVariant.PHOTO,
                indexInTab = 0,
            )
        }
    }
    val queueRows = remember(queue, env.currentIndex, env.comments) {
        val start = env.currentIndex.coerceAtLeast(0)
        queue.drop(start).mapIndexed { offset, track ->
            val index = start + offset
            OverviewCard(
                key = "queue:${queueRowKeyAt(queue, index)}",
                entry = ScratchpadCanvasEntry(
                    key = queueRowKeyAt(queue, index),
                    song = track,
                    meta = "",
                    isCurrent = index == env.currentIndex,
                    position = index + 1,
                ),
                tab = ScratchpadTab.QUEUE,
                variant = ScratchpadCardVariant.FILM,
                indexInTab = index,
            )
        }
    }
    val commentRows = remember(env.comments, env.tags, env.currentTrack) {
        val rows = buildSongNoteRows(env.comments, env.tags)
        recentCommentedRows(rows, Int.MAX_VALUE).map { row ->
            val fields = catalogCardFields(row, env.tagNames)
            OverviewCard(
                key = "comments:${row.key}",
                entry = ScratchpadCanvasEntry(
                    key = row.key,
                    song = row.track,
                    meta = fields.meta,
                    tagLine = fields.tagLine,
                    quote = fields.quote,
                    counts = fields.counts,
                    isCurrent = row.key == env.currentTrack?.id,
                    catalogNumber = ScratchpadStrings.catalogNumber(pad2(1)),
                ),
                tab = ScratchpadTab.COMMENTS,
                variant = ScratchpadCardVariant.CATALOG,
                indexInTab = 0,
            )
        }
    }
    val allByTab: Map<ScratchpadTab, List<OverviewCard>> = mapOf(
        ScratchpadTab.NOTES to notesRows,
        ScratchpadTab.HISTORY to historyRows,
        ScratchpadTab.QUEUE to queueRows,
        ScratchpadTab.COMMENTS to commentRows,
    )
    val allCards = SCRATCHPAD_TABS.flatMapIndexed { order, tab ->
        val spacing = rowSpacings.getValue(tab)
        val row = rows[order]
        val list = allByTab[tab].orEmpty()
        val available = (row.cardRight - row.cardLeft).coerceAtLeast(1f)
        val step = spacing.cardW + spacing.x
        val fitRaw = floor(available / step).toInt().coerceAtLeast(1)
        val fit = if (list.size > fitRaw) {
            // 还要放「还有 N 首」块，先给它留出位置
            val withMore = floor((available - layout.overviewMoreWidth - 6f) / step).toInt().coerceAtLeast(1)
            max(1, minOf(rowCaps.getValue(tab), withMore))
        } else {
            max(1, minOf(rowCaps.getValue(tab), fitRaw))
        }
        list.take(fit)
    }
    val cardsByTab = allCards.groupBy { it.tab }
    val cardRects = remember(allCards, rows, layout) {
        val map = HashMap<String, ScratchpadRect>()
        SCRATCHPAD_TABS.forEachIndexed { order, tab ->
            val spacing = rowSpacings.getValue(tab)
            val row = rows[order]
            val cards = cardsByTab[tab].orEmpty()
            cards.forEachIndexed { i, card ->
                val left = row.cardLeft + i * (spacing.cardW + spacing.x)
                map[card.key] = ScratchpadRect(left, row.cardTop, left + spacing.cardW, row.cardTop + cardHeight)
            }
        }
        map
    }
    val selectedCards = allCards.filter { it.key in selected }

    fun playCard(card: OverviewCard) {
        if (card.tab == ScratchpadTab.QUEUE) {
            if (card.indexInTab in queue.indices) onPlayQueueIndex(card.indexInTab)
        } else {
            env.playNow(card.entry.song)
        }
    }

    fun removeSelected() {
        if (selectedCards.isEmpty()) return
        val tabs = selectedCards.map { it.tab }.toSet()
        if (ScratchpadTab.QUEUE in tabs || ScratchpadTab.COMMENTS in tabs) return
        val noteKeys = selectedCards.filter { it.tab == ScratchpadTab.NOTES }.mapTo(HashSet()) { it.entry.key }
        if (noteKeys.isNotEmpty()) env.player.removeScratchpadEntries(noteKeys)
        val historyIds = selectedCards.filter { it.tab == ScratchpadTab.HISTORY }.mapTo(HashSet()) { it.entry.song.id }
        if (historyIds.isNotEmpty()) {
            env.player.forgetPlays(historyIds)
            env.host.flashStatus(ScratchpadStrings.historyDeleted(historyIds.size))
        }
        selected = emptySet()
    }

    Box(
        modifier
            .fillMaxSize()
            .pointerInput(allCards, rows) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val consumedByCard = down.isConsumed
                    val start = ScratchpadPoint(down.position.x / localDensity.density, down.position.y / localDensity.density)
                    var moved = false
                    var up = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            up = true
                            break
                        }
                        val local = ScratchpadPoint(change.position.x / localDensity.density, change.position.y / localDensity.density)
                        if (!moved && (kotlin.math.abs(local.x - start.x) > 4f || kotlin.math.abs(local.y - start.y) > 4f)) moved = true
                        if (moved) {
                            val area = rectFromPoints(start, local)
                            marquee = area
                            selected = cardRects.filterValues { rectsIntersect(area, it) }.keys
                            change.consume()
                        }
                    }
                    if (moved) {
                        marquee = null
                    } else if (up && !consumedByCard) {
                        // 点在空白处才收起 / 清选择；点在小卡上由卡片自己处理
                        if (selected.isEmpty()) env.host.collapse() else selected = emptySet()
                    }
                }
            },
    ) {
        // 四行信息条
        SCRATCHPAD_TABS.forEachIndexed { order, tab ->
            val row = rows[order]
            Box(
                Modifier
                    .offset(x = row.left.dp, y = row.top.dp)
                    .width(row.width.dp)
                    .height(layout.rowBandHeight.dp)
                    .shadow(if (dense) 8.dp else 14.dp, clip = false)
                    .background(colors.paper),
            ) {
                ScratchpadBandFace(
                    tab = tab,
                    index = scratchpadTabIndexLabel(tab),
                    title = tab.panelLabel,
                    count = scratchpadCount(env, tab),
                    variant = ScratchpadBandVariant.ROW,
                    link = ScratchpadStrings.expandPage to { onOpenPage(tab) },
                )
            }
        }
        // 每行卡片与「还有 N 首」
        SCRATCHPAD_TABS.forEachIndexed { order, tab ->
            val spacing = rowSpacings.getValue(tab)
            val row = rows[order]
            val cards = cardsByTab[tab].orEmpty()
            val total = allByTab[tab].orEmpty().size
            val step = spacing.cardW + spacing.x
            cards.forEachIndexed { i, card ->
                val rect = cardRects[card.key] ?: return@forEachIndexed
                ScratchpadCard(
                    entry = card.entry,
                    variant = card.variant,
                    width = spacing.cardW,
                    height = cardHeight,
                    expanded = false,
                    selected = card.key in selected,
                    fresh = false,
                    hasSelection = false,
                    dragging = false,
                    dimmed = false,
                    currentLabel = ScratchpadStrings.nowPlaying,
                    playLabel = if (tab == ScratchpadTab.QUEUE) ScratchpadStrings.playFromQueue else ScratchpadStrings.play,
                    canDrag = false,
                    canActivate = false,
                    modifier = Modifier.offset(x = rect.left.dp, y = rect.top.dp),
                    onClick = { _ ->
                        selected = if (card.key in selected) selected - card.key else selected + card.key
                    },
                    onDoubleClick = { playCard(card) },
                    onPlay = { playCard(card) },
                    onComment = null,
                    onDragStart = {},
                    onDragBy = {},
                    onDragEnd = {},
                )
            }
            val moreCount = total - cards.size
            if (moreCount > 0) {
                val moreLeft = row.cardLeft + cards.size * step + 6f
                val moreWidth = min(layout.overviewMoreWidth, (row.cardRight - moreLeft).coerceAtLeast(0f))
                if (moreWidth >= 64f) {
                    val label = if (tab == ScratchpadTab.QUEUE) ScratchpadStrings.overviewQueueMore(moreCount) else ScratchpadStrings.overviewMore(moreCount)
                    Column(
                        Modifier
                            .offset(x = moreLeft.dp, y = row.cardTop.dp)
                            .width(moreWidth.dp)
                            .height(cardHeight.dp)
                            .background(colors.rail)
                            .scratchClickable { onOpenPage(tab) }
                            .padding(if (dense) 7.dp else 12.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        ScratchpadShapeIcon(tab.shapeKind(), if (dense) 14.dp else 18.dp, colors.markWall)
                        BasicText(
                            text = label,
                            style = TextStyle(
                                color = colors.text,
                                fontSize = if (dense) 11.sp else 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = if (dense) 13.5.sp else 17.5.sp,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Column {
                            BasicText(
                                text = "${ScratchpadStrings.expandPage} ›",
                                style = TextStyle(
                                    color = colors.text,
                                    fontSize = if (dense) 9.5.sp else 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.12.em,
                                ),
                                maxLines = 1,
                            )
                            Box(
                                Modifier
                                    .padding(top = 1.dp)
                                    .width(if (dense) 36.dp else 60.dp)
                                    .height(2.dp)
                                    .background(colors.markWall),
                            )
                        }
                    }
                }
            }
        }
        // 框选矩形
        marquee?.let { area ->
            Box(
                Modifier
                    .offset(x = area.left.dp, y = area.top.dp)
                    .size((area.right - area.left).coerceAtLeast(0f).dp, (area.bottom - area.top).coerceAtLeast(0f).dp)
                    .background(colors.markWall.copy(alpha = 0.12f))
                    .border(1.dp, colors.markWall),
            )
        }
        // 选中菜单（窄屏限制在纸宽内并可横向滚动）
        if (selectedCards.isNotEmpty() && marquee == null) {
            val rects = selectedCards.mapNotNull { cardRects[it.key] }
            if (rects.isNotEmpty()) {
                val left = rects.minOf { it.left }
                val top = rects.minOf { it.top }
                val bottom = rects.maxOf { it.bottom }
                val lastRow = selectedCards.all { it.tab == ScratchpadTab.COMMENTS }
                val menuHeight = 46f
                val menuWidth = min(520f, (sheetWidth - 16f).coerceAtLeast(160f))
                val clampedLeft = left.coerceIn(8f, (sheetWidth - menuWidth - 8f).coerceAtLeast(8f))
                val menuTop = (if (lastRow) bottom + 14f else top - 14f - menuHeight)
                    .coerceIn(8f, (layout.sheetHeight - menuHeight - 8f).coerceAtLeast(8f))
                val tabs = selectedCards.map { it.tab }.toSet()
                val fromQueue = ScratchpadTab.QUEUE in tabs
                val fromComments = ScratchpadTab.COMMENTS in tabs
                val collectable = selectedCards.filter { it.tab != ScratchpadTab.NOTES }.map { it.entry.song }
                val songs = selectedCards.map { it.entry.song }
                val fromNotesOnly = tabs == setOf(ScratchpadTab.NOTES)
                Row(
                    Modifier
                        .offset(x = clampedLeft.dp, y = menuTop.dp)
                        .widthIn(max = menuWidth.dp)
                        .shadow(18.dp, RoundedCornerShape(0.dp), clip = false)
                        .background(colors.ink)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicText(
                        text = ScratchpadStrings.selectedCount(selectedCards.size),
                        style = TextStyle(color = colors.markDark, fontSize = 13.sp, fontWeight = FontWeight.Black),
                        modifier = Modifier.padding(horizontal = 4.dp),
                        maxLines = 1,
                    )
                    OverviewMenuButton("入队", enabled = true) { env.enqueue(songs) }
                    OverviewMenuButton(
                        "加入歌单",
                        enabled = env.playlistTargets(songs),
                    ) { env.openPlaylistPicker(songs, if (fromNotesOnly) "速记簿存成歌单" else "加入歌单") }
                    if (collectable.isNotEmpty()) {
                        OverviewMenuButton("收进速记簿", enabled = true) {
                            val byOrigin = selectedCards.filter { it.tab != ScratchpadTab.NOTES }
                            val historySongs = byOrigin.filter { it.tab == ScratchpadTab.HISTORY }.map { it.entry.song }
                            if (historySongs.isNotEmpty()) env.collect(historySongs, ScratchpadStrings.originHistory)
                            val queueSongs = byOrigin.filter { it.tab == ScratchpadTab.QUEUE }.map { it.entry.song }
                            if (queueSongs.isNotEmpty()) env.collect(queueSongs, ScratchpadStrings.originQueue)
                            val commentSongs = byOrigin.filter { it.tab == ScratchpadTab.COMMENTS }.map { it.entry.song }
                            if (commentSongs.isNotEmpty()) env.collect(commentSongs, ScratchpadStrings.commentsTitle)
                        }
                    }
                    OverviewMenuButton(
                        "移除",
                        enabled = !fromQueue && !fromComments,
                        title = if (fromQueue) ScratchpadStrings.overviewRemoveQueueHint else if (fromComments) ScratchpadStrings.overviewRemove else null,
                    ) { removeSelected() }
                    Box(
                        Modifier.size(30.dp).scratchClickable { selected = emptySet() },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("×", style = TextStyle(color = colors.paper, fontSize = 18.sp, fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewMenuButton(
    text: String,
    enabled: Boolean,
    title: String? = null,
    onClick: () -> Unit,
) {
    val colors = ScratchpadTheme.colors
    val (source, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    Box(
        Modifier
            .height(30.dp)
            .background(
                when {
                    !enabled -> colors.white.copy(alpha = 0.04f)
                    hovered -> colors.paper
                    else -> colors.white.copy(alpha = 0.09f)
                }
            )
            .scratchClickable(enabled = enabled, interaction = source, onClick = onClick)
            .alpha(if (enabled) 1f else 0.35f)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(color = if (hovered && enabled) colors.ink else colors.paper, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
            maxLines = 1,
        )
    }
}
