package dev.folia.player.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.RealtimeFrame
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.sin

/**
 * 底部律动条：把 [RealtimeFrame] 画成一条随音乐跳动的频谱。
 *
 * ## 三种亮度来源各管一层
 *
 *  - **高度** = 频段能量（12 段对数频段，按柱子在条上的位置插值）。这是「有没有声音」。
 *  - **透明度/光晕** = 拍包络（[RealtimeFrame.beatEnvelope]），连续值。
 *    以前只看 `onBeat` 的布尔值，40 ms 一帧只能闪一下，看起来像随机闪；
 *    现在按相位衰减，是一条真正的「呼吸」曲线。
 *  - **整体明暗** = 段落亮度（[RealtimeFrame.sectionLevel]）。前奏压暗、副歌提亮，
 *    时间常数 0.6 s，不会在段落边界处突跳。
 *
 * 没有频段数组时（预览替身 / 旧数据）退回三频段插值；没有段落数据时亮度不调制。
 */
@Composable
fun BeatVisualizer(
    frame: RealtimeFrame,
    color: Color,
    modifier: Modifier = Modifier,
) {
    // 只有三频段兜底路径才需要插值动画：频段数组在总线里已经做过攻击/释放平滑。
    val bass by animateFloatAsState(frame.bass, tween(80), label = "bass")
    val mid by animateFloatAsState(frame.mid, tween(80), label = "mid")
    val treble by animateFloatAsState(frame.treble, tween(80), label = "treble")

    val bands = frame.bands
    val hasBands = bands.size >= 2

    // 拍包络已经在总线里成形（相位 → (1-phase)^1.8），这里只加权：重拍更亮。
    val envelope = frame.beatEnvelope.coerceIn(0f, 1f)
    val accent = if (frame.onDownbeat) 1.25f else 1f
    val glow = (envelope * accent).coerceIn(0f, 1f)

    // 段落亮度：0.5 的段落 → 0.9 倍亮度，1.0 的副歌 → 1.1 倍；没有数据时不调制。
    val section = frame.sectionLevel
    val sectionGain = if (section >= 0f) (0.78f + 0.34f * section.coerceIn(0f, 1f)) else 1f

    Canvas(
        modifier
            .fillMaxWidth()
            .height(BAR_HEIGHT),
    ) {
        val barCount = BAR_COUNT
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(1f)
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
        val brush = Brush.verticalGradient(
            colors = listOf(
                color.copy(alpha = 0.20f),
                color.copy(alpha = 0.85f),
            ),
        )

        for (i in 0 until barCount) {
            val t = i / (barCount - 1f)
            val level = if (hasBands) bandAt(bands, t) else lerpBands(bass, mid, treble, t)
            // 固定包络：中间高两头低，让 12 段插值出来的条子仍像一整条频谱。
            val envelopeShape = 0.38f + 0.62f * sin(Math.PI * t).toFloat()
            // 每根柱子的微小个体差，避免整条完全同步地上下。
            val jitter = 0.88f + 0.12f * sin(i * 1.7f)
            val h = (size.height * level * envelopeShape * jitter * sectionGain)
                .coerceIn(2.dp.toPx(), size.height)
            val x = i * (barWidth + gap)
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = radius,
                alpha = (0.42f + 0.58f * glow).coerceIn(0f, 1f),
            )
        }
    }
}

/** 在 12 段对数频段上按位置取能量；段与段之间线性插值，避免 12 根柱子的台阶感。 */
private fun bandAt(bands: List<Float>, t: Float): Float {
    val x = (t.coerceIn(0f, 1f) * (bands.size - 1)).coerceIn(0f, bands.size - 1f)
    val i = x.toInt().coerceAtMost(bands.lastIndex - 1)
    val f = x - i
    val a = bands[i]
    val b = bands[(i + 1).coerceAtMost(bands.lastIndex)]
    return (a + (b - a) * f).coerceIn(0f, 1f)
}

/** 三频段兜底：左端低频、右端高频，中间按对数频率插值。 */
private fun lerpBands(bass: Float, mid: Float, treble: Float, t: Float): Float = when {
    t < 0.5f -> lerp(bass, mid, t / 0.5f)
    else -> lerp(mid, treble, (t - 0.5f) / 0.5f)
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

private val BAR_HEIGHT = 72.dp

/** 40 根在手机宽度下每根约 6–8 dp，既有颗粒感又不至于糊成一片。 */
private val BAR_COUNT = 40

/**
 * 自带订阅的律动条。
 *
 * 为什么不让播放页在根节点 collect 再传下来：`RealtimeFrame` 现在 50 fps，
 * 根节点读它会把整页（歌词、封面、控件）一起重组。把读取收进这个小函数，
 * 失效范围就只有这条 Canvas。
 */
@Composable
fun LiveBeatVisualizer(
    frames: StateFlow<RealtimeFrame>,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val frame by frames.collectAsStateWithLifecycle()
    BeatVisualizer(frame = frame, color = color, modifier = modifier)
}
