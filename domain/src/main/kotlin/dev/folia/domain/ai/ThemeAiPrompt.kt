package dev.folia.domain.ai

import dev.folia.domain.lyrics.MiniJson
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.FontStyle
import dev.folia.domain.model.ThemeLimits
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeSpec
import dev.folia.domain.model.WordColor
import dev.folia.domain.color.HexColor

/** 主题生成的协议常量与 JSON Schema（对齐上游 `electron/main.cjs` / `shared/ai`）。 */
object ThemeAiProtocol {
    const val SCHEMA_NAME = "dual_theme"
    const val MAX_OUTPUT_TOKENS = 8192
    const val TEST_MAX_OUTPUT_TOKENS = 512

    /** OpenAI 兼容 / Anthropic 的结构化输出 schema（小写类型）。 */
    val JSON_SCHEMA: String = """
    {
      "type": "object",
      "additionalProperties": false,
      "properties": {
        "light": {
          "type": "object",
          "additionalProperties": false,
          "description": "Theme optimized for light/daylight mode",
          "properties": {
            "name": {"type": "string", "description": "A creative name for this light theme in Chinese, strictly limited to 10 characters or less"},
            "description": {"type": "string", "description": "A creative 1-sentence description of the mood or visual concept in Chinese, strictly limited to 15 to 30 Chinese characters"},
            "backgroundColor": {"type": "string", "description": "Hex code for light background"},
            "primaryColor": {"type": "string", "description": "Hex code for main text (dark)"},
            "accentColor": {"type": "string", "description": "Hex code for highlighted text/effects"},
            "secondaryColor": {"type": "string", "description": "Hex code for secondary elements"},
            "wordColors": {
              "type": "array",
              "description": "20-40 exact emotional words/phrases from the source text with individual colors; cover several words on the same lyric line so one line can show multiple colors; Latin-script words must not contain punctuation or spaces",
              "items": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                  "word": {"type": "string"},
                  "color": {"type": "string"}
                },
                "required": ["word", "color"]
              }
            },
            "emphasisWords": {
              "type": "array",
              "description": "3-10 key/emphasis words from the source text that should be painted with this theme's accentColor; words must also appear in the source text",
              "items": {"type": "string"}
            },
            "lyricsIcons": {
              "type": "array",
              "description": "List of Lucide icon names related to the source text",
              "items": {"type": "string"}
            }
          },
          "required": ["name", "description", "backgroundColor", "primaryColor", "accentColor", "secondaryColor", "wordColors", "emphasisWords", "lyricsIcons"]
        },
        "dark": {
          "type": "object",
          "additionalProperties": false,
          "description": "Theme optimized for dark/midnight mode",
          "properties": {
            "name": {"type": "string", "description": "A creative name for this dark theme in Chinese, strictly limited to 10 characters or less"},
            "description": {"type": "string", "description": "A creative 1-sentence description of the mood or visual concept in Chinese, strictly limited to 15 to 30 Chinese characters"},
            "backgroundColor": {"type": "string", "description": "Hex code for dark background"},
            "primaryColor": {"type": "string", "description": "Hex code for main text (light)"},
            "accentColor": {"type": "string", "description": "Hex code for highlighted text/effects"},
            "secondaryColor": {"type": "string", "description": "Hex code for secondary elements"},
            "wordColors": {
              "type": "array",
              "description": "20-40 exact emotional words/phrases from the source text with individual colors; cover several words on the same lyric line so one line can show multiple colors; Latin-script words must not contain punctuation or spaces",
              "items": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                  "word": {"type": "string"},
                  "color": {"type": "string"}
                },
                "required": ["word", "color"]
              }
            },
            "emphasisWords": {
              "type": "array",
              "description": "3-10 key/emphasis words from the source text that should be painted with this theme's accentColor; words must also appear in the source text",
              "items": {"type": "string"}
            },
            "lyricsIcons": {
              "type": "array",
              "description": "List of Lucide icon names related to the source text",
              "items": {"type": "string"}
            }
          },
          "required": ["name", "description", "backgroundColor", "primaryColor", "accentColor", "secondaryColor", "wordColors", "emphasisWords", "lyricsIcons"]
        }
      },
      "required": ["light", "dark"]
    }
    """.trimIndent()

    /** Gemini 原生结构化输出 schema（大写方言）。 */
    val GEMINI_SCHEMA: String = """
    {
      "type": "OBJECT",
      "properties": {
        "light": {
          "type": "OBJECT",
          "description": "Theme optimized for light/daylight mode",
          "properties": {
            "name": {"type": "STRING", "description": "A creative name for this light theme in Chinese, strictly limited to 10 characters or less"},
            "description": {"type": "STRING", "description": "A creative 1-sentence description of the mood or visual concept in Chinese, strictly limited to 15 to 30 Chinese characters"},
            "backgroundColor": {"type": "STRING", "description": "Hex code for light background (whites, creams, pastels)"},
            "primaryColor": {"type": "STRING", "description": "Hex code for main text (dark color for contrast)"},
            "accentColor": {"type": "STRING", "description": "Hex code for highlighted text/effects"},
            "secondaryColor": {"type": "STRING", "description": "Hex code for secondary elements (must contrast with light bg)"},
            "wordColors": {
              "type": "ARRAY",
              "description": "20-40 exact emotional words/phrases from the source text with individual colors; cover several words on the same lyric line so one line can show multiple colors; Latin-script words must not contain punctuation or spaces",
              "items": {
                "type": "OBJECT",
                "properties": {
                  "word": {"type": "STRING"},
                  "color": {"type": "STRING"}
                },
                "required": ["word", "color"]
              }
            },
            "emphasisWords": {
              "type": "ARRAY",
              "description": "3-10 key/emphasis words from the source text that should be painted with this theme's accentColor",
              "items": {"type": "STRING"}
            },
            "lyricsIcons": {
              "type": "ARRAY",
              "description": "List of Lucide icon names related to the source text",
              "items": {"type": "STRING"}
            }
          },
          "required": ["name", "description", "backgroundColor", "primaryColor", "accentColor", "secondaryColor", "wordColors", "emphasisWords", "lyricsIcons"]
        },
        "dark": {
          "type": "OBJECT",
          "description": "Theme optimized for dark/midnight mode",
          "properties": {
            "name": {"type": "STRING", "description": "A creative name for this dark theme in Chinese, strictly limited to 10 characters or less"},
            "description": {"type": "STRING", "description": "A creative 1-sentence description of the mood or visual concept in Chinese, strictly limited to 15 to 30 Chinese characters"},
            "backgroundColor": {"type": "STRING", "description": "Hex code for dark background (deep colors)"},
            "primaryColor": {"type": "STRING", "description": "Hex code for main text (light color for contrast)"},
            "accentColor": {"type": "STRING", "description": "Hex code for highlighted text/effects"},
            "secondaryColor": {"type": "STRING", "description": "Hex code for secondary elements (must contrast with dark bg)"},
            "wordColors": {
              "type": "ARRAY",
              "description": "20-40 exact emotional words/phrases from the source text with individual colors; cover several words on the same lyric line so one line can show multiple colors; Latin-script words must not contain punctuation or spaces",
              "items": {
                "type": "OBJECT",
                "properties": {
                  "word": {"type": "STRING"},
                  "color": {"type": "STRING"}
                },
                "required": ["word", "color"]
              }
            },
            "emphasisWords": {
              "type": "ARRAY",
              "description": "3-10 key/emphasis words from the source text that should be painted with this theme's accentColor",
              "items": {"type": "STRING"}
            },
            "lyricsIcons": {
              "type": "ARRAY",
              "description": "List of Lucide icon names related to the source text",
              "items": {"type": "STRING"}
            }
          },
          "required": ["name", "description", "backgroundColor", "primaryColor", "accentColor", "secondaryColor", "wordColors", "emphasisWords", "lyricsIcons"]
        }
      },
      "required": ["light", "dark"]
    }
    """.trimIndent()
}

/** 主题生成提示词（与上游 `buildThemeSystemPrompt` / `aiThemePrompts.ts` 保持一致）。 */
object ThemeAiPrompt {

    /**
     * 生成请求的系统提示词。默认带 schema 文本：使用 `response_format: json_object` 的服务商
     * （Kimi / DeepSeek / GLM / MiMo / 自定义等）要求 messages 里出现 `json` 字样，缺了会直接
     * 400；同时 schema 文本本身也是让模型按约定结构输出的契约。手动复制提示词时不需要它
     * （[MANUAL_PROMPT_PREFIX] 自己拼 OUTPUT CONTRACT），显式传 `false`。
     */
    fun buildSystemPrompt(includeSchemaText: Boolean = true): String {
        val instruction = """
Analyze the mood of the provided song source text and generate TWO visual theme configurations for a music player - one for LIGHT mode and one for DARK mode.

DUAL THEME REQUIREMENTS:
1. Generate TWO complete themes: one optimized for LIGHT/DAYLIGHT mode, one for DARK/MIDNIGHT mode.
2. Both themes should capture the SAME emotional essence of the source text, but with appropriate color palettes for their respective modes.
3. The theme names must be in Chinese and strictly limited to 10 characters or less. They should reflect both the mood AND the mode (e.g., "忧郁破晓" for light, "忧郁子夜" for dark).
4. The theme description must be a brief, emotional sentence in Chinese (strictly limited to 15 to 30 Chinese characters) reflecting a stream-of-consciousness style with youth and literary characteristics, capturing a listener's immediate emotional reaction to this song. Do not write formal analytical text. Must be written from a first-person listener perspective.
   GUIDELINES FOR THE EXPRESSIVE STYLE:
   - Stream of Consciousness & Literary Vibe: Emphasize poetic, reflective, or introspective thoughts (e.g., emotional connection, existential thoughts, quiet solitude).
   - Youth & Nostalgia: Associate the mood with nostalgic memories of youth, dreams, seasons, or romantic longing.
   - Spatial & Situational Synesthesia: Translate the music's vibe into a vivid situation, atmosphere, weather, or imagery (e.g., summer breeze, starry sky, quiet room).
   Examples for reference: "戴上耳机的那一刻，喧嚣的世界瞬间消失了。", "然后，这份爱编织了太阳和所有星星", "你的世界，也包括我在内吗？", "微醺的夏夜吹拂过一阵海风。", "青春是一种眺望的姿态！", "仿佛回到了那个满是汽水味和单车后座的夏天。"。

SOURCE MODE:
1. If 'Pure instrumental' is yes, the source text below is the song title of a pure instrumental track, not lyrics.
2. If 'Pure instrumental' is no, the source text below is a lyrics snippet.
3. Base your mood inference only on the provided source text.

COLOR & THEME GENERATION WORKFLOW:
1. First, identify 20-40 emotional words/phrases from the source text that represent the core mood and atmosphere of the song. Spread them across the snippet so a single lyric line contains several colored words.
2. Assign a specific, representative color to each of these words under 'wordColors'. Different words on the same line should use different colors where the emotion shifts, so one line can show several colors.
3. Pick 3-10 emphasis words (the emotional core of the snippet, preferably one key word per line) and list them under 'emphasisWords'. These words will be painted with the theme's accentColor, so they stand out as the accent of each line.
4. Based on the emotional direction and colors of these identified words, construct the overall color palettes (backgroundColor, primaryColor, secondaryColor, accentColor) for the light and dark themes.
5. Coordinated Colors: The colors assigned in 'wordColors' must be designed in coordination and harmony with the overall color schemes of the themes.

LIGHT THEME RULES:
- Use LIGHT backgrounds. Avoid defaulting to pure white background for every light theme. Generate diverse and rich light-colored backgrounds (e.g., warm creams, soft pastel blues, pale sage greens, gentle peach, warm sands, pale lavenders) that directly match the song's mood.
- Ensure text/icons are dark enough for contrast, but avoid defaulting to pure black (#000000). Generate a very dark tone that coordinates with the background color's hue (e.g., deep navy, dark charcoal, dark plum).
- 'accentColor' must be visible against the light background.

DARK THEME RULES:
- Use DARK backgrounds. Avoid generic pure black backgrounds; use rich, diverse dark colors (e.g., deep midnight blue, dark forest green, charcoal gray, dark plum, deep chocolate, burgundy) matching the song's mood.
- Ensure text/icons are light enough for contrast, but avoid defaulting to pure white (#ffffff). Generate a very bright, soft tone that coordinates with the background color's hue (e.g., soft sky blue, pale mint green, light warm cream).
- 'accentColor' must contrast with the dark background and should be creatively derived from the song's specific mood (e.g., soft blues, mint greens, warm corals, lavender, pale gold) rather than defaulting to generic bright yellow.

SHARED RULES FOR BOTH THEMES:
1. 'secondaryColor': MUST have sufficient contrast against 'backgroundColor'.
2. 'wordColors' and 'lyricsIcons' should be the SAME for both themes (they represent the source text's meaning). 'emphasisWords' should also be the same word list for both themes; they are rendered using each theme's own accentColor.

IMPORTANT for 'wordColors' & 'emphasisWords':
1. Extract 20-40 emotional words/phrases for 'wordColors' (more is better as long as every entry matches the source text). For Latin-script text, each 'word' MUST be one complete word only, not a phrase.
2. CRITICAL: Do NOT include punctuation, apostrophes, curly quotes, hyphens, or spaces in Latin-script 'word' values. Use clean whole words like "train", "gone", "hidden", "cities"; do NOT return "train’s gone", "well-hidden", "set me free", or "shun the light".
3. Avoid function words such as articles, prepositions, pronouns, particles, and auxiliaries (for example: the, a, an, to, me, and, of, in, on).
4. For CJK lyrics, short meaningful semantic terms may contain multiple CJK characters, but do not select single particles unless they are emotionally meaningful.
5. The 'word' field MUST match text from the source snippet after removing surrounding punctuation. If the pure-instrumental title is very short, using the exact full title as a phrase is allowed.
6. 'emphasisWords' contains 3-10 exact words from the source text; prefer the most emotional key word of each line. A word in 'emphasisWords' does not need to be repeated in 'wordColors' (its color is replaced by the theme accentColor).

IMPORTANT for 'lyricsIcons':
1. Identify 3-5 visual concepts/objects mentioned in or strongly implied by the source text.
2. Return them as valid Lucide React icon names (PascalCase).""".trimIndent()

        if (!includeSchemaText) return instruction
        return "$instruction\n\nResponse MUST be a valid JSON object. Do not include markdown formatting like ```json. Just the raw JSON.\n\nJSON Schema:\n${ThemeAiProtocol.JSON_SCHEMA}"
    }

    /** 手动提示词前缀（复制到外部工具时用，要求完整输出结构）。 */
    val MANUAL_PROMPT_PREFIX: String = buildSystemPrompt(includeSchemaText = false) + """

OUTPUT CONTRACT:
Return one JSON object with required "light" and "dark" objects. Each theme object requires "name", "description", "backgroundColor", "primaryColor", "accentColor", "secondaryColor", "wordColors", "emphasisWords", and "lyricsIcons".

Expected JSON structure:
{
  "light": {
    "name": "string (max 10 chars, in Chinese)",
    "description": "string (15-30 chars, in Chinese)",
    "backgroundColor": "hex string",
    "primaryColor": "hex string",
    "accentColor": "hex string",
    "secondaryColor": "hex string",
    "wordColors": [
      {
        "word": "string",
        "color": "hex string"
      }
    ],
    "emphasisWords": ["string", "string"],
    "lyricsIcons": ["string", "string"]
  },
  "dark": {
    "name": "string (max 10 chars, in Chinese)",
    "description": "string (15-30 chars, in Chinese)",
    "backgroundColor": "hex string",
    "primaryColor": "hex string",
    "accentColor": "hex string",
    "secondaryColor": "hex string",
    "wordColors": [
      {
        "word": "string",
        "color": "hex string"
      }
    ],
    "emphasisWords": ["string", "string"],
    "lyricsIcons": ["string", "string"]
  }
}"""

    fun buildSourcePrompt(snippet: String, isPureMusic: Boolean, songTitle: String? = null): String = buildString {
        append("Pure instrumental: ").append(if (isPureMusic) "yes" else "no").append('\n')
        if (isPureMusic && !songTitle.isNullOrBlank()) append("Song title: ").append(songTitle).append('\n')
        append("Source snippet:\n").append(snippet)
    }

    /** 截断到 2000 字符，避免把整首歌的歌词都塞进请求。 */
    fun snippetOf(text: String, limit: Int = ThemeLimits.PROMPT_SNIPPET_LIMIT): String =
        text.trim().take(limit)

    /** 把当前歌词 / 标题拼成手动提示词（「复制提示词」用）。 */
    fun buildManualPrompt(sourceText: String, isPureMusic: Boolean, songTitle: String? = null): String {
        val snippet = snippetOf(if (isPureMusic) (songTitle ?: sourceText) else sourceText)
        return MANUAL_PROMPT_PREFIX + "\n\n" + buildSourcePrompt(snippet, isPureMusic, songTitle)
    }
}

/** 解析模型返回 / 用户粘贴的主题 JSON（允许代码围栏与前后闲话包裹）。 */
object ThemeAiJsonParser {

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
        // 颜色非法/缺失时按上游 themeSanitizer 的规则退回 accent 色，保留这个词条，
        // 而不是因为模型偶尔写错一个 hex 就把整条词色丢掉。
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
        // 缺字段（key 不存在）沿用 fallback；字段存在但为空/非法由 sanitizeTheme 兜底。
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
        val emphasisWords = if (raw.containsKey("emphasisWords")) {
            (raw["emphasisWords"] as? List<*>).orEmpty()
                .mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
        } else {
            fallback.emphasisWords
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
            animationIntensity = dev.folia.domain.model.AnimationIntensity.entries.firstOrNull {
                it.name.equals((raw["animationIntensity"] as? String), ignoreCase = true)
            } ?: dev.folia.domain.model.AnimationIntensity.NORMAL,
            wordColors = wordColors,
            emphasisWords = emphasisWords,
            lyricsIcons = icons,
            provider = (raw["provider"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: fallback.provider,
        )
        return ThemeSanitizer.sanitizeTheme(spec, fallback)
    }

    /**
     * 解析为清洗后的 [DualTheme]；没有合法双主题对象时返回 null。
     *
     * [fallback] 是缺字段时沿用的基线：生成路径用 AI 默认主题，主题乐园导入用当前目标已保存的
     * 基线，这样只写了一部分的 JSON 不会把缺失部分重置成 AI Light/Dark。
     */
    fun parseDualTheme(
        input: String,
        fallback: DualTheme = ThemeSanitizer.FALLBACK_AI_DUAL_THEME,
    ): DualTheme? {
        for (candidate in candidates(input)) {
            val parsed = runCatching { MiniJson.parse(candidate) }.getOrNull() ?: continue
            if (!hasDualShape(parsed)) continue
            val map = parsed as Map<*, *>
            val dual = DualTheme(
                light = themeOf(map["light"], fallback.light),
                dark = themeOf(map["dark"], fallback.dark),
            )
            return ThemeSanitizer.sanitizeDualTheme(dual, fallback)
        }
        return null
    }
}
