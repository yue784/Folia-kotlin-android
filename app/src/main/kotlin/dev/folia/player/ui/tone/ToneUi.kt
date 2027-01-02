package dev.folia.player.ui.tone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.theme.FoliaTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt

/** 调音面板通用格式化、刻度映射与滑杆组件（全部基于 kit 与 FoliaTheme 语义色）。 */

internal fun formatDbText(db: Float): String = String.format(Locale.US, "%+.1f dB", db)

internal fun formatSignedDb(db: Float): String = when {
    db > 0.05f -> "+${db.roundToInt()}"
    db < -0.05f -> "−${(-db).roundToInt()}"
    else -> "0"
}

internal fun formatAmountText(amount: Float): String = "${(amount * 100f).roundToInt()}%"

internal fun formatHzText(hz: Float): String =
    if (hz >= 1000f) String.format(Locale.US, "%.1f kHz", hz / 1000f)
    else String.format(Locale.US, "%.0f Hz", hz)

internal fun formatBalanceText(value: Float): String = when {
    abs(value) < 0.005f -> "居中"
    value < 0f -> "左 ${(abs(value) * 100f).roundToInt()}%"
    else -> "右 ${(value * 100f).roundToInt()}%"
}

/** 频率对数刻度：20 Hz ~ 20 kHz ↔ 0..1 滑杆位置。 */
internal fun logFreqToFraction(hz: Float, min: Float, max: Float): Float =
    (ln(hz.coerceIn(min, max) / min) / ln(max / min)).coerceIn(0f, 1f)

internal fun logFractionToFreq(fraction: Float, min: Float, max: Float): Float =
    min * (max / min).pow(fraction.coerceIn(0f, 1f))

/**
 * 一条效果/母带滑杆（对照上游 AudioEffectGrid 的网格项）：
 * 名称 + 「噪声」标记 + 右侧等宽值读数一行，滑杆在下铺满。
 */
@Composable
internal fun ToneSliderRow(
    title: String,
    valueText: String,
    fraction: Float,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 会自行产生噪声的滑块（上游 addsNoise：比特降质、黑胶噪声）显示「噪声」标记。 */
    noisy: Boolean = false,
    /** 该滑块当前偏离中性——噪声标记转为强调色，提醒噪声正在进来。 */
    noisyActive: Boolean = false,
    onChange: (Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = colors.primary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (noisy) {
                NoiseTag(active = noisyActive)
                Spacer(Modifier.width(6.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = valueText,
                color = colors.textSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.height(4.dp))
        FoliaSlider(
            value = fraction.coerceIn(0f, 1f),
            onValueChange = onChange,
            valueRange = 0f..1f,
            steps = 99,
            enabled = enabled,
        )
    }
}

/** 「噪声」小标签（上游 equalizerEffectNoiseTag）：中性时淡底灰字，离开中性转强调色。 */
@Composable
private fun NoiseTag(active: Boolean) {
    val colors = FoliaTheme.colors
    val description = "这个滑块本身会产生噪声，音乐越安静越明显"
    Text(
        text = "噪声",
        color = if (active) colors.onAccent else colors.textSecondary,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (active) colors.accent else colors.fill2)
            .padding(horizontal = 5.dp)
            .semantics { contentDescription = description },
    )
}

/**
 * 竖直推子（对照上游 Fader）：按下滑块不跳值、跟手拖动；按下轨道直接跳到该位置；
 * 双击回到中性位（上游 Fader 的双击复位在触屏上的对应实现）。
 * 中间刻度对应中性值，填充从中点连到滑块，主题色全部取自 [FoliaTheme.colors]。
 */
@Composable
internal fun ToneFader(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    step: Float = 1f,
    height: Dp = 192.dp,
    onPreview: (Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    val density = LocalDensity.current
    val thumbRadius = 8.dp
    var held by remember { mutableStateOf(false) }
    var grabOffsetPx by remember { mutableFloatStateOf(0f) }
    var lastTapUptimeMs by remember { mutableLongStateOf(0L) }
    var lastTapY by remember { mutableFloatStateOf(0f) }
    val ratio by rememberUpdatedState(
        ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f),
    )
    val preview by rememberUpdatedState(onPreview)
    val radiusPx = with(density) { thumbRadius.toPx() }
    val trackColor = colors.track
    val fillColor = colors.accent
    val thumbColor = colors.raise
    val thumbBorder = colors.primary

    Canvas(
        modifier = modifier
            .height(height)
            .pointerInput(Unit) {
                val radius = with(density) { thumbRadius.toPx() }
                val grabSlop = with(density) { 8.dp.toPx() }
                val doubleTapSlop = with(density) { 24.dp.toPx() }
                val neutral = (
                    round(
                        (range.start + (range.endInclusive - range.start) / 2f) / step,
                    ) * step
                    ).coerceIn(range.start, range.endInclusive)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val h = size.height.toFloat()
                    val travel = (h - 2 * radius).coerceAtLeast(1f)
                    val centerY = radius + (1f - ratio) * travel
                    val offset = down.position.y - centerY
                    held = true
                    // 双击归零：两次快速且位置相近的按下，回到中性值（仍可继续拖动）。
                    val isDoubleTap = down.uptimeMillis - lastTapUptimeMs <=
                        viewConfiguration.doubleTapTimeoutMillis &&
                        abs(down.position.y - lastTapY) <= doubleTapSlop
                    lastTapUptimeMs = down.uptimeMillis
                    lastTapY = down.position.y
                    if (isDoubleTap) {
                        grabOffsetPx = offset
                        preview(neutral)
                    } else if (abs(offset) <= radius + grabSlop) {
                        grabOffsetPx = offset
                    } else {
                        grabOffsetPx = 0f
                        preview(faderValueAt(down.position.y, h, travel, radius, range, step))
                    }
                    var pointerId = down.id
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                        if (change == null || !change.pressed) {
                            pressed = false
                            break
                        }
                        change.consume()
                        preview(faderValueAt(change.position.y - grabOffsetPx, h, travel, radius, range, step))
                    }
                    held = false
                }
            },
    ) {
        val centerX = size.width * 0.5f
        val travel = (size.height - 2 * radiusPx).coerceAtLeast(1f)
        val thumbY = radiusPx + (1f - ratio) * travel
        val midY = radiusPx + travel * 0.5f

        // 轨道
        drawLine(
            color = trackColor,
            start = Offset(centerX, radiusPx),
            end = Offset(centerX, size.height - radiusPx),
            strokeWidth = 4.dp.toPx(),
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        // 从中点（0 dB）到滑块的高亮
        drawLine(
            color = fillColor,
            start = Offset(centerX, midY),
            end = Offset(centerX, thumbY),
            strokeWidth = 4.dp.toPx(),
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        // 滑块
        val r = if (held) radiusPx * 1.15f else radiusPx
        drawCircle(thumbBorder, r + 1.dp.toPx(), Offset(centerX, thumbY))
        drawCircle(thumbColor, r, Offset(centerX, thumbY))
    }
}

private fun faderValueAt(
    y: Float,
    height: Float,
    travel: Float,
    radiusPx: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
): Float {
    val fromTop = ((y - radiusPx) / travel).coerceIn(0f, 1f)
    val raw = range.endInclusive - fromTop * (range.endInclusive - range.start)
    val snapped = round(raw / step) * step
    return snapped.coerceIn(range.start, range.endInclusive)
}
