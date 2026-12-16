package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.LyricGraphemeTiming.GraphemeTiming
import dev.folia.domain.lyrics.LyricGraphemeTiming
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.hanabi.BlockStyle
import dev.folia.domain.lyrics.hanabi.EnterFx
import dev.folia.domain.lyrics.hanabi.ExitFx
import dev.folia.domain.lyrics.hanabi.HanabiAnimations
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.hanabi.HanabiPalette
import dev.folia.domain.lyrics.hanabi.HanabiRandom
import dev.folia.domain.lyrics.hanabi.HanabiTextLayout
import dev.folia.domain.lyrics.hanabi.HanabiWordSegmentation
import dev.folia.domain.lyrics.hanabi.HanabiWipeMask
import dev.folia.domain.lyrics.hanabi.SingFx
import dev.folia.domain.lyrics.hanabi.TextSpec
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 上游 `text/lyricText.ts` 的移植：一行歌词 → 逐字精灵（字 + 描边 + 硬阴影 + 特效层）与字底色块。
 * 入场 / 被唱强调 / 退场三段全由 t 决定；[anchors] 给装饰件与烟花跟随每个字。
 *
 * 坐标单位是物理像素：调用方按 GL 表面尺寸构造，排版、字格、色块都直接用像素，
 * 画的时候只乘一层场景矩阵，不再二次缩放。
 */
class HanabiText(
    private val width: Double,
    private val height: Double,
    private val regionWidth: Double,
    private val regionHeight: Double,
    private val spec: TextSpec,
    private val palette: HanabiPalette,
    private val line: HanabiLine,
    private val seed: String,
    private val enterAt: Double,
    private val exitAt: Double,
    private val exitDuration: Double,
    motion: Double,
    private val blockOpacity: Double,
    private val keyword: HanabiColor.Keywords?,
    private val fontScale: Double,
    private val typeface: android.graphics.Typeface? = null,
) {

    /**
     * 这一行的私有字形纹理：只有 GL 线程能碰。
     *
     * 排版、时间轴、包围盒、逐字位置全都不依赖它，所以 [HanabiText] 可以在后台线程先建好，
     * 等这一行快要上屏时再由渲染线程一次性栅格 + 上传。
     *
     * 一行一张，行不可见时随 [release] 删掉——不与别的行共用图集，也就不会出现
     * 「别的行把图集挤爆 → 整张重建 → 这一行的 UV 失效 → 字消失只剩色块」。
     */
    private var rowGlyphs: HanabiRowGlyphs? = null
    private var rowTypeface: android.graphics.Typeface? = null
    private var rowReady = false

    /** 一个字在某一时刻的位置（给装饰件、烟花与歌词跟随）。 */
    class Anchor(
        val char: String,
        val x: Double,
        val y: Double,
        val size: Double,
        val sungAt: Double,
        val sungEnd: Double,
        val landedAt: Double,
        val alpha: Double,
        val blank: Boolean,
    )

    private val motion = max(0.0, motion)

    // ─── 字、词与时间 ───
    private val timeline: List<GraphemeTiming> = buildTimeline(line)
    private val chars = timeline.map { it.char }
    private val words = lineWords(line, chars.size)
    private val scales = HanabiTextLayout.wordScalesWithText(
        texts = words.map { it.text },
        words = words.map { HanabiTextLayout.LayoutWordInput(it.start, it.end, it.blank, it.space, 1.0) },
        emphasis = spec.emphasis,
        seed = seed,
    )
    private val glyphWord = IntArray(chars.size).also { arr ->
        words.forEachIndexed { index, word ->
            for (g in word.start until min(word.end, arr.size)) arr[g] = index
        }
    }
    /** 与上游 `createGlyphMeasure(font, weight)` 一致：用实际字体按 100px 量宽度，再除回 em。 */
    private val measurePaint: android.graphics.Paint? = typeface?.let { tf ->
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).also {
            it.typeface = tf
            it.textSize = 100f
        }
    }
    private val measureCache = HashMap<String, Double>()

    private val inputs = chars.mapIndexed { index, char ->
        HanabiTextLayout.LayoutGlyphInput(
            char = char,
            advance = measure(char),
            blank = char.trim().isEmpty(),
            upright = isUpright(char),
            word = glyphWord[index],
        )
    }
    private val blockParams = blockLayoutParams(spec.block, spec.hardShadow)
    private val placement = HanabiTextLayout.layoutText(
        glyphInputs = inputs,
        words = words.mapIndexed { index, w ->
            HanabiTextLayout.LayoutWordInput(w.start, w.end, w.blank, w.space, scales[index])
        },
        params = HanabiTextLayout.LayoutParams(
            layout = spec.layout,
            regionWidth = regionWidth,
            regionHeight = regionHeight,
            fontPx = spec.heroSize * min(width, height) * fontScale,
            tilt = spec.tilt,
            seed = seed,
            tracking = blockParams.tracking,
            wordGap = blockParams.wordGap,
            lineHeight = blockParams.lineHeight,
            minAdvance = blockParams.minAdvance,
            stairStep = blockParams.stairStep,
            padding = blockParams.padding,
        ),
    )
    private val placed = placement.glyphs
    private val centerX = placement.bounds.x + placement.bounds.width / 2
    private val centerY = placement.bounds.y + placement.bounds.height / 2
    val fontPx: Double = placement.fontPx
    val bounds: HanabiTextLayout.Bounds = placement.bounds

    private val visibleIndices = placed.indices.filter { !placed[it].blank }
    private val visibleCount = visibleIndices.size
    /** scramble 入场的乱码字表（按行文本选假名池或拉丁池），与上游 `pickScrambleChars(..., 14, rng("$seed:scramble"))` 一致。 */
    private val scrambleChars: List<String> =
        if (spec.enter == EnterFx.SCRAMBLE) pickScrambleChars(line.text, 14, HanabiRandom.rng("$seed:scramble")) else emptyList()
    private val scrambleSize: Double = placed.filter { !it.blank }.maxOfOrNull { it.size } ?: 0.0
    private val rngText = HanabiRandom.rng("$seed:text")
    private val rngBlocks = HanabiRandom.rng("$seed:blocks")
    private val enter: HanabiAnimations.EnterSchedule
    private val exit: HanabiAnimations.ExitSchedule

    init {
        val orderRanks = HanabiAnimations.enterOrder(spec.enter, visibleCount, rngText)
        val enterRanks = IntArray(chars.size) { -1 }
        visibleIndices.forEachIndexed { ordinal, index -> enterRanks[index] = orderRanks[ordinal] }
        val firstSung = visibleIndices.minOfOrNull { timeline[it].startMs / 1000.0 } ?: Double.POSITIVE_INFINITY
        val deadline = if (firstSung.isFinite()) firstSung else line.start
        enter = HanabiAnimations.scheduleEnter(spec.enter, enterRanks, enterAt, spec.stagger, deadline)
        val exitShuffle = if (spec.exit == ExitFx.SCATTER || spec.exit == ExitFx.DISSOLVE) {
            HanabiAnimations.enterOrder(EnterFx.SCRAMBLE, visibleCount, HanabiRandom.rng("$seed:exit-order"))
        } else {
            IntArray(visibleCount) { it }
        }
        val exitRanks = IntArray(chars.size) { -1 }
        visibleIndices.forEachIndexed { ordinal, index -> exitRanks[index] = exitShuffle[ordinal] }
        exit = HanabiAnimations.scheduleExit(exitRanks, exitAt, exitDuration)
    }

    // ─── 色块 ───
    private class BlockPiece(
        val style: BlockStyle,
        var x: Double,
        var y: Double,
        var angle: Double,
        var length: Double,
        var thickness: Double,
        var unit: Double,
        var enterStart: Double,
        var enterDur: Double,
        var exitStart: Double,
        var exitEnd: Double,
        val rand: DoubleArray,
        val color: Int,
        val color2: Int,
        val slide: Int = 0,
        val offset: Double = 0.0,
        val glyphIndex: Int = -1,
        val lag: Double = 0.0,
        /** double 的背片（上游 `parts[0]`，用 color2 着色）。 */
        val back: Boolean = false,
        /** 弧形排的 band：中心折线（沿行方向的变化点），逐帧重画用。 */
        val curvedPoints: List<RunFrame.Point>? = null,
    )

    private val blockPieces = ArrayList<BlockPiece>(64)
    private val underColor = HashMap<Int, Int>()

    init {
        buildBlocks()
    }

    private fun colorAt(index: Int): Int {
        val colors = palette.blocks.ifEmpty { listOf(palette.accent) }
        return colors[((index % colors.size) + colors.size) % colors.size]
    }

    private fun secondColor(index: Int): Int {
        val colors = palette.blocks.ifEmpty { listOf(palette.accent) }
        return if (colors.size > 1) colorAt(index + 1) else darken(colorAt(index), 0.35)
    }

    private fun rand4(rng: () -> Double) = doubleArrayOf(rng(), rng(), rng(), rng())

    private fun buildBlocks() {
        val style = spec.block
        if (style == BlockStyle.NONE) return
        val perGlyph = style == BlockStyle.TILE || style == BlockStyle.CIRCLE ||
            style == BlockStyle.STAIR || style == BlockStyle.MARKER
        // 阶梯：同一行同一个词里，每块都向下延伸到最低那个字的底边。
        val stairDrop = HashMap<Int, Double>()
        if (style == BlockStyle.STAIR) {
            val groups = LinkedHashMap<String, MutableList<Int>>()
            placed.forEachIndexed { index, glyph ->
                if (glyph.blank) return@forEachIndexed
                groups.getOrPut("${glyph.row}:${glyph.word}") { ArrayList() }.add(index)
            }
            groups.values.forEach { indices ->
                val first = placed[indices.first()]
                val nx = -sin(first.angle)
                val ny = cos(first.angle)
                val bottoms = indices.map { index ->
                    val g = placed[index]
                    (g.x - first.x) * nx + (g.y - first.y) * ny + g.size * 0.56
                }
                val lowest = bottoms.max()
                indices.forEachIndexed { k, index -> stairDrop[index] = lowest - bottoms[k] }
            }
        }
        if (perGlyph) {
            var ordinal = 0
            placed.forEachIndexed { index, glyph ->
                if (glyph.blank || !enter.start[index].isFinite()) return@forEachIndexed
                val color = if (style == BlockStyle.MARKER) colorAt(glyph.word) else colorAt(ordinal)
                ordinal += 1
                val arrival = enter.duration * HanabiAnimations.enterArrival(spec.enter)
                val baseStart = enter.start[index] + arrival
                val start = if (style == BlockStyle.MARKER) baseStart else baseStart - 0.05
                val dur = if (style == BlockStyle.MARKER) 0.28 else 0.34
                underColor[index] = color
                val size = glyph.size
                when (style) {
                    BlockStyle.TILE, BlockStyle.CIRCLE -> blockPieces += BlockPiece(
                        style, glyph.x, glyph.y, glyph.rotation, glyph.boxW, glyph.boxH, size,
                        start, dur, exit.start[index], exit.end[index],
                        rand4(rngBlocks), color, secondColor(ordinal),
                    )
                    BlockStyle.STAIR -> {
                        val h = size * 1.12
                        val depth = size * 0.3 + (stairDrop[index] ?: 0.0)
                        val nx = -sin(glyph.angle)
                        val ny = cos(glyph.angle)
                        blockPieces += BlockPiece(
                            style, glyph.x + nx * (h / 2 + depth), glyph.y + ny * (h / 2 + depth),
                            glyph.angle, glyph.advance, h + depth, size,
                            start, dur, exit.start[index], exit.end[index],
                            rand4(rngBlocks), color, secondColor(ordinal), glyphIndex = index,
                        )
                    }
                    BlockStyle.MARKER -> {
                        val l = glyph.advance + size * 0.08
                        blockPieces += BlockPiece(
                            style, glyph.x - cos(glyph.angle) * l / 2, glyph.y - sin(glyph.angle) * l / 2,
                            glyph.angle, l, size * 0.5, size,
                            start, dur, exit.start[index], exit.end[index],
                            rand4(rngBlocks), color, secondColor(ordinal), glyphIndex = index,
                        )
                    }
                    else -> Unit
                }
            }
        }
        val perWord = style == BlockStyle.SLANT || style == BlockStyle.DOUBLE || style == BlockStyle.PILL ||
            style == BlockStyle.SPLIT || style == BlockStyle.TICKET
        if (perWord) {
            val groups = ArrayList<MutableList<Int>>()
            placed.forEachIndexed { index, glyph ->
                if (glyph.blank) return@forEachIndexed
                val punct = words.getOrNull(glyph.word)?.blank ?: false
                val last = groups.lastOrNull()
                val lastGlyph = last?.let { placed[it.last()] }
                if (last != null && lastGlyph != null && lastGlyph.row == glyph.row &&
                    (lastGlyph.word == glyph.word || punct)
                ) {
                    last.add(index)
                    return@forEachIndexed
                }
                groups.add(mutableListOf(index))
            }
            groups.forEachIndexed { ordinal, indices ->
                val frame = runFrame(placed, indices, fontPx * (if (style == BlockStyle.PILL) 0.26 else 0.2), fontPx * 0.1) ?: return@forEachIndexed
                val arrival = enter.duration * HanabiAnimations.enterArrival(spec.enter)
                val first = indices.map { enter.start[it] }.filter { it.isFinite() }.minOrNull()?.plus(arrival) ?: return@forEachIndexed
                val last = indices.map { enter.start[it] }.filter { it.isFinite() }.maxOrNull()?.plus(arrival) ?: first
                val exitStart = indices.map { exit.start[it] }.filter { it.isFinite() }.minOrNull() ?: exitAt
                val exitEnd = indices.map { exit.end[it] }.filter { it.isFinite() }.maxOrNull() ?: (exitAt + exitDuration)
                val color = colorAt(ordinal)
                val color2 = secondColor(ordinal)
                indices.forEach { underColor[it] = color }
                val sweep = style == BlockStyle.SLANT || style == BlockStyle.DOUBLE
                val baseX = if (sweep) frame.cx - cos(frame.angle) * frame.length / 2 else frame.cx
                val baseY = if (sweep) frame.cy - sin(frame.angle) * frame.length / 2 else frame.cy
                val timingStart = first - 0.08
                val timingDur = if (sweep) last - first + 0.42 else 0.44
                when (style) {
                    BlockStyle.SPLIT -> {
                        blockPieces += BlockPiece(
                            style, baseX, baseY, frame.angle, frame.length, frame.thickness, frame.thickness / 1.3,
                            timingStart, timingDur, exitStart, exitEnd,
                            rand4(rngBlocks), color, color2, slide = -1,
                        )
                        blockPieces += BlockPiece(
                            style, baseX, baseY, frame.angle, frame.length, frame.thickness, frame.thickness / 1.3,
                            timingStart, timingDur, exitStart, exitEnd,
                            rand4(rngBlocks), color, color2, slide = 1,
                        )
                    }
                    BlockStyle.DOUBLE -> {
                        val off = frame.thickness * 0.13
                        blockPieces += BlockPiece(
                            style, baseX, baseY, frame.angle, frame.length, frame.thickness, frame.thickness / 1.3,
                            timingStart, timingDur, exitStart, exitEnd,
                            rand4(rngBlocks), color, color2, offset = off, lag = 0.09, back = true,
                        )
                        blockPieces += BlockPiece(
                            style, baseX, baseY, frame.angle, frame.length, frame.thickness, frame.thickness / 1.3,
                            timingStart, timingDur, exitStart, exitEnd,
                            rand4(rngBlocks), color, color2,
                        )
                    }
                    else -> blockPieces += BlockPiece(
                        style, baseX, baseY, frame.angle, frame.length, frame.thickness, frame.thickness / 1.3,
                        timingStart, timingDur, exitStart, exitEnd,
                        rand4(rngBlocks), color, color2,
                    )
                }
            }
        }
        if (style == BlockStyle.BAND || style == BlockStyle.OUTLINE) {
            placement.rows.forEachIndexed { rowIndex, row ->
                val padL = fontPx * (if (style == BlockStyle.BAND) 0.32 else 0.26)
                val padT = fontPx * (if (style == BlockStyle.BAND) 0.12 else 0.16)
                val frame = runFrame(placed, row, padL, padT) ?: return@forEachIndexed
                val arrival = enter.duration * HanabiAnimations.enterArrival(spec.enter)
                val first = row.map { enter.start[it] }.filter { it.isFinite() }.minOrNull()?.plus(arrival) ?: return@forEachIndexed
                val last = row.map { enter.start[it] }.filter { it.isFinite() }.maxOrNull()?.plus(arrival) ?: first
                val exitStart = row.map { exit.start[it] }.filter { it.isFinite() }.minOrNull() ?: exitAt
                val exitEnd = row.map { exit.end[it] }.filter { it.isFinite() }.maxOrNull() ?: (exitAt + exitDuration)
                val color = colorAt(rowIndex)
                row.forEach { if (!placed[it].blank) underColor[it] = color }
                if (style == BlockStyle.BAND && frame.curved) {
                    // 弧形排：色带沿中心折线画一段 [a, b]（上游 `piece.redraw`）。
                    blockPieces += BlockPiece(
                        style, 0.0, 0.0, 0.0, frame.length, frame.thickness, frame.thickness / 1.3,
                        first - 0.1, last - first + 0.45, exitStart, exitEnd,
                        rand4(rngBlocks), color, secondColor(rowIndex),
                        curvedPoints = frame.points,
                    )
                    return@forEachIndexed
                }
                blockPieces += BlockPiece(
                    style,
                    if (style == BlockStyle.BAND) frame.cx - cos(frame.angle) * frame.length / 2 else frame.cx,
                    if (style == BlockStyle.BAND) frame.cy - sin(frame.angle) * frame.length / 2 else frame.cy,
                    frame.angle, frame.length, frame.thickness, frame.thickness / 1.3,
                    first - 0.1, last - first + 0.45, exitStart, exitEnd,
                    rand4(rngBlocks), color, secondColor(rowIndex),
                )
            }
        }
    }

    // ─── 字精灵 ───
    private class Rig(
        val index: Int,
        val char: String,
        val x: Double,
        val y: Double,
        val size: Double,
        val rotation: Double,
        val angle: Double,
        val tint: Int,
        val sungTint: Int,
        val flashTint: Int,
        val backTint: Int,
        val shadowTint: Int,
        val outlineTint: Int,
        val enterStart: Double,
        val landed: Double,
        val exitStart: Double,
        val exitEnd: Double,
        val sungAt: Double,
        val sungEnd: Double,
        val ctx: HanabiAnimations.FxContext,
        val rand: DoubleArray,
    ) {
        var fill: HanabiRowGlyphs.Entry? = null
        var fat: HanabiRowGlyphs.Entry? = null
        var glow: HanabiRowGlyphs.Entry? = null
        val pose = HanabiAnimations.Pose()
        val sing = HanabiAnimations.Sing()
        val shadowPose = HanabiAnimations.Pose()
        var visible = false
    }

    private val baseInk = if (spec.block == BlockStyle.NONE || spec.block == BlockStyle.OUTLINE || spec.block == BlockStyle.MARKER) {
        palette.paper
    } else {
        palette.ink
    }
    private val firstBlock = palette.blocks.firstOrNull() ?: palette.accent
    private val backdrop = HanabiColor.backdropOf(palette)
    private val needFx = spec.enter == EnterFx.GLITCH || spec.enter == EnterFx.ZOOM ||
        spec.enter == EnterFx.SPLIT || spec.exit == ExitFx.DISSOLVE
    private val halvesKind = if (spec.enter == EnterFx.SPLIT) (if (placement.vertical) "tb" else "lr") else null

    private val rigs: List<Rig> = visibleIndices.mapIndexed { ordinal, index ->
        val glyph = placed[index]
        val wordText = words.getOrNull(glyph.word)?.text ?: glyph.char
        val kw = keyword?.of(wordText) ?: keyword?.of(glyph.char)
        val under = underColor[index]
        val colors = HanabiColor.glyphColors(palette, kw ?: baseInk, under ?: backdrop)
        val outlineTint = if (colors.ink == palette.paper || under == palette.paper) firstBlock else palette.paper
        val shadowTint = when {
            under != null -> darken(under, 0.42)
            spec.outline && outlineTint == firstBlock -> palette.blocks.getOrNull(1) ?: darken(firstBlock, 0.45)
            else -> firstBlock
        }
        Rig(
            index, glyph.char, glyph.x, glyph.y, glyph.size, glyph.rotation, glyph.angle,
            colors.ink, colors.sung, colors.flash, colors.back, shadowTint, outlineTint,
            enter.start[index], enter.landed[index], exit.start[index], exit.end[index],
            timeline[index].startMs / 1000.0, timeline[index].endMs / 1000.0,
            HanabiAnimations.FxContext(
                index = ordinal, count = visibleCount,
                rand = doubleArrayOf(0.0, 0.0, 0.0, 0.0),
                toCenterX = (centerX - glyph.x) / max(1.0, glyph.size),
                toCenterY = (centerY - glyph.y) / max(1.0, glyph.size),
                dirX = cos(glyph.angle), dirY = sin(glyph.angle), time = 0.0,
                motion = motion,
                slideDistance = (max(regionWidth, regionHeight) * 0.8) / max(1.0, placement.fontPx) + 3,
            ),
            rand4(rngText),
        ).also { rig -> rig.ctx.rand[0] = rig.rand[0]; rig.ctx.rand[1] = rig.rand[1]; rig.ctx.rand[2] = rig.rand[2]; rig.ctx.rand[3] = rig.rand[3] }
    }

    /** stamp：每个词第一个字砸下的时刻整组震动。 */
    private val impacts: DoubleArray = if (spec.enter == EnterFx.STAMP) {
        val seen = HashSet<Int>()
        rigs.mapNotNull { rig ->
            val word = placed[rig.index].word
            if (seen.add(word)) rig.enterStart + enter.duration * HanabiAnimations.STAMP_IMPACT else null
        }.toDoubleArray()
    } else {
        DoubleArray(0)
    }
    private val shakeAmplitude = placement.fontPx * 0.05 * motion

    private class Underline(
        val members: List<Rig>,
        val x: Double,
        val y: Double,
        val angle: Double,
        val length: Double,
        val thick: Double,
        val from: Double,
        val to: Double,
        val color: Int,
    )

    private val underlines = ArrayList<Underline>()
    private var wipeFirst = Double.POSITIVE_INFINITY
    private var wipeLast = Double.NEGATIVE_INFINITY

    init {
        if (spec.sing == SingFx.UNDERLINE) {
            val groups = LinkedHashMap<Int, MutableList<Int>>()
            rigs.forEach { rig ->
                val glyph = placed[rig.index]
                val list = groups.getOrPut(glyph.word) { ArrayList() }
                if (list.isEmpty() || placed[list.first()].row == glyph.row) list.add(rig.index)
            }
            groups.values.forEach { indices ->
                val frame = runFrame(placed, indices, 0.0, 0.0) ?: return@forEach
                val members = indices.mapNotNull { idx -> rigs.firstOrNull { it.index == idx } }
                if (members.isEmpty()) return@forEach
                val nx = -sin(frame.angle)
                val ny = cos(frame.angle)
                val avg = members.sumOf { it.size } / members.size
                val thick = max(3.0, avg * 0.15)
                val offset = frame.thickness / 2 + thick * 0.4
                underlines += Underline(
                    members,
                    frame.cx - cos(frame.angle) * frame.length / 2 + nx * offset,
                    frame.cy - sin(frame.angle) * frame.length / 2 + ny * offset,
                    frame.angle, frame.length, thick,
                    members.minOf { it.sungAt }, members.maxOf { it.sungEnd },
                    members.first().sungTint,
                )
            }
        }
        rigs.forEach {
            wipeFirst = min(wipeFirst, it.enterStart)
            wipeLast = max(wipeLast, it.landed)
        }
    }

    private var entriesReady = false

    /** 绑定字体（GL 线程）：换字体等于换一整套字形，纹理作废重建。 */
    fun bindTypeface(typeface: android.graphics.Typeface) {
        if (rowTypeface === typeface) return
        rowTypeface = typeface
        rowGlyphs?.release()
        rowGlyphs = null
        rowReady = false
    }

    /**
     * 把这一行的字一次性栅格进私有纹理（GL 线程）。
     *
     * 返回是否真的做了事：渲染器每帧只让它做一行，避免切场景时卡一帧。
     * 容量实在放不下（超长行 + 三个变体）时退到只有正文——宁可少一层描边，也不能让整行字消失。
     */
    fun prepare(): Boolean {
        val typeface = rowTypeface ?: return false
        if (rowReady) return false
        val row = rowGlyphs ?: HanabiRowGlyphs(typeface).also { rowGlyphs = it }
        val needs = ArrayList<HanabiRowGlyphs.Need>(rigs.size * 2)
        for (rig in rigs) {
            needs += HanabiRowGlyphs.Need(rig.char, rig.size, 0)
            if (spec.outline || spec.hardShadow) needs += HanabiRowGlyphs.Need(rig.char, rig.size, 1)
            if (spec.sing == SingFx.GLOW) needs += HanabiRowGlyphs.Need(rig.char, rig.size, 2)
        }
        if (scrambleChars.isNotEmpty() && scrambleSize > 0) {
            for (ch in scrambleChars) {
                needs += HanabiRowGlyphs.Need(ch, scrambleSize, 0)
                if (spec.outline || spec.hardShadow) needs += HanabiRowGlyphs.Need(ch, scrambleSize, 1)
            }
        }
        val uploaded = row.upload(needs) ||
            (needs.any { it.variant != 0 } && row.upload(needs.filter { it.variant == 0 }))
        if (!uploaded) return false
        for (rig in rigs) {
            rig.fill = row.entry(rig.char, rig.size, 0)
            rig.fat = if (spec.outline || spec.hardShadow) row.entry(rig.char, rig.size, 1) else null
            rig.glow = if (spec.sing == SingFx.GLOW) row.entry(rig.char, rig.size, 2) else null
        }
        entriesReady = true
        rowReady = true
        return true
    }

    /** 这一行不再需要显示：释放它的纹理（GL 线程）。 */
    fun release() {
        rowGlyphs?.release()
        rowGlyphs = null
        rowReady = false
        entriesReady = false
        for (rig in rigs) {
            rig.fill = null
            rig.fat = null
            rig.glow = null
        }
    }

    /** 这一行的字形纹理；没准备好时为 0。 */
    val glyphTexture: Int get() = rowGlyphs?.texture ?: 0

    private val scratchEnter = HanabiAnimations.Pose()
    private val scratchExit = HanabiAnimations.Pose()

    private fun evaluate(rig: Rig, time: Double, lag: Double, out: HanabiAnimations.Pose, singOut: HanabiAnimations.Sing?): Boolean {
        val t = time - lag
        if (!(t >= rig.enterStart) || t >= rig.exitEnd) {
            out.reset()
            out.alpha = 0.0
            singOut?.reset()
            return false
        }
        rig.ctx.time = t - rig.enterStart
        HanabiAnimations.enterPose(spec.enter, (t - rig.enterStart) / max(1e-3, enter.duration), rig.ctx, scratchEnter)
        rig.ctx.time = t - rig.exitStart
        val span = rig.exitEnd - rig.exitStart
        HanabiAnimations.exitPose(spec.exit, if (span > 0) (t - rig.exitStart) / span else 0.0, rig.ctx, scratchExit)
        HanabiAnimations.combine(scratchEnter, scratchExit, out)
        if (singOut != null) {
            if (t >= rig.landed) {
                HanabiAnimations.singPose(spec.sing, t - rig.sungAt, rig.sungEnd - rig.sungAt, rig.rand[3], motion, singOut)
            } else {
                singOut.reset()
            }
        }
        return out.alpha > 0.002
    }

    private var evaluatedAt = Double.NaN
    private var shakeX = 0.0
    private var shakeY = 0.0

    private fun evaluateAll(time: Double) {
        if (time == evaluatedAt) return
        evaluatedAt = time
        val shake = if (impacts.isNotEmpty()) HanabiAnimations.stampShake(time, impacts, shakeAmplitude) else doubleArrayOf(0.0, 0.0)
        shakeX = shake[0]
        shakeY = shake[1]
        rigs.forEach { rig -> rig.visible = evaluate(rig, time, 0.0, rig.pose, rig.sing) }
    }

    /** scramble 入场时当前姿态下实际显示的字形条目（原字 / 乱码字）。 */
    private fun entryFor(rig: Rig, variant: Int): HanabiRowGlyphs.Entry? {
        val fill = rig.fill ?: return null
        val base = when (variant) {
            0 -> fill
            1 -> rig.fat ?: fill
            else -> rig.glow
        }
        val scramble = rig.pose.scramble
        if (scramble < 0 || scrambleChars.isEmpty()) return base
        val ch = scrambleChars[scramble % scrambleChars.size]
        return rowGlyphs?.entry(ch, scrambleSize, variant) ?: base
    }

    // ─── 绘制 ───

    fun draw(time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        prepare()
        val atlasTexture = rowGlyphs?.texture ?: 0
        evaluateAll(time)
        val inner = matrix.then(HanabiMatrix.translate(shakeX, shakeY))
        // wipe 的多边形蒙版（上游 lyricText.ts 的 wipeMask）：每个可见字一块沿基线显露的矩形，
        // 整组字层（阴影/描边/光晕/特效/正文）都裁进这张蒙版里。入场结束后撤掉蒙版。
        val wipeClips: HashMap<Int, DoubleArray>? =
            if (spec.enter == EnterFx.WIPE && wipeActive(time)) {
                val map = HashMap<Int, DoubleArray>(rigs.size)
                for (rig in rigs) {
                    if (!rig.visible) continue
                    val pose = rig.pose
                    val glyph = placed[rig.index]
                    val local = HanabiWipeMask.maskQuad(
                        cx = rig.x + pose.dx * rig.size,
                        cy = rig.y + pose.dy * rig.size,
                        angle = rig.angle,
                        advance = glyph.advance,
                        size = rig.size,
                        reveal = pose.reveal,
                    ) ?: continue
                    val screen = DoubleArray(8)
                    for (i in 0 until 4) {
                        val wx = local[i * 2]
                        val wy = local[i * 2 + 1]
                        screen[i * 2] = inner.applyX(wx, wy)
                        screen[i * 2 + 1] = inner.applyY(wx, wy)
                    }
                    map[rig.index] = screen
                }
                map
            } else {
                null
            }
        drawBlocks(time, batch, inner)
        batch.blend(false)

        // 与上游五层容器一致：所有阴影 → 所有描边 → 所有辉光（加色）→ 所有特效 → 所有正文。
        // 逐字交错会让后一个字的阴影/描边压住前一个字的正文。
        if (spec.hardShadow) {
            for (rig in rigs) {
                val pose = rig.pose
                if (pose.alpha <= 0.002) continue
                if (rig.fill == null) continue
                val entry = entryFor(rig, 1) ?: continue
                val size = rig.size
                evaluate(rig, time, 0.045, rig.shadowPose, null)
                val lagged = rig.shadowPose
                val attach = if (pose.split > 0.001 && halvesKind != null) 1 - HanabiAnimations.clamp01(pose.split * 3) else 1.0
                if (attach <= 0.01) continue
                val lx = rig.x + (lagged.dx + rig.sing.dx) * size + 0.07 * size
                val ly = rig.y + (lagged.dy + rig.sing.dy) * size + 0.085 * size
                val base = size / entry.px
                emitGlyph(
                    batch, inner, atlasTexture, entry, lx, ly,
                    rig.rotation + lagged.rotation + rig.sing.rotation,
                    entry.cell / 2 * base * lagged.scaleX * rig.sing.scale * rig.sing.scaleX,
                    entry.cell / 2 * base * lagged.scaleY * rig.sing.scale * rig.sing.scaleY,
                    lagged.skew, min(pose.alpha, lagged.alpha) * attach, rig.shadowTint,
                    entry.u0, entry.v0, entry.u1, entry.v1, pose.reveal,
                    wipeClips?.get(rig.index),
                )
            }
        }
        if (spec.outline) {
            for (rig in rigs) {
                val pose = rig.pose
                val sing = rig.sing
                if (pose.alpha <= 0.002) continue
                if (rig.fill == null) continue
                val entry = entryFor(rig, 1) ?: continue
                val attach = if (pose.split > 0.001 && halvesKind != null) 1 - HanabiAnimations.clamp01(pose.split * 3) else 1.0
                if (attach <= 0.01) continue
                val size = rig.size
                val base = size / entry.px
                val x = rig.x + (pose.dx + sing.dx) * size
                val y = rig.y + (pose.dy + sing.dy) * size
                val rotation = rig.rotation + pose.rotation + sing.rotation
                emitGlyph(
                    batch, inner, atlasTexture, entry, x, y, rotation,
                    entry.cell / 2 * base * pose.scaleX * sing.scale * sing.scaleX,
                    entry.cell / 2 * base * pose.scaleY * sing.scale * sing.scaleY,
                    pose.skew, pose.alpha * attach, rig.outlineTint,
                    entry.u0, entry.v0, entry.u1, entry.v1, pose.reveal,
                    wipeClips?.get(rig.index),
                )
            }
        }
        var haloDrawn = false
        for (rig in rigs) {
            val pose = rig.pose
            val sing = rig.sing
            if (pose.alpha <= 0.002 || sing.glow <= 0.01) continue
            val entry = rig.glow ?: continue
            val size = rig.size
            val base = size / entry.px
            val x = rig.x + (pose.dx + sing.dx) * size
            val y = rig.y + (pose.dy + sing.dy) * size
            val rotation = rig.rotation + pose.rotation + sing.rotation
            val k = 1 + 0.14 * sing.glow
            if (!haloDrawn) { batch.blend(true); haloDrawn = true }
            emitGlyph(
                batch, inner, atlasTexture, entry, x, y, rotation,
                entry.cell / 2 * base * pose.scaleX * sing.scale * sing.scaleX * k,
                entry.cell / 2 * base * pose.scaleY * sing.scale * sing.scaleY * k,
                0.0, pose.alpha * sing.glow * 0.95, palette.glow,
                entry.u0, entry.v0, entry.u1, entry.v1, pose.reveal,
                wipeClips?.get(rig.index),
            )
        }
        if (haloDrawn) batch.blend(false)

        // 特效层：rgbSplit / blur 是叠加在正文上的重影，正文本身仍然要画。
        for (rig in rigs) {
            val pose = rig.pose
            val sing = rig.sing
            if (pose.alpha <= 0.002) continue
            if (rig.fill == null) continue
            val fill = entryFor(rig, 0) ?: continue
            val size = rig.size
            val base = size / fill.px
            val x = rig.x + (pose.dx + sing.dx) * size
            val y = rig.y + (pose.dy + sing.dy) * size
            val rotation = rig.rotation + pose.rotation + sing.rotation
            val sx = base * pose.scaleX * sing.scale * sing.scaleX
            val sy = base * pose.scaleY * sing.scale * sing.scaleY
            var tint = HanabiColor.mix(rig.tint, rig.sungTint, sing.color)
            tint = HanabiColor.mix(tint, rig.flashTint, sing.flash)
            if (pose.backside) tint = rig.backTint
            if (needFx && pose.rgbSplit > 0.001) {
                batch.blend(true)
                val d = pose.rgbSplit * size
                emitGlyph(batch, inner, atlasTexture, fill, x - d, y, rotation, sx * fill.cell / 2, sy * fill.cell / 2, pose.skew, pose.alpha * 0.9, 0xff2850, fill.u0, fill.v0, fill.u1, fill.v1, pose.reveal, wipeClips?.get(rig.index))
                emitGlyph(batch, inner, atlasTexture, fill, x + d, y + d * 0.2, rotation, sx * fill.cell / 2, sy * fill.cell / 2, pose.skew, pose.alpha * 0.9, 0x20e8ff, fill.u0, fill.v0, fill.u1, fill.v1, pose.reveal, wipeClips?.get(rig.index))
                batch.blend(false)
            }
            if (needFx && pose.blur > 0.01) {
                val k1 = 1 + 0.16 * pose.blur
                val k2 = 1 + 0.38 * pose.blur
                emitGlyph(batch, inner, atlasTexture, fill, x, y, rotation, sx * fill.cell / 2 * k1, sy * fill.cell / 2 * k1, pose.skew, pose.alpha * 0.4 * pose.blur, tint, fill.u0, fill.v0, fill.u1, fill.v1, 1.0, wipeClips?.get(rig.index))
                emitGlyph(batch, inner, atlasTexture, fill, x, y, rotation, sx * fill.cell / 2 * k2, sy * fill.cell / 2 * k2, pose.skew, pose.alpha * 0.22 * pose.blur, tint, fill.u0, fill.v0, fill.u1, fill.v1, 1.0, wipeClips?.get(rig.index))
            }
            if (pose.split > 0.001 && halvesKind != null) {
                val sep = pose.split
                val c = cos(rotation)
                val s = sin(rotation)
                val ax = if (halvesKind == "lr") -1.3 * sep else -0.45 * sep
                val ay = if (halvesKind == "lr") -0.45 * sep else -1.3 * sep
                val dx = (ax * c - ay * s) * size
                val dy = (ax * s + ay * c) * size
                val midU = (fill.u0 + fill.u1) / 2
                val midV = (fill.v0 + fill.v1) / 2
                val fullHalfW = sx * fill.cell / 2
                val fullHalfH = sy * fill.cell / 2
                val halfHalfW = fullHalfW / 2
                if (halvesKind == "lr") {
                    val offX = c * fullHalfW / 2
                    val offY = s * fullHalfW / 2
                    emitGlyph(batch, inner, atlasTexture, fill, x + dx - offX, y + dy - offY, rotation, halfHalfW, fullHalfH, pose.skew, pose.alpha, tint, fill.u0, fill.v0, midU, fill.v1, pose.reveal, wipeClips?.get(rig.index))
                    emitGlyph(batch, inner, atlasTexture, fill, x - dx + offX, y - dy + offY, rotation, halfHalfW, fullHalfH, pose.skew, pose.alpha, tint, midU, fill.v0, fill.u1, fill.v1, pose.reveal, wipeClips?.get(rig.index))
                } else {
                    val offX = -s * fullHalfH / 2
                    val offY = c * fullHalfH / 2
                    emitGlyph(batch, inner, atlasTexture, fill, x + dx - offX, y + dy - offY, rotation, fullHalfW, fullHalfH / 2, pose.skew, pose.alpha, tint, fill.u0, fill.v0, fill.u1, midV, pose.reveal, wipeClips?.get(rig.index))
                    emitGlyph(batch, inner, atlasTexture, fill, x - dx + offX, y - dy + offY, rotation, fullHalfW, fullHalfH / 2, pose.skew, pose.alpha, tint, fill.u0, midV, fill.u1, fill.v1, pose.reveal, wipeClips?.get(rig.index))
                }
            }
        }

        // 正文层（splitting 时 alpha 为 0，只由两半显示）。
        for (rig in rigs) {
            val pose = rig.pose
            val sing = rig.sing
            if (pose.alpha <= 0.002) continue
            if (rig.fill == null) continue
            val fill = entryFor(rig, 0) ?: continue
            val splitting = pose.split > 0.001 && halvesKind != null
            if (splitting) continue
            val size = rig.size
            val base = size / fill.px
            val x = rig.x + (pose.dx + sing.dx) * size
            val y = rig.y + (pose.dy + sing.dy) * size
            val rotation = rig.rotation + pose.rotation + sing.rotation
            val sx = base * pose.scaleX * sing.scale * sing.scaleX
            val sy = base * pose.scaleY * sing.scale * sing.scaleY
            var tint = HanabiColor.mix(rig.tint, rig.sungTint, sing.color)
            tint = HanabiColor.mix(tint, rig.flashTint, sing.flash)
            if (pose.backside) tint = rig.backTint
            emitGlyph(batch, inner, atlasTexture, fill, x, y, rotation, sx * fill.cell / 2, sy * fill.cell / 2, pose.skew, pose.alpha, tint, fill.u0, fill.v0, fill.u1, fill.v1, pose.reveal, wipeClips?.get(rig.index))
        }

        if (spec.enter == EnterFx.TYPE) drawTypeCursor(time, batch, inner)

        // underline：随唱的进度伸长，唱完从词首收起。
        for (line in underlines) {
            val landed = line.members.all { time >= it.landed }
            val grow = HanabiAnimations.clamp01((time - line.from) / max(0.12, line.to - line.from))
            val retract = HanabiAnimations.clamp01((time - line.to - 0.12) / 0.28)
            val head = 1 - (1 - grow) * (1 - grow) * (1 - grow)
            val tail = retract * retract * retract
            val alpha = line.members.fold(1.0) { m, rig -> min(m, if (rig.pose.alpha > 0) rig.pose.alpha else 0.0) }
            if (!landed || time < line.from || head <= tail || alpha <= 0.002) continue
            val len = line.length * (head - tail)
            val thick = line.thick * (1 + 0.5 * (1 - HanabiAnimations.clamp01((time - line.from) / 0.12)))
            val tx = cos(line.angle)
            val ty = sin(line.angle)
            val sx = line.x + tx * line.length * tail
            val sy = line.y + ty * line.length * tail
            val ex = sx + tx * len
            val ey = sy + ty * len
            val nx = -ty * thick / 2
            val ny = tx * thick / 2
            val xs = doubleArrayOf(sx + nx, ex + nx, ex - nx, sx - nx)
            val ys = doubleArrayOf(sy + ny, ey + ny, ey - ny, sy - ny)
            polyLocal(batch, inner, 0.0, 0.0, 0.0, xs, ys, 1.0, 1.0,
                colorR(line.color), colorG(line.color), colorB(line.color), alpha.toFloat())
        }
    }

    private fun drawTypeCursor(time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (rigs.isEmpty()) return
        var current: Rig? = null
        for (rig in rigs) {
            if (time >= rig.enterStart && (current == null || rig.enterStart >= current.enterStart)) current = rig
        }
        val lastLanded = rigs.maxOf { it.landed }
        val typing = time < lastLanded
        val visibleFrom = enterAt - 0.25
        val exitFrom = rigs.minOf { it.exitStart }
        val hideAt = min(lastLanded + 1.2, exitFrom)
        val blinkOn = typing || (Math.floor((time - lastLanded) / 0.28).toInt() % 2 == 0)
        val target = current ?: rigs.first()
        if (time < visibleFrom || time >= hideAt || !blinkOn) return
        val glyph = placed[target.index]
        val tx = cos(target.angle)
        val ty = sin(target.angle)
        val side = if (current != null) 1.0 else -1.0
        val offset = (glyph.advance / 2 + target.size * 0.1) * side
        val cx = target.x + tx * offset
        val cy = target.y + ty * offset
        val w = max(2.0, target.size * 0.09) / 2
        val h = target.size * 0.95 / 2
        val xs = doubleArrayOf(-w, w, w, -w)
        val ys = doubleArrayOf(-h, -h, h, h)
        polyLocal(batch, matrix, cx, cy, target.angle, xs, ys, 1.0, 1.0,
            colorR(palette.accent), colorG(palette.accent), colorB(palette.accent), 1f)
    }

    private fun emitGlyph(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        texture: Int,
        entry: HanabiRowGlyphs.Entry,
        x: Double, y: Double, rotation: Double,
        halfW: Double, halfH: Double, skew: Double, alpha: Double, tint: Int,
        u0: Float, v0: Float, u1: Float, v1: Float, reveal: Double,
        clip: DoubleArray? = null,
    ) {
        if (alpha <= 0.002 || halfW <= 0 || halfH <= 0) return
        if (clip != null) {
            // wipe：上游把整组字层挂在一张多边形蒙版上，字格按完整尺寸画、由蒙版决定露出多少。
            // 把带 UV 的字格四边形裁进该字的蒙版（凸四边形），再以三角扇提交。
            val c = cos(rotation)
            val s = sin(rotation)
            val lx = doubleArrayOf(-halfW, halfW, halfW, -halfW)
            val ly = doubleArrayOf(-halfH, -halfH, halfH, halfH)
            val xs = DoubleArray(4)
            val ys = DoubleArray(4)
            for (i in 0..3) {
                val px = lx[i] + skew * ly[i]
                val py = ly[i]
                val wx = x + px * c - py * s
                val wy = y + px * s + py * c
                xs[i] = matrix.applyX(wx, wy)
                ys[i] = matrix.applyY(wx, wy)
            }
            val qu = floatArrayOf(u0, u1, u1, u0)
            val qv = floatArrayOf(v0, v0, v1, v1)
            val clipped = HanabiWipeMask.clipQuad(xs, ys, qu, qv, clip) ?: return
            batch.texturedPoly(
                texture, clipped.xs, clipped.ys, clipped.us, clipped.vs,
                colorR(tint), colorG(tint), colorB(tint), alpha.toFloat(),
            )
            return
        }
        val rv = reveal.coerceIn(0.0, 1.0)
        if (rv <= 0.001) return
        val c = cos(rotation)
        val s = sin(rotation)
        // 兼容没有蒙版时的局部裁剪：reveal=1 时与整格完全一致。
        val left = -halfW
        val right = -halfW + 2 * halfW * rv
        val midX = (left + right) / 2
        val halfVisible = (right - left) / 2
        val lx = doubleArrayOf(midX - halfVisible, midX + halfVisible, midX + halfVisible, midX - halfVisible)
        val ly = doubleArrayOf(-halfH, -halfH, halfH, halfH)
        val xs = DoubleArray(4)
        val ys = DoubleArray(4)
        for (i in 0..3) {
            val px = lx[i] + skew * ly[i]
            val py = ly[i]
            val wx = x + px * c - py * s
            val wy = y + px * s + py * c
            xs[i] = matrix.applyX(wx, wy)
            ys[i] = matrix.applyY(wx, wy)
        }
        val uu = if (rv >= 1.0) u1 else (u0 + (u1 - u0) * rv).toFloat()
        batch.quadPoints(texture, xs, ys, u0, v0, uu, v1, colorR(tint), colorG(tint), colorB(tint), alpha.toFloat())
    }

    // ─── 色块绘制 ───

    private fun drawBlocks(time: Double, batch: HanabiBatch, matrix: HanabiMatrix) {
        if (blockPieces.isEmpty() || blockOpacity <= 0.002) return
        val opacity = HanabiAnimations.clamp01(blockOpacity)
        for (piece in blockPieces) {
            val t = time - piece.lag
            if (t < piece.enterStart || t >= piece.exitEnd) continue
            val q = HanabiAnimations.clamp01((t - piece.enterStart) / max(1e-3, piece.enterDur))
            val xq = if (piece.exitEnd > piece.exitStart) {
                HanabiAnimations.clamp01((t - piece.exitStart) / (piece.exitEnd - piece.exitStart))
            } else {
                0.0
            }
            var sclX = 1.0
            var sclY = 1.0
            var rot = 0.0
            var alpha = 1.0
            var dx = 0.0
            var dy = 0.0
            var a = 0.0
            var b = 1.0
            when (piece.style) {
                BlockStyle.TILE -> {
                    val s = easeOutBack(q, 2.2)
                    sclX = s; sclY = s
                    rot = (piece.rand[0] - 0.5) * 0.6 * (1 - easeOutCubic(q))
                    alpha = HanabiAnimations.clamp01(q * 5)
                }
                BlockStyle.CIRCLE -> {
                    val s = if (q >= 1) 1.0 else 1 - cos(q * Math.PI * 3.5) * Math.exp(-5 * q) * (1 - q)
                    sclX = s; sclY = s
                    alpha = HanabiAnimations.clamp01(q * 5)
                }
                BlockStyle.STAIR -> {
                    sclY = max(0.0, easeOutBack(q, 1.8))
                    alpha = HanabiAnimations.clamp01(q * 6)
                }
                BlockStyle.MARKER -> b = easeOutCubic(q)
                BlockStyle.BAND -> {
                    b = easeOutQuart(q)
                    sclY = if (q < 0.22) 0.14 else 0.14 + 0.86 * easeOutBack((q - 0.22) / 0.78, 1.8)
                }
                BlockStyle.SLANT, BlockStyle.DOUBLE -> b = easeOutExpo(q)
                BlockStyle.OUTLINE -> b = HanabiAnimations.easeInOutCubic(q)
                BlockStyle.PILL -> {
                    sclX = 0.2 + 0.8 * easeOutBack(q, 1.4)
                    sclY = max(0.0, easeOutBack(HanabiAnimations.clamp01(q * 1.5), 2.2))
                    alpha = HanabiAnimations.clamp01(q * 4)
                }
                BlockStyle.SPLIT -> {
                    val e = easeOutExpo(q)
                    dx = cos(piece.angle) * piece.slide * (1 - e) * piece.length * 0.7
                    dy = sin(piece.angle) * piece.slide * (1 - e) * piece.length * 0.7
                    alpha = HanabiAnimations.clamp01(q * 4)
                }
                BlockStyle.TICKET -> {
                    sclY = max(0.0, easeOutBack(q, 2.5))
                    sclX = 0.7 + 0.3 * easeOutCubic(q)
                    rot = -0.25 * (1 - easeOutCubic(q))
                    alpha = HanabiAnimations.clamp01(q * 4)
                }
                BlockStyle.NONE -> Unit
            }
            if (xq > 0) {
                val sweep = piece.style == BlockStyle.BAND || piece.style == BlockStyle.SLANT ||
                    piece.style == BlockStyle.DOUBLE || piece.style == BlockStyle.MARKER ||
                    piece.style == BlockStyle.OUTLINE
                if (sweep) {
                    a = max(a, HanabiAnimations.easeInOutCubic(xq))
                    if (spec.exit == ExitFx.BLINK || spec.exit == ExitFx.DISSOLVE) {
                        val pose = HanabiAnimations.exitPose(spec.exit, xq, fxContext(piece, time - piece.exitStart), scratchExit)
                        alpha *= pose.alpha
                    } else {
                        alpha *= 1 - HanabiAnimations.clamp01((xq - 0.85) / 0.15)
                    }
                } else {
                    val pose = HanabiAnimations.exitPose(spec.exit, xq, fxContext(piece, time - piece.exitStart), scratchExit)
                    dx += pose.dx * piece.unit
                    dy += pose.dy * piece.unit
                    rot += pose.rotation * (if (piece.glyphIndex >= 0) 1.0 else 0.4)
                    sclX *= pose.scaleX
                    sclY *= pose.scaleY
                    alpha *= pose.alpha
                }
            }
            if (b <= a || alpha <= 0.001) continue
            val r = colorR(piece.color)
            val g = colorG(piece.color)
            val bl = colorB(piece.color)
            val al = (alpha * opacity).toFloat()
            val tx = cos(piece.angle)
            val ty = sin(piece.angle)
            val curve = piece.curvedPoints
            if (piece.style == BlockStyle.BAND && curve != null) {
                // 弧形色带：沿中心折线取 [a, b] 一段，按厚度向两侧偏移成多边形（上游 `redraw`）。
                val total = curve.last().s.takeIf { it > 0.0 } ?: 1.0
                val sa = a * total
                val sb = b * total
                fun at(s: Double): RunFrame.Point {
                    var k = 1
                    while (k < curve.size - 1 && curve[k].s < s) k += 1
                    val p0 = curve[k - 1]
                    val p1 = curve[k]
                    val f = if (p1.s > p0.s) HanabiAnimations.clamp01((s - p0.s) / (p1.s - p0.s)) else 0.0
                    return RunFrame.Point(
                        p0.x + (p1.x - p0.x) * f, p0.y + (p1.y - p0.y) * f,
                        p0.nx + (p1.nx - p0.nx) * f, p0.ny + (p1.ny - p0.ny) * f, 0.0,
                    )
                }
                val spine = ArrayList<RunFrame.Point>(curve.size + 2)
                spine += at(sa)
                for (p in curve) if (p.s > sa && p.s < sb) spine += p
                spine += at(sb)
                val half = (piece.thickness / 2) * sclY
                val xs = DoubleArray(spine.size * 2)
                val ys = DoubleArray(spine.size * 2)
                for (i in spine.indices) {
                    val p = spine[i]
                    val ax = p.x - p.nx * half
                    val ay = p.y - p.ny * half
                    xs[i] = matrix.applyX(ax, ay)
                    ys[i] = matrix.applyY(ax, ay)
                    val bx = p.x + p.nx * half
                    val by = p.y + p.ny * half
                    val j = spine.size * 2 - 1 - i
                    xs[j] = matrix.applyX(bx, by)
                    ys[j] = matrix.applyY(bx, by)
                }
                batch.poly(xs, ys, r, g, bl, al)
                continue
            }
            when (piece.style) {
                BlockStyle.TILE -> roundedPoly(batch, matrix, piece.x + dx, piece.y + dy, piece.angle + rot,
                    (piece.length - piece.unit * 0.07) * sclX, piece.thickness * sclY, piece.unit * 0.06, r, g, bl, al)
                BlockStyle.CIRCLE -> circlePoly(batch, matrix, piece.x + dx, piece.y + dy,
                    max(piece.unit * 0.64, max(piece.length, piece.thickness) * 0.5) * sclX, r, g, bl, al)
                BlockStyle.STAIR -> {
                    val halfW = piece.length / 2
                    val h = piece.thickness
                    val xs = doubleArrayOf(-halfW, halfW, halfW, -halfW)
                    val ys = doubleArrayOf(-h, -h, 0.0, 0.0)
                    polyLocalScaled(batch, matrix, piece.x + dx, piece.y + dy, piece.angle + rot, xs, ys, 1.0, sclY, r, g, bl, al)
                    val edgeYs = doubleArrayOf(-h, -h, -h + piece.unit * 0.07, -h + piece.unit * 0.07)
                    polyLocalScaled(batch, matrix, piece.x + dx, piece.y + dy, piece.angle + rot, xs, edgeYs, 1.0, sclY, r, g, bl, al * 0.45f)
                }
                BlockStyle.MARKER -> {
                    val l = piece.length
                    val top = piece.unit * 0.06
                    val bottom = piece.unit * 0.58
                    val wob = piece.unit * 0.06
                    val w = l * (b - a)
                    val xs = doubleArrayOf(wob, w, w - wob, 0.0)
                    val ys = doubleArrayOf(top + wob * 0.5, top, bottom, bottom - wob * 0.4)
                    polyLocalScaled(batch, matrix, piece.x + dx + tx * l * a, piece.y + dy + ty * l * a, piece.angle + rot, xs, ys, 1.0, sclY, r, g, bl, al * 0.92f)
                }
                BlockStyle.BAND -> {
                    val l = piece.length
                    val t = piece.thickness
                    val xs = doubleArrayOf(0.0, l * (b - a), l * (b - a), 0.0)
                    val ys = doubleArrayOf(-t / 2, -t / 2, t / 2, t / 2)
                    polyLocalScaled(batch, matrix, piece.x + tx * l * a, piece.y + ty * l * a, piece.angle + rot, xs, ys, 1.0, sclY, r, g, bl, al)
                    if (palette.blocks.size > 1) {
                        val ys2 = doubleArrayOf(t / 2 - t * 0.1, t / 2 - t * 0.1, t / 2, t / 2)
                        polyLocalScaled(batch, matrix, piece.x + tx * l * a, piece.y + ty * l * a, piece.angle + rot, xs, ys2, 1.0, sclY,
                            colorR(piece.color2), colorG(piece.color2), colorB(piece.color2), al)
                    }
                }
                BlockStyle.SLANT -> {
                    val l = piece.length
                    val t = piece.thickness
                    val sk = t * 0.36
                    val xs = doubleArrayOf(sk / 2, l * (b - a) + sk / 2, l * (b - a) - sk / 2, -sk / 2)
                    val ys = doubleArrayOf(-t / 2, -t / 2, t / 2, t / 2)
                    polyLocalScaled(batch, matrix, piece.x + tx * l * a, piece.y + ty * l * a, piece.angle + rot, xs, ys, 1.0, sclY, r, g, bl, al)
                }
                BlockStyle.DOUBLE -> {
                    val l = piece.length
                    val t = piece.thickness
                    val off = piece.offset
                    val xs = doubleArrayOf(0.0, l * (b - a), l * (b - a), 0.0)
                    val ys = doubleArrayOf(-t / 2, -t / 2, t / 2, t / 2)
                    // 背片（上游 `parts[0]`）用第二色，前片用主色。
                    val c = if (piece.back) piece.color2 else piece.color
                    polyLocalScaled(batch, matrix, piece.x + tx * l * a + off, piece.y + ty * l * a + off * 1.1, piece.angle + rot, xs, ys, 1.0, sclY,
                        colorR(c), colorG(c), colorB(c), al)
                }
                BlockStyle.PILL -> capsule(batch, matrix, piece.x + dx, piece.y + dy, piece.angle + rot,
                    piece.length * sclX, piece.thickness * sclY, r, g, bl, al)
                BlockStyle.SPLIT -> {
                    val l = piece.length
                    val t = piece.thickness
                    val slide = piece.slide
                    val xs = doubleArrayOf(-l / 2, l / 2, l / 2, -l / 2)
                    val half = if (slide < 0) doubleArrayOf(-t / 2, -t / 2, 0.0, 0.0) else doubleArrayOf(0.0, 0.0, t / 2, t / 2)
                    val c = if (slide < 0) piece.color else piece.color2
                    polyLocalScaled(batch, matrix, piece.x + dx, piece.y + dy, piece.angle + rot, xs, half, 1.0, sclY,
                        colorR(c), colorG(c), colorB(c), al)
                }
                BlockStyle.TICKET -> ticket(batch, matrix, piece.x + dx, piece.y + dy, piece.angle + rot,
                    piece.length * sclX, piece.thickness * sclY, r, g, bl, al)
                BlockStyle.OUTLINE -> {
                    val l = piece.length
                    val t = piece.thickness
                    val stroke = max(1.5, t * 0.07)
                    traceRect(batch, matrix, piece, l, t, 0, a / 2, b / 2, stroke, r, g, bl, al, sclY)
                    traceRect(batch, matrix, piece, l, t, 2, a / 2, b / 2, stroke, r, g, bl, al, sclY)
                }
                BlockStyle.NONE -> Unit
            }
        }
    }

    private fun fxContext(piece: BlockPiece, time: Double) = HanabiAnimations.FxContext(
        index = 0, count = 1, rand = piece.rand,
        toCenterX = 0.0, toCenterY = 0.0,
        dirX = cos(piece.angle), dirY = sin(piece.angle),
        time = time, motion = motion, slideDistance = 7.0,
    )

    /** 本地坐标 → 屏幕：先缩放、按 angle 旋转、平移到锚点，再乘场景矩阵。 */
    private fun polyLocalScaled(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        cx: Double, cy: Double, angle: Double,
        lx: DoubleArray, ly: DoubleArray,
        sclX: Double, sclY: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        val c = cos(angle)
        val s = sin(angle)
        val xs = DoubleArray(lx.size)
        val ys = DoubleArray(ly.size)
        for (i in lx.indices) {
            val px = lx[i] * sclX
            val py = ly[i] * sclY
            xs[i] = matrix.applyX(cx + px * c - py * s, cy + px * s + py * c)
            ys[i] = matrix.applyY(cx + px * c - py * s, cy + px * s + py * c)
        }
        batch.poly(xs, ys, r, g, b, a)
    }

    private fun polyLocal(
        batch: HanabiBatch,
        matrix: HanabiMatrix,
        cx: Double, cy: Double, angle: Double,
        lx: DoubleArray, ly: DoubleArray,
        sclX: Double, sclY: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) = polyLocalScaled(batch, matrix, cx, cy, angle, lx, ly, sclX, sclY, r, g, b, a)

    private fun roundedPoly(
        batch: HanabiBatch, matrix: HanabiMatrix,
        cx: Double, cy: Double, angle: Double,
        w: Double, h: Double, radius: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        val hw = w / 2
        val hh = h / 2
        val rad = min(radius, min(hw, hh))
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        val corners = arrayOf(
            doubleArrayOf(hw - rad, -hh + rad, -Math.PI / 2, 0.0),
            doubleArrayOf(hw - rad, hh - rad, 0.0, Math.PI / 2),
            doubleArrayOf(-hw + rad, hh - rad, Math.PI / 2, Math.PI),
            doubleArrayOf(-hw + rad, -hh + rad, Math.PI, Math.PI * 1.5),
        )
        for (corner in corners) {
            for (i in 0..4) {
                val ang = corner[2] + (corner[3] - corner[2]) * i / 4
                xs.add(corner[0] + cos(ang) * rad)
                ys.add(corner[1] + sin(ang) * rad)
            }
        }
        polyLocal(batch, matrix, cx, cy, angle, xs.toDoubleArray(), ys.toDoubleArray(), 1.0, 1.0, r, g, b, a)
    }

    private fun circlePoly(
        batch: HanabiBatch, matrix: HanabiMatrix,
        cx: Double, cy: Double, radius: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        val n = 28
        val xs = DoubleArray(n) { cos(it.toDouble() / n * Math.PI * 2) * radius }
        val ys = DoubleArray(n) { sin(it.toDouble() / n * Math.PI * 2) * radius }
        polyLocal(batch, matrix, cx, cy, 0.0, xs, ys, 1.0, 1.0, r, g, b, a)
    }

    private fun capsule(
        batch: HanabiBatch, matrix: HanabiMatrix,
        cx: Double, cy: Double, angle: Double,
        length: Double, thickness: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        if (length <= 0 || thickness <= 0) return
        val rad = thickness / 2
        val hw = max(rad, length / 2)
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        val n = 12
        for (i in 0..n) {
            val ang = -Math.PI / 2 + Math.PI * i / n
            xs.add(hw - rad + cos(ang) * rad)
            ys.add(sin(ang) * rad)
        }
        for (i in 0..n) {
            val ang = Math.PI / 2 + Math.PI * i / n
            xs.add(-hw + rad + cos(ang) * rad)
            ys.add(sin(ang) * rad)
        }
        polyLocal(batch, matrix, cx, cy, angle, xs.toDoubleArray(), ys.toDoubleArray(), 1.0, 1.0, r, g, b, a)
    }

    private fun ticket(
        batch: HanabiBatch, matrix: HanabiMatrix,
        cx: Double, cy: Double, angle: Double,
        length: Double, thickness: Double,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        val hw = length / 2
        val hh = thickness / 2
        val cut = thickness * 0.2
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        xs += -hw; ys += -hh
        xs += hw; ys += -hh
        // 右缘向内凹的半圆（票根撕口）。
        val n = 10
        for (i in 0..n) {
            val ang = -Math.PI / 2 - Math.PI * i / n
            xs += hw + cut * cos(ang)
            ys += cut * sin(ang)
        }
        xs += hw; ys += hh
        xs += -hw; ys += hh
        for (i in 0..n) {
            val ang = Math.PI / 2 - Math.PI * i / n
            xs += -hw + cut * cos(ang)
            ys += cut * sin(ang)
        }
        polyLocal(batch, matrix, cx, cy, angle, xs.toDoubleArray(), ys.toDoubleArray(), 1.0, 1.0, r, g, b, a)
        val stubX = hw - min(thickness * 0.62, length * 0.2)
        val holeR = max(0.8, thickness * 0.028)
        var y = -hh + thickness * 0.14
        while (y < hh - thickness * 0.1) {
            val hx = DoubleArray(8) { stubX + cos(it.toDouble() / 8 * Math.PI * 2) * holeR }
            val hy = DoubleArray(8) { y + sin(it.toDouble() / 8 * Math.PI * 2) * holeR }
            polyLocal(batch, matrix, cx, cy, angle, hx, hy, 1.0, 1.0, 0f, 0f, 0f, a * 0.28f)
            y += thickness * 0.16
        }
    }

    /** outline：沿周长从某个角顺时针画 [from, to] 段。 */
    private fun traceRect(
        batch: HanabiBatch, matrix: HanabiMatrix, piece: BlockPiece,
        length: Double, thickness: Double, startCorner: Int,
        from: Double, to: Double, stroke: Double,
        r: Float, g: Float, b: Float, a: Float, sclY: Double = 1.0,
    ) {
        if (to <= from) return
        val hw = length / 2
        val hh = thickness / 2
        val corners = arrayOf(
            doubleArrayOf(-hw, -hh), doubleArrayOf(hw, -hh),
            doubleArrayOf(hw, hh), doubleArrayOf(-hw, hh),
        )
        val perimeter = 2 * (length + thickness)
        var travelled = 0.0
        var lastX = 0.0
        var lastY = 0.0
        for (k in 0..3) {
            if (travelled >= to * perimeter) break
            val a0 = corners[(startCorner + k) % 4]
            val b0 = corners[(startCorner + k + 1) % 4]
            val seg = Math.hypot(b0[0] - a0[0], b0[1] - a0[1])
            val s0 = max(from * perimeter, travelled)
            val s1 = min(to * perimeter, travelled + seg)
            if (s1 > s0) {
                val f0 = (s0 - travelled) / seg
                val f1 = (s1 - travelled) / seg
                val x0 = a0[0] + (b0[0] - a0[0]) * f0
                val y0 = a0[1] + (b0[1] - a0[1]) * f0
                val x1 = a0[0] + (b0[0] - a0[0]) * f1
                val y1 = a0[1] + (b0[1] - a0[1]) * f1
                segment(batch, matrix, piece, x0, y0, x1, y1, stroke, r, g, b, a, sclY)
                lastX = x1
                lastY = y1
            }
            travelled += seg
        }
        @Suppress("UNUSED_VARIABLE") val unused = lastX + lastY
    }

    private fun segment(
        batch: HanabiBatch, matrix: HanabiMatrix, piece: BlockPiece,
        x0: Double, y0: Double, x1: Double, y1: Double, stroke: Double,
        r: Float, g: Float, b: Float, a: Float, sclY: Double = 1.0,
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = Math.hypot(dx, dy)
        if (len < 1e-4) return
        val nx = -dy / len * stroke / 2
        val ny = dx / len * stroke / 2
        val xs = doubleArrayOf(x0 + nx, x1 + nx, x1 - nx, x0 - nx)
        val ys = doubleArrayOf(y0 + ny, y1 + ny, y1 - ny, y0 - ny)
        polyLocal(batch, matrix, piece.x, piece.y, piece.angle, xs, ys, 1.0, sclY, r, g, b, a)
    }

    // ─── 供装饰件与烟花 ───

    /** 每个字在 time 的位置 / 可见度（含震动）。 */
    fun anchors(time: Double): List<Anchor> {
        evaluateAll(time)
        return placed.mapIndexed { index, glyph ->
            val rig = rigs.firstOrNull { it.index == index }
            val timing = timeline[index]
            if (rig == null) {
                Anchor(
                    glyph.char, glyph.x + shakeX, glyph.y + shakeY, glyph.size,
                    timing.startMs / 1000.0, timing.endMs / 1000.0,
                    if (enter.landed[index].isFinite()) enter.landed[index] else enterAt,
                    0.0, true,
                )
            } else {
                val pose = rig.pose
                val sing = rig.sing
                val scale = (abs(pose.scaleX * sing.scaleX) + abs(pose.scaleY * sing.scaleY)) / 2 * sing.scale
                Anchor(
                    glyph.char,
                    rig.x + (pose.dx + sing.dx) * rig.size + shakeX,
                    rig.y + (pose.dy + sing.dy) * rig.size + shakeY,
                    rig.size * scale,
                    rig.sungAt, rig.sungEnd, rig.landed,
                    if (rig.visible) HanabiAnimations.clamp01(pose.alpha) else 0.0,
                    false,
                )
            }
        }
    }

    fun wipeActive(time: Double) = time >= wipeFirst && time < wipeLast

    // ─── 行 / 词 ───

    private class Word(
        val text: String,
        val start: Int,
        val end: Int,
        val blank: Boolean,
        val space: Boolean,
    )

    private fun lineWords(line: HanabiLine, count: Int): List<Word> {
        val out = ArrayList<Word>()
        var cursor = 0
        // 上游 `lineWords` 用 `segmentLyricWords(line)`（ICU 词粒度）分词，不读逐字时间的 words：
        // 本地 LRC 的 words 是逐字占位，若按它建词，每个汉字都成了不可拆单位，折行会把词拆到两行。
        for (segment in HanabiWordSegmentation.segmentLyricWords(line)) {
            val length = graphemeCount(segment.text)
            if (length == 0) continue
            val space = segment.text.trim().isEmpty()
            out.add(Word(segment.text, cursor, cursor + length, space || !segment.isWordLike, space))
            cursor += length
        }
        if (cursor == count) return out
        // 词表对不上：退回逐字。
        return splitGraphemes(line.text).mapIndexed { index, char ->
            val space = char.trim().isEmpty()
            Word(char, index, index + 1, space || !isWordLike(char), space)
        }
    }

    private fun buildTimeline(line: HanabiLine): List<GraphemeTiming> {
        val parsed = ParsedLyricLine(
            startMs = (line.start * 1000).toLong(),
            endMs = (line.end * 1000).toLong(),
            text = line.text,
            words = line.words.map {
                ParsedLyricWord(it.text, (it.start * 1000).toLong(), (it.end * 1000).toLong())
            },
        )
        return LyricGraphemeTiming.buildLineGraphemeTimeline(parsed)
    }

    private fun measure(char: String): Double {
        val cached = measureCache[char]
        if (cached != null) return cached
        var width = measurePaint?.let { it.measureText(char) / 100.0 } ?: Double.NaN
        if (!width.isFinite() || width <= 0.0) {
            width = when {
                char.trim().isEmpty() -> 0.3
                isUpright(char) -> 1.0
                char in NARROW -> 0.34
                char in WIDE -> 0.85
                else -> 0.6
            }
        }
        measureCache[char] = width
        return width
    }

    // 装饰用的极简缓动。
    private fun easeOutCubic(t: Double) = 1 - (1 - t) * (1 - t) * (1 - t)
    private fun easeOutQuart(t: Double) = 1 - (1 - t) * (1 - t) * (1 - t) * (1 - t)
    private fun easeOutExpo(t: Double) = if (t >= 1) 1.0 else 1 - Math.pow(2.0, -10 * t)
    private fun easeOutBack(t: Double, s: Double = 1.70158) = 1 + (s + 1) * Math.pow(t - 1, 3.0) + s * Math.pow(t - 1, 2.0)

    private fun colorR(color: Int) = ((color shr 16) and 255) / 255f
    private fun colorG(color: Int) = ((color shr 8) and 255) / 255f
    private fun colorB(color: Int) = (color and 255) / 255f

    companion object {
        private val UPRIGHT = Regex(
            "[\\u1100-\\u11FF\\u2E80-\\u2FFF\\u3000-\\u303F\\u3040-\\u30FF\\u3100-\\u31BF\\u3200-\\u9FFF" +
                "\\uAC00-\\uD7AF\\uF900-\\uFAFF\\uFE30-\\uFE4F\\uFF00-\\uFFEF]|[\\x{20000}-\\x{3134F}]",
        )
        private val NARROW = setOf("i", "l", "I", ".", ",", ":", ";", "'", "!", "|")
        private val WIDE = setOf("m", "w", "M", "W", "@")

        fun isUpright(char: String) = UPRIGHT.containsMatchIn(char)

        private const val SCRAMBLE_KANA = "アイウエオカキクケコサシスセソタチツテトナニヌネハヒフヘホマミムメモヤユヨラリルレロワヲン＃％＆＊？！◆※"
        private const val SCRAMBLE_LATIN = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789#%&*?!<>/+="
        private val CJK = Regex("[\\u2E80-\\u9FFF\\u3040-\\u30FF\\uAC00-\\uD7AF\\uF900-\\uFAFF\\x{20000}-\\x{3134F}]")

        fun hasCjk(text: String): Boolean = CJK.containsMatchIn(text)

        /** 上游 `pickScrambleChars`：日语行用片假名与符号池，拉丁行用字母数字与符号；无放回随机取 count 个。 */
        fun pickScrambleChars(text: String, count: Int, random: () -> Double): List<String> {
            val pool = (if (hasCjk(text)) SCRAMBLE_KANA else SCRAMBLE_LATIN).map { it.toString() }.toMutableList()
            val picked = ArrayList<String>(count)
            while (picked.size < count && pool.isNotEmpty()) {
                val index = (random() * pool.size).toInt().coerceIn(0, pool.size - 1)
                picked += pool.removeAt(index)
            }
            return picked
        }

        fun isWordLike(text: String): Boolean = text.any { it.isLetterOrDigit() }

        fun graphemeCount(text: String): Int = splitGraphemes(text).size

        /** 按字素切开（与上游 `splitLyricGraphemes` 同粒度：组合符、ZWJ 序列保持在一起）。 */
        fun splitGraphemes(text: String): List<String> {
            if (text.isEmpty()) return emptyList()
            val iterator = java.text.BreakIterator.getCharacterInstance()
            iterator.setText(text)
            val out = ArrayList<String>(text.length)
            var start = iterator.first()
            var end = iterator.next()
            while (end != java.text.BreakIterator.DONE) {
                out.add(text.substring(start, end))
                start = end
                end = iterator.next()
            }
            return out
        }

        fun darken(color: Int, amount: Double): Int {
            val k = 1 - amount
            val r = Math.round(((color shr 16) and 0xff) * k).toInt()
            val g = Math.round(((color shr 8) and 0xff) * k).toInt()
            val b = Math.round((color and 0xff) * k).toInt()
            return (r shl 16) or (g shl 8) or b
        }

        class Params(
            val tracking: Double,
            val wordGap: Double,
            val lineHeight: Double,
            val minAdvance: Double,
            val stairStep: Double,
            val padding: Double,
        )

        /** 每种色块对排版的要求（上游 `blockLayoutParams`）。 */
        fun blockLayoutParams(style: BlockStyle, hardShadow: Boolean): Params {
            val tracking = when (style) {
                BlockStyle.TILE -> 0.14
                BlockStyle.BAND, BlockStyle.SLANT, BlockStyle.DOUBLE, BlockStyle.PILL,
                BlockStyle.SPLIT, BlockStyle.OUTLINE -> 0.04
                BlockStyle.TICKET -> 0.05
                BlockStyle.MARKER -> 0.03
                BlockStyle.CIRCLE -> 0.24
                BlockStyle.STAIR -> 0.06
                BlockStyle.NONE -> 0.02
            }
            val wordGap = when (style) {
                BlockStyle.TILE -> 0.12
                BlockStyle.BAND -> 0.14
                BlockStyle.SLANT -> 0.72
                BlockStyle.DOUBLE -> 0.68
                BlockStyle.PILL -> 0.6
                BlockStyle.SPLIT -> 0.58
                BlockStyle.TICKET -> 0.72
                BlockStyle.OUTLINE -> 0.3
                BlockStyle.CIRCLE, BlockStyle.MARKER, BlockStyle.STAIR, BlockStyle.NONE -> 0.12
            }
            val lineHeight = when (style) {
                BlockStyle.TILE, BlockStyle.MARKER -> 1.3
                BlockStyle.BAND, BlockStyle.SLANT, BlockStyle.PILL, BlockStyle.SPLIT -> 1.42
                BlockStyle.DOUBLE -> 1.5
                BlockStyle.TICKET -> 1.48
                BlockStyle.OUTLINE -> 1.55
                BlockStyle.CIRCLE -> 1.4
                BlockStyle.STAIR -> 1.6
                BlockStyle.NONE -> 1.12
            }
            val minAdvance = when (style) {
                BlockStyle.TILE -> 0.86
                BlockStyle.CIRCLE -> 0.95
                BlockStyle.STAIR -> 0.82
                else -> 0.0
            }
            val padding = when (style) {
                BlockStyle.NONE, BlockStyle.TILE -> 0.1
                BlockStyle.BAND -> 0.3
                BlockStyle.SLANT -> 0.36
                BlockStyle.DOUBLE, BlockStyle.PILL -> 0.4
                BlockStyle.SPLIT -> 0.3
                BlockStyle.TICKET -> 0.45
                BlockStyle.MARKER -> 0.14
                BlockStyle.OUTLINE -> 0.32
                BlockStyle.CIRCLE -> 0.12
                BlockStyle.STAIR -> 0.3
            } + if (hardShadow) 0.08 else 0.0
            return Params(tracking, wordGap, lineHeight, minAdvance, if (style == BlockStyle.STAIR) 0.16 else 0.0, padding)
        }

        /** 一串字的色块框：沿行方向与法向投影所有字框取范围。 */
        class RunFrame(
            val cx: Double,
            val cy: Double,
            val angle: Double,
            val length: Double,
            val thickness: Double,
            /** 行方向变化明显（弧形排）：色带沿折线画。 */
            val curved: Boolean = false,
            /** 弧形时的中心线折点（含两端）与各点法向。 */
            val points: List<Point> = emptyList(),
        ) {
            class Point(val x: Double, val y: Double, val nx: Double, val ny: Double, val s: Double)
        }

        fun runFrame(glyphs: List<HanabiTextLayout.PlacedGlyph>, indices: List<Int>, padL: Double, padT: Double): RunFrame? {
            val members = indices.map { glyphs[it] }.filter { !it.blank }
            if (members.isEmpty()) return null
            var sinSum = 0.0
            var cosSum = 0.0
            members.forEach { sinSum += sin(it.angle); cosSum += cos(it.angle) }
            val angle = Math.atan2(sinSum, cosSum)
            val tx = cos(angle)
            val ty = sin(angle)
            val nx = -ty
            val ny = tx
            val origin = members.first()
            var minT = Double.POSITIVE_INFINITY
            var maxT = Double.NEGATIVE_INFINITY
            var minN = Double.POSITIVE_INFINITY
            var maxN = Double.NEGATIVE_INFINITY
            var curved = false
            members.forEach { glyph ->
                if (Math.abs(Math.atan2(sin(glyph.angle - angle), cos(glyph.angle - angle))) > 0.08) curved = true
                val px = glyph.x - origin.x
                val py = glyph.y - origin.y
                val pt = px * tx + py * ty
                val pn = px * nx + py * ny
                minT = min(minT, pt - glyph.advance / 2)
                maxT = max(maxT, pt + glyph.advance / 2)
                minN = min(minN, pn - glyph.size * 0.56)
                maxN = max(maxN, pn + glyph.size * 0.56)
            }
            val midT = (minT + maxT) / 2
            val midN = (minN + maxN) / 2
            val points = if (curved) {
                // 沿各字中心线的折点：首字前缘（外加 padL）、相邻两字之间、末字后缘（外加 padL）；各自按字的法向。
                fun edge(glyph: HanabiTextLayout.PlacedGlyph, side: Int, extra: Double) = RunFrame.Point(
                    glyph.x + cos(glyph.angle) * (glyph.advance / 2 + extra) * side,
                    glyph.y + sin(glyph.angle) * (glyph.advance / 2 + extra) * side,
                    -sin(glyph.angle), cos(glyph.angle), 0.0,
                )
                val raw = ArrayList<RunFrame.Point>(members.size + 1)
                raw += edge(members.first(), -1, padL)
                for (k in 1 until members.size) {
                    val a = edge(members[k - 1], 1, 0.0)
                    val b = edge(members[k], -1, 0.0)
                    raw += RunFrame.Point(
                        (a.x + b.x) / 2, (a.y + b.y) / 2,
                        (a.nx + b.nx) / 2, (a.ny + b.ny) / 2, 0.0,
                    )
                }
                raw += edge(members.last(), 1, padL)
                var s = 0.0
                raw.mapIndexed { index, point ->
                    if (index > 0) s += Math.hypot(point.x - raw[index - 1].x, point.y - raw[index - 1].y)
                    val len = Math.hypot(point.nx, point.ny).let { if (it == 0.0) 1.0 else it }
                    RunFrame.Point(point.x, point.y, point.nx / len, point.ny / len, s)
                }
            } else {
                emptyList()
            }
            return RunFrame(
                cx = origin.x + tx * midT + nx * midN,
                cy = origin.y + ty * midT + ny * midN,
                angle = angle,
                length = maxT - minT + padL * 2,
                thickness = maxN - minN + padT * 2,
                curved = curved,
                points = points,
            )
        }
    }
}
