package dev.folia.player.ui.player.lyric

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.PendoloGearDecor
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.domain.model.WordColor
import dev.folia.domain.lyrics.pendolo.PendoloBeatFx
import dev.folia.domain.lyrics.tempera.TemperaDrumHits
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 时计（上游 `pendolo/VisualizerPendolo.tsx` + `pendoloGeometry.ts` + `pendoloClockworkDraw2d.ts`）。
 *
 * 取的是上游**Canvas2D 回退**那条路径（`pendoloClockworkDraw2d.ts`），因为 GLES 版只是把同一套齿轮
 * 几何换成着色器画，几何公式完全一致：
 *  - 轮心 `centerX = width * wheelCenterX`（默认 0，贴着左边缘）、`centerY = height * 0.5`；
 *  - 弧半径 `baseRadius = min(width, height) * arcRadius`（默认 0.42），歌词环再外扩
 *    `min(w,h)*0.06`（`VisualizerPendolo.tsx:375-377`）；
 *  - 9 句可见，`angleStep = arcAngleDeg(100°) / (9-1) = 12.5°`，只画右半圆 `|angle| < 90°`
 *    （`pendoloGeometry.ts:47-92`）；
 *  - 每句 alpha `max(0.12, cos(angle*0.75)^2.5 * (1-absDist*0.18))`，
 *    焦点句 scale 1.25、其余 `max(0.7, 1-absDist*0.08)`。
 *
 * **转动**（你特别要的点）：
 *  - 换行时 `targetLineIndex` 变化，`tickSpring`（stiffness 180*snappiness、damping
 *    (18+4/snappiness)、mass 0.8）用 spring 追过去，轨道旋转
 *    `-(spring-target)*angleStep`，所以整条弧**棘轮式**地跳一格再回弹（`VisualizerPendolo.tsx:355-451`）；
 *  - 每句文字自己再转 `angle*0.35`（rail 转 angle、文字反向补偿 0.65），避免倒字；
 *  - 齿轮 `escapementAngle = spring * angleStep`，主齿轮 / 中心轮 / 行星轮一起转；
 *  - 秒轮每秒进一格（2π/15 牙距，spring 92 / 阻尼 13），摆轮相位
 *    `phase += dt*(2.8 + bass*3.5)`，游丝按 `sin(phase)*0.15` 摆（`pendoloClockworkMotion.ts:107-152`）。
 */
@Composable
internal fun PendoloLyrics(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    settings: LyricStyleSettings,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    fontFamily: FontFamily,
    wordColors: List<WordColor> = emptyList(),
    /** 智能动感 `pendolo.drumhead` 效果强度 0..2，0 表示关闭。 */
    beatStrength: Float = 0f,
    /** 整曲鼓点时间线：表盘当鼓面（底鼓鼓起、军鼓倾、镲片亮刻度）。 */
    drumHits: TemperaDrumHits? = null,
    /** 当前曲目封面（表盘显示专辑封面用）。 */
    coverImage: ImageBitmap? = null,
    quality: LyricRenderQuality = LyricRenderQuality.DEFAULT,
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }
    if (widthPx <= 0 || heightPx <= 0) return

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 48)
    val widthDp = widthPx / density.density
    val heightDp = heightPx / density.density
    val densityScale = density.density

    // 上游 `DEFAULT_PENDOLO_TUNING`：wheelCenterX=0、wheelCenterY=0.5、arcRadius=0.42、arcAngleDeg=100。
    val mirrored = settings.pendoloMirrorLayout
    val centerX = if (mirrored) {
        widthDp * (1f - settings.pendoloWheelCenterX)
    } else {
        widthDp * settings.pendoloWheelCenterX
    }
    val sideSign = if (mirrored) -1f else 1f
    val centerY = heightDp * settings.pendoloWheelCenterY.coerceIn(0.2f, 0.8f)
    val baseRadius = min(widthDp, heightDp) * settings.pendoloArcRadius
    val lyricRadius = baseRadius + min(widthDp, heightDp) * 0.06f
    val maxItemX = centerX + sideSign * baseRadius
    val availableTextWidth = if (mirrored) {
        max(140f, min(widthDp * 0.46f, maxItemX - 48f))
    } else {
        max(140f, min(widthDp * 0.46f, widthDp - maxItemX - 48f))
    }

    val arcRad = (settings.pendoloArcAngleDeg * PI / 180f).toFloat()
    val stepRad = arcRad / 8f
    val stepDeg = stepRad * 180f / PI.toFloat()

    // 棘轮：spring(180*snappiness / (18+4/snappiness) / mass 0.8)。
    val snappiness = settings.pendoloTickSnappiness.coerceIn(0.5f, 2f)
    val tickStiffness = 180f * snappiness
    val tickDamping = 18f + 4f / snappiness
    val tickDampingRatio = (tickDamping / (2f * kotlin.math.sqrt(tickStiffness * 0.8f))).coerceIn(0.1f, 1f)
    val animIndex by animateFloatAsState(
        targetValue = index.toFloat(),
        animationSpec = spring(
            dampingRatio = tickDampingRatio,
            stiffness = tickStiffness,
        ),
        label = "pendoloTick",
    )

    // 强度档（`pendoloMotionProfile.ts`）
    val (balanceSpeed, balanceAmp, springMul, dampMul) = when (intensity) {
        AnimationIntensity.CALM -> Quad(0.72f, 0.58f, 0.72f, 1.2f)
        AnimationIntensity.CHAOTIC -> Quad(1.3f, 1.42f, 1.3f, 0.84f)
        else -> Quad(1f, 1f, 1f, 1f)
    }

    val activeScale = settings.pendoloActiveScale.coerceIn(1f, 1.6f)
    val focalSize = 28f * visuals.fontScale
    val otherSize = 22f * visuals.fontScale

    val focalStyle = remember(focalSize, fontFamily) {
        TextStyle(fontFamily = fontFamily, fontSize = focalSize.sp, fontWeight = FontWeight.Normal, lineHeight = (focalSize * 1.2f).sp)
    }
    val otherStyle = remember(otherSize, fontFamily) {
        TextStyle(fontFamily = fontFamily, fontSize = otherSize.sp, fontWeight = FontWeight.Normal, lineHeight = (otherSize * 1.2f).sp)
    }

    // 行块高度：一律按焦点态（28sp、宽 availableTextWidth/1.25）测量并 ×1.25 预留，
    // 防止放大瞬间行间重叠（`VisualizerPendolo.tsx:458-489`）。
    val lineBlockHeights = remember(lines, availableTextWidth, focalSize, fontFamily, densityScale, activeScale) {
        val measureWidthPx = (availableTextWidth / activeScale * densityScale).toInt().coerceAtLeast(1)
        FloatArray(lines.size) { i ->
            val layout = measurer.measure(
                text = lines[i].text,
                style = TextStyle(
                    fontFamily = fontFamily,
                    fontSize = focalSize.sp,
                    fontWeight = FontWeight.Normal,
                    lineHeight = (focalSize * 1.2f).sp,
                ),
                maxLines = 4,
                softWrap = true,
                constraints = Constraints(maxWidth = measureWidthPx),
            )
            layout.size.height * activeScale
        }
    }

    // 秒轮与摆轮状态跨帧保留。
    val motion = remember(lines) { PendoloSim() }
    val lastMs = remember(lines) { longArrayOf(0L) }
    // 可见句子的排版结果缓存（句下标 + 是否焦点 + 折行宽度）：每帧十几句文字全部重走
    // TextMeasurer 的 key 计算/约束比较太浪费，命中后直接 drawText。
    val layoutCache = remember(
        lines, availableTextWidth, focalStyle, otherStyle, densityScale, measurer,
        wordColors, visuals.keywordColoringEnabled,
    ) {
        HashMap<Long, androidx.compose.ui.text.TextLayoutResult>(64)
    }

    LyricQualityCanvas(quality = quality, modifier = Modifier.fillMaxSize()) {
        val now = clock.value
        if (lastMs[0] == 0L) lastMs[0] = now
        val dt = ((now - lastMs[0]) / 1000f).coerceIn(1f / 240f, 0.05f)
        lastMs[0] = now

        // 摆轮相位：`phase += dt * (2.8 + bass*3.5)`；无低频输入时取 2.8。
        motion.phase += dt * 2.8f * balanceSpeed
        val bassOsc = sin(motion.phase) * 0.15f * balanceAmp

        // 秒轮：每秒进一格（2π/15），spring 92 / 阻尼 13。
        motion.secondElapsed += dt
        val completed = floor(motion.secondElapsed).toInt()
        if (completed > 0) {
            motion.secondStep += completed
            motion.secondElapsed -= completed
        }
        val secondTarget = motion.secondStep * (2f * PI.toFloat() / 15f)
        motion.secondVelocity += (secondTarget - motion.secondAngle) * 92f * springMul * dt
        motion.secondVelocity *= exp(-13f * dampMul * dt)
        motion.secondAngle += motion.secondVelocity * dt

        val escapement = animIndex * stepRad * springMul

        val cx = centerX * densityScale
        val cy = centerY * densityScale
        val r = baseRadius * densityScale

        // 智能动感 `pendolo.drumhead`：表盘当鼓面（按当前时间从鼓点表重算包络，可安全拖动进度）。
        val drumFx = PendoloBeatFx.frame(drumHits, now / 1000.0, beatStrength)
        if (drumFx.glow > 0.005) {
            val haloR = r * 2.6f
            val haloColor = colors.accent.copy(alpha = (0.30 * drumFx.glow).toFloat().coerceIn(0f, 0.6f))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(haloColor, Color.Transparent),
                    center = Offset(cx, cy),
                    radius = haloR,
                ),
                radius = haloR,
                center = Offset(cx, cy),
            )
        }
        withTransform({
            translate(drumFx.shakeX.toFloat() * densityScale, drumFx.shakeY.toFloat() * densityScale)
            translate(drumFx.tiltPx.toFloat() * densityScale, 0f)
            translate(cx, cy)
            scale(drumFx.swellScale.toFloat(), drumFx.swellScale.toFloat())
            translate(-cx, -cy)
        }) {
        val showGearDecor = settings.pendoloShowGearDecor
        val showCenterGradient = settings.pendoloShowCenterGradient
        val showCover = settings.pendoloShowCoverOnWatchFace && coverImage != null
        if (showGearDecor == PendoloGearDecor.NONE && !showCenterGradient && !showCover) {
            // 与上游 `PendoloClockworkCanvas.tsx:503` 一致：三者全关时整个表盘都不画。
        } else {
            if (showCenterGradient) {
                // 中心暗色径向渐变（`pendoloClockworkDraw2d.ts:198-212`）：背景色 0.72→0.52→0.20→0。
                val gradientR = r * 1.65f
                val bg = colors.background
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0f to bg.copy(alpha = 0.72f),
                            0.35f to bg.copy(alpha = 0.52f),
                            0.7f to bg.copy(alpha = 0.20f),
                            1f to bg.copy(alpha = 0f),
                        ),
                        center = Offset(cx, cy),
                        radius = gradientR,
                    ),
                    radius = gradientR,
                    center = Offset(cx, cy),
                )
            }
            if (showCover) {
                // 表盘封面（`pendoloClockworkDraw2d.ts:214-232`）：圆裁剪、0.42×(完整?1:0.6)。
                val coverRadius = r * 0.88f
                val coverAlpha = 0.42f * (if (showGearDecor == PendoloGearDecor.FULL) 1f else 0.6f)
                val clip = Path().apply {
                    addOval(
                        androidx.compose.ui.geometry.Rect(
                            cx - coverRadius, cy - coverRadius, cx + coverRadius, cy + coverRadius,
                        ),
                    )
                }
                clipPath(clip) {
                    drawImage(
                        image = coverImage!!,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(coverImage.width, coverImage.height),
                        dstOffset = IntOffset((cx - coverRadius).toInt(), (cy - coverRadius).toInt()),
                        dstSize = IntSize((coverRadius * 2f).toInt(), (coverRadius * 2f).toInt()),
                        alpha = coverAlpha,
                    )
                }
            }
            if (showGearDecor != PendoloGearDecor.NONE) {
                if (settings.pendoloEnableLineGlow) {
                    // 上游用 CSS drop-shadow（0 0 4px 0.65 + 0 0 12px 0.3）；2D 画布等价画一圈柔和外晕。
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.accent.copy(alpha = 0.16f),
                                colors.accent.copy(alpha = 0.06f),
                                Color.Transparent,
                            ),
                            center = Offset(cx, cy),
                            radius = r * 1.2f,
                        ),
                        radius = r * 1.2f,
                        center = Offset(cx, cy),
                    )
                }
                drawPendoloClockwork(
                    centerX = cx,
                    centerY = cy,
                    baseRadius = r,
                    lyricRadius = lyricRadius * densityScale,
                    escapementAngle = escapement,
                    phase = motion.phase,
                    bassOscillation = bassOsc,
                    secondGearAngle = motion.secondAngle,
                    colors = colors,
                    densityScale = densityScale,
                    tickLight = drumFx.tickLight.toFloat(),
                    showGearDecor = showGearDecor,
                )
            }
        }

        // 歌词：以整数句为锚构建防重叠角度表（`pendoloGeometry.ts:63-79`）：
        // spacing = max(angleStep, (前行高+当前行高+24) / (2*lyricRingRadius))，向两侧累加；
        // 棘轮过渡表现为整条轨道绕轮心的刚体旋转 —— 屏幕角度 = spread_i + (index-animIndex)*step。
        val rRing = lyricRadius * densityScale
        val spread = FloatArray(lines.size)
        val windowStart = max(0, index - 8)
        val windowEnd = min(lines.size - 1, index + 8)
        for (i in index + 1..windowEnd) {
            val spacing = max(
                stepRad,
                (lineBlockHeights[i - 1] + lineBlockHeights[i] + 24f * densityScale) / (2f * rRing),
            )
            spread[i] = spread[i - 1] + spacing
        }
        for (i in index - 1 downTo windowStart) {
            val spacing = max(
                stepRad,
                (lineBlockHeights[i + 1] + lineBlockHeights[i] + 24f * densityScale) / (2f * rRing),
            )
            spread[i] = spread[i + 1] - spacing
        }
        for (i in windowStart..windowEnd) {
            val line = lines[i]
            val angleRad = spread[i] + (index - animIndex) * stepRad
            if (abs(angleRad) >= PI.toFloat() / 2f) continue
            val isFocal = i == index
            val dist = abs(i - index)
            // alpha 按静态 spread 角算（上游 rawAngle 不含 rail 旋转），过渡中不闪变
            val alpha = max(0.12f, cos(spread[i] * 0.75f).pow(2.5f) * (1f - dist * 0.18f))
            val scale = if (isFocal) activeScale else max(0.7f, 1f - dist * 0.08f)
            val x = centerX + sideSign * lyricRadius * cos(angleRad)
            val y = centerY + lyricRadius * sin(angleRad)
            val style = if (isFocal) focalStyle else otherStyle
            val textWidth = availableTextWidth / scale
            // 命中词色的词直接用词色显示（未命中用主题基字色），整句也是多色排版。
            val coloredText = wordColoredLine(
                text = line.text,
                baseColor = colors.primary,
                wordColors = wordColors,
                enabled = visuals.keywordColoringEnabled,
                alpha = (alpha.coerceIn(0f, 1f)) * (if (isFocal) 1f else 0.75f),
            )

            val maxWidthPx = (textWidth * densityScale).toInt()
            val layoutKey = (i.toLong() shl 34) or
                ((maxWidthPx.toLong() and 0x1FFFFFFFL) shl 1) or
                (if (isFocal) 1L else 0L)
            drawPendoloLine(
                measurer = measurer,
                style = style,
                text = coloredText,
                anchorX = x * densityScale,
                anchorY = y * densityScale,
                rotate = angleRad * 180f / PI.toFloat() * 0.35f,
                maxWidthPx = maxWidthPx,
                scale = scale,
                layoutCache = layoutCache,
                layoutKey = layoutKey,
                alignRight = mirrored,
            )
        }
        }
    }
}

private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)

private class PendoloSim {
    var phase = 0f
    var secondElapsed = 0f
    var secondStep = 0
    var secondAngle = 0f
    var secondVelocity = 0f
}

private fun DrawScope.drawPendoloLine(
    measurer: TextMeasurer,
    style: TextStyle,
    text: androidx.compose.ui.text.AnnotatedString,
    anchorX: Float,
    anchorY: Float,
    rotate: Float,
    maxWidthPx: Int,
    scale: Float,
    layoutCache: HashMap<Long, androidx.compose.ui.text.TextLayoutResult>,
    layoutKey: Long,
    alignRight: Boolean = false,
) {
    val layout = layoutCache[layoutKey] ?: measurer.measure(
        text = text,
        style = style,
        maxLines = 4,
        softWrap = true,
        constraints = Constraints(maxWidth = maxWidthPx.coerceAtLeast(1)),
    ).also {
        if (layoutCache.size > 192) layoutCache.clear()
        layoutCache[layoutKey] = it
    }
    val h = layout.size.height.toFloat()
    withTransform({
        translate(anchorX, anchorY)
        rotate(rotate, Offset.Zero)
        scale(scale, scale, Offset.Zero)
    }) {
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(if (alignRight) -layout.size.width.toFloat() else 0f, -h / 2f),
            color = Color.Unspecified,
        )
    }
}

/**
 * 齿轮组，逐条对应上游 `drawPendoloClockwork2d`：
 * 同心圆 / 60 刻度 / 36 齿主轮 + 6 辐 + 双环 + 48 条日内瓦纹 + 12 铆钉 / 12 齿中心轮 /
 * 3 个行星轮 / 20 齿摆轮 + 游丝 / 24 齿传动轮 + 日内瓦纹 / 15 齿秒轮 / 10 齿惰轮 / 焦点轴线箭头。
 */
private fun DrawScope.drawPendoloClockwork(
    centerX: Float,
    centerY: Float,
    baseRadius: Float,
    lyricRadius: Float,
    escapementAngle: Float,
    phase: Float,
    bassOscillation: Float,
    secondGearAngle: Float,
    colors: FoliaColors,
    densityScale: Float,
    tickLight: Float = 0f,
    showGearDecor: PendoloGearDecor = PendoloGearDecor.SUBTLE,
) {
    // 调色板（`pendoloClockworkScene.ts:71-101`）：subtle 0.6 / full 1.0。
    val m = if (showGearDecor == PendoloGearDecor.FULL) 1f else 0.6f
    fun primary(a: Float) = colors.primary.copy(alpha = a * m)
    fun accent(a: Float) = colors.accent.copy(alpha = a * m)
    val hair = 1f * densityScale

    // 1. 同心参考圆
    listOf(0.30f, 0.60f, 0.85f, 1.15f, 1.40f).forEach { k ->
        drawCircle(
            color = primary(0.15f),
            radius = baseRadius * k,
            center = Offset(centerX, centerY),
            style = Stroke(width = hair),
        )
    }

    // 2. 60 个刻度（每 5 个为主刻度）
    for (i in 0 until 60) {
        val angle = i * (2f * PI.toFloat() / 60f) + escapementAngle * 0.2f
        val isMajor = i % 5 == 0
        val outer = baseRadius * 1.15f
        val len = (if (isMajor) 12f else 6f) * densityScale
        drawLine(
            color = if (isMajor) accent(0.35f + 0.55f * tickLight) else primary(0.15f + 0.35f * tickLight),
            start = Offset(centerX + outer * cos(angle), centerY + outer * sin(angle)),
            end = Offset(centerX + (outer + len) * cos(angle), centerY + (outer + len) * sin(angle)),
            strokeWidth = (if (isMajor) 1.5f else 1f) * densityScale,
        )
    }

    // 3. 主擒纵轮：36 齿，齿深 10
    drawGearTeeth(this, centerX, centerY, baseRadius + 8f * densityScale, 36, 10f * densityScale, escapementAngle, accent(0.58f), 2.2f * densityScale, accent(0.08f))
    drawSpokedWheel(this, centerX, centerY, baseRadius * 0.2f, baseRadius * 0.85f, 6, escapementAngle, primary(0.42f), 1.8f * densityScale)
    // 双环倒角
    drawCircle(primary(0.18f), baseRadius * 0.88f, Offset(centerX, centerY), style = Stroke(0.8f * densityScale))
    drawCircle(primary(0.18f), baseRadius * 0.92f, Offset(centerX, centerY), style = Stroke(0.8f * densityScale))

    // 4. 48 条日内瓦纹（长短交替）
    rotate(escapementAngle * 180f / PI.toFloat(), pivot = Offset(centerX, centerY)) {
        for (i in 0 until 48) {
            val a = i * (2f * PI.toFloat() / 48f)
            val inner = if (i % 2 == 0) baseRadius * 0.62f else baseRadius * 0.62f + baseRadius * 0.21f * 0.3f
            drawLine(
                color = if (i % 2 == 0) primary(0.10f) else primary(0.07f),
                start = Offset(centerX + inner * cos(a), centerY + inner * sin(a)),
                end = Offset(centerX + baseRadius * 0.83f * cos(a), centerY + baseRadius * 0.83f * sin(a)),
                strokeWidth = 0.7f * densityScale,
            )
        }
    }

    // 5. 12 个铆钉
    for (i in 0 until 12) {
        val a = i * (2f * PI.toFloat() / 12f) + escapementAngle
        drawCircle(
            color = primary(0.25f),
            radius = 2.2f * densityScale,
            center = Offset(centerX + baseRadius * 0.96f * cos(a), centerY + baseRadius * 0.96f * sin(a)),
            style = Stroke(0.8f * densityScale),
        )
    }

    // 6. 中心太阳轮 12 齿 + 宝石
    drawGearTeeth(this, centerX, centerY, baseRadius * 0.22f, 12, 6f * densityScale, -escapementAngle * 2.5f, accent(0.72f), 2.1f * densityScale, null)
    drawJewel(this, centerX, centerY, 4.5f * densityScale, 2.5f * densityScale, accent(0.65f), accent(0.28f), 1.2f * densityScale, 0.8f * densityScale)

    // 7. 三个行星轮
    val orbitR = baseRadius * 0.52f
    val planetR = baseRadius * 0.16f
    for (p in 0 until 3) {
        val a = escapementAngle * 0.4f + p * (2f * PI.toFloat() / 3f)
        val px = centerX + orbitR * cos(a)
        val py = centerY + orbitR * sin(a)
        drawGearTeeth(this, px, py, planetR, 14, 5f * densityScale, -escapementAngle * 3f + p * 0.5f, primary(0.24f), 1.7f * densityScale, null)
        drawJewel(this, px, py, 3.5f * densityScale, 1.8f * densityScale, accent(0.65f), accent(0.28f), 1f * densityScale, 0.7f * densityScale)
    }

    // 8. 摆轮（左上）+ 游丝
    val balanceCx = centerX + baseRadius * 0.2f
    val balanceCy = centerY - baseRadius * 0.75f
    val balanceR = baseRadius * 0.28f
    drawGearTeeth(this, balanceCx, balanceCy, balanceR, 20, 7f * densityScale, phase * 0.1f, accent(0.72f), 2.1f * densityScale, accent(0.10f))
    drawCircle(primary(0.32f), balanceR * 0.52f, Offset(balanceCx, balanceCy), style = Stroke(1.8f * densityScale))
    drawHairspring(
        this, balanceCx, balanceCy, balanceR * 0.56f, balanceR * 0.88f, 3.5f,
        bassOscillation * 0.6f + phase * 0.1f * 0.3f, accent(0.30f), 0.8f * densityScale,
    )
    drawJewel(this, balanceCx, balanceCy, 3.5f * densityScale, 1.8f * densityScale, accent(0.65f), accent(0.28f), 1f * densityScale, 0.7f * densityScale)

    // 9. 传动轮（左下）24 齿 + 日内瓦纹
    val transCx = centerX + baseRadius * 0.32f
    val transCy = centerY + baseRadius * 0.78f
    val transR = baseRadius * 0.34f
    val transAngle = -escapementAngle * 1.4f
    drawGearTeeth(this, transCx, transCy, transR, 24, 7f * densityScale, transAngle, primary(0.42f), 1.8f * densityScale, null)
    drawSpokedWheel(this, transCx, transCy, transR * 0.25f, transR * 0.85f, 5, transAngle, primary(0.32f), 1.5f * densityScale)
    drawCircle(accent(0.65f), 3.5f * densityScale, Offset(transCx, transCy), style = Stroke(1f * densityScale))
    drawCircle(accent(0.28f), 1.8f * densityScale, Offset(transCx, transCy), style = Stroke(0.7f * densityScale))

    // 10. 秒轮（右下）15 齿
    val secondCx = centerX + baseRadius * 0.68f
    val secondCy = centerY + baseRadius * 0.76f
    val secondR = baseRadius * 0.16f
    drawGearTeeth(this, secondCx, secondCy, secondR, 15, 5f * densityScale, secondGearAngle, accent(0.58f), 1.8f * densityScale, accent(0.06f))
    drawSpokedWheel(this, secondCx, secondCy, secondR * 0.28f, secondR * 0.76f, 4, -secondGearAngle, primary(0.32f), 1.3f * densityScale)
    drawJewel(this, secondCx, secondCy, 2.8f * densityScale, 1.5f * densityScale, accent(0.65f), accent(0.28f), 0.8f * densityScale, 0.6f * densityScale)

    // 11. 惰轮
    val idlerCx = (transCx + secondCx) * 0.5f + baseRadius * 0.04f
    val idlerCy = (transCy + secondCy) * 0.5f - baseRadius * 0.02f
    val idlerR = baseRadius * 0.08f
    drawGearTeeth(this, idlerCx, idlerCy, idlerR, 10, 3.5f * densityScale, escapementAngle * 2.2f, primary(0.28f), 1.3f * densityScale, null)
    drawCircle(primary(0.18f), idlerR * 0.45f, Offset(idlerCx, idlerCy), style = Stroke(0.8f * densityScale))
    drawJewel(this, idlerCx, idlerCy, 2.2f * densityScale, 1.2f * densityScale, accent(0.65f), accent(0.28f), 0.7f * densityScale, 0.5f * densityScale)

    // 12. 焦点轴线 + 箭头
    val endR = lyricRadius - max(14f * densityScale, baseRadius * 0.025f)
    drawLine(
        color = accent(0.72f),
        start = Offset(centerX + baseRadius * 0.8f, centerY),
        end = Offset(centerX + endR, centerY),
        strokeWidth = 2f * densityScale,
        cap = StrokeCap.Round,
    )
    val arrowX = centerX + endR
    val arrow = Path().apply {
        moveTo(arrowX, centerY - 4f * densityScale)
        lineTo(arrowX + 8f * densityScale, centerY)
        lineTo(arrowX, centerY + 4f * densityScale)
        close()
    }
    drawPath(arrow, accent(0.72f))
}

/** 梯形齿（`pendoloClockworkDraw2d.ts:12-65`）。 */
private fun drawGearTeeth(
    scope: DrawScope,
    cx: Float,
    cy: Float,
    radius: Float,
    teeth: Int,
    depth: Float,
    rotation: Float,
    strokeColor: Color,
    lineWidth: Float,
    fillColor: Color?,
) {
    val innerR = radius - depth
    val outerR = radius
    val per = 2f * PI.toFloat() / teeth
    val path = Path()
    for (i in 0 until teeth) {
        val base = i * per
        val a0 = base - per * 0.22f
        val a1 = base - per * 0.12f
        val a2 = base + per * 0.12f
        val a3 = base + per * 0.22f
        val pts = floatArrayOf(
            innerR * cos(a0), innerR * sin(a0),
            outerR * cos(a1), outerR * sin(a1),
            outerR * cos(a2), outerR * sin(a2),
            innerR * cos(a3), innerR * sin(a3),
        )
        if (i == 0) path.moveTo(pts[0], pts[1]) else path.lineTo(pts[0], pts[1])
        path.lineTo(pts[2], pts[3])
        path.lineTo(pts[4], pts[5])
        path.lineTo(pts[6], pts[7])
    }
    path.close()
    with(scope) {
        withTransform({
            translate(cx, cy)
            rotate(rotation * 180f / PI.toFloat(), Offset.Zero)
        }) {
            if (fillColor != null) drawPath(path, fillColor)
            drawPath(path, strokeColor, style = Stroke(width = lineWidth))
        }
    }
}

/** 辐条轮 + 减重孔（`pendoloClockworkDraw2d.ts:68-113`）。 */
private fun drawSpokedWheel(
    scope: DrawScope,
    cx: Float,
    cy: Float,
    hubR: Float,
    rimR: Float,
    spokes: Int,
    rotation: Float,
    strokeColor: Color,
    lineWidth: Float,
) {
    with(scope) {
        withTransform({
            translate(cx, cy)
            rotate(rotation * 180f / PI.toFloat(), Offset.Zero)
        }) {
            drawCircle(strokeColor, hubR, Offset.Zero, style = Stroke(lineWidth))
            drawCircle(strokeColor, rimR, Offset.Zero, style = Stroke(lineWidth))
            val step = 2f * PI.toFloat() / spokes
            for (i in 0 until spokes) {
                val a = i * step
                drawLine(
                    color = strokeColor,
                    start = Offset(hubR * cos(a), hubR * sin(a)),
                    end = Offset(rimR * cos(a), rimR * sin(a)),
                    strokeWidth = lineWidth,
                )
            }
            val midR = (hubR + rimR) * 0.5f
            val holeR = (rimR - hubR) * 0.22f
            for (i in 0 until spokes) {
                val a = i * step + step * 0.5f
                drawCircle(strokeColor, holeR, Offset(midR * cos(a), midR * sin(a)), style = Stroke(lineWidth))
            }
        }
    }
}

/** 游丝（`pendoloClockworkDraw2d.ts:116-147`）。 */
private fun drawHairspring(
    scope: DrawScope,
    cx: Float,
    cy: Float,
    startR: Float,
    endR: Float,
    coils: Float,
    oscillation: Float,
    strokeColor: Color,
    lineWidth: Float,
) {
    val steps = (coils * 60).toInt()
    val totalAngle = coils * 2f * PI.toFloat()
    val path = Path()
    for (i in 0..steps) {
        val t = i.toFloat() / steps
        val angle = t * totalAngle
        val r = startR + (endR - startR) * t.pow(0.9f)
        val x = r * cos(angle)
        val y = r * sin(angle)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    with(scope) {
        withTransform({
            translate(cx, cy)
            rotate(oscillation * 180f / PI.toFloat(), Offset.Zero)
        }) {
            drawPath(path, strokeColor, style = Stroke(width = lineWidth))
        }
    }
}

private fun drawJewel(
    scope: DrawScope,
    cx: Float,
    cy: Float,
    outerR: Float,
    innerR: Float,
    outerColor: Color,
    innerColor: Color,
    outerWidth: Float,
    innerWidth: Float,
) {
    with(scope) {
        drawCircle(outerColor, outerR, Offset(cx, cy), style = Stroke(outerWidth))
        drawCircle(innerColor, innerR, Offset(cx, cy), style = Stroke(innerWidth))
    }
}
