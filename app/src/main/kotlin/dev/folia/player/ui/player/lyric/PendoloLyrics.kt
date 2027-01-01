package dev.folia.player.ui.player.lyric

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
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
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
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.PendoloGearDecor
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyric.hanabi.HanabiLucide
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 上游 `pendoloDialProjection.ts`：倾斜角上限与透视视距系数、轮心视角参数。 */
private const val PENDOLO_TILT_LIMIT_DEG = 70f
private const val PENDOLO_PERSPECTIVE_FACTOR = 1.2f
private const val PENDOLO_HUB_VIEW_FOCAL_FACTOR = 0.75f
private const val PENDOLO_HUB_VIEW_TARGET_X = 0.5f
private const val PENDOLO_HUB_VIEW_TARGET_Y = 0.42f

/** 上游 `pendoloParallax.ts`：各层离表盘平面的高度（轮盘半径的倍数）。 */
private const val PENDOLO_LYRIC_LAYER_HEIGHT = 0.1f
private const val PENDOLO_BALANCE_ICON_HEIGHT = 0.2f
/** 上游 `VisualizerPendolo.tsx:3` 的 `Star` 回退：主题没有可用 lyricsIcons 时表盘中心画星。 */
private const val PENDOLO_FALLBACK_ICON = "Star"
private const val PENDOLO_TICK_LAYER_HEIGHT = 0.02f
private const val PENDOLO_ESCAPEMENT_LAYER_HEIGHT = 0.05f
private const val PENDOLO_SUN_LAYER_HEIGHT = 0.09f
private const val PENDOLO_IDLER_LAYER_HEIGHT = 0.08f
private const val PENDOLO_SECOND_LAYER_HEIGHT = 0.1f
private const val PENDOLO_PLANET_LAYER_HEIGHT = 0.11f
private const val PENDOLO_TRANS_LAYER_HEIGHT = 0.14f
private const val PENDOLO_AXIS_LAYER_HEIGHT = 0.1f

/** 上游 `PendoloRotatingLine.tsx` / `VisualizerPendolo.tsx`：轮心视角立起来时的淡出规则。 */
private const val PENDOLO_STAND_FADE_DEG = 65f
private const val PENDOLO_STAND_HIDE_DEG = 75f
private const val PENDOLO_STAND_SIDE_LINE_ALPHA_MIN = 0.18f
private const val PENDOLO_STAND_SIDE_LINE_FULL_DISTANCE = 4f

/**
 * 时计（上游 `pendolo/VisualizerPendolo.tsx` + `pendoloGeometry.ts` + `pendoloClockworkDraw2d.ts`
 * + `pendoloDialProjection.ts` + `pendoloParallax.ts`）。
 *
 * 表盘几何按上游 Canvas2D 回退路径（`pendoloClockworkDraw2d.ts`），透视按上游 WebGL 同一套
 * 单应矩阵（`pendoloDialProjection.ts`）逐点投影到 Compose 画布上：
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
 *
 * **视角**：`tiltDeg` / `tiltAxisDeg`（表盘绕轴倾斜）与 `hubView`（轮心后上方顺刻度针看）共用
 * `PendoloProjection`；非平放时按 `parallaxDepth` 把各层齿轮、焦点轴、歌词沿法线抬起来
 * （`pendoloParallax.ts`）。轮心视角下歌词立起来正对相机、中点对着刻度针，并淡出两端与近处邻句。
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
    /** 当前曲目封面（表盘显示专辑封面用）。 */
    coverImage: ImageBitmap? = null,
    /** 主题 lyricsIcons（表盘中心随摆轮的主题图标，上游 `theme.lyricsIcons?.[0]`）。 */
    lyricsIcons: List<String> = emptyList(),
    quality: LyricRenderQuality = LyricRenderQuality.DEFAULT,
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }
    if (widthPx <= 0 || heightPx <= 0) return

    // 表盘中心随摆轮的主题图标：上游 `VisualizerPendolo.tsx:509-515` 用 `theme.lyricsIcons?.[0]`，
    // lucide 没有的名字与无主题图标时都回退 Star。线宽 absoluteStrokeWidth=1.2（屏幕像素，不随图标缩放）。
    val hubIconPath = remember(lyricsIcons) {
        val name = HanabiLucide.resolveNames(lyricsIcons).firstOrNull() ?: PENDOLO_FALLBACK_ICON
        HanabiLucide.path(name)?.asComposePath() ?: HanabiLucide.path(PENDOLO_FALLBACK_ICON)?.asComposePath()
    }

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

    // 视角：`VisualizerPendolo.tsx:386-418`。轮心视角代替倾斜；相机至少要比最高的视差层高一截。
    val parallaxDepth = settings.pendoloParallaxDepth.coerceIn(0f, 2f)
    val standLyrics = settings.pendoloHubView
    val hubCameraHeight = baseRadius * max(
        settings.pendoloHubViewHeight.coerceIn(0.4f, 3f),
        PENDOLO_BALANCE_ICON_HEIGHT * parallaxDepth + 0.15f,
    )
    val hubCameraBack = baseRadius * settings.pendoloHubViewBack.coerceIn(0.2f, 3f)
    val planeProjection = if (standLyrics) {
        PendoloProjection.hubView(
            cameraHeightPx = hubCameraHeight,
            backDistancePx = hubCameraBack,
            targetDistancePx = lyricRadius,
            side = sideSign,
            hubX = centerX,
            hubY = centerY,
            viewportWidth = widthDp,
            viewportHeight = heightDp,
        )
    } else {
        PendoloProjection.tilt(
            tiltDeg = settings.pendoloTiltDeg,
            axisDeg = settings.pendoloTiltAxisDeg,
            viewportWidth = widthDp,
            viewportHeight = heightDp,
        )
    }
    // 表盘画布未提前镜像，所以矩阵里再翻一次；歌词已经按 sideSign 排过，用未镜像的平面投影。
    val dialProjection = if (mirrored) planeProjection.mirrored() else planeProjection
    val parallaxScale = if (planeProjection.flat) 0f else parallaxDepth * baseRadius
    val lyricProjection = planeProjection.layer(PENDOLO_LYRIC_LAYER_HEIGHT * parallaxScale)

    // 棘轮：spring(180*snappiness / (18+4/snappiness) / mass 0.8)。
    val snappiness = settings.pendoloTickSnappiness.coerceIn(0.5f, 2f)
    val tickStiffness = 180f * snappiness
    val tickDamping = 18f + 4f / snappiness
    val tickDampingRatio = (tickDamping / (2f * sqrt(tickStiffness * 0.8f))).coerceIn(0.1f, 1f)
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

        val dial = PendoloCanvas(this, dialProjection, centerX, centerY, densityScale)
        val showGearDecor = settings.pendoloShowGearDecor
        val showCenterGradient = settings.pendoloShowCenterGradient
        val showCover = settings.pendoloShowCoverOnWatchFace && coverImage != null
        if (showGearDecor == PendoloGearDecor.NONE && !showCenterGradient && !showCover) {
            // 与上游 `PendoloClockworkCanvas.tsx:503` 一致：三者全关时整个表盘都不画。
        } else {
            if (showCenterGradient) {
                // 中心暗色径向渐变（`pendoloClockworkDraw2d.ts:198-212` / WebGL `GRAD_FRAG`）：
                // 背景色 0.72→0.52→0.20→0，透视下按逆投影展开成同心环带。
                drawPendoloGradient(dial, centerX, centerY, baseRadius * 1.65f, colors.background)
            }
            if (showCover) {
                // 表盘封面（`pendoloClockworkDraw2d.ts:214-232`）：圆裁剪、0.42×(完整?1:0.6)。
                drawPendoloCover(dial, centerX, centerY, baseRadius * 0.88f, coverImage!!, 0.42f * (if (showGearDecor == PendoloGearDecor.FULL) 1f else 0.6f))
            }
            if (showGearDecor != PendoloGearDecor.NONE) {
                if (settings.pendoloEnableLineGlow) {
                    // 上游用 CSS drop-shadow（0 0 4px 0.65 + 0 0 12px 0.3）；2D 画布等价画一圈柔和外晕。
                    drawDialGlow(
                        dialProjection, centerX, centerY, cx, cy, r * 1.2f, densityScale,
                        listOf(colors.accent.copy(alpha = 0.16f), colors.accent.copy(alpha = 0.06f), Color.Transparent),
                    )
                }
                drawPendoloClockwork(
                    dial = dial,
                    centerX = centerX,
                    centerY = centerY,
                    baseRadius = baseRadius,
                    lyricRadius = lyricRadius,
                    escapementAngle = escapement,
                    phase = motion.phase,
                    bassOscillation = bassOsc,
                    secondGearAngle = motion.secondAngle,
                    colors = colors,
                    densityScale = densityScale,
                    showGearDecor = showGearDecor,
                    hubIconPath = hubIconPath,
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
            var alpha = max(0.12f, cos(spread[i] * 0.75f).pow(2.5f) * (1f - dist * 0.18f))
            val scale = if (isFocal) activeScale else max(0.7f, 1f - dist * 0.08f)
            val planeX = centerX + sideSign * lyricRadius * cos(angleRad)
            val planeY = centerY + lyricRadius * sin(angleRad)
            val projected = lyricProjection.project(planeX - centerX, planeY - centerY)
            if (standLyrics) {
                // 上游 VisualizerPendolo.tsx:713 / PendoloRotatingLine.tsx:100：
                // 立起来后近处句子容易和焦点句重叠，邻句变淡，弧线两端转过 65°→75° 淡出。
                if (!isFocal) alpha *= resolvePendoloStandSideLineAlpha(dist)
                alpha *= resolvePendoloStandEdgeFade(angleRad * 180f / PI.toFloat())
            }
            if (alpha <= 0.005f || projected.w <= PENDOLO_PROJECTION_NEAR) continue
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
            val textScale = if (standLyrics) scale * projected.depthScale else scale
            val matrix = Matrix().apply {
                translate((centerX + projected.x) * densityScale, (centerY + projected.y) * densityScale)
                // 倾斜时把表盘平面的局部透视雅可比接到文字上，字随盘面一起斜过去；
                // 轮心视角下句子正对相机，不需要平面雅可比，也不再绕平面转角。
                if (!lyricProjection.flat && !standLyrics) {
                    timesAssign(lyricProjection.jacobianAt(planeX - centerX, planeY - centerY))
                }
                if (!standLyrics) rotateZ(angleRad * 180f / PI.toFloat() * 0.35f)
                scale(textScale, textScale, 1f)
            }
            drawPendoloLine(
                measurer = measurer,
                style = style,
                text = coloredText,
                matrix = matrix,
                maxWidthPx = maxWidthPx,
                layoutCache = layoutCache,
                layoutKey = layoutKey,
                // 轮心视角立起来时以中点对着刻度针、底边落在锚点上；平放时仍从锚点往一侧排开。
                alignX = if (standLyrics) 0f else if (mirrored) -1f else 1f,
                alignY = if (standLyrics) 1f else 0.5f,
            )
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

/** 上游 `pendoloDialProjection.ts` 的行主序 3x3 单应矩阵与抬高方向；坐标均相对轮心。 */
private data class PendoloProjected(val x: Float, val y: Float, val w: Float, val depthScale: Float)

/** 上游 `pendoloClockworkWebGL.ts` 的近平面：齐次 w 小于等于它的顶点在相机背后，不画。 */
private const val PENDOLO_PROJECTION_NEAR = 0.02f

private class PendoloProjection(
    private val m: FloatArray,
    val flat: Boolean,
    private val lift: FloatArray,
    val invFocal: Float,
) {
    fun project(x: Float, y: Float): PendoloProjected {
        val w = m[6] * x + m[7] * y + m[8]
        val safeW = if (w > 1e-3f) w else 1e-3f
        return PendoloProjected(
            x = (m[0] * x + m[1] * y + m[2]) / safeW,
            y = (m[3] * x + m[4] * y + m[5]) / safeW,
            w = w,
            depthScale = 1f / safeW,
        )
    }

    /** `buildPendoloDialProjection`：先平面左右镜像，再倾斜（`M · diag(-1, 1, 1)`）。 */
    fun mirrored(): PendoloProjection = PendoloProjection(
        m = floatArrayOf(-m[0], m[1], m[2], -m[3], m[4], m[5], -m[6], m[7], m[8]),
        flat = flat,
        lift = lift,
        invFocal = invFocal,
    )

    /** `buildPendoloLayerProjection`：离表盘平面高 `heightPx` 的一层。 */
    fun layer(heightPx: Float): PendoloProjection {
        if (flat || heightPx == 0f) return this
        val shrink = 1f - heightPx * invFocal
        return PendoloProjection(
            m = floatArrayOf(
                m[0] * shrink, m[1] * shrink, m[2] + heightPx * lift[0],
                m[3] * shrink, m[4] * shrink, m[5] + heightPx * lift[1],
                m[6] * shrink, m[7] * shrink, m[8] + heightPx * lift[2],
            ),
            flat = false,
            lift = lift,
            invFocal = invFocal,
        )
    }

    /** 平面点处的局部仿射（行主序 4x4）：两列分别是平面 x、y 基向量投影后的方向。 */
    fun jacobianAt(x: Float, y: Float): Matrix {
        val p0 = project(x, y)
        val px = project(x + 1f, y)
        val py = project(x, y + 1f)
        return Matrix(
            floatArrayOf(
                px.x - p0.x, py.x - p0.x, 0f, 0f,
                px.y - p0.y, py.y - p0.y, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f,
            )
        )
    }

    companion object {
        /** `buildPendoloTiltProjection`：绕倾斜轴转出屏幕再透视投回。 */
        fun tilt(tiltDeg: Float, axisDeg: Float, viewportWidth: Float, viewportHeight: Float): PendoloProjection {
            val focal = PENDOLO_PERSPECTIVE_FACTOR * max(1f, max(viewportWidth, viewportHeight))
            val invFocal = 1f / focal
            if (tiltDeg == 0f) {
                return PendoloProjection(
                    m = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
                    flat = true,
                    lift = floatArrayOf(0f, 0f, -invFocal),
                    invFocal = invFocal,
                )
            }
            val theta = tiltDeg.coerceIn(-PENDOLO_TILT_LIMIT_DEG, PENDOLO_TILT_LIMIT_DEG) * PI.toFloat() / 180f
            val phi = axisDeg * PI.toFloat() / 180f
            val ux = cos(phi)
            val uy = sin(phi)
            val c = cos(theta)
            val s = sin(theta)
            val k = 1f - c
            return PendoloProjection(
                m = floatArrayOf(
                    c + ux * ux * k, ux * uy * k, 0f,
                    ux * uy * k, c + uy * uy * k, 0f,
                    (uy * s) * invFocal, (-ux * s) * invFocal, 1f,
                ),
                flat = false,
                lift = floatArrayOf(uy * s, -ux * s, -c * invFocal),
                invFocal = invFocal,
            )
        }

        /** `buildPendoloHubViewProjection`：相机在轮心后上方，越过轮心看向刻度针上的焦点句。 */
        fun hubView(
            cameraHeightPx: Float,
            backDistancePx: Float,
            targetDistancePx: Float,
            side: Float,
            hubX: Float,
            hubY: Float,
            viewportWidth: Float,
            viewportHeight: Float,
        ): PendoloProjection {
            val h = max(1f, cameraHeightPx)
            val b = max(0f, backDistancePx)
            val d = max(1f, targetDistancePx)
            val dc = d + b
            val l2 = dc * dc + h * h
            val l = sqrt(l2)
            val f = PENDOLO_HUB_VIEW_FOCAL_FACTOR * max(1f, max(viewportWidth, viewportHeight))
            val sx = viewportWidth * PENDOLO_HUB_VIEW_TARGET_X - hubX
            val sy = viewportHeight * PENDOLO_HUB_VIEW_TARGET_Y - hubY
            val w0 = side * dc / l2
            val wc = (dc * b + h * h) / l2
            val lw = -h / l2
            return PendoloProjection(
                m = floatArrayOf(
                    sx * w0, (f * side) / l, sx * wc,
                    (-f * side * h) / l2 + sy * w0, 0f, (f * d * h) / l2 + sy * wc,
                    w0, 0f, wc,
                ),
                flat = false,
                lift = floatArrayOf(sx * lw, (-f * dc) / l2 + sy * lw, lw),
                invFocal = 0f,
            )
        }
    }
}

/** 上游 `pendoloParallax.ts` 的分层视差：按部件离表盘平面的高度给一个层投影。 */
private class PendoloCanvas(
    val scope: DrawScope,
    private val projection: PendoloProjection,
    private val centerX: Float,
    private val centerY: Float,
    val densityScale: Float,
    private val parallaxScale: Float = 0f,
    heightRatio: Float = 0f,
) {
    val layer = projection.layer(heightRatio * parallaxScale)

    fun at(heightRatio: Float): PendoloCanvas = PendoloCanvas(
        scope, projection, centerX, centerY, densityScale, parallaxScale, heightRatio,
    )

    /** 平面绝对坐标（dp）→ 屏幕坐标（px）、齐次 w、透视缩放。 */
    fun mapped(x: Float, y: Float): Triple<Offset, Float, Float> {
        val p = layer.project(x - centerX, y - centerY)
        return Triple(
            Offset((centerX + p.x) * densityScale, (centerY + p.y) * densityScale),
            p.w,
            p.depthScale,
        )
    }

    fun circlePath(cx: Float, cy: Float, radius: Float): Path {
        val path = Path()
        if (layer.flat) {
            path.addOval(
                androidx.compose.ui.geometry.Rect(
                    (cx - radius) * densityScale, (cy - radius) * densityScale,
                    (cx + radius) * densityScale, (cy + radius) * densityScale,
                ),
            )
            return path
        }
        val steps = 72
        val projected = ArrayList<Offset>(steps)
        for (i in 0 until steps) {
            val a = i * (2f * PI.toFloat() / steps)
            val (p, w, _) = mapped(cx + radius * cos(a), cy + radius * sin(a))
            if (w <= PENDOLO_PROJECTION_NEAR) return Path()
            projected.add(p)
        }
        for ((i, p) in projected.withIndex()) {
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
        return path
    }

    fun circle(cx: Float, cy: Float, radius: Float, color: Color, strokeWidth: Float) {
        if (layer.flat) {
            scope.drawCircle(
                color = color,
                radius = radius * densityScale,
                center = Offset(cx * densityScale, cy * densityScale),
                style = Stroke(width = strokeWidth),
            )
            return
        }
        val (_, w, depth) = mapped(cx, cy)
        if (w <= PENDOLO_PROJECTION_NEAR) return
        scope.drawPath(circlePath(cx, cy, radius), color, style = Stroke(width = strokeWidth * depth))
    }

    fun line(
        x0: Float, y0: Float, x1: Float, y1: Float,
        color: Color, strokeWidth: Float, cap: StrokeCap = StrokeCap.Butt,
    ) {
        if (layer.flat) {
            scope.drawLine(
                color = color,
                start = Offset(x0 * densityScale, y0 * densityScale),
                end = Offset(x1 * densityScale, y1 * densityScale),
                strokeWidth = strokeWidth,
                cap = cap,
            )
            return
        }
        val (p0, w0, d0) = mapped(x0, y0)
        val (p1, w1, d1) = mapped(x1, y1)
        if (w0 <= PENDOLO_PROJECTION_NEAR || w1 <= PENDOLO_PROJECTION_NEAR) return
        scope.drawLine(
            color = color,
            start = p0,
            end = p1,
            strokeWidth = strokeWidth * (d0 + d1) * 0.5f,
            cap = cap,
        )
    }

    fun path(
        points: List<Offset>,
        strokeColor: Color,
        strokeWidth: Float,
        fillColor: Color? = null,
    ) {
        val path = Path()
        var depthSum = 0f
        for ((i, pt) in points.withIndex()) {
            val (p, w, d) = mapped(pt.x, pt.y)
            if (w <= PENDOLO_PROJECTION_NEAR) return
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            depthSum += d
        }
        path.close()
        val depth = depthSum / points.size.coerceAtLeast(1)
        if (fillColor != null) scope.drawPath(path, fillColor)
        scope.drawPath(path, strokeColor, style = Stroke(width = strokeWidth * depth))
    }

    /**
     * 24×24 视框的描边图标（表盘中心主题图标）。`glyphPath` 是 24 坐标系路径；
     * 线宽 [strokeWidthPx] 是绝对屏幕像素（上游 lucide `absoluteStrokeWidth`），不随图标缩放。
     */
    fun glyph(
        glyphPath: Path,
        cx: Float,
        cy: Float,
        size: Float,
        color: Color,
        strokeWidthPx: Float,
    ) {
        val stroke = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (layer.flat) {
            scope.withTransform({
                translate((cx - size / 2f) * densityScale, (cy - size / 2f) * densityScale)
                scale(size / 24f * densityScale, size / 24f * densityScale, pivot = Offset.Zero)
            }) {
                scope.drawPath(glyphPath, color, style = stroke)
            }
            return
        }
        val (center, w, depth) = mapped(cx, cy)
        if (w <= PENDOLO_PROJECTION_NEAR) return
        val scale = size / 24f * depth * densityScale
        scope.withTransform({
            translate(center.x - size * scale / 2f, center.y - size * scale / 2f)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            scope.drawPath(glyphPath, color, style = stroke)
        }
    }

    /** 在投影后的圆形区域内绘制封面。 */
    fun clipCircle(cx: Float, cy: Float, radius: Float, draw: (androidx.compose.ui.geometry.Rect) -> Unit) {
        val path = circlePath(cx, cy, radius)
        scope.withTransform({ clipPath(path) }) {
            val corners = listOf(
                mapped(cx - radius, cy - radius).first,
                mapped(cx + radius, cy - radius).first,
                mapped(cx - radius, cy + radius).first,
                mapped(cx + radius, cy + radius).first,
            )
            val left = corners.minOf { it.x }
            val top = corners.minOf { it.y }
            val right = corners.maxOf { it.x }
            val bottom = corners.maxOf { it.y }
            draw(androidx.compose.ui.geometry.Rect(left, top, right, bottom))
        }
    }
}

/** 表盘平面上的径向光晕，跟随倾斜 / 轮心视角一起变形。 */
private fun DrawScope.drawDialGlow(
    projection: PendoloProjection,
    centerX: Float,
    centerY: Float,
    cx: Float,
    cy: Float,
    radiusPx: Float,
    densityScale: Float,
    colors: List<Color>,
) {
    if (projection.flat) {
        drawCircle(
            brush = Brush.radialGradient(colors = colors, center = Offset(cx, cy), radius = radiusPx),
            radius = radiusPx,
            center = Offset(cx, cy),
        )
        return
    }
    val radiusDp = radiusPx / densityScale
    val base = projection.project(0f, 0f)
    val right = projection.project(radiusDp, 0f)
    val down = projection.project(0f, radiusDp)
    val scaleX = hypot(right.x - base.x, right.y - base.y) / radiusDp
    val scaleY = hypot(down.x - base.x, down.y - base.y) / radiusDp
    withTransform({
        translate((centerX + base.x) * densityScale, (centerY + base.y) * densityScale)
        scale(scaleX, scaleY, Offset.Zero)
    }) {
        drawCircle(
            brush = Brush.radialGradient(colors = colors, center = Offset.Zero, radius = radiusPx),
            radius = radiusPx,
            center = Offset.Zero,
        )
    }
}

/** 中心渐变：平放走径向渐变；透视下按 `GRAD_FRAG` 的 alpha 曲线画投影同心环带。 */
private fun DrawScope.drawPendoloGradient(
    dial: PendoloCanvas,
    cx: Float,
    cy: Float,
    gradientR: Float,
    bg: Color,
) {
    if (dial.layer.flat) {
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
        return
    }
    val steps = 32
    fun radialAlpha(t: Float): Float = when {
        t <= 0.35f -> 0.72f + (0.52f - 0.72f) * (t / 0.35f)
        t <= 0.7f -> 0.52f + (0.20f - 0.52f) * ((t - 0.35f) / 0.35f)
        else -> 0.20f * (1f - (t - 0.7f) / 0.3f)
    }
    for (i in steps - 1 downTo 0) {
        val t0 = i.toFloat() / steps
        val t1 = (i + 1).toFloat() / steps
        val a = radialAlpha((t0 + t1) * 0.5f)
        if (a <= 0f) continue
        val outer = dial.circlePath(cx, cy, gradientR * t1)
        val band = if (t0 > 0f) outer - dial.circlePath(cx, cy, gradientR * t0) else outer
        drawPath(band, bg.copy(alpha = a))
    }
}

/** 表盘封面：平放直接圆裁剪画位图，透视下裁剪轮廓与包围盒都按投影取。 */
private fun DrawScope.drawPendoloCover(
    dial: PendoloCanvas,
    cx: Float,
    cy: Float,
    coverRadius: Float,
    coverImage: ImageBitmap,
    coverAlpha: Float,
) {
    dial.clipCircle(cx, cy, coverRadius) { bounds ->
        val w = (bounds.right - bounds.left).toInt().coerceAtLeast(1)
        val h = (bounds.bottom - bounds.top).toInt().coerceAtLeast(1)
        drawImage(
            image = coverImage,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(coverImage.width, coverImage.height),
            dstOffset = IntOffset(bounds.left.toInt(), bounds.top.toInt()),
            dstSize = IntSize(w, h),
            alpha = coverAlpha,
        )
    }
}

private fun resolvePendoloStandSideLineAlpha(distance: Int): Float = min(
    1f,
    PENDOLO_STAND_SIDE_LINE_ALPHA_MIN
        + ((1f - PENDOLO_STAND_SIDE_LINE_ALPHA_MIN) * (max(1, distance) - 1)) / (PENDOLO_STAND_SIDE_LINE_FULL_DISTANCE - 1f),
)

private fun resolvePendoloStandEdgeFade(angleDeg: Float): Float = (
    (PENDOLO_STAND_HIDE_DEG - abs(angleDeg)) / (PENDOLO_STAND_HIDE_DEG - PENDOLO_STAND_FADE_DEG)
    ).coerceIn(0f, 1f)

private fun DrawScope.drawPendoloLine(
    measurer: TextMeasurer,
    style: TextStyle,
    text: AnnotatedString,
    matrix: Matrix,
    maxWidthPx: Int,
    layoutCache: HashMap<Long, androidx.compose.ui.text.TextLayoutResult>,
    layoutKey: Long,
    /** -1 右对齐、0 居中、1 左对齐。 */
    alignX: Float,
    /** 1 底边落在锚点、0.5 垂直居中。 */
    alignY: Float,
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
    val w = layout.size.width.toFloat()
    val h = layout.size.height.toFloat()
    withTransform({ transform(matrix) }) {
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(
                when (alignX) {
                    0f -> -w / 2f
                    -1f -> -w
                    else -> 0f
                },
                -h * alignY,
            ),
            color = Color.Unspecified,
        )
    }
}

/**
 * 齿轮组，逐条对应上游 `drawPendoloClockwork2d`，各部件按 `pendoloParallax.ts` 的高度分层：
 * 同心圆 / 60 刻度 / 36 齿主轮 + 6 辐 + 双环 + 48 条日内瓦纹 + 12 铆钉 / 12 齿中心轮 /
 * 3 个行星轮 / 20 齿摆轮 + 游丝 / 24 齿传动轮 + 日内瓦纹 / 15 齿秒轮 / 10 齿惰轮 / 焦点轴线箭头。
 */
private fun drawPendoloClockwork(
    dial: PendoloCanvas,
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
    showGearDecor: PendoloGearDecor = PendoloGearDecor.SUBTLE,
    hubIconPath: Path? = null,
) {
    // 调色板（`pendoloClockworkScene.ts:71-101`）：subtle 0.6 / full 1.0。
    val m = if (showGearDecor == PendoloGearDecor.FULL) 1f else 0.6f
    fun primary(a: Float) = colors.primary.copy(alpha = a * m)
    fun accent(a: Float) = colors.accent.copy(alpha = a * m)
    val hair = 1f * densityScale

    // 1. 同心参考圆（main-static，高度 0）
    val face = dial.at(0f)
    listOf(0.30f, 0.60f, 0.85f, 1.15f, 1.40f).forEach { k ->
        face.circle(centerX, centerY, baseRadius * k, primary(0.15f), hair)
    }

    // 2. 60 个刻度（每 5 个为主刻度，main-ticks 0.02）
    val ticks = dial.at(PENDOLO_TICK_LAYER_HEIGHT)
    for (i in 0 until 60) {
        val angle = i * (2f * PI.toFloat() / 60f) + escapementAngle * 0.2f
        val isMajor = i % 5 == 0
        val outer = baseRadius * 1.15f
        val len = (if (isMajor) 12f else 6f)
        ticks.line(
            x0 = centerX + outer * cos(angle),
            y0 = centerY + outer * sin(angle),
            x1 = centerX + (outer + len) * cos(angle),
            y1 = centerY + (outer + len) * sin(angle),
            color = if (isMajor) accent(0.35f) else primary(0.15f),
            strokeWidth = (if (isMajor) 1.5f else 1f) * densityScale,
        )
    }

    // 3. 主擒纵轮（main-esc 0.05）：36 齿 + 6 辐 + 双环 + 48 条日内瓦纹 + 12 铆钉
    val esc = dial.at(PENDOLO_ESCAPEMENT_LAYER_HEIGHT)
    drawGearTeeth(esc, centerX, centerY, baseRadius + 8f, 36, 10f, escapementAngle, accent(0.58f), 2.2f * densityScale, accent(0.08f))
    drawSpokedWheel(esc, centerX, centerY, baseRadius * 0.2f, baseRadius * 0.85f, 6, escapementAngle, primary(0.42f), 1.8f * densityScale)
    esc.circle(centerX, centerY, baseRadius * 0.88f, primary(0.18f), 0.8f * densityScale)
    esc.circle(centerX, centerY, baseRadius * 0.92f, primary(0.18f), 0.8f * densityScale)
    for (i in 0 until 48) {
        val a = escapementAngle + i * (2f * PI.toFloat() / 48f)
        val inner = if (i % 2 == 0) baseRadius * 0.62f else baseRadius * 0.62f + baseRadius * 0.21f * 0.3f
        esc.line(
            x0 = centerX + inner * cos(a), y0 = centerY + inner * sin(a),
            x1 = centerX + baseRadius * 0.83f * cos(a), y1 = centerY + baseRadius * 0.83f * sin(a),
            color = if (i % 2 == 0) primary(0.10f) else primary(0.07f),
            strokeWidth = 0.7f * densityScale,
        )
    }
    for (i in 0 until 12) {
        val a = i * (2f * PI.toFloat() / 12f) + escapementAngle
        esc.circle(
            centerX + baseRadius * 0.96f * cos(a), centerY + baseRadius * 0.96f * sin(a),
            2.2f, primary(0.25f), 0.8f * densityScale,
        )
    }

    // 4. 中心太阳轮 12 齿 + 宝石（main-sun / main-jewel 0.09）
    val sun = dial.at(PENDOLO_SUN_LAYER_HEIGHT)
    drawGearTeeth(sun, centerX, centerY, baseRadius * 0.22f, 12, 6f, -escapementAngle * 2.5f, accent(0.72f), 2.1f * densityScale, null)
    drawJewel(sun, centerX, centerY, 4.5f, 2.5f, accent(0.65f), accent(0.28f), 1.2f * densityScale, 0.8f * densityScale)

    // 5. 三个行星轮（planet- 0.11）
    val planets = dial.at(PENDOLO_PLANET_LAYER_HEIGHT)
    val orbitR = baseRadius * 0.52f
    val planetR = baseRadius * 0.16f
    for (p in 0 until 3) {
        val a = escapementAngle * 0.4f + p * (2f * PI.toFloat() / 3f)
        val px = centerX + orbitR * cos(a)
        val py = centerY + orbitR * sin(a)
        drawGearTeeth(planets, px, py, planetR, 14, 5f, -escapementAngle * 3f + p * 0.5f, primary(0.24f), 1.7f * densityScale, null)
        drawJewel(planets, px, py, 3.5f, 1.8f, accent(0.65f), accent(0.28f), 1f * densityScale, 0.7f * densityScale)
    }

    // 6. 摆轮（左上）+ 游丝（balance-* / hairspring 0.2）
    val balance = dial.at(PENDOLO_BALANCE_ICON_HEIGHT)
    val balanceCx = centerX + baseRadius * 0.2f
    val balanceCy = centerY - baseRadius * 0.75f
    val balanceR = baseRadius * 0.28f
    drawGearTeeth(balance, balanceCx, balanceCy, balanceR, 20, 7f, phase * 0.1f, accent(0.72f), 2.1f * densityScale, accent(0.10f))
    balance.circle(balanceCx, balanceCy, balanceR * 0.52f, primary(0.32f), 1.8f * densityScale)
    // 表盘中心主题图标（`VisualizerPendolo.tsx:665-668`）：size=max(14, baseRadius·0.13)，
    // 颜色 accentTextColor 0.62 透明度，只在齿轮装饰开启时出现。
    if (hubIconPath != null) {
        balance.glyph(
            hubIconPath,
            balanceCx,
            balanceCy,
            max(14f, baseRadius * 0.13f),
            accent(0.62f),
            1.2f * densityScale,
        )
    }
    drawHairspring(
        balance, balanceCx, balanceCy, balanceR * 0.56f, balanceR * 0.88f, 3.5f,
        bassOscillation * 0.6f + phase * 0.1f * 0.3f, accent(0.30f), 0.8f * densityScale,
    )
    drawJewel(balance, balanceCx, balanceCy, 3.5f, 1.8f, accent(0.65f), accent(0.28f), 1f * densityScale, 0.7f * densityScale)

    // 7. 传动轮（左下）24 齿 + 日内瓦纹（trans-* 0.14）
    val trans = dial.at(PENDOLO_TRANS_LAYER_HEIGHT)
    val transCx = centerX + baseRadius * 0.32f
    val transCy = centerY + baseRadius * 0.78f
    val transR = baseRadius * 0.34f
    val transAngle = -escapementAngle * 1.4f
    drawGearTeeth(trans, transCx, transCy, transR, 24, 7f, transAngle, primary(0.42f), 1.8f * densityScale, null)
    drawSpokedWheel(trans, transCx, transCy, transR * 0.25f, transR * 0.85f, 5, transAngle, primary(0.32f), 1.5f * densityScale)
    trans.circle(transCx, transCy, 3.5f, accent(0.65f), 1f * densityScale)
    trans.circle(transCx, transCy, 1.8f, accent(0.28f), 0.7f * densityScale)

    // 8. 秒轮（右下）15 齿（second-* 0.1）
    val seconds = dial.at(PENDOLO_SECOND_LAYER_HEIGHT)
    val secondCx = centerX + baseRadius * 0.68f
    val secondCy = centerY + baseRadius * 0.76f
    val secondR = baseRadius * 0.16f
    drawGearTeeth(seconds, secondCx, secondCy, secondR, 15, 5f, secondGearAngle, accent(0.58f), 1.8f * densityScale, accent(0.06f))
    drawSpokedWheel(seconds, secondCx, secondCy, secondR * 0.28f, secondR * 0.76f, 4, -secondGearAngle, primary(0.32f), 1.3f * densityScale)
    drawJewel(seconds, secondCx, secondCy, 2.8f, 1.5f, accent(0.65f), accent(0.28f), 0.8f * densityScale, 0.6f * densityScale)

    // 9. 惰轮（idler 0.08）
    val idler = dial.at(PENDOLO_IDLER_LAYER_HEIGHT)
    val idlerCx = (transCx + secondCx) * 0.5f + baseRadius * 0.04f
    val idlerCy = (transCy + secondCy) * 0.5f - baseRadius * 0.02f
    val idlerR = baseRadius * 0.08f
    drawGearTeeth(idler, idlerCx, idlerCy, idlerR, 10, 3.5f, escapementAngle * 2.2f, primary(0.28f), 1.3f * densityScale, null)
    idler.circle(idlerCx, idlerCy, idlerR * 0.45f, primary(0.18f), 0.8f * densityScale)
    drawJewel(idler, idlerCx, idlerCy, 2.2f, 1.2f, accent(0.65f), accent(0.28f), 0.7f * densityScale, 0.5f * densityScale)

    // 10. 焦点轴线 + 箭头（axis 0.1，与歌词同高）
    val axis = dial.at(PENDOLO_AXIS_LAYER_HEIGHT)
    val endR = lyricRadius - max(14f, baseRadius * 0.025f)
    axis.line(
        x0 = centerX + baseRadius * 0.8f, y0 = centerY,
        x1 = centerX + endR, y1 = centerY,
        color = accent(0.72f), strokeWidth = 2f * densityScale, cap = StrokeCap.Round,
    )
    val arrowX = centerX + endR
    axis.path(
        points = listOf(
            Offset(arrowX, centerY - 4f),
            Offset(arrowX + 8f, centerY),
            Offset(arrowX, centerY + 4f),
        ),
        strokeColor = Color.Transparent,
        strokeWidth = 1f * densityScale,
        fillColor = accent(0.72f),
    )
}

/** 梯形齿（`pendoloClockworkDraw2d.ts:12-65`）。 */
private fun drawGearTeeth(
    dial: PendoloCanvas,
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
    val c = cos(rotation)
    val s = sin(rotation)
    val points = ArrayList<Offset>(teeth * 4)
    for (i in 0 until teeth) {
        val base = i * per
        val a0 = base - per * 0.22f
        val a1 = base - per * 0.12f
        val a2 = base + per * 0.12f
        val a3 = base + per * 0.22f
        for ((r, a) in listOf(
            innerR to a0, outerR to a1, outerR to a2, innerR to a3,
        )) {
            val lx = r * cos(a)
            val ly = r * sin(a)
            points.add(Offset(cx + lx * c - ly * s, cy + lx * s + ly * c))
        }
    }
    dial.path(points, strokeColor, lineWidth, fillColor)
}

/** 辐条轮 + 减重孔（`pendoloClockworkDraw2d.ts:68-113`）。 */
private fun drawSpokedWheel(
    dial: PendoloCanvas,
    cx: Float,
    cy: Float,
    hubR: Float,
    rimR: Float,
    spokes: Int,
    rotation: Float,
    strokeColor: Color,
    lineWidth: Float,
) {
    dial.circle(cx, cy, hubR, strokeColor, lineWidth)
    dial.circle(cx, cy, rimR, strokeColor, lineWidth)
    val step = 2f * PI.toFloat() / spokes
    for (i in 0 until spokes) {
        val a = rotation + i * step
        dial.line(
            x0 = cx + hubR * cos(a), y0 = cy + hubR * sin(a),
            x1 = cx + rimR * cos(a), y1 = cy + rimR * sin(a),
            color = strokeColor, strokeWidth = lineWidth,
        )
    }
    val midR = (hubR + rimR) * 0.5f
    val holeR = (rimR - hubR) * 0.22f
    for (i in 0 until spokes) {
        val a = rotation + i * step + step * 0.5f
        dial.circle(cx + midR * cos(a), cy + midR * sin(a), holeR, strokeColor, lineWidth)
    }
}

/** 游丝（`pendoloClockworkDraw2d.ts:116-147`）。 */
private fun drawHairspring(
    dial: PendoloCanvas,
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
    val c = cos(oscillation)
    val s = sin(oscillation)
    val points = ArrayList<Offset>(steps + 1)
    for (i in 0..steps) {
        val t = i.toFloat() / steps
        val angle = t * totalAngle
        val r = startR + (endR - startR) * t.pow(0.9f)
        val lx = r * cos(angle)
        val ly = r * sin(angle)
        points.add(Offset(cx + lx * c - ly * s, cy + lx * s + ly * c))
    }
    // 游丝是开口曲线，不闭合。
    val path = Path()
    var depthSum = 0f
    for ((i, pt) in points.withIndex()) {
        val (p, w, d) = dial.mapped(pt.x, pt.y)
        if (w <= PENDOLO_PROJECTION_NEAR) return
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        depthSum += d
    }
    dial.scope.drawPath(path, strokeColor, style = Stroke(width = lineWidth * depthSum / points.size))
}

private fun drawJewel(
    dial: PendoloCanvas,
    cx: Float,
    cy: Float,
    outerR: Float,
    innerR: Float,
    outerColor: Color,
    innerColor: Color,
    outerWidth: Float,
    innerWidth: Float,
) {
    dial.circle(cx, cy, outerR, outerColor, outerWidth)
    dial.circle(cx, cy, innerR, innerColor, innerWidth)
}
