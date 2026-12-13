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
import dev.folia.gl.GlTextAtlas
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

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
) {

    private val lineCount = geometry.geoms.size
    private val transforms = arrayOfNulls<LumiereLineTransform>(lineCount)
    private val locals = arrayOfNulls<ArrayList<LumiereGlyphLocal>>(lineCount)
    private var lastAtlasClear = -100.0
    private var atlasMisses = 0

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
            transforms[i] = geometry.lineTransform(i, time)
            val geom = geoms[i]
            val list = locals[i] ?: ArrayList<LumiereGlyphLocal>(geom.glyphs.size).also { locals[i] = it }
            list.clear()
            val transform = transforms[i]!!
            for (glyph in geom.glyphs) {
                list += if (glyph.blank) LumiereGlyphLocal(0.0, 0.0, 0.0, 1.0, 0.0, glyph.scale)
                else geometry.glyphLocal(geom, glyph, time, transform)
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

        geom.glyphs.forEachIndexed { i, glyph ->
            if (glyph.blank) return@forEachIndexed
            val local = localList[i]
            val world = lumiereToWorld(transform, Vec2(local.x, local.y))
            val fontPx = lineFontPx * local.scale
            if (fontPx < 1.0) return@forEachIndexed
            val timing = geom.info.timings[i]
            val lit = lumiereSmooth((time - timing.start) / max(timing.end - timing.start, LUMIERE_LIGHT_UP))
            val flash = lumiereFlashEnvelope(timing, time, 0.45)
            val illumination = compressLight(lightAt(beams, world.x / h, world.y / h))
            val heat = lumiereClamp01(illumination * 1.3 + flash * 0.2)
            val dissolve = 1 - lumiereClamp01(
                (lumiereDecayAmount(geometryDecay(), timing.start, time) * glyph.driftSpeed - LUMIERE_DISSOLVE_FROM) / LUMIERE_DISSOLVE_SPAN,
            )
            val shield = geometry.shield(index, world.x, world.y, fontPx / 2, local.flying)
            val glyphAlpha = lineAlpha * passedDim * dissolve * (0.35 + 0.65 * local.gather) * shield
            if (glyphAlpha <= 0.004) return@forEachIndexed
            // 没唱到的字也会被光柱照出来（冷色、半亮），唱到之后才是暖金色并带辉光。
            val revealed = min(1.0, unlitAlpha + illumination * 0.45 + local.flying * 0.4)
            val alpha = glyphAlpha * (revealed * (1 - lit) + lit * min(1.0, 0.55 + 0.4 * heat + 0.3 * local.flying))
            if (alpha <= 0.004) return@forEachIndexed
            val hot = mixRgb(litColor, Rgb.WHITE, lumiereClamp01(0.08 * illumination + 0.1 * flash + 0.25 * local.flying))
            val cold = mixRgb(unlitColor, litColor, illumination * 0.35)
            val tint = mixRgb(cold, hot, lit)

            val entry = glyphEntry(glyph.char) ?: return@forEachIndexed
            val k = local.scale / LUMIERE_MAX_WORD_SCALE * transform.scale
            batch.quad(
                textureId = atlas.texture,
                cx = world.x,
                cy = world.y,
                halfW = entry.widthPx * k / 2,
                halfH = entry.heightPx * k / 2,
                rotation = transform.rotation + local.rotation,
                u0 = entry.u0,
                v0 = entry.v0,
                u1 = entry.u1,
                v1 = entry.v1,
                r = tint.r.toFloat(),
                g = tint.g.toFloat(),
                b = tint.b.toFloat(),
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
        val geom = geometry.geoms[index]
        val transform = transforms[index] ?: return
        val localList = locals[index] ?: return
        val (lineAlpha, passedDim) = lineAlphaOf(index, intensity)
        if (lineAlpha <= 0.003) return
        val lineFontPx = heroPx * transform.scale
        val h = heightPx.toDouble()
        geom.glyphs.forEachIndexed { i, glyph ->
            if (glyph.blank) return@forEachIndexed
            val local = localList[i]
            val world = lumiereToWorld(transform, Vec2(local.x, local.y))
            val fontPx = lineFontPx * local.scale
            val timing = geom.info.timings[i]
            val lit = lumiereSmooth((time - timing.start) / max(timing.end - timing.start, LUMIERE_LIGHT_UP))
            if (lit <= 0.002) return@forEachIndexed
            val flash = lumiereFlashEnvelope(timing, time, 0.45)
            val illumination = compressLight(lightAt(beams, world.x / h, world.y / h))
            val dissolve = 1 - lumiereClamp01(
                (lumiereDecayAmount(geometryDecay(), timing.start, time) * glyph.driftSpeed - LUMIERE_DISSOLVE_FROM) / LUMIERE_DISSOLVE_SPAN,
            )
            val shield = geometry.shield(index, world.x, world.y, fontPx / 2, local.flying)
            val glyphAlpha = lineAlpha * passedDim * dissolve * (0.35 + 0.65 * local.gather) * shield
            // bloom 已经很强，光晕只做「局部更亮」的那一点，不能叠成一团白。
            val haloAlpha = glyphAlpha * lit * (0.03 + 0.14 * illumination + 0.08 * flash)
            if (haloAlpha <= 0.003) return@forEachIndexed
            val size = fontPx * (2.2 + 0.8 * illumination)
            batch.quad(
                textureId = sprites.dot,
                cx = world.x,
                cy = world.y,
                halfW = size / 2,
                halfH = size * 0.9 / 2,
                r = litColor.r.toFloat(),
                g = litColor.g.toFloat(),
                b = litColor.b.toFloat(),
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
        val geom = geometry.geoms[index]
        val transform = transforms[index] ?: return
        val localList = locals[index] ?: return
        val (lineAlpha, _) = lineAlphaOf(index, intensity)
        if (lineAlpha <= 0.003) return
        val lineFontPx = heroPx * transform.scale
        geom.glyphs.forEachIndexed { i, glyph ->
            if (glyph.blank) return@forEachIndexed
            val timing = geom.info.timings[i]
            val flash = lumiereFlashEnvelope(timing, time, 0.45)
            if (flash <= 0.004) return@forEachIndexed
            val local = localList[i]
            val world = lumiereToWorld(transform, Vec2(local.x, local.y))
            val fontPx = lineFontPx * local.scale
            val shield = geometry.shield(index, world.x, world.y, fontPx / 2, local.flying)
            val starAlpha = lineAlpha * flash * 0.55 * shield
            if (starAlpha <= 0.003) return@forEachIndexed
            // 亮点避开笔画中心，按种子上下错落；闪的过程中略微转动。
            val cx = world.x + fontPx * glyph.starDx
            val cy = world.y + fontPx * glyph.starDy
            val size = fontPx * glyph.starSize * (0.8 + 0.5 * flash)
            val starTint = mixRgb(litColor, Rgb.WHITE, 0.5)
            batch.quad(
                textureId = sprites.star,
                cx = cx,
                cy = cy,
                halfW = size / 2,
                halfH = size / 2,
                rotation = glyph.starRotation * (1 + (1 - flash) * 0.6),
                r = starTint.r.toFloat(),
                g = starTint.g.toFloat(),
                b = starTint.b.toFloat(),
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
        fun spotOf(wrap: Int): Vec2 {
            val path = geom.flow[if (vertical) 1 else 0][wrap].spots
            val xs = geom.glyphs.mapIndexed { i, _ -> geom.info.timings[i] to path[i].x }
            val ys = geom.glyphs.mapIndexed { i, _ -> geom.info.timings[i] to path[i].y }
            return Vec2(lumiereResolveSpotX(xs, time), lumiereResolveSpotX(ys, time))
        }
        val local = when {
            transform.wrap <= 0 -> spotOf(0)
            transform.wrap >= 1 -> spotOf(1)
            else -> lumiereLerpPoint(spotOf(0), spotOf(1), transform.wrap)
        }
        val world = lumiereToWorld(transform, local)
        val size = heroPx * transform.scale * 5
        batch.quad(
            textureId = sprites.dot,
            cx = world.x,
            cy = world.y,
            halfW = size * (if (vertical) 1.0 else 1.6) / 2,
            halfH = size * (if (vertical) 1.6 else 1.0) / 2,
            rotation = transform.rotation,
            r = litColor.r.toFloat(),
            g = litColor.g.toFloat(),
            b = litColor.b.toFloat(),
            a = (0.07 * spotAlpha).toFloat(),
        )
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

        val samples = LUMIERE_TRACK_SAMPLES + 1
        val times = DoubleArray(samples) { from + (time - from) * it / LUMIERE_TRACK_SAMPLES }
        val sampleTransforms = arrayOfNulls<LumiereLineTransform>(samples)
        for (s in 0 until samples) sampleTransforms[s] = geometry.lineTransform(index, times[s])
        if (sampleTransforms.none { it?.fly == true }) return

        val xs = DoubleArray(samples)
        val ys = DoubleArray(samples)
        val color = litColor
        geom.glyphs.forEach { glyph ->
            if (glyph.blank) return@forEach
            var length = 0.0
            var previousX = 0.0
            var previousY = 0.0
            var hasPrevious = false
            var fontPx = heroPx
            var flying = 0.0
            for (s in 0 until samples) {
                val st = sampleTransforms[s]!!
                val local = geometry.glyphLocal(geom, glyph, times[s], st)
                val world = lumiereToWorld(st, Vec2(local.x, local.y))
                fontPx = heroPx * st.scale * local.scale
                flying = local.flying
                val wobble = sin(s * 0.9 + glyph.flight.wobble + times[s] * 6) * heroPx * 0.02
                val x = world.x + wobble
                val y = world.y - wobble * 0.6
                xs[s] = x
                ys[s] = y
                if (hasPrevious) length += hypot(x - previousX, y - previousY)
                previousX = x
                previousY = y
                hasPrevious = true
            }
            // 径迹越长（字飞得越快）越亮；几乎不动的字不留径迹。
            val strength = min(1.0, length / (heroPx * 3))
            if (strength <= 0.05) return@forEach
            val headX = xs[samples - 1]
            val headY = ys[samples - 1]
            val shield = geometry.shield(index, headX, headY, fontPx / 2, flying)
            val trackAlpha = alpha * 0.55 * strength * shield
            if (trackAlpha <= 0.003) return@forEach
            for (s in 1 until samples) {
                batch.line(
                    xs[s - 1], ys[s - 1], xs[s], ys[s], trackWidth,
                    color.r.toFloat(), color.g.toFloat(), color.b.toFloat(), trackAlpha.toFloat(),
                )
            }
        }
    }

    private fun geometryDecay() = geometry.decay

    /**
     * 取字形条目。图集满时返回 null——这一帧少画一个字，绝不清空图集：
     * 清空会让本帧已提交的顶点采到别的字。整表重建只在 [draw] 开头做。
     */
    private fun glyphEntry(char: String): GlTextAtlas.Entry? {
        val entry = raster.entry(char, rasterFontPx)
        if (entry == null) atlasMisses += 1
        return entry
    }
}
