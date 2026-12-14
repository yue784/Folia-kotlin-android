package dev.folia.domain.lyrics.tempera

import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

// 框窗、海报、留白与电影遮幅四族构图（上游 temperaFrame/Poster/Sparse/CinemaCompositions.ts）。

private data class TemperaWindowRect(val x: Double, val y: Double, val width: Double, val height: Double)

internal fun registerFrameCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun frameWindow(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val cx = width / 2
        val cy = height / 2
        val rx = width * 0.42
        val ry = height * 0.44
        ctx.add(
            TemperaShapes.drawHatchFill(
                TemperaGeometry.diamondPolygon(cx, cy, rx * 0.78, ry * 0.78),
                TemperaGeometry.buildHatchSpec(ctx.seed, 23, 1.4),
                palette.tone2,
                0.45,
            ),
            TemperaBlockOptions(grow = true, span = 0.6),
        )
        ctx.add(
            TemperaShapes.drawConcentricDiamonds(cx, cy, rx, ry, 3, palette.ink, 0.9),
            TemperaBlockOptions(delay = 0.08, enterDY = height * 0.06, span = 0.55),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawCrossMarks(
                TemperaGeometry.buildCrossRow(ctx.seed, 29, width * 0.08, height * 0.14, 3, width * 0.045, 8.0),
                palette.tone4,
                1.8,
                0.85,
            ),
            TemperaBlockOptions(delay = 0.22),
        )
        ctx.add(
            TemperaShapes.drawSquareMarks(
                TemperaGeometry.buildDotRow(ctx.seed, 37, width * 0.92, height * 0.62, 4, height * 0.06, 7.0),
                palette.tone4,
                0.8,
            ),
            TemperaBlockOptions(delay = 0.28),
        )
    }

    fun doubleFrame(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val offset = width * 0.05
        val box = TemperaGeometry.rectPolygon(width * 0.16, height * 0.2, width * 0.68, height * 0.6)
        val shifted = TemperaGeometry.rectPolygon(
            width * 0.16 + offset, height * 0.2 + offset * 0.6, width * 0.68, height * 0.6,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(shifted, palette.tone3, 0.8, ctx.gradient),
            TemperaBlockOptions(delay = 0.06, span = 0.55, enterDX = offset * 3),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(shifted, TemperaGeometry.buildHatchSpec(ctx.seed, 43), palette.tone4, 0.4),
            TemperaBlockOptions(delay = 0.1, span = 0.55, grow = true),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(box, palette.ink, 3.5, 0.9),
            TemperaBlockOptions(delay = 0.14, span = 0.5, enterDY = -height * 0.08),
        )
    }

    fun circleWindow(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val radius = min(width, height) * 0.34
        val circle = TemperaGeometry.circlePolygon(width / 2, height / 2, radius)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone3, 0.92, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                TemperaGeometry.buildHatchSpec(ctx.seed, 47), palette.tone4, 0.4,
            ),
            TemperaBlockOptions(delay = 0.04, span = 0.6, grow = true),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(circle, palette.paper, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.08, span = 0.55),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(circle, palette.ink, 3.0, 0.9),
            TemperaBlockOptions(delay = 0.14, span = 0.5),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawPolygonOutline(
                TemperaGeometry.circlePolygon(width / 2, height / 2, radius * 1.12),
                palette.ink, 1.2, 0.55,
            ),
            TemperaBlockOptions(delay = 0.2, drift = true),
        )
    }

    fun ladderFrame(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val left = width * 0.14
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val steps = 5
        for (index in 0 until steps) {
            val y = height * (0.18 + index * 0.14)
            val run = width * (0.06 + index * 0.03)
            ctx.add(
                TemperaShapes.drawLines(
                    listOf(
                        TemperaGeometry.HatchLine(left, y, left + run, y),
                        TemperaGeometry.HatchLine(left, y, left, y + height * 0.14),
                    ),
                    palette.tone4,
                    if (index % 2 == 0) 3.0 else 1.4,
                    0.85,
                ),
                TemperaBlockOptions(delay = index * 0.05, span = 0.5, enterDX = -width * 0.1),
            )
        }
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(width * 0.9, -bleed, width * 0.9, height + bleed)),
                palette.tone4, 1.4, 0.6,
            ),
            TemperaBlockOptions(delay = 0.28, span = 0.5, enterDY = height * 0.2),
        )
    }

    fun cornerBrackets(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val inset = min(width, height) * 0.12
        val arm = min(width, height) * 0.16
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone2, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val corners = listOf(
            doubleArrayOf(inset, inset, 1.0, 1.0),
            doubleArrayOf(width - inset, inset, -1.0, 1.0),
            doubleArrayOf(inset, height - inset, 1.0, -1.0),
            doubleArrayOf(width - inset, height - inset, -1.0, -1.0),
        )
        corners.forEachIndexed { index, corner ->
            val x = corner[0]
            val y = corner[1]
            val sx = corner[2]
            val sy = corner[3]
            ctx.add(
                TemperaShapes.drawLines(
                    listOf(
                        TemperaGeometry.HatchLine(x, y, x + sx * arm, y),
                        TemperaGeometry.HatchLine(x, y, x, y + sy * arm),
                    ),
                    palette.ink, 3.5, 0.9,
                ),
                TemperaBlockOptions(
                    delay = index * 0.05,
                    span = 0.5,
                    enterDX = sx * width * 0.06,
                    enterDY = sy * height * 0.06,
                ),
            )
        }
        if (!ctx.showDecor) return
        val dotted = TemperaRandom.hash01(ctx.seed, 2, 53) > 0.5
        ctx.add(
            if (dotted) {
                TemperaShapes.drawSquareMarks(
                    TemperaGeometry.buildDotRow(ctx.seed, 59, width * 0.5, height * 0.16, 3, width * 0.03, 6.0, 0.0),
                    palette.tone4, 0.8,
                )
            } else {
                TemperaShapes.drawCrossMarks(
                    TemperaGeometry.buildCrossRow(ctx.seed, 61, width * 0.44, height * 0.84, 3, width * 0.04, 7.0),
                    palette.tone4, 1.8, 0.8,
                )
            },
            TemperaBlockOptions(delay = 0.24, drift = true),
        )
    }

    fun insetBox(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val box = TemperaGeometry.rectPolygon(width * 0.14, height * 0.2, width * 0.72, height * 0.6)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(box, palette.tone3, 0.55, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDY = height * 0.06),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(box, palette.ink, 2.4, 0.85),
            TemperaBlockOptions(delay = 0.1, span = 0.5),
        )
    }

    fun bracketPair(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val inset = width * 0.16
        val arm = width * 0.09
        val top = height * 0.26
        val bottom = height * 0.74
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone2, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        listOf(1.0, -1.0).forEachIndexed { index, side ->
            val x = if (side == 1.0) inset else width - inset
            ctx.add(
                TemperaShapes.drawLines(
                    listOf(
                        TemperaGeometry.HatchLine(x, top, x + side * arm, top),
                        TemperaGeometry.HatchLine(x, top, x, bottom),
                        TemperaGeometry.HatchLine(x, bottom, x + side * arm, bottom),
                    ),
                    palette.ink, 4.0, 0.9,
                ),
                TemperaBlockOptions(delay = index * 0.07, span = 0.5, enterDX = side * width * 0.08),
            )
        }
    }

    fun archWindow(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val radius = width * 0.24
        val cx = width / 2
        val shoulder = height * 0.42
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone3, 0.92, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val arch = TemperaGeometry.circlePolygon(cx, shoulder, radius, 48)
        val body = TemperaGeometry.rectPolygon(cx - radius, shoulder, radius * 2, height * 0.4)
        ctx.add(
            TemperaShapes.drawPolygonFill(arch, palette.paper, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDY = -height * 0.08),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(body, palette.paper, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDY = height * 0.08),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(arch, palette.ink, 2.4, 0.8),
            TemperaBlockOptions(delay = 0.12, span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(body, palette.ink, 2.4, 0.8),
            TemperaBlockOptions(delay = 0.12, span = 0.5),
        )
    }

    fun gridCells(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val left = width * 0.12
        val top = height * 0.18
        val cellWidth = (width * 0.76) / 3
        val cellHeight = (height * 0.64) / 3
        for (row in 0 until 3) {
            for (column in 0 until 3) {
                val cell = TemperaGeometry.rectPolygon(
                    left + cellWidth * column, top + cellHeight * row, cellWidth, cellHeight,
                )
                val index = row * 3 + column
                if (row == 1 && column == 1) {
                    ctx.add(
                        TemperaShapes.drawPolygonFill(cell, palette.tone4, 0.75, ctx.gradient),
                        TemperaBlockOptions(delay = index * 0.03, span = 0.5),
                    )
                }
                ctx.add(
                    TemperaShapes.drawPolygonOutline(cell, palette.tone4, 1.2, 0.6),
                    TemperaBlockOptions(delay = index * 0.03, span = 0.5),
                )
            }
        }
    }

    fun keyhole(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val radius = min(width, height) * 0.19
        val cx = width / 2
        val cy = height * 0.36
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone4, 0.94, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val head = TemperaGeometry.circlePolygon(cx, cy, radius, 48)
        val shaft = TemperaGeometry.rectPolygon(cx - radius * 0.55, cy, radius * 1.1, height * 0.46)
        ctx.add(
            TemperaShapes.drawPolygonFill(head, palette.paper, 0.96, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(shaft, palette.paper, 0.96, ctx.gradient),
            TemperaBlockOptions(delay = 0.08, span = 0.55, enterDY = height * 0.1),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(head, palette.ink, 2.0, 0.7),
            TemperaBlockOptions(delay = 0.14, span = 0.5),
        )
    }

    out[TemperaShotKind.FRAME_WINDOW] = ::frameWindow
    out[TemperaShotKind.DOUBLE_FRAME] = ::doubleFrame
    out[TemperaShotKind.CIRCLE_WINDOW] = ::circleWindow
    out[TemperaShotKind.LADDER_FRAME] = ::ladderFrame
    out[TemperaShotKind.CORNER_BRACKETS] = ::cornerBrackets
    out[TemperaShotKind.INSET_BOX] = ::insetBox
    out[TemperaShotKind.BRACKET_PAIR] = ::bracketPair
    out[TemperaShotKind.ARCH_WINDOW] = ::archWindow
    out[TemperaShotKind.GRID_CELLS] = ::gridCells
    out[TemperaShotKind.KEYHOLE] = ::keyhole
}

internal fun registerPosterCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun posterPanel(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val poster = ctx.createGroup(-0.06, width / 2, height / 2)
        val solid = TemperaGeometry.diamondPolygon(-width * 0.12, 0.0, width * 0.42, height * 0.66)
        val hatched = TemperaGeometry.diamondPolygon(width * 0.2, -height * 0.06, width * 0.3, height * 0.48)
        ctx.add(
            TemperaShapes.drawPolygonFill(solid, palette.ink, 0.92, ctx.gradient),
            TemperaBlockOptions(enterDX = -width * 0.6, span = 0.55),
            poster,
        )
        ctx.add(
            TemperaShapes.drawHatchFill(hatched, TemperaGeometry.buildHatchSpec(ctx.seed, 41), palette.tone4, 0.7),
            TemperaBlockOptions(delay = 0.08, grow = true, span = 0.55),
            poster,
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(hatched, palette.ink, 2.0, 0.8),
            TemperaBlockOptions(delay = 0.12, span = 0.55),
            poster,
        )
        ctx.add(
            TemperaShapes.drawPolyline(
                TemperaGeometry.buildWavyPath(ctx.seed, 43, -width * 0.6, width * 0.6, height * 0.42, height * 0.02),
                palette.tone4, 2.0, 0.7,
            ),
            TemperaBlockOptions(delay = 0.2, enterDY = height * 0.1),
            poster,
        )
    }

    fun diamondStack(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val tones = listOf(palette.ink, palette.tone4, palette.tone3)
        tones.forEachIndexed { index, tone ->
            val scale = 1 - index * 0.28
            val cx = width * (0.34 + index * 0.24)
            val cy = height * (0.52 - index * 0.14)
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    TemperaGeometry.diamondPolygon(cx, cy, width * 0.3 * scale, height * 0.46 * scale),
                    tone, 0.93, ctx.gradient,
                ),
                TemperaBlockOptions(
                    delay = index * 0.07, span = 0.55, enterDX = width * 0.25, enterDY = -height * 0.12,
                ),
            )
        }
    }

    fun slashPoster(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val lean = height * 0.34
        val band = doubleArrayOf(
            -bleed, height * 0.24 + lean,
            width + bleed, height * 0.24 - lean,
            width + bleed, height * 0.72 - lean,
            -bleed, height * 0.72 + lean,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(band, palette.tone4, 0.94, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDX = -width * 0.4),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(
                band, TemperaGeometry.buildHatchSpec(ctx.seed, 67).copy(angle = Math.PI / 3), palette.paper, 0.3,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.55, grow = true),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(band, palette.ink, 2.2, 0.8),
            TemperaBlockOptions(delay = 0.14, span = 0.5),
        )
    }

    fun arrowWedge(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val apex = height * (0.24 + TemperaRandom.hash01(ctx.seed, 3, 71) * 0.14)
        val thickness = height * 0.2
        val chevron = doubleArrayOf(
            -bleed, height + bleed,
            width * 0.5, apex,
            width + bleed, height + bleed,
            width + bleed, height + bleed,
            width * 0.5, apex + thickness,
            -bleed, height + bleed,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                doubleArrayOf(-bleed, height + bleed, width * 0.5, apex, width + bleed, height + bleed),
                palette.tone4, 0.94, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDY = height * 0.3),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(
                chevron,
                TemperaGeometry.buildHatchSpec(ctx.seed, 73).copy(angle = -Math.PI / 4),
                palette.paper, 0.35,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.55, grow = true),
        )
        ctx.add(
            TemperaShapes.drawPolyline(
                doubleArrayOf(-bleed, height * 0.9, width * 0.5, apex - thickness * 0.4, width + bleed, height * 0.9),
                palette.ink, 2.0, 0.7,
            ),
            TemperaBlockOptions(delay = 0.16, span = 0.5, enterDY = -height * 0.1),
        )
    }

    fun edgeBleed(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val fromLeft = TemperaRandom.hash01(ctx.seed, 4, 79) > 0.5
        val cover = width * 0.42
        val mass = if (fromLeft) {
            TemperaGeometry.rectPolygon(-bleed, -bleed, cover + bleed, height + bleed * 2)
        } else {
            TemperaGeometry.rectPolygon(width - cover, -bleed, cover + bleed, height + bleed * 2)
        }
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(mass, palette.ink, 0.93, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDX = (if (fromLeft) -1.0 else 1.0) * width * 0.4),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(mass, TemperaGeometry.buildHatchSpec(ctx.seed, 83), palette.paper, 0.22),
            TemperaBlockOptions(delay = 0.12, span = 0.55, grow = true),
        )
    }

    fun triangleMass(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val fromLeft = TemperaRandom.hash01(ctx.seed, 91, 89) > 0.5
        val apexX = if (fromLeft) width * 1.02 else -width * 0.02
        val triangle = doubleArrayOf(
            if (fromLeft) -bleed else width + bleed, -bleed,
            if (fromLeft) -bleed else width + bleed, height + bleed,
            apexX, height * (0.3 + TemperaRandom.hash01(ctx.seed, 93, 97) * 0.3),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(triangle, palette.tone4, 0.94, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDX = (if (fromLeft) -1.0 else 1.0) * width * 0.35),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(triangle, TemperaGeometry.buildHatchSpec(ctx.seed, 101), palette.paper, 0.24),
            TemperaBlockOptions(delay = 0.12, span = 0.55, grow = true),
        )
    }

    fun ribbonCross(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val half = height * 0.14
        val lean = height * 0.3
        fun ribbon(sign: Double) = doubleArrayOf(
            -bleed, height / 2 + sign * lean - half,
            width + bleed, height / 2 - sign * lean - half,
            width + bleed, height / 2 - sign * lean + half,
            -bleed, height / 2 + sign * lean + half,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(ribbon(1.0), palette.tone3, 0.8, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDX = -width * 0.3),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(ribbon(-1.0), palette.tone4, 0.8, ctx.gradient),
            TemperaBlockOptions(delay = 0.11, span = 0.55, enterDX = width * 0.3),
        )
    }

    fun halfDisc(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val fromRight = TemperaRandom.hash01(ctx.seed, 103, 107) > 0.5
        val radius = hypot(width, height) * 0.62
        val disc = TemperaGeometry.circlePolygon(
            if (fromRight) width + radius * 0.55 else -radius * 0.55,
            height * 0.5, radius, 64,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(disc, palette.tone4, 0.94, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDX = (if (fromRight) 1.0 else -1.0) * width * 0.3),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(disc, palette.ink, 2.0, 0.6),
            TemperaBlockOptions(delay = 0.12, span = 0.5),
        )
    }

    fun stackedSlabs(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        val tones = listOf(palette.tone2, palette.tone3, palette.tone4)
        tones.forEachIndexed { index, tone ->
            val group = ctx.createGroup(-0.09 + index * 0.08, width / 2, height / 2)
            val slab = TemperaGeometry.rectPolygon(
                -width * (0.42 - index * 0.05),
                -height * (0.3 - index * 0.03),
                width * (0.84 - index * 0.1),
                height * (0.6 - index * 0.06),
            )
            ctx.add(
                TemperaShapes.drawPolygonFill(slab, tone, 0.93, ctx.gradient),
                TemperaBlockOptions(
                    delay = index * 0.07, span = 0.55, enterDX = width * 0.2, enterDY = height * 0.12,
                ),
                group,
            )
        }
    }

    fun wedgePair(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val waist = width * (0.2 + TemperaRandom.hash01(ctx.seed, 109, 113) * 0.1)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone1, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                doubleArrayOf(-bleed, -bleed, (width - waist) / 2, height / 2, -bleed, height + bleed),
                palette.tone4, 0.94, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDX = -width * 0.25),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                doubleArrayOf(width + bleed, -bleed, (width + waist) / 2, height / 2, width + bleed, height + bleed),
                palette.tone4, 0.94, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.11, span = 0.55, enterDX = width * 0.25),
        )
    }

    out[TemperaShotKind.POSTER_PANEL] = ::posterPanel
    out[TemperaShotKind.DIAMOND_STACK] = ::diamondStack
    out[TemperaShotKind.SLASH_POSTER] = ::slashPoster
    out[TemperaShotKind.ARROW_WEDGE] = ::arrowWedge
    out[TemperaShotKind.EDGE_BLEED] = ::edgeBleed
    out[TemperaShotKind.TRIANGLE_MASS] = ::triangleMass
    out[TemperaShotKind.RIBBON_CROSS] = ::ribbonCross
    out[TemperaShotKind.HALF_DISC] = ::halfDisc
    out[TemperaShotKind.STACKED_SLABS] = ::stackedSlabs
    out[TemperaShotKind.WEDGE_PAIR] = ::wedgePair
}

internal fun registerSparseCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun quietLine(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val gridWidth = width * 0.7
        val gridX = (width - gridWidth) / 2
        listOf(0.38, 0.5, 0.62).forEachIndexed { index, ratio ->
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    TemperaGeometry.rectPolygon(gridX, height * ratio, gridWidth, 1.0),
                    palette.line, 1.0, ctx.gradient,
                ),
                TemperaBlockOptions(
                    delay = index * 0.08,
                    span = 0.6,
                    enterDX = (if (index % 2 == 0) -1.0 else 1.0) * width * 0.2,
                ),
            )
        }
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawPolyline(
                TemperaGeometry.buildScribblePath(
                    ctx.decor.scribbleSeed, 47, width * 0.2, height * 0.26, min(width, height) * 0.09, 2,
                ),
                palette.tone4, 1.6, 0.7,
            ),
            TemperaBlockOptions(delay = 0.24, span = 0.6),
        )
        // 草簇：从同一个基点扇出的短笔画。
        val tuftX = width * 0.82
        val tuftY = height * 0.74
        ctx.add(
            TemperaShapes.drawLines(
                List(6) { index ->
                    val lean = (TemperaRandom.hash01(ctx.decor.scribbleSeed, index, 59) - 0.5) * 34
                    TemperaGeometry.HatchLine(
                        tuftX + index * 7, tuftY, tuftX + index * 7 + lean, tuftY - 24 - index * 3,
                    )
                },
                palette.tone4, 1.4, 0.7,
            ),
            TemperaBlockOptions(delay = 0.3, span = 0.55),
        )
    }

    fun starfieldDots(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val spacing = maxOf(24.0, sqrt((width * height) / 900))
        val marks = TemperaGeometry.buildDotGrid(width + bleed, height + bleed, spacing, 2.6)
        val dense = marks.filter { it.y > height * 0.45 }
        val sparse = marks.filter { it.y <= height * 0.45 && (it.x + it.y) % 3 < 1 }
        ctx.add(
            TemperaShapes.drawSquareMarks(dense, palette.tone4, 0.45),
            TemperaBlockOptions(span = 0.6, enterDY = height * 0.2),
        )
        ctx.add(
            TemperaShapes.drawSquareMarks(sparse, palette.tone4, 0.25),
            TemperaBlockOptions(delay = 0.08, span = 0.6, enterDY = -height * 0.15),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(-bleed, height * 0.45, width + bleed, height * 0.45)),
                palette.tone4, 1.2, 0.5,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5, enterDX = width * 0.2),
        )
    }

    fun rippleLines(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val count = 7
        for (index in 0 until count) {
            val y = height * (0.16 + index * 0.11)
            val amplitude = height * (0.006 + index * 0.004)
            ctx.add(
                TemperaShapes.drawPolyline(
                    TemperaGeometry.buildWavyPath(ctx.seed, 89 + index, -bleed, width + bleed, y, amplitude, 26),
                    palette.tone4,
                    if (index % 3 == 0) 2.0 else 1.1,
                    0.55,
                ),
                TemperaBlockOptions(
                    delay = index * 0.045,
                    span = 0.6,
                    enterDX = (if (index % 2 == 0) -1.0 else 1.0) * width * 0.15,
                ),
            )
        }
    }

    fun hairGrid(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val columns = 6
        val rows = 4
        val vertical = List(columns + 1) { index ->
            TemperaGeometry.HatchLine(
                (width / columns) * index, -bleed, (width / columns) * index, height + bleed,
            )
        }
        val horizontal = List(rows + 1) { index ->
            TemperaGeometry.HatchLine(
                -bleed, (height / rows) * index, width + bleed, (height / rows) * index,
            )
        }
        ctx.add(
            TemperaShapes.drawLines(vertical, palette.line, 1.0, 0.8),
            TemperaBlockOptions(span = 0.6, enterDY = -height * 0.1),
        )
        ctx.add(
            TemperaShapes.drawLines(horizontal, palette.line, 1.0, 0.8),
            TemperaBlockOptions(delay = 0.08, span = 0.6, enterDX = width * 0.1),
        )
    }

    fun marginRule(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val fromLeft = TemperaRandom.hash01(ctx.seed, 121, 127) > 0.5
        val x = if (fromLeft) width * 0.12 else width * 0.88
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(x - 3, -bleed, 6.0, height + bleed * 2),
                palette.tone4, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.6, enterDY = height * 0.15),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawSquareMarks(
                List(3) { index ->
                    TemperaGeometry.DecorMark(
                        x = x + (if (fromLeft) 22.0 else -22.0),
                        y = height * (0.32 + index * 0.18),
                        size = 7.0,
                        rotation = 0.0,
                    )
                },
                palette.tone4, 0.8,
            ),
            TemperaBlockOptions(delay = 0.22, drift = true),
        )
    }

    fun dotDrift(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val spacing = maxOf(22.0, sqrt((width * height) / 1200))
        val marks = TemperaGeometry.buildDotGrid(width + bleed, height + bleed, spacing, 2.4)
        val span = width + height
        val near = marks.filter { it.x + it.y > span * 0.5 }
        val far = marks.filter { it.x + it.y <= span * 0.5 && (it.x + it.y) % 2 < 1 }
        ctx.add(
            TemperaShapes.drawSquareMarks(near, palette.tone4, 0.5),
            TemperaBlockOptions(span = 0.6, enterDX = width * 0.12),
        )
        ctx.add(
            TemperaShapes.drawSquareMarks(far, palette.tone4, 0.24),
            TemperaBlockOptions(delay = 0.08, span = 0.6, enterDX = -width * 0.12),
        )
    }

    fun arcSweep(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val cx = width * (if (TemperaRandom.hash01(ctx.seed, 131, 137) > 0.5) 1.15 else -0.15)
        val cy = height * 1.05
        val base = hypot(width, height) * 0.42
        for (index in 0 until 5) {
            ctx.add(
                TemperaShapes.drawPolygonOutline(
                    TemperaGeometry.circlePolygon(cx, cy, base + index * base * 0.22, 72),
                    palette.tone4,
                    if (index % 2 == 0) 1.8 else 1.0,
                    0.55,
                ),
                TemperaBlockOptions(delay = index * 0.05, span = 0.6, enterDY = height * 0.08),
            )
        }
    }

    fun blankPage(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(width * 0.18, height * 0.7, width * 0.36, height * 0.7)),
                palette.line, 1.4, 0.8,
            ),
            TemperaBlockOptions(span = 0.6, enterDX = -width * 0.12),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawPolyline(
                TemperaGeometry.buildScribblePath(
                    ctx.decor.scribbleSeed, 139, width * 0.82, height * 0.26, min(width, height) * 0.06, 2,
                ),
                palette.tone4, 1.4, 0.6,
            ),
            TemperaBlockOptions(delay = 0.28, span = 0.6),
        )
    }

    out[TemperaShotKind.QUIET_LINE] = ::quietLine
    out[TemperaShotKind.STARFIELD_DOTS] = ::starfieldDots
    out[TemperaShotKind.RIPPLE_LINES] = ::rippleLines
    out[TemperaShotKind.HAIR_GRID] = ::hairGrid
    out[TemperaShotKind.MARGIN_RULE] = ::marginRule
    out[TemperaShotKind.DOT_DRIFT] = ::dotDrift
    out[TemperaShotKind.ARC_SWEEP] = ::arcSweep
    out[TemperaShotKind.BLANK_PAGE] = ::blankPage
}

internal fun registerCinemaCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun fitWindow(width: Double, height: Double, aspect: Double, fill: Double): TemperaWindowRect {
        val maxWidth = width * fill
        val maxHeight = height * fill
        val windowWidth = min(maxWidth, maxHeight * aspect)
        val windowHeight = windowWidth / aspect
        return TemperaWindowRect(
            x = (width - windowWidth) / 2,
            y = (height - windowHeight) / 2,
            width = windowWidth,
            height = windowHeight,
        )
    }

    fun addMatte(ctx: TemperaCompositionContext, hole: TemperaWindowRect, tone: String) {
        val width = ctx.width
        val height = ctx.height
        val bleed = ctx.bleed
        val bars = listOf(
            Triple(TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, hole.y + bleed), 0.0, -height * 0.2),
            Triple(
                TemperaGeometry.rectPolygon(-bleed, hole.y + hole.height, width + bleed * 2, height - hole.y - hole.height + bleed),
                0.0,
                height * 0.2,
            ),
            Triple(TemperaGeometry.rectPolygon(-bleed, hole.y, hole.x + bleed, hole.height), -width * 0.2, 0.0),
            Triple(
                TemperaGeometry.rectPolygon(hole.x + hole.width, hole.y, width - hole.x - hole.width + bleed, hole.height),
                width * 0.2,
                0.0,
            ),
        )
        bars.forEachIndexed { index, (polygon, enterDX, enterDY) ->
            ctx.add(
                TemperaShapes.drawPolygonFill(polygon, tone, 0.96, ctx.gradient),
                TemperaBlockOptions(delay = index * 0.04, span = 0.5, enterDX = enterDX, enterDY = enterDY),
            )
        }
        // 内沿才是遮幅的全部意义，单独给它一条线。
        ctx.add(
            TemperaShapes.drawPolygonOutline(
                TemperaGeometry.rectPolygon(hole.x, hole.y, hole.width, hole.height),
                ctx.palette.ink, 1.6, 0.5,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5),
        )
    }

    fun addWindowWash(ctx: TemperaCompositionContext, hole: TemperaWindowRect, alpha: Double) {
        val polygon = TemperaGeometry.rectPolygon(hole.x, hole.y, hole.width, hole.height)
        ctx.add(
            TemperaShapes.drawPolygonFill(polygon, ctx.palette.tone1, alpha, ctx.gradient),
            TemperaBlockOptions(span = 0.55),
        )
        ctx.add(
            TemperaShapes.drawHatchFill(
                polygon, TemperaGeometry.buildHatchSpec(ctx.seed, 149, 1.5), ctx.palette.tone4, 0.2,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.6, grow = true),
        )
    }

    fun matte(aspect: Double, fill: Double, washAlpha: Double = 0.35): TemperaCompositionDrawer = { ctx ->
        val hole = fitWindow(ctx.width, ctx.height, aspect, fill)
        addWindowWash(ctx, hole, washAlpha)
        addMatte(ctx, hole, ctx.palette.tone4)
        if (ctx.showDecor) {
            // 遮幅上的对位刻度，贴着窗沿。
            ctx.add(
                TemperaShapes.drawLines(
                    listOf(
                        TemperaGeometry.HatchLine(
                            hole.x, hole.y - ctx.height * 0.05, hole.x, hole.y - ctx.height * 0.02,
                        ),
                        TemperaGeometry.HatchLine(
                            hole.x + hole.width, hole.y + hole.height + ctx.height * 0.02,
                            hole.x + hole.width, hole.y + hole.height + ctx.height * 0.05,
                        ),
                    ),
                    ctx.palette.paper, 2.0, 0.6,
                ),
                TemperaBlockOptions(delay = 0.26, span = 0.5),
            )
        }
    }

    fun cinemaTwin(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val inset = height * 0.16
        val gutter = width * 0.04
        val left = TemperaWindowRect(width * 0.08, inset, width * 0.5, height - inset * 2)
        val right = TemperaWindowRect(
            x = left.x + left.width + gutter,
            y = inset + height * 0.1,
            width = width * 0.28,
            height = height - inset * 2 - height * 0.2,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
                palette.tone4, 0.96, ctx.gradient,
            ),
            TemperaBlockOptions(span = 0.5),
        )
        listOf(left, right).forEachIndexed { index, hole ->
            val polygon = TemperaGeometry.rectPolygon(hole.x, hole.y, hole.width, hole.height)
            ctx.add(
                TemperaShapes.drawPolygonFill(polygon, palette.tone1, if (index == 0) 0.4 else 0.85, ctx.gradient),
                TemperaBlockOptions(
                    delay = index * 0.08, span = 0.55, enterDX = (if (index == 0) -1.0 else 1.0) * width * 0.14,
                ),
            )
            ctx.add(
                TemperaShapes.drawPolygonOutline(polygon, palette.ink, 1.6, 0.5),
                TemperaBlockOptions(delay = 0.16 + index * 0.05, span = 0.5),
            )
        }
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawHatchFill(
                TemperaGeometry.rectPolygon(right.x, right.y, right.width, right.height),
                TemperaGeometry.buildHatchSpec(ctx.seed, 151), palette.tone4, 0.35,
            ),
            TemperaBlockOptions(delay = 0.24, span = 0.6, grow = true),
        )
    }

    fun jitteredFill(ctx: TemperaCompositionContext, base: Double): Double =
        base + (TemperaRandom.hash01(ctx.seed, 157, 163) - 0.5) * 0.06

    out[TemperaShotKind.CINEMA_SCOPE] = { ctx -> matte(2.39, jitteredFill(ctx, 0.88))(ctx) }
    out[TemperaShotKind.CINEMA_WIDE] = { ctx -> matte(1.85, jitteredFill(ctx, 0.84))(ctx) }
    out[TemperaShotKind.CINEMA_ACADEMY] = { ctx -> matte(1.33, jitteredFill(ctx, 0.78))(ctx) }
    out[TemperaShotKind.CINEMA_SQUARE] = { ctx -> matte(1.0, jitteredFill(ctx, 0.72))(ctx) }
    out[TemperaShotKind.CINEMA_PORTRAIT] = { ctx -> matte(0.75, jitteredFill(ctx, 0.72))(ctx) }
    out[TemperaShotKind.CINEMA_TALL] = { ctx -> matte(0.5625, jitteredFill(ctx, 0.72))(ctx) }
    out[TemperaShotKind.CINEMA_TWIN] = ::cinemaTwin
}
