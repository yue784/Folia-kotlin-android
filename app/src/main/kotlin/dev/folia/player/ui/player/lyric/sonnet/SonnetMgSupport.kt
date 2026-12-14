package dev.folia.player.ui.player.lyric.sonnet

import androidx.compose.ui.graphics.Color
import dev.folia.domain.lyrics.sonnet.SonnetRandom

/** 素材层共用的确定性种子/边界辅助，移植自上游 `sonnetSpatialMgGeometry.ts` / `sonnetShotMgViewport.ts`。 */
internal object SonnetMgSupport {
    const val GEO_VARIANT_COUNT = 100

    /** 上游 seed 是 0..2^32-1 的无符号数；这里用 Long 保留该语义。 */
    fun geoVariant(seed: Long): Int = (seed % GEO_VARIANT_COUNT).toInt()

    private fun geoCycle(seed: Long): Long = seed / GEO_VARIANT_COUNT

    fun geoSubVariant(seed: Long, count: Int): Int = (geoCycle(seed) % count).toInt()

    fun moleculeVariant(seed: Long): Int = geoSubVariant(seed, 3)

    fun hudRotationQuarterTurns(seed: Long): Int = geoSubVariant(seed, 4)

    /** 与上游 `mixSonnetSeed(seed, salt) % count` 相同。 */
    fun resolveVariant(seed: Long, salt: Long, count: Int): Int =
        (SonnetRandom.mix(seed, salt) % count).toInt()

    /** 无符号 seed 的 `% count`。 */
    fun uMod(seed: Long, count: Int): Int = (seed % count).toInt()

    fun bleed(width: Double, height: Double, radius: Double): SonnetBleed =
        SonnetBleed(
            x = maxOf(radius * 0.92, width * 0.64),
            y = maxOf(radius * 0.92, height * 0.64),
        )

    fun hash01(seed: Long, index: Int, salt: Long): Double = SonnetRandom.hash01(seed, index, salt)
}

internal data class SonnetBleed(val x: Double, val y: Double)

internal fun tracePolygon(
    target: SonnetGraphics,
    points: List<Pair<Double, Double>>,
): SonnetGraphics {
    points.forEachIndexed { index, (x, y) ->
        if (index == 0) target.moveTo(x, y) else target.lineTo(x, y)
    }
    val first = points.first()
    return target.lineTo(first.first, first.second)
}

internal fun fillPolygon(
    target: SonnetGraphics,
    points: List<Pair<Double, Double>>,
    color: Color,
    alpha: Double,
) {
    tracePolygon(target, points).fill(color, alpha)
}

internal fun strokePolygon(
    target: SonnetGraphics,
    points: List<Pair<Double, Double>>,
    color: Color,
    alpha: Double,
    width: Double = 1.5,
) {
    tracePolygon(target, points).stroke(color, width, alpha)
}

internal fun drawLeaf(
    target: SonnetGraphics,
    x: Double,
    y: Double,
    length: Double,
    width: Double,
    angle: Double,
    color: Color,
    fillAlpha: Double,
) {
    val dx = kotlin.math.cos(angle)
    val dy = kotlin.math.sin(angle)
    val nx = -dy
    val ny = dx
    val tipX = x + dx * length
    val tipY = y + dy * length
    target.moveTo(x, y)
        .quadraticCurveTo(x + dx * length * 0.45 + nx * width, y + dy * length * 0.45 + ny * width, tipX, tipY)
        .quadraticCurveTo(x + dx * length * 0.45 - nx * width, y + dy * length * 0.45 - ny * width, x, y)
        .fill(color, fillAlpha)
    target.moveTo(x, y)
        .quadraticCurveTo(x + dx * length * 0.45 + nx * width, y + dy * length * 0.45 + ny * width, tipX, tipY)
        .quadraticCurveTo(x + dx * length * 0.45 - nx * width, y + dy * length * 0.45 - ny * width, x, y)
        .stroke(color, 1.5, minOf(0.8, fillAlpha * 3.2))
    target.moveTo(x, y).lineTo(tipX, tipY).stroke(color, 1.0, 0.32)
}

internal fun drawPetal(
    target: SonnetGraphics,
    cx: Double,
    cy: Double,
    length: Double,
    width: Double,
    angle: Double,
    color: Color,
    fillAlpha: Double,
) = drawLeaf(target, cx, cy, length, width, angle, color, fillAlpha)

internal fun fillFace(
    target: SonnetGraphics,
    points: List<Pair<Double, Double>>,
    color: Color,
    alpha: Double,
) {
    tracePolygon(target, points).fill(color, alpha)
}

/** 上游 `drawSonnetSolidCuboid`。 */
internal fun drawSonnetSolidCuboid(
    target: SonnetGraphics,
    x: Double,
    y: Double,
    width: Double,
    height: Double,
    depthX: Double,
    depthY: Double,
    color: Color,
    alpha: Double,
) {
    val left = x - width / 2
    val right = x + width / 2
    val top = y - height / 2
    val bottom = y + height / 2
    val front = listOf(left to top, right to top, right to bottom, left to bottom)
    val topFace = listOf(left to top, (left + depthX) to (top + depthY), (right + depthX) to (top + depthY), right to top)
    val sideFace = listOf(right to top, (right + depthX) to (top + depthY), (right + depthX) to (bottom + depthY), right to bottom)
    fillFace(target, topFace, color, alpha * 0.42)
    fillFace(target, sideFace, color, alpha * 0.68)
    fillFace(target, front, color, alpha * 0.24)
}

private fun drawExtrudedPolygon(
    target: SonnetGraphics,
    front: List<Pair<Double, Double>>,
    depthX: Double,
    depthY: Double,
    color: Color,
    alpha: Double,
) {
    val back = front.map { (x, y) -> (x + depthX) to (y + depthY) }
    for (index in front.indices) {
        val next = (index + 1) % front.size
        fillFace(
            target,
            listOf(front[index], back[index], back[next], front[next]),
            color,
            alpha * (0.34 + (index % 3) * 0.12),
        )
    }
    fillFace(target, front, color, alpha * 0.22)
}

internal fun drawSonnetTriangularPrism(
    target: SonnetGraphics,
    x: Double,
    y: Double,
    width: Double,
    height: Double,
    depthX: Double,
    depthY: Double,
    color: Color,
    alpha: Double,
) = drawExtrudedPolygon(
    target,
    listOf(
        x to (y - height / 2),
        (x + width / 2) to (y + height / 2),
        (x - width / 2) to (y + height / 2),
    ),
    depthX,
    depthY,
    color,
    alpha,
)

internal fun drawSonnetHexagonalPrism(
    target: SonnetGraphics,
    x: Double,
    y: Double,
    width: Double,
    height: Double,
    depthX: Double,
    depthY: Double,
    color: Color,
    alpha: Double,
) = drawExtrudedPolygon(
    target,
    listOf(
        (x - width * 0.25) to (y - height / 2),
        (x + width * 0.25) to (y - height / 2),
        (x + width / 2) to y,
        (x + width * 0.25) to (y + height / 2),
        (x - width * 0.25) to (y + height / 2),
        (x - width / 2) to y,
    ),
    depthX,
    depthY,
    color,
    alpha,
)

internal fun drawSonnetTrapezoidPrism(
    target: SonnetGraphics,
    x: Double,
    y: Double,
    topWidth: Double,
    bottomWidth: Double,
    height: Double,
    depthX: Double,
    depthY: Double,
    color: Color,
    alpha: Double,
) = drawExtrudedPolygon(
    target,
    listOf(
        (x - topWidth / 2) to (y - height / 2),
        (x + topWidth / 2) to (y - height / 2),
        (x + bottomWidth / 2) to (y + height / 2),
        (x - bottomWidth / 2) to (y + height / 2),
    ),
    depthX,
    depthY,
    color,
    alpha,
)
