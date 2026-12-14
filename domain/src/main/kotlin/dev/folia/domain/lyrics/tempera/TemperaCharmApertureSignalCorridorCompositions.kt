package dev.folia.domain.lyrics.tempera

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

// 圆润、冲孔、仪表与走廊四族构图
// （上游 temperaCharm/Aperture/Signal/CorridorCompositions.ts）。

private fun addCharmField(ctx: TemperaCompositionContext, color: String, alpha: Double = 0.92) {
    val width = ctx.width
    val height = ctx.height
    val bleed = ctx.bleed
    ctx.add(
        TemperaShapes.drawPolygonFill(
            TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
            color, alpha, ctx.gradient,
        ),
        TemperaBlockOptions(span = 0.5),
    )
}

internal fun registerCharmCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun bubbleDrift(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        addCharmField(ctx, palette.tone1)
        val big = TemperaGeometry.buildDiscField(ctx.seed, 11, width, height, 8, unit * 0.115)
        val small = TemperaGeometry.buildDiscField(ctx.seed, 17, width, height, 13, unit * 0.042)
        ctx.add(
            TemperaShapes.drawDiscs(big, palette.tone3, 0.88, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.6, enterDY = height * 0.16, drift = true),
        )
        ctx.add(
            TemperaShapes.drawRings(big, palette.ink, 2.0, 0.55),
            TemperaBlockOptions(delay = 0.12, span = 0.55, enterDY = height * 0.12),
        )
        ctx.add(
            TemperaShapes.drawDiscs(small, palette.tone4, 0.7),
            TemperaBlockOptions(delay = 0.18, span = 0.6, enterDY = height * 0.22, drift = true),
        )
        if (!ctx.showDecor) return
        // 领头的两个气泡加高光；没有它们圆片只是扁点。
        ctx.add(
            TemperaShapes.drawDiscs(
                big.take(2).map { disc ->
                    TemperaGeometry.Disc(
                        x = disc.x - disc.radius * 0.36,
                        y = disc.y - disc.radius * 0.36,
                        radius = disc.radius * 0.16,
                    )
                },
                palette.paper, 0.85,
            ),
            TemperaBlockOptions(delay = 0.28, drift = true),
        )
    }

    fun cloudWindow(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val cx = width / 2
        val cy = height * 0.52
        val rx = width * 0.3
        val ry = height * 0.3
        addCharmField(ctx, palette.tone3)
        val cloud = TemperaGeometry.lobedPolygon(cx, cy, rx, ry, 9, 0.1)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.lobedPolygon(cx, cy + height * 0.025, rx * 1.05, ry * 1.05, 9, 0.1),
                palette.tone4, 0.5,
            ),
            TemperaBlockOptions(delay = 0.04, span = 0.6),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(cloud, palette.paper, 0.96, ctx.gradient),
            TemperaBlockOptions(delay = 0.08, span = 0.55),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(cloud, palette.ink, 2.4, 0.85),
            TemperaBlockOptions(delay = 0.12, span = 0.5),
        )
        if (!ctx.showDecor) return
        // 对话气泡的尾巴：掉出来的两个小泡。
        ctx.add(
            TemperaShapes.drawDiscs(
                listOf(
                    TemperaGeometry.Disc(cx - rx * 1.16, cy + ry * 0.66, unit * 0.035),
                    TemperaGeometry.Disc(cx - rx * 1.32, cy + ry * 0.9, unit * 0.02),
                ),
                palette.paper, 0.92, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.22, drift = true),
        )
    }

    fun heartBurst(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val lean = if (TemperaRandom.hash01(ctx.seed, 3, 83) > 0.5) 1.0 else -1.0
        val cx = width * 0.5
        val cy = height * 0.52
        val rx = width * 0.32
        val ry = height * 0.4
        addCharmField(ctx, palette.tone4, 0.94)
        val main = TemperaGeometry.rotatePolygon(TemperaGeometry.heartPolygon(cx, cy, rx, ry), cx, cy, lean * 0.06)
        // 先画错位的副本：像第二次套印没对准，和文字的拖影同一思路，不是投影。
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rotatePolygon(
                    TemperaGeometry.heartPolygon(cx + lean * width * 0.022, cy + height * 0.025, rx, ry),
                    cx, cy, lean * 0.06,
                ),
                palette.tone2, 0.6,
            ),
            TemperaBlockOptions(delay = 0.04, span = 0.6),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(main, palette.paper, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.08, span = 0.55, enterDY = height * 0.1),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(main, palette.ink, 3.0, 0.9),
            TemperaBlockOptions(delay = 0.14, span = 0.5, enterDY = height * 0.08),
        )
        listOf(0.4, 0.24).forEachIndexed { index, scale ->
            val x = if (lean > 0) width * (0.88 + index * 0.08) else width * (0.12 - index * 0.08)
            val y = height * (0.24 + index * 0.42)
            // 局部坐标放在定位组里：drift 绕自身原点缩放，偏心图形必须放在组原点。
            val group = ctx.createGroup(0.0, x, y)
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    TemperaGeometry.rotatePolygon(
                        TemperaGeometry.heartPolygon(0.0, 0.0, rx * scale, ry * scale),
                        0.0, 0.0, -lean * 0.22,
                    ),
                    palette.tone2, 0.9, ctx.gradient,
                ),
                TemperaBlockOptions(delay = 0.2 + index * 0.06, span = 0.5, enterDX = lean * width * 0.12, drift = true),
                group,
            )
        }
    }

    fun sparkleField(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        addCharmField(ctx, palette.tone1, 0.88)
        val seeds = TemperaGeometry.buildDiscField(ctx.seed, 23, width, height, 9, unit * 0.07)
        seeds.take(5).forEachIndexed { index, disc ->
            // 收得很紧的腰才让四角星读成闪光而不是十字；放在定位组里让 drift 原地闪烁。
            val star = TemperaGeometry.starPolygon(
                0.0, 0.0, disc.radius, disc.radius * 0.16, 4, TemperaRandom.hash01(ctx.seed, index, 29) * 0.9,
            )
            val group = ctx.createGroup(0.0, disc.x, disc.y)
            ctx.add(
                TemperaShapes.drawPolygonFill(star, palette.tone4, 0.9, ctx.gradient),
                TemperaBlockOptions(delay = 0.06 + index * 0.05, span = 0.5, drift = true),
                group,
            )
        }
        ctx.add(
            TemperaShapes.drawDiscs(
                seeds.drop(5).map { it.copy(radius = it.radius * 0.22) },
                palette.tone4, 0.7,
            ),
            TemperaBlockOptions(delay = 0.24, span = 0.55, drift = true),
        )
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(width * 0.08, height * 0.74, width * 0.92, height * 0.72)),
                palette.tone4, 1.2, 0.5,
            ),
            TemperaBlockOptions(delay = 0.3, span = 0.5, enterDX = -width * 0.12),
        )
    }

    fun petalArc(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val fromLeft = TemperaRandom.hash01(ctx.seed, 5, 89) > 0.5
        val hubX = if (fromLeft) -width * 0.1 else width * 1.1
        val hubY = height * 0.12
        val rx = width * 0.26
        val ry = height * 0.085
        addCharmField(ctx, palette.tone2)
        for (index in 0 until 5) {
            // 每个花瓣先贴着花心建，再绕花心旋转，无论种子选哪边都是同一把扇子。
            val base = TemperaGeometry.ellipsePolygon(hubX + (if (fromLeft) rx else -rx), hubY, rx, ry, 28)
            val petal = TemperaGeometry.rotatePolygon(base, hubX, hubY, (if (fromLeft) 1.0 else -1.0) * (0.18 + index * 0.3))
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    petal, if (index % 2 == 0) palette.tone3 else palette.tone1, 0.9, ctx.gradient,
                ),
                TemperaBlockOptions(delay = index * 0.05, span = 0.55, enterDY = -height * 0.1),
            )
            ctx.add(
                TemperaShapes.drawPolygonOutline(petal, palette.ink, 1.6, 0.5),
                TemperaBlockOptions(delay = 0.06 + index * 0.05, span = 0.5),
            )
        }
        val hub = ctx.createGroup(0.0, hubX, hubY)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.lobedPolygon(0.0, 0.0, width * 0.11, width * 0.11, 6, 0.34),
                palette.tone4, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.28, span = 0.5, drift = true),
            hub,
        )
        if (!ctx.showDecor) return
        // 已经落下的花瓣，在另一侧；没有它们扇子会留半边空。
        ctx.add(
            TemperaShapes.drawDiscs(
                List(3) { index ->
                    TemperaGeometry.Disc(
                        x = if (fromLeft) width * (0.78 + index * 0.07) else width * (0.22 - index * 0.07),
                        y = height * (0.7 + index * 0.1),
                        radius = height * (0.03 - index * 0.006),
                    )
                },
                palette.tone4, 0.75, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.32, span = 0.5, drift = true),
        )
    }

    fun scallopBand(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        addCharmField(ctx, palette.tone1, 0.9)
        val top = TemperaGeometry.scallopBandPolygon(-bleed, width + bleed, -bleed, height * 0.28, 9)
        val bottom = TemperaGeometry.scallopBandPolygon(-bleed, width + bleed, height + bleed, height * 0.72, 9)
        ctx.add(
            TemperaShapes.drawPolygonFill(top, palette.tone3, 0.92, ctx.gradient),
            TemperaBlockOptions(delay = 0.04, span = 0.55, enterDY = -height * 0.18),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(bottom, palette.tone4, 0.92, ctx.gradient),
            TemperaBlockOptions(delay = 0.1, span = 0.55, enterDY = height * 0.18),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(top, palette.ink, 2.0, 0.75),
            TemperaBlockOptions(delay = 0.14, span = 0.5, enterDY = -height * 0.12),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(bottom, palette.ink, 2.0, 0.75),
            TemperaBlockOptions(delay = 0.18, span = 0.5, enterDY = height * 0.12),
        )
        if (!ctx.showDecor) return
        // 珠子钉在两道凸起相接的尖点上，读起来像缝在花边上而不是随便撒的。
        val pitch = (width + bleed * 2) / 9
        val beads = List(5) { index ->
            TemperaGeometry.Disc(
                x = -bleed + pitch * (index + 2),
                y = height * 0.28,
                radius = min(width, height) * 0.018,
            )
        }
        ctx.add(
            TemperaShapes.drawDiscs(beads, palette.ink, 0.7),
            TemperaBlockOptions(delay = 0.26, drift = true),
        )
    }

    fun ribbonLoop(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val sag = height * (0.06 + TemperaRandom.hash01(ctx.seed, 7, 97) * 0.05) *
            (if (TemperaRandom.hash01(ctx.seed, 9, 97) > 0.5) 1.0 else -1.0)
        addCharmField(ctx, palette.tone2)
        val band = TemperaGeometry.arcRibbonPolygon(-bleed, width + bleed, height * 0.5, height * 0.3, sag)
        val echo = TemperaGeometry.arcRibbonPolygon(-bleed, width + bleed, height * 0.68, height * 0.06, -sag)
        ctx.add(
            TemperaShapes.drawPolygonFill(echo, palette.tone4, 0.7, ctx.gradient),
            TemperaBlockOptions(delay = 0.04, span = 0.6, enterDX = -width * 0.16),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(band, palette.paper, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.08, span = 0.55, enterDX = width * 0.18),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(band, palette.ink, 2.6, 0.85),
            TemperaBlockOptions(delay = 0.14, span = 0.5, enterDX = width * 0.14),
        )
        // 带子上的蝴蝶结，特意落在字下面：字穿过它时反色滤镜会把它切成双色词。
        val knotX = width * (if (TemperaRandom.hash01(ctx.seed, 11, 97) > 0.5) 0.24 else 0.76)
        val knotY = height * 0.5 + sin((knotX + bleed) / (width + bleed * 2) * Math.PI) * sag
        val bow = ctx.createGroup(0.0, knotX, knotY)
        listOf(-1.0, 1.0).forEachIndexed { index, side ->
            val loop = TemperaGeometry.rotatePolygon(
                TemperaGeometry.ellipsePolygon(side * width * 0.055, 0.0, width * 0.05, height * 0.07, 26),
                0.0, 0.0, side * 0.3,
            )
            ctx.add(
                TemperaShapes.drawPolygonFill(loop, palette.tone4, 0.92, ctx.gradient),
                TemperaBlockOptions(delay = 0.2 + index * 0.04, span = 0.5, enterDX = side * width * 0.06),
                bow,
            )
            ctx.add(
                TemperaShapes.drawPolygonOutline(loop, palette.ink, 2.0, 0.8),
                TemperaBlockOptions(delay = 0.24 + index * 0.04, span = 0.5),
                bow,
            )
        }
        val knot = TemperaGeometry.roundedRectPolygon(
            -width * 0.018, -height * 0.035, width * 0.036, height * 0.07, height * 0.02,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(knot, palette.tone4, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.28, span = 0.5),
            bow,
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(knot, palette.ink, 2.0, 0.85),
            TemperaBlockOptions(delay = 0.3, span = 0.5),
            bow,
        )
    }

    fun roundPlate(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        addCharmField(ctx, palette.tone3)
        val plate = TemperaGeometry.roundedRectPolygon(width * 0.16, height * 0.24, width * 0.68, height * 0.52, unit * 0.11)
        val inner = TemperaGeometry.roundedRectPolygon(width * 0.19, height * 0.29, width * 0.62, height * 0.42, unit * 0.08)
        ctx.add(
            TemperaShapes.drawPolygonFill(plate, palette.paper, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.55, enterDY = height * 0.06),
        )
        // 圆角矩形是凸的，排线裁剪器可直接填；多瓣板就不行。
        ctx.add(
            TemperaShapes.drawHatchFill(
                inner, TemperaGeometry.buildHatchSpec(ctx.seed, 101, 1.3), palette.tone2, 0.35,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.6, grow = true),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(plate, palette.ink, 3.0, 0.9),
            TemperaBlockOptions(delay = 0.12, span = 0.5),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(inner, palette.tone4, 1.2, 0.55),
            TemperaBlockOptions(delay = 0.16, span = 0.5),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawDiscs(
                listOf(
                    TemperaGeometry.Disc(width * 0.22, height * 0.3, unit * 0.016),
                    TemperaGeometry.Disc(width * 0.78, height * 0.3, unit * 0.016),
                    TemperaGeometry.Disc(width * 0.22, height * 0.7, unit * 0.016),
                    TemperaGeometry.Disc(width * 0.78, height * 0.7, unit * 0.016),
                ),
                palette.ink, 0.75,
            ),
            TemperaBlockOptions(delay = 0.22, span = 0.5),
        )
    }

    fun haloBurst(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val cx = width * (0.44 + TemperaRandom.hash01(ctx.seed, 13, 103) * 0.12)
        val cy = height * 0.5
        val reach = hypot(width, height) * 0.7
        val wedges = 14
        addCharmField(ctx, palette.tone1)
        // 只画隔一个的扇形：留白让光晕柔和而不晕。
        var index = 0
        while (index < wedges) {
            val angle = (index.toDouble() / wedges) * Math.PI * 2 + TemperaRandom.hash01(ctx.seed, index, 107) * 0.09
            val spread = 0.11
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    doubleArrayOf(
                        cx, cy,
                        cx + cos(angle - spread) * reach, cy + sin(angle - spread) * reach,
                        cx + cos(angle + spread) * reach, cy + sin(angle + spread) * reach,
                    ),
                    palette.tone3, 0.55, ctx.gradient,
                ),
                TemperaBlockOptions(delay = 0.04 + index * 0.012, span = 0.6),
            )
            index += 2
        }
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.ellipsePolygon(cx, cy, unit * 0.34, unit * 0.34, 48),
                palette.paper, 0.94, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.14, span = 0.55),
        )
        // 环用 disc 工厂而不是描边多边形：它把节点 pivot 设在圆心，光晕才会原地呼吸而不是绕画面原点转。
        listOf(0.34 to 3.0, 0.44 to 1.4).forEachIndexed { idx, (scale, stroke) ->
            ctx.add(
                TemperaShapes.drawRings(
                    listOf(TemperaGeometry.Disc(cx, cy, unit * scale)), palette.ink, stroke, 0.75,
                ),
                TemperaBlockOptions(delay = 0.2 + idx * 0.06, span = 0.5, drift = true),
            )
        }
    }

    out[TemperaShotKind.BUBBLE_DRIFT] = ::bubbleDrift
    out[TemperaShotKind.CLOUD_WINDOW] = ::cloudWindow
    out[TemperaShotKind.HEART_BURST] = ::heartBurst
    out[TemperaShotKind.SPARKLE_FIELD] = ::sparkleField
    out[TemperaShotKind.PETAL_ARC] = ::petalArc
    out[TemperaShotKind.SCALLOP_BAND] = ::scallopBand
    out[TemperaShotKind.RIBBON_LOOP] = ::ribbonLoop
    out[TemperaShotKind.ROUND_PLATE] = ::roundPlate
    out[TemperaShotKind.HALO_BURST] = ::haloBurst
}

internal fun registerApertureCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun irisHole(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val cx = width * 0.68
        val cy = height * 0.42
        val radius = unit * 0.3
        val hole = TemperaGeometry.circlePolygon(cx, cy, radius, 56)
        TemperaCutout.addCutField(ctx, palette.tone3, listOf(hole))
        TemperaCutout.addHoleLip(ctx, hole, 3.0, 0.9, 0.08)
        // 从远端伸进来的横杆：开口像是被安装上去的而不是飘着的。
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(
                    -ctx.bleed, cy - unit * 0.035, cx - radius * 0.7 + ctx.bleed, unit * 0.07,
                ),
                palette.tone4, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.14, span = 0.55, enterDX = -width * 0.12),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawRings(
                listOf(TemperaGeometry.Disc(cx, cy, radius * 1.14)), palette.tone4, 1.4, 0.6,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5, drift = true),
        )
    }

    fun slotRail(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val top = height * 0.22
        val slot = TemperaGeometry.rectPolygon(-bleed, top, width + bleed * 2, height * 0.16)
        TemperaCutout.addCutField(ctx, palette.tone4, listOf(slot))
        TemperaCutout.addHoleLip(ctx, slot, 2.4, 0.8, 0.1)
        // 跨在缝上的凸舌是视觉重心，也是唯一穿过缝的东西。
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(width * 0.66, top - height * 0.06, width * 0.12, height * 0.28),
                palette.tone2, 0.95, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.16, span = 0.55, enterDY = -height * 0.1),
        )
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(-bleed, top + height * 0.22, width + bleed, top + height * 0.22)),
                palette.tone2, 1.4, 0.55,
            ),
            TemperaBlockOptions(delay = 0.22, span = 0.5, enterDX = width * 0.14),
        )
    }

    fun punchRow(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val radius = unit * 0.028
        val holes = ArrayList<DoubleArray>()
        for (index in 0 until 9) {
            val x = width * (0.08 + index * 0.105)
            holes += TemperaGeometry.circlePolygon(x, height * 0.14, radius, 20)
            holes += TemperaGeometry.circlePolygon(x, height * 0.86, radius, 20)
        }
        TemperaCutout.addCutField(ctx, palette.tone3, holes)
        listOf(0.22, 0.78).forEachIndexed { index, y ->
            ctx.add(
                TemperaShapes.drawLines(
                    listOf(TemperaGeometry.HatchLine(0.0, height * y, width, height * y)),
                    palette.tone4, 1.6, 0.6,
                ),
                TemperaBlockOptions(
                    delay = 0.12 + index * 0.04,
                    span = 0.5,
                    enterDX = (if (index == 0) 1.0 else -1.0) * width * 0.12,
                ),
            )
        }
    }

    fun filmGate(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val gate = TemperaGeometry.rectPolygon(width * 0.2, height * 0.1, width * 0.6, height * 0.52)
        val holes = ArrayList<DoubleArray>()
        holes += gate
        for (index in 0 until 4) {
            val y = height * (0.14 + index * 0.13)
            holes += TemperaGeometry.rectPolygon(width * 0.08, y, width * 0.05, height * 0.06)
            holes += TemperaGeometry.rectPolygon(width * 0.87, y, width * 0.05, height * 0.06)
        }
        TemperaCutout.addCutField(ctx, palette.tone4, holes)
        TemperaCutout.addHoleLip(ctx, gate, 3.0, 0.9, 0.08)
        ctx.add(
            TemperaShapes.drawHatchFill(
                TemperaGeometry.rectPolygon(width * 0.2, height * 0.68, width * 0.6, height * 0.1),
                TemperaGeometry.buildHatchSpec(ctx.seed, 131, 1.2), palette.tone2, 0.5,
            ),
            TemperaBlockOptions(delay = 0.18, span = 0.6, grow = true),
        )
    }

    fun crossVent(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val cx = width * 0.5
        val cy = height * 0.38
        val arm = min(width, height) * 0.3
        val bar = min(width, height) * 0.1
        val cross = doubleArrayOf(
            cx - bar, cy - arm, cx + bar, cy - arm, cx + bar, cy - bar,
            cx + arm, cy - bar, cx + arm, cy + bar, cx + bar, cy + bar,
            cx + bar, cy + arm, cx - bar, cy + arm, cx - bar, cy + bar,
            cx - arm, cy + bar, cx - arm, cy - bar, cx - bar, cy - bar,
        )
        TemperaCutout.addCutField(ctx, palette.tone3, listOf(cross))
        TemperaCutout.addHoleLip(ctx, cross, 2.6, 0.85, 0.1)
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawRings(
                listOf(TemperaGeometry.Disc(cx, cy, arm * 1.24)), palette.tone4, 1.2, 0.5,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5),
        )
    }

    fun louvre(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val holes = ArrayList<DoubleArray>()
        for (index in 0 until 6) {
            val y = height * (0.08 + index * 0.1)
            val lean = height * 0.03
            val thickness = height * (0.05 - index * 0.004)
            holes += doubleArrayOf(
                -bleed, y, width + bleed, y - lean,
                width + bleed, y - lean + thickness, -bleed, y + thickness,
            )
        }
        TemperaCutout.addCutField(ctx, palette.tone4, holes)
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(width * 0.1, height * 0.72, width * 0.08, height * 0.2),
                palette.tone2, 0.9, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.55, enterDY = height * 0.1),
        )
    }

    fun ringEye(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val cx = width * 0.5
        val cy = height * 0.5
        val inner = unit * 0.31
        val outer = unit * 0.44
        val segments = 12
        val gap = 0.03
        val holes = List(segments) { index ->
            val start = (index.toDouble() / segments) * Math.PI * 2 + gap
            val end = ((index + 1.0) / segments) * Math.PI * 2 - gap
            TemperaGeometry.annularSectorPolygon(cx, cy, inner, outer, start, end, 8)
        }
        TemperaCutout.addCutField(ctx, palette.tone3, holes)
        ctx.add(
            TemperaShapes.drawRings(
                listOf(
                    TemperaGeometry.Disc(cx, cy, inner),
                    TemperaGeometry.Disc(cx, cy, outer),
                ),
                palette.ink, 2.4, 0.85,
            ),
            TemperaBlockOptions(delay = 0.12, span = 0.5),
        )
    }

    fun notchStack(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val holes = List(4) { index ->
            val size = unit * (0.26 - index * 0.05)
            TemperaGeometry.rectPolygon(width * (0.6 + index * 0.06), height * (0.1 + index * 0.19), size, size)
        }
        TemperaCutout.addCutField(ctx, palette.tone4, holes)
        holes.forEachIndexed { index, hole ->
            TemperaCutout.addHoleLip(ctx, hole, 2.0, 0.75, 0.1 + index * 0.04)
        }
    }

    fun wedgeGap(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val apexX = width * (0.4 + TemperaRandom.hash01(ctx.seed, 3, 137) * 0.2)
        val wedge = doubleArrayOf(width * 0.1, -bleed, width * 0.92, -bleed, apexX, height * 0.56)
        TemperaCutout.addCutField(ctx, palette.tone3, listOf(wedge))
        TemperaCutout.addHoleLip(ctx, wedge, 3.0, 0.9, 0.08)
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(apexX, height * 0.58, apexX, height + bleed)),
                palette.tone4, 1.6, 0.6,
            ),
            TemperaBlockOptions(delay = 0.18, span = 0.5, enterDY = height * 0.12),
        )
    }

    fun dotSieve(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val holes = ArrayList<DoubleArray>()
        for (row in 0 until 6) {
            for (column in 0 until 5) {
                val density = 1 - column / 4.5
                if (TemperaRandom.hash01(ctx.seed, row * 9 + column, 139) > density) continue
                val x = width * (0.06 + column * 0.105) + (if (row % 2 == 0) 0.0 else width * 0.05)
                holes += TemperaGeometry.circlePolygon(
                    x, height * (0.1 + row * 0.16), unit * 0.045 * density + unit * 0.012, 18,
                )
            }
        }
        TemperaCutout.addCutField(ctx, palette.tone2, holes, alpha = 0.92)
    }

    out[TemperaShotKind.IRIS_HOLE] = ::irisHole
    out[TemperaShotKind.SLOT_RAIL] = ::slotRail
    out[TemperaShotKind.PUNCH_ROW] = ::punchRow
    out[TemperaShotKind.FILM_GATE] = ::filmGate
    out[TemperaShotKind.CROSS_VENT] = ::crossVent
    out[TemperaShotKind.LOUVRE_SLATS] = ::louvre
    out[TemperaShotKind.RING_EYE] = ::ringEye
    out[TemperaShotKind.NOTCH_STACK] = ::notchStack
    out[TemperaShotKind.WEDGE_GAP] = ::wedgeGap
    out[TemperaShotKind.DOT_SIEVE] = ::dotSieve
}

private fun addSignalField(ctx: TemperaCompositionContext, color: String, alpha: Double = 0.92) {
    val width = ctx.width
    val height = ctx.height
    val bleed = ctx.bleed
    ctx.add(
        TemperaShapes.drawPolygonFill(
            TemperaGeometry.rectPolygon(-bleed, -bleed, width + bleed * 2, height + bleed * 2),
            color, alpha, ctx.gradient,
        ),
        TemperaBlockOptions(span = 0.5),
    )
}

internal fun registerSignalCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun sightMark(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val cx = width * 0.5
        val cy = height * 0.5
        addSignalField(ctx, palette.tone1)
        ctx.add(
            TemperaShapes.drawLines(
                listOf(
                    TemperaGeometry.HatchLine(-bleed, cy, width + bleed, cy),
                    TemperaGeometry.HatchLine(cx, -bleed, cx, height + bleed),
                ),
                palette.tone4, 1.4, 0.6,
            ),
            TemperaBlockOptions(delay = 0.04, span = 0.55, enterDX = width * 0.1),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(width * 0.24, height * 0.36, width * 0.52, height * 0.28),
                palette.tone3, 0.94, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.55, enterDY = height * 0.06),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(
                TemperaGeometry.rectPolygon(width * 0.2, height * 0.32, width * 0.6, height * 0.36),
                palette.ink, 2.4, 0.85,
            ),
            TemperaBlockOptions(delay = 0.16, span = 0.5),
        )
        if (!ctx.showDecor) return
        // 四角刻度，各一条臂，指向框内。
        val corners = listOf(
            doubleArrayOf(0.2, 0.32, 1.0, 1.0),
            doubleArrayOf(0.8, 0.32, -1.0, 1.0),
            doubleArrayOf(0.2, 0.68, 1.0, -1.0),
            doubleArrayOf(0.8, 0.68, -1.0, -1.0),
        )
        corners.forEachIndexed { index, corner ->
            val x = width * corner[0]
            val y = height * corner[1]
            val sx = corner[2]
            val sy = corner[3]
            ctx.add(
                TemperaShapes.drawLines(
                    listOf(
                        TemperaGeometry.HatchLine(x, y, x + sx * width * 0.04, y),
                        TemperaGeometry.HatchLine(x, y, x, y + sy * height * 0.05),
                    ),
                    palette.ink, 3.0, 0.8,
                ),
                TemperaBlockOptions(delay = 0.2 + index * 0.03, span = 0.5),
            )
        }
    }

    fun dialScale(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val cx = width * 0.5
        val cy = height * 0.5
        addSignalField(ctx, palette.tone2)
        // 画出来的圆环，不是挖洞的圆盘：轮毂要承字，必须是实底而不是后面碰巧有东西的开口。
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.annularSectorPolygon(
                    cx, cy, unit * 0.34, unit * 0.44, 0.0, Math.PI * 2 - 0.006, 60,
                ),
                palette.tone4, 0.92, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.05, span = 0.6),
        )
        val ticks = List(24) { index ->
            val angle = (index.toDouble() / 24) * Math.PI * 2
            val inner = unit * (if (index % 6 == 0) 0.46 else 0.475)
            TemperaGeometry.HatchLine(
                cx + cos(angle) * inner,
                cy + sin(angle) * inner,
                cx + cos(angle) * unit * 0.5,
                cy + sin(angle) * unit * 0.5,
            )
        }
        ctx.add(
            TemperaShapes.drawLines(ticks, palette.ink, 1.6, 0.7),
            TemperaBlockOptions(delay = 0.14, span = 0.55),
        )
        val pointer = 0.4 + TemperaRandom.hash01(ctx.seed, 5, 149) * 0.5
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaCutout.axisRect(
                    cx + cos(pointer * Math.PI * 2) * unit * 0.2,
                    cy + sin(pointer * Math.PI * 2) * unit * 0.2,
                    unit * 0.4,
                    unit * 0.035,
                    pointer * Math.PI * 2,
                ),
                palette.ink, 0.9,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5),
        )
    }

    fun chevronRun(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        val focus = 2
        addSignalField(ctx, palette.tone1)
        for (index in 0 until 5) {
            val y = height * (0.02 + index * 0.24)
            val rise = height * 0.12
            val thickness = height * 0.07
            val chevron = doubleArrayOf(
                -bleed, y, width * 0.5, y - rise, width + bleed, y,
                width + bleed, y + thickness, width * 0.5, y - rise + thickness, -bleed, y + thickness,
            )
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    chevron,
                    if (index == focus) palette.tone4 else palette.tone3,
                    if (index == focus) 0.95 else 0.7,
                    ctx.gradient,
                ),
                TemperaBlockOptions(delay = index * 0.04, span = 0.55, enterDY = -height * 0.12),
            )
        }
    }

    fun tallyColumn(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val x = width * 0.82
        addSignalField(ctx, palette.tone1)
        val marks = List(11) { index ->
            val long = index % 4 == 0
            TemperaGeometry.HatchLine(
                x,
                height * (0.1 + index * 0.075),
                x + width * (if (long) 0.12 else 0.06),
                height * (0.1 + index * 0.075),
            )
        }
        ctx.add(
            TemperaShapes.drawLines(marks, palette.tone4, 2.4, 0.75),
            TemperaBlockOptions(delay = 0.06, span = 0.6, enterDX = width * 0.1),
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(
                TemperaGeometry.rectPolygon(x - width * 0.02, height * 0.4, width * 0.16, height * 0.12),
                palette.tone4, 0.95, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.16, span = 0.55, enterDX = width * 0.14),
        )
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(x, height * 0.06, x, height * 0.92)),
                palette.ink, 1.6, 0.6,
            ),
            TemperaBlockOptions(delay = 0.2, span = 0.5),
        )
    }

    fun gridFocus(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val left = width * 0.08
        val top = height * 0.12
        val cellWidth = (width * 0.84) / 4
        val cellHeight = (height * 0.76) / 3
        fun cell(column: Int, row: Int): DoubleArray = TemperaGeometry.rectPolygon(
            left + cellWidth * column, top + cellHeight * row, cellWidth, cellHeight,
        )
        TemperaCutout.addCutField(ctx, palette.tone2, listOf(cell(0, 0), cell(3, 2)))
        TemperaCutout.addHoleLip(ctx, cell(0, 0), 2.0, 0.7, 0.1)
        TemperaCutout.addHoleLip(ctx, cell(3, 2), 2.0, 0.7, 0.14)
        ctx.add(
            TemperaShapes.drawPolygonFill(cell(3, 0), palette.tone4, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.08, span = 0.55, enterDX = width * 0.08),
        )
        val lines = ArrayList<TemperaGeometry.HatchLine>()
        for (column in 0..4) {
            lines += TemperaGeometry.HatchLine(
                left + cellWidth * column, top, left + cellWidth * column, top + cellHeight * 3,
            )
        }
        for (row in 0..3) {
            lines += TemperaGeometry.HatchLine(
                left, top + cellHeight * row, left + cellWidth * 4, top + cellHeight * row,
            )
        }
        ctx.add(
            TemperaShapes.drawLines(lines, palette.tone4, 1.2, 0.6),
            TemperaBlockOptions(delay = 0.16, span = 0.55),
        )
    }

    fun axisCaps(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val cx = width * 0.5
        val cy = height * 0.42
        val bar = TemperaCutout.axisRect(cx, cy, TemperaCutout.flowSpan(ctx), unit * 0.22, ctx.flowAngle)
        // 孔同时从底场和横杆里挖掉：只挖横杆会露出底场而不是背景——洞只有在后面空无一物时才是窗。
        val port = TemperaGeometry.circlePolygon(cx, cy, unit * 0.08, 32)
        TemperaCutout.addCutField(ctx, palette.tone1, listOf(port), alpha = 0.92)
        ctx.add(
            TemperaShapes.drawPolygonFillWithHoles(bar, listOf(port), palette.tone4, 0.94, ctx.gradient),
            TemperaBlockOptions(delay = 0.05, span = 0.6),
        )
        ctx.add(
            TemperaShapes.drawRings(
                listOf(TemperaGeometry.Disc(cx, cy, unit * 0.08)), palette.ink, 2.4, 0.85,
            ),
            TemperaBlockOptions(delay = 0.12, span = 0.5),
        )
        listOf(1.0, -1.0).forEachIndexed { index, side ->
            val distance = unit * 0.46
            val capX = cx + cos(ctx.flowAngle) * distance * side
            val capY = cy + sin(ctx.flowAngle) * distance * side
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    TemperaCutout.axisRect(capX, capY, unit * 0.1, unit * 0.34, ctx.flowAngle),
                    palette.ink, 0.85,
                ),
                TemperaBlockOptions(delay = 0.16 + index * 0.04, span = 0.5),
            )
        }
    }

    fun strobeSlats(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val bleed = ctx.bleed
        addSignalField(ctx, palette.tone1)
        val widths = listOf(0.06, 0.03, 0.09, 0.04, 0.34, 0.04, 0.08, 0.03, 0.06)
        var cursor = width * 0.03
        widths.forEachIndexed { index, fraction ->
            val slat = TemperaGeometry.rectPolygon(cursor, -bleed, width * fraction, height + bleed * 2)
            val wide = fraction > 0.2
            ctx.add(
                TemperaShapes.drawPolygonFill(
                    slat,
                    if (wide) palette.tone2 else palette.tone4,
                    if (wide) 0.9 else 0.85,
                    ctx.gradient,
                ),
                TemperaBlockOptions(
                    delay = index * 0.03,
                    span = 0.55,
                    enterDY = (if (index % 2 == 0) 1.0 else -1.0) * height * 0.14,
                ),
            )
            cursor += width * (fraction + 0.02)
        }
    }

    fun offsetPlate(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val step = unit * 0.06
        // 一个套准孔直穿整叠错位的印版——底场和每一块板在同一位置开同一个孔，才是真透。
        val holeX = width * 0.72
        val holeY = height * 0.36
        val hole = TemperaGeometry.circlePolygon(holeX, holeY, unit * 0.05, 28)
        TemperaCutout.addCutField(ctx, palette.tone1, listOf(hole), alpha = 0.9)
        listOf(palette.tone2, palette.tone3, palette.tone4).forEachIndexed { index, tone ->
            val plate = TemperaGeometry.rectPolygon(
                width * 0.2 + step * index, height * 0.2 + step * index, width * 0.5, height * 0.5,
            )
            ctx.add(
                TemperaShapes.drawPolygonFillWithHoles(
                    plate, listOf(hole), tone, if (index == 2) 0.95 else 0.8, ctx.gradient,
                ),
                TemperaBlockOptions(delay = index * 0.06, span = 0.55, enterDX = -step * 2, enterDY = -step),
            )
        }
        ctx.add(
            TemperaShapes.drawRings(
                listOf(TemperaGeometry.Disc(holeX, holeY, unit * 0.05)), palette.ink, 2.0, 0.8,
            ),
            TemperaBlockOptions(delay = 0.22, span = 0.5),
        )
    }

    fun radialComb(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val hubX = width * 1.06
        val hubY = height * 1.1
        val reach = hypot(width, height) * 1.3
        addSignalField(ctx, palette.tone2)
        val rays = List(11) { index ->
            val angle = Math.PI + 0.16 + index * 0.062
            TemperaGeometry.HatchLine(
                hubX, hubY,
                hubX + cos(angle) * reach,
                hubY + sin(angle) * reach,
            )
        }
        ctx.add(
            TemperaShapes.drawLines(rays, palette.tone4, 2.6, 0.8),
            TemperaBlockOptions(delay = 0.06, span = 0.6),
        )
        val start = Math.PI + 0.44
        val end = Math.PI + 0.56
        ctx.add(
            TemperaShapes.drawPolygonFill(
                doubleArrayOf(
                    hubX, hubY,
                    hubX + cos(start) * reach, hubY + sin(start) * reach,
                    hubX + cos(end) * reach, hubY + sin(end) * reach,
                ),
                palette.tone4, 0.95, ctx.gradient,
            ),
            TemperaBlockOptions(delay = 0.14, span = 0.6),
        )
        if (!ctx.showDecor) return
        ctx.add(
            TemperaShapes.drawHatchFill(
                TemperaGeometry.rectPolygon(width * 0.06, height * 0.08, width * 0.2, height * 0.14),
                TemperaGeometry.buildHatchSpec(ctx.seed, 151), palette.tone4, 0.4,
            ),
            TemperaBlockOptions(delay = 0.24, span = 0.6, grow = true),
        )
    }

    fun bracketTarget(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val box = TemperaGeometry.rectPolygon(width * 0.28, height * 0.54, width * 0.44, height * 0.34)
        TemperaCutout.addCutField(ctx, palette.tone3, listOf(box))
        TemperaCutout.addHoleLip(ctx, box, 2.4, 0.85, 0.08)
        val arm = min(width, height) * 0.08
        val corners = listOf(
            doubleArrayOf(0.28, 0.54, 1.0, 1.0),
            doubleArrayOf(0.72, 0.54, -1.0, 1.0),
            doubleArrayOf(0.28, 0.88, 1.0, -1.0),
            doubleArrayOf(0.72, 0.88, -1.0, -1.0),
        )
        corners.forEachIndexed { index, corner ->
            val x = width * corner[0] + corner[2] * width * 0.03
            val y = height * corner[1] + corner[3] * height * 0.04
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
                TemperaBlockOptions(delay = 0.12 + index * 0.04, span = 0.5, enterDX = sx * width * 0.05),
            )
        }
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(width * 0.1, height * 0.44, width * 0.9, height * 0.44)),
                palette.tone4, 1.6, 0.6,
            ),
            TemperaBlockOptions(delay = 0.24, span = 0.5, enterDX = -width * 0.1),
        )
    }

    out[TemperaShotKind.SIGHT_MARK] = ::sightMark
    out[TemperaShotKind.DIAL_SCALE] = ::dialScale
    out[TemperaShotKind.CHEVRON_RUN] = ::chevronRun
    out[TemperaShotKind.TALLY_COLUMN] = ::tallyColumn
    out[TemperaShotKind.GRID_FOCUS] = ::gridFocus
    out[TemperaShotKind.AXIS_CAPS] = ::axisCaps
    out[TemperaShotKind.STROBE_SLATS] = ::strobeSlats
    out[TemperaShotKind.OFFSET_PLATE] = ::offsetPlate
    out[TemperaShotKind.RADIAL_COMB] = ::radialComb
    out[TemperaShotKind.BRACKET_TARGET] = ::bracketTarget
}

internal fun registerCorridorCompositions(out: MutableMap<TemperaShotKind, TemperaCompositionDrawer>) {

    fun channel(ctx: TemperaCompositionContext, offset: Double, width: Double): DoubleArray {
        val centre = TemperaCutout.acrossPoint(ctx, offset)
        return TemperaCutout.axisRect(centre[0], centre[1], TemperaCutout.flowSpan(ctx), width, TemperaCutout.channelAxis(ctx))
    }

    /** 沿通道全长画轨道，贴在洞沿外一根头发丝。 */
    fun addRails(ctx: TemperaCompositionContext, offset: Double, width: Double, alpha: Double = 0.55) {
        val angle = TemperaCutout.channelAxis(ctx)
        val half = TemperaCutout.flowSpan(ctx) / 2
        listOf(-1.0, 1.0).forEachIndexed { index, side ->
            val start = TemperaCutout.flowPoint(ctx, -half, offset + side * width)
            val end = TemperaCutout.flowPoint(ctx, half, offset + side * width)
            ctx.add(
                TemperaShapes.drawLines(
                    listOf(TemperaGeometry.HatchLine(start[0], start[1], end[0], end[1])),
                    ctx.palette.tone4, 1.4, alpha,
                ),
                TemperaBlockOptions(
                    delay = 0.18 + index * 0.03,
                    span = 0.5,
                    enterDX = cos(angle) * ctx.width * 0.08,
                    enterDY = sin(angle) * ctx.height * 0.08,
                ),
            )
        }
    }

    fun flowChannel(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val palette = ctx.palette
        val unit = min(width, ctx.height)
        val slot = channel(ctx, width * 0.26, unit * 0.3)
        TemperaCutout.addCutField(ctx, palette.tone3, listOf(slot))
        TemperaCutout.addHoleLip(ctx, slot, 2.6, 0.85, 0.08)
        addRails(ctx, width * 0.26, unit * 0.19)
    }

    fun twinChannel(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val palette = ctx.palette
        val unit = min(width, ctx.height)
        val slots = listOf(
            channel(ctx, -width * 0.34, unit * 0.16),
            channel(ctx, width * 0.34, unit * 0.16),
        )
        TemperaCutout.addCutField(ctx, palette.tone4, slots)
        slots.forEachIndexed { index, slot ->
            TemperaCutout.addHoleLip(ctx, slot, 2.4, 0.8, 0.1 + index * 0.04)
        }
    }

    fun reedRun(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val palette = ctx.palette
        val unit = min(width, ctx.height)
        val slots = ArrayList<DoubleArray>()
        listOf(-1.0, 1.0).forEach { side ->
            for (index in 0 until 4) {
                slots += channel(ctx, side * width * (0.22 + index * 0.08), unit * 0.035)
            }
        }
        TemperaCutout.addCutField(ctx, palette.tone2, slots, alpha = 0.9)
        addRails(ctx, 0.0, width * 0.17, 0.4)
    }

    fun taperChannel(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val palette = ctx.palette
        val unit = min(width, ctx.height)
        val half = TemperaCutout.flowSpan(ctx) / 2
        val wide = unit * 0.24
        val narrow = unit * 0.06
        val offset = width * 0.24
        val corners = listOf(
            TemperaCutout.flowPoint(ctx, -half, offset - wide),
            TemperaCutout.flowPoint(ctx, -half, offset + wide),
            TemperaCutout.flowPoint(ctx, half, offset + narrow),
            TemperaCutout.flowPoint(ctx, half, offset - narrow),
        )
        val slot = DoubleArray(corners.size * 2) { index ->
            val point = corners[index / 2]
            if (index % 2 == 0) point[0] else point[1]
        }
        TemperaCutout.addCutField(ctx, palette.tone3, listOf(slot))
        TemperaCutout.addHoleLip(ctx, slot, 2.6, 0.85, 0.08)
    }

    fun chainPorts(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val offset = width * 0.28
        val spacing = height * 0.26
        val ports = listOf(-1.5, -0.5, 0.5, 1.5).map { step ->
            TemperaCutout.flowPoint(ctx, step * spacing, offset)
        }
        TemperaCutout.addCutField(
            ctx, palette.tone4,
            ports.map { port -> TemperaGeometry.circlePolygon(port[0], port[1], unit * 0.11, 40) },
        )
        ctx.add(
            TemperaShapes.drawRings(
                ports.map { port -> TemperaGeometry.Disc(port[0], port[1], unit * 0.11) },
                palette.ink, 2.4, 0.85,
            ),
            TemperaBlockOptions(delay = 0.1, span = 0.55),
        )
        val head = TemperaCutout.flowPoint(ctx, -spacing * 2.4, offset)
        val tail = TemperaCutout.flowPoint(ctx, spacing * 2.4, offset)
        ctx.add(
            TemperaShapes.drawLines(
                listOf(TemperaGeometry.HatchLine(head[0], head[1], tail[0], tail[1])),
                palette.tone2, 1.6, 0.6,
            ),
            TemperaBlockOptions(delay = 0.18, span = 0.5),
        )
    }

    fun dashChannel(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val offset = width * 0.24
        val step = height * 0.32
        val angle = TemperaCutout.channelAxis(ctx)
        val slots = listOf(-1.5, -0.5, 0.5, 1.5).map { index ->
            val centre = TemperaCutout.flowPoint(ctx, index * step, offset)
            TemperaCutout.axisRect(centre[0], centre[1], step * 0.72, unit * 0.22, angle)
        }
        TemperaCutout.addCutField(ctx, palette.tone3, slots)
        slots.forEachIndexed { index, slot ->
            TemperaCutout.addHoleLip(ctx, slot, 2.2, 0.8, 0.08 + index * 0.03)
        }
    }

    fun windowRun(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val offset = width * 0.27
        // 间距要避开车窗加洞沿，否则整排读成一串格子。
        val step = height * 0.36
        val angle = TemperaCutout.channelAxis(ctx)
        val slots = listOf(-1.5, -0.5, 0.5, 1.5).map { index ->
            val centre = TemperaCutout.flowPoint(ctx, index * step, offset)
            val size = unit * 0.2
            TemperaGeometry.rotatePolygon(
                TemperaGeometry.roundedRectPolygon(
                    centre[0] - size, centre[1] - size * 0.62, size * 2, size * 1.24, size * 0.3,
                ),
                centre[0], centre[1], angle + Math.PI / 2,
            )
        }
        TemperaCutout.addCutField(ctx, palette.tone4, slots)
        slots.forEachIndexed { index, slot ->
            TemperaCutout.addHoleLip(ctx, slot, 2.4, 0.85, 0.08 + index * 0.03)
        }
    }

    fun bridgeSpan(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val slot = channel(ctx, 0.0, unit * 0.62)
        TemperaCutout.addCutField(ctx, palette.tone4, listOf(slot))
        TemperaCutout.addHoleLip(ctx, slot, 2.6, 0.8, 0.08)
        // 横带故意比字需要的更厚：它随通道倾斜，斜带自己两端会损失高度，字必须先有安全处。
        val band = TemperaCutout.axisRect(
            width / 2, height / 2, TemperaCutout.flowSpan(ctx), height * 0.46,
            TemperaCutout.channelAxis(ctx) + Math.PI / 2,
        )
        ctx.add(
            TemperaShapes.drawPolygonFill(band, palette.tone3, 0.95, ctx.gradient),
            TemperaBlockOptions(delay = 0.12, span = 0.6, enterDX = -width * 0.16),
        )
        ctx.add(
            TemperaShapes.drawPolygonOutline(band, palette.ink, 2.0, 0.7),
            TemperaBlockOptions(delay = 0.2, span = 0.5, enterDX = width * 0.1),
        )
    }

    fun braidChannel(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val angle = TemperaCutout.channelAxis(ctx)
        val pitch = height * 0.42
        val slots = ArrayList<DoubleArray>()
        listOf(-1.0, 1.0).forEach { side ->
            // 两侧错开半个间距就是全部机关：一条被扎住的时侯，另一条正好通畅。
            for (index in -1..1) {
                val centre = TemperaCutout.flowPoint(
                    ctx, index * pitch + side * pitch * 0.5, side * width * 0.32,
                )
                slots += TemperaCutout.axisRect(centre[0], centre[1], pitch * 0.78, unit * 0.16, angle)
            }
        }
        TemperaCutout.addCutField(ctx, palette.tone3, slots)
        slots.forEachIndexed { index, slot ->
            TemperaCutout.addHoleLip(ctx, slot, 2.2, 0.8, 0.08 + index * 0.025)
        }
    }

    fun portLadder(ctx: TemperaCompositionContext) {
        val width = ctx.width
        val height = ctx.height
        val palette = ctx.palette
        val unit = min(width, height)
        val offset = width * 0.3
        val slot = channel(ctx, offset, unit * 0.14)
        TemperaCutout.addCutField(ctx, palette.tone2, listOf(slot))
        TemperaCutout.addHoleLip(ctx, slot, 2.2, 0.8, 0.08)
        val rungs = List(9) { index ->
            val distance = (index - 4) * height * 0.13
            val long = index % 3 == 0
            val inner = TemperaCutout.flowPoint(ctx, distance, offset - unit * 0.09)
            val outer = TemperaCutout.flowPoint(ctx, distance, offset - unit * (if (long) 0.22 else 0.15))
            TemperaGeometry.HatchLine(inner[0], inner[1], outer[0], outer[1])
        }
        ctx.add(
            TemperaShapes.drawLines(rungs, palette.tone4, 2.0, 0.7),
            TemperaBlockOptions(delay = 0.14, span = 0.6),
        )
    }

    out[TemperaShotKind.FLOW_CHANNEL] = ::flowChannel
    out[TemperaShotKind.TWIN_CHANNEL] = ::twinChannel
    out[TemperaShotKind.REED_RUN] = ::reedRun
    out[TemperaShotKind.TAPER_CHANNEL] = ::taperChannel
    out[TemperaShotKind.CHAIN_PORTS] = ::chainPorts
    out[TemperaShotKind.DASH_CHANNEL] = ::dashChannel
    out[TemperaShotKind.WINDOW_RUN] = ::windowRun
    out[TemperaShotKind.BRIDGE_SPAN] = ::bridgeSpan
    out[TemperaShotKind.BRAID_CHANNEL] = ::braidChannel
    out[TemperaShotKind.PORT_LADDER] = ::portLadder
}
