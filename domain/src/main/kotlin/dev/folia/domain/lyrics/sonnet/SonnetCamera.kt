package dev.folia.domain.lyrics.sonnet

import dev.folia.domain.lyrics.hanabi.HanabiRandom
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 商籁镜头与逐字运动的时间求值，逐公式移植自上游：
 * `sonnetMotion.ts`（镜头路径、间隙漂移、呼吸、焦点权重/平滑、缓动）、
 * `sonnetShotFrame.ts`（容器 position/pivot/scale/rotation、逐字入场）、
 * `sonnetCameraTracking.ts`（焦点插值）。
 *
 * 全部是绝对时间的纯函数：seek 与连续播放得到同一帧。
 */
object SonnetCamera {

    // ─── 缓动 ────────────────────────────────────────────────────

    fun clamp01(value: Double): Double = min(1.0, max(0.0, value))

    private fun cubicCoordinate(point1: Double, point2: Double, time: Double): Double {
        val inverse = 1 - time
        return 3 * inverse * inverse * time * point1 +
            3 * inverse * time * time * point2 +
            time * time * time
    }

    private fun resolveCubicBezier(x1: Double, y1: Double, x2: Double, y2: Double, value: Double): Double {
        val target = clamp01(value)
        if (target == 0.0 || target == 1.0) return target
        var low = 0.0
        var high = 1.0
        var parameter = target
        repeat(12) {
            val x = cubicCoordinate(x1, x2, parameter)
            if (x < target) low = parameter else high = parameter
            parameter = (low + high) / 2
        }
        return cubicCoordinate(y1, y2, parameter)
    }

    fun easeInOut(value: Double): Double = resolveCubicBezier(0.65, 0.0, 0.35, 1.0, value)
    fun easeEnter(value: Double): Double = resolveCubicBezier(0.22, 1.0, 0.36, 1.0, value)
    fun easeExpoOut(value: Double): Double = if (value == 1.0) 1.0 else 1.0 - 2.0.pow(-10 * value)

    /** 主题动画强度 → 上游 `resolveSonnetAnimationScale`（calm .65 / normal 1 / chaotic 1.35）。 */
    fun animationScale(intensity: Double): Double = when {
        intensity < 0.8 -> 0.65
        intensity > 1.2 -> 1.35
        else -> 1.0
    }

    // ─── 镜头 ────────────────────────────────────────────────────

    fun shotProgress(shot: SonnetShot, time: Double): Double =
        clamp01((time - shot.start) / max(shot.end - shot.start, 0.001))

    private fun shotPathProgress(kind: SonnetShotKind, progress: Double): Double {
        val linear = clamp01(progress)
        if (kind == SonnetShotKind.TRACKING_RIBBON || kind == SonnetShotKind.FRAGMENT_COLLAGE ||
            kind == SonnetShotKind.QUIET_TABLEAU || kind == SonnetShotKind.POSTER_BLOCKS
        ) {
            return linear * 0.55 + easeInOut(linear) * 0.45
        }
        if (linear < 0.18) return easeExpoOut(linear / 0.18) * 0.22
        if (linear < 0.78) return 0.22 + ((linear - 0.18) / 0.6) * 0.56
        val settle = (linear - 0.78) / 0.22
        return 0.78 + (1 - (1 - settle) * (1 - settle)) * 0.22
    }

    /** 上游 `resolveShotMotionFrame` 的七种路径。 */
    fun shotMotionFrame(kind: SonnetShotKind, progress: Double): SonnetShotFrame {
        val linear = clamp01(progress)
        val eased = shotPathProgress(kind, linear)
        val x: Double
        val y: Double
        val scale: Double
        val rotation: Double
        when (kind) {
            SonnetShotKind.EDITORIAL_COLUMN -> {
                x = -0.055 + eased * 0.095
                y = 0.025 - eased * 0.04
                scale = 0.98 + eased * 0.07
                rotation = -0.006 + eased * 0.01
            }
            SonnetShotKind.TYPE_IMPACT -> {
                x = -0.035 + eased * 0.07
                y = 0.018 - eased * 0.028
                scale = 1 + (1 - easeExpoOut(min(linear / 0.18, 1.0))) * 0.22 + eased * 0.08
                rotation = -0.01 + eased * 0.016
            }
            SonnetShotKind.FRAGMENT_COLLAGE -> {
                x = -0.045 + eased * 0.085
                y = 0.028 - sin(eased * PI) * 0.055
                scale = 0.97 + eased * 0.09
                rotation = -0.014 + eased * 0.028
            }
            SonnetShotKind.TRACKING_RIBBON -> {
                x = -0.16 + eased * 0.28
                y = 0.05 - eased * 0.085
                scale = 0.98 + eased * 0.07
                rotation = 0.008 - eased * 0.014
            }
            SonnetShotKind.MASK_REVEAL -> {
                x = 0.035 - eased * 0.065
                y = 0.1 - eased * 0.135
                scale = 0.96 + eased * 0.12
                rotation = -0.006 + eased * 0.009
            }
            SonnetShotKind.POSTER_BLOCKS -> {
                x = -0.012 + eased * 0.024
                y = 0.008 - eased * 0.016
                scale = 0.99 + eased * 0.025
                rotation = -0.0015 + eased * 0.003
            }
            SonnetShotKind.QUIET_TABLEAU -> {
                x = -0.022 + eased * 0.04
                y = 0.014 - eased * 0.025
                scale = 1 + eased * 0.028
                rotation = -0.002 + eased * 0.003
            }
        }
        return SonnetShotFrame(x, y, scale, rotation)
    }

    private fun cameraBreath(time: Double, phase: Double): SonnetShotFrame {
        val tau = time * PI * 2
        return SonnetShotFrame(
            offsetX = (sin(tau * 0.13 + phase) * 0.65 + sin(tau * 0.31 + phase * 1.7) * 0.35) * 0.006,
            offsetY = (cos(tau * 0.11 + phase * 2.3) * 0.65 + sin(tau * 0.29 + phase * 0.9) * 0.35) * 0.006,
            scale = sin(tau * 0.09 + phase * 1.3) * 0.002,
            rotation = sin(tau * 0.07 + phase * 2.9) * 0.0015,
        )
    }

    private fun breathWeight(time: Double, revealDone: Double): Double =
        easeInOut(clamp01((time - revealDone) / 1.2))

    // ─── 焦点跟踪 ────────────────────────────────────────────────

    private fun focusWeights(ranges: List<Pair<Double, Double>>, time: Double, sigma: Double = 0.35): DoubleArray {
        if (ranges.isEmpty()) return DoubleArray(0)
        val safeSigma = max(0.001, sigma)
        val logs = DoubleArray(ranges.size) { index ->
            val (start, end) = ranges[index]
            val low = min(start, end)
            val high = max(start, end)
            val distance = when {
                time < low -> low - time
                time > high -> time - high
                else -> 0.0
            }
            -(distance * distance) / (2 * safeSigma * safeSigma)
        }
        val maxLog = logs.max()
        var total = 0.0
        val weights = DoubleArray(logs.size) { index ->
            val weight = exp(logs[index] - maxLog)
            total += weight
            weight
        }
        return DoubleArray(weights.size) { weights[it] / total }
    }

    private fun segmentFocus(glyphs: List<SonnetGlyphPlacement>, time: Double): Pair<Double, Double> {
        if (glyphs.isEmpty()) return 0.0 to 0.0
        val first = glyphs.first()
        val last = glyphs.last()
        val centerX = (first.baseX + last.baseX) / 2
        val centerY = (first.baseY + last.baseY) / 2
        fun apply(exactX: Double, exactY: Double): Pair<Double, Double> =
            (centerX + (exactX - centerX) * 0.5) to (centerY + (exactY - centerY) * 0.5)
        if (time <= first.startTime) return apply(first.baseX, first.baseY)
        if (time >= last.startTime) return apply(last.baseX, last.baseY)
        for (index in 0 until glyphs.size - 1) {
            val current = glyphs[index]
            val next = glyphs[index + 1]
            if (time < current.startTime || time > next.startTime) continue
            val progress = (time - current.startTime) / max(0.001, next.startTime - current.startTime)
            return apply(
                current.baseX + (next.baseX - current.baseX) * progress,
                current.baseY + (next.baseY - current.baseY) * progress,
            )
        }
        return apply(first.baseX, first.baseY)
    }

    private fun smoothedFocus(
        time: Double,
        start: Double,
        end: Double,
        sample: (Double) -> Pair<Double, Double>,
        smoothingWindow: Double = 0.12,
        maxBlendDistance: Double = 96.0,
    ): Pair<Double, Double> {
        val safeStart = min(start, end)
        val safeEnd = max(start, end)
        if (smoothingWindow <= 0 || safeStart == safeEnd) {
            return sample(min(safeEnd, max(safeStart, time)))
        }
        val offsets = doubleArrayOf(-1.0, -0.5, 0.0, 0.5, 1.0)
        val weights = doubleArrayOf(1.0, 4.0, 6.0, 4.0, 1.0)
        val points = Array(offsets.size) {
            val sampleTime = min(safeEnd, max(safeStart, time + offsets[it] * smoothingWindow))
            sample(sampleTime)
        }
        val center = points[2]
        val maxDistanceSquared = maxBlendDistance * maxBlendDistance
        var x = 0.0
        var y = 0.0
        var totalWeight = 0.0
        for (index in offsets.indices) {
            val point = points[index]
            val dx = point.first - center.first
            val dy = point.second - center.second
            if (dx * dx + dy * dy > maxDistanceSquared) continue
            x += point.first * weights[index]
            y += point.second * weights[index]
            totalWeight += weights[index]
        }
        return if (totalWeight > 0) (x / totalWeight) to (y / totalWeight) else center
    }

    // ─── 每帧状态 ────────────────────────────────────────────────

    fun state(
        shot: SonnetShot,
        shotIndex: Int,
        placements: List<SonnetPlacement>,
        time: Double,
        widthDp: Double,
        heightDp: Double,
        tuning: SonnetTuning,
        themeAnimationScale: Double,
    ): SonnetCameraState {
        val motionScale = tuning.typographyMotion * themeAnimationScale
        val camera = tuning.cameraIntensity * themeAnimationScale
        val progress = shotProgress(shot, time)
        val frame = shotMotionFrame(shot.kind, progress)
        var x = frame.offsetX
        var y = frame.offsetY
        var scale = frame.scale
        var rotation = frame.rotation

        // 镜头结束后的间隙继续漂移，避免画面静止。
        val gapTime = max(0.0, time - shot.end)
        if (gapTime > 0) {
            val tail = shotMotionFrame(shot.kind, 0.8)
            val driftSpeed = (1 - exp(-gapTime * 0.4)) * 2.0
            x += (x - tail.offsetX) * driftSpeed
            y += (y - tail.offsetY) * driftSpeed
            scale += (scale - tail.scale) * driftSpeed
            rotation += (rotation - tail.rotation) * driftSpeed
        }

        // 镜头结束后的呼吸；在揭示完成后才渐入。
        val trackSegments = placements.filter { it.role != SonnetRole.DECORATION && it.glyphs.isNotEmpty() }
        val revealDone = trackSegments.maxOfOrNull { it.glyphs.last().startTime } ?: shot.end
        val weight = breathWeight(time, revealDone)
        val frameX: Double
        val frameY: Double
        val frameScale: Double
        val frameRotation: Double
        if (weight > 0) {
            val phase = Math.floorMod(HanabiRandom.hashSeed("${shot.kind.key}:${shot.start}:${shot.end}"), 1024) / 1024.0 * PI * 2
            val breath = cameraBreath(time, phase)
            frameX = x + breath.offsetX * weight
            frameY = y + breath.offsetY * weight
            frameScale = scale + breath.scale * weight
            frameRotation = rotation + breath.rotation * weight
        } else {
            frameX = x
            frameY = y
            frameScale = scale
            frameRotation = rotation
        }

        val hero = placements.firstOrNull { it.role == SonnetRole.HERO }
        val basePivotX = if (shot.kind == SonnetShotKind.POSTER_BLOCKS) 0.0 else hero?.centerX ?: 0.0
        val basePivotY = if (shot.kind == SonnetShotKind.POSTER_BLOCKS) 0.0 else hero?.centerY ?: 0.0

        var pivotX = basePivotX
        var pivotY = basePivotY
        if (trackSegments.isNotEmpty()) {
            val ranges = trackSegments.map { segment ->
                segment.glyphs.first().startTime to segment.glyphs.last().startTime
            }
            val focusTime = max(shot.start, min(time, shot.end))
            val sample = { focusAt: Double ->
                val weights = focusWeights(ranges, focusAt)
                var focusX = 0.0
                var focusY = 0.0
                for (index in trackSegments.indices) {
                    val position = segmentFocus(trackSegments[index].glyphs, focusAt)
                    val w = weights.getOrElse(index) { 0.0 }
                    focusX += position.first * w
                    focusY += position.second * w
                }
                focusX to focusY
            }
            val focus = smoothedFocus(focusTime, shot.start, shot.end, sample)
            pivotX = basePivotX + (focus.first - basePivotX) * camera
            pivotY = basePivotY + (focus.second - basePivotY) * camera
        }

        val baseX = widthDp * (0.5 + shot.offsetX)
        val baseY = heightDp * (0.48 + shot.offsetY + if (shotIndex % 2 == 0) -0.025 else 0.025)
        val positionX = baseX + frameX * widthDp * camera
        val positionY = baseY + frameY * heightDp * camera
        val containerScale = shot.zoom * (1 + (frameScale - 1) * camera)
        val containerRotation = (shot.rotation + frameRotation) * camera

        return SonnetCameraState(
            positionX = positionX,
            positionY = positionY,
            pivotX = pivotX,
            pivotY = pivotY,
            scale = containerScale,
            rotation = containerRotation,
            frameX = frameX,
            frameY = frameY,
            frameScale = frameScale,
            cameraIntensity = camera,
            motionScale = motionScale,
        )
    }
}
