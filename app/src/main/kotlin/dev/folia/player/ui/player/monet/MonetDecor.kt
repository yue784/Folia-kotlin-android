package dev.folia.player.ui.player.monet

import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import dev.folia.domain.lyrics.monet.MonetLyricsMath
import dev.folia.player.ui.player.lyric.hanabi.HanabiLucide
import kotlin.math.PI
import kotlin.math.sin

/**
 * 莫奈海报的漂浮装饰（上游 `MonetFloatingDecor.tsx` 的 Canvas 移植）。
 *
 * 取主题 `lyricsIcons`（Lucide）铺 10 个槽位，按固定种子公式决定位置 / 大小 / 旋转 / 周期 / 延迟 / 透明度；
 * 100 取模 ≤ 20 的槽位留空。每个图标以 `strokeWidth = 1`、`absoluteStrokeWidth`（视觉线宽恒 1 CSS px）
 * 与 `theme.secondaryColor` 着色。`staticMode` 时停在初始位置；否则按 framer-motion 的五点关键帧循环。
 */

private data class DecorParticle(
    val id: Int,
    val xPercent: Float,
    val yPercent: Float,
    val sizeCssPx: Float,
    val rotationDeg: Float,
    val durationSec: Float,
    val delaySec: Float,
    val opacity: Float,
    val iconName: String,
    val reverse: Boolean,
)

private fun buildMonetDecorParticles(availableIcons: List<String>): List<DecorParticle> {
    if (availableIcons.isEmpty()) return emptyList()
    val out = ArrayList<DecorParticle>(10)
    for (i in 0 until MonetLyricsMath.DECOR_PARTICLE_COUNT) {
        if (((i * 37 + 11) % 100) <= 20) continue
        out += DecorParticle(
            id = i,
            xPercent = ((i * 127 + 43) % 80) + 10f,
            yPercent = ((i * 211 + 17) % 80) + 5f,
            sizeCssPx = (46 + ((i * 53) % 40)).toFloat(),
            rotationDeg = ((i * 97) % 360).toFloat(),
            durationSec = (20 + ((i * 71) % 20)).toFloat(),
            delaySec = ((i * 41) % 80) / 10f,
            opacity = 0.06f + ((i * 31) % 12) / 100f,
            iconName = availableIcons[i % availableIcons.size],
            reverse = i % 2 == 0,
        )
    }
    return out
}

private val DecorEaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** framer-motion 多点关键帧：5 个等距关键点，每段按 easeInOut 缓动，尾点回到首点形成循环。 */
private fun keyframe5(values: FloatArray, localProgress: Float): Float {
    if (values.size < 2) return values.firstOrNull() ?: 0f
    val segments = values.size - 1
    val scaled = (localProgress.coerceIn(0f, 1f)) * segments
    val index = scaled.toInt().coerceIn(0, segments - 1)
    val frac = scaled - index
    val eased = DecorEaseInOut.ease(frac)
    return values[index] + (values[index + 1] - values[index]) * eased
}

@Composable
internal fun MonetFloatingDecor(
    icons: List<String>,
    secondaryColor: Long,
    staticMode: Boolean,
    modifier: Modifier = Modifier,
) {
    val resolvedNames = remember(icons) { HanabiLucide.resolveNames(icons) }
    val particles = remember(resolvedNames.joinToString(",")) { buildMonetDecorParticles(resolvedNames) }
    if (particles.isEmpty()) return

    val density = LocalDensity.current
    val densityValue = density.density
    val paths = remember(particles) { particles.map { HanabiLucide.path(it.iconName) } }

    // 用系统时钟做关键帧驱动：只更新一个 Long 状态，Canvas 的绘制块读取它，不触发重组。
    var nowNs by remember { mutableLongStateOf(0L) }
    if (!staticMode) {
        LaunchedEffect(Unit) {
            while (true) {
                withFrameNanos { nowNs = it }
            }
        }
    }

    val color = MonetLyricsMath.colorWithAlpha(secondaryColor, 1f)

    Canvas(modifier.fillMaxSize()) {
        val elapsedSec = nowNs / 1_000_000_000.0
        val w = size.width
        val h = size.height
        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeCap = AndroidPaint.Cap.ROUND
                strokeJoin = AndroidPaint.Join.ROUND
            }
            for (i in particles.indices) {
                val p = particles[i]
                val path = paths[i] ?: continue
                val rawLocal = if (staticMode) 0f else ((elapsedSec - p.delaySec) / p.durationSec).toFloat()
                val local = if (staticMode) 0f else if (rawLocal < 0f) 0f else (rawLocal - kotlin.math.floor(rawLocal))
                val restY = 0f
                val restX = 0f
                val restRot = 0f
                val restOpacity = 1f
                val y = if (staticMode) restY else keyframe5(
                    floatArrayOf(
                        if (p.reverse) -40f else 40f,
                        if (p.reverse) 60f else -60f,
                        if (p.reverse) -20f else 20f,
                        if (p.reverse) 40f else -40f,
                        if (p.reverse) -40f else 40f,
                    ),
                    local,
                )
                val x = if (staticMode) restX else keyframe5(
                    floatArrayOf(
                        if (p.reverse) 15f else -15f,
                        if (p.reverse) -25f else 25f,
                        if (p.reverse) 10f else -10f,
                        if (p.reverse) -20f else 20f,
                        if (p.reverse) 15f else -15f,
                    ),
                    local,
                )
                val rot = if (staticMode) p.rotationDeg else keyframe5(
                    floatArrayOf(
                        p.rotationDeg,
                        p.rotationDeg + if (p.reverse) -120f else 120f,
                        p.rotationDeg + if (p.reverse) -60f else 60f,
                        p.rotationDeg + if (p.reverse) -180f else 180f,
                        p.rotationDeg,
                    ),
                    local,
                )
                val opacity = if (staticMode) p.opacity else keyframe5(
                    floatArrayOf(
                        p.opacity * 0.6f,
                        p.opacity * 1.2f,
                        p.opacity,
                        p.opacity * 1.3f,
                        p.opacity * 0.7f,
                    ),
                    local,
                )
                val sizePx = p.sizeCssPx * densityValue
                val scale = sizePx / 24f
                val left = p.xPercent / 100f * w
                val top = p.yPercent / 100f * h
                val cx = left + sizePx / 2f + x * densityValue
                val cy = top + sizePx / 2f + y * densityValue
                paint.color = (color and 0x00FFFFFFL).let { rgb ->
                    val a = ((opacity.coerceIn(0f, 1f)) * 255f).toInt().coerceIn(0, 255)
                    (a shl 24) or rgb.toInt()
                }
                // absoluteStrokeWidth: 视觉线宽恒为 1 CSS px → 画布 px 为 density；按当前缩放反推视图坐标线宽。
                paint.strokeWidth = densityValue / scale
                nativeCanvas.save()
                nativeCanvas.translate(cx, cy)
                nativeCanvas.rotate(rot)
                nativeCanvas.scale(scale, scale)
                nativeCanvas.translate(-12f, -12f)
                nativeCanvas.drawPath(path, paint)
                nativeCanvas.restore()
            }
        }
    }
}
