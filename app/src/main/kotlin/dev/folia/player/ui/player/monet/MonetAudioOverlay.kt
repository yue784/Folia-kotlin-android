package dev.folia.player.ui.player.monet

import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Shader as AndroidShader
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.player.ui.player.lyric.LyricQualityCanvas
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 莫奈底部音频条（上游 `monet/AudioOverlay.tsx` 的 Canvas 移植）。
 *
 * 两种模式：`bar`（72 根柱）与 `line`（连续频谱曲线）。实时模式逐帧读取 [RealtimeFrame]，
 * 静态模式（无实时频谱时，例如截图/预览）走 `drawStaticBars` 的固定占位曲线。
 *
 * 上游 `AudioBands` 是 5 个 0..255 的字节能量（bass/lowMid/mid/vocal/treble）；本端
 * [RealtimeFrame] 只暴露 `bass/mid/treble`（0..1）与 12 段对数频段 `bands`（40Hz–16kHz，0..1）。
 * 这里按上游的频段边界（20–150 / 150–400 / 400–1200 / 1000–3500 / 3500–12000 Hz）
 * 在 12 段上做对数频率重叠加权平均，再施加与上游相同的幂次整形与 0..255 缩放。
 */
private const val AUDIO_BAR_COUNT = 72
private const val BAND_MIN_HZ = 40.0
private const val BAND_MAX_HZ = 16_000.0
private const val BAND_COUNT = 12

internal class MonetAudioSignal(
    val power: Float,
    val bands: FloatArray,
)

private fun sampleLogBands(band12: List<Float>, minHz: Double, maxHz: Double): Float {
    if (band12.isEmpty()) return 0f
    val lo = kotlin.math.ln(max(minHz, BAND_MIN_HZ))
    val hi = kotlin.math.ln(min(maxHz, BAND_MAX_HZ))
    if (hi <= lo) return 0f
    val ratio = (BAND_MAX_HZ / BAND_MIN_HZ).pow(1.0 / BAND_COUNT)
    var sum = 0.0
    var weightTotal = 0.0
    var edge = BAND_MIN_HZ
    for (i in 0 until min(band12.size, BAND_COUNT)) {
        val next = edge * ratio
        val bLo = kotlin.math.ln(edge)
        val bHi = kotlin.math.ln(next)
        val overlap = max(0.0, min(hi, bHi) - max(lo, bLo))
        if (overlap > 0.0) {
            val weight = overlap
            sum += band12[i].coerceIn(0f, 1f) * weight
            weightTotal += weight
        }
        edge = next
    }
    if (weightTotal <= 0.0) return 0f
    return (sum / weightTotal).toFloat()
}

private fun processBand(value: Float, boost: Float): Float =
    (value.coerceIn(0f, 1f)).pow(boost) * 255f

/** 从 [RealtimeFrame] 推导上游语义的 5 段 + 总功率（均为 0..255 字节量纲）。 */
internal fun resolveMonetAudioSignal(frame: RealtimeFrame?): MonetAudioSignal {
    if (frame == null) return MonetAudioSignal(0f, FloatArray(5))
    val bands12 = frame.bands
    val raw = if (bands12.size >= BAND_COUNT) {
        floatArrayOf(
            sampleLogBands(bands12, 20.0, 150.0),
            sampleLogBands(bands12, 150.0, 400.0),
            sampleLogBands(bands12, 400.0, 1200.0),
            sampleLogBands(bands12, 1000.0, 3500.0),
            sampleLogBands(bands12, 3500.0, 12_000.0),
        )
    } else {
        // 旧帧 / 测试替身没有 12 段：用三段标量做单调插值，保持同样量纲。
        val bass = frame.bass.coerceIn(0f, 1f)
        val mid = frame.mid.coerceIn(0f, 1f)
        val treble = frame.treble.coerceIn(0f, 1f)
        floatArrayOf(
            bass,
            bass * 0.5f + mid * 0.5f,
            mid,
            mid * 0.5f + treble * 0.5f,
            treble,
        )
    }
    val bass = processBand(raw[0], 1.8f)
    val lowMid = processBand(raw[1], 2.0f)
    val mid = processBand(raw[2], 2.0f)
    val vocal = processBand(raw[3], 1.5f)
    val treble = processBand(raw[4], 2.0f)
    val power = (((raw[0] + raw[1]) / 2f).coerceIn(0f, 1f)).pow(3f) * 255f
    return MonetAudioSignal(power, floatArrayOf(bass, lowMid, mid, vocal, treble))
}

private fun buildSpectrumAnchors(bands: FloatArray): FloatArray {
    val bass = bands[0]
    val lowMid = bands[1]
    val mid = bands[2]
    val vocal = bands[3]
    val treble = bands[4]
    return floatArrayOf(
        bass * 1.08f,
        bass * 0.96f,
        bass * 0.74f + lowMid * 0.26f,
        lowMid,
        lowMid * 0.58f + mid * 0.42f,
        mid,
        mid * 0.42f + vocal * 0.58f,
        vocal,
        vocal * 0.48f + treble * 0.52f,
        treble,
        treble * 0.82f,
    ).also { arr ->
        for (i in arr.indices) arr[i] = arr[i].coerceIn(0f, 1f)
    }
}

private fun sampleSpectrumProfile(anchors: FloatArray, normalizedIndex: Float): Float {
    val clampedIndex = normalizedIndex.coerceIn(0f, 1f)
    val logIndex = kotlin.math.log10(1f + clampedIndex * 9f)
    val scaledIndex = logIndex * (anchors.size - 1)
    val lowerIndex = floor(scaledIndex).toInt()
    val upperIndex = min(lowerIndex + 1, anchors.size - 1)
    val interpolation = scaledIndex - lowerIndex
    val lowerValue = if (lowerIndex in anchors.indices) anchors[lowerIndex] else 0f
    val upperValue = if (upperIndex in anchors.indices) anchors[upperIndex] else lowerValue
    val interpolated = lowerValue + (upperValue - lowerValue) * interpolation
    val contour =
        0.92f +
            sin(clampedIndex * Math.PI.toFloat() * 3.4f - Math.PI.toFloat() * 0.3f).toFloat() * 0.08f +
            sin(clampedIndex * Math.PI.toFloat() * 9.2f + Math.PI.toFloat() * 0.2f).toFloat() * 0.035f
    return (interpolated * contour).coerceIn(0f, 1f)
}

private fun argb(colorLong: Long, alphaOverride: Float): Int {
    val rgb = colorLong and 0x00FFFFFFL
    val a = (alphaOverride.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
    return (a shl 24) or rgb.toInt()
}

private fun curvePath(points: FloatArray, count: Int): AndroidPath {
    val path = AndroidPath()
    if (count <= 0) return path
    path.moveTo(points[0], points[1])
    for (i in 0 until count - 1) {
        val x0 = points[i * 2]
        val y0 = points[i * 2 + 1]
        val x1 = points[(i + 1) * 2]
        val y1 = points[(i + 1) * 2 + 1]
        val xc = (x0 + x1) / 2f
        val yc = (y0 + y1) / 2f
        path.quadTo(x0, y0, xc, yc)
    }
    path.lineTo(points[(count - 1) * 2], points[(count - 1) * 2 + 1])
    return path
}

@Composable
internal fun MonetAudioOverlay(
    frames: State<RealtimeFrame>?,
    colors: FoliaColors,
    visuals: MonetVisuals,
    staticMode: Boolean = false,
    /** 上游 `AudioOverlay.tsx` 的 `renderScale`：全局挡位叠样式的覆盖（#929）。 */
    quality: LyricRenderQuality = LyricRenderQuality.DEFAULT,
    modifier: Modifier = Modifier,
) {
    val densityValue = LocalDensity.current.density
    val live = !staticMode && frames != null
    var nowMs by remember { mutableLongStateOf(0L) }
    if (live) {
        LaunchedEffect(Unit) {
            while (true) {
                withFrameNanos { nowMs = it / 1_000_000L }
            }
        }
    }
    val primary = colors.primary.toArgb().toLong() and 0xFFFFFFFFL
    val mode = visuals.audioStyle

    LyricQualityCanvas(quality = quality, modifier = modifier.fillMaxSize()) {
        val width = size.width / densityValue
        val height = size.height / densityValue
        if (width <= 0f || height <= 0f) return@LyricQualityCanvas

        val frame = if (live) frames?.value else null
        val signal = if (live) resolveMonetAudioSignal(frame) else MonetAudioSignal(0f, FloatArray(5))
        val timeNow = nowMs.toFloat()

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.scale(densityValue, densityValue)

            val stroke = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.STROKE
                strokeCap = AndroidPaint.Cap.ROUND
                strokeJoin = AndroidPaint.Join.ROUND
            }
            val fill = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                style = AndroidPaint.Style.FILL
            }

            if (!live) {
                // ---- drawStaticBars ----
                val primaryStroke = argb(primary, 0.96f)
                val primaryFill = argb(primary, 0.9f)
                if (mode == dev.folia.domain.model.MonetAudioStyle.LINE) {
                    val points = FloatArray(AUDIO_BAR_COUNT * 2)
                    for (index in 0 until AUDIO_BAR_COUNT) {
                        val x = index / (AUDIO_BAR_COUNT - 1f) * width
                        val spectrumIndex = index / (AUDIO_BAR_COUNT - 1f)
                        val envelope = sin(spectrumIndex * Math.PI).toFloat()
                        val value = 0.12f + (sin(index * 0.35f) * 0.5f + 0.5f) * 0.42f
                        val y = height - (height * value * envelope)
                        points[index * 2] = x
                        points[index * 2 + 1] = y
                    }
                    val path = curvePath(points, AUDIO_BAR_COUNT)
                    val area = AndroidPath(path).apply {
                        lineTo(width, height)
                        lineTo(0f, height)
                        close()
                    }
                    fill.shader = AndroidLinearGradient(
                        0f, 0f, 0f, height,
                        argb(primary, 0.24f), argb(primary, 0.0f),
                        AndroidShader.TileMode.CLAMP,
                    )
                    native.drawPath(area, fill)
                    stroke.color = primaryStroke
                    stroke.strokeWidth = 2.0f
                    native.drawPath(path, stroke)
                } else {
                    val gap = width / AUDIO_BAR_COUNT
                    fill.color = primaryFill
                    fill.strokeWidth = 1.5f
                    for (index in 0 until AUDIO_BAR_COUNT) {
                        val spectrumIndex = index / (AUDIO_BAR_COUNT - 1f)
                        val envelope = sin(spectrumIndex * Math.PI).toFloat()
                        val value = 0.12f + (sin(index * 0.35f) * 0.5f + 0.5f) * 0.42f
                        val barHeight = height * (0.02f + value * 0.8f * envelope)
                        val x = index * gap + gap * 0.14f
                        native.drawRect(x, height - barHeight, x + max(1.35f, gap * 0.34f), height, fill)
                    }
                }
                native.restore()
                return@drawIntoCanvas
            }

            // ---- live draw ----
            val softInk = argb(primary, 0.72f)
            val primaryInk = argb(primary, 0.94f)
            val inkGradient = AndroidLinearGradient(
                0f, 0f, width, 0f,
                intArrayOf(softInk, primaryInk, softInk),
                floatArrayOf(0f, 0.5f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            val areaGradient = AndroidLinearGradient(
                0f, 0f, 0f, height,
                intArrayOf(argb(primary, 0.24f), argb(primary, 0.0f)),
                floatArrayOf(0f, 1f),
                AndroidShader.TileMode.CLAMP,
            )
            val bands = floatArrayOf(
                signal.bands[0] / 255f,
                signal.bands[1] / 255f,
                signal.bands[2] / 255f,
                signal.bands[3] / 255f,
                signal.bands[4] / 255f,
            )
            val anchors = buildSpectrumAnchors(bands)
            val energy = (signal.power / 255f).coerceIn(0.08f, 1f)

            if (mode == dev.folia.domain.model.MonetAudioStyle.LINE) {
                val points = FloatArray(AUDIO_BAR_COUNT * 2)
                for (index in 0 until AUDIO_BAR_COUNT) {
                    val x = index / (AUDIO_BAR_COUNT - 1f) * width
                    val spectrumIndex = index / (AUDIO_BAR_COUNT - 1f)
                    val band = sampleSpectrumProfile(anchors, spectrumIndex)
                    val wave = sin(index * 0.24f + timeNow * 0.004f) * 0.08f +
                        sin(index * 0.68f + timeNow * 0.0028f) * 0.05f
                    val envelope = sin(spectrumIndex * Math.PI).toFloat()
                    val amplitude = energy * 0.04f + band * 0.8f + wave * 0.04f
                    val y = height - max(0f, height * amplitude * envelope)
                    points[index * 2] = x
                    points[index * 2 + 1] = y
                }
                val path = curvePath(points, AUDIO_BAR_COUNT)
                val area = AndroidPath(path).apply {
                    lineTo(width, height)
                    lineTo(0f, height)
                    close()
                }
                fill.shader = areaGradient
                native.drawPath(area, fill)
                stroke.shader = inkGradient
                stroke.strokeWidth = 2.0f
                native.drawPath(path, stroke)
            } else {
                val gap = width / AUDIO_BAR_COUNT
                fill.shader = inkGradient
                for (index in 0 until AUDIO_BAR_COUNT) {
                    val spectrumIndex = index / (AUDIO_BAR_COUNT - 1f)
                    val band = sampleSpectrumProfile(anchors, spectrumIndex)
                    val pulse = sin(index * 0.45f + timeNow * 0.006f) * 0.5f + 0.5f
                    val envelope = sin(spectrumIndex * Math.PI).toFloat()
                    val barHeight = height * (0.02f + (energy * 0.04f + band * 0.82f + pulse * 0.02f) * envelope)
                    val x = index * gap + gap * 0.14f
                    native.drawRect(x, height - barHeight, x + max(1.35f, gap * 0.34f), height, fill)
                }
            }
            native.restore()
        }
    }
}
