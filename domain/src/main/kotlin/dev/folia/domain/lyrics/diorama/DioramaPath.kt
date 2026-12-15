package dev.folia.domain.lyrics.diorama

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

// 上游 cameraPath.ts / dioramaTransition.ts 的纯函数移植。
// 不含任何渲染对象，全部为确定性数学（同一个 seed/行号永远得到同一结果）。

private const val WORLD_UP_X = 0.0
private const val WORLD_UP_Y = 1.0
private const val WORLD_UP_Z = 0.0
private val WORLD_UP = Vec3(0.0, 1.0, 0.0)
private val DEFAULT_FRAME = DioramaFrame(
    position = Vec3(0.0, 0.0, 0.0),
    forward = Vec3(0.0, 0.0, -1.0),
    right = Vec3(1.0, 0.0, 0.0),
    up = Vec3(0.0, 1.0, 0.0),
)

/** Unity 风格临界阻尼 SmoothDamp（上游 `smoothDamp`）。 */
data class SmoothDampValue(val value: Double, val velocity: Double)

fun smoothDamp(current: Double, target: Double, velocity: Double, smoothTime: Double, deltaSeconds: Double): SmoothDampValue {
    val t = max(0.0001, smoothTime)
    val omega = 2.0 / t
    val x = omega * deltaSeconds
    val exp = 1.0 / (1.0 + x + 0.48 * x * x + 0.235 * x * x * x)
    val change = current - target
    val temp = (velocity + omega * change) * deltaSeconds
    val newVelocity = (velocity - omega * temp) * exp
    val value = target + (change + temp) * exp
    return SmoothDampValue(value, newVelocity)
}

/** 透视相机在 `distance` 处的世界半宽（three.js 的 fov 是竖直视场角）。 */
fun frameHalfWidth(distance: Double, verticalFovDeg: Double, aspect: Double): Double =
    distance * tan((verticalFovDeg * DioramaConst.DEG_TO_RAD) / 2.0) * aspect

/** 主题动画强度 + 滑杆 → 运动参数包（上游 `resolveDioramaMotionParams`）。 */
fun resolveDioramaMotionParams(tuning: DioramaTuning?, intensityKey: String?): DioramaMotionParams {
    val t = tuning ?: DioramaTuning.DEFAULT
    val mode = when (intensityKey) {
        "calm" -> DioramaSubMode.CALM
        "chaotic" -> DioramaSubMode.CHAOTIC
        else -> DioramaSubMode.NORMAL
    }
    val presetMove: Double
    val presetDrift: Double
    val presetSmooth: Double
    val presetAudio: Double
    val presetWeave: Double
    when (mode) {
        DioramaSubMode.NORMAL -> {
            presetMove = 1.0; presetDrift = 0.62; presetSmooth = 0.42; presetAudio = 1.0; presetWeave = 1.0
        }
        DioramaSubMode.CALM -> {
            presetMove = 0.6; presetDrift = 0.4; presetSmooth = 0.56; presetAudio = 0.5; presetWeave = 0.5
        }
        DioramaSubMode.CHAOTIC -> {
            presetMove = 1.35; presetDrift = 0.85; presetSmooth = 0.33; presetAudio = 1.35; presetWeave = 1.35
        }
    }
    val motion = DioramaConst.clamp(t.motionAmount, 0.4, 1.6)
    val speed = DioramaConst.clamp(t.cameraSpeed, 0.55, 1.85)
    val audio = DioramaConst.clamp(t.audioReactivity, 0.0, 1.5)
    return DioramaMotionParams(
        moveScale = presetMove * motion,
        driftScale = presetDrift * motion,
        smoothTime = presetSmooth / speed,
        audioLevel = presetAudio * audio,
        weaveScale = presetWeave * motion,
        subMode = mode,
    )
}

/** 整首歌的蜿蜒走廊（上游 `buildDioramaPath`）。 */
fun buildDioramaPath(count: Int, seed: Int): List<DioramaFrame> {
    val base = seed.toDouble()
    val n = max(count, 1)
    val positions = ArrayList<Vec3>(n + 1)
    var pos = Vec3(0.0, 0.0, 0.0)
    for (i in 0..n) {
        positions += pos
        val yaw = DioramaConst.MAX_YAW *
            (sin(i * 0.23 + base * 0.017) * 0.62 + sin(i * 0.11 + base * 0.041 + 1.3) * 0.38)
        val pitch = DioramaConst.MAX_PITCH * sin(i * 0.17 + base * 0.029 + 0.7)
        val cp = cos(pitch)
        val dir = Vec3(sin(yaw) * cp, sin(pitch), -cos(yaw) * cp)
        pos = Vec3(
            pos.x + dir.x * DioramaConst.STEP_DISTANCE,
            pos.y + dir.y * DioramaConst.STEP_DISTANCE,
            pos.z + dir.z * DioramaConst.STEP_DISTANCE,
        )
    }
    val frames = ArrayList<DioramaFrame>(n)
    for (i in 0 until n) {
        val forward = (positions[i + 1] - positions[i]).normalized()
        val right = forward.cross(WORLD_UP).normalized()
        val up = right.cross(forward).normalized()
        frames += DioramaFrame(position = positions[i], forward = forward, right = right, up = up)
    }
    return frames
}

/** 安全取帧（上游 `getFrame`）。 */
fun getFrame(frames: List<DioramaFrame>, index: Int): DioramaFrame {
    if (frames.isEmpty()) return DEFAULT_FRAME
    val i = min(max(index, 0), frames.size - 1)
    return frames.getOrNull(i) ?: DEFAULT_FRAME
}

/** 纯平移走廊到新的世界原点（上游 `translateFrames`）。 */
fun translateFrames(frames: List<DioramaFrame>, offset: Vec3): List<DioramaFrame> =
    frames.map { it.copy(position = it.position + offset) }

/** 在行局部坐标系里合成一个世界点（上游 `composeLocal`）。 */
fun composeLocal(frame: DioramaFrame, right: Double, up: Double, depth: Double): Vec3 = Vec3(
    frame.position.x + frame.right.x * right + frame.up.x * up + frame.forward.x * depth,
    frame.position.y + frame.right.y * right + frame.up.y * up + frame.forward.y * depth,
    frame.position.z + frame.right.z * right + frame.up.z * up + frame.forward.z * depth,
)

/** 镜头跟唱字幕的横向饱和跟随（上游 `resolveReadHeadTruck`）。 */
fun resolveReadHeadTruck(wordProgress: Double, trackWidth: Double, visibleHalfWidth: Double): Double {
    if (trackWidth <= 0.0) return 0.0
    val wordOffset = (DioramaConst.clamp01(wordProgress) - 0.5) * trackWidth
    val allowed = max(abs(visibleHalfWidth - trackWidth / 2.0), 0.001)
    return allowed * kotlin.math.tanh(wordOffset / allowed)
}

/** 每行文字摆位（上游 `getDioramaTextPlacement`）。 */
fun getDioramaTextPlacement(lineIndex: Int, seed: Int, weave: Double = 1.0): DioramaTextPlacement {
    val base = seed.toDouble()
    val i = max(lineIndex, 0)
    val jitterR = (DioramaConst.seededUnit(base + i * 11 + 2) - 0.5) * 0.6
    val jitterU = (DioramaConst.seededUnit(base + i * 11 + 4) - 0.5) * 0.6
    val wanderR = sin(i * 0.47 + base * 0.019) * 0.7 + jitterR
    val wanderU = sin(i * 0.29 + base * 0.027 + 0.9) * 0.7 + jitterU
    return DioramaTextPlacement(
        offsetR = wanderR * DioramaConst.TEXT_OFFSET_R * weave,
        offsetU = wanderU * DioramaConst.TEXT_OFFSET_U * weave,
        scale = 0.82 + DioramaConst.seededUnit(base + i * 11 + 5) * 0.46,
        roll = (DioramaConst.seededUnit(base + i * 11 + 6) - 0.5) * 2.0 * DioramaConst.TEXT_ROLL * weave,
        yaw = (DioramaConst.seededUnit(base + i * 11 + 7) - 0.5) * 2.0 * DioramaConst.TEXT_YAW * weave,
        lookR = (DioramaConst.seededUnit(base + i * 11 + 8) - 0.5) * 2.0 * DioramaConst.TEXT_LOOK * weave,
    )
}

// ─── 镜头语言 ────────────────────────────────────────────────────────────────

private val CHORUS_PART = Regex("chorus|hook|refrain|drop", RegexOption.IGNORE_CASE)

/** 一行镜头的左右手性（上游 `getShotDir`）。 */
fun getShotDir(lineIndex: Int, seed: Int): Int =
    if (DioramaConst.seededUnit(seed.toDouble() + lineIndex * 7 + 3) < 0.5) -1 else 1

private data class LineNoteProfile(val maxNote: Double, val avgNote: Double, val noteCount: Int)

private fun getLineNoteProfile(line: DioramaLine?): LineNoteProfile {
    var maxNote = 0.0
    var sum = 0.0
    var noteCount = 0
    for (word in line?.words ?: emptyList()) {
        val d = word.endTime - word.startTime
        if (d > 0) {
            maxNote = max(maxNote, d)
            sum += d
            noteCount += 1
        }
    }
    return LineNoteProfile(maxNote, if (noteCount > 0) sum / noteCount else 0.0, noteCount)
}

private fun computeShotWeights(lineIndex: Int, lines: List<DioramaLine>, subMode: DioramaSubMode): Map<DioramaShotKind, Double> {
    val line = lines.getOrNull(lineIndex)
    val prev = if (lineIndex > 0) lines.getOrNull(lineIndex - 1) else null
    val wordCount = line?.words?.size ?: 0
    val isChorus = (line?.isChorus ?: false) || CHORUS_PART.containsMatchIn(line?.songPart ?: "")
    val sectionStart = line != null && prev != null &&
        (line.blockIndex != prev.blockIndex || (line.songPart) != (prev.songPart))
    val (maxNote, avgNote, noteCount) = getLineNoteProfile(line)
    val hasLongNote = maxNote >= 1.3
    val staccato = noteCount >= 4 && avgNote > 0.0 && avgNote <= 0.34

    val w = LinkedHashMap<DioramaShotKind, Double>()
    w[DioramaShotKind.PUSH_IN] = 1.0
    w[DioramaShotKind.PULL_BACK] = 1.0
    w[DioramaShotKind.ORBIT] = 1.0
    w[DioramaShotKind.TRACK] = 1.0
    w[DioramaShotKind.CRANE] = 1.0
    w[DioramaShotKind.HOLD] = 1.0
    w[DioramaShotKind.SWELL] = 0.85
    w[DioramaShotKind.SPIRAL] = 0.9
    w[DioramaShotKind.PENDULUM] = 1.0
    w[DioramaShotKind.FLYBY] = 0.9
    w[DioramaShotKind.ARC] = 1.0
    w[DioramaShotKind.FLOAT] = 0.9
    w[DioramaShotKind.GLIDE] = 1.0

    fun add(kind: DioramaShotKind, delta: Double) {
        w[kind] = (w[kind] ?: 0.0) + delta
    }

    if (isChorus) {
        add(DioramaShotKind.ORBIT, 2.4)
        add(DioramaShotKind.PUSH_IN, 1.8)
        add(DioramaShotKind.SPIRAL, 1.2)
        add(DioramaShotKind.CRANE, 0.8)
        add(DioramaShotKind.FLYBY, 0.6)
        add(DioramaShotKind.ARC, 1.0)
        add(DioramaShotKind.GLIDE, 0.6)
        add(DioramaShotKind.HOLD, -0.6)
        add(DioramaShotKind.TRACK, -0.2)
    } else {
        add(DioramaShotKind.TRACK, 1.1)
        add(DioramaShotKind.CRANE, 0.9)
        add(DioramaShotKind.HOLD, 0.9)
        add(DioramaShotKind.PENDULUM, 0.8)
        add(DioramaShotKind.FLOAT, 0.8)
        add(DioramaShotKind.GLIDE, 0.6)
        add(DioramaShotKind.ARC, 0.4)
    }
    if (wordCount >= 8) {
        add(DioramaShotKind.TRACK, 1.6)
        add(DioramaShotKind.PULL_BACK, 1.0)
        add(DioramaShotKind.ORBIT, -0.4)
        add(DioramaShotKind.PUSH_IN, -0.3)
    } else if (wordCount <= 3) {
        add(DioramaShotKind.PUSH_IN, 1.4)
        add(DioramaShotKind.ORBIT, 0.9)
        add(DioramaShotKind.HOLD, 0.5)
        add(DioramaShotKind.TRACK, -0.8)
    }
    if (sectionStart) {
        add(DioramaShotKind.PULL_BACK, 2.2)
        add(DioramaShotKind.CRANE, 1.4)
        add(DioramaShotKind.GLIDE, 1.0)
        add(DioramaShotKind.PUSH_IN, -0.4)
    }
    if (hasLongNote) {
        add(DioramaShotKind.SWELL, 2.4)
        add(DioramaShotKind.SPIRAL, 1.0)
        add(DioramaShotKind.FLOAT, 1.2)
        add(DioramaShotKind.PENDULUM, 0.6)
        add(DioramaShotKind.ORBIT, 0.8)
        add(DioramaShotKind.ARC, 0.6)
        add(DioramaShotKind.HOLD, 0.3)
        add(DioramaShotKind.TRACK, -0.5)
    }
    if (staccato) {
        add(DioramaShotKind.TRACK, 1.4)
        add(DioramaShotKind.FLYBY, 1.5)
        add(DioramaShotKind.PUSH_IN, 0.8)
        add(DioramaShotKind.SWELL, -1.6)
        add(DioramaShotKind.HOLD, -0.8)
        add(DioramaShotKind.CRANE, -0.4)
    }

    if (subMode == DioramaSubMode.CALM) {
        add(DioramaShotKind.HOLD, 1.4)
        add(DioramaShotKind.FLOAT, 1.3)
        add(DioramaShotKind.SWELL, 0.9)
        add(DioramaShotKind.GLIDE, 0.8)
        add(DioramaShotKind.ARC, 0.5)
        add(DioramaShotKind.CRANE, 0.4)
        w[DioramaShotKind.ORBIT] = w.getValue(DioramaShotKind.ORBIT) * 0.4
        w[DioramaShotKind.SPIRAL] = w.getValue(DioramaShotKind.SPIRAL) * 0.35
        w[DioramaShotKind.FLYBY] = w.getValue(DioramaShotKind.FLYBY) * 0.3
        w[DioramaShotKind.PENDULUM] = w.getValue(DioramaShotKind.PENDULUM) * 0.5
        w[DioramaShotKind.PUSH_IN] = w.getValue(DioramaShotKind.PUSH_IN) * 0.7
    } else if (subMode == DioramaSubMode.CHAOTIC) {
        add(DioramaShotKind.ORBIT, 1.3)
        add(DioramaShotKind.SPIRAL, 1.3)
        add(DioramaShotKind.FLYBY, 1.2)
        add(DioramaShotKind.PENDULUM, 1.0)
        add(DioramaShotKind.PUSH_IN, 0.8)
        add(DioramaShotKind.ARC, 0.6)
        add(DioramaShotKind.CRANE, 0.4)
        w[DioramaShotKind.HOLD] = w.getValue(DioramaShotKind.HOLD) * 0.35
        w[DioramaShotKind.FLOAT] = w.getValue(DioramaShotKind.FLOAT) * 0.55
        w[DioramaShotKind.SWELL] = w.getValue(DioramaShotKind.SWELL) * 0.7
    }

    DioramaShotKind.ALL.forEach { key -> w[key] = max(0.05, w[key] ?: 0.05) }
    return w
}

private fun weightedPickShot(weights: Map<DioramaShotKind, Double>, u: Double): DioramaShotKind {
    val total = DioramaShotKind.ALL.sumOf { weights[it] ?: 0.0 }
    var acc = DioramaConst.clamp01(u) * total
    for (k in DioramaShotKind.ALL) {
        acc -= weights[k] ?: 0.0
        if (acc <= 0.0) return k
    }
    return DioramaShotKind.HOLD
}

private fun basePickShot(lineIndex: Int, lines: List<DioramaLine>, seed: Int, subMode: DioramaSubMode): DioramaShotKind {
    if (lines.getOrNull(lineIndex) == null) return DioramaShotKind.HOLD
    val u = DioramaConst.seededUnit(seed.toDouble() + lineIndex * 101 + 7)
    return weightedPickShot(computeShotWeights(lineIndex, lines, subMode), u)
}

/** 一行的镜头原型（上游 `getDioramaShot`）：加权抽取 + 与前三行去重。 */
fun getDioramaShot(lineIndex: Int, lines: List<DioramaLine>, seed: Int, subMode: DioramaSubMode = DioramaSubMode.NORMAL): DioramaShotKind {
    val pick = basePickShot(lineIndex, lines, seed, subMode)
    val prev1 = if (lineIndex > 0) basePickShot(lineIndex - 1, lines, seed, subMode) else null
    val prev2 = if (lineIndex > 1) basePickShot(lineIndex - 2, lines, seed, subMode) else null
    if (pick == prev1 || pick == prev2) {
        val others = DioramaShotKind.ALL.filter { it != pick && it != prev1 && it != prev2 }
        val pool = if (others.isNotEmpty()) others else DioramaShotKind.ALL.filter { it != pick }
        val alt = DioramaConst.seededUnit(seed.toDouble() + lineIndex * 53 + 19)
        return pool[(kotlin.math.floor(DioramaConst.clamp01(alt) * pool.size).toInt()) % pool.size]
    }
    return pick
}

data class DioramaShotOffset(val right: Double, val up: Double, val back: Double)

data class DioramaShotContext(
    val progress: Double,
    val wordProgress: Double,
    val hero: Double,
    val lift: Double,
    val seed: Int,
    val lineIndex: Int,
    val moveScale: Double,
)

/** 镜头原型 + 进度 → 行局部坐标系里的相机偏移（上游 `resolveShotOffset`）。 */
fun resolveShotOffset(kind: DioramaShotKind, ctx: DioramaShotContext): DioramaShotOffset {
    val hero = ctx.hero
    val lift = ctx.lift
    val e = DioramaConst.easeInOut(ctx.progress)
    val dir = getShotDir(ctx.lineIndex, ctx.seed)
    var right = 0.0
    var up = lift
    var back = hero
    when (kind) {
        DioramaShotKind.PUSH_IN -> {
            back = hero * (1.5 - 0.8 * e)
            up = lift * (1.2 - 0.5 * e) + 0.15
        }
        DioramaShotKind.PULL_BACK -> {
            back = hero * (0.85 + 1.15 * e)
            up = lift + 1.7 * e
        }
        DioramaShotKind.ORBIT -> {
            val theta = dir * 0.55 * (2 * e - 1)
            right = hero * sin(theta)
            back = hero * cos(theta)
            up = lift + 0.4
        }
        DioramaShotKind.TRACK -> {
            right = dir * hero * 0.34 * sin(Math.PI * DioramaConst.clamp01(ctx.wordProgress))
            back = hero * 1.06
            up = lift + 0.12
        }
        DioramaShotKind.CRANE -> {
            val from = if (dir > 0) -1.5 else 2.4
            val to = if (dir > 0) 2.4 else -1.4
            up = from + (to - from) * e
            back = hero * 1.05
        }
        DioramaShotKind.SWELL -> {
            val theta = dir * 0.4 * e
            right = hero * sin(theta) * 1.1
            back = hero * (1.0 + 0.35 * e)
            up = lift + 1.2 * e + 0.3
        }
        DioramaShotKind.SPIRAL -> {
            val theta = dir * 0.7 * (2 * e - 1)
            right = hero * sin(theta) * 0.85
            back = hero * (1.05 - 0.1 * e)
            up = lift - 0.8 + 2.4 * e
        }
        DioramaShotKind.PENDULUM -> {
            right = dir * hero * 0.45 * (2 * e - 1)
            up = lift + 0.9 - 0.9 * sin(Math.PI * e)
            back = hero * 1.02
        }
        DioramaShotKind.FLYBY -> {
            right = dir * hero * (0.7 - 1.4 * e)
            back = hero * (0.78 + 0.12 * sin(Math.PI * e))
            up = lift + 0.05
        }
        DioramaShotKind.ARC -> {
            val theta = dir * 0.5 * sin(Math.PI * e)
            right = hero * sin(theta) * 1.3
            back = hero * (1.05 + 0.12 * (1 - cos(theta)))
            up = lift + 0.5 * sin(Math.PI * e)
        }
        DioramaShotKind.FLOAT -> {
            right = dir * hero * 0.16 * sin(e * Math.PI * 2)
            up = lift + 0.6 + 0.5 * sin(e * Math.PI * 2 + 1.0)
            back = hero * (1.05 + 0.06 * sin(e * Math.PI))
        }
        DioramaShotKind.GLIDE -> {
            right = dir * hero * 0.22 * e
            up = lift + 1.4 * e
            back = hero * (1.15 - 0.25 * e)
        }
        DioramaShotKind.HOLD -> {
            up = lift + 0.3 * sin(ctx.progress * Math.PI)
            back = hero
        }
    }
    val m = ctx.moveScale
    return DioramaShotOffset(
        right = right * m,
        up = lift + (up - lift) * m,
        back = hero + (back - hero) * m,
    )
}

/** 长间奏里读句构图逐步释放（上游 `resolveHoldSettle`）。 */
fun resolveHoldSettle(secondsHeld: Double): Double {
    val t = DioramaConst.clamp01((secondsHeld - 3.0) / 5.0)
    return 1.0 - t * t * (3.0 - 2.0 * t)
}

data class DioramaCameraDrift(val swayX: Double, val swayY: Double, val lift: Double, val dist: Double)

/** 手持呼吸般的缓慢漂移（上游 `resolveCameraDrift`）。 */
fun resolveCameraDrift(time: Double, seed: Int, scale: Double): DioramaCameraDrift {
    val ph = seed.toDouble() * 0.017
    return DioramaCameraDrift(
        swayX = (sin(time * 0.11 + ph) * 0.6 + sin(time * 0.047 + ph * 1.7) * 0.4) * DioramaConst.SWAY_AMP * scale,
        swayY = sin(time * 0.09 + ph * 0.7) * DioramaConst.SWAY_AMP * 0.5 * scale,
        lift = (sin(time * 0.13 + ph * 1.3) * 0.6 + sin(time * 0.061 + ph * 2.1) * 0.4) * DioramaConst.LIFT_AMP * scale,
        dist = sin(time * 0.05 + ph * 1.1) * DioramaConst.DIST_AMP * scale,
    )
}

// ─── 程序化几何装置 ───────────────────────────────────────────────────────────

enum class DioramaShapeKind(val key: String) {
    BOX("box"),
    SPHERE("sphere"),
    CONE("cone"),
    TORUS("torus"),
}

/** 一个程序化几何件（上游 `DioramaShapePlacement`）。 */
data class DioramaShapePlacement(
    val kind: DioramaShapeKind,
    val position: Vec3,
    val scale: Double,
    val stretchY: Double,
    val upright: Boolean,
    val spinSpeed: Double,
    val colorSlot: Int,
    val layer: String,
)

private data class FormationSpec(
    val kind: DioramaShapeKind,
    var r: Double,
    var u: Double,
    var d: Double,
    val scale: Double,
    val stretchY: Double,
    val upright: Boolean,
    val colorSlot: Int?,
)

fun dioramaFamilyRadius(kind: DioramaShapeKind): Double = when (kind) {
    DioramaShapeKind.BOX -> 0.5
    DioramaShapeKind.SPHERE -> 0.74
    DioramaShapeKind.CONE -> 0.68
    DioramaShapeKind.TORUS -> 0.9
}

private fun specClearanceRadius(spec: FormationSpec): Double =
    spec.scale * max(dioramaFamilyRadius(spec.kind), spec.stretchY * 0.55)

private fun separateSpecs(specs: List<FormationSpec>) {
    for (iter in 0 until 6) {
        for (a in specs.indices) {
            for (b in a + 1 until specs.size) {
                val A = specs[a]
                val B = specs[b]
                val minDist = (specClearanceRadius(A) + specClearanceRadius(B)) * 1.3
                var dr = B.r - A.r
                var du = B.u - A.u
                var dd = B.d - A.d
                var dist = hypot(hypot(dr, du), dd)
                if (dist >= minDist) continue
                if (dist < 0.001) {
                    dr = 1.0; du = 0.5; dd = 0.25
                    dist = hypot(hypot(dr, du), dd)
                }
                val push = (minDist - dist) / 2.0 / dist
                A.r -= dr * push
                A.u -= du * push
                A.d -= dd * push
                B.r += dr * push
                B.u += du * push
                B.d += dd * push
            }
        }
    }
    specs.forEach { s -> s.d = max(s.d, 1.0) }
}

private const val TEXT_CLEAR_LATERAL = 5.2
private const val TEXT_CLEAR_VERTICAL = 1.4

private fun enforceTextClearance(specs: List<FormationSpec>) {
    specs.forEachIndexed { i, s ->
        val radius = specClearanceRadius(s) * DioramaConst.PARTICLE_AUDIO_SCALE_MAX
        if (abs(s.u) - radius < TEXT_CLEAR_VERTICAL && abs(s.r) - radius < TEXT_CLEAR_LATERAL) {
            val side = if (s.r == 0.0) (if (i % 2 == 0) 1.0 else -1.0) else kotlin.math.sign(s.r)
            s.r = side * (TEXT_CLEAR_LATERAL + radius + 0.35)
        }
    }
}

private fun enforceRailClearance(specs: List<FormationSpec>) {
    specs.forEachIndexed { i, s ->
        val radius = specClearanceRadius(s) * DioramaConst.PARTICLE_AUDIO_SCALE_MAX
        val minimum = 2.8 + radius
        val distance = hypot(s.r, s.u)
        if (distance >= minimum) return@forEachIndexed
        val fallbackAngle = (if (i % 2 == 0) 1.0 else -1.0) * Math.PI * 0.16
        val directionR = if (distance > 0.001) s.r / distance else cos(fallbackAngle)
        val directionU = if (distance > 0.001) s.u / distance else sin(fallbackAngle)
        s.r = directionR * minimum
        s.u = directionU * minimum
    }
}

/** 按镜头原型长出一行的几何装置（上游 `buildFormation`）。 */
fun buildFormation(
    lineIndex: Int,
    seed: Int,
    shot: DioramaShotKind,
    frame: DioramaFrame,
    placement: DioramaTextPlacement,
    volumeScale: Double = 1.0,
): List<DioramaShapePlacement> {
    val salt = seed.toDouble() + lineIndex * 97
    fun rnd(k: Int): Double = DioramaConst.seededUnit(salt + k)
    val dir = getShotDir(lineIndex, seed)
    val specs = ArrayList<FormationSpec>()
    val safeVolumeScale = min(1.6, max(0.65, volumeScale))
    fun add(
        kind: DioramaShapeKind,
        r: Double,
        u: Double,
        d: Double,
        scale: Double,
        stretchY: Double = 1.0,
        colorSlot: Int? = null,
    ) {
        specs += FormationSpec(kind, r, u, d, scale * safeVolumeScale, stretchY, stretchY > 1.2, colorSlot)
    }
    fun addPair(
        kind: DioramaShapeKind,
        lateral: Double,
        u: Double,
        d: Double,
        scale: Double,
        stretchY: Double = 1.0,
        colorSlot: Int = 0,
    ) {
        add(kind, -abs(lateral), u, d, scale, stretchY, colorSlot)
        add(kind, abs(lateral), u, d, scale, stretchY, colorSlot)
    }

    when (shot) {
        DioramaShotKind.ORBIT -> {
            val count = 6
            val radius = 4.4 + rnd(1) * 0.6
            for (j in 0 until count) {
                val a = (j.toDouble() / count) * Math.PI * 2 + rnd(2) * 0.6
                add(
                    if (j == 0) DioramaShapeKind.TORUS else DioramaShapeKind.SPHERE,
                    cos(a) * radius, sin(a) * radius,
                    0.6 + rnd(10 + j) * 1.4,
                    0.42 + rnd(20 + j) * 0.32,
                )
            }
        }
        DioramaShotKind.PUSH_IN -> {
            val gate = 4.3 + rnd(1) * 0.5
            listOf(-1.0, 1.0).forEachIndexed { idx, side ->
                add(DioramaShapeKind.BOX, side * gate, -0.6, 0.5 + rnd(idx) * 0.5, 0.55 + rnd(2 + idx) * 0.2, 2.8 + rnd(6 + idx) * 0.8)
                add(
                    DioramaShapeKind.BOX, side * (gate + 1.6), 0.6, 4.5 + rnd(3 + idx) * 2.0,
                    0.7 + rnd(4 + idx) * 0.3, 3.4,
                )
            }
        }
        DioramaShotKind.TRACK -> {
            for (si in 0 until 2) {
                val side = if (si == 0) -1.0 else 1.0
                for (j in 0 until 3) {
                    add(
                        DioramaShapeKind.BOX,
                        side * (4.2 + rnd(si * 5 + j) * 0.4),
                        -0.4 + (rnd(si * 7 + j) - 0.5) * 0.6,
                        0.5 + j * 2.4,
                        0.5 + rnd(si * 3 + j) * 0.15,
                        2.6 + rnd(si + j) * 0.6,
                    )
                }
            }
        }
        DioramaShotKind.CRANE -> {
            val count = 5
            val radius = 3.6 + rnd(1) * 0.5
            for (j in 0 until count) {
                val a = Math.PI * (0.15 + 0.7 * (j.toDouble() / (count - 1)))
                add(
                    DioramaShapeKind.BOX,
                    cos(a) * radius,
                    abs(sin(a)) * radius + 1.2,
                    0.6 + rnd(30 + j) * 0.8,
                    0.45 + rnd(40 + j) * 0.25,
                    1.4,
                )
            }
        }
        DioramaShotKind.SWELL -> {
            val lat = 4.2 + rnd(2) * 0.5
            for (j in 0 until 2) {
                addPair(DioramaShapeKind.BOX, lat, -1.5 + j * 2.1, 1.0 + j * 1.2, 0.48 - j * 0.06, 1.45, j % 2)
            }
            addPair(DioramaShapeKind.SPHERE, lat, 2.65, 3.4, 0.5, 1.0, 0)
        }
        DioramaShotKind.SPIRAL -> {
            val count = 7
            val radius = 4.3
            for (j in 0 until count) {
                val frac = j.toDouble() / (count - 1)
                val a = dir * frac * Math.PI * 2.2 + rnd(1) * 0.5
                add(
                    DioramaShapeKind.SPHERE,
                    cos(a) * radius,
                    -2.2 + frac * 5.2,
                    0.5 + frac * 2.2,
                    0.32 + rnd(20 + j) * 0.2,
                )
            }
        }
        DioramaShotKind.PENDULUM -> {
            for (j in 0 until 4) {
                add(
                    DioramaShapeKind.BOX,
                    -3.9 + j * 2.6 + (rnd(j) - 0.5) * 0.5,
                    3.0 + rnd(j * 2) * 1.2,
                    0.5 + rnd(j * 3) * 1.2,
                    0.3 + rnd(j * 4) * 0.12,
                    2.2 + rnd(j * 5) * 0.8,
                )
            }
        }
        DioramaShotKind.FLYBY -> {
            for (j in 0 until 3) {
                addPair(
                    DioramaShapeKind.BOX,
                    4.25 + rnd(j) * 0.25,
                    -0.45 + j * 0.45,
                    1.0 + j * 2.1,
                    0.42 + rnd(j * 3) * 0.1,
                    2.2,
                    j % 2,
                )
            }
        }
        DioramaShotKind.PULL_BACK -> {
            addPair(DioramaShapeKind.SPHERE, 5.8 + rnd(9) * 0.5, 1.25, 6.8 + rnd(11), 1.25 + rnd(12) * 0.25, 1.0, 0)
            for (j in 0 until 2) {
                addPair(
                    if (j == 0) DioramaShapeKind.BOX else DioramaShapeKind.CONE,
                    4.4 + j * 1.15,
                    -1.4 + j * 2.2,
                    2.2 + j * 2.1,
                    0.58 + rnd(j * 4) * 0.18,
                    if (j == 0) 1.5 else 1.0,
                    1,
                )
            }
        }
        DioramaShotKind.ARC -> {
            val count = 5
            val radius = 5.2 + rnd(1) * 0.6
            for (j in 0 until count) {
                val a = (-0.5 + j.toDouble() / (count - 1)) * 1.5 * dir
                add(
                    if (j == count / 2) DioramaShapeKind.TORUS else DioramaShapeKind.SPHERE,
                    sin(a) * radius,
                    0.3 + cos(a) * 0.7,
                    1.0 + rnd(20 + j) * 1.6,
                    0.45 + rnd(30 + j) * 0.32,
                )
            }
        }
        DioramaShotKind.FLOAT -> {
            for (j in 0 until 3) {
                addPair(
                    DioramaShapeKind.SPHERE,
                    4.1 + j * 0.85,
                    -1.2 + j * 1.35,
                    1.2 + j * 1.55,
                    0.42 + rnd(j * 4) * 0.22,
                    1.0,
                    j % 2,
                )
            }
        }
        DioramaShotKind.GLIDE -> {
            for (j in 0 until 3) {
                addPair(
                    DioramaShapeKind.BOX,
                    4.25 + rnd(j) * 0.3,
                    -1.5 + j * 1.7,
                    1.0 + j * 1.7,
                    0.46 + rnd(j * 2) * 0.12,
                    1.85,
                    j % 2,
                )
            }
        }
        DioramaShotKind.HOLD -> {
            addPair(DioramaShapeKind.TORUS, 5.6, 1.55, 7.2 + rnd(1), 1.05 + rnd(2) * 0.2, 1.0, 0)
            addPair(DioramaShapeKind.SPHERE, 4.45, -1.1, 2.1 + rnd(4), 0.58 + rnd(5) * 0.16, 1.0, 1)
        }
    }

    enforceRailClearance(specs)
    enforceTextClearance(specs)
    separateSpecs(specs)
    enforceRailClearance(specs)
    enforceTextClearance(specs)

    return specs.mapIndexed { j, s ->
        DioramaShapePlacement(
            kind = s.kind,
            position = composeLocal(frame, placement.offsetR + s.r, placement.offsetU + s.u, s.d),
            scale = s.scale,
            stretchY = s.stretchY,
            upright = s.upright,
            spinSpeed = 0.04 + rnd(j * 13 + 5) * 0.1,
            colorSlot = s.colorSlot ?: (j % 2),
            layer = if (s.d > 3.5) "far" else "near",
        )
    }
}

/** 形状按相机距离的生命周期透明度（上游 `resolveShapeLifeOpacity`）。 */
fun resolveShapeLifeOpacity(distanceToCamera: Double): Double {
    val farT = DioramaConst.clamp01(
        (DioramaConst.SHAPE_FADE_IN_END - distanceToCamera) /
            (DioramaConst.SHAPE_FADE_IN_END - DioramaConst.SHAPE_FADE_IN_START),
    )
    val nearT = DioramaConst.clamp01(
        (distanceToCamera - DioramaConst.SHAPE_DISSOLVE_END) /
            (DioramaConst.SHAPE_DISSOLVE_START - DioramaConst.SHAPE_DISSOLVE_END),
    )
    val farS = farT * farT * (3.0 - 2.0 * farT)
    val nearS = nearT * nearT * (3.0 - 2.0 * nearT)
    return farS * nearS
}

// ─── 切歌 / 循环转场 ──────────────────────────────────────────────────────────

/** 转场飞行方向在水平面上的单位垂直向量（上游 `flightPerp`）。 */
fun flightPerp(from: Vec3, to: Vec3): Vec3 {
    val perp = Vec3(to.z - from.z, 0.0, -(to.x - from.x))
    val l = perp.length()
    return if (l < 1e-3) Vec3(1.0, 0.0, 0.0) else Vec3(perp.x / l, perp.y / l, perp.z / l)
}

/** 每次转场随机（种子确定）的弧线侧向（上游 `flightSide`）。 */
fun flightSide(seed: Int, epoch: Int): Int =
    if (DioramaConst.seededUnit(seed.toDouble() + epoch * 17) < 0.5) -1 else 1

private fun scaleToVec(a: Vec3, target: Double): Vec3 {
    val l = a.length().let { if (it == 0.0) 1.0 else it }
    return Vec3((a.x / l) * target, (a.y / l) * target, (a.z / l) * target)
}

/** 下一首走廊的出生偏移（上游 `pickTransitionOffset`）。 */
fun pickTransitionOffset(seed: Int, epoch: Int): Vec3 {
    val base = seed.toDouble() + epoch * 131
    val azimuth = DioramaConst.seededUnit(base + 1) * Math.PI * 2
    val elevation = (DioramaConst.seededUnit(base + 2) - 0.35) * 1.3
    val ce = cos(elevation)
    val dir = Vec3(
        sin(azimuth) * ce,
        sin(elevation),
        -abs(cos(azimuth) * ce) - 0.35,
    )
    return scaleToVec(dir, DioramaConst.TRANSITION_DISTANCE)
}

/** 更平滑的缓动（上游 `transitionEase`：smootherstep）。 */
fun transitionEase(t: Double): Double {
    val c = min(1.0, max(0.0, t))
    return c * c * c * (c * (c * 6 - 15) + 10)
}

/** 弧线二次贝塞尔控制点（上游 `bezierControl`）。 */
fun bezierControl(from: Vec3, to: Vec3, seed: Int, epoch: Int): Vec3 {
    val mid = Vec3((from.x + to.x) / 2, (from.y + to.y) / 2, (from.z + to.z) / 2)
    val flightLen = (to - from).length().let { if (it == 0.0) 1.0 else it }
    val perp = flightPerp(from, to)
    val side = flightSide(seed, epoch).toDouble()
    val bow = flightLen * 0.32
    return Vec3(
        mid.x + perp.x * bow * side,
        mid.y + bow * 0.55,
        mid.z + perp.z * bow * side,
    )
}

/** 二次贝塞尔曲线取点（上游 `bezierArc`）。 */
fun bezierArc(from: Vec3, control: Vec3, to: Vec3, t: Double): Vec3 {
    val mt = 1 - t
    val a = mt * mt
    val b = 2 * mt * t
    val c = t * t
    return Vec3(
        a * from.x + b * control.x + c * to.x,
        a * from.y + b * control.y + c * to.y,
        a * from.z + b * control.z + c * to.z,
    )
}
