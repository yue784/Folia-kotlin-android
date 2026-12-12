package dev.folia.domain.repository

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 占位 uri 是队列与取流层之间唯一的信息通道：入队时漏带什么，播到那首就少什么。
 *
 * 这里钉住三件事：身份字段往返不丢、元数据能跟着走、平台参数不被元数据污染。
 */
class OnlineTrackUriTest {

    private fun song(
        provider: String = "kugou",
        mediaId: String = "ABCDEF",
        title: String = "夜曲",
        artist: String = "周杰伦",
        album: String? = "十一月的萧邦",
        durationMs: Long = 227_000L,
        extra: Map<String, String> = mapOf("hash" to "ABCDEF", "albumAudioId" to "123"),
    ) = OnlineSong(
        id = mediaId,
        name = title,
        artists = listOf(OnlineArtist(name = artist)),
        album = album?.let { OnlineAlbum(name = it, coverUrl = "https://img.example/x.jpg") },
        durationMs = durationMs,
        sourceRef = PlaybackSourceRef.Online(provider, mediaId, providerData = extra),
    )

    @Test
    fun `身份与平台参数原样往返`() {
        val ref = OnlineTrackUri.parse(OnlineTrackUri.build(song()))!!
        assertEquals("kugou", ref.providerId)
        assertEquals("ABCDEF", ref.mediaId)
        assertEquals(mapOf("hash" to "ABCDEF", "albumAudioId" to "123"), ref.extra)
    }

    @Test
    fun `歌名歌手专辑时长跟着 uri 走到取流层`() {
        val ref = OnlineTrackUri.parse(OnlineTrackUri.build(song()))!!
        assertEquals("夜曲", ref.meta.title)
        assertEquals("周杰伦", ref.meta.artist)
        assertEquals("十一月的萧邦", ref.meta.album)
        assertEquals(227_000L, ref.meta.durationMs)
    }

    @Test
    fun `元数据不进平台参数`() {
        val ref = OnlineTrackUri.parse(OnlineTrackUri.build(song()))!!
        assertTrue(
            "m_ 前缀的元数据被当成平台参数发了出去：${ref.extra.keys}",
            ref.extra.keys.none { it.startsWith("m_") },
        )
    }

    @Test
    fun `旧格式没有元数据时也能解析`() {
        val ref = OnlineTrackUri.parse("folia-online://netease/12345?albumId=9")!!
        assertEquals("netease", ref.providerId)
        assertEquals("12345", ref.mediaId)
        assertEquals("9", ref.extra["albumId"])
        assertEquals(OnlineTrackUri.Meta(), ref.meta)
    }

    @Test
    fun `中文与分隔符不破坏解析`() {
        val ref = OnlineTrackUri.parse(
            OnlineTrackUri.build(song(title = "A & B=100%", artist = "歌手、另一位", album = "")),
        )!!
        assertEquals("A & B=100%", ref.meta.title)
        assertEquals("歌手、另一位", ref.meta.artist)
        assertEquals("", ref.meta.album)
    }

    @Test
    fun `没有元数据时 uri 保持旧形状`() {
        val uri = OnlineTrackUri.build("kugou", "hash", mapOf("hash" to "hash"))
        assertEquals("folia-online://kugou/hash?hash=hash", uri)
    }

    @Test
    fun `非法 uri 返回 null`() {
        assertNull(OnlineTrackUri.parse("content://media/1"))
        assertNull(OnlineTrackUri.parse("folia-online://kugou"))
        assertNull(OnlineTrackUri.parse(""))
    }
}
