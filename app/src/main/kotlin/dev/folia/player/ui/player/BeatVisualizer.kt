package dev.folia.player.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.RealtimeFrame
import kotlin.math.sin

/**
 * 底部律动条：把 [RealtimeFrame] 画成一条随音乐跳动的频谱。
 *
 * 刻意做成「三频段插值 + 固定包络」而不是真频谱：
 *  - 实时总线只给三个频段的能量（很便宜），不是 512 个 bin；
 *  - 每根柱子按对数频率在 bass→mid→treble 之间插值，看起来仍像一整条频谱；
 *  - 再乘一条中间高、两头低的固定包络，避免「只有三根在动」的机械感。
 *
 * 节拍（[RealtimeFrame.beat]）不直接改柱子高度，而是抬一次整体亮度：
 * 高度跟着低频走已经能表达「跳」，再叠加高度会让画面抖到看不清。
 */
@Composable
fun BeatVisualizer(
    frame: RealtimeFrame,
    color: Color,
    modifier: Modifier = Modifier,
) {
    // 40 ms 一帧直接画会有台阶感；80 ms 线性过渡刚好把台阶抹平，
    // 又不会慢到「鼓点已经过去、柱子才起来」。
    val bass by animateFloatAsState(frame.bass, tween(80), label = "bass")
    val mid by animateFloatAsState(frame.mid, tween(80), label = "mid")
    val treble by animateFloatAsState(frame.treble, tween(80), label = "treble")
    // P4：模型网格命中时用 onBeat；重拍（onDownbeat）叠加强调，亮度更高、回落更慢。
    // 没有网格时 onBeat 与 frame.beat 等价（FFT 兜底），行为与改动前一致。
    val glowTarget = when {
        frame.onDownbeat -> 1.35f
        frame.onBeat -> 1f
        else -> 0f
    }
    val beatGlow by animateFloatAsState(
        glowTarget,
        tween(if (frame.onDownbeat) 320 else 220),
        label = "beat",
    )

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
            // 对数频率上的插值：左端全是低频，右端全是高频，中间自然过渡。
            val level = if (t < 0.5f) {
                lerp(bass, mid, t / 0.5f)
            } else {
                lerp(mid, treble, (t - 0.5f) / 0.5f)
            }
            // 固定包络：中间高两头低，让柱子看起来像一条完整的频谱。
            val envelope = 0.38f + 0.62f * sin(Math.PI * t).toFloat()
            // 每根柱子的微小个体差，避免整条完全同步地上下。
            val jitter = 0.88f + 0.12f * sin(i * 1.7f)
            val h = (size.height * level * envelope * jitter).coerceIn(2.dp.toPx(), size.height)
            val x = i * (barWidth + gap)
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = radius,
                alpha = (0.55f + 0.45f * beatGlow).coerceIn(0f, 1f),
            )
        }
    }
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

private val BAR_HEIGHT = 72.dp

/** 40 根在手机宽度下每根约 6–8 dp，既有颗粒感又不至于糊成一片。 */
private const val BAR_COUNT = 40
