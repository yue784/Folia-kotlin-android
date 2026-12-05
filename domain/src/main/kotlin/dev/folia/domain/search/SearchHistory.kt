package dev.folia.domain.search

/**
 * 搜索历史规则（纯函数，不碰存储）——逐条对齐 sonnet `utils/searchHistory.ts`。
 *
 * 读写时机由宿主（搜索页 / 命令面板）负责：每次提交搜索都进历史，
 * 所以「首页搜索框」「搜索页」「命令面板」三个入口共用同一份。
 */
object SearchHistory {

    /** 最多留几条（`SEARCH_HISTORY_LIMIT`）。 */
    const val LIMIT = 12

    /** 超过这个长度不记：多半是粘贴进来的一段话。 */
    const val MAX_QUERY_LENGTH = 100

    /** 去首尾空白 + 中间连续空白并成一个。 */
    fun normalize(query: String): String = query.trim().replace(Regex("\\s+"), " ")

    private fun sameQuery(a: String, b: String): Boolean =
        normalize(a).lowercase() == normalize(b).lowercase()

    /**
     * 记一条：提到最前，旧的同一个词（不分大小写）删掉，超上限从尾部淘汰。
     * 空的、太长的不记，原样返回。
     */
    fun withQuery(history: List<String>, query: String): List<String> {
        val normalized = normalize(query)
        if (normalized.isEmpty() || normalized.length > MAX_QUERY_LENGTH) return history
        return (listOf(normalized) + history.filterNot { sameQuery(it, normalized) }).take(LIMIT)
    }

    /** 删一条（任何大小写写法都算同一条）。 */
    fun withoutQuery(history: List<String>, query: String): List<String> =
        history.filterNot { sameQuery(it, query) }

    /**
     * 把存储里读出来的东西整理成能用的历史：非字符串/空/过长的丢掉，重复只留最前一条，再截断。
     * 读和写守同一套规则，存储被别的版本写坏也不会把界面带崩。
     */
    fun sanitize(value: List<String?>): List<String> {
        val history = ArrayList<String>(LIMIT)
        for (item in value) {
            val text = item ?: continue
            val normalized = normalize(text)
            if (normalized.isEmpty() || normalized.length > MAX_QUERY_LENGTH) continue
            if (history.any { sameQuery(it, normalized) }) continue
            history += normalized
            if (history.size >= LIMIT) break
        }
        return history
    }

    /** 存储编码：一行一条（[normalize] 已保证词内没有换行）。 */
    fun encode(history: List<String>): String = history.joinToString("\n")

    /** 存储解码：容错空串。 */
    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return sanitize(raw.split("\n"))
    }
}
