package dev.folia.domain.lyrics.diorama

import kotlin.math.hypot
import kotlin.math.max

/** 点云锚点（上游 `DioramaParticleClusterAnchor` = `DioramaShapePlacement` + 身份/种子）。 */
data class DioramaParticleClusterAnchor(
    val shape: DioramaShapePlacement,
    val key: String,
    val sourceLine: Int,
    val particleSeed: String,
    val role: String = "formation",
) {
    val kind: DioramaShapeKind get() = shape.kind
    val position: Vec3 get() = shape.position
    val scale: Double get() = shape.scale
    val stretchY: Double get() = shape.stretchY
    val upright: Boolean get() = shape.upright
    val spinSpeed: Double get() = shape.spinSpeed
    val colorSlot: Int get() = shape.colorSlot
    val layer: String get() = shape.layer
}

private fun isKindVisible(kind: DioramaShapeKind, visibility: DioramaGeometryVisibility): Boolean = when (kind) {
    DioramaShapeKind.BOX -> visibility.strands
    DioramaShapeKind.SPHERE -> visibility.blobs
    DioramaShapeKind.CONE -> visibility.ribbons
    DioramaShapeKind.TORUS -> visibility.rings
}

/** 一个云团的实际包络半径（上游 `getClusterRadius`）。 */
fun getClusterRadius(anchor: DioramaParticleClusterAnchor): Double =
    anchor.scale * max(dioramaFamilyRadius(anchor.kind), anchor.stretchY * 0.55) *
        DioramaConst.PARTICLE_AUDIO_SCALE_MAX

private fun distanceBetween(a: DioramaParticleClusterAnchor, b: DioramaParticleClusterAnchor): Double =
    hypot(
        hypot(a.position.x - b.position.x, a.position.y - b.position.y),
        a.position.z - b.position.z,
    )

/** 只去掉跨行碰撞（上游 `selectVisibleDioramaClusters`；输入须按 sourceLine 升序）。 */
fun selectVisibleDioramaClusters(
    shapes: List<DioramaParticleClusterAnchor>,
    visibility: DioramaGeometryVisibility,
): List<DioramaParticleClusterAnchor> {
    if (!visibility.enabled || visibility.mode != DioramaGeometryMode.CLOUDS) return emptyList()
    val candidates = shapes.filter { isKindVisible(it.kind, visibility) }
    return candidates.filterIndexed { index, candidate ->
        val candidateRadius = getClusterRadius(candidate)
        var kept = true
        var rivalIndex = index - 1
        while (rivalIndex >= 0) {
            val rival = candidates[rivalIndex]
            if (candidate.sourceLine - rival.sourceLine > DioramaConst.CLUSTER_COLLISION_LINE_SPAN) break
            if (rival.sourceLine == candidate.sourceLine) {
                rivalIndex -= 1
                continue
            }
            val clearance = max(1.8, (getClusterRadius(rival) + candidateRadius) * 1.18)
            if (distanceBetween(rival, candidate) < clearance) {
                kept = false
                break
            }
            rivalIndex -= 1
        }
        kept
    }
}
