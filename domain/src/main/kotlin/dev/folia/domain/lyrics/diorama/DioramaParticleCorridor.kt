package dev.folia.domain.lyrics.diorama

// 上游 dioramaParticleCorridor.ts：长廊模式的隧道段构建。

const val DIORAMA_PARTICLE_CORRIDOR_RADIUS = 7.4

data class DioramaParticleCorridorSpan(
    val start: Vec3,
    val end: Vec3,
    val startRight: Vec3,
    val endRight: Vec3,
    val startUp: Vec3,
    val endUp: Vec3,
    val pathStart: Double,
    val enabled: Boolean,
)

fun buildDioramaParticleCorridorSpan(
    frame: DioramaFrame,
    nextFrame: DioramaFrame?,
    pathStart: Double,
    enabled: Boolean,
): DioramaParticleCorridorSpan {
    val start = frame.position
    val end = nextFrame?.position ?: Vec3(
        start.x + frame.forward.x * DioramaConst.STEP_DISTANCE,
        start.y + frame.forward.y * DioramaConst.STEP_DISTANCE,
        start.z + frame.forward.z * DioramaConst.STEP_DISTANCE,
    )
    return DioramaParticleCorridorSpan(
        start = start,
        end = end,
        startRight = frame.right,
        endRight = nextFrame?.right ?: frame.right,
        startUp = frame.up,
        endUp = nextFrame?.up ?: frame.up,
        pathStart = pathStart,
        enabled = enabled,
    )
}

fun buildDioramaParticleCorridorWindow(
    sequencer: SequencerState,
    center: Int,
    behind: Int,
    ahead: Int,
): List<DioramaParticleCorridorSpan> {
    val anchor = resolveGlobal(sequencer, center) ?: return emptyList()
    val segment = anchor.segment
    val first = segment.globalStart
    val last = segment.globalStart + segment.span - 1
    fun frameAt(index: Int): DioramaFrame {
        val clamped = kotlin.math.min(kotlin.math.max(index, first), last)
        return extendDioramaFrame(getFrame(segment.frames, clamped - first), index - clamped)
    }
    val spans = ArrayList<DioramaParticleCorridorSpan>()
    for (i in center - behind..center + ahead) {
        spans += buildDioramaParticleCorridorSpan(frameAt(i), frameAt(i + 1), i.toDouble(), true)
    }
    return spans
}
