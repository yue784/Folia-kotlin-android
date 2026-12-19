package dev.folia.data.online

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.repository.OnlineLyricsProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlineProviderRegistry
import dev.folia.domain.repository.OnlineSearchProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 本地歌曲跨平台匹配：严格歌名/歌手/时长、优先来源、逐字加权与「最佳歌词」开关。 */
class OnlineMusicRepositoryMatchTest {

    private fun song(provider: String, title: String = "晴天", artist: String = "周杰伦", cover: String? = "https://c/1.jpg") =
        OnlineSong(
            id = "$provider-1",
            name = title,
            artists = listOf(OnlineArtist(name = artist)),
            album = OnlineAlbum(name = "叶惠美", coverUrl = cover),
            durationMs = 269_000L,
            sourceRef = PlaybackSourceRef.Online(provider, "$provider-1"),
        )

    private fun parsed(wordByWord: Boolean): ParsedLyrics = ParsedLyrics(
        lines = listOf(
            ParsedLyricLine(
                startMs = 0,
                endMs = 2_000,
                text = "故事的小黄花",
                words = if (wordByWord) {
                    listOf(
                        dev.folia.domain.lyrics.ParsedLyricWord("故事", 0, 800),
                        dev.folia.domain.lyrics.ParsedLyricWord("的小黄花", 800, 2_000),
                    )
                } else {
                    emptyList()
                },
            ),
        ),
        isWordByWord = wordByWord,
    )

    private fun fakeProvider(
        id: String,
        wordByWord: Boolean,
        cover: String? = "https://c/1.jpg",
        matchArtist: String = "周杰伦",
    ): OnlineMusicProvider {
        val resultSong = song(id, artist = matchArtist, cover = cover)
        return object : OnlineMusicProvider {
            override val id: String = id
            override val displayName: String = id
            override val capabilities: ProviderCapabilities = ProviderCapabilities(search = true, lyrics = true)
            override val search: OnlineSearchProvider = object : OnlineSearchProvider {
                override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> =
                    OnlinePage(items = listOf(resultSong), total = 1, hasMore = false, nextOffset = 0)
            }
            override val playback: dev.folia.domain.repository.OnlinePlaybackProvider? = null
            override val lyrics: OnlineLyricsProvider = object : OnlineLyricsProvider {
                override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult {
                    val p = parsed(wordByWord)
                    return OnlineLyricsResult(
                        lyrics = p.lines.map { dev.folia.domain.model.TimedLine(it.startMs, it.text) },
                        parsed = p,
                    )
                }
            }
        }
    }

    @Test
    fun `跨平台匹配按逐字优先与优先来源排序`() = runBlocking {
        val netease = fakeProvider("netease", wordByWord = false)
        val kugou = fakeProvider("kugou", wordByWord = true)
        OnlineProviderRegistry.register(netease)
        OnlineProviderRegistry.register(kugou)
        try {
            val repo = OnlineMusicRepository()
            // 保留平台逐字：酷狗的逐字歌词胜出。
            val keep = repo.matchLyrics("晴天", "周杰伦", durationMs = 269_000L, preferredProviderId = "netease")
            assertNotNull(keep)
            assertEquals("kugou", keep!!.sourceProviderId)
            assertTrue(keep.parsed?.isWordByWord == true)

            // 关闭逐字加权：按优先来源网易云。
            val noKeep = repo.matchLyrics(
                "晴天", "周杰伦", durationMs = 269_000L,
                preferredProviderId = "netease", keepProviderWordTiming = false,
            )
            assertEquals("netease", noKeep!!.sourceProviderId)
        } finally {
            OnlineProviderRegistry.unregister("netease")
            OnlineProviderRegistry.unregister("kugou")
        }
    }

    @Test
    fun `关闭最佳歌词只问优先平台`() = runBlocking {
        val netease = fakeProvider("netease", wordByWord = false)
        val kugou = fakeProvider("kugou", wordByWord = true)
        OnlineProviderRegistry.register(netease)
        OnlineProviderRegistry.register(kugou)
        try {
            val repo = OnlineMusicRepository()
            val hit = repo.matchLyrics(
                "晴天", "周杰伦",
                preferredProviderId = "kugou",
                autoUseBest = false,
            )
            assertEquals("kugou", hit!!.sourceProviderId)
        } finally {
            OnlineProviderRegistry.unregister("netease")
            OnlineProviderRegistry.unregister("kugou")
        }
    }

    @Test
    fun `歌手不一致与封面匹配`() = runBlocking {
        val wrong = fakeProvider("netease", wordByWord = false, matchArtist = "翻唱歌手")
        val right = fakeProvider("kugou", wordByWord = true, cover = "https://c/cover.jpg")
        OnlineProviderRegistry.register(wrong)
        OnlineProviderRegistry.register(right)
        try {
            val repo = OnlineMusicRepository()
            assertNull(repo.matchLyrics("晴天", "周杰伦", durationMs = 269_000L, autoUseBest = false, preferredProviderId = "netease"))
            // 严格匹配：歌手不对的候选不会给封面；正主有封面返回之。
            val matched = repo.matchOnlineSong("晴天", "周杰伦", durationMs = 269_000L)
            assertEquals("https://c/cover.jpg", matched?.album?.coverUrl)
            assertEquals("kugou", matched?.sourceRef?.providerId)
        } finally {
            OnlineProviderRegistry.unregister("netease")
            OnlineProviderRegistry.unregister("kugou")
        }
    }
}
