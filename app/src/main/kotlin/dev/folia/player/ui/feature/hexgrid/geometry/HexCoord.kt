package dev.folia.player.ui.feature.hexgrid.geometry

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 六边形网格坐标系统（契约 10 号 §2）——**纯 Kotlin，禁止任何 Compose / Android 依赖**。
 *
 * 「尖顶朝上」(pointy-top) 轴向布局，立方体坐标恒满足 x + y + z = 0。
 * 卡片锚点在卡片中心；世界坐标里第 [HexGridCoord.index] 张卡的锚点是
 * [HexGridCoord.baseX]/[HexGridCoord.baseY]。
 */

/** 立方体坐标（契约 §2.1）。构造即校验 x + y + z = 0。 */
data class CubeCoord(val x: Int, val y: Int, val z: Int) {
    init {
        require(x + y + z == 0) { "立方体坐标必须满足 x+y+z=0，收到 ($x, $y, $z)" }
    }

    /** 稳定字典键 "x:y:z"（契约 §2.5）。 */
    fun toKey(): String = "$x:$y:$z"
}

/** 第 index 个螺旋坐标（契约 §2.1/§2.2：baseX/baseY 即卡片中心的世界锚点）。 */
data class HexGridCoord(val index: Int, val cube: CubeCoord, val baseX: Float, val baseY: Float)

/** 六方向表，方向固定（契约 §2.4）。 */
val hexDirections: List<CubeCoord> = listOf(
    CubeCoord(0, 1, -1),
    CubeCoord(-1, 1, 0),
    CubeCoord(-1, 0, 1),
    CubeCoord(0, -1, 1),
    CubeCoord(1, -1, 0),
    CubeCoord(1, 0, -1),
)

/** 方向表前缀和：环上第 edge 条边的起点 = 环起点 + r × prefix[edge]。 */
private val directionPrefixSums: List<CubeCoord> = run {
    val sums = ArrayList<CubeCoord>(hexDirections.size + 1)
    var acc = CubeCoord(0, 0, 0)
    sums.add(acc)
    for (d in hexDirections) {
        acc = CubeCoord(acc.x + d.x, acc.y + d.y, acc.z + d.z)
        sums.add(acc)
    }
    sums
}

/**
 * 任意浮点坐标吸附回最近的有效立方体坐标（契约 §2.3）。
 * 对 (x,y,z) 四舍五入后比较三分量的舍入误差，误差最大者用「-(另两个之和)」反推。
 */
fun roundCube(x: Float, y: Float, z: Float): CubeCoord {
    var rx = x.roundToInt()
    var ry = y.roundToInt()
    var rz = z.roundToInt()
    val dx = abs(rx - x)
    val dy = abs(ry - y)
    val dz = abs(rz - z)
    if (dx > dy && dx > dz) {
        rx = -ry - rz
    } else if (dy > dz) {
        ry = -rx - rz
    } else {
        rz = -rx - ry
    }
    return CubeCoord(rx, ry, rz)
}

/** 立方体坐标 → 屏幕锚点（契约 §2.2：baseX = x·Sx + z·Sx/2；baseY = z·Sy）。 */
fun cubeToScreen(cube: CubeCoord, spacingX: Float, spacingY: Float): Pair<Float, Float> =
    (cube.x * spacingX + (cube.z * spacingX) / 2f) to (cube.z * spacingY)

/** 屏幕锚点 → 立方体坐标（契约 §2.3 反向，用于视口中心求最近环）。 */
fun screenToCube(worldX: Float, worldY: Float, spacingX: Float, spacingY: Float): CubeCoord {
    val z = worldY / spacingY
    val x = (worldX - (z * spacingX) / 2f) / spacingX
    val y = -x - z
    return roundCube(x, y, z)
}

/**
 * O(1) 螺旋排布（契约 §2.4）：第 index 个坐标，不重建前缀。
 * 环 r 起点 (r, -r, 0)，环内沿 6 条边各走 r 步；
 * index 落在环 [1 + 3(r-1)r, 1 + 3r(r+1))。
 */
fun getHexCubicAtIndex(index: Int): CubeCoord {
    require(index >= 0) { "hex 螺旋下标必须非负：$index" }
    if (index == 0) return CubeCoord(0, 0, 0)
    val r = ceil((sqrt(12.0 * index + 9.0) - 3.0) / 6.0).toInt()
    val offset = index - (1 + 3 * (r - 1) * r) // 0 .. 6r-1
    val edge = offset / r
    val step = offset % r
    val start = CubeCoord(r, -r, 0)
    val prefix = directionPrefixSums[edge]
    val dir = hexDirections[edge]
    return CubeCoord(
        x = start.x + prefix.x * r + dir.x * step,
        y = start.y + prefix.y * r + dir.y * step,
        z = start.z + prefix.z * r + dir.z * step,
    )
}

/**
 * 稳定前缀的追加/裁剪（契约 §2.4）：同一个 index 永远得到同一个 cube；
 * spacing 变化时 baseX/baseY 全部失效，整体重建。
 */
fun resolveHexGridCoords(
    count: Int,
    spacingX: Float,
    spacingY: Float,
    previous: List<HexGridCoord> = emptyList(),
): List<HexGridCoord> {
    if (count <= 0) return emptyList()
    // previous[1] 是环 1 起点 (1,-1,0)，其 baseX == spacingX，可作为 spacing 指纹。
    val spacingChanged = previous.size >= 2 && previous[1].baseX != spacingX
    if (spacingChanged || previous.isEmpty()) {
        val coords = ArrayList<HexGridCoord>(count)
        for (i in 0 until count) {
            val cube = getHexCubicAtIndex(i)
            val (bx, by) = cubeToScreen(cube, spacingX, spacingY)
            coords.add(HexGridCoord(i, cube, bx, by))
        }
        return coords
    }
    if (previous.size == count) return previous
    return if (previous.size > count) {
        previous.take(count)
    } else {
        val coords = ArrayList<HexGridCoord>(count)
        coords.addAll(previous)
        for (i in previous.size until count) {
            val cube = getHexCubicAtIndex(i)
            val (bx, by) = cubeToScreen(cube, spacingX, spacingY)
            coords.add(HexGridCoord(i, cube, bx, by))
        }
        coords
    }
}

/** cube key → 下标的字典索引（契约 §2.5 的 coordByKey）。 */
fun buildHexCoordKeyIndex(coords: List<HexGridCoord>): Map<String, Int> {
    val map = HashMap<String, Int>(coords.size * 2)
    for (c in coords) map[c.cube.toKey()] = c.index
    return map
}

/**
 * 可见下标两层过滤（契约 §2.5，缺一不可）：
 * 1. 枚举 [centerCube] 周围 [ringRadius] 环内所有立方体，查 [coordByKey] 得下标；
 * 2. 按像素距离 (baseX-worldX)² + (baseY-worldY)² ≤ pixelRadius² 二次过滤；
 * 结果升序。
 *
 * [worldX]/[worldY] 是视口中心在世界坐标的位置（= −dragX / −dragY）。
 */
fun resolveVisibleHexIndexes(
    centerCube: CubeCoord,
    ringRadius: Int,
    coordByKey: Map<String, Int>,
    coords: List<HexGridCoord>,
    worldX: Float,
    worldY: Float,
    pixelRadius: Float,
): List<Int> {
    if (coords.isEmpty() || ringRadius < 0) return emptyList()
    val radiusSq = pixelRadius * pixelRadius
    val found = ArrayList<Int>(16)
    for (dq in -ringRadius..ringRadius) {
        for (dr in -ringRadius..ringRadius) {
            val ds = -dq - dr
            if (ds < -ringRadius || ds > ringRadius) continue
            val cube = CubeCoord(centerCube.x + dq, centerCube.y + dr, centerCube.z + ds)
            val index = coordByKey[cube.toKey()] ?: continue
            val coord = coords[index]
            val dx = coord.baseX - worldX
            val dy = coord.baseY - worldY
            if (dx * dx + dy * dy <= radiusSq) found.add(index)
        }
    }
    found.sort()
    return found
}
