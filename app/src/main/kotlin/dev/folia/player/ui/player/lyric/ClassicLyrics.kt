package dev.folia.player.ui.player.lyric

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.LyricStyleMath
import dev.folia.domain.lyrics.style.LyricViewport
import dev.folia.domain.lyrics.style.SemanticLayout
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.max

/**
 * 流光（上游 `classic/Visualizer.tsx` + `GlowWord.tsx`）。
 *
 * 与莫奈不同，它**只画当前行**，词按 flex 流式排布：
 *  - 行宽 = `min(容器宽 - 2×32dp, 1152dp)`（上游 `p-8` + `max-w-6xl`）；
 *  - 每个词带 `margin-inline-end`（由放大溢出 + 抖动差 + 0.05em 缝算出），放不下就换行；
 *  - 整行按 `justify-content`（种子决定 start/center/end/around/between）水平分布，垂直居中。
 *
 * 每个词再叠一层 transform，三态逐帧算（[LyricStyleMath.classicWordFrame]）：
 *  - waiting：透明、缩到 0.5、按 `sin/cos` 甩到四周、多转 20° —— 这就是「从各个方向飞出来」；
 *  - active：spring 落位、放大 1.4 倍、点亮成 accent；
 *  - passed：回落、变淡到 0.82、5 秒里慢慢再转 `passedRotate`。
 */
@Composable
internal fun ClassicLyrics(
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

    AnimatedContent(
        targetState = index,
        transitionSpec = {
            // 上游 `activeLineContainerMotion`（normal 档）：进场 opacity 0 / scale .9 / blur 10px，
            // 退场 opacity 0 / scale 1.1 / blur 20px，300ms。
            (fadeIn(tween(300)) + scaleIn(initialScale = 0.9f, animationSpec = tween(300))) togetherWith
                (fadeOut(tween(300)) + scaleOut(targetScale = 1.1f, animationSpec = tween(300)))
        },
        label = "classicLine",
        modifier = Modifier.fillMaxSize(),
    ) { shownIndex ->
        val shown = lines.getOrNull(shownIndex)
        if (shown == null) {
            LyricWaiting(colors, widthPx)
        } else {
            ClassicLine(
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
            )
        }
    }
}

@Composable
private fun ClassicLine(
    line: ParsedLyricLine,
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
    if (widthPx <= 0 || heightPx <= 0) return
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 32)

    val widthDp = widthPx / density.density
    val heightDp = heightPx / density.density
    val viewport = LyricViewport(widthDp, heightDp)

    // 上游容器 `p-8`：歌词区左右各 32px 内边距；内层 `max-w-6xl` 限宽 1152px。
    val areaWidth = (widthDp - 2 * CLASSIC_PADDING_DP).coerceAtLeast(1f)
    val contentWidth = minOf(areaWidth, CLASSIC_MAX_WIDTH_DP)

    val fontScale = visuals.fontScale
    // 上游：`clamp(2.25rem, 6vw, 4.5rem)`，rem=16。CSS px 与 dp 同量级，这里全程用 dp/sp。
    // 手机竖屏时 vw 项掉到下限以下，2.25rem 在 345dp 的列宽里明显偏大，按列宽收一档下限；
    // 横屏宽度富余，但内容框只有 253dp 高，用高度上限约束字号（最多排三行半）。
    val minSp = 2.25f * fontScale * 16f * viewport.portraitCompact
    val vwSp = 6f * fontScale * widthDp / 100f
    val maxSp = 4.5f * fontScale * 16f
    val fontSp = minOf(maxOf(minSp, minOf(vwSp, maxSp)), heightDp / CLASSIC_HEIGHT_DIVISOR)
        .coerceAtLeast(14f)
    // 上游那些无单位的 px 常数（散布 20/60、飞出 100/50）是在桌面 72px 字号下调的；
    // 字号撞到 4.5rem 上限时比例为 1，与源码一致，窄屏上等比收小。
    val poseScale = (fontSp / maxSp).coerceIn(0.35f, 1f)

    val words = remember(line) {
        if (line.words.isNotEmpty()) line.words.map { it.text }
        else listOf(line.text).filter { it.isNotEmpty() }
    }
    val isInterlude = line.text == "......"
    val rtl = remember(line.text) { isRtlText(line.text) }
    val rotationEnabled = settings.classicWordRotation
    val avoidOverlap = settings.classicAvoidOverlap && !settings.classicLegacyLayout

    fun styleFor(sizeSp: Float) = TextStyle(
        fontFamily = fontFamily,
        fontSize = sizeSp.sp,
        lineHeight = (sizeSp * LyricStyleMath.GLOW_WORD_LINE_HEIGHT).sp,
        fontWeight = FontWeight.Bold,
    )

    val baseStyle = styleFor(fontSp)
    val baseWidths = remember(words, baseStyle) {
        words.map {
            measurer.measure(it, baseStyle, maxLines = 1, softWrap = false).size.width / density.density
        }
    }

    fun layoutAt(scale: Float): LyricStyleMath.ClassicLineLayout = LyricStyleMath.buildClassicLine(
        texts = words,
        widths = baseWidths.map { it * scale },
        seedSeconds = line.startMs / 1000.0,
        intensity = intensity,
        fontPx = fontSp * scale,
        containerWidthPx = contentWidth,
        rotationEnabled = rotationEnabled,
        wordSpacing = settings.classicWordSpacing,
        legacyLayout = settings.classicLegacyLayout,
        avoidOverlap = avoidOverlap,
        rtl = rtl,
        isInterlude = isInterlude,
        poseScale = poseScale,
    )

    // 1) 先按宽度收：手机竖屏的列宽只有桌面的三分之一，八九个字按桌面字号必然折行，
    //    还会折出一个孤字。上游 `useOverlapFit` 就是「放不下就按比例收字号」，这里照同一
    //    思路用**单行总宽**直接算出需要的比例，收到 0.62 还放不下就认了，宁可折行也不缩成芝麻。
    var lineScale = 1f
    var layout = layoutAt(lineScale)
    if (lineScale > MIN_READABLE_FIT && layout.singleRowWidthPx > contentWidth) {
        val ratio = (contentWidth / layout.singleRowWidthPx).coerceIn(MIN_READABLE_FIT, 1f)
        val fitted = layoutAt(lineScale * ratio * 0.99f)
        if (fitted.singleRowWidthPx <= contentWidth) {
            lineScale *= ratio
            layout = fitted
        }
    }
    // 2) 再按高度收：手机横屏只有 253dp 高，长句折成三四行后（放大 1.4 倍的 active 词
    //    还会再伸出 rowGap）会直接顶出歌词区。旧实现只在 `avoidOverlap` 打开时做这一步，
    //    默认关掉时只能靠裁切；这里无条件做，并且循环到真的放得下（换行边界会随字号变化）。
    var fitGuard = 0
    while (layout.contentHeightPx > heightDp && lineScale > MIN_FIT && fitGuard < 4) {
        val ratio = (heightDp / layout.contentHeightPx * 0.98f).coerceIn(MIN_FIT, 1f)
        val next = max(MIN_FIT, lineScale * ratio)
        if (next >= lineScale) break
        lineScale = next
        layout = layoutAt(lineScale)
        fitGuard++
    }

    val style = styleFor(fontSp * lineScale)
    // 行块在歌词区里垂直居中（上游 `h-[70vh] flex items-center` + 行容器 `content-center`）。
    val blockTop = ((heightDp - layout.contentHeightPx) / 2f).coerceAtLeast(0f)
    // 内容比 1152 窄时内层块居中；窄屏上 areaWidth < 1152，块就是整行。
    val blockLeft = CLASSIC_PADDING_DP + ((areaWidth - contentWidth) / 2f).coerceAtLeast(0f)

    val floatSpec = remember(intensity, settings.classicBreathingFloat) {
        LyricStyleMath.breathingFloat(intensity, settings.classicBreathingFloat)
    }
    val infinite = rememberInfiniteTransition(label = "classicFloat")
    val floatY = floatSpec?.let { spec ->
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = spec.durationMs
                    0f at 0
                    -spec.distancePx at spec.durationMs / 4
                    0f at spec.durationMs / 2
                    spec.distancePx * 0.45f at spec.durationMs * 3 / 4
                    0f at spec.durationMs
                },
            ),
            label = "classicFloatY",
        )
    }
    val floatScale = floatSpec?.let { spec ->
        infinite.animateFloat(
            initialValue = 1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = spec.durationMs
                    1f at 0
                    1f + 0.01f * spec.multiplier at spec.durationMs / 4
                    1f at spec.durationMs / 2
                    1f - 0.005f * spec.multiplier at spec.durationMs * 3 / 4
                    1f at spec.durationMs
                },
            ),
            label = "classicFloatScale",
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = floatY?.value ?: 0f
                val s = floatScale?.value ?: 1f
                scaleX = s
                scaleY = s
            },
    ) {
        layout.words.forEachIndexed { i, placed ->
            val word = line.words.getOrNull(i)
            if (word != null) {
                ClassicWord(
                    text = placed.text,
                    word = word,
                    clock = clock,
                    style = style,
                    baseX = blockLeft + placed.baseX,
                    baseY = blockTop + placed.baseY,
                    pose = placed.pose,
                    baseColor = colors.primary,
                    // 上游 `resolveWordColor(text, theme.wordColors, theme.accentColor)`：
                    // 命中主题关键词取主题色，否则 accent。
                    activeColor = keywordColorOf(
                        placed.text,
                        wordColors,
                        colors.accent,
                        visuals.keywordColoringEnabled,
                    ),
                    rotationEnabled = rotationEnabled,
                    intensity = intensity,
                    poseScale = poseScale,
                )
            }
        }
    }
}

/** 三态：未唱 / 正在唱 / 唱过。判定与上游 `GlowWord` 一致（lookahead 150ms，active 到词尾）。 */
private enum class WordState { WAITING, ACTIVE, PASSED }

@Composable
internal fun ClassicWord(
    text: String,
    word: dev.folia.domain.lyrics.ParsedLyricWord,
    clock: State<Long>,
    style: TextStyle,
    baseX: Float,
    baseY: Float,
    pose: LyricStyleMath.ClassicWordPose,
    baseColor: androidx.compose.ui.graphics.Color,
    activeColor: androidx.compose.ui.graphics.Color,
    rotationEnabled: Boolean,
    intensity: AnimationIntensity,
    poseScale: Float,
) {
    val state by remember(word) {
        derivedStateOf {
            val now = clock.value
            when {
                now < word.startMs - LyricStyleMath.GLOW_WORD_LOOKAHEAD_MS -> WordState.WAITING
                now <= word.endMs -> WordState.ACTIVE
                else -> WordState.PASSED
            }
        }
    }
    // clock 每帧变，读它会让本节点逐帧重组，frame 也就逐帧重算。
    val now = clock.value
    val frame = LyricStyleMath.classicWordFrame(
        pose = pose,
        nowMs = now,
        startMs = word.startMs,
        endMs = word.endMs,
        rotationEnabled = rotationEnabled,
        passedAlpha = if (intensity == AnimationIntensity.CHAOTIC) 0.9f else 0.82f,
        poseScale = poseScale,
    )
    // 透明度折进颜色通道，而不是 graphicsLayer 的 alpha：少一层离屏缓冲，
    // 也让文字阴影（发光）跟正文在同一次绘制里出，不会被图层边界切成方块。
    val color = lerpColor(baseColor, activeColor, frame.activeMix).copy(alpha = frame.alpha)
    val glowRadiusPx = with(LocalDensity.current) { 20.dp.toPx() }

    // 位移走 layout offset 而不是 graphicsLayer 的 translationX/Y：
    // 后者在 Robolectric 的 Skia 下会把字形按图层边界裁掉（真机正常），
    // 而 layout offset 与 translate 在这里等价，逐帧改也只是一次摆放。
    val modifier = Modifier
        .offset {
            IntOffset(
                (baseX + frame.translationX).dp.roundToPx(),
                (baseY + frame.translationY).dp.roundToPx(),
            )
        }
        .graphicsLayer {
            scaleX = frame.scale
            scaleY = frame.scale
            rotationZ = frame.rotate
        }
        // 上游正文层 `filter: blur(10px)`：未唱时虚化，进 active 后 200ms 内收干。
        // 完全透明的词不挂模糊层：alpha 已经是 0，模糊也没有可看的东西，却要多开一个离屏缓冲。
        // （顺带一提：Robolectric 的软件渲染会把 `Modifier.blur` 的层画成一块黑底，
        //   所以截图里「刚进 active」的字周围会有方块；真机走 RenderEffect，没有这个问题。）
        .then(
            if (frame.blurPx > 0.5f && frame.alpha > 0.01f) Modifier.blur(frame.blurPx.dp) else Modifier,
        )

    val graphemes = remember(text) { SemanticLayout.splitGraphemes(text) }
    if (graphemes.size <= 1) {
        // 单字素（典型的中文逐字词）：整词一条持续包络，与上游 `total === 1` 分支一致。
        val glow = LyricStyleMath.glowAlpha(now, word.startMs, word.endMs)
        val wordStyle = if (glow > 0.01f) {
            style.copy(
                shadow = Shadow(color = activeColor.copy(alpha = 0.55f * glow), blurRadius = glowRadiusPx),
            )
        } else {
            style
        }
        Text(
            text = text,
            style = wordStyle,
            color = color,
            maxLines = 1,
            softWrap = false,
            modifier = modifier,
        )
    } else {
        // 多字素（如英文 `It's`）：按上游 `wordGlow.ts` 的 `total > 1` 分支逐字素错开发光。
        // 逐字素渲染（同一 style、无字距）与整词排版等宽，正文色由整词统一给出，
        // 每个字素只叠一条自己的 Shadow 包络——所以视觉上仍是一个词，只是光从左到右扫过去。
        val timings = remember(text, word.startMs, word.endMs) {
            LyricStyleMath.graphemeTimings(word.startMs, word.endMs, graphemes.size)
        }
        Row(modifier = modifier) {
            graphemes.forEachIndexed { i, grapheme ->
                val (charStart, charEnd) = timings.getOrElse(i) { word.startMs to word.endMs }
                val glow = LyricStyleMath.graphemeGlowAlpha(now, charStart, charEnd, word.startMs)
                val graphemeStyle = if (glow > 0.01f) {
                    style.copy(
                        shadow = Shadow(color = activeColor.copy(alpha = 0.55f * glow), blurRadius = glowRadiusPx),
                    )
                } else {
                    style
                }
                Text(
                    text = grapheme,
                    style = graphemeStyle,
                    color = color,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

private const val CLASSIC_PADDING_DP = 32f
private const val CLASSIC_MAX_WIDTH_DP = 1152f

/** 上游 `h-[70vh]` 的字号高度余量：内容框高 ÷ 3.2 约等于「三行半」的上限。 */
private const val CLASSIC_HEIGHT_DIVISOR = 3.2f

/** 上游 `useOverlapFit` 的 `MIN_FIT`：最多缩到一半，再小宁可裁切。 */
private const val MIN_FIT = 0.5f

/** 为了不折行而收字号时的下限：再小就宁可折行（0.62 × 29.5dp ≈ 18dp，仍可读）。 */
private const val MIN_READABLE_FIT = 0.62f

internal fun lerpColor(
    from: androidx.compose.ui.graphics.Color,
    to: androidx.compose.ui.graphics.Color,
    t: Float,
): androidx.compose.ui.graphics.Color {
    val f = t.coerceIn(0f, 1f)
    return androidx.compose.ui.graphics.Color(
        red = from.red + (to.red - from.red) * f,
        green = from.green + (to.green - from.green) * f,
        blue = from.blue + (to.blue - from.blue) * f,
        alpha = from.alpha + (to.alpha - from.alpha) * f,
    )
}

/** 上游 `resolveLyricTextDirection`：看第一个有方向的字母。 */
private fun isRtlText(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        if (Character.isLetter(cp)) {
            return isRtlCodePoint(cp)
        }
        i += Character.charCount(cp)
    }
    return false
}

/** 上游 RTL 脚点：阿拉伯、希伯来、叙利亚、塔安那、NKo、撒玛利亚、曼达、阿德拉姆。 */
private fun isRtlCodePoint(cp: Int): Boolean = when (cp) {
    in 0x0590..0x05FF, // Hebrew
    in 0x0600..0x06FF, // Arabic
    in 0x0700..0x074F, // Syriac
    in 0x0750..0x077F, // Arabic Supplement
    in 0x0780..0x07BF, // Thaana
    in 0x07C0..0x07FF, // NKo
    in 0x0800..0x083F, // Samaritan
    in 0x0840..0x085F, // Mandaic
    in 0x08A0..0x08FF, // Arabic Extended-A
    in 0xFB50..0xFDFF, // Arabic Presentation Forms-A
    in 0xFE70..0xFEFF, // Arabic Presentation Forms-B
    in 0x1E900..0x1E95F, // Adlam
    -> true
    else -> false
}

@Composable
internal fun LyricWaiting(colors: FoliaColors, widthPx: Int) {
    Text(
        text = "等待音乐…",
        color = colors.textSecondary,
        fontSize = with(LocalDensity.current) { (widthPx * 0.03f).coerceIn(16f, 28f).toSp() },
        modifier = Modifier.fillMaxWidth(),
    )
}
