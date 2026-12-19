package dev.folia.domain.lyrics.lumiere

import dev.folia.domain.lyrics.hanabi.HanabiLine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/**
 * 歌词窗口的几何（只由 t 决定）。移植自上游 `text/windowLines.ts` / `text/windowGeometry.ts` /
 * `text/windowTiming.ts` / `text/windowProtection.ts` / `text/lineClearance.ts`。
 *
 * 每一行的静态部分（四种排版、纵横交错的落点、逐字的飞行曲线与崩解方向）在构造时按种子算好；
 * 之后每帧只做「槽位叠加 + 漂移 + 字在行内的位置」，全部是 t 的纯函数，可以任意跳转。
 */

/** 换行：从新一行开始前 LEAD 秒起，各行依次用 SLIDE 秒滑到新位置。 */
const val LUMIERE_LEAD = 1.2
const val LUMIERE_SLIDE = 1.5
private val SLIDE_LAG = mapOf(-2 to 0.0, -1 to 0.15, 0 to 0.3, 1 to 0.5, 2 to 0.6)
const val LUMIERE_MAX_LAG = 0.6

/** 每行的持续漂移：恒定速度（高度单位 / 秒）范围、绕行幅度（高度单位）。 */
val LUMIERE_DRIFT_SPEED = 0.013 to 0.022
const val LUMIERE_ORBIT = 0.03

/** 逐字点亮的最短渐变时长（字本身很短时也不会一下跳亮）。 */
const val LUMIERE_LIGHT_UP = 0.3

/** 径迹记录过去多久走过的路（秒）；字到位后尾端再过这么久追上。 */
const val LUMIERE_TRACK_TIME = 0.45
const val LUMIERE_TRACK_SAMPLES = 20

/** 未唱的行从开始滑动前多久开始聚拢、聚拢多久。 */
const val LUMIERE_GATHER_LEAD = 1.6
const val LUMIERE_GATHER = 1.8

/** 崩解到多远开始淡出、多远完全看不见（以字号为单位）。 */
const val LUMIERE_DISSOLVE_FROM = 1.0
const val LUMIERE_DISSOLVE_SPAN = 2.0

/** 保护框里非当前行的字最暗压到原来的多少。 */
const val LUMIERE_PROTECT_FLOOR = 0.4

/** 保护框外扩的渐变边宽（以当前行的字号为单位）。 */
const val LUMIERE_PROTECT_MARGIN = 0.5

/** 每行的逐字信息（便宜，爆闪选字与时刻判断用它）。 */
class LumiereLineInfo(
    val line: HanabiLine,
    val graphemes: List<String>,
    val timings: List<LumiereGlyphTiming>,
    /** 第一个字开始、最后一个字结束的时刻（空白不算）。 */
    val singStart: Double,
    val singEnd: Double,
)

/** 换位时字的飞行曲线（三次贝塞尔）：控制点相对起点与终点的偏移、起飞时刻与时长、途中转动、径迹抖动相位。 */
class LumiereGlyphFlight(
    val c1: Vec2,
    val c2: Vec2,
    val delay: Double,
    val duration: Double,
    val spin: Double,
    val wobble: Double,
)

/** 一个字在本行里的静态样式（种子决定，与何时构建无关）。 */
class LumiereGlyphStyle(
    val index: Int,
    val char: String,
    val blank: Boolean,
    /** 竖排时的转角（直立字为 0，拉丁字母侧转 90°）。 */
    val vRotation: Double,
    /** 所在词的字号倍率。 */
    val scale: Double,
    val flight: LumiereGlyphFlight,
    /** 闪点相对字心的偏移（以字号为单位）、旋转与大小。 */
    val starDx: Double,
    val starDy: Double,
    val starRotation: Double,
    val starSize: Double,
    /** 崩解：漂离方向（单位向量）、速度倍率、转动方向。 */
    val driftDx: Double,
    val driftDy: Double,
    val driftSpeed: Double,
    val driftSpin: Double,
    /** 聚合：散开时的偏移（以字号为单位）。 */
    val scatter: Vec2,
    /** 呼吸的相位。 */
    val phase: Double,
)

/** 一行的静态几何。 */
class LumiereLineGeometry(
    val info: LumiereLineInfo,
    val glyphs: List<LumiereGlyphStyle>,
    /** 四种排版（横竖 × 单行 / 折行）。 */
    val flow: LineFlow,
    /** 纵横交错时这一行在各个相对位置（−2..2，不含 0）上的落点。 */
    val placements: Map<Int, LumiereSlot>,
    /** 错落：每行一个稳定的偏移（高度单位）。 */
    val jitter: Double,
    /** 持续漂移：恒定速度（高度单位 / 秒）、绕行与摆动的相位。 */
    val velocity: Vec2,
    val motionPhase: Double,
)

/** 行在某一时刻的变换（画面像素）。字段可写：GL 窗口逐帧复用同一批对象，避免每帧分配。 */
class LumiereLineTransform(
    var current: Int = 0,
    var x: Double = 0.0,
    var y: Double = 0.0,
    var scale: Double = 1.0,
    var rotation: Double = 0.0,
    var alpha: Double = 1.0,
    var fromOrient: Double = 0.0,
    var toOrient: Double = 0.0,
    var fromWrap: Double = 0.0,
    var toWrap: Double = 0.0,
    /** 当前的折行程度（0..1，缓动过的）。 */
    var wrap: Double = 0.0,
    /** 当前的朝向（0 横 .. 1 竖）。 */
    var orient: Double = 0.0,
    var phase: Double = 1.0,
    var fly: Boolean = false,
    /** 字的朝向与字心的起点（上一次已经走完的换位的终点）与此后还在进行的换位。 */
    var restOrient: Double = 0.0,
    var restWrap: Double = 0.0,
    var moves: ArrayList<LumiereMove> = ArrayList(),
    /** 这一次滑动开始的时刻（没有滑动时为负无穷）。 */
    var slideStart: Double = Double.NEGATIVE_INFINITY,
)

class LumiereMove(val toOrient: Double, val toWrap: Double, val phase: Double, val fly: Boolean)

/** 字在行内的位置（未缩放）、转角、缩放与飞行强度。字段可写以便逐帧复用。 */
class LumiereGlyphLocal(
    var x: Double = 0.0,
    var y: Double = 0.0,
    var rotation: Double = 0.0,
    var gather: Double = 0.0,
    var flying: Double = 0.0,
    var scale: Double = 1.0,
)

/** 这一帧要画的行与当前行。 */
class LumiereActiveRange(val current: Int, val low: Int, val high: Int)

/** 当前行的保护框（画面像素）。 */
private class ProtectBox {
    var line = -1
    var x = 0.0
    var y = 0.0
    var cos = 1.0
    var sin = 0.0
    var halfW = 0.0
    var halfH = 0.0
    var margin = 1.0
    var weight = 0.0
}

/** 当前行前后各画几行。 */
private const val WINDOW_REACH = 3

/** 最近一次正在（或刚刚）作用于这一行的换行。 */
private class Latest(
    val before: LumiereSlot,
    val after: LumiereSlot,
    val phase: Double,
    val start: Double,
    val kind: WindowTypography,
)

/** 行内坐标 → 画面坐标（行的转角、缩放、位置）。 */
fun lumiereToWorld(transform: LumiereLineTransform, point: Vec2): Vec2 {
    val c = cos(transform.rotation)
    val s = sin(transform.rotation)
    return Vec2(
        transform.x + (point.x * c - point.y * s) * transform.scale,
        transform.y + (point.x * s + point.y * c) * transform.scale,
    )
}

/**
 * 歌词窗口几何。构造时把每行的四种排版与逐字随机量算好（这是最贵的一步，放到后台线程做）；
 * 之后 [lineTransform] / [glyphLocal] 每帧调用，只由 time 决定。
 */
class LumiereWindowGeometry(
    private val widthPx: Double,
    private val heightPx: Double,
    private val lines: List<HanabiLine>,
    val heroPx: Double,
    private val region: Region,
    private val typography: WindowTypography,
    private val typographyOfLine: ((Int) -> WindowTypography)? = null,
    val decay: DecaySpec = DecaySpec(0.55, 0.4),
    neighbors: Int = 2,
    private val measurer: LumiereTextMeasurer,
    private val seed: String,
    private val driftScale: Double = 1.0,
    private val alwaysFly: Boolean = false,
) {

    private val lineCount = lines.size
    private val fontH = heroPx / heightPx
    private val band = lumiereFrameBand(widthPx, heightPx)
    private val columnCap = (band.bottom - band.top) * heightPx
    private val nextAlpha = if (neighbors >= 2) 0.95 else 0.0

    private fun maxWidthOf(kind: WindowTypography): Double =
        (band.right - band.left) * heightPx * (if (kind == WindowTypography.CROSSED) 0.9 else 1.0)

    /** 第 c 行成为当前行时的排版（c = −1 即第一行之前，按第一行的排版）。 */
    private fun typographyAt(c: Int): WindowTypography =
        typographyOfLine?.invoke(max(0, min(lineCount - 1, c))) ?: typography

    val geoms: List<LumiereLineGeometry> = lines.mapIndexed { index, line -> buildLine(index, line) }

    private fun buildLine(index: Int, line: HanabiLine): LumiereLineGeometry {
        val graphemes = lumiereGraphemes(line.text)
        val timings = buildTimings(line, graphemes)
        val sung = graphemes.indices.filter { graphemes[it].trim().isNotEmpty() }.map { timings[it] }
        val info = LumiereLineInfo(
            line = line,
            graphemes = graphemes,
            timings = timings,
            singStart = sung.minOfOrNull { it.start } ?: line.start,
            singEnd = sung.maxOfOrNull { it.end } ?: line.end,
        )

        val words = lumiereBuildWords(line, graphemes)
        val wordSeed = "$seed:$index:${line.text}"
        val scaleRng = LumiereRng("$wordSeed:words")
        val scales = lumiereWordScales(words, wordSeed) { scaleRng.next() }
        val jagRng = LumiereRng("$wordSeed:jags")
        val jags = lumiereWordJags(words, scales) { jagRng.next() }
        val wordOf = graphemes.indices.map { i ->
            val found = words.indexOfFirst { i >= it.start && i < it.end }
            max(0, found)
        }
        fun glyphScale(i: Int): Double = scales.getOrElse(wordOf[i]) { 1.0 }
        fun glyphJag(i: Int): Double = jags.getOrElse(wordOf[i]) { 0.0 } * heroPx

        val flowGlyphs = graphemes.mapIndexed { i, char ->
            FlowGlyph(
                char = char,
                scale = glyphScale(i),
                advance = measurer.advance(char, heroPx) * glyphScale(i),
                upright = lumiereIsUpright(char),
                jag = glyphJag(i),
            )
        }
        val flow = lumiereFlowLine(measurer, flowGlyphs, words, heroPx, maxWidthOf(WindowTypography.HORIZONTAL) to columnCap)

        // 逐字的随机量：取值顺序与个数固定，改这里要同步改文档里的计数。
        val glyphRng = LumiereRng("$seed:window:glyph:$index")
        val glyphs = graphemes.mapIndexed { i, char ->
            val a1 = glyphRng.next() * PI * 2
            val a2 = a1 + PI * (if (glyphRng.next() < 0.5) 0.5 else 1.5) + (glyphRng.next() - 0.5) * 0.8
            val m1 = heroPx * (1.6 + glyphRng.next() * 3.2)
            val m2 = heroPx * (1 + glyphRng.next() * 2.6)
            val duration = 0.45 + glyphRng.next() * 0.4
            val flight = LumiereGlyphFlight(
                c1 = Vec2(cos(a1) * m1, sin(a1) * m1),
                c2 = Vec2(cos(a2) * m2, sin(a2) * m2),
                delay = glyphRng.next() * (1 - duration),
                duration = duration,
                spin = (glyphRng.next() - 0.5) * 2.4,
                wobble = glyphRng.next() * PI * 2,
            )
            // 漂离方向：多数向上（烟往上走），左右散开。
            val angle = -PI / 2 + (glyphRng.next() - 0.5) * 2.2
            val scatterAngle = glyphRng.next() * PI * 2
            val scatterDistance = 0.6 + glyphRng.next() * 1.4
            val dx = -0.15 + glyphRng.next() * 0.5
            val dyRaw = glyphRng.next()
            val dy = -0.62 + Math.pow(dyRaw, 1.4) * 0.9
            val starRotation = (glyphRng.next() - 0.5) * 0.5
            val starSize = 0.65 + glyphRng.next() * 0.7
            val driftSpeed = 0.6 + glyphRng.next() * 0.9
            val driftSpin = (glyphRng.next() - 0.5) * 2
            val phase = glyphRng.next() * PI * 2
            LumiereGlyphStyle(
                index = i,
                char = char,
                blank = char.trim().isEmpty(),
                vRotation = if (flowGlyphs[i].upright) 0.0 else PI / 2,
                scale = glyphScale(i),
                flight = flight,
                starDx = dx,
                starDy = dy,
                starRotation = starRotation,
                starSize = starSize,
                driftDx = cos(angle),
                driftDy = sin(angle),
                driftSpeed = driftSpeed,
                driftSpin = driftSpin,
                scatter = Vec2(cos(scatterAngle) * scatterDistance, sin(scatterAngle) * scatterDistance),
                phase = phase,
            )
        }

        val lineRng = LumiereRng("$seed:window:line:$index")
        val jitter = (lineRng.next() - 0.5) * 0.16
        val velocityAngle = lineRng.next() * PI * 2
        val (slow, fast) = LUMIERE_DRIFT_SPEED
        val speed = slow + lineRng.next() * (fast - slow)
        val motionPhase = lineRng.next() * PI * 2

        val placementRng = LumiereRng("$seed:window:placements:$index")
        val placements = lumiereFreePlacements({ placementRng.next() }, region, nextAlpha)

        return LumiereLineGeometry(
            info = info,
            glyphs = glyphs,
            flow = flow,
            placements = placements,
            jitter = jitter,
            velocity = Vec2(cos(velocityAngle) * speed, sin(velocityAngle) * speed),
            motionPhase = motionPhase,
        )
    }

    /** 逐字点亮时刻：词内均分；词外的字素零时长挂在词起点，行尾挂到最后时刻。 */
    private fun buildTimings(line: HanabiLine, graphemes: List<String>): List<LumiereGlyphTiming> {
        if (graphemes.isEmpty()) return emptyList()
        if (line.words.isEmpty()) {
            val duration = max(line.end - line.start, 0.0)
            val unit = duration / graphemes.size
            return graphemes.indices.map { i ->
                LumiereGlyphTiming(
                    start = line.start + unit * i,
                    end = if (i == graphemes.size - 1) line.end else line.start + unit * (i + 1),
                )
            }
        }
        val timeline = arrayOfNulls<LumiereGlyphTiming>(graphemes.size)
        var cursor = 0
        var lastResolved = line.start
        for (word in line.words) {
            val target = lumiereGraphemes(word.text)
            if (target.isEmpty()) continue
            var start = -1
            var index = cursor
            while (index <= graphemes.size - target.size) {
                var matched = true
                for (k in target.indices) {
                    if (graphemes[index + k] != target[k]) {
                        matched = false
                        break
                    }
                }
                if (matched) {
                    start = index
                    break
                }
                index += 1
            }
            if (start < 0) start = cursor
            val end = min(start + target.size, graphemes.size)
            for (gap in cursor until start) timeline[gap] = LumiereGlyphTiming(word.start, word.start)
            val span = max(word.end - word.start, 0.0)
            val unit = span / max(target.size, 1)
            for (local in 0 until end - start) {
                val charStart = word.start + unit * local
                val charEnd = if (local == target.size - 1) word.end else word.start + unit * (local + 1)
                timeline[start + local] = LumiereGlyphTiming(charStart, max(charEnd, charStart))
                lastResolved = max(lastResolved, charEnd)
            }
            cursor = max(cursor, end)
        }
        return graphemes.indices.map { i -> timeline[i] ?: LumiereGlyphTiming(lastResolved, lastResolved) }
    }

    // ─── 槽位 ────────────────────────────────────────────────────────────

    private val slotCache = HashMap<Long, LumiereSlot>()

    /** 第 index 行在槽位缩放 scale、朝向 orient 下落定的样子。 */
    private fun settle(index: Int, kind: WindowTypography, orient: Int, scale: Double): Triple<Int, LineVariant, Double> {
        val flow = geoms[index].flow[orient]
        val budget = if (orient == 1) columnCap else maxWidthOf(kind)
        val wrap = if (lumiereShouldWrap(flow, budget, scale)) 1 else 0
        val variant = flow[wrap]
        return Triple(wrap, variant, scale * lumiereFitScale(variant.along, budget, scale))
    }

    /** 第 index 行垂直于行方向的厚度（高度单位，已缩放）；不存在的行（第一行之前）按一个字号。 */
    private fun acrossOf(index: Int, kind: WindowTypography, orient: Int, scale: Double): Double {
        if (index < 0 || index >= lineCount) return fontH * scale
        val settled = settle(index, kind, orient, scale)
        return (settled.second.across / heightPx) * settled.third
    }

    /** 把当前行整块放进画框的偏移（高度单位）：整个窗口一起挪，行距不变。 */
    private fun windowShift(current: Int, kind: WindowTypography): Vec2 {
        if (current < 0 || current >= lineCount) return Vec2(0.0, 0.0)
        val orient = if (kind == WindowTypography.VERTICAL) 1 else 0
        val settled = settle(current, kind, orient, 1.0)
        val w = (settled.second.inkWidth / heightPx) * settled.third
        val h = (settled.second.inkHeight / heightPx) * settled.third
        return Vec2(
            lumiereClampInto(region.cx, w, band.left, band.right) - region.cx,
            lumiereClampInto(region.cy, h, band.top, band.bottom) - region.cy,
        )
    }

    /** 当前行为 current、排版为 kind 时第 index 行的槽位。 */
    private fun slotOf(index: Int, current: Int, kind: WindowTypography): LumiereSlot {
        val key = (index.toLong() shl 40) or (current.toLong() shl 20) or kind.ordinal.toLong()
        slotCache[key]?.let { return it }
        val clamped = max(-2, min(2, index - current))
        val shift = windowShift(current, kind)
        var wrap: Int? = null
        val slot: LumiereSlot = if (kind == WindowTypography.CROSSED && clamped != 0) {
            // 纵横交错：自由落点在当前行的上半圈 / 下半圈，但要让开当前行。
            val base = geoms[index].placements[clamped] ?: LumiereSlot(0.0, 0.0, 0.5, 0.0, 0.0, 0.0, 0.0)
            val baseOrient = if (base.orient >= 0.5) 1 else 0
            val side = if (base.dy < 0) -1.0 else 1.0
            val currentHalf = if (current in 0 until lineCount) {
                val settled = settle(current, kind, 0, 1.0)
                (settled.second.inkHeight / heightPx) * settled.third / 2
            } else {
                fontH / 2
            }
            val gap = fontH * LUMIERE_CROSSED_CLEARANCE
            val centerY = region.cy + shift.y
            val room = if (side < 0) centerY - currentHalf - gap - band.top else band.bottom - (centerY + currentHalf + gap)
            val flow = geoms[index].flow[baseOrient]
            val budget = if (baseOrient == 1) columnCap else maxWidthOf(kind)
            /** 在缩放 s、折法 w 下这一行整块（含落点的倾斜）的高度（高度单位）。 */
            val tilt = abs(base.rotation) + 0.03
            fun heightOf(w: Int, s: Double): Double =
                ((flow[w].inkHeight * cos(tilt) + flow[w].inkWidth * sin(tilt)) / heightPx) * s * lumiereFitScale(flow[w].along, budget, s)

            var scale = base.scale
            var w = if (settle(index, kind, baseOrient, scale).first == 1) 1 else 0
            if (baseOrient == 1 && room > 0) {
                if (w == 0 && flow[1].lines > 1 && heightOf(0, scale) > room) w = 1
                val tall = heightOf(w, scale)
                if (tall > room) scale = max(base.scale * 0.5, scale * (room / tall))
            }
            wrap = w
            val clearance = currentHalf + gap + heightOf(w, scale) / 2
            val dy = side * max(abs(base.dy), clearance)
            val wider = if (baseOrient == 1) max(0.0, acrossOf(index, kind, 1, scale) - fontH * scale) / 2 else 0.0
            LumiereSlot(
                dx = base.dx + base.dx.sign * wider,
                dy = dy,
                scale = scale,
                alpha = base.alpha,
                orient = base.orient,
                rotation = base.rotation,
                wrap = w.toDouble(),
            )
        } else {
            val orient = if (kind == WindowTypography.VERTICAL) 1 else 0
            lumiereFixedSlot(
                typography = if (kind == WindowTypography.CROSSED) WindowTypography.HORIZONTAL else kind,
                relative = clamped,
                region = region,
                fontH = fontH,
                nextAlpha = nextAlpha,
            ) { offset, scale ->
                acrossOf(if (offset == clamped) index else current + offset, kind, orient, scale)
            }
        }
        val result = slot.copy(
            dx = slot.dx + shift.x,
            dy = slot.dy + shift.y,
            wrap = wrap?.toDouble() ?: (if (settle(index, kind, if (slot.orient >= 0.5) 1 else 0, slot.scale).first == 1) 1.0 else 0.0),
        )
        slotCache[key] = result
        return result
    }

    /** 时刻 time 起还没「走完多时」的第一次换行（current + 1 = 全都走完了）。 */
    private fun firstLiveChange(time: Double, current: Int): Int {
        var c = current
        while (c >= 0 && lines[c].start - LUMIERE_LEAD + LUMIERE_MAX_LAG + LUMIERE_SLIDE + LUMIERE_TRACK_TIME > time) c -= 1
        return c + 1
    }

    /** 时刻 time 的当前行序号（-1 = 第一行之前）。 */
    fun currentLine(time: Double): Int {
        var current = -1
        for (i in lines.indices) {
            if (lines[i].start - LUMIERE_LEAD <= time) current = i else break
        }
        return current
    }

/** 逐帧入口：新建一个变换对象（场景爆闪等低频路径用）。 */
fun lineTransform(index: Int, time: Double): LumiereLineTransform =
    lineTransformInto(index, time, LumiereLineTransform())

/**
 * 把第 index 行在 time 的变换写入 [out] 并复用它的 moves 列表。
 * 逐帧/逐采样复用对象，消除每个采样都新建 transform + ArrayList + Latest 的分配。
 */
fun lineTransformInto(index: Int, time: Double, out: LumiereLineTransform): LumiereLineTransform {
        val geom = geoms[index]
        val current = currentLine(time)
        val first = firstLiveChange(time, current)
        val base = first - 1
        val initialKind = typographyAt(base)
        val initial = slotOf(index, base, initialKind)
        var dx = initial.dx
        var dy = initial.dy
        var scale = initial.scale
        var rotation = initial.rotation
        var alpha = initial.alpha
        var orient = initial.orient
        var wrap = initial.wrap
        var hasLatest = false
        var latestBefore: LumiereSlot? = null
        var latestAfter: LumiereSlot? = null
        var latestPhase = 1.0
        var latestStart = Double.NEGATIVE_INFINITY
        var latestKind: WindowTypography? = null
        var restOrient = initial.orient
        var restWrap = initial.wrap
        val moves = out.moves
        moves.clear()
        var widthCap = maxWidthOf(initialKind)
        var jitterOn = if (initialKind == WindowTypography.CROSSED) 0.0 else 1.0
        var awayX = lumiereStackX(initialKind) * lumiereAwayOf(index, base, initialKind)
        var awayY = (1 - lumiereStackX(initialKind)) * lumiereAwayOf(index, base, initialKind)
        var hero = if (index == base) 1.0 else 0.0
        val last = min(lineCount - 1, current)
        for (c in first..last) {
            val beforeKind = typographyAt(c - 1)
            val afterKind = typographyAt(c)
            val before = slotOf(index, c - 1, beforeKind)
            val after = slotOf(index, c, afterKind)
            val kindChanged = beforeKind != afterKind
            if (lumiereSameSlot(before, after) && !kindChanged) continue
            val relative = index - c
            val lag = SLIDE_LAG[max(-2, min(2, relative))] ?: 0.0
            val start = lines[c].start - LUMIERE_LEAD + lag
            val phase = lumiereClamp01((time - start) / LUMIERE_SLIDE)
            val k = lumiereEaseInOutSine(phase)
            if (kindChanged) {
                widthCap += (maxWidthOf(afterKind) - maxWidthOf(beforeKind)) * k
                jitterOn += ((if (afterKind == WindowTypography.CROSSED) 0.0 else 1.0) - (if (beforeKind == WindowTypography.CROSSED) 0.0 else 1.0)) * k
            }
            val awayBefore = lumiereAwayOf(index, c - 1, beforeKind)
            val awayAfter = lumiereAwayOf(index, c, afterKind)
            awayX += (lumiereStackX(afterKind) * awayAfter - lumiereStackX(beforeKind) * awayBefore) * k
            awayY += ((1 - lumiereStackX(afterKind)) * awayAfter - (1 - lumiereStackX(beforeKind)) * awayBefore) * k
            hero += ((if (index == c) 1.0 else 0.0) - (if (index == c - 1) 1.0 else 0.0)) * k
            // 透明度不跟位移同一条曲线：要淡出的先走（前 60%），要淡入的后到（后 60%）。
            val fade = when {
                after.alpha < before.alpha -> lumiereEaseInOutCubic(phase / 0.6)
                after.alpha > before.alpha -> lumiereEaseInOutCubic((phase - 0.4) / 0.6)
                else -> k
            }
            dx += (after.dx - before.dx) * k
            dy += (after.dy - before.dy) * k
            scale += (after.scale - before.scale) * k
            rotation += (after.rotation - before.rotation) * k
            alpha += (after.alpha - before.alpha) * fade
            orient += (after.orient - before.orient) * phase
            wrap += (after.wrap - before.wrap) * k
            if (phase > 0) {
                hasLatest = true
                latestBefore = before
                latestAfter = after
                latestPhase = phase
                latestStart = start
                latestKind = afterKind
            }
            if (phase >= 1) {
                restOrient = after.orient
                restWrap = after.wrap
                moves.clear()
            } else if (phase > 0) {
                moves += LumiereMove(
                    toOrient = after.orient,
                    toWrap = after.wrap,
                    phase = phase,
                    fly = alwaysFly || afterKind == WindowTypography.CROSSED || before.orient != after.orient,
                )
            }
        }
        // 太长时整体缩小，不出画框（横排看宽度、竖排看长度；单行 / 折行按折行程度混合）。
        val o = lumiereClamp01(orient)
        val w = lumiereClamp01(wrap)
        val hSingle = geom.flow[0][0]
        val hWrapped = geom.flow[0][1]
        val vSingle = geom.flow[1][0]
        val vWrapped = geom.flow[1][1]
        val fitH = lumiereLerp(lumiereFitScale(hSingle.along, widthCap, scale), lumiereFitScale(hWrapped.along, widthCap, scale), w)
        val fitV = lumiereLerp(lumiereFitScale(vSingle.along, columnCap, scale), lumiereFitScale(vWrapped.along, columnCap, scale), w)
        val fitted = scale * lumiereLerp(fitH, fitV, o)
        // 错落只作用在固定槽位的邻行上（横排时横向、竖排时纵向），当前行居中。
        val jitter = jitterOn * geom.jitter * region.w * lumiereClamp01((1 - scale) / 0.5)
        val baseX = region.cx + dx + jitter * (1 - orient)
        val baseY = region.cy + dy + jitter * 0.5 * orient
        val alongH = (lumiereLerp(hSingle.inkWidth, hWrapped.inkWidth, w) / heightPx) * fitted
        val alongV = (lumiereLerp(vSingle.inkHeight, vWrapped.inkHeight, w) / heightPx) * fitted
        val x = baseX + (lumiereClampInto(baseX, alongH, band.left, band.right) - baseX) * (1 - o) * jitterOn
        val y = baseY + (lumiereClampInto(baseY, alongV, band.top, band.bottom) - baseY) * o * jitterOn
        // 永不停止的漂移：以这一行开始唱的时刻为零点匀速漂，再叠一点绕行、摆动与呼吸。
        val age = time - geom.info.line.start
        val m = geom.motionPhase
        val vx = geom.velocity.x
        val vy = geom.velocity.y
        val orbitX = sin(time * 0.52 + m) * LUMIERE_ORBIT
        val orbitY = cos(time * 0.41 + m * 1.3) * LUMIERE_ORBIT * 0.7
        val held = lumiereClamp01(hero)
        val driftX = lumiereLerp(
            lumiereAwayDrift((vx * age + orbitX) * driftScale, awayX),
            (lumiereHeldDrift(vx, vy, age, 0) + orbitX) * driftScale,
            held,
        )
        val driftY = lumiereLerp(
            lumiereAwayDrift((vy * age + orbitY) * driftScale, awayY),
            (lumiereHeldDrift(vx, vy, age, 1) + orbitY) * driftScale,
            held,
        )
        val settledOrient = latestAfter?.orient ?: initial.orient
        val settledWrap = latestAfter?.wrap ?: initial.wrap
        out.current = current
        out.x = (x + driftX) * heightPx
        out.y = (y + driftY) * heightPx
        out.scale = fitted * (1 + 0.025 * sin(time * 0.43 + m))
        out.rotation = rotation + 0.03 * sin(time * 0.23 + m * 0.7)
        out.alpha = lumiereClamp01(alpha)
        out.fromOrient = latestBefore?.orient ?: settledOrient
        out.toOrient = settledOrient
        out.fromWrap = latestBefore?.wrap ?: settledWrap
        out.toWrap = settledWrap
        out.wrap = w
        out.orient = o
        out.phase = latestPhase
        out.fly = hasLatest && latestPhase < 1 &&
            (alwaysFly || latestKind == WindowTypography.CROSSED ||
                (latestBefore != null && latestAfter != null && latestBefore.orient != latestAfter.orient))
        out.slideStart = if (hasLatest) latestStart else Double.NEGATIVE_INFINITY
        out.restOrient = restOrient
        out.restWrap = restWrap
        return out
    }

    /** 字在行内的位置（未缩放）、转角与缩放：换槽位时沿自己的贝塞尔曲线飞过去。 */
    fun glyphLocal(geom: LumiereLineGeometry, glyph: LumiereGlyphStyle, time: Double, transform: LumiereLineTransform): LumiereGlyphLocal {
        val out = LumiereGlyphLocal()
        glyphLocalInto(geom, glyph, time, transform, out)
        return out
    }

    /** 写入复用对象 [out]，全程标量计算，不分配中间 Vec2。 */
    fun glyphLocalInto(
        geom: LumiereLineGeometry,
        glyph: LumiereGlyphStyle,
        time: Double,
        transform: LumiereLineTransform,
        out: LumiereGlyphLocal,
    ) {
        val flow = geom.flow
        // 从上一次走完的换位的终点出发，依次叠上还在进行的换位。
        val startVariant = flow[if (transform.restOrient >= 0.5) 1 else 0][if (transform.restWrap >= 0.5) 1 else 0]
        val startPoint = startVariant.points[glyph.index]
        var px = startPoint.x
        var py = startPoint.y
        var orientation = transform.restOrient
        var flying = 0.0
        val moves = transform.moves
        for (mi in moves.indices) {
            val move = moves[mi]
            val targetVariant = flow[if (move.toOrient >= 0.5) 1 else 0][if (move.toWrap >= 0.5) 1 else 0]
            val target = targetVariant.points[glyph.index]
            val tx = target.x
            val ty = target.y
            if (move.fly) {
                val flight = glyph.flight
                val t = lumiereClamp01((move.phase - flight.delay) / max(flight.duration, 1e-6))
                val s = if (t < 0.5) 4 * t * t * t else 1 - Math.pow(-2 * t + 2, 3.0) / 2
                val u = 1 - s
                val a = u * u * u
                val b = 3 * u * u * s
                val c = 3 * u * s * s
                val d = s * s * s
                px = a * px + b * (px + flight.c1.x) + c * (tx + flight.c2.x) + d * tx
                py = a * py + b * (py + flight.c1.y) + c * (ty + flight.c2.y) + d * ty
                orientation = lumiereLerp(orientation, move.toOrient, s)
                flying = max(flying, sin(PI * s))
            } else {
                val k = lumiereEaseInOutSine(move.phase)
                px = lumiereLerp(px, tx, k)
                py = lumiereLerp(py, ty, k)
                orientation = lumiereLerp(orientation, move.toOrient, k)
            }
        }
        var x = px
        var y = py
        var rotation = glyph.vRotation * orientation + glyph.flight.spin * flying
        val pulse = 1 - 0.28 * flying
        // 聚合：未唱的行从散开的位置逐渐收拢。
        val gather = lumiereSmooth((time - (geom.info.line.start - LUMIERE_LEAD - LUMIERE_GATHER_LEAD)) / LUMIERE_GATHER)
        val scatter = (1 - gather) * (1 - gather) * decay.strength
        x += glyph.scatter.x * heroPx * scatter
        y += glyph.scatter.y * heroPx * scatter
        // 崩解：点亮一会儿之后沿各自的方向漂离、转动。
        val amount = lumiereDecayAmount(decay, geom.info.timings[glyph.index].start, time) * glyph.driftSpeed
        x += glyph.driftDx * heroPx * amount
        y += glyph.driftDy * heroPx * amount
        rotation += glyph.driftSpin * amount * 0.18
        // 呼吸：一直有一点轻微晃动。
        val breath = heroPx * 0.022 * min(1.0, decay.strength + 0.3)
        x += sin(time * 0.9 + glyph.phase) * breath
        y += cos(time * 1.13 + glyph.phase * 1.7) * breath
        out.x = x
        out.y = y
        out.rotation = rotation
        out.gather = gather
        out.flying = flying
        out.scale = glyph.scale * pulse
    }

    /** 这一帧要画的行：当前行前后各 WINDOW_REACH 行，还在滑动的换行再往前 WINDOW_REACH 行。 */
    fun activeRange(time: Double): LumiereActiveRange {
        val current = currentLine(time)
        val first = firstLiveChange(time, current)
        return LumiereActiveRange(
            current = current,
            low = max(0, min(current, first) - WINDOW_REACH),
            high = min(lineCount - 1, max(current, 0) + WINDOW_REACH),
        )
    }

    // ─── 保护框 ──────────────────────────────────────────────────────────

    private val protectBoxes = Array(4) { ProtectBox() }
    private var protectCount = 0

    /** 这一帧的保护框：第 j 行作为当前行的权重 = 它这次换行的缓动进度 − 下一次换行的缓动进度。 */
    fun buildProtection(time: Double, current: Int, low: Int, transforms: Array<out LumiereLineTransform?>) {
        protectCount = 0
        var later = 0.0
        var j = current
        while (j >= low && protectCount < protectBoxes.size) {
            val eased = lumiereEaseInOutSine((time - (lines[j].start - LUMIERE_LEAD)) / LUMIERE_SLIDE)
            val transform = transforms[j]
            if (transform != null) {
                val o = lumiereClamp01(transform.orient)
                val weight = (eased - later) * lumiereClamp01(transform.alpha) * (1 - 4 * o * (1 - o))
                later = eased
                if (weight > 1e-4) {
                    val hSingle = geoms[j].flow[0][0]
                    val hWrapped = geoms[j].flow[0][1]
                    val vSingle = geoms[j].flow[1][0]
                    val vWrapped = geoms[j].flow[1][1]
                    val w = transform.wrap
                    val inkW = lumiereLerp(
                        lumiereLerp(hSingle.inkWidth, hWrapped.inkWidth, w),
                        lumiereLerp(vSingle.inkWidth, vWrapped.inkWidth, w),
                        transform.orient,
                    )
                    val inkH = lumiereLerp(
                        lumiereLerp(hSingle.inkHeight, hWrapped.inkHeight, w),
                        lumiereLerp(vSingle.inkHeight, vWrapped.inkHeight, w),
                        transform.orient,
                    )
                    val box = protectBoxes[protectCount]
                    box.line = j
                    box.x = transform.x
                    box.y = transform.y
                    box.cos = cos(transform.rotation)
                    box.sin = sin(transform.rotation)
                    box.halfW = (inkW / 2) * transform.scale
                    box.halfH = (inkH / 2) * transform.scale
                    box.margin = LUMIERE_PROTECT_MARGIN * heroPx * transform.scale
                    box.weight = weight
                    protectCount += 1
                }
            }
            if (eased >= 1) break
            j -= 1
        }
    }

    /** 第 index 行一个字（画面坐标、半径）的保护系数：落进别的行的保护框就压暗，飞行途中按飞行强度不压。 */
    fun shield(index: Int, x: Double, y: Double, radius: Double, flying: Double): Double {
        if (protectCount == 0) return 1.0
        var protect = 0.0
        for (i in 0 until protectCount) {
            val box = protectBoxes[i]
            if (box.line == index || box.weight <= 0) continue
            val dx = x - box.x
            val dy = y - box.y
            val u = abs(dx * box.cos + dy * box.sin) - box.halfW - radius
            val v = abs(dy * box.cos - dx * box.sin) - box.halfH - radius
            val outside = if (u > 0 && v > 0) hypot(u, v) else max(max(u, v), 0.0)
            protect += box.weight * (1 - lumiereSmooth(outside / box.margin))
        }
        protect = min(1.0, protect) * (1 - flying)
        return 1 - (1 - LUMIERE_PROTECT_FLOOR) * protect
    }
}

/** 滑动进度 phase（0..1）下这个字在曲线上的位置参数 0..1。 */
fun lumiereFlightProgress(flight: LumiereGlyphFlight, phase: Double): Double {
    val t = lumiereClamp01((phase - flight.delay) / max(flight.duration, 1e-6))
    return if (t < 0.5) 4 * t * t * t else 1 - Math.pow(-2 * t + 2, 3.0) / 2
}

/** 起点 from → 终点 to 的贝塞尔曲线上参数 s 处的点。 */
fun lumiereFlightPoint(flight: LumiereGlyphFlight, from: Vec2, to: Vec2, s: Double): Vec2 {
    val u = 1 - s
    val a = u * u * u
    val b = 3 * u * u * s
    val c = 3 * u * s * s
    val d = s * s * s
    return Vec2(
        a * from.x + b * (from.x + flight.c1.x) + c * (to.x + flight.c2.x) + d * to.x,
        a * from.y + b * (from.y + flight.c1.y) + c * (to.y + flight.c2.y) + d * to.y,
    )
}

/**
 * 崩解的漂离量（以字号为单位）：字点亮 delay 秒之后开始，按 age^1.5 缓慢加速。
 * 3 秒后约 0.4、5 秒约 0.9、8 秒约 1.8 个字号（× strength）。
 */
fun lumiereDecayAmount(decay: DecaySpec, litAt: Double, time: Double): Double {
    val age = time - litAt - decay.delay
    return if (age > 0) decay.strength * 0.08 * Math.pow(age, 1.5) else 0.0
}

/** 软绝对值的圆角（高度单位）：邻行的漂移在「朝向 / 背离」当前行之间换向时速度也连续。 */
private const val AWAY_SOFTNESS = 0.005

/** 当前行漂移绕的小圆半径（高度单位）。 */
private const val HOLD = 0.018

private fun softAbs(a: Double): Double = Math.sqrt(a * a + AWAY_SOFTNESS * AWAY_SOFTNESS) - AWAY_SOFTNESS

/** 邻行一条轴上的漂移：朝当前行的那一份平滑地翻成背离，背离的那一份不变。 */
fun lumiereAwayDrift(drift: Double, away: Double): Double {
    if (away == 0.0) return drift
    val s = if (away > 0) 1.0 else -1.0
    val along = drift * s
    return drift + abs(away) * (softAbs(along) - along) * s
}

/** 当前行的匀速漂移在 axis（0 = x，1 = y）上的分量：起步沿自己的方向，随即向左拐进半径 HOLD 的圆。 */
fun lumiereHeldDrift(vx: Double, vy: Double, age: Double, axis: Int): Double {
    val speed = hypot(vx, vy)
    if (speed < 1e-9) return 0.0
    val phi = (speed * age) / HOLD
    val along = HOLD * sin(phi)
    val turn = HOLD * (1 - cos(phi))
    val ux = vx / speed
    val uy = vy / speed
    return if (axis == 0) along * ux - turn * uy else along * uy + turn * ux
}

// ─── 追字光斑 ──────────────────────────────────────────────────────────

private const val SPOT_SAMPLES = 8

/** 追字光斑的平滑窗口（秒）。 */
const val LUMIERE_SPOT_WINDOW = 0.3

/** 行内的演唱位置（以字为单位的连续值，0 = 第一个字之前，n = 唱完）。 */
private fun singingPosition(glyphs: List<Pair<LumiereGlyphTiming, Double>>, time: Double): Double {
    var position = 0.0
    for (glyph in glyphs) position += lumiereGlyphProgress(glyph.first, time)
    return position
}

/** 连续位置 → 行内坐标：在相邻字心之间线性插值。 */
private fun positionToX(glyphs: List<Pair<LumiereGlyphTiming, Double>>, position: Double): Double {
    val n = glyphs.size
    if (n == 0) return 0.0
    val index = min(n - 1.0, max(0.0, position - 0.5))
    val lower = kotlin.math.floor(index).toInt()
    val upper = min(n - 1, lower + 1)
    return glyphs[lower].second + (glyphs[upper].second - glyphs[lower].second) * (index - lower)
}

/**
 * 追字光斑在行内的坐标（沿行的方向）：对过去 window 秒里的位置取平均（仍只由 t 决定）。
 * window = 0 时就是不平滑的逐字位置。
 */
fun lumiereResolveSpotX(
    glyphs: List<Pair<LumiereGlyphTiming, Double>>,
    time: Double,
    window: Double = LUMIERE_SPOT_WINDOW,
): Double {
    if (window <= 0) return positionToX(glyphs, singingPosition(glyphs, time))
    var sum = 0.0
    for (s in 0 until SPOT_SAMPLES) {
        sum += positionToX(glyphs, singingPosition(glyphs, time - (window * s) / (SPOT_SAMPLES - 1)))
    }
    return sum / SPOT_SAMPLES
}
