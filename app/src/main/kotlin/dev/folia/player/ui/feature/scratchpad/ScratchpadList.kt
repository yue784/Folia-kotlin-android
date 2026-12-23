package dev.folia.player.ui.feature.scratchpad

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import dev.folia.domain.model.Track

data class ScratchpadRowAction(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val active: Boolean = false,
    val title: String? = null,
)

data class ScratchpadRowData(
    val key: String,
    val song: Track,
    val title: String = song.title,
    val meta: String = "",
    val noteLine: String? = null,
    val fresh: Boolean = false,
    val current: Boolean = false,
    val position: Int? = null,
    val actions: List<ScratchpadRowAction> = emptyList(),
    val primary: () -> Unit = {},
)

@Composable
fun ScratchpadListGroupHeader(
    title: String,
    countLabel: String?,
    mark: ScratchpadShapeKind,
    modifier: Modifier = Modifier,
    top: Float? = null,
    isDay: Boolean = false,
    lead: String? = null,
    dayLabel: String? = null,
    dayCountLabel: String? = null,
    buttons: List<ScratchpadCanvasButton> = emptyList(),
    expanded: Boolean = false,
) {
    val colors = ScratchpadTheme.colors
    val height = if (isDay) 44f else 34f
    Box(
        modifier
            .fillMaxWidth()
            .then(if (top != null) Modifier.padding() else Modifier)
            .height(height.dp)
            .padding(horizontal = 8.dp),
    ) {
        Row(
            Modifier.fillMaxSize(),
            verticalAlignment = if (isDay) Alignment.Bottom else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isDay) 10.dp else 8.dp),
        ) {
            if (isDay) {
                ScratchpadShapeIcon(ScratchpadShapeKind.TRI, 11.dp, colors.markWall, Modifier.padding(bottom = 4.dp))
                BasicText(
                    text = lead ?: "00",
                    style = TextStyle(color = colors.text, fontFamily = FontFamily.SansSerif, fontSize = 24.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.04).sp, lineHeight = 22.sp),
                )
                Column(Modifier.padding(bottom = 4.dp)) {
                    BasicText(
                        text = dayLabel ?: title,
                        style = TextStyle(color = colors.text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.12.em, lineHeight = 15.sp),
                    )
                    if (dayCountLabel != null) {
                        BasicText(
                            text = dayCountLabel,
                            style = TextStyle(color = colors.textSoft, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, lineHeight = 17.sp),
                        )
                    }
                }
            } else {
                when (mark) {
                    ScratchpadShapeKind.CIRCLE -> Box(Modifier.size(8.dp).background(colors.mark, RoundedCornerShape(4.dp)))
                    else -> ScratchpadShapeIcon(mark, 10.dp, colors.mark)
                }
                BasicText(
                    text = title,
                    style = TextStyle(color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 20.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (countLabel != null) {
                    BasicText(
                        text = countLabel,
                        style = TextStyle(color = colors.textSoft, fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                    )
                }
            }
            if (buttons.isNotEmpty()) {
                Box(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    buttons.forEach { button ->
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .scratchClickable(enabled = button.enabled) { button.onClick() }
                                .alpha(if (button.enabled) 1f else 0.3f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(button.icon, contentDescription = button.label, tint = button.tint ?: colors.text, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ScratchpadListRow(
    row: ScratchpadRowData,
    modifier: Modifier = Modifier,
    height: Dp = 52.dp,
    photoCover: Boolean = false,
    photoTilt: Float = 0f,
    showMetaItalic: Boolean = false,
    filmTable: Boolean = false,
    edgeLabel: String? = null,
    edgeRight: String? = null,
    edgeAccent: Boolean = false,
    notePaper: Boolean = false,
    revealTap: Boolean = true,
) {
    val colors = ScratchpadTheme.colors
    val (source, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    val touch = LocalScratchpadTouch.current
    var revealed by remember { mutableStateOf(false) }
    val showActions = hovered || (revealTap && touch && revealed)
    val bg = if (row.current && filmTable) colors.white.copy(alpha = 0.05f) else if (hovered || showActions) colors.raise else Color.Transparent

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(bg)
            .then(
                if (notePaper) Modifier.background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Transparent,
                    )
                ) else Modifier
            )
            .then(
                if (notePaper) Modifier.padding() else Modifier
            )
            .hoverSource(source)
            .then(
                if (revealTap) Modifier.pointerInput(row.key) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var up = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                up = true
                                break
                            }
                        }
                        if (up && touch) revealed = !revealed
                    }
                } else Modifier
            ),
    ) {
        // 行内容
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = if (filmTable) 26.dp else 18.dp, end = if (filmTable) 16.dp else 8.dp, top = 0.dp, bottom = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (filmTable) 12.dp else if (photoCover) 12.dp else 14.dp),
        ) {
            if (photoCover) {
                Box(
                    Modifier
                        .size(width = 44.dp, height = 52.dp)
                        .graphicsLayer { rotationZ = if (hovered) 0f else photoTilt }
                        .background(colors.photoBg)
                        .padding(start = 3.dp, end = 3.dp, top = 3.dp, bottom = 11.dp),
                ) {
                    ScratchpadCover(
                        track = row.song,
                        sizePx = 120,
                        modifier = Modifier.fillMaxSize(),
                        sepia = true,
                        placeholderSize = 14.dp,
                    )
                }
            } else {
                Box(
                    Modifier
                        .size(40.dp)
                        .background(if (colors.isDark) colors.white.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)),
                ) {
                    ScratchpadCover(
                        track = row.song,
                        sizePx = 120,
                        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (hovered) 1.07f else 1f; scaleY = if (hovered) 1.07f else 1f },
                        placeholderSize = 14.dp,
                    )
                    if (row.current && filmTable) {
                        Box(Modifier.fillMaxSize().border(3.dp, colors.markDark))
                    }
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .scratchClickable(onClick = row.primary)
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BasicText(
                    text = row.title,
                    style = TextStyle(
                        color = if (row.current && filmTable) colors.text else colors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 18.sp,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.meta.isNotBlank()) {
                    BasicText(
                        text = row.meta,
                        style = TextStyle(
                            color = colors.textSoft,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            fontStyle = if (showMetaItalic) FontStyle.Italic else FontStyle.Normal,
                            lineHeight = 15.sp,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!row.noteLine.isNullOrBlank()) {
                    BasicText(
                        text = row.noteLine,
                        style = TextStyle(color = if (filmTable) colors.markDark else colors.markWall, fontSize = 11.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (filmTable && edgeLabel != null) {
                BasicText(
                    text = edgeLabel,
                    style = TextStyle(
                        color = if (edgeAccent) colors.markDark else colors.filmEdge,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 0.08.em,
                    ),
                    maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
        if (filmTable) {
            BasicText(
                text = row.song.title,
                style = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                modifier = Modifier.width(0.dp).height(0.dp),
            )
        }
        // 行尾按钮（悬停 / 触屏点开）
        if (row.actions.isNotEmpty() && showActions) {
            Row(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            1f to (if (filmTable) colors.film.copy(alpha = 0.96f) else colors.raise),
                        )
                    )
                    .padding(start = 28.dp, end = if (filmTable) 0.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                row.actions.forEach { action ->
                    Box(
                        Modifier
                            .size(30.dp)
                            .scratchClickable(enabled = action.enabled) { action.onClick() }
                            .alpha(if (action.enabled) 1f else 0.28f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            action.icon,
                            contentDescription = action.title ?: action.label,
                            tint = if (action.active) colors.markWall else colors.text,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 左缘 sec 分隔线（笔记列表的页边线）。 */
@Composable
fun NotesPaperBackground(content: @Composable () -> Unit) {
    val colors = ScratchpadTheme.colors
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .padding(start = 69.dp, top = 0.dp)
                .width(2.dp)
                .fillMaxHeight()
                .background(colors.markWall.copy(alpha = 0.35f)),
        )
        content()
    }
}

/** 播放队列面板底部的「已播放 N 首」折叠条。 */
@Composable
fun PlayedToggle(expanded: Boolean, count: Int, onClick: () -> Unit) {
    val colors = ScratchpadTheme.colors
    val (source, hoveredState) = rememberHoverState()
    val hovered = hoveredState.value
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 14.dp, bottom = 10.dp)
            .height(30.dp)
            .background(colors.rail)
            .scratchClickable(interaction = source, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ScratchpadShapeIcon(ScratchpadShapeKind.CHEV, 12.dp, colors.textSoft, Modifier.graphicsLayer { rotationZ = if (expanded) 90f else 0f })
        BasicText(
            text = if (expanded) ScratchpadStrings.playedShown(count) else ScratchpadStrings.playedHidden(count),
            style = TextStyle(color = if (hovered) colors.text else colors.textSoft, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold),
            maxLines = 1,
        )
    }
}

/** 队列胶片表格背景（齿孔边）。 */
@Composable
fun FilmTableBackground(modifier: Modifier = Modifier) {
    val colors = ScratchpadTheme.colors
    Canvas(modifier) {
        val hole = colors.filmHole
        val holeW = 6.dp.toPx()
        val holeH = 6.dp.toPx()
        val step = 26.dp.toPx()
        var y = 10.dp.toPx()
        while (y < size.height) {
            drawRoundRect(hole, Offset(4.dp.toPx(), y), Size(holeW, holeH), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
            drawRoundRect(hole, Offset(size.width - 4.dp.toPx() - holeW, y), Size(holeW, holeH), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
            y += step
        }
    }
}

@Composable
fun ScratchpadFooterRow(
    modifier: Modifier = Modifier,
    paddingBottom: Dp = 22.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = paddingBottom),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}
