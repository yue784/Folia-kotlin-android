package dev.folia.player.ui.player.lyric

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.LyricStyleMath
import dev.folia.domain.lyrics.style.LyricViewport
import dev.folia.domain.lyrics.style.PartitaLayout
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.delay
import kotlin.math.max

/** 字号收幅下限：最多收到基准的 0.55，比这还小就宁可让边缘块溢出。 */
private const val MIN_PARTITA_FIT = 0.55f

/** 宽度/高度各最多迭代几轮；换行边界会随字号变化，一次按比例收常常不到位。 */
private const val MAX_FIT_PASSES = 4

/**
 * 云阶（上游 `partita/VisualizerPartita.tsx` + `PartitaChunk.tsx` + `partitaLayout.ts`）。
 *
 * 与流光的差别只有排版：
 *  - 流光把整行当一条流水线，词在一条线上各自飞；
 *  - 云阶先把整行**切成块**，再把块竖着码成一列、左右交错成阶梯，块内仍是一个个小 GlowWord。
 *
 * 层级与上游一致，两层各自有三态：
 *  - 块：waiting 时透明、缩到 0.85、朝引导线一侧退开 40px；active 时 spring(200,20) 归位、100ms 淡入。
 *    注意上游 `passed` 与 `active` 的目标值**完全相同**，只是过渡从 spring 换成 0.4s easeOut——
 *    所以块落位之后不再移动，动的是块里的词。
 *  - 词：复用流光的 `GlowWord` 三态（[LyricStyleMath.classicWordFrame]），只是散布更小（6px / 15px）。
 */
@Composable
internal fun PartitaLyrics(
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
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val modelCache = remember { PartitaLineModelCache() }
    val fontScale = visuals.fontScale
    val staggerMin = settings.partitaStaggerMin
    val staggerMax = settings.partitaStaggerMax
    val semantic = settings.partitaSemanticLayout
    val avoidOverlap = settings.partitaAvoidOverlap
    fun specFor(target: ParsedLyricLine) = PartitaLineSpec(
        line = target,
        widthPx = widthPx,
        heightPx = heightPx,
        fontScale = fontScale,
        intensity = intensity,
        fontFamily = fontFamily,
        staggerMin = staggerMin,
        staggerMax = staggerMax,
        semantic = semantic,
        avoidOverlap = avoidOverlap,
    )
    // 下一行预热：云阶的切块 / 逐块词宽测量 / 宽高两轮收字号都在首帧同步做，放到
    // 当前行过渡结束后的空闲时间预先算好，换行首帧只取缓存。
    LaunchedEffect(
        index, lines, widthPx, heightPx, fontScale, intensity, fontFamily,
        staggerMin, staggerMax, semantic, avoidOverlap, modelCache, measurer,
    ) {
        val next = lines.getOrNull(index + 1) ?: return@LaunchedEffect
        delay(420)
        val spec = specFor(next)
        if (modelCache.peek(spec) == null) {
            modelCache.getOrBuild(spec) { buildPartitaRender(spec, measurer, density) }
        }
    }

    AnimatedContent(
        targetState = index,
        transitionSpec = PartitaLineTransition,
        label = "partitaLine",
        modifier = Modifier.fillMaxSize(),
    ) { shownIndex ->
        val shown = lines.getOrNull(shownIndex)
        if (shown == null) {
            LyricWaiting(colors, widthPx)
        } else {
            PartitaLine(
                line = shown,
                clock = clock,
                widthPx = widthPx,
                heightPx = heightPx,
                visuals = visuals,
                settings = settings,
                intensity = intensity,
                colors = colors,
                fontFamily = fontFamily,
                wordColors = wordColors,
                cache = modelCache,
                measurer = measurer,
                density = density,
            )
        }
    }
}

private data class PartitaLineSpec(
    val line: ParsedLyricLine,
    val widthPx: Int,
    val heightPx: Int,
    val fontScale: Float,
    val intensity: AnimationIntensity,
    val fontFamily: FontFamily,
    val staggerMin: Float,
    val staggerMax: Float,
    val semantic: Boolean,
    val avoidOverlap: Boolean,
)

private class PartitaRender(
    val layout: PartitaLayout.PartitaLineLayout,
    val chunkWidths: List<Float>,
    val style: TextStyle,
    val fontSp: Float,
    val poseScale: Float,
    val gaps: FloatArray = FloatArray(0),
    val columnHeight: Float = 0f,
    val top: Float = 0f,
    val wordModels: List<List<ClassicWordModel>> = emptyList(),
    /** 每个块的每个词在整行原文里的字符区间（用于关键词区间匹配）。 */
    val wordSpans: List<List<IntRange?>> = emptyList(),
)

private class PartitaLineModelCache {
    private val entries = object : LinkedHashMap<PartitaLineSpec, PartitaRender>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PartitaLineSpec, PartitaRender>?): Boolean =
            size > 6
    }

    fun peek(spec: PartitaLineSpec): PartitaRender? = entries[spec]

    fun getOrBuild(spec: PartitaLineSpec, build: () -> PartitaRender?): PartitaRender? {
        entries[spec]?.let { return it }
        val model = build() ?: return null
        entries[spec] = model
        return model
    }
}

private fun buildPartitaRender(
    spec: PartitaLineSpec,
    measurer: TextMeasurer,
    density: Density,
): PartitaRender? {
    val line = spec.line
    val widthDp = spec.widthPx / density.density
    val heightDp = spec.heightPx / density.density
    if (widthDp <= 0f || heightDp <= 0f) return null
    val viewport = LyricViewport(widthDp, heightDp)

    // 上游 `densityScale = (totalGraphemes > 40 ? 0.8 : 1) * overlapFit`，字号
    // `clamp(2.5rem, 5.5vw, 4.5rem)` 全乘这个系数：长句先降一档，块才不会撞满整屏。
    val graphemes = PartitaLayout.lineGraphemeCount(line)
    val densityScale = if (graphemes > 40) 0.8f else 1f
    val fontScale = spec.fontScale

    // 云阶的块是竖着码成一列的：竖屏吃紧的是宽度（345dp 列里一块两个字就撑满），
    // 横屏吃紧的是高度（253dp 里码三四块必然溢出）。用统一度量的 `horizontalCompact`
    // 收下限、`landscapeHeightCompact` 压 vw 项，两个方向都不再靠裁切兜底。
    val minSp = 2.5f * densityScale * fontScale * 16f * viewport.horizontalCompact
    val vwSp = 5.5f * densityScale * fontScale * widthDp / 100f * viewport.landscapeHeightCompact
    val maxSp = 4.5f * densityScale * fontScale * 16f
    val fontSp = minOf(maxOf(minSp, minOf(vwSp, maxSp)), maxSp).coerceAtLeast(14f)
    // 交错幅度、块内抖动都是上游按桌面 72px 字号调的绝对值，按字号等比缩。
    val poseScale = (fontSp / (4.5f * 16f)).coerceIn(0.35f, 1f)

    fun styleFor(sizeSp: Float) = TextStyle(
        fontFamily = spec.fontFamily,
        fontSize = sizeSp.sp,
        lineHeight = (sizeSp * LyricStyleMath.GLOW_WORD_LINE_HEIGHT).sp,
        fontWeight = FontWeight.Bold,
    )

    /**
     * 排一次版：先切块，再按块内实际字数测量宽度，算出每块多宽。
     *
     * 上游把这一切放进 `PartitaLayoutCache` 按 key 缓存；这里靠行模型缓存做同一件事——
     * 换行前预热下一行，换行首帧不再测量排版。
     */
    fun layoutAt(sizeSp: Float): PartitaRender {
        val style = styleFor(sizeSp)
        val layout = PartitaLayout.buildLine(
            line = line,
            intensity = spec.intensity,
            // 上游算行数用的是 `window.innerHeight`（整窗），而歌词容器只有 70vh；
            // 这里把歌词区高度还原回窗口口径，否则手机横屏上会少排一行、把字挤成一块。
            areaHeight = heightDp / 0.7f,
            staggerMin = spec.staggerMin,
            staggerMax = spec.staggerMax,
            semantic = spec.semantic,
            poseScale = poseScale,
        )
        val widths = layout.chunks.map { chunk ->
            // 块会被 `chunk.scale`（0.8–1.7）整体放大，词再叠 1.4 倍的 active 缩放。
            // 宽度必须按放大后的字号量，否则块宽被低估，居中后左右直接压到一起。
            val scaled = if (chunk.scale == 1f) style else styleFor(sizeSp * chunk.scale)
            chunk.words.map { partitaWord ->
                measurer.measure(partitaWord.text, scaled, maxLines = 1, softWrap = false)
                    .size.width / density.density
            }
        }
        val chunkWidths = layout.chunks.mapIndexed { index, chunk ->
            widths[index].sumOf { (it + PartitaLayout.WORD_GAP_REM_PX).toDouble() }.toFloat() +
                PartitaLayout.CHUNK_PAD_X_PX * 2
        }
        return PartitaRender(layout, chunkWidths, style, sizeSp, poseScale)
    }

    // 上游 `partitaOverlap.ts`：打开「避免块重叠」时，相邻两块的间距不再固定 0.6rem，
    // 而是按两块各自朝对方伸出的旋转包围盒撑到刚好不碰。域层 `chunkReach` / `overlapGaps`
    // 已经实现算法，这里负责测量词宽并把它接到列高与块间距上。
    val avoidOverlap = spec.avoidOverlap

    /** 每块的基础词宽（按**基准字号**测，块的 `pose.scale` 会在 `chunkReach` 里再乘一次）。 */
    fun baseWordWidths(r: PartitaRender, chunk: PartitaLayout.PartitaChunk): List<Float> {
        val baseStyle = styleFor(r.fontSp)
        return chunk.words.map { w ->
            measurer.measure(w.text, baseStyle, maxLines = 1, softWrap = false).size.width / density.density
        }
    }

    /** 每块的竖向净空：关掉开关时照上游默认间距；打开时用旋转包围盒算出的刚好不碰。 */
    fun gapsOf(r: PartitaRender): FloatArray {
        val chunks = r.layout.chunks
        if (!avoidOverlap) return FloatArray(chunks.size) { chunks[it].gapBelowPx }
        val reaches = chunks.map { chunk ->
            PartitaLayout.chunkReach(
                words = chunk.words,
                widthsPx = baseWordWidths(r, chunk),
                fontPx = r.fontSp,
                chunkRotate = chunk.rotate,
            )
        }
        return PartitaLayout.overlapGaps(chunks) { reaches[it] }
    }

    fun columnHeightOf(r: PartitaRender, gaps: FloatArray): Float {
        var height = 0f
        r.layout.chunks.forEachIndexed { index, chunk ->
            height += r.fontSp * chunk.scale + gaps[index] + PartitaLayout.CHUNK_PAD_Y_PX * 2
        }
        return height
    }

    // 收幅下限：宽度与高度两轮共用，避免连续缩放把字压成芝麻。
    val minRenderSp = fontSp * MIN_PARTITA_FIT

    var render = layoutAt(fontSp)
    // 1) 按宽度收：竖屏列宽只有桌面一半，块里塞四五个字就撑出边界。换行边界会随字号变化，
    //    收一次不一定够（一块变两块、块宽反而更大），所以循环到放得下或触到下限。
    var fitGuard = 0
    while (fitGuard < MAX_FIT_PASSES) {
        val widest = render.chunkWidths.maxOrNull() ?: 0f
        if (widest <= widthDp * 0.94f || render.fontSp <= minRenderSp) break
        val next = (render.fontSp * (widthDp * 0.94f / widest)).coerceAtLeast(minRenderSp)
        if (next >= render.fontSp) break
        render = layoutAt(next)
        fitGuard++
    }

    // 2) 按高度收：横屏只有 253dp，块竖着码起来必然超。上游 chunk 会被放大到 0.8–1.7 倍，
    //    列高按放大后的视觉高度算；换行/块数也会随字号变，同样循环到真的放得下。
    var gaps = gapsOf(render)
    var columnHeight = columnHeightOf(render, gaps)
    fitGuard = 0
    while (columnHeight > heightDp && render.fontSp > minRenderSp && fitGuard < MAX_FIT_PASSES) {
        val next = (render.fontSp * (heightDp / columnHeight * 0.98f)).coerceAtLeast(minRenderSp)
        if (next >= render.fontSp) break
        render = layoutAt(next)
        gaps = gapsOf(render)
        columnHeight = columnHeightOf(render, gaps)
        fitGuard++
    }

    val style = render.style
    val top = ((heightDp - columnHeight) / 2f).coerceAtLeast(0f)
    val wordModels = render.layout.chunks.map { chunk ->
        chunk.words.map { partitaWord ->
            buildClassicWordModel(partitaWord.text, partitaWord.word, style, measurer, density)
        }
    }
    // 把按块顺序排列的显示词对回整行原文的字符区间；块内的词顺序与行内顺序一致。
    val flatTexts = render.layout.chunks.flatMap { chunk -> chunk.words.map { it.text } }
    val flatSpans = WordColoring.locateSequential(line.text, flatTexts)
    var spanCursor = 0
    val wordSpans = render.layout.chunks.map { chunk ->
        chunk.words.map { flatSpans.getOrNull(spanCursor++) }
    }
    return PartitaRender(
        layout = render.layout,
        chunkWidths = render.chunkWidths,
        style = style,
        fontSp = render.fontSp,
        poseScale = poseScale,
        gaps = gaps,
        columnHeight = columnHeight,
        top = top,
        wordModels = wordModels,
        wordSpans = wordSpans,
    )
}

@Composable
private fun PartitaLine(
    line: ParsedLyricLine,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    settings: LyricStyleSettings,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    fontFamily: FontFamily,
    wordColors: List<WordColor>,
    cache: PartitaLineModelCache,
    measurer: TextMeasurer,
    density: Density,
) {
    if (widthPx <= 0 || heightPx <= 0) return
    val spec = PartitaLineSpec(
        line = line,
        widthPx = widthPx,
        heightPx = heightPx,
        fontScale = visuals.fontScale,
        intensity = intensity,
        fontFamily = fontFamily,
        staggerMin = settings.partitaStaggerMin,
        staggerMax = settings.partitaStaggerMax,
        semantic = settings.partitaSemanticLayout,
        avoidOverlap = settings.partitaAvoidOverlap,
    )
    val render = remember(spec) {
        cache.getOrBuild(spec) { buildPartitaRender(spec, measurer, density) }
    } ?: return
    val style = render.style
    val top = render.top
    val gaps = render.gaps
    val widthDp = widthPx / density.density

    // 整行呼吸浮动（上游 `lyricContainerFloat`）：y 四段关键帧 + 极轻微缩放，按强度取幅度与周期。
    val float = remember(intensity) {
        when (intensity) {
            AnimationIntensity.CALM -> 10f to 8_500
            AnimationIntensity.NORMAL -> 14f to 7_000
            AnimationIntensity.CHAOTIC -> 18f to 5_800
        }
    }
    val infinite = rememberInfiniteTransition(label = "partitaFloat")
    val floatY = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = float.second
                0f at 0
                -float.first at float.second / 4
                0f at float.second / 2
                float.first * 0.45f at float.second * 3 / 4
                0f at float.second
            },
        ),
        label = "partitaFloatY",
    )
    val floatScale = infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = float.second
                1f at 0
                1.01f at float.second / 4
                1f at float.second / 2
                0.995f at float.second * 3 / 4
                1f at float.second
            },
        ),
        label = "partitaFloatScale",
    )

    val keywordEnabled = visuals.keywordColoringEnabled
    val keywordRanges = remember(line.text, wordColors, keywordEnabled) {
        if (keywordEnabled && wordColors.isNotEmpty()) WordColoring.buildRanges(line.text, wordColors) else emptyList()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = floatY.value
                val s = floatScale.value
                scaleX = s
                scaleY = s
            },
    ) {
        var cursor = top
        render.layout.chunks.forEachIndexed { index, chunk ->
            val blockHeight = render.fontSp * chunk.scale
            // 关键词按「整行区间 × 每个词的字符区间」相交，避免分词比关键词粗时整词漏色。
            val matchedWordColors = chunk.words.mapIndexed { wi, partitaWord ->
                val span = render.wordSpans.getOrNull(index)?.getOrNull(wi)
                val hit = if (keywordEnabled) span?.let { WordColoring.colorOfSpan(keywordRanges, it) } else null
                hit?.let { Color(it) }
                    ?: if (keywordEnabled) {
                        // 区间未命中时退回旧的按词包含匹配，保持与其它样式的兼容语义。
                        resolveLyricWordColor(partitaWord.text, wordColors, true)
                    } else {
                        null
                    }
            }
            PartitaChunkView(
                chunk = chunk,
                chunkTop = cursor,
                chunkHeight = blockHeight + PartitaLayout.CHUNK_PAD_Y_PX * 2,
                chunkWidth = render.chunkWidths[index],
                areaWidth = widthDp,
                clock = clock,
                style = style,
                fontSp = render.fontSp,
                baseColor = colors.primary,
                accentColor = colors.accent,
                wordColors = wordColors,
                keywordColoring = keywordEnabled,
                matchedWordColors = matchedWordColors,
                intensity = intensity,
                showGuideLines = settings.partitaGuideLines,
                poseScale = render.poseScale,
                measurer = measurer,
                wordModels = render.wordModels[index],
            )
            cursor += blockHeight + PartitaLayout.CHUNK_PAD_Y_PX * 2 + gaps[index]
        }
    }
}

// 与流光同一条行容器动效（上游 `activeLineContainerMotion`，normal 档）。
private val PartitaLineTransition: AnimatedContentTransitionScope<Int>.() -> ContentTransform = {
    (fadeIn(tween(300)) + scaleIn(initialScale = 0.9f, animationSpec = tween(300))) togetherWith
        (fadeOut(tween(300)) + scaleOut(targetScale = 1.1f, animationSpec = tween(300)))
}

/**
 * 一个块：容器负责位移/交错/入场，内部横向排词并画引导线。
 *
 * 位移走 layout `offset` 而不是 `graphicsLayer.translationX/Y`——后者在 Robolectric 的 Skia 下
 * 会把字形按图层边界裁掉；这里语义等价，逐帧改也只是一次摆放。
 */
@Composable
private fun PartitaChunkView(
    chunk: PartitaLayout.PartitaChunk,
    chunkTop: Float,
    chunkHeight: Float,
    chunkWidth: Float,
    areaWidth: Float,
    clock: State<Long>,
    style: TextStyle,
    fontSp: Float,
    baseColor: Color,
    accentColor: Color,
    wordColors: List<WordColor>,
    keywordColoring: Boolean,
    /** 与 `chunk.words` 一一对应；已按整行关键词区间算好（null = 未命中）。 */
    matchedWordColors: List<Color?>,
    intensity: AnimationIntensity,
    showGuideLines: Boolean,
    poseScale: Float,
    measurer: TextMeasurer,
    wordModels: List<ClassicWordModel>,
) {
    val firstWord = chunk.words.firstOrNull()?.word ?: return
    val chunkStartMs = firstWord.startMs - LyricStyleMath.GLOW_WORD_LOOKAHEAD_MS
    // 上游 `chunkEndTime = getGlowWordActiveEndTime(最后词, profile)`；normal 档就是词尾。
    val chunkEndMs = chunk.words.last().word.endMs
    // 逐帧量（进场进度 / 偏移 / 缩放 / 淡入）都在 layout / layer 阶段读时钟：
    // 旧实现读在组合阶段，每个块每帧重组一次，换行期间两行同时重组造成掉帧。
    fun entryMixAt(now: Long): Float =
        if (now >= chunkStartMs) LyricStyleMath.springProgress(now - chunkStartMs) else 0f

    fun alphaAt(now: Long): Float =
        if (now < chunkStartMs) 0f else ((now - chunkStartMs) / 100f).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .offset {
                val entryMix = entryMixAt(clock.value)
                val left = (areaWidth - chunkWidth) / 2f + chunk.offsetX +
                    LyricStyleMath.lerp(chunk.entrySlidePx, 0f, entryMix)
                IntOffset(left.dp.roundToPx(), (chunkTop + chunk.offsetY).dp.roundToPx())
            }
            .graphicsLayer {
                val now = clock.value
                val entryMix = entryMixAt(now)
                val scale = LyricStyleMath.lerp(PartitaLayout.CHUNK_WAITING_SCALE, 1f, entryMix)
                scaleX = scale
                scaleY = scale
                rotationZ = chunk.rotate
                alpha = alphaAt(now)
            },
    ) {
        if (showGuideLines) {
            ChunkGuides(
                guideLeft = chunk.guideLeft,
                chunkWidth = chunkWidth,
                chunkHeight = chunkHeight,
                clock = clock,
                chunkStartMs = chunkStartMs,
                chunkEndMs = chunkEndMs,
                activeColor = keywordColorOf(
                    chunk.words.joinToString(" ") { it.text },
                    wordColors,
                    accentColor,
                    keywordColoring,
                ),
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(PartitaLayout.WORD_GAP_REM_PX.dp),
            // 上游 `items-center`：块内各词缩放不同，按中线对齐才不会一个浮一个沉。
            verticalAlignment = Alignment.CenterVertically,
        ) {
            chunk.words.forEachIndexed { wi, partitaWord ->
                val wordModel = wordModels.getOrNull(wi) ?: return@forEachIndexed
                val matchedWordColor = matchedWordColors.getOrNull(wi)
                ClassicWord(
                    word = partitaWord.word,
                    clock = clock,
                    baseX = 0f,
                    baseY = 0f,
                    pose = partitaWord.pose,
                    baseColor = matchedWordColor ?: baseColor,
                    activeColor = matchedWordColor ?: keywordColorOf(
                        partitaWord.text,
                        wordColors,
                        accentColor,
                        keywordColoring,
                    ),
                    // 云阶没有独立的「逐词旋转」开关，旋转幅度由强度决定（calm 0 / normal 3 / chaotic 8）。
                    rotationEnabled = true,
                    intensity = intensity,
                    poseScale = poseScale,
                    model = wordModel,
                )
            }
        }
    }
}

/**
 * 上游 `PartitaChunk` 的引导线：块左侧（偶数行）或右侧（奇数行）一竖一横，
 * waiting 时从零长度长出来；active 取强调色（外加一圈柔光），passed 退成白色 22%。
 *
 * 坐标全部相对块的左上角，竖向那条的底边比块底再低 16px、高 32px。
 */
@Composable
private fun ChunkGuides(
    guideLeft: Boolean,
    chunkWidth: Float,
    chunkHeight: Float,
    clock: State<Long>,
    chunkStartMs: Long,
    chunkEndMs: Long,
    activeColor: Color,
) {
    // 阶段只在等待→进场→唱完三处切换：用 derivedStateOf 只在这几处重组，不再逐帧重组。
    val phase by remember(chunkStartMs, chunkEndMs) {
        derivedStateOf {
            val now = clock.value
            when {
                now < chunkStartMs -> 0
                now <= chunkEndMs -> 1
                else -> 2
            }
        }
    }
    val active = phase == 1
    val passed = phase == 2
    val color = when {
        active -> activeColor
        passed -> activeColor.copy(alpha = 0.22f)
        else -> activeColor.copy(alpha = 0.14f)
    }
    fun growAt(now: Long): Float =
        (if (now >= chunkStartMs) LyricStyleMath.springProgress(now - chunkStartMs) else 0f)
            .coerceIn(0f, 1f)

    // 上游 `left: -8px` / `right: -8px`：线宽 1px，所以右侧那条的左边在 `chunkWidth + 7`。
    val verticalX = if (guideLeft) -8f else chunkWidth + 7f
    // 竖线：高 32，底边在块底 +16，所以顶边在块底 -16。
    Box(
        Modifier
            .offset { IntOffset(verticalX.dp.roundToPx(), (chunkHeight - 16f).dp.roundToPx()) }
            .graphicsLayer {
                // 上游 `transformOrigin: 'bottom'`：从底部长出来。
                val grow = growAt(clock.value)
                transformOrigin = TransformOrigin(0.5f, 1f)
                scaleY = grow
                alpha = grow
            }
            .size(width = 1.dp, height = 32.dp)
            .background(color),
    )
    if (active) {
        // 上游 `boxShadow: 0 0 10px <accent>45`：这里用一条更宽的半透明线代替（Compose 的
        // `shadow` 只作用于矩形轮廓，对 1dp 宽的细线没有柔光效果）。
        Box(
            Modifier
                .offset { IntOffset((verticalX - 1.5f).dp.roundToPx(), (chunkHeight - 16f).dp.roundToPx()) }
                .graphicsLayer {
                    val grow = growAt(clock.value)
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleY = grow
                    alpha = grow
                }
                .size(width = 4.dp, height = 32.dp)
                .background(activeColor.copy(alpha = 0.27f)),
        )
    }

    // 横线：块宽 +36，底边比块底低 8px（即顶边在块底 +7）。
    // 上游写的是 `left: -16px`（左行）/ `right: -16px`（右行），所以右行整条线要再往左挪 4px。
    val horizontalX = if (guideLeft) -16f else -20f
    Box(
        Modifier
            .offset { IntOffset(horizontalX.dp.roundToPx(), (chunkHeight + 7f).dp.roundToPx()) }
            .graphicsLayer {
                val grow = growAt(clock.value)
                transformOrigin = TransformOrigin(if (guideLeft) 0f else 1f, 0.5f)
                scaleX = grow
                alpha = grow
            }
            .size(width = (chunkWidth + 36f).dp, height = 1.dp)
            .background(color),
    )
    if (active) {
        Box(
            Modifier
                .offset { IntOffset(horizontalX.dp.roundToPx(), (chunkHeight + 5.5f).dp.roundToPx()) }
                .graphicsLayer {
                    val grow = growAt(clock.value)
                    transformOrigin = TransformOrigin(if (guideLeft) 0f else 1f, 0.5f)
                    scaleX = grow
                    alpha = grow
                }
                .size(width = (chunkWidth + 36f).dp, height = 4.dp)
                .background(activeColor.copy(alpha = 0.21f)),
        )
    }
}

/**
 * 上游 `resolveWordColor(text, theme.wordColors, theme.accentColor)`：
 * 命中主题关键词就用主题色，否则回落到强调色。
 */
internal fun keywordColorOf(
    text: String,
    wordColors: List<WordColor>,
    fallback: Color,
    enabled: Boolean,
): Color {
    if (!enabled || wordColors.isEmpty()) return fallback
    val resolved = WordColoring.resolve(text, wordColors, fallback = 0L, enabled = true)
    return if (resolved == 0L) fallback else Color(resolved)
}
