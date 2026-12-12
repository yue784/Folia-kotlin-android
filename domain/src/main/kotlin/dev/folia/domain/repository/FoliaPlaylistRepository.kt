package dev.folia.domain.repository

import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.domain.model.PlaylistAddResult
import dev.folia.domain.model.PlaylistEntryRef
import kotlinx.coroutines.flow.Flow

/**
 * Folia 聚合歌单的持久化契约。
 *
 * 列表走 [summaries]（不含条目），打开某张歌单时才 [playlist] 读它的全部条目：
 * 一张歌单可能有上千首，把所有条目常驻内存没有意义。
 */
interface FoliaPlaylistRepository {

    /** 歌单摘要，按「收藏歌单置顶、然后按更新时间倒序」。 */
    val summaries: Flow<List<FoliaPlaylistSummary>>

    /** 读一张完整歌单；不存在返回 null。 */
    suspend fun playlist(id: String): FoliaPlaylist?

    /** 确保「我喜欢的音乐」存在（首次打开歌单页时调用，幂等）。 */
    suspend fun ensureFavorite(): FoliaPlaylist

    /** 新建一张空歌单。 */
    suspend fun create(name: String): FoliaPlaylist

    /** 改名；收藏歌单忽略。 */
    suspend fun rename(id: String, name: String)

    /** 删除；收藏歌单不允许删除（返回 false）。 */
    suspend fun delete(id: String): Boolean

    /** 加一批歌，返回实际新增与重复数。 */
    suspend fun addEntries(id: String, refs: List<PlaylistEntryRef>): PlaylistAddResult

    suspend fun removeEntry(id: String, entryKey: String)

    suspend fun moveEntry(id: String, from: Int, to: Int)

    /**
     * 导入一张外部歌单：总是新建一张（重新分配 id），不覆盖同名的已有歌单。
     * 返回落库后的歌单。
     */
    suspend fun import(playlist: FoliaPlaylist): FoliaPlaylist
}
