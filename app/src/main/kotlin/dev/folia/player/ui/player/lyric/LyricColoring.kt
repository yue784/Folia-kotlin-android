package dev.folia.player.ui.player.lyric

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.theme.FoliaColors

/**
 * 歌词渲染层共用的主题着色工具。
 *
 * 主题的 `primaryColor` 是界面正文色，暗色主题里通常接近白色；歌词如果直接拿它当基色，
 * 切主题时观感永远是「白字 + 一条会变色的扫光」。这里把歌词基色向 `accentColor` 混一档，
 * 让整句字色也带主题色相；同时提供统一的 [WordColoring] 匹配入口，所有歌词样式都能
 * 共享「一行多色 + 重点词强调色」的词色表。
 */
internal fun blendLyricColor(from: Color, to: Color, amount: Float): Color {
    val t = amount.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * t,
        green = from.green + (to.green - from.green) * t,
        blue = from.blue + (to.blue - from.blue) * t,
        alpha = from.alpha + (to.alpha - from.alpha) * t,
    )
}

/** 歌词配色权重：主流歌词基色向强调色偏 62%，保证整句歌词也明确跟随主题色相。 */
private const val LYRIC_TINT_AMOUNT = 0.62f

/**
 * 歌词专用色调：基字色向强调色偏一大档，保证「换主题 = 整句歌词换色」，
 * 而不是暗色主题里永远近白、只有扫光（accent）在变。所有由 primary 派生的
 * 淡色层级（textSecondary/textTertiary/line/fill/track 等）同步重算，避免遗漏
 * 使用这些 token 的歌词辅助文字又退回旧的白/灰。
 */
internal fun FoliaColors.forLyrics(): FoliaColors {
    val base = blendLyricColor(primary, accent, LYRIC_TINT_AMOUNT)
    return copy(
        primary = base,
        onSurface = base,
        textSecondary = base.copy(alpha = 0.62f),
        textTertiary = base.copy(alpha = 0.42f),
        line = base.copy(alpha = 0.08f),
        line2 = base.copy(alpha = 0.16f),
        fill = base.copy(alpha = 0.07f),
        fill2 = base.copy(alpha = 0.12f),
        track = base.copy(alpha = 0.17f),
    )
}

/** 命中词色表时返回主题词色，否则 null（调用方回落到样式自己的基色/强调色）。 */
internal fun resolveLyricWordColor(
    text: String,
    wordColors: List<WordColor>,
    enabled: Boolean,
): Color? {
    if (!enabled || wordColors.isEmpty()) return null
    val resolved = WordColoring.resolve(text, wordColors, fallback = 0L, enabled = true)
    return if (resolved == 0L) null else Color(resolved)
}

/** 字符偏移命中的词色；用于逐字素绘制的样式（Claddagh 等）。 */
internal fun resolveLyricRangeColor(
    ranges: List<WordColoring.ColorRange>,
    offset: Int,
): Color? {
    if (ranges.isEmpty() || offset < 0) return null
    for (range in ranges) {
        if (offset < range.startOffset) return null
        if (offset < range.endOffset) return Color(range.color)
    }
    return null
}

/** 把一行文字按词色表拆成带颜色 span 的 AnnotatedString（用于 Text / drawText 样式）。 */
internal fun wordColoredLine(
    text: String,
    baseColor: Color,
    wordColors: List<WordColor>,
    enabled: Boolean,
    alpha: Float = 1f,
): AnnotatedString {
    val ranges = if (enabled && wordColors.isNotEmpty()) {
        WordColoring.buildRanges(text, wordColors, enabled = true)
    } else {
        emptyList()
    }
    if (ranges.isEmpty()) {
        return AnnotatedString(
            text = text,
            spanStyles = listOf(
                AnnotatedString.Range(
                    SpanStyle(color = baseColor.copy(alpha = baseColor.alpha * alpha)),
                    0,
                    text.length,
                ),
            ),
        )
    }
    return buildAnnotatedString {
        var cursor = 0
        for (range in ranges) {
            if (range.startOffset > cursor) {
                withStyle(SpanStyle(color = baseColor.copy(alpha = baseColor.alpha * alpha))) {
                    append(text.substring(cursor, range.startOffset.coerceAtMost(text.length)))
                }
            }
            val start = range.startOffset.coerceIn(0, text.length)
            val end = range.endOffset.coerceIn(start, text.length)
            if (end > start) {
                withStyle(SpanStyle(color = Color(range.color).copy(alpha = alpha))) {
                    append(text.substring(start, end))
                }
            }
            cursor = maxOf(cursor, end)
        }
        if (cursor < text.length) {
            withStyle(SpanStyle(color = baseColor.copy(alpha = baseColor.alpha * alpha))) {
                append(text.substring(cursor))
            }
        }
    }
}
