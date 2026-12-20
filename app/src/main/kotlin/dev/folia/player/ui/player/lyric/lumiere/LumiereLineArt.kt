package dev.folia.player.ui.player.lyric.lumiere

import dev.folia.domain.lyrics.lumiere.LineArtSpec
import dev.folia.domain.lyrics.lumiere.LinePath
import dev.folia.domain.lyrics.lumiere.ResolvedBeam
import dev.folia.domain.lyrics.lumiere.Rgb
import dev.folia.domain.lyrics.lumiere.Vec2
import dev.folia.domain.lyrics.lumiere.compressLight
import dev.folia.domain.lyrics.lumiere.lightAt
import dev.folia.gl.GlFlexBatch
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 光学线稿：一组折线（高度单位坐标），按进度描出来，节点上有闪点。
 * 移植自上游 `lineart/lineArt.ts`：描线进度变化时才重算几何，受光强弱只改颜色。
 *
 * 上游用 Pixi 的 Graphics 描边；这里用 [GlFlexBatch.line] 逐段画，外描一圈半透明的宽线当柔光。
 */
class LumiereLineArt(
    private val heightPx: Int,
    spec: LineArtSpec,
    private val starTexture: Int,
) {

    private class BuiltPath(
        val spec: LinePath,
        val lengths: DoubleArray,
        val total: Double,
        val midpoint: Vec2,
    )

    private val h = heightPx.toDouble()

    private val paths: List<BuiltPath> = spec.paths
        .filter { it.points.size > 1 }
        .map { path ->
            val lengths = DoubleArray(path.points.size)
            var acc = 0.0
            for (i in 1 until path.points.size) {
                val a = path.points[i - 1]
                val b = path.points[i]
                acc += hypot(b.x - a.x, b.y - a.y)
                lengths[i] = acc
            }
            BuiltPath(path, lengths, acc, path.points[path.points.size / 2])
        }

    private val nodes = spec.nodes

    /**
     * @param draw 整组描线进度 0..1
     * @param fade 整体亮度（进退场）
     */
    fun draw(
        batch: GlFlexBatch,
        time: Double,
        draw: Double,
        fade: Double,
        beams: List<ResolvedBeam>,
        color: Rgb,
    ) {
        if (fade <= 0.003) return
        for (path in paths) {
            val delay = path.spec.delay
            val span = max(path.spec.span, 1e-3)
            val local = clamp01((draw - delay) / span)
            val u = 1 - local
            val eased = 1 - u * u * u
            val amount = eased * path.total
            if (amount <= 0.0) continue
            val lit = compressLight(lightAt(beams, path.midpoint.x, path.midpoint.y))
            // 光束外的线也要看得见（参考图里取景框、叶片都在暗处），受光的部分再亮一截。
            val alpha = min(1.0, path.spec.alpha * fade * (0.55 + 0.9 * lit))
            if (alpha <= 0.003) continue
            val widthPx = path.spec.width * h
            // 柔光外圈：宽 3.2 倍、透明度 0.12。
            strokePath(batch, path, amount, widthPx * 3.2, alpha * 0.12, color)
            strokePath(batch, path, amount, widthPx, alpha, color)
        }
        for (node in nodes) {
            val appear = clamp01((draw - node.delay) / 0.08)
            if (appear <= 0.003) continue
            val lit = compressLight(lightAt(beams, node.at.x, node.at.y))
            val twinkle = 0.55 + 0.45 * sin(time * 2.3 + node.twinklePhase)
            val alpha = appear * fade * (0.25 + 0.75 * lit) * twinkle
            if (alpha <= 0.004) continue
            val pop = 1 + (1 - appear) * 1.5
            val px = node.size * h * pop * (0.8 + 0.2 * twinkle)
            batch.quad(
                textureId = starTexture,
                cx = node.at.x * h,
                cy = node.at.y * h,
                halfW = px / 2,
                halfH = px / 2,
                r = color.r.toFloat(),
                g = color.g.toFloat(),
                b = color.b.toFloat(),
                a = alpha.toFloat(),
            )
        }
    }

    /** 画出一条线的前 amount 长度（考虑虚线）。 */
    private fun strokePath(batch: GlFlexBatch, path: BuiltPath, amount: Double, widthPx: Double, alpha: Double, color: Rgb) {
        if (widthPx <= 0.02) return
        val points = path.spec.points
        val limit = min(amount, path.total)
        val dash = path.spec.dash
        val period = if (dash != null) dash.first + dash.second else 0.0
        for (i in 1 until points.size) {
            val start = path.lengths[i - 1]
            if (start >= limit) break
            val end = min(path.lengths[i], limit)
            if (end <= start) continue
            if (dash == null) {
                val f0 = if (path.lengths[i] - path.lengths[i - 1] > 1e-9) {
                    (start - path.lengths[i - 1]) / (path.lengths[i] - path.lengths[i - 1])
                } else 0.0
                val f1 = if (path.lengths[i] - path.lengths[i - 1] > 1e-9) {
                    (end - path.lengths[i - 1]) / (path.lengths[i] - path.lengths[i - 1])
                } else 0.0
                val ax = (points[i - 1].x + (points[i].x - points[i - 1].x) * f0) * h
                val ay = (points[i - 1].y + (points[i].y - points[i - 1].y) * f0) * h
                val bx = (points[i - 1].x + (points[i].x - points[i - 1].x) * f1) * h
                val by = (points[i - 1].y + (points[i].y - points[i - 1].y) * f1) * h
                batch.line(ax, ay, bx, by, widthPx, color.r.toFloat(), color.g.toFloat(), color.b.toFloat(), alpha.toFloat())
                continue
            }
            // 虚线：按周期的整数下标取出落在本段里的每一截实线（不用浮点游标，避免卡在边界上）。
            var k = Math.floor(start / period).toInt()
            while (k * period < end) {
                val from = max(start, k * period)
                val to = min(end, k * period + dash.first)
                if (to > from) {
                    val seg = path.lengths[i] - path.lengths[i - 1]
                    val f0 = if (seg > 1e-9) (from - path.lengths[i - 1]) / seg else 0.0
                    val f1 = if (seg > 1e-9) (to - path.lengths[i - 1]) / seg else 0.0
                    val ax = (points[i - 1].x + (points[i].x - points[i - 1].x) * f0) * h
                    val ay = (points[i - 1].y + (points[i].y - points[i - 1].y) * f0) * h
                    val bx = (points[i - 1].x + (points[i].x - points[i - 1].x) * f1) * h
                    val by = (points[i - 1].y + (points[i].y - points[i - 1].y) * f1) * h
                    batch.line(ax, ay, bx, by, widthPx, color.r.toFloat(), color.g.toFloat(), color.b.toFloat(), alpha.toFloat())
                }
                k += 1
            }
        }
    }

    private fun pointAt(path: BuiltPath, index: Int, distance: Double): Vec2 {
        val points = path.spec.points
        val a = points[index - 1]
        val b = points[index]
        val segment = path.lengths[index] - path.lengths[index - 1]
        val f = if (segment > 1e-9) (distance - path.lengths[index - 1]) / segment else 0.0
        return Vec2(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
    }

    private fun clamp01(value: Double): Double = min(1.0, max(0.0, value))
}
