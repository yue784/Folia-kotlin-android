package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.cos

/**
 * 专辑封面从被点磁贴飞到海报、返回时飞回原来那一格的纯规则（对齐 major `bravaisCoverFlight.ts`）。
 *
 * 上游用 DOM 三角探针量出起点与每帧的终点（中心、宽高、角度）；本端用世界坐标 + 相机缩放 / 倾斜
 * 换算成屏幕四边形，插值规则完全一致：角度走最近的一边，位移与宽高线性插值，抬起时按 sin(πt) 放大并加软阴影。
 */
object BravaisCoverFlight {
    data class Point(val x: Float, val y: Float)
    data class Quad(val center: Point, val width: Float, val height: Float, val angleDeg: Float = 0f)

    /** 与上游 `lerpQuad` 一致：角度走最近的一边（deg）。 */
    fun lerpQuad(from: Quad, to: Quad, t: Float): Quad {
        var turn = (to.angleDeg - from.angleDeg) % 360f
        if (turn > 180f) turn -= 360f
        if (turn < -180f) turn += 360f
        val mix = { a: Float, b: Float -> a + (b - a) * t }
        return Quad(
            center = Point(mix(from.center.x, to.center.x), mix(from.center.y, to.center.y)),
            width = mix(from.width, to.width),
            height = mix(from.height, to.height),
            angleDeg = from.angleDeg + turn * t,
        )
    }

    /** 与上游 `easeInOut` 一致（三次缓入缓出）。 */
    fun easeInOut(t: Float): Float = if (t < 0.5f) {
        4f * t * t * t
    } else {
        val u = -2f * t + 2f
        1f - u * u * u / 2f
    }

    /** 抬起幅度 sin(πt)：飞行中途的放大、软阴影与硬阴影透明度都跟着它。 */
    fun lift(t: Float): Float = kotlin.math.sin(Math.PI * t.coerceIn(0f, 1f)).toFloat()

    /** 飞行层放大：`scale = 1 + lift * COVER_LIFT_SCALE`。 */
    fun scale(t: Float): Float = 1f + lift(t) * BravaisMotion.COVER_LIFT_SCALE

    /** 硬阴影偏移：从 0 长到海报封面的 12dp（按进度插值）。 */
    fun hardShadowOffset(from: Float, to: Float, t: Float): Float = from + (to - from) * t

    /** 硬阴影透明度：前半从 100% 降到 0，后半从 0 升到 100%（与上游 `alpha` 一致）。 */
    fun hardShadowAlpha(t: Float): Float = if (t < 0.5f) 1f - t * 2f else t * 2f - 1f

    /**
     * 世界坐标的矩形 → 屏幕四边形：相机中心 [center]、缩放 [scale]、整层倾斜 [tiltDeg]，
     * 视口中心 [viewCenter]。倾斜按绕 Y 轴的 2D 投影近似（cos 缩宽，角度取倾斜的一半）。
     */
    fun project(
        rect: BravaisWallHandoff.Rect,
        center: BravaisWallHandoff.Point,
        scale: Float,
        tiltDeg: Float,
        viewCenter: BravaisWallHandoff.Point,
    ): Quad {
        val cx = (rect.center.x - center.x) * scale + viewCenter.x
        val cy = (rect.center.y - center.y) * scale + viewCenter.y
        val radians = Math.toRadians(tiltDeg.toDouble())
        return Quad(
            center = Point(cx, cy),
            width = rect.width * scale * abs(cos(radians)).toFloat(),
            height = rect.height * scale,
            angleDeg = tiltDeg * 0.5f,
        )
    }

    /** 两个封面标识是否相同（上游 `getCoverIdentity`）：远端 url 去掉尺寸 query 后比较，本地用专辑 id。 */
    fun sameCover(aUrl: String?, aId: Long, bUrl: String?, bId: Long): Boolean {
        val a = aUrl?.substringBefore('?')?.takeIf { it.isNotBlank() }
        val b = bUrl?.substringBefore('?')?.takeIf { it.isNotBlank() }
        return if (a != null && b != null) {
            a == b
        } else {
            a == null && b == null && aId >= 0L && aId == bId
        }
    }
}
