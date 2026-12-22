package dev.folia.player.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.theme.FoliaTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 滑杆外观：Kit 是 16dp 白拇指；Compact 是墙面工具面板的 14dp 拇指（轨道同为 4dp）。 */
enum class FoliaSliderVariant { Kit, Compact }

/** 刻度（值 + 可选短名）。 */
data class FoliaSliderMark(val value: Float, val label: String? = null)

/**
 * 通用滑杆（对应 major `settings/kit/Slider.tsx`）。
 *
 * 轨道高 4、全圆角、已填 accent / 未填 track；拇指 16（Kit）或 14（Compact）白色；
 * 轨道区高 20（Kit）/ 22（Compact）；可选右侧数值（宽 52、13sp、tabular-nums）与刻度；
 * 拖动结束距刻度 ≤ 6px 吸附；支持键盘方向键 / Home / End / PageUp / PageDown；
 * 语义为 ProgressBarRangeInfo + setProgress，并带 `stateDescription`（当前值文本）。
 *
 * 保留旧调用签名（value/onValueChange/modifier/valueRange/steps/enabled/onValueChangeFinished），
 * 新增参数都有默认值。`steps` 含义不变：中间刻度数（总间隔 = steps+1）。
 */
@Composable
fun FoliaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    format: ((Float) -> String)? = null,
    showValue: Boolean = false,
    marks: List<FoliaSliderMark> = emptyList(),
    stacked: Boolean = false,
    variant: FoliaSliderVariant = FoliaSliderVariant.Kit,
) {
    val colors = FoliaTheme.colors
    val start = valueRange.start
    val end = valueRange.endInclusive
    val span = (end - start).let { if (it > 0f) it else 1f }
    val stepSize = if (steps > 0) span / (steps + 1) else 0f
    val shown = snapSliderValue(value, valueRange, stepSize)
    val formatter = format ?: { v ->
        if (v == v.toInt().toFloat()) v.toInt().toString() else "%.2f".format(Locale.US, v)
    }
    val valueText = formatter(shown)
    val showValueText = showValue || stacked
    val marked = marks.any { it.label != null }

    if (stacked) {
        Column(modifier = modifier.fillMaxWidth()) {
            if (showValueText) {
                Text(
                    text = valueText,
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.align(Alignment.End),
                )
                Spacer(Modifier.height(6.dp))
            }
            SliderTrack(
                value = shown,
                valueRange = valueRange,
                steps = steps,
                stepSize = stepSize,
                marks = marks,
                enabled = enabled,
                variant = variant,
                valueText = valueText,
                onValueChange = onValueChange,
                onChangeFinished = onValueChangeFinished,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        return
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = if (marked) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SliderTrack(
            value = shown,
            valueRange = valueRange,
            steps = steps,
            stepSize = stepSize,
            marks = marks,
            enabled = enabled,
            variant = variant,
            valueText = valueText,
            onValueChange = onValueChange,
            onChangeFinished = onValueChangeFinished,
            modifier = Modifier.weight(1f),
        )
        if (showValueText) {
            Text(
                text = valueText,
                color = colors.primary,
                fontSize = 13.sp,
                lineHeight = if (marked) 20.sp else 18.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.width(52.dp),
            )
        }
    }
}

@Composable
private fun SliderTrack(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    stepSize: Float,
    marks: List<FoliaSliderMark>,
    enabled: Boolean,
    variant: FoliaSliderVariant,
    valueText: String,
    onValueChange: (Float) -> Unit,
    onChangeFinished: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val compact = variant == FoliaSliderVariant.Compact
    val thumbSize = if (compact) 14.dp else 16.dp
    val areaHeight = if (compact) 22.dp else 20.dp
    val tickHeight = if (marks.isEmpty()) 0.dp else 4.dp
    val labelHeight = if (marks.any { it.label != null }) 16.dp else 0.dp
    val totalHeight = areaHeight + tickHeight + labelHeight
    val start = valueRange.start
    val end = valueRange.endInclusive
    val span = (end - start).let { if (it > 0f) it else 1f }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onChangeFinished)

    var local by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) {
        if (!dragging) local = value
    }
    val shown = snapSliderValue(local, valueRange, stepSize)
    val fraction = ((shown - start) / span).coerceIn(0f, 1f)

    val density = LocalDensity.current
    val thumbRadiusPx = with(density) { (thumbSize / 2).toPx() }
    val areaHeightPx = with(density) { areaHeight.toPx() }
    val labelHeightPx = with(density) { labelHeight.toPx() }
    val tickHeightPx = with(density) { tickHeight.toPx() }
    val reachPx = with(density) { 6.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(totalHeight)
            .focusable(enabled = enabled)
            .onKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = if (stepSize > 0f) stepSize else span / 20f
                val target = when (event.key) {
                    Key.DirectionLeft, Key.DirectionDown -> shown - step
                    Key.DirectionRight, Key.DirectionUp -> shown + step
                    Key.MoveHome -> start
                    Key.MoveEnd -> end
                    Key.PageDown -> shown - step * 5
                    Key.PageUp -> shown + step * 5
                    else -> return@onKeyEvent false
                }
                val next = snapSliderValue(target, valueRange, stepSize)
                if (next != shown) {
                    currentOnValueChange(next)
                    currentOnFinished?.invoke()
                }
                true
            }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(shown, valueRange, steps.coerceAtLeast(0))
                stateDescription = valueText
                if (enabled) {
                    setProgress { target ->
                        val next = snapSliderValue(target, valueRange, stepSize)
                        currentOnValueChange(next)
                        currentOnFinished?.invoke()
                        true
                    }
                }
            },
    ) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val travelPx = (widthPx - 2f * thumbRadiusPx).coerceAtLeast(1f)
        val thumbX = thumbRadiusPx + fraction * travelPx

        Canvas(Modifier.fillMaxWidth().height(totalHeight)) {
            val centerY = areaHeightPx / 2f
            val trackH = 4.dp.toPx()
            val trackRadius = CornerRadius(trackH / 2f, trackH / 2f)
            // 未填轨道
            drawRoundRect(
                color = colors.track,
                topLeft = Offset(0f, centerY - trackH / 2f),
                size = Size(widthPx, trackH),
                cornerRadius = trackRadius,
            )
            // 已填轨道（accent）
            if (fraction > 0f) {
                drawRoundRect(
                    color = colors.accent,
                    topLeft = Offset(0f, centerY - trackH / 2f),
                    size = Size(widthPx * fraction, trackH),
                    cornerRadius = trackRadius,
                )
            }
            // 刻度：轨道区下沿的 1×4 小竖线
            if (marks.isNotEmpty()) {
                val tickW = 1.dp.toPx()
                marks.forEach { mark ->
                    val mf = ((mark.value.coerceIn(start, end) - start) / span).coerceIn(0f, 1f)
                    val x = thumbRadiusPx + mf * travelPx
                    drawRoundRect(
                        color = colors.textTertiary,
                        topLeft = Offset(x - tickW / 2f, areaHeightPx),
                        size = Size(tickW, tickHeightPx),
                        cornerRadius = CornerRadius(tickW / 2f, tickW / 2f),
                    )
                }
            }
        }

        // 拖拽 / 点击：按下即定位，移动跟手，松手结束；落在刻度 6px 内吸附。
        val pointerModifier = Modifier.pointerInput(
            enabled,
            widthPx,
            travelPx,
            thumbRadiusPx,
            valueRange,
            stepSize,
            marks,
            reachPx,
        ) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                dragging = true
                fun valueAt(x: Float): Float {
                    val f = ((x - thumbRadiusPx) / travelPx).coerceIn(0f, 1f)
                    return snapSliderValue(start + f * span, valueRange, stepSize)
                }
                fun land(v: Float): Float {
                    if (marks.isEmpty()) return v
                    val nearest = marks.minByOrNull { abs(it.value - v) } ?: return v
                    val reach = span * reachPx / travelPx
                    return if (abs(nearest.value - v) <= reach) {
                        snapSliderValue(nearest.value, valueRange, stepSize)
                    } else {
                        v
                    }
                }
                var next = land(valueAt(down.position.x))
                local = next
                currentOnValueChange(next)
                down.consume()
                var pointer = down
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == pointer.id } ?: break
                    if (!change.pressed) break
                    next = land(valueAt(change.position.x))
                    local = next
                    currentOnValueChange(next)
                    change.consume()
                    pointer = change
                }
                dragging = false
                currentOnFinished?.invoke()
            }
        }
        Box(modifier = Modifier.matchParentSize().then(pointerModifier))

        // 拇指：白色圆点 + 轻投影，位置跟随 fraction；按下不放大（移动端以手感为主）。
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (thumbX - thumbRadiusPx).roundToInt(),
                        y = (areaHeightPx / 2f - thumbRadiusPx).roundToInt(),
                    )
                }
                .size(thumbSize)
                .shadow(
                    elevation = 3.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.35f),
                    spotColor = Color.Black.copy(alpha = 0.35f),
                )
                .clip(CircleShape)
                .background(Color.White),
        )

        // 刻度名：11/14，选中值主色、其余 t3；点击跳到该值（触屏可直接点字）。
        if (labelHeightPx > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(labelHeight)
                    .offset(y = areaHeight + tickHeight),
            ) {
                marks.forEach { mark ->
                    val text = mark.label ?: return@forEach
                    val mf = ((mark.value.coerceIn(start, end) - start) / span).coerceIn(0f, 1f)
                    val x = thumbRadiusPx + mf * travelPx
                    Text(
                        text = text,
                        color = if (abs(mark.value - shown) < 0.0001f) colors.primary else colors.textTertiary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .graphicsLayer { translationX = x - size.width / 2f }
                            .then(
                                if (enabled) {
                                    Modifier.foliaTap {
                                        val next = snapSliderValue(mark.value, valueRange, stepSize)
                                        local = next
                                        currentOnValueChange(next)
                                        currentOnFinished?.invoke()
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            }
        }

    }
}

/** `value` 夹进范围并按 step 对齐（step <= 0 时连续）。 */
private fun snapSliderValue(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
): Float {
    val start = range.start
    val end = range.endInclusive
    val clamped = value.coerceIn(start, end)
    if (step <= 0f) return clamped
    val intervals = ((end - start) / step).roundToInt().coerceAtLeast(1)
    val index = ((clamped - start) / step).roundToInt().coerceIn(0, intervals)
    return (start + index * step).coerceIn(start, end)
}
