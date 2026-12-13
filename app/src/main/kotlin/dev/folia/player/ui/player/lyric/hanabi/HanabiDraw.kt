package dev.folia.player.ui.player.lyric.hanabi

import kotlin.math.cos
import kotlin.math.sin

/**
 * 装饰件与片尾卡共用的二维图元：都画在「镜头本地坐标」里，由 [matrix] 一次性变换到屏幕。
 *
 * 上游这些形状是 Pixi 的 Graphics（描边圆、方框、折线、扇形），这里拆成三角形 / 线段提交给 [HanabiBatch]。
 * 矩阵是等比缩放 + 旋转 + 平移，所以线宽乘 [HanabiMatrix.scale]、角度加 [HanabiMatrix.rotation] 即可。
 */
object HanabiDraw {

    fun r(color: Int) = ((color shr 16) and 255) / 255f
    fun g(color: Int) = ((color shr 8) and 255) / 255f
    fun b(color: Int) = (color and 255) / 255f

    /** 一个精灵：中心 (x, y)、宽高、旋转（本地角度）。 */
    fun quad(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        texture: Int,
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        rotation: Double,
        color: Int,
        alpha: Double,
        u0: Float = 0f,
        v0: Float = 0f,
        u1: Float = 1f,
        v1: Float = 1f,
    ) {
        if (width <= 0.05 || height <= 0.05 || alpha <= 0.004) return
        val s = matrix.scale
        batch.quad(
            texture,
            matrix.applyX(x, y), matrix.applyY(x, y),
            width / 2 * s, height / 2 * s,
            rotation + matrix.rotation,
            u0, v0, u1, v1,
            r(color), g(color), b(color),
            alpha.coerceIn(0.0, 1.0).toFloat(),
        )
    }

    /** 多边形填充：以首点为扇心（凸多边形 / 星形都成立）。 */
    fun poly(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        xs: DoubleArray,
        ys: DoubleArray,
        count: Int,
        color: Int,
        alpha: Double,
    ) {
        if (count < 3 || alpha <= 0.004) return
        val s = matrix.scale
        val ox = matrix.applyX(xs[0], ys[0])
        val oy = matrix.applyY(xs[0], ys[0])
        val cr = r(color)
        val cg = g(color)
        val cb = b(color)
        val a = alpha.coerceIn(0.0, 1.0).toFloat()
        for (i in 1 until count - 1) {
            batch.triangle(
                ox, oy,
                matrix.applyX(xs[i], ys[i]), matrix.applyY(xs[i], ys[i]),
                matrix.applyX(xs[i + 1], ys[i + 1]), matrix.applyY(xs[i + 1], ys[i + 1]),
                cr, cg, cb, a,
            )
        }
        if (s <= 0) return
    }

    /** 折线：每一段一个四边形。 */
    fun polyline(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        xs: DoubleArray,
        ys: DoubleArray,
        count: Int,
        closed: Boolean,
        width: Double,
        color: Int,
        alpha: Double,
    ) {
        if (count < 2 || width <= 0.01 || alpha <= 0.004) return
        val s = matrix.scale
        val w = width * s
        val cr = r(color)
        val cg = g(color)
        val cb = b(color)
        val a = alpha.coerceIn(0.0, 1.0).toFloat()
        val last = if (closed) count else count - 1
        for (i in 0 until last) {
            val j = (i + 1) % count
            val x0 = matrix.applyX(xs[i], ys[i])
            val y0 = matrix.applyY(xs[i], ys[i])
            val x1 = matrix.applyX(xs[j], ys[j])
            val y1 = matrix.applyY(xs[j], ys[j])
            val dx = x1 - x0
            val dy = y1 - y0
            val len = Math.hypot(dx, dy)
            if (len < 0.01) continue
            val nx = -dy / len * w / 2
            val ny = dx / len * w / 2
            batch.triangle(x0 + nx, y0 + ny, x1 + nx, y1 + ny, x1 - nx, y1 - ny, cr, cg, cb, a)
            batch.triangle(x0 + nx, y0 + ny, x1 - nx, y1 - ny, x0 - nx, y0 - ny, cr, cg, cb, a)
        }
    }

    /** 描边圆：一圈四边形（比逐段 line 少一半三角形）。 */
    fun strokeCircle(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        cx: Double,
        cy: Double,
        radius: Double,
        width: Double,
        color: Int,
        alpha: Double,
        segments: Int = 48,
    ) {
        if (radius <= 0.01 || width <= 0.01 || alpha <= 0.004) return
        val s = matrix.scale
        val inner = (radius - width / 2).coerceAtLeast(0.0)
        val outer = radius + width / 2
        val cr = r(color)
        val cg = g(color)
        val cb = b(color)
        val a = alpha.coerceIn(0.0, 1.0).toFloat()
        val ocx = matrix.applyX(cx, cy)
        val ocy = matrix.applyY(cx, cy)
        val rot = matrix.rotation
        for (i in 0 until segments) {
            val a0 = i.toDouble() / segments * Math.PI * 2 + rot
            val a1 = (i + 1).toDouble() / segments * Math.PI * 2 + rot
            val c0 = cos(a0)
            val s0 = sin(a0)
            val c1 = cos(a1)
            val s1 = sin(a1)
            batch.triangle(
                ocx + c0 * inner * s, ocy + s0 * inner * s,
                ocx + c0 * outer * s, ocy + s0 * outer * s,
                ocx + c1 * outer * s, ocy + s1 * outer * s,
                cr, cg, cb, a,
            )
            batch.triangle(
                ocx + c0 * inner * s, ocy + s0 * inner * s,
                ocx + c1 * outer * s, ocy + s1 * outer * s,
                ocx + c1 * inner * s, ocy + s1 * inner * s,
                cr, cg, cb, a,
            )
        }
    }

    /** 描边椭圆（可整体旋转）。 */
    fun strokeEllipse(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        cx: Double,
        cy: Double,
        rx: Double,
        ry: Double,
        rotation: Double,
        width: Double,
        color: Int,
        alpha: Double,
        segments: Int = 64,
    ) {
        if (rx <= 0.01 || ry <= 0.01 || width <= 0.01 || alpha <= 0.004) return
        val cr = r(color)
        val cg = g(color)
        val cb = b(color)
        val a = alpha.coerceIn(0.0, 1.0).toFloat()
        val cosR = cos(rotation)
        val sinR = sin(rotation)
        fun exX(t: Double, k: Double): Double {
            val x = cos(t) * rx * k
            val y = sin(t) * ry * k
            return cx + x * cosR - y * sinR
        }
        fun exY(t: Double, k: Double): Double {
            val x = cos(t) * rx * k
            val y = sin(t) * ry * k
            return cy + x * sinR + y * cosR
        }
        val thin = width / 2 / minOf(rx, ry)
        val kIn = (1 - thin).coerceAtLeast(0.0)
        val kOut = 1 + thin
        for (i in 0 until segments) {
            val t0 = i.toDouble() / segments * Math.PI * 2
            val t1 = (i + 1).toDouble() / segments * Math.PI * 2
            batch.triangle(
                matrix.applyX(exX(t0, kIn), exY(t0, kIn)), matrix.applyY(exX(t0, kIn), exY(t0, kIn)),
                matrix.applyX(exX(t0, kOut), exY(t0, kOut)), matrix.applyY(exX(t0, kOut), exY(t0, kOut)),
                matrix.applyX(exX(t1, kOut), exY(t1, kOut)), matrix.applyY(exX(t1, kOut), exY(t1, kOut)),
                cr, cg, cb, a,
            )
            batch.triangle(
                matrix.applyX(exX(t0, kIn), exY(t0, kIn)), matrix.applyY(exX(t0, kIn), exY(t0, kIn)),
                matrix.applyX(exX(t1, kOut), exY(t1, kOut)), matrix.applyY(exX(t1, kOut), exY(t1, kOut)),
                matrix.applyX(exX(t1, kIn), exY(t1, kIn)), matrix.applyY(exX(t1, kIn), exY(t1, kIn)),
                cr, cg, cb, a,
            )
        }
    }

    /** 描边矩形（可旋转）。 */
    fun strokeRect(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        cx: Double,
        cy: Double,
        halfW: Double,
        halfH: Double,
        rotation: Double,
        width: Double,
        color: Int,
        alpha: Double,
    ) {
        if (halfW <= 0.01 || halfH <= 0.01 || width <= 0.01) return
        val c = cos(rotation)
        val s = sin(rotation)
        val xs = DoubleArray(4)
        val ys = DoubleArray(4)
        val lx = doubleArrayOf(-halfW, halfW, halfW, -halfW)
        val ly = doubleArrayOf(-halfH, -halfH, halfH, halfH)
        for (i in 0..3) {
            xs[i] = cx + lx[i] * c - ly[i] * s
            ys[i] = cy + lx[i] * s + ly[i] * c
        }
        polyline(batch, matrix, xs, ys, 4, true, width, color, alpha)
    }

    /** 一段圆弧（虚线圆用）：从 a0 到 a1。 */
    fun arc(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        cx: Double,
        cy: Double,
        radius: Double,
        a0: Double,
        a1: Double,
        width: Double,
        color: Int,
        alpha: Double,
        steps: Int = 6,
    ) {
        val xs = DoubleArray(steps + 1)
        val ys = DoubleArray(steps + 1)
        for (i in 0..steps) {
            val t = a0 + (a1 - a0) * i / steps
            xs[i] = cx + cos(t) * radius
            ys[i] = cy + sin(t) * radius
        }
        polyline(batch, matrix, xs, ys, steps + 1, false, width, color, alpha)
    }

    /** 圆环（纹理 ring 的替身：实心细环，用于印章冲击波）。 */
    fun ring(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        cx: Double,
        cy: Double,
        radius: Double,
        width: Double,
        color: Int,
        alpha: Double,
    ) = strokeCircle(batch, matrix, cx, cy, radius, width, color, alpha)
}
