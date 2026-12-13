package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.Block
import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.BlockWord
import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.PlacedItem
import dev.folia.domain.lyrics.nebbia.NebbiaBlocks.Role
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 上游 `src/components/visualizer/nebbia/nebbiaLayout.ts` 的移植：整首排版。
 *
 * 每句挑一个构图，再在屏上几个候选位置、几档字号里找一个不和「这句出现时还没消失的句子」重叠、字够大的地方。
 * 整首按时间顺序一次排完，结果只由歌词、时间和屏幕尺寸决定（seek、重建都一样）。
 *
 * 横竖屏的关键在这里，且完全按源码：
 *  - 字号 `Smin = max(26, H*0.065)`、`Smax = H*0.14` 只跟**屏高 H** 走，与宽度无关；
 *  - 边距 `mx = W*0.05`、`my = H*0.07` 分别按宽、高取；
 *  - 候选中心按 `fx*W`、`fy*H` 取，再 clamp 进边距内。
 * 所以横屏（H 小）字整体更小、竖向空间更紧，这不是「拉伸」，不能改成按宽度算字号。
 */
object NebbiaLayout {

    private const val LINGER_WEIGHT = 0.03

    private data class Box(val x0: Double, val x1: Double, val y0: Double, val y1: Double)

    private data class BBox(val x0: Double, val x1: Double, val y0: Double, val y1: Double) {
        val w: Double get() = x1 - x0
        val h: Double get() = y1 - y0
    }

    private data class Candidate(
        val score: Double,
        val name: String,
        val items: List<PlacedItem>,
        val bb: BBox,
        val s: Double,
        val cx: Double,
        val cy: Double,
        val box: Box,
    )

    private data class Placed(val box: Box, val until: Double, val fogAt: Double, val linger: Double)

    private fun bboxOf(items: List<PlacedItem>): BBox {
        var x0 = Double.POSITIVE_INFINITY
        var x1 = Double.NEGATIVE_INFINITY
        var y0 = Double.POSITIVE_INFINITY
        var y1 = Double.NEGATIVE_INFINITY
        for (it in items) {
            x0 = min(x0, it.x - it.s / 2)
            x1 = max(x1, it.x + it.s / 2)
            y0 = min(y0, it.y - it.s / 2)
            y1 = max(y1, it.y + it.s / 2)
        }
        return BBox(x0, x1, y0, y1)
    }

    private fun overlapArea(a: Box, b: Box): Double =
        max(0.0, min(a.x1, b.x1) - max(a.x0, b.x0)) * max(0.0, min(a.y1, b.y1) - max(a.y0, b.y0))

    /**
     * 排整首歌：每句一个数组，和 [NebbiaSourceLine.chars] 一一对应（空格也有位置，但不画）。
     *
     * @param visibleUntil 第 i 句擦痕完全被雾吞掉的时刻（秒）。
     * @param fogAt 第 i 句开始起雾的时刻（秒）。
     * @param lingerUntil 屏上还空着时第 i 句最多留到的时刻；null 表示不额外留。
     */
    fun layoutNebbiaSong(
        lines: List<NebbiaSourceLine>,
        width: Double,
        height: Double,
        params: NebbiaLayoutParams,
        strokes: NebbiaStrokeCount,
        visibleUntil: (Int) -> Double,
        fogAt: (Int) -> Double,
        lingerUntil: ((Int) -> Double)? = null,
    ): List<List<NebbiaCharPos>> {
        val w = width
        val h = height
        val jitter = params.jitter
        val layouts = params.layouts
        val fontScale = params.fontScale
        val mx = w * 0.05
        val my = h * 0.07
        val sMin = max(26.0, h * 0.065) * fontScale
        val sMax = h * 0.14 * fontScale

        val placed = ArrayList<Placed>()
        val recent = ArrayList<String>()
        var prev: Candidate? = null
        var titleBox: Box? = null

        fun pickWide(ctx: NebbiaCompositions.Context): NebbiaCompositions.Result {
            val one = NebbiaCompositions.ALL.getValue(NebbiaLayouts.RIBBON).place(ctx)!!
            val bb = bboxOf(one.items)
            val fits = min(sMax * 1.15, (w - mx * 2) * 0.8 / bb.w) >= sMin
            val fallback = if (fits) null else NebbiaCompositions.ALL.getValue(NebbiaLayouts.LINES2).place(ctx)
            return fallback ?: one
        }

        fun creditsCandidate(ctx: NebbiaCompositions.Context, kind: String): Candidate {
            val res = (if (kind == "title") null else NebbiaCompositions.ALL.getValue(NebbiaLayouts.RIBBON).place(ctx))
                ?: pickWide(ctx)
            val bb = bboxOf(res.items)
            val cap = if (kind == "title") sMax * 1.15 else sMax * 0.55
            val s = min(cap, min((w - mx * 2) * 0.8 / bb.w, h * 0.32 / bb.h))
            val bw = bb.w * s
            val bh = bb.h * s
            val cy = if (kind == "title" || titleBox == null) h * 0.42 else titleBox!!.y1 + bh / 2 + s * 0.6
            val box = Box(w / 2 - bw / 2, w / 2 + bw / 2, cy - bh / 2, cy + bh / 2)
            if (kind == "title") titleBox = box
            return Candidate(0.0, "ribbon", res.items, bb, s, w / 2, cy, box)
        }

        return lines.mapIndexed { li, line ->
            val chars = line.chars
            val rnd = NebbiaRandom.rng((NebbiaRandom.hashSeed(chars.joinToString("") { it.ch }) + li * 7919))
            val visible = chars.filter { it.ch.trim().isNotEmpty() }
            val fast = visible.isNotEmpty() && (line.end - line.t) / visible.size < 0.22
            val words = NebbiaBlocks.mergeWords(chars, line.words)
            if (words.isEmpty()) {
                return@mapIndexed chars.map { NebbiaCharPos(w / 2, h / 2, sMin, 0.0) }
            }
            val roles = NebbiaBlocks.assignRoles(chars, words)
            val roleScale = if (fast) NebbiaBlocks.ROLE_SCALE_FAST else NebbiaBlocks.ROLE_SCALE
            val busy = placed
                .filter { it.linger > line.t - 0.3 }
                .map {
                    val weight = when {
                        it.until <= line.t - 0.3 -> LINGER_WEIGHT
                        line.t <= it.fogAt -> 1.0
                        else -> 0.6 + 0.4 * clamp((it.until - line.t) / max(1e-3, it.until - it.fogAt))
                    }
                    it.box to weight
                }

            var best: Candidate? = line.credits?.let { creditsCandidate(creditsContext(line, chars, words, roleScale, strokes), it) }

            if (best == null) {
                for (maxBlocks in intArrayOf(5, 7)) {
                    val blocks = NebbiaBlocks.makeBlocks(chars, words, roles, roleScale, maxBlocks)
                    val heroIndex = blocks.indexOfFirst { it.role == Role.HERO }
                    val ctx = NebbiaCompositions.Context(blocks, max(0, heroIndex), chars, strokes)
                    for (name in NebbiaCompositions.ALL.keys) {
                        if (name !in layouts) continue
                        val res = NebbiaCompositions.ALL.getValue(name).place(ctx) ?: continue
                        if (res.items.isEmpty()) continue
                        val bb = bboxOf(res.items)
                        // 构图最多占半屏左右，给下一句留出地方
                        val maxH = h * (if (name == NebbiaLayouts.RIBBON) 0.28 else 0.5)
                        val maxW = (w - mx * 2) * (if (name in NebbiaCompositions.SIMPLE) 0.94 else 0.68)
                        val sFit = min(maxW / bb.w, min(maxH / bb.h, sMax))
                        if (sFit < sMin * 0.75) continue
                        // 字号也是候选：屏上挤的时候缩小一点换位置，不低于最小字号的 3/4
                        val sOptions = listOf(sFit, sFit * 0.8, sFit * 0.64, sFit * 0.5)
                            .filterIndexed { i, v -> i == 0 || v >= sMin * 0.75 }
                        for (s in sOptions) {
                            val bw = bb.w * s
                            val bh = bb.h * s
                            for (fx in doubleArrayOf(0.5, 0.3, 0.7)) {
                                for (fy in doubleArrayOf(0.25, 0.42, 0.58, 0.75)) {
                                    val cx = clamp(fx * w, mx + bw / 2, w - mx - bw / 2)
                                    val cy = clamp(fy * h, my + bh / 2, h - my - bh / 2)
                                    val box = Box(cx - bw / 2, cx + bw / 2, cy - bh / 2, cy + bh / 2)
                                    val pad = s * 0.3
                                    val padBox = Box(box.x0 - pad, box.x1 + pad, box.y0 - pad, box.y1 + pad)
                                    var score = 0.0
                                    for ((bBox, weight) in busy) {
                                        score += overlapArea(padBox, bBox) / (bw * bh) * 1000 * weight
                                    }
                                    score -= s / h * 100
                                    if (s < sMin) score += 40 + (sMin - s) / sMin * 200
                                    score += NebbiaCompositions.BIAS.getValue(name)
                                    // 转 90° 的拉丁词难读一点，少用；快的句子更少用竖的
                                    score += res.vRot * (if (fast) 10 else 4)
                                    if (fast && name !in NebbiaCompositions.SIMPLE) score += 6
                                    if (maxBlocks == 7 && blocks.size <= 5) score += 100
                                    // 别老是同一个构图、同一个位置；大致在视线中间
                                    val rep = recent.lastIndexOf(name)
                                    if (rep >= 0) score += listOf(18, 9, 4)[recent.size - 1 - rep]
                                    val previous = prev
                                    if (previous != null && abs(previous.cx - cx) < w * 0.08 && abs(previous.cy - cy) < h * 0.08) score += 8
                                    score += abs(cy - h * 0.5) / h * 8
                                    score += rnd() * 8
                                    val current = best
                                    if (current == null || score < current.score) {
                                        best = Candidate(score, name, res.items, bb, s, cx, cy, box)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 实在放不下（极长的一句）：三行，按屏幕能放下的字号居中
            if (best == null) {
                val blocks = NebbiaBlocks.makeBlocks(chars, words, roles, NebbiaBlocks.ROLE_SCALE_FAST, 9)
                val ctx = NebbiaCompositions.Context(blocks, 0, chars, strokes)
                val res = NebbiaCompositions.ALL.getValue(NebbiaLayouts.LINES3).place(ctx)
                    ?: NebbiaCompositions.ALL.getValue(NebbiaLayouts.LINES2).place(ctx)
                    ?: NebbiaCompositions.ALL.getValue(NebbiaLayouts.RIBBON).place(ctx)!!
                val bb = bboxOf(res.items)
                val s = min(sMax, min((w - mx * 2) / bb.w, (h - my * 2) / bb.h))
                best = Candidate(
                    0.0,
                    "lines3",
                    res.items,
                    bb,
                    s,
                    w / 2,
                    h / 2,
                    Box(w / 2 - bb.w * s / 2, w / 2 + bb.w * s / 2, h / 2 - bb.h * s / 2, h / 2 + bb.h * s / 2),
                )
            }

            val chosen: Candidate = best
            placed.add(
                Placed(
                    box = chosen.box,
                    until = visibleUntil(li),
                    fogAt = fogAt(li),
                    linger = max(visibleUntil(li), lingerUntil?.invoke(li) ?: 0.0),
                ),
            )
            recent.add(chosen.name)
            if (recent.size > 3) recent.removeAt(0)
            prev = chosen

            // 落到屏幕坐标，再加一点手写歪斜（幅度小，不至于撞到别的字）
            val bb = chosen.bb
            val s = chosen.s
            val cx = chosen.cx
            val cy = chosen.cy
            val tilt = (rnd() - 0.5) * 0.04 * jitter
            val byK = chosen.items.associateBy { it.k }
            var lastPos = NebbiaCharPos(cx, cy, s, 0.0)
            chars.indices.map { k ->
                val it = byK[k]
                if (it == null) {
                    NebbiaCharPos(lastPos.x, lastPos.y, lastPos.s, 0.0)
                } else {
                    val x = cx + (it.x - (bb.x0 + bb.x1) / 2) * s
                    val y0 = cy + (it.y - (bb.y0 + bb.y1) / 2) * s
                    val charScale = it.s * s * (1 + (rnd() - 0.5) * 0.08 * jitter)
                    lastPos = NebbiaCharPos(
                        x = x + (rnd() - 0.5) * s * 0.04 * jitter,
                        y = y0 + (x - cx) * tilt + (rnd() - 0.5) * s * 0.05 * jitter,
                        s = charScale,
                        rot = it.rot + (rnd() - 0.5) * 0.08 * jitter + tilt,
                    )
                    lastPos
                }
            }
        }
    }

    /** 片尾候选用的上下文：全部字作 support，最多 9 块（上游同）。 */
    private fun creditsContext(
        line: NebbiaSourceLine,
        chars: List<NebbiaChar>,
        words: List<List<Int>>,
        scale: Map<Role, Double>,
        strokes: NebbiaStrokeCount,
    ): NebbiaCompositions.Context {
        val blocks: List<Block> = NebbiaBlocks.makeBlocks(
            chars,
            words,
            words.map { Role.SUPPORT },
            NebbiaBlocks.ROLE_SCALE,
            9,
        )
        return NebbiaCompositions.Context(blocks, 0, chars, strokes)
    }

    private fun clamp(value: Double, min: Double = 0.0, max: Double = 1.0): Double =
        max(min, min(max, value))
}
