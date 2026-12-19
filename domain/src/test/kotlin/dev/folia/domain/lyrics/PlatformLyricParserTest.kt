package dev.folia.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PlatformLyricParserTest {

    @Test
    fun `KRC 解析内嵌 language 翻译与罗马音`() {
        val language = Base64.getEncoder().encodeToString(
            """{"content":[{"type":0,"lyricContent":[["Kimi"," wo"]]},{"type":1,"lyricContent":[["喜欢你"]]}]}""".toByteArray(Charsets.UTF_8),
        )
        val lyrics = LyricParsers.parseKrc("[language:$language]\n[1000,500]<0,250,0>君<250,250,0>を")
        assertEquals(1, lyrics.lines.size)
        val line = lyrics.lines[0]
        assertEquals("君を", line.text)
        assertEquals("喜欢你", line.translation)
        assertEquals("Kimi wo", line.romanization)
        assertEquals(1000L, line.startMs)
        assertEquals(1500L, line.endMs)
        assertTrue(lyrics.isWordByWord)
        assertEquals(listOf("君", "を"), line.words.map { it.text })
        assertEquals(listOf(1000L, 1250L), line.words.map { it.startMs })
        assertEquals(listOf(1250L, 1500L), line.words.map { it.endMs })
    }

    @Test
    fun `KRC 外部翻译作为内嵌缺失时的兜底`() {
        val lyrics = LyricParsers.parseKrc(
            "[1000,500]<0,250,0>君<250,250,0>を",
            translation = "[00:01.00]喜欢你",
        )
        assertEquals("喜欢你", lyrics.lines[0].translation)
    }

    @Test
    fun `Navidrome 结构化歌词按 cueLine 逐字并应用偏移`() {
        val lyrics = NavidromeStructuredLyrics.parseCollection(
            listOf(
                StructuredLyric(
                    kind = "main",
                    offsetMs = 100,
                    synced = true,
                    line = listOf(
                        StructuredLyricLine(1000, "Main one"),
                        StructuredLyricLine(3000, "Main two"),
                    ),
                    cueLine = listOf(
                        StructuredLyricCueLine(
                            index = 0,
                            startMs = 1000,
                            endMs = 2000,
                            value = "Main one",
                            cue = listOf(StructuredLyricCue(1000, 1500, "Main "), StructuredLyricCue(1500, 2000, "one")),
                        ),
                        StructuredLyricCueLine(
                            index = 1,
                            startMs = 3000,
                            endMs = 4000,
                            value = "Main two",
                            cue = listOf(StructuredLyricCue(3000, 4000, "Main two")),
                        ),
                    ),
                ),
                StructuredLyric(
                    kind = "translation",
                    synced = false,
                    line = listOf(StructuredLyricLine(1000, "Ignore"), StructuredLyricLine(3000, "Ignore too")),
                ),
                StructuredLyric(
                    kind = "translation",
                    offsetMs = 100,
                    synced = true,
                    line = listOf(StructuredLyricLine(1000, "Keep"), StructuredLyricLine(3000, "Keep too")),
                ),
                StructuredLyric(
                    kind = "pronunciation",
                    offsetMs = 100,
                    synced = true,
                    line = listOf(StructuredLyricLine(1000, "main one"), StructuredLyricLine(3000, "main two")),
                ),
            ),
        )!!
        assertEquals(2, lyrics.lines.size)
        val first = lyrics.lines[0]
        assertEquals(1100L, first.startMs)
        assertEquals(2100L, first.endMs)
        assertEquals("Keep", first.translation)
        assertEquals("main one", first.romanization)
        assertEquals(listOf("Main ", "one"), first.words.map { it.text })
        assertEquals(listOf(1100L, 1600L), first.words.map { it.startMs })
        val second = lyrics.lines[1]
        assertEquals("Keep too", second.translation)
        assertEquals("main two", second.romanization)
        assertTrue(lyrics.isWordByWord)
    }

    @Test
    fun `Navidrome 行级歌词无 cue 时估算逐字并拒绝重复时间戳`() {
        val parsed = NavidromeStructuredLyrics.parseCollection(
            listOf(
                StructuredLyric(
                    kind = "main",
                    synced = true,
                    line = listOf(StructuredLyricLine(0, "第一行"), StructuredLyricLine(2000, "第二行")),
                ),
            ),
        )!!
        assertEquals(2, parsed.lines.size)
        assertTrue(parsed.lines[0].words.isNotEmpty())
        assertFalse(parsed.isWordByWord)

        val duplicate = NavidromeStructuredLyrics.parseCollection(
            listOf(
                StructuredLyric(
                    kind = "main",
                    synced = true,
                    line = listOf(StructuredLyricLine(0, "甲"), StructuredLyricLine(0, "乙")),
                ),
            ),
        )
        assertEquals(null, duplicate)
    }
}
