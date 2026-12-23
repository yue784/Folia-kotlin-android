package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import kotlin.math.sin

@Composable
fun ScratchpadFullSheet(
    env: ScratchpadEnv,
    queue: List<Track>,
    onQueueOrder: (List<Track>) -> Unit,
    onResetQueueDraft: () -> Unit,
    commentsQuery: String,
    onCommentsQuery: (String) -> Unit,
    viewportWidth: Float,
    viewportHeight: Float,
    safeTopDp: Float = 0f,
    safeBottomDp: Float = 0f,
    safeLeftDp: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val colors = env.colors
    val host = env.host
    val localDensity = LocalDensity.current
    val calm = LocalScratchpadReducedMotion.current
    val tilt = if (calm) 0f else 4f
    val narrow = viewportWidth < 640f
    val sheetW = viewportWidth + SHEET_BLEED_X * 2f
    val sheetH = viewportHeight + SHEET_BLEED_Y * 2f
    val cosRad = cos(Math.toRadians(tilt.toDouble())).toFloat()
    val bodyBottomBase = 166f + safeBottomDp
    fun liftFromRight(fromRight: Float): Float {
        if (tilt == 0f) return 0f
        val value = viewportHeight / 2f +
            tiltDrop(sheetW / 2f - fromRight, tilt) +
            (bodyBottomBase - sheetH / 2f) * cosRad -
            (viewportHeight - SAFE_MARGIN)
        return max(0f, ceil((value / cosRad).toDouble()).toFloat())
    }
    val safeCards = liftFromRight(CARDS_RIGHT)
    val safeSide = liftFromRight(SIDE_RIGHT)
    val bodyBottomSheet = bodyBottomBase + safeCards
    val bodyTop = 362f + safeTopDp * 0.5f
    val bodyLeft = 186f + safeLeftDp
    val bodyRight = 184f
    val bodyWidth = (sheetW - bodyLeft - bodyRight).coerceAtLeast(80f)
    val bodyHeight = (sheetH - bodyBottomSheet - bodyTop).coerceAtLeast(120f)
    val rowTops = remember(viewportHeight, sheetW, tilt) {
        overviewRowTops(viewportHeight, overviewBottomInset(sheetW, tilt))
    }

    Box(modifier.fillMaxSize()) {
        // 纱 + 纸后大构图（不转）
        Box(Modifier.fillMaxSize().background(colors.scrim))
        ScratchpadBackdrop(env, viewportWidth, viewportHeight)

        // 倾斜的整张纸
        Box(
            Modifier
                .offset(x = (-SHEET_BLEED_X).dp, y = (-SHEET_BLEED_Y).dp)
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
                    viewWidth = viewportWidth,
                    rowTops = rowTops,
                    onOpenPage = { tab ->
                        host.selectTab(tab)
                        host.showOverview = false
                    },
                    onPlayQueueIndex = { index -> env.playQueueAt(index) },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val tab = host.tab
                // 其它页的细纸带
                val otherTabs = host.slimOrder
                otherTabs.forEachIndexed { order, other ->
                    val fromBottom = SLIM_FROM_BOTTOM_FLAT.getOrElse(order) { 256f }
                    val top = sheetH - fromBottom
                    ScratchpadSlimBand(
                        tab = other,
                        count = scratchpadCount(env, other),
                        showOpen = true,
                        onClick = { host.selectTab(other) },
                        modifier = Modifier.offset(x = 0.dp, y = (top - safeBottomDp * 0.5f).dp),
                        height = SLIM_HEIGHT,
                        slimHeight = SLIM_HEIGHT,
                    )
                }
                // 当前页信息条
                Box(
                    Modifier
                        .offset(x = 0.dp, y = (FULL_BAND_TOP + safeTopDp * 0.5f).dp)
                        .width(sheetW.dp)
                        .height(FULL_BAND_HEIGHT.dp)
                        .shadow(16.dp, clip = false)
                        .background(colors.paper)
                        .then(
                            if (narrow) Modifier else Modifier
                        ),
                ) {
                    ScratchpadBandFace(
                        tab = tab,
                        index = scratchpadTabIndexLabel(tab),
                        title = tab.panelLabel,
                        count = scratchpadCount(env, tab),
                        variant = ScratchpadBandVariant.FULL,
                        link = "‹ ${ScratchpadStrings.overview}" to { host.showOverview = true },
                        showActions = !narrow,
                        actions = {
                            FullBandActions(
                                env = env,
                                tab = tab,
                                queue = queue,
                                onResetQueueDraft = onResetQueueDraft,
                                commentsQuery = commentsQuery,
                                onCommentsQuery = onCommentsQuery,
                                narrow = narrow,
                            )
                        },
                    )
                }
                // 返回（收回面板）
                Box(
                    Modifier
                        .offset(x = (BACK_LEFT + safeLeftDp).dp, y = (FULL_BAND_TOP + safeTopDp * 0.5f + (FULL_BAND_HEIGHT - BACK_SIZE) / 2f).dp)
                        .size(BACK_SIZE.dp)
                        .shadow(6.dp, RoundedCornerShape(0.dp), clip = false)
                        .background(colors.ink)
                        .scratchClickable { host.collapse() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.ChevronLeft, contentDescription = ScratchpadStrings.collapseCanvas, tint = colors.paper, modifier = Modifier.size(26.dp))
                }
                // 主体
                Box(
                    Modifier
                        .offset(x = bodyLeft.dp, y = bodyTop.dp)
                        .size(bodyWidth.dp, bodyHeight.dp),
                ) {
                    when (tab) {
                        ScratchpadTab.NOTES -> ScratchpadNotesCanvas(
                            env = env,
                            modifier = Modifier.fillMaxSize().padding(bottom = (safeSide * 0.4f).dp),
                        )
                        ScratchpadTab.HISTORY -> ScratchpadHistoryCanvas(
                            env = env,
                            modifier = Modifier.fillMaxSize().padding(bottom = (safeSide * 0.4f).dp),
                        )
                        ScratchpadTab.QUEUE -> ScratchpadQueueCanvas(
                            env = env,
                            queue = queue,
                            onOrder = onQueueOrder,
                            modifier = Modifier.fillMaxSize().padding(bottom = (safeSide * 0.4f).dp),
                        )
                        ScratchpadTab.COMMENTS -> ScratchpadCommentsSheet(
                            env = env,
                            searchQuery = commentsQuery,
                            focusTag = host.focusTag,
                            focusNonce = host.tagFocusNonce,
                            modifier = Modifier.fillMaxSize().padding(bottom = (safeSide * 0.4f).dp),
                        )
                    }
                }
            }
        }

        // 右上角三角：问候 / 面包屑 / 总览问号
        val triangleWidth = if (narrow) 320 else 440
        val triangleHeight = if (narrow) 130 else 220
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
                .size(triangleWidth.dp, triangleHeight.dp)
                .clip(triangleClip)
                .background(colors.ink)
                .padding(
                    top = if (narrow) 40.dp else 42.dp,
                    end = if (narrow) 14.dp else 18.dp,
                ),
        ) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.End,
            ) {
                if (host.showOverview) {
                    if (!narrow) {
                        BasicText(
                            text = greetingText(long = true),
                            style = TextStyle(color = colors.paper, fontSize = 22.sp, fontWeight = FontWeight.Black, lineHeight = 25.3.sp, textAlign = TextAlign.End),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(Modifier.padding(top = 8.dp).width(36.dp).height(4.dp).background(colors.markWall))
                    } else {
                        BasicText(
                            text = greetingText(long = false),
                            style = TextStyle(color = colors.paper, fontSize = 18.sp, fontWeight = FontWeight.Black, lineHeight = 20.7.sp, textAlign = TextAlign.End),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        Modifier.padding(top = if (narrow) 8.dp else 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            text = ScratchpadStrings.crumbOverview,
                            style = TextStyle(color = colors.paper.copy(alpha = 0.7f), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.2.em),
                        )
                        Box(
                            Modifier
                                .padding(start = 8.dp)
                                .size(26.dp)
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
                } else {
                    if (!narrow) {
                        BasicText(
                            text = greetingText(long = true),
                            style = TextStyle(color = colors.paper, fontSize = 22.sp, fontWeight = FontWeight.Black, lineHeight = 25.3.sp, textAlign = TextAlign.End),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(Modifier.padding(top = 8.dp).width(36.dp).height(4.dp).background(colors.markWall))
                    } else {
                        BasicText(
                            text = greetingText(long = false),
                            style = TextStyle(color = colors.paper, fontSize = 18.sp, fontWeight = FontWeight.Black, lineHeight = 20.7.sp, textAlign = TextAlign.End),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
                    .padding(top = if (narrow) 138.dp else 228.dp, end = if (narrow) 14.dp else 18.dp)
                    .width(if (narrow) (viewportWidth - 28f).coerceAtLeast(120f).dp else 360.dp)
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
private fun RowScope.FullBandActions(
    env: ScratchpadEnv,
    tab: ScratchpadTab,
    queue: List<Track>,
    onResetQueueDraft: () -> Unit,
    commentsQuery: String,
    onCommentsQuery: (String) -> Unit,
    narrow: Boolean,
) {
    val colors = ScratchpadTheme.colors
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
            ScratchpadPill(
                text = ScratchpadStrings.enqueueAll,
                onClick = { env.enqueue(tracks) },
                icon = Lucide.ListPlus,
                solid = true,
                enabled = tracks.isNotEmpty(),
            )
            ScratchpadPill(
                text = ScratchpadStrings.replaceQueue,
                onClick = { env.replaceQueue(tracks) },
                icon = Lucide.Play,
                enabled = tracks.isNotEmpty(),
            )
            ScratchpadPill(
                text = ScratchpadStrings.saveAllToPlaylist,
                onClick = { env.openPlaylistPicker(tracks, ScratchpadStrings.saveAllToPlaylist) },
                icon = Lucide.Star,
                enabled = tracks.isNotEmpty() && env.playlistTargets(tracks),
            )
            Spacer(Modifier.weight(1f))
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
            )
        }
        ScratchpadTab.HISTORY -> {
            BasicText(
                text = ScratchpadStrings.historyBandHint,
                style = TextStyle(color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
            )
        }
        ScratchpadTab.QUEUE -> {
            ScratchpadPill(
                text = ScratchpadStrings.shuffleQueue,
                onClick = {
                    onResetQueueDraft()
                    env.player.shuffle()
                },
                icon = Lucide.Shuffle,
                solid = true,
                enabled = !env.readOnlyQueue && queue.size >= 2,
            )
        }
        ScratchpadTab.COMMENTS -> {
            val rows = remember(env.comments, env.tags) { buildSongNoteRows(env.comments, env.tags) }
            val matches = if (commentsQuery.isBlank()) null else searchSongNoteKeys(rows, env.tagNames, commentsQuery)
            Row(
                Modifier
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
                        .width(if (narrow) 170.dp else 210.dp)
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
private fun ScratchpadBackdrop(env: ScratchpadEnv, viewportWidth: Float, viewportHeight: Float) {
    val colors = env.colors
    val word = env.host.tab.panelLabel
    Box(Modifier.fillMaxSize()) {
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
            // 大线框几何体
            val bigSize = 680f
            val big = scratchpadShapePath(ScratchpadShapeKind.CIRCLE, bigSize)
            withTransform({
                translate(left = -170f, top = 330f)
                rotate(-8f, pivot = Offset(bigSize / 2f, bigSize / 2f))
            }) {
                drawPath(big, colors.text.copy(alpha = 0.11f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
            }
            val midSize = 250f
            val mid = scratchpadShapePath(ScratchpadShapeKind.TRI, midSize)
            withTransform({
                translate(left = 330f, top = 640f)
                rotate(14f, pivot = Offset(midSize / 2f, midSize / 2f))
            }) {
                drawPath(mid, colors.text.copy(alpha = 0.08f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
            }
            val tintSize = 320f
            val tint = scratchpadShapePath(ScratchpadShapeKind.CHEV, tintSize)
            withTransform({
                translate(left = w - tintSize + 40f, top = 470f)
                rotate(12f, pivot = Offset(tintSize / 2f, tintSize / 2f))
            }) {
                drawPath(tint, colors.markWall.copy(alpha = 0.09f))
            }
            val smallSize = 46f
            val small = scratchpadShapePath(ScratchpadShapeKind.BRACKET, smallSize)
            withTransform({
                translate(left = 640f, top = h - 48f - smallSize)
                rotate(-18f, pivot = Offset(smallSize / 2f, smallSize / 2f))
            }) {
                drawPath(small, colors.text.copy(alpha = 0.12f))
            }
            // 两道斜发丝线
            withTransform({ rotate(-9f, pivot = Offset(w / 2f, h * 0.31f)) }) {
                drawLine(colors.text.copy(alpha = 0.06f), Offset(-w * 0.1f, h * 0.31f), Offset(w * 1.1f, h * 0.31f), strokeWidth = 1f)
            }
            withTransform({ rotate(4f, pivot = Offset(w / 2f, h * 0.76f)) }) {
                drawLine(colors.text.copy(alpha = 0.06f), Offset(-w * 0.1f, h * 0.76f), Offset(w * 1.1f, h * 0.76f), strokeWidth = 1f)
            }
            // 网线块
            val hatchX = w - 40f - 72f
            var x = 0f
            while (x < 72f) {
                drawLine(
                    colors.text.copy(alpha = 0.14f),
                    Offset(hatchX + x, 300f),
                    Offset(hatchX + x - 72f, 372f),
                    strokeWidth = 2f,
                )
                x += 9f
            }
        }
        // 竖排大字（当前页标题）
        Column(
            Modifier
                .offset(x = 22.dp, y = 170.dp)
                .alpha(0.045f),
        ) {
            word.forEach { ch ->
                BasicText(
                    text = ch.toString(),
                    style = TextStyle(
                        color = colors.text,
                        fontSize = 150.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-3).sp,
                        lineHeight = 150.sp,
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
    val spacing: ScratchpadSpacing,
    val indexInTab: Int,
)

@Composable
private fun ScratchpadOverview(
    env: ScratchpadEnv,
    queue: List<Track>,
    sheetWidth: Float,
    viewWidth: Float,
    rowTops: List<Float>,
    onOpenPage: (ScratchpadTab) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = env.colors
    val localDensity = LocalDensity.current
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var marquee by remember { mutableStateOf<ScratchpadRect?>(null) }
    val draftQueueStart = env.currentIndex.coerceAtLeast(0)

    val rowVariants = mapOf(
        ScratchpadTab.NOTES to ScratchpadCardVariant.NOTE,
        ScratchpadTab.HISTORY to ScratchpadCardVariant.PHOTO,
        ScratchpadTab.QUEUE to ScratchpadCardVariant.FILM,
        ScratchpadTab.COMMENTS to ScratchpadCardVariant.CATALOG,
    )
    val rowSpacings = mapOf(
        ScratchpadTab.NOTES to NOTE_ROW_SPACING,
        ScratchpadTab.HISTORY to PHOTO_ROW_SPACING,
        ScratchpadTab.QUEUE to FILM_ROW_SPACING,
        ScratchpadTab.COMMENTS to CATALOG_ROW_SPACING,
    )
    val rowCaps = mapOf(
        ScratchpadTab.NOTES to 10,
        ScratchpadTab.HISTORY to 8,
        ScratchpadTab.QUEUE to 10,
        ScratchpadTab.COMMENTS to 8,
    )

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
                    spacing = NOTE_ROW_SPACING,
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
                spacing = PHOTO_ROW_SPACING,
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
                spacing = FILM_ROW_SPACING,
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
                spacing = CATALOG_ROW_SPACING,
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
    val allCards = SCRATCHPAD_TABS.flatMap { tab ->
        val spacing = rowSpacings.getValue(tab)
        val fit = max(1, minOf(rowCaps.getValue(tab), floor((viewWidth - OVERVIEW_CARDS_LEFT - OVERVIEW_RIGHT_ROOM) / (spacing.cardW + spacing.x)).toInt().coerceAtLeast(1)))
        allByTab[tab].orEmpty().take(fit)
    }
    val cardsByTab = allCards.groupBy { it.tab }
    val cardRects = remember(allCards, rowTops) {
        val map = HashMap<String, ScratchpadRect>()
        SCRATCHPAD_TABS.forEachIndexed { order, tab ->
            val spacing = rowSpacings.getValue(tab)
            val cards = cardsByTab[tab].orEmpty()
            val top = SHEET_BLEED_Y + rowTops.getOrElse(order) { 0f } + OVERVIEW_CARDS_BELOW_BAND
            cards.forEachIndexed { i, card ->
                val left = OVERVIEW_CARDS_LEFT + i * (spacing.cardW + spacing.x)
                map[card.key] = ScratchpadRect(left, top, left + spacing.cardW, top + spacing.cardH)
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
            .pointerInput(allCards, rowTops) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = ScratchpadPoint(down.position.x / localDensity.density, down.position.y / localDensity.density)
                    var moved = false
                    val base = emptySet<String>()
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
                            selected = base + cardRects.filterValues { rectsIntersect(area, it) }.keys
                            change.consume()
                        }
                    }
                    if (moved) {
                        marquee = null
                    } else if (up) {
                        if (selected.isEmpty()) env.host.collapse() else selected = emptySet()
                    }
                }
            },
    ) {
        // 四行信息条
        SCRATCHPAD_TABS.forEachIndexed { order, tab ->
            val top = SHEET_BLEED_Y + rowTops.getOrElse(order) { 0f }
            Box(
                Modifier
                    .offset(x = 0.dp, y = top.dp)
                    .width(sheetWidth.dp)
                    .height(ROW_BAND_HEIGHT.dp)
                    .shadow(14.dp, clip = false)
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
            val cards = cardsByTab[tab].orEmpty()
            val total = allByTab[tab].orEmpty().size
            val bandTop = SHEET_BLEED_Y + rowTops.getOrElse(order) { 0f }
            val cardTop = bandTop + OVERVIEW_CARDS_BELOW_BAND
            val step = spacing.cardW + spacing.x
            cards.forEachIndexed { i, card ->
                val rect = cardRects[card.key] ?: return@forEachIndexed
                ScratchpadCard(
                    entry = card.entry,
                    variant = card.variant,
                    width = spacing.cardW,
                    height = spacing.cardH,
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
                val left = OVERVIEW_CARDS_LEFT + cards.size * step + 10f
                val label = if (tab == ScratchpadTab.QUEUE) ScratchpadStrings.overviewQueueMore(moreCount) else ScratchpadStrings.overviewMore(moreCount)
                Column(
                    Modifier
                        .offset(x = left.dp, y = cardTop.dp)
                        .width(132.dp)
                        .height(spacing.cardH.dp)
                        .background(colors.rail)
                        .scratchClickable { onOpenPage(tab) }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    ScratchpadShapeIcon(tab.shapeKind(), 18.dp, colors.markWall)
                    BasicText(
                        text = label,
                        style = TextStyle(color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 17.5.sp),
                    )
                    Column {
                        BasicText(
                            text = "${ScratchpadStrings.expandPage} ›",
                            style = TextStyle(color = colors.text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.12.em),
                        )
                        Box(Modifier.padding(top = 1.dp).width(60.dp).height(2.dp).background(colors.markWall))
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
        // 选中菜单
        if (selectedCards.isNotEmpty() && marquee == null) {
            val rects = selectedCards.mapNotNull { cardRects[it.key] }
            if (rects.isNotEmpty()) {
                val left = rects.minOf { it.left }
                val top = rects.minOf { it.top }
                val bottom = rects.maxOf { it.bottom }
                val lastRow = selectedCards.all { it.tab == ScratchpadTab.COMMENTS }
                val menuHeight = 44f
                val menuWidth = 520f
                val clampedLeft = left.coerceIn(8f, (sheetWidth - menuWidth).coerceAtLeast(8f))
                val menuTop = if (lastRow) bottom + 14f else top - 14f - menuHeight
                val tabs = selectedCards.map { it.tab }.toSet()
                val fromQueue = ScratchpadTab.QUEUE in tabs
                val fromComments = ScratchpadTab.COMMENTS in tabs
                val collectable = selectedCards.filter { it.tab != ScratchpadTab.NOTES }.map { it.entry.song }
                val songs = selectedCards.map { it.entry.song }
                val fromNotesOnly = tabs == setOf(ScratchpadTab.NOTES)
                Row(
                    Modifier
                        .offset(x = clampedLeft.dp, y = menuTop.dp)
                        .shadow(18.dp, RoundedCornerShape(0.dp), clip = false)
                        .background(colors.ink)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicText(
                        text = ScratchpadStrings.selectedCount(selectedCards.size),
                        style = TextStyle(color = colors.markDark, fontSize = 13.sp, fontWeight = FontWeight.Black),
                        modifier = Modifier.padding(horizontal = 4.dp),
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
