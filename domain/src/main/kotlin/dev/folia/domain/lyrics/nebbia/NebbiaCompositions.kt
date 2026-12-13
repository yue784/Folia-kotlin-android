package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.FLOW_GAP
import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.STACK_GAP
import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.Block
import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.Measured
import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.PlacedItem
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * 上游 `src/components/visualizer/nebbia/nebbiaCompositions.ts` 的移植：照商籁的几种构图摆一句的几块。
 * 阅读顺序始终和演唱顺序一致。每个构图返回各字的位置（基准字号 1）和转了 90° 的拉丁块数；放不下返回 null。
 */
object NebbiaCompositions {

    data class Context(val blocks: List<Block>, val h: Int, val chars: List<NebbiaChar>, val strokes: NebbiaStrokeCount)
    data class Result(val items: List<PlacedItem>, val vRot: Int)

    fun interface Composition {
        fun place(ctx: Context): Result?
    }

    private fun measure(ctx: Context, i: Int, dir: Char): Measured =
        NebbiaBlocks.measureBlock(ctx.blocks[i], ctx.chars, dir, ctx.strokes)

    /** 几行块：行内底边对齐，行与行按真实行高叠起来，[shifts] 是每行横向错开（× 最宽行宽）。 */
    private fun flowRows(ctx: Context, rows: List<List<Int>>, shifts: List<Double>): Result {
        val out = ArrayList<PlacedItem>()
        val rowMs = rows.map { r -> r.map { measure(ctx, it, 'h') } }
        val rowW = rowMs.map { ms -> ms.sumOf { it.w } + FLOW_GAP * (ms.size - 1) }
        val widest = rowW.maxOrNull() ?: 0.0
        var y = 0.0
        rowMs.forEachIndexed { ri, ms ->
            val rh = ms.maxOf { it.h }
            var x = -rowW[ri] / 2 + shifts[ri] * widest
            for (m in ms) {
                NebbiaBlocks.emitBlock(m, x + m.w / 2, y + rh - m.h / 2, out)
                x += m.w + FLOW_GAP
            }
            y += rh + STACK_GAP
        }
        return Result(out, 0)
    }

    private val ribbon = Composition { ctx ->
        flowRows(ctx, listOf(ctx.blocks.indices.toList()), listOf(0.0))
    }

    private val lines2 = Composition { ctx ->
        val n = ctx.blocks.size
        if (n < 2) return@Composition null
        val ms = ctx.blocks.indices.map { measure(ctx, it, 'h') }
        val total = ms.sumOf { it.w }
        var acc = 0.0
        var cut = 1
        var best = Double.MAX_VALUE
        ms.forEachIndexed { i, m ->
            acc += m.w
            if (i < n - 1 && abs(acc - total / 2) < best) {
                best = abs(acc - total / 2)
                cut = i + 1
            }
        }
        flowRows(
            ctx,
            listOf((0 until cut).toList(), (cut until n).toList()),
            listOf(-0.12, 0.12),
        )
    }

    private val lines3 = Composition { ctx ->
        val n = ctx.blocks.size
        if (n < 3) return@Composition null
        val ms = ctx.blocks.indices.map { measure(ctx, it, 'h') }
        val total = ms.sumOf { it.w }
        val rows = mutableListOf(mutableListOf<Int>())
        var acc = 0.0
        ms.forEachIndexed { i, m ->
            val lastRow = rows.last()
            if (lastRow.isNotEmpty() && rows.size < 3 &&
                (acc + m.w / 2 > total / 3 * rows.size || n - i <= 3 - rows.size)
            ) {
                rows.add(mutableListOf())
            }
            rows.last().add(i)
            acc += m.w
        }
        if (rows.size != 3) null else flowRows(ctx, rows, listOf(-0.14, 0.1, -0.04))
    }

    private val cross = Composition { ctx ->
        val blocks = ctx.blocks
        val h = ctx.h
        val n = blocks.size
        if (n < 3 || n > 7) return@Composition null
        val top = floor(h / 2.0).toInt()
        val right = ceil((n - 1 - h) / 2.0).toInt()
        if (top == 0 && h + right + 1 >= n) return@Composition null
        val out = ArrayList<PlacedItem>()
        val hm = measure(ctx, h, 'h')
        NebbiaBlocks.emitBlock(hm, 0.0, 0.0, out)
        var vRot = 0
        var x = -hm.w / 2 - STACK_GAP
        for (i in h - 1 downTo top) {
            val m = measure(ctx, i, 'h')
            NebbiaBlocks.emitBlock(m, x - m.w / 2, (hm.h - m.h) / 2, out)
            x -= m.w + FLOW_GAP
        }
        var y = -hm.h / 2 - STACK_GAP
        for (i in top - 1 downTo 0) {
            val m = measure(ctx, i, 'v')
            vRot += NebbiaBlocks.hasTurned(m)
            NebbiaBlocks.emitBlock(m, 0.0, y - m.h / 2, out)
            y -= m.h + STACK_GAP
        }
        x = hm.w / 2 + STACK_GAP
        for (i in h + 1..h + right) {
            val m = measure(ctx, i, 'h')
            NebbiaBlocks.emitBlock(m, x + m.w / 2, (hm.h - m.h) / 2, out)
            x += m.w + FLOW_GAP
        }
        y = hm.h / 2 + STACK_GAP
        for (i in h + right + 1 until n) {
            val m = measure(ctx, i, 'v')
            vRot += NebbiaBlocks.hasTurned(m)
            NebbiaBlocks.emitBlock(m, 0.0, y + m.h / 2, out)
            y += m.h + STACK_GAP
        }
        Result(out, vRot)
    }

    private val pillar = Composition { ctx ->
        val blocks = ctx.blocks
        val h = ctx.h
        val n = blocks.size
        if (n < 2 || n > 6) return@Composition null
        val out = ArrayList<PlacedItem>()
        val hm = measure(ctx, h, 'v')
        var vRot = NebbiaBlocks.hasTurned(hm)
        NebbiaBlocks.emitBlock(hm, 0.0, 0.0, out)
        val top = -hm.h / 2 + 0.15

        fun side(from: Int, to: Int, dirX: Int) {
            val cols = mutableListOf(mutableListOf<Measured>())
            var y = top
            for (i in from until to) {
                val m = measure(ctx, i, 'v')
                vRot += NebbiaBlocks.hasTurned(m)
                if (y + m.h > hm.h / 2 + 0.6 && cols.last().isNotEmpty()) {
                    cols.add(mutableListOf())
                    y = top
                }
                cols.last().add(m)
                y += m.h + STACK_GAP
            }
            var colX = dirX * (hm.w / 2 + FLOW_GAP)
            val ordered = if (dirX > 0) cols else cols.reversed()
            for (col in ordered) {
                y = top
                for (m in col) {
                    NebbiaBlocks.emitBlock(m, colX + dirX * m.w / 2, y + m.h / 2, out)
                    y += m.h + STACK_GAP
                }
                colX += dirX * ((col.maxOfOrNull { it.w } ?: 0.0).coerceAtLeast(0.0) + FLOW_GAP)
            }
        }

        side(0, h, -1)
        side(h + 1, n, 1)
        Result(out, vRot)
    }

    private val header = Composition { ctx ->
        val blocks = ctx.blocks
        val h = ctx.h
        val n = blocks.size
        if (n < 3 || n - 1 - h < 2) return@Composition null
        val out = ArrayList<PlacedItem>()
        val hm = measure(ctx, h, 'h')
        NebbiaBlocks.emitBlock(hm, 0.0, 0.0, out)
        if (h > 0) {
            val ms = (0 until h).map { measure(ctx, it, 'h') }
            val rowW = ms.sumOf { it.w } + FLOW_GAP * (h - 1)
            val rowH = ms.maxOf { it.h }
            var x = -rowW / 2
            val y = -hm.h / 2 - STACK_GAP - rowH / 2
            for (m in ms) {
                NebbiaBlocks.emitBlock(m, x + m.w / 2, y + (rowH - m.h) / 2, out)
                x += m.w + FLOW_GAP
            }
        }
        var y = hm.h / 2 + STACK_GAP
        val left = -hm.w * 0.22 - FLOW_GAP / 2
        val right = hm.w * 0.22 + FLOW_GAP / 2
        var i = h + 1
        while (i < n) {
            val a = measure(ctx, i, 'h')
            val b = if (i + 1 < n) measure(ctx, i + 1, 'h') else null
            val rh = max(a.h, b?.h ?: 0.0)
            NebbiaBlocks.emitBlock(a, left - a.w / 2, y + rh - a.h / 2, out)
            if (b != null) NebbiaBlocks.emitBlock(b, right + b.w / 2, y + rh - b.h / 2, out)
            y += rh + STACK_GAP
            i += 2
        }
        Result(out, 0)
    }

    private val badge = Composition { ctx ->
        val blocks = ctx.blocks
        if (blocks.size < 3 || blocks.size > 7 || ctx.h != 0) return@Composition null
        val out = ArrayList<PlacedItem>()
        val hm = measure(ctx, 0, 'v')
        val ms = (1 until blocks.size).map { measure(ctx, it, 'h') }
        val colW = max(ms.maxOf { it.w }, hm.h * 0.9)
        NebbiaBlocks.emitBlock(hm, hm.w / 2, hm.h / 2, out)
        var x = hm.w + FLOW_GAP
        var y = 0.0
        var rowH = 0.0
        fun left() = if (y < hm.h) hm.w + FLOW_GAP else 0.0
        for (m in ms) {
            if (x > left() && x + m.w > hm.w + FLOW_GAP + colW) {
                y += rowH + STACK_GAP
                x = left()
                rowH = 0.0
            }
            NebbiaBlocks.emitBlock(m, x + m.w / 2, y + m.h / 2, out)
            x += m.w + FLOW_GAP
            rowH = max(rowH, m.h)
        }
        Result(out, NebbiaBlocks.hasTurned(hm))
    }

    private val columns = Composition { ctx ->
        val blocks = ctx.blocks
        val n = blocks.size
        if (n < 2 || n > 5 || blocks.any { b -> b.words.any { !it.cjk } }) return@Composition null
        val out = ArrayList<PlacedItem>()
        var x = 0.0
        blocks.indices.forEach { i ->
            val m = measure(ctx, i, 'v')
            NebbiaBlocks.emitBlock(m, x + m.w / 2, m.h / 2 + (i % 2) * 0.5, out)
            x += m.w + STACK_GAP
        }
        Result(out, 0)
    }

    private val orbit = Composition { ctx ->
        val blocks = ctx.blocks
        val h = ctx.h
        val n = blocks.size
        if (n < 4 || n > 7) return@Composition null
        val out = ArrayList<PlacedItem>()
        val hm = measure(ctx, h, 'h')
        NebbiaBlocks.emitBlock(hm, 0.0, 0.0, out)

        data class Rect(val x0: Double, val x1: Double, val y0: Double, val y1: Double)
        val rects = mutableListOf(Rect(-hm.w / 2, hm.w / 2, -hm.h / 2, hm.h / 2))
        fun sep(a: Rect, b: Rect) = maxOf(a.x0 - b.x1, b.x0 - a.x1, a.y0 - b.y1, b.y0 - a.y1)

        var ang = -Math.PI * 0.75
        var vRot = 0
        val base = hypot(hm.w, hm.h) / 2 + STACK_GAP
        for (i in 0 until n) {
            if (i == h) continue
            var r = base
            var a = ang
            var rect: Rect? = null
            var m = measure(ctx, i, 'h')
            var tries = 0
            while (tries < 600 && rect == null) {
                m = measure(ctx, i, if (abs(cos(a)) > 0.75) 'v' else 'h')
                val cx = cos(a) * r * 1.25
                val cy = sin(a) * r * 0.8
                val c = Rect(cx - m.w / 2, cx + m.w / 2, cy - m.h / 2, cy + m.h / 2)
                if (rects.all { sep(it, c) >= FLOW_GAP }) rect = c
                else {
                    a += 0.08
                    if (tries % 80 == 79) r += 0.5
                }
                tries++
            }
            if (rect == null) return@Composition null
            rects.add(rect)
            vRot += NebbiaBlocks.hasTurned(m)
            NebbiaBlocks.emitBlock(m, (rect.x0 + rect.x1) / 2, (rect.y0 + rect.y1) / 2, out)
            ang = a + 0.5
        }
        Result(out, vRot)
    }

    /** 全部构图，顺序与上游 `Object.keys(COMPOSITIONS)` 一致。 */
    val ALL: Map<String, Composition> = linkedMapOf(
        NebbiaLayouts.RIBBON to ribbon,
        NebbiaLayouts.LINES2 to lines2,
        NebbiaLayouts.LINES3 to lines3,
        NebbiaLayouts.CROSS to cross,
        NebbiaLayouts.PILLAR to pillar,
        NebbiaLayouts.HEADER to header,
        NebbiaLayouts.BADGE to badge,
        NebbiaLayouts.COLUMNS to columns,
        NebbiaLayouts.ORBIT to orbit,
    )

    /** 构图的额外偏好分（越小越常用）：十字、竖柱、刊头是商籁的招牌，多用；横条、两行最稳；环绕、徽章偶尔。 */
    val BIAS: Map<String, Double> = mapOf(
        NebbiaLayouts.RIBBON to 12.0,
        NebbiaLayouts.LINES2 to 10.0,
        NebbiaLayouts.LINES3 to 14.0,
        NebbiaLayouts.CROSS to 0.0,
        NebbiaLayouts.PILLAR to 1.0,
        NebbiaLayouts.HEADER to 1.0,
        NebbiaLayouts.BADGE to 4.0,
        NebbiaLayouts.COLUMNS to 2.0,
        NebbiaLayouts.ORBIT to 4.0,
    )

    val SIMPLE: Set<String> = setOf(NebbiaLayouts.RIBBON, NebbiaLayouts.LINES2, NebbiaLayouts.LINES3)
}
