package dev.folia.domain.lyrics.style

/**
 * 底部共享字幕的「行档位」（上游 `utils/lyrics/subtitleOverlayLayout.ts` 的 Kotlin 移植）。
 *
 * 上游把字幕内容存成一串用 `+` 连接的行来源，第一行必须是单行来源，其后每行是跟随来源：
 *  - 单行来源：`current`（当前句）/ `translation`（翻译）/ `romanization`（罗马音）；
 *  - 跟随来源：`next`（下一句）/ `translation` / `romanization`；
 *  - 结尾带 `|only` 表示「没有可显示行时不预览下一句」。
 *
 * 本仓库既要「按源码」又要「手机端适配」，这里保留**解析 + 编辑**两层纯逻辑（与上游
 * `parseSubtitleOverlayLayout / withSubtitleOverlayRowCount / withSubtitleOverlayRow /
 * withSubtitleOverlayUpcomingPreview` 一一对应），渲染时第一行用主字号，后续行按上游
 * `SECONDARY_TRACK_*` 降一档。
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
    enum class Row(val source: String) {
        CURRENT("current"),
        TRANSLATION("translation"),
        ROMANIZATION("romanization"),
        NEXT("next"),
        ;

        /** 第一行可选单行来源（当前句 / 翻译 / 罗马音），下一句只能出现在后续行。 */
        val isSingleRow: Boolean get() = source in SINGLE_ROWS

        /** 后续行可选跟随来源（下一句 / 翻译 / 罗马音），当前句不能出现在后续行。 */
        val isFollowRow: Boolean get() = source in FOLLOW_ROWS

        companion object {
            fun fromSource(source: String): Row? = entries.firstOrNull { it.source == source }
        }
    }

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

    private fun rowOf(source: String): Row? = Row.fromSource(source)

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

    /** 存储串 → 行列表（从输入框直接取值时等价于 `parse(value).rows`）。 */
    fun rows(value: String?): List<Row> = parse(value).rows

    /** 行数（1–3）。 */
    fun rowCount(value: String?): Int = parse(value).rows.size

    /** 没有可显示内容时是否预览后续歌词（不带 `|only`）。 */
    fun previewsUpcoming(value: String?): Boolean = parse(value).previewsUpcoming

    private fun format(rows: List<Row>, previewsUpcoming: Boolean): String {
        val body = rows.joinToString("+") { it.source }
        return if (previewsUpcoming) body else "$body$ROWS_ONLY_SUFFIX"
    }

    private fun isValid(rows: List<Row>): Boolean {
        if (rows.isEmpty() || rows.size > 3) return false
        if (rows.first().source !in SINGLE_ROWS) return false
        return rows.drop(1).all { it.source in FOLLOW_ROWS }
    }

    private fun replaceRows(layout: String?, rows: List<Row>): String? {
        if (!isValid(rows)) return null
        val previews = parse(layout).previewsUpcoming
        return format(rows, previews)
    }

    /**
     * 换行数（上游 `withSubtitleOverlayRowCount`）：
     * 单行升多行时在当前句下面补齐；降到单行时保留第一条翻译 / 罗马音（没有则保留当前句），
     * 所以「单行翻译 → 双行 → 单行」回到翻译。多行保留第一行，新增行用还没出现的内容。
     */
    fun withRowCount(layout: String?, count: Int): String {
        val parsed = parse(layout)
        val rows = parsed.rows
        val target = count.coerceIn(1, 3)
        if (target == 1) {
            if (rows.size == 1) return layout ?: format(rows, parsed.previewsUpcoming)
            val single = rows.firstOrNull { it == Row.TRANSLATION || it == Row.ROMANIZATION } ?: Row.CURRENT
            return replaceRows(layout, listOf(single)) ?: layout ?: DEFAULT
        }
        val first = if (rows.size == 1) Row.CURRENT else rows.first()
        val follows = if (rows.size == 1) {
            val only = rows.first()
            mutableListOf(if (only == Row.CURRENT) Row.NEXT else only)
        } else {
            rows.drop(1).toMutableList()
        }
        val followPool = listOf(Row.TRANSLATION, Row.ROMANIZATION, Row.NEXT)
        while (follows.size < target - 1) {
            follows.add(followPool.firstOrNull { it != first && it !in follows } ?: Row.NEXT)
        }
        return replaceRows(layout, listOf(first) + follows.take(target - 1)) ?: layout ?: DEFAULT
    }

    /**
     * 换某一行的内容（上游 `withSubtitleOverlayRow`）：行数不变；不能当这一行来源时原样返回。
     * 第一行改成下面某行已经显示的内容时，那一行自动让给还没出现的内容，不会出现两行重复。
     */
    fun withRow(layout: String?, index: Int, row: Row): String {
        val parsed = parse(layout)
        val rows = parsed.rows
        if (index !in rows.indices) return layout ?: format(rows, parsed.previewsUpcoming)
        if (index == 0 && !row.isSingleRow) return layout ?: format(rows, parsed.previewsUpcoming)
        if (index > 0 && !row.isFollowRow) return layout ?: format(rows, parsed.previewsUpcoming)
        val next = rows.toMutableList()
        next[index] = row
        if (index == 0) {
            for (at in 1 until next.size) {
                if (next[at] != row) continue
                next[at] = listOf(Row.TRANSLATION, Row.ROMANIZATION)
                    .firstOrNull { it !in next }
                    ?: Row.NEXT
            }
        }
        return replaceRows(layout, next) ?: layout ?: format(rows, parsed.previewsUpcoming)
    }

    /** 切换「没有时预览后续歌词」（上游 `withSubtitleOverlayUpcomingPreview`），行不变。 */
    fun withUpcomingPreview(layout: String?, previewsUpcoming: Boolean): String {
        val parsed = parse(layout)
        return format(parsed.rows, previewsUpcoming)
    }
}
