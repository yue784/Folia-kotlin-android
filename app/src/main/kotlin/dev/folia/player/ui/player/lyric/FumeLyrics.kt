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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

    val blocks = remember(
        lines, columns, paperWidth, gap, horizontalMargin, verticalMargin, fontFamily, visuals.fontScale,
        colors.primary, wordColors, visuals.keywordColoringEnabled, settings.fumeHeroScale,
    ) {
        buildFumeBlocks(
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
    // 相机：x, y, scale（dp / 无量纲），跨帧保留。
    val initial = blocks.firstOrNull { it.lineIndex == index } ?: blocks.firstOrNull()
    val camera = remember(lines) {
        FloatArray(3).also {
            it[0] = initial?.let { b -> b.x + b.widthDp / 2f } ?: 0f
            it[1] = initial?.let { b -> b.y + b.heightDp / 2f } ?: 0f
            it[2] = 1f
        }
    }
    val lastMs = remember(lines) { longArrayOf(0L) }
    // 打印中的焦点块：已打印前缀每多一个字素才需要重新排版一次；其余帧直接命中缓存。
    val printedLayoutCache = remember(lines, measurer, colors.primary, wordColors, visuals.keywordColoringEnabled) {
        HashMap<Int, Pair<String, TextLayoutResult>>()
    }
    val glowRadiusPx = with(density) { 12.dp.toPx() }
    val minSideDp = min(widthDp, heightDp)
    // 上游 `clamp(minSide*0.115, 64, 124)` 是按桌面视口（≈900 高）定的绝对值；手机上 64dp 行高
    // 已经是屏宽的 16%，会把整张纸推到 2.2 倍最大缩放、只看见两行。这里把上下限改成相对短边，
    // 桌面（短边 ≥900）落回 64..124，与源码一致。
    val targetLineHeightDp = (minSideDp * 0.115f)
        .coerceIn(min(64f, minSideDp * 0.10f), min(124f, minSideDp * 0.16f))

    LyricQualityCanvas(quality = quality) {
        val now = clock.value
        if (lastMs[0] == 0L) lastMs[0] = now
        val dt = ((now - lastMs[0]) / 1000f).coerceIn(1f / 240f, 0.05f)
        lastMs[0] = now

        val focus = blocks.firstOrNull { it.lineIndex == index }
        // 焦点：步进模式跟当前已打印字素的位置，平滑模式跟已打印进度（`fumeCamera.ts:17-84`）。
        val focusProgress = focus?.let { block ->
            val text = block.line.text
            val total = SemanticLayout.splitGraphemes(text).size.coerceAtLeast(1)
            val printed = SemanticLayout.splitGraphemes(resolveFumePrintedText(block.line, now)).size
            (printed.toFloat() / total).coerceIn(0f, 1f)
        } ?: 0f
        val stepped = settings.fumeCameraTrackingMode == FumeCameraTrackingMode.STEPPED
        val targetX = focus?.let { block ->
            if (stepped) {
                // 步进：只跟当前已打印字素的横向位置（`fumeCamera.ts:17-45` 的第一行近似）。
                block.x + block.widthDp * focusProgress
            } else {
                block.x + block.widthDp / 2f
            }
        } ?: camera[0]
        val targetY = focus?.let { block ->
            if (stepped) {
                block.y + min(block.heightDp, block.lineHeightDp) * 0.5f
            } else {
                block.y + block.heightDp / 2f
            }
        } ?: camera[1]
        val targetScale = focus
            ?.let { (targetLineHeightDp / it.lineHeightDp.coerceAtLeast(0.001f)).coerceIn(0.88f, 2.2f) }
            ?: 1f

        // 指数逼近（`fumeCameraStep.ts:334`）。切行时上游会把系数提到 20..54，这里取 2.2 倍的
        // retargetBoost 做同样的「加速追赶」；相机速度倍率同时缩放基准速率。
        val cameraSpeed = settings.fumeCameraSpeed.coerceIn(0.55f, 1.85f)
        val retargeting = abs(targetY - camera[1]) > heightDp * 0.35f
        val rate = (if (retargeting) 11.2f * 2.2f else 11.2f) * cameraSpeed
        val catchUp = 1f - exp(-rate * dt)
        camera[0] += (targetX - camera[0]) * catchUp
        camera[1] += (targetY - camera[1]) * catchUp
        camera[2] += (targetScale - camera[2]) * catchUp

        val s = camera[2].coerceIn(0.22f, 2.24f)

        withTransform({
            translate(widthPx / 2f, heightPx / 2f)
            scale(s, s, Offset.Zero)
            translate(-camera[0] * densityScale, -camera[1] * densityScale)
        }) {
            val halfW = widthPx / 2f / s + 40f * densityScale
            val halfH = heightPx / 2f / s + 60f * densityScale
            val left = camera[0] * densityScale - halfW
            val right = camera[0] * densityScale + halfW
            val top = camera[1] * densityScale - halfH
            val bottom = camera[1] * densityScale + halfH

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
                    // 先铺一整块的「幽灵」，打印进度变化时行数不会跳。
                    drawText(
                        textLayoutResult = block.layout,
                        topLeft = Offset(bx, by),
                        color = Color.Unspecified,
                        alpha = 0.16f,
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
                        textLayoutResult = block.layout,
                        topLeft = Offset(bx, by),
                        color = Color.Unspecified,
                        alpha = alpha,
                    )
                }
            }
        }
    }
}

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
)

private fun buildFumeBlocks(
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
): List<FumeBlock> {
    val entries = lines.withIndex().filter { it.value.text.isNotBlank() }
    if (entries.isEmpty()) return emptyList()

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
            ),
        )
    }
    return blocks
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
 * `resolvePrintedGraphemeCount`（`fumeReveal.ts:138-174`）的等价：按词起点累加可见字素，
 * 词内按 `(now-start)/(end-start)` 线性展开，行尾一次性补齐。
 */
private fun resolveFumePrintedText(line: ParsedLyricLine, nowMs: Long): String {
    if (nowMs < line.startMs) return ""
    if (nowMs >= line.endMs) return line.text
    val graphemes = SemanticLayout.splitGraphemes(line.text)
    if (line.words.isEmpty()) {
        val duration = (line.endMs - line.startMs).coerceAtLeast(1L)
        val progress = ((nowMs - line.startMs).toFloat() / duration).coerceIn(0f, 1f)
        val count = (progress * graphemes.size + if (progress > 0f) 1f else 0f).toInt()
            .coerceIn(0, graphemes.size)
        return graphemes.take(count).joinToString("")
    }
    var printed = 0
    for (word in line.words) {
        if (nowMs < word.startMs) break
        val wordGraphemes = SemanticLayout.splitGraphemes(word.text)
        if (nowMs >= word.endMs) {
            printed += wordGraphemes.size
            continue
        }
        val duration = (word.endMs - word.startMs).coerceAtLeast(1L)
        val progress = ((nowMs - word.startMs).toFloat() / duration).coerceIn(0f, 1f)
        printed += (progress * wordGraphemes.size + 0.2f).toInt().coerceAtLeast(1)
        break
    }
    return graphemes.take(printed.coerceIn(0, graphemes.size)).joinToString("")
}

