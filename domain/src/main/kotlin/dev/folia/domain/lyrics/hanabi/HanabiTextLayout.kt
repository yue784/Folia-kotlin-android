package dev.folia.domain.lyrics.hanabi

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * 上游 `hanabi/text/layout.ts` 的移植：排版（纯函数）。
 * 把逐字（字宽、所属词、词的字号倍率）按 9 种排法排进文字区，原点 = 文字区中心。
 */
object HanabiTextLayout {

    data class LayoutGlyphInput(
        val char: String,
        /** 字宽（字号的倍数）。 */
        val advance: Double,
        /** 空白（空格）：不画、不占包围盒。 */
        val blank: Boolean,
        /** 竖排时直立。 */
        val upright: Boolean,
        val word: Int,
    )

    data class LayoutWordInput(
        val start: Int,
        val end: Int,
        /** 不是实词（标点、符号、空白）。 */
        val blank: Boolean,
        /** 全是空白。 */
        val space: Boolean,
        /** 字号倍率。 */
        val scale: Double,
    )

    data class LayoutParams(
        val layout: TextLayout,
        val regionWidth: Double,
        val regionHeight: Double,
        val fontPx: Double,
        val tilt: Double,
        val seed: String,
        val tracking: Double,
        val wordGap: Double,
        val lineHeight: Double,
        val minAdvance: Double,
        val stairStep: Double,
        val padding: Double,
    )

    data class PlacedGlyph(
        val char: String,
        val x: Double,
        val y: Double,
        val size: Double,
        val advance: Double,
        val angle: Double,
        val rotation: Double,
        val boxW: Double,
        val boxH: Double,
        val row: Int,
        val word: Int,
        val blank: Boolean,
    )

    data class Bounds(val x: Double, val y: Double, val width: Double, val height: Double)

    data class TextPlacement(
        val glyphs: List<PlacedGlyph>,
        /** 行（横排）/ 列（竖排）/ 词块。 */
        val rows: List<List<Int>>,
        val fontPx: Double,
        val fit: Double,
        val bounds: Bounds,
        val vertical: Boolean,
    )

    // ─── 词的字号 ───────────────────────────────────────────────────────

    private val FUNCTION_WORDS: Set<String> = "的了在把是我你他她它们和与也就都着过吗呢吧啊呀哦被让给从向到这那之而又很のはがをにでともへやねよか".map { it.toString() }.toSet()
    private val MINOR_LATIN = setOf(
        "a", "an", "the", "of", "to", "in", "on", "at", "me", "my", "with", "and", "or", "is", "i", "you", "it", "by", "for",
    )

    /**
     * 上游 `wordScales`：重点词（最长的实词，一样长取靠后的）放大到 1 + 0.8 × emphasis，
     * 虚词缩小，标点小一号，其余按种子小幅浮动。
     */
    fun wordScalesWithText(
        texts: List<String>,
        words: List<LayoutWordInput>,
        emphasis: Double,
        seed: String,
    ): List<Double> {
        val rng = HanabiRandom.rng("$seed:word-scale")
        val e = clamp(emphasis, 0.0, 1.0)
        fun lengthOf(text: String) = text.codePointCount(0, text.length)
        fun minor(index: Int): Boolean {
            val word = words[index]
            val text = texts.getOrElse(index) { "" }
            return word.blank || (lengthOf(text) == 1 && text in FUNCTION_WORDS) || MINOR_LATIN.contains(text.lowercase())
        }
        var key = -1
        words.indices.forEach { index ->
            if (minor(index)) return@forEach
            if (key < 0 || lengthOf(texts.getOrElse(index) { "" }) >= lengthOf(texts.getOrElse(key) { "" })) key = index
        }
        val solid = words.count { !it.blank }
        return words.indices.map { index ->
            val jitter = rng()
            when {
                words[index].space -> 1.0
                words[index].blank -> 1 - 0.2 * e
                solid <= 1 -> 1.0
                index == key -> 1 + 0.8 * e
                minor(index) -> max(0.6, 1 - 0.32 * e)
                else -> 1 + (jitter - 0.5) * 0.45 * e
            }
        }
    }

    // ─── 排版 ───────────────────────────────────────────────────────────

    private val ROTATE_IN_VERTICAL = "ー—―─～〜…‥－-_=~".map { it.toString() }.toSet()

    private class Work(
        var x: Double,
        var y: Double,
        var size: Double,
        var advance: Double,
        var angle: Double = 0.0,
        var rotation: Double = 0.0,
        var boxW: Double = 0.0,
        var boxH: Double = 0.0,
        var row: Int = 0,
    )

    private class LayoutUnit(val glyphs: List<Int>, val space: Boolean, val length: Double, val thickness: Double)

    private fun rotate(x: Double, y: Double, angle: Double): Pair<Double, Double> {
        val c = cos(angle)
        val s = sin(angle)
        return (x * c - y * s) to (x * s + y * c)
    }

    /** 把词切成不可拆分的块：标点粘在前一个词上（行首不放标点）。 */
    private fun buildUnits(glyphs: List<LayoutGlyphInput>, words: List<LayoutWordInput>): List<Pair<List<Int>, Boolean>> {
        val units = ArrayList<Pair<MutableList<Int>, Boolean>>()
        words.forEachIndexed { index, word ->
            if (word.end <= word.start) return@forEachIndexed
            val last = units.lastOrNull()
            if (word.blank && !word.space && last != null && !last.second) {
                last.first += index
                return@forEachIndexed
            }
            units += ArrayList<Int>().apply { add(index) } to word.space
        }
        if (units.size > 1 && !units[0].second && units[0].first.all { words[it].blank }) {
            val first = units.removeAt(0)
            units[0].first.addAll(0, first.first)
        }
        return units.map { (wordIndices, space) ->
            val indices = ArrayList<Int>()
            wordIndices.forEach { index ->
                for (g in words[index].start until words[index].end) {
                    if (g < glyphs.size) indices += g
                }
            }
            indices to space
        }
    }

    /**
     * 把一串长度按顺序分成 k 段，使最长的一段最短（动态规划，块数很少）。
     */
    fun partitionRuns(
        units: List<Pair<Double, Boolean>>,
        gaps: List<Double>,
        k: Int,
        breakPenalty: List<Double>? = null,
    ): List<List<Int>> {
        val n = units.size
        if (n == 0) return emptyList()
        val parts = max(1, min(k, units.count { !it.second }.takeIf { it > 0 } ?: 1))
        fun spanLength(from: Int, to: Int): Double {
            var a = from
            var b = to
            while (a <= b && units[a].second) a += 1
            while (b >= a && units[b].second) b -= 1
            var total = 0.0
            for (i in a..b) total += units[i].first + (if (i > a) gaps[i] else 0.0)
            return total
        }
        val inf = Double.POSITIVE_INFINITY
        val best = Array(parts + 1) { DoubleArray(n + 1) { inf } }
        val cut = Array(parts + 1) { IntArray(n + 1) }
        best[0][0] = 0.0
        for (p in 1..parts) {
            for (j in 1..n) {
                for (i in p - 1 until j) {
                    if (best[p - 1][i] == inf) continue
                    var solid = false
                    for (u in i until j) if (!units[u].second) solid = true
                    if (!solid) continue
                    val value = max(best[p - 1][i], spanLength(i, j - 1) + (if (i > 0) breakPenalty?.getOrNull(i) ?: 0.0 else 0.0))
                    if (value < best[p][j] - 1e-9) {
                        best[p][j] = value
                        cut[p][j] = i
                    }
                }
            }
        }
        var p = parts
        while (p > 1 && best[p][n] == inf) p -= 1
        val runs = ArrayList<List<Int>>()
        var j = n
        for (q in p downTo 1) {
            val i = cut[q][j]
            runs.add(0, (i until j).toList())
            j = i
        }
        return runs
    }

    fun layoutText(
        glyphInputs: List<LayoutGlyphInput>,
        words: List<LayoutWordInput>,
        params: LayoutParams,
    ): TextPlacement {
        val layout = params.layout
        val w = params.regionWidth
        val h = params.regionHeight
        val fontPx = params.fontPx
        val rng = HanabiRandom.rng("${params.seed}:layout")
        val vertical = layout == TextLayout.VERTICAL || layout == TextLayout.VERTICAL_SPLIT
        val count = glyphInputs.size
        val sizes = glyphInputs.map { fontPx * (words.getOrNull(it.word)?.scale ?: 1.0) }
        val turned = glyphInputs.map { glyph ->
            vertical && (!glyph.upright || ROTATE_IN_VERTICAL.contains(glyph.char))
        }
        val along = glyphInputs.mapIndexed { index, glyph ->
            val size = sizes[index]
            when {
                glyph.blank -> glyph.advance * size
                vertical && !turned[index] -> size * (1 + params.tracking * 0.6)
                else -> (max(glyph.advance, if (vertical) 0.0 else params.minAdvance) + params.tracking) * size
            }
        }
        val work = glyphInputs.indices.map { index ->
            Work(0.0, 0.0, sizes[index], along[index])
        }
        val unitList = buildUnits(glyphInputs, words)
        val units = unitList.map { (glyphIndices, space) ->
            LayoutUnit(
                glyphs = glyphIndices,
                space = space,
                length = glyphIndices.sumOf { along[it] },
                thickness = glyphIndices.maxOfOrNull { if (glyphInputs[it].blank) 0.0 else sizes[it] } ?: fontPx,
            )
        }
        val gaps = units.mapIndexed { index, unit ->
            if (index > 0 && !unit.space && !units[index - 1].space) params.wordGap * fontPx else 0.0
        }
        val penalties = units.map { unit ->
            val first = glyphInputs.getOrNull(unit.glyphs.firstOrNull() ?: 0)?.char ?: ""
            if (Regex("^[぀-ゟ゠-ヿー、。，．！？]").containsMatchIn(first)) fontPx * 1.2 else 0.0
        }
        val rows = ArrayList<List<Int>?>(4)

        /** 在行坐标系里排一段：s = 沿行位置，n = 法向偏移。 */
        fun flow(
            unitIndices: List<Int>,
            rowIndex: Int,
            place: (glyph: Int, s: Double, n: Double) -> Unit,
        ): Pair<Double, Double> {
            var a = 0
            var b = unitIndices.size - 1
            while (a <= b && units[unitIndices[a]].space) a += 1
            while (b >= a && units[unitIndices[b]].space) b -= 1
            val thick = unitIndices.maxOfOrNull { if (units[it].space) 0.0 else units[it].thickness }?.takeIf { it > 0 } ?: fontPx
            var s = 0.0
            val members = ArrayList<Int>()
            for (k in unitIndices.indices) {
                val unit = units[unitIndices[k]]
                val outside = k < a || k > b
                if (k > a && k <= b) s += gaps[unitIndices[k]]
                var wordStart = -1
                var stepIndex = 0
                unit.glyphs.forEach { glyph ->
                    val size = sizes[glyph]
                    val advance = if (outside) 0.0 else along[glyph]
                    val word = glyphInputs[glyph].word
                    if (word != wordStart) {
                        wordStart = word
                        stepIndex = 0
                    }
                    val settle = if (vertical) 0.0 else (thick - size) * 0.42
                    val stair = if (glyphInputs[glyph].blank) 0.0 else -params.stairStep * size * (stepIndex % 3)
                    if (!glyphInputs[glyph].blank) stepIndex += 1
                    work[glyph].row = rowIndex
                    work[glyph].advance = advance
                    place(glyph, s + advance / 2, settle + stair)
                    s += advance
                    members += glyph
                }
            }
            if (rowIndex >= rows.size) {
                while (rows.size <= rowIndex) rows += null
            }
            rows[rowIndex] = members
            return s to thick
        }

        fun runLength(unitIndices: List<Int>): Double {
            var a = 0
            var b = unitIndices.size - 1
            while (a <= b && units[unitIndices[a]].space) a += 1
            while (b >= a && units[unitIndices[b]].space) b -= 1
            var total = 0.0
            for (k in a..b) total += units[unitIndices[k]].length + (if (k > a) gaps[unitIndices[k]] else 0.0)
            return total
        }

        fun runThickness(unitIndices: List<Int>): Double =
            unitIndices.maxOfOrNull { if (units[it].space) 0.0 else units[it].thickness }?.takeIf { it > 0 } ?: fontPx

        fun chooseRuns(kMin: Int, kMax: Int, main: Double, cross: Double, pitch: Double): List<List<Int>> {
            var bestRuns: List<List<Int>> = emptyList()
            var bestFit = -1.0
            for (k in kMin..kMax) {
                val runs = partitionRuns(units.map { it.length to it.space }, gaps, k, penalties)
                if (runs.size < min(k, kMin)) continue
                val longest = max(runs.maxOfOrNull { runLength(it) } ?: 1.0, 1.0)
                val across = runs.sumOf { runThickness(it) * pitch }
                val fit = min(1.0, min(main / longest, cross / across))
                if (fit > bestFit * 1.08 || bestRuns.isEmpty()) {
                    bestFit = fit
                    bestRuns = runs
                }
                if (fit >= 1) break
            }
            return bestRuns
        }

        val solidUnits = units.count { !it.space }

        fun chunkUnits(): List<List<Int>> {
            val chunks = ArrayList<MutableList<Int>>()
            units.forEachIndexed { index, unit ->
                if (unit.space) return@forEachIndexed
                val last = chunks.lastOrNull()
                val text = unit.glyphs.joinToString("") { glyphInputs[it].char }
                val kana = unit.glyphs.size == 1 && Regex("^[぀-ゟ゠-ヿー]$").containsMatchIn(text)
                val lastLength = last?.sumOf { units[it].glyphs.size } ?: 0
                if (last != null && kana && lastLength < 5) last += index else chunks += mutableListOf(index)
            }
            return chunks
        }

        when (layout) {
            TextLayout.CENTER, TextLayout.LEFT, TextLayout.RIGHT, TextLayout.STAGGER, TextLayout.DIAGONAL -> {
                var kMin = 1
                var kMax = if (layout == TextLayout.DIAGONAL) 2 else 3
                if (layout == TextLayout.STAGGER) {
                    // 上游 text/layout.ts:377-381：kMax 也要按字数收敛，
                    // 否则三四个字的短句会多分一行，阶梯的左右交错就散了。
                    kMin = min(solidUnits, if (solidUnits >= 5) 3 else 2)
                    kMax = min(solidUnits, 3)
                    kMin = max(1, kMin)
                    kMax = max(kMin, kMax)
                }
                val slope = if (layout == TextLayout.DIAGONAL) {
                    -min(0.42, max(0.2, atan2(h * 0.7, w)))
                } else 0.0
                val runs = chooseRuns(kMin, kMax, if (layout == TextLayout.DIAGONAL) w * 0.95 else w, h, params.lineHeight)
                val pitchFactor = if (layout == TextLayout.STAGGER) params.lineHeight * 0.94 else params.lineHeight
                var cursorY = 0.0
                val lengths = runs.map { runLength(it) }
                val longest = max(lengths.maxOrNull() ?: 1.0, 1.0)
                val staggerAmp = fontPx * (0.9 + rng() * 0.6)
                runs.forEachIndexed { rowIndex, run ->
                    val thick = runThickness(run)
                    if (rowIndex > 0) cursorY += thick * pitchFactor * 0.5
                    val length = lengths[rowIndex]
                    val x0 = when (layout) {
                        TextLayout.LEFT -> 0.0
                        TextLayout.RIGHT -> -length
                        TextLayout.STAGGER -> {
                            val room = max(0.0, (longest - length) / 2)
                            val side = if (rowIndex % 2 == 0) -1 else 1
                            -length / 2 + side * max(staggerAmp, room * 0.9) * (if (runs.size == 1) 0.0 else 1.0)
                        }
                        else -> -length / 2
                    }
                    val rowY = cursorY
                    val half = x0 + length / 2
                    flow(run, rowIndex) { glyph, s, n ->
                        if (layout == TextLayout.DIAGONAL) {
                            val x = x0 + s
                            val item = work[glyph]
                            item.x = x
                            item.y = rowY + n + (x - half) * tan(slope)
                            item.row = rowIndex
                            item.advance /= cos(slope)
                            item.angle = slope
                            item.rotation = slope * 0.3
                        } else {
                            val item = work[glyph]
                            item.x = x0 + s
                            item.y = rowY + n
                            item.row = rowIndex
                        }
                    }
                    cursorY += thick * pitchFactor * 0.5
                }
            }

            TextLayout.ARC -> {
                val runs = chooseRuns(1, 2, w * 0.95, h, params.lineHeight)
                val lengths = runs.map { runLength(it) }
                val longest = max(lengths.maxOrNull() ?: 1.0, 1.0)
                val radius0 = max(longest / 1.3, w * 0.62)
                var depth = 0.0
                runs.forEachIndexed { rowIndex, run ->
                    val thick = runThickness(run)
                    if (rowIndex > 0) depth += thick * params.lineHeight * 0.5
                    val radius = max(radius0 - depth, longest / 2.6)
                    val length = lengths[rowIndex]
                    val centerY = radius0
                    flow(run, rowIndex) { glyph, s, n ->
                        val a = (s - length / 2) / radius
                        val r = radius - n
                        val item = work[glyph]
                        item.x = r * sin(a)
                        item.y = centerY - r * cos(a)
                        item.angle = a
                        item.rotation = a
                    }
                    depth += thick * params.lineHeight * 0.5
                }
            }

            TextLayout.VERTICAL -> {
                val runs = chooseRuns(1, 4, h, w, params.lineHeight)
                var cursorX = 0.0
                runs.forEachIndexed { columnIndex, run ->
                    val thick = runThickness(run)
                    if (columnIndex > 0) cursorX -= thick * params.lineHeight * 0.5
                    val colX = cursorX
                    flow(run, columnIndex) { glyph, s, n ->
                        val item = work[glyph]
                        item.x = colX - n
                        item.y = s
                        item.angle = Math.PI / 2
                        item.rotation = if (turned[glyph]) Math.PI / 2 else 0.0
                    }
                    cursorX -= thick * params.lineHeight * 0.5
                }
            }

            TextLayout.VERTICAL_SPLIT -> {
                val chunks = chunkUnits()
                val lengths = chunks.map { runLength(it) }
                fun estimate(groups: Int): Double {
                    val per = ceil(chunks.size.toDouble() / groups).toInt().coerceAtLeast(1)
                    return max(1.0, (0 until groups).maxOfOrNull { g ->
                        lengths.subList(g * per, min((g + 1) * per, lengths.size)).sumOf { it * 0.6 }
                    } ?: 1.0)
                }
                var groups = 1
                while (groups < 3 && estimate(groups) > h && chunks.size > groups * 2) groups += 1
                val per = ceil(chunks.size.toDouble() / groups).toInt().coerceAtLeast(1)
                var cursorX = 0.0
                var runIndex = 0
                for (g in 0 until groups) {
                    val members = chunks.subList(g * per, min((g + 1) * per, chunks.size))
                    val memberLengths = lengths.subList(g * per, min((g + 1) * per, lengths.size))
                    if (members.isEmpty()) continue
                    val thick = members.maxOfOrNull { runThickness(it) } ?: fontPx
                    val pitch = thick * params.lineHeight
                    if (g > 0) cursorX -= pitch * 1.1
                    val tops = ArrayList<Double>()
                    val ends = ArrayList<Double>()
                    members.forEachIndexed { k, chunk ->
                        val side = if (k % 2 == 0) 0.5 else -0.5
                        var top = 0.0
                        if (k >= 1) top = max(top, tops[k - 1] + memberLengths[k - 1] * 0.5)
                        if (k >= 2) top = max(top, ends[k - 2] + fontPx * 0.2)
                        tops += top
                        ends += top + memberLengths[k]
                        val colX = cursorX + side * pitch * (if (members.size > 1) 1.0 else 0.0) - pitch * 0.5
                        flow(chunk, runIndex) { glyph, s, n ->
                            val item = work[glyph]
                            item.x = colX - n
                            item.y = top + s
                            item.angle = Math.PI / 2
                            item.rotation = if (turned[glyph]) Math.PI / 2 else 0.0
                        }
                        runIndex += 1
                    }
                    cursorX -= pitch
                }
            }

            TextLayout.SCATTER -> {
                val chunks = chunkUnits()
                val pad = params.padding * fontPx
                val extra = chunks.map { 0.8 + rng() * 0.5 }
                val rotations = chunks.map { (rng() - 0.5) * 0.16 }
                val gapsAfter = chunks.map { fontPx * (0.35 + rng() * 0.8) }
                val jitterRand = chunks.map { rng() * 2 - 1 }
                val dims = chunks.mapIndexed { k, chunk ->
                    val w0 = runLength(chunk) * extra[k] + pad * 2
                    val h0 = runThickness(chunk) * extra[k] * (1.12 + params.stairStep * 4) + pad * 2
                    val c = abs(cos(rotations[k]))
                    val s = abs(sin(rotations[k]))
                    listOf(w0, h0, w0 * c + h0 * s, w0 * s + h0 * c)
                }
                val n = chunks.size
                var bestRows: List<List<Int>> = emptyList()
                var bestScore = -Double.MAX_VALUE
                for (r in 1..min(4, n)) {
                    val rowsOf = partitionRuns(
                        dims.map { it[2] to false },
                        dims.indices.map { k -> if (k > 0) gapsAfter[k - 1] else 0.0 },
                        r,
                    )
                    val widths = rowsOf.map { row -> row.sumOf { k -> dims[k][2] } + row.drop(1).sumOf { k -> gapsAfter[k - 1] } }
                    val heights = rowsOf.map { row -> (row.maxOfOrNull { k -> dims[k][3] } ?: 0.0) * 1.5 }
                    val fit = min(1.0, min(w / max(widths.maxOrNull() ?: 1.0, 1e-6), h / max(heights.sum(), 1e-6)))
                    val score = fit + (if (n >= 3 && rowsOf.size >= 2) 0.08 else 0.0) +
                        (if (rowsOf.size == min(3, n)) 0.04 else 0.0)
                    if (score > bestScore) {
                        bestScore = score
                        bestRows = rowsOf
                    }
                }
                val rowHeights = bestRows.map { row -> row.maxOfOrNull { k -> dims[k][3] } ?: 0.0 }
                val widths = bestRows.map { row -> row.sumOf { k -> dims[k][2] } + row.drop(1).sumOf { k -> gapsAfter[k - 1] } }
                val widest = max(widths.maxOrNull() ?: 1.0, 1.0)
                var cursorY = 0.0
                bestRows.forEachIndexed { r, row ->
                    val rowH = rowHeights[r]
                    val jitter = rowH * 0.22
                    if (r > 0) cursorY += rowHeights[r - 1] / 2 + rowH / 2 + (rowHeights[r - 1] * 0.22 + jitter) + fontPx * 0.1
                    val slack = max(0.0, widest - widths[r])
                    var cursorX = -widths[r] / 2 + (rng() - 0.5) * (slack + fontPx * 1.2) * (if (bestRows.size > 1) 1.0 else 0.0)
                    row.forEachIndexed { i, k ->
                        if (i > 0) cursorX += gapsAfter[k - 1]
                        val d = dims[k]
                        val cx = cursorX + d[2] / 2
                        val cy = cursorY + jitterRand[k] * (jitter + (rowH - d[3]) * 0.5)
                        cursorX += d[2]
                        val chunk = chunks[k]
                        val length = runLength(chunk) * extra[k]
                        val angle = rotations[k]
                        flow(chunk, k) { glyph, s, nOffset ->
                            val item = work[glyph]
                            val local = rotate(s * extra[k] - length / 2, nOffset * extra[k], angle)
                            item.x = cx + local.first
                            item.y = cy + local.second
                            item.angle = angle
                            item.rotation = angle
                            item.size = sizes[glyph] * extra[k]
                            item.advance *= extra[k]
                        }
                    }
                }
            }
        }

        if (layout == TextLayout.SCATTER || layout == TextLayout.VERTICAL_SPLIT) {
            // 空白字（词块之外的空格）落在前一个字的位置，不占地方。
            units.forEach { unit ->
                if (!unit.space) return@forEach
                unit.glyphs.forEach { glyph ->
                    val prev = work[max(0, glyph - 1)]
                    val item = work[glyph]
                    item.x = prev.x
                    item.y = prev.y
                    item.angle = prev.angle
                    item.rotation = prev.rotation
                    item.advance = 0.0
                    item.row = prev.row
                }
            }
        }

        // 字框（在字自身转角坐标系里）。
        work.forEachIndexed { index, item ->
            val verticalUpright = vertical && !turned[index]
            item.boxW = when {
                verticalUpright -> item.size * 1.12
                layout == TextLayout.DIAGONAL -> max(item.advance * cos(item.angle), 0.01)
                else -> max(item.advance, 0.01)
            }
            item.boxH = if (verticalUpright) max(item.advance, 0.01) else item.size * 1.12
        }

        // 整组倾斜。
        if (params.tilt != 0.0) {
            work.forEach { item ->
                val p = rotate(item.x, item.y, params.tilt)
                item.x = p.first
                item.y = p.second
                item.angle += params.tilt
                item.rotation += params.tilt
            }
        }

        fun measure(): DoubleArray {
            var minX = Double.POSITIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            work.forEachIndexed { index, item ->
                if (glyphInputs[index].blank) return@forEachIndexed
                val pad = params.padding * item.size
                val hw = item.boxW / 2 + pad
                val hh = item.boxH / 2 + pad
                val c = abs(cos(item.rotation))
                val s = abs(sin(item.rotation))
                val ex = hw * c + hh * s
                val ey = hw * s + hh * c
                minX = min(minX, item.x - ex)
                maxX = max(maxX, item.x + ex)
                minY = min(minY, item.y - ey)
                maxY = max(maxY, item.y + ey)
            }
            if (!minX.isFinite()) return doubleArrayOf(0.0, 0.0, 0.0, 0.0)
            return doubleArrayOf(minX, minY, maxX, maxY)
        }

        var box = measure()
        val fit = min(1.0, min(w / max(1e-6, box[2] - box[0]), h / max(1e-6, box[3] - box[1])))
        if (fit < 1) {
            work.forEach { item ->
                item.x *= fit
                item.y *= fit
                item.size *= fit
                item.advance *= fit
                item.boxW *= fit
                item.boxH *= fit
            }
            box = measure()
        }
        val shiftX = when (layout) {
            TextLayout.LEFT -> -w / 2 - box[0]
            TextLayout.RIGHT -> w / 2 - box[2]
            else -> -(box[0] + box[2]) / 2
        }
        val shiftY = -(box[1] + box[3]) / 2
        work.forEach { item ->
            item.x += shiftX
            item.y += shiftY
        }

        val placed = work.mapIndexed { index, item ->
            PlacedGlyph(
                char = glyphInputs[index].char,
                x = item.x,
                y = item.y,
                size = item.size,
                advance = item.advance,
                angle = item.angle,
                rotation = item.rotation,
                boxW = item.boxW,
                boxH = item.boxH,
                row = item.row,
                word = glyphInputs[index].word,
                blank = glyphInputs[index].blank,
            )
        }
        return TextPlacement(
            glyphs = placed,
            rows = rows.filterNotNull().map { run -> run.filter { it < count } },
            fontPx = fontPx * fit,
            fit = fit,
            bounds = Bounds(box[0] + shiftX, box[1] + shiftY, box[2] - box[0], box[3] - box[1]),
            vertical = vertical,
        )
    }
}
