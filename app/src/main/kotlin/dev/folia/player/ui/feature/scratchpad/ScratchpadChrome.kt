package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.Maximize2
import dev.folia.domain.model.Track

fun scratchpadTabIndexLabel(tab: ScratchpadTab): String {
    val index = SCRATCHPAD_TABS.indexOf(tab)
    return "${pad2(index + 1)} / ${pad2(SCRATCHPAD_TABS.size)}"
}

@Composable
fun ScratchpadIntro(modifier: Modifier = Modifier) {
    val colors = ScratchpadTheme.colors
    Column(
        modifier.padding(start = 18.dp, end = 14.dp, top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            text = greetingText(long = false),
            style = TextStyle(color = colors.text, fontSize = 24.sp, fontWeight = FontWeight.Black, lineHeight = 27.6.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.width(36.dp).height(4.dp).background(colors.markWall))
    }
}

@Composable
fun ScratchpadHint(text: String, modifier: Modifier = Modifier) {
    val colors = ScratchpadTheme.colors
    BasicText(
        text = text,
        style = TextStyle(color = colors.textSoft, fontSize = 12.sp, lineHeight = 19.2.sp),
        modifier = modifier.padding(start = 18.dp, end = 14.dp, top = 8.dp, bottom = 14.dp),
    )
}

/** 细纸带：外框纸底 + 顶边 mark + 本体内 [ScratchpadSlimFace]。 */
@Composable
fun ScratchpadSlimBand(
    tab: ScratchpadTab,
    count: Int,
    showOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Float = 36f,
    slimShift: Float = 0f,
    slimHeight: Float = height,
    titleOverride: String? = null,
) {
    val colors = ScratchpadTheme.colors
    val index = SCRATCHPAD_TABS.indexOf(tab)
    Box(
        modifier
            .fillMaxWidth()
            .height(height.dp)
            .background(colors.paper)
            .drawBehind {
                drawRect(colors.mark, Offset(0f, 0f), Size(size.width, 3.dp.toPx()))
            }
            .shadow(6.dp, clip = false),
    ) {
        ScratchpadSlimFace(
            tab = tab,
            index = "${pad2(index + 1)}",
            title = titleOverride ?: tab.panelLabel,
            countLabel = ScratchpadStrings.count(count),
            showOpen = showOpen,
            onClick = onClick,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
            slimShift = slimShift,
            height = slimHeight,
        )
    }
}

@Composable
fun ScratchpadEdge(
    colors: ScratchpadColors,
    style: String,
    position: Float,
    count: Int,
    pulsing: Boolean,
    edgeHeightDp: Float,
    topDp: Float,
    onToggle: () -> Unit,
    onPositionCommit: (Float) -> Unit,
    viewportHeightPx: Float,
    topBasePx: Float = EDGE_TOP_PX,
    bottomGapPx: Float = EDGE_BOTTOM_GAP_PX,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val (source, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    var dragging by remember { mutableStateOf(false) }
    var previewPosition by remember(position) { mutableStateOf(position) }
    var boxTopPx by remember { mutableStateOf(0f) }
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(pulsing) {
        if (pulsing) {
            pulse.animateTo(1.5f, tween(220))
            pulse.animateTo(1f, tween(420))
        }
    }
    val currentOnToggle by androidx.compose.runtime.rememberUpdatedState(onToggle)
    val currentOnCommit by androidx.compose.runtime.rememberUpdatedState(onPositionCommit)
    val currentStyle by androidx.compose.runtime.rememberUpdatedState(style)

    val spanPx = (viewportHeightPx - topBasePx - bottomGapPx - edgeHeightDp * density.density).coerceAtLeast(0f)
    val previewShiftDp = (previewPosition - position) * spanPx / density.density
    Box(
        modifier
            .width(46.dp)
            .height(edgeHeightDp.dp)
            .graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            }
            .offset(y = previewShiftDp.dp)
            .pointerInput(viewportHeightPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = System.currentTimeMillis()
                    var isDrag = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val pos = change.position
                            val clientY = boxTopPx + pos.y
                            if (!change.pressed) break
                            val elapsed = System.currentTimeMillis() - downTime
                            if (!isDrag && (elapsed >= 260 || Math.abs(pos.y - down.position.y) > 14.dp.toPx())) {
                                isDrag = true
                                dragging = true
                                change.consume()
                            }
                            if (isDrag) {
                                previewPosition = positionFromPointerY(clientY, viewportHeightPx, topBasePx, bottomGapPx)
                                change.consume()
                            }
                        }
                    } finally {
                        if (isDrag) {
                            dragging = false
                            currentOnCommit(previewPosition)
                        } else {
                            currentOnToggle()
                        }
                    }
                }
            }
            .hoverSource(source)
            .onGloballyPositioned { boxTopPx = it.positionInRoot().y }
            .alpha(if (hovered || dragging) 1f else 0.86f),
    ) {
        val expanded = hovered || dragging
        if (expanded) {
            // 展开的长条标签
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(42.dp)
                    .shadow(12.dp, clip = false)
                    .background(colors.paper)
                    .drawBehind {
                        drawRect(colors.mark, Offset(0f, 0f), Size(size.width, 4.dp.toPx()))
                    }
                    .padding(top = 10.dp, bottom = 16.dp),
            ) {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(14.dp).background(colors.mark, androidx.compose.foundation.shape.CircleShape))
                    // 竖排标题：一字一行
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ScratchpadStrings.title.forEach { ch ->
                            BasicText(
                                text = ch.toString(),
                                style = TextStyle(
                                    color = colors.ink,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.1.em,
                                    lineHeight = 18.sp,
                                    textAlign = TextAlign.Center,
                                ),
                            )
                        }
                    }
                    // 计数斜块
                    Box(
                        Modifier
                            .height(22.dp)
                            .width(32.dp)
                            .graphicsLayer { rotationZ = -14f }
                            .background(colors.mark),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = count.toString(),
                            style = TextStyle(color = colors.paper, fontSize = 12.sp, fontWeight = FontWeight.Black),
                            modifier = Modifier.graphicsLayer { rotationZ = 14f },
                        )
                    }
                    androidx.compose.foundation.Canvas(Modifier.size(12.dp)) {
                        drawCircle(colors.ink, radius = size.minDimension / 2f - 1.5.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    }
                }
            }
        } else {
            // 常驻的小形状
            Box(
                Modifier
                    .width(46.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.CenterStart,
            ) {
                when (style) {
                    "line" -> Box(
                        Modifier
                            .offset(x = 0.dp)
                            .width(3.dp)
                            .height(72.dp)
                            .background(colors.text.copy(alpha = 0.28f)),
                    )
                    "dot" -> Box(
                        Modifier
                            .offset(x = (-7).dp)
                            .size(14.dp)
                            .background(colors.markWall.copy(alpha = 0.55f), androidx.compose.foundation.shape.CircleShape),
                    )
                    "shapes" -> Column(
                        Modifier.padding(start = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(8.dp).background(colors.markWall.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape))
                        ScratchpadShapeIcon(ScratchpadShapeKind.TRI, 8.dp, colors.text.copy(alpha = 0.45f))
                        ScratchpadShapeIcon(ScratchpadShapeKind.CHEV, 8.dp, colors.text.copy(alpha = 0.45f))
                        ScratchpadShapeIcon(ScratchpadShapeKind.BRACKET, 8.dp, colors.text.copy(alpha = 0.45f))
                    }
                    else -> Box(
                        Modifier
                            .width(6.dp)
                            .height(56.dp)
                            .background(colors.paper.copy(alpha = 0.4f))
                            .drawBehind {
                                drawRect(colors.mark, Offset(0f, 0f), Size(size.width, 2.dp.toPx()))
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun PanelBandButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
) {
    val colors = ScratchpadTheme.colors
    val (source, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    Box(
        modifier
            .size(32.dp)
            .graphicsLayer {
                scaleX = if (hovered) 1.06f else 1f
                scaleY = if (hovered) 1.06f else 1f
            }
            .background(if (hovered) colors.mark else colors.ink)
            .scratchClickable(enabled = enabled, interaction = source, onClick = onClick)
            .alpha(if (enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = colors.paper, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun ScratchpadPanel(
    env: ScratchpadEnv,
    panelWidthDp: Float,
    viewportHeightDp: Float,
    queue: List<Track>,
    onQueueOrder: (List<Track>) -> Unit,
    safeBottomDp: Float = 0f,
    safeLeftDp: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val colors = env.colors
    val host = env.host
    val tab = host.tab
    val count = scratchpadCount(env, tab)
    val otherTabs = host.slimOrder
    Box(
        modifier
            .width(panelWidthDp.dp)
            .fillMaxHeight()
            .background(colors.sheet)
            .shadow(24.dp, clip = false)
            .pointerInput(Unit) {
                detectTapGestures { }
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 40.dp, bottom = (112f + safeBottomDp).dp),
        ) {
            if (tab != ScratchpadTab.COMMENTS) {
                ScratchpadIntro()
                val hint = when (tab) {
                    ScratchpadTab.NOTES -> ScratchpadStrings.hint
                    ScratchpadTab.HISTORY -> ScratchpadStrings.historyHint
                    ScratchpadTab.QUEUE -> ScratchpadStrings.queueHint
                    else -> ScratchpadStrings.songNotesHint
                }
                ScratchpadHint(hint)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    ScratchpadTab.NOTES -> ScratchpadNotesList(env, Modifier.fillMaxSize())
                    ScratchpadTab.HISTORY -> ScratchpadHistoryList(env, Modifier.fillMaxSize())
                    ScratchpadTab.QUEUE -> ScratchpadQueuePanel(env, queue, onQueueOrder, Modifier.fillMaxSize())
                    ScratchpadTab.COMMENTS -> ScratchpadCommentsPanel(env, Modifier.fillMaxSize())
                }
            }
            when (tab) {
                ScratchpadTab.NOTES -> ScratchpadNotesFooter(env, panel = true)
                ScratchpadTab.HISTORY -> ScratchpadHistoryFooter(env, panel = true)
                ScratchpadTab.QUEUE -> {
                    val status = host.statusNote
                    if (status != null) {
                        ScratchpadHint(status, Modifier.padding(bottom = 4.dp))
                    } else {
                        Spacer(Modifier.height(4.dp))
                    }
                }
                ScratchpadTab.COMMENTS -> Spacer(Modifier.height(0.dp))
            }
        }
        // 顶部信息条
        Box(
            Modifier
                .offset(x = safeLeftDp.dp, y = PANEL_BAND_TOP.dp)
                .fillMaxWidth()
                .height(PANEL_BAND_HEIGHT.dp),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .shadow(14.dp, clip = false)
                    .background(colors.paper)
                    .drawBehind {
                        drawRect(colors.mark, Offset(0f, 0f), Size(size.width, 4.dp.toPx()))
                        drawRect(colors.ink, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx()))
                    }
                    .clipToBounds(),
            ) {
                ScratchpadBandFace(
                    tab = tab,
                    index = scratchpadTabIndexLabel(tab),
                    title = tab.panelLabel,
                    count = count,
                    variant = ScratchpadBandVariant.PANEL,
                )
            }
            PanelBandButton(
                icon = Lucide.ChevronLeft,
                label = ScratchpadStrings.close,
                onClick = { host.close() },
                modifier = Modifier.offset(x = 12.dp, y = 17.dp),
            )
            PanelBandButton(
                icon = Lucide.Maximize2,
                label = ScratchpadStrings.expandCanvas,
                onClick = { host.toggleExpanded() },
                iconSize = 15.dp,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-18).dp, y = 17.dp),
                enabled = !(tab == ScratchpadTab.NOTES && env.entries.isEmpty()),
            )
        }
        // 精确摆放三条纸带（绝对位置）
        otherTabs.forEachIndexed { order, other ->
            val fromBottom = PANEL_SLIM_FROM_BOTTOM.getOrElse(order) { 112f }
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(y = (-(fromBottom + safeBottomDp)).dp)
                    .fillMaxWidth()
                    .height(28.dp),
            ) {
                ScratchpadSlimBand(
                    tab = other,
                    count = scratchpadCount(env, other),
                    showOpen = false,
                    onClick = { host.selectTab(other) },
                    modifier = Modifier.fillMaxSize(),
                    height = 28f,
                    slimHeight = 28f,
                )
            }
        }
    }
}

fun scratchpadCount(env: ScratchpadEnv, tab: ScratchpadTab): Int = when (tab) {
    ScratchpadTab.NOTES -> env.entries.size
    ScratchpadTab.HISTORY -> env.history.size
    ScratchpadTab.QUEUE -> env.queue.size
    ScratchpadTab.COMMENTS -> buildSongNoteRows(env.comments, env.tags).count { it.comments.isNotEmpty() || it.tags.isNotEmpty() }
}
