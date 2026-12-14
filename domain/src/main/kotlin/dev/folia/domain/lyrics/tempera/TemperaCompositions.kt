package dev.folia.domain.lyrics.tempera

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** 构图绘制函数类型（上游 `TemperaCompositionDrawer`）。 */
typealias TemperaCompositionDrawer = (TemperaCompositionContext) -> Unit

/** 构图注册表 + 每个镜头种类共享的两层叠加（上游 `temperaCompositions.ts`）。 */
object TemperaCompositionRegistry {

    private val COMPOSITIONS: Map<TemperaShotKind, TemperaCompositionDrawer> = buildMap {
        registerSplitCompositions(this)
        registerBandCompositions(this)
        registerFrameCompositions(this)
        registerPosterCompositions(this)
        registerSparseCompositions(this)
        registerCinemaCompositions(this)
        registerCharmCompositions(this)
        registerApertureCompositions(this)
        registerSignalCompositions(this)
        registerCorridorCompositions(this)
        registerMonolithCompositions(this)
        registerTerrainCompositions(this)
        registerMonogatariCompositions(this)
    }

    fun resolve(kind: TemperaShotKind): TemperaCompositionDrawer =
        COMPOSITIONS[kind] ?: COMPOSITIONS.getValue(TemperaShotKind.DUO_SPLIT)

    /** 浅色贯穿全幅的引导线，所有种类共享，把视线带向下一镜。 */
    private fun addCrossingLines(ctx: TemperaCompositionContext) {
        val lines = TemperaGeometry.buildCrossingLines(ctx.seed, 31, ctx.width, ctx.height, ctx.decor.crossCount)
        if (lines.isEmpty()) return
        ctx.add(
            TemperaShapes.drawLines(lines, ctx.palette.tone4, 1.3, 0.6),
            TemperaBlockOptions(delay = 0.14, span = 0.6, enterDX = ctx.width * 0.25),
        )
    }

    /** 编译期选定的母题叠加层：任何种类之上再叠一个网点元素。 */
    private fun addMotif(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val decor = ctx.decor
        val cornerX = if (TemperaRandom.hash01(ctx.seed, 61, 7) > 0.5) width * 0.14 else width * 0.86
        val cornerY = if (TemperaRandom.hash01(ctx.seed, 63, 7) > 0.5) height * 0.18 else height * 0.82
        when (decor.motif) {
            TemperaDecorMotif.DIAMONDS -> {
                ctx.add(
                    TemperaShapes.drawConcentricDiamonds(cornerX, cornerY, 34.0, 34.0, 3, palette.tone4, 0.8),
                    TemperaBlockOptions(delay = 0.34, drift = true),
                )
            }

            TemperaDecorMotif.HATCH_TWIN -> {
                val base = TemperaGeometry.buildHatchSpec(ctx.seed, 67)
                val spec = base.copy(angle = decor.hatchAngle)
                for (index in 0..1) {
                    val box = TemperaGeometry.rectPolygon(cornerX - 34 + index * 46, cornerY - 26, 38.0, 38.0)
                    ctx.add(
                        TemperaShapes.drawHatchFill(
                            box,
                            if (index == 0) spec else spec.copy(spacing = spec.spacing * 0.55),
                            palette.tone4,
                            0.75,
                        ),
                        TemperaBlockOptions(delay = 0.34 + index * 0.05, grow = true),
                    )
                    ctx.add(
                        TemperaShapes.drawPolygonOutline(box, palette.tone4, 1.2, 0.6),
                        TemperaBlockOptions(delay = 0.38 + index * 0.05),
                    )
                }
            }

            TemperaDecorMotif.BAND_CROSS -> {
                ctx.add(
                    TemperaShapes.drawCrossMarks(
                        TemperaGeometry.buildCrossRow(
                            ctx.seed, 71, cornerX - width * 0.1, cornerY, 5, width * 0.05, 8.0, decor.hatchAngle * 0.4,
                        ),
                        palette.tone4,
                        2.0,
                        0.8,
                    ),
                    TemperaBlockOptions(delay = 0.34, span = 0.5),
                )
            }

            TemperaDecorMotif.POSTER_DIAMOND -> {
                // 故意停在画面边缘外，让形状出血。
                ctx.add(
                    TemperaShapes.drawPolygonFill(
                        TemperaGeometry.diamondPolygon(
                            if (cornerX < width / 2) -width * 0.04 else width * 1.04,
                            cornerY,
                            width * 0.14,
                            height * 0.2,
                        ),
                        palette.tone3,
                        0.85,
                    ),
                    TemperaBlockOptions(
                        delay = 0.32,
                        span = 0.55,
                        enterDX = (if (cornerX < width / 2) -1.0 else 1.0) * width * 0.1,
                    ),
                )
            }

            TemperaDecorMotif.DOODLE -> {
                ctx.add(
                    TemperaShapes.drawPolyline(
                        TemperaGeometry.buildScribblePath(
                            decor.scribbleSeed, 73, cornerX, cornerY, minOf(width, height) * 0.08, 3,
                        ),
                        palette.tone4,
                        1.5,
                        0.72,
                    ),
                    TemperaBlockOptions(delay = 0.34, span = 0.6),
                )
            }
        }
    }

    fun draw(ctx: TemperaCompositionContext) {
        resolve(ctx.kind)(ctx)
        // 间奏卡特意是空白场，共享叠层会毁掉它。
        if (!TemperaProfiles.profile(ctx.kind).sharedDecor) return
        addCrossingLines(ctx)
        if (ctx.showDecor) addMotif(ctx)
    }
}

// ─── 共享工具（上游 temperaCutout.ts） ─────────────────────────────

internal object TemperaCutout {

    /** 每个切洞构图都从这块满幅底开始。 */
    fun fieldPolygon(ctx: TemperaCompositionContext): DoubleArray = TemperaGeometry.rectPolygon(
        -ctx.bleed,
        -ctx.bleed,
        ctx.width + ctx.bleed * 2,
        ctx.height + ctx.bleed * 2,
    )

    fun addCutField(
        ctx: TemperaCompositionContext,
        color: String,
        holes: List<DoubleArray>,
        alpha: Double = 0.94,
        delay: Double = 0.0,
        span: Double = 0.5,
    ) {
        ctx.add(
            TemperaShapes.drawPolygonFillWithHoles(fieldPolygon(ctx), holes, color, alpha, ctx.gradient),
            TemperaBlockOptions(delay = delay, span = span),
        )
    }

    fun addHoleLip(
        ctx: TemperaCompositionContext,
        hole: DoubleArray,
        width: Double = 2.4,
        alpha: Double = 0.85,
        delay: Double = 0.1,
    ) {
        ctx.add(
            TemperaShapes.drawPolygonOutline(hole, ctx.palette.ink, width, alpha),
            TemperaBlockOptions(delay = delay, span = 0.5),
        )
    }

    /** 以 (cx,cy) 为中心、沿 angle 长 length、宽 width 的矩形。 */
    fun axisRect(cx: Double, cy: Double, length: Double, width: Double, angle: Double): DoubleArray =
        TemperaGeometry.rotatePolygon(
            TemperaGeometry.rectPolygon(cx - length / 2, cy - width / 2, length, width),
            cx,
            cy,
            angle,
        )

    fun channelAxis(ctx: TemperaCompositionContext): Double {
        val axis = (if (sin(ctx.flowAngle) >= 0) 1.0 else -1.0) * Math.PI / 2
        return axis + (ctx.flowAngle - axis) * 0.5
    }

    fun acrossFlow(angle: Double): DoubleArray {
        val across = angle + Math.PI / 2
        val sign = if (cos(across) >= 0) 1.0 else -1.0
        return doubleArrayOf(cos(across) * sign, sin(across) * sign)
    }

    fun acrossPoint(ctx: TemperaCompositionContext, offset: Double): DoubleArray {
        val across = acrossFlow(channelAxis(ctx))
        return doubleArrayOf(ctx.width / 2 + across[0] * offset, ctx.height / 2 + across[1] * offset)
    }

    fun flowPoint(ctx: TemperaCompositionContext, distance: Double, offset: Double): DoubleArray {
        val base = acrossPoint(ctx, offset)
        val angle = channelAxis(ctx)
        return doubleArrayOf(base[0] + cos(angle) * distance, base[1] + sin(angle) * distance)
    }

    fun flowSpan(ctx: TemperaCompositionContext): Double = hypot(ctx.width, ctx.height) * 1.6
}

// ─── 共享工具（上游 temperaMonolithKit.ts） ─────────────────────────

internal object TemperaMonolithKit {

    data class MassOptions(
        val alpha: Double = 0.95,
        val delay: Double = 0.04,
        val span: Double = 0.6,
        val enterDX: Double = 0.0,
        val enterDY: Double = 0.0,
        /** 墨线剪影；与另一块体相接时不描边。 */
        val edge: Boolean = true,
        val edgeWidth: Double = 2.4,
    )

    fun addMass(
        ctx: TemperaCompositionContext,
        polygon: DoubleArray,
        color: String,
        options: MassOptions = MassOptions(),
    ) {
        ctx.add(
            TemperaShapes.drawPolygonFill(polygon, color, options.alpha, ctx.gradient),
            TemperaBlockOptions(
                delay = options.delay,
                span = options.span,
                enterDX = options.enterDX,
                enterDY = options.enterDY,
            ),
        )
        if (!options.edge) return
        ctx.add(
            TemperaShapes.drawPolygonOutline(polygon, ctx.palette.ink, options.edgeWidth, 0.8),
            TemperaBlockOptions(
                delay = options.delay + 0.06,
                span = 0.5,
                enterDX = options.enterDX * 0.6,
                enterDY = options.enterDY * 0.6,
            ),
        )
    }

    /** 块体站立的满幅地面。 */
    fun addGround(ctx: TemperaCompositionContext, color: String, alpha: Double = 0.94) {
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(
                    -ctx.bleed,
                    -ctx.bleed,
                    ctx.width + ctx.bleed * 2,
                    ctx.height + ctx.bleed * 2,
                ),
                color,
                alpha,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
    }

    /** 块体某一面上的平行排线（多边形必须是凸的）。 */
    fun addFaceRuling(
        ctx: TemperaCompositionContext,
        face: DoubleArray,
        salt: Int,
        color: String = ctx.palette.tone4,
        alpha: Double = 0.5,
    ) {
        ctx.add(
            TemperaShapes.drawHatchFill(face, TemperaGeometry.buildHatchSpec(ctx.seed, salt, 0.7), color, alpha),
            TemperaBlockOptions(delay = 0.16, span = 0.65, grow = true),
        )
    }

    /** 两三条横贯整幅画面的浅角细线。 */
    fun addSurveyLines(ctx: TemperaCompositionContext, count: Int = 3, salt: Int = 211) {
        val width = ctx.width
        val height = ctx.height
        val bleed = ctx.bleed
        val lines = List(maxOf(1, count)) { index ->
            val anchor = height * (0.16 + ((index * 0.31 + (ctx.seed % 7) * 0.04) % 0.7))
            val lean = height * (if (index % 2 == 0) 0.22 else -0.16)
            TemperaGeometry.HatchLine(
                x1 = -bleed,
                y1 = anchor - lean,
                x2 = width + bleed,
                y2 = anchor + lean,
            )
        }
        ctx.add(
            TemperaShapes.drawLines(lines, ctx.palette.paper, 1.0, 0.45),
            TemperaBlockOptions(delay = 0.2 + (salt % 3) * 0.02, span = 0.7, enterDX = width * 0.2),
        )
    }

    /** 对角两角的测绘角标。 */
    fun addCornerTicks(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val inset = minOf(width, height) * 0.06
        val arm = minOf(width, height) * 0.05
        val signs = listOf(1 to 1, -1 to -1)
        signs.forEachIndexed { index, (sx, sy) ->
            val x = if (sx > 0) inset else width - inset
            val y = if (sy > 0) inset else height - inset
            ctx.add(
                TemperaShapes.drawLines(
                    listOf(
                        TemperaGeometry.HatchLine(x, y, x + sx * arm, y),
                        TemperaGeometry.HatchLine(x, y, x, y + sy * arm),
                    ),
                    palette.paper,
                    1.6,
                    0.6,
                ),
                TemperaBlockOptions(delay = 0.26 + index * 0.04, span = 0.5),
            )
        }
    }

    /** 停在角落的一圈松垮线圈——一块并不存在的形状的测绘痕迹。 */
    fun addWireTrace(ctx: TemperaCompositionContext, cx: Double, cy: Double, radius: Double) {
        val group = ctx.createGroup(0.0, cx, cy)
        ctx.add(
            TemperaShapes.drawPolyline(
                TemperaGeometry.buildScribblePath(ctx.decor.scribbleSeed, 199, 0.0, 0.0, radius, 1),
                ctx.palette.paper,
                1.2,
                0.4,
            ),
            TemperaBlockOptions(delay = 0.3, span = 0.6, drift = true),
            group,
        )
    }
}
