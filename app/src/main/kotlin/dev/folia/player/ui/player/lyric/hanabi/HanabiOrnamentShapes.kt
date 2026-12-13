package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.HanabiEase.TAU
import dev.folia.domain.lyrics.hanabi.OrnamentPlacement
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// 上游 `mg/ornamentShapes.ts`：几何类装饰件。形状在构建时算好，逐帧只改 transform 与 alpha。

private fun HanabiPainter.circle(cx: Double, cy: Double, radius: Double, width: Double, color: Int, alpha: Double) =
    HanabiDraw.strokeCircle(batch, matrix, cx, cy, radius, width, color, alpha)

private fun HanabiPainter.ellipse(
    cx: Double, cy: Double, rx: Double, ry: Double, rotation: Double, width: Double, color: Int, alpha: Double,
) = HanabiDraw.strokeEllipse(batch, matrix, cx, cy, rx, ry, rotation, width, color, alpha)

private fun HanabiPainter.rect(
    cx: Double, cy: Double, hw: Double, hh: Double, rotation: Double, width: Double, color: Int, alpha: Double,
) = HanabiDraw.strokeRect(batch, matrix, cx, cy, hw, hh, rotation, width, color, alpha)

/** 落点的「大件」半径：behind / around 围住字组，其余是小件。 */
private fun siteRadius(placement: OrnamentPlacement, site: HanabiKit.Site, fallback: Double): Double = when (placement) {
    OrnamentPlacement.BEHIND -> hypot(site.w, site.h) * 0.8
    OrnamentPlacement.AROUND -> hypot(site.w, site.h) * 0.95
    OrnamentPlacement.SCREEN -> min(site.w, site.h) * 0.75
    else -> max(site.w, fallback) * 1.3
}

// ─── ring：扩散的描边圆环 ──────────────────────────────────────────────

internal fun ringOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val oneShot = kit.spec.placement == OrnamentPlacement.GLYPHS
    val layers = if (oneShot) 1 else min(3, kit.count(2.4, 1))
    val line = max(1.5, kit.size * 0.055)
    val units = kit.sites("single", 8).mapIndexed { si, site ->
        val radius = siteRadius(kit.spec.placement, site, kit.size * 0.5) * (if (oneShot) 1.3 else 1.0)
        Triple(site, radius, si)
    }
    val p = HanabiKit.SitePos()
    return { painter, time ->
        val anchors = kit.anchors(time)
        for ((site, radius, si) in units) {
            kit.pos(site, anchors, p)
            val e = time - site.start
            for (j in 0 until layers) {
                val local = e - j * 0.09
                val x = kit.exit(time, j * 0.05)
                if (local < 0 || x >= 1) continue
                val scale: Double
                val alpha: Double
                if (oneShot) {
                    val k = HanabiEase.clamp01(local / 0.8)
                    scale = 0.3 + 1.1 * HanabiEase.easeOutExpo(k)
                    alpha = Math.pow(1 - k, 1.5)
                } else {
                    scale = HanabiEase.lerp(0.2, 1.0, HanabiEase.easeOutBack(local / 0.55, 2.4)) *
                        (1 + 0.025 * sin(TAU * (time * 0.5 + j / 3.0)))
                    alpha = HanabiEase.clamp01(local / 0.08)
                }
                var s = scale
                var a = alpha
                if (!oneShot) {
                    s *= 1 - HanabiEase.easeInBack(x, 2.0)
                    a *= 1 - x
                }
                if (a <= 0.005 || s <= 0.001) continue
                painter.circle(
                    p.x, p.y, radius * s * (1 + 0.14 * j),
                    line * (if (j == 0) 1.6 else 0.8) * s,
                    kit.color(si + j), a * p.alpha,
                )
            }
            if (!oneShot) {
                val q = HanabiEase.fract((e - 0.6) / 1.8)
                val x = kit.exit(time)
                if (e > 0.6 && x < 1) {
                    painter.circle(
                        p.x, p.y, radius * (1 + 0.55 * HanabiEase.easeOutCubic(q)),
                        line * 0.6 * (1 + 0.55 * HanabiEase.easeOutCubic(q)),
                        kit.color(si + 1), 0.55 * Math.pow(1 - q, 2.0) * (1 - x) * p.alpha,
                    )
                }
            }
        }
    }
}

// ─── spokes：集中线 ────────────────────────────────────────────────────

internal fun spokesOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val oneShot = kit.spec.placement == OrnamentPlacement.GLYPHS
    val big = kit.spec.placement == OrnamentPlacement.BEHIND ||
        kit.spec.placement == OrnamentPlacement.AROUND || kit.spec.placement == OrnamentPlacement.SCREEN
    val pad = kit.size * 0.45

    class Spoke(
        val cos: Double, val sin: Double, val inner: Double,
        val length: Double, val thick: Double, val delay: Double, val salt: Double, val color: Int,
    )

    val units = kit.sites("single", 6).mapIndexed { si, site ->
        val n = if (oneShot) 8 else kit.count(if (big) 28.0 else 10.0, 6)
        val spokes = (0 until n).map { i ->
            val angle = TAU * i / n + (kit.rng() - 0.5) * (TAU / n) * 0.7
            val c = cos(angle)
            val s = sin(angle)
            // 大件：内缘贴着字组的椭圆包络，线从字组外面向外放射。
            val inner = if (big) {
                1 / sqrt(Math.pow(c / (site.w + pad), 2.0) + Math.pow(s / (site.h + pad), 2.0))
            } else {
                site.w * 1.1
            }
            Spoke(
                c, s, inner,
                kit.size * (if (oneShot) 0.5 + kit.rng() * 0.5 else 0.7 + kit.rng() * 1.7),
                max(1.2, kit.size * (0.035 + kit.rng() * 0.05)),
                (i % 6) * 0.015, (si * 97 + i).toDouble(), kit.color(si + i),
            )
        }
        site to spokes
    }
    val p = HanabiKit.SitePos()
    return { painter, time ->
        val anchors = kit.anchors(time)
        val beat = floor(time * 12)
        val x = kit.exit(time)
        for ((site, spokes) in units) {
            kit.pos(site, anchors, p)
            val e = time - site.start
            for (s in spokes) {
                val local = e - s.delay
                if (local < 0 || x >= 1) continue
                val grow = HanabiEase.easeOutExpo(local / 0.25)
                // 一拍一格的抖动：漫画集中线的「颤」。
                val jitter = 0.72 + 0.45 * HanabiEase.hash01(beat, s.salt)
                var length = s.length * grow * jitter * (1 - x)
                var push = kit.size * 2.5 * HanabiEase.easeInCubic(x)
                var alpha = (0.55 + 0.45 * HanabiEase.hash01(beat + 7, s.salt)) * p.alpha
                if (oneShot) {
                    val k = HanabiEase.clamp01((local - 0.3) / 0.35)
                    push += kit.size * 0.8 * HanabiEase.easeOutCubic(k)
                    length *= 1 - k
                    alpha *= 1 - k
                }
                if (length <= 0.5 || alpha <= 0.01) continue
                val r = s.inner + push + length / 2
                painter.quad(
                    HanabiTextures.TEX_STREAK,
                    p.x + s.cos * r, p.y + s.sin * r,
                    s.thick * (1 - x * 0.5), length,
                    atan2(s.sin, s.cos) + PI / 2,
                    s.color, alpha,
                )
            }
        }
    }
}

// ─── orbit：绕字组旋转的点阵（带一点纵深） ─────────────────────────────

internal fun orbitOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val big = kit.spec.placement == OrnamentPlacement.BEHIND ||
        kit.spec.placement == OrnamentPlacement.AROUND || kit.spec.placement == OrnamentPlacement.SCREEN
    val tilt = -0.18

    class Dot(
        val theta: Double, val omega: Double, val rx: Double, val ry: Double,
        val size: Double, val delay: Double, val color: Int, val texture: Int,
    )

    class Path(val reach: Double, val delay: Double, val color: Int)

    class Unit(val site: HanabiKit.Site, val dots: List<Dot>, val paths: List<Path>, val rx: Double, val ry: Double)

    val units = kit.sites("single", 4).mapIndexed { si, site ->
        val rx = if (big) site.w + kit.size * 0.5 else site.w * 1.5
        val ry = if (big) site.h + kit.size * 0.6 else site.h * 0.8
        // 每圈几列「车厢」：一颗领头的四角星 + 后面渐小的一串点，两圈反向转。
        val trains = if (big) max(2, min(6, kit.count(4.0, 2))) else 2
        val cars = if (big) 5 else 3
        val rings = listOf(
            Triple(0.55, 1.0, trains),
            Triple(-0.85, 1.2, max(1, trains - 1)),
        )
        val paths = rings.mapIndexed { r, ring ->
            Path(ring.second, r * 0.12, kit.color(si + r))
        }
        val dots = ArrayList<Dot>()
        rings.forEachIndexed { r, ring ->
            val omega = ring.first
            val reach = ring.second
            val count = ring.third
            for (index in 0 until count * cars) {
                val train = index / cars
                val car = index % cars
                val leader = car == 0
                dots += Dot(
                    theta = TAU * train / count + r * 0.5 - HanabiEase.sign(omega) * car * 0.11,
                    omega = omega,
                    rx = rx * reach,
                    ry = ry * reach,
                    size = kit.size * (if (leader) 0.34 else 0.14 * (1 - car.toDouble() / (cars + 1))),
                    delay = train * 0.06 + car * 0.03 + r * 0.12,
                    color = kit.color(si + r + train),
                    texture = if (leader) HanabiTextures.TEX_STAR4 else HanabiTextures.TEX_DOT,
                )
            }
        }
        Unit(site, dots, paths, rx, ry)
    }
    val p = HanabiKit.SitePos()
    val cosT = cos(tilt)
    val sinT = sin(tilt)
    return { painter, time ->
        val anchors = kit.anchors(time)
        for (u in units) {
            kit.pos(u.site, anchors, p)
            val e = time - u.site.start
            for (path in u.paths) {
                val local = e - path.delay
                val x = kit.exit(time)
                if (local < 0 || x >= 1) continue
                val scale = max(0.001, HanabiEase.easeOutBack(local / 0.5, 1.8) * (1 + 1.2 * HanabiEase.easeInCubic(x)))
                painter.ellipse(
                    p.x, p.y, u.rx * path.reach * scale, u.ry * path.reach * scale, tilt,
                    max(1.0, kit.size * 0.02) * scale, path.color,
                    0.3 * HanabiEase.clamp01(local / 0.1) * (1 - x) * p.alpha,
                )
            }
            u.dots.forEachIndexed { i, d ->
                val local = e - d.delay
                val x = kit.exit(time, (i % 8) * 0.02)
                if (local < 0 || x >= 1) return@forEachIndexed
                val reach = HanabiEase.spring(local, 1.6, 5.5) * (1 + 1.2 * HanabiEase.easeInCubic(x))
                val theta = d.theta + d.omega * time - HanabiEase.sign(d.omega) * 2.2 * (1 - HanabiEase.easeOutCubic(local / 0.9))
                val ox = cos(theta) * d.rx * reach
                val oy = sin(theta) * d.ry * reach
                // 椭圆下半圈在前、上半圈在后：后面的小一点、暗一点。
                val near = 0.5 + 0.5 * sin(theta)
                val s = d.size * (0.65 + 0.35 * near)
                painter.quad(
                    d.texture,
                    p.x + ox * cosT - oy * sinT, p.y + ox * sinT + oy * cosT,
                    s, s, theta, d.color,
                    HanabiEase.clamp01(local / 0.05) * (0.45 + 0.55 * near) * (1 - x) * p.alpha,
                )
            }
        }
    }
}

// ─── brackets：「」角括号 / 四角取景框 / 跟着唱到的字跳的准星 ─────────────

private val CORNERS = listOf(
    doubleArrayOf(-1.0, -1.0, 0.0),
    doubleArrayOf(1.0, -1.0, PI / 2),
    doubleArrayOf(1.0, 1.0, PI),
    doubleArrayOf(-1.0, 1.0, PI * 1.5),
)

/** 一个角括号：局部 (a,0)→(0,0)→(0,b)，整体旋转 rotation，平移到 (x, y)。 */
private fun HanabiPainter.corner(
    x: Double, y: Double, a: Double, b: Double, rotation: Double, thick: Double, color: Int, alpha: Double,
) {
    if (alpha <= 0.004) return
    val c = cos(rotation)
    val s = sin(rotation)
    val lx = doubleArrayOf(a, 0.0, 0.0)
    val ly = doubleArrayOf(0.0, 0.0, b)
    val xs = DoubleArray(lx.size)
    val ys = DoubleArray(lx.size)
    for (i in lx.indices) {
        xs[i] = x + lx[i] * c - ly[i] * s
        ys[i] = y + lx[i] * s + ly[i] * c
    }
    HanabiDraw.polyline(batch, matrix, xs, ys, 3, false, thick, color, alpha)
}

internal fun bracketsOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val placement = kit.spec.placement
    val thick = max(2.0, kit.size * 0.08)
    val pad = kit.size * 0.4

    if (placement == OrnamentPlacement.GLYPHS && kit.glyphsInfo.isNotEmpty()) {
        val arm = kit.size * 0.28
        val order = kit.glyphsInfo.sortedBy { it.sungAt }
        val colors = CORNERS.indices.map { kit.color(it) }
        return { painter, time ->
            val x = kit.exit(time)
            var current = -1
            for (i in order.indices) if (order[i].sungAt <= time) current = i
            val visible = current >= 0 && time >= kit.start && x < 1
            if (visible) {
                val anchors = kit.anchors(time)
                val cur = order[current]
                val prev = order[max(0, current - 1)]
                val a = anchors.getOrNull(cur.index)
                val b = anchors.getOrNull(prev.index)
                val k = if (current == 0) 1.0 else HanabiEase.easeOutBack((time - cur.sungAt) / 0.2, 1.8)
                val px = HanabiEase.lerp(b?.x ?: prev.x, a?.x ?: cur.x, k)
                val py = HanabiEase.lerp(b?.y ?: prev.y, a?.y ?: cur.y, k)
                val half = HanabiEase.lerp(b?.size ?: prev.size, a?.size ?: cur.size, k) * 0.62
                val snap = 1 + 0.35 * Math.exp(-(time - cur.sungAt) / 0.08)
                val alpha = (1 - x) * (a?.alpha ?: 1.0)
                CORNERS.forEachIndexed { index, corner ->
                    val sx = corner[0]
                    val sy = corner[1]
                    painter.corner(
                        px + sx * half * snap * (1 + x), py + sy * half * snap * (1 + x),
                        arm, arm, corner[2], thick, colors[index], alpha,
                    )
                }
            }
        }
    }

    var rw = kit.hw + pad
    var rh = kit.hh + pad * 0.7
    var cx = kit.cx
    var cy = kit.cy
    if (placement == OrnamentPlacement.SCREEN) {
        rw = kit.width * 0.42
        rh = kit.height * 0.38
        cx = 0.0
        cy = 0.0
    }
    var chosen: List<Int> = listOf(0, 1, 2, 3)
    var armA = min(rw * 0.35, kit.size * 0.9)
    var armB = armA
    if (placement == OrnamentPlacement.BEHIND || placement == OrnamentPlacement.AROUND ||
        placement == OrnamentPlacement.LINE_START || placement == OrnamentPlacement.LINE_END
    ) {
        // 「」：横臂短、竖臂长（竖排时反过来）。
        chosen = when (placement) {
            OrnamentPlacement.LINE_START -> listOf(0)
            OrnamentPlacement.LINE_END -> listOf(2)
            else -> listOf(0, 2)
        }
        armA = if (kit.vertical) rw * 1.2 else kit.size * 0.55
        armB = if (kit.vertical) kit.size * 0.55 else rh * 1.2
    }
    class Piece(val index: Int, val sx: Double, val sy: Double, val rot: Double, val a: Double, val b: Double, val color: Int, val delay: Double)

    val pieces = chosen.mapIndexed { k, index ->
        val corner = CORNERS[index]
        // 旋转过的角：臂长按旋转后的方向交换。
        val swap = k % 2 == 1 && chosen.size == 4
        Piece(
            index, corner[0], corner[1], corner[2],
            if (swap) armB else armA, if (swap) armA else armB,
            kit.color(k), k * 0.06,
        )
    }
    return { painter, time ->
        val beat = Math.exp(-(time - kit.lastSung(time)) / 0.12)
        pieces.forEachIndexed { k, piece ->
            val local = time - kit.start - piece.delay
            val x = kit.exit(time, k * 0.04)
            if (local < 0 || x >= 1) return@forEachIndexed
            var off = (1 - HanabiEase.easeOutBack(local / 0.45, 2.6)) * kit.size * 1.4
            off += kit.size * 0.06 * sin(TAU * time * 0.7) - kit.size * 0.15 * beat
            off += HanabiEase.easeInCubic(x) * kit.size * 2
            // 入场前 0.12 秒像信号不稳一样闪两下。
            val flick = if (local < 0.12) (if (floor(local * 40).toInt() % 2 == 0) 1.0 else 0.25) else 1.0
            painter.corner(
                cx + piece.sx * (rw + off), cy + piece.sy * (rh + off),
                piece.a, piece.b, piece.rot, thick, piece.color, flick * (1 - x),
            )
        }
    }
}

// ─── dash-circle：虚线圆 + 点线内圈，反向旋转 ───────────────────────────

internal fun dashCircleOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val oneShot = kit.spec.placement == OrnamentPlacement.GLYPHS
    val line = max(1.5, kit.size * 0.05)
    val units = kit.sites("single", 6).mapIndexed { si, site ->
        val r1 = if (oneShot) site.w * 1.35 else siteRadius(kit.spec.placement, site, kit.size * 0.6) * 1.05
        Triple(site, r1, si)
    }
    val p = HanabiKit.SitePos()
    return { painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for ((site, r1, si) in units) {
            kit.pos(site, anchors, p)
            val local = time - site.start
            // 贴字时只陪着这个字转一会儿（1.4 秒后淡出），不在整行上堆满圆。
            val fadeOut = if (oneShot) HanabiEase.clamp01((local - 1) / 0.4) else 0.0
            val visible = local >= 0 && x < 1 && fadeOut < 1
            if (!visible) continue
            val scale = HanabiEase.lerp(0.55, 1.0, HanabiEase.easeOutBack(local / 0.5, 2.0)) *
                (1 + 0.3 * HanabiEase.easeInCubic(x))
            val spinIn = (1 - HanabiEase.easeOutCubic(local / 0.9)) * PI * 1.2
            val alpha = HanabiEase.clamp01(local / 0.1) * (1 - x) * (1 - fadeOut) * p.alpha
            val rotation = 0.35 * time + spinIn + x * x * 3
            val dashes = if (r1 > kit.size * 2) 36 else 18
            for (k in 0 until dashes) {
                val a0 = k * TAU / dashes + rotation
                val a1 = a0 + (TAU / dashes) * 0.55
                HanabiDraw.arc(painter.batch, painter.matrix, p.x, p.y, r1 * scale, a0, a1, line * scale, kit.color(si), alpha)
            }
            // 内圈：点线，旋转按拍阶跃。
            val r2 = r1 * 0.84 * scale
            val innerRotation = -HanabiEase.beatSteps((time - site.start) / 0.5) * (PI / 18) - spinIn
            val dots = dashes * 2
            for (k in 0 until dots) {
                val a = k * TAU / dots + innerRotation
                painter.circle(p.x + cos(a) * r2, p.y + sin(a) * r2, line * 0.7 * scale, line * 0.7 * scale, kit.color(si + 1), alpha * 0.85)
            }
        }
    }
}

// ─── squares：同心方框，交错旋转 ───────────────────────────────────────

internal fun squaresOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val big = kit.spec.placement == OrnamentPlacement.BEHIND ||
        kit.spec.placement == OrnamentPlacement.AROUND || kit.spec.placement == OrnamentPlacement.SCREEN
    val oneShot = kit.spec.placement == OrnamentPlacement.GLYPHS
    val layers = min(4, max(2, kit.count(3.2, 2)))
    val line = max(1.5, kit.size * 0.05)
    val pad = kit.size * 0.35

    class Square(val dir: Int, val delay: Double, val offset: Double, val w: Double, val h: Double, val color: Int)

    val units = kit.sites("single", 5).mapIndexed { si, site ->
        val squares = (0 until layers).map { j ->
            // 大件跟着字组的长宽比，只小角度来回摆；小件是正方形，一拍转 45°。
            val w = if (big) site.w + pad * (j + 1) else site.w * (1.1 + 0.3 * j)
            val h = if (big) site.h + pad * (j + 1) else w
            Square(if (j % 2 == 0) 1 else -1, j * 0.07, j * 0.25, w, h, kit.color(si + j))
        }
        site to squares
    }
    val p = HanabiKit.SitePos()
    return { painter, time ->
        val anchors = kit.anchors(time)
        for ((site, squares) in units) {
            kit.pos(site, anchors, p)
            squares.forEachIndexed { j, s ->
                val local = time - site.start - s.delay
                // 贴字时唱完就转着收掉（一拍半），退场时整组收掉。
                val x = max(
                    kit.exit(time, (layers - 1 - j) * 0.05),
                    if (oneShot) HanabiEase.clamp01((local - 1.1) / 0.4) else 0.0,
                )
                if (local < 0 || x >= 1) return@forEachIndexed
                val beats = local / 1.0 + s.offset
                val rotation: Double
                if (big) {
                    val phase = if (floor(beats).toInt() % 2 == 0) 1.0 else -1.0
                    rotation = s.dir * 0.09 * HanabiEase.lerp(-phase, phase, HanabiEase.easeOutBack(HanabiEase.fract(beats) / 0.35, 2.0))
                } else {
                    rotation = s.dir * HanabiEase.beatSteps(beats) * (PI / 4)
                }
                val scale = HanabiEase.easeOutBack(local / 0.4, 2.2) * (1 - HanabiEase.easeInBack(x, 2.0))
                if (abs(scale) <= 0.001) return@forEachIndexed
                painter.rect(
                    p.x, p.y, s.w * scale, s.h * scale, rotation,
                    line * (if (j == 0) 1.5 else 1.0) * scale, s.color,
                    HanabiEase.clamp01(local / 0.06) * (1 - x) * p.alpha,
                )
            }
        }
    }
}

// ─── rays：字组背后的放射扇形（旭日） ───────────────────────────────────

internal fun raysOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val oneShot = kit.spec.placement == OrnamentPlacement.GLYPHS
    val faint = kit.spec.placement == OrnamentPlacement.BEHIND || kit.spec.placement == OrnamentPlacement.SCREEN
    val units = kit.sites("single", 3).mapIndexed { si, site ->
        val radius = when (kit.spec.placement) {
            OrnamentPlacement.SCREEN -> hypot(kit.width, kit.height) * 0.6
            OrnamentPlacement.BEHIND, OrnamentPlacement.AROUND -> hypot(site.w, site.h) * 1.7
            else -> site.w * 2.4
        }
        val wedges = if (oneShot) 8 else max(6, kit.count(12.0, 6))
        Triple(site, radius, si) to wedges
    }
    val p = HanabiKit.SitePos()
    val baseAlpha = if (faint) 0.26 else 0.45
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        val tick = Math.exp(-(time - kit.lastSung(time)) / 0.15)
        for ((unit, wedges) in units) {
            val (site, radius, si) = unit
            kit.pos(site, anchors, p)
            val local = time - site.start
            if (local < 0 || x >= 1 || (oneShot && local > 1.2)) continue
            var scale = HanabiEase.easeOutBack(local / 0.6, 1.6) *
                (1 + 0.03 * sin(TAU * time * 0.8) + 0.04 * tick) * (1 + 0.25 * x)
            var alpha = baseAlpha * HanabiEase.clamp01(local / 0.1) * (1 - x)
            if (oneShot) {
                val k = HanabiEase.clamp01((local - 0.5) / 0.7)
                alpha *= 1 - k
                scale *= 1 + 0.3 * k
            }
            if (alpha <= 0.004) continue
            val dir = if (si % 2 == 0) 1.0 else -1.0
            val rotation = dir * (time * 0.12 - 0.8 * (1 - HanabiEase.easeOutCubic(local / 0.8)) + x * x * 1.5)
            val c = cos(rotation)
            val s = sin(rotation)
            for (k in 0 until wedges) {
                val a0 = k * TAU / wedges
                val a1 = a0 + (TAU / wedges) * 0.5
                val xs = doubleArrayOf(
                    p.x,
                    p.x + (cos(a0) * radius * scale) * c - (sin(a0) * radius * scale) * s,
                    p.x + (cos(a1) * radius * scale) * c - (sin(a1) * radius * scale) * s,
                )
                val ys = doubleArrayOf(
                    p.y,
                    p.y + (cos(a0) * radius * scale) * s + (sin(a0) * radius * scale) * c,
                    p.y + (cos(a1) * radius * scale) * s + (sin(a1) * radius * scale) * c,
                )
                HanabiDraw.poly(painter.batch, painter.matrix, xs, ys, 3, kit.color(si), alpha * p.alpha)
            }
        }
    }
}

// ─── stamp：圆框印章里一个字，盖下去时回弹 ───────────────────────────────

private val STAMP_CHARS = listOf("花", "火", "夏", "夜", "空", "光")

internal fun stampOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val placement = kit.spec.placement
    val pad = kit.size * 0.6
    var radius = kit.size * 0.72
    val x0: Double
    val y0: Double
    var faint = false
    val corner = floor(kit.rng() * 4).toInt()
    val sx = if (corner == 0 || corner == 3) -1.0 else 1.0
    val sy = if (corner < 2) -1.0 else 1.0
    when (placement) {
        OrnamentPlacement.BEHIND -> {
            radius = min(kit.hw, kit.hh) * 1.1 + kit.size * 0.3
            x0 = kit.cx
            y0 = kit.cy
            faint = true
        }
        OrnamentPlacement.SCREEN -> {
            x0 = sx * kit.width * 0.36
            y0 = sy * kit.height * 0.32
            radius = min(kit.width, kit.height) * 0.08 * kit.spec.scale
        }
        OrnamentPlacement.LINE_START -> {
            x0 = if (kit.vertical) kit.cx else kit.cx - kit.hw - pad - radius
            y0 = if (kit.vertical) kit.cy - kit.hh - pad - radius else kit.cy
        }
        OrnamentPlacement.LINE_END, OrnamentPlacement.GLYPHS -> {
            x0 = if (kit.vertical) kit.cx else kit.cx + kit.hw + pad * 0.6 + radius
            y0 = if (kit.vertical) kit.cy + kit.hh + pad * 0.6 + radius else kit.cy + kit.hh * 0.4
        }
        else -> {
            x0 = kit.cx + sx * (kit.hw + radius * 0.6)
            y0 = kit.cy + sy * (kit.hh + radius * 0.5)
        }
    }
    val char = STAMP_CHARS[(floor(kit.rng() * STAMP_CHARS.size).toInt() % STAMP_CHARS.size + STAMP_CHARS.size) % STAMP_CHARS.size]
    val tilt = (kit.rng() - 0.5) * 0.3
    val slam = 0.18
    val color0 = kit.color(0)
    val color1 = kit.color(1)
    return body@{ painter, time ->
        val local = time - kit.start
        val x = kit.exit(time)
        if (local < 0 || x >= 1) return@body
        var scale: Double
        var rotation: Double
        if (local < slam) {
            // 从 2.4 倍加速砸下。
            val k = HanabiEase.easeInCubic(local / slam)
            scale = HanabiEase.lerp(2.4, 1.0, k)
            rotation = HanabiEase.lerp(-0.5, tilt, k)
        } else {
            val after = local - slam
            scale = 1 + 0.14 * Math.exp(-after * 9) * cos(after * 38)
            rotation = tilt + 0.02 * sin(time * 0.6)
        }
        scale *= 1 - HanabiEase.easeInBack(x, 2.4)
        if (scale <= 0.001) return@body
        val alpha = HanabiEase.clamp01(local / 0.06) * (if (faint) 0.3 else 1.0) *
            (if (x > 0.6) (if (floor(x * 20).toInt() % 2 == 0) 1.0 else 0.3) else 1.0)
        painter.circle(x0, y0, radius * scale, radius * 0.1 * scale, color0, alpha)
        painter.circle(x0, y0, radius * 0.8 * scale, radius * 0.035 * scale, color0, alpha)
        // 印章字走衬线（明朝体）：上游 `STAMP_FONT` + `anchor.set(0.5, 0.54)`。
        // 锚点在字高 54% 处，等于字心比落点高 4% 字高，这里把这 4% 补回去。
        val stampSize = max(8.0, radius * 1.02) * scale
        painter.glyphSerif(
            char,
            stampSize,
            x0,
            y0 - stampSize * 0.04,
            rotation,
            color0,
            alpha,
        )
        val impact = local - slam
        val k = HanabiEase.clamp01(impact / 0.45)
        if (impact >= 0 && k < 1) {
            val size = radius * 2 * (1 + 0.9 * HanabiEase.easeOutCubic(k))
            painter.circle(x0, y0, size / 2, max(1.0, radius * 0.06), color1, Math.pow(1 - k, 2.0) * (if (faint) 0.3 else 0.8))
        }
    }
}

// ─── halftone：网点渐变块（在色块后） ─────────────────────────────────

internal fun halftoneOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val placement = kit.spec.placement
    val perSite = when (placement) {
        OrnamentPlacement.GLYPHS -> 25
        OrnamentPlacement.CORNERS -> 36
        else -> kit.count(170.0, 40)
    }

    class DotSpec(val ox: Double, val oy: Double, val proj: Double)

    class Unit(val site: HanabiKit.Site, val dots: List<DotSpec>, val spacing: Double, val color: Int)

    val units = kit.sites("single", 6).mapIndexed { si, site ->
        var w = site.w
        var h = site.h
        if (placement == OrnamentPlacement.AROUND) {
            w = w * 1.2 + kit.size * 0.4
            h = h * 1.35 + kit.size * 0.6
        } else if (placement == OrnamentPlacement.BEHIND) {
            // 网点块比字组宽一圈、上下更高，斜着露出来。
            w = w * 1.15 + kit.size * 0.3
            h = h * 1.6 + kit.size * 0.4
        } else if (placement == OrnamentPlacement.GLYPHS) {
            w *= 1.4
            h *= 1.4
        }
        val spacing = max(kit.size * 0.18, sqrt((4 * w * h) / min(260, perSite)))
        val cols = max(2, Math.round((2 * w) / spacing).toInt())
        val rows = max(2, Math.round((2 * h) / spacing).toInt())
        // 渐变方向：沿对角线，按种子选四个方向之一。
        val dirA = floor(kit.rng() * 4).toInt() * PI / 2 + PI / 4
        val dx = cos(dirA)
        val dy = sin(dirA)
        val dots = ArrayList<DotSpec>()
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val ox = (c - (cols - 1) / 2.0) * spacing + (if (r % 2 == 0) 0.0 else spacing * 0.5)
                val oy = (r - (rows - 1) / 2.0) * spacing
                val proj = HanabiEase.clamp01(0.5 + (ox * dx + oy * dy) / (2 * hypot(w, h)) * 1.4)
                dots += DotSpec(ox, oy, proj)
            }
        }
        Unit(site, dots, spacing, kit.color(si))
    }
    val p = HanabiKit.SitePos()
    return { painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (u in units) {
            kit.pos(u.site, anchors, p)
            val local = time - u.site.start
            for (d in u.dots) {
                // 入场沿渐变方向扫进来，退场反向扫掉。
                val reveal = local - d.proj * 0.55
                val leave = x * 1.6 - (1 - d.proj) * 0.6
                val pop = HanabiEase.easeOutBack(reveal / 0.22, 2.5) * (1 - HanabiEase.clamp01(leave / 0.4))
                val wave = 0.22 * sin(TAU * (d.proj * 1.5 - time * 0.4))
                val value = HanabiEase.clamp01(1 - d.proj * 0.9 + wave)
                val size = u.spacing * 0.92 * value * pop
                if (size <= 0.4 || reveal <= 0) continue
                painter.quad(HanabiTextures.TEX_DOT, p.x + d.ox, p.y + d.oy, size, size, 0.0, u.color, 0.75 * p.alpha)
            }
        }
    }
}
