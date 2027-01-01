package dev.folia.player.ui.player.lyric

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.folia.domain.model.LyricRenderQuality
import kotlin.math.roundToInt

/**
 * canvas2D 样式（华彩 / 烟墨 / 米偌 / 莫奈音频条 / 摆钟）的「位图分辨率倍数」画布
 * （上游 #929：`resolveLyricPixelRatio(dpr, renderScale)` 乘到 `canvas.width`，
 * 浏览器再把位图拉伸回 CSS 盒子）。
 *
 * Compose 的绘制面固定是视图分辨率，这里的等价实现：
 *  - 倍率 = 1（默认）：直接在视图画布上画，零开销；
 *  - 倍率 ≠ 1：把内容画进一张 (视图尺寸 × 倍率) 的离屏位图，再拉伸回视图尺寸——
 *    倍率 < 1 是上游的省电降采样（位图更糊），倍率 > 1 是上游的超采样（封顶见
 *    [LyricRenderQuality.resolvePixelRatio]）。
 *
 * 抗锯齿不在这条链上：上游这些 canvas2D 样式不消费 `antialias`（只有 GL 上下文样式吃
 * MSAA 开关），Compose Canvas 恒开抗锯齿，与上游默认行为一致。
 */
@Composable
internal fun LyricQualityCanvas(
    quality: LyricRenderQuality,
    modifier: Modifier = Modifier,
    content: DrawScope.() -> Unit,
) {
    val scale = quality.scaleFactor.toFloat()
    if (scale == 1f) {
        Canvas(modifier = modifier, onDraw = content)
        return
    }
    val offscreen = remember { LyricOffscreen() }
    val draw = remember { CanvasDrawScope() }
    // 上游每帧先 `ctx.clearRect(0, 0, width, height)`（useFumeCanvasStage.ts:97、
    // PendoloClockworkCanvas.tsx:459）；离屏位图跨帧复用，必须先清屏再画，
    // 否则半透明内容逐帧叠加（时计渐变盘叠成黑块、浮名歌词残留糊成一片）。
    val clearPaint = remember { Paint().apply { blendMode = BlendMode.Clear } }
    Canvas(modifier = modifier) {
        val viewW = size.width.roundToInt().coerceAtLeast(1)
        val viewH = size.height.roundToInt().coerceAtLeast(1)
        val bw = (viewW * scale).roundToInt().coerceAtLeast(1)
        val bh = (viewH * scale).roundToInt().coerceAtLeast(1)
        val bitmap = offscreen.obtain(bw, bh)
        val bitmapCanvas = Canvas(bitmap)
        bitmapCanvas.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), clearPaint)
        draw.draw(drawContext.density, drawContext.layoutDirection, Canvas(bitmap), Size(size.width, size.height)) {
            // 内容仍按视图像素坐标书写（size 是视图尺寸），scale 把坐标映射进更大/更小的位图。
            scale(scale, scale) { content() }
        }
        drawImage(
            image = bitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(viewW, viewH),
            filterQuality = FilterQuality.Medium,
        )
    }
}

/** 离屏位图缓存：尺寸（含倍率）变化才重建，其余帧复用，避免每帧分配大位图。 */
private class LyricOffscreen {
    private var bitmap: ImageBitmap? = null
    private var keyW = 0
    private var keyH = 0

    fun obtain(width: Int, height: Int): ImageBitmap {
        val held = bitmap
        if (held != null && keyW == width && keyH == height) return held
        val next = ImageBitmap(width, height, ImageBitmapConfig.Argb8888)
        bitmap = next
        keyW = width
        keyH = height
        return next
    }
}
