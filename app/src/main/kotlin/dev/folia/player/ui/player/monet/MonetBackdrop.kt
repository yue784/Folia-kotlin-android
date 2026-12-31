package dev.folia.player.ui.player.monet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.RadialGradient as AndroidRadialGradient
import android.graphics.Shader as AndroidShader
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetBackgroundSource
import dev.folia.domain.model.MonetBackgroundWashColorMode
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.Track
import dev.folia.domain.visuals.MonetDrift
import dev.folia.domain.visuals.MonetDriftPose
import dev.folia.player.integration.CoverRepository
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 莫奈（Monet）背景层 —— 逐项对齐上游：
 *  - 烘焙：`monet/monetBackgroundPaint.ts`（1920×1080：裁切封面 + 模糊 → 逐像素饱和度/洗色 →
 *    对角渐变 overlay + 左侧 bloom + 右侧 veil + 18 根竖条）；
 *  - 渲染：`backgrounds/monet/MonetBackgroundLayer.tsx`（`full-overlay` 漂移整幅 + 可读性渐变；
 *    `half-pane-gradient` 左侧图带横向渐隐遮罩 + 兜底渐变 + 径向光斑 + 可读性渐变）；
 *  - 漂移：`monetBackgroundDrift.ts`（[MonetDrift] 240s 轨道）。
 */
@Composable
fun MonetBackdrop(
    cover: ImageBitmap?,
    colors: FoliaColors = FoliaTheme.colors,
    visuals: MonetVisuals = MonetVisuals.DEFAULT,
    frames: State<RealtimeFrame>? = null,
    customImage: ImageBitmap? = null,
    /** 主题是否为日光（半屏布局里图片基础不透明度用）。 */
    isDaylight: Boolean = !colors.isDark,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    // 上游 `resolveMonetSourceUrl`：uploaded 优先用上传图（没有才回落封面），否则封面优先。
    val source = if (visuals.backgroundSource == MonetBackgroundSource.UPLOADED_GLOBAL) {
        customImage ?: cover
    } else {
        cover ?: customImage
    }
    val strength = visuals.backgroundDriftStrength.coerceIn(0f, 1f)
    val driftEnabled = visuals.backgroundDriftEnabled && !reducedMotion && strength > 0f
    val track = remember(strength) { MonetDrift.build(if (driftEnabled) strength else 0f) }

    // 烘焙：只在图源 / 颜色 / 参数变化时做一次。
    val baked by produceState<ImageBitmap?>(
        initialValue = null,
        source,
        colors.background,
        colors.primary,
        colors.accent,
        visuals.backgroundBlurPx,
        visuals.backgroundOverlayOpacity,
        visuals.backgroundGrayscale,
        visuals.backgroundSaturation,
        visuals.backgroundWash,
        visuals.backgroundWashColorMode,
        visuals.backgroundWashCustomColor,
        visuals.backgroundStreaksEnabled,
    ) {
        val src = source
        value = if (src == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                runCatching {
                    bakeMonetBackground(
                        source = src,
                        colors = colors,
                        blurPx = visuals.backgroundBlurPx,
                        overlayOpacity = visuals.backgroundOverlayOpacity,
                        grayscale = visuals.backgroundGrayscale,
                        saturation = visuals.backgroundSaturation,
                        wash = visuals.backgroundWash,
                        washColorMode = visuals.backgroundWashColorMode,
                        washCustomColor = visuals.backgroundWashCustomColor,
                        streaksEnabled = visuals.backgroundStreaksEnabled,
                    ).asImageBitmap()
                }.getOrNull()
            }
        }
    }
    // 烘焙完成前先直接画原图（上游同样的过渡：先显示原封面，图生成后交叉淡入）。
    val picture = baked ?: source

    val progress: () -> Float
    if (driftEnabled) {
        val transition = rememberInfiniteTransition(label = "monetDrift")
        val p = transition.animateFloat(
            0f,
            1f,
            infiniteRepeatable(
                animation = tween(durationMillis = track.durationMs.toInt(), easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "monetDriftProgress",
        )
        progress = { p.value }
    } else {
        progress = { 0f }
    }

    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val pose = if (driftEnabled) track.poseAt(progress()) else MonetDriftPose(0f, 0f, track.minScale)

        val fallbackGradient = Brush.linearGradient(
            colors = listOf(
                colors.accent.copy(alpha = 0.22f),
                colors.background.copy(alpha = 0.96f),
                colors.primary.copy(alpha = 0.18f),
            ),
            start = Offset.Zero,
            end = Offset(w, h),
        )
        val readability = Brush.horizontalGradient(
            colorStops = arrayOf(
                0f to colors.background.copy(alpha = 0.18f),
                0.34f to colors.background.copy(alpha = 0.32f),
                0.70f to colors.background.copy(alpha = 0.66f),
                1f to colors.background.copy(alpha = 0.82f),
            ),
            startX = 0f,
            endX = w,
        )

        when {
            picture == null -> {
                drawRect(color = colors.background)
                drawRect(brush = fallbackGradient)
                drawRect(brush = readability)
            }

            visuals.backgroundLayout == MonetBackgroundLayout.FULL_OVERLAY -> {
                drawRect(color = colors.background)
                drawDriftCover(picture, pose, Offset.Zero, Size(w, h), 1f)
                drawRect(brush = readability)
            }

            else -> {
                // half-pane-gradient
                drawRect(color = colors.background)
                drawRect(brush = fallbackGradient)
                val breakpointWidth = w / density
                val paneFraction = when {
                    breakpointWidth >= 1024f -> 0.60f
                    breakpointWidth >= 640f -> 0.68f
                    else -> 0.72f
                }
                val paneW = w * paneFraction
                val imageOpacity = (if (isDaylight) 0.7f else 0.3f) +
                    visuals.backgroundOverlayOpacity.coerceIn(0f, 1f) * 0.16f
                val posX = (50f + visuals.backgroundHalfPaneOffsetX).coerceIn(10f, 90f)
                // 横向渐隐遮罩：black 0% / .94 48% / .46 74% / 0 100%（以 alpha 表达）。
                val maskBrush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to Color.Black,
                        0.48f to Color.Black.copy(alpha = 0.94f),
                        0.74f to Color.Black.copy(alpha = 0.46f),
                        1f to Color.Black.copy(alpha = 0f),
                    ),
                    startX = 0f,
                    endX = paneW,
                )
                drawContext.canvas.saveLayer(
                    androidx.compose.ui.geometry.Rect(0f, 0f, paneW, h),
                    androidx.compose.ui.graphics.Paint(),
                )
                drawDriftCover(
                    picture, pose,
                    areaTopLeft = Offset.Zero,
                    areaSize = Size(paneW, h),
                    alpha = imageOpacity,
                    positionXPercent = posX,
                )
                drawRect(brush = maskBrush, size = Size(paneW, h), blendMode = BlendMode.DstIn)
                drawContext.canvas.restore()

                drawRect(
                    brush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0f to colors.background.copy(alpha = 0.14f),
                            0.28f to colors.background.copy(alpha = 0.28f),
                            0.64f to colors.background.copy(alpha = 0.62f),
                            1f to colors.background.copy(alpha = 0.86f),
                        ),
                        startX = 0f,
                        endX = w,
                    ),
                )
                val center = Offset(w * 0.18f, h * 0.34f)
                val radius = max(w, h) * 0.36f
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to colors.accent.copy(alpha = 0.18f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
                drawRect(brush = readability)
            }
        }
    }
}

/**
 * 把已烘焙的 1920×1080 画面按 `background-size: cover` 画进区域，并叠加漂移。
 * [positionXPercent] 对应 `background-position: X% center`。
 */
private fun DrawScope.drawDriftCover(
    image: ImageBitmap,
    pose: MonetDriftPose,
    areaTopLeft: Offset,
    areaSize: Size,
    alpha: Float,
    positionXPercent: Float = 50f,
) {
    val areaW = areaSize.width
    val areaH = areaSize.height
    val fitScale = max(areaW / image.width, areaH / image.height)
    val drawW = image.width * fitScale
    val drawH = image.height * fitScale
    val overflowX = max(0f, drawW - areaW)
    val overflowY = max(0f, drawH - areaH)
    val left = areaTopLeft.x - overflowX * (positionXPercent / 100f)
    val top = areaTopLeft.y - overflowY * 0.5f

    val cx = areaTopLeft.x + areaW / 2f
    val cy = areaTopLeft.y + areaH / 2f
    withTransform({
        translate(
            left = cx + areaW * pose.translateXPercent / 100f,
            top = cy + areaH * pose.translateYPercent / 100f,
        )
        scale(scaleX = pose.scale, scaleY = pose.scale, pivot = Offset.Zero)
        translate(left = -(cx - left), top = -(cy - top))
    }) {
        drawImage(
            image = image,
            dstOffset = IntOffset(0, 0),
            dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt()),
            alpha = alpha,
            filterQuality = FilterQuality.Medium,
        )
    }
}

// ---------------------------------------------------------------------------
// 烘焙（monetBackgroundPaint.ts 的移植）
// ---------------------------------------------------------------------------

private const val MONET_BG_W = 1920
private const val MONET_BG_H = 1080

private fun bakeMonetBackground(
    source: ImageBitmap,
    colors: FoliaColors,
    blurPx: Float,
    overlayOpacity: Float,
    grayscale: Float,
    saturation: Float,
    wash: Float,
    washColorMode: MonetBackgroundWashColorMode,
    washCustomColor: String,
    streaksEnabled: Boolean,
): Bitmap {
    val width = MONET_BG_W
    val height = MONET_BG_H
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
    val bgColor = colors.background.toArgbCompat()
    canvas.drawColor(bgColor)

    // 1. 封面 cover 居中裁切 + 模糊（模糊用缩小再放大实现，等价低通）
    val bitmap = source.asAndroidBitmap()
    val sw = bitmap.width
    val sh = bitmap.height
    if (sw > 0 && sh > 0) {
        val cropScale = max(width.toFloat() / sw, height.toFloat() / sh)
        val drawW = sw * cropScale
        val drawH = sh * cropScale
        val left = (width - drawW) / 2f
        val top = (height - drawH) / 2f
        if (blurPx > 0.5f) {
            val factor = (blurPx / 1.5f).coerceIn(1f, 16f)
            val smallW = max(1, (width / factor).roundToInt())
            val smallH = max(1, (height / factor).roundToInt())
            val small = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888)
            val sc = Canvas(small)
            val sp = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG)
            val k = smallW / width.toFloat()
            sp.isFilterBitmap = true
            sc.drawBitmap(
                bitmap,
                android.graphics.Rect(0, 0, sw, sh),
                android.graphics.RectF(left * k, top * k, (left + drawW) * k, (top + drawH) * k),
                sp,
            )
            canvas.drawBitmap(
                small,
                android.graphics.Rect(0, 0, smallW, smallH),
                android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()),
                paint,
            )
            small.recycle()
        } else {
            canvas.drawBitmap(
                bitmap,
                android.graphics.Rect(0, 0, sw, sh),
                android.graphics.RectF(left, top, left + drawW, top + drawH),
                paint,
            )
        }
    }

    // 2. 逐像素后处理（灰度 / 饱和度 / 主题洗色）
    applyMonetPostProcess(out, width, height, colors, grayscale, saturation, wash, washColorMode, washCustomColor)

    // 3. overlay
    val overlay = overlayOpacity.coerceIn(0f, 1f)
    val bgA = colors.background.toArgbCompat()
    val primaryA = colors.primary.toArgbCompat()
    val accentA = colors.accent.toArgbCompat()

    paint.shader = AndroidLinearGradient(
        0f, 0f, width.toFloat(), height.toFloat(),
        intArrayOf(
            withAlpha(accentA, 0.08f + overlay * 0.62f),
            withAlpha(bgA, 0.16f + overlay * 0.58f),
            withAlpha(primaryA, 0.06f + overlay * 0.36f),
        ),
        floatArrayOf(0f, 0.44f, 1f),
        AndroidShader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

    paint.shader = AndroidRadialGradient(
        width * 0.18f, height * 0.34f, width * 0.55f,
        withAlpha(accentA, overlay * 0.42f),
        withAlpha(bgA, 0f),
        AndroidShader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

    paint.shader = AndroidLinearGradient(
        width * 0.45f, 0f, width.toFloat(), 0f,
        intArrayOf(
            withAlpha(bgA, 0f),
            withAlpha(bgA, 0.18f + overlay * 0.38f),
        ),
        null,
        AndroidShader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

    if (streaksEnabled) {
        paint.shader = null
        paint.color = withAlpha(bgA, 0.1f + overlay * 0.08f)
        for (index in 0 until 18) {
            val x = (index * 127) % width
            val y = ((index * 211) % height) - 40
            canvas.drawRect(
                x.toFloat(), y.toFloat(), x + 1f, y + height * 0.28f,
                paint,
            )
        }
    }
    return out
}

private fun applyMonetPostProcess(
    bitmap: Bitmap,
    width: Int,
    height: Int,
    colors: FoliaColors,
    grayscale: Float,
    saturation: Float,
    wash: Float,
    washColorMode: MonetBackgroundWashColorMode,
    washCustomColor: String,
) {
    val grayAmt = grayscale.coerceIn(0f, 1f)
    val sat = saturation.coerceIn(0f, 2f)
    val washAmt = wash.coerceIn(0f, 1f)
    if (grayAmt <= 0f && kotlin.math.abs(sat - 1f) < 0.001f && washAmt <= 0f) return

    val bg = colors.background.toRgb()
    val primary = colors.primary.toRgb()
    // 上游 `resolveWashColor`：custom 模式用自定义洗色（解析失败回落主题强调色）。
    val accent = if (washColorMode == MonetBackgroundWashColorMode.CUSTOM) {
        parseHexRgb(washCustomColor) ?: colors.accent.toRgb()
    } else {
        colors.accent.toRgb()
    }
    val bgLum = luminance(bg[0], bg[1], bg[2])
    val primaryLum = luminance(primary[0], primary[1], primary[2])
    val shadow = if (bgLum <= primaryLum) bg else primary
    val highlight = if (bgLum <= primaryLum) primary else bg

    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    for (i in pixels.indices) {
        val argb = pixels[i]
        val a = (argb ushr 24) and 0xFF
        if (a == 0) continue
        var r = ((argb shr 16) and 0xFF).toFloat()
        var g = ((argb shr 8) and 0xFF).toFloat()
        var b = (argb and 0xFF).toFloat()

        val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
        if (grayAmt > 0f) {
            r = r + (lum - r) * grayAmt
            g = g + (lum - g) * grayAmt
            b = b + (lum - b) * grayAmt
        }
        if (kotlin.math.abs(sat - 1f) >= 0.001f) {
            val l2 = 0.2126f * r + 0.7152f * g + 0.0722f * b
            r = l2 + (r - l2) * sat
            g = l2 + (g - l2) * sat
            b = l2 + (b - l2) * sat
        }
        if (washAmt > 0f) {
            val normalized = (lum / 255f).coerceIn(0f, 1f)
            val wr: Float
            val wg: Float
            val wb: Float
            if (normalized <= 0.55f) {
                val amount = normalized / 0.55f
                wr = shadow[0] + (accent[0] - shadow[0]) * amount
                wg = shadow[1] + (accent[1] - shadow[1]) * amount
                wb = shadow[2] + (accent[2] - shadow[2]) * amount
            } else {
                val amount = (normalized - 0.55f) / 0.45f
                wr = accent[0] + (highlight[0] - accent[0]) * amount
                wg = accent[1] + (highlight[1] - accent[1]) * amount
                wb = accent[2] + (highlight[2] - accent[2]) * amount
            }
            r += (wr - r) * washAmt
            g += (wg - g) * washAmt
            b += (wb - b) * washAmt
        }
        pixels[i] = (a shl 24) or
            (r.roundToInt().coerceIn(0, 255) shl 16) or
            (g.roundToInt().coerceIn(0, 255) shl 8) or
            b.roundToInt().coerceIn(0, 255)
    }
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
}

private fun luminance(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

private fun parseHexRgb(raw: String): FloatArray? {
    val hex = raw.trim().removePrefix("#")
    if (hex.length != 6 || hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
    val value = hex.toInt(16)
    return floatArrayOf(
        ((value shr 16) and 0xFF).toFloat(),
        ((value shr 8) and 0xFF).toFloat(),
        (value and 0xFF).toFloat(),
    )
}

private fun Color.toRgb(): FloatArray = floatArrayOf(red * 255f, green * 255f, blue * 255f)

private fun Color.toArgbCompat(): Int = android.graphics.Color.argb(
    (alpha * 255f).roundToInt().coerceIn(0, 255),
    (red * 255f).roundToInt().coerceIn(0, 255),
    (green * 255f).roundToInt().coerceIn(0, 255),
    (blue * 255f).roundToInt().coerceIn(0, 255),
)

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (argb and 0xFFFFFF)
}

// ---------------------------------------------------------------------------
// 封面 / 自定义背景加载（与原实现一致）
// ---------------------------------------------------------------------------

@Composable
fun rememberMonetCover(
    track: Track?,
    loadCover: suspend (Long, Int) -> Bitmap?,
    sizePx: Int = 1024,
): ImageBitmap? {
    val state by produceState<ImageBitmap?>(
        null,
        track?.id,
        track?.coverUrl,
        track?.albumId,
    ) {
        val t = track
        value = if (t == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                // 远端 / 本地封面统一走共享入口（D4）：远端地址直接交给 CoverRepository（与其它屏
                // 共享 url@size 缓存）；本地曲仍走 loadCover → AppCoverLoader → 同一份 CoverRepository。
                val bitmap = if (!t.coverUrl.isNullOrBlank()) {
                    CoverRepository.load(t.albumId, t.coverUrl, sizePx)
                } else {
                    loadCover(t.albumId, sizePx)
                }
                bitmap?.asImageBitmap()
            }
        }
    }
    return state
}

@Composable
fun rememberCustomBackground(uri: String?, maxPx: Int = 1600): ImageBitmap? {
    val context = LocalContext.current
    val state by produceState<ImageBitmap?>(null, uri, maxPx) {
        val raw = uri?.takeIf { it.isNotBlank() }
        value = if (raw == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val parsed = Uri.parse(raw)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(parsed)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    val longest = maxOf(bounds.outWidth, bounds.outHeight)
                    var sample = 1
                    while (longest / (sample * 2) >= maxPx) sample *= 2
                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    context.contentResolver.openInputStream(parsed)?.use {
                        BitmapFactory.decodeStream(it, null, options)
                    }?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    return state
}
