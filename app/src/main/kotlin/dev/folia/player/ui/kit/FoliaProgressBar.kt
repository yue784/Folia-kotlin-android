package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.util.formatClock
import kotlinx.coroutines.delay
import kotlin.math.abs

/** 轨道端点样式（对齐上游 `ProgressBar.tsx` 的 `edgeStyle`）。 */
enum class FoliaProgressEdge {
    /** 圆角胶囊端点（默认）。 */
    Rounded,

    /** 方角端点（上游 `edgeStyle="square"`，Lattice 控制条用）。 */
    Square,
}

/** 进度条档位（对齐上游 `ProgressBar.tsx` 的 `variant`）。 */
enum class FoliaProgressVariant {
    /** 胶囊展开档：6dp 轨道，左右时间（`showTimes=true` 时）。 */
    Default,

    /** 紧凑胶囊歌名下的细线（progress-bar v3）：3dp 轨道，无时间，整条都是拖动命中区。 */
    Line,
}

/**
 * 通用进度条（无业务语义）：可点可拖，回调只给 [0,1] 分数，时长换算由调用方负责。
 * 用 Box 布局表达，不用 Canvas 手绘。
 *
 * 拖动语义对齐上游 `ProgressBar.tsx`：
 * - 拖动中只更新本地预览（[onScrubFraction]），不 seek；
 * - 松手提交一次 [onSeekFraction]；
 * - 点按直接提交；
 * - 提交后 [SEEK_SETTLE_MS] 内（或播放位置追上之前）继续显示提交值，避免回弹。
 *
 * 轨道 / 填充配色用主题 `track` / `accent`，与胶囊主题色一致；上游的圆点默认 `opacity-0`，
 * 网格/面板场景需要时用 [showThumb] 打开。
 */
@Composable
fun FoliaProgressBar(
    progress: Float,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onScrubFraction: ((Float?) -> Unit)? = null,
    trackHeight: Dp = TRACK_HEIGHT,
    thumbDiameter: Dp = THUMB_DIAMETER,
    variant: FoliaProgressVariant = FoliaProgressVariant.Default,
    /** default 档在左右显示 `mm:ss` 时间（上游 `ProgressBar` 的 time / duration）。 */
    showTimes: Boolean = false,
    /** 显示时间时用到的播放位置与时长（毫秒）。 */
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    showThumb: Boolean = true,
    trackColor: Color? = null,
    fillColor: Color? = null,
    textColor: Color? = null,
    /** 轨道端点（默认圆角；[FoliaProgressEdge.Square] 为方角）。 */
    edgeStyle: FoliaProgressEdge = FoliaProgressEdge.Rounded,
    /** 覆盖拖动命中区高度（null = 默认 28 / Line 15）。 */
    hitHeightOverride: Dp? = null,
    /**
     * 命中区向上下溢出轨道、不占布局高度（对齐上游 `ProgressBar.tsx` 的绝对定位 input：
     * 轨道元素本身只有 2px 高，命中区悬在它上面）。Lattice 控制条用。
     */
    overhangHitArea: Boolean = false,
    /** 覆盖轨道不透明度（null = 沿用旧行为：可用 1、禁用 0.38）。 */
    trackOpacity: Float? = null,
    /** 覆盖填充不透明度（null = 沿用旧行为：可用 1、禁用 0.38）。 */
    fillOpacity: Float? = null,
    /**
     * 禁用时整体淡出的比例（null = 旧行为 0.38，只作用于填充/轨道自身）。
     * 非 null 时按 container opacity 计算：轨道与填充同时乘以该比例。
     */
    disabledOpacity: Float? = null,
    /** 副歌起点在 [0,1] 的位置（null = 不画标记）。 */
    chorusFraction: Float? = null,
) {
    val colors = FoliaTheme.colors
    val isLine = variant == FoliaProgressVariant.Line
    val resolvedTrackHeight = if (isLine) LINE_TRACK_HEIGHT else trackHeight
    val hitHeight = hitHeightOverride ?: if (isLine) LINE_HIT_HEIGHT else HIT_HEIGHT
    // 默认调用（三个透明度都不传）保持原语义：可用 1 / 禁用填充 0.38 且轨道保持 1；
    // 传了 disabledOpacity 的新调用（Lattice）按上游容器 opacity 走：轨道、填充一起乘。
    val legacyAlpha = if (enabled) 1f else 0.38f
    val resolvedTrackAlpha = if (trackOpacity == null) {
        legacyAlpha
    } else {
        trackOpacity * (if (enabled) 1f else (disabledOpacity ?: 1f))
    }
    val resolvedFillAlpha = (fillOpacity ?: 1f) * (if (enabled) 1f else (disabledOpacity ?: 0.38f))
    val trackShape = if (edgeStyle == FoliaProgressEdge.Square) RectangleShape else FoliaRadius.pill

    /** 手指按下期间的预览位置（null = 未在拖）。 */
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    /** 已提交、等待播放器回传真实位置的位置。 */
    var settleFraction by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(settleFraction) {
        if (settleFraction == null) return@LaunchedEffect
        delay(SEEK_SETTLE_MS)
        settleFraction = null
    }
    LaunchedEffect(progress, settleFraction) {
        val target = settleFraction ?: return@LaunchedEffect
        if (abs(progress - target) <= SETTLE_EPSILON) settleFraction = null
    }

    val displayed = (scrubFraction ?: settleFraction ?: progress).coerceIn(0f, 1f)
    val shownPosition = scrubFraction?.let { (it * durationMs).toLong() } ?: positionMs

    val hitInput = @Composable { boxModifier: Modifier ->
        Box(
            modifier = boxModifier
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val startFraction = (down.position.x / width).coerceIn(0f, 1f)
                        scrubFraction = startFraction
                        onScrubFraction?.invoke(startFraction)

                        val slop = viewConfiguration.touchSlop
                        var dragged = false
                        var lastFraction = startFraction

                        drag(down.id) { change ->
                            if (!dragged) {
                                if (abs(change.position.x - down.position.x) > slop ||
                                    abs(change.position.y - down.position.y) > slop
                                ) {
                                    dragged = true
                                }
                            }
                            lastFraction = (change.position.x / width).coerceIn(0f, 1f)
                            if (dragged) {
                                scrubFraction = lastFraction
                                onScrubFraction?.invoke(lastFraction)
                            }
                            change.consume()
                        }

                        val committed = lastFraction
                        scrubFraction = null
                        onScrubFraction?.invoke(null)
                        settleFraction = committed
                        onSeekFraction(committed)
                    }
                },
        )
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (showTimes && !isLine) {
            Text(
                text = formatClock(shownPosition),
                color = (textColor ?: colors.textSecondary).copy(alpha = 0.6f),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.width(TimeWidth),
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(if (overhangHitArea) resolvedTrackHeight else hitHeight),
            contentAlignment = Alignment.CenterStart,
        ) {
            // 轨道
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .height(resolvedTrackHeight)
                    .clip(trackShape)
                    .background((trackColor ?: colors.track).copy(alpha = resolvedTrackAlpha)),
            )
            // 填充（+ 可选圆点）
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth(displayed)
                    .height(if (overhangHitArea) resolvedTrackHeight else hitHeight),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth()
                        .height(resolvedTrackHeight)
                        .clip(trackShape)
                        .background((fillColor ?: colors.accent).copy(alpha = resolvedFillAlpha)),
                )
                if (showThumb) {
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .size(thumbDiameter)
                            .clip(CircleShape)
                            .background((fillColor ?: colors.accent).copy(alpha = resolvedFillAlpha)),
                    )
                }
            }
            if (chorusFraction != null && chorusFraction in 0f..1f) {
                androidx.compose.foundation.Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(if (overhangHitArea) resolvedTrackHeight else hitHeight),
                ) {
                    val cx = size.width * chorusFraction
                    val markerH = (if (isLine) 7.dp else 10.dp).toPx()
                    val markerW = 2.dp.toPx()
                    val cy = size.height / 2f
                    drawRoundRect(
                        color = (fillColor ?: colors.accent).copy(alpha = 0.5f),
                        topLeft = Offset(cx - markerW / 2f, cy - markerH / 2f),
                        size = Size(markerW, markerH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(markerW / 2f, markerW / 2f),
                    )
                }
            }
            // 命中层：常规模式铺满命中高；溢出模式只做 2px 视觉高，命中区用 requiredHeight 向上下悬出。
            if (overhangHitArea) {
                hitInput(
                    Modifier
                        .fillMaxWidth()
                        .requiredHeight(hitHeight),
                )
            } else {
                hitInput(Modifier.matchParentSize())
            }
        }
        if (showTimes && !isLine) {
            Text(
                text = formatClock(durationMs),
                color = (textColor ?: colors.textSecondary).copy(alpha = 0.6f),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.width(TimeWidth),
            )
        }
    }
}

private val TRACK_HEIGHT = 2.dp
private val HIT_HEIGHT = 28.dp
private val THUMB_DIAMETER = 8.dp
private val LINE_TRACK_HEIGHT = 3.dp
private val LINE_HIT_HEIGHT = 15.dp
private val TimeWidth = 32.dp

/** 松手后保持提交位置的最长时间。 */
private const val SEEK_SETTLE_MS = 1_200L
/** 回传位置与提交位置的容差（分数），小于即认为播放器已跟上。 */
private const val SETTLE_EPSILON = 0.005f
