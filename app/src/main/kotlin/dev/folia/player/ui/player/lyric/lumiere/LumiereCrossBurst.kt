package dev.folia.player.ui.player.lyric.lumiere

import dev.folia.domain.lyrics.lumiere.LUMIERE_BURST_DURATION
import dev.folia.domain.lyrics.lumiere.Rgb
import dev.folia.domain.lyrics.lumiere.lumiereClamp01
import dev.folia.domain.lyrics.lumiere.mixRgb
import dev.folia.gl.GlFlexBatch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

/**
 * 十字爆闪（EVA 式）的绘制。移植自上游 `light/crossBurst.ts`。
 *
 * 一个小十字 = 冲击环 + 竖直光柱（外晕 + 亮芯）+ 横条（外晕 + 亮芯）+ 白闪，
 * 全部由「引爆后的秒数 age」决定，不存历史。
 */
class LumiereCrossBurst(private val sprites: LumiereSprites) {

    /** 一次引爆的画面对应量。 */
    class Event(
        val age: Double,
        /** 爆点（设备像素）。 */
        val x: Double,
        val y: Double,
        /** 竖向光柱的长度（设备像素）。 */
        val length: Double,
        val color: Rgb,
    )

    fun draw(batch: GlFlexBatch, events: List<Event>) {
        for (event in events) {
            if (event.age < 0 || event.age > LUMIERE_BURST_DURATION) continue
            val age = event.age
            val length = event.length
            if (length <= 0.5) continue
            // 30ms 点亮，之后快速衰减（0.16s 常数），0.6s 内基本消失。
            val envelope = lumiereClamp01(age / 0.03) * Math.exp(-max(0.0, age - 0.03) / 0.16)
            if (envelope <= 0.002) continue
            val spread = 1 + age * 2
            val glow = event.color
            val core = mixRgb(event.color, Rgb.WHITE, 0.75)
            val cx = event.x
            val cy = event.y

            // 小冲击环（最底下）。
            val ring = easeOutCubic(age / 0.4)
            val ringSize = length * 0.9 * ring
            if (ringSize > 0.5) {
                val ringAlpha = 0.35 * (1 - ring) * lumiereClamp01(age / 0.03)
                if (ringAlpha > 0.003) {
                    batch.quad(
                        textureId = sprites.bokeh,
                        cx = cx,
                        cy = cy - length * 0.42,
                        halfW = ringSize / 2,
                        halfH = ringSize / 2,
                        r = glow.r.toFloat(),
                        g = glow.g.toFloat(),
                        b = glow.b.toFloat(),
                        a = ringAlpha.toFloat(),
                    )
                }
            }

            // 竖直光柱：从字脚下 0.3L 到字上方 0.7L（拉丁十字），80ms 内拉满。
            val verticalLength = length * easeOutExpo(age / 0.08)
            drawStreak(batch, cx, cy - length * 0.2, verticalLength, length * 0.1 * spread, 0.6, glow, envelope, rotated = true)
            drawStreak(batch, cx, cy - length * 0.2, verticalLength, length * 0.02 * spread, 1.0, core, envelope, rotated = true)

            // 横条：晚 20ms，100ms 内展开，交点在光柱上段。
            val horizontalLength = length * 0.62 * easeOutExpo((age - 0.02) / 0.1)
            val barAlpha = envelope * lumiereClamp01((age - 0.02) / 0.03)
            drawStreak(batch, cx, cy - length * 0.42, horizontalLength, length * 0.09 * spread, 0.55, glow, barAlpha, rotated = false)
            drawStreak(batch, cx, cy - length * 0.42, horizontalLength, length * 0.018 * spread, 0.95, core, barAlpha, rotated = false)

            // 引爆的白闪。
            val flashSize = length * (0.35 + age * 0.8)
            val flashAlpha = Math.exp(-age / 0.07)
            if (flashAlpha > 0.003) {
                batch.quad(
                    textureId = sprites.dot,
                    cx = cx,
                    cy = cy - length * 0.42,
                    halfW = flashSize / 2,
                    halfH = flashSize / 2,
                    r = core.r.toFloat(),
                    g = core.g.toFloat(),
                    b = core.b.toFloat(),
                    a = flashAlpha.toFloat(),
                )
            }
        }
    }

    private fun drawStreak(
        batch: GlFlexBatch,
        cx: Double,
        cy: Double,
        length: Double,
        thickness: Double,
        alpha: Double,
        color: Rgb,
        envelope: Double,
        rotated: Boolean,
    ) {
        if (length <= 0.5 || thickness <= 0.1) return
        val a = alpha * envelope
        if (a <= 0.003) return
        batch.quad(
            textureId = sprites.streak,
            cx = cx,
            cy = cy,
            halfW = max(1.0, length) / 2,
            halfH = max(0.6, thickness) / 2,
            rotation = if (rotated) PI / 2 else 0.0,
            r = color.r.toFloat(),
            g = color.g.toFloat(),
            b = color.b.toFloat(),
            a = a.toFloat(),
        )
    }

    private fun easeOutExpo(value: Double): Double {
        val t = lumiereClamp01(value)
        return if (t >= 1) 1.0 else 1 - Math.pow(2.0, -10 * t)
    }

    private fun easeOutCubic(value: Double): Double {
        val u = 1 - lumiereClamp01(value)
        return 1 - u * u * u
    }
}

/** 多个小十字叠加时的提亮（由调用方封顶）。 */
internal fun lumiereBurstEventCount(events: List<LumiereCrossBurst.Event>): Int =
    min(events.size, 14)
