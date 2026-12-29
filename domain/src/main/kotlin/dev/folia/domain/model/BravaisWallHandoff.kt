package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.hypot

/**
 * 资料库墙（Bravais）↔ Lattice 的「翻牌交接」纯规则（对齐 major：
 * `src/components/wall/wallHandoff.ts`、`src/stores/useWallHandoffStore.ts`）。
 *
 * 交接期间两面墙同时挂在同一个视口里：每个屏幕位置先是离开的那面墙翻出半圈（0 → 90°），
 * 再是进来的那面墙翻进半圈（−90° → 0），像同一面墙换了内容。两面墙的格子不一定对齐，
 * 所以错开按「到起点的屏幕距离」算，而不是按 slot；同一个屏幕位置在两面墙上拿到同一个延迟。
 */
object BravaisWallHandoff {
    enum class Direction { TO_LATTICE, FROM_LATTICE }
    enum class Mode { FLIP, FADE }
    enum class Phase { CLOSING, WAITING, FLIPPING, OPENING }
    /** 这一面在这次交接里是离开还是进来。 */
    enum class Role { IN, OUT }

    data class Point(val x: Float, val y: Float)
    data class Rect(val x: Float, val y: Float, val width: Float, val height: Float) {
        val center: Point get() = Point(x + width / 2f, y + height / 2f)
    }

    /** 进 Lattice 时首页墙交给 Lattice 的对齐信息（客户区坐标）。 */
    data class Align(
        /** 首页墙上展开着的聚焦卡；没有为 null。 */
        val card: Rect? = null,
        /** 首页墙的一个格点（格子左上角）。 */
        val gridPoint: Point,
    )

    data class Timing(
        val waveMs: Int = BravaisMotion.HANDOFF_WAVE_MS,
        val fadeMs: Int = BravaisMotion.HANDOFF_FADE_MS,
        val openMs: Int = BravaisMotion.HANDOFF_OPEN_MS,
        val closeTimeoutMs: Long = BravaisMotion.HANDOFF_CLOSE_TIMEOUT_MS,
        val waitTimeoutMs: Long = BravaisMotion.HANDOFF_WAIT_TIMEOUT_MS,
    ) {
        companion object {
            val DEFAULT = Timing()
        }
    }

    data class Session(
        val id: Int,
        val direction: Direction,
        val mode: Mode,
        val phase: Phase,
        /** 进 Lattice：缝合上、窗关上了；回资料库墙：挂上并画好了。 */
        val homeReady: Boolean = false,
        /** 进 Lattice：Lattice 量好尺寸、摆好相机了。 */
        val latticeReady: Boolean = false,
        /** 波次的起点（客户区坐标），开翻时定下。 */
        val origin: Point? = null,
        /** 开翻的时刻（uptime ms）；两边按它对表。 */
        val startedAt: Long? = null,
        /** 首页墙有没有透光的窗；回资料库墙时挂上后才知道，之前为 null。 */
        val seeThrough: Boolean? = null,
        val align: Align? = null,
        val timing: Timing = Timing.DEFAULT,
    )

    /** 交接中的哪一面：资料库墙（HOME）或 Lattice。 */
    enum class Side { HOME, LATTICE }

    /** 这一面在这次交接里是离开（OUT）还是进来（IN）。 */
    fun resolveRole(session: Session?, side: Side): Role? {
        if (session == null) return null
        val leaving = if (session.direction == Direction.TO_LATTICE) Side.HOME else Side.LATTICE
        return if (side == leaving) Role.OUT else Role.IN
    }

    /** 格距在屏幕上的长度（世界单位的格距 × 相机缩放）。 */
    fun pitchPx(pitch: Float, scale: Float): Float = pitch * scale

    /** 某个屏幕位置从开翻起要等多久才翻出（毫秒）。翻进 = 这个值 + [BravaisMotion.HANDOFF_FLIP_OUT_MS]。 */
    fun delay(point: Point, origin: Point, pitchPx: Float): Float {
        val distance = hypot(point.x - origin.x, point.y - origin.y)
        return minOf(BravaisMotion.HANDOFF_MAX_DELAY_MS.toFloat(), (distance / maxOf(pitchPx, 1f)) * BravaisMotion.HANDOFF_STAGGER_MS_PER_CELL)
    }

    /** 往哪边转：起点左边的往左翻（−1），其余往右（与 flipPlan 的 direction 相同）。 */
    fun direction(point: Point, origin: Point): Int = if (point.x < origin.x) -1 else 1

    /** 一个位置的排期：翻出在 [outAt] 开始，翻进在 [inAt] 开始（都相对开翻时刻，毫秒）。 */
    data class Spot(val outAt: Float, val inAt: Float, val direction: Int)

    fun spot(rect: Rect, origin: Point, pitchPx: Float): Spot {
        val at = delay(rect.center, origin, pitchPx)
        return Spot(outAt = at, inAt = at + BravaisMotion.HANDOFF_FLIP_OUT_MS, direction = direction(rect.center, origin))
    }

    /** 两个矩形在客户区里相交（只翻视口里看得见的那些）。 */
    fun rectsIntersect(a: Rect, b: Rect): Boolean =
        a.x < b.x + b.width && a.x + a.width > b.x && a.y < b.y + b.height && a.y + a.height > b.y

    /** 把 [from] 挪到与 [to] 同一套间距为 [pitch] 的网格线上要挪多少，结果在 [−pitch/2, pitch/2) 里。 */
    fun alignToPitch(from: Float, to: Float, pitch: Float): Float {
        if (!(pitch > 0f)) return 0f
        var delta = (to - from) % pitch
        if (delta >= pitch / 2f) delta -= pitch
        if (delta < -pitch / 2f) delta += pitch
        return delta
    }

    /**
     * Lattice 进场时相机要挪多少才和资料库墙对齐（客户区像素）：
     * 两边都有展开的聚焦卡时让两张卡重合；否则只对齐格线（挪动不超过半个格距）。
     */
    fun resolveAlignment(
        homeCard: Rect?,
        latticeCard: Rect?,
        homeGridPoint: Point,
        latticeGridPoint: Point,
        pitchPx: Float,
    ): Point = if (homeCard != null && latticeCard != null) {
        Point(homeCard.x - latticeCard.x, homeCard.y - latticeCard.y)
    } else {
        Point(
            x = alignToPitch(latticeGridPoint.x, homeGridPoint.x, pitchPx),
            y = alignToPitch(latticeGridPoint.y, homeGridPoint.y, pitchPx),
        )
    }

    /** 进 Lattice · closing 要等多久再量磁贴的位置：缝合上、veil 盖上、整层回正都落定。 */
    fun handoffCloseWaitMs(
        openWidth: Float,
        tiltDeg: Float,
        seeThrough: Boolean,
        reducedMotion: Boolean,
    ): Long {
        if (reducedMotion) return 0L
        val seamMs = if (openWidth > 0.5f) BravaisMotion.SEAM_TWEEN_MS.toLong() else 0L
        val veilMs = if (seeThrough) BravaisMotion.HANDOFF_VEIL_FADE_MS.toLong() else 0L
        val tiltMs = if (abs(tiltDeg) >= 0.001f) BravaisMotion.SEAM_TWEEN_MS + BravaisMotion.HANDOFF_TILT_SETTLE_SLACK_MS else 0L
        return maxOf(seamMs, veilMs, tiltMs)
    }
}
