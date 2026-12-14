package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

// Port of sonnetThemedShotMg.ts (variants 24-35) and sonnetOpenFrameShotMg.ts (variants 36-47).
internal object SonnetShotMgThemed {
    const val VARIANT_START = 24
    const val VARIANT_END = 47

    fun build(
        variant: Int,
        radius: Double,
        width: Double,
        height: Double,
        seed: Long,
        primary: Color,
        secondary: Color,
    ): SonnetGraphics? {
        if (variant < VARIANT_START || variant > VARIANT_END) return null
        val target = SonnetGraphics(seed)
        when (variant) {
            24 -> drawThemedCamellia(target, radius, seed, primary, secondary)
            25 -> drawThemedTulipField(target, radius, seed, primary, secondary)
            26 -> drawThemedWildflower(target, radius, seed, primary, secondary)
            27 -> drawThemedFern(target, radius, seed, primary, secondary)
            28 -> drawThemedGinkgo(target, radius, seed, primary, secondary)
            29 -> drawThemedClimbingVine(target, radius, seed, primary, secondary)
            30 -> drawThemedGreenhouse(target, radius, width, height, seed, primary, secondary)
            31 -> drawThemedPagoda(target, radius, width, height, seed, primary, secondary)
            32 -> drawThemedCityFacade(target, radius, width, height, seed, primary, secondary)
            33 -> drawThemedTerraces(target, radius, width, height, seed, primary, secondary)
            34 -> drawThemedMountainLake(target, radius, width, height, seed, primary, secondary)
            35 -> drawThemedCoastalCliff(target, radius, width, height, seed, primary, secondary)
            36 -> drawOpenArcBrackets(target, width, height, radius, seed, primary, secondary)
            37 -> drawOpenDashedOrbits(target, radius, seed, primary, secondary)
            38 -> drawOpenFragments(target, radius, seed, primary, secondary)
            39 -> drawOpenHorizonBundles(target, width, height, seed, primary, secondary)
            40 -> drawOpenSemiWreath(target, radius, seed, primary, secondary)
            41 -> drawOpenSideRulers(target, width, height, seed, primary, secondary)
            42 -> drawOpenDiagonalStream(target, radius, seed, primary, secondary)
            43 -> drawOpenCornerPetalSpray(target, width, height, radius, seed, primary, secondary)
            44 -> drawOpenDottedWindows(target, width, height, radius, seed, primary, secondary)
            45 -> drawOpenRadar(target, radius, seed, primary, secondary)
            46 -> drawOpenBrushStrokes(target, width, height, radius, seed, primary, secondary)
            47 -> drawOpenStitchCorners(target, width, height, radius, seed, primary, secondary)
            else -> return null
        }
        return target
    }
}

private val SHOT_TAU = PI * 2

private fun rotateShotPoint(x: Double, y: Double, angle: Double): Pair<Double, Double> = Pair(
    x * cos(angle) - y * sin(angle),
    x * sin(angle) + y * cos(angle),
)

private fun drawThemedCamellia(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val turn = SonnetMgSupport.uMod(seed, 12) * PI / 72
    for (ring in 0 until 3) {
        val count = 7 + ring * 4
        for (index in 0 until count) {
            val angle = turn + (index.toDouble() / count) * PI * 2 + ring * 0.12
            drawPetal(
                target, 0.0, 0.0, radius * (0.28 + ring * 0.15), radius * (0.075 + ring * 0.018),
                angle, if (ring == 1) secondary else primary, 0.07 + ring * 0.045,
            )
        }
    }
    target.circle(0.0, 0.0, radius * 0.1).fill(secondary, 0.22)
    target.circle(0.0, 0.0, radius * 0.13).stroke(primary, 3.0, 0.68)
}

private fun drawThemedTulipField(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val direction = if (seed % 2L == 0L) 1.0 else -1.0
    for (index in 0 until 7) {
        val x = (-0.66 + index * 0.22) * radius
        val top = (-0.3 + SonnetMgSupport.uMod(seed + index * 5L, 5) * 0.085) * radius
        val bottom = radius * 0.68
        target.moveTo(x, bottom)
            .bezierCurveTo(x + radius * 0.04 * direction, radius * 0.28, x - radius * 0.05 * direction, top + radius * 0.12, x, top)
            .stroke(if (index % 2 != 0) secondary else primary, 2.0, 0.5)
        drawLeaf(target, x, radius * 0.24, radius * 0.26, radius * 0.055, if (index % 2 != 0) -2.7 else -0.45, primary, 0.1)
        val bloomColor = if (index % 3 == 0) secondary else primary
        target.moveTo(x, top + radius * 0.14)
            .quadraticCurveTo(x - radius * 0.18, top - radius * 0.04, x - radius * 0.11, top - radius * 0.2)
            .lineTo(x, top - radius * 0.1)
            .lineTo(x + radius * 0.11, top - radius * 0.2)
            .quadraticCurveTo(x + radius * 0.18, top - radius * 0.04, x, top + radius * 0.14)
            .fill(bloomColor, 0.12 + (index % 3) * 0.045)
        target.moveTo(x, top + radius * 0.14)
            .quadraticCurveTo(x - radius * 0.18, top - radius * 0.04, x - radius * 0.11, top - radius * 0.2)
            .lineTo(x, top - radius * 0.1)
            .lineTo(x + radius * 0.11, top - radius * 0.2)
            .quadraticCurveTo(x + radius * 0.18, top - radius * 0.04, x, top + radius * 0.14)
            .stroke(bloomColor, 2.0, 0.65)
    }
}

private fun drawThemedWildflower(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    for (stem in 0 until 9) {
        val x = (-0.72 + stem * 0.18) * radius
        val lean = (SonnetMgSupport.uMod(seed + stem * 7L, 9) - 4) * radius * 0.018
        val flowerY = (-0.45 + SonnetMgSupport.uMod(seed + stem * 3L, 6) * 0.08) * radius
        target.moveTo(x, radius * 0.72).quadraticCurveTo(x - lean, radius * 0.12, x + lean, flowerY)
            .stroke(if (stem % 2 != 0) secondary else primary, 1.5, 0.42)
        for (petal in 0 until 5) {
            val angle = (petal.toDouble() / 5) * PI * 2 - PI / 2
            drawPetal(target, x + lean, flowerY, radius * 0.105, radius * 0.032, angle, if (stem % 3 != 0) primary else secondary, 0.1)
        }
        target.circle(x + lean, flowerY, radius * 0.025).fill(secondary, 0.48)
    }
}

private fun drawThemedFern(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val tilt = (if (seed % 2L != 0L) 1.0 else -1.0) * 0.18
    target.moveTo(-radius * 0.12, radius * 0.72)
        .bezierCurveTo(-radius * 0.04, radius * 0.2, radius * 0.12, -radius * 0.24, radius * 0.02, -radius * 0.72)
        .stroke(primary, 3.0, 0.62)
    for (index in 0 until 13) {
        val ratio = index / 13.0
        val x = -radius * 0.12 + radius * 0.14 * ratio
        val y = radius * (0.63 - ratio * 1.23)
        val length = radius * (0.3 - abs(ratio - 0.5) * 0.18)
        drawLeaf(target, x, y, length, length * 0.22, PI + tilt - ratio * 0.25, if (index % 3 != 0) primary else secondary, 0.09 + ratio * 0.05)
        drawLeaf(target, x, y, length, length * 0.22, -tilt + ratio * 0.25, if (index % 3 != 0) secondary else primary, 0.07 + ratio * 0.04)
    }
}

private fun drawThemedGinkgo(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val direction = if (seed % 2L == 0L) 1.0 else -1.0
    target.moveTo(-radius * 0.72 * direction, radius * 0.55)
        .bezierCurveTo(-radius * 0.25 * direction, radius * 0.16, radius * 0.08 * direction, -radius * 0.12, radius * 0.65 * direction, -radius * 0.5)
        .stroke(primary, 5.0, 0.38)
    for (index in 0 until 8) {
        val ratio = index / 7.0
        val x = (-0.58 + ratio * 1.12) * radius * direction
        val y = (0.4 - ratio * 0.78 + sin(index * 1.8) * 0.08) * radius
        val angle = -1.1 + (index % 3) * 0.7
        val size = radius * (0.13 + (index % 4) * 0.018)
        target.moveTo(x, y).lineTo(x + cos(angle) * size * 0.7, y + sin(angle) * size * 0.7)
            .stroke(secondary, 1.5, 0.42)
        val cx = x + cos(angle) * size
        val cy = y + sin(angle) * size
        target.moveTo(cx, cy)
            .arc(cx, cy, size, angle + PI * 0.1, angle + PI * 0.9)
            .lineTo(cx, cy).fill(if (index % 2 != 0) primary else secondary, 0.09 + (index % 3) * 0.04)
        target.moveTo(cx, cy)
            .arc(cx, cy, size, angle + PI * 0.1, angle + PI * 0.9)
            .lineTo(cx, cy).stroke(primary, 1.5, 0.58)
    }
}

private fun drawThemedClimbingVine(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val mirror = if (seed % 2L == 0L) 1.0 else -1.0
    for (vine in 0 until 3) {
        val offset = (vine - 1) * radius * 0.3
        target.moveTo(offset, radius * 0.76)
            .bezierCurveTo(offset + radius * 0.5 * mirror, radius * 0.38, offset - radius * 0.48 * mirror, -radius * 0.1, offset + radius * 0.22 * mirror, -radius * 0.76)
            .stroke(if (vine == 1) secondary else primary, if (vine == 1) 3.0 else 1.5, 0.46)
        for (leaf in 0 until 5) {
            val ratio = (leaf + 1) / 6.0
            val x = offset + sin(ratio * PI * 4 + vine) * radius * 0.16
            val y = radius * (0.7 - ratio * 1.36)
            drawLeaf(
                target, x, y, radius * 0.2, radius * 0.055,
                if (leaf % 2 != 0) -0.25 else PI + 0.25,
                if (leaf % 2 != 0) secondary else primary, 0.08 + vine * 0.035,
            )
        }
    }
}

private fun drawThemedGreenhouse(
    target: SonnetGraphics,
    radius: Double,
    width: Double,
    height: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val direction = if (seed % 2L == 0L) 1.0 else -1.0
    val bleed = SonnetMgSupport.bleed(width, height, radius)
    val shell = listOf(
        (-radius * 0.7) to (radius * 0.58), (-radius * 0.7) to (-radius * 0.12),
        0.0 to (-radius * 0.62), (radius * 0.7) to (-radius * 0.12), (radius * 0.7) to (radius * 0.58),
    )
    fillPolygon(target, shell, primary, 0.055)
    strokePolygon(target, shell, primary, 0.68, 3.0)
    target.moveTo(0.0, -radius * 0.62).lineTo(0.0, radius * 0.58).stroke(secondary, 2.0, 0.5)
    for (pane in -3..3) {
        val x = pane * radius * 0.18
        target.moveTo(x, radius * 0.58).lineTo(x * 0.38, -radius * (0.58 - abs(pane) * 0.04))
            .stroke(if (pane % 2 != 0) secondary else primary, 1.0, 0.32)
    }
    val doorX = radius * 0.2 * direction
    target.rect(doorX - radius * 0.13, radius * 0.08, radius * 0.26, radius * 0.5)
        .fill(secondary, 0.1)
    target.rect(doorX - radius * 0.13, radius * 0.08, radius * 0.26, radius * 0.5)
        .stroke(secondary, 2.0, 0.62)
    target.moveTo(-bleed.x, radius * 0.58).lineTo(-radius * 0.7, radius * 0.58)
        .stroke(primary, 1.0, 0.3)
    target.moveTo(radius * 0.7, radius * 0.58).lineTo(bleed.x, radius * 0.58)
        .stroke(primary, 1.0, 0.3)
}

private fun drawThemedPagoda(
    target: SonnetGraphics,
    radius: Double,
    width: Double,
    height: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val lean = if (seed % 2L == 0L) 1.0 else -1.0
    val bleed = SonnetMgSupport.bleed(width, height, radius)
    for (floor in 0 until 4) {
        val y = radius * (0.47 - floor * 0.27)
        val halfWidth = radius * (0.5 - floor * 0.075)
        val roof = listOf(
            (-halfWidth * 1.18) to y, (-halfWidth) to (y - radius * 0.11),
            0.0 to (y - radius * 0.19), halfWidth to (y - radius * 0.11), (halfWidth * 1.18) to y,
        )
        val color = if (floor % 2 != 0) secondary else primary
        fillPolygon(target, roof, color, 0.07 + floor * 0.025)
        strokePolygon(target, roof, color, 0.58, 2.0)
        target.rect(-halfWidth * 0.68, y, halfWidth * 1.36, radius * 0.17)
            .fill(primary, 0.035 + floor * 0.018)
        target.rect(-halfWidth * 0.68, y, halfWidth * 1.36, radius * 0.17)
            .stroke(primary, 1.0, 0.36)
    }
    target.moveTo(0.0, -radius * 0.62).lineTo(radius * 0.035 * lean, -radius * 0.78)
        .stroke(secondary, 3.0, 0.65)
    target.moveTo(-bleed.x, radius * 0.64).lineTo(-radius * 0.52, radius * 0.64)
        .stroke(secondary, 1.0, 0.22)
    target.moveTo(radius * 0.52, radius * 0.64).lineTo(bleed.x, radius * 0.64)
        .stroke(secondary, 1.0, 0.22)
}

private fun drawThemedCityFacade(
    target: SonnetGraphics,
    radius: Double,
    width: Double,
    height: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val bleed = SonnetMgSupport.bleed(width, height, radius)
    val heights = doubleArrayOf(0.52, 0.88, 0.66, 1.08, 0.74, 0.94, 0.58)
    val buildingWidth = radius * 0.205
    heights.forEachIndexed { index, heightRatio ->
        val x = radius * (-0.73 + index * 0.24)
        val height = radius * heightRatio
        val color = if (index % 3 == 1) secondary else primary
        target.rect(x, radius * 0.62 - height, buildingWidth, height)
            .fill(color, 0.045 + (index % 3) * 0.035)
        target.rect(x, radius * 0.62 - height, buildingWidth, height)
            .stroke(color, if (index == 3) 3.0 else 1.5, 0.5)
        for (row in 0 until floor(heightRatio * 6).toInt()) {
            for (column in 0 until 2) {
                if (SonnetMgSupport.uMod(seed + row + column + index, 3) == 0) {
                    target.rect(
                        x + radius * (0.035 + column * 0.085),
                        radius * 0.53 - height + row * radius * 0.13,
                        radius * 0.045,
                        radius * 0.055,
                    ).fill(if (column != 0) secondary else primary, 0.2)
                }
            }
        }
    }
    target.moveTo(-bleed.x, radius * 0.63).lineTo(bleed.x, radius * 0.63)
        .stroke(primary, 4.0, 0.48)
}

private fun drawThemedTerraces(
    target: SonnetGraphics,
    radius: Double,
    width: Double,
    height: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val direction = if (seed % 2L == 0L) 1.0 else -1.0
    val bleed = SonnetMgSupport.bleed(width, height, radius)
    for (band in 0 until 7) {
        val y = radius * (-0.5 + band * 0.16)
        val amplitude = radius * (0.09 + band * 0.012)
        val color = if (band % 2 != 0) secondary else primary
        target.moveTo(-bleed.x, y)
            .bezierCurveTo(-radius * 0.35, y + amplitude * direction, radius * 0.08, y - amplitude * direction, bleed.x, y + amplitude * 0.35)
            .lineTo(bleed.x, y + radius * 0.12)
            .bezierCurveTo(radius * 0.12, y + radius * 0.04, -radius * 0.3, y + radius * 0.2, -bleed.x, y + radius * 0.12)
            .fill(color, 0.025 + band * 0.018)
        target.moveTo(-bleed.x, y)
            .bezierCurveTo(-radius * 0.35, y + amplitude * direction, radius * 0.08, y - amplitude * direction, bleed.x, y + amplitude * 0.35)
            .stroke(color, if (band % 3 == 0) 2.5 else 1.0, 0.34 + band * 0.04)
    }
}

private fun drawThemedMountainLake(
    target: SonnetGraphics,
    radius: Double,
    width: Double,
    height: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val bleed = SonnetMgSupport.bleed(width, height, radius)
    val shift = ((SonnetMgSupport.uMod(seed, 7) - 3) / 3.0) * radius * 0.04
    val back = listOf(
        (-bleed.x) to (radius * 0.1), (-radius * 0.42) to (-radius * 0.46),
        (-radius * 0.14) to (-radius * 0.16), (radius * 0.22) to (-radius * 0.62),
        bleed.x to (radius * 0.1),
    )
    val front = listOf(
        (-bleed.x) to (radius * 0.22), (-radius * 0.28 + shift) to (-radius * 0.2),
        (radius * 0.06) to (radius * 0.05), (radius * 0.48 + shift) to (-radius * 0.28),
        bleed.x to (radius * 0.22),
    )
    fillPolygon(target, back, secondary, 0.07)
    strokePolygon(target, back, secondary, 0.46, 1.5)
    fillPolygon(target, front, primary, 0.12)
    strokePolygon(target, front, primary, 0.66, 2.5)
    for (line in 0 until 7) {
        val y = radius * (0.28 + line * 0.07)
        val inset = radius * (0.08 + (line % 3) * 0.08)
        target.moveTo(-bleed.x + inset, y).lineTo(bleed.x - inset, y)
            .stroke(if (line % 2 != 0) secondary else primary, 1.0, 0.2 + line * 0.035)
    }
    target.circle(-radius * 0.48, -radius * 0.48, radius * 0.1).fill(secondary, 0.14)
    target.circle(-radius * 0.48, -radius * 0.48, radius * 0.13).stroke(secondary, 2.0, 0.5)
}

private fun drawThemedCoastalCliff(
    target: SonnetGraphics,
    radius: Double,
    width: Double,
    height: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val direction = if (seed % 2L == 0L) 1.0 else -1.0
    val bleed = SonnetMgSupport.bleed(width, height, radius)
    val cliff = listOf(
        (-bleed.x * direction) to bleed.y, (-radius * 0.78 * direction) to (-radius * 0.1),
        (-radius * 0.5 * direction) to (-radius * 0.34), (-radius * 0.18 * direction) to (radius * 0.08),
        (radius * 0.08 * direction) to (radius * 0.58),
    )
    fillPolygon(target, cliff, primary, 0.11)
    strokePolygon(target, cliff, primary, 0.62, 2.5)
    val towerX = -radius * 0.5 * direction
    target.rect(towerX - radius * 0.09, -radius * 0.42, radius * 0.18, radius * 0.45)
        .fill(secondary, 0.12)
    target.rect(towerX - radius * 0.09, -radius * 0.42, radius * 0.18, radius * 0.45)
        .stroke(secondary, 2.0, 0.7)
    target.moveTo(towerX - radius * 0.14, -radius * 0.42).lineTo(towerX, -radius * 0.56).lineTo(towerX + radius * 0.14, -radius * 0.42)
        .fill(secondary, 0.2)
    target.moveTo(towerX - radius * 0.14, -radius * 0.42).lineTo(towerX, -radius * 0.56).lineTo(towerX + radius * 0.14, -radius * 0.42)
        .lineTo(towerX - radius * 0.14, -radius * 0.42)
        .stroke(secondary, 2.0, 0.72)
    for (wave in 0 until 6) {
        val y = radius * (0.14 + wave * 0.1)
        target.moveTo(-radius * 0.05 * direction, y)
            .quadraticCurveTo(radius * 0.35 * direction, y - radius * 0.08, bleed.x * direction, y)
            .stroke(if (wave % 2 != 0) secondary else primary, if (wave % 3 == 0) 2.0 else 1.0, 0.26 + wave * 0.045)
    }
}

private fun drawOpenArcBrackets(
    target: SonnetGraphics,
    width: Double,
    height: Double,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val bx = width * 0.34
    val by = height * 0.34
    val arcR = radius * 0.17
    val corners = listOf(
        doubleArrayOf(-bx, -by, PI, PI * 1.5),
        doubleArrayOf(bx, -by, -PI / 2, 0.0),
        doubleArrayOf(bx, by, 0.0, PI / 2),
        doubleArrayOf(-bx, by, PI / 2, PI),
    )
    corners.forEachIndexed { index, corner ->
        target.arc(corner[0], corner[1], arcR, corner[2], corner[3])
            .stroke(if (index % 2 != 0) secondary else primary, 3.0, 0.6)
        target.arc(corner[0], corner[1], arcR * 0.72, corner[2], corner[3])
            .stroke(primary, 1.0, 0.3)
        target.moveTo(corner[0] - 5, corner[1]).lineTo(corner[0] + 5, corner[1])
            .stroke(primary, 1.0, 0.5)
        target.moveTo(corner[0], corner[1] - 5).lineTo(corner[0], corner[1] + 5)
            .stroke(primary, 1.0, 0.5)
    }
    val dotAngle = SonnetMgSupport.uMod(seed, 8) * SHOT_TAU / 8
    target.circle(cos(dotAngle) * radius * 0.5, sin(dotAngle) * radius * 0.5, radius * 0.02)
        .fill(secondary, 0.7)
}

private fun drawOpenDashedOrbits(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    for (ring in 0 until 3) {
        val ringRadius = radius * (0.32 + ring * 0.18)
        val dashes = 12 + ring * 4
        val offset = seed * 0.13 + ring * 0.7
        val span = (SHOT_TAU / dashes) * 0.55
        for (dash in 0 until dashes) {
            val start = offset + (dash.toDouble() / dashes) * SHOT_TAU
            target.arc(0.0, 0.0, ringRadius, start, start + span)
                .stroke(if (ring == 1) secondary else primary, if (ring == 1) 1.0 else 2.0, 0.28 + ring * 0.06)
        }
    }
    val markerAngle = seed * 0.31
    target.circle(cos(markerAngle) * radius * 0.68, sin(markerAngle) * radius * 0.68, radius * 0.022)
        .fill(primary, 0.75)
    target.circle(cos(markerAngle + PI) * radius * 0.5, sin(markerAngle + PI) * radius * 0.5, radius * 0.016)
        .fill(secondary, 0.6)
    target.circle(0.0, 0.0, radius * 0.05).stroke(primary, 1.5, 0.5)
}

private fun drawOpenFragments(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    for (index in 0 until 5) {
        val angle = (index.toDouble() / 5) * SHOT_TAU + seed * 0.05
        val distance = radius * (0.42 + SonnetMgSupport.uMod(seed + index * 7L, 30) / 100.0)
        val cx = cos(angle) * distance
        val cy = sin(angle) * distance * 0.8
        val size = radius * (0.07 + SonnetMgSupport.uMod(seed + index * 13L, 20) / 200.0)
        val rotation = seed * 0.11 + index * 0.9
        val points = listOf(
            rotateShotPoint(-size, -size, rotation),
            rotateShotPoint(size, -size, rotation),
            rotateShotPoint(size, size, rotation),
            rotateShotPoint(-size, size, rotation),
        )
        target.moveTo(cx + points[0].first, cy + points[0].second)
        for (point in 1 until points.size) {
            target.lineTo(cx + points[point].first, cy + points[point].second)
        }
        target.stroke(if (index % 2 != 0) secondary else primary, 2.0, 0.5)
        if (index == SonnetMgSupport.uMod(seed, 5)) {
            target.circle(cx, cy, size * 0.28).fill(primary, 0.35)
        }
    }
}

private fun drawOpenHorizonBundles(
    target: SonnetGraphics,
    width: Double,
    height: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val bundles = listOf(
        (-height * 0.28) to 1.0,
        (height * 0.3) to -1.0,
    )
    bundles.forEachIndexed { bundleIndex, bundle ->
        val baseY = bundle.first
        val drift = bundle.second
        for (line in 0 until 3) {
            val y = baseY + line * 10 * drift
            val breakAt = width * ((SonnetMgSupport.uMod(seed + line * 17L + bundleIndex * 31L, 40) + 30) / 100.0 - 0.5)
            val gapHalf = width * 0.045
            target.moveTo(-width * 0.4, y).lineTo(breakAt - gapHalf, y)
                .stroke(if (line == 1) secondary else primary, if (line == 1) 2.0 else 1.0, 0.42 - line * 0.08)
            target.moveTo(breakAt + gapHalf, y).lineTo(width * 0.4, y)
                .stroke(if (line == 1) secondary else primary, if (line == 1) 2.0 else 1.0, 0.42 - line * 0.08)
        }
        target.moveTo(-width * 0.42, baseY)
            .lineTo(-width * 0.42 + 6, baseY)
            .stroke(primary, 1.0, 0.4)
    }
    target.rect(width * 0.36, -height * 0.28 - 3, width * 0.04, 6.0).fill(secondary, 0.5)
}

private fun drawOpenSemiWreath(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val opening = SonnetMgSupport.uMod(seed, 4) * (PI / 2) + PI / 8
    val span = SHOT_TAU * 0.75
    val outer = radius * 0.58
    val inner = radius * 0.5
    target.arc(0.0, 0.0, outer, opening, opening + span)
        .stroke(primary, 2.5, 0.55)
    target.arc(0.0, 0.0, inner, opening, opening + span)
        .stroke(secondary, 1.0, 0.3)
    val ticks = 18
    for (index in 0 until ticks) {
        val angle = opening + (index.toDouble() / ticks) * span
        target.moveTo(cos(angle) * outer, sin(angle) * outer)
            .lineTo(cos(angle) * (outer + radius * 0.05), sin(angle) * (outer + radius * 0.05))
            .stroke(primary, 1.0, 0.4)
        if (index % 6 == 0) {
            target.circle(cos(angle) * inner, sin(angle) * inner, radius * 0.016)
                .fill(secondary, 0.6)
        }
    }
}

private fun drawOpenSideRulers(
    target: SonnetGraphics,
    width: Double,
    height: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    for (side in listOf(-1.0, 1.0)) {
        val x = side * width * 0.36
        target.moveTo(x, -height * 0.3).lineTo(x, height * 0.3)
            .stroke(primary, 1.0, 0.35)
        for (tick in 0 until 12) {
            val y = -height * 0.3 + (tick.toDouble() / 11) * height * 0.6
            val length = if (tick % 4 == 0) 18.0 else 9.0
            target.moveTo(x, y).lineTo(x - side * length, y)
                .stroke(if (tick % 4 == 0) secondary else primary, 1.0, 0.45)
        }
        val accentY = -height * 0.3 +
            (SonnetMgSupport.uMod(seed + (if (side > 0) 5L else 0L), 11) / 11.0) * height * 0.6
        target.rect(if (side > 0) x else x - 4, accentY - 4, 4.0, 8.0).fill(secondary, 0.6)
    }
}

private fun drawOpenDiagonalStream(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val angle = PI / 4 + SonnetMgSupport.uMod(seed, 3) * (PI / 12)
    val dirX = cos(angle)
    val dirY = sin(angle)
    val normalX = -dirY
    val normalY = dirX
    for (line in 0 until 7) {
        val offset = (line - 3) * radius * 0.16
        val length = radius * (0.55 + SonnetMgSupport.uMod(seed + line * 29L, 40) / 100.0)
        val cx = normalX * offset
        val cy = normalY * offset
        target.moveTo(cx - dirX * length, cy - dirY * length)
            .lineTo(cx + dirX * length * 0.6, cy + dirY * length * 0.6)
            .stroke(if (line == 3) secondary else primary, if (line == 3) 2.0 else 1.0, 0.22 + line * 0.03)
    }
    val offsets = listOf(-radius * 0.16, radius * 0.16)
    offsets.forEachIndexed { index, offset ->
        val cx = normalX * offset + dirX * radius * 0.1
        val cy = normalY * offset + dirY * radius * 0.1
        val size = radius * 0.07
        val points = listOf(
            rotateShotPoint(0.0, -size, angle),
            rotateShotPoint(size, 0.0, angle),
            rotateShotPoint(0.0, size, angle),
            rotateShotPoint(-size, 0.0, angle),
        )
        target.moveTo(cx + points[0].first, cy + points[0].second)
        for (point in 1 until points.size) {
            target.lineTo(cx + points[point].first, cy + points[point].second)
        }
        target.stroke(primary, 1.5, 0.55)
        if (index == 0) target.circle(cx, cy, size * 0.22).fill(secondary, 0.55)
    }
}

private fun drawOpenCornerPetalSpray(
    target: SonnetGraphics,
    width: Double,
    height: Double,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val sign = if (seed % 2L == 0L) 1.0 else -1.0
    val corners = listOf(
        Triple(-sign * width * 0.28, -height * 0.26, atan2(1.0, sign)),
        Triple(sign * width * 0.28, height * 0.26, atan2(-1.0, -sign)),
    )
    corners.forEachIndexed { cornerIndex, corner ->
        val baseX = corner.first
        val baseY = corner.second
        val baseAngle = corner.third
        for (petal in 0 until 5) {
            val spread = (petal - 2) * 0.3
            val angle = baseAngle + spread
            val length = radius * (0.3 - abs(petal - 2) * 0.045)
            val endX = baseX + cos(angle) * length
            val endY = baseY + sin(angle) * length
            val ctrlX = baseX + cos(angle + 0.35) * length * 0.55
            val ctrlY = baseY + sin(angle + 0.35) * length * 0.55
            target.moveTo(baseX, baseY)
                .quadraticCurveTo(ctrlX, ctrlY, endX, endY)
                .stroke(if (petal == 2) secondary else primary, if (petal == 2) 2.0 else 1.0, 0.4)
        }
        if (cornerIndex == 0) {
            target.circle(baseX, baseY, radius * 0.02).fill(primary, 0.6)
        }
    }
}

private fun drawOpenDottedWindows(
    target: SonnetGraphics,
    width: Double,
    height: Double,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val columns = 7
    val rows = 5
    for (row in 0 until rows) {
        for (column in 0 until columns) {
            if (SonnetMgSupport.uMod(seed + row * columns + column, 5) == 0) continue
            val x = (column - (columns - 1) / 2.0) * width * 0.11
            val y = (row - (rows - 1) / 2.0) * height * 0.14
            target.circle(x, y, 1.5).fill(primary, 0.35)
        }
    }
    val arm = radius * 0.1
    for (window in 0 until 3) {
        val cellX = (SonnetMgSupport.uMod(seed + window * 2L, columns) - (columns - 1) / 2.0) * width * 0.11
        val cellY = (SonnetMgSupport.uMod(seed + window * 3L + 1L, rows) - (rows - 1) / 2.0) * height * 0.14
        val flipX = if ((seed + window) % 2L == 0L) 1.0 else -1.0
        val flipY = if ((seed + window * 2L) % 2L == 0L) 1.0 else -1.0
        target.moveTo(cellX + flipX * arm, cellY)
            .lineTo(cellX, cellY)
            .lineTo(cellX, cellY + flipY * arm)
            .stroke(secondary, 2.0, 0.6)
    }
}

private fun drawOpenRadar(
    target: SonnetGraphics,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val span = SHOT_TAU * 0.56
    for (ring in 0 until 3) {
        val ringRadius = radius * (0.3 + ring * 0.18)
        val start = seed * 0.1 + ring * 0.9
        target.arc(0.0, 0.0, ringRadius, start, start + span)
            .stroke(if (ring == 1) secondary else primary, if (ring == 1) 2.0 else 1.0, 0.35 + ring * 0.06)
    }
    val sweep = seed * 0.07
    target.moveTo(0.0, 0.0)
        .lineTo(cos(sweep) * radius * 0.66, sin(sweep) * radius * 0.66)
        .stroke(primary, 1.5, 0.5)
    val lockAngle = sweep + 0.8
    val lockX = cos(lockAngle) * radius * 0.48
    val lockY = sin(lockAngle) * radius * 0.48
    val tick = radius * 0.04
    target.moveTo(lockX - tick * 2, lockY - tick).lineTo(lockX - tick * 2, lockY - tick * 2).lineTo(lockX - tick, lockY - tick * 2)
        .stroke(secondary, 1.5, 0.7)
    target.moveTo(lockX + tick * 2, lockY + tick).lineTo(lockX + tick * 2, lockY + tick * 2).lineTo(lockX + tick, lockY + tick * 2)
        .stroke(secondary, 1.5, 0.7)
    target.circle(0.0, 0.0, radius * 0.018).fill(primary, 0.8)
    target.circle(lockX, lockY, radius * 0.014).fill(secondary, 0.7)
}

private fun drawOpenBrushStrokes(
    target: SonnetGraphics,
    width: Double,
    height: Double,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    for (stroke in 0 until 4) {
        val horizontal = stroke % 2 == 0
        val along = (SonnetMgSupport.uMod(seed + stroke * 23L, 50) / 100.0 - 0.25) * (if (horizontal) width else height)
        val across = (SonnetMgSupport.uMod(seed + stroke * 41L, 60) / 100.0 - 0.3) * (if (horizontal) height else width)
        val length = radius * (0.3 + SonnetMgSupport.uMod(seed + stroke * 7L, 25) / 100.0)
        val x1 = if (horizontal) along - length else across
        val y1 = if (horizontal) across else along - length
        val x2 = if (horizontal) along + length else across
        val y2 = if (horizontal) across else along + length
        target.moveTo(x1, y1).lineTo(x2, y2)
            .stroke(if (stroke == 1) secondary else primary, radius * 0.04, 0.22)
        target.moveTo(x1, y1 + (if (horizontal) radius * 0.035 else 0.0))
            .lineTo(if (horizontal) x2 * 0.6 else x2, if (horizontal) y2 + radius * 0.035 else y2 * 0.6)
            .stroke(primary, radius * 0.012, 0.45)
    }
    val size = radius * 0.05
    val anchorX = width * 0.3
    val anchorY = -height * 0.3
    target.moveTo(anchorX - size, anchorY - size).lineTo(anchorX + size, anchorY - size).lineTo(anchorX + size, anchorY + size)
        .stroke(secondary, 1.5, 0.6)
    target.rect(-anchorX - size / 2, -anchorY - size / 2, size, size).fill(primary, 0.4)
}

private fun drawOpenStitchCorners(
    target: SonnetGraphics,
    width: Double,
    height: Double,
    radius: Double,
    seed: Long,
    primary: Color,
    secondary: Color,
) {
    val arm = radius * 0.18
    val dash = radius * 0.03
    val corners = listOf(
        doubleArrayOf(-width * 0.39, -height * 0.36, 1.0, 1.0),
        doubleArrayOf(width * 0.39, -height * 0.36, -1.0, 1.0),
        doubleArrayOf(width * 0.39, height * 0.36, -1.0, -1.0),
        doubleArrayOf(-width * 0.39, height * 0.36, 1.0, -1.0),
    )
    corners.forEachIndexed { index, corner ->
        var offset = 0.0
        while (offset + dash <= arm) {
            target.moveTo(corner[0] + corner[2] * offset, corner[1])
                .lineTo(corner[0] + corner[2] * (offset + dash), corner[1])
                .stroke(if (index % 2 != 0) secondary else primary, 2.0, 0.5)
            target.moveTo(corner[0], corner[1] + corner[3] * offset)
                .lineTo(corner[0], corner[1] + corner[3] * (offset + dash))
                .stroke(if (index % 2 != 0) secondary else primary, 2.0, 0.5)
            offset += dash * 2
        }
    }
    val crossArm = radius * 0.09
    var offset = -crossArm
    while (offset + dash * 0.6 <= crossArm) {
        target.moveTo(offset, 0.0).lineTo(offset + dash * 0.6, 0.0)
            .stroke(primary, 1.0, 0.4)
        target.moveTo(0.0, offset).lineTo(0.0, offset + dash * 0.6)
            .stroke(primary, 1.0, 0.4)
        offset += dash * 1.2
    }
    target.circle(0.0, 0.0, radius * 0.012).fill(secondary, 0.7)
    val accentCorner = corners[SonnetMgSupport.uMod(seed, corners.size)]
    target.circle(accentCorner[0] + accentCorner[2] * arm, accentCorner[1], radius * 0.014)
        .fill(primary, 0.6)
}
