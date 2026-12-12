package dev.folia.player.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * 通用进度条（无业务语义）：2dp 轨道 + 强调色填充 + 4dp 圆点，可点可拖。
 * 用 Box 布局表达，不用 Canvas 手绘。回调只给 [0,1] 分数，时长换算由调用方负责。
 *
 * 拖动语义严格对齐 sonnet `ProgressBar.tsx`：
 * - **拖动过程中只更新本地预览**（[onScrubFraction]），不 seek —— 音频不会被手指拽着跑；
 * - **松手才提交一次** [onSeekFraction]（`handleSeekEnd`）；
 * - 点按直接提交（等价 range input 的 `pointerdown → input`）；
 * - 提交后 [SEEK_SETTLE_MS] 内（或播放位置追上之前）继续显示提交值，避免「先弹回旧位置再跳过去」。
 */
@Composable
fun FoliaProgressBar(
    progress: Float,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onScrubFraction: ((Float?) -> Unit)? = null,
    /** 轨道粗细。默认 2dp（sonnet `ProgressBar` 的 line 档）；胶囊展开/收起档用 6dp。 */
    trackHeight: Dp = TRACK_HEIGHT,
    /** 圆点直径。默认 8dp；胶囊档用 12dp（sonnet `w-3 h-3`）。 */
    thumbDiameter: Dp = THUMB_DIAMETER,
) {
    val colors = FoliaTheme.colors
    val alpha = if (enabled) 1f else 0.38f

    /** 手指按下期间的预览位置（null = 未在拖）。 */
    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    /** 已提交、等待播放器回传真实位置的位置。 */
    var settleFraction by remember { mutableStateOf<Float?>(null) }

    // 落点宽限期到点自动清除；若播放位置先追上来，下面的 effect 会提前清。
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

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(HIT_HEIGHT)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val startFraction = (down.position.x / width).coerceIn(0f, 1f)
                    // 按下即进入预览（视觉跟手），但不改音频。
                    scrubFraction = startFraction
                    onScrubFraction?.invoke(startFraction)

                    val slop = viewConfiguration.touchSlop
                    var dragged = false
                    var lastFraction = startFraction

                    // 超过 touch slop 才算拖动；松手时若没拖动按点按处理。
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
                    // 点按与拖动都只在「结束」这一刻提交一次。
                    settleFraction = committed
                    onSeekFraction(committed)
                }
            },
    ) {
        // 轨道
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .height(trackHeight)
                .clip(FoliaRadius.pill)
                .background(colors.track.copy(alpha = alpha)),
        )
        // 填充 + 圆点：圆点对齐填充右端（即 progress 位置）
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(displayed)
                .height(HIT_HEIGHT),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(FoliaRadius.pill)
                    .background(colors.accent.copy(alpha = alpha)),
            )
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .size(thumbDiameter)
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = alpha)),
            )
        }
    }
}

private val TRACK_HEIGHT = 2.dp
private val HIT_HEIGHT = 28.dp
private val THUMB_DIAMETER = 8.dp

/** 松手后保持提交位置的最长时间（对齐 sonnet `SEEK_SETTLE_MS`）。 */
private const val SEEK_SETTLE_MS = 1_200L
/** 回传位置与提交位置的容差（分数），小于即认为播放器已跟上。 */
private const val SETTLE_EPSILON = 0.005f
