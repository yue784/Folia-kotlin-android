package dev.folia.player.ui.feature.scratchpad

import com.composables.icons.lucide.Lucide
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.unit.TextUnit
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
    val layout = LocalScratchpadLayout.current
    val cardSpacing = spacing.forLayout(layout)
    val touch = LocalScratchpadTouch.current
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var marquee by remember { mutableStateOf<ScratchpadRect?>(null) }
    var marqueeStart by remember { mutableStateOf<ScratchpadPoint?>(null) }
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

    BoxWithConstraints(modifier.fillMaxSize()) {
        val totalWidth = maxWidth.value
        val showSideColumn = side != null && !layout.compact && !layout.short && totalWidth >= 640f
        val sideWidth = 124f
        val sideGap = 26f
        val canvasWidth = if (showSideColumn) totalWidth - sideWidth - sideGap else totalWidth
        val contentWidth = (canvasWidth - cardSpacing.edge * 2f).coerceAtLeast(1f)
        val columns = columnsFor(contentWidth, cardSpacing)
        val headerHeight = when {
            expanded && groups.any { it.isDay } -> 46f
            expanded -> 30f
            else -> 34f
        }
        val groupGap = if (expanded) 18f else 14f
        val gridTopMargin = if (expanded) 8f else 10f
        val groupBlocks = groups.map { group ->
            val headerH = if (group.isDay) (if (expanded) 46f else 44f) else headerHeight
            val gridH = gridHeight(group.entries.size, columns, cardSpacing)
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
                cardSpacing.edge + slotPosition(entryIndex, columns, cardSpacing).x,
                topPadding.value + groupTops[groupIndex] + headerH + gridTopMargin + slotPosition(entryIndex, columns, cardSpacing).y,
            )
            val pos = slotPosition(entryIndex, columns, cardSpacing)
            return ScratchpadRect(origin.x, origin.y, origin.x + cardSpacing.cardW, origin.y + cardSpacing.cardH)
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
                        .pointerInput(groups, columns, expanded, cardSpacing, touch) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startLocal = ScratchpadPoint(down.position.x / localDensity.density, down.position.y / localDensity.density + scrollState.value / localDensity.density)
                                // 触摸端：长按（手指停住）后才进入框选；普通拖动交给列表滚动，
                                // 否则每一下滑动都会同时滚动画布又拉出选框，松手还会误触「收起整页」。
                                if (touch && awaitLongPressOrCancellation(down.id) == null) return@awaitEachGesture
                                val collapses = selected.isEmpty()
                                marqueeStart = startLocal
                                var moved = false
                                var pointer = down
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
                                        selected = hitsIn(area)
                                        change.consume()
                                    } else if (touch) {
                                        // 长按已成立：拦下这一指的移动，不要让底下的滚动再跟着动
                                        change.consume()
                                    }
                                }
                                marquee = null
                                marqueeStart = null
                                if (!moved) {
                                    if (touch || collapses) selected = emptySet()
                                    else onEscape()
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
                                val slot = slotPosition(entryIndex, columns, cardSpacing)
                                val isSelected = entry.key in selected
                                val isDragging = draggingKey == entry.key
                                val movingInDrag = draggingKey != null && dragGroupKey == group.key && entry.key in dragKeys
                                val x = cardSpacing.edge + slot.x + (if (movingInDrag) dragDelta.x / localDensity.density else 0f)
                                val y = topPadding.value + groupTops[groupIndex] + headerH + gridTopMargin + slot.y + (if (movingInDrag) dragDelta.y / localDensity.density else 0f)
                                ScratchpadCard(
                                        entry = entry,
                                        variant = variant,
                                        width = cardSpacing.cardW,
                                        height = cardSpacing.cardH,
                                        expanded = expanded,
                                        selected = isSelected,
                                        fresh = entry.key in freshKeys,
                                        hasSelection = selected.isNotEmpty(),
                                        dragging = isDragging,
                                        dimmed = draggingKey != null && !isDragging,
                                        currentLabel = currentLabel,
                                        playLabel = playLabel,
                                        // 触屏上卡片拖拽排序会抢走列表滚动：移动 6dp 就隐藏其余卡片并单选一张，
                                        // 所以只在有鼠标的桌面端启用拖拽排序；触屏普通拖动交给 verticalScroll，
                                        // 长按由外层手势进入框选。
                                        canDrag = onMove != null && !touch,
                                        canActivate = onActivate != null,
                                        modifier = Modifier.offset(x = x.dp, y = y.dp),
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
                                                cardSpacing,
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
            if (showSideColumn) {
                ScratchpadCanvasSide(
                    side = side,
                    groups = groups,
                    columns = columns,
                    spacing = cardSpacing,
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

    // 上游 scratchpad.css:1732：展开页有选择时，非选中卡 opacity 0.4；拖拽时其余卡同样只变淡、不隐藏。
    // 直接跟随上游的 0.4 数值，用最外层 alpha 对应 CSS opacity，不与 graphicsLayer 的旋转/平移混用，
    // 避免安卓端多层 RenderNode 合成时把部分卡片整张丢掉。
    val dim = (dimmed || (expanded && hasSelection && !selected)) && !hovered && !dragging

    val baseModifier = Modifier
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
        }
        .then(
            if (dragging) Modifier
                .shadow(if (expanded) 16.dp else 18.dp, RoundedCornerShape(if (expanded) 0.dp else 14.dp), clip = false)
            else if (selected && expanded) Modifier.shadow(14.dp, RoundedCornerShape(0.dp), clip = false)
            else Modifier
        )
        .then(modifier)
        .alpha(if (dim) 0.4f else 1f)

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

private fun dpScaled(base: Float, k: Float): Dp = (base * k).dp

private fun spScaled(base: Float, k: Float): TextUnit = (base * k).sp

@Composable
private fun NoteLineBadge(text: String, modifier: Modifier = Modifier, scale: Float = 1f) {
    val colors = ScratchpadTheme.colors
    Box(
        modifier
            .background(colors.ink)
            .padding(horizontal = maxOf(3f, 6f * scale).dp, vertical = maxOf(1f, 2f * scale).dp),
    ) {
        BasicText(
            text = text,
            style = TextStyle(color = colors.paper, fontSize = maxOf(8f, 10.5f * scale).sp, fontWeight = FontWeight.ExtraBold, lineHeight = maxOf(11f, 15f * scale).sp),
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
    // 展开画布按卡宽相对 184 缩放；总览小卡按上游 104×102 的稿件同时受宽高约束
    val k = if (expanded) cardScaleFor(ScratchpadCardVariant.NOTE, width)
    else minOf(width / 104f, height / 102f).coerceIn(0.55f, 1.2f)
    val coverHeight = (if (expanded) 136f else 54f) * k
    val lineLeft = (if (expanded) 18f else 14f) * k
    val textLeft = (if (expanded) 30f else 24f) * k
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (expanded) Modifier
                else Modifier
                    .clip(RoundedCornerShape(dpScaled(14f, k)))
                    .border(
                        maxOf(0.5f, 1f * k).dp,
                        if (selected) colors.mark else colors.white.copy(alpha = 0.08f),
                        RoundedCornerShape(dpScaled(14f, k)),
                    )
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
                .width(maxOf(1f, 2f * k).dp)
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
                    sizePx = (coverHeight * 3f).toInt().coerceIn(96, 512),
                    modifier = Modifier.fillMaxSize(),
                    placeholderSize = dpScaled(if (expanded) 30f else 22f, k),
                )
                if (hovered || expanded) {
                    CardPlayButton(
                        expanded = expanded,
                        onClick = onPlay,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(dpScaled(6f, k)),
                        size = dpScaled(if (expanded) 36f else 30f, k),
                        iconSize = dpScaled(if (expanded) 15f else 13f, k),
                    )
                }
                entry.noteLine?.takeIf { it.isNotBlank() }?.let { line ->
                    NoteLineBadge(line, Modifier.align(Alignment.TopStart).padding(dpScaled(6f, k)), scale = k)
                }
            }
            BasicText(
                text = entry.song.title,
                style = TextStyle(
                    color = colors.noteInk,
                    fontFamily = FontFamily.SansSerif,
                    fontSize = spScaled(if (expanded) 15.5f else 13.5f, k),
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = spScaled(if (expanded) 20f else 18f, k),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(
                        start = textLeft.dp,
                        end = dpScaled(if (expanded) 12f else 10f, k),
                        top = dpScaled(if (expanded) 12f else 9f, k),
                    )
                    .fillMaxWidth(),
            )
            Box(
                Modifier
                    .padding(
                        start = textLeft.dp,
                        end = dpScaled(if (expanded) 12f else 10f, k),
                        top = dpScaled(if (expanded) 6f else 5f, k),
                    )
                    .fillMaxWidth()
                    .border(0.5.dp, Color(0xFF4664AA).copy(alpha = 0.3f))
                    .padding(top = dpScaled(if (expanded) 5f else 4f, k)),
            ) {
                BasicText(
                    text = entry.meta,
                    style = TextStyle(
                        color = colors.noteMeta,
                        fontFamily = FontFamily.SansSerif,
                        fontSize = spScaled(if (expanded) 12.5f else 11f, k),
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = spScaled(if (expanded) 17f else 15f, k),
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
    val k = if (expanded) cardScaleFor(ScratchpadCardVariant.PHOTO, width)
    else minOf(width / 92f, height / 102f).coerceIn(0.55f, 1.2f)
    // 画布大卡是 134 方图；总览照片卡按上游是 82×70 的横封面
    val coverW = (if (expanded) 134f else 82f) * k
    val coverH = (if (expanded) 134f else 70f) * k
    Column(
        Modifier
            .fillMaxSize()
            .then(
                if (expanded) Modifier
                else Modifier
                    .shadow(dpScaled(8f, k), RoundedCornerShape(0.dp), clip = false)
                    .border(maxOf(0.5f, 1f * k).dp, if (selected) colors.mark else Color.Transparent)
            )
            .background(
                when {
                    fresh -> colors.fresh
                    hovered -> colors.photoHoverBg
                    else -> colors.photoBg
                }
            )
            .padding(
                start = dpScaled(if (expanded) 8f else 5f, k),
                end = dpScaled(if (expanded) 8f else 5f, k),
                top = dpScaled(if (expanded) 9f else 4f, k),
            ),
    ) {
        Box(
            Modifier
                .offset(x = dpScaled(if (expanded) 3f else 0f, k))
                .width(coverW.dp)
                .height(coverH.dp)
                .background(colors.ink.copy(alpha = 0.08f)),
        ) {
            ScratchpadCover(
                track = entry.song,
                sizePx = (coverW * 3f).toInt().coerceIn(96, 512),
                modifier = Modifier.fillMaxSize(),
                sepia = true,
                placeholderSize = dpScaled(if (expanded) 26f else 18f, k),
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
                    modifier = Modifier.align(Alignment.BottomEnd).padding(dpScaled(4f, k)),
                    size = dpScaled(if (expanded) 34f else 28f, k),
                    iconSize = dpScaled(if (expanded) 14f else 12f, k),
                )
            }
            entry.noteLine?.takeIf { it.isNotBlank() }?.let { line ->
                NoteLineBadge(line, Modifier.align(Alignment.TopStart).padding(dpScaled(4f, k)), scale = k)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = dpScaled(if (expanded) 2f else 3f, k),
                    end = dpScaled(2f, k),
                    top = dpScaled(if (expanded) 8f else 4f, k),
                ),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = entry.song.title,
                    style = TextStyle(
                        color = colors.photoInk,
                        fontSize = spScaled(if (expanded) 13f else 11f, k),
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = spScaled(if (expanded) 16f else 14f, k),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.meta.isNotBlank()) {
                    BasicText(
                        text = entry.meta,
                        style = TextStyle(
                            color = colors.photoInk.copy(alpha = 0.75f),
                            fontSize = spScaled(if (expanded) 11.5f else 10f, k),
                            fontWeight = FontWeight.Bold,
                            lineHeight = spScaled(if (expanded) 15f else 12f, k),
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
    val k = if (expanded) cardScaleFor(ScratchpadCardVariant.FILM, width)
    else minOf(width / 112f, height / 102f).coerceIn(0.55f, 1.2f)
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
                    .clip(RoundedCornerShape(dpScaled(14f, k)))
                    .border(
                        maxOf(0.5f, 1f * k).dp,
                        if (selected) colors.mark else colors.white.copy(alpha = 0.08f),
                        RoundedCornerShape(dpScaled(14f, k)),
                    )
            )
            .background(filmBg),
    ) {
        // 上下齿孔
        Canvas(Modifier.fillMaxSize()) {
            val holeColor = colors.filmHole
            val s = 28.dp.toPx() * k
            val holeWidth = 7.dp.toPx() * k
            val holeHeight = 5.dp.toPx() * k
            val inset = 5.dp.toPx() * k
            var x = 3.dp.toPx() * k
            while (x < size.width) {
                drawRoundRect(holeColor, Offset(x, inset), Size(holeWidth, holeHeight), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx() * k))
                drawRoundRect(holeColor, Offset(x, size.height - inset - holeHeight), Size(holeWidth, holeHeight), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx() * k))
                x += s
            }
        }
        // 封面
        Box(
            Modifier
                .padding(
                    start = dpScaled(4f, k),
                    end = dpScaled(4f, k),
                    top = dpScaled(if (expanded) 15f else 13f, k),
                    bottom = dpScaled(if (expanded) 26f else 23f, k),
                )
                .fillMaxSize(),
        ) {
            ScratchpadCover(
                track = entry.song,
                sizePx = 360,
                modifier = Modifier.fillMaxSize(),
                placeholderSize = dpScaled(24f, k),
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
                Box(Modifier.fillMaxSize().border(maxOf(1f, 3f * k).dp, colors.markDark))
            }
        }
        BasicText(
            text = entry.song.title,
            style = TextStyle(
                color = Color(0xFFF4F1EA),
                fontSize = spScaled(if (expanded) 15f else 13f, k),
                fontWeight = FontWeight.ExtraBold,
                lineHeight = spScaled(if (expanded) 19f else 17f, k),
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = dpScaled(if (expanded) 12f else 10f, k),
                    end = dpScaled(if (expanded) 12f else 10f, k),
                    bottom = dpScaled(if (expanded) 33f else 31f, k),
                ),
        )
        // 底部边缘信息
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(
                    start = dpScaled(if (expanded) 9f else 7f, k),
                    end = dpScaled(if (expanded) 9f else 7f, k),
                    bottom = dpScaled(12f, k),
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            BasicText(
                text = if (entry.isCurrent) "▶ $currentLabel" else "▸ ${entry.position ?: 1}",
                style = TextStyle(
                    color = if (entry.isCurrent) colors.markDark else colors.filmEdge,
                    fontFamily = FontFamily.Monospace,
                    fontSize = spScaled(if (expanded) 11f else 10f, k),
                    letterSpacing = 0.08.em,
                ),
                maxLines = 1,
            )
            BasicText(
                text = formatDurationMs(entry.song.durationMs),
                style = TextStyle(
                    color = if (entry.isCurrent) colors.markDark else colors.filmEdge,
                    fontFamily = FontFamily.Monospace,
                    fontSize = spScaled(if (expanded) 11f else 10f, k),
                    letterSpacing = 0.08.em,
                ),
                maxLines = 1,
            )
        }
        if ((hovered || expanded) && entry.noteLine.isNullOrBlank()) {
            CardPlayButton(
                expanded = expanded,
                onClick = onPlay,
                modifier = Modifier.align(Alignment.TopEnd).padding(dpScaled(6f, k)),
                size = dpScaled(if (expanded) 32f else 26f, k),
                iconSize = dpScaled(if (expanded) 14f else 11f, k),
            )
        }
        entry.noteLine?.takeIf { it.isNotBlank() }?.let { line ->
            NoteLineBadge(
                line,
                Modifier.align(Alignment.BottomStart).padding(start = dpScaled(8f, k), bottom = dpScaled(34f, k)),
                scale = k,
            )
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
    val k = if (expanded) cardScaleFor(ScratchpadCardVariant.CATALOG, width)
    else minOf(width / 132f, height / 102f).coerceIn(0.55f, 1.2f)
    val pad = (if (expanded) 10f else 8f) * k
    val coverSize = (if (expanded) 42f else 28f) * k
    val titleLeft = (if (expanded) 61f else 46f) * k
    val ruleTop = (if (expanded) 80f else 50f) * k
    val textWidth = (width - pad * 2f).coerceAtLeast(0f)
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (expanded) Modifier
                else Modifier
                    .shadow(dpScaled(10f, k), RoundedCornerShape(0.dp), clip = false)
                    .border(maxOf(0.5f, 1f * k).dp, if (selected) colors.mark else Color.Transparent)
            )
            .background(if (fresh) colors.fresh else if (hovered) colors.catalogHoverBg else colors.paper),
    ) {
        // 横格（总览小卡从 50 起，画布大卡从 112 起）
        Canvas(Modifier.fillMaxSize().padding(top = dpScaled(if (expanded) 112f else 50f, k))) {
            var y = 0f
            val step = 18.dp.toPx() * k
            while (y < size.height) {
                drawLine(Color(0xFF141414).copy(alpha = 0.09f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                y += step
            }
        }
        // 封面
        Box(
            Modifier
                .offset(x = pad.dp, y = pad.dp)
                .size(coverSize.dp)
                .background(colors.ink.copy(alpha = 0.08f)),
        ) {
            ScratchpadCover(entry.song, 120, Modifier.fillMaxSize(), placeholderSize = dpScaled(if (expanded) 18f else 14f, k))
            if (hovered || expanded) {
                CardPlayButton(
                    expanded = expanded,
                    onClick = onPlay,
                    modifier = Modifier.align(Alignment.BottomEnd),
                    size = dpScaled(24f, k),
                    iconSize = dpScaled(11f, k),
                )
            }
        }
        // 总览小卡（上游 CSS）不显示编号
        if (expanded) {
            entry.catalogNumber?.let { number ->
                BasicText(
                    text = number,
                    style = TextStyle(
                        color = Color(0xFF141414).copy(alpha = 0.55f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = spScaled(9.5f, k),
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.06.em,
                    ),
                    modifier = Modifier.offset(x = titleLeft.dp, y = dpScaled(12f, k)),
                    maxLines = 1,
                )
            }
        }
        BasicText(
            text = entry.song.title,
            style = TextStyle(
                color = textInk,
                fontSize = spScaled(if (expanded) 13.5f else 12f, k),
                fontWeight = FontWeight.Black,
                lineHeight = spScaled(if (expanded) 16f else 14f, k),
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .offset(x = titleLeft.dp, y = dpScaled(if (expanded) 25f else 10f, k))
                .width((width - titleLeft).coerceAtLeast(0f).dp)
                .padding(top = if (expanded && entry.catalogNumber == null) dpScaled(6f, k) else 0.dp),
        )
        BasicText(
            text = entry.meta,
            style = TextStyle(
                color = Color(0xFF141414).copy(alpha = 0.7f),
                fontSize = spScaled(if (expanded) 11f else 10f, k),
                fontWeight = FontWeight.SemiBold,
                lineHeight = spScaled(if (expanded) 14f else 12f, k),
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .offset(x = pad.dp, y = dpScaled(if (expanded) 60f else 40f, k))
                .width(textWidth.dp),
        )
        Box(
            Modifier
                .offset(x = 0.dp, y = ruleTop.dp)
                .width(width.dp)
                .height(maxOf(1f, 2f * k).dp)
                .background(colors.mark),
        )
        if (entry.tagLine.isNotBlank()) {
            BasicText(
                text = entry.tagLine,
                style = TextStyle(
                    color = textInk,
                    fontSize = spScaled(if (expanded) 10.5f else 9.5f, k),
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.08.em,
                    lineHeight = spScaled(if (expanded) 14f else 12f, k),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .offset(x = pad.dp, y = dpScaled(if (expanded) 88f else 58f, k))
                    .width(textWidth.dp),
            )
        }
        if (entry.quote.isNotBlank()) {
            BasicText(
                text = entry.quote,
                style = TextStyle(
                    color = Color(0xFF141414).copy(alpha = 0.82f),
                    fontSize = spScaled(if (expanded) 11.5f else 10f, k),
                    fontStyle = FontStyle.Italic,
                    lineHeight = spScaled(if (expanded) 18f else 13f, k),
                ),
                maxLines = if (expanded) 3 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .offset(x = pad.dp, y = dpScaled(if (expanded) 112f else 70f, k))
                    .width(textWidth.dp),
            )
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = dpScaled(10f, k), end = dpScaled(10f, k), bottom = dpScaled(9f, k)),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (entry.isCurrent) {
                Box(Modifier.background(colors.ink).padding(horizontal = dpScaled(5f, k), vertical = dpScaled(1f, k))) {
                    BasicText(
                        text = ScratchpadStrings.nowPlaying,
                        style = TextStyle(
                            color = colors.paper,
                            fontSize = spScaled(9.5f, k),
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.08.em,
                        ),
                        maxLines = 1,
                    )
                }
            } else {
                Spacer(Modifier.width(0.dp))
            }
            BasicText(
                text = entry.counts,
                style = TextStyle(color = textInk, fontSize = spScaled(10.5f, k), fontWeight = FontWeight.ExtraBold),
                maxLines = 1,
            )
        }
        if (entry.noteLine?.isNotBlank() == true) {
            NoteLineBadge(entry.noteLine, Modifier.align(Alignment.TopEnd).padding(dpScaled(4f, k)), scale = k)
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
    // 窄屏时菜单不超出画布，超出部分横向滑动看全
    val maxMenuWidth = (canvasWidth - 8f).coerceAtLeast(120f)
    val visibleWidth = menuWidthEstimate.coerceAtMost(maxMenuWidth)
    val clampedLeft = left.coerceIn(4f, (canvasWidth - visibleWidth).coerceAtLeast(4f))
    fun below(): Boolean = top - 14f - menuHeight < 0f
    val placeBelow = below()
    val y = if (placeBelow) bottom + 14f else top - 14f - menuHeight
    Box(
        Modifier
            .offset(x = clampedLeft.dp, y = y.dp)
            .widthIn(max = maxMenuWidth.dp)
            .then(
                if (expanded) Modifier
                    .background(colors.ink)
                    .shadow(18.dp, RoundedCornerShape(0.dp), clip = false)
                else Modifier
                    .shadow(12.dp, RoundedCornerShape(14.dp), clip = false)
                    .background(Color(0xFF1C1C1F), RoundedCornerShape(14.dp))
                    .border(1.dp, colors.white.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
            )
            .horizontalScroll(rememberScrollState())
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
