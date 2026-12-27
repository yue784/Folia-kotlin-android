package dev.folia.data.online

/**
 * QQ 歌单 / 专辑 / 歌手简介的纯文本归一（上游 `sources/qq/core/qqDescription.ts` 的 Kotlin 移植）。
 *
 * QQ 的简介字段常带旧版 HTML 标记：`<br>` 换行、`&nbsp;` / `&amp;` 等实体、`\u00a0` 不换行空格、
 * 连续空行。直接塞进界面会看到字面的 `<br>`。这里只做「转纯文本 + 压空行」，不做富文本解析：
 *  - `<br>` / `<br/>` / `\r\n` 统一成 `\n`；
 *  - 一次性解开常见命名实体与数字 / 十六进制实体（只解一轮，`&amp;lt;` 还原成 `&lt;` 而不再展开成 `<`）；
 *  - `\u00a0` 换成普通空格，多个空行压成一个空行，最后 trim。
 */
internal object QqDescription {

    private val BREAK_TAG_REGEX = Regex("<br\\s*/?>|\\r\\n", RegexOption.IGNORE_CASE)
    private val ENTITY_REGEX = Regex("&(#[0-9]+|#[xX][0-9a-fA-F]+|nbsp|quot|apos|lt|gt|amp);")
    private val NAMED_ENTITIES = mapOf(
        "nbsp" to " ",
        "quot" to "\"",
        "apos" to "'",
        "lt" to "<",
        "gt" to ">",
        "amp" to "&",
    )
    private val NBSP = "\u00a0"
    private val MULTI_BLANK_LINES_REGEX = Regex("\\n(?:[^\\S\\n]*\\n)+")

    fun normalize(description: String?): String {
        if (description == null) return ""
        val lines = BREAK_TAG_REGEX.replace(description, "\n")
        val decoded = ENTITY_REGEX.replace(lines) { match ->
            val key = match.groupValues[1]
            if (!key.startsWith("#")) {
                NAMED_ENTITIES[key] ?: match.value
            } else {
                val hex = key.getOrNull(1) == 'x' || key.getOrNull(1) == 'X'
                val codePoint = key.substring(if (hex) 2 else 1).toIntOrNull(if (hex) 16 else 10)
                when {
                    codePoint == null -> match.value
                    codePoint == 0 || codePoint > 0x10FFFF -> match.value
                    codePoint in 0xD800..0xDFFF -> match.value
                    else -> String(Character.toChars(codePoint))
                }
            }
        }
        return MULTI_BLANK_LINES_REGEX.replace(decoded.replace(NBSP, " "), "\n\n").trim()
    }
}

/** 句柄别名：与上游 `normalizeQqDescription` 同名。 */
internal fun normalizeQqDescription(description: String?): String = QqDescription.normalize(description)
