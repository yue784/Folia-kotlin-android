package dev.folia.player.state.collection

import dev.folia.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 目录页「全部集合」派生（[LocalCollections.allCollections] / [LocalCollections.allArtists]）的规则钉死。
 *
 * 这几条是目录页正确性的地基：卡片顺序、去重口径、专辑/歌手的类型分组。
 */
class LocalCollectionsDirectoryTest {

    private fun track(
        id: String,
        artist: String,
        album: String,
        albumId: Long,
        dateAdded: Long = 0,
    ) = Track(
        id = id,
        uri = "content://media/$id",
        title = "曲目-$id",
        artist = artist,
        album = album,
        durationMs = 180_000,
        albumId = albumId,
        dateAddedSeconds = dateAdded,
    )

    @Test
    fun `albums come before artists`() {
        val tracks = listOf(
            track("1", artist = "甲", album = "专辑一", albumId = 10),
            track("2", artist = "乙", album = "专辑二", albumId = 20),
        )
        val result = LocalCollections.allCollections(tracks)

        assertEquals(4, result.size)
        assertEquals(LocalCollections.TYPE_ALBUM, result[0].type)
        assertEquals(LocalCollections.TYPE_ALBUM, result[1].type)
        assertEquals(LocalCollections.TYPE_ARTIST, result[2].type)
        assertEquals(LocalCollections.TYPE_ARTIST, result[3].type)
    }

    @Test
    fun `albums are deduped by album id`() {
        val tracks = listOf(
            track("1", artist = "甲", album = "同一张", albumId = 10),
            track("2", artist = "甲", album = "同一张", albumId = 10),
            track("3", artist = "甲", album = "同一张", albumId = 10),
        )
        val albums = LocalCollections.allCollections(tracks).filter { it.type == LocalCollections.TYPE_ALBUM }

        assertEquals(1, albums.size)
        assertEquals(3, albums.first().trackCount)
    }

    @Test
    fun `artists are deduped by name`() {
        val tracks = listOf(
            track("1", artist = "甲", album = "A", albumId = 10),
            track("2", artist = "甲", album = "B", albumId = 20),
            track("3", artist = "甲", album = "C", albumId = 30),
        )
        val artists = LocalCollections.allCollections(tracks).filter { it.type == LocalCollections.TYPE_ARTIST }

        assertEquals(1, artists.size)
        assertEquals(3, artists.first().trackCount)
        // 歌手卡上的「几张专辑」按 albumId 去重。
        assertEquals(3, artists.first().albumCount)
    }

    @Test
    fun `both groups sorted case-insensitively by name`() {
        val tracks = listOf(
            track("1", artist = "zed", album = "banana", albumId = 10),
            track("2", artist = "Amy", album = "Apple", albumId = 20),
        )
        val result = LocalCollections.allCollections(tracks)
        val albums = result.filter { it.type == LocalCollections.TYPE_ALBUM }.map { it.name }
        val artists = result.filter { it.type == LocalCollections.TYPE_ARTIST }.map { it.name }

        // 大小写不敏感：Apple 在 banana 前；Amy 在 zed 前。
        assertEquals(listOf("Apple", "banana"), albums)
        assertEquals(listOf("Amy", "zed"), artists)
    }

    @Test
    fun `blank artist falls back to unknown`() {
        val tracks = listOf(track("1", artist = "", album = "无主", albumId = 10))
        val artists = LocalCollections.allArtists(tracks)

        assertEquals(1, artists.size)
        assertEquals("未知艺术家", artists.first().name)
    }

    @Test
    fun `empty library yields empty directory`() {
        assertTrue(LocalCollections.allCollections(emptyList()).isEmpty())
        assertTrue(LocalCollections.allArtists(emptyList()).isEmpty())
    }
}
