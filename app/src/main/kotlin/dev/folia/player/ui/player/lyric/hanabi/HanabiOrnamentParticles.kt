package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.HanabiEase.TAU
import dev.folia.domain.lyrics.hanabi.OrnamentPlacement
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// 上游 `mg/ornamentParticles.ts`：粒子类装饰件。位置都由 (种子, t) 的闭式式子给出。

private fun HanabiPainter.cross(cx: Double, cy: Double, size: Double, rotation: Double, color: Int, alpha: Double) {
    // 共享的 ＋ 号形状：10 × 2.8 的两根条，缩放由 size 给。
    val c = cos(rotation)
    val s = sin(rotation)
    HanabiDraw.quad(batch, matrix, textures[HanabiTextures.TEX_SQUARE], cx, cy, 10 * size, 2.8 * size, Math.atan2(s, c), color, alpha)
    HanabiDraw.quad(batch, matrix, textures[HanabiTextures.TEX_SQUARE], cx, cy, 2.8 * size, 10 * size, Math.atan2(s, c), color, alpha)
}

// ─── sparkle：四角星，贴着被唱到的字闪 ─────────────────────────────────

internal fun sparkleOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val onGlyph = kit.spec.placement == OrnamentPlacement.GLYPHS
    val sites = kit.sites("scatter", 1)

    class Item(
        val triggerAt: Double, val glyph: HanabiKit.GlyphInfo?, val site: HanabiKit.Site,
        val ox: Double, val oy: Double, val size: Double, val spin: Double,
        val colorMain: Int, val colorA: Int, val colorB: Int, val side: Double,
    )

    val items = kit.triggers(kit.count(14.0, 3)).mapIndexed { i, trigger ->
        val side = if (kit.rng() < 0.5) -1.0 else 1.0
        val site = sites[i % sites.size]
        val scatter = kit.scatter(site)
        Item(
            triggerAt = trigger.first,
            glyph = trigger.second,
            site = site,
            ox = if (onGlyph) side * 0.48 else scatter[0],
            oy = if (onGlyph) -0.45 - kit.rng() * 0.1 else scatter[1],
            size = kit.size * (0.55 + kit.rng() * 0.35),
            spin = (kit.rng() - 0.5) * 1.2,
            colorMain = kit.color(i),
            colorA = kit.color(i + 1),
            colorB = kit.color(i + 2),
            side = side,
        )
    }
    val p = HanabiKit.SitePos()
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        items.forEachIndexed { i, it ->
            val local = time - it.triggerAt
            val x = kit.exit(time, (i % 6) * 0.03)
            if (local < 0 || x >= 1) return@forEachIndexed
            var cx: Double
            var cy: Double
            var alpha = 1.0
            if (onGlyph && it.glyph != null) {
                val anchor = anchors.getOrNull(it.glyph.index)
                val size = anchor?.size ?: it.glyph.size
                cx = (anchor?.x ?: it.glyph.x) + it.ox * size
                cy = (anchor?.y ?: it.glyph.y) + it.oy * size
                alpha = anchor?.alpha ?: 1.0
            } else {
                kit.pos(it.site, anchors, p)
                cx = p.x + it.ox
                cy = p.y + it.oy
            }
            // 弹出 → 0.7 秒后缩成一颗小星，余下时间慢慢闪。
            val pop = HanabiEase.spring(local, 3.2, 8.0)
            val settle = HanabiEase.clamp01((local - 0.45) / 0.35)
            val idle = 0.32 + 0.1 * sin(time * 5 + i * 1.7)
            val scale = HanabiEase.lerp(1.25 * pop, idle, HanabiEase.easeOutCubic(settle)) * (1 - HanabiEase.easeInCubic(x))
            val s = it.size * max(0.0, scale)
            if (s > 0.5) {
                painter.quad(
                    HanabiTextures.TEX_STAR4, cx, cy, s, s,
                    -PI / 4 * (1 - HanabiEase.easeOutCubic(local / 0.3)) + it.spin * local + x * 3,
                    it.colorMain, alpha * (1 - x),
                )
            }
            fun sat(delay: Double, dx: Double, dy: Double, sizeK: Double, texture: Int, color: Int) {
                val l = local - delay
                val k = HanabiEase.clamp01(l / 0.5)
                if (l < 0 || k >= 1) return
                val ss = it.size * sizeK * sin(PI * k)
                painter.quad(texture, cx + dx * it.size, cy + dy * it.size, ss, ss, 0.0, color, alpha)
            }
            sat(0.08, it.side * 0.55, 0.35, 0.45, HanabiTextures.TEX_STAR4, it.colorA)
            sat(0.15, -it.side * 0.4, -0.5, 0.16, HanabiTextures.TEX_DOT, it.colorB)
        }
    }
}

// ─── cross：＋号散布，一拍转 90° ────────────────────────────────────────

internal fun crossOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val oneShot = kit.spec.placement == OrnamentPlacement.GLYPHS
    val sites = kit.sites("scatter", 8)
    val n = if (oneShot) sites.size * 2 else kit.count(12.0, 4)

    class Item(
        val site: HanabiKit.Site, val ox: Double, val oy: Double, val size: Double,
        val delay: Double, val offset: Double, val rise: Double, val color: Int,
    )

    val items = (0 until n).map { i ->
        val site = sites[i % sites.size]
        val scatter = if (oneShot) {
            doubleArrayOf((kit.rng() - 0.5) * site.w * 3, -site.h * (0.9 + kit.rng() * 0.6))
        } else {
            kit.scatter(site)
        }
        Item(
            site = site, ox = scatter[0], oy = scatter[1],
            size = kit.size * (0.18 + kit.rng() * 0.22) / 10,
            delay = if (oneShot) (if (i >= sites.size) 0.08 else 0.0) else i * 0.06,
            offset = kit.rng(),
            rise = kit.size * (0.1 + kit.rng() * 0.2),
            color = kit.color(i),
        )
    }
    val p = HanabiKit.SitePos()
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        items.forEachIndexed { i, it ->
            val local = time - it.site.start - it.delay
            val x = kit.exit(time, (i % 8) * 0.03)
            if (local < 0 || x >= 1 || (oneShot && local > 1.4)) return@forEachIndexed
            kit.pos(it.site, anchors, p)
            var scale = HanabiEase.easeOutBack(local / 0.3, 3.0) * (1 - HanabiEase.easeInCubic(x))
            var alpha = p.alpha * (1 - x)
            if (oneShot) {
                val k = HanabiEase.clamp01((local - 0.6) / 0.8)
                scale *= 1 - k
                alpha *= 1 - k
            }
            if (scale <= 0.01) return@forEachIndexed
            painter.cross(
                p.x + it.ox, p.y + it.oy - it.rise * sin(time * 0.8 + it.offset * TAU),
                max(0.001, it.size * scale),
                HanabiEase.beatSteps(local / 1.2 + it.offset) * (PI / 2) + x * 4,
                it.color, alpha,
            )
        }
    }
}

// ─── 彩纸 / 花瓣共用的循环下落 ───────────────────────────────────────────

private class Faller(
    val site: HanabiKit.Site,
    val x0: Double,
    val period: Double,
    val offset: Double,
    val sway: Double,
    val swayFreq: Double,
    val flip: Double,
    val spin: Double,
    val size: Double,
    val aspect: Double,
    val delay: Double,
    val vx: Double,
    val vy: Double,
    val texture: Int,
    val color: Int,
)

private fun fallerLayout(kit: HanabiKit, site: HanabiKit.Site): DoubleArray =
    doubleArrayOf(-site.h - kit.size * 2, site.h + kit.size * 1.5)

// ─── confetti：彩纸片炸开后翻飞下落，之后循环飘落 ───────────────────────

internal fun confettiOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val sites = kit.sites("scatter", 6)
    val n = kit.count(26.0, 8)
    val pieces = (0 until n).map { i ->
        val site = sites[i % sites.size]
        val angle = -PI / 2 + (kit.rng() - 0.5) * 2.4
        val speed = kit.size * (3 + kit.rng() * 4)
        Faller(
            site = site,
            x0 = (kit.rng() * 2 - 1) * (site.w + kit.size),
            period = 3 + kit.rng() * 2.5,
            offset = kit.rng(),
            sway = kit.size * (0.2 + kit.rng() * 0.35),
            swayFreq = 0.4 + kit.rng() * 0.5,
            flip = 3 + kit.rng() * 6,
            spin = (kit.rng() - 0.5) * 6,
            size = kit.size * (0.2 + kit.rng() * 0.14),
            aspect = if (i % 3 == 2) 1.0 else 0.5 + kit.rng() * 0.3,
            delay = (i % 5) * 0.02,
            vx = cos(angle) * speed,
            vy = sin(angle) * speed,
            texture = if (i % 3 == 2) HanabiTextures.TEX_TRIANGLE else HanabiTextures.TEX_SQUARE,
            color = kit.color(i),
        )
    }
    val p = HanabiKit.SitePos()
    val burstLife = 2.2
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (it in pieces) {
            val local = time - it.site.start - it.delay
            if (local < 0 || x >= 1) continue
            kit.pos(it.site, anchors, p)
            val layout = fallerLayout(kit, it.site)
            val top = layout[0]
            val bottom = layout[1]
            var ox: Double
            var oy: Double
            var alpha = 1.0
            if (local < burstLife) {
                // 第一程：从落点中心炸开，阻尼 + 重力的闭式解，渐隐交给循环。
                val drag = 2.6
                val fall = kit.size * 1.6
                val e = exp(-drag * local)
                val f = (1 - e) / drag
                ox = it.vx * f + sin(local * it.swayFreq * TAU) * it.sway * (1 - e)
                oy = it.vy * f + fall * (local - f)
                alpha = 1 - HanabiEase.clamp01((local - burstLife + 0.4) / 0.4)
            } else {
                val cycle = HanabiEase.fract((local - burstLife) / it.period + it.offset)
                ox = it.x0 + sin(local * it.swayFreq * TAU) * it.sway
                oy = HanabiEase.lerp(top, bottom, cycle)
                alpha = HanabiEase.clamp01(cycle / 0.1) * HanabiEase.clamp01((1 - cycle) / 0.15)
            }
            oy += kit.size * 3 * x * x
            val flip = cos(local * it.flip)
            if (alpha <= 0.01) continue
            painter.quad(
                it.texture, p.x + ox, p.y + oy,
                it.size * max(0.08, abs(flip)), it.size * it.aspect,
                local * it.spin, it.color,
                alpha * (1 - x) * p.alpha * (0.75 + 0.25 * abs(flip)),
            )
        }
    }
}

// ─── petals：樱花瓣斜着飘 ──────────────────────────────────────────────

internal fun petalsOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val sites = kit.sites("scatter", 4)
    val n = kit.count(16.0, 5)
    val petals = (0 until n).map { i ->
        val site = sites[i % sites.size]
        Faller(
            site = site,
            x0 = (kit.rng() * 2 - 1) * (site.w + kit.size * 1.5),
            period = 4.5 + kit.rng() * 3,
            offset = kit.rng(),
            sway = kit.size * (0.3 + kit.rng() * 0.4),
            swayFreq = 0.25 + kit.rng() * 0.3,
            flip = 1.5 + kit.rng() * 2.5,
            spin = (kit.rng() - 0.5) * 2,
            size = kit.size * (0.22 + kit.rng() * 0.16),
            aspect = 1.35,
            delay = i * 0.05,
            vx = 0.0,
            vy = 0.0,
            texture = HanabiTextures.TEX_PETAL,
            color = kit.color(i),
        )
    }
    val p = HanabiKit.SitePos()
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (it in petals) {
            val local = time - it.site.start - it.delay
            if (local < 0 || x >= 1) continue
            kit.pos(it.site, anchors, p)
            val layout = fallerLayout(kit, it.site)
            val top = layout[0]
            val bottom = layout[1]
            val cycle = HanabiEase.fract(local / it.period + it.offset)
            val span = it.site.w + kit.size * 2
            // 风从左往右：横向随下落漂移，在落点宽度里循环；退场时被一阵风吹走。
            val drift = HanabiEase.wrap(it.x0 + span + cycle * kit.size * 2.5 + span, span * 2) - span
            val ox = drift + sin(local * it.swayFreq * TAU) * it.sway + kit.size * 6 * x * x
            val oy = HanabiEase.lerp(top, bottom, cycle)
            val flip = cos(local * it.flip)
            val alpha = HanabiEase.clamp01(cycle / 0.1) * HanabiEase.clamp01((1 - cycle) / 0.15) * HanabiEase.clamp01(local / 0.3)
            val pop = HanabiEase.easeOutBack(local / 0.35, 2.0)
            if (alpha <= 0.01) continue
            painter.quad(
                HanabiTextures.TEX_PETAL, p.x + ox, p.y + oy,
                it.size * max(0.1, abs(flip)) * pop, it.size * it.aspect * pop,
                0.6 + sin(local * 0.9 + it.offset * TAU) * 0.7 + local * it.spin * 0.2,
                it.color, alpha * (1 - x) * p.alpha * 0.9,
            )
        }
    }
}

// ─── shards：三角碎片从字组边缘向外飞，悬停漂移 ──────────────────────────

internal fun shardsOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val oneShot = kit.spec.placement == OrnamentPlacement.GLYPHS
    val big = kit.spec.placement == OrnamentPlacement.BEHIND ||
        kit.spec.placement == OrnamentPlacement.AROUND || kit.spec.placement == OrnamentPlacement.SCREEN
    val sites = kit.sites("single", 8)
    val per = if (oneShot) 4 else max(3, Math.round(kit.count(18.0, 5).toDouble() / sites.size).toInt())

    class Shard(
        val site: HanabiKit.Site, val cos: Double, val sin: Double, val edge: Double,
        val reach: Double, val size: Double, val rot: Double, val spin: Double, val stretch: Double, val color: Int,
    )

    val shards = sites.flatMapIndexed { si, site ->
        (0 until per).map { i ->
            val angle = TAU * (i + kit.rng() * 0.8) / per + si
            val c = cos(angle)
            val s = sin(angle)
            val edge = if (big) {
                1 / sqrt(Math.pow(c / (site.w + kit.size * 0.2), 2.0) + Math.pow(s / (site.h + kit.size * 0.2), 2.0))
            } else {
                site.w * 0.8
            }
            Shard(
                site, c, s, edge,
                reach = kit.size * (if (oneShot) 0.6 + kit.rng() * 0.6 else 0.8 + kit.rng() * 1.6),
                size = kit.size * (if (oneShot) 0.14 + kit.rng() * 0.1 else 0.18 + kit.rng() * 0.22),
                rot = kit.rng() * TAU,
                spin = (kit.rng() - 0.5) * 10,
                stretch = 1.3 + kit.rng() * 0.8,
                color = kit.color(si + i),
            )
        }
    }
    val p = HanabiKit.SitePos()
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (s in shards) {
            val local = time - s.site.start
            if (local < 0 || x >= 1 || (oneShot && local > 1.1)) continue
            kit.pos(s.site, anchors, p)
            // 迅速冲出去（阻尼），之后以很小的速度继续向外漂。
            val out = s.reach * (1 - exp(-5 * local)) + kit.size * 0.08 * local + kit.size * 4 * HanabiEase.easeInCubic(x)
            val r = s.edge + out
            var scale = HanabiEase.easeOutBack(local / 0.2, 2.0) * HanabiEase.lerp(1.0, 0.7, HanabiEase.clamp01(local / 3)) * (1 - x)
            var alpha = p.alpha * (1 - x)
            if (oneShot) {
                val k = HanabiEase.clamp01((local - 0.4) / 0.7)
                scale *= 1 - k
                alpha *= 1 - k
            }
            if (scale <= 0.01) continue
            painter.quad(
                HanabiTextures.TEX_TRIANGLE, p.x + s.cos * r, p.y + s.sin * r,
                s.size * scale, s.size * scale * s.stretch,
                s.rot + s.spin * (1 - exp(-2 * local)) + 0.2 * local,
                s.color, alpha,
            )
        }
    }
}

// ─── streaks：纵向速度线（强调上升） ───────────────────────────────────

internal fun streaksOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val sites = kit.sites("scatter", 6)
    val n = kit.count(if (kit.spec.placement == OrnamentPlacement.SCREEN) 30.0 else 20.0, 6)

    class Line(val site: HanabiKit.Site, val ox: Double, val y0: Double, val length: Double, val thick: Double, val speed: Double, val delay: Double, val salt: Double, val color: Int)

    val lines = (0 until n).map { i ->
        val site = sites[i % sites.size]
        val scatter = kit.scatter(site)
        Line(
            site, scatter[0], kit.rng(),
            length = kit.size * (1.4 + kit.rng() * 2.6),
            thick = max(1.0, kit.size * (0.025 + kit.rng() * 0.05)),
            speed = kit.size * (5 + kit.rng() * 7),
            delay = kit.rng() * 0.3,
            salt = (i * 13 + 1).toDouble(),
            color = kit.color(i),
        )
    }
    val p = HanabiKit.SitePos()
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        for (l in lines) {
            val local = time - l.site.start - l.delay
            if (local < 0 || x >= 1) continue
            kit.pos(l.site, anchors, p)
            val top = -l.site.h - kit.size * 2 - l.length
            val span = l.site.h * 2 + kit.size * 4 + l.length * 2
            // 入场时加速，退场时再猛冲一下。
            val travel = l.speed * (local + 2 * x * x)
            val y = top + HanabiEase.wrap(l.y0 * span + travel, span)
            val cycle = (y - top) / span
            val window = HanabiEase.clamp01(cycle / 0.15) * HanabiEase.clamp01((1 - cycle) / 0.15)
            val flicker = if (HanabiEase.hash01(floor(time * 15), l.salt) < 0.2) 0.3 else 1.0
            if (window <= 0.01) continue
            // 纹理上亮下暗；线往下掠过（世界在上升），亮头朝下。
            painter.quad(
                HanabiTextures.TEX_STREAK, p.x + l.ox, p.y + y,
                l.thick, l.length * (1 + x), PI, l.color,
                window * flicker * HanabiEase.clamp01(local / 0.25) * (1 - x) * p.alpha * 0.85,
            )
        }
    }
}

// ─── chevrons：^^^ 箭头沿上升方向一拍一格地流动 ───────────────────────────

internal fun chevronsOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val placement = kit.spec.placement
    val sites = kit.sites("single", 6)

    class Column(val site: HanabiKit.Site, val dx: Double, val scale: Double, val alpha: Double)

    val columns: List<Column> = when (placement) {
        OrnamentPlacement.AROUND -> {
            val site = sites[0]
            listOf(
                Column(site, -(site.w + kit.size * 0.8), 1.0, 1.0),
                Column(site, site.w + kit.size * 0.8, 1.0, 1.0),
            )
        }
        OrnamentPlacement.SCREEN -> {
            val site = sites[0]
            listOf(-0.4, -0.2, 0.2, 0.4).map { k -> Column(site, k * kit.width, 1.2, 0.7) }
        }
        OrnamentPlacement.BEHIND -> listOf(Column(sites[0], 0.0, 2.2, 0.35))
        else -> sites.map { Column(it, 0.0, if (placement == OrnamentPlacement.GLYPHS) 0.6 else 1.0, 1.0) }
    }
    val perColumn = max(2, min(6, kit.count(4.0, 2)))
    val oneShot = placement == OrnamentPlacement.GLYPHS
    val spacing = kit.size * 0.42
    val colors = ArrayList<Int>()
    for (ci in columns.indices) for (j in 0 until perColumn) colors += kit.color(ci + j)
    val p = HanabiKit.SitePos()
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        var index = 0
        for ((ci, col) in columns.withIndex()) {
            kit.pos(col.site, anchors, p)
            for (j in 0 until perColumn) {
                val color = colors[index]
                index += 1
                val local = time - col.site.start - j * 0.05
                if (local < 0 || x >= 1 || (oneShot && local > 1.6)) continue
                val s = spacing * col.scale
                val total = perColumn * s
                // 一拍一格往上走，每格落定时有过冲。
                val travel = HanabiEase.beatSteps(local * 3.2, 0.4) * s * 0.5 + x * x * s * 6
                val y = HanabiEase.wrap(j * s - travel, total)
                val k = y / total
                val fade = sin(PI * HanabiEase.clamp01(k))
                val pop = HanabiEase.easeOutBack(local / 0.3, 2.4)
                val baseY = if (oneShot) p.y - p.size * 0.8 - total * 0.5 else p.y - total / 2
                var alpha = fade * col.alpha * (1 - x) * p.alpha
                if (oneShot) alpha *= 1 - HanabiEase.clamp01((local - 1) / 0.6)
                if (alpha <= 0.004) continue
                val unit = kit.size * 0.06 * col.scale * pop
                // ^ 形：两根斜线（-5,3)-(0,-2)-(5,3)，按 unit 缩放。
                val xs = doubleArrayOf(p.x + col.dx - 5 * unit, p.x + col.dx, p.x + col.dx + 5 * unit)
                val ys = doubleArrayOf(baseY + y + 3 * unit, baseY + y - 2 * unit, baseY + y + 3 * unit)
                HanabiDraw.polyline(painter.batch, painter.matrix, xs, ys, 3, false, max(1.0, 2.4 * unit), color, alpha)
            }
        }
    }
}

// ─── glints：字被唱到时，一粒光点沿字的轮廓跑一圈 ─────────────────────────

/** 方框周长参数化：u ∈ [0, 1) → 边上的点（从左上角顺时针）。 */
internal fun aroundBox(u: Double, halfW: Double, halfH: Double): DoubleArray {
    val perimeter = 4 * (halfW + halfH)
    var d = HanabiEase.fract(u) * perimeter
    if (d < 2 * halfW) return doubleArrayOf(-halfW + d, -halfH)
    d -= 2 * halfW
    if (d < 2 * halfH) return doubleArrayOf(halfW, -halfH + d)
    d -= 2 * halfH
    if (d < 2 * halfW) return doubleArrayOf(halfW - d, halfH)
    d -= 2 * halfW
    return doubleArrayOf(-halfW, halfH - d)
}

internal fun glintsOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val onGlyph = kit.spec.placement == OrnamentPlacement.GLYPHS || kit.glyphsInfo.isEmpty()
    val run = 0.55
    if (onGlyph) {
        class Item(val triggerAt: Double, val glyph: HanabiKit.GlyphInfo?, val corner: Double, val color: Int)
        val items = kit.triggers(kit.count(16.0, 4)).mapIndexed { i, trigger ->
            Item(trigger.first, trigger.second, floor(kit.rng() * 4) / 4.0, kit.color(i))
        }
        val site = kit.sites("single", 1)[0]
        val p = HanabiKit.SitePos()
        return body@{ painter, time ->
            val anchors = kit.anchors(time)
            val x = kit.exit(time)
            for (it in items) {
                val local = time - it.triggerAt
                if (local < 0 || x >= 1) continue
                val gx: Double
                val gy: Double
                val size: Double
                val alpha: Double
                if (it.glyph != null) {
                    val anchor = anchors.getOrNull(it.glyph.index)
                    gx = anchor?.x ?: it.glyph.x
                    gy = anchor?.y ?: it.glyph.y
                    size = anchor?.size ?: it.glyph.size
                    alpha = anchor?.alpha ?: 1.0
                } else {
                    kit.pos(site, anchors, p)
                    gx = p.x
                    gy = p.y
                    size = kit.size
                    alpha = 1.0
                }
                val half = size * 0.56
                val k = HanabiEase.clamp01(local / run)
                val running = k < 1
                val u = HanabiEase.easeOutCubic(k)
                if (running) {
                    val head = aroundBox(u, half, half)
                    val tail = aroundBox(max(0.0, u - 0.08), half, half)
                    val hs = kit.size * 0.35
                    painter.quad(HanabiTextures.TEX_GLOW, gx + head[0], gy + head[1], hs, hs, 0.0, it.color, alpha)
                    painter.quad(HanabiTextures.TEX_DOT, gx + tail[0], gy + tail[1], hs * 0.25, hs * 0.25, 0.0, it.color, alpha * 0.7)
                }
                // 跑完一圈：在某个角上留下一颗闪着的小星。
                val corner = aroundBox(it.corner, half, half)
                val after = local - run
                val twinkle = if (after < 0) 0.0 else HanabiEase.spring(after, 2.5, 6.0) * (0.55 + 0.45 * sin(time * 7 + it.corner * 20))
                val ss = kit.size * 0.4 * twinkle * (1 - HanabiEase.easeInCubic(x))
                if (ss > 0.5) {
                    painter.quad(HanabiTextures.TEX_STAR4, gx + corner[0], gy + corner[1], ss, ss, 0.0, it.color, alpha * (1 - x))
                }
            }
        }
    }
    // 不贴字：一粒光点绕着落点的方框循环跑，每个字被唱到时加速、变亮。
    val sites = kit.sites("single", 1)
    class Runner(val site: HanabiKit.Site, val phase: Double, val color: Int)
    val runners = sites.flatMapIndexed { si, site -> listOf(0.0, 0.5).map { phase -> Runner(site, phase, kit.color(si)) } }
    val p = HanabiKit.SitePos()
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        val boost = Math.exp(-(time - kit.lastSung(time)) / 0.2)
        for (r in runners) {
            val local = time - r.site.start
            if (local < 0 || x >= 1) continue
            kit.pos(r.site, anchors, p)
            val halfW = r.site.w + kit.size * 0.15
            val halfH = r.site.h + kit.size * 0.15
            val u = r.phase + local / 2.8 + 0.1 * HanabiEase.beatSteps(local * 1.2, 0.3) / 1.2
            val alpha = HanabiEase.clamp01(local / 0.2) * (1 - x) * p.alpha
            val head = aroundBox(u, halfW, halfH)
            val hs = kit.size * (0.3 + 0.25 * boost)
            painter.quad(HanabiTextures.TEX_GLOW, p.x + head[0], p.y + head[1], hs, hs, 0.0, r.color, alpha)
            for (k in 0 until 3) {
                val tail = aroundBox(u - 0.012 * (k + 1), halfW, halfH)
                val ts = hs * 0.3 * (1 - k * 0.25)
                painter.quad(HanabiTextures.TEX_DOT, p.x + tail[0], p.y + tail[1], ts, ts, 0.0, r.color, alpha * (0.7 - k * 0.2))
            }
        }
    }
}
