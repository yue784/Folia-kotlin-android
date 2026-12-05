package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 目录批选的集合运算与曲目解析。
 *
 * 重点不在 toggle，而在两个容易错的口径：
 * - 解析顺序按**卡片顺序**，不是点击顺序（全选后播放，用户期望的是屏幕上从左到右）；
 * - 专辑与歌手重叠时同一首只出现一次（否则全选会放两遍）。
 */
class DirectorySelectionTest {

    private fun track(id: String) = Track(
        id = id,
        uri = "file:///$id.flac",
        title = id,
        artist = "A",
        album = "B",
        durationMs = 1000,
    )

    private fun album(id: String, vararg songIds: String) = LibraryCollectionDescriptor.Local(
        id = id,
        name = id,
        type = "album",
        songIds = songIds.toList(),
    )

    private fun artist(id: String, vararg songIds: String) = LibraryCollectionDescriptor.Local(
        id = id,
        name = id,
        type = "artist",
        songIds = songIds.toList(),
    )

    @Test
    fun toggle_adds_then_removes() {
        val one = DirectorySelection().toggle("k1")
        assertTrue(one.contains("k1"))
        assertFalse(one.toggle("k1").contains("k1"))
    }

    @Test
    fun select_all_keeps_previous_selection() {
        val selection = DirectorySelection(setOf("gone")).selectAll(listOf("a", "b"))
        assertEquals(setOf("gone", "a", "b"), selection.keys)
    }

    @Test
    fun retain_drops_keys_that_left_the_wall() {
        val selection = DirectorySelection(setOf("a", "b"))
        assertEquals(setOf("a"), selection.retain(listOf("a", "c")).keys)
        // 全都在场时返回自身（不制造新实例，避免不必要的重组）。
        assertSame(selection, selection.retain(listOf("a", "b", "c")))
    }

    @Test
    fun batch_follows_card_order_not_click_order() {
        val descriptors = listOf(album("a1", "t1", "t2"), album("a2", "t3"))
        val byId = listOf("t1", "t2", "t3").associate { it to track(it) }
        // 先点第二张再点第一张，输出仍按卡片顺序。
        val selection = DirectorySelection(setOf("LOCAL|album|a2", "LOCAL|album|a1"))
        val tracks = resolveDirectoryBatchTracks(descriptors, selection, byId)
        assertEquals(listOf("t1", "t2", "t3"), tracks.map { it.id })
    }

    @Test
    fun overlapping_album_and_artist_dedupe_by_track_id() {
        val descriptors = listOf(album("a1", "t1", "t2"), artist("ar1", "t1", "t2", "t3"))
        val byId = listOf("t1", "t2", "t3").associate { it to track(it) }
        val selection = DirectorySelection().selectAll(descriptors.map { it.batchKey() })
        val tracks = resolveDirectoryBatchTracks(descriptors, selection, byId)
        assertEquals(listOf("t1", "t2", "t3"), tracks.map { it.id })
    }

    @Test
    fun unknown_song_ids_are_skipped_not_placeheld() {
        val descriptors = listOf(album("a1", "t1", "missing"))
        val byId = mapOf("t1" to track("t1"))
        val selection = DirectorySelection().selectAll(listOf("LOCAL|album|a1"))
        val tracks = resolveDirectoryBatchTracks(descriptors, selection, byId)
        assertEquals(listOf("t1"), tracks.map { it.id })
    }

    @Test
    fun empty_selection_resolves_to_nothing() {
        val descriptors = listOf(album("a1", "t1"))
        val byId = mapOf("t1" to track("t1"))
        assertTrue(resolveDirectoryBatchTracks(descriptors, DirectorySelection(), byId).isEmpty())
    }

    @Test
    fun batch_key_includes_source_type_and_id() {
        val descriptor = LibraryCollectionDescriptor.Local(
            id = "same",
            name = "同名",
            type = "album",
            songIds = emptyList(),
        )
        assertEquals("LOCAL|album|same", descriptor.batchKey())
    }
}
