package dev.folia.domain.playlist

import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.FoliaPlaylistOrigin
import dev.folia.domain.model.PlaylistEntryRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoliaPlaylistCodecTest {

    private val sample = FoliaPlaylist(
        id = "pl-1",
        name = "测试 歌单\t带制表符",
        createdAt = 1000L,
        updatedAt = 2000L,
        isFavorite = false,
        origin = FoliaPlaylistOrigin(
            providerId = "netease",
            collectionId = "123",
            name = "原歌单",
            savedAt = 1500L,
            collectionType = "album",
        ),
        entries = listOf(
            FoliaPlaylistEntry(PlaylistEntryRef.Local("track-a"), addedAt = 1100L),
            FoliaPlaylistEntry(
                PlaylistEntryRef.Online(
                    providerId = "kugou",
                    mediaId = "hash-1",
                    title = "标题 & 符号",
                    artist = "歌手 A",
                    album = "专辑",
                    coverUrl = "https://img/x.jpg?a=1&b=2",
                    durationMs = 215_000,
                    providerData = mapOf("hash" to "abc", "album_id" to "9"),
                ),
                addedAt = 1200L,
                fromOrigin = true,
            ),
        ),
    )

    @Test
    fun `folia 往返保留全部字段`() {
        val text = FoliaPlaylistCodec.encode(sample)
        val decoded = FoliaPlaylistCodec.decode(text)
        assertEquals(sample, decoded)
    }

    @Test
    fun `不是 folia 文件返回 null`() {
        assertNull(FoliaPlaylistCodec.decode("#EXTM3U\nfoo"))
        assertNull(FoliaPlaylistCodec.decode(""))
    }

    @Test
    fun `坏行跳过不影响其它条目`() {
        val text = buildString {
            appendLine("#FOLIA-PLAYLIST 1")
            appendLine("#id\tp")
            appendLine("#name\tn")
            appendLine("L\ttrack-1\t1\t0")
            appendLine("O\tbroken")
            appendLine("???\twhatever")
            appendLine("L\ttrack-2\t2\t0")
        }
        val decoded = FoliaPlaylistCodec.decode(text)
        assertEquals(2, decoded?.entries?.size)
        assertEquals("track-1", (decoded!!.entries[0].ref as PlaylistEntryRef.Local).trackId)
        assertEquals("track-2", (decoded.entries[1].ref as PlaylistEntryRef.Local).trackId)
    }

    @Test
    fun `m3u 导出能被本端读回`() {
        val text = FoliaPlaylistCodec.m3uEncode(sample)
        assertTrue(text.startsWith("#EXTM3U"))
        val entries = FoliaPlaylistCodec.m3uDecode(text)
        assertEquals(2, entries.size)
        assertEquals("track-a", (entries[0].ref as PlaylistEntryRef.Local).trackId)
        val online = entries[1].ref as PlaylistEntryRef.Online
        assertEquals("kugou", online.providerId)
        assertEquals("hash-1", online.mediaId)
        assertEquals("歌手 A - 标题 & 符号", entries[1].let { "${it.artist} - ${it.title}" })
        assertEquals(215_000L, entries[1].durationMs)
    }

    @Test
    fun `裸路径 m3u 也能读`() {
        val entries = FoliaPlaylistCodec.m3uDecode("/sdcard/Music/a.mp3\n/sdcard/Music/b.flac")
        assertEquals(2, entries.size)
        assertNull(entries[0].ref)
        assertEquals("/sdcard/Music/a.mp3", entries[0].path)
    }

    @Test
    fun `收藏歌单被标记`() {
        val favorite = FoliaPlaylist.favorite(now = 10L)
        val decoded = FoliaPlaylistCodec.decode(FoliaPlaylistCodec.encode(favorite))
        assertEquals(true, decoded?.isFavorite)
        assertEquals("我喜欢的音乐", decoded?.name)
    }
}
