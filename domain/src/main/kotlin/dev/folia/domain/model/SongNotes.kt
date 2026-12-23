package dev.folia.domain.model

import java.util.UUID

/**
 * 一首歌的本地评论（对应 major `song-notes` 的 SongNoteComment）：一条评论可以挂一个播放时刻（毫秒）。
 * 一条只挂时刻、没写字的评论是合法的（「只留了标记」）。
 */
data class SongNoteComment(
    val id: String,
    val text: String,
    val atMs: Long? = null,
    val createdAt: Long,
    val editedAt: Long? = null,
)

/** 一首歌的全部评论，附带最近一次写入时的曲目快照（评论页不用再查曲库）。 */
data class SongNoteEntry(
    val track: Track,
    val comments: List<SongNoteComment> = emptyList(),
    val updatedAt: Long = 0L,
)

/** 评论的两种排法（对应 major `SongNoteSort`）。 */
enum class SongNoteSort { WRITTEN, TIMELINE }

/**
 * 评论与时间轴注释的纯规则（对应 major `songNotesModel.ts` 里本端用到的部分）。
 */
object SongNotes {
    const val MAX_COMMENTS = 200
    const val MAX_TEXT = 10_000

    fun normalizeText(raw: String): String = raw.replace("\r\n", "\n").replace('\r', '\n').trim()

    /** 写一条评论：文字为空且没挂时刻时不写。返回新条目与新评论（失败时评论为 null）。 */
    fun addComment(
        entry: SongNoteEntry,
        text: String,
        atMs: Long?,
        now: Long = System.currentTimeMillis(),
        id: String = UUID.randomUUID().toString(),
    ): Pair<SongNoteEntry, SongNoteComment?> {
        val body = normalizeText(text).take(MAX_TEXT)
        if (body.isEmpty() && atMs == null) return entry to null
        if (entry.comments.size >= MAX_COMMENTS) return entry to null
        val comment = SongNoteComment(id = id, text = body, atMs = atMs?.coerceAtLeast(0L), createdAt = now)
        return entry.copy(comments = entry.comments + comment, updatedAt = now) to comment
    }

    /** 原地改一条评论。 */
    fun rewriteComment(entry: SongNoteEntry, id: String, text: String, now: Long = System.currentTimeMillis()): SongNoteEntry {
        val body = normalizeText(text).take(MAX_TEXT)
        val target = entry.comments.firstOrNull { it.id == id } ?: return entry
        if (body.isEmpty() && target.atMs == null) return entry
        if (body == target.text) return entry
        return entry.copy(
            comments = entry.comments.map { if (it.id == id) it.copy(text = body, editedAt = now) else it },
            updatedAt = now,
        )
    }

    /** 删一条评论。 */
    fun eraseComment(entry: SongNoteEntry, id: String, now: Long = System.currentTimeMillis()): SongNoteEntry {
        if (entry.comments.none { it.id == id }) return entry
        return entry.copy(comments = entry.comments.filter { it.id != id }, updatedAt = now)
    }

    /** 按写的时间 / 按时间轴排序。按时间轴时，挂时刻的按时刻升序在前，没挂时刻的按写入先后排在后面。 */
    fun sortComments(comments: List<SongNoteComment>, sort: SongNoteSort): List<SongNoteComment> = when (sort) {
        SongNoteSort.WRITTEN -> comments.sortedBy { it.createdAt }
        SongNoteSort.TIMELINE -> {
            val timed = comments.filter { it.atMs != null }.sortedWith(compareBy({ it.atMs }, { it.createdAt }))
            val untimed = comments.filter { it.atMs == null }.sortedBy { it.createdAt }
            timed + untimed
        }
    }

    /** 时间轴上的刻痕：挂了时刻、落在曲长里的那些（比值 0..1）。 */
    fun timelineMarks(comments: List<SongNoteComment>, durationMs: Long): List<Pair<SongNoteComment, Float>> {
        if (durationMs <= 0) return emptyList()
        return comments.filter { it.atMs != null }.mapNotNull { comment ->
            val at = comment.atMs ?: return@mapNotNull null
            val ratio = (at.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0).toFloat()
            comment to ratio
        }
    }

    /** 时刻写成 mm:ss（「01:47」）。 */
    fun formatAt(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
        return "%02d:%02d".format(total / 60, total % 60)
    }

    /** 最近评论过的歌：按最近写入倒序。 */
    fun recent(entries: Collection<SongNoteEntry>, limit: Int = 12): List<SongNoteEntry> =
        entries.filter { it.comments.isNotEmpty() || it.updatedAt > 0 }.sortedByDescending { it.updatedAt }.take(limit)
}
