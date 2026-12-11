package dev.folia.data.online

import android.content.Context

/**
 * 缓存文件名 → 曲目来源 的映射表。
 *
 * 为什么必须有这张表：缓存文件名是 `SHA-256(命名版本 + providerId + mediaId)` 的摘要，
 * **单向不可逆**。没有这张表，离线分析扫描磁盘时只能看到一堆 `v2-3f9a….fca`，
 * 既拼不出 `trackId`（分析结果无处可存），也无法在播放时把这堆文件和具体歌曲对上。
 *
 * 生命周期：
 *  - 每次下载成功（`.part` → `.fca` rename 之后）写入一条；
 *  - 播放命中旧缓存时**补写**一条 —— 这是给「本版本之前就已存在的缓存」做的兼容，
 *    它们下载时还没有这张表。补写是幂等的。
 *
 * 用 SharedPreferences 而不是 Room：条目是纯字符串映射、量级在千条以内、
 * 只在下载与扫描时读写，不需要 SQL 查询能力。放进 Room 反而要为它多一个迁移。
 */
internal class CacheOriginIndex(context: Context) {

    private val appContext = context.applicationContext

    /** 懒加载：首次 `getSharedPreferences` 会同步读 XML，不该发生在构造路径上。 */
    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /** 记录某个缓存文件的来源。重复记录直接覆盖（同一文件名不会对应两首歌）。 */
    fun record(fileName: String, providerId: String, mediaId: String) {
        if (providerId.isEmpty() || mediaId.isEmpty()) return
        prefs.edit().putString(fileName, encode(providerId, mediaId)).apply()
    }

    /** 查来源；没有记录（旧版本下载的缓存）返回 null。 */
    fun originOf(fileName: String): Pair<String, String>? {
        val raw = prefs.getString(fileName, null) ?: return null
        return decode(raw)
    }

    /** 缓存文件被清掉时同步删记录。 */
    fun forget(fileName: String) {
        prefs.edit().remove(fileName).apply()
    }

    /** 全部记录。扫描已缓存文件时用。 */
    fun all(): Map<String, Pair<String, String>> {
        val out = HashMap<String, Pair<String, String>>(prefs.all.size)
        for ((fileName, value) in prefs.all) {
            if (value !is String) continue
            decode(value)?.let { out[fileName] = it }
        }
        return out
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun encode(providerId: String, mediaId: String): String = "$providerId$SEPARATOR$mediaId"

    private fun decode(raw: String): Pair<String, String>? {
        val at = raw.indexOf(SEPARATOR)
        if (at <= 0) return null
        val providerId = raw.substring(0, at)
        val mediaId = raw.substring(at + 1)
        if (providerId.isEmpty() || mediaId.isEmpty()) return null
        return providerId to mediaId
    }

    private companion object {
        const val PREFS_NAME = "folia_cache_origin"

        /**
         * 用 NUL 而不是 `:` / `|` 作分隔：providerId 与 mediaId 都可能来自用户输入
         * （自建服务的路径、洛雪源的 id），任何可见字符都有被包含的可能，NUL 不会。
         */
        const val SEPARATOR = '\u0000'
    }
}
