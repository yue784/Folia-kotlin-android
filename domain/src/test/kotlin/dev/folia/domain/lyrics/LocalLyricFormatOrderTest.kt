package dev.folia.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLyricFormatOrderTest {

    @Test
    fun `default order is lrc vtt ttml qrc yrc krc`() {
        assertEquals(
            listOf(
                LocalLyricFileFormat.LRC,
                LocalLyricFileFormat.VTT,
                LocalLyricFileFormat.TTML,
                LocalLyricFileFormat.QRC,
                LocalLyricFileFormat.YRC,
                LocalLyricFileFormat.KRC,
            ),
            LocalLyricFormatOrder.DEFAULT,
        )
    }

    @Test
    fun `normalize drops duplicates and appends missing`() {
        val normalized = LocalLyricFormatOrder.normalize(
            listOf(LocalLyricFileFormat.QRC, LocalLyricFileFormat.QRC),
        )
        assertEquals(LocalLyricFileFormat.QRC, normalized.first())
        assertEquals(6, normalized.size)
        assertTrue(normalized.containsAll(LocalLyricFormatOrder.DEFAULT))
    }

    @Test
    fun `priority fia is highest and unknown is last`() {
        val order = LocalLyricFormatOrder.DEFAULT
        assertEquals(-1, LocalLyricFormatOrder.priorityOf("song.fia", order))
        assertEquals(0, LocalLyricFormatOrder.priorityOf("song.lrc", order))
        assertEquals(1, LocalLyricFormatOrder.priorityOf("song.vtt", order))
        assertEquals(Int.MAX_VALUE, LocalLyricFormatOrder.priorityOf("song.txt", order))
    }
}

class LocalLyricSidecarTest {

    @Test
    fun `lyric candidates match audio base and follow order`() {
        val candidates = LocalLyricSidecar.lyricCandidates(
            audioFileName = "Artist - Song.mp3",
            siblingFileNames = listOf(
                "Artist - Song.lrc",
                "Artist - Song.qrc",
                "Artist - Song.t.lrc",
                "Other.lrc",
            ),
            order = LocalLyricFormatOrder.DEFAULT,
        )
        // 默认顺序 lrc 先于 qrc；翻译文件不参与主歌词
        assertEquals(listOf("Artist - Song.lrc", "Artist - Song.qrc"), candidates)
    }

    @Test
    fun `format order is respected when user reorders`() {
        val customOrder = LocalLyricFormatOrder.normalize(
            listOf(LocalLyricFileFormat.QRC, LocalLyricFileFormat.LRC),
        )
        val candidates = LocalLyricSidecar.lyricCandidates(
            audioFileName = "song.flac",
            siblingFileNames = listOf("song.lrc", "song.qrc"),
            order = customOrder,
        )
        assertEquals(listOf("song.qrc", "song.lrc"), candidates)
    }

    @Test
    fun `track dot mp3 dot lrc also matches`() {
        val candidates = LocalLyricSidecar.lyricCandidates(
            audioFileName = "song.mp3",
            siblingFileNames = listOf("song.mp3.lrc"),
            order = LocalLyricFormatOrder.DEFAULT,
        )
        assertEquals(listOf("song.mp3.lrc"), candidates)
    }

    @Test
    fun `translation candidate found`() {
        val translation = LocalLyricSidecar.translationCandidate(
            audioFileName = "song.mp3",
            siblingFileNames = listOf("song.lrc", "song.t.lrc"),
            order = LocalLyricFormatOrder.DEFAULT,
        )
        assertEquals("song.t.lrc", translation)
    }

    @Test
    fun `no translation returns null`() {
        assertNull(
            LocalLyricSidecar.translationCandidate(
                audioFileName = "song.mp3",
                siblingFileNames = listOf("song.lrc"),
                order = LocalLyricFormatOrder.DEFAULT,
            ),
        )
    }
}
