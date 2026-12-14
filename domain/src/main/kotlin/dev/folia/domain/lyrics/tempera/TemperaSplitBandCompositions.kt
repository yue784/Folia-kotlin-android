package dev.folia.domain.lyrics.tempera

// 切块与横带两族构图（上游 temperaSplitCompositions.ts / temperaBandCompositions.ts）。

private data class TemperaPanel(
    val polygon: DoubleArray,
    val tone: String,
    val enterDX: Double,
    val enterDY: Double,
)

private fun addTemperaPanels(ctx: TemperaCompositionContext, panels: List<TemperaPanel>, hatchIndex: Int) {
    val hatch = TemperaGeometry.buildHatchSpec(ctx.seed, 5)
    panels.forEachIndexed { index, panel ->
        ctx.add(
            TemperaShapes.drawPolygonFill(panel.polygon, panel.tone, 0.96, ctx.gradient),
            TemperaBlockOptions(
                delay = index * 0.05,
                span = 0.5,
                enterDX = panel.enterDX,
                enterDY = panel.enterDY,
            ),
        )
        if (index != hatchIndex) return@forEachIndexed
        ctx.add(
            TemperaShapes.drawHatchFill(panel.polygon, hatch, ctx.palette.tone4, 0.5),
            TemperaBlockOptions(delay = index * 0.05 + 0.06, span = 0.5, grow = true),
        )
    }
}

private fun addTemperaSeam(ctx: TemperaCompositionContext, polygon: DoubleArray, delay: Double) {
    ctx.add(
        TemperaShapes.drawPolygonFill(polygon, ctx.palette.ink, 0.85, ctx.gradient),
        TemperaBlockOptions(delay = delay, span = 0.5),
    )
}

internal fun registerSplitCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun duoSplit(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val horizontal = TemperaRandom.hash01(ctx.seed, 1, 3) > 0.5
        addTemperaPanels(
            ctx,
            if (horizontal) {
                listOf(
                    TemperaPanel(
                        TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height * 0.52 + bleed),
                        palette.tone1, 0.0, -height * 0.55,
                    ),
                    TemperaPanel(
                        TemperaGeometry.rectPolygon(-bleed, height * 0.52, width + bleed * 2, height * 0.48 + bleed),
                        palette.tone3, 0.0, height * 0.55,
                    ),
                )
            } else {
                listOf(
                    TemperaPanel(
                        TemperaGeometry.rectPolygon(-bleed, -bleed, width * 0.5 + bleed, height + bleed * 2),
                        palette.tone1, -width * 0.5, 0.0,
                    ),
                    TemperaPanel(
                        TemperaGeometry.rectPolygon(width * 0.5, -bleed, width * 0.5 + bleed, height + bleed * 2),
                        palette.tone3, width * 0.5, 0.0,
                    ),
                )
            },
            0,
        )
        addTemperaSeam(
            ctx,
            if (horizontal) {
                TemperaGeometry.rectPolygon(-bleed, height * 0.52 - 1.5, width + bleed * 2, 3.0)
            } else {
                TemperaGeometry.rectPolygon(width * 0.5 - 1.5, -bleed, 3.0, height + bleed * 2)
            },
            0.16,
        )
    }

    // 四块色板在字下相接，各自从自己的角落进入。
    fun quadSplit(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val splitX = width * (0.42 + TemperaRandom.hash01(ctx.seed, 2, 7) * 0.16)
        val splitY = height * (0.42 + TemperaRandom.hash01(ctx.seed, 3, 11) * 0.16)
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, -bleed, splitX + bleed, splitY + bleed),
                    palette.tone1, -width * 0.3, -height * 0.3,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(splitX, -bleed, width - splitX + bleed, splitY + bleed),
                    palette.tone4, width * 0.3, -height * 0.3,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, splitY, splitX + bleed, height - splitY + bleed),
                    palette.tone3, -width * 0.3, height * 0.3,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(splitX, splitY, width - splitX + bleed, height - splitY + bleed),
                    palette.tone2, width * 0.3, height * 0.3,
                ),
            ),
            3,
        )
        addTemperaSeam(ctx, TemperaGeometry.rectPolygon(splitX - 1.5, -bleed, 3.0, height + bleed * 2), 0.2)
        addTemperaSeam(ctx, TemperaGeometry.rectPolygon(-bleed, splitY - 1.5, width + bleed * 2, 3.0), 0.24)
    }

    fun triColumn(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val edge = width * (0.26 + TemperaRandom.hash01(ctx.seed, 4, 13) * 0.06)
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, -bleed, edge + bleed, height + bleed * 2),
                    palette.tone1, -width * 0.25, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(edge, -bleed, width - edge * 2, height + bleed * 2),
                    palette.tone4, 0.0, -height * 0.3,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(width - edge, -bleed, edge + bleed, height + bleed * 2),
                    palette.tone1, width * 0.25, 0.0,
                ),
            ),
            0,
        )
    }

    fun thirdsStack(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val band = height * 0.34
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, band + bleed),
                    palette.tone2, -width * 0.2, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, band, width + bleed * 2, band),
                    palette.tone4, width * 0.2, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, band * 2, width + bleed * 2, height - band * 2 + bleed),
                    palette.tone1, -width * 0.2, 0.0,
                ),
            ),
            0,
        )
    }

    // 对角象限同色，字穿过中心时明暗交替。
    fun checkerQuad(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val splitX = width * 0.5
        val splitY = height * 0.5
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, -bleed, splitX + bleed, splitY + bleed),
                    palette.tone4, 0.0, -height * 0.35,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(splitX, -bleed, width - splitX + bleed, splitY + bleed),
                    palette.tone1, 0.0, -height * 0.35,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, splitY, splitX + bleed, height - splitY + bleed),
                    palette.tone1, 0.0, height * 0.35,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(splitX, splitY, width - splitX + bleed, height - splitY + bleed),
                    palette.tone4, 0.0, height * 0.35,
                ),
            ),
            1,
        )
    }

    fun cornerWedge(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val fromLeft = TemperaRandom.hash01(ctx.seed, 5, 17) > 0.5
        val apexX = if (fromLeft) width * 0.78 else width * 0.22
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                    palette.tone1, 0.0, 0.0,
                ),
                TemperaPanel(
                    if (fromLeft) {
                        doubleArrayOf(-bleed, -bleed, apexX, -bleed, -bleed, height + bleed)
                    } else {
                        doubleArrayOf(width + bleed, -bleed, apexX, -bleed, width + bleed, height + bleed)
                    },
                    palette.tone4,
                    if (fromLeft) -width * 0.4 else width * 0.4,
                    0.0,
                ),
            ),
            1,
        )
    }

    fun diagonalHalves(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val lean = height * (0.2 + TemperaRandom.hash01(ctx.seed, 6, 19) * 0.3)
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    doubleArrayOf(-bleed, -bleed, width + bleed, -bleed, width + bleed, lean, -bleed, height - lean),
                    palette.tone2, 0.0, -height * 0.4,
                ),
                TemperaPanel(
                    doubleArrayOf(-bleed, height - lean, width + bleed, lean, width + bleed, height + bleed, -bleed, height + bleed),
                    palette.tone4, 0.0, height * 0.4,
                ),
            ),
            1,
        )
    }

    // 两条重轴把画面切成四份，字落在交叉点上。
    fun crossAxis(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val barX = width * 0.11
        val barY = height * 0.13
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1,
                0.9,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon((width - barX) / 2, -bleed, barX, height + bleed * 2),
                palette.tone4,
                0.95,
            ),
            TemperaBlockOptions(delay = 0.06, span = 0.5, enterDY = -height * 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, (height - barY) / 2, width + bleed * 2, barY),
                palette.tone3,
                0.95,
            ),
            TemperaBlockOptions(delay = 0.12, span = 0.5, enterDX = width * 0.5),
        )
    }

    // 两半互相错开；它们错位的那道台阶就是构图。
    fun offsetHalves(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val step = height * (0.06 + TemperaRandom.hash01(ctx.seed, 7, 23) * 0.06)
        val seam = width * 0.48
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, -bleed, seam + bleed, height * 0.5 + step + bleed),
                    palette.tone1, -width * 0.3, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(seam, -bleed, width - seam + bleed, height * 0.5 - step + bleed),
                    palette.tone3, width * 0.3, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, height * 0.5 + step, seam + bleed, height * 0.5 - step + bleed),
                    palette.tone4, -width * 0.2, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(seam, height * 0.5 - step, width - seam + bleed, height * 0.5 + step + bleed),
                    palette.tone2, width * 0.2, 0.0,
                ),
            ),
            2,
        )
    }

    // 四块沿着对角线拾级而下，每级深一档。
    fun stairBlocks(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val tones = listOf(palette.tone1, palette.tone2, palette.tone3, palette.tone4)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1,
                0.9,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        tones.forEachIndexed { index, tone ->
            val left = width * (0.06 + index * 0.2)
            val top = height * (0.1 + index * 0.16)
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    TemperaGeometry.rectPolygon(left, top, width * 0.3, height * 0.34),
                    tone,
                    0.94,
                    ctx.gradient,
                ),
                TemperaBlockOptions(
                    delay = index * 0.06,
                    span = 0.5,
                    enterDX = -width * 0.2,
                    enterDY = height * 0.12,
                ),
            )
        }
    }

    // 两块重体之间留出一条明亮竖槽，字站在槽里。
    fun pillarGap(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val gap = width * (0.26 + TemperaRandom.hash01(ctx.seed, 8, 29) * 0.08)
        val side = (width - gap) / 2
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, -bleed, side + bleed, height + bleed * 2),
                    palette.tone4, -width * 0.3, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(width - side, -bleed, side + bleed, height + bleed * 2),
                    palette.tone4, width * 0.3, 0.0,
                ),
            ),
            1,
        )
    }

    // 权重刻意不等的四象限，双轴都偏心切分。
    fun cornerQuad(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val splitX = width * (0.6 + TemperaRandom.hash01(ctx.seed, 9, 31) * 0.12)
        val splitY = height * (0.62 + TemperaRandom.hash01(ctx.seed, 10, 37) * 0.1)
        addTemperaPanels(
            ctx,
            listOf(
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, -bleed, splitX + bleed, splitY + bleed),
                    palette.tone2, 0.0, -height * 0.25,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(splitX, -bleed, width - splitX + bleed, splitY + bleed),
                    palette.tone4, width * 0.25, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(-bleed, splitY, splitX + bleed, height - splitY + bleed),
                    palette.tone1, -width * 0.25, 0.0,
                ),
                TemperaPanel(
                    TemperaGeometry.rectPolygon(splitX, splitY, width - splitX + bleed, height - splitY + bleed),
                    palette.tone3, 0.0, height * 0.25,
                ),
            ),
            0,
        )
    }

    // 一叠薄薄的交替条片填满画面一侧。
    fun sliverStack(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val fromLeft = TemperaRandom.hash01(ctx.seed, 11, 41) > 0.5
        val slabWidth = width * 0.46
        val left = if (fromLeft) -bleed else width - slabWidth
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1,
                0.9,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val count = 9
        val sliver = (height + bleed * 2) / count
        for (index in 0 until count) {
            if (index % 2 == 1) continue
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    TemperaGeometry.rectPolygon(left, -bleed + sliver * index, slabWidth + bleed, sliver),
                    palette.tone4,
                    0.92,
                    ctx.gradient,
                ),
                TemperaBlockOptions(
                    delay = index * 0.02,
                    span = 0.5,
                    enterDX = (if (fromLeft) -1.0 else 1.0) * width * 0.2,
                ),
            )
        }
    }

    out[TemperaShotKind.DUO_SPLIT] = ::duoSplit
    out[TemperaShotKind.QUAD_SPLIT] = ::quadSplit
    out[TemperaShotKind.TRI_COLUMN] = ::triColumn
    out[TemperaShotKind.THIRDS_STACK] = ::thirdsStack
    out[TemperaShotKind.CHECKER_QUAD] = ::checkerQuad
    out[TemperaShotKind.CORNER_WEDGE] = ::cornerWedge
    out[TemperaShotKind.DIAGONAL_HALVES] = ::diagonalHalves
    out[TemperaShotKind.CROSS_AXIS] = ::crossAxis
    out[TemperaShotKind.OFFSET_HALVES] = ::offsetHalves
    out[TemperaShotKind.STAIR_BLOCKS] = ::stairBlocks
    out[TemperaShotKind.PILLAR_GAP] = ::pillarGap
    out[TemperaShotKind.CORNER_QUAD] = ::cornerQuad
    out[TemperaShotKind.SLIVER_STACK] = ::sliverStack
}

internal fun registerBandCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun bandStrip(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val bandY = height * 0.37
        val bandHeight = height * 0.3
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, bandY, width + bleed * 2, bandHeight),
                palette.tone3,
                0.96,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.55, enterDX = -width * 0.5),
        )
        // 引导线贴着横带边缘；字在中间调子上反色。
        ctx.add(
            TemperaShapes.drawLines(
                listOf(
                    TemperaGeometry.HatchLine(-bleed, bandY - 10, width + bleed, bandY - 22),
                    TemperaGeometry.HatchLine(-bleed, bandY + bandHeight + 22, width + bleed, bandY + bandHeight + 10),
                ),
                palette.tone4,
                1.4,
                0.75,
            ),
            TemperaBlockOptions(delay = 0.12, enterDX = width * 0.25),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawCrossMarks(
                TemperaGeometry.buildCrossRow(ctx.seed, 17, width * 0.06, bandY - height * 0.16, 4, width * 0.055, 9.0),
                palette.ink,
                2.0,
                0.8,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawSquareMarks(
                TemperaGeometry.buildDotRow(ctx.seed, 19, width * 0.94, bandY + bandHeight + height * 0.06, 3, height * 0.05, 6.0),
                palette.ink,
                0.75,
            ),
            TemperaBlockOptions(delay = 0.26, drift = true),
        )
    }

    // 水线：上浅下密，中间一条波浪弯月面。
    fun horizonBand(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val waterline = height * (0.5 + TemperaRandom.hash01(ctx.seed, 1, 23) * 0.12)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, waterline + bleed),
                palette.tone1,
                0.94,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.55, enterDY = -height * 0.3),
        )
        val water = TemperaGeometry.rectPolygon(-bleed, waterline, width + bleed * 2, height - waterline + bleed)
        ctx.add(
            TemperaShapes.drawPolygonFill(water, palette.tone3, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDY = height * 0.3),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(
                water,
                TemperaGeometry.buildHatchSpec(ctx.seed, 29).copy(angle = 0.0),
                palette.tone4,
                0.55,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.55, grow = true),
        )
        ctx.add(
            TemperaShapes.drawPolyline(
                TemperaGeometry.buildWavyPath(ctx.seed, 31, -bleed, width + bleed, waterline, height * 0.012, 30),
                palette.ink,
                2.2,
                0.85,
            ),
            TemperaBlockOptions(delay = 0.16, span = 0.5),
        )
    }

    // 叠层越往下越密。
    fun deepDive(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val tones = listOf(palette.tone1, palette.tone2, palette.tone3, palette.tone4)
        val bandHeight = (height + bleed * 2) / tones.size
        tones.forEachIndexed { index, tone ->
            val top = -bleed + bandHeight * index
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    TemperaGeometry.rectPolygon(-bleed, top, width + bleed * 2, bandHeight + 1),
                    tone,
                    0.95,
                    ctx.gradient,
                ),
                TemperaBlockOptions(delay = index * 0.06, span = 0.55, enterDY = height * 0.3),
            )
            if (index == 0) return@forEachIndexed
            ctx.add(
                TemperaShapes.drawPolyline(
                    TemperaGeometry.buildWavyPath(ctx.seed, 37 + index, -bleed, width + bleed, top, height * 0.008, 24),
                    palette.paper,
                    1.6,
                    0.5,
                ),
                TemperaBlockOptions(delay = index * 0.06 + 0.05, span = 0.5),
            )
        }
    }

    // 密度渐变而非离散面板：同一排线角，间距逐列收紧。
    fun toneRamp(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val spec = TemperaGeometry.buildHatchSpec(ctx.seed, 41)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1,
                0.92,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val steps = 4
        for (index in 0 until steps) {
            val columnWidth = (width + bleed * 2) / steps
            val column = TemperaGeometry.rectPolygon(-bleed + columnWidth * index, -bleed, columnWidth, height + bleed * 2)
            ctx.add(
                TemperaShapes.drawHatchFill(
                    column,
                    spec.copy(spacing = spec.spacing * (1.6 - index * 0.32)),
                    palette.tone4,
                    0.6,
                ),
                TemperaBlockOptions(delay = index * 0.06, span = 0.55, grow = true),
            )
        }
    }

    // 两条轨道之间留一条亮槽，字坐在槽里。
    fun doubleBand(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val slot = height * (0.2 + TemperaRandom.hash01(ctx.seed, 51, 43) * 0.08)
        val rail = height * 0.3
        val top = (height - slot) / 2 - rail
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, top, width + bleed * 2, rail),
                palette.tone3,
                0.95,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.55, enterDX = -width * 0.4),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, top + rail + slot, width + bleed * 2, rail),
                palette.tone4,
                0.95,
                ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.07, span = 0.55, enterDX = width * 0.4),
        )
    }

    // 一条偏离水平、越过两端的斜带。
    fun tiltBand(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val lean = height * (0.14 + TemperaRandom.hash01(ctx.seed, 53, 47) * 0.14)
        val half = height * 0.17
        val band = doubleArrayOf(
            -bleed, height / 2 + lean - half,
            width + bleed, height / 2 - lean - half,
            width + bleed, height / 2 - lean + half,
            -bleed, height / 2 + lean + half,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1,
                0.9,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(band, palette.tone4, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.06, span = 0.55, enterDX = -width * 0.35),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(
                band,
                TemperaGeometry.buildHatchSpec(ctx.seed, 59).copy(angle = Math.PI / 2),
                palette.paper,
                0.3,
            ),
            TemperaBlockOptions(delay = 0.12, span = 0.55, grow = true),
        )
    }

    // 紧贴上下边缘的重轨，中间留空。
    fun edgeRails(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val rail = height * (0.16 + TemperaRandom.hash01(ctx.seed, 61, 53) * 0.06)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, rail + bleed),
                palette.tone3,
                0.94,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.55, enterDY = -height * 0.2),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, height - rail, width + bleed * 2, rail + bleed),
                palette.tone3,
                0.94,
                ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.06, span = 0.55, enterDY = height * 0.2),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawLines(
                listOf(
                    TemperaGeometry.HatchLine(-bleed, rail + 8, width + bleed, rail + 8),
                    TemperaGeometry.HatchLine(-bleed, height - rail - 8, width + bleed, height - rail - 8),
                ),
                palette.tone4,
                1.2,
                0.6,
            ),
            TemperaBlockOptions(delay = 0.16, span = 0.5, enterDX = width * 0.2),
        )
    }

    // 一整块满幅调子，排线朝一侧收紧——是一堵调子墙而不是一条带。
    fun gradientWall(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val spec = TemperaGeometry.buildHatchSpec(ctx.seed, 67)
        val downward = TemperaRandom.hash01(ctx.seed, 71, 59) > 0.5
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone2,
                0.94,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val steps = 5
        val bandHeight = height / steps
        for (index in 0 until steps) {
            val rank = if (downward) index else steps - 1 - index
            val top = bandHeight * index - (if (index == 0) bleed else 0.0)
            val bottom = bandHeight * (index + 1) + (if (index == steps - 1) bleed else 0.0)
            ctx.add(
                TemperaShapes.drawHatchFill(
                    TemperaGeometry.rectPolygon(-bleed, top, width + bleed * 2, bottom - top),
                    spec.copy(spacing = spec.spacing * (1.9 - rank * 0.34)),
                    palette.tone4,
                    0.55,
                ),
                TemperaBlockOptions(delay = index * 0.05, span = 0.55, grow = true),
            )
        }
    }

    // 阶梯横带，每一级都比上一级更往内缩。
    fun terrace(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val tones = listOf(palette.tone1, palette.tone2, palette.tone3, palette.tone4)
        val bandHeight = height / tones.size
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1,
                0.9,
                ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        tones.forEachIndexed { index, tone ->
            val left = width * index * 0.14 - bleed
            val top = bandHeight * index - (if (index == 0) bleed else 0.0)
            val bottom = bandHeight * (index + 1) + (if (index == tones.size - 1) bleed else 1.0)
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    TemperaGeometry.rectPolygon(left, top, width + bleed * 2 - left - bleed, bottom - top),
                    tone,
                    0.94,
                    ctx.gradient,
                ),
                TemperaBlockOptions(delay = index * 0.06, span = 0.55, enterDX = -width * 0.25),
            )
        }
    }

    out[TemperaShotKind.BAND_STRIP] = ::bandStrip
    out[TemperaShotKind.HORIZON_BAND] = ::horizonBand
    out[TemperaShotKind.DEEP_DIVE] = ::deepDive
    out[TemperaShotKind.TONE_RAMP] = ::toneRamp
    out[TemperaShotKind.DOUBLE_BAND] = ::doubleBand
    out[TemperaShotKind.TILT_BAND] = ::tiltBand
    out[TemperaShotKind.EDGE_RAILS] = ::edgeRails
    out[TemperaShotKind.GRADIENT_WALL] = ::gradientWall
    out[TemperaShotKind.TERRACE] = ::terrace
}
