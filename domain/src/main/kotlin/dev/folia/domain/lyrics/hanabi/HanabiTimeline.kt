package dev.folia.domain.lyrics.hanabi

import kotlin.math.min
import kotlin.math.sin

/**
 * 上游 `hanabiTimeline.ts` 的移植：一个场景单元的时间安排（纯数据）。
 * 每个镜头的文字入场 / 退场、升空尾迹、世界上升 rise(t)、世界旋转 spin(t) 与镜头内运镜。
 */
object HanabiTimeline {

    const val RISE_BEFORE = 0.6
    const val RISE_AFTER = 0.6
    const val LAUNCH_DURATION = 0.45
    const val ENTER_LEAD = 0.4
    /**
     * 最后一个字唱完之后，字至少再完整停留这么久才开始退场。
     *
     * 上游的退场是「唱完立刻走」，行与行挨得紧时（一句 1–1.5 秒、十几个字）几乎不留阅读时间，
     * 看起来就是「字刚出来就被甩飞」。这里给一个有界的停留：最多压过镜头边界 0.3 秒，
     * 而边界处的上升早就把上一行抬走了，两行不会挤在一起。
     */
    const val READABLE_HOLD = 0.3
    private const val DRIFT_PER_SECOND = 0.03
    private const val DRIFT_MAX = 0.15
    private const val SWING_SHARPNESS = 4
    private const val PUNCH_ATTACK = 0.05
    private const val SPIN_CRUISE = 0.2
    private const val SPIN_CRUISE_TOTAL = 0.85
    private const val SPIN_SWING_MIN = 0.6
    private const val SPIN_SWING_RANGE = 0.8
    private const val SPIN_FLIP = 0.2

    data class TimelineShot(
        val startTime: Double,
        val endTime: Double,
        /** 第一个字被唱到 / 最后一个字唱完的时刻；间奏为 null。 */
        val firstSung: Double? = null,
        val lastSungEnd: Double? = null,
        val isBridge: Boolean = false,
        val camera: HanabiCamera = HanabiCamera(0.0, 0.0, 0.0, 0.0),
    )

    data class ShotTiming(
        val start: Double,
        val end: Double,
        /** 镜头容器在世界里的高度偏移（像素，向上为负）。 */
        val worldY: Double,
        val launchAt: Double,
        val enterAt: Double,
        val exitAt: Double,
        val exitDuration: Double,
        val punchAt: Double,
        /** 进入这个镜头的上升窗口（第一个镜头为 null）。 */
        val riseIn: Pair<Double, Double>?,
        /** 镜头内匀速上漂的速度（像素 / 秒）。 */
        val drift: Double,
        /** 镜头中点时世界转过的角度（弧度，累积）。 */
        val spin: Double,
        /** 镜头内世界一直慢慢转的角速度（弧度 / 秒，带方向）。 */
        val spinDrift: Double,
    )

    data class CameraOffset(val scale: Double, val rotation: Double, val dx: Double, val dy: Double)

    /** 七次 smootherstep：两端速度、加速度、加加速度都为 0。 */
    fun easeSeptic(value: Double): Double = HanabiTransitions.easeSeptic(value)

    private fun easeSepticIntegral(t: Double): Double =
        Math.pow(t, 5.0) * (7 + t * (-14 + t * (10 - 2.5 * t)))

    private fun binomial(n: Int, k: Int): Double {
        var result = 1.0
        for (i in 1..k) result = result * (n - k + i) / i
        return result
    }

    private val SWING_TERMS = (0..SWING_SHARPNESS).map { k ->
        binomial(SWING_SHARPNESS, k) * Math.pow(-1.0, k.toDouble()) / (2 * k + 1)
    }

    private fun swingPrimitive(u: Double): Double {
        val u2 = u * u
        var power = u
        var sum = 0.0
        for (term in SWING_TERMS) {
            sum += term * power
            power *= u2
        }
        return sum
    }

    private val SWING_HALF = swingPrimitive(1.0)

    /** 镜头之间的过渡缓动：速度是圆顶鼓包。 */
    fun easeSwing(value: Double): Double =
        0.5 + swingPrimitive(2 * clamp(value, 0.0, 1.0) - 1) / (2 * SWING_HALF)

    /**
     * 一个单元的世界旋转安排：每个镜头中点时转到的角度与镜头内慢转的角速度。
     * 返回 (angles, drift)。
     */
    fun planSpin(
        durations: List<Double>,
        amount: Double,
        direction: Double,
        random: () -> Double,
    ): Pair<List<Double>, List<Double>> {
        val angles = ArrayList<Double>(durations.size)
        val drift = ArrayList<Double>(durations.size)
        var dir = direction
        durations.forEachIndexed { index, duration ->
            if (index > 0) {
                val last = index == durations.size - 1
                val roll = random()
                val reversed = dir != direction
                if (if (reversed) last || roll < 0.5 else !last && roll < SPIN_FLIP) dir = -dir
            }
            val cruise = dir * amount * min(SPIN_CRUISE, SPIN_CRUISE_TOTAL / maxOf(duration, 0.5))
            drift += cruise
            if (index == 0) {
                angles += 0.0
                return@forEachIndexed
            }
            val swing = dir * amount * (SPIN_SWING_MIN + SPIN_SWING_RANGE * random())
            angles += angles[index - 1] + (drift[index - 1] * durations[index - 1] + cruise * duration) / 2 + swing
        }
        return angles to drift
    }

    data class Options(
        val unitStart: Double,
        val unitEnd: Double,
        val height: Double,
        /** tuning.riseSpeed。 */
        val riseSpeed: Double,
        /** 震动 / 摆动幅度倍率。 */
        val motion: Double,
        /** 段落出场转场开始的时刻；没有转场时字留到单元结束。 */
        val exitStart: Double? = null,
        /** 各镜头中点时世界转过的角度（弧度，累积，第一个为 0）。 */
        val spinAngles: List<Double>? = null,
        /** 各镜头内慢转的角速度（弧度 / 秒，带方向）。 */
        val spinDrift: List<Double>? = null,
    )

    class Timeline(
        val shots: List<ShotTiming>,
        private val riseFn: (Double) -> Double,
        private val spinFn: (Double) -> Double,
        private val shotAtFn: (Double) -> Int,
        private val cameraFn: (Double) -> CameraOffset,
    ) {
        fun rise(time: Double): Double = riseFn(time)
        fun spin(time: Double): Double = spinFn(time)
        fun shotAt(time: Double): Int = shotAtFn(time)
        fun camera(time: Double): CameraOffset = cameraFn(time)
    }

    fun build(shots: List<TimelineShot>, options: Options): Timeline {
        val height = options.height
        val riseSpeed = options.riseSpeed
        val motion = options.motion
        val count = shots.size
        fun durationOf(index: Int) = maxOf(shots[index].endTime - shots[index].startTime, 0.05)
        val before = shots.indices.map { index -> if (index == 0) 0.0 else min(RISE_BEFORE, 0.45 * durationOf(index - 1)) }
        val after = shots.indices.map { index -> if (index == 0) 0.0 else min(RISE_AFTER, 0.35 * durationOf(index)) }

        val timings = ArrayList<ShotTiming>(count)
        var worldY = 0.0
        shots.forEachIndexed { index, shot ->
            if (index > 0) worldY -= clamp(shot.camera.rise, 0.0, 1.2) * riseSpeed * height
            val boundary = shot.startTime
            val sung = shot.firstSung ?: boundary
            var enterAt = if (shot.isBridge) boundary else min(boundary, sung) - ENTER_LEAD
            if (index > 0) enterAt = maxOf(enterAt, boundary - before[index], timings[index - 1].enterAt + 0.1)
            val duration = durationOf(index)
            timings += ShotTiming(
                start = shot.startTime,
                end = shot.endTime,
                worldY = worldY,
                launchAt = enterAt - LAUNCH_DURATION,
                enterAt = enterAt,
                exitAt = 0.0,
                exitDuration = 0.0,
                punchAt = enterAt + 0.08,
                riseIn = if (index == 0) null else (boundary - before[index]) to (boundary + after[index]),
                drift = riseSpeed * height * min(DRIFT_PER_SECOND, DRIFT_MAX / duration),
                spin = options.spinAngles?.getOrNull(index) ?: 0.0,
                spinDrift = options.spinDrift?.getOrNull(index) ?: 0.0,
            )
        }

        // 退场：在下一个边界的上升里；最后一个镜头在单元末尾 / 转场开始时。
        timings.forEachIndexed { index, timing ->
            val shot = shots[index]
            val sungEnd = shot.lastSungEnd ?: timing.end
            val exitAt: Double
            val exitDuration: Double
            if (index < count - 1) {
                val boundary = timing.end
                val planned = clamp(sungEnd, boundary - before[index + 1], boundary - 0.15)
                // 唱完再停留 [READABLE_HOLD]：宁可让退场压过边界一点，也不要在最后一个字上切走。
                exitAt = maxOf(planned, sungEnd + READABLE_HOLD)
                exitDuration = clamp(boundary + after[index + 1] - exitAt, 0.3, 0.9)
            } else if (options.exitStart != null) {
                val planned = min(maxOf(sungEnd, options.exitStart), options.unitEnd - 0.2)
                // 段末同样要留停留：它和段落转场叠在一起时，字最容易被转场吞掉。
                exitAt = maxOf(planned, sungEnd + READABLE_HOLD)
                exitDuration = clamp(options.unitEnd - exitAt, 0.25, 0.7)
            } else {
                exitAt = options.unitEnd
                exitDuration = 0.5
            }
            timings[index] = timing.copy(
                exitAt = maxOf(exitAt, timing.enterAt + 0.3),
                exitDuration = exitDuration,
            )
        }

        val shotAt: (Double) -> Int = { time ->
            var found = 0
            for (index in 0 until count) if (timings[index].start <= time) found = index
            found
        }

        fun blended(time: Double, value: (Int, Double) -> Double): Double {
            for (index in 1 until count) {
                val window = timings[index].riseIn ?: continue
                if (time >= window.first && time <= window.second) {
                    val k = easeSwing((time - window.first) / maxOf(window.second - window.first, 1e-3))
                    return value(index - 1, time) + (value(index, time) - value(index - 1, time)) * k
                }
            }
            return value(shotAt(time), time)
        }

        fun target(index: Int, time: Double): Double {
            val timing = timings[index]
            return -timing.worldY + timing.drift * (time - (timing.start + timing.end) / 2)
        }

        val rise: (Double) -> Double = { time -> if (count == 0) 0.0 else blended(time, ::target) }

        val mids = timings.map { (it.start + it.end) / 2 }
        val spinSteps: List<((Double) -> Double)?> = timings.mapIndexed { index, timing ->
            if (index == 0) return@mapIndexed null
            val previous = timings[index - 1]
            val window = timing.riseIn!!
            val ramp = maxOf(window.second - window.first, 1e-3)
            val from = mids[index - 1]
            fun drift(time: Double): Double {
                val x = (time - window.first) / ramp
                val switched = when {
                    x <= 0 -> 0.0
                    x >= 1 -> ramp / 2 + (time - window.second)
                    else -> ramp * easeSepticIntegral(x)
                }
                return previous.spinDrift * (time - from) + (timing.spinDrift - previous.spinDrift) * switched
            }
            val swing = timing.spin - previous.spin - drift(mids[index])
            val step: (Double) -> Double = { time ->
                previous.spin + drift(time) + swing * easeSwing((time - window.first) / ramp)
            }
            step
        }

        val spin: (Double) -> Double = { time ->
            when {
                count == 0 -> 0.0
                time <= mids[0] -> timings[0].spin + timings[0].spinDrift * (time - mids[0])
                else -> {
                    var result: Double? = null
                    for (index in 1 until count) {
                        if (time < mids[index]) {
                            result = spinSteps[index]!!.invoke(time)
                            break
                        }
                    }
                    result ?: run {
                        val last = timings[count - 1]
                        last.spin + last.spinDrift * (time - mids[count - 1])
                    }
                }
            }
        }

        fun pushOf(index: Int, time: Double): Double {
            val timing = timings[index]
            return 1 + shots[index].camera.push * smooth((time - timing.start) / maxOf(timing.end - timing.start, 0.05))
        }

        fun rollOf(index: Int, time: Double): Double {
            val timing = timings[index]
            return shots[index].camera.roll * motion * sin((time - timing.start) * 0.9 + index * 1.3)
        }

        val camera: (Double) -> CameraOffset = { time ->
            if (count == 0) {
                CameraOffset(1.0, 0.0, 0.0, 0.0)
            } else {
                var scale = blended(time, ::pushOf)
                val rotation = blended(time, ::rollOf)
                var dx = 0.0
                var dy = 0.0
                for (index in 0 until count) {
                    val age = time - timings[index].punchAt
                    val punch = shots[index].camera.punch
                    if (age < 0 || age > 0.9 || punch <= 0 || shots[index].isBridge) continue
                    val amp = punch * motion * Math.exp(-age / 0.16) * smooth(age / PUNCH_ATTACK)
                    dx += amp * 0.012 * height * sin(age * 70 + index)
                    dy += amp * 0.016 * height * Math.cos(age * 55 + index * 2)
                    scale *= 1 + amp * 0.03
                }
                CameraOffset(scale, rotation, dx, dy)
            }
        }

        return Timeline(timings, rise, spin, shotAt, camera)
    }
}
