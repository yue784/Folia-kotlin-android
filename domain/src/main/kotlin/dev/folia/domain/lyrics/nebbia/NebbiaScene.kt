package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath.Glyph
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath.PointAt
import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath.Stroke
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** 擦痕边的一颗小水珠（上游 `Bead`）。 */
data class NebbiaBead(
    val s: Double,
    val x: Double,
    val y: Double,
    val nx: Double,
    val ny: Double,
    val r: Double,
    val j: Double,
)

/** 一笔写完后偶尔往下淌的水珠（上游 `Drip`）。 */
data class NebbiaDrip(
    val delay: Double,
    val len: Double,
    val dur: Double,
    val r: Double,
    val seed: Double,
)

/** 收笔水珠的随机量（上游 `ends`）。 */
data class NebbiaEndBead(val h: Double, val j: Double)

/**
 * 一个字在雾笺上的落位（上游 `LaidChar`）。
 *
 * [glyph] 为 null 表示空格或画不出来的字：[appearDur] > 0 是慢慢显现，否则按 [wt]/[wd] 手指书写。
 */
data class NebbiaLaidChar(
    val ch: String,
    val t: Double,
    val d: Double,
    val x: Double,
    val y: Double,
    val s: Double,
    val rot: Double,
    val glyph: Glyph?,
    val beads: List<List<NebbiaBead>>,
    val drips: List<NebbiaDrip?>,
    val ends: List<NebbiaEndBead>,
    var appearDur: Double = 0.0,
    var wt: Double = t,
    var wd: Double = 0.0,
)

/** 一句在雾笺上的全部安排（上游 `LaidLine`）。 */
data class NebbiaLaidLine(
    val chars: List<NebbiaLaidChar>,
    val t: Double,
    val end: Double,
    val next: Double,
    val mode: String,
    var fogAt: Double,
    var yieldAt: Double = Double.POSITIVE_INFINITY,
    var breathAt: Double = Double.POSITIVE_INFINITY,
    var breathUntil: Double = Double.POSITIVE_INFINITY,
    var breathDur: Double = NebbiaScene.FIXED_BREATH_SPREAD,
    var appearBreathAt: Double = Double.POSITIVE_INFINITY,
    var appearBreathUntil: Double = Double.POSITIVE_INFINITY,
)

/** 场景参数：上游 `NebbiaTuning` 里真正影响排版与出现/消失的那些项。 */
data class NebbiaSceneParams(
    val appear: List<String> = listOf("write", "fade"),
    val fade: List<String> = listOf("fog"),
    val layouts: List<String> = NebbiaLayouts.ALL,
    val credits: Boolean = true,
    val jitter: Double = 0.6,
    val warp: Double = 0.6,
    val mist: Double = 0.75,
    val hold: Double = 1.2,
    val refog: Double = 4.0,
    val strokeWidth: Double = 0.09,
    val writeSpeed: Double = 1.0,
    val busSpeed: Double = 1.0,
    val neon: Double = 1.0,
    val spot: Double = 0.5,
    val spotX: Double = 0.8,
    val rainHit: Double = 1.0,
    val rainBig: Double = 1.0,
    val bump: Double = 1.0,
    /** 窗外开关（上游 `nebbiaScenery`）：spot / buildings / lights / cars / road。 */
    val scenery: List<String> = listOf("spot", "buildings", "lights", "cars", "road"),
    /** 窗外场景（上游 `nebbiaBehind`）：night / snowNight / aquarium / backdrop。 */
    val behind: String = "night",
    /** 玻璃上的水（上游 `nebbiaGlass`）：rain / dew / snow。 */
    val glass: String = "rain",
    /** 窗外雨（上游 `nebbiaRain`）：slant / straight / off。 */
    val rain: String = "slant",
    /** 直接手写（上游 `nebbiaDirectWrite`）：字体逐笔写在柔焦玻璃上，不画擦痕。 */
    val directWrite: Boolean = false,
    // 窗外 / 玻璃 / 渲染用的数值项（上游 `NEBBIA_LIMITS` 归一化后的值）
    val jellies: Int = 16,
    val jellySize: Double = 1.0,
    val bubbles: Double = 0.6,
    val dew: Double = 1.0,
    val dewSize: Double = 1.0,
    val dewGlint: Double = 1.0,
    val snow: Double = 1.0,
    val snowSize: Double = 1.0,
    val snowMelt: Double = 1.0,
    val snowGroundMelt: Double = 1.0,
    val snowGroundLight: Double = 0.55,
)

/**
 * 上游 `nebbiaScene.ts` 的移植：一首歌在雾笺上的全部安排。
 *
 * 只由歌词、tuning 和屏幕尺寸决定；每帧怎么画在 app 侧的 NebbiaMask 里。
 * 所有随机量都走 [NebbiaRandom]，与 JS 逐位一致。
 */
object NebbiaScene {

    const val FIXED_BEADS = 0.35
    const val FIXED_DRIP = 0.25
    const val FIXED_BREATH_SPREAD = 1.2
    const val FIXED_BREATH_HOLD = 1.0
    const val FIXED_BEAD_HOLD = 4.0
    const val FIXED_END_BEAD = 1.0
    const val FIXED_END_BEAD_MIN = 48.0
    const val BREATH_GHOST = 0.08

    private const val LINGER_MAX = 16.0
    private const val LINGER_LINES = 3
    private const val YIELD_LEAD = 0.6
    private const val YIELD_READ = 0.3

    private fun lineModeOf(fade: List<String>, idx: Int, seed: Int): String =
        if (fade.size == 1) fade[0]
        else if (NebbiaRandom.rng((seed + idx * 977 + 3))() < 0.5) "fog" else "fingers"

    /** 写完后开始起雾的时刻：下一句开始（最多唱完 6 秒）后再保持 hold 秒。 */
    fun fogStartOf(end: Double, next: Double, hold: Double): Double = min(next, end + 6) + hold

    /** 自然书写一个字要几秒。 */
    fun naturalWriteTime(g: Glyph, speed: Double): Double =
        (g.total * 0.28 + (g.strokes.size - 1) * 0.06) / speed

    /** 一句话的包围盒；没有可画的字时全部为无穷。 */
    data class Rect(val x0: Double, val x1: Double, val y0: Double, val y1: Double, val s: Double)

    fun lineRect(line: NebbiaLaidLine): Rect {
        var x0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        var y0 = Double.POSITIVE_INFINITY
        var y1 = Double.NEGATIVE_INFINITY
        var sMax = 0.0
        for (c in line.chars) {
            if (c.glyph == null) continue
            x0 = min(x0, c.x - c.s / 2)
            x1 = max(x1, c.x + c.s / 2)
            y0 = min(y0, c.y - c.s / 2)
            y1 = max(y1, c.y + c.s / 2)
            sMax = max(sMax, c.s)
        }
        return Rect(x0, x1, y0, y1, sMax)
    }

    /** 这句最后一个字写完（慢慢显现的显出一半）的时刻。 */
    fun writtenAt(line: NebbiaLaidLine): Double {
        var done = line.t
        for (c in line.chars) {
            if (c.glyph == null) continue
            done = max(done, if (c.wd > 0) c.wt + c.wd else c.t + min(c.appearDur, 0.5))
        }
        return done
    }

    /** 这句最早什么时候让位（上游 `yieldMoment`）。 */
    fun yieldMoment(nextT: Double, line: NebbiaLaidLine): Double =
        max(nextT, writtenAt(line) + YIELD_READ + YIELD_LEAD)

    private fun decorate(c: NebbiaLaidChar, base: Glyph, rnd: () -> Double, warp: Double): NebbiaLaidChar {
        val g = NebbiaGlyphMath.warp(base, NebbiaRandom.rng(floor(rnd() * 1e9).toInt()), warp)
        val beads = ArrayList<List<NebbiaBead>>(g.strokes.size)
        for (st in g.strokes) {
            val out = ArrayList<NebbiaBead>()
            val step = 7.0 / c.s
            var s = step * rnd()
            while (s < st.len) {
                if (rnd() > FIXED_BEADS) {
                    s += step * (0.5 + rnd())
                    continue
                }
                val p = NebbiaGlyphMath.pointAt(st, s)
                val side = if (rnd() < 0.5) -1.0 else 1.0
                out += NebbiaBead(
                    s = s,
                    x = p.x,
                    y = p.y,
                    nx = p.nx * side,
                    ny = p.ny * side,
                    r = 1.6 + Math.pow(rnd(), 2.2) * 3.6,
                    j = rnd(),
                )
                s += step * (0.5 + rnd())
            }
            beads += out
        }
        val drips = g.strokes.map {
            if (rnd() < FIXED_DRIP * 0.22) {
                NebbiaDrip(
                    delay = 0.3 + rnd() * 1.6,
                    len = 30 + rnd() * 130,
                    dur = 2 + rnd() * 3.5,
                    r = 3.2 + rnd() * 2.6,
                    seed = rnd() * 100,
                )
            } else {
                null
            }
        }
        // 收笔水珠的随机量放在最后取，不打乱前面的随机序列
        val ends = g.strokes.map { NebbiaEndBead(rnd(), rnd()) }
        return c.copy(glyph = g, beads = beads, drips = drips, ends = ends)
    }

    /** 按速度系数 k 一个接一个写，返回每个字的开始时刻和整句写完的时刻。 */
    private fun scheduleWrite(cs: List<NebbiaLaidChar>, nat: List<Double>, k: Double): Pair<List<Double>, Double> {
        var end = Double.NEGATIVE_INFINITY
        val starts = ArrayList<Double>(cs.size)
        for (i in cs.indices) {
            val t0 = max(cs[i].t, end)
            end = t0 + nat[i] * k
            starts += t0
        }
        return starts to end
    }

    /**
     * 一句的出现方式和书写节奏（上游 `applyAppear`）：字照顺序一个接一个写，不早于开唱；
     * 整句统一速度系数，正好写到下一句开唱（或这句唱完，取晚的），最慢自然速度、最快 0.3 倍。
     */
    private fun applyAppear(
        line: NebbiaLaidLine,
        params: NebbiaSceneParams,
        idx: Int,
        seed: Int,
        writeEnd: Double = line.end,
    ) {
        val kinds = params.appear.filter { it != "fade" }
        val canFade = params.appear.contains("fade")
        val kind = if (kinds.isNotEmpty()) {
            kinds[floor(NebbiaRandom.rng((seed + idx * 613 + 11))() * kinds.size).toInt()]
        } else {
            null
        }
        val cs = line.chars.filter { it.glyph != null }
        val nat = cs.map { naturalWriteTime(it.glyph!!, params.writeSpeed) }
        // 直接手写允许相邻字并写，收笔在歌词唱完前留一点余量。
        if (params.directWrite) {
            val finish = writeEnd - min(0.06, max(0.0, writeEnd - line.t) * 0.1)
            val latest = finish - min(0.12, max(0.0, finish - line.t) * 0.4)
            cs.forEachIndexed { i, c ->
                c.appearDur = 0.0
                c.wt = min(c.t, latest)
                c.wd = max(0.001, minOf(nat[i], max(0.25, c.d), finish - c.wt))
            }
            return
        }
        val until = max(line.next, line.end)
        var k = 1.0
        if (scheduleWrite(cs, nat, 1.0).second > until) {
            var lo = 0.3
            var hi = 1.0
            repeat(14) {
                val m = (lo + hi) / 2
                if (scheduleWrite(cs, nat, m).second > until) hi = m else lo = m
            }
            k = lo
        }
        val plan = scheduleWrite(cs, nat, k)
        val fade = kind == null || (canFade && cs.isNotEmpty() && plan.second > until + 1e-3)
        cs.forEachIndexed { i, c ->
            c.wt = plan.first[i]
            c.wd = nat[i] * k
        }
        if (kind == "breath" && !fade && cs.isNotEmpty()) {
            line.appearBreathAt = cs[0].wt - FIXED_BREATH_SPREAD - 0.3
            line.appearBreathUntil = line.end + FIXED_BREATH_HOLD
        }
        for (c in line.chars) {
            c.appearDur = if (fade) NebbiaGlyphMath.clamp(c.d * 3, 0.35, 1.2) else 0.0
        }
    }

    /** 片尾的歌手等曲名写完再写（上游 `alignCredits`）。 */
    private fun alignCredits(laid: List<NebbiaLaidLine>, source: List<NebbiaSourceLine>) {
        val ti = source.indexOfFirst { it.credits == "title" }
        val ai = source.indexOfFirst { it.credits == "artist" }
        if (ti < 0 || ai < 0) return
        val written = laid[ti].chars.filter { it.glyph != null }
        val last = written.lastOrNull() ?: return
        val first = laid[ai].chars.firstOrNull { it.glyph != null } ?: return
        val shift = max(0.0, last.wt + last.wd + 0.4 - first.wt)
        for (c in laid[ai].chars) c.wt += shift
    }

    /**
     * 排一首歌（上游 `buildNebbiaScene`）。
     *
     * @param glyphs 字形来源；空格/画不出来返回 null
     * @param widthDp / [heightDp] 排版尺寸（dp，与上游 CSS px 等价）
     */
    fun buildNebbiaScene(
        source: List<NebbiaSourceLine>,
        glyphs: NebbiaGlyphSource,
        params: NebbiaSceneParams,
        widthDp: Double,
        heightDp: Double,
        fontScale: Double,
        seed: String,
        strokes: NebbiaStrokeCount = NebbiaStrokeCount.EMPTY,
    ): List<NebbiaLaidLine> {
        val seedHash = NebbiaRandom.hashSeed(seed)
        val modes = source.mapIndexed { i, l -> if (l.credits != null) "fog" else lineModeOf(params.fade, i, seedHash) }
        fun fadeOf(i: Int): Double = params.refog + if (modes[i] == "fog") 0.0 else 2.5
        val creditsAt = source.firstOrNull { it.credits != null }?.t ?: Double.POSITIVE_INFINITY
        fun beforeCredits(i: Int): Double = max(source[i].end + 0.5, creditsAt - fadeOf(i) * 0.6)
        fun fogAt(i: Int): Double =
            if (source[i].credits != null) Double.POSITIVE_INFINITY
            else min(fogStartOf(source[i].end, source[i].next, params.hold), beforeCredits(i))

        fun lingerAt(i: Int): Double = max(
            fogAt(i),
            min(
                min(fogAt(i) + LINGER_MAX, (source.getOrNull(i + LINGER_LINES)?.t ?: Double.POSITIVE_INFINITY) + params.hold),
                beforeCredits(i),
            ),
        )

        fun goneAt(i: Int): Double = fogAt(i) + fadeOf(i)

        val pos = NebbiaLayout.layoutNebbiaSong(
            lines = source,
            width = widthDp,
            height = heightDp,
            params = NebbiaLayoutParams(jitter = params.jitter, layouts = params.layouts, fontScale = fontScale),
            strokes = strokes,
            visibleUntil = ::goneAt,
            fogAt = ::fogAt,
            lingerUntil = { i -> lingerAt(i) + fadeOf(i) },
        )

        val laid = source.mapIndexed { li, line ->
            NebbiaLaidLine(
                chars = line.chars.mapIndexed { i, c ->
                    val p = pos[li][i]
                    val wide = NebbiaBlocks.isWideChar(c.ch)
                    var out = NebbiaLaidChar(
                        ch = c.ch,
                        t = c.t,
                        d = c.d,
                        x = p.x,
                        y = p.y,
                        s = p.s * if (wide) 1.0 else 1.15,
                        rot = p.rot,
                        glyph = null,
                        beads = emptyList(),
                        drips = emptyList(),
                        ends = emptyList(),
                    )
                    val base = glyphs.glyph(c.ch)
                    if (base != null) {
                        out = decorate(out, base, NebbiaRandom.rng(li * 131 + i * 17 + 5), params.warp)
                    }
                    out
                },
                t = line.t,
                end = line.end,
                next = line.next,
                mode = modes[li],
                fogAt = fogAt(li),
            )
        }

        laid.forEachIndexed { li, line -> applyAppear(line, params, li, seedHash, source[li].writeEnd) }
        alignCredits(laid, source)

        // 让位：后面第一句和这句重叠、且在这句（多留之后）消失前开始的，记下它开始的时刻。
        val rects = laid.map { lineRect(it) }
        laid.forEachIndexed { i, line ->
            if (source[i].credits != null) return@forEachIndexed
            val gone = lingerAt(i) + fadeOf(i)
            var by = -1
            var j = i + 1
            while (j < laid.size && laid[j].t < gone) {
                val a = rects[i]
                val b = rects[j]
                if (min(a.x1, b.x1) > max(a.x0, b.x0) && min(a.y1, b.y1) > max(a.y0, b.y0)) {
                    line.yieldAt = yieldMoment(laid[j].t, line)
                    by = j
                    break
                }
                j += 1
            }
            line.fogAt = max(fogAt(i), min(lingerAt(i), line.yieldAt - fadeOf(i)))
            if (by >= 0 && source[by].credits == null && line.yieldAt < line.fogAt + fadeOf(i)) {
                val from = max(line.yieldAt - FIXED_BREATH_SPREAD - 0.3, writtenAt(line) + YIELD_READ)
                line.breathAt = from
                line.breathDur = max(0.3, line.yieldAt - 0.3 - from)
                line.breathUntil = laid[by].end + FIXED_BREATH_HOLD
            } else if (by >= 0 && line.mode == "fingers") {
                laid[by].appearBreathAt = Double.POSITIVE_INFINITY
            }
        }
        return laid
    }

    /** 让位的句子在后面那句开写前 0.6 秒起用 1 秒快速起雾；哈气盖掉的在白气鼓开这一下里没了。 */
    fun yieldFactor(line: NebbiaLaidLine, t: Double): Double =
        if (line.breathAt < Double.POSITIVE_INFINITY) {
            1 - smooth(NebbiaGlyphMath.clamp(((t - line.breathAt) / line.breathDur - 0.15) / 0.7))
        } else {
            1 - smooth(NebbiaGlyphMath.clamp((t - line.yieldAt + YIELD_LEAD) / 1.0))
        }

    /** 擦痕遮罩用的让位系数：哈气盖掉的留 [BREATH_GHOST] 的印子。 */
    fun yieldMask(line: NebbiaLaidLine, t: Double): Double {
        val yf = yieldFactor(line, t)
        return if (line.breathAt < Double.POSITIVE_INFINITY) max(yf, BREATH_GHOST) else yf
    }

    fun smooth(t: Double): Double = t * t * (3 - 2 * t)

    fun abs(v: Double): Double = abs(v)
}
