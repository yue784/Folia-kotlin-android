package dev.folia.domain.lyrics.style

/**
 * 底部共享字幕的「行档位」（上游 `utils/lyrics/subtitleOverlayLayout.ts` 的 Kotlin 移植）。
 *
 * 上游把字幕内容存成一串用 `+` 连接的行来源，第一行必须是单行来源，其后每行是跟随来源：
 *  - 单行来源：`current`（当前句）/ `translation`（翻译）/ `romanization`（罗马音）；
 *  - 跟随来源：`next`（下一句）/ `translation` / `romanization`；
 *  - 结尾带 `|only` 表示「没有可显示行时不预览下一句」。
 *
 * 本仓库既要「按源码」又要「手机端适配」，所以这里只保留**解析**这一层纯逻辑，
 * 渲染时第一行用主字号，后续行按上游 `SECONDARY_TRACK_*` 降一档。
 *
 * 默认 `translation`：与上游 `DEFAULT_SUBTITLE_OVERLAY_LAYOUT` 一致，也与本端此前「只画翻译一行」的行为一致。
 */
object SubtitleLayout {

    /** 上游 `SUBTITLE_OVERLAY_SINGLE_ROWS`。 */
    private val SINGLE_ROWS = setOf("current", "translation", "romanization")

    /** 上游 `SUBTITLE_OVERLAY_FOLLOW_ROWS`。 */
    private val FOLLOW_ROWS = setOf("next", "translation", "romanization")

    /** 上游 `DEFAULT_SUBTITLE_OVERLAY_LAYOUT`。 */
    const val DEFAULT = "translation"

    private const val ROWS_ONLY_SUFFIX = "|only"

    /** 一行字幕的来源，取值即上游字符串。 */
    enum class Row { CURRENT, TRANSLATION, ROMANIZATION, NEXT }

    data class Layout(
        /** 从上到下的行。 */
        val rows: List<Row>,
        /** 没有可显示行时是否预览下一句（上游 `subtitleOverlayPreviewsUpcoming`）。 */
        val previewsUpcoming: Boolean,
    ) {
        companion object {
            val DEFAULT = Layout(rows = listOf(Row.TRANSLATION), previewsUpcoming = true)
        }
    }

    private fun rowOf(source: String): Row? = when (source) {
        "current" -> Row.CURRENT
        "translation" -> Row.TRANSLATION
        "romanization" -> Row.ROMANIZATION
        "next" -> Row.NEXT
        else -> null
    }

    /**
     * 解析一个存储值。非法值（首行不是单行来源、行数 >3、跟随行非法）回落到 [Layout.DEFAULT]。
     * `null` / 空同样回落。
     */
    fun parse(value: String?): Layout {
        if (value.isNullOrBlank()) return Layout.DEFAULT
        val previews = !value.endsWith(ROWS_ONLY_SUFFIX)
        val body = if (previews) value else value.removeSuffix(ROWS_ONLY_SUFFIX)
        val parts = body.split("+")
        if (parts.isEmpty() || parts.size > 3) return Layout.DEFAULT
        if (parts.first() !in SINGLE_ROWS) return Layout.DEFAULT
        if (parts.drop(1).any { it !in FOLLOW_ROWS }) return Layout.DEFAULT
        val rows = parts.mapNotNull(::rowOf)
        if (rows.size != parts.size) return Layout.DEFAULT
        return Layout(rows = rows, previewsUpcoming = previews)
    }

    /** 供设置面板展示的候选档位：(存储值, 显示名)。 */
    val PRESETS: List<Pair<String, String>> = listOf(
        "translation" to "翻译",
        "romanization" to "罗马音",
        "current" to "原词",
        "current+translation" to "原词 + 翻译",
        "current+romanization+translation" to "原词 + 罗马音 + 翻译",
        "current+next" to "原词 + 下一句",
    )
}
