package dev.folia.domain.model

import dev.folia.domain.color.HexColor
import dev.folia.domain.lyrics.MiniJson

/**
 * 主题 JSON 解析（允许代码围栏与前后闲话包裹），用于旧主题存储解码与主题乐园手动导入。
 *
 * 纯数据解析/清洗，不包含任何 AI 请求或提示词逻辑；AI 服务移除后仍保留它来兼容已保存的主题。
 */
object ThemeJsonParser {

    private fun isRecord(value: Any?): Boolean = value is Map<*, *>

    private fun findBalancedJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start == -1) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val ch = text[index]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) return text.substring(start, index + 1)
                }
            }
        }
        return null
    }

    private fun candidates(input: String): List<String> {
        val trimmed = input.trim()
        val out = LinkedHashSet<String>()
        if (trimmed.isNotEmpty()) out += trimmed
        Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
            .findAll(trimmed)
            .forEach { match ->
                match.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
            }
        findBalancedJsonObject(trimmed)?.takeIf { it.isNotEmpty() }?.let { out += it }
        return out.toList()
    }

    private fun hasDualShape(value: Any?): Boolean {
        if (value !is Map<*, *>) return false
        return isRecord(value["light"]) && isRecord(value["dark"])
    }

    private fun wordColorOf(raw: Any?, fallbackColor: String): WordColor? {
        if (raw !is Map<*, *>) return null
        val word = (raw["word"] as? String)?.trim().orEmpty()
        if (word.isEmpty()) return null
        // 颜色非法/缺失时按 themeSanitizer 的规则退回 accent 色，保留词条。
        val hex = ThemeSanitizer.normalizeHexCandidate(raw["color"] as? String)
            ?: ThemeSanitizer.normalizeHexCandidate(fallbackColor)
            ?: return null
        val rgb = HexColor.parse(hex) ?: return null
        return WordColor(word, 0xFF000000L or rgb.toLong())
    }

    private fun themeOf(raw: Any?, fallback: ThemeSpec): ThemeSpec {
        if (raw !is Map<*, *>) return fallback
        val accentCandidate = ThemeSanitizer.normalizeHexCandidate(raw["accentColor"] as? String)
            ?: ThemeSanitizer.normalizeHexCandidate(fallback.accentColor)
            ?: fallback.accentColor
        val wordColors = if (raw.containsKey("wordColors")) {
            (raw["wordColors"] as? List<*>).orEmpty().mapNotNull { wordColorOf(it, accentCandidate) }
        } else {
            fallback.wordColors
        }
        val icons = if (raw.containsKey("lyricsIcons")) {
            (raw["lyricsIcons"] as? List<*>).orEmpty().mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
        } else {
            fallback.lyricsIcons
        }
        val fontWeight = (raw["fontWeight"] as? Number)?.toInt()?.takeIf { it in 100..900 }
        val spec = ThemeSpec(
            name = (raw["name"] as? String)?.trim().orEmpty(),
            description = (raw["description"] as? String)?.trim() ?: fallback.description,
            backgroundColor = (raw["backgroundColor"] as? String).orEmpty(),
            primaryColor = (raw["primaryColor"] as? String).orEmpty(),
            accentColor = (raw["accentColor"] as? String).orEmpty(),
            secondaryColor = (raw["secondaryColor"] as? String).orEmpty(),
            fontStyle = FontStyle.entries.firstOrNull { it.name.equals((raw["fontStyle"] as? String), ignoreCase = true) }
                ?: FontStyle.SANS,
            fontFamily = (raw["fontFamily"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            fontWeight = fontWeight,
            animationIntensity = AnimationIntensity.entries.firstOrNull {
                it.name.equals((raw["animationIntensity"] as? String), ignoreCase = true)
            } ?: AnimationIntensity.NORMAL,
            wordColors = wordColors,
            lyricsIcons = icons,
            provider = (raw["provider"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: fallback.provider,
        )
        return ThemeSanitizer.sanitizeTheme(spec, fallback)
    }

    /** 解析为清洗后的 [DualTheme]；没有合法双主题对象时返回 null。 */
    fun parseDualTheme(
        input: String,
        fallback: DualTheme = ThemeSanitizer.FALLBACK_DUAL_THEME,
    ): DualTheme? {
        for (candidate in candidates(input)) {
            val parsed = runCatching { MiniJson.parse(candidate) }.getOrNull() ?: continue
            if (!hasDualShape(parsed)) continue
            val map = parsed as Map<*, *>
            val lightTheme = themeOf(map["light"], fallback.light)
            val darkTheme = themeOf(map["dark"], fallback.dark)
            val lightProvided = (map["light"] as? Map<*, *>)?.containsKey("wordColors") == true &&
                lightTheme.wordColors.isNotEmpty()
            val darkProvided = (map["dark"] as? Map<*, *>)?.containsKey("wordColors") == true &&
                darkTheme.wordColors.isNotEmpty()
            // 两侧都显式提供非空词色时各自保留；一侧提供时亮暗共享这一份。
            val sharedWordColors = when {
                lightProvided && !darkProvided -> lightTheme.wordColors
                darkProvided && !lightProvided -> darkTheme.wordColors
                else -> null
            }
            val dual = if (sharedWordColors != null) {
                DualTheme(
                    light = lightTheme.copy(wordColors = sharedWordColors),
                    dark = darkTheme.copy(wordColors = sharedWordColors),
                )
            } else {
                DualTheme(light = lightTheme, dark = darkTheme)
            }
            return ThemeSanitizer.sanitizeDualTheme(dual, fallback)
        }
        return null
    }
}
