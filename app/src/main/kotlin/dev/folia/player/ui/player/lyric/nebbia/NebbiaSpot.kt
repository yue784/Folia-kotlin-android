package dev.folia.player.ui.player.lyric.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaLaidChar
import dev.folia.domain.lyrics.nebbia.NebbiaLaidLine
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath
import dev.folia.domain.lyrics.nebbia.NebbiaScene
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * 聚光灯（移植上游 `nebbiaSpot.ts`）：远处楼底下两盏（左右对称）打向正在写的字，强调色；
 * 这句写完（且唱完）0.8 秒后慢慢熄灭。目标点沿字连续移动，用临界阻尼弹簧去追。
 */
class NebbiaSpot {

    var x = 0.0
        private set
    var y = 0.0
        private set
    var r = 0.0
        private set
    var i = 0.0
        private set

    private var vx = 0.0
    private var vy = 0.0
    private var vr = 0.0
    private var t = 0.0
    private var init = false

    /** 一帧：T 是播放时间，dt 是真实流逝秒数（暂停时 0）。 */
    fun update(laid: List<NebbiaLaidLine>, tPlayback: Double, dt: Double) {
        t += dt
        if (abs(tPlayback - t) > 0.25 || dt == 0.0) t = tPlayback
        else t += (tPlayback - t) * (1 - exp(-dt / 0.3))
        val cur = currentWritingChar(laid, t)
        if (cur != null) {
            val c = cur.first
            val next = cur.second
            val u = if (next != null) {
                smooth(clamp((t - startOf(c)) / max(0.05, startOf(next) - startOf(c))))
            } else {
                0.0
            }
            val gx = if (next != null) c.x + (next.x - c.x) * u else c.x
            val gy = if (next != null) c.y + (next.y - c.y) * u else c.y
            val gr = if (next != null) c.s + (next.s - c.s) * u else c.s
            if (!init || dt == 0.0) {
                x = gx
                y = gy
                r = gr
                vx = 0.0
                vy = 0.0
                vr = 0.0
                init = true
            }
            val w = 1 / 0.1
            val n = Math.ceil(dt / 0.008).toInt().coerceAtLeast(1)
            for (j in 0 until n) {
                val h = dt / n
                vx += (w * w * (gx - x) - 2 * w * vx) * h
                x += vx * h
                vy += (w * w * (gy - y) - 2 * w * vy) * h
                y += vy * h
                vr += (w * w * (gr - r) - 2 * w * vr) * h
                r += vr * h
            }
        }
        if (dt == 0.0) i = if (cur != null) 1.0 else 0.0
        else i += ((if (cur != null) 1.0 else 0.0) - i) * (1 - exp(-dt / (if (cur != null) 0.15 else 0.5)))
    }

    fun reset() {
        init = false
        i = 0.0
    }

    private fun startOf(c: NebbiaLaidChar): Double = if (c.appearDur > 0) c.t else c.wt

    private fun doneOf(c: NebbiaLaidChar): Double =
        startOf(c) + if (c.appearDur > 0) c.appearDur else c.wd

    private fun lineDoneOf(line: NebbiaLaidLine): Double {
        var end = line.end
        for (c in line.chars) if (c.glyph != null) end = max(end, doneOf(c))
        return end
    }

    private fun currentWritingChar(laid: List<NebbiaLaidLine>, t: Double): Pair<NebbiaLaidChar, NebbiaLaidChar?>? {
        for (li in laid.indices.reversed()) {
            val line = laid[li]
            if (t < line.t - 0.05 || t > lineDoneOf(line) + 0.8) continue
            var k = -1
            line.chars.forEachIndexed { index, c ->
                if (c.glyph != null && startOf(c) <= t && (k < 0 || startOf(c) >= startOf(line.chars[k]))) k = index
            }
            if (k < 0) continue
            var next: NebbiaLaidChar? = null
            var j = k + 1
            while (j < line.chars.size && next == null) {
                if (line.chars[j].glyph != null) next = line.chars[j]
                j += 1
            }
            return line.chars[k] to next
        }
        return null
    }
}

private fun clamp(value: Double, minValue: Double = 0.0, maxValue: Double = 1.0): Double =
    max(minValue, min(maxValue, value))

private fun smooth(t: Double): Double = t * t * (3 - 2 * t)
