package dev.folia.domain.lyrics

/**
 * 本地歌词文件的计时格式。对应上游 `formatDetection.ts` 的 `TimedLyricFormat` +
 * `ExplicitFileTimedLyricFormat`：前四种可由内容嗅探得出，后三种只能靠文件扩展名确定。
 */
enum class LyricFormat {
    LRC,
    ENHANCED_LRC,
    VTT,
    TTML,
    QRC,
    YRC,
    KRC,
    ;

    val extension: String
        get() = when (this) {
            LRC, ENHANCED_LRC -> "lrc"
            VTT -> "vtt"
            TTML -> "ttml"
            QRC -> "qrc"
            YRC -> "yrc"
            KRC -> "krc"
        }
}

/**
 * 内容嗅探与扩展名解析，逐条照搬上游 `formatDetection.ts`。
 *
 * 只做「这是什么格式」的判断，不做解析；解析见 [LyricParsers]。
 */
object LyricFormatDetection {

    private val VTT_TIMING_LINE_REGEX =
        Regex("(?:^|\\n)\\s*(?:\\d{2}:)?\\d{2}:\\d{2}\\.\\d{3}\\s*-->\\s*(?:\\d{2}:)?\\d{2}:\\d{2}\\.\\d{3}")
    private val ENHANCED_LRC_ANGLE_REGEX = Regex("<\\d{2}:\\d{2}[.:]\\d{2,3}>")
    private val ENHANCED_LRC_INLINE_BRACKET_REGEX =
        Regex("(?:^|\\n)\\s*\\[\\d{2}:\\d{2}[.:]\\d{2,3}\\][^\\[\\]\\n]+(?:\\[\\d{2}:\\d{2}[.:]\\d{2,3}\\][^\\[\\]\\n]*)+")
    private val TTML_ROOT_REGEX = Regex("<tt(?:\\s|>)", RegexOption.IGNORE_CASE)

    private val EXPLICIT_FILE_FORMATS: Map<String, LyricFormat> = mapOf(
        "vtt" to LyricFormat.VTT,
        "ttml" to LyricFormat.TTML,
        "qrc" to LyricFormat.QRC,
        "yrc" to LyricFormat.YRC,
        "krc" to LyricFormat.KRC,
    )

    /** 照搬 `detectTimedLyricFormat`：先 TTML，再 VTT，再增强 LRC，其余按普通 LRC。 */
    fun detect(content: String?): LyricFormat {
        val normalized = content?.removePrefix("\uFEFF")?.trim().orEmpty()
        if (normalized.isEmpty()) return LyricFormat.LRC

        if (
            TTML_ROOT_REGEX.containsMatchIn(normalized) &&
            (
                normalized.contains("http://www.w3.org/ns/ttml") ||
                    normalized.contains("itunes:timing=") ||
                    normalized.contains("ttm:agent=") ||
                    normalized.contains("ttm:role=")
                )
        ) {
            return LyricFormat.TTML
        }

        // 光有 `-->` 不够：歌词正文里也可能出现（`go --> there`）。VTT 的 cue 只认时间行。
        if (normalized.startsWith("WEBVTT") || VTT_TIMING_LINE_REGEX.containsMatchIn(normalized)) {
            return LyricFormat.VTT
        }

        if (
            ENHANCED_LRC_ANGLE_REGEX.containsMatchIn(normalized) ||
            ENHANCED_LRC_INLINE_BRACKET_REGEX.containsMatchIn(LyricParsers.normalizeLrcLineHeads(normalized))
        ) {
            return LyricFormat.ENHANCED_LRC
        }

        return LyricFormat.LRC
    }

    /** 照搬 `resolveExplicitFileTimedLyricFormat`：只看扩展名，不认识返回 null。 */
    fun detectFromFileName(fileName: String?): LyricFormat? {
        val extension = fileName
            ?.lowercase()
            ?.substringAfterLast('.', "")
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return EXPLICIT_FILE_FORMATS[extension]
    }
}
