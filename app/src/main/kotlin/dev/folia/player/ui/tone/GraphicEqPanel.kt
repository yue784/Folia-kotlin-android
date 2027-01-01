package dev.folia.player.ui.tone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.GraphicEq
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 十段图形均衡：10 根竖向推子，31 Hz – 16 kHz，±12 dB。
 *
 * 为什么自己画推子而不用 `Slider().rotate(-90f)`：旋转后的 Slider 命中区域会跟着转，
 * 手指落在推子旁边时按不到；而且 Material 的横向 Slider 有 48dp 的最小高度，
 * 十根并排会互相挤压。这里的画法与手势都在同一个 Box 里，触摸区域就是看到的那一条。
 *
 * 交互约定（与桌面端一致）：
 *  - 拖动改增益，步进 0.5 dB（读数是给人看的，0.1 dB 的抖动只会让数字乱跳）；
 *  - 双击一根推子把它归 0；
 *  - 顶部「平直」清掉这 10 段（修复页的截止段不受影响）。
 */
@Composable
internal fun GraphicEqPanel(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gains = GraphicEq.gains(prescription)
    val flat = GraphicEq.isFlat(prescription)
    val colors = FoliaTheme.colors

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "十段均衡",
                    fontSize = FoliaType.groupTitle,
                    lineHeight = FoliaType.groupTitleLineHeight,
                    color = colors.textSecondary,
                )
                Text(
                    text = "31 Hz – 16 kHz，每段 ±12 dB。推子就是引擎里的 10 段 PEAK，" +
                        "「参数」页看到的是同一份数据；双击一根推子将它归零。",
                    fontSize = FoliaType.hint,
                    lineHeight = FoliaType.hintLineHeight,
                    color = colors.textTertiary,
                )
            }
            FoliaButton(
                text = "平直",
                onClick = { onEdit(ToneEdit.FlattenGraphicEq) },
                enabled = !flat,
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            GraphicEq.BANDS_HZ.forEachIndexed { index, _ ->
                val gain = gains.getOrElse(index) { 0f }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = formatSignedDb(gain),
                        fontSize = FoliaType.tag,
                        lineHeight = FoliaType.tagLineHeight,
                        color = if (abs(gain) < 0.05f) colors.textSecondary else colors.primary,
                    )
                    VerticalFader(
                        gainDb = gain,
                        onGain = { onEdit(ToneEdit.SetGraphicGain(index, it)) },
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                    Text(
                        text = GraphicEq.LABELS[index],
                        fontSize = FoliaType.tag,
                        lineHeight = FoliaType.tagLineHeight,
                        color = colors.textSecondary,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "±12 dB 与 sonnet 的十段推子一致；超过这个范围请用「参数」页逐段调（引擎支持到 ±24 dB）。",
            fontSize = FoliaType.tag,
            lineHeight = FoliaType.tagLineHeight,
            color = colors.textSecondary,
        )
    }
}

/** 一根竖向推子。高度固定、宽度由父级均分决定，触摸区域就是整条。 */
@Composable
private fun VerticalFader(
    gainDb: Float,
    onGain: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val folia = FoliaTheme.colors
    val trackColor = folia.track
    val accent = folia.accent
    val thumbFill = folia.raise
    // 手势期间用最新值计算，避免每帧因为重组而重启手势检测。
    val currentGain by rememberUpdatedState(gainDb)
    val emit by rememberUpdatedState(onGain)

    Box(
        modifier = modifier
            .width(26.dp)
            .height(178.dp)
            .pointerInput(Unit) {
                fun gainAt(y: Float): Float {
                    val usable = size.height.toFloat()
                    if (usable <= 0f) return currentGain
                    val fraction = (1f - (y / usable)).coerceIn(0f, 1f)
                    val raw = GraphicEq.MIN_GAIN_DB + fraction * (GraphicEq.MAX_GAIN_DB - GraphicEq.MIN_GAIN_DB)
                    // 0.5 dB 一档：读数是给人看的，0.1 dB 只会让数字乱跳。
                    return (raw * 2f).roundToInt() / 2f
                }
                detectDragGestures(
                    onDragStart = { offset -> emit(gainAt(offset.y)) },
                ) { change, _ ->
                    change.consume()
                    emit(gainAt(change.position.y))
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        // 轻点把推子放到手指处：比"只能拖"更符合推子的手感。
                        val fraction = (1f - (offset.y / size.height.toFloat())).coerceIn(0f, 1f)
                        val raw = GraphicEq.MIN_GAIN_DB +
                            fraction * (GraphicEq.MAX_GAIN_DB - GraphicEq.MIN_GAIN_DB)
                        emit((raw * 2f).roundToInt() / 2f)
                    },
                    onDoubleTap = { emit(0f) },
                )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val inset = 9.dp.toPx()
            val top = inset
            val bottom = size.height - inset
            val span = bottom - top

            val fraction = ((gainDb - GraphicEq.MIN_GAIN_DB) /
                (GraphicEq.MAX_GAIN_DB - GraphicEq.MIN_GAIN_DB)).coerceIn(0f, 1f)
            val thumbY = bottom - span * fraction
            val zeroY = bottom - span * ((0f - GraphicEq.MIN_GAIN_DB) /
                (GraphicEq.MAX_GAIN_DB - GraphicEq.MIN_GAIN_DB))

            // 轨道
            drawLine(
                color = trackColor,
                start = Offset(centerX, top),
                end = Offset(centerX, bottom),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            // 0 dB 刻度：十根推子对齐在同一条线上，才看得出谁在抬谁在砍。
            drawLine(
                color = trackColor,
                start = Offset(centerX - 7.dp.toPx(), zeroY),
                end = Offset(centerX + 7.dp.toPx(), zeroY),
                strokeWidth = 1.dp.toPx(),
            )
            // 从中线到推子的填充
            drawLine(
                color = accent,
                start = Offset(centerX, zeroY),
                end = Offset(centerX, thumbY),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            // 推子
            drawCircle(color = thumbFill, radius = 7.dp.toPx(), center = Offset(centerX, thumbY))
            drawCircle(
                color = accent,
                radius = 7.dp.toPx(),
                center = Offset(centerX, thumbY),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()),
            )
        }
    }
}

/** `+3.0` / `−4.5` / `0`：推子上方那一行，不写单位，省出宽度给十根并排。 */
private fun formatSignedDb(db: Float): String {
    if (abs(db) < 0.05f) return "0"
    val rounded = (db * 2f).roundToInt() / 2f
    val text = String.format(java.util.Locale.US, "%.1f", abs(rounded))
    return if (rounded > 0) "+$text" else "−$text"
}
