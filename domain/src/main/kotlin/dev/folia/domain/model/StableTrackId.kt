package dev.folia.domain.model

import java.security.MessageDigest

/**
 * 跨「库重建 / 版本升级 / 进程重启」仍然指向同一首歌的稳定标识。
 *
 * 为什么不能直接用 [Track.id]：
 *  - **本地曲目**的 id 是 MediaStore 的 `_ID`（数字）。清媒体库、换设备、改标签都可能让它重排，
 *    同一个文件换了 id，分析结果（Room 主键）就会全部对不上；
 *  - **在线曲目**的 id 是 `online:<provider>:<mediaId>`，本身就是平台侧的稳定主键，可以直接用。
 *
 * 所以这里做一次归一：
 *  - 在线曲目原样返回（保持与缓存文件名、MediaSession mediaId 的可读一致）；
 *  - 本地曲目用 `uri + durationMs` 的 SHA-256 摘要，变成内容寻址的 id。
 *
 * 这个值会被持久化（Room 主键、将来的跨应用契约），**一旦发布就不能再改算法**，
 * 否则旧分析结果会整体失效——真要改必须同时升 `schemaVersion` 并安排回填。
 */
object StableTrackId {

    /** 在线曲目 id 的前缀，与 `OnlineCollectionViewModel.trackId()` 生成规则一致。 */
    private const val ONLINE_PREFIX = "online:"

    /** 本地曲目 id 的前缀，用来和在线 id 在日志/调试里区分开。 */
    private const val LOCAL_PREFIX = "local:"

    /** 摘要取前 32 个 hex 字符（128 bit）：够短、够抗碰，也便于当文件名。 */
    private const val DIGEST_CHARS = 32

    fun of(track: Track): String = of(track.id, track.uri, track.durationMs)

    /**
     * 不依赖 [Track] 实例的重载：恢复现场 / 迁移旧数据时手里可能只有 id 与 uri。
     */
    fun of(id: String, uri: String, durationMs: Long): String {
        if (id.startsWith(ONLINE_PREFIX)) return id
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$uri\u0000$durationMs".toByteArray(Charsets.UTF_8))
        val hex = buildString(DIGEST_CHARS) {
            for (byte in digest) {
                if (length >= DIGEST_CHARS) break
                val value = byte.toInt() and 0xFF
                append(HEX[value ushr 4])
                append(HEX[value and 0x0F])
            }
        }
        return LOCAL_PREFIX + hex
    }

    private const val HEX = "0123456789abcdef"
}
