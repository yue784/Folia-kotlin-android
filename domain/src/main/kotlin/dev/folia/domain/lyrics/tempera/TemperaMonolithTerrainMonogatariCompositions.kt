package dev.folia.domain.lyrics.tempera

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// 粗野主义（巨石）、地形与物语卡三族构图
// （上游 temperaMonolith/Terrain/MonogatariCompositions.ts）。

private fun addMonogatariField(ctx: TemperaCompositionContext, tone: String) {
    val width = ctx.width
    val height = ctx.height
    val bleed = ctx.bleed
    ctx.add(
        TemperaShapes.drawPolygonFill(
            TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
            tone,
            1.0,
            ctx.gradient,
        ),
        TemperaBlockOptions(span = 0.45),
    )
}

private fun pickMonogatariField(ctx: TemperaCompositionContext): String =
    if (TemperaRandom.hash01(ctx.seed, 167, 173) > 0.5) ctx.palette.tone4 else ctx.palette.tone1

internal fun registerMonolithCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun apexMass(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val apexX = width * (0.46 + TemperaRandom.hash01(ctx.seed, 3, 227) * 0.12)
        val apexY = height * 0.38
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        val mass = doubleArrayOf(-bleed, height + bleed, apexX, apexY, width + bleed, height + bleed)
        TemperaMonolithKit.addMass(
            ctx,
            mass,
            palette.tone3,
            TemperaMonolithKit.MassOptions(enterDY = height * 0.1),
        )
        // 只在一侧斜面排线：两侧都排会读成纹理而不是受光面。
        TemperaMonolithKit.addFaceRuling(
            ctx,
            doubleArrayOf(apexX, apexY, width + bleed, height + bleed, apexX + width * 0.24, height + bleed),
            229,
        )
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
        TemperaMonolithKit.addWireTrace(ctx, width * 0.12, height * 0.84, min(width, height) * 0.09)
    }

    fun ziggurat(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        val tones = listOf(palette.tone4, palette.tone3, palette.tone3, palette.tone2)
        for (course in 0 until 4) {
            val half = width * (0.44 - course * 0.09)
            val top = height * (0.9 - course * 0.13) - height * 0.13
            TemperaMonolithKit.addMass(
                ctx,
                TemperaGeometry.rectPolygon(width / 2 - half, top, half * 2, height * 0.13 + bleed),
                tones[course],
                TemperaMonolithKit.MassOptions(
                    delay = 0.04 + course * 0.05,
                    enterDY = height * 0.08,
                    edgeWidth = 2.0,
                ),
            )
        }
        TemperaMonolithKit.addSurveyLines(ctx, 2)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
    }

    fun slabWall(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val edge = width * 0.36
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(edge, -bleed, width - edge + bleed, height + bleed * 2),
            palette.tone3,
            TemperaMonolithKit.MassOptions(edge = false),
        )
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(edge, -bleed, edge, height + bleed)),
                palette.ink,
                3.5,
                0.9,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.55, enterDX = width * 0.06),
        )
        TemperaMonolithKit.addFaceRuling(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.62, height * 0.1, width * 0.3, height * 0.8),
            233,
        )
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addWireTrace(ctx, width * 0.16, height * 0.24, min(width, height) * 0.08)
    }

    fun cantilever(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(0.16 * width, height * 0.5, width * 0.1, height * 0.5 + bleed),
            palette.tone4,
            TemperaMonolithKit.MassOptions(delay = 0.02, enterDY = height * 0.1, edge = false),
        )
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(-bleed, height * 0.34, width * 0.78 + bleed, height * 0.16),
            palette.tone3,
            TemperaMonolithKit.MassOptions(delay = 0.08, enterDX = -width * 0.14),
        )
        TemperaMonolithKit.addFaceRuling(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.3, height * 0.36, width * 0.44, height * 0.12),
            239,
            palette.paper,
            0.35,
        )
        TemperaMonolithKit.addSurveyLines(ctx, 2)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
    }

    fun pylonPair(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val bay = TemperaGeometry.rectPolygon(width * 0.26, height * 0.3, width * 0.48, height * 0.7 + bleed)
        TemperaCutout.addCutField(ctx, palette.tone1, listOf(bay), alpha = 0.94)
        TemperaCutout.addHoleLip(ctx, bay, 2.0, 0.6, 0.12)
        listOf(0.1, 0.74).forEachIndexed { index, x ->
            TemperaMonolithKit.addMass(
                ctx,
                TemperaGeometry.rectPolygon(width * x, height * 0.28, width * 0.16, height * 0.72 + bleed),
                palette.tone4,
                TemperaMonolithKit.MassOptions(
                    delay = 0.04 + index * 0.05,
                    enterDY = height * 0.08,
                    edgeWidth = 2.0,
                ),
            )
        }
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.04, height * 0.14, width * 0.92, height * 0.16),
            palette.tone3,
            TemperaMonolithKit.MassOptions(delay = 0.14, enterDY = -height * 0.1),
        )
        TemperaMonolithKit.addSurveyLines(ctx, 2)
    }

    fun bunkerSlit(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val slit = TemperaGeometry.rectPolygon(-bleed, height * 0.62, width + bleed * 2, height * 0.06)
        TemperaCutout.addCutField(ctx, palette.tone1, listOf(slit), alpha = 0.94)
        // 主体拆成两段从相反的边入场：开口因此读作被撬开，而不是整块上挖了个洞。
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, height * 0.34, width + bleed * 2, height * 0.28),
                palette.tone4,
                0.95,
                ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.05, span = 0.6, enterDY = -height * 0.08),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, height * 0.68, width + bleed * 2, height * 0.32 + bleed),
                palette.tone4,
                0.95,
                ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.08, span = 0.6, enterDY = height * 0.1),
        )
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(-bleed, height * 0.34, width + bleed, height * 0.34)),
                palette.ink,
                3.0,
                0.85,
            ),
            TemperaBlockOptions(delay = 0.14, span = 0.5),
        )
        TemperaMonolithKit.addFaceRuling(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.08, height * 0.72, width * 0.36, height * 0.2),
            241,
            palette.paper,
            0.3,
        )
        TemperaMonolithKit.addSurveyLines(ctx, 2)
    }

    fun plinthStack(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.06, height * 0.72, width * 0.88, height * 0.28 + bleed),
            palette.tone4,
            TemperaMonolithKit.MassOptions(edgeWidth = 2.0),
        )
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.16, height * 0.52, width * 0.68, height * 0.2),
            palette.tone3,
            TemperaMonolithKit.MassOptions(delay = 0.08, edgeWidth = 2.0),
        )
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.28, height * 0.34, width * 0.44, height * 0.18),
            palette.tone2,
            TemperaMonolithKit.MassOptions(delay = 0.14, enterDY = height * 0.06),
        )
        TemperaMonolithKit.addFaceRuling(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.2, height * 0.76, width * 0.6, height * 0.16),
            243,
        )
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
    }

    fun buttressRun(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val band = TemperaGeometry.rectPolygon(-bleed, height * 0.42, width + bleed * 2, height * 0.58 + bleed)
        TemperaCutout.addCutField(ctx, palette.tone1, listOf(band), alpha = 0.94)
        for (index in 0 until 5) {
            val left = width * (index * 0.2 + 0.01)
            TemperaMonolithKit.addMass(
                ctx,
                doubleArrayOf(
                    left, height + bleed,
                    left + width * 0.09, height * 0.42,
                    left + width * 0.17, height + bleed,
                ),
                if (index % 2 == 0) palette.tone4 else palette.tone3,
                TemperaMonolithKit.MassOptions(
                    delay = 0.04 + index * 0.04,
                    enterDY = height * 0.12,
                    edgeWidth = 2.0,
                ),
            )
        }
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(-bleed, height * 0.42, width + bleed, height * 0.42)),
                palette.ink,
                2.4,
                0.8,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5, enterDX = -width * 0.1),
        )
        TemperaMonolithKit.addSurveyLines(ctx, 2)
    }

    fun voidCore(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val core = TemperaGeometry.rectPolygon(width * 0.22, height * 0.34, width * 0.56, height * 0.46)
        TemperaCutout.addCutField(ctx, palette.tone3, listOf(core), alpha = 0.95)
        TemperaCutout.addHoleLip(ctx, core, 3.5, 0.9, 0.08)
        TemperaMonolithKit.addFaceRuling(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.04, height * 0.36, width * 0.14, height * 0.42),
            247,
            palette.tone4,
            0.45,
        )
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
        TemperaMonolithKit.addWireTrace(ctx, width * 0.86, height * 0.86, min(width, height) * 0.08)
    }

    fun shearBlock(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val left = width * 0.14
        val right = width * 0.86
        val top = height * 0.2
        val bottom = height * 0.8
        val cutTop = width * 0.56
        val cutBottom = width * 0.44
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        TemperaMonolithKit.addMass(
            ctx,
            doubleArrayOf(left, top, cutTop, top, cutBottom, bottom, left, bottom),
            palette.tone3,
            TemperaMonolithKit.MassOptions(
                enterDX = -width * 0.08,
                enterDY = -height * 0.03,
                edgeWidth = 2.0,
            ),
        )
        TemperaMonolithKit.addMass(
            ctx,
            doubleArrayOf(
                cutTop + width * 0.03, top + height * 0.04,
                right, top + height * 0.04,
                right, bottom + height * 0.04,
                cutBottom + width * 0.03, bottom + height * 0.04,
            ),
            palette.tone4,
            TemperaMonolithKit.MassOptions(
                delay = 0.1,
                enterDX = width * 0.08,
                enterDY = height * 0.03,
                edgeWidth = 2.0,
            ),
        )
        TemperaMonolithKit.addSurveyLines(ctx, 2)
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawPolygonOutline(
                TemperaGeometry.rectPolygon(width * 0.1, height * 0.16, width * 0.8, height * 0.68),
                palette.paper,
                1.2,
                0.35,
            ),
            TemperaBlockOptions(delay = 0.28, span = 0.55),
        )
    }

    out[TemperaShotKind.APEX_MASS] = ::apexMass
    out[TemperaShotKind.ZIGGURAT] = ::ziggurat
    out[TemperaShotKind.SLAB_WALL] = ::slabWall
    out[TemperaShotKind.CANTILEVER] = ::cantilever
    out[TemperaShotKind.PYLON_PAIR] = ::pylonPair
    out[TemperaShotKind.BUNKER_SLIT] = ::bunkerSlit
    out[TemperaShotKind.PLINTH_STACK] = ::plinthStack
    out[TemperaShotKind.BUTTRESS_RUN] = ::buttressRun
    out[TemperaShotKind.VOID_CORE] = ::voidCore
    out[TemperaShotKind.SHEAR_BLOCK] = ::shearBlock
}

internal fun registerTerrainCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun ridgeLine(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val lift = TemperaRandom.hash01(ctx.seed, 5, 251) * 0.06
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        TemperaMonolithKit.addMass(
            ctx,
            doubleArrayOf(
                -bleed, height * (0.68 + lift),
                width * 0.34, height * (0.4 + lift),
                width * 0.62, height * (0.58 + lift),
                width + bleed, height * (0.34 + lift),
                width + bleed, height + bleed,
                -bleed, height + bleed,
            ),
            palette.tone3,
            TemperaMonolithKit.MassOptions(enterDY = height * 0.08),
        )
        TemperaMonolithKit.addFaceRuling(
            ctx,
            doubleArrayOf(
                width * 0.34, height * (0.42 + lift),
                width * 0.62, height * (0.6 + lift),
                width * 0.62, height + bleed,
                width * 0.34, height + bleed,
            ),
            253,
            palette.tone4,
            0.45,
        )
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
        TemperaMonolithKit.addWireTrace(ctx, width * 0.1, height * 0.86, min(width, height) * 0.08)
    }

    fun chasm(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val gap = TemperaGeometry.rectPolygon(width * 0.46, -bleed, width * 0.1, height + bleed * 2)
        TemperaCutout.addCutField(ctx, palette.tone1, listOf(gap), alpha = 0.94)
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(-bleed, height * 0.3, width * 0.46 + bleed, height * 0.7 + bleed),
            palette.tone3,
            TemperaMonolithKit.MassOptions(enterDX = -width * 0.1, edgeWidth = 2.0),
        )
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.56, height * 0.2, width * 0.44 + bleed, height * 0.8 + bleed),
            palette.tone4,
            TemperaMonolithKit.MassOptions(delay = 0.08, enterDX = width * 0.1, edgeWidth = 2.0),
        )
        TemperaMonolithKit.addSurveyLines(ctx, 2)
    }

    fun overhang(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height * 0.34 + bleed),
            palette.tone4,
            TemperaMonolithKit.MassOptions(enterDY = -height * 0.1, edgeWidth = 3.0),
        )
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.72, height * 0.34, width * 0.28 + bleed, height * 0.66 + bleed),
            palette.tone3,
            TemperaMonolithKit.MassOptions(delay = 0.08, enterDX = width * 0.1, edge = false),
        )
        // 阴影是一层淡彩而不是块体：它不能单独承载文字。
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, height * 0.34, width + bleed * 2, height * 0.14),
                palette.tone2,
                0.5,
                ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.16, span = 0.6),
        )
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
    }

    fun stepWell(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val shaft = TemperaGeometry.rectPolygon(width * 0.36, height * 0.6, width * 0.28, height * 0.4 + bleed)
        TemperaCutout.addCutField(ctx, palette.tone2, listOf(shaft), alpha = 0.94)
        data class Course(val x: Double, val y: Double, val w: Double, val tone: String)
        val courses = listOf(
            Course(0.14, 0.3, 0.72, palette.tone3),
            Course(0.24, 0.44, 0.52, palette.tone4),
        )
        courses.forEachIndexed { index, course ->
            ctx.add(
                TemperaShapes.drawPolygonFillWithHoles(
                    TemperaGeometry.rectPolygon(
                        width * course.x,
                        height * course.y,
                        width * course.w,
                        height * (1 - course.y) + bleed,
                    ),
                    listOf(shaft),
                    course.tone,
                    0.95,
                    ctx.gradient,
                ),
                TemperaBlockOptions(delay = 0.06 + index * 0.06, span = 0.6, enterDY = height * 0.06),
            )
        }
        TemperaCutout.addHoleLip(ctx, shaft, 3.0, 0.85, 0.18)
        TemperaMonolithKit.addSurveyLines(ctx, 2)
    }

    fun pierRow(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val water = TemperaGeometry.rectPolygon(-bleed, height * 0.46, width + bleed * 2, height * 0.54 + bleed)
        TemperaCutout.addCutField(ctx, palette.tone1, listOf(water), alpha = 0.94)
        listOf(0.04, 0.28, 0.52, 0.76).forEachIndexed { index, x ->
            TemperaMonolithKit.addMass(
                ctx,
                TemperaGeometry.rectPolygon(width * x, height * 0.46, width * 0.14, height * 0.54 + bleed),
                palette.tone4,
                TemperaMonolithKit.MassOptions(
                    delay = 0.06 + index * 0.04,
                    enterDY = height * 0.1,
                    edge = false,
                ),
            )
        }
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(-bleed, height * 0.32, width + bleed * 2, height * 0.16),
            palette.tone3,
            TemperaMonolithKit.MassOptions(delay = 0.02, enterDX = -width * 0.12, edgeWidth = 2.0),
        )
        TemperaMonolithKit.addSurveyLines(ctx, 2)
    }

    fun revetment(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        val slope = doubleArrayOf(
            -bleed, height * 0.72,
            width * 0.62, height * 0.3,
            width + bleed, height * 0.34,
            width + bleed, height + bleed,
            -bleed, height + bleed,
        )
        TemperaMonolithKit.addMass(
            ctx,
            slope,
            palette.tone3,
            TemperaMonolithKit.MassOptions(enterDY = height * 0.1),
        )
        val ribs = (0 until 9).map { index ->
            val x = width * (0.04 + index * 0.11)
            val top = height * (0.72 - (x / (width * 0.62)) * 0.42)
            TemperaGeometry.HatchLine(
                x1 = x,
                y1 = max(top, height * 0.3) + height * 0.03,
                x2 = x - width * 0.03,
                y2 = height + bleed,
            )
        }
        ctx.add(
            TemperaShapes.drawLines(ribs, palette.tone4, 2.4, 0.5),
            TemperaBlockOptions(delay = 0.16, span = 0.65),
        )
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
    }

    fun towerCrop(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.58, height * 0.18, width * 0.42 + bleed, height * 0.82 + bleed),
            palette.tone4,
            TemperaMonolithKit.MassOptions(
                enterDX = width * 0.08,
                enterDY = height * 0.06,
                edgeWidth = 3.0,
            ),
        )
        TemperaMonolithKit.addFaceRuling(
            ctx,
            TemperaGeometry.rectPolygon(width * 0.62, height * 0.26, width * 0.12, height * 0.6),
            257,
            palette.paper,
            0.3,
        )
        TemperaMonolithKit.addSurveyLines(ctx, 2)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addWireTrace(ctx, width * 0.2, height * 0.7, min(width, height) * 0.1)
        TemperaMonolithKit.addCornerTicks(ctx)
    }

    fun lintel(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        TemperaMonolithKit.addMass(
            ctx,
            TemperaGeometry.rectPolygon(-bleed, height * 0.4, width + bleed * 2, height * 0.2),
            palette.tone3,
            TemperaMonolithKit.MassOptions(enterDX = -width * 0.16, edgeWidth = 3.0),
        )
        listOf(0.18, 0.66).forEachIndexed { index, x ->
            TemperaMonolithKit.addMass(
                ctx,
                TemperaGeometry.rectPolygon(width * x, height * 0.6, width * 0.16, height * 0.12),
                palette.tone4,
                TemperaMonolithKit.MassOptions(
                    delay = 0.12 + index * 0.04,
                    enterDY = height * 0.06,
                    edge = false,
                ),
            )
        }
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
    }

    fun rubbleFan(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val hubX = -width * 0.12
        val hubY = height * 1.12
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        for (index in 0 until 5) {
            val angle = -1.24 + index * 0.19 + TemperaRandom.hash01(ctx.seed, index, 259) * 0.05
            val reach = hypot(width, height) * (0.5 + index * 0.09)
            val slab = TemperaGeometry.rectPolygon(
                hubX + reach * 0.34,
                hubY - height * 0.06,
                reach * 0.5,
                height * 0.12 + index * 8,
            )
            TemperaMonolithKit.addMass(
                ctx,
                TemperaGeometry.rotatePolygon(slab, hubX, hubY, angle),
                if (index % 2 == 0) palette.tone3 else palette.tone4,
                TemperaMonolithKit.MassOptions(
                    delay = 0.04 + index * 0.05,
                    enterDX = -width * 0.06,
                    enterDY = height * 0.06,
                    edgeWidth = 2.0,
                ),
            )
        }
        TemperaMonolithKit.addSurveyLines(ctx, 2)
    }

    fun gnomon(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        TemperaMonolithKit.addGround(ctx, palette.tone1)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                doubleArrayOf(
                    width * 0.42, height * 0.86,
                    width + bleed, height * 0.6,
                    width + bleed, height * 0.78,
                    width * 0.46, height * 0.94,
                ),
                palette.tone2,
                0.6,
                ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.65, enterDX = width * 0.1),
        )
        TemperaMonolithKit.addMass(
            ctx,
            doubleArrayOf(
                width * 0.3, height + bleed,
                width * 0.36, height * 0.16,
                width * 0.42, height * 0.16,
                width * 0.46, height + bleed,
            ),
            palette.tone4,
            TemperaMonolithKit.MassOptions(delay = 0.04, enterDY = height * 0.08, edgeWidth = 2.0),
        )
        TemperaMonolithKit.addSurveyLines(ctx, 3)
        if (!ctx.showDecor) return
        TemperaMonolithKit.addCornerTicks(ctx)
        TemperaMonolithKit.addWireTrace(ctx, width * 0.8, height * 0.82, min(width, height) * 0.08)
    }

    out[TemperaShotKind.RIDGE_LINE] = ::ridgeLine
    out[TemperaShotKind.CHASM] = ::chasm
    out[TemperaShotKind.OVERHANG] = ::overhang
    out[TemperaShotKind.STEP_WELL] = ::stepWell
    out[TemperaShotKind.PIER_ROW] = ::pierRow
    out[TemperaShotKind.REVETMENT] = ::revetment
    out[TemperaShotKind.TOWER_CROP] = ::towerCrop
    out[TemperaShotKind.LINTEL] = ::lintel
    out[TemperaShotKind.RUBBLE_FAN] = ::rubbleFan
    out[TemperaShotKind.GNOMON] = ::gnomon
}

internal fun registerMonogatariCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun monogatariCard(ctx: TemperaCompositionContext) {
        addMonogatariField(ctx, pickMonogatariField(ctx))
        if (!ctx.showDecor) return
        // 贴近底边的一根发丝线，像标题卡常带的页脚横线。
        ctx.add(
            TemperaShapes.drawLines(
                listOf(
                    TemperaGeometry.HatchLine(
                        ctx.width * 0.12, ctx.height * 0.9, ctx.width * 0.88, ctx.height * 0.9,
                    ),
                ),
                ctx.palette.paper,
                1.2,
                0.45,
            ),
            TemperaBlockOptions(delay = 0.22, span = 0.6, enterDX = ctx.width * 0.15),
        )
    }

    fun monogatariRule(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        addMonogatariField(ctx, pickMonogatariField(ctx))
        val y = height * (0.62 + TemperaRandom.hash01(ctx.seed, 179, 181) * 0.08)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(-bleed, y, width + bleed * 2, height * 0.012),
                palette.paper,
                0.85,
                ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.12, span = 0.55, enterDX = -width * 0.3),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(-bleed, y + height * 0.05, width + bleed, y + height * 0.05)),
                palette.paper,
                1.0,
                0.35,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.6, enterDX = width * 0.2),
        )
    }

    fun monogatariEdge(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val field = pickMonogatariField(ctx)
        addMonogatariField(ctx, field)
        val band = width * (0.1 + TemperaRandom.hash01(ctx.seed, 191, 193) * 0.05)
        val fromLeft = TemperaRandom.hash01(ctx.seed, 197, 199) > 0.5
        val spine = TemperaGeometry.rectPolygon(
            if (fromLeft) -bleed else width - band,
            -bleed,
            band + bleed,
            height + bleed * 2,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                spine,
                if (field == palette.tone4) palette.tone1 else palette.tone4,
                0.95,
                ctx.gradient,
            ),
            TemperaBlockOptions(
                delay = 0.1,
                span = 0.55,
                enterDX = (if (fromLeft) -1.0 else 1.0) * width * 0.2,
            ),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawHatchFill(
                spine,
                TemperaGeometry.buildHatchSpec(ctx.seed, 211),
                palette.paper,
                0.2,
            ),
            TemperaBlockOptions(delay = 0.18, span = 0.6, grow = true),
        )
    }

    fun monogatariStack(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        addMonogatariField(ctx, pickMonogatariField(ctx))
        val column = width * 0.5
        ctx.add(
            TemperaShapes.drawLines(
                listOf(
                    TemperaGeometry.HatchLine((width - column) / 2, -bleed, (width - column) / 2, height + bleed),
                    TemperaGeometry.HatchLine((width + column) / 2, -bleed, (width + column) / 2, height + bleed),
                ),
                palette.paper,
                1.1,
                0.4,
            ),
            TemperaBlockOptions(delay = 0.14, span = 0.6, enterDY = height * 0.12),
        )
    }

    fun monogatariFlash(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        addMonogatariField(ctx, palette.tone4)
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawCrossMarks(
                TemperaGeometry.buildCrossRow(ctx.seed, 223, width * 0.1, height * 0.18, 4, width * 0.05, 10.0),
                palette.paper,
                2.4,
                0.6,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5, enterDX = -width * 0.1),
        )
    }

    out[TemperaShotKind.MONOGATARI_CARD] = ::monogatariCard
    out[TemperaShotKind.MONOGATARI_RULE] = ::monogatariRule
    out[TemperaShotKind.MONOGATARI_EDGE] = ::monogatariEdge
    out[TemperaShotKind.MONOGATARI_STACK] = ::monogatariStack
    out[TemperaShotKind.MONOGATARI_FLASH] = ::monogatariFlash
}
