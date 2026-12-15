package dev.folia.domain.lyrics.diorama

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 镜台（上游 `src/components/visualizer/diorama/`）的纯数据模型与数学底座。
 *
 * 全部数值与公式逐项抄上游：`cameraPath.ts`、`dioramaSceneConstants.ts`、`types.ts` 的
 * `DioramaTuning` / `DioramaGeometryVisibility`。时间单位与上游一致为**秒**（歌词毫秒在入口处 / 1000）。
 */

/** 三维向量（上游 `DioramaVec`）。 */
data class Vec3(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0) {
    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Double): Vec3 = Vec3(x * scale, y * scale, z * scale)
    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)

    fun length(): Double = sqrt(x * x + y * y + z * z)

    /** `vnorm`：零长度时按长度 1 除，得到零向量（与上游 `Math.hypot(...) || 1` 相同）。 */
    fun normalized(): Vec3 {
        val len = length().let { if (it == 0.0) 1.0 else it }
        return Vec3(x / len, y / len, z / len)
    }

    fun dot(other: Vec3): Double = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )
}

/** 每行一个局部坐标系（上游 `DioramaFrame`）。 */
data class DioramaFrame(
    val position: Vec3,
    val forward: Vec3,
    val right: Vec3,
    val up: Vec3,
)

/** 四元数（x, y, z, w），与 three.js `Quaternion` 同序。 */
data class Quat(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 0.0, val w: Double = 1.0) {

    operator fun times(other: Quat): Quat = Quat(
        x = w * other.x + x * other.w + y * other.z - z * other.y,
        y = w * other.y - x * other.z + y * other.w + z * other.x,
        z = w * other.z + x * other.y - y * other.x + z * other.w,
        w = w * other.w - x * other.x - y * other.y - z * other.z,
    )

    fun normalized(): Quat {
        val len = sqrt(x * x + y * y + z * z + w * w)
        return if (len == 0.0) Quat() else Quat(x / len, y / len, z / len, w / len)
    }

    /** 绕单位轴旋转的四元数（上游 `setFromAxisAngle`）。 */
    fun rotate(vec: Vec3): Vec3 {
        val ix = w * vec.x + y * vec.z - z * vec.y
        val iy = w * vec.y + z * vec.x - x * vec.z
        val iz = w * vec.z + x * vec.y - y * vec.x
        val iw = -x * vec.x - y * vec.y - z * vec.z
        return Vec3(
            ix * w + iw * -x + iy * -z - iz * -y,
            iy * w + iw * -y + iz * -x - ix * -z,
            iz * w + iw * -z + ix * -y - iy * -x,
        )
    }

    companion object {
        val IDENTITY = Quat()

        fun axisAngle(axis: Vec3, angle: Double): Quat {
            val half = angle * 0.5
            val s = sin(half)
            return Quat(axis.x * s, axis.y * s, axis.z * s, cos(half))
        }

        /** 从 3×3 基矩阵（列向量 right/up/forward，即 three `makeBasis`）求四元数。 */
        fun fromBasis(right: Vec3, up: Vec3, forward: Vec3): Quat {
            // m[col][row]
            val m00 = right.x; val m01 = up.x; val m02 = forward.x
            val m10 = right.y; val m11 = up.y; val m12 = forward.y
            val m20 = right.z; val m21 = up.z; val m22 = forward.z
            val trace = m00 + m11 + m22
            return if (trace > 0) {
                val s = 0.5 / sqrt(trace + 1.0)
                Quat(
                    (m21 - m12) * s,
                    (m02 - m20) * s,
                    (m10 - m01) * s,
                    0.25 / s,
                )
            } else if (m00 > m11 && m00 > m22) {
                val s = 2.0 * sqrt(1.0 + m00 - m11 - m22)
                Quat(
                    0.25 * s,
                    (m01 + m10) / s,
                    (m02 + m20) / s,
                    (m21 - m12) / s,
                )
            } else if (m11 > m22) {
                val s = 2.0 * sqrt(1.0 + m11 - m00 - m22)
                Quat(
                    (m01 + m10) / s,
                    0.25 * s,
                    (m12 + m21) / s,
                    (m02 - m20) / s,
                )
            } else {
                val s = 2.0 * sqrt(1.0 + m22 - m00 - m11)
                Quat(
                    (m02 + m20) / s,
                    (m12 + m21) / s,
                    0.25 * s,
                    (m10 - m01) / s,
                )
            }.normalized()
        }

        fun slerp(a: Quat, b: Quat, t: Double): Quat {
            var cosHalf = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
            var bx = b.x; var by = b.y; var bz = b.z; var bw = b.w
            if (cosHalf < 0) {
                cosHalf = -cosHalf; bx = -bx; by = -by; bz = -bz; bw = -bw
            }
            if (cosHalf >= 1.0) return a
            val sinHalfSq = 1.0 - cosHalf * cosHalf
            if (sinHalfSq <= 0.000001) {
                return Quat(
                    a.x + (bx - a.x) * t,
                    a.y + (by - a.y) * t,
                    a.z + (bz - a.z) * t,
                    a.w + (bw - a.w) * t,
                ).normalized()
            }
            val sinHalf = sqrt(sinHalfSq)
            val halfTheta = kotlin.math.atan2(sinHalf, cosHalf)
            val ratioA = sin((1 - t) * halfTheta) / sinHalf
            val ratioB = sin(t * halfTheta) / sinHalf
            return Quat(
                a.x * ratioA + bx * ratioB,
                a.y * ratioA + by * ratioB,
                a.z * ratioA + bz * ratioB,
                a.w * ratioA + bw * ratioB,
            )
        }
    }
}

/** 歌词行（上游 `Line` 中镜台用到的字段）。时间单位为秒。 */
data class DioramaLine(
    val fullText: String,
    val startTime: Double,
    val endTime: Double,
    val songPart: String = "",
    val isChorus: Boolean = false,
    val blockIndex: Int = 0,
    val words: List<DioramaWord> = emptyList(),
)

data class DioramaWord(val text: String, val startTime: Double, val endTime: Double)

/** 每行文字的摆位（上游 `DioramaTextPlacement`）。 */
data class DioramaTextPlacement(
    val offsetR: Double,
    val offsetU: Double,
    val scale: Double,
    val roll: Double,
    val yaw: Double,
    val lookR: Double,
)

enum class DioramaShotKind(val key: String) {
    PUSH_IN("pushIn"),
    PULL_BACK("pullBack"),
    ORBIT("orbit"),
    TRACK("track"),
    CRANE("crane"),
    HOLD("hold"),
    SWELL("swell"),
    SPIRAL("spiral"),
    PENDULUM("pendulum"),
    FLYBY("flyby"),
    ARC("arc"),
    FLOAT("float"),
    GLIDE("glide"),
    ;

    companion object {
        /** 与上游 `SHOT_KINDS` 的顺序一致（加权抽取按此顺序扣减）。 */
        val ALL: List<DioramaShotKind> = listOf(
            PUSH_IN, PULL_BACK, ORBIT, TRACK, CRANE, HOLD, SWELL, SPIRAL, PENDULUM, FLYBY, ARC, FLOAT, GLIDE,
        )
    }
}

enum class DioramaSubMode(val key: String) {
    CALM("calm"),
    NORMAL("normal"),
    CHAOTIC("chaotic"),
    ;

    companion object {
        fun fromKey(key: String?): DioramaSubMode = when (key) {
            "calm" -> CALM
            "chaotic" -> CHAOTIC
            else -> NORMAL
        }
    }
}

data class DioramaMotionParams(
    val moveScale: Double,
    val driftScale: Double,
    val smoothTime: Double,
    val audioLevel: Double,
    val weaveScale: Double,
    val subMode: DioramaSubMode,
)

enum class DioramaGeometryMode(val key: String, val label: String) {
    CLOUDS("clouds", "点云"),
    CORRIDOR("corridor", "长廊"),
    ;

    companion object {
        fun fromKey(key: String?): DioramaGeometryMode = entries.firstOrNull { it.key == key } ?: CLOUDS
    }
}

data class DioramaGeometryVisibility(
    val enabled: Boolean = true,
    val mode: DioramaGeometryMode = DioramaGeometryMode.CLOUDS,
    val strands: Boolean = true,
    val blobs: Boolean = true,
    val ribbons: Boolean = true,
    val rings: Boolean = true,
) {
    companion object {
        val DEFAULT = DioramaGeometryVisibility()
    }
}

/** 镜台的完整调参（上游 `DioramaTuning`，默认值与 `DEFAULT_DIORAMA_TUNING` 一致）。 */
data class DioramaTuning(
    val renderScale: String = "global",
    val renderAntialias: String = "global",
    val cameraSpeed: Double = 1.0,
    val motionAmount: Double = 1.0,
    val audioReactivity: Double = 1.0,
    val geometryVisibility: DioramaGeometryVisibility = DioramaGeometryVisibility.DEFAULT,
    val particleDensity: Int = 576,
    val particleScale: Double = 1.0,
    val particleGlowEnabled: Boolean = true,
    val particleGlowIntensity: Double = 0.65,
    val showParticles: Boolean = true,
    val backgroundParticleCircumference: Int = 28,
    val backgroundParticleRadial: Int = 2,
    val glowEnabled: Boolean = true,
    val glowIntensity: Double = 1.0,
    val soulEnabled: Boolean = true,
    val soulIntensity: Double = 1.0,
    val soulActiveEnabled: Boolean = false,
    val gradientEnabled: Boolean = false,
    val gradientIntensity: Double = 1.0,
    val keywordColoringEnabled: Boolean = true,
) {
    /** 上游 `resolveStoredDioramaTuning` 的夹范围版本。 */
    fun sanitized(): DioramaTuning = copy(
        cameraSpeed = cameraSpeed.coerceIn(0.55, 1.85),
        motionAmount = motionAmount.coerceIn(0.4, 1.6),
        audioReactivity = audioReactivity.coerceIn(0.0, 1.5),
        particleDensity = kotlin.math.round(
            particleDensity.coerceIn(
                DioramaConst.PARTICLE_DENSITY_MIN,
                DioramaConst.PARTICLE_DENSITY_MAX,
            ).toDouble(),
        ).toInt(),
        particleScale = particleScale.coerceIn(
            DioramaConst.PARTICLE_SCALE_MIN,
            DioramaConst.PARTICLE_SCALE_MAX,
        ),
        particleGlowIntensity = particleGlowIntensity.coerceIn(
            DioramaConst.PARTICLE_GLOW_INTENSITY_MIN,
            DioramaConst.PARTICLE_GLOW_INTENSITY_MAX,
        ),
        backgroundParticleCircumference = resolveDioramaMoteCircumference(backgroundParticleCircumference.toDouble()),
        backgroundParticleRadial = resolveDioramaMoteRadial(backgroundParticleRadial.toDouble()),
        glowIntensity = glowIntensity.coerceIn(0.1, 1.5),
        soulIntensity = soulIntensity.coerceIn(0.1, 1.5),
        gradientIntensity = gradientIntensity.coerceIn(0.1, 1.5),
    )

    companion object {
        val DEFAULT = DioramaTuning()
    }
}

/** 上游常量集中处（`cameraPath.ts` / `dioramaSceneConstants.ts` / `types.ts`）。 */
object DioramaConst {
    const val STEP_DISTANCE = 8.0
    const val MAX_YAW = 0.5
    const val MAX_PITCH = 0.32
    const val HERO_DISTANCE = 5.2
    const val CAMERA_LIFT = 0.5
    const val SAFE_FRAME_FRACTION = 0.92
    const val SWAY_AMP = 0.4
    const val LIFT_AMP = 0.4
    const val DIST_AMP = 0.5
    const val SNAP_DISTANCE = 24.0
    const val TEXT_OFFSET_R = 1.8
    const val TEXT_OFFSET_U = 1.2
    const val TEXT_ROLL = 0.2
    const val TEXT_YAW = 0.16
    const val TEXT_LOOK = 1.1
    const val SHAPE_FADE_IN_START = 20.0
    const val SHAPE_FADE_IN_END = 27.0
    const val SHAPE_DISSOLVE_START = 3.0
    const val SHAPE_DISSOLVE_END = 1.2
    const val PARTICLE_AUDIO_SCALE_MAX = 1.44

    const val LINES_AHEAD = 3
    const val LINES_BEHIND = 2
    const val OUTGOING_LINES_BEHIND = 2
    const val OUTGOING_LINES_AHEAD = 1
    const val CORRIDOR_LINES_AHEAD = 7
    const val CORRIDOR_LINES_BEHIND = 6
    const val NEIGHBOR_RASTER_BUDGET = 2

    const val LINE_FONT_SIZE = 0.62
    const val TARGET_FRAME_WIDTH_FRACTION = 0.72
    const val MIN_FIT_SCALE = 0.28
    const val DEG_TO_RAD = Math.PI / 180.0
    const val FOG_NEAR = 12.0
    const val FOG_FAR = 30.0
    const val TEXT_DISSOLVE_START = 2.0
    const val TEXT_DISSOLVE_END = 0.9
    const val TEXT_FADE_IN_START = 32.0
    const val TEXT_FADE_IN_END = 40.0
    const val COLOR_DAMP_RATE = 1.2
    const val ACTIVE_LINE_OPACITY = 0.92
    const val UNSUNG_UNIT_OPACITY = 0.5
    const val UNIT_GLOW_MAX_OPACITY = 0.9
    const val SOUL_MAX_OPACITY = 0.6
    const val SOUL_ACTIVE_LIFT_EM = 0.06
    const val SOUL_DETACH_LIFT_EM = 0.5
    const val SOUL_ACTIVE_SWELL = 0.1
    const val SOUL_DETACH_SWELL = 0.3
    const val SOUL_HANDOFF_SECONDS = 0.5
    const val GRADIENT_HOLD_SECONDS = 0.35
    const val GRADIENT_TRAIL_SECONDS = 1.8

    const val PARTICLE_DENSITY_MIN = 96
    const val PARTICLE_DENSITY_MAX = 1536
    const val PARTICLE_DENSITY_STEP = 24
    const val MOTE_CIRCUMFERENCE_MIN = 4
    const val MOTE_CIRCUMFERENCE_MAX = 48
    const val MOTE_CIRCUMFERENCE_STEP = 2
    const val MOTE_RADIAL_MIN = 1
    const val MOTE_RADIAL_MAX = 4
    const val MOTE_RADIAL_STEP = 1
    const val PARTICLE_SCALE_MIN = 0.65
    const val PARTICLE_SCALE_MAX = 1.6
    const val PARTICLE_SCALE_STEP = 0.05
    const val PARTICLE_GLOW_INTENSITY_MIN = 0.1
    const val PARTICLE_GLOW_INTENSITY_MAX = 1.5
    const val PARTICLE_GLOW_INTENSITY_STEP = 0.05

    const val CLUSTER_COLLISION_LINE_SPAN = 2
    const val MOTE_LINES_BEHIND = 2
    const val MOTE_LINES_AHEAD = 5
    const val MOTE_WINDOW_LINES = MOTE_LINES_BEHIND + MOTE_LINES_AHEAD + 1
    const val MOTE_MAX_POINTS = MOTE_WINDOW_LINES * MOTE_CIRCUMFERENCE_MAX * MOTE_RADIAL_MAX

    const val TRANSITION_DURATION = 3.2
    const val TRANSITION_DISTANCE = 46.0
    const val TRANSITION_BANK = 0.14
    const val TRANSITION_AIM_SWEEP = 0.14

    fun clamp01(value: Double): Double = min(1.0, max(0.0, value))
    fun clamp(value: Double, minValue: Double, maxValue: Double): Double = min(maxValue, max(minValue, value))
    fun smoothstep01(t: Double): Double = t * t * (3.0 - 2.0 * t)
    fun easeInOut(p: Double): Double {
        val c = clamp01(p)
        return c * c * (3.0 - 2.0 * c)
    }

    /** 快起慢落的包络步进（上游 `stepEnvelope`）。 */
    fun stepEnvelope(current: Double, target: Double, attack: Double, release: Double, delta: Double): Double =
        current + (target - current) * (1.0 - kotlin.math.exp(-(if (target > current) attack else release) * delta))

    fun seededUnit(seed: Double): Double {
        val x = sin(seed * 12.9898) * 43758.5453
        return x - floor(x)
    }

    fun hashSeed(seed: String?): Int {
        if (seed.isNullOrEmpty()) return 1
        var hash = 0
        for (char in seed) {
            hash = (hash * 31 + char.code) % 100000
        }
        return if (hash == 0) 1 else hash
    }

    fun hashSeed(seed: Int): Int = seed
}

/** 邻行透明度（上游 `resolveNeighborLineOpacity`）。 */
fun resolveNeighborLineOpacity(offset: Int): Double = when (offset) {
    -1 -> 0.3
    -2 -> 0.1
    1 -> 0.34
    2 -> 0.16
    3 -> 0.06
    else -> 0.0
}

/** 离场走廊行透明度（上游 `resolveOutgoingLineOpacity`）。 */
fun resolveOutgoingLineOpacity(offsetFromOutgoing: Int): Double =
    if (offsetFromOutgoing == 0) 0.7 else if (abs(offsetFromOutgoing) <= 2) 0.45 else 0.25

/** 背景尘埃密度轴夹取（上游 `resolveDioramaMoteCircumference` / `Radial`）。 */
fun resolveDioramaMoteCircumference(requested: Double): Int {
    val value = if (requested.isFinite()) requested else DioramaTuning.DEFAULT.backgroundParticleCircumference.toDouble()
    return kotlin.math.round(
        min(DioramaConst.MOTE_CIRCUMFERENCE_MAX.toDouble(), max(DioramaConst.MOTE_CIRCUMFERENCE_MIN.toDouble(), value)),
    ).toInt()
}

fun resolveDioramaMoteRadial(requested: Double): Int {
    val value = if (requested.isFinite()) requested else DioramaTuning.DEFAULT.backgroundParticleRadial.toDouble()
    return kotlin.math.round(
        min(DioramaConst.MOTE_RADIAL_MAX.toDouble(), max(DioramaConst.MOTE_RADIAL_MIN.toDouble(), value)),
    ).toInt()
}

/** 单位向量线性插值的小工具，供粒子/材质等模块共用。 */
internal fun lerpDouble(a: Double, b: Double, t: Double): Double = a + (b - a) * t

internal fun Double.powInt(exp: Int): Double = this.pow(exp.toDouble())
