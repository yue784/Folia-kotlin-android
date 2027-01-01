package dev.folia.player.ui.player.lyric.lumiere

import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.lumiere.LumiereRng
import dev.folia.domain.lyrics.lumiere.LumiereTextMeasurer
import dev.folia.domain.lyrics.lumiere.LumiereWord
import dev.folia.domain.lyrics.lumiere.LumiereLineInfo
import dev.folia.domain.lyrics.lumiere.ResolvedBeam
import dev.folia.domain.lyrics.lumiere.Rgb
import dev.folia.domain.lyrics.lumiere.compressLight
import dev.folia.domain.lyrics.lumiere.lightAt
import dev.folia.domain.lyrics.lumiere.lumiereBuildWords
import dev.folia.domain.lyrics.lumiere.lumiereGraphemes
import dev.folia.domain.lyrics.lumiere.lumiereSmooth
import dev.folia.gl.GlFlexBatch
import dev.folia.gl.GlTextAtlas
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 背景歌词碎片。移植自上游 `text/lyricEcho.ts`。
 *
 * 不是整句，而是「采集」来的分词：每个词被唱到时，就在主光源附近出现一个巨大的空心字碎片，
 * 随后沿主光束的方向缓慢漂下去，约 7 秒淡出。漂的过程中词会被拆开：字彼此散开、转动。
 * 平时很淡，光束里被照亮。
 */
class LumiereEcho(
    private val widthPx: Int,
    private val heightPx: Int,
    lines: List<HanabiLine>,
    seed: String,
    /** 碎片最大的字号（占画面高度）。 */
    sizeRatio: Double,
    private val opacity: Double,
    private val raster: LumiereGlyphRaster,
    private val atlas: GlTextAtlas,
    private val measurer: LumiereTextMeasurer,
    /** 当前画布像素 / 逻辑像素（上游的 renderResolution）；空心字栅格倍率按它封顶在 1.5。 */
    resolution: Double = 1.0,
) {

    private class EchoGlyph(
        val char: String,
        val blank: Boolean,
        /** 拆开时的方向（单位向量）、速度、自己的转动。 */
        val dx: Double,
        val dy: Double,
        val speed: Double,
        val spin: Double,
        /** 字在词里的横向偏移（设备像素，按最大字号算好）。 */
        val offset: Double,
        val width: Double,
        val height: Double,
    )

    private class Fragment(
        /** 词被唱到的时刻。 */
        val birth: Double,
        val across: Double,
        val speed: Double,
        val scale: Double,
        val rotation: Double,
        val stretch: Double,
        val shear: Double,
        val spin: Double,
        val glyphs: List<EchoGlyph>,
        val lineIndex: Int,
    )

    private val fontPx = sizeRatio * heightPx
    private val fragments: List<Fragment>
    private val outlineWidth = 0.012
    // 上游 `lyricEcho.ts`：背景字本来就淡，栅格倍率封顶 1.5，不为高分屏按满分辨率画巨型空心字。
    private val rasterScale = run {
        val safe = if (resolution.isFinite() && resolution > 0.0) resolution else 1.0
        minOf(1.0, minOf(1.5, safe) / safe)
    }
    private val rasterFontPx = fontPx * rasterScale
    private val drawScale = if (rasterScale > 0.0) 1.0 / rasterScale else 1.0
    // 每一行用到的非空白字素，以及这一行碎片出现的最早/最晚时刻（预栅格按它们提前 3 秒安排）。
    private val lineChars: List<Set<String>>
    private val lineBirths: List<Pair<Double, Double>?>
    private val preparedChars = HashSet<String>()
    private var preparedGen = -1
    private var lastAtlasClear = -100.0
    private var atlasMisses = 0
    // 逐字逐帧四角复用的暂存区（GL 线程单线程调用）。
    private val cornerXs = DoubleArray(4)
    private val cornerYs = DoubleArray(4)

    init {
        val rng = LumiereRng("$seed:echo")
        val out = ArrayList<Fragment>()
        val charsPerLine = ArrayList<Set<String>>(lines.size)
        val birthsPerLine = ArrayList<Pair<Double, Double>?>(lines.size)
        lines.forEachIndexed { lineIndex, line ->
            val graphemes = lumiereGraphemes(line.text)
            if (graphemes.isEmpty()) {
                charsPerLine.add(emptySet())
                birthsPerLine.add(null)
                return@forEachIndexed
            }
            val infos = buildLineInfo(line, graphemes)
            val words: List<LumiereWord> = lumiereBuildWords(line, graphemes)
            val lineChars = HashSet<String>()
            var firstBirth = Double.POSITIVE_INFINITY
            var lastBirth = Double.NEGATIVE_INFINITY
            for (word in words) {
                if (word.blank) continue
                val end = minOf(word.end, graphemes.size)
                if (end <= word.start) continue
                val birth = infos.timings.getOrNull(word.start)?.start ?: line.start
                firstBirth = minOf(firstBirth, birth)
                lastBirth = maxOf(lastBirth, birth)
                val across = (rng.next() - 0.5) * 2.8
                val speed = 0.7 + rng.next() * 0.7
                val scale = 0.4 + rng.next() * 0.6
                val rotation = (rng.next() - 0.5) * 0.9
                val stretch = 0.75 + rng.next() * 0.7
                val shear = (rng.next() - 0.5) * 0.12
                val spin = (rng.next() - 0.5) * 0.08
                // 词内逐字的位置：按字素宽度累加，以词中心为原点。
                val widths = (word.start until end).map { measurer.advance(graphemes[it], fontPx) }
                val total = widths.sum()
                var cursor = -total / 2
                val glyphList = ArrayList<EchoGlyph>(end - word.start)
                for (i in word.start until end) {
                    val char = graphemes[i]
                    val w = widths[i - word.start]
                    val angle = rng.next() * PI * 2
                    if (char.trim().isNotEmpty()) lineChars += char
                    glyphList += EchoGlyph(
                        char = char,
                        blank = char.trim().isEmpty(),
                        dx = cos(angle),
                        dy = sin(angle),
                        speed = 0.3 + rng.next() * 0.9,
                        spin = (rng.next() - 0.5) * 0.5,
                        offset = cursor + w / 2,
                        width = w,
                        height = fontPx,
                    )
                    cursor += w
                }
                out += Fragment(
                    birth = birth,
                    across = across,
                    speed = speed,
                    scale = scale,
                    rotation = rotation,
                    stretch = stretch,
                    shear = shear,
                    spin = spin,
                    glyphs = glyphList,
                    lineIndex = lineIndex,
                )
            }
            charsPerLine.add(lineChars)
            birthsPerLine.add(if (firstBirth <= lastBirth) firstBirth to lastBirth else null)
        }
        fragments = out
        lineChars = charsPerLine
        lineBirths = birthsPerLine
    }

    private fun buildLineInfo(line: HanabiLine, graphemes: List<String>): LumiereLineInfo {
        // echo 只需要逐字时刻；没有词表时按整行均分。
        if (line.words.isEmpty()) {
            val duration = max(line.end - line.start, 0.0)
            val unit = duration / graphemes.size
            val timings = graphemes.indices.map { i ->
                dev.folia.domain.lyrics.lumiere.LumiereGlyphTiming(
                    line.start + unit * i,
                    if (i == graphemes.size - 1) line.end else line.start + unit * (i + 1),
                )
            }
            return LumiereLineInfo(line, graphemes, timings, line.start, line.end)
        }
        val words = lumiereBuildWords(line, graphemes)
        val timeline = arrayOfNulls<dev.folia.domain.lyrics.lumiere.LumiereGlyphTiming>(graphemes.size)
        for ((index, word) in words.withIndex()) {
            val span = max(word.end - word.start, 1)
            val unit = max(line.words.getOrNull(index)?.let { it.end - it.start } ?: (line.end - line.start), 0.0) / span
            val base = line.words.getOrNull(index)?.start ?: line.start
            for (k in 0 until span) {
                timeline[word.start + k] = dev.folia.domain.lyrics.lumiere.LumiereGlyphTiming(base + unit * k, base + unit * (k + 1))
            }
        }
        val timings = graphemes.indices.map { i ->
            timeline[i] ?: dev.folia.domain.lyrics.lumiere.LumiereGlyphTiming(line.start, line.end)
        }
        return LumiereLineInfo(line, graphemes, timings, line.start, line.end)
    }

    fun draw(
        batch: GlFlexBatch,
        time: Double,
        beams: List<ResolvedBeam>,
        color: Rgb,
        intensity: Double,
    ) {
        if (opacity <= 0.001 || intensity <= 0.002) return
        // 图集（背景空心字专用，不与窗口文字共用）满过：在本次还没有提交任何顶点前整表重建。
        if (atlasMisses > 0 && time - lastAtlasClear > 1.0) {
            lastAtlasClear = time
            atlas.clear()
            syncGeneration()
        }
        atlasMisses = 0
        val h = heightPx.toDouble()
        val aspect = widthPx / h
        // 主光束（第一束）的几何：原点、方向、半宽；没有光束时退回画面顶部中央竖直向下。
        val beam = beams.firstOrNull()
        val ox = beam?.ox ?: aspect / 2
        val oy = beam?.oy ?: 0.0
        val bx = beam?.dx ?: 0.0
        val by = beam?.dy ?: 1.0
        fun halfAt(distance: Double) = (if (beam != null) beam.halfWidth + distance * beam.tanSpread else 0.08) + 0.04

        for (fragment in fragments) {
            val age = time - fragment.birth
            if (age < 0 || age > LIFE) continue
            val presence = lumiereSmooth(age / 0.9) * (1 - lumiereSmooth((age - (LIFE - 2.5)) / 2.5))
            val alpha = presence * intensity * opacity
            if (alpha <= 0.003) continue
            // 沿光束漂：离光源的距离随时间增长，横向位置按光束在那里的半宽换算。
            val distance = BIRTH_DISTANCE + SPEED * fragment.speed * age
            val across = fragment.across * halfAt(distance)
            val x = (ox + bx * distance - by * across) * h
            val y = (oy + by * distance + bx * across) * h
            val lit = compressLight(lightAt(beams, x / h, y / h))
            val glyphAlpha = alpha * (0.05 + 0.4 * lit)
            if (glyphAlpha <= 0.003) continue
            // 拆开：字彼此散开（按 age^1.3 加速）、各自转动。
            val split = 0.05 * Math.pow(age, 1.3)
            val rotation = fragment.rotation + fragment.spin * age
            val cosR = cos(rotation)
            val sinR = sin(rotation)
            val sx = fragment.scale * fragment.stretch
            val sy = fragment.scale
            val shear = fragment.shear * age
            for (glyph in fragment.glyphs) {
                if (glyph.blank) continue
                val entry = outlineEntry(glyph.char) ?: continue
                val lx = glyph.offset + glyph.dx * fontPx * split * glyph.speed
                val ly = glyph.dy * fontPx * split * glyph.speed
                val rot = glyph.spin * split * 4
                // 四角：条目中心的矩形 → 斜切 → 缩放 → 自转 → 位置。
                val hw = entry.widthPx * drawScale / 2.0
                val hh = entry.heightPx * drawScale / 2.0
                val cosG = cos(rot)
                val sinG = sin(rot)
                val xs = cornerXs
                val ys = cornerYs
                for (k in 0..3) {
                    val lx0 = if (k == 1 || k == 2) hw else -hw
                    val ly0 = if (k >= 2) hh else -hh
                    // 斜切作用在 holder 的局部坐标上。
                    val px = lx0 * sx + ly0 * shear
                    val py = ly0 * sy
                    val gx = px * cosG - py * sinG + lx
                    val gy = px * sinG + py * cosG + ly
                    xs[k] = x + gx * cosR - gy * sinR
                    ys[k] = y + gx * sinR + gy * cosR
                }
                batch.quadPoints(
                    textureId = atlas.texture,
                    xs = xs,
                    ys = ys,
                    u0 = entry.u0,
                    v0 = entry.v0,
                    u1 = entry.u1,
                    v1 = entry.v1,
                    r = color.r.toFloat(),
                    g = color.g.toFloat(),
                    b = color.b.toFloat(),
                    a = glyphAlpha.toFloat(),
                )
            }
        }
    }

    /**
     * 提前把快要出现（或正在漂）的行的空心字栅格进图集：上游 `lyricEcho.ts` 在碎片出现前
     * [PREPARE] 秒开始准备整行，一帧最多处理一行；这里按字形分摊得更细（默认一帧一个字），
     * 避免段落切换那一帧一次画好几个巨型空心字造成卡顿。
     */
    fun prewarm(time: Double, budget: Int = 1): Int {
        if (budget <= 0 || opacity <= 0.001) return 0
        syncGeneration()
        var built = 0
        for (lineIndex in lineBirths.indices) {
            val births = lineBirths[lineIndex] ?: continue
            val from = births.first
            val to = births.second
            if (time < from - PREPARE || time > to + LIFE) continue
            for (char in lineChars[lineIndex]) {
                if (preparedChars.contains(char)) continue
                val entry = raster.outlineEntry(char, rasterFontPx, outlineWidth, 0.14)
                if (entry == null) return built
                preparedChars += char
                built += 1
                if (built >= budget) return built
            }
        }
        return built
    }

    private fun syncGeneration() {
        if (preparedGen != atlas.generation) {
            preparedGen = atlas.generation
            preparedChars.clear()
        }
    }

    private fun outlineEntry(char: String): GlTextAtlas.Entry? {
        val entry = raster.outlineEntry(char, rasterFontPx, outlineWidth, 0.14)
        if (entry == null) atlasMisses += 1
        return entry
    }

    private companion object {
        /** 一个碎片存在多久（秒）、沿光束漂多快（高度单位 / 秒）、从离光源多远的地方出现。 */
        const val LIFE = 7.0
        const val SPEED = 0.075
        const val BIRTH_DISTANCE = 0.08

        /** 碎片出现前多久把这一行的空心字准备好（秒）。 */
        const val PREPARE = 3.0
    }
}
