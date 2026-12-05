package dev.folia.domain.sorting

import dev.folia.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 本地排序规则（契约 10 §9.2 / sonnet `localSongSorting.ts`）。
 *
 * 用「排序后的标题列表」断言结果，避免在测试里重复一遍比较器的实现细节。
 */
class LocalTrackSortingTest {

    private fun track(
        id: String,
        fileName: String,
        title: String = fileName.substringBeforeLast('.'),
        album: String = "专辑",
        albumId: Long = 1L,
        trackNumber: Int? = null,
        modified: Long = 0,
        folder: String = "/music",
    ) = Track(
        id = id,
        uri = "file://$folder/$fileName",
        title = title,
        artist = "歌手",
        album = album,
        durationMs = 180_000,
        albumId = albumId,
        folderPath = folder,
        fileName = fileName,
        trackNumber = trackNumber,
        modifiedSeconds = modified,
    )

    private fun ordered(
        tracks: List<Track>,
        field: LocalSortField,
        direction: SortDirection = SortDirection.ASC,
    ): List<String> = sortLocalTracks(tracks, field, direction).map { it.id }

    @Test
    fun `file name sorts numbers by value not by text`() {
        val tracks = listOf(
            track("10", "Track 10.flac"),
            track("2", "Track 2.flac"),
            track("1", "Track 1.flac"),
        )
        assertEquals(listOf("1", "2", "10"), ordered(tracks, LocalSortField.FILE_NAME))
    }

    @Test
    fun `file name ignores case`() {
        val tracks = listOf(
            track("b", "beta.mp3"),
            track("A", "Alpha.mp3"),
        )
        assertEquals(listOf("A", "b"), ordered(tracks, LocalSortField.FILE_NAME))
    }

    @Test
    fun `reversed direction flips the whole order`() {
        val tracks = listOf(
            track("1", "a.mp3"),
            track("2", "b.mp3"),
            track("3", "c.mp3"),
        )
        assertEquals(
            listOf("3", "2", "1"),
            ordered(tracks, LocalSortField.FILE_NAME, SortDirection.DESC),
        )
    }

    @Test
    fun `modified date sorts oldest first and falls back to file name on a tie`() {
        val tracks = listOf(
            track("new", "b.mp3", modified = 300),
            track("old", "z.mp3", modified = 100),
            track("same-a", "a.mp3", modified = 200),
            track("same-b", "b2.mp3", modified = 200),
        )
        assertEquals(
            listOf("old", "same-a", "same-b", "new"),
            ordered(tracks, LocalSortField.MODIFIED),
        )
    }

    @Test
    fun `album track puts albums first then track numbers`() {
        val tracks = listOf(
            track("b2", "b2.mp3", album = "B 专辑", albumId = 2, trackNumber = 2),
            track("a2", "a2.mp3", album = "A 专辑", albumId = 1, trackNumber = 2),
            track("a1", "a1.mp3", album = "A 专辑", albumId = 1, trackNumber = 1),
            track("b1", "b1.mp3", album = "B 专辑", albumId = 2, trackNumber = 1),
        )
        assertEquals(listOf("a1", "a2", "b1", "b2"), ordered(tracks, LocalSortField.ALBUM_TRACK))
    }

    @Test
    fun `unnumbered tracks sink in both directions`() {
        val tracks = listOf(
            track("none", "zzz.mp3", trackNumber = null),
            track("two", "b.mp3", trackNumber = 2),
            track("one", "a.mp3", trackNumber = 1),
        )
        assertEquals(listOf("one", "two", "none"), ordered(tracks, LocalSortField.ALBUM_TRACK))
        assertEquals(
            listOf("two", "one", "none"),
            ordered(tracks, LocalSortField.ALBUM_TRACK, SortDirection.DESC),
        )
    }

    @Test
    fun `numbered but album-less tracks sink like unnumbered ones`() {
        val tracks = listOf(
            track("loose", "x.mp3", album = "", albumId = -1, trackNumber = 5),
            track("filed", "y.mp3", album = "专辑", albumId = 1, trackNumber = 9),
        )
        assertEquals(listOf("filed", "loose"), ordered(tracks, LocalSortField.ALBUM_TRACK))
    }

    @Test
    fun `same album name is split by album id`() {
        val tracks = listOf(
            track("second", "b.mp3", album = "Greatest Hits", albumId = 2, trackNumber = 1),
            track("first", "a.mp3", album = "Greatest Hits", albumId = 1, trackNumber = 2),
        )
        assertEquals(listOf("first", "second"), ordered(tracks, LocalSortField.ALBUM_TRACK))
    }

    @Test
    fun `sorting is stable for equal keys`() {
        val tracks = listOf(
            track("x", "same.mp3", modified = 10),
            track("y", "same.mp3", modified = 10),
            track("z", "same.mp3", modified = 10),
        )
        assertEquals(listOf("x", "y", "z"), ordered(tracks, LocalSortField.FILE_NAME))
    }

    @Test
    fun `unknown stored ids fall back to the defaults`() {
        assertEquals(LocalSortField.FILE_NAME, LocalSortField.fromId(null))
        assertEquals(LocalSortField.FILE_NAME, LocalSortField.fromId("nonsense"))
        assertEquals(LocalSortField.ALBUM_TRACK, LocalSortField.fromId("albumTrack"))
        assertEquals(SortDirection.ASC, SortDirection.fromId(null))
        assertEquals(SortDirection.DESC, SortDirection.fromId("desc"))
    }

    @Test
    fun `natural text matches collator behaviour on mixed segments`() {
        assertEquals(-1, NaturalText.compare("Track 2", "Track 10"))
        assertEquals(0, NaturalText.compare("alpha", "Alpha"))
        assertEquals(-1, NaturalText.compare("Track", "Track 1"))
        assertEquals(1, NaturalText.compare("a10b", "a9c"))
        assertEquals(0, NaturalText.compare("007", "7"))
    }

    @Test
    fun `describe names both the key and the direction`() {
        assertEquals("当前：音轨号 · 降序", describeLocalSort(LocalSortField.ALBUM_TRACK, SortDirection.DESC))
        assertEquals(SortDirection.DESC, SortDirection.ASC.reversed())
        assertEquals(SortDirection.ASC, SortDirection.DESC.reversed())
    }
}
