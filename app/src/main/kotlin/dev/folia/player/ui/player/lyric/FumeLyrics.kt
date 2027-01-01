package dev.folia.player.ui.player.lyric

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.SemanticLayout
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.FumeCameraTrackingMode
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.LyricRenderQuality
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 浮名（上游 `fume/`）。
 *
 * 这个样式不是「一行一行地动」：它先把**整首歌排成一整张纸**，再让相机在纸面上穿行。
 *
 * 纸张与列（`fumeArticleLayout.ts:499-503`）：
 *  - `paperWidth = clamp(max(width*1.95, width+520), 920, 2400)`；
 *  - 列数按纸宽：≥1120 → 4 列、≥760 → 3 列、≥500 → 2 列；列间距按纸宽的 0.65%~1.15% 取 6..14；
 *  - 页边距 `horizontalMargin = max(width*0.86, 280)`、`verticalMargin = max(height*0.82, 220)`。
 *
 * 块（`fumeArticleLayout.ts:248-370`）：
 *  - 空行丢掉，其余行用 `seeded("{theme}:{index}:{text}")` 排序——纸面是「编」出来的，不按时间顺序；
 *  - 变体：副歌且 ≤22 字 → hero；否则 4..28 字、靠中间、每 6 块一次或 3.5% 概率 → hero
 *    （`chooseNaturalBlockVariant`）；一个 hero 都没有时挑最靠中间的舒服长度块兜底；
 *  - 块宽：body = 列宽；hero 跨 2 列（列数 2 时取 1.5 列 + 半间距）；
 *  - 字号：二分 8 次找「还能排成一行」的最大字号，hero 18..58、body 10..30
 *    （`fumeTextMeasure.ts:391-429`）；行高 hero 1.02、body 1.06；
 *  - 落位：body 丢进当前最矮的列（并列时轮转），hero 找「跨度内最高点最矮」的起始列。
 *
 * 相机（`fumeCamera.ts:142-149` + `fumeCameraStep.ts:334`）：
 *  目标行高 = `clamp(minSide*0.115, 64, 124)`，`scale = clamp(targetLineHeight/blockLineHeight, 0.88, 2.2)`，
 *  位置按 `1-exp(-dt*11.2)` 指数逼近。
 *
 * 打印（`fumeReveal.ts:138-174`）：当前行按词时间逐字素打印，未打印部分留 0.16 的「幽灵」。
 */
@Composable
internal fun FumeLyrics(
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
    if (widthPx <= 0 || heightPx <= 0) return

    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val densityScale = density.density
    val widthDp = widthPx / densityScale
    val heightDp = heightPx / densityScale

    // —— 纸张与列 ——
    val paperWidth = max(widthDp * 1.95f, widthDp + 520f).coerceIn(920f, 2400f)
    val columns = when {
        paperWidth >= 1120f -> 4
        paperWidth >= 760f -> 3
        paperWidth >= 500f -> 2
        else -> 1
    }
    val gap = (paperWidth * when {
        columns >= 4 -> 0.0065f
        columns == 3 -> 0.0085f
        else -> 0.0115f
    }).roundToInt().coerceIn(6, 14).toFloat()
    val horizontalMargin = max(widthDp * 0.86f, 280f)
    val verticalMargin = max(heightDp * 0.82f, 220f)
    val columnWidth = (paperWidth - gap * (columns - 1)) / columns

    val article = remember(
        lines, columns, paperWidth, gap, horizontalMargin, verticalMargin, fontFamily, visuals.fontScale,
        colors.primary, wordColors, visuals.keywordColoringEnabled, settings.fumeHeroScale,
    ) {
        buildFumeArticle(
            lines = lines,
            measurer = measurer,
            fontFamily = fontFamily,
            fontScale = visuals.fontScale,
            densityScale = densityScale,
            paperWidth = paperWidth,
            columns = columns,
            gap = gap,
            columnWidth = columnWidth,
            horizontalMargin = horizontalMargin,
            verticalMargin = verticalMargin,
            seedKey = "fume",
            baseColor = colors.primary,
            wordColors = wordColors,
            keywordColoring = visuals.keywordColoringEnabled,
            heroScale = settings.fumeHeroScale,
        )
    }
    val blocks = article.blocks
    val chronologicalBlocks = remember(article) { article.blocks.sortedBy { it.lineIndex } }
    // 相机状态（上游 `fumeCameraStep.ts` 的 FumeCameraState）：跨帧保留，换文章时沿用旧相机。
    val cameraSim = remember { FumeCameraSim() }
    val lastMs = remember(lines) { longArrayOf(0L) }
    // 打印中的焦点块：已打印前缀每多一个字素才需要重新排版一次；其余帧直接命中缓存。
    val printedLayoutCache = remember(lines, measurer, colors.primary, wordColors, visuals.keywordColoringEnabled) {
        HashMap<Int, Pair<String, TextLayoutResult>>()
    }
    // 非焦点/幽灵块的 alpha 不走 drawText 的 alpha 参数——它只作用于兜底色，带
    // SpanStyle 的词色/基字色不吃 alpha；把 alpha 烘焙进 span 颜色并缓存排版。
    val alphaLayoutCache = remember(blocks, colors.primary, wordColors, visuals.keywordColoringEnabled) {
        HashMap<Long, TextLayoutResult>()
    }
    fun fumeAlphaLayout(block: FumeBlock, alpha: Float): TextLayoutResult {
        val key = block.lineIndex.toLong().shl(20) or (alpha * 1000f).roundToInt().toLong()
        return alphaLayoutCache.getOrPut(key) {
            measurer.measure(
                text = wordColoredLine(
                    text = block.line.text,
                    baseColor = colors.primary,
                    wordColors = wordColors,
                    enabled = visuals.keywordColoringEnabled,
                    alpha = alpha,
                ),
                style = block.style,
                maxLines = 8,
                softWrap = true,
                constraints = Constraints(maxWidth = (block.widthDp * densityScale).toInt().coerceAtLeast(1)),
            )
        }
    }
    val glowRadiusPx = with(density) { 12.dp.toPx() }
    val minSideDp = min(widthDp, heightDp)
    // 上游 `clamp(minSide*0.115, 64, 124)` 是按桌面视口（≈900 高）定的绝对值；手机上 64dp 行高
    // 已经是屏宽的 16%，会把整张纸推到 2.2 倍最大缩放、只看见两行。这里把上下限改成相对短边，
    // 桌面（短边 ≥900）落回 64..124，与源码一致。
    val targetLineHeightDp = (minSideDp * 0.115f)
        .coerceIn(min(64f, minSideDp * 0.10f), min(124f, minSideDp * 0.16f))

    LyricQualityCanvas(quality = quality, modifier = Modifier.fillMaxSize()) {
        val now = clock.value
        if (lastMs[0] == 0L) lastMs[0] = now
        val dt = ((now - lastMs[0]) / 1000f).coerceIn(1f / 240f, 0.05f)
        lastMs[0] = now

        // 相机逐帧推进：上游 `fumeCameraStep.ts` 的完整移植（目标点 + 入场偏置 + 悬浮 +
        // 跨块 direct 桥 + 双弹簧）。本端没有 renderHints/overview 触发源，
        // retarget 时长取上游无 hints 默认 0.09s，overview 分支不启用。
        stepFumeCamera(
            sim = cameraSim,
            article = article,
            chronological = chronologicalBlocks,
            lineIndex = index,
            timeSec = now / 1000f,
            nowMs = now,
            dt = dt,
            viewportWidthDp = widthDp,
            viewportHeightDp = heightDp,
            cameraSpeed = settings.fumeCameraSpeed.coerceIn(0.55f, 1.85f),
            stepped = settings.fumeCameraTrackingMode == FumeCameraTrackingMode.STEPPED,
            intensity = intensity,
            targetLineHeightDp = targetLineHeightDp,
        )

        val s = cameraSim.scale.coerceIn(0.22f, 2.24f)

        withTransform({
            translate(widthPx / 2f, heightPx / 2f)
            scale(s, s, Offset.Zero)
            translate(-cameraSim.x * densityScale, -cameraSim.y * densityScale)
        }) {
            val halfW = widthPx / 2f / s + 40f * densityScale
            val halfH = heightPx / 2f / s + 60f * densityScale
            val left = cameraSim.x * densityScale - halfW
            val right = cameraSim.x * densityScale + halfW
            val top = cameraSim.y * densityScale - halfH
            val bottom = cameraSim.y * densityScale + halfH

            blocks.forEach { block ->
                val bx = block.x * densityScale
                val by = block.y * densityScale
                val bw = block.widthDp * densityScale
                if (bx + bw < left || bx > right || by + block.heightDp * densityScale < top || by > bottom) return@forEach
                val isFocus = block.lineIndex == index
                val isPassed = block.lineIndex < index
                val alpha = when {
                    isFocus -> 1f
                    isPassed -> {
                        val standard = if (block.isHero) 0.74f else 0.58f
                        val dimmed = if (block.isHero) 0.11f else 0.075f
                        if (settings.fumeTextHoldRatio.coerceIn(0f, 1f) >= 1f) standard else dimmed
                    }
                    else -> 0.18f
                }
                if (isFocus) {
                    // 先铺一整块的「幽灵」（0.16 烘焙进 span 色），打印进度变化时行数不会跳。
                    drawText(
                        textLayoutResult = fumeAlphaLayout(block, 0.16f),
                        topLeft = Offset(bx, by),
                        color = Color.Unspecified,
                    )
                    val printed = resolveFumePrintedText(block.line, now)
                    if (printed.isNotEmpty()) {
                        // 只按基础样式测量（缓存可命中），发光阴影在绘制参数里叠加：
                        // 旧实现把随帧变化的 accent shadow 拼进 TextStyle，每帧都要重新排版整段。
                        val cached = printedLayoutCache[block.lineIndex]
                        val printedLayout = if (cached != null && cached.first == printed) {
                            cached.second
                        } else {
                            measurer.measure(
                                text = wordColoredLine(
                                    text = printed,
                                    baseColor = colors.primary,
                                    wordColors = wordColors,
                                    enabled = visuals.keywordColoringEnabled,
                                ),
                                style = block.style,
                                maxLines = 8,
                                softWrap = true,
                                constraints = Constraints(maxWidth = bw.toInt().coerceAtLeast(1)),
                            ).also { printedLayoutCache[block.lineIndex] = printed to it }
                        }
                        val glowShadow = Shadow(
                            color = colors.accent.copy(
                                alpha = (0.45f * settings.fumeGlowIntensity.coerceIn(0f, 1.8f)).coerceIn(0f, 1f),
                            ),
                            blurRadius = glowRadiusPx * settings.fumeGlowIntensity.coerceIn(0f, 1.8f).coerceAtLeast(0.2f),
                        )
                        drawText(
                            textLayoutResult = printedLayout,
                            topLeft = Offset(bx, by),
                            color = Color.Unspecified,
                            shadow = glowShadow,
                        )
                    }
                } else {
                    drawText(
                        textLayoutResult = fumeAlphaLayout(block, alpha),
                        topLeft = Offset(bx, by),
                        color = Color.Unspecified,
                    )
                }
            }
        }
    }
}

/** 焦点块内的一条排版行：图素区间（start 含 / end 不含）与几何（dp，相对块左上角）。 */
private data class FumeRenderLine(
    val start: Int,
    val end: Int,
    val leftDp: Float,
    val widthDp: Float,
    val topDp: Float,
)

private data class FumeBlock(
    val lineIndex: Int,
    val line: ParsedLyricLine,
    val x: Float,
    val y: Float,
    val widthDp: Float,
    val heightDp: Float,
    val lineHeightDp: Float,
    val style: TextStyle,
    val layout: TextLayoutResult,
    val isHero: Boolean,
    /** 图素总数（相机焦点的偏移单位，上游 `block.graphemes`）。 */
    val graphemeCount: Int,
    /** 每个图素在 text 中的起始字符下标（UTF-16），末项 = text.length。 */
    val graphemeStartChars: IntArray,
    /** 换行后的渲染行（上游 `block.renderLines`）。 */
    val renderLines: List<FumeRenderLine>,
    val densityScale: Float,
) {
    fun charOffsetAt(graphemeIndex: Int): Int =
        graphemeStartChars[graphemeIndex.coerceIn(0, graphemeStartChars.size - 1)]
}

/** 纸面（上游 `FumeArticleLayout` 的宽高部分）。 */
private data class FumeArticle(
    val blocks: List<FumeBlock>,
    val widthDp: Float,
    val heightDp: Float,
)

private fun buildFumeArticle(
    lines: List<ParsedLyricLine>,
    measurer: TextMeasurer,
    fontFamily: FontFamily,
    fontScale: Float,
    heroScale: Float,
    densityScale: Float,
    paperWidth: Float,
    columns: Int,
    gap: Float,
    columnWidth: Float,
    horizontalMargin: Float,
    verticalMargin: Float,
    seedKey: String,
    baseColor: Color,
    wordColors: List<WordColor>,
    keywordColoring: Boolean,
): FumeArticle {
    val entries = lines.withIndex().filter { it.value.text.isNotBlank() }
    if (entries.isEmpty()) return FumeArticle(emptyList(), paperWidth, verticalMargin)

    // 纸面「编」出来：按 `seeded("{theme}:{index}:{text}")` 排序（`fumeArticleLayout.ts:253-262`）。
    val ordered = entries.sortedBy { seededFume("$seedKey:${it.index}:${it.value.text}") }
    val heroFallback = chooseFumeFallbackHero(ordered)
    val columnHeights = FloatArray(columns) { verticalMargin }
    var bodyTie = 0
    var heroTie = 0
    val blocks = ArrayList<FumeBlock>(ordered.size)

    ordered.forEachIndexed { blockIndex, entry ->
        val line = entry.value
        val isHero = chooseFumeVariant(line, blockIndex, ordered.size, heroFallback)
        val heroSpan = if (isHero) min(columns, if (columns <= 1) 1 else 2) else 1
        val heroSpanWidth = if (heroSpan > 1) columnWidth * heroSpan + gap * (heroSpan - 1) else paperWidth
        val blockWidth = if (!isHero) {
            columnWidth
        } else if (heroSpan == 1) {
            paperWidth
        } else if (columns == 2) {
            columnWidth * 1.5f + gap * 0.5f
        } else {
            heroSpanWidth
        }
        val innerWidthDp = max(blockWidth, 120f)
        val innerWidthPx = (innerWidthDp * densityScale).toInt().coerceAtLeast(1)

        // 二分 8 次找「还能排成一行」的最大字号（`fumeTextMeasure.ts:391-429`）。
        // 字号用 dp 记（上游 CSS px ≡ dp），量宽是 px，所以跟 innerWidthPx 比。
        var low = if (isHero) 18f else 10f
        var high = if (isHero) 58f else 30f
        var bestDp: Float? = null
        repeat(8) {
            val mid = (low + high) / 2f
            val candidate = mid * fontScale * (if (isHero) heroScale else 1f)
            val fits = measurer.measure(
                text = line.text,
                style = TextStyle(fontFamily = fontFamily, fontSize = candidate.sp),
                maxLines = 1,
                softWrap = false,
            ).size.width <= innerWidthPx
            if (fits) {
                bestDp = candidate
                low = mid
            } else {
                high = mid
            }
        }
        val fontDp = bestDp ?: ((if (isHero) 18f else 10f) * fontScale * (if (isHero) heroScale else 1f))
        val style = TextStyle(
            fontFamily = fontFamily,
            fontSize = fontDp.sp,
            fontWeight = if (isHero) FontWeight.SemiBold else FontWeight.Normal,
            lineHeight = (fontDp * if (isHero) 1.02f else 1.06f).sp,
        )
        val layout = measurer.measure(
            text = wordColoredLine(
                text = line.text,
                baseColor = baseColor,
                wordColors = wordColors,
                enabled = keywordColoring,
            ),
            style = style,
            maxLines = 8,
            softWrap = true,
            constraints = Constraints(maxWidth = innerWidthPx),
        )
        val lineHeightDp = fontDp * if (isHero) 1.02f else 1.06f
        val lineCount = max(1, (layout.size.height / densityScale / lineHeightDp).roundToInt())
        val blockHeightDp = lineCount * lineHeightDp
        val blockGap = if (isHero) max(lineHeightDp * 0.2f, 6f) else max(lineHeightDp * 0.08f, 2f)

        // 图素表与渲染行（相机焦点用，上游 `block.graphemes` / `block.renderLines`）：
        // 渲染行按「图素落在哪条排版行」连续分组，几何取 TextLayoutResult 的行盒。
        val graphemes = SemanticLayout.splitGraphemes(line.text)
        val graphemeStartChars = IntArray(graphemes.size + 1).also { arr ->
            var acc = 0
            graphemes.forEachIndexed { gi, g ->
                arr[gi] = acc
                acc += g.length
            }
            arr[graphemes.size] = acc
        }
        val renderLines = if (graphemes.isEmpty()) {
            emptyList()
        } else {
            buildList {
                var gi = 0
                while (gi < graphemes.size) {
                    val lineIdx = layout.getLineForOffset(graphemeStartChars[gi])
                    var end = gi + 1
                    while (end < graphemes.size && layout.getLineForOffset(graphemeStartChars[end]) == lineIdx) {
                        end += 1
                    }
                    val leftPx = layout.getLineLeft(lineIdx)
                    add(
                        FumeRenderLine(
                            start = gi,
                            end = end,
                            leftDp = leftPx / densityScale,
                            widthDp = (layout.getLineRight(lineIdx) - leftPx) / densityScale,
                            topDp = layout.getLineTop(lineIdx) / densityScale,
                        ),
                    )
                    gi = end
                }
            }
        }

        var x: Float
        var y: Float
        if (isHero) {
            if (heroSpan == 1) {
                y = columnHeights.max()
                x = horizontalMargin
                columnHeights[0] = y + blockHeightDp + blockGap
            } else {
                var bestHeight = Float.POSITIVE_INFINITY
                var candidates = mutableListOf<Int>()
                for (start in 0..(columns - heroSpan)) {
                    var covered = 0f
                    for (c in start until start + heroSpan) covered = max(covered, columnHeights[c])
                    if (covered < bestHeight) {
                        bestHeight = covered
                        candidates = mutableListOf(start)
                    } else if (covered == bestHeight) {
                        candidates.add(start)
                    }
                }
                val start = if (candidates.isNotEmpty()) candidates[heroTie % candidates.size] else 0
                heroTie += 1
                y = bestHeight
                x = horizontalMargin + start * (columnWidth + gap) +
                    max((heroSpanWidth - blockWidth) * 0.5f, 0f)
                for (c in start until start + heroSpan) columnHeights[c] = y + blockHeightDp + blockGap
            }
        } else {
            var minHeight = columnHeights[0]
            val candidates = mutableListOf(0)
            for (c in 1 until columns) {
                val h = columnHeights[c]
                if (h < minHeight) {
                    minHeight = h
                    candidates.clear()
                    candidates.add(c)
                } else if (h == minHeight) {
                    candidates.add(c)
                }
            }
            val target = candidates[bodyTie % candidates.size]
            bodyTie += 1
            x = horizontalMargin + target * (columnWidth + gap)
            y = columnHeights[target]
            columnHeights[target] = y + blockHeightDp + blockGap
        }

        blocks.add(
            FumeBlock(
                lineIndex = entry.index,
                line = line,
                x = x,
                y = y,
                widthDp = innerWidthDp,
                heightDp = blockHeightDp,
                lineHeightDp = lineHeightDp,
                style = style,
                layout = layout,
                isHero = isHero,
                graphemeCount = graphemes.size,
                graphemeStartChars = graphemeStartChars,
                renderLines = renderLines,
                densityScale = densityScale,
            ),
        )
    }
    return FumeArticle(blocks, paperWidth, columnHeights.max())
}

/** `chooseNaturalBlockVariant`（`fumeArticleLayout.ts:59-75`）。 */
private fun chooseFumeVariant(
    line: ParsedLyricLine,
    index: Int,
    total: Int,
    forcedHeroIndex: Int,
): Boolean {
    if (index == forcedHeroIndex) return true
    val graphemes = SemanticLayout.splitGraphemes(line.text).count { !it.isBlank() }
    if (graphemes == 0) return false
    val centered = abs(index - total / 2f) / max(total, 1).toFloat()
    val random = seededFume("${line.text}:$index")
    val shortEnough = graphemes in 4..28
    return shortEnough && centered < 0.72f && ((index + 1) % 6 == 0 || random > 0.965f)
}

/** 一个 hero 都没有时，挑最靠中间的「舒服长度」块兜底（`fumeArticleLayout.ts:77-130`）。 */
private fun chooseFumeFallbackHero(entries: List<IndexedValue<ParsedLyricLine>>): Int {
    if (entries.isEmpty()) return -1
    if (entries.indices.any { chooseFumeVariant(entries[it].value, it, entries.size, -1) }) return -1
    var best = -1
    var bestScore = Float.NEGATIVE_INFINITY
    entries.forEachIndexed { i, entry ->
        val count = SemanticLayout.splitGraphemes(entry.value.text).count { !it.isBlank() }
        if (count == 0 || count > 36) return@forEachIndexed
        val centered = abs(i - entries.size / 2f) / max(entries.size, 1).toFloat()
        val centerScore = 1f - centered
        val lengthScore = when {
            count in 6..22 -> 1f
            count <= 28 -> 0.85f
            else -> 0.6f
        }
        val score = centerScore * 1.4f + lengthScore
        if (score > bestScore) {
            bestScore = score
            best = i
        }
    }
    return best
}

/** FNV-1a 归一化到 0..1（上游 `seeded`）。 */
private fun seededFume(input: String): Double {
    var hash = 2166136261u
    input.forEach { ch ->
        hash = hash xor ch.code.toUInt()
        hash *= 16777619u
    }
    return hash.toDouble() / 4294967295.0
}

/**
 * `resolvePrintedGraphemeCount`（`fumeReveal.ts:138-174`）的等价：词区间光标连续推进
 * （词后空格并入当前词，保证视觉流连续），词内按进度 `floor(progress*len+0.2)` 打印，
 * 行尾一次性补齐。
 */
private fun resolveFumePrintedText(line: ParsedLyricLine, nowMs: Long): String {
    val graphemes = SemanticLayout.splitGraphemes(line.text)
    if (graphemes.isEmpty()) return ""
    if (nowMs < line.startMs) return ""
    if (nowMs >= line.endMs) return line.text
    if (line.words.isEmpty()) {
        val duration = (line.endMs - line.startMs).coerceAtLeast(120L)
        val progress = ((nowMs - line.startMs).toFloat() / duration).coerceIn(0f, 1f)
        val n = (progress * graphemes.size + if (progress > 0f) 1f else 0f).toInt()
            .coerceIn(0, graphemes.size)
        return graphemes.take(n).joinToString("")
    }
    var printed = 0
    var cursor = 0
    for (word in line.words) {
        val wordGraphemes = SemanticLayout.splitGraphemes(word.text)
        if (wordGraphemes.isEmpty()) continue
        val start = cursor.coerceIn(0, graphemes.size)
        var end = (start + wordGraphemes.size).coerceIn(start, graphemes.size)
        while (end < graphemes.size && graphemes[end].isBlank()) end += 1
        cursor = end
        if (nowMs < word.startMs) break
        val length = end - start
        val progress = if (word.endMs <= word.startMs) {
            if (nowMs >= word.endMs) 1f else 0f
        } else {
            ((nowMs - word.startMs).toFloat() / (word.endMs - word.startMs).toFloat().coerceAtLeast(80f))
                .coerceIn(0f, 1f)
        }
        // 词区间可能为空（length == 0）：KRC 词文本与行文本的图素数不一致时，
        // cursor 可能在中途就推到行尾，后续词的区间全部越界为空。
        // 空区间直接按 0 处理，否则 progress > 0 时会走 coerceIn(1, 0) 抛出
        // IllegalArgumentException（崩溃页表现为 "maximum 0 is less than minimum 1"）。
        val partial = if (progress >= 1f || length <= 0) {
            length
        } else {
            (progress * length + 0.2f).toInt().coerceIn(if (progress > 0f) 1 else 0, length)
        }
        printed = start + partial
        if (partial < length) break
    }
    return graphemes.take(printed.coerceIn(0, graphemes.size)).joinToString("")
}

/**
 * `resolvePrintedGraphemeProgress`（`fumeReveal.ts:176-217`）：连续打印进度（图素数，可为小数），
 * 平滑相机的偏移单位。
 */
private fun resolveFumePrintedProgress(line: ParsedLyricLine, nowMs: Long): Float {
    val graphemes = SemanticLayout.splitGraphemes(line.text)
    val count = graphemes.size
    if (count == 0) return 0f
    if (nowMs < line.startMs) return 0f
    if (nowMs >= line.endMs) return count.toFloat()
    if (line.words.isEmpty()) {
        val duration = (line.endMs - line.startMs).coerceAtLeast(120L)
        val progress = ((nowMs - line.startMs).toFloat() / duration).coerceIn(0f, 1f)
        return (progress * count).coerceIn(0f, count.toFloat())
    }
    var printed = 0f
    var cursor = 0
    for (word in line.words) {
        val wordGraphemes = SemanticLayout.splitGraphemes(word.text)
        if (wordGraphemes.isEmpty()) continue
        val start = cursor.coerceIn(0, count)
        var end = (start + wordGraphemes.size).coerceIn(start, count)
        while (end < count && graphemes[end].isBlank()) end += 1
        cursor = end
        if (nowMs < word.startMs) break
        val length = end - start
        val progress = if (word.endMs <= word.startMs) {
            if (nowMs >= word.endMs) 1f else 0f
        } else {
            ((nowMs - word.startMs).toFloat() / (word.endMs - word.startMs).toFloat().coerceAtLeast(80f))
                .coerceIn(0f, 1f)
        }
        printed = start + progress * length
        if (progress < 1f) break
    }
    return printed.coerceIn(0f, count.toFloat())
}


private fun fumeMix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun fumeEaseOutCubic(t: Float): Float = 1f - (1f - t).pow(3f)

private fun fumeEaseInOutCubic(t: Float): Float =
    if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3f) / 2f

/**
 * 浮名相机状态（上游 `FumeCameraState`）：位置/缩放走双弹簧，focus* 是目标弹簧的动点；
 * retarget 记录换块起点，跨大距离时切换 direct 桥。overview 触发源本端没有，不移植。
 */
private class FumeCameraSim {
    var initialized = false
    var sourceLineIndex = -1
    var retargetStartedAtSec = 0f
    var retargetDurationSec = 0.18f
    var fromX = 0f
    var fromY = 0f
    var fromScale = 1f
    /** false = 弹簧直追，true = 跨大距离的 easeInOut 桥（上游 bridgeMode 'direct'）。 */
    var bridgeDirect = false
    var x = 0f
    var y = 0f
    var velocityX = 0f
    var velocityY = 0f
    var focusX = 0f
    var focusY = 0f
    var scale = 1f
    var velocityScale = 0f
    var focusScale = 1f
}

/** 上游 `resolveFocusBlock`：活动行缺块时回退到「已打印的最后一块」，唱完则落最后一块。 */
private fun resolveFumeFocusBlock(
    chronological: List<FumeBlock>,
    lineIndex: Int,
    nowMs: Long,
): FumeBlock? {
    if (lineIndex >= 0) {
        chronological.firstOrNull { it.lineIndex == lineIndex }?.let { return it }
    }
    val last = chronological.lastOrNull() ?: return null
    if (nowMs >= last.line.endMs) return last
    for (block in chronological.reversed()) {
        if (resolveFumePrintedProgress(block.line, nowMs) > 0f) return block
    }
    return chronological.first()
}

/** 上游 `resolveCameraScaleForBlock`：目标行高 / 块行高，钳 0.88..2.2。 */
private fun resolveFumeCameraScale(block: FumeBlock, targetLineHeightDp: Float): Float =
    (targetLineHeightDp / block.lineHeightDp.coerceAtLeast(0.001f)).coerceIn(0.88f, 2.2f)

/** 上游 `resolveBlockEntryFocusPoint`：块首行行首（换块瞬间相机的入场锚点）。 */
private fun resolveFumeEntryFocusPoint(block: FumeBlock): Pair<Float, Float> {
    val first = block.renderLines.firstOrNull()
        ?: return (block.x + block.widthDp * 0.5f) to (block.y + block.heightDp * 0.5f)
    return (block.x + first.leftDp) to (block.y + first.topDp + block.lineHeightDp * 0.5f)
}

/** 行内从图素 fromGrapheme（行首起）到 toGrapheme 的宽度（dp），等价上游 `widthBetweenOffsets`。 */
private fun fumeWidthBetween(block: FumeBlock, fromGrapheme: Int, toGrapheme: Float): Float {
    val fromChar = block.charOffsetAt(fromGrapheme)
    val toChar = block.charOffsetAt(toGrapheme.roundToInt())
    val fromX = block.layout.getHorizontalPosition(fromChar, true)
    val toX = block.layout.getHorizontalPosition(toChar, true)
    return (toX - fromX) / block.densityScale
}

/** 上游 `resolveSteppedBlockFocusPoint`：跟当前已打印图素的行内横向位置。 */
private fun resolveFumeSteppedFocusPoint(block: FumeBlock, printedCount: Int): Pair<Float, Float> {
    if (block.renderLines.isEmpty()) {
        return (block.x + block.widthDp * 0.5f) to (block.y + block.heightDp * 0.5f)
    }
    val offset = printedCount.coerceIn(0, block.graphemeCount).toFloat()
    val targetLine = block.renderLines.firstOrNull { offset <= it.end } ?: block.renderLines.last()
    val localOffset = offset.coerceIn(targetLine.start.toFloat(), targetLine.end.toFloat())
    val progressWidth = fumeWidthBetween(block, targetLine.start, localOffset)
    val minX = block.x + targetLine.leftDp
    val maxX = minX + targetLine.widthDp
    return (minX + progressWidth).coerceIn(minX, maxX) to
        (block.y + targetLine.topDp + block.lineHeightDp * 0.5f)
}

/** 上游 `resolveSmoothBlockFocusPoint`：跟已打印进度，跨行时 0.7 图素窗口内插值。 */
private fun resolveFumeSmoothFocusPoint(block: FumeBlock, printedProgress: Float): Pair<Float, Float> {
    if (block.renderLines.isEmpty()) {
        return (block.x + block.widthDp * 0.5f) to (block.y + block.heightDp * 0.5f)
    }
    val offset = printedProgress.coerceIn(0f, block.graphemeCount.toFloat())

    fun pointOn(lineIdx: Int, o: Float): Pair<Float, Float> {
        val line = block.renderLines[lineIdx]
        val clamped = o.coerceIn(line.start.toFloat(), line.end.toFloat())
        val base = floor(clamped)
        val frac = clamped - base
        val baseWidth = fumeWidthBetween(block, line.start, base)
        val localIdx = base.toInt() - line.start
        val advance = if (localIdx in 0 until (line.end - line.start)) {
            val gi = line.start + localIdx
            val c0 = block.charOffsetAt(gi)
            val c1 = block.charOffsetAt(gi + 1)
            (block.layout.getHorizontalPosition(c1, true) -
                block.layout.getHorizontalPosition(c0, true)) / block.densityScale
        } else {
            0f
        }
        val minX = block.x + line.leftDp
        val maxX = minX + line.widthDp
        return (minX + baseWidth + advance * frac).coerceIn(minX, maxX) to
            (block.y + line.topDp + block.lineHeightDp * 0.5f)
    }

    val targetIdx = block.renderLines.indexOfFirst { offset <= it.end }
        .let { if (it >= 0) it else block.renderLines.size - 1 }
    var point = pointOn(targetIdx, offset)
    val blendWindow = 0.7f
    val current = block.renderLines[targetIdx]
    if (targetIdx > 0 && offset < current.start + blendWindow) {
        val prev = block.renderLines[targetIdx - 1]
        val blend = fumeEaseInOutCubic((1f - (offset - prev.end) / blendWindow).coerceIn(0f, 1f))
        val prevPoint = pointOn(targetIdx - 1, prev.end.toFloat())
        point = fumeMix(point.first, prevPoint.first, blend) to fumeMix(point.second, prevPoint.second, blend)
    } else if (targetIdx < block.renderLines.size - 1 && offset > current.end - blendWindow) {
        val next = block.renderLines[targetIdx + 1]
        val blend = fumeEaseInOutCubic(((offset - (current.end - blendWindow)) / blendWindow).coerceIn(0f, 1f))
        val nextPoint = pointOn(targetIdx + 1, next.start.toFloat())
        point = fumeMix(point.first, nextPoint.first, blend) to fumeMix(point.second, nextPoint.second, blend)
    }
    return point
}

/** 上游 `stepFumeCamera` 的移植：选目标 → 入场偏置 → 悬浮 → direct 桥 / 双弹簧推进。 */
private fun stepFumeCamera(
    sim: FumeCameraSim,
    article: FumeArticle,
    chronological: List<FumeBlock>,
    lineIndex: Int,
    timeSec: Float,
    nowMs: Long,
    dt: Float,
    viewportWidthDp: Float,
    viewportHeightDp: Float,
    cameraSpeed: Float,
    stepped: Boolean,
    intensity: AnimationIntensity,
    targetLineHeightDp: Float,
) {
    // 首次落位：纸面中心（`syncFumeCameraToArticle`）。
    if (!sim.initialized) {
        sim.initialized = true
        sim.x = article.widthDp * 0.5f
        sim.y = article.heightDp * 0.5f
        sim.focusX = sim.x
        sim.focusY = sim.y
        sim.scale = 1.18f
        sim.focusScale = 1.18f
    }
    val focusBlock = resolveFumeFocusBlock(chronological, lineIndex, nowMs)
    var targetX = article.widthDp * 0.5f
    var targetY = article.heightDp * 0.5f
    var targetScale = 1.18f
    var entryPoint: Pair<Float, Float>? = null
    var didRetarget = false

    if (focusBlock != null) {
        val focusPoint = if (stepped) {
            resolveFumeSteppedFocusPoint(
                block = focusBlock,
                printedCount = SemanticLayout.splitGraphemes(resolveFumePrintedText(focusBlock.line, nowMs)).size,
            )
        } else {
            resolveFumeSmoothFocusPoint(focusBlock, resolveFumePrintedProgress(focusBlock.line, nowMs))
        }
        entryPoint = resolveFumeEntryFocusPoint(focusBlock)
        targetX = focusPoint.first
        targetY = focusPoint.second
        targetScale = resolveFumeCameraScale(focusBlock, targetLineHeightDp)
        if (sim.sourceLineIndex != focusBlock.lineIndex) {
            sim.sourceLineIndex = focusBlock.lineIndex
            sim.retargetStartedAtSec = timeSec
            // 无 renderHints 默认 0.09s（`resolveCameraRetargetDuration` 的 no-hints 分支）。
            sim.retargetDurationSec = (0.09f / cameraSpeed).coerceIn(0.03f, 0.3f)
            sim.fromX = sim.x
            sim.fromY = sim.y
            sim.fromScale = sim.scale
            didRetarget = true
        }
    } else if (sim.sourceLineIndex != -1) {
        sim.sourceLineIndex = -1
        sim.retargetStartedAtSec = timeSec
        sim.retargetDurationSec = (0.18f / cameraSpeed).coerceIn(0.05f, 0.4f)
        sim.fromX = sim.x
        sim.fromY = sim.y
        sim.fromScale = sim.scale
        didRetarget = true
    }

    val elapsed = (timeSec - sim.retargetStartedAtSec).coerceAtLeast(0f)
    val phase = (elapsed / sim.retargetDurationSec.coerceAtLeast(0.001f)).coerceIn(0f, 1f)
    val retargetBoost = 1f - fumeEaseOutCubic(phase)
    val entryBias = retargetBoost.pow(0.58f)
    entryPoint?.let { (ex, ey) ->
        targetX = fumeMix(targetX, ex, entryBias)
        targetY = fumeMix(targetY, ey, entryBias)
    }

    // 悬浮（idle float）：上游 staticMode 本端没有对应开关，恒开。
    val floatConfig = when (intensity) {
        AnimationIntensity.CHAOTIC -> Triple(24f, 5.8f, 0.014f)
        AnimationIntensity.CALM -> Triple(14f, 8.5f, 0.008f)
        else -> Triple(18f, 7f, 0.011f)
    }
    val floatPhase = (nowMs / 1000f / floatConfig.second) * PI.toFloat() * 2f
    val floatDivisor = targetScale.coerceAtLeast(0.001f)
    targetX -= (sin(floatPhase * 0.74f + 0.8f) * floatConfig.first * 0.34f) / floatDivisor
    targetY -= (
        sin(floatPhase) * floatConfig.first +
            sin(floatPhase * 0.5f + 1.1f) * floatConfig.first * 0.22f
        ) / floatDivisor
    targetScale = (targetScale * (1f + sin(floatPhase + 0.9f) * floatConfig.third))
        .coerceIn(0.22f, 2.24f)

    if (didRetarget) {
        val bridgeScale = maxOf(sim.scale, targetScale, 0.001f)
        val screenDistance = hypot(
            abs(targetX - sim.fromX) * bridgeScale,
            abs(targetY - sim.fromY) * bridgeScale,
        )
        sim.bridgeDirect = screenDistance >= min(viewportWidthDp, viewportHeightDp) * 0.42f
    }

    val cameraDistance = hypot(targetX - sim.x, targetY - sim.y)
    val useBridge = sim.bridgeDirect && phase < 1f
    if (useBridge) {
        val bridgePhase = fumeEaseInOutCubic(phase)
        val bx = fumeMix(sim.fromX, targetX, bridgePhase)
        val by = fumeMix(sim.fromY, targetY, bridgePhase)
        val bs = fumeMix(sim.fromScale, targetScale, bridgePhase)
        val catchUp = 1f - exp(-dt * fumeMix(10.5f, 17.5f, 1f - phase))
        sim.focusX = bx
        sim.focusY = by
        sim.focusScale = bs
        sim.x += (bx - sim.x) * catchUp
        sim.y += (by - sim.y) * catchUp
        sim.scale += (bs - sim.scale) * catchUp
        sim.scale = sim.scale.coerceIn(0.22f, 2.24f)
        sim.velocityX *= 0.72f
        sim.velocityY *= 0.72f
        sim.velocityScale *= 0.68f
    } else {
        val boostedRate = (4.8f / sim.retargetDurationSec.coerceAtLeast(0.05f)).coerceIn(20f, 54f)
        val targetCatchUp = 1f - exp(-dt * fumeMix(11.2f, boostedRate, retargetBoost))
        sim.focusX += (targetX - sim.focusX) * targetCatchUp
        sim.focusY += (targetY - sim.focusY) * targetCatchUp
        sim.focusScale += (targetScale - sim.focusScale) *
            (1f - exp(-dt * fumeMix(5.4f, 12.8f, retargetBoost)))

        val springStrength = fumeMix(
            208f,
            (15.8f / (sim.retargetDurationSec * sim.retargetDurationSec).coerceAtLeast(0.0064f))
                .coerceIn(260f, 780f),
            retargetBoost,
        )
        val damping = fumeMix(24f, (sqrt(springStrength) * 1.36f).coerceIn(24f, 40f), retargetBoost)
        val accelX = (sim.focusX - sim.x) * springStrength - sim.velocityX * damping
        val accelY = (sim.focusY - sim.y) * springStrength - sim.velocityY * damping
        sim.velocityX += accelX * dt
        sim.velocityY += accelY * dt
        val maxVelocity = fumeMix(
            1320f,
            (cameraDistance / (sim.retargetDurationSec * 0.28f).coerceAtLeast(0.028f))
                .coerceIn(2600f, 8800f),
            retargetBoost,
        )
        sim.velocityX = sim.velocityX.coerceIn(-maxVelocity, maxVelocity)
        sim.velocityY = sim.velocityY.coerceIn(-maxVelocity, maxVelocity)
        sim.x += sim.velocityX * dt
        sim.y += sim.velocityY * dt

        val scaleSpringStrength = fumeMix(54f, 108f, retargetBoost)
        val scaleDamping = fumeMix(13.5f, 21f, retargetBoost)
        val accelScale = (sim.focusScale - sim.scale) * scaleSpringStrength -
            sim.velocityScale * scaleDamping
        sim.velocityScale += accelScale * dt
        sim.velocityScale = sim.velocityScale.coerceIn(-1.6f, 1.6f)
        sim.scale += sim.velocityScale * dt
        sim.scale = sim.scale.coerceIn(0.22f, 2.24f)
    }
}
