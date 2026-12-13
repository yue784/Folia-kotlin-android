package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.OrnamentPlacement
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// 上游 `mg/ornamentLines.ts`：线类装饰件。锯齿与波线逐帧取点重画；下划线与点线按 sprite 画。

/** 四角斜向的归一化分量（kotlin.math 没有这个常量）。 */
private const val SQRT2 = 1.4142135623730951

private class Track(
    val x: Double,
    val y: Double,
    val dx: Double,
    val dy: Double,
    val length: Double,
    val glyph: Int,
    val start: Double,
)

/** 按 placement 给出线的走向。 */
private fun tracksFor(kit: HanabiKit, reach: Double, across: Boolean): List<Track> {
    val pad = kit.size * 0.35
    fun along(sign: Double): Track = if (kit.vertical) {
        Track(kit.cx, kit.cy + sign * (kit.hh + pad), 0.0, sign, reach, -1, kit.start)
    } else {
        Track(kit.cx + sign * (kit.hw + pad), kit.cy, sign, 0.0, reach, -1, kit.start)
    }
    return when (kit.spec.placement) {
        OrnamentPlacement.LINE_START -> listOf(along(-1.0))
        OrnamentPlacement.LINE_END -> listOf(along(1.0))
        OrnamentPlacement.CORNERS -> listOf(
            doubleArrayOf(-1.0, -1.0), doubleArrayOf(1.0, -1.0),
            doubleArrayOf(1.0, 1.0), doubleArrayOf(-1.0, 1.0),
        ).mapIndexed { k, corner ->
            val sx = corner[0]
            val sy = corner[1]
            Track(
                kit.cx + sx * (kit.hw + pad * 0.5), kit.cy + sy * (kit.hh + pad * 0.5),
                sx * SQRT2 / 2, sy * SQRT2 / 2, reach * 0.6, -1, kit.start + k * 0.06,
            )
        }
        OrnamentPlacement.SCREEN -> {
            val w = kit.width * 0.55
            val h = kit.height * 0.55
            if (kit.vertical) {
                listOf(
                    Track(kit.cx - kit.hw - pad * 2, -h, 0.0, 1.0, h * 2, -1, kit.start),
                    Track(kit.cx + kit.hw + pad * 2, h, 0.0, -1.0, h * 2, -1, kit.start + 0.1),
                )
            } else {
                listOf(
                    Track(-w, kit.cy - kit.hh - pad * 2, 1.0, 0.0, w * 2, -1, kit.start),
                    Track(w, kit.cy + kit.hh + pad * 2, -1.0, 0.0, w * 2, -1, kit.start + 0.1),
                )
            }
        }
        else -> {
            if (across) {
                // 横穿：沿字组下缘（竖排时右缘）从一端贯到另一端。
                if (kit.vertical) {
                    listOf(Track(kit.cx + kit.hw + pad, kit.cy - kit.hh - reach * 0.5, 0.0, 1.0, kit.hh * 2 + reach, -1, kit.start))
                } else {
                    listOf(Track(kit.cx - kit.hw - reach * 0.5, kit.cy + kit.hh + pad, 1.0, 0.0, kit.hw * 2 + reach, -1, kit.start))
                }
            } else {
                listOf(along(-1.0), along(1.0))
            }
        }
    }
}

/** 画出 track 上 [from, to]（0..1）这一段，offset(s) 给出沿法线的偏移。 */
private fun strokeTrack(
    painter: HanabiPainter,
    track: Track,
    from: Double,
    to: Double,
    steps: Int,
    offset: (Double) -> Double,
    width: Double,
    color: Int,
    alpha: Double,
    ox: Double = 0.0,
    oy: Double = 0.0,
) {
    if (to - from <= 1e-4 || alpha <= 0.004) return
    val nx = -track.dy
    val ny = track.dx
    val xs = DoubleArray(steps + 1)
    val ys = DoubleArray(steps + 1)
    for (i in 0..steps) {
        val s = HanabiEase.lerp(from, to, i.toDouble() / steps)
        val d = s * track.length
        val o = offset(s)
        xs[i] = track.x + ox + track.dx * d + nx * o
        ys[i] = track.y + oy + track.dy * d + ny * o
    }
    HanabiDraw.polyline(painter.batch, painter.matrix, xs, ys, steps + 1, false, width, color, alpha)
}

// ─── zigzag：锯齿线从字组两侧抽出 ─────────────────────────────────────

internal fun zigzagOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val reach = kit.size * (2.6 + kit.rng() * 1.4)
    val tracks = tracksFor(kit, reach, false)
    val color0 = kit.color(0)
    val color1 = kit.color(1)
    val amp = kit.size * 0.18
    val width = max(1.5, kit.size * 0.06)
    return body@{ painter, time ->
        val x = kit.exit(time)
        // 锯齿一拍翻一次相位（阶梯），幅度随拍子跳。
        val flip = if (floor(time * 6).toInt() % 2 == 0) 0.0 else 0.5
        val pump = if (floor(time * 3).toInt() % 3 == 0) 1.3 else 1.0
        for (track in tracks) {
            val local = time - track.start
            if (local < 0 || x >= 1) continue
            val teeth = max(3, Math.round(track.length / (kit.size * 0.34)).toInt())
            val to = HanabiEase.easeOutCubic(local / 0.5)
            val from = HanabiEase.easeInCubic(x)
            val steps = teeth * 2
            // 折线：只在齿尖取点，所以 steps = 齿数 × 2，偏移交替 ±amp。
            fun zig(s: Double): Double {
                val k = Math.round((s * teeth + flip) * 2).toInt()
                return (if (k % 2 == 0) 1.0 else -1.0) * amp * pump * min(1.0, s * 6)
            }
            strokeTrack(painter, track, from, to, steps, ::zig, width, color0, 1 - x)
            strokeTrack(
                painter, track, from, to * 0.8, steps, { s -> zig(s) * 0.6 },
                width * 0.5, color1, 0.6 * (1 - x),
                -track.dy * amp * 1.8, track.dx * amp * 1.8,
            )
        }
    }
}

// ─── wave：正弦波线横穿 ────────────────────────────────────────────────

internal fun waveOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val reach = kit.size * 4
    val tracks = tracksFor(kit, reach, true)
    val layers = min(3, max(2, kit.count(2.4, 2)))

    class Wave(val phase: Double, val amp: Double, val speed: Double, val width: Double, val color: Int)

    val waves = (0 until layers).map { j ->
        Wave(j * 1.9, kit.size * (0.22 - j * 0.05), 0.6 + j * 0.25, max(1.2, kit.size * (0.06 - j * 0.015)), kit.color(j))
    }
    val wavelength = kit.size * 1.6
    return body@{ painter, time ->
        val x = kit.exit(time)
        val bump = 1 + 0.6 * Math.exp(-(time - kit.lastSung(time)) / 0.25)
        waves.forEachIndexed { j, w ->
            for (track in tracks) {
                val local = time - track.start - j * 0.08
                if (local < 0 || x >= 1) continue
                val to = HanabiEase.easeOutCubic(local / 0.7)
                val from = HanabiEase.easeInCubic(x)
                val steps = min(140, max(16, Math.round(track.length / (kit.size * 0.12)).toInt()))
                val cycles = track.length / wavelength
                strokeTrack(
                    painter, track, from, to, steps,
                    { s -> sin((s * cycles - time * w.speed) * HanabiEase.TAU + w.phase) * w.amp * bump * sin(PI * s) },
                    w.width, w.color, (1 - x) * (if (j == 0) 1.0 else 0.65),
                )
            }
        }
    }
}

// ─── underline：被唱到的字下方的粗下划线，唱完收起 ───────────────────────

internal fun underlineOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val placement = kit.spec.placement
    fun thick(size: Double) = max(2.0, size * 0.09 * kit.spec.scale)
    val vertical = kit.vertical

    /** 一根条：left..right 是沿文字方向的两端（0..1 的比例），画在 (x, y) 起、长 length 的线上。 */
    fun bar(
        painter: HanabiPainter, x: Double, y: Double, length: Double, from: Double, to: Double,
        height: Double, alpha: Double, color: Int,
    ) {
        if (to - from <= 0.002 || alpha <= 0.01) return
        val mid = (from + to) / 2 * length
        val len = (to - from) * length
        if (vertical) {
            painter.quad(HanabiTextures.TEX_SQUARE, x, y + mid, height, len, 0.0, color, alpha)
        } else {
            painter.quad(HanabiTextures.TEX_SQUARE, x + mid, y, len, height, 0.0, color, alpha)
        }
    }

    if (placement == OrnamentPlacement.GLYPHS || placement == OrnamentPlacement.CORNERS || kit.glyphsInfo.isEmpty()) {
        class Item(val glyph: HanabiKit.GlyphInfo, val colorMain: Int, val colorEcho: Int)
        val items = kit.glyphsInfo.mapIndexed { i, glyph -> Item(glyph, kit.color(i), kit.color(i + 1)) }
        return body@{ painter, time ->
            val anchors = kit.anchors(time)
            val x = kit.exit(time)
            for (it in items) {
                val anchor = anchors.getOrNull(it.glyph.index)
                val size = anchor?.size ?: it.glyph.size
                val gx = anchor?.x ?: it.glyph.x
                val gy = anchor?.y ?: it.glyph.y
                val alpha = (anchor?.alpha ?: 1.0) * (1 - x)
                val local = time - it.glyph.sungAt
                // 唱到时从头拉出，唱完 0.1 秒后从头收起。
                val retract = HanabiEase.easeInCubic((time - it.glyph.sungEnd - 0.1) / 0.25)
                val grow = HanabiEase.easeOutExpo(local / 0.18)
                val length = size * 1.04
                val ox = if (vertical) gx + size * 0.6 else gx - length / 2
                val oy = if (vertical) gy - length / 2 else gy + size * 0.6
                bar(painter, ox, oy, length, retract, if (local < 0) 0.0 else grow, thick(size), alpha, it.colorMain)
                val growEcho = HanabiEase.easeOutExpo((local - 0.06) / 0.2)
                val retractEcho = HanabiEase.easeInCubic((time - it.glyph.sungEnd - 0.16) / 0.25)
                bar(
                    painter, ox + (if (vertical) thick(size) * 1.6 else 0.0),
                    oy + (if (vertical) 0.0 else thick(size) * 1.6),
                    length, retractEcho, if (local < 0.06) 0.0 else growEcho,
                    thick(size) * 0.35, alpha * 0.9, it.colorEcho,
                )
            }
        }
    }

    // 整行一根：长度跟着「唱到第几个字」走，最后一个字唱完后收起。
    val order = kit.glyphsInfo.sortedBy { it.sungAt }
    val first = order.first()
    val last = order.last()
    val pad = kit.size * 0.3
    val lineStart = placement == OrnamentPlacement.LINE_START
    val lineEnd = placement == OrnamentPlacement.LINE_END
    val length = if (vertical) kit.hh * 2 else kit.hw * 2
    val short = kit.size * 1.2
    val colorMain = kit.color(0)
    val colorEcho = kit.color(1)
    return body@{ painter, time ->
        val x = kit.exit(time)
        var progress = 0.0
        for (glyph in order) {
            if (time >= glyph.sungAt) progress += HanabiEase.clamp01((time - glyph.sungAt) / max(0.08, glyph.sungEnd - glyph.sungAt))
        }
        val k = HanabiEase.easeOutCubic(progress / order.size)
        val retract = HanabiEase.easeInCubic((time - last.sungEnd - 0.15) / 0.35)
        val pulse = 1 + 0.5 * Math.exp(-(time - kit.lastSung(time)) / 0.15)
        val height = thick(kit.size / kit.spec.scale) * (if (lineStart || lineEnd) pulse else 1.2)
        val alpha = (1 - x) * (if (time >= first.sungAt) 1.0 else 0.0)
        if (lineStart || lineEnd) {
            // 行首 / 行尾的短横：唱到时一下下地「跳」。
            val bx = if (vertical) kit.cx - short / 2 else if (lineStart) kit.cx - kit.hw - pad - short else kit.cx + kit.hw + pad
            val by = if (vertical) (if (lineStart) kit.cy - kit.hh - pad - short else kit.cy + kit.hh + pad) else kit.cy - short / 2
            val grow = HanabiEase.easeOutBack((time - first.sungAt) / 0.3, 2.0)
            bar(
                painter, if (vertical) kit.cx else bx, if (vertical) by else kit.cy,
                short, retract, grow, height, alpha, colorMain,
            )
            return@body
        }
        val bx = if (vertical) kit.cx + kit.hw + pad else kit.cx - kit.hw
        val by = if (vertical) kit.cy - kit.hh else kit.cy + kit.hh + pad
        bar(painter, bx, by, length, retract, k, height, alpha, colorMain)
        bar(
            painter, bx + (if (vertical) height * 1.6 else 0.0), by + (if (vertical) 0.0 else height * 1.6),
            length, retract, max(0.0, k - 0.04), height * 0.35, alpha * 0.9, colorEcho,
        )
    }
}

// ─── dots-line：沿文字方向的点线，逐点亮起 ───────────────────────────────

internal fun dotsLineOrnament(kit: HanabiKit): (HanabiPainter, Double) -> Unit {
    val placement = kit.spec.placement
    val vertical = kit.vertical
    val spacing = kit.size * 0.3

    class LineDot(val x: Double, val y: Double, val glyph: HanabiKit.GlyphInfo?, val order: Double, val litAt: Double, val size: Double, val color: Int)

    val dots = ArrayList<LineDot>()
    fun litOf(along: Double): Double {
        // 字的位置投到这条线上：最近的那个字被唱到时，这颗点跟着亮。
        var best = Double.POSITIVE_INFINITY
        var at = kit.start + 0.6
        for (glyph in kit.glyphsInfo) {
            val d = kotlin.math.abs((if (vertical) glyph.y else glyph.x) - along)
            if (d < best) {
                best = d
                at = glyph.sungAt
            }
        }
        return at
    }
    fun push(x: Double, y: Double, order: Double, litAt: Double, size: Double, glyph: HanabiKit.GlyphInfo? = null) {
        dots += LineDot(x, y, glyph, order, litAt, size, kit.color(dots.size))
    }
    val pad = kit.size * 0.45
    fun lineAlong(fromX: Double, fromY: Double, dx: Double, dy: Double, length: Double, fade: Boolean) {
        val n = max(3, min(kit.count(48.0, 8), Math.round(length / spacing).toInt()))
        for (i in 0 until n) {
            val s = if (n == 1) 0.0 else i.toDouble() / (n - 1)
            val x = fromX + dx * s * length
            val y = fromY + dy * s * length
            push(x, y, s, litOf(if (vertical) y else x), kit.size * (if (fade) 0.14 * (1 - s * 0.7) else 0.12))
        }
    }
    when (placement) {
        OrnamentPlacement.GLYPHS -> kit.glyphsInfo.forEachIndexed { i, glyph ->
            push(
                if (vertical) glyph.size * 0.62 else 0.0,
                if (vertical) 0.0 else glyph.size * 0.62,
                i.toDouble() / max(1, kit.glyphsInfo.size - 1), glyph.sungAt, kit.size * 0.16, glyph,
            )
        }
        OrnamentPlacement.LINE_START, OrnamentPlacement.LINE_END -> {
            val sign = if (placement == OrnamentPlacement.LINE_START) -1.0 else 1.0
            val length = kit.size * 3
            if (vertical) lineAlong(kit.cx, kit.cy + sign * (kit.hh + pad), 0.0, sign, length, true)
            else lineAlong(kit.cx + sign * (kit.hw + pad), kit.cy, sign, 0.0, length, true)
        }
        OrnamentPlacement.SCREEN -> {
            val w = kit.width * 0.5
            if (vertical) lineAlong(kit.cx + kit.hw + pad * 2, -kit.height * 0.5, 0.0, 1.0, kit.height, false)
            else lineAlong(-w, kit.cy + kit.hh + pad * 1.8, 1.0, 0.0, w * 2, false)
        }
        OrnamentPlacement.CORNERS -> {
            val arm = kit.size * 1.5
            for (corner in listOf(doubleArrayOf(-1.0, -1.0), doubleArrayOf(1.0, -1.0), doubleArrayOf(1.0, 1.0), doubleArrayOf(-1.0, 1.0))) {
                val sx = corner[0]
                val sy = corner[1]
                val x0 = kit.cx + sx * (kit.hw + pad)
                val y0 = kit.cy + sy * (kit.hh + pad)
                lineAlong(x0, y0, -sx, 0.0, arm, true)
                lineAlong(x0, y0, 0.0, -sy, arm * 0.7, true)
            }
        }
        else -> {
            // around / behind：字组下方一条（竖排在右侧），around 再在上方反向一条。
            if (vertical) lineAlong(kit.cx + kit.hw + pad, kit.cy - kit.hh, 0.0, 1.0, kit.hh * 2, false)
            else lineAlong(kit.cx - kit.hw, kit.cy + kit.hh + pad, 1.0, 0.0, kit.hw * 2, false)
            if (placement == OrnamentPlacement.AROUND) {
                if (vertical) lineAlong(kit.cx - kit.hw - pad, kit.cy + kit.hh, 0.0, -1.0, kit.hh * 2, false)
                else lineAlong(kit.cx + kit.hw, kit.cy - kit.hh - pad, -1.0, 0.0, kit.hw * 2, false)
            }
        }
    }
    val p = HanabiKit.SitePos()
    return body@{ painter, time ->
        val anchors = kit.anchors(time)
        val x = kit.exit(time)
        val runner = HanabiEase.fract((time - kit.start) / 2.4)
        for (d in dots) {
            // 入场逐点出现（暗），被唱到时亮起并弹一下；退场从头逐点熄灭（阶梯）。
            val appear = time - kit.start - d.order * 0.5
            val off = x * 1.4 - d.order * 0.4 >= 0.5
            if (appear < 0 || off) continue
            var px = d.x
            var py = d.y
            var alpha = 1.0
            if (d.glyph != null) {
                val anchor = anchors.getOrNull(d.glyph.index)
                px += anchor?.x ?: d.glyph.x
                py += anchor?.y ?: d.glyph.y
                alpha = anchor?.alpha ?: 1.0
            }
            val lit = time >= d.litAt
            val pop = if (lit) 1 + 0.8 * Math.exp(-(time - d.litAt) / 0.12) else 1.0
            val run = max(0.0, 1 - kotlin.math.abs(runner - d.order) * 12)
            val size = d.size * (if (lit) 1.0 else 0.6) * pop * HanabiEase.easeOutBack(appear / 0.2, 2.5) * (1 + run * 0.6)
            if (size <= 0.3) continue
            painter.quad(HanabiTextures.TEX_DOT, px, py, size, size, 0.0, d.color, alpha * (if (lit) 1.0 else 0.35 + run * 0.5) * p.alpha)
        }
    }
}
