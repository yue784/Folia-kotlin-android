package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// 移植自上游 sonnetBackgroundMgVariants.ts 与 sonnetFixedGeoVariants.ts：
// 种子驱动的背景 HUD 与固定几何 MG 素材。

/**
 * 背景 MG 的 HUD 构图，对应上游 `sonnetBackgroundMgVariants.ts`。
 * 所有变体画在相同边距内，换镜头时只需替换家具（十字、括号、标尺、圆弧、圆点）。
 */
internal object SonnetBackgroundMg {
    const val VARIANT_COUNT = 8

    fun resolveVariant(seed: Long): Int =
        SonnetMgSupport.resolveVariant(seed, 0x9e3779b9L, VARIANT_COUNT)

    fun build(
        variant: Int,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ): SonnetGraphics {
        val target = SonnetGraphics(seed)
        val context = BackgroundFrame(
            target = target,
            hw = width / 2,
            hh = height / 2,
            marginX = width * 0.05,
            marginY = height * 0.05,
            primary = primary,
            secondary = secondary,
            seed = seed,
        )
        // 未知变体回退到 classic-cross，对应上游 switch 的 default 分支。
        when (variant % VARIANT_COUNT) {
            1 -> drawCornerBrackets(context)
            2 -> drawMarqueeStrips(context)
            3 -> drawDiagonalCorners(context)
            4 -> drawDottedColumns(context)
            5 -> drawDoubleFrame(context)
            6 -> drawRulerFrame(context)
            7 -> drawArcGauge(context)
            else -> drawClassicCross(context)
        }
        return target
    }

    private data class BackgroundFrame(
        val target: SonnetGraphics,
        val hw: Double,
        val hh: Double,
        val marginX: Double,
        val marginY: Double,
        val primary: Color,
        val secondary: Color,
        val seed: Long,
    )

    // Small X marker used by several variants as a rivet/node accent.
    private fun drawCross(
        target: SonnetGraphics,
        x: Double,
        y: Double,
        size: Double,
        color: Color,
        alpha: Double = 0.5,
    ) {
        target.moveTo(x - size, y - size).lineTo(x + size, y + size).stroke(color, 1.0, alpha)
        target.moveTo(x + size, y - size).lineTo(x - size, y + size).stroke(color, 1.0, alpha)
    }

    // Variant 0: the original HUD — corner crosses, left cross column, bottom progress bar.
    private fun drawClassicCross(context: BackgroundFrame) {
        val target = context.target
        val hw = context.hw
        val hh = context.hh
        val marginX = context.marginX
        val marginY = context.marginY
        val primary = context.primary
        val secondary = context.secondary
        val size = 4.0
        drawCross(target, -hw + marginX, -hh + marginY, size, primary, 0.4)
        drawCross(target, hw - marginX, -hh + marginY, size, primary, 0.4)
        drawCross(target, -hw + marginX, hh - marginY, size, primary, 0.4)
        drawCross(target, hw - marginX, hh - marginY, size, primary, 0.4)

        for (i in 0 until 8) {
            drawCross(target, -hw + marginX, -hh + marginY + i * 20 + 30, 3.0, primary, 0.3)
        }

        val barY = hh - marginY - 10
        target.moveTo(-hw + marginX + 20, barY).lineTo(hw - marginX - 20, barY)
            .stroke(primary, 1.0, 0.3)
        drawCross(target, -hw + marginX + 10, barY, 3.0, primary, 0.5)
        drawCross(target, -hw + marginX + 30, barY, 3.0, primary, 0.5)
        drawCross(target, hw - marginX - 10, barY, 3.0, primary, 0.5)
        target.circle(0.0, barY, 2.0).fill(secondary, 0.8)
    }

    // Variant 1: drafting-style corner L brackets with tick rulers along the bottom.
    private fun drawCornerBrackets(context: BackgroundFrame) {
        val target = context.target
        val hw = context.hw
        val hh = context.hh
        val marginX = context.marginX
        val marginY = context.marginY
        val primary = context.primary
        val secondary = context.secondary
        val seed = context.seed
        val arm = min(hw, hh) * 0.08
        val inset = 6.0
        val corners = listOf(
            listOf(-hw + marginX, -hh + marginY, 1.0, 1.0),
            listOf(hw - marginX, -hh + marginY, -1.0, 1.0),
            listOf(-hw + marginX, hh - marginY, 1.0, -1.0),
            listOf(hw - marginX, hh - marginY, -1.0, -1.0),
        )
        corners.forEachIndexed { index, corner ->
            val (cx, cy, sx, sy) = corner
            target.moveTo(cx + sx * arm, cy)
                .lineTo(cx, cy)
                .lineTo(cx, cy + sy * arm)
                .stroke(primary, 2.0, 0.55)
            target.moveTo(cx + sx * (arm + inset), cy + sy * inset)
                .lineTo(cx + sx * inset, cy + sy * inset)
                .lineTo(cx + sx * inset, cy + sy * (arm + inset))
                .stroke(primary, 1.0, 0.25)
            if (index % 2 == 0) {
                target.rect(cx + sx * arm * 0.4 - 2, cy + sy * arm * 0.4 - 2, 4.0, 4.0)
                    .fill(secondary, 0.6)
            }
        }

        // Bottom tick ruler between the brackets.
        val rulerY = hh - marginY + inset
        target.moveTo(-hw + marginX + arm + 12, rulerY).lineTo(hw - marginX - arm - 12, rulerY)
            .stroke(primary, 1.0, 0.3)
        val ticks = 24
        val span = (hw - marginX - arm - 12) * 2
        for (i in 0..ticks) {
            val x = -hw + marginX + arm + 12 + (span * i) / ticks
            val long = i % 6 == 0
            target.moveTo(x, rulerY).lineTo(x, rulerY - (if (long) 8.0 else 4.0))
                .stroke(if (long) secondary else primary, 1.0, if (long) 0.55 else 0.3)
        }

        // Seed-staggered registration dots on the side edges.
        for (i in 0 until 5) {
            val y = -hh + marginY + arm + 14 + i * ((hh - marginY - arm - 14) * 2) / 5
            target.circle(-hw + marginX - 4, y, 1.5).fill(primary, 0.35)
            target.circle(hw - marginX + 4, y + (seed % 7L).toInt(), 1.5).fill(primary, 0.35)
        }
    }

    // Variant 2: top/bottom marquee strips with hanging ticks and end blocks.
    private fun drawMarqueeStrips(context: BackgroundFrame) {
        val target = context.target
        val hw = context.hw
        val hh = context.hh
        val marginX = context.marginX
        val marginY = context.marginY
        val primary = context.primary
        val secondary = context.secondary
        val left = -hw + marginX
        val right = hw - marginX
        for (direction in listOf(-1, 1)) {
            val stripY = hh - marginY
            val y = direction * stripY
            target.moveTo(left, y).lineTo(right, y).stroke(primary, 2.0, 0.45)
            target.moveTo(left, y + direction * 6).lineTo(right, y + direction * 6)
                .stroke(primary, 1.0, 0.2)
            // End cap blocks.
            target.rect(left, y - 3, 14.0, 6.0).fill(secondary, 0.55)
            target.rect(right - 14, y - 3, 14.0, 6.0).fill(secondary, 0.55)
            // Hanging ticks between the two rails.
            val ticks = 18
            for (i in 1 until ticks) {
                val x = left + ((right - left) * i) / ticks
                if (i % 3 == 0) {
                    target.moveTo(x, y).lineTo(x, y + direction * 6)
                        .stroke(primary, 1.0, 0.35)
                }
            }
        }
        drawCross(target, 0.0, -hh + marginY, 4.0, primary, 0.5)
        target.moveTo(-6.0, hh - marginY - 14).lineTo(0.0, hh - marginY - 8)
            .lineTo(6.0, hh - marginY - 14).stroke(secondary, 1.0, 0.6)
    }

    // Variant 3: outlined corner triangles with parallel diagonal slashes.
    private fun drawDiagonalCorners(context: BackgroundFrame) {
        val target = context.target
        val hw = context.hw
        val hh = context.hh
        val marginX = context.marginX
        val marginY = context.marginY
        val primary = context.primary
        val secondary = context.secondary
        val corner = min(hw, hh) * 0.12
        val corners = listOf(
            listOf(-hw + marginX, -hh + marginY, 1.0, 1.0),
            listOf(hw - marginX, -hh + marginY, -1.0, 1.0),
            listOf(-hw + marginX, hh - marginY, 1.0, -1.0),
            listOf(hw - marginX, hh - marginY, -1.0, -1.0),
        )
        corners.forEachIndexed { index, cornerPoint ->
            val (cx, cy, sx, sy) = cornerPoint
            target.moveTo(cx + sx * corner, cy)
                .lineTo(cx, cy)
                .lineTo(cx, cy + sy * corner)
                .lineTo(cx + sx * corner, cy)
                .stroke(primary, 1.5, 0.5)
            // Inner parallel slash pair.
            target.moveTo(cx + sx * corner * 0.55, cy).lineTo(cx, cy + sy * corner * 0.55)
                .stroke(if (index % 2 == 0) secondary else primary, 1.0, 0.4)
            target.moveTo(cx + sx * corner * 0.3, cy).lineTo(cx, cy + sy * corner * 0.3)
                .stroke(primary, 1.0, 0.25)
        }

        // Baseline with alternating diamond markers.
        val barY = hh - marginY - 12
        target.moveTo(-hw + marginX + corner + 10, barY).lineTo(hw - marginX - corner - 10, barY)
            .stroke(primary, 1.0, 0.3)
        for (i in 0 until 5) {
            val x = -hw + marginX + corner + 30 + i * 26
            val s = if (i == 2) 5.0 else 3.0
            target.moveTo(x, barY - s).lineTo(x + s, barY).lineTo(x, barY + s).lineTo(x - s, barY)
                .lineTo(x, barY - s)
                .stroke(if (i == 2) secondary else primary, 1.0, 0.55)
        }
    }

    // Variant 4: dotted side columns with a center crosshair and baseline.
    private fun drawDottedColumns(context: BackgroundFrame) {
        val target = context.target
        val hw = context.hw
        val hh = context.hh
        val marginX = context.marginX
        val marginY = context.marginY
        val primary = context.primary
        val secondary = context.secondary
        val rows = 14
        for (i in 0 until rows) {
            val y = -hh + marginY + 10 + i * ((hh - marginY - 10) * 2) / (rows - 1)
            val strong = i % 4 == 0
            target.circle(-hw + marginX, y, if (strong) 2.4 else 1.4)
                .fill(if (strong) secondary else primary, if (strong) 0.6 else 0.3)
            target.circle(hw - marginX, y, if (strong) 2.4 else 1.4)
                .fill(if (strong) secondary else primary, if (strong) 0.6 else 0.3)
        }
        // Center registration crosshair kept subtle so it sits behind text.
        target.moveTo(-18.0, 0.0).lineTo(18.0, 0.0).stroke(primary, 1.0, 0.22)
        target.moveTo(0.0, -18.0).lineTo(0.0, 18.0).stroke(primary, 1.0, 0.22)
        target.circle(0.0, 0.0, 6.0).stroke(primary, 1.0, 0.3)

        val barY = hh - marginY - 8
        target.moveTo(-hw + marginX + 16, barY).lineTo(hw - marginX - 16, barY)
            .stroke(primary, 1.0, 0.3)
        drawCross(target, -hw + marginX + 8, barY, 3.0, primary, 0.5)
        drawCross(target, hw - marginX - 8, barY, 3.0, primary, 0.5)
    }

    // Variant 5: inset double frame with center gaps and filled corner squares.
    private fun drawDoubleFrame(context: BackgroundFrame) {
        val target = context.target
        val hw = context.hw
        val hh = context.hh
        val marginX = context.marginX
        val marginY = context.marginY
        val primary = context.primary
        val secondary = context.secondary
        val left = -hw + marginX
        val right = hw - marginX
        val top = -hh + marginY
        val bottom = hh - marginY
        val gapX = (right - left) * 0.18
        val gapY = (bottom - top) * 0.22
        val cx = (left + right) / 2
        val cy = (top + bottom) / 2

        // Outer frame broken at the middle of each edge.
        target.moveTo(left, top).lineTo(cx - gapX / 2, top).stroke(primary, 2.0, 0.45)
        target.moveTo(cx + gapX / 2, top).lineTo(right, top).stroke(primary, 2.0, 0.45)
        target.moveTo(left, bottom).lineTo(cx - gapX / 2, bottom).stroke(primary, 2.0, 0.45)
        target.moveTo(cx + gapX / 2, bottom).lineTo(right, bottom).stroke(primary, 2.0, 0.45)
        target.moveTo(left, top).lineTo(left, cy - gapY / 2).stroke(primary, 2.0, 0.45)
        target.moveTo(left, cy + gapY / 2).lineTo(left, bottom).stroke(primary, 2.0, 0.45)
        target.moveTo(right, top).lineTo(right, cy - gapY / 2).stroke(primary, 2.0, 0.45)
        target.moveTo(right, cy + gapY / 2).lineTo(right, bottom).stroke(primary, 2.0, 0.45)

        // Inner echo frame (continuous, thinner).
        val inset = 7.0
        target.rect(left + inset, top + inset, right - left - inset * 2, bottom - top - inset * 2)
            .stroke(primary, 1.0, 0.18)

        // Filled corner squares + small notch ticks at the gaps.
        val corners = listOf(
            listOf(left, top),
            listOf(right, top),
            listOf(left, bottom),
            listOf(right, bottom),
        )
        corners.forEachIndexed { index, cornerPoint ->
            val (x, y) = cornerPoint
            target.rect(x - 3, y - 3, 6.0, 6.0)
                .fill(if (index % 2 == 0) secondary else primary, 0.6)
        }
        target.moveTo(cx - 5, top).lineTo(cx + 5, top).stroke(secondary, 3.0, 0.5)
        target.moveTo(cx - 5, bottom).lineTo(cx + 5, bottom).stroke(secondary, 3.0, 0.5)
    }

    // Variant 6: measurement ruler ticks along all four edges.
    private fun drawRulerFrame(context: BackgroundFrame) {
        val target = context.target
        val hw = context.hw
        val hh = context.hh
        val marginX = context.marginX
        val marginY = context.marginY
        val primary = context.primary
        val secondary = context.secondary
        val left = -hw + marginX
        val right = hw - marginX
        val top = -hh + marginY
        val bottom = hh - marginY
        val xTicks = 32
        val yTicks = 18
        for (i in 0..xTicks) {
            val x = left + ((right - left) * i) / xTicks
            val major = i % 8 == 0
            val mid = i % 4 == 0
            val len = if (major) 12.0 else if (mid) 7.0 else 4.0
            val color = if (major) secondary else primary
            target.moveTo(x, top).lineTo(x, top + len).stroke(color, 1.0, if (major) 0.55 else 0.32)
            target.moveTo(x, bottom).lineTo(x, bottom - len).stroke(color, 1.0, if (major) 0.55 else 0.32)
        }
        for (i in 0..yTicks) {
            val y = top + ((bottom - top) * i) / yTicks
            val major = i % 6 == 0
            val len = if (major) 12.0 else if (i % 3 == 0) 7.0 else 4.0
            val color = if (major) secondary else primary
            target.moveTo(left, y).lineTo(left + len, y).stroke(color, 1.0, if (major) 0.55 else 0.32)
            target.moveTo(right, y).lineTo(right - len, y).stroke(color, 1.0, if (major) 0.55 else 0.32)
        }
        // Quiet center ring to anchor the ruler system.
        target.circle(0.0, 0.0, 10.0).stroke(primary, 1.0, 0.25)
        target.circle(0.0, 0.0, 3.0).fill(secondary, 0.4)
    }

    // Variant 7: corner quarter arcs, edge nodes and a bottom arc gauge with needle.
    private fun drawArcGauge(context: BackgroundFrame) {
        val target = context.target
        val hw = context.hw
        val hh = context.hh
        val marginX = context.marginX
        val marginY = context.marginY
        val primary = context.primary
        val secondary = context.secondary
        val seed = context.seed
        val arcR = min(hw, hh) * 0.11
        val corners = listOf(
            listOf(-hw + marginX, -hh + marginY, 0.0, PI / 2),
            listOf(hw - marginX, -hh + marginY, PI / 2, PI),
            listOf(hw - marginX, hh - marginY, PI, PI * 1.5),
            listOf(-hw + marginX, hh - marginY, PI * 1.5, PI * 2),
        )
        corners.forEachIndexed { index, cornerPoint ->
            val (cx, cy, start, end) = cornerPoint
            arcFrom(target, cx, cy, arcR, start, end).stroke(primary, 2.0, 0.5)
            arcFrom(target, cx, cy, arcR * 0.72, start, end).stroke(primary, 1.0, 0.25)
            val mid = (start + end) / 2
            target.circle(cx + cos(mid) * arcR, cy + sin(mid) * arcR, 2.0)
                .fill(if (index % 2 == 0) secondary else primary, 0.6)
        }

        // Edge node dots halfway along each side.
        target.circle(0.0, -hh + marginY, 2.0).fill(primary, 0.45)
        target.circle(-hw + marginX, 0.0, 2.0).fill(primary, 0.45)
        target.circle(hw - marginX, 0.0, 2.0).fill(primary, 0.45)

        // Bottom semicircular gauge with a seed-fixed needle.
        val gaugeY = hh - marginY + arcR * 0.4
        val gaugeR = min(hw, hh) * 0.16
        arcFrom(target, 0.0, gaugeY, gaugeR, PI, PI * 2).stroke(primary, 1.5, 0.4)
        for (i in 0..8) {
            val angle = PI + (i / 8.0) * PI
            target.moveTo(cos(angle) * (gaugeR - 5), gaugeY + sin(angle) * (gaugeR - 5))
                .lineTo(cos(angle) * gaugeR, gaugeY + sin(angle) * gaugeR)
                .stroke(if (i % 4 == 0) secondary else primary, 1.0, 0.45)
        }
        val needle = PI + ((seed % 100L).toInt() / 100.0) * PI
        target.moveTo(0.0, gaugeY)
            .lineTo(cos(needle) * (gaugeR - 8), gaugeY + sin(needle) * (gaugeR - 8))
            .stroke(secondary, 2.0, 0.6)
        target.circle(0.0, gaugeY, 2.5).fill(primary, 0.7)
    }

    // An arc continues the current path, so each one first moves to its own start point; without it,
    // while the arc has not drawn in yet, its stroke re-strokes the previous fill's path: a ring
    // around the dot before it.
    private fun arcFrom(
        target: SonnetGraphics,
        cx: Double,
        cy: Double,
        r: Double,
        start: Double,
        end: Double,
    ): SonnetGraphics = target
        .moveTo(cx + cos(start) * r, cy + sin(start) * r)
        .arc(cx, cy, r, start, end)
}

/**
 * 固定几何构图，对应上游 `sonnetFixedGeoVariants.ts`。
 * 固定几何在镜头反向旋转，因此读作稳定印刷块（实心填充 + 空心轮廓 + 斜线阴影）。
 */
internal object SonnetFixedGeo {
    const val VARIANT_COUNT = 8

    fun resolveVariant(seed: Long): Int =
        SonnetMgSupport.resolveVariant(seed, 0x85ebca6bL, VARIANT_COUNT)

    fun build(
        variant: Int,
        radius: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ): List<SonnetGraphics> {
        val geo = SonnetGraphics(seed)
        val context = FixedGeoContext(
            geo = geo,
            parts = mutableListOf(geo),
            radius = radius,
            seed = seed,
            primary = primary,
            accent = if (seed % 2L == 0L) secondary else primary,
        )
        // 未知变体回退到 classic-blocks，对应上游 switch 的 default 分支。
        when (variant % VARIANT_COUNT) {
            1 -> drawTwinPillars(context)
            2 -> drawDiscRing(context)
            3 -> drawDiamondPair(context)
            4 -> drawStripeStack(context)
            5 -> drawCornerEls(context)
            6 -> drawTwinWedges(context)
            7 -> drawCrossRing(context)
            else -> drawClassicBlocks(context)
        }
        return context.parts
    }

    private data class FixedGeoContext(
        val geo: SonnetGraphics,
        val parts: MutableList<SonnetGraphics>,
        val radius: Double,
        val seed: Long,
        val primary: Color,
        val accent: Color,
    )

    // Diagonal hatch patch clipped by a static rect mask; the hatch strokes are
    // recorded on an AnimatedGraphics so they grow with the shared stagger schedule.
    private fun drawHatching(
        primary: Color,
        seed: Long,
        x: Double,
        y: Double,
        w: Double,
        h: Double,
        spacing: Double,
    ): SonnetGraphics {
        val hatch = SonnetGraphics(seed)
        var i = -w
        while (i < w + h) {
            hatch.moveTo(x + i, y).lineTo(x + i + h, y + h).stroke(primary, 1.0, 0.15)
            i += spacing
        }
        hatch.setClipRect(x, y, w, h)
        return hatch
    }

    private fun addHatch(
        context: FixedGeoContext,
        x: Double,
        y: Double,
        w: Double,
        h: Double,
        spacing: Double = 6.0,
    ) {
        context.parts.add(drawHatching(context.primary, context.seed, x, y, w, h, spacing))
    }

    // Variant 0: the original solid block + hollow frame + hatch patch trio.
    private fun drawClassicBlocks(context: FixedGeoContext) {
        val geo = context.geo
        val r = context.radius
        val primary = context.primary
        geo.rect(-r * 0.4, -r * 0.2, r * 0.6, r * 0.15).fill(primary, 0.7)
        geo.rect(-r * 0.1, r * 0.1, r * 0.5, r * 0.3).stroke(primary, 2.0, 0.6)
        addHatch(context, -r * 0.3, -r * 0.4, r * 0.4, r * 0.25)
    }

    // Variant 1: one solid pillar beside a taller hollow frame, hatch strip between.
    private fun drawTwinPillars(context: FixedGeoContext) {
        val geo = context.geo
        val r = context.radius
        val primary = context.primary
        val accent = context.accent
        geo.rect(-r * 0.34, -r * 0.28, r * 0.12, r * 0.56).fill(accent, 0.65)
        geo.rect(-r * 0.34 + r * 0.035, -r * 0.28 + r * 0.035, r * 0.05, r * 0.49)
            .fill(primary, 0.35)
        geo.rect(r * 0.06, -r * 0.34, r * 0.28, r * 0.68).stroke(primary, 2.0, 0.6)
        geo.rect(r * 0.06 + r * 0.04, -r * 0.34 + r * 0.04, r * 0.2, r * 0.6)
            .stroke(primary, 1.0, 0.3)
        addHatch(context, -r * 0.14, -r * 0.2, r * 0.12, r * 0.4, 5.0)
    }

    // Variant 2: solid disc paired with a concentric hollow ring and a hatch chord.
    private fun drawDiscRing(context: FixedGeoContext) {
        val geo = context.geo
        val r = context.radius
        val primary = context.primary
        val accent = context.accent
        geo.circle(-r * 0.2, r * 0.12, r * 0.15).fill(accent, 0.7)
        geo.circle(-r * 0.2, r * 0.12, r * 0.06).fill(primary, 0.5)
        geo.circle(r * 0.14, -r * 0.06, r * 0.3).stroke(primary, 2.0, 0.6)
        geo.circle(r * 0.14, -r * 0.06, r * 0.22).stroke(primary, 1.0, 0.3)
        addHatch(context, r * 0.02, -r * 0.14, r * 0.24, r * 0.16, 5.0)
    }

    // Variant 3: large hollow diamond with a small solid companion diamond.
    private fun drawDiamondPair(context: FixedGeoContext) {
        val geo = context.geo
        val r = context.radius
        val primary = context.primary
        val accent = context.accent
        val seed = context.seed
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val dr = r * 0.3
        val cx = -r * 0.08 * direction
        geo.moveTo(cx, -dr).lineTo(cx + dr, 0.0).lineTo(cx, dr).lineTo(cx - dr, 0.0).lineTo(cx, -dr)
            .stroke(primary, 2.0, 0.6)
        geo.moveTo(cx, -dr * 0.7).lineTo(cx + dr * 0.7, 0.0).lineTo(cx, dr * 0.7)
            .lineTo(cx - dr * 0.7, 0.0)
            .lineTo(cx, -dr * 0.7)
            .stroke(primary, 1.0, 0.3)
        val sr = r * 0.11
        val sx = r * 0.3 * direction
        val sy = -r * 0.2
        geo.moveTo(sx, sy - sr).lineTo(sx + sr, sy).lineTo(sx, sy + sr).lineTo(sx - sr, sy)
            .lineTo(sx, sy - sr)
            .fill(accent, 0.7)
        addHatch(context, sx - sr * 0.8, r * 0.16, sr * 1.6, sr * 1.2, 4.0)
    }

    // Variant 4: staggered horizontal stripe stack (solid / hollow / thin accent).
    private fun drawStripeStack(context: FixedGeoContext) {
        val geo = context.geo
        val r = context.radius
        val primary = context.primary
        val accent = context.accent
        val seed = context.seed
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        geo.rect(-r * 0.36 * direction - r * 0.2, -r * 0.26, r * 0.56, r * 0.09)
            .fill(accent, 0.7)
        geo.rect(-r * 0.28, -r * 0.06, r * 0.56, r * 0.16).stroke(primary, 2.0, 0.6)
        geo.rect(-r * 0.2 * direction, r * 0.2, r * 0.4, r * 0.045).fill(primary, 0.5)
        addHatch(context, r * 0.26 * direction, -r * 0.3, r * 0.12, r * 0.6, 5.0)
    }

    // Variant 5: two thick corner Ls on a diagonal plus a hollow center square.
    private fun drawCornerEls(context: FixedGeoContext) {
        val geo = context.geo
        val r = context.radius
        val primary = context.primary
        val accent = context.accent
        val seed = context.seed
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val arm = r * 0.24
        val thick = r * 0.07
        // Top-left / bottom-right L pair (mirrored when direction flips).
        val x1 = -r * 0.3 * direction
        val y1 = -r * 0.24
        geo.rect(x1 - (if (direction < 0) arm else 0.0), y1, arm, thick).fill(accent, 0.7)
        geo.rect(if (direction < 0) x1 - arm else x1, y1, thick, arm).fill(accent, 0.7)
        val x2 = r * 0.3 * direction
        val y2 = r * 0.24
        geo.rect(if (direction < 0) x2 else x2 - arm, y2 - thick, arm, thick).fill(primary, 0.55)
        geo.rect(if (direction < 0) x2 + arm - thick else x2 - thick, y2 - arm, thick, arm)
            .fill(primary, 0.55)
        geo.rect(-r * 0.13, -r * 0.13, r * 0.26, r * 0.26).stroke(primary, 2.0, 0.6)
        addHatch(context, -r * 0.09 * direction, r * 0.02, r * 0.16, r * 0.1, 4.0)
    }

    // Variant 6: solid upward wedge against a hollow downward wedge.
    private fun drawTwinWedges(context: FixedGeoContext) {
        val geo = context.geo
        val r = context.radius
        val primary = context.primary
        val accent = context.accent
        val seed = context.seed
        val direction = if (seed % 2L == 0L) 1.0 else -1.0
        val wx = -r * 0.14 * direction
        geo.moveTo(wx, -r * 0.3).lineTo(wx + r * 0.24, r * 0.02).lineTo(wx - r * 0.24, r * 0.02)
            .lineTo(wx, -r * 0.3)
            .fill(accent, 0.6)
        val hx = r * 0.16 * direction
        geo.moveTo(hx, r * 0.3).lineTo(hx + r * 0.24, -r * 0.02).lineTo(hx - r * 0.24, -r * 0.02)
            .lineTo(hx, r * 0.3)
            .stroke(primary, 2.0, 0.6)
        geo.moveTo(hx, r * 0.2).lineTo(hx + r * 0.15, 0.0).lineTo(hx - r * 0.15, 0.0).lineTo(hx, r * 0.2)
            .stroke(primary, 1.0, 0.3)
        addHatch(context, -r * 0.3 * direction - r * 0.05, r * 0.1, r * 0.2, r * 0.18, 5.0)
    }

    // Variant 7: solid plus mark centered inside a hollow ring with a hatch square.
    private fun drawCrossRing(context: FixedGeoContext) {
        val geo = context.geo
        val r = context.radius
        val primary = context.primary
        val accent = context.accent
        val seed = context.seed
        val cx = ((seed % 3L).toInt() - 1) * r * 0.08
        val arm = r * 0.17
        val thick = r * 0.075
        geo.rect(cx - arm, -thick / 2, arm * 2, thick).fill(accent, 0.7)
        geo.rect(cx - thick / 2, -arm, thick, arm * 2).fill(accent, 0.7)
        geo.circle(cx, 0.0, r * 0.3).stroke(primary, 2.0, 0.6)
        geo.circle(cx, 0.0, r * 0.36).stroke(primary, 1.0, 0.25)
        addHatch(context, cx + r * 0.18, r * 0.14, r * 0.16, r * 0.16, 4.0)
    }
}
