package dev.folia.player.ui.player.lyric

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.LyricStyleMath
import dev.folia.domain.lyrics.style.LyricViewport
import dev.folia.domain.lyrics.style.SemanticLayout
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 心象（上游 `cadenza/VisualizerCadenza.tsx` + `cadenzaPlacements.ts` + `cadenzaEnvelopes.ts`）。
 *
 * 上游把整行交给 pretext 换行、切成按词的 fragment，再给每个 fragment 算一个**落点**：
 *  - 先按「语义权重 × 中心偏置」选出唯一一个 hero 词，强调系数 1.46；
 *  - hero 放正中（`preferredX = -width/2`），其余词从自己的基准排版位置出发；
 *  - 离 hero 太近的，沿「远离 hero」的方向推出去，最小间距
 *    `heroWidth*0.34 + wordWidth*0.52 + padding*2`（`cadenzaPlacements.ts:235`）；
 *  - 再以 `fontPx*0.14` 为步长做极坐标搜索，找第一个与已落点矩形不相交、且不出界的位置
 *    （`cadenzaPlacements.ts:262-311`）；
 *  - 每个词记一条「向外」的 passed 漂移向量（`cadenzaPlacements.ts:319-332`）。
 *
 * 三态与包络（`VisualizerCadenza.tsx:320-477`）：
 *  - waiting：正文 alpha 0、blur 10、scale 0.5、多转 20°；
 *  - active：alpha 1、scale 1.3 × 呼吸脉冲、glow 包络（`getClassicGlowEnvelope`）；
 *  - passed：alpha 0.82（chaotic 0.9）、沿漂移向量在 5 秒里 ease-in-out 散开。
 *
 * 上游当前行容器以 `transformOrigin: 50% 42%` 缩放，焦点 y 是 `height*0.42 + sin(t*2.3)*(3+energy*8)`；
 * 这里保留 0.42 的焦点位置（无音频能量时取 3px 的呼吸）。
 */
@Composable
internal fun CadenzaLyrics(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    settings: LyricStyleSettings,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    fontFamily: FontFamily,
    wordColors: List<WordColor> = emptyList(),
    quality: LyricRenderQuality = LyricRenderQuality.DEFAULT,
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 96)
    val modelCache = remember { CadenzaLineModelCache() }
    val fontScale = visuals.fontScale
    fun specFor(target: ParsedLyricLine) = CadenzaLineSpec(
        line = target,
        widthPx = widthPx,
        heightPx = heightPx,
        fontScale = fontScale,
        intensity = intensity,
        fontFamily = fontFamily,
    )
    // 下一行预热：心象的落点求解（hero 选择 + 极坐标碰撞搜索）在换行首帧同步做最重，
    // 放到过渡结束后的空闲时间提前算好，换行首帧只取缓存。
    LaunchedEffect(
        index, lines, widthPx, heightPx, fontScale, intensity, fontFamily, modelCache, measurer,
    ) {
        val next = lines.getOrNull(index + 1) ?: return@LaunchedEffect
        delay(420)
        val spec = specFor(next)
        if (modelCache.peek(spec) == null) {
            modelCache.getOrBuild(spec) { buildCadenzaModel(spec, measurer, density) }
        }
    }

    AnimatedContent(
        targetState = index,
        transitionSpec = CadenzaLineTransition,
        label = "cadenzaLine",
        modifier = Modifier.fillMaxSize(),
    ) { shownIndex ->
        val shown = lines.getOrNull(shownIndex)
        if (shown == null) {
            LyricWaiting(colors, widthPx)
        } else {
            CadenzaLine(
                line = shown,
                clock = clock,
                widthPx = widthPx,
                heightPx = heightPx,
                visuals = visuals,
                intensity = intensity,
                colors = colors,
                fontFamily = fontFamily,
                wordColors = wordColors,
                cache = modelCache,
                measurer = measurer,
                density = density,
                quality = quality,
            )
        }
    }
}

// 上游 `getClassicLineEnvelope` normal 档：进场 opacity 0→1、scale 0.9→1、blur 10→0。
private val CadenzaLineTransition: AnimatedContentTransitionScope<Int>.() -> ContentTransform = {
    (fadeIn(tween(300)) + scaleIn(initialScale = 0.9f, animationSpec = tween(300))) togetherWith
        (fadeOut(tween(300)) + scaleOut(targetScale = 1.1f, animationSpec = tween(300)))
}

private data class CadPlacement(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    /** 该词在整行原文里的字符区间；按词做关键词区间匹配用。 */
    val span: IntRange? = null,
    val baseX: Float,
    val baseY: Float,
    val width: Float,
    val height: Float,
    val scale: Float,
    val emphasis: Float,
    val passedRotate: Float,
    val driftX: Float,
    val driftY: Float,
    var x: Float = 0f,
    var y: Float = 0f,
)

private data class CadRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun intersects(o: CadRect): Boolean =
        left < o.right && right > o.left && top < o.bottom && bottom > o.top
}

private data class CadenzaLineSpec(
    val line: ParsedLyricLine,
    val widthPx: Int,
    val heightPx: Int,
    val fontScale: Float,
    val intensity: AnimationIntensity,
    val fontFamily: FontFamily,
)

private class CadenzaModel(
    val placements: List<CadPlacement>,
    val layouts: List<TextLayoutResult>,
)

private class CadenzaLineModelCache {
    private val entries = object : LinkedHashMap<CadenzaLineSpec, CadenzaModel>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CadenzaLineSpec, CadenzaModel>?): Boolean =
            size > 6
    }

    fun peek(spec: CadenzaLineSpec): CadenzaModel? = entries[spec]

    fun getOrBuild(spec: CadenzaLineSpec, build: () -> CadenzaModel?): CadenzaModel? {
        entries[spec]?.let { return it }
        val model = build() ?: return null
        entries[spec] = model
        return model
    }
}

private fun buildCadenzaModel(
    spec: CadenzaLineSpec,
    measurer: TextMeasurer,
    density: Density,
): CadenzaModel? {
    val line = spec.line
    val widthDp = spec.widthPx / density.density
    val heightDp = spec.heightPx / density.density
    if (widthDp <= 0f || heightDp <= 0f) return null
    val viewport = LyricViewport(widthDp, heightDp)

    // `cadenzaPreparedState.ts:12-19`：fontPx = clamp(width*0.086, 34, 94)，减去长度/密度惩罚，
    // 再乘 tuning.fontScale（默认 1.12），最后 clamp 24..132。
    // 上游字号只看宽度：手机横屏宽度富余、字号被顶到 94，但歌词区只有 253dp 高，词沿焦点上下
    // 散开就会冲出画布。这里横屏用统一度量的高度收幅压住基准字号（竖屏不收）。
    val graphemeCount = SemanticLayout.splitGraphemes(line.text).size
    val wordCount = line.words.size.coerceAtLeast(1)
    val widthBase = ((widthDp * 0.086f).coerceIn(34f, 94f) * viewport.landscapeHeightCompact)
        .coerceIn(24f, 94f)
    val lengthPenalty = if (graphemeCount > 12) min((graphemeCount - 12) * 1.8f, 34f) else 0f
    val densityPenalty = if (wordCount > 7) min((wordCount - 7) * 1.5f, 18f) else 0f
    val fontPx = ((widthBase - lengthPenalty - densityPenalty).coerceIn(24f, 104f) * 1.12f)
        .coerceIn(24f, 132f)
    val isCjk = line.text.any { it in '\u4e00'..'\u9fa5' || it in '\u3040'..'\u30ff' || it in '\uac00'..'\ud7af' }
    val lineHeight = fontPx * if (isCjk) 1.22f else 1.10f
    // `cadenzaPreparedState.ts:41-47`：可用宽 = 视口宽-48，wrapCompression 按字数收，maxWidth 上限 820。
    val availableWidth = max(widthDp - 48f, 120f)
    val wrapCompression = if (graphemeCount > 12) {
        (0.92f - (graphemeCount - 12) * 0.018f).coerceIn(0.62f, 0.92f)
    } else 0.92f
    val maxWidth = (min(widthDp * 0.72f * wrapCompression, 820f)).coerceIn(min(220f, availableWidth), availableWidth)

    val style = TextStyle(
        fontFamily = spec.fontFamily,
        fontSize = fontPx.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = (fontPx * 1.18f).sp,
    )

    // 词单元：有词表就按词，否则整行一个；间奏（"......"）不选 hero。
    val units = (if (line.words.isNotEmpty()) line.words.map { it.text to (it.startMs to it.endMs) }
    else listOf(line.text to (line.startMs to line.endMs)))
        .filter { it.first.trim().isNotEmpty() }
    val unitSpans = WordColoring.locateSequential(line.text, units.map { it.first })
    val isInterlude = line.text.trim() == "......"

    val widths = units.map { (text, _) ->
        measurer.measure(text, style, maxLines = 1, softWrap = false).size.width / density.density
    }

    // 换行：上游在字素级折行；这里按词折行（不拆词），行宽上限 maxWidth。
    val linesOfWords = if (units.isEmpty()) emptyList() else {
        val rows = mutableListOf<MutableList<Int>>()
        var row = mutableListOf<Int>()
        var used = 0f
        units.indices.forEach { i ->
            val w = widths[i]
            if (row.isNotEmpty() && used + w > maxWidth) {
                rows.add(row)
                row = mutableListOf()
                used = 0f
            }
            row.add(i)
            used += w + fontPx * 0.06f
        }
        if (row.isNotEmpty()) rows.add(row)
        rows
    }

    val totalHeight = max(linesOfWords.size, 1) * lineHeight
    val animationIntensity = spec.intensity
    val baseScale = when (animationIntensity) {
        AnimationIntensity.CHAOTIC -> 1.02f
        AnimationIntensity.CALM -> 1.00f
        else -> 1.01f
    }
    val baseMargin = if (animationIntensity == AnimationIntensity.CALM) 4f else 6f

    // 每行水平居中：`lineLeft = -rowWidth/2`；`baselineY = -totalHeight/2 + fontPx + lineIndex*lineHeight`。
    // 落点语义与上游一致：`x` 是词的**左边缘**，`y` 是**基线**（`cadenzaPlacements.ts:143-180`）。
    val placements: List<CadPlacement> = if (units.isEmpty()) emptyList() else {
        val list = mutableListOf<CadPlacement>()
        val seed = line.startMs / 1000.0
        val rowWidths = linesOfWords.map { row ->
            row.sumOf { widths[it].toDouble() }.toFloat() + fontPx * 0.06f * (row.size - 1)
        }
        linesOfWords.forEachIndexed { lineIndex, row ->
            val lineLeft = -rowWidths[lineIndex] / 2f
            val baselineY = -totalHeight / 2f + fontPx + lineIndex * lineHeight
            var cursor = 0f
            row.forEach { wi ->
                val (text, times) = units[wi]
                val r = { offset: Int -> LyricStyleMath.classicRandom(seed, wi * 17 + lineIndex * 31, offset) }
                list.add(
                    CadPlacement(
                        text = text,
                        startMs = times.first,
                        endMs = times.second,
                        span = unitSpans.getOrNull(wi),
                        baseX = lineLeft + cursor,
                        baseY = baselineY,
                        width = widths[wi].coerceAtLeast(fontPx * 0.18f),
                        height = fontPx * baseScale * 0.95f,
                        scale = baseScale,
                        emphasis = 1f,
                        passedRotate = (r(3) - 0.5f) * if (animationIntensity == AnimationIntensity.CHAOTIC) 20f else 12f,
                        driftX = 0f,
                        driftY = 0f,
                    ),
                )
                cursor += widths[wi] + fontPx * 0.06f
            }
        }

        // hero：`buildEmphasisMap`，CJK 语义权重 0.18、非 CJK min(graphemes*0.08, 0.36)，加中心偏置。
        if (!isInterlude && list.isNotEmpty()) {
            var heroIdx = 0
            var heroScore = -1f
            list.forEachIndexed { i, p ->
                val gCount = SemanticLayout.splitGraphemes(p.text).size.coerceAtLeast(1)
                val semanticWeight = if (isCjk) 0.18f else min(gCount * 0.08f, 0.36f)
                val centerBias = 1f - abs(i - (list.size - 1) / 2f) / max(list.size, 1).toFloat()
                val s = semanticWeight + centerBias * 0.18f
                if (s > heroScore) {
                    heroScore = s
                    heroIdx = i
                }
            }
            val boost = 1f + (heroScore - 0.48f).coerceIn(0f, 0.52f)
            val e = 1.46f * boost
            list[heroIdx] = list[heroIdx].copy(emphasis = e)
        }

        // `const scale = emphasis > 1 ? baseScale*emphasis : baseScale; height = fontPx*scale*0.95`
        // ——高度必须带 emphasis，否则 hero 的碰撞盒只有实际的一半。
        for (i in list.indices) {
            val e = list[i].emphasis
            val s = if (e > 1f) baseScale * e else baseScale
            list[i] = list[i].copy(scale = s, height = fontPx * s * 0.95f)
        }

        val hero = list.maxByOrNull { it.emphasis }
        val heroWidth = hero?.let { it.width * it.scale } ?: 0f
        val heroCenterX = hero?.let { (it.width * it.scale) / 2f } ?: 0f
        val heroCenterY = hero?.let { -it.height * 0.46f } ?: 0f

        val placed = mutableListOf<CadRect>()
        // 先放 hero，再按强调从大到小放其余词。
        val order = list.indices.sortedByDescending { list[it].emphasis }
        order.forEach { i ->
            val p = list[i]
            val isHero = p.emphasis > 1.4f
            val collisionW = p.width * p.scale * if (isHero) 1.48f else 1.26f
            val collisionH = p.height * if (isHero) 1.36f else 1.24f
            var px = if (isHero) -p.width / 2f else p.baseX
            var py = if (isHero) 0f else p.baseY
            val padding = baseMargin + if (isHero) 10f else 2f

            if (!isHero && hero != null) {
                val wordCenterX = px + p.width / 2f
                val wordCenterY = py - p.height * 0.46f
                var dx = wordCenterX - heroCenterX
                var dy = wordCenterY - heroCenterY
                val dist = hypot(dx, dy)
                if (dist < 1f) {
                    dx = if (px >= 0f) 1f else -1f
                    dy = if (i % 2 == 0) -0.65f else 0.65f
                }
                val minSep = heroWidth * 0.34f + p.width * 0.52f + padding * 2f
                if (dist < minSep) {
                    val norm = max(hypot(dx, dy), 1f)
                    val push = minSep - dist
                    px += dx / norm * push
                    py += dy / norm * push * 0.92f
                }
            }

            // 极坐标搜索：步长 max(10, fontPx*0.14)；外圈采样数随周长增加，hero 固定 8 个方向。
            val step = max(10f, fontPx * 0.14f)
            val maxRadius = if (isHero) {
                max(20f, lineHeight * 0.5f)
            } else {
                max(maxOf(lineHeight * 2.2f, collisionW * 0.75f), 56f)
            }
            val horizMin = -maxWidth / 2f - 72f
            val horizMax = maxWidth / 2f + 72f
            // 落点是相对焦点摆放的，绘制时 `y = focusY + p.y + driftY`（焦点在画布 42% 处）。
            // 上游只按 totalHeight 给一个对称的 ±范围，桌面高够无所谓；横屏 253dp 时下半区
            // 的词（p.y>0）会被推出底边。这里分别把上/下限裁到焦点到画布两端的真实余量内：
            // 每侧先扣掉词高的一半，下方再给 passed 的向外漂移留位置，且至少保留一行的散开空间。
            val upRoom = (heightDp * CADENZA_FOCUS_RATIO - fontPx * 0.6f).coerceAtLeast(lineHeight)
            val downRoom = (heightDp * (1f - CADENZA_FOCUS_RATIO) - fontPx * 0.6f - 12f)
                .coerceAtLeast(lineHeight)
            val vertMin = -min(max(totalHeight * 0.9f, lineHeight * 1.6f), upRoom)
            val vertMax = min(max(totalHeight * 0.9f, lineHeight * 1.45f), downRoom)
            val baseAngle = if (hero != null && !isHero) atan2(py, px + p.width / 2f) else 0f
            var chosenX = px
            var chosenY = py
            var found = false
            var radius = 0f
            while (radius <= maxRadius && !found) {
                val samples = when {
                    radius == 0f -> 1
                    isHero -> 8
                    else -> max(12, Math.round((Math.PI * 2 * radius) / max(step * 1.1f, 10f)).toInt())
                }
                for (k in 0 until samples) {
                    val angle = if (radius == 0f) 0f else baseAngle + (k.toFloat() / samples) * (Math.PI * 2).toFloat()
                    val dx = if (radius == 0f) 0f else cos(angle) * radius
                    val dy = if (radius == 0f) 0f else sin(angle) * radius * (if (isHero) 0.8f else 0.92f)
                    val left = px + dx - padding
                    val top = py + dy - collisionH - padding
                    val right = left + collisionW + padding * 2f
                    val bottom = top + collisionH + padding * 2f
                    if (left < horizMin || right > horizMax || top < vertMin || bottom > vertMax) continue
                    if (placed.none { it.intersects(CadRect(left, top, right, bottom)) }) {
                        chosenX = px + dx
                        chosenY = py + dy
                        placed.add(CadRect(left, top, right, bottom))
                        found = true
                        break
                    }
                }
                radius += step
            }
            if (!found) {
                placed.add(
                    CadRect(
                        chosenX - padding,
                        chosenY - collisionH - padding,
                        chosenX + collisionW + padding,
                        chosenY + padding,
                    ),
                )
            }
            // 向外漂移：从中心指向该词的单位向量 × 3~11px（chaotic 8~17，间奏 3~6）。
            val outwardX = chosenX + p.width / 2f
            val outwardY = chosenY - p.height * 0.46f
            val outLen = max(hypot(outwardX, outwardY), 1f)
            val driftAmount = when {
                isInterlude -> 3f + LyricStyleMath.classicRandom(seed, i * 17, 6) * 3f
                isHero -> 4f + LyricStyleMath.classicRandom(seed, i * 17, 6) * 4f
                animationIntensity == AnimationIntensity.CHAOTIC -> 8f + LyricStyleMath.classicRandom(seed, i * 17, 6) * 9f
                else -> 5f + LyricStyleMath.classicRandom(seed, i * 17, 6) * 6f
            }
            list[i] = p.copy(
                x = chosenX,
                y = chosenY,
                driftX = outwardX / outLen * driftAmount,
                driftY = outwardY / outLen * driftAmount * 0.72f,
            )
        }
        list
    }
    val layouts = placements.map { measurer.measure(it.text, style, maxLines = 1, softWrap = false) }
    return CadenzaModel(placements, layouts)
}

@Composable
private fun CadenzaLine(
    line: ParsedLyricLine,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    fontFamily: FontFamily,
    wordColors: List<WordColor>,
    cache: CadenzaLineModelCache,
    measurer: TextMeasurer,
    density: Density,
    quality: LyricRenderQuality,
) {
    if (widthPx <= 0 || heightPx <= 0) return
    val spec = CadenzaLineSpec(
        line = line,
        widthPx = widthPx,
        heightPx = heightPx,
        fontScale = visuals.fontScale,
        intensity = intensity,
        fontFamily = fontFamily,
    )
    val model = remember(spec) {
        cache.getOrBuild(spec) { buildCadenzaModel(spec, measurer, density) }
    } ?: return
    val placements = model.placements
    val wordLayouts = model.layouts
    val keywordEnabled = visuals.keywordColoringEnabled
    val keywordRanges = remember(line.text, wordColors, keywordEnabled) {
        if (keywordEnabled && wordColors.isNotEmpty()) WordColoring.buildRanges(line.text, wordColors) else emptyList()
    }
    val widthDp = widthPx / density.density
    val heightDp = heightPx / density.density

    // 焦点位置：`height*0.42 + sin(t*2.3)*(3 + energy*8)`；无能量时取 3px。
    val glowRadiusPx = with(density) { 18.dp.toPx() }
    val focusY = heightDp * CADENZA_FOCUS_RATIO
    val densityScale = density.density

    LyricQualityCanvas(quality = quality, modifier = Modifier.fillMaxSize()) {
        val now = clock.value
        val tSec = now / 1000f
        val pause = sin(tSec * 2.3f) * 3f
        val drawFocusY = focusY + pause

        val lookahead = 180L
        // 绘制顺序：passed → waiting → active，焦点词永远压在最上层（上游 `STATUS_DRAW_ORDER`）。
        val statuses = IntArray(placements.size) { i ->
            val p = placements[i]
            when {
                now < p.startMs - lookahead -> 0 // waiting
                now <= p.endMs -> 1              // active
                else -> 2                         // passed
            }
        }
        val drawOrder = placements.indices.sortedBy {
            when (statuses[it]) {
                2 -> 0
                0 -> 1
                else -> 2
            }
        }
        drawOrder.forEach { i ->
            val p = placements[i]
            val status = statuses[i]
            // 入场弹簧：源码 `glowWordVariants` 的 stiffness 200 / damping 20 / mass 1，
            // 这里用同一组参数的解析解，任何一帧都能直接算出进度，不依赖逐帧积分。
            val enterElapsed = (now - (p.startMs - lookahead)).coerceAtLeast(0L)
            val enter = LyricStyleMath.springProgress(enterElapsed)
            val pulse = if (status == 1) 1f + sin(tSec * 10f + p.startMs / 1000f * 5f) * 0.04f else 1f
            val activeScale = p.scale * 1.3f * pulse
            val waitingScale = max(p.scale * 0.5f, 0.5f)
            val scale = when (status) {
                0 -> waitingScale
                1 -> LyricStyleMath.lerp(waitingScale, activeScale, enter)
                else -> p.scale
            }
            val driftProgress = if (status == 2) easeInOutQuad(((now - p.endMs) / 5000f).coerceIn(0f, 1f)) else 0f
            val rotation = when (status) {
                0 -> 20f
                1 -> LyricStyleMath.lerp(20f, 0f, enter)
                else -> p.passedRotate * driftProgress
            }
            val driftX = if (status == 2) p.driftX * driftProgress else 0f
            val driftY = if (status == 2) p.driftY * driftProgress else 0f
            val x = widthDp / 2f + p.x + driftX
            val y = drawFocusY + p.y + driftY
            val alpha = when (status) {
                0 -> 0f
                1 -> enter
                else -> 0.82f
            }
            val glow = if (status == 1) {
                LyricStyleMath.glowAlpha(now, p.startMs, p.endMs) * enter
            } else 0f

            if (alpha < 0.015f && glow < 0.015f) return@forEach

            // 关键词按「整行区间 × 词的字素区间」相交：分词比关键词粗时也能命中；区间缺失时退回按词包含。
            val matchedWordColor = if (!keywordEnabled || wordColors.isEmpty()) {
                null
            } else {
                val hit = p.span?.let { WordColoring.colorOfSpan(keywordRanges, it) }
                hit?.let { Color(it) } ?: resolveLyricWordColor(p.text, wordColors, keywordEnabled)
            }
            val accent = matchedWordColor ?: keywordColorOf(p.text, wordColors, colors.accent, keywordEnabled)
            val baseTextColor = matchedWordColor ?: colors.primary
            val textColor = if (status == 1) lerpColor(baseTextColor, accent, enter) else baseTextColor
            drawCadWord(
                layout = wordLayouts[i],
                x = x,
                y = y,
                width = p.width,
                height = p.height,
                rotation = rotation,
                scale = scale,
                alpha = alpha,
                glow = glow,
                glowColor = accent,
                glowRadiusPx = glowRadiusPx,
                color = textColor,
                densityScale = densityScale,
            )
        }
    }
}

/**
 * 画一个词。`x` 是左边缘、`y` 是基线（与上游落点语义一致）。
 *
 * 上游把词包进一层 `translate(anchor) rotate() scale()` 的容器，锚点取
 * `(x + width/2, y - height*0.42)`，内层再把文字挪到 `(-width/2, height*0.42 - ascent)`
 * （`VisualizerCadenza.tsx:417-446`）。这里用同样的锚点 + 同样的内层偏移，
 * 所以缩放、旋转的视觉中心与上游一致。
 */
private fun DrawScope.drawCadWord(
    layout: TextLayoutResult,
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    rotation: Float,
    scale: Float,
    alpha: Float,
    glow: Float,
    glowColor: Color,
    glowRadiusPx: Float,
    color: Color,
    densityScale: Float,
) {
    val ascent = layout.getLineBaseline(0)
    val anchorX = (x + width / 2f) * densityScale
    val anchorY = (y - height * 0.42f) * densityScale
    val textLeft = -width / 2f * densityScale
    val textTop = height * 0.42f * densityScale - ascent
    val shadow = if (glow > 0.01f) {
        Shadow(color = glowColor.copy(alpha = 0.55f * glow), blurRadius = glowRadiusPx)
    } else {
        null
    }
    withTransform({
        translate(anchorX, anchorY)
        rotate(rotation, Offset.Zero)
        scale(scale, scale, Offset.Zero)
    }) {
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(textLeft, textTop),
            color = color.copy(alpha = alpha),
            shadow = shadow,
        )
    }
}

private fun easeInOutQuad(t: Float): Float {
    val v = t.coerceIn(0f, 1f)
    return if (v < 0.5f) 2f * v * v else 1f - (-2f * v + 2f) * (-2f * v + 2f) / 2f
}

/** 上游 `transformOrigin: 50% 42%` 的焦点纵向比例，落点边界与绘制焦点共用。 */
private const val CADENZA_FOCUS_RATIO = 0.42f
