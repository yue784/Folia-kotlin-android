package dev.folia.domain.repository

import dev.folia.domain.model.SongNoteEntry
import dev.folia.domain.model.Track
import kotlinx.coroutines.flow.Flow

/**
 * 歌曲评论 / 时刻的存取（对应 major `songNotesService`）。
 * 与速记簿条目分开存：从速记簿移出一首歌，它的评论与标签仍在。
 */
interface SongNotesRepository {
    /** 全部有评论或标签快照的歌（trackId → 条目）。 */
    val entries: Flow<Map<String, SongNoteEntry>>

    /** 把一首歌的快照记下来（打标签 / 写评论前调用；已存在时用新的曲目信息刷新快照，不动评论）。 */
    suspend fun ensureTrack(track: Track)

    /** 写一条评论（文字与时刻都为空的调用忽略）；返回新评论的 id。 */
    suspend fun writeComment(track: Track, text: String, atMs: Long?): String?

    /** 原地改一条评论。 */
    suspend fun rewriteComment(trackId: String, commentId: String, text: String)

    /** 删一条评论。 */
    suspend fun eraseComment(trackId: String, commentId: String)
}
