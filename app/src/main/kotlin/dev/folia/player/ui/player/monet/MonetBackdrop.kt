package dev.folia.player.ui.player.monet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.Track
import dev.folia.domain.visuals.MonetDrift
import dev.folia.domain.visuals.MonetDriftPose
import dev.folia.player.integration.RemoteCoverLoader
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 莫奈（Monet）播放页背景层 —— 对应上游 `backgrounds/monet/MonetBackgroundLayer.tsx`。
 *
 * 视觉构成（自上而下）：
 *  1. 主题底色 + 强调色 / 主色的对角渐变兜底；
 *  2. 封面图（对角分割到左侧，半屏渐变布局）或整幅铺满（整幅布局）；
 *  3. 缓慢漂移（[MonetDrift] 240s 轨道，Compose 里按进度取姿态，不逐帧算噪声）；
 *  4. 斜线二分：左图右渐变的边界是一条斜线（莫奈的招牌），边缘用渐变柔化；
 *  5. 强调色径向光斑 + 可读性渐变（把右侧压暗，保证歌词/控件可读）。
 *
 * [frame] 是**智能动感的预留入参**：本轮 [MonetVisuals.beatReactive] 为 false 时完全不读它；
 * 后续打开动感模式，只需让 `beatIntensity` 生效、把拍包络混进漂移强度即可，不必改这个组件。
 */
@Composable
fun MonetBackdrop(
    cover: ImageBitmap?,
    colors: FoliaColors = FoliaTheme.colors,
    visuals: MonetVisuals = MonetVisuals.DEFAULT,
    /**
     * 智能动感的实时频谱。传 [androidx.compose.runtime.State] 而不是解包后的值：
     * 背景在绘制阶段读它，每帧只重绘这一层，不会把播放页整棵树重组。
     */
    frames: State<RealtimeFrame>? = null,
    /** 用户在设置里挑的自定义背景图；非空时优先于 [cover]。 */
    customImage: ImageBitmap? = null,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    // 自定义图优先：它代表用户明确选择的「这张画面」，封面只是默认值。
    val image = customImage ?: cover

    // 漂移轨道只按用户设的强度构建；拍点是在绘制时叠上去的（见下），
    // 这样改拍点强度不必重建整条轨道。
    val strength = visuals.backgroundDriftStrength.coerceIn(0f, 1f)
    val driftEnabled = visuals.backgroundDriftEnabled && !reducedMotion && strength > 0f

    val track = MonetDrift.build(if (driftEnabled) strength else 0f)

    // 只读态：在绘制阶段读 animate 的 State，避免每帧触发整层重组。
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
        // 智能动感：拍包络给画面一点上浮与放大。只在绘制阶段读 frames，不触发重组。
        val beat = if (visuals.beatReactive) {
            (frames?.value?.beatEnvelope ?: 0f) * visuals.beatIntensity
        } else {
            0f
        }
        val basePose = if (driftEnabled) track.poseAt(progress()) else MonetDriftPose(0f, 0f, track.minScale)
        val pose = if (beat > 0f) {
            basePose.copy(
                translateYPercent = basePose.translateYPercent - 3.0f * beat,
                scale = basePose.scale * (1f + 0.08f * beat),
            )
        } else {
            basePose
        }

        // 1. 主题底色
        drawRect(color = colors.background)
        // 1b. 对角渐变兜底（无封面 / 封面未加载时可见）
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    colors.accent.copy(alpha = 0.22f),
                    colors.background.copy(alpha = 0.96f),
                    colors.primary.copy(alpha = 0.18f),
                ),
                start = Offset.Zero,
                end = Offset(w, h),
            ),
        )

        if (image != null) {
            // 横屏只有一条斜切会把画面切成两半，右侧还要放封面卡——横屏一律整幅铺满，
            // 再用左侧压暗保证歌词可读（竖屏才按用户选的布局走）。
            val landscape = w > h
            when {
                landscape -> {
                    drawMonetCover(image, pose, areaTopLeft = Offset.Zero, areaSize = Size(w, h), alpha = 1f)
                    drawLandscapeReadability(colors, w, h)
                }

                visuals.backgroundLayout == MonetBackgroundLayout.FULL_OVERLAY -> {
                    drawMonetCover(image, pose, areaTopLeft = Offset.Zero, areaSize = Size(w, h), alpha = 1f)
                    drawReadability(colors, w, h)
                }

                else -> {
                    // 斜线二分：左图右渐变，边界从 66% 顶部斜到 50% 底部。
                    val splitTop = w * 0.66f
                    val splitBottom = w * 0.50f

                    // 整幅先画封面（不裁切，避免硬边），再用「对角楔形」把它向右淡出。
                    drawMonetCover(
                        image, pose,
                        areaTopLeft = Offset.Zero,
                        areaSize = Size(w, h),
                        alpha = 1f,
                        offsetXPercent = visuals.backgroundHalfPaneOffsetX,
                    )
                    val rightWedge = Path().apply {
                        moveTo(splitTop, 0f)
                        lineTo(w, 0f)
                        lineTo(w, h)
                        lineTo(splitBottom, h)
                        close()
                    }
                    // 渐变要**沿二分线的法线**铺：等值线平行于二分线，裁切边缘处正好是
                    // alpha=0，边界不会显出一条硬线。若用纯水平渐变，斜边落在渐变中段，
                    // 画面里就会出现一道「竖着切一刀」的暗边。
                    val splitMid = Offset((splitTop + splitBottom) / 2f, h / 2f)
                    clipPath(rightWedge) {
                        drawRect(
                            brush = Brush.linearGradient(
                                colorStops = arrayOf(
                                    0f to Color.Transparent,
                                    0.30f to colors.background.copy(alpha = 0.22f),
                                    0.68f to colors.background.copy(alpha = 0.68f),
                                    1f to colors.background.copy(alpha = 0.96f),
                                ),
                                start = splitMid,
                                end = Offset(w, h * 0.53f),
                            ),
                        )
                    }
                    // 强调色径向光斑
                    val glowCenter = Offset(w * 0.18f, h * 0.34f)
                    val glowRadius = w * 0.42f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to colors.accent.copy(alpha = 0.16f),
                            1f to Color.Transparent,
                            center = glowCenter,
                            radius = glowRadius,
                        ),
                        radius = glowRadius,
                        center = glowCenter,
                    )
                    drawReadability(colors, w, h)
                }
            }

            if (visuals.backgroundStreaksEnabled) {
                drawMonetStreaks(w, h)
            }
        }
    }
}

/** 右侧可读性渐变：越靠右越压深，保证歌词与右侧面板的文字对比。 */
private fun DrawScope.drawReadability(colors: FoliaColors, w: Float, h: Float) {
    drawRect(
        brush = Brush.horizontalGradient(
            colorStops = arrayOf(
                // 左侧是歌词列：浅色字压在浅色画面上会糊，这里给一层薄墨，
                // 但只到 0.24 —— 再深就把整幅封面变成了暗色底板。
                0f to colors.background.copy(alpha = 0.24f),
                0.28f to colors.background.copy(alpha = 0.34f),
                0.64f to colors.background.copy(alpha = 0.64f),
                1f to colors.background.copy(alpha = 0.88f),
            ),
            startX = 0f,
            endX = w,
        ),
    )
    // 上下轻压：竖屏的字幕在 55% 高度，但滚动的上下行会擦到边缘，压一点更稳。
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0f to colors.background.copy(alpha = 0.20f),
                0.16f to Color.Transparent,
                0.82f to Color.Transparent,
                1f to colors.background.copy(alpha = 0.28f),
            ),
        ),
    )
}

/**
 * 横屏可读性：左侧文字列压暗、上下边缘轻压。
 *
 * 横屏是整幅铺满，若沿用竖屏「右重左轻」的渐变，右侧封面卡所在的画面会被压暗，
 * 而左侧歌词反而没有足够的底衬。这里反过来：左深右透。
 */
private fun DrawScope.drawLandscapeReadability(colors: FoliaColors, w: Float, h: Float) {
    drawRect(
        brush = Brush.horizontalGradient(
            colorStops = arrayOf(
                0f to colors.background.copy(alpha = 0.62f),
                0.34f to colors.background.copy(alpha = 0.30f),
                0.60f to Color.Transparent,
            ),
            startX = 0f,
            endX = w,
        ),
    )
    drawRect(
        brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0f to colors.background.copy(alpha = 0.42f),
                0.24f to Color.Transparent,
                0.76f to Color.Transparent,
                1f to colors.background.copy(alpha = 0.38f),
            ),
        ),
    )
}

/**
 * 竖条状的「笔触」纹理，模拟莫奈油画的刷痕。
 *
 * 早先是一整屏等长、等距的竖线，暗底上看起来像百叶窗而不是颜料。
 * 现在每根笔触拆成两段不等高的细条、透明度压到几乎只在大面积上才看得出来，
 * 并且全部由 `sin` 确定性生成——同一帧稳定、不闪，也不用随机数。
 */
private fun DrawScope.drawMonetStreaks(w: Float, h: Float) {
    val count = 34
    for (i in 0 until count) {
        val t = i / count.toFloat()
        val a = sin(i * 12.9898f) * 0.5f + 0.5f
        val b = sin(i * 4.1414f + 1.7f) * 0.5f + 0.5f
        val x = w * (t + (a - 0.5f) * 0.014f)
        val strokeW = w / count * (0.10f + 0.10f * b)
        val top = -h * 0.10f + h * 0.12f * b
        val strokeH = h * (0.46f + 0.44f * a)
        drawRect(
            color = Color.White.copy(alpha = 0.004f + 0.006f * a),
            topLeft = Offset(x, top),
            size = Size(strokeW, strokeH),
        )
        drawRect(
            color = Color.White.copy(alpha = 0.003f + 0.004f * b),
            topLeft = Offset(x + strokeW * 0.55f, top + strokeH * 0.72f),
            size = Size(strokeW * 0.65f, h * 0.26f),
        )
    }
}

/**
 * 把封面按「居中裁切 + 漂移变换」画进目标区域。
 *
 * @param offsetXPercent 额外的水平位移（半屏图偏移），以区域宽度的百分比计。
 */
private fun DrawScope.drawMonetCover(
    image: ImageBitmap,
    pose: MonetDriftPose,
    areaTopLeft: Offset,
    areaSize: Size,
    alpha: Float,
    offsetXPercent: Float = 0f,
) {
    val fitScale = max(areaSize.width / image.width, areaSize.height / image.height)
    val scale = fitScale * pose.scale
    val drawW = image.width * scale
    val drawH = image.height * scale

    val centerX = areaTopLeft.x + areaSize.width / 2f +
        areaSize.width * (pose.translateXPercent + offsetXPercent * 0.5f) / 100f
    val centerY = areaTopLeft.y + areaSize.height / 2f +
        areaSize.height * pose.translateYPercent / 100f
    val left = centerX - drawW / 2f
    val top = centerY - drawH / 2f

    drawImage(
        image = image,
        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
        dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

/**
 * 加载一首歌的封面为 [ImageBitmap]。在线歌走远端，本地歌走 MediaStore。
 *
 * 只在这一层做，播放页其它地方不重复拼「在线优先 + 本地回落」的分支。
 */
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
                val coverUrl = t.coverUrl
                val bitmap = if (!coverUrl.isNullOrBlank()) {
                    RemoteCoverLoader.load(coverUrl, sizePx)
                } else {
                    loadCover(t.albumId, sizePx)
                }
                bitmap?.asImageBitmap()
            }
        }
    }
    return state
}

/**
 * 加载用户选的自定义背景图（相册 URI）。
 *
 * 按最长边降采样到 [maxPx]：背景是铺满整屏的底图，再高也看不出来，
 * 但一张 4000px 的原图进 Bitmap 就是 60 MB，横屏切回来很容易 OOM。
 */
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
