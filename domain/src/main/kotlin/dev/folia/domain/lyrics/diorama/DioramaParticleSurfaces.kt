package dev.folia.domain.lyrics.diorama

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

// 上游 dioramaParticleSurfaces.ts：四种基元的点阵（焊接成一张壳 + 连续法线场 + spacing/radius）。

data class DioramaStructuredSurface(
    val positions: FloatArray,
    val normals: FloatArray,
    val radius: Double,
    val count: Int,
    val spacing: Double,
)

private class Lattice {
    val positions = ArrayList<Float>()
    val normals = ArrayList<Float>()
    var spacing: Double = 0.0
}

private val surfaceCache = HashMap<String, DioramaStructuredSurface>()
private const val TWO_PI = Math.PI * 2
private const val BOX_HALF = 0.55
private const val CYLINDER_RADIUS = 0.58
private const val CYLINDER_HALF_HEIGHT = 0.75
private const val TORUS_MAJOR = 0.68
private const val TORUS_TUBE = 0.12

private val TETRA_VERTICES = arrayOf(
    doubleArrayOf(0.0, 0.86, 0.0),
    doubleArrayOf(-0.81, -0.5, 0.47),
    doubleArrayOf(0.81, -0.5, 0.47),
    doubleArrayOf(0.0, -0.5, -0.94),
)
private val TETRA_FACES = arrayOf(intArrayOf(0, 1, 2), intArrayOf(0, 2, 3), intArrayOf(0, 3, 1), intArrayOf(1, 3, 2))
private val TETRA_CENTER = doubleArrayOf(0.0, -0.16, 0.0)

private fun push(out: Lattice, p: DoubleArray, n: DoubleArray) {
    out.positions.add(p[0].toFloat()); out.positions.add(p[1].toFloat()); out.positions.add(p[2].toFloat())
    out.normals.add(n[0].toFloat()); out.normals.add(n[1].toFloat()); out.normals.add(n[2].toFloat())
}

private fun unit(x: Double, y: Double, z: Double): DoubleArray {
    val length = hypot(hypot(x, y), z).let { if (it == 0.0) 1.0 else it }
    return doubleArrayOf(x / length, y / length, z / length)
}

private fun radialNormal(p: DoubleArray, center: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0)): DoubleArray =
    unit(p[0] - center[0], p[1] - center[1], p[2] - center[2])

private fun countBoxShell(across: Int, tall: Int): Int =
    2 * (across * tall + tall * across + across * across) - 4 * (across + tall + across) + 8

private fun resolveBoxShell(budget: Int, stretchY: Double): Pair<Int, Int> {
    var best = Pair(2, 2)
    for (across in 2..96) {
        val tall = max(2, round(1 + (across - 1) * stretchY).toInt())
        if (countBoxShell(across, tall) > budget) break
        best = Pair(across, tall)
    }
    return best
}

private fun buildBoxSurface(budget: Int, stretchY: Double, out: Lattice) {
    val (across, tall) = resolveBoxShell(budget, stretchY)
    fun axis(index: Int, steps: Int): Double = (index.toDouble() / (steps - 1) - 0.5) * 2 * BOX_HALF
    out.spacing = (2 * BOX_HALF) / max(1, min(across, tall) - 1)
    for (iy in 0 until tall) {
        for (iz in 0 until across) {
            for (ix in 0 until across) {
                val interior = ix > 0 && ix < across - 1 && iy > 0 && iy < tall - 1 && iz > 0 && iz < across - 1
                if (interior) continue
                val p = doubleArrayOf(axis(ix, across), axis(iy, tall), axis(iz, across))
                push(out, p, radialNormal(p))
            }
        }
    }
}

private fun buildCylinderSurface(budget: Int, stretchY: Double, out: Lattice) {
    val aspect = (TWO_PI * CYLINDER_RADIUS) / (2 * CYLINDER_HALF_HEIGHT * max(0.2, stretchY))
    val rows = max(2, round(sqrt(budget / max(0.1, aspect))).toInt())
    val columns = max(3, floor(budget.toDouble() / rows).toInt())
    out.spacing = max(
        (2 * CYLINDER_HALF_HEIGHT) / (rows - 1),
        (TWO_PI * CYLINDER_RADIUS) / columns,
    )
    for (row in 0 until rows) {
        val y = (row.toDouble() / (rows - 1) - 0.5) * 2 * CYLINDER_HALF_HEIGHT
        for (column in 0 until columns) {
            val angle = (column.toDouble() / columns) * TWO_PI
            val cosine = cos(angle)
            val sine = sin(angle)
            push(
                out,
                doubleArrayOf(cosine * CYLINDER_RADIUS, y, sine * CYLINDER_RADIUS),
                doubleArrayOf(cosine, 0.0, sine),
            )
        }
    }
}

private fun buildTetrahedronSurface(budget: Int, out: Lattice) {
    var steps = 1
    while (TETRA_FACES.size * (((steps + 2) * (steps + 3)) / 2) <= budget) steps += 1
    out.spacing = hypot(
        hypot(
            TETRA_VERTICES[0][0] - TETRA_VERTICES[1][0],
            TETRA_VERTICES[0][1] - TETRA_VERTICES[1][1],
        ),
        TETRA_VERTICES[0][2] - TETRA_VERTICES[1][2],
    ) / steps
    for (face in TETRA_FACES) {
        val a = TETRA_VERTICES[face[0]]
        val b = TETRA_VERTICES[face[1]]
        val c = TETRA_VERTICES[face[2]]
        for (i in 0..steps) {
            for (j in 0..steps - i) {
                val wa = i.toDouble() / steps
                val wb = j.toDouble() / steps
                val wc = 1 - wa - wb
                val p = doubleArrayOf(
                    a[0] * wa + b[0] * wb + c[0] * wc,
                    a[1] * wa + b[1] * wb + c[1] * wc,
                    a[2] * wa + b[2] * wb + c[2] * wc,
                )
                push(out, p, radialNormal(p, TETRA_CENTER))
            }
        }
    }
}

private fun buildTorusSurface(budget: Int, out: Lattice) {
    val minor = max(4, round(sqrt(budget / 4.0)).toInt())
    val major = max(6, floor(budget.toDouble() / minor).toInt())
    out.spacing = max(
        (TWO_PI * (TORUS_MAJOR + TORUS_TUBE)) / major,
        (TWO_PI * TORUS_TUBE) / minor,
    )
    for (i in 0 until major) {
        val majorAngle = (i.toDouble() / major) * TWO_PI
        val majorCosine = cos(majorAngle)
        val majorSine = sin(majorAngle)
        for (j in 0 until minor) {
            val minorAngle = (j.toDouble() / minor) * TWO_PI
            val minorCosine = cos(minorAngle)
            val minorSine = sin(minorAngle)
            val radius = TORUS_MAJOR + TORUS_TUBE * minorCosine
            push(
                out,
                doubleArrayOf(radius * majorCosine, TORUS_TUBE * minorSine, radius * majorSine),
                doubleArrayOf(minorCosine * majorCosine, minorSine, minorCosine * majorSine),
            )
        }
    }
}

fun buildDioramaStructuredSurface(kind: DioramaShapeKind, budget: Int, stretchY: Double = 1.0): DioramaStructuredSurface {
    val stretchKey = round(max(0.2, stretchY) * 4) / 4
    val cacheKey = "${kind.key}:$budget:$stretchKey"
    surfaceCache[cacheKey]?.let { return it }
    val out = Lattice()
    when (kind) {
        DioramaShapeKind.BOX -> buildBoxSurface(budget, stretchKey, out)
        DioramaShapeKind.SPHERE -> buildCylinderSurface(budget, stretchKey, out)
        DioramaShapeKind.CONE -> buildTetrahedronSurface(budget, out)
        DioramaShapeKind.TORUS -> buildTorusSurface(budget, out)
    }
    val positions = out.positions.toFloatArray()
    val normals = out.normals.toFloatArray()
    val count = positions.size / 3
    var total = 0.0
    for (index in 0 until count) {
        total += hypot(
            hypot(positions[index * 3].toDouble(), positions[index * 3 + 1].toDouble()),
            positions[index * 3 + 2].toDouble(),
        )
    }
    val radius = if (count > 0) total / count else 1.0
    val surface = DioramaStructuredSurface(
        positions = positions,
        normals = normals,
        radius = radius,
        count = count,
        spacing = out.spacing / radius,
    )
    surfaceCache[cacheKey] = surface
    return surface
}
