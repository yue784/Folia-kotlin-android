package dev.folia.domain.lyrics.tempera

import kotlin.math.max
import kotlin.math.min

/** 上游 `TemperaGlyphMotionInput`。 */
data class TemperaGlyphMotionInput(
    val startTime: Double,
    val settleTime: Double,
    /** 字素被唱完的时刻；驱动当前字的小幅强调。 */
    val endTime: Double,
    val enterX: Double,
    val enterY: Double,
    val enterRotation: Double,
    val enterScale: Double,
    val rotation: Double,
    val enterStyle: TemperaEnterStyle,
    /** 唱完后的舒展到达满幅的时刻（由本行时长界定）。 */
    val releaseTime: Double,
    /** 相对块中心的偏移，舒展时按它撑开字距。 */
    val trackingX: Double,
    val trackingY: Double,
)

/**
 * 凝彩的逐字运动（上游 `temperaMotion.ts`）。
 *
 * 全部按绝对时间求值：seek 到的帧与连续播放的同一时刻完全一致。
 * `motion` 是调参/主题缩放后的量；0 会把字钉在排版位置。
 */
object TemperaMotion {

    private const val CURRENT_EMPHASIS = 0.05

    /** 唱完后强调衰减用时。 */
    private const val EMPHASIS_DECAY = 0.26
    private const val ECHO_ALPHA = 0.5

    /** 透明度与拖影共用窗口的上限：排版窗口可以拉长到行尾，淡入/拖影不可以。 */
    private const val MAX_REVEAL_WINDOW = 1.35

    /** 唱完后的字距撑开幅度。 */
    private const val RELEASE_TRACKING = 0.055

    fun resolve(
        glyph: TemperaGlyphMotionInput,
        time: Double,
        motion: Double,
    ): TemperaGlyphMotionFrame {
        val window = max(glyph.settleTime - glyph.startTime, 0.08)
        val linear = TemperaEasing.clamp01((time - glyph.startTime) / window)
        val travel = 1 - TemperaEasing.easyEnter(linear)
        val entrance = TemperaEnter.resolve(
            glyph.enterStyle,
            TemperaEnterInput(glyph.enterX, glyph.enterY, glyph.enterRotation, glyph.enterScale),
            travel,
            linear,
        )
        // 透明度与拖影走自己的封顶窗口；位置与缩放保留完整的拉伸窗口。
        val reveal = TemperaEasing.clamp01((time - glyph.startTime) / min(window, MAX_REVEAL_WINDOW))
        val alpha = TemperaEasing.easeInOut(TemperaEasing.clamp01(reveal * 2.4))

        // 当前字强调：跟随演唱窗口本身（起、持、衰），零时长字（合并标点）不弹。
        val sungWindow = glyph.endTime - glyph.startTime
        val attack = min(0.12, sungWindow * 0.5)
        val emphasis = if (sungWindow <= 0) {
            0.0
        } else {
            TemperaEasing.easeInOut(TemperaEasing.clamp01((time - glyph.startTime) / max(attack, 0.02))) *
                (1 - TemperaEasing.easeInOut(TemperaEasing.clamp01((time - glyph.endTime) / EMPHASIS_DECAY)))
        }

        // 唱完后字块以中心为轴缓慢撑开字距；刚性的外扩，没有漂移/浮动/旋转。
        val releaseStart = max(glyph.endTime, glyph.settleTime)
        val release = TemperaEasing.easeInOut(
            TemperaEasing.clamp01(
                (time - releaseStart) / max(glyph.releaseTime - releaseStart, 0.001),
            ),
        )
        val spread = release * TemperaEasing.clamp01(motion) * RELEASE_TRACKING
        val driftX = glyph.trackingX * spread
        val driftY = glyph.trackingY * spread

        val amount = TemperaEasing.clamp01(motion)
        val swell = emphasis * CURRENT_EMPHASIS * amount
        return TemperaGlyphMotionFrame(
            visible = time >= glyph.startTime,
            alpha = alpha,
            x = entrance.x * motion + driftX,
            y = entrance.y * motion + driftY,
            rotation = glyph.rotation + entrance.rotation * motion,
            scaleX = entrance.scaleX + (1 - entrance.scaleX) * (1 - amount) + swell,
            scaleY = entrance.scaleY + (1 - entrance.scaleY) * (1 - amount) + swell,
            echoX = entrance.x * motion,
            echoY = entrance.y * motion,
            echoAlpha = entrance.echo * (1 - TemperaEasing.easyEnter(reveal)) * ECHO_ALPHA * amount,
        )
    }

    /** 把镜头内时间比例换成秒，夹在 [minSeconds, maxSeconds]，避免极短/极长镜头快慢失调。 */
    fun resolveShotPacedDuration(
        shotDuration: Double,
        fraction: Double,
        minSeconds: Double,
        maxSeconds: Double,
    ): Double = min(maxSeconds, max(minSeconds, shotDuration * fraction))
}
