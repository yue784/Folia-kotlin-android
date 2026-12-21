package dev.folia.player.ui.player.lyric

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.WordColor

/**
 * 命中词色表时返回主题词色，否则 null（调用方回落到样式自己的基色/强调色）。
 *
 * 歌词基色直接用主题原色（primary），关键词用主题 `wordColors` 覆盖；这里与下面的
 * [wordColoredLine] 统一提供 [WordColoring] 匹配入口，所有歌词样式共享同一份词色表。
 */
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
