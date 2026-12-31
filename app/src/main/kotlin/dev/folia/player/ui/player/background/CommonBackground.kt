package dev.folia.player.ui.player.background

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.BackgroundPreferences
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.RealtimeFrame
import dev.folia.player.ui.player.lyric.hanabi.HanabiLucide
import dev.folia.player.ui.player.monet.resolveMonetAudioSignal
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 通用背景（上游 `backgrounds/common/entry.tsx` + `FluidBackground.tsx` + `GeometricBackground.tsx`）：
 *
 * 1. 封面流体层（仅 `useCoverColorBg` 开启时）：小画布 320px 宽的模糊封面 + 对角主题渐变按 overlay
 *    0.4 混合；无封面时画 0.8 不透明的主题底色；
 * 2. 主题底色矩形：`opacity = useCoverColorBg ? backgroundOpacity : 1`；
 * 3. 几何层（非静止模式）：15 个图形（circle/square/triangle/cross，最多 6 个图标位）+ 20 个上浮
 *    粒子，各自按漂移 / 脉冲 / 上浮循环跑，音频驱动弹性缩放；未禁暗角时叠径向暗角。
 *
 * 几何元素和图标位在 seed 变化时按 [Random] 重新生成，与上游 `useMemo([seed])` 一致。
 */
@Composable
fun CommonBackground(
    colors: FoliaColors,
    preferences: BackgroundPreferences,
    cover: ImageBitmap?,
    frames: State<RealtimeFrame>?,
    seed: String?,
    paused: Boolean,
    lyricsIcons: List<String>,
    modifier: Modifier = Modifier,
) {
    val useCoverColorBg = preferences.useCoverColorBg
    val coverAlpha = remember { Animatable(1f) }
    LaunchedEffect(cover) {
        if (cover == null) {
            coverAlpha.snapTo(1f)
        } else {
            coverAlpha.snapTo(0f)
            coverAlpha.animateTo(1f, tween(durationMillis = 1500))
        }
    }

    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val baked by produceState<ImageBitmap?>(
            initialValue = null,
            cover,
            widthPx.roundToInt(),
            heightPx.roundToInt(),
            colors.primary,
            colors.secondary,
        ) {
            val image = cover
            val w = widthPx.roundToInt()
            val h = heightPx.roundToInt()
            value = if (image == null || w <= 0 || h <= 0) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    runCatching {
                        bakeFluidCover(image, w, h, w.toFloat(), colors.primary, colors.secondary).asImageBitmap()
                    }.getOrNull()
                }
            }
        }

        val shapes = remember(seed) { generateShapes() }
        val particles = remember(seed) { generateParticles() }
        val audio = remember { GeometricAudio() }
        var clock by remember { mutableFloatStateOf(0f) }

        LaunchedEffect(paused, seed) {
            var lastNanos = 0L
            while (!paused) {
                withFrameNanos { now ->
                    if (lastNanos != 0L) {
                        val dt = ((now - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.05f)
                        clock += dt
                        audio.step(dt, resolveMonetAudioSignal(frames?.value))
                    }
                    lastNanos = now
                }
            }
        }

        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            if (useCoverColorBg) {
                if (baked != null) {
                    drawImage(
                        image = baked!!,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                        alpha = coverAlpha.value,
                    )
                } else {
                    // 没有封面（或仍在烘焙）：0.8 不透明主题底色垫底。
                    drawRect(color = colors.background, alpha = 0.8f)
                }
            }

            // 主题底色层：封面色彩开启时按 backgroundOpacity 变薄，否则全不透明。
            drawRect(
                color = colors.background,
                alpha = if (useCoverColorBg) preferences.backgroundOpacity.coerceIn(0f, 1f) else 1f,
            )

            val time = clock % 10_000_000f
            val densityScale = density.density
            if (!preferences.disableGeometricBackground) {
                shapes.forEach { shape ->
                    drawGeometricShape(
                        shape = shape,
                        colors = colors,
                        time = time,
                        audio = audio,
                        lyricsIcons = lyricsIcons,
                        density = densityScale,
                    )
                }
                particles.forEach { particle ->
                    drawGeometricParticle(particle, colors, time, densityScale)
                }
            }
            if (!preferences.disableVignette) {
                drawRect(
                    brush = Brush.radialGradient(
                        0f to Color.Transparent,
                        0.4f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.6f),
                        center = Offset(w / 2f, h / 2f),
                        radius = kotlin.math.hypot(w / 2f, h / 2f),
                    ),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 图形 / 粒子生成（对齐几何层 useMemo 的随机规则）
// ---------------------------------------------------------------------------

private enum class ShapeType { CIRCLE, SQUARE, TRIANGLE, CROSS }

private data class BackgroundShape(
    val id: Int,
    val type: ShapeType,
    val iconSlot: Float?,
    val initialX: Float,
    val initialY: Float,
    val size: Float,
    val duration: Float,
    val delay: Float,
    val opacity: Float,
    val reverse: Boolean,
    val filled: Boolean,
    val initialRotation: Float,
)

private data class BackgroundParticle(
    val id: Int,
    val size: Float,
    val left: Float,
    val top: Float,
    val opacity: Float,
    val duration: Float,
    val delay: Float,
)

private fun generateShapes(): List<BackgroundShape> {
    val random = Random.Default
    val types = ShapeType.entries
    var iconSlots = 0
    return List(15) { index ->
        val iconSlot = if (iconSlots < 6 && random.nextFloat() > 0.7f) {
            iconSlots += 1
            random.nextFloat()
        } else {
            null
        }
        BackgroundShape(
            id = index,
            type = types[random.nextInt(types.size)],
            iconSlot = iconSlot,
            initialX = random.nextFloat() * 100f,
            initialY = random.nextFloat() * 100f,
            size = 40f + random.nextFloat() * 100f,
            duration = if (iconSlot != null) 20f + random.nextFloat() * 20f else 30f + random.nextFloat() * 30f,
            delay = random.nextFloat() * 5f,
            opacity = 0.11f + random.nextFloat() * 0.08f,
            reverse = random.nextFloat() > 0.5f,
            filled = random.nextFloat() < 0.3f,
            initialRotation = random.nextFloat() * 360f,
        )
    }
}

private fun generateParticles(): List<BackgroundParticle> {
    val random = Random.Default
    return List(20) { index ->
        BackgroundParticle(
            id = index,
            size = random.nextFloat() * 4f + 1f,
            left = random.nextFloat() * 100f,
            top = random.nextFloat() * 100f,
            opacity = random.nextFloat() * 0.3f,
            duration = 15f + random.nextFloat() * 20f,
            delay = random.nextFloat() * 10f,
        )
    }
}

// ---------------------------------------------------------------------------
// 音频弹性（stiffness 300 / damping 30）→ 缩放 [10,200] → [0.95,1.45]
// ---------------------------------------------------------------------------

private class GeometricAudio {
    private val values = FloatArray(6)
    private val velocities = FloatArray(6)
    val scales = FloatArray(6) { 0.95f }

    fun step(dt: Float, signal: dev.folia.player.ui.player.monet.MonetAudioSignal?) {
        val targets = floatArrayOf(
            signal?.bands?.getOrNull(0) ?: 0f,
            signal?.bands?.getOrNull(1) ?: 0f,
            signal?.bands?.getOrNull(2) ?: 0f,
            signal?.bands?.getOrNull(3) ?: 0f,
            signal?.bands?.getOrNull(4) ?: 0f,
            signal?.power ?: 0f,
        )
        for (i in 0 until 6) {
            val stiffness = 300f
            val damping = 30f
            val accel = -stiffness * (values[i] - targets[i]) - damping * velocities[i]
            velocities[i] += accel * dt
            values[i] = (values[i] + velocities[i] * dt).coerceIn(0f, 255f)
            val normalized = ((values[i] - 10f) / 190f).coerceIn(0f, 1f)
            scales[i] = 0.95f + normalized * 0.5f
        }
    }

    fun scale(key: Int): Float = scales[key]
}

private fun loopProgress(time: Float, delay: Float, duration: Float): Float {
    val local = time - delay
    if (local <= 0f || duration <= 0f) return 0f
    return (local % duration) / duration
}

private fun easeInOut(t: Float): Float = t * t * (3f - 2f * t)

private fun motionScale(shape: BackgroundShape, audio: GeometricAudio): Float = when (shape.type) {
    ShapeType.CIRCLE -> audio.scale(0)
    ShapeType.SQUARE -> audio.scale(1)
    ShapeType.TRIANGLE -> audio.scale(2)
    ShapeType.CROSS -> audio.scale(4)
}

private fun DrawScope.drawGeometricShape(
    shape: BackgroundShape,
    colors: FoliaColors,
    time: Float,
    audio: GeometricAudio,
    lyricsIcons: List<String>,
    density: Float,
) {
    val dir = if (shape.reverse) -1f else 1f
    val p = loopProgress(time, shape.delay, shape.duration)
    val half = if (p < 0.5f) p * 2f else (1f - p) * 2f
    val tx = (-15f + 30f * half) * dir * density
    val ty = (30f - 60f * half) * dir * density
    val rotation = shape.initialRotation + 180f * half

    val px = size.width * shape.initialX / 100f + tx
    val py = size.height * shape.initialY / 100f + ty
    val side = shape.size * density
    val center = Offset(px + side / 2f, py + side / 2f)

    // 图标位：主题有图标时用 lucide 图标代替图形面。
    val iconName = shape.iconSlot?.let { slot ->
        if (lyricsIcons.isEmpty()) null else lyricsIcons[(slot * lyricsIcons.size).toInt().coerceIn(0, lyricsIcons.size - 1)]
    }
    val iconPath = iconName?.let { HanabiLucide.path(it) }
    val hideFace = shape.iconSlot != null && lyricsIcons.isNotEmpty()

    val scale = motionScale(shape, audio)
    withTransform({
        translate(left = center.x, top = center.y)
        rotate(degrees = rotation, pivot = Offset.Zero)
        scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        translate(left = -center.x, top = -center.y)
    }) {
        if (!hideFace) {
            val face = colors.secondary
            val alpha = shape.opacity
            when (shape.type) {
                ShapeType.CIRCLE -> {
                    if (shape.filled) {
                        drawCircle(color = face.copy(alpha = alpha), radius = side / 2f, center = center)
                    } else {
                        drawCircle(
                            color = face.copy(alpha = alpha),
                            radius = side / 2f - 0.5f * density,
                            center = center,
                            style = Stroke(width = 1f * density),
                        )
                    }
                }
                ShapeType.SQUARE -> {
                    if (shape.filled) {
                        drawRect(color = face.copy(alpha = alpha), topLeft = Offset(px, py), size = Size(side, side))
                    } else {
                        drawRect(
                            color = face.copy(alpha = alpha),
                            topLeft = Offset(px + 0.5f * density, py + 0.5f * density),
                            size = Size(side - 1f * density, side - 1f * density),
                            style = Stroke(width = 1f * density),
                        )
                    }
                }
                ShapeType.TRIANGLE -> {
                    val path = Path().apply {
                        moveTo(px + side * 0.5f, py)
                        lineTo(px, py + side)
                        lineTo(px + side, py + side)
                        close()
                    }
                    drawPath(path, color = face.copy(alpha = alpha))
                }
                ShapeType.CROSS -> {
                    val path = Path().apply {
                        fun pt(x: Float, y: Float) = Offset(px + side * x / 100f, py + side * y / 100f)
                        val pts = listOf(
                            20f to 0f, 0f to 20f, 30f to 50f, 0f to 80f, 20f to 100f, 50f to 70f,
                            80f to 100f, 100f to 80f, 70f to 50f, 100f to 20f, 80f to 0f, 50f to 30f,
                        )
                        pts.forEachIndexed { index, (x, y) ->
                            val o = pt(x, y)
                            if (index == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
                        }
                        close()
                    }
                    drawPath(path, color = face.copy(alpha = alpha))
                }
            }
        }
    }

    if (shape.iconSlot != null && hideFace && iconPath != null) {
        // 图标脉冲：duration*0.5 秒一轮，0 → opacity*3 → 0；缩放走 vocal 通道。
        val pulse = loopProgress(time, shape.delay, shape.duration * 0.5f)
        val peak = (shape.opacity * 3f).coerceAtMost(1f)
        val iconAlpha = if (pulse < 0.5f) {
            peak * easeInOut(pulse * 2f)
        } else {
            peak * easeInOut((1f - pulse) * 2f)
        }
        val iconScale = audio.scale(3)
        val scaled = android.graphics.Path(iconPath)
        val matrix = android.graphics.Matrix()
        matrix.postScale(side / 24f, side / 24f)
        scaled.transform(matrix)
        val composePath = scaled.asComposePath()
        withTransform({
            translate(left = center.x, top = center.y)
            scale(scaleX = iconScale, scaleY = iconScale, pivot = Offset.Zero)
            translate(left = -center.x + px, top = -center.y + py)
        }) {
            drawPath(
                path = composePath,
                color = colors.secondary.copy(alpha = iconAlpha),
                style = Stroke(width = 1f * density),
            )
        }
    }
}

private fun DrawScope.drawGeometricParticle(
    particle: BackgroundParticle,
    colors: FoliaColors,
    time: Float,
    density: Float,
) {
    val p = loopProgress(time, particle.delay, particle.duration)
    val y = size.height * particle.top / 100f - 100f * density * p
    val x = size.width * particle.left / 100f
    val alpha = if (p < 0.5f) particle.opacity * (p / 0.5f) else particle.opacity * ((1f - p) / 0.5f)
    val radius = particle.size * density / 2f
    drawCircle(
        color = colors.accent.copy(alpha = alpha.coerceIn(0f, 1f)),
        radius = radius,
        center = Offset(x, y),
    )
}

// ---------------------------------------------------------------------------
// 封面流体烘焙（FluidBackground 小画布）
// ---------------------------------------------------------------------------

private const val FLUID_CANVAS_WIDTH = 320

/**
 * 把封面按 `object-cover`、缩放 1.5 倍后模糊，再叠上
 * `linear-gradient(to bottom right, primary, transparent, secondary)`（overlay 0.4）。
 * 输出宽度 320、高按容器比例；使用逐级减半再放大的缩放模糊（无 ctx.filter 的等价路径）。
 */
private fun bakeFluidCover(
    source: ImageBitmap,
    widthPx: Int,
    heightPx: Int,
    cssWidth: Float,
    primary: Color,
    secondary: Color,
): Bitmap {
    val w = FLUID_CANVAS_WIDTH
    val h = max(1, (FLUID_CANVAS_WIDTH * heightPx.toFloat() / widthPx).roundToInt())
    val src = source.asAndroidBitmap()

    // 1. 模糊封面（约等于 blur(40px * 1.5) 的缩放模糊）。
    val scale = max(w.toFloat() / src.width, h.toFloat() / src.height) * 1.5f
    val dw = src.width * scale
    val dh = src.height * scale
    val blurPx = (40f * 1.5f * w) / cssWidth.coerceAtLeast(1f)
    val baked = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(baked)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val left = (w - dw) / 2f
    val top = (h - dh) / 2f
    if (blurPx > 0.5f) {
        // 逐级减半再放大：每步只画缩小的中间图，最后放大回 w×h。
        var current: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(current).also { c ->
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            c.drawBitmap(src, Rect(0, 0, src.width, src.height), RectF(left, top, left + dw, top + dh), p)
        }
        val smallest = w / max(1f, blurPx * 2.5f)
        var sw = w
        var sh = h
        val sizes = ArrayList<Pair<Int, Int>>()
        while (sw / 2 >= smallest && sw > 2 && sh > 2) {
            sw = (sw + 1) / 2
            sh = (sh + 1) / 2
            sizes += sw to sh
        }
        val steps = sizes + sizes.dropLast(1).reversed() + listOf(w to h)
        for ((stepW, stepH) in steps) {
            val next = Bitmap.createBitmap(stepW, stepH, Bitmap.Config.ARGB_8888)
            val nc = Canvas(next)
            val np = Paint(Paint.FILTER_BITMAP_FLAG)
            nc.drawBitmap(
                current,
                Rect(0, 0, current.width, current.height),
                RectF(0f, 0f, stepW.toFloat(), stepH.toFloat()),
                np,
            )
            if (current != baked) current.recycle()
            current = next
        }
        canvas.drawBitmap(current, 0f, 0f, paint)
        if (current != baked) current.recycle()
    } else {
        canvas.drawBitmap(src, Rect(0, 0, src.width, src.height), RectF(left, top, left + dw, top + dh), paint)
    }

    // 2. 对角渐变（overlay 0.4）。
    val diagonal = kotlin.math.hypot(w.toFloat(), h.toFloat())
    val half = (w * h) / diagonal
    val dx = (h / diagonal) * half
    val dy = (w / diagonal) * half
    val cx = w / 2f
    val cy = h / 2f
    val primaryArgb = primary.toArgb()
    val secondaryArgb = secondary.toArgb()
    val gradient = LinearGradient(
        cx - dx, cy - dy, cx + dx, cy + dy,
        intArrayOf(
            withAlpha(primaryArgb, 1f),
            withAlpha(primaryArgb, 0f),
            withAlpha(secondaryArgb, 0f),
            withAlpha(secondaryArgb, 1f),
        ),
        floatArrayOf(0f, 0.5f, 0.5f, 1f),
        Shader.TileMode.CLAMP,
    )
    val overlay = Paint(Paint.ANTI_ALIAS_FLAG)
    overlay.shader = gradient
    overlay.alpha = (0.4f * 255f).roundToInt()
    overlay.xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), overlay)
    return baked
}

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (argb and 0xFFFFFF)
}
