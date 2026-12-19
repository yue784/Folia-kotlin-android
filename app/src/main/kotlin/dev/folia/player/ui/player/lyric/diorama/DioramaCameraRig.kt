package dev.folia.player.ui.player.lyric.diorama

import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.diorama.DioramaConst
import dev.folia.domain.lyrics.diorama.DioramaFrame
import dev.folia.domain.lyrics.diorama.DioramaLayoutProfile
import dev.folia.domain.lyrics.diorama.DioramaLine
import dev.folia.domain.lyrics.diorama.DioramaMotionParams
import dev.folia.domain.lyrics.diorama.DioramaShotKind
import dev.folia.domain.lyrics.diorama.DioramaSubMode
import dev.folia.domain.lyrics.diorama.Quat
import dev.folia.domain.lyrics.diorama.ResolvedGlobalLine
import dev.folia.domain.lyrics.diorama.Vec3
import dev.folia.domain.lyrics.diorama.flightPerp
import dev.folia.domain.lyrics.diorama.flightSide
import dev.folia.domain.lyrics.diorama.frameQuaternion
import dev.folia.domain.lyrics.diorama.resolveProfileVisibleHalfWidth
import dev.folia.domain.lyrics.diorama.resolveProfileWeave
import dev.folia.domain.lyrics.diorama.getDioramaShot
import dev.folia.domain.lyrics.diorama.getDioramaTextPlacement
import dev.folia.domain.lyrics.diorama.resolveCameraDrift
import dev.folia.domain.lyrics.diorama.resolveDioramaTextRtl
import dev.folia.domain.lyrics.diorama.resolveHoldSettle
import dev.folia.domain.lyrics.diorama.resolveReadHeadTruck
import dev.folia.domain.lyrics.diorama.resolveShotOffset
import dev.folia.domain.lyrics.diorama.smoothDamp
import dev.folia.domain.lyrics.diorama.transitionEase
import dev.folia.domain.lyrics.diorama.DioramaShotContext
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private fun hypot3(x: Double, y: Double, z: Double): Double = hypot(hypot(x, y), z)

/**
 * 镜台相机（上游 `CameraRig.tsx` 439 行的等价物）。
 *
 * 每帧由 [update] 驱动，输入仅来自渲染状态（解析出的当前行、读头宽度、motion、转场 epoch）与时钟，
 * 不写任何 React/Android UI 状态。相机朝向矩阵由 [DioramaGl.viewMatrix] 消费：
 *  - [position] / [quaternion] 是最终写入相机的位姿；
 *  - 每帧分别 SmoothDamp 追读头（位置）与 aim（look），再叠加可选的转场弧线/侧倾；
 *  - 回正（reading-alignment）以「文本平面朝向」为目标，按 readNeed × 镜头 ceiling 混合，再经四元数
 *    低通跟随 writer 保证任何阈值跳变都成为平滑转动；
 *  - 保证读头始终留在安全视锥内（keep-in-frame）。
 *
 * `elapsedTime` 对应上游 `state.clock.elapsedTime`，本端用渲染器自管的累积秒传入。
 */
internal class DioramaCameraRig {

    companion object {
        private val UP = Vec3(0.0, 1.0, 0.0)

        // 回正：每种镜头允许的「对齐上限」（对齐相机朝向到文字平面）。
        private val ALIGN_SHOT_CEILING: Map<DioramaShotKind, Double> = mapOf(
            DioramaShotKind.HOLD to 0.9,
            DioramaShotKind.PUSH_IN to 0.85,
            DioramaShotKind.TRACK to 0.85,
            DioramaShotKind.SWELL to 0.8,
            DioramaShotKind.FLOAT to 0.78,
            DioramaShotKind.GLIDE to 0.72,
            DioramaShotKind.CRANE to 0.7,
            DioramaShotKind.PULL_BACK to 0.7,
            DioramaShotKind.ARC to 0.62,
            DioramaShotKind.PENDULUM to 0.6,
            DioramaShotKind.ORBIT to 0.55,
            DioramaShotKind.SPIRAL to 0.5,
            DioramaShotKind.FLYBY to 0.5,
        )
        private const val ALIGN_LEAD_IN = 0.6
        private const val ALIGN_SETTLE = 0.35
        private const val ALIGN_RELEASE = 1.0
        private const val ALIGN_RATE = 1.2
        private const val ALIGN_TURN_RATE = 2.6
        private const val FLIGHT_SMOOTH_TIME = 1.1
        private const val FLIGHT_ARC_FRAC = 0.16
        private const val ORIENT_FOLLOW_RATE = 4.2
        private const val TRANSITION_BANK = 0.14
        private const val TRANSITION_AIM_SWEEP = 0.14
        private const val TRANSITION_DURATION = 3.2

        private fun smoothstep01(t: Double): Double {
            val c = DioramaConst.clamp01(t)
            return c * c * (3.0 - 2.0 * c)
        }
    }

    // ─── 持久状态（ref）───────────────────────────────────────────────────────
    var position: Vec3 = Vec3(0.0, 0.6, 9.0)
        private set
    var quaternion: Quat = Quat.IDENTITY
        private set

    private var posVel = Vec3()
    private var look = Vec3(0.0, 0.0, -10.0)
    private var lookVel = Vec3()
    private var alignRef = 0.0
    private var alignQuat = Quat.IDENTITY
    private var alignQuatInit = false
    private var orient = Quat.IDENTITY
    private var orientInit = false

    private var flying = false
    private var flightEpoch = 0
    private var flightStart = 0.0
    private var flightPerp = Vec3(1.0, 0.0, 0.0)
    private var flightSide = 1
    private var flightLen = 1.0

    /** 读句进度（0..1），字素时间线插值，与上游 resolveWordProgress 同式。 */
    private fun resolveWordProgress(
        timeline: List<LyricGraphemeTiming.GraphemeTiming>,
        renderEndSeconds: Double,
        lineStartSeconds: Double,
        now: Double,
    ): Double {
        if (timeline.isEmpty()) return 0.0
        if (now >= renderEndSeconds) return 1.0
        if (now <= lineStartSeconds) return 0.0
        var revealed = 0.0
        for (i in timeline.indices) {
            val timing = timeline[i]
            val start = timing.startMs / 1000.0
            val end = timing.endMs / 1000.0
            if (now >= end) {
                revealed = (i + 1).toDouble()
            } else if (now >= start) {
                val span = maxOf(end - start, 0.001)
                revealed = i + DioramaConst.clamp01((now - start) / span)
                break
            } else {
                break
            }
        }
        return revealed / timeline.size
    }

    /**
     * 推进一帧。
     *
     * @param resolved 当前行的解析结果（含 segment/localIndex/frame/line）；为 null 时保持上一帧位姿。
     * @param timeline 当前行字素时间窗（startMs/endMs）。
     * @param renderEndSeconds 当前行渲染结束秒（来自 buildLineRenderHints.renderEndMs / 1000）。
     * @param now 播放时间秒。
     * @param delta 帧间隔秒（wall clock，非播放时间；暂停时仍推进衰减/回正）。
     * @param elapsedTime 相机自管累计秒（对应 three `clock.elapsedTime`，用于转场飞行计时）。
     * @param activeLineWidth 当前行渲染宽度（世界单位，来自 unitsGroup）。
     * @param motion 运动参数。
     * @param transitionEpoch 转场 epoch（0 表示无）。
     * @param aspect 视口宽高比。
     * @param layout 横竖屏布局档位（携带 fov/hero/lift/safe/keep 与横屏收紧乘数）。
     */
    fun update(
        resolved: ResolvedGlobalLine?,
        timeline: List<LyricGraphemeTiming.GraphemeTiming>,
        renderEndSeconds: Double,
        now: Double,
        delta: Double,
        elapsedTime: Double,
        activeLineWidth: Double,
        motion: DioramaMotionParams,
        transitionEpoch: Int,
        aspect: Double,
        layout: DioramaLayoutProfile,
    ) {
        // 帧锁：解析不到路径帧时保持位姿（origin snap 会是可见的抽动）。
        if (resolved == null) return

        val line: DioramaLine? = resolved.line
        val wordProgress = if (line != null) resolveWordProgress(timeline, renderEndSeconds, line.startTime, now) else 0.0

        var progress = if (line != null) 1.0 else 0.0
        if (line != null) {
            val span = renderEndSeconds - line.startTime
            progress = if (span > 0.0) DioramaConst.clamp01((now - line.startTime) / span) else if (now >= line.startTime) 1.0 else 0.0
        }

        val visibleHalf = resolveProfileVisibleHalfWidth(layout, aspect)
        val frame: DioramaFrame = resolved.frame
        val R = frame.right
        val U = frame.up
        val F = frame.forward

        val settle = if (line != null) resolveHoldSettle(now - renderEndSeconds) else 1.0
        val rtl = if (line != null) resolveDioramaTextRtl(line.fullText) else false
        val truck = resolveReadHeadTruck(if (rtl) 1.0 - wordProgress else wordProgress, activeLineWidth, visibleHalf) * settle
        val placement = getDioramaTextPlacement(
            resolved.localIndex, resolved.segment.seed, resolveProfileWeave(motion, layout),
        )
        val headR = placement.offsetR + truck
        val headU = placement.offsetU
        val base = Vec3(
            frame.position.x + R.x * headR + U.x * headU,
            frame.position.y + R.y * headR + U.y * headU,
            frame.position.z + R.z * headR + U.z * headU,
        )

        val shotSeed = resolved.segment.seed
        val shotKind: DioramaShotKind = getDioramaShot(resolved.localIndex, resolved.segment.lines, shotSeed, motion.subMode)
        val shot = resolveShotOffset(
            shotKind,
            DioramaShotContext(
                progress = progress,
                wordProgress = wordProgress,
                hero = layout.heroDistance,
                lift = layout.cameraLift,
                seed = shotSeed,
                lineIndex = resolved.localIndex,
                moveScale = motion.moveScale * settle,
            ),
        )
        val drift = resolveCameraDrift(now, shotSeed, motion.driftScale)
        val offRight = shot.right + drift.swayX
        // 垂直摆幅：保留 lift 基线，只收敛「摆动部分」；竖屏 shotUpScale=1.0 时恒等于上游原值。
        val rawUp = shot.up + drift.swayY + drift.lift
        val offUp = layout.cameraLift + (rawUp - layout.cameraLift) * layout.shotUpScale
        val offBack = shot.back + drift.dist
        val pose = Vec3(
            base.x + R.x * offRight + U.x * offUp - F.x * offBack,
            base.y + R.y * offRight + U.y * offUp - F.y * offBack,
            base.z + R.z * offRight + U.z * offUp - F.z * offBack,
        )

        // ── 转场飞行 ──────────────────────────────────────────────────────────
        if (transitionEpoch != flightEpoch && transitionEpoch > 0) {
            flightEpoch = transitionEpoch
            flying = true
            flightStart = elapsedTime
            flightPerp = flightPerp(position, pose)
            flightSide = flightSide(shotSeed, transitionEpoch)
            flightLen = hypot3(pose.x - position.x, pose.y - position.y, pose.z - position.z)
        }
        var inFlight = false
        var te = 1.0
        if (flying) {
            te = (elapsedTime - flightStart) / TRANSITION_DURATION
            if (te >= 1.0) flying = false else inFlight = true
        }
        val followSmooth = if (inFlight) {
            FLIGHT_SMOOTH_TIME + (motion.smoothTime - FLIGHT_SMOOTH_TIME) * transitionEase(te)
        } else {
            motion.smoothTime
        }
        val swayEnv = if (inFlight) sin(Math.PI * te).let { it * it } else 0.0
        val arcMag = swayEnv * flightLen * FLIGHT_ARC_FRAC
        val sweepMag = swayEnv * flightLen * TRANSITION_AIM_SWEEP * flightSide
        val bank = swayEnv * TRANSITION_BANK * flightSide

        // 位置 SmoothDamp；只在真实 seek（非飞行的大跳）时 snap。
        val posGap = hypot3(pose.x - position.x, pose.y - position.y, pose.z - position.z)
        val snapped = !inFlight && posGap > DioramaConst.SNAP_DISTANCE
        if (snapped) {
            position = pose
            posVel = Vec3()
        } else {
            val sx = smoothDamp(position.x, pose.x, posVel.x, followSmooth, delta)
            val sy = smoothDamp(position.y, pose.y, posVel.y, followSmooth, delta)
            val sz = smoothDamp(position.z, pose.z, posVel.z, followSmooth, delta)
            position = Vec3(sx.value, sy.value, sz.value)
            posVel = Vec3(sx.velocity, sy.velocity, sz.velocity)
        }

        // 弧线是叠加在跟随之上的视觉偏移，不写回 position（避免累积/抽动）。
        val cameraPos = Vec3(
            position.x + flightPerp.x * arcMag,
            position.y + flightPerp.y * arcMag + arcMag * 0.5,
            position.z + flightPerp.z * arcMag,
        )

        // aim：读头旁的构图偏移（lookR），飞行时侧扫。
        val lookOff = placement.lookR * settle
        val lookTarget = Vec3(
            base.x + R.x * lookOff + flightPerp.x * sweepMag,
            base.y + R.y * lookOff + flightPerp.y * sweepMag,
            base.z + R.z * lookOff + flightPerp.z * sweepMag,
        )
        val lookGap = hypot3(lookTarget.x - look.x, lookTarget.y - look.y, lookTarget.z - look.z)
        if (!inFlight && lookGap > DioramaConst.SNAP_DISTANCE) {
            look = lookTarget
            lookVel = Vec3()
        } else {
            val lx = smoothDamp(look.x, lookTarget.x, lookVel.x, followSmooth, delta)
            val ly = smoothDamp(look.y, lookTarget.y, lookVel.y, followSmooth, delta)
            val lz = smoothDamp(look.z, lookTarget.z, lookVel.z, followSmooth, delta)
            look = Vec3(lx.value, ly.value, lz.value)
            lookVel = Vec3(lx.velocity, ly.velocity, lz.velocity)
        }

        // 纯 aim 四元数（等价于 three camera.up=worldUp; lookAt(look)；后续回正只写 target）。
        val lookQuat = DioramaGl.lookAtQuaternion(cameraPos, look, UP)

        // 回正目标：文字平面朝向（frameQuaternion 同 basis，再叠 yaw/roll）。
        val alignTarget = frameQuaternion(frame, placement.roll, placement.yaw)
        if (snapped || !alignQuatInit) {
            alignQuat = alignTarget
            alignQuatInit = true
        } else {
            alignQuat = Quat.slerp(alignQuat, alignTarget, 1.0 - exp(-ALIGN_TURN_RATE * delta))
        }

        var readTarget = 0.0
        if (line != null) {
            val rampIn = smoothstep01((now - (line.startTime - ALIGN_LEAD_IN)) / (ALIGN_LEAD_IN + ALIGN_SETTLE))
            val rampOut = 1.0 - smoothstep01((now - renderEndSeconds) / ALIGN_RELEASE)
            readTarget = min(rampIn, rampOut) * (ALIGN_SHOT_CEILING[shotKind] ?: 0.7)
        }
        alignRef += (readTarget - alignRef) * (1.0 - exp(-ALIGN_RATE * delta))

        // 目标朝向 = look → align 的 slerp。
        var target = Quat.slerp(lookQuat, alignQuat, alignRef)

        // keep-in-frame：目标若把读头带出安全锥，就朝纯 aim 拉回。
        val viewDir = (look - cameraPos).normalized()
        val camForward = target.rotate(Vec3(0.0, 0.0, -1.0)).normalized()
        val offAxisAngle = acosClamp(camForward.dot(viewDir))
        val halfV = layout.fovDeg * DioramaConst.DEG_TO_RAD / 2.0
        val halfH = atan(tanLocal(halfV) * aspect)
        val maxOffAxis = min(halfV, halfH) * layout.frameKeepFraction
        if (offAxisAngle > maxOffAxis) {
            target = Quat.slerp(target, lookQuat, 1.0 - maxOffAxis / offAxisAngle)
        }

        // 朝向 follower：唯一写 camera.quaternion 的地方。
        if (snapped || !orientInit) {
            orient = target
            orientInit = true
        } else {
            orient = Quat.slerp(orient, target, 1.0 - exp(-ORIENT_FOLLOW_RATE * delta))
        }
        quaternion = if (bank != 0.0) orient * Quat.axisAngle(Vec3(0.0, 0.0, 1.0), bank) else orient
        position = cameraPos
    }

    private fun acosClamp(v: Double): Double =
        kotlin.math.acos(DioramaConst.clamp(v, -1.0, 1.0))

    private fun tanLocal(v: Double): Double = kotlin.math.tan(v)

    /** 停表重置到初始位姿（切换样式/上下文重建时调用）。 */
    fun reset() {
        position = Vec3(0.0, 0.6, 9.0)
        quaternion = Quat.IDENTITY
        posVel = Vec3(); look = Vec3(0.0, 0.0, -10.0); lookVel = Vec3()
        alignRef = 0.0; alignQuat = Quat.IDENTITY; alignQuatInit = false
        orient = Quat.IDENTITY; orientInit = false
        flying = false; flightEpoch = 0; flightStart = 0.0
        flightPerp = Vec3(1.0, 0.0, 0.0); flightSide = 1; flightLen = 1.0
    }
}
