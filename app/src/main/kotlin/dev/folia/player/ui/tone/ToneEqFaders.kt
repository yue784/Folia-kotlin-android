package dev.folia.player.ui.tone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.tone.ToneConstants
import dev.folia.domain.tone.ToneLimits
import dev.folia.player.ui.theme.FoliaTheme

private val BAND_COL_WIDTH = 52.dp
private val SCALE_WIDTH = 44.dp
private val READOUT_HEIGHT = 22.dp
private val FADER_MIN_HEIGHT = 192.dp
/** 推子行程上限：撑满后继续拉长会让推子显得又细又长、滑块移动过于灵敏，观感失衡。 */
private val FADER_MAX_HEIGHT = 320.dp
private val FREQ_HEIGHT = 22.dp
private val THUMB_RADIUS = 8.dp

private val BAND_LABELS = ToneConstants.EQ_FREQUENCIES_HZ.map { hz ->
    if (hz >= 1000.0) "${(hz / 1000.0).toInt()}k" else hz.toInt().toString()
}

/**
 * 十段固定图形均衡器（对照上游 EqualizerBandGrid）：推子即调音，无"加频段"。
 *
 * 左侧刻度 +10 列推子 + 右端 Hz，曲线穿过滑块；列宽固定、整体横向滚动，
 * 窄屏与横屏也能看到全部十段（上游 grid min-w-[360px] 横滚的同义实现）。
 * [modifier] 传 `fillMaxSize` 时推子尽量长（上游 grow），但有 320dp 行程上限并在
 * 剩余空间内垂直居中，避免高窗里推子拉得过长、比例失衡。
 */
@Composable
internal fun ToneEqFaders(
    gains: List<Float>,
    modifier: Modifier = Modifier,
    onBandGain: (Int, Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    val minTotalHeight = READOUT_HEIGHT + FADER_MIN_HEIGHT + FREQ_HEIGHT

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        // 有界高度（卡片撑满剩余空间）时推子加长到上限为止；滚动容器里高度无界，用最小高度。
        val faderHeight: Dp = if (maxHeight.value.isFinite() && maxHeight > minTotalHeight) {
            (maxHeight - READOUT_HEIGHT - FREQ_HEIGHT).coerceAtMost(FADER_MAX_HEIGHT)
        } else {
            FADER_MIN_HEIGHT
        }
        val totalHeight = READOUT_HEIGHT + faderHeight + FREQ_HEIGHT

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(top = 14.dp, bottom = 12.dp)
                .height(totalHeight),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // 左侧刻度：+12 dB / 0 / −12 dB，对齐推子行程区（上游 marginBlock = 文本行高）
            Column(
                modifier = Modifier
                    .width(SCALE_WIDTH)
                    .height(totalHeight)
                    .padding(vertical = READOUT_HEIGHT),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text("+12 dB", color = colors.textTertiary, fontSize = 11.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace)
                Text("0", color = colors.textTertiary, fontSize = 11.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace)
                Text("−12 dB", color = colors.textTertiary, fontSize = 11.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace)
            }

            // 推子区（曲线作背景层，位于推子之后）
            Box(
                modifier = Modifier
                    .width(BAND_COL_WIDTH * ToneLimits.EQ_BANDS)
                    .height(totalHeight),
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val top = READOUT_HEIGHT.toPx() + THUMB_RADIUS.toPx()
                    val travel = faderHeight.toPx() - 2 * THUMB_RADIUS.toPx()
                    val midY = top + travel * 0.5f
                    val colW = BAND_COL_WIDTH.toPx()
                    drawLine(
                        color = colors.line2,
                        start = Offset(0f, midY),
                        end = Offset(colW * ToneLimits.EQ_BANDS, midY),
                        strokeWidth = 1f,
                    )
                    val points = gains.take(ToneLimits.EQ_BANDS).mapIndexed { index, gain ->
                        val x = (index + 0.5f) * colW
                        val y = top + (1f - (gain + 12f) / 24f) * travel
                        Offset(x, y)
                    }
                    if (points.size >= 2) {
                        val path = Path().apply {
                            moveTo(points.first().x, points.first().y)
                            for (i in 1 until points.size) {
                                val prev = points[i - 1]
                                val cur = points[i]
                                val mid = (prev.x + cur.x) * 0.5f
                                cubicTo(mid, prev.y, mid, cur.y, cur.x, cur.y)
                            }
                        }
                        drawPath(path, colors.accent.copy(alpha = 0.55f), style = Stroke(width = 1.5.dp.toPx()))
                    }
                }
                Row(Modifier.matchParentSize()) {
                    repeat(ToneLimits.EQ_BANDS) { index ->
                        val gain = gains.getOrNull(index) ?: 0f
                        Column(
                            modifier = Modifier.width(BAND_COL_WIDTH),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier.height(READOUT_HEIGHT),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = formatSignedDb(gain),
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            ToneFader(
                                value = gain,
                                range = ToneLimits.BAND_GAIN_DB,
                                step = 1f,
                                height = faderHeight,
                                modifier = Modifier.width(40.dp),
                            ) { next -> onBandGain(index, next) }
                            Box(
                                modifier = Modifier.height(FREQ_HEIGHT),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = BAND_LABELS[index],
                                    color = colors.textTertiary,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                    }
                }
            }

            // 右端 Hz 标签：贴卡片底部（上游 self-end）
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(totalHeight),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(
                    "Hz",
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
    }
}
