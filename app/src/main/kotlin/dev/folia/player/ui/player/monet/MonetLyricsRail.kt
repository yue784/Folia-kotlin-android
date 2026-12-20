package dev.folia.player.ui.player.monet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.player.lyrics.LyricTokens
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.player.lyrics.rememberLyricClock
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 莫奈歌词轨（竖屏 / 横屏两套布局）。
 *
 * ## 高亮方式（与上游的差异）
 * 上游对「有逐字时间的歌词」用的是**扫色遮罩**：一行字被一条推进的边界切成已唱 / 未唱两半。
 * 在行级 LRC 上按字均分推算时，这条边界常落在某个字的中间，一个字左半亮右半暗，
 * 视觉上就是「黑白两道来回滚」。
 *
 * 这里改成**整字离散点亮 + 脉冲弹跳**：
 *  - 未唱的字是「低透明度的同一个颜色」，不是黑；
 *  - 唱到某个字，该字在 150ms 内渐亮到满，同时向上轻跳 6dp、放大 9%，420ms 回落；
 *  - 始终没有任何一条「一半亮一半暗」的边界。
 *
 * ## 行级聚焦
 * 当前行满亮、满字号；上下行按与焦点的距离连续衰减（透明度与缩放都连续），
 * 切行时焦点位置用 spring 滚动，行不再是「啪」地跳。
 *
 * ## 布局
 * - 竖屏：左上曲目块（歌手 / 竖线 / 歌名 / MONET），歌词列靠左，焦点行约 55% 高；
 * - 横屏：同样的曲目块（更紧凑），歌词列占左侧，右侧留给封面卡片（由调用方叠加）。
 */
@Composable
fun MonetLyricsRail(
    lyrics: ParsedLyrics?,
    positionMs: Long,
    playing: Boolean,
    visuals: MonetVisuals = MonetVisuals.DEFAULT,
    title: String = "",
    artist: String = "",
    colors: FoliaColors = FoliaTheme.colors,
    onSeek: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (lyrics == null || lyrics.lines.isEmpty()) return

    val lines = lyrics.lines
    // 时钟保持 State：只在绘制 / 图形层读，避免每帧重组整条歌词轨。
    val clock = rememberLyricClock(positionMs, playing)
    val currentIndex by remember(lines) {
        derivedStateOf { findLineIndex(lines, clock.value) }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val density = LocalDensity.current
        val fontFamily = visuals.lyricFontStyle.toFontFamily()

        // 基准字号：横屏屏幕高度只有竖屏的一半，字要相应收小，否则三行就顶满。
        val baseSp = (if (landscape) 19f else 22f) * visuals.fontScale
        // 行槽高：要能容下「主歌词 + 两行副字幕（罗马音 / 翻译）」，否则当前行会顶到下一行。
        // 竖屏 2.78 倍、横屏 2.85 倍，正好是 1.42 倍行高 + 两行 0.58 倍副字幕 + 一点呼吸。
        val slotDp = (baseSp * (if (landscape) 2.85f else 2.78f)).dp
        val focusY = maxHeight * 0.55f
        val startX = if (landscape) maxWidth * 0.032f else 24.dp
        val columnW = if (landscape) maxWidth * 0.52f else maxWidth * 0.82f

        val slotPx = with(density) { slotDp.toPx() }
        val startPx = with(density) { startX.toPx() }
        val focusPx = with(density) { focusY.toPx() }
        val lineHPx = with(density) { (baseSp * 1.42f).sp.toPx() }
        val columnPx = with(density) { columnW.toPx() }.toInt()

        // 焦点位置：浮点数，切行时 spring 滚动；大幅跳转（seek / 换歌）直接吸附。
        val focus = remember { Animatable(0f) }
        LaunchedEffect(lines) { focus.snapTo(0f) }
        LaunchedEffect(currentIndex) {
            if (currentIndex < 0) return@LaunchedEffect
            val target = currentIndex.toFloat()
            if (abs(focus.value - target) > 5f) {
                focus.snapTo(target)
            } else {
                focus.animateTo(target, spring(dampingRatio = 0.9f, stiffness = 340f))
            }
        }

        // 只渲染焦点附近 ±3 行；范围按整数变化才重组（动画中间不抖）。
        val radius = if (landscape) 2 else 3
        val window by remember(radius) {
            derivedStateOf {
                val center = focus.value.roundToInt()
                (center - radius)..(center + radius)
            }
        }

        MonetTrackHeader(
            title = title,
            artist = artist,
            fontFamily = fontFamily,
            colors = colors,
            landscape = landscape,
            modifier = Modifier.padding(
                start = startX,
                top = if (landscape) 30.dp else 88.dp,
            ),
        )

        // 焦点滚动越过半个行距时窗口才移动一格；不加 key 会让 for 循环按下标复用节点，
        // 窗口一移所有可见行都被换掉 line 参数并重新测量（换行滚动时成片重组）。
        for (index in window) {
            if (index !in lines.indices) continue
            val line = lines[index]
            androidx.compose.runtime.key(index) {
            MonetLyricLine(
                line = line,
                index = index,
                active = index == currentIndex,
                focusValue = { focus.value },
                clock = clock,
                visuals = visuals,
                fontFamily = fontFamily,
                baseSp = baseSp,
                columnPx = columnPx,
                landscape = landscape,
                colors = colors,
                onSeek = { onSeek(line.startMs) },
                modifier = Modifier
                    .width(columnW)
                    .offset {
                        val d = index - focus.value
                        IntOffset(
                            x = startPx.roundToInt(),
                            y = (focusPx + d * slotPx - lineHPx / 2f).roundToInt(),
                        )
                    },
            )
            }
        }
    }
}

/**
 * 左上曲目块：歌手 / 竖线 / 歌名 / 可视化器名。
 *
 * 竖线从歌名上沿一直拉到 MONET 下沿——这是莫奈海报式的「唱片封套书脊」，
 * 也是参考画面里最能一眼认出来的排版符号。
 */
@Composable
private fun MonetTrackHeader(
    title: String,
    artist: String,
    fontFamily: FontFamily,
    colors: FoliaColors,
    landscape: Boolean,
    modifier: Modifier = Modifier,
) {
    if (title.isBlank() && artist.isBlank()) return
    val spine = colors.primary.copy(alpha = 0.42f)
    Column(modifier) {
        if (artist.isNotBlank()) {
            Text(
                text = artist,
                fontFamily = fontFamily,
                fontSize = (if (landscape) 10.5f else 12f).sp,
                letterSpacing = 0.06.em,
                color = colors.primary.copy(alpha = 0.78f),
                maxLines = 1,
            )
            Spacer(Modifier.height(if (landscape) 7.dp else 12.dp))
        }
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            // 书脊：与右侧两行文字等高，靠 IntrinsicSize.Min 撑开。
            Box(
                Modifier
                    .width(1.5.dp)
                    .fillMaxHeight()
                    .background(spine),
            )
            Spacer(Modifier.width(if (landscape) 9.dp else 12.dp))
            Column {
                Text(
                    text = title,
                    fontFamily = fontFamily,
                    fontSize = (if (landscape) 19f else 22f).sp,
                    letterSpacing = 0.02.em,
                    color = colors.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "MONET",
                    fontFamily = fontFamily,
                    fontSize = (if (landscape) 8f else 9f).sp,
                    letterSpacing = 0.32.em,
                    color = colors.primary.copy(alpha = 0.45f),
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 一行歌词。
 *
 * 文字与图形变换分层：
 *  - `offset` 只做 placement（读焦点位置），
 *  - `graphicsLayer` 只更新图层（读焦点位置 / 字号拟合比例），
 * 所以滚动与缩放**都不会重组**这一行的文本。
 *
 * 当前行若开了逐字弹跳且能单行排下，就走 [BounceRow]（逐字一个 Text，各自带脉冲）；
 * 否则整行一个 Text（折行的长句退化为整体点亮，不做弹跳，避免排版错乱）。
 */
@Composable
private fun MonetLyricLine(
    line: ParsedLyricLine,
    index: Int,
    active: Boolean,
    focusValue: () -> Float,
    clock: State<Long>,
    visuals: MonetVisuals,
    fontFamily: FontFamily,
    baseSp: Float,
    columnPx: Int,
    landscape: Boolean,
    colors: FoliaColors,
    onSeek: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer(cacheSize = 12)
    val style = remember(baseSp, fontFamily) {
        TextStyle(
            fontFamily = fontFamily,
            fontSize = baseSp.sp,
            lineHeight = (baseSp * 1.42f).sp,
            fontWeight = FontWeight.Normal,
        )
    }

    val tokens = remember(line) { LyricTokens.of(line) }
    // 当前行要保证「一行放下」：按可用宽度量自然单行宽，放不下就整体缩一点。
    val fitRatio = remember(tokens.text, columnPx, baseSp, fontFamily) {
        oneLineRatio(measurer, tokens.text, style, columnPx)
    }
    val animatedFit by animateFloatAsState(
        targetValue = if (active) fitRatio else 1f,
        animationSpec = tween(durationMillis = 240),
        label = "monetLineFit",
    )

    val bounce = active && visuals.wordBounceEnabled && fitRatio >= 1f

    Column(
        modifier = modifier
            .clickable(onClick = onSeek)
            .graphicsLayer {
                val d = abs(index - focusValue())
                // 缩放：焦点 1.0，离开 1.15 行后收到 0.70，中间线性。
                val tone = 1f - 0.30f * (d / 1.15f).coerceIn(0f, 1f)
                val s = tone * animatedFit
                scaleX = s
                scaleY = s
                // 透明度：竖屏 1/(1+1.5·d^1.35)，1 行→0.40、2 行→0.22、3 行→0.14；
                // 横屏高度紧，衰减更陡（1 行→0.29、2 行→0.11），第三行基本淡出画面。
                val k = if (landscape) 2.4f else 1.5f
                val e = if (landscape) 1.5f else 1.35f
                alpha = (1f / (1f + k * d.pow(e))).coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(0f, 0.5f)
            },
    ) {
        if (bounce) {
            BounceText(
                tokens = tokens,
                clock = clock,
                style = style,
                color = colors.primary,
            )
        } else {
            Text(
                text = tokens.text,
                style = style,
                color = colors.primary,
                maxLines = 2,
            )
        }

        if (active && visuals.showDescription) {
            line.romanization?.takeIf { it.isNotBlank() }?.let { roman ->
                if (visuals.showRomanization) {
                    Text(
                        text = roman,
                        fontFamily = fontFamily,
                        fontSize = (baseSp * 0.42f).sp,
                        lineHeight = (baseSp * 0.56f).sp,
                        color = colors.primary.copy(alpha = 0.50f),
                        maxLines = 1,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            line.translation?.takeIf { it.isNotBlank() }?.let { trans ->
                if (visuals.showTranslation) {
                    Text(
                        text = trans,
                        fontFamily = fontFamily,
                        fontSize = (baseSp * 0.42f).sp,
                        lineHeight = (baseSp * 0.56f).sp,
                        color = colors.accent.copy(alpha = 0.62f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 逐字弹跳行：在同一个 [Canvas] 里按整行排版结果逐 token 绘制。
 *
 * 为什么不用「一个 token 一个 Text」拼起来：`Row` / 自定义 Layout 里每个子项都是独立测量，
 * 中文字间距、标点挤压、西文 kerning 全都丢失，屏幕上就是越排越松。
 * 这里先用 [TextMeasurer] 量出**整行**的 [TextLayoutResult]，每个 token 的落点取
 * `getBoundingBox(charStart)`，再单独画这个 token 的字形——落点与整行排版完全一致，
 * 只有字形的透明度 / 缩放 / 上浮是逐字独立的。
 */
@Composable
private fun BounceText(
    tokens: LyricTokens,
    clock: State<Long>,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val full = remember(tokens.text, style) {
        measurer.measure(
            text = AnnotatedString(tokens.text),
            style = style,
            maxLines = 1,
            softWrap = false,
        )
    }
    val glyphs = remember(tokens, style) {
        tokens.tokens.map { measurer.measure(AnnotatedString(it.text), style, maxLines = 1, softWrap = false) }
    }
    val density = LocalDensity.current
    val height = with(density) { full.size.height.toDp() }

    Canvas(modifier.fillMaxWidth().height(height)) {
        val baseline = full.firstBaseline
        tokens.tokens.forEachIndexed { i, token ->
            val box = full.getBoundingBox(token.charStart)
            // 只在这里读时钟：每帧只重绘，不重组文本。
            val since = (clock.value - token.startMs).toFloat()
            // 点亮：150ms 内从 0.46 渐亮到 1。整行是同一个颜色，只有明暗，不是「半黑半白」。
            val lit = (since / 150f).coerceIn(0f, 1f)
            val alpha = 0.40f + 0.60f * lit
            // 脉冲：420ms 一条 sin 弧，前 210ms 抬到最高，后 210ms 落回基线。
            val u = since / 420f
            val pulse = if (u in 0f..1f) sin(PI * u).toFloat() else 0f
            val scale = 1f + 0.10f * pulse
            val lift = -9.dp.toPx() * pulse
            if (alpha <= 0.01f && pulse <= 0f) return@forEachIndexed
            // 已唱的字带一圈同色微光：浅色字直接叠在浅色画面上时，
            // 单靠 alpha 差别不够，「点亮」要靠这一点光晕才读得出来。
            val glow = if (lit > 0f) {
                Shadow(
                    color = color.copy(alpha = 0.55f * lit),
                    blurRadius = 9.dp.toPx() * (0.55f + 0.45f * pulse),
                )
            } else {
                null
            }
            withTransform({
                translate(0f, lift)
                // 以字底中心为轴放大，字是「从 baseline 上长出来」的，不会左右挤到邻居。
                scale(scale, scale, pivot = Offset(box.center.x, baseline))
            }) {
                drawText(
                    textLayoutResult = glyphs[i],
                    color = color,
                    topLeft = Offset(box.left, 0f),
                    alpha = alpha,
                    shadow = glow,
                )
            }
        }
    }
}

/**
 * 当前行要一行放下所需的缩放比例（≤ 1）。放得下返回 1。
 *
 * 只缩不放：短句保持统一字号，长句才牺牲一点字号换「不折行」——
 * 折行会让焦点行变成两行高，滚动时视觉重心乱跳。
 */
private fun oneLineRatio(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    maxWidthPx: Int,
): Float {
    if (text.isEmpty() || maxWidthPx <= 0) return 1f
    // 不能带 maxWidth 约束测——宽度会被约束裁到上限，任何长句都会「恰好放得下」。
    val single = measurer.measure(text = text, style = style, maxLines = 1, softWrap = false)
    val width = single.size.width
    if (width <= maxWidthPx) return 1f
    return (maxWidthPx.toFloat() / width).coerceIn(0.62f, 1f)
}
