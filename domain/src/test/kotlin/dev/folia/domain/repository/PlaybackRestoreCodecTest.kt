package dev.folia.domain.repository

import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 播放现场的编解码：换行 / 制表符 / 中文都不能把格式撑破，坏数据一律当作「没有存档」。 */
class PlaybackRestoreCodecTest {

    private fun track(
        id: String,
        title: String = "标题",
        uri: String = "content://media/external/audio/media/1",
        cover: String? = null,
    ) = RestoreTrack(
        id = id,
        uri = uri,
        title = title,
        artist = "歌手",
        album = "专辑",
        durationMs = 213_000,
        albumId = if (cover == null) 42 else -1,
        coverUrl = cover,
    )

    private fun state(vararg tracks: RestoreTrack) = RestoreState(
        tracks = tracks.toList(),
        index = 1,
        positionMs = 61_500,
        repeatMode = RepeatMode.ALL,
        shuffleEnabled = true,
        fmProviderId = "kugou",
    )

    @Test
    fun `编解码往返不丢字段`() {
        val original = state(track("a"), track("b", cover = "https://cdn.example.com/1.jpg"))
        val decoded = PlaybackRestoreCodec.decode(PlaybackRestoreCodec.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun `标题里的换行与制表符不会破坏行格式`() {
        val weird = "第一行\n第二行\t带制表符"
        val decoded = PlaybackRestoreCodec.decode(
            PlaybackRestoreCodec.encode(state(track("a", title = weird))),
        )
        assertEquals(weird, decoded?.tracks?.first()?.title)
    }

    @Test
    fun `在线曲目的占位地址原样带回`() {
        val online = track("online:kugou:abc", uri = "folia-online://kugou/abc?albumAudioId=9")
        val decoded = PlaybackRestoreCodec.decode(PlaybackRestoreCodec.encode(state(online)))
        assertEquals("folia-online://kugou/abc?albumAudioId=9", decoded?.tracks?.first()?.uri)
    }

    @Test
    fun `恢复成 Track 时字段一一对应`() {
        val source = Track(
            id = "x",
            uri = "file:///a.flac",
            title = "歌",
            artist = "人",
            album = "集",
            durationMs = 1_000,
            albumId = 7,
            coverUrl = "https://c/1.jpg",
        )
        assertEquals(source, RestoreTrack.of(source).toTrack())
    }

    @Test
    fun `索引越界会被夹回队列范围`() {
        val encoded = PlaybackRestoreCodec.encode(state(track("a"), track("b")).copy(index = 99))
        val decoded = PlaybackRestoreCodec.decode(encoded)
        assertEquals(1, decoded?.index)
    }

    @Test
    fun `坏数据当作没有存档`() {
        assertNull(PlaybackRestoreCodec.decode(""))
        assertNull(PlaybackRestoreCodec.decode("v1\nhead\t0\tALL\t0\t\t0"))
        assertNull(PlaybackRestoreCodec.decode("v2\n坏的头部"))
        assertNull(PlaybackRestoreCodec.decode("v2\nhead\t0\tALL\t0\t\t0"))
        // 头部合法但一首歌都没有：恢复一个空队列没有意义。
        assertNull(PlaybackRestoreCodec.decode("v2\nhead\t0\tALL\t0\t\t0\n"))
    }

    @Test
    fun `电台标记跟着队列一起存`() {
        val decoded = PlaybackRestoreCodec.decode(PlaybackRestoreCodec.encode(state(track("a"))))
        assertEquals("kugou", decoded?.fmProviderId)
        assertTrue(decoded?.shuffleEnabled == true)
    }
}
