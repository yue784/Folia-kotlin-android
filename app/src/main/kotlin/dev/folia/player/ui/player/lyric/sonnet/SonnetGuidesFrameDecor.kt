package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import dev.folia.domain.lyrics.sonnet.SonnetCamera
import dev.folia.domain.lyrics.sonnet.SonnetPlacement
import dev.folia.domain.lyrics.sonnet.SonnetRandom
import dev.folia.domain.lyrics.sonnet.SonnetRole
import dev.folia.domain.lyrics.sonnet.SonnetSegment
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 商籁（sonnet）的两类短时装饰，逐公式移植自上游 `sonnetGuides.ts`（引导线）与
 * `sonnetFrameDecor.ts`（开放画框）。
 *
 * 两者都是「纯 progress」绘制：调用方用绝对播放时间算好 `progress`，同一 progress 永远画出同一帧，
 * seek / 回放稳定。上游用 `Math.random` 决定的小几何（引导线的形状、轨迹、spline）在本端换成
 * 按 `segment.text` + 起止时间播种的 [Random]，取值顺序与公式不变；开放画框本身不含随机。
 *
 * 坐标帧约定（调用方必须照此摆放）：
 *  - `draw` 的 `scope` 必须已处于**镜头容器坐标**（上游 `shotContainer` 的局部坐标），且原点已平移到
 *    该 placement 的中心：先 `withTransform` 应用镜头，再 `translate(placement.centerX * density,
 *    placement.centerY * density)`；
 *  - 引导线**不随 `placement.rotation` 旋转**（上游 `guide.container.position.set(x, y)` 后没有设
 *    rotation），调用方不要再 rotate；
 *  - 开放画框**随 `placement.rotation` 旋转**（上游 `frameDecor.container.rotation = placement.rotation`），
 *    调用方在 translate 之后再 `rotate(placement.rotation 的度数)`；
 *  - `draw` 内部统一 `scale(density)`，所以传进来的所有几何量按 dp 理解，颜色/alpha 与上游一致。
 */

// ─── 共用几何与颜色 ──────────────────────────────────────────────

private data class GuidePoint(val x: Double, val y: Double)

private fun GuidePoint.toOffset(): Offset = Offset(x.toFloat(), y.toFloat())

private fun cubicPoint(p0: GuidePoint, p1: GuidePoint, p2: GuidePoint, p3: GuidePoint, t: Double): GuidePoint {
    val mt = 1.0 - t
    return GuidePoint(
        x = mt * mt * mt * p0.x + 3 * mt * mt * t * p1.x + 3 * mt * t * t * p2.x + t * t * t * p3.x,
        y = mt * mt * mt * p0.y + 3 * mt * mt * t * p1.y + 3 * mt * t * t * p2.y + t * t * t * p3.y,
    )
}

private fun clamp01(value: Double): Double = min(1.0, max(0.0, value))

private fun clamp(value: Double, minValue: Double, maxValue: Double): Double = min(maxValue, max(minValue, value))

/** 上游 `easeSonnetElasticOut`：`2^(-10v) * sin((v - p/4) * 2π / p) + 1`，`p = 0.3`。 */
private fun easeSonnetElasticOut(value: Double): Double {
    val p = 0.3
    return 2.0.pow(-10 * value) * sin((value - p / 4) * (2 * PI) / p) + 1.0
}

/** 上游 `isSonnetEmphasisRole`：hero / semi-hero。 */
private fun isEmphasisRole(role: SonnetRole): Boolean =
    role == SonnetRole.HERO || role == SonnetRole.SEMI_HERO

/**
 * 上游用 `pixi.Color.toNumber()` 取色：只保留 RGB，alpha 由各处显式指定。
 * 这里同样丢掉入参颜色自带的 alpha，避免和上游的显式 alpha 叠乘出不同亮度。
 */
private fun rgbOnly(color: Color): Color = Color(color.red, color.green, color.blue, 1f)

/** 上游 `dimmedColor(color, 0.55)`：RGB 各乘 0.55 后四舍五入到 8 位。 */
private fun dimmedColor(color: Color): Color {
    val r = round(color.red * 255f * 0.55f) / 255f
    val g = round(color.green * 255f * 0.55f) / 255f
    val b = round(color.blue * 255f * 0.55f) / 255f
    return Color(r, g, b, 1f)
}

// ─── 引导线 ──────────────────────────────────────────────────────

private data class GuideShape(
    val type: Int,
    val size: Double,
    val angle: Double,
    val speed: Double,
    val rotSpeed: Double,
)

private data class GuideTrail(
    val p0: GuidePoint,
    val p1: GuidePoint,
    val p2: GuidePoint,
    val p3: GuidePoint,
    val delay: Double,
)

private data class GuideRectSpline(
    val p0: GuidePoint,
    val p1: GuidePoint,
    val thickness: Double,
    val delay: Double,
    val duration: Double,
)

/**
 * 文字入场前的引导线，对应上游 `createSonnetGuide`。
 *
 * 可见窗口 `startTime..endTime` 就是上游 `resolveSonnetGuideCue` 的结果：
 * `leadDuration = min(0.38, max(0.2, 0.18 + (segment.end - segment.start) * 0.1))`，
 * `startTime = textStart - leadDuration`，`endTime = textStart + 0.65`，
 * `textStart = placement.glyphs.firstOrNull()?.startTime ?: placement.segment.start`。
 *
 * 颜色映射：hero / semi-hero → `accent`（描边 alpha 0.82），其余 → `secondary`（0.55）；
 * 星点头部与形状核心用纯白。与上游一致，`draw` 已把 [maxAlpha]（上游 `container.alpha`）乘进每个
 * alpha，调用方不要在外部再乘一次。`decoration` 角色的段上游不会把引导线加进 `guideLayer`，
 * 调用方应自行跳过（本类不做角色过滤，方便按需调用）。
 *
 * @param placement 该语义段的排版落点（坐标仅用于取中心以外的参数：`fontDp`、`enterX/enterY`、
 *        `timingPhase`、`glyphs`）；中心/旋转由调用方在 `scope` 上施加。
 * @param seed 场景种子；内部与段文本/起止时间混合后作为随机流种子，同一次渲染稳定。
 */
internal class SonnetGuideInstance(
    val placement: SonnetPlacement,
    seed: Int,
) {

    private val segment: SonnetSegment = placement.segment
    private val fontSize: Double = placement.fontDp
    private val isHero: Boolean = isEmphasisRole(placement.role)

    /** 引导线出现窗口（秒）。调用方只在 `time in startTime..endTime` 内调用 [draw]。 */
    val startTime: Double

    /** 引导线结束时刻：`textStart + 0.65`（上游注释：给装饰的爆发与曲线淡出留时间）。 */
    val endTime: Double

    /**
     * 上游 `guide.container.alpha`：hero 0.95、其余 0.7。`draw` 已经把它乘进每一个 alpha。
     */
    val maxAlpha: Double = if (isHero) 0.95 else 0.7

    private val p0: GuidePoint
    private val p1: GuidePoint
    private val p2: GuidePoint
    private val p3: GuidePoint
    private val shapes: List<GuideShape>
    private val trails: List<GuideTrail>
    private val rectSpline: GuideRectSpline?

    init {
        val textStart = placement.glyphs.firstOrNull()?.startTime ?: segment.start
        val leadDuration = min(0.38, max(0.2, 0.18 + (segment.end - segment.start) * 0.1))
        startTime = textStart - leadDuration
        endTime = textStart + 0.65

        val rng = Random(
            SonnetRandom.hash("$seed:${segment.text}:${segment.start}:${segment.end}:guide").toInt(),
        )

        // 引导线起点：优先 placement 的入场方向，0 时按 timingPhase 取回退方向（与上游 `||` 语义一致）。
        val fallbackDirection = if (placement.timingPhase < 0.5) -1.0 else 1.0
        val startX = if (placement.enterX != 0.0) placement.enterX else fallbackDirection * fontSize * 1.8
        val startY = if (placement.enterY != 0.0) placement.enterY else -fontSize * 0.9
        p0 = GuidePoint(startX, startY)
        p1 = GuidePoint(startX * 0.6, startY * 0.4)
        p2 = GuidePoint(startX * 0.2, startY * 0.1)
        p3 = GuidePoint(0.0, 0.0)

        // 取随机数的顺序与上游 createSonnetGuide 一致：形状 → 轨迹 1 → 轨迹 2 → 矩形 spline。
        val shapeCount = if (isHero) 6 else 3
        val shapeList = ArrayList<GuideShape>(shapeCount)
        repeat(shapeCount) {
            val type = (rng.nextDouble() * 4.0).toInt()
            val size = (if (isHero) 3.0 else 1.5) + rng.nextDouble() * 3.5
            val angle = rng.nextDouble() * PI * 2
            val speed = (15.0 + rng.nextDouble() * 45.0) * (if (isHero) 1.0 else 0.7)
            val rotSpeed = (rng.nextDouble() - 0.5) * 8.0
            shapeList += GuideShape(type, size, angle, speed, rotSpeed)
        }
        shapes = shapeList

        val trailList = ArrayList<GuideTrail>(2)
        if (isHero || rng.nextDouble() > 0.4) {
            // 轨迹 1：贴着文字穿插的 S 形丝线。
            val direction = if (rng.nextDouble() > 0.5) 1.0 else -1.0
            val yOffset = (rng.nextDouble() - 0.5) * fontSize * 0.8
            val delay = rng.nextDouble() * 0.15
            trailList += GuideTrail(
                p0 = GuidePoint(-direction * fontSize * 2.5, yOffset + fontSize * 1.5),
                p1 = GuidePoint(-direction * fontSize * 0.8, yOffset - fontSize * 2.0),
                p2 = GuidePoint(direction * fontSize * 0.8, yOffset + fontSize * 2.0),
                p3 = GuidePoint(direction * fontSize * 2.5, yOffset - fontSize * 1.5),
                delay = delay,
            )
        }
        if (isHero || rng.nextDouble() > 0.6) {
            // 轨迹 2：交叉回环（缎带）。
            val direction = if (rng.nextDouble() > 0.5) 1.0 else -1.0
            val delay = rng.nextDouble() * 0.1
            trailList += GuideTrail(
                p0 = GuidePoint(-fontSize * 2.0, -direction * fontSize * 1.8),
                p1 = GuidePoint(fontSize * 2.0, direction * fontSize * 1.8),
                p2 = GuidePoint(-fontSize * 2.0, direction * fontSize * 1.8),
                p3 = GuidePoint(fontSize * 2.0, -direction * fontSize * 1.8),
                delay = delay,
            )
        }
        trails = trailList

        rectSpline = if (rng.nextDouble() > 0.4) {
            val length = fontSize * (1.2 + rng.nextDouble() * 1.5)
            val thickness = (if (isHero) 6.0 else 3.0) + rng.nextDouble() * 8.0
            val angle = (rng.nextDouble() - 0.5) * PI
            val originX = (rng.nextDouble() - 0.5) * fontSize * 1.2
            val originY = (rng.nextDouble() - 0.5) * fontSize * 1.2
            val delay = rng.nextDouble() * 0.15
            val duration = 0.25 + rng.nextDouble() * 0.2
            GuideRectSpline(
                p0 = GuidePoint(originX, originY),
                p1 = GuidePoint(originX + cos(angle) * length, originY + sin(angle) * length),
                thickness = thickness,
                delay = delay,
                duration = duration,
            )
        } else {
            null
        }
    }

    /**
     * 画一帧引导线。`progress` 是 `0..1` 的线性进度（调用方按 `(time - startTime) / (endTime - startTime)`
     * 取并夹到 0..1；上游 `guideProgress` 即如此）。`scope` 的原点须在 placement 中心、不旋转。
     *
     * @param secondary 非强调段的颜色（上游 `theme.secondaryColor`）
     * @param accent 强调段（hero / semi-hero）的颜色（上游 `theme.accentColor`）
     */
    fun draw(scope: DrawScope, progress: Double, density: Float, secondary: Color, accent: Color) {
        val clamped = clamp01(progress)
        val color = rgbOnly(if (isHero) accent else secondary)
        val strokeAlpha = if (isHero) 0.82 else 0.55
        val layer = maxAlpha

        // 曲线 0→0.35 快速画出，0.4→0.7 淡出（上游 update 的前两行）。
        val drawProgress = clamp01(clamped / 0.35)
        val fadeOut = 1.0 - clamp01((clamped - 0.4) / 0.3)

        scope.withTransform({ scale(density, density, pivot = Offset.Zero) }) {
            if (drawProgress > 0.0 && fadeOut > 0.0) {
                // 引导线本体：20 段、尾细头粗的渐亮拖尾（上游 steps = 20）。
                val steps = 20
                var prev = p0
                for (index in 1..steps) {
                    val t = (index.toDouble() / steps) * drawProgress
                    val point = cubicPoint(p0, p1, p2, p3, t)
                    val intensity = (index.toDouble() / steps).pow(2)
                    val segmentAlpha = min(1.0, intensity * strokeAlpha * fadeOut * 1.6) * layer
                    val segmentWidth = (if (isHero) 2.5 else 1.5) + intensity * (if (isHero) 5.0 else 3.0)
                    drawLine(
                        color = color,
                        start = prev.toOffset(),
                        end = point.toOffset(),
                        strokeWidth = segmentWidth.toFloat(),
                        cap = StrokeCap.Butt,
                        alpha = segmentAlpha.toFloat(),
                    )
                    prev = point
                }
                // 星点头部：外圈光晕 + 纯白核心。
                val head = cubicPoint(p0, p1, p2, p3, drawProgress)
                drawCircle(
                    color = color,
                    radius = (if (isHero) 14.0 else 9.0).toFloat(),
                    center = head.toOffset(),
                    alpha = (0.5 * fadeOut * layer).toFloat(),
                )
                drawCircle(
                    color = Color.White,
                    radius = (if (isHero) 4.5 else 3.0).toFloat(),
                    center = head.toOffset(),
                    alpha = (fadeOut * layer).toFloat(),
                )
            }

            // 贴身丝线轨迹：彗星头 + 拖尾，不预先画完整条轨迹。
            for (trail in trails) {
                val localProg = (clamped - trail.delay) / 0.55
                if (localProg <= -0.15 || fadeOut <= 0.0) continue
                if (localProg <= 0.0 || localProg >= 1.3) continue
                val headT = min(1.0, localProg)
                val tailT = max(0.0, localProg - 0.35)
                if (headT > tailT) {
                    val steps = 25
                    var prev = cubicPoint(trail.p0, trail.p1, trail.p2, trail.p3, tailT)
                    for (index in 1..steps) {
                        val stepT = tailT + (index.toDouble() / steps) * (headT - tailT)
                        val point = cubicPoint(trail.p0, trail.p1, trail.p2, trail.p3, stepT)
                        val intensity = (index.toDouble() / steps).pow(2)
                        val alpha = intensity * strokeAlpha * fadeOut * 0.9 * layer
                        val width = (if (isHero) 2.0 else 1.0) + intensity * (if (isHero) 5.0 else 2.5)
                        drawLine(
                            color = color,
                            start = prev.toOffset(),
                            end = point.toOffset(),
                            strokeWidth = width.toFloat(),
                            cap = StrokeCap.Butt,
                            alpha = alpha.toFloat(),
                        )
                        prev = point
                    }
                }
                if (headT > 0.0 && headT < 1.0) {
                    val head = cubicPoint(trail.p0, trail.p1, trail.p2, trail.p3, headT)
                    drawCircle(
                        color = color,
                        radius = (if (isHero) 7.0 else 4.0).toFloat(),
                        center = head.toOffset(),
                        alpha = (0.9 * fadeOut * layer).toFloat(),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = (if (isHero) 2.5 else 1.5).toFloat(),
                        center = head.toOffset(),
                        alpha = (fadeOut * layer).toFloat(),
                    )
                    // 外圈「判定环」（节奏游戏感）。
                    drawCircle(
                        color = color,
                        radius = (if (isHero) 20.0 else 12.0).toFloat(),
                        center = head.toOffset(),
                        alpha = (0.4 * fadeOut * layer).toFloat(),
                        style = Stroke(
                            width = (if (isHero) 2.0 else 1.0).toFloat(),
                            cap = StrokeCap.Butt,
                        ),
                    )
                }
            }

            // 矩形 spline：头先长、尾后追，收尾时缩回（现代 HUD 风格）。
            val spline = rectSpline
            if (spline != null) {
                val localProg = (clamped - spline.delay) / spline.duration
                if (localProg > 0.0 && localProg < 1.3 && fadeOut > 0.0) {
                    val headT = clamp01(localProg * 1.5)
                    val tailT = clamp01((localProg - 0.3) * 1.5)
                    if (headT > tailT) {
                        val headX = spline.p0.x + (spline.p1.x - spline.p0.x) * headT
                        val headY = spline.p0.y + (spline.p1.y - spline.p0.y) * headT
                        val tailX = spline.p0.x + (spline.p1.x - spline.p0.x) * tailT
                        val tailY = spline.p0.y + (spline.p1.y - spline.p0.y) * tailT
                        drawLine(
                            color = color,
                            start = Offset(tailX.toFloat(), tailY.toFloat()),
                            end = Offset(headX.toFloat(), headY.toFloat()),
                            strokeWidth = spline.thickness.toFloat(),
                            cap = StrokeCap.Butt,
                            alpha = (strokeAlpha * fadeOut * 0.7 * layer).toFloat(),
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(tailX.toFloat(), tailY.toFloat()),
                            end = Offset(headX.toFloat(), headY.toFloat()),
                            strokeWidth = (spline.thickness * 0.3).toFloat(),
                            cap = StrokeCap.Butt,
                            alpha = (strokeAlpha * fadeOut * 0.9 * layer).toFloat(),
                        )
                    }
                }
            }

            // 小几何在 progress ≈ 0.3 起向外炸开（上游 burstProgress 与 ease）。
            val burstProgress = clamp01((clamped - 0.3) / 0.7)
            val burstEase = 1.0 - (1.0 - burstProgress).pow(3)
            for (shape in shapes) {
                val objectAlpha = (1.0 - burstProgress) * (if (isHero) 1.0 else 0.8)
                val fillAlpha = (if (isHero) 0.8 else 0.6) * objectAlpha * layer
                if (fillAlpha <= 0.0) continue
                val x = cos(shape.angle) * shape.speed * burstEase
                val y = sin(shape.angle) * shape.speed * burstEase
                val rotationDegrees = shape.rotSpeed * burstProgress * 180.0 / PI
                val shapeScale = 1.0 - burstProgress * 0.4
                withTransform({
                    translate(x.toFloat(), y.toFloat())
                    rotate(rotationDegrees.toFloat(), pivot = Offset.Zero)
                    scale(shapeScale.toFloat(), shapeScale.toFloat(), pivot = Offset.Zero)
                }) {
                    when (shape.type) {
                        0 -> drawCircle(color, shape.size.toFloat(), Offset.Zero, alpha = fillAlpha.toFloat())
                        1 -> drawRect(
                            color = color,
                            topLeft = Offset((-shape.size).toFloat(), (-shape.size).toFloat()),
                            size = Size((shape.size * 2.0).toFloat(), (shape.size * 2.0).toFloat()),
                            alpha = fillAlpha.toFloat(),
                        )
                        2 -> {
                            drawLine(
                                color = color,
                                start = Offset((-shape.size).toFloat(), 0f),
                                end = Offset(shape.size.toFloat(), 0f),
                                strokeWidth = 2f,
                                cap = StrokeCap.Butt,
                                alpha = fillAlpha.toFloat(),
                            )
                            drawLine(
                                color = color,
                                start = Offset(0f, (-shape.size).toFloat()),
                                end = Offset(0f, shape.size.toFloat()),
                                strokeWidth = 2f,
                                cap = StrokeCap.Butt,
                                alpha = fillAlpha.toFloat(),
                            )
                        }
                        else -> {
                            val diamond = Path().apply {
                                moveTo(0f, (-shape.size).toFloat())
                                lineTo(shape.size.toFloat(), 0f)
                                lineTo(0f, shape.size.toFloat())
                                lineTo((-shape.size).toFloat(), 0f)
                                close()
                            }
                            drawPath(diamond, color, alpha = fillAlpha.toFloat())
                        }
                    }
                }
            }
        }
    }
}

// ─── 开放画框 ────────────────────────────────────────────────────

/** 某段是否加开放画框、用哪一版（上游 `SonnetFrameDecorSpec`）。 */
internal data class SonnetFrameSpec(
    val applied: Boolean,
    val variant: Int,
)

private data class FrameCorner(val x: Double, val y: Double, val sx: Double, val sy: Double)

private data class FrameSide(val startX: Double, val startY: Double, val endX: Double, val endY: Double)

private data class FrameDimensions(val width: Double, val height: Double)

/**
 * 开放画框：四边顺时针描出、四角永远留缺口、四角位置再长出一小组花/角标/菱形/三角。
 *
 * 实例带 `placement`：调用方用它的 `centerX/centerY` 平移、`rotation` 旋转后调用 [draw]。
 * 对应上游 `buildSonnetFrameDecor`。画框本体颜色为 `primary` 压暗 0.55（上游 `dimmedColor(primary, 0.55)`），
 * 花瓣中心与三角旁的小圆点用纯白；`secondary` / `accent` 在画框里不参与（保留在签名里对齐引导线）。
 *
 * 可见/生长时间：`startTime` = 段内第一个 glyph 的起点（缺 glyph 时用 `segment.start`），
 * `endTime = startTime + resolveSonnetGlyphMotionDuration(shotWindow) * 1.25`。
 * 每帧 `progress = clamp01((time - startTime) / max(0.001, endTime - startTime))`，直接调用 `draw`；
 * 进度为 0 时内部等价于 alpha 0（不画）。画框长成后保持不动，所以同一 progress 重复调用结果相同。
 */
internal class SonnetFrameDecorInstance internal constructor(
    val placement: SonnetPlacement,
    val startTime: Double,
    val endTime: Double,
    private val variant: Int,
    private val fontSize: Double,
    frameWidth: Double,
    frameHeight: Double,
) {

    private val pad: Double = clamp(fontSize * 0.22, 8.0, 20.0)
    private val halfW: Double = frameWidth / 2.0 + pad
    private val halfH: Double = frameHeight / 2.0 + pad
    private val cornerGap: Double = clamp(
        min(halfW, halfH) * (if (variant == 1) 0.42 else 0.3),
        6.0,
        30.0,
    )
    private val strokeWidth: Double = clamp(fontSize * 0.03, 1.2, 2.2)

    /** 顺时针：左上 → 右上 → 右下 → 左下（上游 `resolveCorners`）。 */
    private val corners: List<FrameCorner> = listOf(
        FrameCorner(-halfW, -halfH, -1.0, -1.0),
        FrameCorner(halfW, -halfH, 1.0, -1.0),
        FrameCorner(halfW, halfH, 1.0, 1.0),
        FrameCorner(-halfW, halfH, -1.0, 1.0),
    )

    /**
     * 画一帧画框。`scope` 原点须在 placement 中心、且已按 `placement.rotation` 旋转（画框容器随文字旋转）；
     * 内部再乘 `density`，几何按 dp。`progress` 为 `0..1` 线性进度。
     *
     * @param primary 主题主色；上游取它压暗 0.55 作为画框色
     * @param secondary 上游画框不使用，保留以与引导线签名对齐
     * @param accent 上游画框不使用，保留以与引导线签名对齐
     */
    @Suppress("UNUSED_PARAMETER")
    fun draw(
        scope: DrawScope,
        progress: Double,
        density: Float,
        primary: Color,
        secondary: Color,
        accent: Color,
    ) {
        val clamped = clamp01(progress)
        val eased = SonnetCamera.easeExpoOut(clamped)
        if (eased <= 0.0) return
        val color = dimmedColor(primary)
        scope.withTransform({ scale(density, density, pivot = Offset.Zero) }) {
            drawSides(eased, color)
            when (variant) {
                0 -> drawCornerTicks(eased, color)
                1 -> drawCornerFlowers(eased, color)
                2 -> drawBrackets(eased, color)
                else -> drawCornerTriangles(eased, color)
            }
        }
    }

    /** 第 [side] 条边（顺时针）的可见起止：两端各按 cornerGap 内缩，所以四角永远不合拢。 */
    private fun sideEnds(side: Int): FrameSide {
        val from = corners[side]
        val to = corners[(side + 1) % 4]
        val insetX = if (to.x == from.x) 0.0 else cornerGap * (if (to.x > from.x) 1.0 else -1.0)
        val insetY = if (to.y == from.y) 0.0 else cornerGap * (if (to.y > from.y) 1.0 else -1.0)
        return FrameSide(
            startX = from.x + insetX,
            startY = from.y + insetY,
            endX = to.x - insetX,
            endY = to.y - insetY,
        )
    }

    /** 四角装饰各自的弹性出场进度：错开 0.14 一个角，从 eased 0.35 起。 */
    private fun ornamentProgress(eased: Double, corner: Int): Double =
        easeSonnetElasticOut(clamp01((eased - 0.35 - corner * 0.14) / 0.3))

    /** 四条边各占 0.2 的启动时间、0.4 的描出时间（variant 3 为虚线）。 */
    private fun DrawScope.drawSides(eased: Double, color: Color) {
        val dashed = variant == 3
        for (side in 0 until 4) {
            val sideProgress = clamp01((eased - side * 0.2) / 0.4)
            if (sideProgress <= 0.0) continue
            val edge = sideEnds(side)
            val tipX = edge.startX + (edge.endX - edge.startX) * sideProgress
            val tipY = edge.startY + (edge.endY - edge.startY) * sideProgress
            if (!dashed) {
                drawLine(
                    color = color,
                    start = Offset(edge.startX.toFloat(), edge.startY.toFloat()),
                    end = Offset(tipX.toFloat(), tipY.toFloat()),
                    strokeWidth = strokeWidth.toFloat(),
                    cap = StrokeCap.Butt,
                    alpha = 0.85f,
                )
                continue
            }
            val sideLength = hypot(edge.endX - edge.startX, edge.endY - edge.startY)
            if (sideLength < 1.0) continue
            val ux = (edge.endX - edge.startX) / sideLength
            val uy = (edge.endY - edge.startY) / sideLength
            val dash = clamp(fontSize * 0.14, 5.0, 8.0)
            val gap = dash * 0.7
            val traced = sideLength * sideProgress
            var offset = 0.0
            while (offset + dash <= traced + 0.001) {
                drawLine(
                    color = color,
                    start = Offset(
                        (edge.startX + ux * offset).toFloat(),
                        (edge.startY + uy * offset).toFloat(),
                    ),
                    end = Offset(
                        (edge.startX + ux * (offset + dash)).toFloat(),
                        (edge.startY + uy * (offset + dash)).toFloat(),
                    ),
                    strokeWidth = strokeWidth.toFloat(),
                    cap = StrokeCap.Butt,
                    alpha = 0.85f,
                )
                offset += dash + gap
            }
        }
    }

    /** variant 0：四角外侧的裁切标记（crop-mark）。 */
    private fun DrawScope.drawCornerTicks(eased: Double, color: Color) {
        val arm = clamp(pad * 0.8, 5.0, 12.0)
        val offset = 3.0
        corners.forEachIndexed { index, corner ->
            val op = ornamentProgress(eased, index)
            if (op <= 0.02) return@forEachIndexed
            val innerX = corner.x + corner.sx * offset
            val innerY = corner.y + corner.sy * offset
            val path = Path().apply {
                moveTo((innerX + corner.sx * arm * op).toFloat(), innerY.toFloat())
                lineTo(innerX.toFloat(), innerY.toFloat())
                lineTo(innerX.toFloat(), (innerY + corner.sy * arm * op).toFloat())
            }
            drawPath(
                path = path,
                color = color,
                alpha = (0.9 * min(1.0, op)).toFloat(),
                style = Stroke(width = strokeWidth.toFloat(), cap = StrokeCap.Butt, join = StrokeJoin.Miter),
            )
        }
    }

    /** variant 1：四角开一朵四瓣花。 */
    private fun DrawScope.drawCornerFlowers(eased: Double, color: Color) {
        val radius = clamp(pad * 0.55, 4.0, 9.0)
        corners.forEachIndexed { index, corner ->
            val op = ornamentProgress(eased, index)
            if (op <= 0.02) return@forEachIndexed
            val petal = (radius * 0.44 * op).toFloat()
            drawCircle(color, petal, Offset((corner.x - radius).toFloat(), corner.y.toFloat()), alpha = 0.8f)
            drawCircle(color, petal, Offset((corner.x + radius).toFloat(), corner.y.toFloat()), alpha = 0.8f)
            drawCircle(color, petal, Offset(corner.x.toFloat(), (corner.y - radius).toFloat()), alpha = 0.8f)
            drawCircle(color, petal, Offset(corner.x.toFloat(), (corner.y + radius).toFloat()), alpha = 0.8f)
            drawCircle(
                color = Color.White,
                radius = (radius * 0.3 * op).toFloat(),
                center = Offset(corner.x.toFloat(), corner.y.toFloat()),
                alpha = 0.5f,
            )
        }
    }

    /** variant 2：双层直角括号 + 每条边中点的菱形。 */
    private fun DrawScope.drawBrackets(eased: Double, color: Color) {
        val arm = clamp(pad, 6.0, 14.0)
        val offset = 2.5
        corners.forEachIndexed { index, corner ->
            val op = ornamentProgress(eased, index)
            if (op <= 0.02) return@forEachIndexed
            val innerX = corner.x + corner.sx * offset
            val innerY = corner.y + corner.sy * offset
            val outer = Path().apply {
                moveTo((innerX + corner.sx * arm * op).toFloat(), innerY.toFloat())
                lineTo(innerX.toFloat(), innerY.toFloat())
                lineTo(innerX.toFloat(), (innerY + corner.sy * arm * op).toFloat())
            }
            drawPath(
                path = outer,
                color = color,
                alpha = 0.9f,
                style = Stroke(width = (strokeWidth * 1.4).toFloat(), cap = StrokeCap.Butt, join = StrokeJoin.Miter),
            )
            val inner = Path().apply {
                moveTo(
                    (innerX + corner.sx * (arm * op + 4.0)).toFloat(),
                    (innerY + corner.sy * 4.0).toFloat(),
                )
                lineTo(
                    (innerX + corner.sx * 4.0).toFloat(),
                    (innerY + corner.sy * 4.0).toFloat(),
                )
                lineTo(
                    (innerX + corner.sx * 4.0).toFloat(),
                    (innerY + corner.sy * (arm * op + 4.0)).toFloat(),
                )
            }
            drawPath(
                path = inner,
                color = color,
                alpha = 0.5f,
                style = Stroke(width = (strokeWidth * 0.8).toFloat(), cap = StrokeCap.Butt, join = StrokeJoin.Miter),
            )
        }
        val diamond = clamp(pad * 0.45, 3.5, 7.0)
        for (side in 0 until 4) {
            val op = ornamentProgress(eased, side)
            if (op <= 0.02) continue
            val edge = sideEnds(side)
            val midX = (edge.startX + edge.endX) / 2.0
            val midY = (edge.startY + edge.endY) / 2.0
            val size = diamond * op
            val path = Path().apply {
                moveTo(midX.toFloat(), (midY - size).toFloat())
                lineTo((midX + size).toFloat(), midY.toFloat())
                lineTo(midX.toFloat(), (midY + size).toFloat())
                lineTo((midX - size).toFloat(), midY.toFloat())
                close()
            }
            drawPath(path = path, color = color, alpha = 0.85f)
        }
    }

    /** variant 3：四角沿对角线向外的小三角 + 角点圆点（虚线边由 [drawSides] 负责）。 */
    private fun DrawScope.drawCornerTriangles(eased: Double, color: Color) {
        val size = clamp(pad * 0.6, 4.0, 9.0)
        val offset = 2.0
        val inverseSqrt2 = 1.0 / sqrt(2.0)
        corners.forEachIndexed { index, corner ->
            val op = ornamentProgress(eased, index)
            if (op <= 0.02) return@forEachIndexed
            val diagX = corner.sx * inverseSqrt2
            val diagY = corner.sy * inverseSqrt2
            val perpX = corner.sy * inverseSqrt2
            val perpY = -corner.sx * inverseSqrt2
            val tipX = corner.x + diagX * (offset + size * op)
            val tipY = corner.y + diagY * (offset + size * op)
            val baseX = corner.x + diagX * offset
            val baseY = corner.y + diagY * offset
            val half = size * 0.7 * op
            val path = Path().apply {
                moveTo(tipX.toFloat(), tipY.toFloat())
                lineTo((baseX + perpX * half).toFloat(), (baseY + perpY * half).toFloat())
                lineTo((baseX - perpX * half).toFloat(), (baseY - perpY * half).toFloat())
                close()
            }
            drawPath(path = path, color = color, alpha = 0.85f)
            drawCircle(
                color = color,
                radius = strokeWidth.toFloat(),
                center = Offset(corner.x.toFloat(), corner.y.toFloat()),
                alpha = 0.9f,
            )
        }
    }
}

/**
 * 开放画框的工厂与规格判定（上游 `resolveSonnetFrameDecorSpec` / `buildSonnetFrameDecor` 的入口部分）。
 */
internal object SonnetFrameDecor {

    /** 上游 `SONNET_FRAME_DECOR_PROBABILITY`。 */
    const val PROBABILITY: Double = 0.4

    /** 上游 `SONNET_FRAME_DECOR_VARIANTS`。 */
    const val VARIANTS: Int = 4

    /**
     * 该段是否加画框、用哪一版。
     *
     * 上游哈希输入为 `[text, startOffset, endOffset, 'frame-decor'].join(':')`；
     * 本端 [SonnetSegment] 没有字符偏移，改用 `text` / `start` / `end` 参与同一 FNV-1a 哈希，
     * 仍是「同一段在 seek、回放、重建下结果一致」。因为输入不同，本端抽中的段与上游**不保证相同**，
     * 但命中概率 `(hash & 1023) / 1024 < 0.4` 与变体映射 `(hash >>> 10) % 4` 保持原样。
     */
    fun resolveSpec(segment: SonnetSegment): SonnetFrameSpec {
        val hash = SonnetRandom.hash("${segment.text}:${segment.start}:${segment.end}:frame-decor")
        return SonnetFrameSpec(
            applied = ((hash and 1023L) / 1024.0) < PROBABILITY,
            variant = ((hash ushr 10) % VARIANTS).toInt(),
        )
    }

    /**
     * 为一个 placement 建开放画框；`decoration` 角色、或该段未抽中时返回 null。
     *
     * @param seed 场景种子。上游画框的挑选只由 segment 决定（无随机），这里保留参数以便与
     *        引导线的创建对齐；当前不参与绘制。
     * @param width 舞台宽度（dp），仅在 placement 没有 glyph、无法从字形反推文字宽高时兜底。
     * @param height 舞台高度（dp），同 `width` 的兜底用途。
     * @param shotStartTime 镜头开始时刻（秒），与 `shotEndTime` 一起决定生长时长：上游
     *        `resolveSonnetGlyphMotionDuration(shotWindow) * 1.25`；默认退化为该语义段自身的演唱窗口
     *        （`segment.start..segment.end`）。接入时建议传入真实镜头起止，否则生长会偏快。
     */
    @Suppress("UNUSED_PARAMETER")
    fun create(
        placement: SonnetPlacement,
        seed: Int,
        width: Double,
        height: Double,
        shotStartTime: Double = placement.segment.start,
        shotEndTime: Double = placement.segment.end,
    ): SonnetFrameDecorInstance? {
        if (placement.role == SonnetRole.DECORATION) return null
        val spec = resolveSpec(placement.segment)
        if (!spec.applied) return null
        val firstGlyphStart = placement.glyphs.firstOrNull()?.startTime ?: placement.segment.start
        val growDuration = resolveGlyphMotionDuration(shotStartTime, shotEndTime) * 1.25
        val dimensions = resolveFrameLocalDimensions(placement, width, height)
        return SonnetFrameDecorInstance(
            placement = placement,
            startTime = firstGlyphStart,
            endTime = firstGlyphStart + growDuration,
            variant = spec.variant,
            fontSize = placement.fontDp,
            frameWidth = dimensions.width,
            frameHeight = dimensions.height,
        )
    }
}

// ─── 画框几何推导（补齐 SonnetPlacement 缺的 measuredWidth/measuredHeight） ──────────

/** 上游 `resolveSonnetGlyphMotionDuration`（`sonnetGlyphLayout.ts:27-31`）。 */
private fun resolveGlyphMotionDuration(shotStartTime: Double, shotEndTime: Double): Double {
    val shotDuration = max(0.001, shotEndTime - shotStartTime)
    val preferred = min(1.8, max(0.65, shotDuration * 0.42))
    return min(preferred, shotDuration * 0.72)
}

/**
 * 画框的本地文字尺寸。上游直接读 `placement.measuredWidth/measuredHeight` 再对 90° 奇数倍旋转做一次宽高对调
 * （`resolveSonnetFrameLocalDimensions`）；本端 [SonnetPlacement] 没有这两个字段，于是从
 * `glyphs.baseX/baseY` 反推「旋转前」的文字宽高：
 *
 *  - 横排：`glyph` 在旋转前沿 local x 等间距排开，总 advance 由「首末中心距 × n/(n-1)」还原；
 *    单个字用 `fontDp`（CJK）或 `fontDp*0.6`（拉丁）估算；高固定取上游的 `fontSize * 1.2`。
 *  - 竖排（CJK）：上游 `measuredWidth` 取单字 advance（≈ `fontDp`），`measuredHeight = 字数 * fontDp * 0.9`。
 *  - 没有 glyph（极少数空段）：用 `text.length * fontDp` 估宽并夹在 `0.82 * width` 内，高 `fontDp * 1.2`。
 *
 * 这只是为了让画框套住文字，不是排版本身；若将来 [SonnetPlacement] 补上 measured 字段，应改回直接读取。
 */
private fun resolveFrameLocalDimensions(
    placement: SonnetPlacement,
    stageWidth: Double,
    stageHeight: Double,
): FrameDimensions {
    val quarterTurns = round(placement.rotation / (PI / 2)).toInt()
    val snappedRotation = quarterTurns * (PI / 2)
    val oddQuarterTurn = abs(placement.rotation - snappedRotation) < 1e-6 && abs(quarterTurns % 2) == 1
    val measured = measuredDimensions(placement, stageWidth, stageHeight, oddQuarterTurn)
    return if (oddQuarterTurn) {
        FrameDimensions(width = measured.height, height = measured.width)
    } else {
        measured
    }
}

/** 上游排版层给出的 `measuredWidth/measuredHeight`（旋转前的文字盒）。 */
private fun measuredDimensions(
    placement: SonnetPlacement,
    stageWidth: Double,
    stageHeight: Double,
    oddQuarterTurn: Boolean,
): FrameDimensions {
    val font = placement.fontDp
    val glyphs = placement.glyphs
    if (placement.vertical) {
        val count = max(1, glyphs.size)
        val height = if (glyphs.isEmpty()) {
            min(stageHeight * 0.82, max(1, placement.segment.text.length) * font * 0.9)
        } else {
            count * font * 0.9
        }
        return FrameDimensions(width = font, height = height)
    }
    val advance = if (glyphs.isNotEmpty()) {
        estimateHorizontalAdvance(placement, stageWidth, font)
    } else {
        min(stageWidth * 0.82, max(1, placement.segment.text.length) * font * 0.8)
    }
    // 上游对非 CJK 竖排会先按「旋转后」的宽高定义 measured，随后 resolveSonnetFrameLocalDimensions 再对调回来。
    return if (oddQuarterTurn) {
        FrameDimensions(width = font * 1.2, height = advance)
    } else {
        FrameDimensions(width = advance, height = font * 1.2)
    }
}

/** 横排文字总 advance 的估算：优先从字形中心还原，退化到按字数估。 */
private fun estimateHorizontalAdvance(placement: SonnetPlacement, stageWidth: Double, font: Double): Double {
    val glyphs = placement.glyphs
    if (glyphs.size >= 2) {
        val cosR = cos(placement.rotation)
        val sinR = sin(placement.rotation)
        var minX = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        for (glyph in glyphs) {
            val dx = glyph.baseX - placement.centerX
            val dy = glyph.baseY - placement.centerY
            // 反旋转到 placement 的本地轴，消掉 rotation 的影响。
            val localX = dx * cosR + dy * sinR
            if (localX < minX) minX = localX
            if (localX > maxX) maxX = localX
        }
        val span = maxX - minX
        if (span > 0.0) return span * glyphs.size / (glyphs.size - 1)
    }
    if (glyphs.size == 1) {
        return font * if (isCjkGlyph(glyphs.first().char)) 1.0 else 0.6
    }
    return min(stageWidth * 0.82, max(1, placement.segment.text.length) * font * 0.8)
}

private fun isCjkGlyph(char: String): Boolean {
    if (char.isEmpty()) return false
    val codePoint = char.codePointAt(0)
    return codePoint in 0x4E00..0x9FFF ||
        codePoint in 0x3040..0x30FF ||
        codePoint in 0xAC00..0xD7AF
}
