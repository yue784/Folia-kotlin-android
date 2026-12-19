package dev.folia.data.online

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 酷狗接口条目的字段读取：上游 `normalizeKugouSong` / `hashOf` 的 Kotlin 对照。
 *
 * 这些字段错一条，用户看到的就是「播放页没有歌词」：
 *  - `album_audio_id` 被 `audio_id` 顶替时 `krcs/search` 回 404 无候选；
 *  - 不读 `Singers` / `authors` 数组时歌手为空，跨源歌词匹配按 0.6 < 0.7 拒绝；
 *  - hash 大小写不统一会让同一首歌在搜索与歌单/FM 入口变成两个曲目 id。
 */
class KugouFieldMappingTest {

    private val hash = "2b0b2e6e09106ffb33e391d92ccbe942"
    private val upper = "2B0B2E6E09106FFB33E391D92CCBE942"

    @Test
    fun `云列表嵌套条目读 audio_info 与 base，不把 audio_id 当 album_audio_id`() {
        val raw = JSONObject(
            """
            {
              "audio_id": "259231260",
              "filename": "洛天依 - 月华舞.mp3",
              "audio_info": { "hash": "$hash", "duration": 243 },
              "base": {
                "album_audio_id": "530239399",
                "audio_name": "月华舞",
                "album_id": "75764452"
              },
              "authors": [{ "author_name": "洛天依" }]
            }
            """.trimIndent(),
        )
        val song = KugouTransport.mapCloudSong(raw)!!
        assertEquals(upper, song.id)
        assertEquals("月华舞", song.name)
        assertEquals("洛天依", song.artists.single().name)
        assertEquals(243_000L, song.durationMs)
        assertEquals("530239399", song.sourceRef.providerData["albumAudioId"])
        assertEquals("75764452", song.sourceRef.providerData["albumId"])
    }

    @Test
    fun `只有 audio_id 时不写入 albumAudioId，歌手从 Singers 数组读`() {
        val raw = JSONObject(
            """
            {
              "audio_id": "259231260",
              "filename": "月华舞.mp3",
              "hash": "$hash",
              "Singers": [{ "singername": "洛天依" }]
            }
            """.trimIndent(),
        )
        val song = KugouTransport.mapCloudSong(raw)!!
        assertEquals(upper, song.id)
        assertEquals("月华舞", song.name)
        assertEquals("洛天依", song.artists.single().name)
        assertNull(song.sourceRef.providerData["albumAudioId"])
    }

    @Test
    fun `带点歌名不截断，歌手 - 歌名前缀按已读歌手剥离`() {
        val dotted = KugouTransport.mapCloudSong(
            JSONObject("""{"hash":"$hash","audio_name":"Mr. Blue","SingerName":"某歌手"}"""),
        )!!
        assertEquals("Mr. Blue", dotted.name)

        val combined = KugouTransport.mapCloudSong(
            JSONObject("""{"hash":"$hash","name":"歌手 - 歌 X","singername":"歌手"}"""),
        )!!
        assertEquals("歌 X", combined.name)
        assertEquals("歌手", combined.artists.single().name)
    }

    @Test
    fun `搜索条目保留扁平字段，并支持 base 与 audio_info 嵌套`() {
        val provider = KugouProvider()
        val flat = provider.normalize(
            JSONObject(
                """
                {
                  "FileHash": "$hash",
                  "SongName": "月华舞",
                  "SingerName": "洛天依",
                  "Duration": 243732,
                  "AlbumName": "专辑",
                  "AlbumID": "75764452",
                  "MixSongID": "530239399"
                }
                """.trimIndent(),
            ),
        )!!
        assertEquals(upper, flat.id)
        assertEquals("月华舞", flat.name)
        assertEquals("洛天依", flat.artists.single().name)
        assertEquals(243_732L, flat.durationMs)
        assertEquals("530239399", flat.sourceRef.providerData["albumAudioId"])

        val nested = provider.normalize(
            JSONObject(
                """
                {
                  "base": {
                    "hash": "$hash",
                    "audio_name": "夜に駆ける",
                    "album_id": "1",
                    "album_audio_id": "77"
                  },
                  "audio_info": { "hash": "$hash", "duration": 258 },
                  "album_info": { "name": "专辑名" },
                  "authors": [{ "author_name": "YOASOBI" }]
                }
                """.trimIndent(),
            ),
        )!!
        assertEquals(upper, nested.id)
        assertEquals("夜に駆ける", nested.name)
        assertEquals("YOASOBI", nested.artists.single().name)
        assertEquals(258_000L, nested.durationMs)
        assertEquals("专辑名", nested.album?.name)
        assertEquals("1", nested.album?.id)
        assertEquals("77", nested.sourceRef.providerData["albumAudioId"])
    }
}
