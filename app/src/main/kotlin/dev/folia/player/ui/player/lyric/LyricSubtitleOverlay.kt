package dev.folia.player.ui.player.lyric

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.SubtitleLayout
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors

/**
 * 共享底部字幕（上游 `VisualizerSubtitleOverlay.tsx`）。
 *
 * 行档位由设置里的 [layout] 决定（[SubtitleLayout]）：
 *  - 默认 `translation`：只画当前行的翻译，与既有行为一致；
 *  - 其余档位可叠 `current`（原词）/ `romanization`（罗马音）/ `next`（下一句）。
 *
 * 第一行用主字号；后续行按上游 `SECONDARY_TRACK_*` 降一档（×0.88 字号、×0.82 不透明度、
 * 上留 0.25em）。当某行没有可显示内容时，若布局允许（未带 `|only`），回退预览下一句。
 *
 * 莫奈样式自带行内副字幕，不经过这里。
 */
@Composable
internal fun LyricSubtitleOverlay(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    visuals: MonetVisuals,
    colors: FoliaColors,
    fontFamily: FontFamily,
    widthPx: Int,
    layout: String = SubtitleLayout.DEFAULT,
    modifier: Modifier = Modifier,
) {
    val lines = lyrics?.lines.orEmpty()
    if (lines.isEmpty()) return
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }
    val line = lines.getOrNull(index) ?: return
    val parsed = remember(layout) { SubtitleLayout.parse(layout) }

    // 一行字幕：text + 是否「下一句」预览行（预览行用更小的字号、带轻模糊）。
    data class SubtitleRow(val key: String, val text: String, val isUpcoming: Boolean)

    val rows = remember(line, index, lines, parsed, visuals.showTranslation, visuals.showRomanization) {
        val out = ArrayList<SubtitleRow>()
        var nextOffset = 1
        parsed.rows.forEachIndexed { rowIndex, source ->
            when (source) {
                SubtitleLayout.Row.NEXT -> {
                    // 'next' 按顺序取后续行；一行对不上就跳过、continue 取下一行。
                    var candidate: ParsedLyricLine? = null
                    while (index + nextOffset < lines.size) {
                        val l = lines[index + nextOffset]
                        nextOffset += 1
                        if (l.text.any { it.isLetterOrDigit() }) {
                            candidate = l
                            break
                        }
                    }
                    if (candidate != null) {
                        out += SubtitleRow("next-$rowIndex", candidate.text.trim(), isUpcoming = true)
                    }
                }

                SubtitleLayout.Row.CURRENT ->
                    line.text.trim().takeIf { it.isNotEmpty() }?.let {
                        out += SubtitleRow("current", it, isUpcoming = false)
                    }

                SubtitleLayout.Row.TRANSLATION -> {
                    if (visuals.showTranslation) {
                        line.translation?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
                            // 翻译与原词完全相同（已是拉丁歌词）时不重复显示。
                            if (out.none { !it.isUpcoming && it.text == text }) {
                                out += SubtitleRow("translation", text, isUpcoming = false)
                            }
                        }
                    }
                }

                SubtitleLayout.Row.ROMANIZATION -> {
                    if (visuals.showRomanization) {
                        line.romanization?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
                            if (out.none { !it.isUpcoming && it.text == text }) {
                                out += SubtitleRow("romanization", text, isUpcoming = false)
                            }
                        }
                    }
                }
            }
        }
        // 全是 'next' 而没有本行内容时，不显示（上游：这时候不该让下一句顶替本行）。
        if (out.isNotEmpty() && out.all { it.isUpcoming }) out.clear()

        // 本行没有任何可显示行、且布局允许时，预览下一句（上游 subtitleOverlayPreviewsUpcoming）。
        if (out.isEmpty() && parsed.previewsUpcoming && line.text.isNotBlank()) {
            var offset = 1
            var count = 0
            while (index + offset < lines.size && count < 2) {
                val l = lines[index + offset]
                offset += 1
                if (l.text.any { it.isLetterOrDigit() }) {
                    out += SubtitleRow("upcoming-$count", l.text.trim(), isUpcoming = true)
                    count += 1
                }
            }
        }
        out
    }

    if (rows.isEmpty()) return

    val density = LocalDensity.current
    val widthDp = widthPx / density.density
    // clamp(1.125rem, 2.6vw, 1.25rem) × 全局字号；CSS px 与 dp 同量级。
    val minSp = 1.125f * 16f * visuals.fontScale
    val vwSp = 2.6f * widthDp / 100f * visuals.fontScale
    val maxSp = 1.25f * 16f * visuals.fontScale
    val fontSizeSp = maxOf(minSp, minOf(vwSp, maxSp))

    // 上游 SECONDARY_TRACK_* 常量。
    val secondarySizeFactor = 0.88f
    val secondaryOpacity = 0.82f
    val secondaryGapEm = 0.25f

    AnimatedContent(
        targetState = line.startMs,
        transitionSpec = SubtitleLineTransition,
        label = "subtitleLine",
        modifier = modifier,
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                colors.background.copy(alpha = 0.78f),
                                colors.background.copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                            center = Offset.Unspecified,
                        ),
                    )
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    rows.forEachIndexed { rowIndex, row ->
                        val secondary = rowIndex > 0
                        val rowSizeSp = if (row.isUpcoming) {
                            fontSizeSp * 0.9f
                        } else if (secondary) {
                            fontSizeSp * secondarySizeFactor
                        } else {
                            fontSizeSp
                        }
                        val rowAlpha = when {
                            row.isUpcoming -> 0.45f
                            secondary -> 0.60f * secondaryOpacity
                            else -> 0.60f
                        }
                        Text(
                            text = row.text,
                            color = colors.secondary.copy(alpha = rowAlpha),
                            fontFamily = fontFamily,
                            fontSize = rowSizeSp.sp,
                            lineHeight = (rowSizeSp * 1.35f).sp,
                            fontWeight = if (rowIndex == 0) FontWeight.Medium else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            maxLines = if (row.isUpcoming) 1 else Int.MAX_VALUE,
                            softWrap = !row.isUpcoming,
                            style = androidx.compose.ui.text.TextStyle(
                                shadow = Shadow(
                                    color = colors.background.copy(alpha = 0.24f),
                                    blurRadius = with(density) { 2.dp.toPx() },
                                ),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (secondary) (rowSizeSp * secondaryGapEm).dp else 0.dp),
                        )
                    }
                }
            }
        }
    }
}

private val SubtitleLineTransition: AnimatedContentTransitionScope<Long>.() -> ContentTransform = {
    (fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 3 }) togetherWith
        (fadeOut(tween(240)) + slideOutVertically(tween(240)) { it / 3 })
}
