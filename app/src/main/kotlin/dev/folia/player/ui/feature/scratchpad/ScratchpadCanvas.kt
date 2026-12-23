package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.text.BasicText
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Music2
import com.composables.icons.lucide.Play
import dev.folia.domain.model.Track
import kotlin.math.roundToInt

enum class ScratchpadCardVariant { NOTE, PHOTO, FILM, CATALOG }

data class ScratchpadCanvasButton(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val tint: Color? = null,
)

data class ScratchpadCanvasEntry(
    val key: String,
    val song: Track,
    val meta: String = "",
    val isCurrent: Boolean = false,
    val isDimmed: Boolean = false,
    val position: Int? = null,
    val catalogNumber: String? = null,
    val tagLine: String = "",
    val quote: String = "",
    val counts: String = "",
    val noteLine: String? = null,
)

data class ScratchpadCanvasGroup(
    val key: String,
    val label: String,
    val entries: List<ScratchpadCanvasEntry>,
    val buttons: List<ScratchpadCanvasButton> = emptyList(),
    val mark: ScratchpadShapeKind = ScratchpadShapeKind.CIRCLE,
    val lead: String? = null,
    val jumpLabel: String? = null,
    val isDay: Boolean = false,
    val dayLabel: String? = null,
    val countLabel: String? = null,
)

data class ScratchpadActionItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val run: () -> Unit,
    val disabled: Boolean = false,
    val title: String? = null,
)

data class ScratchpadSide(
    val mark: ScratchpadShapeKind,
    val tips: List<ScratchpadTip>,
    val chunk: Int? = null,
    val locateLabel: String? = null,
    val jumpLabel: String = ScratchpadStrings.jumpTo,
    val tipsLabel: String = ScratchpadStrings.tipsTitle,
    val locateCurrent: Boolean = true,
)

private val CARD_FONT = FontFamily.SansSerif

@Composable
fun ScratchpadCanvas(
    groups: List<ScratchpadCanvasGroup>,
    modifier: Modifier = Modifier,
    variant: ScratchpadCardVariant = ScratchpadCardVariant.NOTE,
    spacing: ScratchpadSpacing = DEFAULT_SPACING,
    expanded: Boolean = false,
    freshKeys: Set<String> = emptySet(),
    side: ScratchpadSide? = null,
    focusKey: String? = null,
    currentKey: String? = null,
    currentLabel: String = ScratchpadStrings.nowPlaying,
    playLabel: String = ScratchpadStrings.play,
    selectionActions: (List<ScratchpadCanvasEntry>) -> List<ScratchpadActionItem> = { emptyList() },
    onPlay: (ScratchpadCanvasEntry) -> Unit,
    onActivate: ((ScratchpadCanvasEntry) -> Unit)? = null,
    onComment: ((ScratchpadCanvasEntry) -> Unit)? = null,
    onMove: ((groupKey: String, keys: List<String>, targetIndex: Int) -> Unit)? = null,
    onDragStart: (() -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    onDelete: ((List<ScratchpadCanvasEntry>) -> Unit)? = null,
    onEscape: () -> Unit,
    bottomPadding: Dp = 24.dp,
    topPadding: Dp = 0.dp,
) {
    val colors = ScratchpadTheme.colors
    val scrollState = rememberScrollState()
    val localDensity = LocalDensity.current
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var marquee by remember { mutableStateOf<ScratchpadRect?>(null) }
    var marqueeStart by remember { mutableStateOf<ScratchpadPoint?>(null) }
    var marqueeBase by remember { mutableStateOf<Set<String>>(emptySet()) }
    var marqueeCollapses by remember { mutableStateOf(false) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }
    var dragGroupKey by remember { mutableStateOf<String?>(null) }
    var dragKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dragOrigin by remember { mutableStateOf(ScratchpadPoint(0f, 0f)) }
    var dragMoved by remember { mutableStateOf(false) }
    var dragStartSlot by remember { mutableStateOf(ScratchpadPoint(0f, 0f)) }

    val allEntries = remember(groups) { groups.flatMap { it.entries } }
    val entryByKey = remember(groups) { allEntries.associateBy { it.key } }
    val groupsByKey = remember(groups) { groups.associateBy { it.key } }

    // 清掉已经不存在的选择
    LaunchedEffect(groups) {
        val valid = allEntries.mapTo(HashSet()) { it.key }
        if (selected.any { it !in valid }) selected = selected.filter { it in valid }.toSet()
    }

    val showSide = side != null && side.chunk != null || side != null
    BoxWithConstraints(modifier.fillMaxSize()) {
        val totalWidth = maxWidth.value
        val narrow = totalWidth < 640f
        val showSideColumn = side != null && !narrow
        val sideWidth = 124f
        val sideGap = 26f
        val canvasWidth = if (showSideColumn) totalWidth - sideWidth - sideGap else totalWidth
        val contentWidth = (canvasWidth - spacing.edge * 2f).coerceAtLeast(1f)
        val columns = columnsFor(contentWidth, spacing)
        val headerHeight = when {
            expanded && groups.any { it.isDay } -> 46f
            expanded -> 30f
            else -> 34f
        }
        val groupGap = if (expanded) 18f else 14f
        val gridTopMargin = if (expanded) 8f else 10f
        val groupBlocks = groups.map { group ->
            val headerH = if (group.isDay) (if (expanded) 46f else 44f) else headerHeight
            val gridH = gridHeight(group.entries.size, columns, spacing)
            headerH + gridTopMargin + gridH
        }
        val groupTops = ArrayList<Float>()
        var cursor = 0f
        for (block in groupBlocks) {
            groupTops += cursor
            cursor += block + groupGap
        }
        val contentHeight = (cursor - if (groups.isEmpty()) 0f else groupGap) + bottomPadding.value + topPadding.value

        // 每个卡片在画布内容坐标里的矩形（用于框选与菜单定位）
        fun cardRectAt(groupIndex: Int, entryIndex: Int): ScratchpadRect {
            val group = groups[groupIndex]
            val headerH = if (group.isDay) (if (expanded) 46f else 44f) else headerHeight
            val origin = ScratchpadPoint(
                spacing.edge + slotPosition(entryIndex, columns, spacing).x,
                topPadding.value + groupTops[groupIndex] + headerH + gridTopMargin + slotPosition(entryIndex, columns, spacing).y,
            )
            val pos = slotPosition(entryIndex, columns, spacing)
            return ScratchpadRect(origin.x, origin.y, origin.x + spacing.cardW, origin.y + spacing.cardH)
        }

        fun hitsIn(area: ScratchpadRect): Set<String> {
            val hits = HashSet<String>()
            groups.forEachIndexed { gi, group ->
                group.entries.forEachIndexed { ei, entry ->
                    if (rectsIntersect(area, cardRectAt(gi, ei))) hits += entry.key
                }
            }
            return hits
        }

        if (focusKey != null) {
            LaunchedEffect(focusKey, groups) {
                val rect = groups.indexOfFirst { g -> g.entries.any { it.key == focusKey } }.let { gi ->
                    if (gi < 0) null else {
                        val ei = groups[gi].entries.indexOfFirst { it.key == focusKey }
                        cardRectAt(gi, ei)
                    }
                }
                if (rect != null) {
                    val targetPx = with(localDensity) { (rect.top - 80f).coerceAtLeast(0f).dp.toPx() }
                    runCatching { scrollState.animateScrollTo(targetPx.toInt()) }
                }
            }
        }

        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .pointerInput(groups, columns, expanded, spacing) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startLocal = ScratchpadPoint(down.position.x / localDensity.density, down.position.y / localDensity.density + scrollState.value / localDensity.density)
                                val additive = false
                                val base = if (additive) selected else emptySet()
                                val collapses = !additive && selected.isEmpty()
                                marqueeBase = base
                                marqueeCollapses = collapses
                                marqueeStart = startLocal
                                var moved = false
                                var pointer = down
                                // 等抬手 / 拖动
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointer.id } ?: break
                                    if (!change.pressed) break
                                    val pos = change.position
                                    val local = ScratchpadPoint(pos.x / localDensity.density, pos.y / localDensity.density + scrollState.value / localDensity.density)
                                    if (!moved && (Math.abs(local.x - startLocal.x) > 4f || Math.abs(local.y - startLocal.y) > 4f)) {
                                        moved = true
                                    }
                                    if (moved) {
                                        val area = rectFromPoints(startLocal, local)
                                        marquee = area
                                        selected = base + hitsIn(area)
                                        change.consume()
                                    }
                                }
                                if (moved) {
                                    marquee = null
                                    if (marqueeCollapses) Unit
                                } else {
                                    marquee = null
                                    marqueeStart = null
                                    if (collapses) onEscape() else if (!additive) selected = emptySet()
                                }
                            }
                        },
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(contentHeight.dp),
                    ) {
                        groups.forEachIndexed { groupIndex, group ->
                            val headerH = if (group.isDay) (if (expanded) 46f else 44f) else headerHeight
                            // 组头
                            CanvasGroupHeader(
                                group = group,
                                expanded = expanded,
                                top = topPadding.value + groupTops[groupIndex],
                                headerHeight = headerH,
                                selectedAll = group.entries.isNotEmpty() && group.entries.all { it.key in selected },
                                onSelectAll = { selectAll ->
                                    val keys = group.entries.map { it.key }.toSet()
                                    selected = if (selectAll) selected + keys else selected - keys
                                },
                            )
                            // 卡片
                            group.entries.forEachIndexed { entryIndex, entry ->
                                val slot = slotPosition(entryIndex, columns, spacing)
                                val isSelected = entry.key in selected
                                val isDragging = draggingKey == entry.key
                                val movingInDrag = draggingKey != null && dragGroupKey == group.key && entry.key in dragKeys
                                val hideWhileDrag = draggingKey != null && dragGroupKey == group.key && !movingInDrag
                                val x = spacing.edge + slot.x + (if (movingInDrag) dragDelta.x / localDensity.density else 0f)
                                val y = topPadding.value + groupTops[groupIndex] + headerH + gridTopMargin + slot.y + (if (movingInDrag) dragDelta.y / localDensity.density else 0f)
                                if (!hideWhileDrag) {
                                    ScratchpadCard(
                                        entry = entry,
                                        variant = variant,
                                        width = spacing.cardW,
                                        height = spacing.cardH,
                                        expanded = expanded,
                                        selected = isSelected,
                                        fresh = entry.key in freshKeys,
                                        hasSelection = selected.isNotEmpty(),
                                        dragging = isDragging,
                                        dimmed = draggingKey != null && !isDragging,
                                        currentLabel = currentLabel,
                                        playLabel = playLabel,
                                        canDrag = onMove != null,
                                        canActivate = onActivate != null,
                                        modifier = Modifier.offset { IntOffset((x * localDensity.density).roundToInt(), (y * localDensity.density).roundToInt()) },
                                        onClick = { additive: Boolean ->
                                            if (onActivate != null && !additive && selected.isEmpty()) {
                                                onActivate.invoke(entry)
                                            } else {
                                                selected = if (additive) {
                                                    if (entry.key in selected) selected - entry.key else selected + entry.key
                                                } else {
                                                    if (selected == setOf(entry.key)) emptySet() else setOf(entry.key)
                                                }
                                            }
                                        },
                                        onDoubleClick = { onPlay(entry) },
                                        onPlay = { onPlay(entry) },
                                        onComment = onComment?.let { { it(entry) } },
                                        onDragStart = { localPoint ->
                                            draggingKey = entry.key
                                            dragGroupKey = group.key
                                            dragKeys = if (isSelected) {
                                                group.entries.filter { it.key in selected }.mapTo(HashSet()) { it.key }
                                            } else {
                                                setOf(entry.key)
                                            }
                                            if (!isSelected) selected = setOf(entry.key)
                                            dragDelta = Offset.Zero
                                            dragMoved = false
                                            dragOrigin = localPoint
                                            dragStartSlot = slot
                                            onDragStart?.invoke()
                                        },
                                        onDragBy = { delta ->
                                            dragDelta += delta
                                            dragMoved = true
                                        },
                                        onDragEnd = {
                                            val dropX = dragStartSlot.x + dragDelta.x / localDensity.density
                                            val dropY = dragStartSlot.y + dragDelta.y / localDensity.density
                                            val keys = dragKeys.toList()
                                            val movingSet = dragKeys
                                            val remaining = group.entries.count { it.key !in movingSet }
                                            val target = dropIndexAt(
                                                ScratchpadPoint(dropX, dropY),
                                                columns,
                                                remaining,
                                                spacing,
                                            )
                                            draggingKey = null
                                            dragGroupKey = null
                                            dragDelta = Offset.Zero
                                            dragMoved = false
                                            onDragEnd?.invoke()
                                            if (keys.isNotEmpty()) onMove?.invoke(group.key, keys, target)
                                        },
                                    )
                                }
                            }
                        }
                        // 框选矩形
                        marquee?.let { area ->
                            Box(
                                Modifier
                                    .offset { IntOffset((area.left * localDensity.density).roundToInt(), (area.top * localDensity.density).roundToInt()) }
                                    .size((area.right - area.left).coerceAtLeast(0f).dp, (area.bottom - area.top).coerceAtLeast(0f).dp)
                                    .background(if (expanded) colors.markWall.copy(alpha = 0.12f) else colors.white.copy(alpha = 0.08f))
                                    .border(1.dp, if (expanded) colors.markWall else colors.mark, RoundedCornerShape(0.dp)),
                            )
                        }
                        // 选中菜单
                        if (selected.isNotEmpty() && draggingKey == null && marquee == null) {
                            val selectedEntries = allEntries.filter { it.key in selected }
                            val actions = selectionActions(selectedEntries)
                            if (actions.isNotEmpty() || selectedEntries.isNotEmpty()) {
                                val rects = ArrayList<ScratchpadRect>()
                                groups.forEachIndexed { gi, group ->
                                    group.entries.forEachIndexed { ei, entry ->
                                        if (entry.key in selected) rects += cardRectAt(gi, ei)
                                    }
                                }
                                if (rects.isNotEmpty()) {
                                    val left = rects.minOf { it.left }
                                    val top = rects.minOf { it.top }
                                    val bottom = rects.maxOf { it.bottom }
                                    ScratchpadSelectionMenu(
                                        count = selected.size,
                                        actions = actions,
                                        expanded = expanded,
                                        left = left,
                                        top = top,
                                        bottom = bottom,
                                        canvasWidth = canvasWidth,
                                        onClear = { selected = emptySet() },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (showSideColumn && side != null) {
                ScratchpadCanvasSide(
                    side = side,
                    groups = groups,
                    columns = columns,
                    spacing = spacing,
                    expanded = expanded,
                    groupTops = groupTops,
                    totalWidth = canvasWidth,
                    topPad = topPadding.value,
                    headerHeight = headerHeight,
                    gridTopMargin = gridTopMargin,
                    scrollState = scrollState,
                    density = localDensity.density,
                )
            }
        }
    }
    // 键盘删除需要父级处理；这里没有 Device 键事件源，统一在宿主处理。
}

@Composable
private fun CanvasGroupHeader(
    group: ScratchpadCanvasGroup,
    expanded: Boolean,
    top: Float,
    headerHeight: Float,
    selectedAll: Boolean,
    onSelectAll: (Boolean) -> Unit,
) {
    val colors = ScratchpadTheme.colors
    val height = if (group.isDay) (if (expanded) 46f else 44f) else headerHeight
    val isDay = group.isDay
    Box(
        Modifier
            .offset(x = 0.dp, y = top.dp)
            .fillMaxWidth()
            .height(height.dp)
            .padding(horizontal = if (expanded) 0.dp else 8.dp),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .then(
                    if (expanded && !isDay) Modifier
                        .clip(RoundedCornerShape(0.dp))
                        .background(colors.veil)
                        .padding(horizontal = 10.dp)
                    else Modifier
                        .padding(horizontal = 10.dp)
                ),
            verticalAlignment = if (isDay) Alignment.Bottom else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isDay) 10.dp else if (expanded) 10.dp else 8.dp),
        ) {
            if (isDay) {
                ScratchpadShapeIcon(ScratchpadShapeKind.TRI, 11.dp, colors.markWall, Modifier.padding(bottom = 4.dp))
                BasicText(
                    text = group.lead ?: pad2(group.entries.size),
                    style = TextStyle(
                        color = colors.text,
                        fontFamily = FontFamily.SansSerif,
                        fontSize = if (expanded) 34.sp else 24.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.04).sp,
                        lineHeight = if (expanded) 34.sp else 24.sp,
                    ),
                    maxLines = 1,
                )
                Column(Modifier.padding(bottom = 4.dp)) {
                    BasicText(
                        text = group.dayLabel ?: group.label,
                        style = TextStyle(
                            color = colors.text,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = if (expanded) 0.14.em else 0.12.em,
                            lineHeight = 15.sp,
                        ),
                        maxLines = 1,
                    )
                    BasicText(
                        text = group.countLabel ?: ScratchpadStrings.count(group.entries.size),
                        style = TextStyle(color = colors.textSoft, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, lineHeight = 17.sp),
                        maxLines = 1,
                    )
                }
            } else {
                if (!expanded) {
                    when (group.mark) {
                        ScratchpadShapeKind.CIRCLE -> Box(Modifier.size(8.dp).background(colors.mark, RoundedCornerShape(4.dp)))
                        else -> ScratchpadShapeIcon(group.mark, 10.dp, colors.mark)
                    }
                }
                Column {
                    BasicText(
                        text = group.label,
                        style = TextStyle(
                            color = colors.text,
                            fontSize = if (expanded) 15.sp else 14.sp,
                            fontWeight = if (expanded) FontWeight.Black else FontWeight.ExtraBold,
                            lineHeight = 20.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!expanded && group.countLabel != null) {
                        BasicText(
                            text = group.countLabel,
                            style = TextStyle(color = colors.textSoft, fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    group.buttons.forEach { button ->
                        Box(
                            Modifier
                                .size(30.dp)
                                .clickable(enabled = button.enabled) { button.onClick() }
                                .alpha(if (button.enabled) 1f else 0.3f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                button.icon,
                                contentDescription = button.label,
                                tint = button.tint ?: colors.text,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScratchpadCard(
    entry: ScratchpadCanvasEntry,
    variant: ScratchpadCardVariant,
    width: Float,
    height: Float,
    expanded: Boolean,
    selected: Boolean,
    fresh: Boolean,
    hasSelection: Boolean,
    dragging: Boolean,
    dimmed: Boolean,
    currentLabel: String,
    playLabel: String,
    canDrag: Boolean,
    canActivate: Boolean,
    modifier: Modifier = Modifier,
    onClick: (additive: Boolean) -> Unit,
    onDoubleClick: () -> Unit,
    onPlay: () -> Unit,
    onComment: (() -> Unit)?,
    onDragStart: (ScratchpadPoint) -> Unit,
    onDragBy: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    val colors = ScratchpadTheme.colors
    val (hoverSource, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    val cardDensity = LocalDensity.current
    var translationY by remember { mutableStateOf(0f) }

    val photoRotation = if (variant == ScratchpadCardVariant.PHOTO && !selected && !hovered && !dragging) {
        if (expanded) 0f else photoRotationFor(entry.key)
    } else 0f

    val dim = if (expanded && hasSelection && !selected && !hovered && !dragging) 1f else 0f

    val baseModifier = Modifier
        .offset { IntOffset(0, 0) }
        .size(width.dp, height.dp)
        .graphicsLayer {
            val ty = when {
                dragging -> 0f
                selected && expanded -> -4f
                selected && variant == ScratchpadCardVariant.PHOTO -> -2f
                hovered && expanded && variant == ScratchpadCardVariant.PHOTO -> -1f
                else -> translationY
            }
            translationY = ty * cardDensity.density
            rotationZ = photoRotation
            alpha = if (dragging) 1f else (if (dim > 0f) 0.4f else 1f)
        }
        .then(
            if (dragging) Modifier
                .shadow(if (expanded) 16.dp else 18.dp, RoundedCornerShape(if (expanded) 0.dp else 14.dp), clip = false)
            else if (selected && expanded) Modifier.shadow(14.dp, RoundedCornerShape(0.dp), clip = false)
            else if (variant == ScratchpadCardVariant.PHOTO || variant == ScratchpadCardVariant.CATALOG) Modifier
            else Modifier
        )
        .then(modifier)
        .then(
            if (dragging) Modifier.graphicsLayer { translationY = 0f } else Modifier
        )

    // 手势：点击 / 双击 / 拖动
    Box(
        baseModifier
            .pointerInput(entry.key, canDrag) {
                if (!canDrag) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var started = false
                    val downLocal = ScratchpadPoint(down.position.x / cardDensity.density, down.position.y / cardDensity.density)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val delta = change.positionChange()
                        val total = change.position - down.position
                        if (!started && (Math.abs(total.x) > 6f || Math.abs(total.y) > 6f)) {
                            started = true
                            onDragStart(downLocal)
                            change.consume()
                        }
                        if (started) {
                            onDragBy(delta)
                            change.consume()
                        }
                    }
                    if (started) onDragEnd()
                }
            }
            .pointerInput(entry.key, canActivate) {
                detectTapGestures(
                    onTap = { offset ->
                        // 如果拖动刚结束不触发点击：由 drag 是否发生判断，简化按选中处理
                        val additive = false
                        onClick(additive)
                    },
                    onDoubleTap = { onDoubleClick() },
                )
            }
            .hoverSource(hoverSource),
    ) {
        when (variant) {
            ScratchpadCardVariant.NOTE -> NoteCardBody(entry, width, height, expanded, selected, hovered, fresh, onPlay, onComment)
            ScratchpadCardVariant.PHOTO -> PhotoCardBody(entry, width, height, expanded, selected, hovered, fresh, onPlay, onComment)
            ScratchpadCardVariant.FILM -> FilmCardBody(entry, width, height, expanded, selected, hovered, fresh, currentLabel, onPlay, onComment)
            ScratchpadCardVariant.CATALOG -> CatalogCardBody(entry, width, height, expanded, selected, hovered, fresh, onPlay, onComment)
        }
        // 选中勾（展开只显示在 selected 时）
        if (expanded && selected) {
            val checkTop = when (variant) {
                ScratchpadCardVariant.FILM -> 20.dp
                else -> 8.dp
            }
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset(x = 8.dp, y = checkTop)
                    .size(20.dp)
                    .background(colors.ink)
                    .border(1.5.dp, colors.paper),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.Check, contentDescription = null, tint = colors.paper, modifier = Modifier.size(14.dp))
            }
        }
    }
}

private fun photoRotationFor(key: String): Float {
    val rotations = floatArrayOf(-2.2f, 1.4f, -0.6f, 2f, -1.5f, 0.8f, -2.4f, 1.7f, -0.9f, 1.1f)
    var hash = 0
    for (ch in key) hash = (hash * 31 + ch.code) or 0
    return rotations[Math.floorMod(hash, rotations.size)]
}

@Composable
private fun CardPlayButton(
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    iconSize: Dp = 13.dp,
) {
    val colors = ScratchpadTheme.colors
    val bg = if (expanded) colors.paper else colors.white.copy(alpha = 0.92f)
    val fg = if (expanded) colors.ink else Color.Black.copy(alpha = 0.85f)
    Box(
        modifier
            .size(size)
            .clip(if (expanded) RoundedCornerShape(0.dp) else RoundedCornerShape(size / 2))
            .background(bg)
            .scratchClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Lucide.Play, contentDescription = null, tint = fg, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun NoteLineBadge(text: String, modifier: Modifier = Modifier) {
    val colors = ScratchpadTheme.colors
    Box(
        modifier
            .background(colors.ink)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        BasicText(
            text = text,
            style = TextStyle(color = colors.paper, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 15.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NoteCardBody(
    entry: ScratchpadCanvasEntry,
    width: Float,
    height: Float,
    expanded: Boolean,
    selected: Boolean,
    hovered: Boolean,
    fresh: Boolean,
    onPlay: () -> Unit,
    onComment: (() -> Unit)?,
) {
    val colors = ScratchpadTheme.colors
    val coverHeight = if (expanded) 136f else 94f
    val lineLeft = if (expanded) 18f else 14f
    val textLeft = if (expanded) 30f else 24f
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (expanded) Modifier
                else Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, if (selected) colors.mark else colors.white.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            )
            .background(
                when {
                    fresh -> colors.fresh
                    hovered -> colors.noteHoverBg
                    else -> colors.noteBg
                }
            ),
    ) {
        // 页边红线
        Box(
            Modifier
                .offset(x = lineLeft.dp, y = coverHeight.dp)
                .width(2.dp)
                .height((height - coverHeight).coerceAtLeast(0f).dp)
                .background(colors.mark.copy(alpha = 0.55f)),
        )
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(coverHeight.dp)
                    .background(colors.ink.copy(alpha = 0.06f)),
            ) {
                ScratchpadCover(
                    track = entry.song,
                    sizePx = (coverHeight * 2).toInt(),
                    modifier = Modifier.fillMaxSize(),
                    placeholderSize = if (expanded) 30.dp else 22.dp,
                )
                if (hovered || expanded) {
                    CardPlayButton(
                        expanded = expanded,
                        onClick = onPlay,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                        size = if (expanded) 36.dp else 30.dp,
                        iconSize = if (expanded) 15.dp else 13.dp,
                    )
                }
                entry.noteLine?.takeIf { it.isNotBlank() }?.let { line ->
                    NoteLineBadge(
                        line,
                        Modifier.align(Alignment.TopStart).padding(6.dp),
                    )
                }
            }
            BasicText(
                text = entry.song.title,
                style = TextStyle(
                    color = colors.noteInk,
                    fontFamily = FontFamily.SansSerif,
                    fontSize = if (expanded) 15.5.sp else 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = if (expanded) 20.sp else 18.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = textLeft.dp, end = if (expanded) 12.dp else 10.dp, top = if (expanded) 12.dp else 9.dp)
                    .fillMaxWidth(),
            )
            Box(
                Modifier
                    .padding(start = textLeft.dp, end = if (expanded) 12.dp else 10.dp, top = if (expanded) 6.dp else 5.dp)
                    .fillMaxWidth()
                    .border(0.5.dp, Color(0xFF4664AA).copy(alpha = 0.3f))
                    .padding(top = if (expanded) 5.dp else 4.dp),
            ) {
                BasicText(
                    text = entry.meta,
                    style = TextStyle(
                        color = colors.noteMeta,
                        fontFamily = FontFamily.SansSerif,
                        fontSize = if (expanded) 12.5.sp else 11.sp,
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = if (expanded) 17.sp else 15.sp,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PhotoCardBody(
    entry: ScratchpadCanvasEntry,
    width: Float,
    height: Float,
    expanded: Boolean,
    selected: Boolean,
    hovered: Boolean,
    fresh: Boolean,
    onPlay: () -> Unit,
    onComment: (() -> Unit)?,
) {
    val colors = ScratchpadTheme.colors
    val coverSize = if (expanded) 134f else 92f
    Column(
        Modifier
            .fillMaxSize()
            .then(
                if (expanded) Modifier
                else Modifier
                    .shadow(8.dp, RoundedCornerShape(0.dp), clip = false)
                    .border(1.dp, if (selected) colors.mark else Color.Transparent)
            )
            .background(
                when {
                    fresh -> colors.fresh
                    hovered -> colors.photoHoverBg
                    else -> colors.photoBg
                }
            )
            .padding(
                start = if (expanded) 8.dp else 5.dp,
                end = if (expanded) 8.dp else 5.dp,
                top = if (expanded) 9.dp else 4.dp,
            ),
    ) {
        Box(
            Modifier
                .offset(x = if (expanded) 3.dp else 0.dp)
                .size(coverSize.dp)
                .background(colors.ink.copy(alpha = 0.08f)),
        ) {
            ScratchpadCover(
                track = entry.song,
                sizePx = (coverSize * 2).toInt(),
                modifier = Modifier.fillMaxSize(),
                sepia = true,
                placeholderSize = if (expanded) 26.dp else 18.dp,
            )
            // 暗角
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.radialGradient(
                            0.38f to Color(0xFFFFF0D2).copy(alpha = 0.1f),
                            1f to Color(0xFF321E0A).copy(alpha = 0.42f),
                        )
                    ),
            )
            if ((hovered || expanded) && entry.noteLine.isNullOrBlank()) {
                CardPlayButton(
                    expanded = expanded,
                    onClick = onPlay,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                    size = if (expanded) 34.dp else 28.dp,
                    iconSize = if (expanded) 14.dp else 12.dp,
                )
            }
            entry.noteLine?.takeIf { it.isNotBlank() }?.let { line ->
                NoteLineBadge(line, Modifier.align(Alignment.TopStart).padding(4.dp))
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = if (expanded) 2.dp else 3.dp, end = 2.dp, top = if (expanded) 8.dp else 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = entry.song.title,
                    style = TextStyle(
                        color = colors.photoInk,
                        fontSize = if (expanded) 13.sp else 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = if (expanded) 16.sp else 14.sp,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.meta.isNotBlank()) {
                    BasicText(
                        text = entry.meta,
                        style = TextStyle(
                            color = colors.photoInk.copy(alpha = 0.75f),
                            fontSize = if (expanded) 11.5.sp else 10.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = if (expanded) 15.sp else 12.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilmCardBody(
    entry: ScratchpadCanvasEntry,
    width: Float,
    height: Float,
    expanded: Boolean,
    selected: Boolean,
    hovered: Boolean,
    fresh: Boolean,
    currentLabel: String,
    onPlay: () -> Unit,
    onComment: (() -> Unit)?,
) {
    val colors = ScratchpadTheme.colors
    val filmBg = when {
        fresh -> colors.fresh
        hovered -> colors.filmRaise
        else -> colors.film
    }
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (expanded) Modifier
                else Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, if (selected) colors.mark else colors.white.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            )
            .background(filmBg),
    ) {
        // 上下齿孔
        Canvas(Modifier.fillMaxSize()) {
            val holeColor = colors.filmHole
            val holeStep = 28.dp.toPx()
            val holeWidth = 7.dp.toPx()
            val holeHeight = 5.dp.toPx()
            val pad = 3.dp.toPx()
            var x = 3.dp.toPx()
            while (x < size.width) {
                drawRoundRect(holeColor, Offset(x, 5.dp.toPx()), Size(holeWidth, holeHeight), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
                drawRoundRect(holeColor, Offset(x, size.height - 5.dp.toPx() - holeHeight), Size(holeWidth, holeHeight), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
                x += holeStep
            }
        }
        // 封面
        Box(
            Modifier
                .padding(start = 4.dp, end = 4.dp, top = 15.dp, bottom = 26.dp)
                .fillMaxSize(),
        ) {
            ScratchpadCover(
                track = entry.song,
                sizePx = 360,
                modifier = Modifier.fillMaxSize(),
                placeholderSize = 24.dp,
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0.45f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.85f),
                        )
                    ),
            )
            if (entry.isCurrent) {
                Box(Modifier.fillMaxSize().border(3.dp, colors.markDark))
            }
        }
        BasicText(
            text = entry.song.title,
            style = TextStyle(
                color = Color(0xFFF4F1EA),
                fontSize = if (expanded) 15.sp else 13.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = if (expanded) 19.sp else 17.sp,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = if (expanded) 12.dp else 10.dp, end = if (expanded) 12.dp else 10.dp, bottom = if (expanded) 33.dp else 31.dp),
        )
        // 底部边缘信息
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = if (expanded) 9.dp else 7.dp, end = if (expanded) 9.dp else 7.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            BasicText(
                text = if (entry.isCurrent) "▶ $currentLabel" else "▸ ${entry.position ?: 1}",
                style = TextStyle(
                    color = if (entry.isCurrent) colors.markDark else colors.filmEdge,
                    fontFamily = FontFamily.Monospace,
                    fontSize = if (expanded) 11.sp else 10.sp,
                    letterSpacing = 0.08.em,
                ),
                maxLines = 1,
            )
            BasicText(
                text = formatDurationMs(entry.song.durationMs),
                style = TextStyle(
                    color = if (entry.isCurrent) colors.markDark else colors.filmEdge,
                    fontFamily = FontFamily.Monospace,
                    fontSize = if (expanded) 11.sp else 10.sp,
                    letterSpacing = 0.08.em,
                ),
                maxLines = 1,
            )
        }
        if ((hovered || expanded) && entry.noteLine.isNullOrBlank()) {
            CardPlayButton(
                expanded = expanded,
                onClick = onPlay,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                size = if (expanded) 32.dp else 26.dp,
                iconSize = if (expanded) 14.dp else 11.dp,
            )
        }
        entry.noteLine?.takeIf { it.isNotBlank() }?.let { line ->
            NoteLineBadge(line, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 34.dp))
        }
    }
}

@Composable
private fun CatalogCardBody(
    entry: ScratchpadCanvasEntry,
    width: Float,
    height: Float,
    expanded: Boolean,
    selected: Boolean,
    hovered: Boolean,
    fresh: Boolean,
    onPlay: () -> Unit,
    onComment: (() -> Unit)?,
) {
    val colors = ScratchpadTheme.colors
    val textInk = Color(0xFF141414)
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (expanded) Modifier
                else Modifier
                    .shadow(10.dp, RoundedCornerShape(0.dp), clip = false)
                    .border(1.dp, if (selected) colors.mark else Color.Transparent)
            )
            .background(if (fresh) colors.fresh else if (hovered) colors.catalogHoverBg else colors.paper)
            .padding(0.dp),
    ) {
        // 横格
        Canvas(Modifier.fillMaxSize().padding(top = 112.dp)) {
            var y = 0f
            val step = 18.dp.toPx()
            while (y < size.height) {
                drawLine(Color(0xFF141414).copy(alpha = 0.09f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                y += step
            }
        }
        // 封面
        Box(
            Modifier
                .offset(x = 10.dp, y = 10.dp)
                .size(42.dp)
                .background(colors.ink.copy(alpha = 0.08f)),
        ) {
            ScratchpadCover(entry.song, 120, Modifier.fillMaxSize(), placeholderSize = 18.dp)
            if (hovered || expanded) {
                CardPlayButton(
                    expanded = expanded,
                    onClick = onPlay,
                    modifier = Modifier.align(Alignment.BottomEnd),
                    size = 24.dp,
                    iconSize = 11.dp,
                )
            }
        }
        entry.catalogNumber?.let { number ->
            BasicText(
                text = number,
                style = TextStyle(color = Color(0xFF141414).copy(alpha = 0.55f), fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.06.em),
                modifier = Modifier.offset(x = 61.dp, y = 12.dp),
                maxLines = 1,
            )
        }
        BasicText(
            text = entry.song.title,
            style = TextStyle(
                color = textInk,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Black,
                lineHeight = 16.sp,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .offset(x = 61.dp, y = 25.dp)
                .width((width - 71f).coerceAtLeast(0f).dp)
                .padding(top = if (entry.catalogNumber == null) 6.dp else 0.dp),
        )
        BasicText(
            text = entry.meta,
            style = TextStyle(color = Color(0xFF141414).copy(alpha = 0.7f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 14.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .offset(x = 10.dp, y = 60.dp)
                .width((width - 20f).coerceAtLeast(0f).dp),
        )
        Box(
            Modifier
                .offset(x = 0.dp, y = 80.dp)
                .width(width.dp)
                .height(2.dp)
                .background(colors.mark),
        )
        if (entry.tagLine.isNotBlank()) {
            BasicText(
                text = entry.tagLine,
                style = TextStyle(color = textInk, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.08.em, lineHeight = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .offset(x = 10.dp, y = 88.dp)
                    .width((width - 20f).coerceAtLeast(0f).dp),
            )
        }
        if (entry.quote.isNotBlank()) {
            BasicText(
                text = entry.quote,
                style = TextStyle(
                    color = Color(0xFF141414).copy(alpha = 0.82f),
                    fontSize = 11.5.sp,
                    fontStyle = FontStyle.Italic,
                    lineHeight = 18.sp,
                ),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .offset(x = 10.dp, y = 112.dp)
                    .width((width - 20f).coerceAtLeast(0f).dp),
            )
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (entry.isCurrent) {
                Box(Modifier.background(colors.ink).padding(horizontal = 5.dp, vertical = 1.dp)) {
                    BasicText(
                        text = ScratchpadStrings.nowPlaying,
                        style = TextStyle(color = colors.paper, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.08.em),
                    )
                }
            } else {
                Spacer(Modifier.width(0.dp))
            }
            BasicText(
                text = entry.counts,
                style = TextStyle(color = textInk, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold),
                maxLines = 1,
            )
        }
        if (entry.noteLine?.isNotBlank() == true) {
            NoteLineBadge(entry.noteLine, Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
    }
}

@Composable
private fun ScratchpadSelectionMenu(
    count: Int,
    actions: List<ScratchpadActionItem>,
    expanded: Boolean,
    left: Float,
    top: Float,
    bottom: Float,
    canvasWidth: Float,
    onClear: () -> Unit,
) {
    val colors = ScratchpadTheme.colors
    val menuHeight = if (expanded) 46f else 38f
    val menuWidthEstimate = 60f + actions.size * 92f + 44f
    val clampedLeft = left.coerceIn(4f, (canvasWidth - menuWidthEstimate).coerceAtLeast(4f))
    fun below(): Boolean = top - 14f - menuHeight < 0f
    val placeBelow = below()
    val y = if (placeBelow) bottom + 14f else top - 14f - menuHeight
    Box(
        Modifier
            .offset(x = clampedLeft.dp, y = y.dp)
            .then(
                if (expanded) Modifier
                    .background(colors.ink)
                    .shadow(18.dp, RoundedCornerShape(0.dp), clip = false)
                else Modifier
                    .shadow(12.dp, RoundedCornerShape(14.dp), clip = false)
                    .background(Color(0xFF1C1C1F), RoundedCornerShape(14.dp))
                    .border(1.dp, colors.white.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
            )
            .padding(horizontal = if (expanded) 10.dp else 4.dp, vertical = if (expanded) 8.dp else 4.dp),
    ) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (expanded) 6.dp else 2.dp),
        ) {
            BasicText(
                text = ScratchpadStrings.selectedCount(count),
                style = TextStyle(
                    color = if (expanded) colors.markDark else colors.text,
                    fontSize = if (expanded) 13.sp else 12.sp,
                    fontWeight = FontWeight.Black,
                ),
                modifier = Modifier.padding(horizontal = if (expanded) 4.dp else 6.dp),
            )
            actions.forEach { action ->
                val enabled = !action.disabled
                Box(
                    Modifier
                        .height(30.dp)
                        .clip(RoundedCornerShape(if (expanded) 0.dp else 10.dp))
                        .background(if (expanded) colors.white.copy(alpha = if (enabled) 0.09f else 0.04f) else Color.Transparent)
                        .scratchClickable(enabled = enabled, onClick = action.run)
                        .padding(horizontal = if (expanded) 12.dp else 10.dp)
                        .alpha(if (enabled) 1f else 0.35f),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(action.icon, contentDescription = action.label, tint = if (expanded) colors.paper else colors.text, modifier = Modifier.size(13.dp))
                        BasicText(
                            text = action.label,
                            style = TextStyle(
                                color = if (expanded) colors.paper else colors.text,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            Box(
                Modifier
                    .size(30.dp)
                    .scratchClickable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "×",
                    style = TextStyle(color = if (expanded) colors.paper else colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

@Composable
private fun ScratchpadCanvasSide(
    side: ScratchpadSide,
    groups: List<ScratchpadCanvasGroup>,
    columns: Int,
    spacing: ScratchpadSpacing,
    expanded: Boolean,
    groupTops: List<Float>,
    totalWidth: Float,
    topPad: Float,
    headerHeight: Float,
    gridTopMargin: Float,
    scrollState: androidx.compose.foundation.ScrollState,
    density: Float,
) {
    val colors = ScratchpadTheme.colors
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    data class JumpTarget(val id: String, val label: String, val count: Int, val top: Float, val bottom: Float, val current: Boolean)
    val targets = ArrayList<JumpTarget>()
    if (groups.size > 1) {
        groups.forEachIndexed { gi, group ->
            val headerH = if (group.isDay) (if (expanded) 46f else 44f) else headerHeight
            val gridH = gridHeight(group.entries.size, columns, spacing)
            val top = topPad + groupTops[gi]
            targets += JumpTarget(
                id = group.key,
                label = group.jumpLabel ?: group.label,
                count = group.entries.size,
                top = top,
                bottom = top + headerH + gridTopMargin + gridH,
                current = group.entries.any { it.isCurrent },
            )
        }
    } else if (groups.size == 1 && side.chunk != null) {
        val group = groups[0]
        val headerH = if (group.isDay) (if (expanded) 46f else 44f) else headerHeight
        val gridTop = topPad + groupTops[0] + headerH + gridTopMargin
        var from = 0
        while (from < group.entries.size) {
            val to = minOf(group.entries.size, from + side.chunk)
            val rowsFrom = from / columns
            val rowsTo = (to - 1) / columns
            val top = gridTop + rowsFrom * (spacing.cardH + spacing.y)
            val bottom = gridTop + (rowsTo + 1) * spacing.cardH + rowsTo * spacing.y
            val holdsFocus = group.entries.subList(from, to).any { it.isCurrent }
            val label = "${from + 1}–${to + 1}" + if (holdsFocus) " · ▶ ${from + 1}" else ""
            targets += JumpTarget(id = "${group.key}:$from", label = label, count = to - from, top = top, bottom = bottom, current = holdsFocus)
            from = to
        }
    }
    var inView by remember(targets.size) { mutableStateOf<Set<String>>(emptySet()) }
    fun updateInView() {
        val topPx = scrollState.value
        val viewH = 600f * density
        val next = targets.filter { it.bottom * density > topPx && it.top * density < topPx + viewH }.map { it.id }.toSet()
        if (next != inView) inView = next
    }
    LaunchedEffect(scrollState.value, targets.size) { updateInView() }

    Column(
        Modifier
            .width(124.dp)
            .fillMaxHeight()
            .padding(top = topPad.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(
                text = side.jumpLabel,
                style = TextStyle(color = colors.textSoft, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.22.em, lineHeight = 14.sp),
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
            )
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                targets.forEach { target ->
                    val active = target.id in inView
                    val (source, hovered) = rememberHoverState()
                    val hover = hovered.value
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .background(if (active) colors.raise else Color.Transparent)
                            .scratchClickable(interaction = source) {
                                val targetPx = ((target.top - 8f).coerceAtLeast(0f) * density).toInt()
                                scope.launch { scrollState.animateScrollTo(targetPx) }
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        ScratchpadShapeIcon(side.mark, 7.dp, if (target.current) colors.markWall else colors.textSoft)
                        BasicText(
                            text = target.label,
                            style = TextStyle(
                                color = if (active || hover) colors.text else colors.textSoft,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        BasicText(
                            text = target.count.toString(),
                            style = TextStyle(color = colors.textSoft, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
                if (side.locateLabel != null) {
                    Row(
                        Modifier
                            .padding(start = 8.dp, top = 2.dp)
                            .height(26.dp)
                            .background(colors.ink)
                            .scratchClickable {
                                val target = targets.firstOrNull { it.current } ?: targets.firstOrNull() ?: return@scratchClickable
                                val targetPx = ((target.top - 8f).coerceAtLeast(0f) * density).toInt()
                                scope.launch { scrollState.animateScrollTo(targetPx) }
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            text = side.locateLabel,
                            style = TextStyle(color = colors.paper, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold),
                        )
                    }
                }
            }
        }
        Column(
            Modifier.padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BasicText(
                text = side.tipsLabel,
                style = TextStyle(color = colors.textSoft, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.22.em, lineHeight = 14.sp),
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            side.tips.forEach { tip ->
                Row(
                    Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    ScratchpadShapeIcon(side.mark, 7.dp, colors.markDark)
                    BasicText(
                        text = tip.key,
                        style = TextStyle(color = colors.text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold),
                    )
                    BasicText(
                        text = tip.label,
                        style = TextStyle(color = colors.textSoft, fontSize = 11.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun CanvasEmpty(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    val colors = ScratchpadTheme.colors
    Column(
        modifier.fillMaxSize().padding(top = 24.dp, bottom = 48.dp, start = 32.dp, end = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = colors.textSoft.copy(alpha = 0.35f), modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(10.dp))
        BasicText(
            text = text,
            style = TextStyle(color = colors.textSoft, fontSize = 13.sp, lineHeight = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        )
    }
}
