package dev.folia.player.ui.tone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.tone.ToneConstants
import dev.folia.domain.tone.ToneLimits
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

private val BAND_COL_WIDTH = 52.dp
private val SCALE_WIDTH = 46.dp
private val READOUT_HEIGHT = 22.dp
private val FADER_HEIGHT = 192.dp
private val FREQ_HEIGHT = 22.dp
private val THUMB_RADIUS = 8.dp

private val BAND_LABELS = ToneConstants.EQ_FREQUENCIES_HZ.map { hz ->
    if (hz >= 1000.0) "${(hz / 1000.0).toInt()}k" else hz.toInt().toString()
}

/** 十段固定图形均衡器：与上游 major 的 EqualizerBandGrid 一致，推子即调音，无"加频段"。 */
@Composable
internal fun ToneEqFaders(
    gains: List<Float>,
    modifier: Modifier = Modifier,
    onBandGain: (Int, Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    val totalWidth = SCALE_WIDTH + BAND_COL_WIDTH * ToneLimits.EQ_BANDS + 24.dp
    val totalHeight = READOUT_HEIGHT + FADER_HEIGHT + FREQ_HEIGHT

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.xs, vertical = FoliaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "十段均衡",
                color = colors.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "±12 dB · 拖动推子",
                color = colors.textTertiary,
                fontSize = 11.sp,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(FoliaRadius.lg))
                .background(colors.card),
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(top = FoliaSpacing.sm, bottom = FoliaSpacing.sm),
                verticalAlignment = Alignment.Top,
            ) {
                // 左侧刻度
                Column(
                    modifier = Modifier
                        .width(SCALE_WIDTH)
                        .height(totalHeight),
                    horizontalAlignment = Alignment.End,
                ) {
                    Spacer(Modifier.height(READOUT_HEIGHT))
                    Column(
                        modifier = Modifier.height(FADER_HEIGHT),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                    ) {
                        Text("+12", color = colors.textTertiary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        Text("0", color = colors.textTertiary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        Text("−12", color = colors.textTertiary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                    Spacer(Modifier.height(FREQ_HEIGHT))
                }

                // 推子区（曲线作背景层，位于推子之后）
                Box(
                    modifier = Modifier
                        .width(BAND_COL_WIDTH * ToneLimits.EQ_BANDS)
                        .height(totalHeight),
                ) {
                    Canvas(Modifier.matchParentSize()) {
                        val top = READOUT_HEIGHT.toPx() + THUMB_RADIUS.toPx()
                        val travel = FADER_HEIGHT.toPx() - 2 * THUMB_RADIUS.toPx()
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
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                                ToneFader(
                                    value = gain,
                                    range = ToneLimits.BAND_GAIN_DB,
                                    step = 1f,
                                    height = FADER_HEIGHT,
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
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(totalHeight),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Text("Hz", color = colors.textTertiary, fontSize = 10.sp)
                }
            }
        }
    }
}
