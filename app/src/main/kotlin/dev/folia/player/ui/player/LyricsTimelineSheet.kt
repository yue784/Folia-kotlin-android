package dev.folia.player.ui.player

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.player.ui.kit.FoliaSheet
import dev.folia.player.ui.kit.FoliaSheetSize
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlin.math.abs

/**
 * 歌词时间轴弹层（对齐上游 `LyricsTimelineModal.tsx` 的手机布局）：
 *
 * - 左侧一条竖线 + 圆点，右侧圆角气泡（原词 + 翻译）：当前句气泡放大、不透明，圆点放大并带 accent 光晕；
 *   非当前句气泡缩到 0.85、透明度 0.7；点气泡或左侧圆点区域都跳到该句开头（`onSeek(line.startMs)`）；
 * - 当前句自动滚到视口中线，用户手动滑动时暂停跟随，松手 3 秒后恢复（上游 `userScrollTimeoutRef`）；
 * - 无歌词时居中显示「无歌词」（上游 `timeline.noLyrics`），标题「时间线」（`timeline.title`）。
 *
 * 弹窗底座走 [FoliaSheet]：`fill = true` 让列表自己滚动，标题与关闭钮固定；字体全部走
 * `FoliaType`、颜色全部走 `FoliaColors`、几何走 `FoliaSize` / `FoliaRadius` / `FoliaSpacing`，
 * 不在页面里自造字号与色值。
 */
@Composable
fun LyricsTimelineSheet(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val lines = lyrics?.lines.orEmpty()
    val listState = rememberLazyListState()
    val activeIndex by remember(lines) {
        derivedStateOf {
            if (lines.isEmpty()) -1 else findLineIndex(lines, clock.value)
        }
    }
    // 用户拖动列表时暂停自动居中；松手后 3 秒（上游 `userScrollTimeoutRef`）恢复。
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var pauseAutoScrollUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) {
        if (dragged) pauseAutoScrollUntil = SystemClock.uptimeMillis() + 3_000L
    }
    val density = LocalDensity.current
    // 当前句不在视口内时的估算行高：气泡一行 + 行间距（上游 `mb-20`）。
    val fallbackRowPx = with(density) { (FoliaSize.timelineRowGap + FoliaSpacing.xxl).roundToPx() }
    LaunchedEffect(activeIndex, lines) {
        if (activeIndex < 0 || activeIndex > lines.lastIndex) return@LaunchedEffect
        if (SystemClock.uptimeMillis() < pauseAutoScrollUntil) return@LaunchedEffect
        val info = listState.layoutInfo
        val viewport = info.viewportSize.height
        if (viewport <= 0) return@LaunchedEffect
        val visible = info.visibleItemsInfo.firstOrNull { it.index == activeIndex }
        val itemHeight = visible?.size ?: fallbackRowPx
        if (visible != null) {
            val viewportCenter = info.viewportStartOffset + viewport / 2f
            val itemCenter = visible.offset + visible.size / 2f
            val delta = itemCenter - viewportCenter
            if (abs(delta) > 8f) listState.animateScrollBy(delta)
        } else {
            listState.animateScrollToItem(activeIndex, scrollOffset = -(viewport / 2 - itemHeight / 2))
        }
    }

    FoliaSheet(
        open = true,
        onDismissRequest = onDismiss,
        title = "时间线",
        size = FoliaSheetSize.L,
        fill = true,
    ) {
        if (lines.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "无歌词",
                    color = colors.textSecondary,
                    fontSize = FoliaType.row,
                    lineHeight = FoliaType.rowLineHeight,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(vertical = FoliaSpacing.lg),
            ) {
                items(lines.size, key = { index -> "$index-${lines[index].startMs}" }) { index ->
                    val line = lines[index]
                    TimelineLineItem(
                        line = line,
                        active = index == activeIndex,
                        onClick = { onSeek(line.startMs) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineLineItem(
    line: ParsedLyricLine,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val bubbleShape = RoundedCornerShape(FoliaRadius.md)
    val bubbleScale by animateFloatAsState(
        targetValue = if (active) 1f else 0.85f,
        animationSpec = tween(FoliaMotion.unfoldMs),
        label = "timelineBubbleScale",
    )
    val bubbleAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0.7f,
        animationSpec = tween(FoliaMotion.unfoldMs),
        label = "timelineBubbleAlpha",
    )
    val dotScale by animateFloatAsState(
        targetValue = if (active) 1.5f else 1f,
        animationSpec = tween(FoliaMotion.unfoldMs),
        label = "timelineDotScale",
    )
    val dotColor by animateColorAsState(
        targetValue = if (active) colors.accent else colors.secondary,
        animationSpec = tween(FoliaMotion.unfoldMs),
        label = "timelineDotColor",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val x = (FoliaSize.timelineLineInset + FoliaSize.timelineLine / 2).toPx()
                drawLine(
                    color = colors.secondary.copy(alpha = 0.3f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = FoliaSize.timelineLine.toPx(),
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = FoliaSize.timelineRowGap)
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧竖线 / 圆点区域整块可点，方便手指按到 12dp 的小圆点。
            Box(
                modifier = Modifier
                    .width(FoliaSize.timelineGutter)
                    .fillMaxHeight()
                    .foliaTap(onClick = onClick),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .size(FoliaSize.timelineDot)
                        .graphicsLayer {
                            scaleX = dotScale
                            scaleY = dotScale
                        }
                        .then(
                            if (active) {
                                Modifier.shadow(
                                    elevation = FoliaSize.timelineGlow,
                                    shape = CircleShape,
                                    clip = false,
                                    ambientColor = colors.accent,
                                    spotColor = colors.accent,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        scaleX = bubbleScale
                        scaleY = bubbleScale
                        alpha = bubbleAlpha
                    }
                    .clip(bubbleShape)
                    .background(colors.fill)
                    .border(FoliaControl.hairline, colors.line, bubbleShape)
                    .foliaTap(onClick = onClick)
                    .padding(FoliaSpacing.lg),
            ) {
                Column {
                    Text(
                        text = line.text.trim().ifEmpty { "♪" },
                        color = colors.primary,
                        fontSize = if (active) FoliaType.body else FoliaType.rowEmphasis,
                        lineHeight = if (active) FoliaType.bodyLineHeight else FoliaType.rowLineHeight,
                        fontWeight = FontWeight.Medium,
                    )
                    val translation = line.translation?.trim().orEmpty()
                    if (translation.isNotEmpty() && translation != line.text.trim()) {
                        Text(
                            text = translation,
                            color = colors.textSecondary,
                            fontSize = if (active) FoliaType.rowEmphasis else FoliaType.hint,
                            lineHeight = if (active) FoliaType.rowLineHeight else FoliaType.hintLineHeight,
                            modifier = Modifier.padding(top = FoliaSpacing.xs),
                        )
                    }
                }
            }
        }
    }
}
