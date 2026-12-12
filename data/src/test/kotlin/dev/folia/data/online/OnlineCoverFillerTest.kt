package dev.folia.data.online

import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * 详情补全的合并规则：只补缺的、不覆盖已有的、失败不影响其余。
 *
 * 这些规则错一条，用户看到的就是「歌手被换成了别人」或「整张歌单因为一首查不到而空掉」。
 */
class OnlineCoverFillerTest {

    private fun song(
        id: String,
        artist: String? = null,
        albumName: String? = null,
        cover: String? = null,
    ) = OnlineSong(
        id = id,
        name = "曲目 $id",
        artists = artist?.let { listOf(OnlineArtist(name = it)) }.orEmpty(),
        album = if (albumName != null || cover != null) {
            OnlineAlbum(name = albumName.orEmpty(), coverUrl = cover)
        } else {
            null
        },
        sourceRef = PlaybackSourceRef.Online("kugou", id),
    )

    @Test
    fun `缺歌手时用详情补上`() = runBlocking {
        val songs = listOf(song("a"))
        val filled = OnlineCoverFiller.fillDetails(
            songs = songs,
            cacheKey = { null },
            fetch = { OnlineSongDetails(artist = "周杰伦", albumName = "叶惠美", coverUrl = "http://c/1.jpg") },
        )
        assertEquals(listOf("周杰伦"), filled[0].artists.map { it.name })
        assertEquals("叶惠美", filled[0].album?.name)
        assertEquals("http://c/1.jpg", filled[0].album?.coverUrl)
    }

    @Test
    fun `已有的歌手与专辑不会被详情覆盖`() = runBlocking {
        val songs = listOf(song("b", artist = "原歌手", albumName = "原专辑", cover = "http://old.jpg"))
        val filled = OnlineCoverFiller.fillDetails(
            songs = songs,
            cacheKey = { null },
            fetch = { OnlineSongDetails(artist = "别人", albumName = "别的专辑", coverUrl = "http://new.jpg") },
        )
        // 三项都齐时不发请求，所以原值必须原样保留。
        assertEquals("原歌手", filled[0].artistText)
        assertEquals("原专辑", filled[0].album?.name)
        assertEquals("http://old.jpg", filled[0].album?.coverUrl)
    }

    @Test
    fun `三项都齐时不调用详情接口`() = runBlocking {
        val calls = AtomicInteger()
        val songs = listOf(song("c", artist = "甲", albumName = "乙", cover = "http://c.jpg"))
        OnlineCoverFiller.fillDetails(
            songs = songs,
            cacheKey = { null },
            fetch = { calls.incrementAndGet(); null },
        )
        assertEquals(0, calls.get())
    }

    @Test
    fun `详情失败时原样返回且不影响其余`() = runBlocking {
        val songs = listOf(song("d"), song("e"))
        val filled = OnlineCoverFiller.fillDetails(
            songs = songs,
            cacheKey = { null },
            fetch = { s -> if (s.id == "d") error("boom") else OnlineSongDetails(artist = "歌手E") },
        )
        assertEquals(2, filled.size)
        assertTrue(filled[0].artists.isEmpty())
        assertEquals("歌手E", filled[1].artistText)
    }

    @Test
    fun `缓存命中不再请求`() = runBlocking {
        val calls = AtomicInteger()
        val key = "kugou:hash-cache"
        OnlineCoverFiller.fillDetails(
            songs = listOf(song("f")),
            cacheKey = { key },
            fetch = { calls.incrementAndGet(); OnlineSongDetails(artist = "缓存歌手") },
        )
        val filled = OnlineCoverFiller.fillDetails(
            songs = listOf(song("f")),
            cacheKey = { key },
            fetch = { calls.incrementAndGet(); OnlineSongDetails(artist = "不该用我") },
        )
        assertEquals(1, calls.get())
        assertEquals("缓存歌手", filled[0].artistText)
    }
}
