package dev.folia.domain.lyrics.tempera

import dev.folia.domain.model.AnimationIntensity
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 单个镜头的逐帧姿态（上游 `temperaShotFrame.ts` 的计算部分）：
 * 镜头位移与呼吸、镜头间推入推出交接、图形/图片层时间、逐字运动与景深视差。
 *
 * 只按绝对播放时间求值，不持有状态；返回纯数据交给渲染层。
 */
object TemperaShotFrame {

    /** 最远字素的不透明度（depth 0 处）。 */
    private const val FAR_GLYPH_ALPHA = 0.5

    /** 歌词远近 2x 时该淡出的下限，最远的字也要可读。 */
    private const val MIN_GLYPH_SHADE = 0.2

    /** 字素视差：最近的字的相机位移附加比例，最远的字退让比例。 */
    private const val GLYPH_LEAD_NEAR = 0.5
    private const val GLYPH_LAG_FAR = 0.4

    /** 字素视差最多偏离排版位置多少（短边比例）。 */
    private const val GLYPH_PARALLAX_CAP = 0.07

    /** 移镜头：四个方向（上、下、左、右），每个镜头按 id 选一个。 */
    private val PAN_DIRECTIONS = arrayOf(
        doubleArrayOf(0.0, -1.0),
        doubleArrayOf(0.0, 1.0),
        doubleArrayOf(-1.0, 0.0),
        doubleArrayOf(1.0, 0.0),
    )

    /** 每个镜头起始时沿自己的方向退多远（高度比例），以及到位用时。 */
    private const val RISE_ENTER = 0.2
    private const val RISE_ENTER_SECONDS = 0.9

    /** 之后整段镜头里的缓慢爬升（高度比例）。 */
    private const val RISE_DRIFT = 0.18

    fun resolveAnimationScale(intensity: AnimationIntensity): Double = when (intensity) {
        AnimationIntensity.CALM -> 0.65
        AnimationIntensity.CHAOTIC -> 1.35
        AnimationIntensity.NORMAL -> 1.0
    }

    /** 镜头结束后滑出的交接用时（与下一个镜头的滑入重叠）。上限收紧到 0.85s，缩短两镜头同时绘制的重叠窗口。 */
    fun resolveShotHandoff(shot: TemperaShot): Double =
        TemperaMotion.resolveShotPacedDuration(shot.endTime - shot.startTime, 0.3, 0.4, 0.85)

    fun resolveShotExit(shot: TemperaShot, time: Double): Double =
        TemperaEasing.clamp01((time - shot.endTime) / resolveShotHandoff(shot))

    /** 一帧的镜头容器姿态与景深参数（渲染层直接套用）。 */
    data class ShotPose(
        /** 相对 base（视口中心）的位移，即容器 position = (baseX + offsetX, baseY + offsetY)。 */
        val offsetX: Double,
        val offsetY: Double,
        /** 容器 alpha（出场淡出）。 */
        val alpha: Double,
        /** 容器缩放。 */
        val scale: Double,
        /** 容器旋转。 */
        val rotation: Double,
        /** 原始进度（可越过 1，用于图形时间）。 */
        val rawProgress: Double,
        /** 视差用的镜头位移（已乘 depthMix * depthOfField 之前的 cameraX/cameraY）。 */
        val cameraX: Double,
        val cameraY: Double,
        val depthMix: Double,
        val depthOfField: Double,
        /** 逐字景深系数：depthMix * tuning.glyphDepth。 */
        val glyphDepth: Double,
        val parallaxX: Double,
        val parallaxY: Double,
        val glyphParallaxCap: Double,
    )

    /**
     * 上游 `updateTemperaShot` 中容器与镜头部分的纯计算。
     * [idHash] = `hashTemperaSeed(shot.id)`，[revealDoneTime] = 场景构建时的揭完时刻。
     */
    fun resolveShotPose(
        shot: TemperaShot,
        idHash: Long,
        revealDoneTime: Double,
        time: Double,
        width: Double,
        height: Double,
        tuning: TemperaTuning,
        animationIntensity: AnimationIntensity,
        depthMix: Double,
    ): ShotPose {
        val duration = max(shot.endTime - shot.startTime, 0.001)
        val rawProgress = (time - shot.startTime) / duration
        val animationScale = resolveAnimationScale(animationIntensity)
        val camera = tuning.cameraIntensity * animationScale

        val frame = TemperaCamera.resolveFrame(shot, rawProgress)
        var frameX = frame.x
        var frameY = frame.y
        var frameScale = frame.scale
        var frameRotation = frame.rotation

        val breathWeight = TemperaCamera.resolveBreathWeight(time, revealDoneTime)
        if (breathWeight > 0) {
            // JS `%`：idHash 为无符号 32 位，结果非负。
            val breathPhase = ((idHash % 1024L).toDouble() / 1024.0) * Math.PI * 2
            val breath = TemperaCamera.resolveBreath(time, breathPhase)
            frameX += breath.x * breathWeight
            frameY += breath.y * breathWeight
            frameScale += breath.scale * breathWeight
            frameRotation += breath.rotation * breathWeight
        }

        val handoff = resolveShotHandoff(shot)
        val span = max(width, height)
        val enter = TemperaEasing.easyEnter(TemperaEasing.clamp01((time - shot.startTime) / (handoff * 0.8)))
        val exit = TemperaEasing.easeInOut(resolveShotExit(shot, time))
        val travel = exit * span * 0.55 - (1 - enter) * span * 0.32
        val panIndex = (((idHash ushr 5) % PAN_DIRECTIONS.size).toInt() + PAN_DIRECTIONS.size) % PAN_DIRECTIONS.size
        val panDir = PAN_DIRECTIONS[panIndex]
        val panEnter = 1 - TemperaEasing.easyEnter(TemperaEasing.clamp01((time - shot.startTime) / RISE_ENTER_SECONDS))
        val pan = (panEnter * RISE_ENTER + (0.5 - TemperaEasing.clamp01(rawProgress)) * RISE_DRIFT) *
            height * camera * depthMix * tuning.depthPan
        val cameraX = frameX * width * camera + cos(shot.flowAngle) * travel - panDir[0] * pan
        val cameraY = frameY * height * camera + sin(shot.flowAngle) * travel - panDir[1] * pan

        val parallax = depthMix * tuning.depthOfField
        return ShotPose(
            offsetX = cameraX,
            offsetY = cameraY,
            alpha = 1 - exit,
            scale = (1 + (frameScale - 1) * camera) * (1 - exit * 0.08),
            rotation = frameRotation * camera,
            rawProgress = rawProgress,
            cameraX = cameraX,
            cameraY = cameraY,
            depthMix = depthMix,
            depthOfField = tuning.depthOfField.toDouble(),
            glyphDepth = depthMix * tuning.glyphDepth,
            parallaxX = cameraX * parallax,
            parallaxY = cameraY * parallax,
            glyphParallaxCap = min(width, height) * GLYPH_PARALLAX_CAP,
        )
    }

    /** 背景层相对 shot 的视差位移（BACK_PARALLAX = 0.55）。 */
    fun backParallax(pose: ShotPose): DoubleArray =
        doubleArrayOf(pose.parallaxX * (0.55 - 1), pose.parallaxY * (0.55 - 1))

    /** 前景层相对 shot 的视差位移（FRONT_PARALLAX = 1.6）。 */
    fun frontParallax(pose: ShotPose): DoubleArray =
        doubleArrayOf(pose.parallaxX * (1.6 - 1), pose.parallaxY * (1.6 - 1))

    /** 字素在景深中的位移 [dx, dy]（上游 `glyphDepthOffset` 段）。 */
    fun glyphDepthOffset(depth: Double, pose: ShotPose): DoubleArray {
        val lead = (depth * (GLYPH_LEAD_NEAR + GLYPH_LAG_FAR) - GLYPH_LAG_FAR) * pose.glyphDepth
        val cap = pose.glyphParallaxCap
        val depthX = max(-cap, min(cap, pose.cameraX * lead))
        val depthY = max(-cap, min(cap, pose.cameraY * lead))
        return doubleArrayOf(depthX, depthY)
    }

    /** 字号即远近：大字在前变亮，小字在后朝纸色淡去。 */
    fun glyphShade(depth: Double, glyphDepth: Double): Double =
        max(MIN_GLYPH_SHADE, 1 - (1 - FAR_GLYPH_ALPHA) * (1 - depth) * glyphDepth)

    /** 拖影层深度（index 从 0 起，越后越深）。 */
    fun echoDepth(index: Int): Double = 1 + index * 0.85

    /** 拖影层透明度。 */
    fun echoAlpha(frameEchoAlpha: Double, shade: Double, index: Int): Double =
        frameEchoAlpha * shade / (index + 1.4)

    /** 字素阴影透明度（0.34 倍）。 */
    fun shadowAlpha(frameAlpha: Double, shade: Double): Double = frameAlpha * shade * 0.34

    /** 拖影可见阈值。 */
    const val ECHO_VISIBLE_THRESHOLD = 0.004

    /** 判断某个时间是否已经唱完（给 UI/测试用）。 */
    fun isPast(shot: TemperaShot, time: Double): Boolean = time >= shot.endTime

    /** JS `Math.sign` 对 0 返回 0；保留占位避免误用。 */
    internal fun sameSign(a: Double, b: Double): Boolean = (a >= 0) == (b >= 0) || abs(a) < 0.0
}
