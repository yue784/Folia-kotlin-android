package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.HanabiEase
import dev.folia.domain.lyrics.hanabi.HanabiEase.TAU
import dev.folia.domain.lyrics.hanabi.HanabiPalette
import dev.folia.domain.lyrics.hanabi.HanabiRandom
import dev.folia.domain.lyrics.hanabi.HanabiTextLayout
import dev.folia.domain.lyrics.hanabi.OrnamentKind
import dev.folia.domain.lyrics.hanabi.OrnamentLayer
import dev.folia.domain.lyrics.hanabi.OrnamentPlacement
import dev.folia.domain.lyrics.hanabi.OrnamentSpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * MG 装饰件（上游 `mg/ornamentKit.ts` + `ornamentShapes.ts` + `ornamentParticles.ts` + `ornamentLines.ts`）。
 *
 * 坐标与文字引擎的本地坐标一致（都在镜头容器里）；[HanabiOrnament.draw] 每帧只由时间决定画面。
 * 形状在构建时算好（落点、数量、颜色、随机量），逐帧只算 transform 与 alpha；线类每帧重新取点。
 */
class HanabiOrnament(
    private val spec: OrnamentSpec,
    val start: Double,
    val end: Double,
    private val body: (HanabiPainter, Double) -> Unit,
) {
    val layer: OrnamentLayer get() = spec.layer

    /** 入场前、退场后整件不画。 */
    fun draw(time: Double, painter: HanabiPainter) {
        if (time < start || time > end) return
        body(painter, time)
    }
}

/** 逐帧绘制的画笔：把装饰件的本地坐标交给场景矩阵。 */
class HanabiPainter(
    val batch: HanabiBatch,
    val matrix: HanabiMatrix,
    val atlas: Int,
    val glyphs: HanabiGlyphs,
    val textures: IntArray,
) {
    fun quad(tex: Int, x: Double, y: Double, w: Double, h: Double, rotation: Double, color: Int, alpha: Double) {
        HanabiDraw.quad(batch, matrix, textures[tex], x, y, w, h, rotation, color, alpha)
    }

    fun quadUv(
        tex: Int, x: Double, y: Double, w: Double, h: Double, rotation: Double, color: Int, alpha: Double,
        u0: Float, v0: Float, u1: Float, v1: Float,
    ) {
        HanabiDraw.quad(batch, matrix, textures[tex], x, y, w, h, rotation, color, alpha, u0, v0, u1, v1)
    }

    /** 一个字（印章里的花 / 火 / 夏…）：直接从字形图集取，尺寸与文字引擎同一套换算。 */
    fun glyph(char: String, sizePx: Double, x: Double, y: Double, rotation: Double, color: Int, alpha: Double) {
        glyph(char, sizePx, x, y, rotation, color, alpha, serif = false, style = 0)
    }

    /** 画框装饰的字：主题字体、字重 700（上游 overlay.ts 的 resolveThemeFontWeight(theme, 700)）。 */
    fun glyphOverlay(char: String, sizePx: Double, x: Double, y: Double, rotation: Double, color: Int, alpha: Double) {
        glyph(char, sizePx, x, y, rotation, color, alpha, serif = false, style = 1)
    }

    /**
     * 印章用的衬线字（上游 `STAMP_FONT`：明朝体 900）。
     *
     * 印章是整个装饰库里唯一一处**不跟歌词同字体**的字——它要的是印章的硬边，
     * 不是歌词的圆润。两者共用图集，但各自一栏，UV 不冲突。
     */
    fun glyphSerif(char: String, sizePx: Double, x: Double, y: Double, rotation: Double, color: Int, alpha: Double) {
        glyph(char, sizePx, x, y, rotation, color, alpha, serif = true, style = 0)
    }

    private fun glyph(
        char: String,
        sizePx: Double,
        x: Double,
        y: Double,
        rotation: Double,
        color: Int,
        alpha: Double,
        serif: Boolean,
        style: Int,
    ) {
        if (alpha <= 0.004 || sizePx <= 1) return
        val entry = glyphs.entry(char, sizePx, 0, serif, style) ?: return
        val halfW = entry.cell / 2 * (sizePx / entry.px) * matrix.scale
        val halfH = halfW
        val c = Math.cos(rotation + matrix.rotation)
        val s = Math.sin(rotation + matrix.rotation)
        val lx = doubleArrayOf(-halfW, halfW, halfW, -halfW)
        val ly = doubleArrayOf(-halfH, -halfH, halfH, halfH)
        val cx = matrix.applyX(x, y)
        val cy = matrix.applyY(x, y)
        val xs = DoubleArray(4)
        val ys = DoubleArray(4)
        for (i in 0..3) {
            xs[i] = cx + lx[i] * c - ly[i] * s
            ys[i] = cy + lx[i] * s + ly[i] * c
        }
        batch.quadPoints(
            atlas, xs, ys, entry.u0, entry.v0, entry.u1, entry.v1,
            HanabiDraw.r(color), HanabiDraw.g(color), HanabiDraw.b(color),
            alpha.coerceIn(0.0, 1.0).toFloat(),
        )
    }
}

/**
 * 装饰件的公共底座：按 placement 算出「落点」（静态点或跟着某个字走）、取色、数量、入场 / 退场进度。
 * 每种装饰件只写自己的形状与动态。
 */
class HanabiKit(
    val spec: OrnamentSpec,
    val width: Double,
    val height: Double,
    seed: String,
    val palette: HanabiPalette,
    val bounds: HanabiTextLayout.Bounds,
    private val anchorsAt: (Double) -> List<HanabiText.Anchor>,
    enterAt: Double,
    val exitAt: Double,
    val exitDuration: Double,
    amount: Double,
    val textures: IntArray,
) {

    class Site(
        var x: Double,
        var y: Double,
        var w: Double,
        var h: Double,
        var angle: Double,
        var glyph: Int = -1,
        var start: Double = 0.0,
        var hollow: Boolean = false,
    )

    class GlyphInfo(
        val index: Int,
        val char: String,
        val x: Double,
        val y: Double,
        val size: Double,
        val sungAt: Double,
        val sungEnd: Double,
        val landedAt: Double,
    )

    class SitePos(var x: Double = 0.0, var y: Double = 0.0, var alpha: Double = 1.0, var size: Double = 0.0)

    val rng: () -> Double = HanabiRandom.rng("$seed:ornament:${spec.kind.key}:${spec.placement.key}")
    val start: Double = enterAt + spec.delay
    val end: Double = exitAt + max(0.0, exitDuration)
    val cx: Double = bounds.x + bounds.width / 2
    val cy: Double = bounds.y + bounds.height / 2
    val hw: Double = max(1.0, bounds.width / 2)
    val hh: Double = max(1.0, bounds.height / 2)

    /** 静止排好时的字（去掉空白）。 */
    val glyphsInfo: List<GlyphInfo>

    /** 参考尺寸：静止时字号的中位数（已乘 spec.scale）。 */
    val size: Double

    /** 排好之后的中位字号（未乘 scale）：落点尺寸、间距都按它算。 */
    val base: Double
    val vertical: Boolean
    private val sung: List<Double>
    private val factor: Double
    val pad: Double

    init {
        val initial = anchorsAt(enterAt)
        var landed = enterAt
        for (anchor in initial) landed = max(landed, anchor.landedAt)
        val settle = min(exitAt - 1e-3, landed + 0.05)
        val settled = if (settle > enterAt) anchorsAt(settle) else initial
        glyphsInfo = settled.mapIndexedNotNull { index, anchor ->
            if (anchor.blank) null else GlyphInfo(
                index, anchor.char, anchor.x, anchor.y, anchor.size,
                anchor.sungAt, anchor.sungEnd, anchor.landedAt,
            )
        }
        val sizes = glyphsInfo.map { it.size }.sorted()
        base = if (sizes.isNotEmpty()) {
            sizes[sizes.size / 2]
        } else {
            maxOf(12.0, min(hw, hh) * 0.8, min(width, height) * 0.06)
        }
        size = base * max(0.1, spec.scale)
        pad = base * 0.35
        var isVertical = false
        if (glyphsInfo.size > 1) {
            val xs = glyphsInfo.map { it.x }
            val ys = glyphsInfo.map { it.y }
            isVertical = (ys.max() - ys.min()) > (xs.max() - xs.min()) * 1.3
        }
        vertical = isVertical
        sung = glyphsInfo.map { it.sungAt }.sorted()
        factor = max(0.0, amount) * (0.35 + 0.9 * HanabiEase.clamp01(spec.density))
    }

    /** base × 密度 × 数量倍率（至少 min，倍率为 0 时为 0）。 */
    fun count(baseCount: Double, min: Int = 1): Int = HanabiEase.countOf(factor, baseCount, min)

    fun color(i: Int): Int {
        fun pick(list: List<Int>, fallback: Int): Int =
            if (list.isEmpty()) fallback else list[((i % list.size) + list.size) % list.size]
        return when (spec.color.key) {
            "spark" -> pick(palette.sparks, palette.accent)
            "block" -> pick(palette.blocks, palette.accent)
            "paper" -> palette.paper
            "glow" -> palette.glow
            else -> palette.accent
        }
    }

    fun sites(mode: String, maxGlyphSites: Int): List<Site> {
        fun make(x: Double, y: Double, w: Double, h: Double, angle: Double): Site =
            Site(x, y, w, h, angle, -1, start, false)

        return when (spec.placement) {
            OrnamentPlacement.BEHIND -> listOf(make(cx, cy, hw, hh, -PI / 2))
            OrnamentPlacement.AROUND -> listOf(
                Site(cx, cy, hw + pad, hh + pad, -PI / 2, -1, start, mode == "scatter"),
            )
            OrnamentPlacement.CORNERS -> listOf(
                doubleArrayOf(-1.0, -1.0), doubleArrayOf(1.0, -1.0),
                doubleArrayOf(1.0, 1.0), doubleArrayOf(-1.0, 1.0),
            ).mapIndexed { k, corner ->
                val sx = corner[0]
                val sy = corner[1]
                Site(
                    cx + sx * (hw + pad * 0.6), cy + sy * (hh + pad * 0.6),
                    base * 0.6, base * 0.6, atan2(sy, sx), -1, start + k * 0.07, false,
                )
            }
            OrnamentPlacement.LINE_START -> listOf(
                if (vertical) make(cx, cy - hh - pad, base * 0.7, base * 0.7, -PI / 2)
                else make(cx - hw - pad, cy, base * 0.7, base * 0.7, PI),
            )
            OrnamentPlacement.LINE_END -> listOf(
                if (vertical) make(cx, cy + hh + pad, base * 0.7, base * 0.7, PI / 2)
                else make(cx + hw + pad, cy, base * 0.7, base * 0.7, 0.0),
            )
            OrnamentPlacement.SCREEN -> listOf(make(0.0, 0.0, width * 0.55, height * 0.55, -PI / 2))
            OrnamentPlacement.GLYPHS -> {
                if (glyphsInfo.isEmpty()) return listOf(make(cx, cy, hw, hh, -PI / 2))
                val limit = max(1, min(glyphsInfo.size, maxGlyphSites))
                (0 until limit).map { i ->
                    val g = glyphsInfo[((i + 0.5) * glyphsInfo.size / limit).toInt().coerceIn(0, glyphsInfo.size - 1)]
                    Site(g.x, g.y, g.size * 0.55, g.size * 0.55, -PI / 2, g.index, max(start, g.sungAt), false)
                }
            }
        }
    }

    private var cachedTime = Double.NaN
    private var cached: List<HanabiText.Anchor> = emptyList()

    fun anchors(time: Double): List<HanabiText.Anchor> {
        if (time != cachedTime) {
            cachedTime = time
            cached = anchorsAt(time)
        }
        return cached
    }

    fun pos(site: Site, list: List<HanabiText.Anchor>, out: SitePos): SitePos {
        val anchor = if (site.glyph >= 0) list.getOrNull(site.glyph) else null
        if (anchor != null) {
            out.x = anchor.x
            out.y = anchor.y
            out.alpha = anchor.alpha
            out.size = anchor.size
        } else {
            out.x = site.x
            out.y = site.y
            out.alpha = 1.0
            out.size = max(site.w, site.h)
        }
        return out
    }

    /** 退场进度 0..1（stagger 秒让不同件错开）。 */
    fun exit(time: Double, stagger: Double = 0.0): Double {
        val span = max(0.05, exitDuration)
        return HanabiEase.clamp01((time - exitAt - stagger) / max(0.05, span - stagger))
    }

    /** 散布点（相对落点中心的偏移）。 */
    fun scatter(site: Site): DoubleArray {
        if (!site.hollow) return doubleArrayOf((rng() * 2 - 1) * site.w, (rng() * 2 - 1) * site.h)
        // 围绕：落在包围盒外的一圈里。
        val ow = site.w + base * 1.3
        val oh = site.h + base * 1.0
        for (tryIndex in 0 until 12) {
            val x = (rng() * 2 - 1) * ow
            val y = (rng() * 2 - 1) * oh
            if (abs(x) > site.w || abs(y) > site.h) return doubleArrayOf(x, y)
        }
        val a = rng() * PI * 2
        return doubleArrayOf(cos(a) * ow, sin(a) * oh)
    }

    /** 最近一个在 time 之前被唱到的字的时刻（没有则 −∞）。 */
    fun lastSung(time: Double): Double {
        var result = Double.NEGATIVE_INFINITY
        for (at in sung) {
            if (at > time) break
            result = at
        }
        return result
    }

    /** 字被唱到的触发时刻列表；没有字（间奏）时按入场到退场均匀排。 */
    fun triggers(count: Int): List<Pair<Double, GlyphInfo?>> {
        if (glyphsInfo.isNotEmpty()) {
            val limit = max(1, min(glyphsInfo.size, count))
            return (0 until limit).map { i ->
                val g = glyphsInfo[((i + 0.5) * glyphsInfo.size / limit).toInt().coerceIn(0, glyphsInfo.size - 1)]
                max(start, g.sungAt) to g
            }
        }
        val span = max(0.5, exitAt - start)
        return (0 until count).map { i -> (start + span * i / count) to null }
    }

}

/** 一个装饰件的可见时间窗（`createOrnament` 用）。 */
object HanabiOrnamentFactory {

    fun create(
        spec: OrnamentSpec,
        width: Double,
        height: Double,
        seed: String,
        palette: HanabiPalette,
        bounds: HanabiTextLayout.Bounds,
        anchorsAt: (Double) -> List<HanabiText.Anchor>,
        enterAt: Double,
        exitAt: Double,
        exitDuration: Double,
        amount: Double,
        textures: IntArray,
    ): HanabiOrnament {
        val kit = HanabiKit(
            spec, width, height, seed, palette, bounds, anchorsAt,
            enterAt, exitAt, exitDuration, amount, textures,
        )
        val builder: ((HanabiKit) -> (HanabiPainter, Double) -> Unit)? = if (amount <= 0) null else when (spec.kind) {
            OrnamentKind.RING -> ::ringOrnament
            OrnamentKind.SPOKES -> ::spokesOrnament
            OrnamentKind.SPARKLE -> ::sparkleOrnament
            OrnamentKind.ORBIT -> ::orbitOrnament
            OrnamentKind.CHEVRONS -> ::chevronsOrnament
            OrnamentKind.BRACKETS -> ::bracketsOrnament
            OrnamentKind.CROSS -> ::crossOrnament
            OrnamentKind.ZIGZAG -> ::zigzagOrnament
            OrnamentKind.WAVE -> ::waveOrnament
            OrnamentKind.HALFTONE -> ::halftoneOrnament
            OrnamentKind.CONFETTI -> ::confettiOrnament
            OrnamentKind.SHARDS -> ::shardsOrnament
            OrnamentKind.DASH_CIRCLE -> ::dashCircleOrnament
            OrnamentKind.SQUARES -> ::squaresOrnament
            OrnamentKind.STREAKS -> ::streaksOrnament
            OrnamentKind.PETALS -> ::petalsOrnament
            OrnamentKind.STAMP -> ::stampOrnament
            OrnamentKind.RAYS -> ::raysOrnament
            OrnamentKind.UNDERLINE -> ::underlineOrnament
            OrnamentKind.DOTS_LINE -> ::dotsLineOrnament
            OrnamentKind.GLINTS -> ::glintsOrnament
        }
        val impl = builder?.invoke(kit)
        // 跟字触发的件可能比 enterAt + delay 更早（delay 为负）或更晚开始：以两者中较早的为窗口起点。
        val firstSung = kit.glyphsInfo.minOfOrNull { it.sungAt } ?: Double.POSITIVE_INFINITY
        val from = min(kit.start, firstSung) - 0.05
        return HanabiOrnament(spec, from, kit.end) { painter, time -> impl?.invoke(painter, time) }
    }
}
