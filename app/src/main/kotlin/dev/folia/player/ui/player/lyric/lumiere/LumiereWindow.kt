package dev.folia.player.ui.player.lyric.lumiere

import dev.folia.domain.lyrics.lumiere.LUMIERE_DISSOLVE_FROM
import dev.folia.domain.lyrics.lumiere.LUMIERE_DISSOLVE_SPAN
import dev.folia.domain.lyrics.lumiere.LUMIERE_LIGHT_UP
import dev.folia.domain.lyrics.lumiere.LUMIERE_MAX_WORD_SCALE
import dev.folia.domain.lyrics.lumiere.LUMIERE_SLIDE
import dev.folia.domain.lyrics.lumiere.LUMIERE_TRACK_SAMPLES
import dev.folia.domain.lyrics.lumiere.LUMIERE_TRACK_TIME
import dev.folia.domain.lyrics.lumiere.LumiereGlyphLocal
import dev.folia.domain.lyrics.lumiere.LumiereGlyphStyle
import dev.folia.domain.lyrics.lumiere.LumiereGlyphTiming
import dev.folia.domain.lyrics.lumiere.LumiereLineGeometry
import dev.folia.domain.lyrics.lumiere.LumiereLineTransform
import dev.folia.domain.lyrics.lumiere.LumiereWindowGeometry
import dev.folia.domain.lyrics.lumiere.ResolvedBeam
import dev.folia.domain.lyrics.lumiere.Rgb
import dev.folia.domain.lyrics.lumiere.Vec2
import dev.folia.domain.lyrics.lumiere.compressLight
import dev.folia.domain.lyrics.lumiere.lightAt
import dev.folia.domain.lyrics.lumiere.lumiereClamp01
import dev.folia.domain.lyrics.lumiere.lumiereDecayAmount
import dev.folia.domain.lyrics.lumiere.lumiereFlashEnvelope
import dev.folia.domain.lyrics.lumiere.lumiereLerp
import dev.folia.domain.lyrics.lumiere.lumiereLerpPoint
import dev.folia.domain.lyrics.lumiere.lumiereResolveSpotX
import dev.folia.domain.lyrics.lumiere.lumiereSmooth
import dev.folia.domain.lyrics.lumiere.lumiereToWorld
import dev.folia.domain.lyrics.lumiere.mixRgb
import dev.folia.gl.GlFlexBatch
import dev.folia.domain.lyrics.lumiere.scaleRgb
import dev.folia.domain.model.WordColor
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.gl.GlTextAtlas
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 关键字色在字身 / 光晕 / 闪点里的占比（其余是光色），与上游 `keywordColors.ts` 一致。 */
private const val KEYWORD_GLYPH_MIX = 0.6
private const val KEYWORD_HALO_MIX = 0.75
private const val KEYWORD_STAR_MIX = 0.55
private const val KEYWORD_STAR_WHITE = 0.35
private const val KEYWORD_HALO_GAIN = 1.25

/** 关键字色与光色混合：先提满关键字色相，混完再把最亮通道拉回光色亮度，保持「被光照亮」的观感。 */
internal fun lumiereKeywordLight(light: Rgb, keyword: Rgb, amount: Double): Rgb {
    val kwPeak = max(max(keyword.r, keyword.g), max(keyword.b, 1e-4))
    val hue = if (kwPeak > 1e-4) scaleRgb(keyword, 1.0 / kwPeak) else Rgb.WHITE
    val mixed = mixRgb(light, hue, amount)
    val mixedPeak = max(max(mixed.r, mixed.g), max(mixed.b, 1e-4))
    val target = max(max(light.r, light.g), max(light.b, 1e-4))
    return if (mixedPeak > 1e-4) scaleRgb(mixed, target / mixedPeak) else light
}

private fun rangeKeywordColor(ranges: List<WordColoring.ColorRange>, offset: Int): Long? {
    for (range in ranges) {
        if (offset < range.startOffset) return null
        if (offset < range.endOffset) return range.color
    }
    return null
}

/**
 * 歌词窗口的绘制：径迹、光晕、字、闪点、追字光斑。移植自上游 `text/lyricWindow.ts` 的装配部分。
 *
 * 排版与几何在 [LumiereWindowGeometry]（domain，后台构建）；这里只把每帧算出来的位置交给 GPU。
 * 必须每帧重建：所有量都是 t 的纯函数，所以拖动进度条、回跳都不会留下历史。
 */
class LumiereWindow(
    val geometry: LumiereWindowGeometry,
    private val raster: LumiereGlyphRaster,
    private val sprites: LumiereSprites,
    private val atlas: GlTextAtlas,
    /** 当前行字号（设备像素）。 */
    private val heroPx: Double,
    private val widthPx: Int,
    private val heightPx: Int,
    wordColors: List<WordColor> = emptyList(),
) {

    private val lineCount = geometry.geoms.size
    private val transforms = Array<LumiereLineTransform?>(lineCount) { LumiereLineTransform() }
    private val locals = Array(lineCount) { i ->
        val glyphCount = geometry.geoms[i].glyphs.size
        ArrayList<LumiereGlyphLocal>(glyphCount).also { list ->
            repeat(glyphCount) { list.add(LumiereGlyphLocal()) }
        }
    }
    private val worldXs = Array(lineCount) { i -> DoubleArray(geometry.geoms[i].glyphs.size) }
    private val worldYs = Array(lineCount) { i -> DoubleArray(geometry.geoms[i].glyphs.size) }
    private val lineCos = DoubleArray(lineCount)
    private val lineSin = DoubleArray(lineCount)
    private var lastAtlasClear = -100.0
    private var atlasMisses = 0
    private var entryCacheGen = -1
    private val entryCache = HashMap<String, GlTextAtlas.Entry>()
    private var prewarmCursor = 0

    /** 每行每个字素的关键字色（主题词色）；无词色或未命中为 null。 */
    private val keywordByLine: Array<Array<Rgb?>> = if (wordColors.isEmpty()) {
        Array(lineCount) { emptyArray() }
    } else {
        Array(lineCount) { li ->
            val geom = geometry.geoms[li]
            val ranges = WordColoring.buildRanges(geom.info.line.text, wordColors, enabled = true)
            if (ranges.isEmpty()) {
                emptyArray()
            } else {
                val graphemes = geom.info.graphemes
                var offset = 0
                Array(graphemes.size) { gi ->
                    val raw = rangeKeywordColor(ranges, offset)
                    offset += graphemes[gi].length
                    raw?.let { argb ->
                        Rgb(
                            ((argb shr 16) and 0xFF) / 255.0,
                            ((argb shr 8) and 0xFF) / 255.0,
                            (argb and 0xFF) / 255.0,
                        )
                    }
                }
            }
        }
    }

    /** 第 lineIndex 行第 glyphIndex 个字的关键字色；没有时为 null。 */
    fun keywordColor(lineIndex: Int, glyphIndex: Int): Rgb? =
        keywordByLine.getOrNull(lineIndex)?.getOrNull(glyphIndex)

    private class SpotPaths(
        val xs: List<Pair<LumiereGlyphTiming, Double>>,
        val ys: List<Pair<LumiereGlyphTiming, Double>>,
    )
    private val spotPathsCache = Array(lineCount) { arrayOfNulls<SpotPaths>(4) }

    private val trackSamples = LUMIERE_TRACK_SAMPLES + 1
    private val trackTimes = DoubleArray(trackSamples)
    private val trackXs = DoubleArray(trackSamples)
    private val trackYs = DoubleArray(trackSamples)
    private val trackCos = DoubleArray(trackSamples)
    private val trackSin = DoubleArray(trackSamples)
    private val trackScale = DoubleArray(trackSamples)
    private val trackX = DoubleArray(trackSamples)
    private val trackY = DoubleArray(trackSamples)
    private val trackTransforms = Array(trackSamples) { LumiereLineTransform() }
    private val trackLocal = LumiereGlyphLocal()

    private val rasterFontPx = raster.rasterFontPx(heroPx)
    private val trackWidth = max(1.0, heightPx / 900.0 * 1.6)

    /** 每行可见字（非空白）的点亮时刻，给爆闪选引爆的字。 */
    fun glyphTimes(lineIndex: Int): List<Pair<Int, Double>> {
        val info = geometry.geoms.getOrNull(lineIndex)?.info ?: return emptyList()
        return info.graphemes.indices
            .filter { info.graphemes[it].trim().isNotEmpty() }
            .map { it to info.timings[it].start }
    }

    /** 某个字在时刻 time 的位置（设备像素，含崩解偏移）与字号。 */
    fun glyphAnchor(lineIndex: Int, glyphIndex: Int, time: Double): Triple<Double, Double, Double>? {
        val geom = geometry.geoms.getOrNull(lineIndex) ?: return null
        val glyph = geom.glyphs.getOrNull(glyphIndex) ?: return null
        val transform = geometry.lineTransform(lineIndex, time)
        val local = geometry.glyphLocal(geom, glyph, time, transform)
        val world = lumiereToWorld(transform, Vec2(local.x, local.y))
        return Triple(world.x, world.y, heroPx * transform.scale * local.scale)
    }

    /**
     * @param intensity 整体亮度（进退场）
     * @param unlitAlpha 未唱字的不透明度
     */
    fun draw(
        batch: GlFlexBatch,
        time: Double,
        beams: List<ResolvedBeam>,
        litColor: Rgb,
        unlitColor: Rgb,
        unlitAlpha: Double,
        intensity: Double,
        hideTrails: Boolean,
    ) {
        if (intensity <= 0.002) return
        // 上一帧有字没放进图集：在「本帧还没有提交任何顶点」时整表重建。
        // 绝不能画到一半清空——已提交的顶点仍引用旧 UV，清空后会被同一帧新写入的字覆盖，
        // 整屏文字会瞬间变成别的字（每 1 秒一次的闪烁就是这么来的）。
        if (atlasMisses > 0 && time - lastAtlasClear > 1.0) {
            lastAtlasClear = time
            atlas.clear()
        }
        timeCursor = time
        atlasMisses = 0
        val range = geometry.activeRange(time)
        if (range.high < range.low) return
        val geoms = geometry.geoms
        for (i in range.low..range.high) {
            val transform = transforms[i]!!
            geometry.lineTransformInto(i, time, transform)
            val geom = geoms[i]
            val glyphs = geom.glyphs
            val localList = locals[i]
            val xs = worldXs[i]
            val ys = worldYs[i]
            val c = kotlin.math.cos(transform.rotation)
            val s = kotlin.math.sin(transform.rotation)
            lineCos[i] = c
            lineSin[i] = s
            val tx = transform.x
            val ty = transform.y
            val sc = transform.scale
            for (gi in glyphs.indices) {
                val glyph = glyphs[gi]
                val local = localList[gi]
                if (glyph.blank) {
                    xs[gi] = tx
                    ys[gi] = ty
                } else {
                    geometry.glyphLocalInto(geom, glyph, time, transform, local)
                    val lx = local.x
                    val ly = local.y
                    xs[gi] = tx + (lx * c - ly * s) * sc
                    ys[gi] = ty + (lx * s + ly * c) * sc
                }
            }
        }
        geometry.buildProtection(time, range.current, range.low, transforms)

        // 趟 1（加色）：光斑 → 径迹 → 光晕，都在字下面。
        batch.blend(true)
        for (i in range.low..range.high) drawSpot(batch, i, time, beams, litColor, intensity)
        if (!hideTrails) {
            for (i in range.low..range.high) drawTracks(batch, i, time, litColor, intensity)
        }
        for (i in range.low..range.high) drawHalos(batch, i, time, beams, litColor, unlitColor, unlitAlpha, intensity)

        // 趟 2（预乘）：字本体。
        batch.blend(false)
        for (i in range.low..range.high) drawGlyphs(batch, i, time, beams, litColor, unlitColor, unlitAlpha, intensity)

        // 趟 3（加色）：闪点压在字上。
        batch.blend(true)
        for (i in range.low..range.high) drawStars(batch, i, time, litColor, intensity)
    }

    private fun lineAlphaOf(index: Int, intensity: Double): Pair<Double, Double> {
        val transform = transforms[index] ?: return 0.0 to 1.0
        val alpha = transform.alpha * intensity
        val geom = geometry.geoms[index]
        val passed = index < transform.current ||
            (index == transform.current && transformPassed(geom, index))
        val passedDim = if (passed) {
            val age = transformPassedAge(geom)
            lumiereLerp(1.0, 0.75, lumiereClamp01(age / 2.5))
        } else {
            1.0
        }
        return alpha to passedDim
    }

    private var timeCursor = 0.0

    private fun transformPassed(geom: LumiereLineGeometry, index: Int): Boolean =
        timeCursor > geom.info.line.end

    private fun transformPassedAge(geom: LumiereLineGeometry): Double =
        max(0.0, timeCursor - geom.info.line.end)

    private fun drawGlyphs(
        batch: GlFlexBatch,
        index: Int,
        time: Double,
        beams: List<ResolvedBeam>,
        litColor: Rgb,
        unlitColor: Rgb,
        unlitAlpha: Double,
        intensity: Double,
    ) {
        timeCursor = time
        val geom = geometry.geoms[index]
        val transform = transforms[index] ?: return
        val localList = locals[index] ?: return
        val (lineAlpha, passedDim) = lineAlphaOf(index, intensity)
        if (lineAlpha <= 0.003) return
        val visible = lineAlpha > 0.003
        if (!visible) return
        val lineFontPx = heroPx * transform.scale
        val h = heightPx.toDouble()
        val xs = worldXs[index]
        val ys = worldYs[index]
        val glyphs = geom.glyphs
        val timings = geom.info.timings
        val maxScale = LUMIERE_MAX_WORD_SCALE
        val tfScale = transform.scale
        val tfRotation = transform.rotation
        val decay = geometryDecay()

        for (i in glyphs.indices) {
            val glyph = glyphs[i]
            if (glyph.blank) continue
            val local = localList[i]
            val wx = xs[i]
            val wy = ys[i]
            val fontPx = lineFontPx * local.scale
            if (fontPx < 1.0) continue
            val timing = timings[i]
            val lit = lumiereSmooth((time - timing.start) / max(timing.end - timing.start, LUMIERE_LIGHT_UP))
            val flash = lumiereFlashEnvelope(timing, time, 0.45)
            val illumination = compressLight(lightAt(beams, wx / h, wy / h))
            val heat = lumiereClamp01(illumination * 1.3 + flash * 0.2)
            val dissolve = 1 - lumiereClamp01(
                (lumiereDecayAmount(decay, timing.start, time) * glyph.driftSpeed - LUMIERE_DISSOLVE_FROM) / LUMIERE_DISSOLVE_SPAN,
            )
            val shield = geometry.shield(index, wx, wy, fontPx / 2, local.flying)
            val glyphAlpha = lineAlpha * passedDim * dissolve * (0.35 + 0.65 * local.gather) * shield
            if (glyphAlpha <= 0.004) continue
            // 没唱到的字也会被光柱照出来（冷色、半亮），唱到之后才是暖金色并带辉光。
            val revealed = min(1.0, unlitAlpha + illumination * 0.45 + local.flying * 0.4)
            val alpha = glyphAlpha * (revealed * (1 - lit) + lit * min(1.0, 0.55 + 0.4 * heat + 0.3 * local.flying))
            if (alpha <= 0.004) continue
            val hotMix = lumiereClamp01(0.08 * illumination + 0.1 * flash + 0.25 * local.flying)
            val coldMix = illumination * 0.35
            val keyword = keywordByLine.getOrNull(index)?.getOrNull(i)
            val litTint = if (keyword != null) lumiereKeywordLight(litColor, keyword, KEYWORD_GLYPH_MIX) else litColor
            val hotR = litTint.r + (1.0 - litTint.r) * hotMix
            val hotG = litTint.g + (1.0 - litTint.g) * hotMix
            val hotB = litTint.b + (1.0 - litTint.b) * hotMix
            val coldR = unlitColor.r + (litTint.r - unlitColor.r) * coldMix
            val coldG = unlitColor.g + (litTint.g - unlitColor.g) * coldMix
            val coldB = unlitColor.b + (litTint.b - unlitColor.b) * coldMix
            val tintR = coldR + (hotR - coldR) * lit
            val tintG = coldG + (hotG - coldG) * lit
            val tintB = coldB + (hotB - coldB) * lit

            val entry = entryOf(glyph.char) ?: continue
            val k = local.scale / maxScale * tfScale
            batch.quad(
                textureId = atlas.texture,
                cx = wx,
                cy = wy,
                halfW = entry.widthPx * k / 2,
                halfH = entry.heightPx * k / 2,
                rotation = tfRotation + local.rotation,
                u0 = entry.u0,
                v0 = entry.v0,
                u1 = entry.u1,
                v1 = entry.v1,
                r = tintR.toFloat(),
                g = tintG.toFloat(),
                b = tintB.toFloat(),
                a = alpha.toFloat(),
            )
        }
    }

    private fun drawHalos(
        batch: GlFlexBatch,
        index: Int,
        time: Double,
        beams: List<ResolvedBeam>,
        litColor: Rgb,
        unlitColor: Rgb,
        unlitAlpha: Double,
        intensity: Double,
    ) {
        timeCursor = time
        val geo = geometry.geoms[index]
        val transform = transforms[index] ?: return
        val localList = locals[index]
        val (lineAlpha, passedDim) = lineAlphaOf(index, intensity)
        if (lineAlpha <= 0.003) return
        val lineFontPx = heroPx * transform.scale
        val h = heightPx.toDouble()
        val xs = worldXs[index]
        val ys = worldYs[index]
        val glyphs = geo.glyphs
        val timings = geo.info.timings
        val decay = geometryDecay()
        for (i in glyphs.indices) {
            val glyph = glyphs[i]
            if (glyph.blank) continue
            val keyword = keywordByLine.getOrNull(index)?.getOrNull(i)
            val haloColor = if (keyword != null) lumiereKeywordLight(litColor, keyword, KEYWORD_HALO_MIX) else litColor
            val r = haloColor.r.toFloat()
            val g = haloColor.g.toFloat()
            val b = haloColor.b.toFloat()
            val haloGain = if (keyword != null) KEYWORD_HALO_GAIN else 1.0
            val local = localList[i]
            val wx = xs[i]
            val wy = ys[i]
            val fontPx = lineFontPx * local.scale
            val timing = timings[i]
            val lit = lumiereSmooth((time - timing.start) / max(timing.end - timing.start, LUMIERE_LIGHT_UP))
            if (lit <= 0.002) continue
            val flash = lumiereFlashEnvelope(timing, time, 0.45)
            val illumination = compressLight(lightAt(beams, wx / h, wy / h))
            val dissolve = 1 - lumiereClamp01(
                (lumiereDecayAmount(decay, timing.start, time) * glyph.driftSpeed - LUMIERE_DISSOLVE_FROM) / LUMIERE_DISSOLVE_SPAN,
            )
            val shield = geometry.shield(index, wx, wy, fontPx / 2, local.flying)
            val glyphAlpha = lineAlpha * passedDim * dissolve * (0.35 + 0.65 * local.gather) * shield
            // bloom 已经很强，光晕只做「局部更亮」的那一点，不能叠成一团白。
            val haloAlpha = glyphAlpha * lit * (0.03 + 0.14 * illumination + 0.08 * flash) * haloGain
            if (haloAlpha <= 0.003) continue
            val size = fontPx * (2.2 + 0.8 * illumination)
            batch.quad(
                textureId = sprites.dot,
                cx = wx,
                cy = wy,
                halfW = size / 2,
                halfH = size * 0.9 / 2,
                r = r,
                g = g,
                b = b,
                a = haloAlpha.toFloat(),
            )
        }
    }

    private fun drawStars(
        batch: GlFlexBatch,
        index: Int,
        time: Double,
        litColor: Rgb,
        intensity: Double,
    ) {
        timeCursor = time
        val geo = geometry.geoms[index]
        val transform = transforms[index] ?: return
        val localList = locals[index]
        val (lineAlpha, _) = lineAlphaOf(index, intensity)
        if (lineAlpha <= 0.003) return
        val lineFontPx = heroPx * transform.scale
        val xs = worldXs[index]
        val ys = worldYs[index]
        val glyphs = geo.glyphs
        val timings = geo.info.timings
        for (i in glyphs.indices) {
            val glyph = glyphs[i]
            if (glyph.blank) continue
            val keyword = keywordByLine.getOrNull(index)?.getOrNull(i)
            val baseStar = if (keyword != null) lumiereKeywordLight(litColor, keyword, KEYWORD_STAR_MIX) else litColor
            val starMixWhite = if (keyword != null) 1.0 - KEYWORD_STAR_WHITE else 0.5
            val starR = (baseStar.r + (1.0 - baseStar.r) * starMixWhite).toFloat()
            val starG = (baseStar.g + (1.0 - baseStar.g) * starMixWhite).toFloat()
            val starB = (baseStar.b + (1.0 - baseStar.b) * starMixWhite).toFloat()
            val timing = timings[i]
            val flash = lumiereFlashEnvelope(timing, time, 0.45)
            if (flash <= 0.004) continue
            val local = localList[i]
            val wx = xs[i]
            val wy = ys[i]
            val fontPx = lineFontPx * local.scale
            val shield = geometry.shield(index, wx, wy, fontPx / 2, local.flying)
            val starAlpha = lineAlpha * flash * 0.55 * shield
            if (starAlpha <= 0.003) continue
            // 亮点避开笔画中心，按种子上下错落；闪的过程中略微转动。
            val cx = wx + fontPx * glyph.starDx
            val cy = wy + fontPx * glyph.starDy
            val size = fontPx * glyph.starSize * (0.8 + 0.5 * flash)
            batch.quad(
                textureId = sprites.star,
                cx = cx,
                cy = cy,
                halfW = size / 2,
                halfH = size / 2,
                rotation = glyph.starRotation * (1 + (1 - flash) * 0.6),
                r = starR,
                g = starG,
                b = starB,
                a = starAlpha.toFloat(),
            )
        }
    }

    /** 追字光斑：沿行心线（横排）或列心线（竖排）按阅读顺序走。 */
    private fun drawSpot(
        batch: GlFlexBatch,
        index: Int,
        time: Double,
        beams: List<ResolvedBeam>,
        litColor: Rgb,
        intensity: Double,
    ) {
        timeCursor = time
        val geom = geometry.geoms[index]
        val transform = transforms[index] ?: return
        val (lineAlpha, _) = lineAlphaOf(index, intensity)
        if (lineAlpha <= 0.003) return
        val spotAlpha = lineAlpha *
            lumiereSmooth((time - geom.info.singStart + 0.3) / 0.3) *
            (1 - lumiereSmooth((time - geom.info.singEnd) / 0.6))
        if (spotAlpha <= 0.003) return
        val vertical = transform.toOrient >= 0.5
        val orient = if (vertical) 1 else 0
        val wrapValue = transform.wrap
        var localX: Double
        var localY: Double
        if (wrapValue <= 0.0) {
            val sp = spotPaths(index, orient, 0)
            localX = lumiereResolveSpotX(sp.xs, time)
            localY = lumiereResolveSpotX(sp.ys, time)
        } else if (wrapValue >= 1.0) {
            val sp = spotPaths(index, orient, 1)
            localX = lumiereResolveSpotX(sp.xs, time)
            localY = lumiereResolveSpotX(sp.ys, time)
        } else {
            val a = spotPaths(index, orient, 0)
            val b = spotPaths(index, orient, 1)
            localX = lumiereLerp(lumiereResolveSpotX(a.xs, time), lumiereResolveSpotX(b.xs, time), wrapValue)
            localY = lumiereLerp(lumiereResolveSpotX(a.ys, time), lumiereResolveSpotX(b.ys, time), wrapValue)
        }
        val c = lineCos[index]
        val s = lineSin[index]
        val worldX = transform.x + (localX * c - localY * s) * transform.scale
        val worldY = transform.y + (localX * s + localY * c) * transform.scale
        val size = heroPx * transform.scale * 5
        batch.quad(
            textureId = sprites.dot,
            cx = worldX,
            cy = worldY,
            halfW = size * (if (vertical) 1.0 else 1.6) / 2,
            halfH = size * (if (vertical) 1.6 else 1.0) / 2,
            rotation = transform.rotation,
            r = litColor.r.toFloat(),
            g = litColor.g.toFloat(),
            b = litColor.b.toFloat(),
            a = (0.07 * spotAlpha).toFloat(),
        )
    }

    /** 追字光斑沿线的逐字时间与坐标列表：按行/朝向/折行静态缓存，不再每帧 mapIndexed 建 Pair 列表。 */
    private fun spotPaths(index: Int, orient: Int, wrap: Int): SpotPaths {
        val slot = orient * 2 + wrap
        spotPathsCache[index][slot]?.let { return it }
        val geom = geometry.geoms[index]
        val path = geom.flow[orient][wrap].spots
        val timings = geom.info.timings
        val n = min(path.size, timings.size)
        val xs = ArrayList<Pair<LumiereGlyphTiming, Double>>(n)
        val ys = ArrayList<Pair<LumiereGlyphTiming, Double>>(n)
        for (i in 0 until n) {
            val timing = timings[i]
            val point = path[i]
            xs.add(timing to point.x)
            ys.add(timing to point.y)
        }
        val built = SpotPaths(xs, ys)
        spotPathsCache[index][slot] = built
        return built
    }

    /** 径迹：字在画面上过去 TRACK_TIME 秒里真正走过的路（叠加了行本身的移动、转动与缩放）。 */
    private fun drawTracks(batch: GlFlexBatch, index: Int, time: Double, litColor: Rgb, intensity: Double) {
        timeCursor = time
        val geom = geometry.geoms[index]
        val transform = transforms[index] ?: return
        val slideStart = transform.slideStart
        if (!slideStart.isFinite()) return
        if (time > slideStart + LUMIERE_SLIDE + LUMIERE_TRACK_TIME) return
        val from = max(slideStart, time - LUMIERE_TRACK_TIME)
        if (time - from < 1e-3) return
        val (lineAlpha, passedDim) = lineAlphaOf(index, intensity)
        val alpha = lineAlpha * passedDim
        if (alpha <= 0.003) return

        val samples = trackSamples
        val times = trackTimes
        val sampleTransforms = trackTransforms
        var anyFly = false
        for (s in 0 until samples) {
            val sampleTime = from + (time - from) * s / LUMIERE_TRACK_SAMPLES
            times[s] = sampleTime
            val st = sampleTransforms[s]
            geometry.lineTransformInto(index, sampleTime, st)
            if (st.fly) anyFly = true
        }
        if (!anyFly) return

        val cosArr = trackCos
        val sinArr = trackSin
        val scaleArr = trackScale
        val xArr = trackX
        val yArr = trackY
        for (s in 0 until samples) {
            val st = sampleTransforms[s]
            cosArr[s] = kotlin.math.cos(st.rotation)
            sinArr[s] = kotlin.math.sin(st.rotation)
            scaleArr[s] = st.scale
            xArr[s] = st.x
            yArr[s] = st.y
        }
        val xs = trackXs
        val ys = trackYs
        val r = litColor.r.toFloat()
        val g = litColor.g.toFloat()
        val b = litColor.b.toFloat()
        val scratch = trackLocal
        val glyphs = geom.glyphs
        for (gi in glyphs.indices) {
            val glyph = glyphs[gi]
            if (glyph.blank) continue
            var length = 0.0
            var previousX = 0.0
            var previousY = 0.0
            var hasPrevious = false
            var fontPx = heroPx
            var flying = 0.0
            val wobblePhase = glyph.flight.wobble
            for (s in 0 until samples) {
                val st = sampleTransforms[s]
                geometry.glyphLocalInto(geom, glyph, times[s], st, scratch)
                val c = cosArr[s]
                val sn = sinArr[s]
                val sc = scaleArr[s]
                val lx = scratch.x
                val ly = scratch.y
                val worldX = xArr[s] + (lx * c - ly * sn) * sc
                val worldY = yArr[s] + (lx * sn + ly * c) * sc
                fontPx = heroPx * sc * scratch.scale
                flying = scratch.flying
                val wobble = sin(s * 0.9 + wobblePhase + times[s] * 6) * heroPx * 0.02
                val x = worldX + wobble
                val y = worldY - wobble * 0.6
                xs[s] = x
                ys[s] = y
                if (hasPrevious) length += hypot(x - previousX, y - previousY)
                previousX = x
                previousY = y
                hasPrevious = true
            }
            // 径迹越长（字飞得越快）越亮；几乎不动的字不留径迹。
            val strength = min(1.0, length / (heroPx * 3))
            if (strength <= 0.05) continue
            val headX = xs[samples - 1]
            val headY = ys[samples - 1]
            val shield = geometry.shield(index, headX, headY, fontPx / 2, flying)
            val trackAlpha = alpha * 0.55 * strength * shield
            if (trackAlpha <= 0.003) continue
            val a = trackAlpha.toFloat()
            for (s in 1 until samples) {
                batch.line(xs[s - 1], ys[s - 1], xs[s], ys[s], trackWidth, r, g, b, a)
            }
        }
    }

    private fun geometryDecay() = geometry.decay

    /**
     * 取字形条目（按图集 generation 缓存）。图集满时返回 null——这一帧少画一个字，绝不清空图集：
     * 清空会让本帧已提交的顶点采到别的字。整表重建只在 [draw] 开头做。
     */
    private fun entryOf(char: String): GlTextAtlas.Entry? {
        if (entryCacheGen != atlas.generation) {
            entryCacheGen = atlas.generation
            entryCache.clear()
        }
        entryCache[char]?.let { return it }
        val entry = raster.entry(char, rasterFontPx)
        if (entry == null) {
            atlasMisses += 1
            return null
        }
        entryCache[char] = entry
        return entry
    }

    /**
     * 提前把少量尚未入图集的字素栅格进图集（每帧预算），把换行/切段时集中出现的
     * Canvas 栅格 + 纹理上传摊到之前的空闲帧里，避免整屏新字在同一帧卡一下。
     */
    fun prewarmGlyphs(budget: Int = 2): Int {
        val geoms = geometry.geoms
        if (geoms.isEmpty() || budget <= 0) return 0
        if (entryCacheGen != atlas.generation) {
            entryCacheGen = atlas.generation
            entryCache.clear()
        }
        var built = 0
        var scanned = 0
        val scanLimit = lineCount * 2
        while (built < budget && scanned < scanLimit) {
            val line = prewarmCursor % lineCount
            prewarmCursor = (prewarmCursor + 1) % lineCount
            scanned += 1
            val glyphs = geoms[line].glyphs
            for (gi in glyphs.indices) {
                val glyph = glyphs[gi]
                if (glyph.blank) continue
                val char = glyph.char
                if (entryCache.containsKey(char)) continue
                val entry = raster.entry(char, rasterFontPx)
                if (entry == null) return built
                entryCache[char] = entry
                built += 1
                if (built >= budget) break
            }
        }
        return built
    }
}
