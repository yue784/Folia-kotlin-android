package dev.folia.data.online

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 榜单条目 → 在线曲目的映射。
 *
 * 这段只在真机上才看得到效果，但字段名和单位（秒 / 毫秒、`duration` 不是时长）一错
 * 就是「整墙曲目时长 2 秒」或「点进去一首都没有」，所以在纯 JSON 上钉死。
 */
class LxChartsTest {

    @Test
    fun `小写字段的榜单条目能映射成曲目`() {
        val song = LxCharts.songOf(
            JSONObject(
                """
                {"id":"567247828","name":"你有没有真的爱过我","artist":"阿图表妹",
                 "album":"你有没有真的爱过我","albumid":"91992117","song_duration":"243"}
                """.trimIndent(),
            ),
        )
        requireNotNull(song)
        assertEquals("kw:567247828", song.id)
        assertEquals("kw:567247828", song.sourceRef.mediaId)
        assertEquals(LxMusicApi.PROVIDER_ID, song.sourceRef.providerId)
        assertEquals("你有没有真的爱过我", song.name)
        assertEquals("阿图表妹", song.artistText)
        assertEquals(243_000L, song.durationMs)
        assertEquals("91992117", song.album?.id)
    }

    @Test
    fun `大写字段与 MUSIC_ 前缀也认`() {
        val song = LxCharts.songOf(
            JSONObject("""{"MUSICRID":"MUSIC_123","SONGNAME":"晴天","ARTIST":"周杰伦","DURATION":"269"}"""),
        )
        requireNotNull(song)
        assertEquals("kw:123", song.id)
        assertEquals("晴天", song.name)
        assertEquals(269_000L, song.durationMs)
    }

    @Test
    fun `song_duration 才是时长，duration 在榜里不是秒数`() {
        val song = LxCharts.songOf(
            JSONObject("""{"id":"1","name":"a","artist":"b","duration":"2","song_duration":"243"}"""),
        )
        requireNotNull(song)
        assertEquals(243_000L, song.durationMs)
    }

    @Test
    fun `合唱按分隔符拆成多位歌手`() {
        val song = LxCharts.songOf(
            JSONObject("""{"id":"1","name":"a","artist":"周杰伦、方文山 & 杨瑞代","song_duration":"200"}"""),
        )
        requireNotNull(song)
        assertEquals(listOf("周杰伦", "方文山", "杨瑞代"), song.artists.map { it.name })
    }

    @Test
    fun `没有 id 或标题的条目直接丢掉`() {
        assertNull(LxCharts.songOf(JSONObject("""{"name":"只有标题","artist":"x"}""")))
        assertNull(LxCharts.songOf(JSONObject("""{"id":"9","artist":"x"}""")))
    }

    @Test
    fun `榜单在歌单墙上是一张张带前缀的歌单`() {
        val playlists = LxCharts.asPlaylists(LxMusicApi.PROVIDER_ID)
        assertEquals(LxCharts.FEATURED.size, playlists.size)
        assertEquals(12, playlists.size)
        assertTrue(playlists.all { it.providerId == LxMusicApi.PROVIDER_ID })
        assertTrue(playlists.all { LxCharts.isChart(it.id) })
        assertEquals("16", LxCharts.chartIdOf(playlists.first { it.name == "酷我热歌榜" }.id))
        // 真实歌单 id 是纯数字，不该被误认成榜。
        assertTrue(!LxCharts.isChart("3704399205"))
    }
}
