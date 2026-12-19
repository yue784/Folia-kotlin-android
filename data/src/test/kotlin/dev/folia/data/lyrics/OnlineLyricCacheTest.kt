package dev.folia.data.lyrics

import android.content.Context
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.TimedLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class OnlineLyricCacheTest {

    private val context: Context = RuntimeEnvironment.getApplication()

    @Test
    fun `完整歌词结果可落盘再读出`() {
        val cache = OnlineLyricCache(context)
        val parsed = ParsedLyrics(
            lines = listOf(
                ParsedLyricLine(
                    startMs = 1000,
                    endMs = 4000,
                    text = "故事的小黄花",
                    translation = "The little yellow flower",
                    romanization = "gu shi de xiao huang hua",
                    words = listOf(
                        ParsedLyricWord("故事", 1000, 2500),
                        ParsedLyricWord("的小黄花", 2500, 4000),
                    ),
                    isChorus = true,
                    songPart = "chorus",
                ),
            ),
            isWordByWord = true,
        )
        val key = "test:netease:1"
        cache.write(
            key,
            OnlineLyricsResult(
                lyrics = listOf(TimedLine(1000, "故事的小黄花")),
                sourceProviderId = "netease",
                parsed = parsed,
            ),
        )
        val read = cache.read(key)
        assertTrue(read != null)
        assertEquals("netease", read!!.sourceProviderId)
        assertEquals(1, read.parsed?.lines?.size)
        val line = read.parsed!!.lines[0]
        assertEquals("故事的小黄花", line.text)
        assertEquals("The little yellow flower", line.translation)
        assertEquals("gu shi de xiao huang hua", line.romanization)
        assertEquals(2, line.words.size)
        assertEquals(2500, line.words[1].startMs)
        assertTrue(line.isChorus)
        assertTrue(read.parsed!!.isWordByWord)
    }

    @Test
    fun `纯音乐与不存在键`() {
        val cache = OnlineLyricCache(context)
        cache.write("pure:1", OnlineLyricsResult(isPureMusic = true))
        assertTrue(cache.read("pure:1")?.isPureMusic == true)
        assertNull(cache.read("missing:key"))
    }
}
