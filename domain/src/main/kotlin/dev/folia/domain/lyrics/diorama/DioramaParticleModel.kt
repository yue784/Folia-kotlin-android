package dev.folia.domain.lyrics.diorama

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

// 上游 dioramaParticleModel.ts：点云 / 长廊两种模式的确定性顶点数据、音频响应与弹性脉冲。

const val DIORAMA_MAX_PARTICLE_POINTS = 65536
private const val DIORAMA_MAX_CLOUD_POINTS_PER_CLUSTER = 1024
private const val DIORAMA_MAX_CORRIDOR_POINTS_PER_SPAN = 2048

/** 共享属性布局（对应上游 `DioramaParticleGeometryData`）。 */
data class DioramaParticleGeometryData(
    val positions: FloatArray,
    val normals: FloatArray,
    val anchors: FloatArray,
    val scales: FloatArray,
    val phases: FloatArray,
    val styles: FloatArray,
    val waves: FloatArray,
    val pointCount: Int,
    val pointsPerUnit: Int,
    val spacing: Double,
)

fun normalizeDioramaDensity(density: Int): Int {
    val clamped = min(DioramaConst.PARTICLE_DENSITY_MAX, max(DioramaConst.PARTICLE_DENSITY_MIN, density))
    return max(
        DioramaConst.PARTICLE_DENSITY_MIN,
        floor(clamped.toDouble() / DioramaConst.PARTICLE_DENSITY_STEP).toInt() * DioramaConst.PARTICLE_DENSITY_STEP,
    )
}

fun resolveWaveNumberMax(spacing: Double): Double = (Math.PI * 2) / max(1e-4, spacing * 4)

private fun allocateParticleData(pointCount: Int, pointsPerUnit: Int, spacing: Double): DioramaParticleGeometryData =
    DioramaParticleGeometryData(
        positions = FloatArray(pointCount * 3),
        normals = FloatArray(pointCount * 3),
        anchors = FloatArray(pointCount * 3),
        scales = FloatArray(pointCount * 3),
        phases = FloatArray(pointCount),
        styles = FloatArray(pointCount * 3),
        waves = FloatArray(pointCount * 2),
        pointCount = pointCount,
        pointsPerUnit = pointsPerUnit,
        spacing = spacing,
    )

private fun writeStyle(data: DioramaParticleGeometryData, index: Int, family: Int, colorSlot: Int, isFar: Int) {
    val offset = index * 3
    data.styles[offset] = family.toFloat()
    data.styles[offset + 1] = colorSlot.toFloat()
    data.styles[offset + 2] = isFar.toFloat()
}

private fun familyIndex(kind: DioramaShapeKind): Int = when (kind) {
    DioramaShapeKind.BOX -> 0
    DioramaShapeKind.SPHERE -> 1
    DioramaShapeKind.CONE -> 2
    DioramaShapeKind.TORUS -> 3
}

/** 点云模式：每个可见锚点展开成确定性点阵（上游 `buildDioramaCloudGeometryData`）。 */
fun buildDioramaCloudGeometryData(
    clusters: List<DioramaParticleClusterAnchor>,
    density: Int,
): DioramaParticleGeometryData {
    val budget = normalizeDioramaDensity(min(density, DIORAMA_MAX_CLOUD_POINTS_PER_CLUSTER))
    val surfaces = clusters.map { buildDioramaStructuredSurface(it.kind, budget, it.stretchY) }
    val pointCount = surfaces.sumOf { it.count }
    val spacing = surfaces.fold(0.0) { widest, surface -> max(widest, surface.spacing) }
    val data = allocateParticleData(pointCount, budget, spacing)

    var target = 0
    clusters.forEachIndexed { clusterIndex, cluster ->
        val surface = surfaces[clusterIndex]
        val seed = DioramaConst.hashSeed("${cluster.particleSeed}|${cluster.kind.key}").toDouble()
        val clusterPhase = DioramaConst.seededUnit(seed + 31) * Math.PI * 2
        val family = familyIndex(cluster.kind)
        val isFar = if (cluster.layer == "far") 1 else 0
        var pointIndex = 0
        while (pointIndex < surface.count) {
            val v = target * 3
            val s = target * 3
            val px = surface.positions[pointIndex * 3]
            val py = surface.positions[pointIndex * 3 + 1]
            val pz = surface.positions[pointIndex * 3 + 2]
            data.positions[v] = px
            data.positions[v + 1] = py
            data.positions[v + 2] = pz
            data.normals[v] = surface.normals[pointIndex * 3]
            data.normals[v + 1] = surface.normals[pointIndex * 3 + 1]
            data.normals[v + 2] = surface.normals[pointIndex * 3 + 2]
            data.anchors[v] = cluster.position.x.toFloat()
            data.anchors[v + 1] = cluster.position.y.toFloat()
            data.anchors[v + 2] = cluster.position.z.toFloat()
            data.scales[s] = cluster.scale.toFloat()
            data.scales[s + 1] = cluster.stretchY.toFloat()
            data.scales[s + 2] = surface.radius.toFloat()
            data.phases[target] = clusterPhase.toFloat()
            data.waves[target * 2] = (clusterPhase + (px + pz * 0.6f) * 2.2f).toFloat()
            data.waves[target * 2 + 1] = (clusterPhase * 0.7f + py * 2.6f).toFloat()
            writeStyle(data, target, family, cluster.colorSlot, isFar)
            pointIndex += 1
            target += 1
        }
    }
    return data
}

private fun normalizeVec(x: Double, y: Double, z: Double): Vec3 {
    val length = hypot(hypot(x, y), z).let { if (it == 0.0) 1.0 else it }
    return Vec3(x / length, y / length, z / length)
}

private fun resolveRingSegments(pointsPerSpan: Int): Int =
    max(12, min(256, round(sqrt(pointsPerSpan * 2.4)).toInt()))

/** 长廊模式：沿挂载路径段扫出的规则环网格（上游 `buildDioramaCorridorGeometryData`）。 */
fun buildDioramaCorridorGeometryData(
    spans: List<DioramaParticleCorridorSpan>,
    density: Int,
    radius: Double = DIORAMA_PARTICLE_CORRIDOR_RADIUS,
): DioramaParticleGeometryData {
    val activeSpans = spans.filter { it.enabled }
    val spanCount = activeSpans.size
    val pointsPerSpan = normalizeDioramaDensity(min(density, DIORAMA_MAX_CORRIDOR_POINTS_PER_SPAN))
    val ringSegments = resolveRingSegments(pointsPerSpan)
    val rings = max(1, floor(pointsPerSpan.toDouble() / ringSegments).toInt())
    val perSpan = ringSegments * rings
    val pointCount = spanCount * perSpan
    val spanUnits = DioramaConst.STEP_DISTANCE / radius
    val spacing = max(spanUnits / max(1, rings), (Math.PI * 2) / ringSegments)
    val data = allocateParticleData(pointCount, perSpan, spacing)

    var target = 0
    activeSpans.forEach { span ->
        for (ring in 0 until rings) {
            val t = if (rings > 1) ring.toDouble() / (rings - 1) else 0.5
            val cx = span.start.x + (span.end.x - span.start.x) * t
            val cy = span.start.y + (span.end.y - span.start.y) * t
            val cz = span.start.z + (span.end.z - span.start.z) * t
            val right = normalizeVec(
                span.startRight.x + (span.endRight.x - span.startRight.x) * t,
                span.startRight.y + (span.endRight.y - span.startRight.y) * t,
                span.startRight.z + (span.endRight.z - span.startRight.z) * t,
            )
            val up = normalizeVec(
                span.startUp.x + (span.endUp.x - span.startUp.x) * t,
                span.startUp.y + (span.endUp.y - span.startUp.y) * t,
                span.startUp.z + (span.endUp.z - span.startUp.z) * t,
            )
            val longitudinal = span.pathStart + t
            for (segment in 0 until ringSegments) {
                val angle = (segment.toDouble() / ringSegments) * Math.PI * 2
                val cosA = cos(angle)
                val sinA = sin(angle)
                val radial = normalizeVec(
                    right.x * cosA + up.x * sinA,
                    right.y * cosA + up.y * sinA,
                    right.z * cosA + up.z * sinA,
                )
                val v = target * 3
                val s = target * 3
                data.positions[v] = (radial.x * radius).toFloat()
                data.positions[v + 1] = (radial.y * radius).toFloat()
                data.positions[v + 2] = (radial.z * radius).toFloat()
                data.normals[v] = radial.x.toFloat()
                data.normals[v + 1] = radial.y.toFloat()
                data.normals[v + 2] = radial.z.toFloat()
                data.anchors[v] = cx.toFloat()
                data.anchors[v + 1] = cy.toFloat()
                data.anchors[v + 2] = cz.toFloat()
                data.scales[s] = 1f
                data.scales[s + 1] = 1f
                data.scales[s + 2] = radius.toFloat()
                data.phases[target] = (longitudinal * 1.7).toFloat()
                data.waves[target * 2] = (longitudinal * spanUnits).toFloat()
                data.waves[target * 2 + 1] = angle.toFloat()
                writeStyle(data, target, 3, ((round(span.pathStart).toInt() + ring) % 2), 0)
                target += 1
            }
        }
    }
    return data
}

/** 包络步进（`stepDioramaEnvelope`，与场景 `stepEnvelope` 同式）。 */
fun stepDioramaEnvelope(current: Double, target: Double, attack: Double, release: Double, delta: Double): Double =
    current + (target - current) * (1.0 - kotlin.math.exp(-(if (target > current) attack else release) * delta))

/** 分频段跟踪器（上游 `DioramaBandTracker`）。 */
data class DioramaBandTracker(
    var fast: Double = 0.0,
    var floor: Double = 0.0,
    var peak: Double = 0.0,
    var armed: Boolean = false,
    var primed: Boolean = false,
)

data class DioramaBandSignal(val transient: Double, val sustained: Double, val onset: Boolean)

private const val FAST_ATTACK = 22.0
private const val FAST_RELEASE = 7.0
private const val FLOOR_RISE = 2.5
private const val FLOOR_FALL = 4.0
private const val PEAK_RISE = 9.0
private const val PEAK_FALL = 0.28
private const val MIN_RANGE = 0.12
private const val MIN_PEAK = 0.22
private const val TRIGGER_HIGH = 0.42
private const val TRIGGER_LOW = 0.2

fun stepDioramaBandTracker(state: DioramaBandTracker, level: Double, delta: Double): DioramaBandSignal {
    val safe = DioramaConst.clamp01(level)
    if (!state.primed) {
        state.fast = safe
        state.floor = safe
        state.peak = safe
        state.primed = true
    } else {
        state.fast = stepDioramaEnvelope(state.fast, safe, FAST_ATTACK, FAST_RELEASE, delta)
        state.floor = stepDioramaEnvelope(state.floor, safe, FLOOR_RISE, FLOOR_FALL, delta)
        state.peak = stepDioramaEnvelope(state.peak, safe, PEAK_RISE, PEAK_FALL, delta)
    }
    val range = max(MIN_RANGE, state.peak - state.floor)
    val transient = DioramaConst.clamp01((state.fast - state.floor) / range)
    val sustained = DioramaConst.clamp01(state.fast / max(MIN_PEAK, state.peak))
    var onset = false
    if (!state.armed && transient >= TRIGGER_HIGH) {
        state.armed = true
        onset = true
    } else if (state.armed && transient <= TRIGGER_LOW) {
        state.armed = false
    }
    return DioramaBandSignal(transient, sustained, onset)
}

/** 三个频段各自的涟漪尺度（上游 `RIPPLE_BANDS`）。 */
data class DioramaRippleBand(
    val band: String,
    val strength: Double,
    val speed: Double,
    val width: Double,
    val wavenumber: Double,
)

val RIPPLE_BANDS: List<DioramaRippleBand> = listOf(
    DioramaRippleBand("bass", 1.45, 0.9, 0.66, 3.4),
    DioramaRippleBand("mid", 0.9, 1.6, 0.36, 5.5),
    DioramaRippleBand("treble", 0.5, 2.5, 0.22, 9.0),
)

const val RIPPLE_SLOTS_PER_BAND = 3
val DIORAMA_RIPPLE_COUNT = RIPPLE_BANDS.size * RIPPLE_SLOTS_PER_BAND

private fun smoothstepRange(edge0: Double, edge1: Double, value: Double): Double {
    val amount = min(1.0, max(0.0, (value - edge0) / (edge1 - edge0)))
    return amount * amount * (3.0 - 2.0 * amount)
}

data class DioramaParticleAudioResponse(val flowSpeed: Double, val clusterPulse: Double)

fun resolveDioramaParticleAudioResponse(
    bass: DioramaBandSignal,
    mid: DioramaBandSignal,
): DioramaParticleAudioResponse = DioramaParticleAudioResponse(
    flowSpeed = min(1.55, 0.3 + DioramaConst.clamp01(bass.sustained) * 1.25),
    clusterPulse = min(
        DioramaConst.PARTICLE_AUDIO_SCALE_MAX,
        1.0 + smoothstepRange(0.1, 0.9, bass.transient) * 0.14 + smoothstepRange(0.15, 0.95, mid.transient) * 0.05,
    ),
)

const val DIORAMA_CORRIDOR_PULSE_SHARE = 0.12

fun resolveDioramaPulseTarget(clusterPulse: Double, gain: Double, isCorridor: Boolean): Double =
    1.0 + (clusterPulse - 1.0) * gain * (if (isCorridor) DIORAMA_CORRIDOR_PULSE_SHARE else 1.0)

data class DioramaParticleElasticState(var value: Double = 1.0, var velocity: Double = 0.0)

fun stepDioramaParticleElasticResponse(state: DioramaParticleElasticState, target: Double, delta: Double): Double {
    var remaining = min(0.1, max(0.0, delta))
    val safeTarget = min(DioramaConst.PARTICLE_AUDIO_SCALE_MAX, max(0.9, target))
    while (remaining > 0) {
        val step = min(1.0 / 240.0, remaining)
        val acceleration = (safeTarget - state.value) * 150.0 - state.velocity * 15.0
        state.velocity += acceleration * step
        state.value += state.velocity * step
        remaining -= step
    }
    state.value = min(DioramaConst.PARTICLE_AUDIO_SCALE_MAX, max(0.9, state.value))
    return state.value
}
