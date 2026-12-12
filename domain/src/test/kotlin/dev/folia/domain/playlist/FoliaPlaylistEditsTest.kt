package dev.folia.domain.playlist

import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.PlaylistEntryRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoliaPlaylistEditsTest {

    private fun playlist(vararg keys: String) = FoliaPlaylist(
        id = "p",
        name = "歌单",
        createdAt = 0,
        updatedAt = 0,
        entries = keys.mapIndexed { index, key ->
            dev.folia.domain.model.FoliaPlaylistEntry(PlaylistEntryRef.Local(key), index.toLong())
        },
    )

    @Test
    fun `加歌按 key 去重`() {
        val (next, result) = FoliaPlaylistEdits.add(
            playlist("a"),
            listOf(
                PlaylistEntryRef.Local("a"),
                PlaylistEntryRef.Local("b"),
                PlaylistEntryRef.Local("b"),
                PlaylistEntryRef.Online("qq", "m1", "t", "ar"),
            ),
        )
        assertEquals(2, result.added)
        assertEquals(2, result.duplicates)
        assertEquals(listOf("local:a", "local:b", "online:qq:m1"), next.entries.map { it.ref.key })
    }

    @Test
    fun `同一首不同音源算两条`() {
        val (next, result) = FoliaPlaylistEdits.add(
            emptyList<PlaylistEntryRef>().let { playlist() },
            listOf(
                PlaylistEntryRef.Online("netease", "1", "t", "a"),
                PlaylistEntryRef.Online("qq", "1", "t", "a"),
            ),
        )
        assertEquals(2, result.added)
        assertEquals(2, next.entries.size)
    }

    @Test
    fun `删除与移动`() {
        val base = playlist("a", "b", "c")
        assertEquals(listOf("local:a", "local:c"), FoliaPlaylistEdits.remove(base, "local:b").entries.map { it.ref.key })
        // 不存在的 key 原样返回
        assertEquals(base, FoliaPlaylistEdits.remove(base, "local:zzz"))
        assertEquals(listOf("local:b", "local:a", "local:c"), FoliaPlaylistEdits.move(base, 0, 1).entries.map { it.ref.key })
        assertEquals(listOf("local:b", "local:c", "local:a"), FoliaPlaylistEdits.move(base, 0, 2).entries.map { it.ref.key })
        // 越界不动
        assertEquals(base, FoliaPlaylistEdits.move(base, 0, 9))
        assertEquals(base, FoliaPlaylistEdits.move(base, -1, 0))
    }

    @Test
    fun `改名与收藏歌单保护`() {
        val base = playlist("a")
        assertEquals("新名字", FoliaPlaylistEdits.rename(base, "  新名字 ").name)
        assertEquals("歌单", FoliaPlaylistEdits.rename(base, "   ").name)
        val favorite = FoliaPlaylist.favorite()
        assertEquals("我喜欢的音乐", FoliaPlaylistEdits.rename(favorite, "别的名字").name)
    }

    @Test
    fun `加歌不改动原对象`() {
        val base = playlist("a")
        val (next, _) = FoliaPlaylistEdits.add(base, listOf(PlaylistEntryRef.Local("b")))
        assertEquals(1, base.entries.size)
        assertEquals(2, next.entries.size)
        assertTrue(next.updatedAt > 0)
    }
}
