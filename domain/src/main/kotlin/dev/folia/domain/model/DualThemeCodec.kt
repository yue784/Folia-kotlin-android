package dev.folia.domain.model

import dev.folia.domain.ai.ThemeAiJsonParser
import dev.folia.domain.color.HexColor

/**
 * [DualTheme] ↔ JSON 文本（持久化、主题乐园导出/导入、提示词预览共用一份格式）。
 * 格式与上游 `Theme` / `DualTheme` 一致：颜色是 `#rrggbb`，wordColors 为 `{word,color}` 数组。
 */
object DualThemeCodec {

    fun encode(spec: ThemeSpec): String = buildString {
        append('{')
        append("\"name\":").append(quote(spec.name)).append(',')
        append("\"description\":").append(quote(spec.description)).append(',')
        append("\"backgroundColor\":").append(quote(spec.backgroundColor)).append(',')
        append("\"primaryColor\":").append(quote(spec.primaryColor)).append(',')
        append("\"accentColor\":").append(quote(spec.accentColor)).append(',')
        append("\"secondaryColor\":").append(quote(spec.secondaryColor)).append(',')
        append("\"fontStyle\":").append(quote(spec.fontStyle.name.lowercase())).append(',')
        append("\"fontFamily\":").append(if (spec.fontFamily != null) quote(spec.fontFamily) else "null").append(',')
        append("\"fontWeight\":").append(spec.fontWeight?.toString() ?: "null").append(',')
        append("\"animationIntensity\":").append(quote(spec.animationIntensity.name.lowercase())).append(',')
        append("\"wordColors\":[")
        spec.wordColors.forEachIndexed { index, entry ->
            if (index > 0) append(',')
            append('{')
            append("\"word\":").append(quote(entry.word)).append(',')
            append("\"color\":").append(quote(HexColor.format((entry.color and 0xFFFFFF).toInt())))
            append('}')
        }
        append("],")
        append("\"emphasisWords\":[")
        spec.emphasisWords.forEachIndexed { index, word ->
            if (index > 0) append(',')
            append(quote(word))
        }
        append("],")
        append("\"lyricsIcons\":[")
        spec.lyricsIcons.forEachIndexed { index, icon ->
            if (index > 0) append(',')
            append(quote(icon))
        }
        append("],")
        append("\"provider\":").append(quote(spec.provider))
        append('}')
    }

    fun encode(dualTheme: DualTheme): String =
        "{\"light\":${encode(dualTheme.light)},\"dark\":${encode(dualTheme.dark)}}"

    fun decode(raw: String): DualTheme? {
        if (raw.isBlank()) return null
        return ThemeAiJsonParser.parseDualTheme(raw)
    }

    private fun quote(value: String): String = buildString {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }
}
