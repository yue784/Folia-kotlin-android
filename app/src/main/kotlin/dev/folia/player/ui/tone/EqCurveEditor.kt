package dev.folia.player.ui.tone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FilterType
import dev.folia.domain.model.PeqBand
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.tone.EqResponse
import dev.folia.domain.tone.ToneLimits
import kotlin.math.hypot
import kotlin.math.ln

/**
 * 图形 EQ 编辑器：无状态组件，只把 [prescription] 画成曲线并把拖拽转成 [onEdit]。
 *
 * 横轴 20Hz–20kHz 对数刻度，纵轴 ±24dB。曲线来自 [EqResponse]（与引擎 biquad 同公式），
 * 因此屏幕上的形状就是实际听感。拖动 PEQ 节点会发一条原子的 [ToneEdit.MoveBand]。
 *
 * "当前选中哪个节点"是交互瞬态状态（remember 持有），不写进配方——配方只描述声音，
 * 不描述界面正选中谁，这是无状态面板与有状态会话的分界。
 */
@Composable
internal fun EqCurveEditor(
    prescription: Prescription,
    onEdit: (ToneEdit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val curve = remember(prescription) {
        val freqs = EqResponse.logFrequencies(160)
        val dbs = EqResponse.sample(prescription, freqs)
        freqs.zip(dbs)
    }

    var selected by remember { mutableIntStateOf(-1) }
    // 拖拽手势期间不重启检测器：用 rememberUpdatedState 捕获最新配方/回调，
    // pointerInput 的 key 固定为 Unit，否则每次 MoveBand 都会打断拖拽。
    val current by rememberUpdatedState(prescription)
    val currentEdit by rememberUpdatedState(onEdit)
    val textMeasurer = rememberTextMeasurer()

    // 所有 Color / TextStyle 在 Composable 上下文算好，DrawScope 扩展函数保持纯绘制。
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    val zeroLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val curveColor = MaterialTheme.colorScheme.primary
    val nodeColor = MaterialTheme.colorScheme.primaryContainer
    val nodeBorder = MaterialTheme.colorScheme.primary
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        selected = findNearestNode(offset, size, current, 40.dp.toPx())
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val index = selected
                        if (index in current.peq.indices) {
                            val (hz, db) = pixelToData(change.position, size)
                            currentEdit(ToneEdit.MoveBand(index, hz, db))
                        }
                    },
                    onDragEnd = { selected = -1 },
                    onDragCancel = { selected = -1 },
                )
            },
    ) {
        drawGrid(gridColor, zeroLineColor, textMeasurer, labelStyle)
        drawCurve(curve, curveColor)
        drawNodes(current, selected, nodeColor, nodeBorder)

        if (current.passthrough) {
            // 直通时曲线是 0dB 平线，给个提示避免用户以为"画错了"。
            drawText(
                textMeasurer = textMeasurer,
                text = "直通中 · 拖动节点或调下方参数会自动开始处理",
                topLeft = Offset(12.dp.toPx(), 12.dp.toPx()),
                style = labelStyle,
            )
        }
    }
}

private val FREQ_MIN = ToneLimits.BAND_FREQ_HZ.start.toDouble()
private val FREQ_MAX = ToneLimits.BAND_FREQ_HZ.endInclusive.toDouble()
private val FREQ_LOG_RATIO = ln(FREQ_MAX / FREQ_MIN)
private val DB_MIN = ToneLimits.BAND_GAIN_DB.start.toDouble()
private val DB_MAX = ToneLimits.BAND_GAIN_DB.endInclusive.toDouble()
private val DB_SPAN = DB_MAX - DB_MIN

private fun freqToX(hz: Double, width: Float): Float =
    (ln(hz.coerceIn(FREQ_MIN, FREQ_MAX) / FREQ_MIN) / FREQ_LOG_RATIO * width).toFloat()

private fun dbToY(db: Double, height: Float): Float =
    ((1.0 - (db.coerceIn(DB_MIN, DB_MAX) - DB_MIN) / DB_SPAN) * height).toFloat()

private fun pixelToData(offset: Offset, size: IntSize): Pair<Float, Float> {
    val t = (offset.x / size.width).coerceIn(0f, 1f)
    val hz = (FREQ_MIN * Math.exp(FREQ_LOG_RATIO * t)).toFloat()
    val d = (1.0 - offset.y / size.height).coerceIn(0.0, 1.0)
    val db = (DB_MIN + DB_SPAN * d).toFloat()
    return hz to db
}

private fun findNearestNode(
    offset: Offset,
    size: IntSize,
    p: Prescription,
    hitRadiusPx: Float,
): Int {
    var best = -1
    var bestDist = Float.MAX_VALUE
    p.peq.forEachIndexed { index, band ->
        if (!band.enabled || !band.hasGain()) return@forEachIndexed
        val x = freqToX(band.freqHz.toDouble(), size.width.toFloat())
        val y = dbToY(band.gainDb.toDouble(), size.height.toFloat())
        val dist = hypot(offset.x - x, offset.y - y)
        if (dist < bestDist && dist <= hitRadiusPx) {
            bestDist = dist
            best = index
        }
    }
    return best
}

/**
 * 只有峰值/搁架段有"增益"这个自由度。高通/低通（修复页的两只截止滤波器）
 * 的 gain 在引擎里被忽略，曲线上的节点若还画出来，拖动就是在改一个没人读的值。
 */
private fun PeqBand.hasGain(): Boolean = when (type) {
    FilterType.PEAK, FilterType.LOW_SHELF, FilterType.HIGH_SHELF -> true
    FilterType.LOW_PASS, FilterType.HIGH_PASS -> false
}

private val GRID_FREQS = listOf(20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0)
private val GRID_DBS = listOf(-24.0, -12.0, 0.0, 12.0, 24.0)

private fun DrawScope.drawGrid(
    gridColor: Color,
    zeroLineColor: Color,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
) {
    GRID_FREQS.forEach { hz ->
        val x = freqToX(hz, size.width)
        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        val text = if (hz >= 1000.0) "${(hz / 1000).toInt()}k" else hz.toInt().toString()
        drawText(
            textMeasurer = textMeasurer,
            text = text,
            topLeft = Offset(x - 8.dp.toPx(), size.height - 16.dp.toPx()),
            style = labelStyle,
        )
    }
    GRID_DBS.forEach { db ->
        val y = dbToY(db, size.height)
        val color = if (db == 0.0) zeroLineColor else gridColor
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = if (db == 0.0) 1.5f else 1f)
    }
}

private fun DrawScope.drawCurve(
    curve: List<Pair<Double, Double>>,
    curveColor: Color,
) {
    if (curve.size < 2) return
    val path = Path().apply {
        curve.forEachIndexed { index, (hz, db) ->
            val x = freqToX(hz, size.width)
            val y = dbToY(db, size.height)
            if (index == 0) moveTo(x, y) else lineTo(x, y)
        }
    }
    drawPath(path, curveColor, style = Stroke(width = 2.5.dp.toPx()))
}

private fun DrawScope.drawNodes(
    p: Prescription,
    selected: Int,
    nodeColor: Color,
    nodeBorder: Color,
) {
    p.peq.forEachIndexed { index, band ->
        if (!band.enabled || !band.hasGain()) return@forEachIndexed
        val x = freqToX(band.freqHz.toDouble(), size.width)
        val y = dbToY(band.gainDb.toDouble(), size.height)
        val radius = if (index == selected) 10.dp.toPx() else 7.dp.toPx()
        drawCircle(nodeBorder, radius + 1.dp.toPx(), Offset(x, y))
        drawCircle(nodeColor, radius, Offset(x, y))
    }
}
