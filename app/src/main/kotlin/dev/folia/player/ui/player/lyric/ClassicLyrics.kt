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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import android.os.Build
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.style.LyricStyleMath
import dev.folia.domain.lyrics.style.LyricViewport
import dev.folia.domain.lyrics.style.SemanticLayout
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlinx.coroutines.delay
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
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val modelCache = remember { ClassicLineModelCache() }
    val rotationEnabled = settings.classicWordRotation
    val legacyLayout = settings.classicLegacyLayout
    val avoidOverlap = settings.classicAvoidOverlap && !legacyLayout
    val wordSpacing = settings.classicWordSpacing
    val fontScale = visuals.fontScale
    fun specFor(target: ParsedLyricLine) = ClassicLineSpec(
        line = target,
        widthPx = widthPx,
        heightPx = heightPx,
        fontScale = fontScale,
        intensity = intensity,
        fontFamily = fontFamily,
        rotationEnabled = rotationEnabled,
        avoidOverlap = avoidOverlap,
        legacyLayout = legacyLayout,
        wordSpacing = wordSpacing,
    )
    // 下一行排版预热：换行过渡那一帧才首次测量/排版新行（词宽、折行、避让搜索）
    // 会把首帧压过 vsync。这里在当前行换上来后延迟到过渡结束再在空闲时把下一行算好，
    // 换行时直接命中缓存；延迟保证预热不和 300ms 的过渡动画抢同一帧。
    LaunchedEffect(
        index, lines, widthPx, heightPx, fontScale, intensity, fontFamily,
        rotationEnabled, avoidOverlap, legacyLayout, wordSpacing, modelCache, measurer,
    ) {
        val next = lines.getOrNull(index + 1) ?: return@LaunchedEffect
        delay(420)
        val spec = specFor(next)
        if (modelCache.peek(spec) == null) {
            modelCache.getOrBuild(spec) { buildClassicLineModel(spec, measurer, density) }
        }
    }

    AnimatedContent(
        targetState = index,
        transitionSpec = ClassicLineTransition,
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
                cache = modelCache,
                measurer = measurer,
                density = density,
            )
        }
    }
}

private data class ClassicLineSpec(
    val line: ParsedLyricLine,
    val widthPx: Int,
    val heightPx: Int,
    val fontScale: Float,
    val intensity: AnimationIntensity,
    val fontFamily: FontFamily,
    val rotationEnabled: Boolean,
    val avoidOverlap: Boolean,
    val legacyLayout: Boolean,
    val wordSpacing: Float,
)

private class ClassicLineModel(
    /** 实际要绘制的词（含逐词时间）。非 legacy 来自 `buildPostLyricLayoutUnits` 的显示词。 */
    val words: List<ParsedLyricWord>,
    val style: TextStyle,
    val layout: LyricStyleMath.ClassicLineLayout,
    val blockTop: Float,
    val blockLeft: Float,
    val rotationEnabled: Boolean,
    val poseScale: Float,
    val wordModels: List<ClassicWordModel?>,
)

private class ClassicLineModelCache {
    private val entries = object : LinkedHashMap<ClassicLineSpec, ClassicLineModel>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ClassicLineSpec, ClassicLineModel>?): Boolean =
            size > 6
    }

    fun peek(spec: ClassicLineSpec): ClassicLineModel? = entries[spec]

    fun getOrBuild(spec: ClassicLineSpec, build: () -> ClassicLineModel?): ClassicLineModel? {
        entries[spec]?.let { return it }
        val model = build() ?: return null
        entries[spec] = model
        return model
    }
}

private fun buildClassicLineModel(
    spec: ClassicLineSpec,
    measurer: TextMeasurer,
    density: Density,
): ClassicLineModel? {
    val line = spec.line
    val widthDp = spec.widthPx / density.density
    val heightDp = spec.heightPx / density.density
    if (widthDp <= 0f || heightDp <= 0f) return null
    val viewport = LyricViewport(widthDp, heightDp)

    // 上游容器 `p-8`：歌词区左右各 32px 内边距；内层 `max-w-6xl` 限宽 1152px。
    val areaWidth = (widthDp - 2 * CLASSIC_PADDING_DP).coerceAtLeast(1f)
    val contentWidth = minOf(areaWidth, CLASSIC_MAX_WIDTH_DP)

    val fontScale = spec.fontScale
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

    // 非 legacy 走上游的语义排版单元（`buildPostLyricLayoutUnits` 会优先使用行上保存的分词 /
    // icu-folia 预切）；legacy 保持解析器逐词。显示词的时间仍来自原始 ParsedLyricWord。
    val layoutWords: List<ParsedLyricWord> = if (spec.legacyLayout) {
        line.words
    } else {
        SemanticLayout.buildDisplayWords(
            SemanticLayout.buildPostLyricLayoutUnits(line, semantic = true, sticky = true),
        )
    }
    val displayWords: List<ParsedLyricWord> = layoutWords.ifEmpty { line.words }.ifEmpty {
        if (line.text.isEmpty()) emptyList()
        else listOf(ParsedLyricWord(line.text, line.startMs, line.endMs))
    }
    val words = displayWords.map { it.text }
    val isInterlude = line.text == "......"
    val rtl = isRtlText(line.text)
    val rotationEnabled = spec.rotationEnabled
    val avoidOverlap = spec.avoidOverlap

    fun styleFor(sizeSp: Float) = TextStyle(
        fontFamily = spec.fontFamily,
        fontSize = sizeSp.sp,
        lineHeight = (sizeSp * LyricStyleMath.GLOW_WORD_LINE_HEIGHT).sp,
        fontWeight = FontWeight.Bold,
    )

    val baseStyle = styleFor(fontSp)
    val baseWidths = words.map {
        measurer.measure(it, baseStyle, maxLines = 1, softWrap = false).size.width / density.density
    }

    fun layoutAt(scale: Float): LyricStyleMath.ClassicLineLayout = LyricStyleMath.buildClassicLine(
        texts = words,
        widths = baseWidths.map { it * scale },
        seedSeconds = line.startMs / 1000.0,
        intensity = spec.intensity,
        fontPx = fontSp * scale,
        containerWidthPx = contentWidth,
        rotationEnabled = rotationEnabled,
        wordSpacing = spec.wordSpacing,
        legacyLayout = spec.legacyLayout,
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
    val wordModels = layout.words.mapIndexed { i, placed ->
        val word = displayWords.getOrNull(i)
        if (word == null) null else buildClassicWordModel(placed.text, word, style, measurer, density)
    }
    return ClassicLineModel(
        words = displayWords,
        style = style,
        layout = layout,
        blockTop = blockTop,
        blockLeft = blockLeft,
        rotationEnabled = rotationEnabled,
        poseScale = poseScale,
        wordModels = wordModels,
    )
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
    cache: ClassicLineModelCache,
    measurer: TextMeasurer,
    density: Density,
) {
    if (widthPx <= 0 || heightPx <= 0) return
    val spec = ClassicLineSpec(
        line = line,
        widthPx = widthPx,
        heightPx = heightPx,
        fontScale = visuals.fontScale,
        intensity = intensity,
        fontFamily = fontFamily,
        rotationEnabled = settings.classicWordRotation,
        avoidOverlap = settings.classicAvoidOverlap && !settings.classicLegacyLayout,
        legacyLayout = settings.classicLegacyLayout,
        wordSpacing = settings.classicWordSpacing,
    )
    val model = remember(spec) {
        cache.getOrBuild(spec) { buildClassicLineModel(spec, measurer, density) }
    } ?: return
    val layout = model.layout
    val style = model.style
    val rotationEnabled = model.rotationEnabled
    val poseScale = model.poseScale
    val blockTop = model.blockTop
    val blockLeft = model.blockLeft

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

    // 词色按「整行区间 × 显示词的字符区间」相交匹配：分词比关键词粗（如「星光」vs「光」）也能命中，
    // 英文仍由 WordColoring 的整词规则约束。找不到字符区间的词退回旧的按词包含匹配。
    val keywordEnabled = visuals.keywordColoringEnabled
    val wordSpans = remember(model, line.text) {
        WordColoring.locateSequential(line.text, model.words.map { it.text })
    }
    val keywordRanges = remember(line.text, wordColors, keywordEnabled) {
        if (keywordEnabled && wordColors.isNotEmpty()) WordColoring.buildRanges(line.text, wordColors) else emptyList()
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
            val wordModel = model.wordModels.getOrNull(i)
            val word = model.words.getOrNull(i)
            if (word != null && wordModel != null) {
                // 命中主题词色时，整词基色与高亮都换成词色，
                // 让一行歌词在没有扫光时也能呈现多个主题颜色。
                val matchedWordColor = if (!keywordEnabled || wordColors.isEmpty()) {
                    null
                } else {
                    val hit = wordSpans.getOrNull(i)?.let { WordColoring.colorOfSpan(keywordRanges, it) }
                    hit?.let { androidx.compose.ui.graphics.Color(it) }
                        ?: resolveLyricWordColor(placed.text, wordColors, keywordEnabled)
                }
                ClassicWord(
                    word = word,
                    clock = clock,
                    baseX = blockLeft + placed.baseX,
                    baseY = blockTop + placed.baseY,
                    pose = placed.pose,
                    baseColor = matchedWordColor ?: colors.primary,
                    activeColor = matchedWordColor ?: colors.accent,
                    rotationEnabled = rotationEnabled,
                    intensity = intensity,
                    poseScale = poseScale,
                    model = wordModel,
                )
            }
        }
    }
}

/** 三态：未唱 / 正在唱 / 唱过。判定与上游 `GlowWord` 一致（lookahead 150ms，active 到词尾）。 */

/**
 * 流光 / 云阶共用的逐词渲染。
 *
 * 旧实现把 `clock.value` 读在组合阶段：时钟每帧变，每个词（含已唱过的）每帧重组一次
 * Text + 样式 + graphicsLayer；换行过渡期间新旧两行同时在树里，重组量翻倍，于是每次
 * 换行都掉一帧。现在所有逐帧量都只改 layout / draw：
 *  - 摆放走 `offset {}`（layout 阶段读时钟）；
 *  - 缩放 / 旋转 / 进场虚化走 `graphicsLayer {}`（图层阶段读时钟，模糊用 RenderEffect，
 *    不再每帧改 `Modifier.blur` 参数逼重组）；
 *  - 颜色与发光走 `Canvas` 的 draw 阶段 `drawText`（文字布局只量一次并缓存）。
 * 组合阶段不再读时钟，词节点只在换行 / 字号变化时重组。
 */
/**
 * 一个词的预排版结果：字素切分、逐字素 TextLayout、逐字素发光时间轴与最终尺寸。
 * 由行模型构建器提前算好（下一行预热），换行首帧不再在主线程量文字。
 */
internal class ClassicWordModel(
    val graphemes: List<String>,
    val layouts: List<TextLayoutResult>,
    val timings: List<Pair<Long, Long>>,
    val widthDp: androidx.compose.ui.unit.Dp,
    val heightDp: androidx.compose.ui.unit.Dp,
)

internal fun buildClassicWordModel(
    text: String,
    word: ParsedLyricWord,
    style: TextStyle,
    measurer: TextMeasurer,
    density: Density,
): ClassicWordModel {
    val graphemes = SemanticLayout.splitGraphemes(text)
    // 单字素（中文整词）量整词；多字素（英文 It's 等）逐字素量，与上游逐字素错开发光一致。
    val pieces = if (graphemes.size <= 1) listOf(text) else graphemes
    val layouts = pieces.map { measurer.measure(it, style, maxLines = 1, softWrap = false) }
    val totalWidthPx = layouts.sumOf { it.size.width }.coerceAtLeast(1)
    val totalHeightPx = layouts.maxOf { it.size.height }.coerceAtLeast(1)
    val timings = if (graphemes.size <= 1) emptyList()
    else LyricStyleMath.graphemeTimings(word.startMs, word.endMs, graphemes.size)
    return ClassicWordModel(
        graphemes = graphemes,
        layouts = layouts,
        timings = timings,
        widthDp = with(density) { totalWidthPx.toDp() },
        heightDp = with(density) { totalHeightPx.toDp() },
    )
}

@Composable
internal fun ClassicWord(
    word: dev.folia.domain.lyrics.ParsedLyricWord,
    clock: State<Long>,
    baseX: Float,
    baseY: Float,
    pose: LyricStyleMath.ClassicWordPose,
    baseColor: androidx.compose.ui.graphics.Color,
    activeColor: androidx.compose.ui.graphics.Color,
    rotationEnabled: Boolean,
    intensity: AnimationIntensity,
    poseScale: Float,
    model: ClassicWordModel,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val graphemes = model.graphemes
    val layouts = model.layouts
    val widthDp = model.widthDp
    val heightDp = model.heightDp
    val glowRadiusPx = with(density) { 20.dp.toPx() }
    val passedAlpha = if (intensity == AnimationIntensity.CHAOTIC) 0.9f else 0.82f
    val timings = model.timings
    val blurCache = remember { BlurEffectCache() }

    fun frameAt(nowMs: Long) = LyricStyleMath.classicWordFrame(
        pose = pose,
        nowMs = nowMs,
        startMs = word.startMs,
        endMs = word.endMs,
        rotationEnabled = rotationEnabled,
        passedAlpha = passedAlpha,
        poseScale = poseScale,
    )

    Canvas(
        modifier = Modifier
            .size(widthDp, heightDp)
            // 位移走 layout offset（与旧实现一致，Robolectric 截图下也不被图层边界裁掉）。
            .offset {
                val frame = frameAt(clock.value)
                IntOffset(
                    (baseX + frame.translationX).dp.roundToPx(),
                    (baseY + frame.translationY).dp.roundToPx(),
                )
            }
            .graphicsLayer {
                val frame = frameAt(clock.value)
                scaleX = frame.scale
                scaleY = frame.scale
                rotationZ = frame.rotate
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    renderEffect = if (frame.blurPx > 0.5f && frame.alpha > 0.01f) {
                        blurCache.effect(frame.blurPx * density.density)
                    } else {
                        null
                    }
                }
            },
    ) {
        val now = clock.value
        val frame = frameAt(now)
        if (frame.alpha <= 0.004f) return@Canvas
        // 透明度折进颜色通道（与旧实现一致），不用额外的 alpha 图层。
        val color = lerpColor(baseColor, activeColor, frame.activeMix).copy(alpha = frame.alpha)
        if (graphemes.size <= 1) {
            val glow = LyricStyleMath.glowAlpha(now, word.startMs, word.endMs)
            val shadow = if (glow > 0.01f) {
                Shadow(color = activeColor.copy(alpha = 0.55f * glow), blurRadius = glowRadiusPx)
            } else {
                null
            }
            drawText(
                textLayoutResult = layouts[0],
                color = color,
                topLeft = Offset.Zero,
                shadow = shadow,
            )
        } else {
            var x = 0f
            layouts.forEachIndexed { i, layout ->
                val (charStart, charEnd) = timings.getOrElse(i) { word.startMs to word.endMs }
                val glow = LyricStyleMath.graphemeGlowAlpha(now, charStart, charEnd, word.startMs)
                val shadow = if (glow > 0.01f) {
                    Shadow(color = activeColor.copy(alpha = 0.55f * glow), blurRadius = glowRadiusPx)
                } else {
                    null
                }
                drawText(
                    textLayoutResult = layout,
                    color = color,
                    topLeft = Offset(x, 0f),
                    shadow = shadow,
                )
                x += layout.size.width
            }
        }
    }
}

/** 进场虚化的 RenderEffect 缓存：半径按 0.25px 量化，避免每帧新建原生对象。 */
private class BlurEffectCache {
    private var radius = -1f
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null

    fun effect(radiusPx: Float): androidx.compose.ui.graphics.RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val q = kotlin.math.round(radiusPx * 4f) / 4f
        if (q <= 0f) return null
        if (q != radius) {
            radius = q
            effect = BlurEffect(q, q, TileMode.Clamp)
        }
        return effect
    }
}

// 上游 `activeLineContainerMotion`（normal 档）：进场 opacity 0 / scale .9 / blur 10px，
// 退场 opacity 0 / scale 1.1 / blur 20px，300ms。
// 提到顶层常量：每次组合都新建 lambda 会让 AnimatedContent 参数不稳定、被迫跟着父级重组。
private val ClassicLineTransition: AnimatedContentTransitionScope<Int>.() -> ContentTransform = {
    (fadeIn(tween(300)) + scaleIn(initialScale = 0.9f, animationSpec = tween(300))) togetherWith
        (fadeOut(tween(300)) + scaleOut(targetScale = 1.1f, animationSpec = tween(300)))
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
