package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color
import dev.folia.domain.lyrics.sonnet.SonnetShotKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 商籁背景装饰与文字固定几何：上游 `sonnetBackgroundDecor.ts` / `sonnetTextFixedGeo.ts` 的纯数据移植。
 *
 * 这一层只把种子换成「几何记录 + 摆放参数」，不接触 Canvas；绘制方按 (x, y) 平移、按 rotation 旋转、
 * 用 density 缩放，图标用本端的 Lucide painter 画。坐标是场景中心原点的 dp（CSS px）。
 */
internal data class SonnetDecorParticle(
    val graphics: SonnetGraphics?,
    /** 图标在主题图标列表里的下标；形状粒子为 -1。 */
    val iconIndex: Int,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val iconSize: Double,
    val iconBaseAlpha: Double,
    val iconEntryPhase: Double,
    val iconPreferredDuration: Double,
    val iconPhase: Double,
)

internal data class SonnetDecorPlan(
    val variant: Int,
    val particles: List<SonnetDecorParticle>,
)

/**
 * 上游 `buildSonnetBackgroundDecor`：按种子选 6 种布局之一，形状粒子与主题图标按
 * `buildSonnetIconParticleIndices` 的槽位交错。
 */
internal object SonnetBackgroundDecor {

    const val VARIANT_COUNT = 6

    /** 上游 `SonnetDecorShape`。 */
    private enum class DecorShape {
        SQUARE, DIAMOND, SPARKLE, PLUS, RING, TRIANGLE, HEXAGON, BAR, DOT, CHEVRON,
    }

    /** 上游 `SHAPE_PALETTES`，下标即变体号。 */
    private val SHAPE_PALETTES: List<List<DecorShape>> = listOf(
        listOf(DecorShape.SQUARE, DecorShape.DIAMOND, DecorShape.SPARKLE),
        listOf(DecorShape.RING, DecorShape.HEXAGON, DecorShape.DOT),
        listOf(DecorShape.BAR, DecorShape.PLUS, DecorShape.SQUARE),
        listOf(DecorShape.TRIANGLE, DecorShape.DIAMOND, DecorShape.PLUS),
        listOf(DecorShape.DOT, DecorShape.RING, DecorShape.SPARKLE),
        listOf(DecorShape.CHEVRON, DecorShape.BAR, DecorShape.HEXAGON),
    )

    /** 上游 `resolveSonnetBackgroundDecorVariant`：`mix(seed, 0xc2b2ae35) % 6`。 */
    fun resolveVariant(seed: Long): Int =
        SonnetMgSupport.resolveVariant(seed, 0xc2b2ae35L, VARIANT_COUNT)

    fun build(
        kind: SonnetShotKind,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
        iconCount: Int,
    ): SonnetDecorPlan {
        val variant = resolveVariant(seed)
        val palette = SHAPE_PALETTES[variant]
        val particleCount = if (kind == SonnetShotKind.TYPE_IMPACT) 24 else 12
        val iconParticleIndices = buildIconParticleIndices(iconCount, particleCount, seed)
        val hasIcons = iconCount > 0
        val particles = ArrayList<SonnetDecorParticle>(particleCount)

        for (i in 0 until particleCount) {
            // pSize 是名义半尺寸；上游 `4 + (seed + i) % 12`。
            val pSize = 4.0 + SonnetMgSupport.uMod(seed + i, 12).toDouble()
            val iconTextureIndex = iconParticleIndices[i]
            // 摆放对形状与图标一视同仁。
            val placement = resolvePlacement(variant, i, particleCount, seed, width, height)

            if (hasIcons && iconTextureIndex != null) {
                // 上游 |seed + i * 17| 的取模；seed 是无符号 Long，绝对值与取模都在 Long 上做。
                val iconSeed = abs(seed + i * 17L)
                particles += SonnetDecorParticle(
                    graphics = null,
                    iconIndex = iconTextureIndex,
                    x = placement.x,
                    y = placement.y,
                    rotation = placement.rotation,
                    iconSize = pSize * 7,
                    iconBaseAlpha = 0.85,
                    iconEntryPhase = 0.0,
                    iconPreferredDuration = 0.62 + (iconSeed % 4L) * 0.08,
                    iconPhase = (iconSeed % 31L) * 0.2,
                )
            } else {
                val shape = palette[SonnetMgSupport.uMod(seed + i, palette.size)]
                val color = if (i % 2 == 0) primary else secondary
                val alpha = 0.55 + SonnetMgSupport.hash01(seed, i, 59L) * 0.3
                val graphics = SonnetGraphics(seed)
                drawDecorShape(graphics, shape, pSize, color, alpha)
                particles += SonnetDecorParticle(
                    graphics = graphics,
                    iconIndex = -1,
                    x = placement.x,
                    y = placement.y,
                    rotation = placement.rotation,
                    iconSize = 0.0,
                    iconBaseAlpha = 0.0,
                    iconEntryPhase = 0.0,
                    iconPreferredDuration = 0.0,
                    iconPhase = 0.0,
                )
            }
        }

        return SonnetDecorPlan(variant, particles)
    }

    /** 上游 `buildSonnetIconParticleIndices`：把图标均匀摊到粒子槽位，`null` 表示该槽位是形状。 */
    private fun buildIconParticleIndices(iconCount: Int, particleCount: Int, seed: Long): List<Int?> {
        val safeIconCount = max(0, iconCount)
        val safeParticleCount = max(0, particleCount)
        if (safeIconCount == 0) return List(safeParticleCount) { null }

        val iconParticleCount = min(
            safeParticleCount,
            max(ceil(safeParticleCount / 4.0).toInt(), safeIconCount),
        )
        var emittedIconCount = 0
        return List(safeParticleCount) { index ->
            val previousBand = Math.floor(
                index.toDouble() * iconParticleCount / safeParticleCount.toDouble(),
            ).toInt()
            val currentBand = Math.floor(
                (index + 1).toDouble() * iconParticleCount / safeParticleCount.toDouble(),
            ).toInt()
            if (currentBand == previousBand) {
                null
            } else {
                val iconIndex = ((seed + emittedIconCount) % safeIconCount.toLong()).toInt()
                emittedIconCount += 1
                iconIndex
            }
        }
    }

    /** 上游 `resolvePlacement`：`hw/hh` 为半宽高，`radius` 取短边；抖动是 0..1 哈希减 0.5 再乘范围。 */
    private class Placement(val x: Double, val y: Double, val rotation: Double)

    private fun resolvePlacement(
        variant: Int,
        index: Int,
        count: Int,
        seed: Long,
        width: Double,
        height: Double,
    ): Placement {
        val hw = width / 2
        val hh = height / 2
        val radius = min(width, height)
        fun jitter(salt: Long, range: Double): Double =
            (SonnetMgSupport.hash01(seed, index, salt) - 0.5) * range
        val baseRotation = SonnetMgSupport.hash01(seed, index, 11L) * PI * 2

        return when (variant) {
            1 -> {
                // 两圈同心轨道，粒子沿环前进。
                val ring = (index % 2).toDouble()
                val ringRadius = radius * (0.36 + ring * 0.26)
                val angle = (index.toDouble() / count) * PI * 4 + jitter(13L, 0.35)
                Placement(
                    x = cos(angle) * ringRadius,
                    y = sin(angle) * ringRadius * 0.86,
                    rotation = angle + PI / 2,
                )
            }
            2 -> {
                // 上下交替的边缘带。
                val side = if (index % 2 == 0) -1.0 else 1.0
                val t = (floor(index.toDouble() / 2) + 0.5) / max(1.0, floor(count.toDouble() / 2))
                Placement(
                    x = -hw + width * (0.06 + 0.88 * t) + jitter(17L, width * 0.03),
                    y = side * hh * 0.78 + jitter(19L, height * 0.05),
                    rotation = if (side < 0) 0.0 else PI,
                )
            }
            3 -> {
                // 四个角上的松散簇。
                val corner = index % 4
                val sx = if (corner % 2 == 0) -1.0 else 1.0
                val sy = if (corner < 2) -1.0 else 1.0
                Placement(
                    x = sx * hw * 0.68 + jitter(23L, width * 0.12),
                    y = sy * hh * 0.62 + jitter(29L, height * 0.12),
                    rotation = baseRotation,
                )
            }
            4 -> {
                // 抖动过的星座网格。
                val cols = 6
                val rows = 4
                val col = index % cols
                val row = (index / cols) % rows
                Placement(
                    x = -hw * 0.8 + (col.toDouble() / (cols - 1)) * hw * 1.6 +
                        jitter(31L, width * 0.06),
                    y = -hh * 0.72 + (row.toDouble() / (rows - 1)) * hh * 1.44 +
                        jitter(37L, height * 0.06),
                    rotation = baseRotation,
                )
            }
            5 -> {
                // 左右镜像的竖列。
                val side = if (index % 2 == 0) -1.0 else 1.0
                val t = (floor(index.toDouble() / 2) + 0.5) / max(1.0, ceil(count.toDouble() / 2))
                Placement(
                    x = side * hw * 0.74 + jitter(41L, width * 0.04),
                    y = -hh * 0.8 + t * hh * 1.6 + jitter(43L, height * 0.05),
                    rotation = if (side < 0) PI else 0.0,
                )
            }
            else -> {
                // 原始均布散点。
                Placement(
                    x = -hw + width * SonnetMgSupport.hash01(seed, index, 47L),
                    y = -hh + height * SonnetMgSupport.hash01(seed, index, 53L),
                    rotation = baseRotation,
                )
            }
        }
    }

    /** 上游 `drawShape`：所有形状以 (0,0) 为中心，`pSize` 是名义半尺寸。 */
    private fun drawDecorShape(
        g: SonnetGraphics,
        shape: DecorShape,
        pSize: Double,
        color: Color,
        alpha: Double,
    ) {
        when (shape) {
            DecorShape.DIAMOND -> {
                g.moveTo(0.0, -pSize)
                    .lineTo(pSize, 0.0)
                    .lineTo(0.0, pSize)
                    .lineTo(-pSize, 0.0)
                    .fill(color, alpha * 0.85)
            }
            DecorShape.SPARKLE -> {
                g.moveTo(0.0, -pSize * 1.5)
                    .quadraticCurveTo(0.0, 0.0, pSize * 1.5, 0.0)
                    .quadraticCurveTo(0.0, 0.0, 0.0, pSize * 1.5)
                    .quadraticCurveTo(0.0, 0.0, -pSize * 1.5, 0.0)
                    .quadraticCurveTo(0.0, 0.0, 0.0, -pSize * 1.5)
                    .fill(color, alpha * 1.2)
            }
            DecorShape.PLUS -> {
                val arm = pSize * 0.34
                g.rect(-pSize, -arm, pSize * 2, arm * 2).fill(color, alpha * 0.9)
                g.rect(-arm, -pSize, arm * 2, pSize * 2).fill(color, alpha * 0.9)
            }
            DecorShape.RING -> {
                g.circle(0.0, 0.0, pSize).stroke(color, max(1.0, pSize * 0.22), alpha * 0.9)
            }
            DecorShape.TRIANGLE -> {
                g.moveTo(0.0, -pSize)
                    .lineTo(pSize * 0.9, pSize * 0.7)
                    .lineTo(-pSize * 0.9, pSize * 0.7)
                    .lineTo(0.0, -pSize)
                    .fill(color, alpha * 0.85)
            }
            DecorShape.HEXAGON -> {
                for (j in 0..6) {
                    val angle = (j * PI) / 3.0
                    val x = sin(angle) * pSize
                    val y = -cos(angle) * pSize
                    if (j == 0) g.moveTo(x, y) else g.lineTo(x, y)
                }
                g.stroke(color, max(1.0, pSize * 0.16), alpha)
            }
            DecorShape.BAR -> {
                g.rect(-pSize, -pSize * 0.18, pSize * 2, pSize * 0.36).fill(color, alpha * 0.85)
            }
            DecorShape.DOT -> {
                g.circle(0.0, 0.0, pSize * 0.34).fill(color, alpha)
            }
            DecorShape.CHEVRON -> {
                g.moveTo(-pSize * 0.5, -pSize * 0.55)
                    .lineTo(pSize * 0.35, 0.0)
                    .lineTo(-pSize * 0.5, pSize * 0.55)
                    .stroke(color, max(1.5, pSize * 0.2), alpha)
            }
            DecorShape.SQUARE -> {
                g.rect(-pSize / 2, -pSize / 2, pSize, pSize).fill(color, alpha)
            }
        }
    }
}

internal data class SonnetTextFixedGeoPlan(
    val graphics: SonnetGraphics,
    val rotation: Double,
)

/**
 * 上游 `sonnetTextFixedGeo.ts`：普通 Sonnet 文字后面那块确定性固定几何。
 *
 * 7 个变体：4 个 hollow（直框 / 旋转框 / 轨道十字 / 分拱）+ 3 个 solid（圆底斜线 / 音符阶梯 / 弯折线）。
 * 颜色规则：基本色按 `seed` 奇偶取 primary/secondary；music-steps、bent-lines 用 accent/secondary。
 */
internal object SonnetTextFixedGeo {

    private enum class HollowVariant { STRAIGHT_FRAME, ROTATED_FRAME, ORBIT_CROSSHAIR, SPLIT_ARCHES }

    private enum class SolidVariant { ORB_HATCH, MUSIC_STEPS, BENT_LINES }

    private sealed interface FixedGeoPlan {
        data class Hollow(val variant: HollowVariant) : FixedGeoPlan
        data class Solid(val variant: SolidVariant) : FixedGeoPlan
    }

    private val HOLLOW_VARIANTS = listOf(
        HollowVariant.STRAIGHT_FRAME,
        HollowVariant.ROTATED_FRAME,
        HollowVariant.ORBIT_CROSSHAIR,
        HollowVariant.SPLIT_ARCHES,
    )

    private val SOLID_VARIANTS = listOf(
        SolidVariant.ORB_HATCH,
        SolidVariant.MUSIC_STEPS,
        SolidVariant.BENT_LINES,
    )

    /** 上游 `resolveHollowVariant`：`floor(seed / divisor) + offset` 再对 4 取模。 */
    private fun resolveHollowVariant(seed: Int, divisor: Int, offset: Int): HollowVariant {
        val index = Math.floorDiv(seed, divisor) + offset
        return HOLLOW_VARIANTS[Math.floorMod(index, HOLLOW_VARIANTS.size)]
    }

    /** 上游 `resolveSonnetTextFixedGeoPlan` 的 hollow/solid 分类与变体选择。 */
    private fun resolvePlan(seed: Int, isChorusEffect: Boolean): FixedGeoPlan {
        if (isChorusEffect) {
            val chorusSeed = Math.floorMod(seed, 10)
            if (chorusSeed < 9) {
                return FixedGeoPlan.Hollow(resolveHollowVariant(seed, 10, chorusSeed))
            }
            return FixedGeoPlan.Solid(
                SOLID_VARIANTS[Math.floorMod(Math.floorDiv(seed, 10), SOLID_VARIANTS.size)],
            )
        }
        val legacyType = Math.floorMod(seed, 4)
        if (legacyType == 1 || legacyType == 2) {
            return FixedGeoPlan.Hollow(resolveHollowVariant(seed, 4, legacyType))
        }
        return FixedGeoPlan.Solid(
            SOLID_VARIANTS[Math.floorMod(Math.floorDiv(seed, 4), SOLID_VARIANTS.size)],
        )
    }

    fun build(
        seed: Int,
        isChorusEffect: Boolean,
        fontSize: Double,
        layoutWidth: Double,
        primary: Color,
        secondary: Color,
        accent: Color,
    ): SonnetTextFixedGeoPlan {
        val plan = resolvePlan(seed, isChorusEffect)
        val graphic = SonnetGraphics(seed.toLong())
        val parityEven = Math.floorMod(seed, 2) == 0
        val color = if (parityEven) primary else secondary
        // 上游 alpha = (chorus ? 0.4 : 0.25) + (seed % 10) * 0.03。
        val alpha = (if (isChorusEffect) 0.4 else 0.25) + Math.floorMod(seed, 10) * 0.03
        val scaleMultiplier = if (isChorusEffect) 1.5 + Math.floorMod(seed, 5) * 0.3 else 1.0
        val width = max(fontSize * 2.5 * scaleMultiplier, layoutWidth * 0.12 * scaleMultiplier)
        val height = max(fontSize * 1.8 * scaleMultiplier, layoutWidth * 0.08 * scaleMultiplier)
        var rotation = 0.0

        when (plan) {
            is FixedGeoPlan.Hollow -> when (plan.variant) {
                HollowVariant.ORBIT_CROSSHAIR -> {
                    drawOrbitCrosshair(graphic, width, height, alpha, color, secondary)
                }
                HollowVariant.SPLIT_ARCHES -> {
                    drawSplitArches(graphic, width, height, alpha, color, secondary)
                }
                else -> {
                    val rotated = plan.variant == HollowVariant.ROTATED_FRAME
                    val frameWidth = if (rotated) width * 0.8 else width
                    val frameHeight = if (rotated) height * 0.8 else height
                    graphic.rect(-frameWidth / 2, -frameHeight / 2, frameWidth, frameHeight)
                        .stroke(color, max(1.5, fontSize * 0.02), alpha)
                    if (isChorusEffect && parityEven) {
                        graphic.rect(
                            -frameWidth * 0.6,
                            -frameHeight * 0.6,
                            frameWidth * 1.2,
                            frameHeight * 1.2,
                        ).stroke(color, 1.0, alpha * 0.5)
                    }
                    if (rotated) rotation = PI / 4
                }
            }

            is FixedGeoPlan.Solid -> when (plan.variant) {
                SolidVariant.MUSIC_STEPS -> {
                    drawMusicSteps(graphic, width, height, alpha, accent, secondary)
                }
                SolidVariant.BENT_LINES -> {
                    drawBentLines(graphic, width, height, alpha, accent, secondary)
                }
                SolidVariant.ORB_HATCH -> {
                    val radius = width * 0.5
                    graphic.circle(0.0, 0.0, radius).fill(color, alpha * 0.15)
                    // 上游 hatch 是再加的一个子 Graphics：先一条条竖线入路径，最后一次 stroke。
                    val hatchSpacing = max(4.0, width * 0.05)
                    var offset = -radius
                    while (offset < radius) {
                        val lineHeight = sqrt(max(0.0, radius * radius - offset * offset))
                        graphic.moveTo(offset + radius * 0.4, -lineHeight + radius * 0.4)
                            .lineTo(offset + radius * 0.4, lineHeight + radius * 0.4)
                        offset += hatchSpacing
                    }
                    graphic.stroke(color, 1.5, alpha * 0.6)
                }
            }
        }

        return SonnetTextFixedGeoPlan(graphic, rotation)
    }

    /** 上游 `drawMusicSteps`：8 根高低错落的短线，偶数根用 accent。 */
    private fun drawMusicSteps(
        graphic: SonnetGraphics,
        width: Double,
        height: Double,
        alpha: Double,
        accent: Color,
        secondary: Color,
    ) {
        val heights = doubleArrayOf(0.24, 0.35, 0.2, 0.82, 0.3, 0.1, 0.23, 0.16)
        val spacing = width / (heights.size + 1)
        heights.forEachIndexed { index, heightRatio ->
            val x = -width / 2 + spacing * (index + 1)
            val baseline = height * (0.12 - index * 0.035)
            val color = if (index % 2 == 0) accent else secondary
            graphic
                .moveTo(x - spacing * 0.12, baseline - height * heightRatio * 0.5)
                .lineTo(x + spacing * 0.12, baseline + height * heightRatio * 0.5)
                .stroke(color, max(2.0, height * 0.025), alpha * 0.52)
        }
    }

    /** 上游 `drawBentLines`：5 根带肘的折线，偶数根用 accent。 */
    private fun drawBentLines(
        graphic: SonnetGraphics,
        width: Double,
        height: Double,
        alpha: Double,
        accent: Color,
        secondary: Color,
    ) {
        val lineCount = 5
        for (index in 0 until lineCount) {
            val x = -width * 0.34 + index * width * 0.17
            val topY = -height * (0.42 - index * 0.035)
            val elbowY = -height * (0.08 - index * 0.025)
            val bottomY = height * (0.35 + index * 0.035)
            val color = if (index % 2 == 0) accent else secondary
            graphic
                .moveTo(x - width * 0.16, topY)
                .lineTo(x, elbowY)
                .lineTo(x - width * 0.015, bottomY)
                .stroke(color, max(2.0, height * 0.022), alpha * 0.52)
        }
    }

    /** 上游 `drawOrbitCrosshair`：一大两小三圈 + 十字准线。 */
    private fun drawOrbitCrosshair(
        graphic: SonnetGraphics,
        width: Double,
        height: Double,
        alpha: Double,
        color: Color,
        secondaryColor: Color,
    ) {
        val radius = min(width, height) * 0.46
        graphic.circle(0.0, 0.0, radius).stroke(color, 1.5, alpha)
        graphic.circle(-width * 0.17, 0.0, radius * 0.72)
            .stroke(secondaryColor, 1.0, alpha * 0.72)
        graphic.circle(width * 0.17, 0.0, radius * 0.72)
            .stroke(secondaryColor, 1.0, alpha * 0.72)
        graphic.moveTo(-width * 0.62, 0.0).lineTo(width * 0.62, 0.0)
            .stroke(color, 1.0, alpha * 0.64)
        graphic.moveTo(0.0, -height * 0.62).lineTo(0.0, height * 0.62)
            .stroke(color, 1.0, alpha * 0.64)
    }

    /** 上游 `drawSplitArches`：左右两道拱（内细外粗各一圈）+ 底部横线。 */
    private fun drawSplitArches(
        graphic: SonnetGraphics,
        width: Double,
        height: Double,
        alpha: Double,
        color: Color,
        secondaryColor: Color,
    ) {
        val halfWidth = width * 0.46
        val archRadius = min(width * 0.34, height * 0.52)
        listOf(-1.0, 1.0).forEachIndexed { index, direction ->
            val x = direction * halfWidth * 0.42
            graphic.moveTo(x - archRadius * 0.72, height * 0.42)
                .lineTo(x - archRadius * 0.72, 0.0)
                .arc(x, 0.0, archRadius * 0.72, PI, 0.0)
                .lineTo(x + archRadius * 0.72, height * 0.42)
                .stroke(if (index == 0) color else secondaryColor, 1.5, alpha)
            graphic.moveTo(x - archRadius * 0.48, height * 0.42)
                .lineTo(x - archRadius * 0.48, 0.0)
                .arc(x, 0.0, archRadius * 0.48, PI, 0.0)
                .lineTo(x + archRadius * 0.48, height * 0.42)
                .stroke(if (index == 0) secondaryColor else color, 1.0, alpha * 0.58)
        }
        graphic.moveTo(-halfWidth, height * 0.42).lineTo(halfWidth, height * 0.42)
            .stroke(color, 2.0, alpha * 0.72)
    }
}
