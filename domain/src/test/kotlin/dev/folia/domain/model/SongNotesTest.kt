package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 时刻/评论纯规则（对应 major `songNotesModel.ts` 与本端速记簿「时刻」页）。 */
class SongNotesTest {
    private val track = Track(
        id = "local-1",
        uri = "uri-1",
        title = "测试曲",
        artist = "测试歌手",
        album = "测试专辑",
        durationMs = 200_000L,
    )

    @Test
    fun `空文字且没挂时刻不写，只挂标记可以写`() {
        val entry = SongNoteEntry(track)
        assertEquals(entry to null, SongNotes.addComment(entry, "  \r\n ", null, now = 1000L))
        val (next, comment) = SongNotes.addComment(entry, "", 45_000L, now = 1000L, id = "c1")
        assertEquals("c1", comment?.id)
        assertEquals(45_000L, comment?.atMs)
        assertEquals("", comment?.text)
        assertEquals(1, next.comments.size)
    }

    @Test
    fun `改写与删除评论并更新时间`() {
        val (entry, c1) = SongNotes.addComment(SongNoteEntry(track), "第一段\r\n第二行", null, now = 1000L, id = "c1")
        assertEquals("第一段\n第二行", c1?.text)
        val rewritten = SongNotes.rewriteComment(entry, "c1", "改过了", now = 2000L)
        assertEquals("改过了", rewritten.comments.single().text)
        assertEquals(2000L, rewritten.comments.single().editedAt)
        assertEquals(2000L, rewritten.updatedAt)
        // 空文字且无时刻的改写视为放弃。
        assertEquals(rewritten, SongNotes.rewriteComment(rewritten, "c1", "  ", now = 3000L))
        val erased = SongNotes.eraseComment(rewritten, "c1", now = 4000L)
        assertTrue(erased.comments.isEmpty())
        assertEquals(4000L, erased.updatedAt)
    }

    @Test
    fun `按时间轴排序时挂时刻的在前并按时刻升序`() {
        val base = SongNoteEntry(track)
        val (a, _) = SongNotes.addComment(base, "无时刻一", null, now = 100L, id = "a")
        val (b, _) = SongNotes.addComment(a, "90 秒", 90_000L, now = 200L, id = "b")
        val (c, _) = SongNotes.addComment(b, "无时刻二", null, now = 300L, id = "c")
        val (d, _) = SongNotes.addComment(c, "30 秒", 30_000L, now = 400L, id = "d")
        assertEquals(listOf("a", "b", "c", "d"), SongNotes.sortComments(d.comments, SongNoteSort.WRITTEN).map { it.id })
        assertEquals(listOf("d", "b", "a", "c"), SongNotes.sortComments(d.comments, SongNoteSort.TIMELINE).map { it.id })
    }

    @Test
    fun `时间轴刻痕与时刻格式`() {
        val (entry, _) = SongNotes.addComment(
            SongNoteEntry(track),
            "副歌",
            50_000L,
            now = 100L,
            id = "c1",
        )
        val marks = SongNotes.timelineMarks(entry.comments, 200_000L)
        assertEquals(1, marks.size)
        assertEquals(0.25f, marks.single().second, 0.0001f)
        assertTrue(SongNotes.timelineMarks(entry.comments, 0L).isEmpty())
        assertEquals("00:50", SongNotes.formatAt(50_000L))
        assertEquals("01:47", SongNotes.formatAt(107_999L))
        assertEquals("00:00", SongNotes.formatAt(-5L))
    }

    @Test
    fun `评论上限与最近评论倒序`() {
        var entry = SongNoteEntry(track)
        repeat(SongNotes.MAX_COMMENTS) { i ->
            val (next, comment) = SongNotes.addComment(entry, "第 $i 条", null, now = 1000L + i, id = "c$i")
            entry = next
            assertTrue(comment != null)
        }
        assertNull(SongNotes.addComment(entry, "超了", null, now = 9999L).second)
        assertEquals(SongNotes.MAX_COMMENTS, entry.comments.size)
        val recent = SongNotes.recent(listOf(entry, SongNoteEntry(track.copy(id = "local-2"))), limit = 5)
        assertEquals(1, recent.size)
        assertEquals("local-1", recent.single().track.id)
    }
}
