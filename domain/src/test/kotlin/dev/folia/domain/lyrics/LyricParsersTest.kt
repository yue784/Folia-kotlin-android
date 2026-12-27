package dev.folia.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricParsersTest {

    @Test
    fun `parse lrc basic lines`() {
        val parsed = LyricParsers.parse("[00:01.00]hello\n[00:03.00]world", LyricFormat.LRC)
        assertEquals(2, parsed.lines.size)
        assertEquals(1000L, parsed.lines[0].startMs)
        assertEquals("hello", parsed.lines[0].text)
        assertEquals(3000L, parsed.lines[1].startMs)
        assertEquals("world", parsed.lines[1].text)
    }

    @Test
    fun `lrc multi timestamp line keeps first tag like upstream parseSimpleTimedTextEntry`() {
        val parsed = LyricParsers.parse("[00:01.00][00:05.00]chorus", LyricFormat.LRC)
        assertEquals(1, parsed.lines.size)
        assertEquals(1000L, parsed.lines[0].startMs)
        assertEquals("chorus", parsed.lines[0].text)
    }

    @Test
    fun `parse yrc word by word`() {
        val parsed = LyricParsers.parse("[1000,2000](1000,500,0)你(1500,500,0)好", LyricFormat.YRC)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals(1000L, line.startMs)
        assertEquals(3000L, line.endMs)
        assertEquals("你好", line.text)
        assertEquals(2, line.words.size)
        assertEquals(1000L, line.words[0].startMs)
        assertEquals(1500L, line.words[0].endMs)
        assertEquals(1500L, line.words[1].startMs)
        assertEquals(2000L, line.words[1].endMs)
        assertTrue(parsed.isWordByWord)
    }

    @Test
    fun `parse qrc word by word`() {
        val parsed = LyricParsers.parse("[1000,2000](1000,500,0)你(1500,500,0)好", LyricFormat.QRC)
        assertEquals(1, parsed.lines.size)
        assertEquals("你好", parsed.lines[0].text)
        assertEquals(2, parsed.lines[0].words.size)
    }

    @Test
    fun `parse krc uses relative word offsets`() {
        val parsed = LyricParsers.parse("[1000,2000]<0,500,0>你<500,500,0>好", LyricFormat.KRC)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals("你好", line.text)
        assertEquals(2, line.words.size)
        // 相对行起点：1000+0 与 1000+500
        assertEquals(1000L, line.words[0].startMs)
        assertEquals(1500L, line.words[0].endMs)
        assertEquals(1500L, line.words[1].startMs)
        assertEquals(2000L, line.words[1].endMs)
    }

    @Test
    fun `parse vtt cues`() {
        val vtt = """
            WEBVTT

            00:00:01.000 --> 00:00:03.000
            Hello

            00:00:03.000 --> 00:00:05.000
            World
        """.trimIndent()
        val parsed = LyricParsers.parse(vtt, LyricFormat.VTT)
        assertEquals(2, parsed.lines.size)
        assertEquals(1000L, parsed.lines[0].startMs)
        assertEquals("Hello", parsed.lines[0].text)
        assertEquals(3000L, parsed.lines[1].startMs)
        assertEquals("World", parsed.lines[1].text)
    }

    @Test
    fun `translation pairs by nearest time`() {
        val parsed = LyricParsers.parse("[00:01.00]hello", LyricFormat.LRC, translation = "[00:01.00]你好")
        assertEquals("你好", parsed.lines[0].translation)
    }

    @Test
    fun `parse ttml paragraphs and spans`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
              <p begin="1s" end="3s"><span begin="1s" end="2s">you</span><span begin="2s" end="3s">too</span></p>
            </div></body></tt>
        """.trimIndent()
        val parsed = LyricParsers.parse(ttml, LyricFormat.TTML)
        assertEquals(1, parsed.lines.size)
        assertEquals(1000L, parsed.lines[0].startMs)
        assertEquals(3000L, parsed.lines[0].endMs)
        assertEquals(2, parsed.lines[0].words.size)
    }

    /** Apple 的 TTML 几乎只给 span 写 begin：结束时间必须由下一个字 / 行尾补出来。 */
    @Test
    fun `ttml span without end infers end from next span`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
              <p begin="1s" end="4s">
                <span begin="1s">人们</span><span begin="2s">都在</span><span begin="3s">沉醉</span>
              </p>
            </div></body></tt>
        """.trimIndent()
        val line = LyricParsers.parse(ttml, LyricFormat.TTML).lines.single()
        assertEquals(4000L, line.endMs)
        assertEquals(listOf(2000L, 3000L, 4000L), line.words.map { it.endMs })
        // 每个字都要有非零窗口，否则逐字高亮只闪一下。
        val timeline = LyricGraphemeTiming.buildLineGraphemeTimeline(line)
        assertTrue(timeline.all { it.endMs > it.startMs })
    }

    @Test
    fun `ttml paragraph without end infers end from next paragraph`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
              <p begin="1s"><span begin="1s">人们</span><span begin="2s">沉醉</span></p>
              <p begin="5s"><span begin="5s">下一句</span></p>
            </div></body></tt>
        """.trimIndent()
        val parsed = LyricParsers.parse(ttml, LyricFormat.TTML)
        assertEquals(5000L, parsed.lines[0].endMs)
        assertEquals(2000L, parsed.lines[0].words[0].endMs)
        assertEquals(5000L, parsed.lines[0].words[1].endMs)
    }

    /** 只有一个 <p>、且没写 end：行尾跟着最后一个字走，不要凭空多停 5 秒。 */
    @Test
    fun `ttml single paragraph without end uses last span end`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
              <p begin="1s"><span begin="1s" end="1.8s">人们</span><span begin="2s" end="3.2s">沉醉</span></p>
            </div></body></tt>
        """.trimIndent()
        val line = LyricParsers.parse(ttml, LyricFormat.TTML).lines.single()
        assertEquals(3200L, line.endMs)
    }

    /** 同一个 <p> 里混了翻译时，逐字对不上正文就退回整行均分，不能把时间轴切歪。 */
    @Test
    fun `ttml words not matching text fall back to even timing`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
              <p begin="1s" end="3s">原文<span begin="2s">译文</span></p>
            </div></body></tt>
        """.trimIndent()
        val line = LyricParsers.parse(ttml, LyricFormat.TTML).lines.single()
        assertEquals("原文译文", line.text)
        // 词表只覆盖到后半句，对不上正文 → 整行四字均分。
        assertEquals(4, line.words.size)
        assertTrue(line.words.all { it.endMs > it.startMs })
        assertTrue(line.words.last().endMs >= 2500L)
    }


    /** 上游 `normalizeLrcLineHeads`：行首整秒、双括号时间戳与标准写法解析结果一致。 */
    @Test
    fun `lrc line head variants parse the same as standard timestamps`() {
        val standard = LyricParsers.parseLrc("[00:01.00]星灯亮起\n[00:05.125]纸船")
        listOf("[00:01.00]", "[00:01]", "[[00:01.00]]", "[[00:01]]").forEach { tag ->
            val input = "\uFEFF" + tag + "星灯亮起\r\n[00:05.125]纸船"
            assertEquals("格式嗅探失败：$tag", LyricFormat.LRC, LyricFormatDetection.detect(input))
            val parsed = LyricParsers.parseLrc(input)
            assertEquals("时间不一致：$tag", listOf(1000L, 5125L), parsed.lines.map { it.startMs })
            assertEquals("正文不一致：$tag", standard, parsed)
        }
    }

    /** 正文里的时钟不能被当成行首 / 词时间戳；残缺与嵌套括号保持原样。 */
    @Test
    fun `lrc normalization leaves bracketed text and malformed markers alone`() {
        val text = "[00:01.00]at [12:34] or [[12:35]]\n[[00:02]a\n[00:03]]b\n[[[00:04]]]c\n[00:05.]d"
        assertEquals(LyricFormat.LRC, LyricFormatDetection.detect(text))
        val lines = LyricParsers.parseLrc(text).lines
        assertEquals(1, lines.size)
        assertEquals(1000L, lines[0].startMs)
        assertEquals("at [12:34] or [[12:35]]", lines[0].text)
    }

    /** 替代行首同样分出翻译 / 罗马音，增强 LRC 的行首整秒也能识别逐字时间。 */
    @Test
    fun `enhanced lrc recognizes alternate heads and keeps precise word tags`() {
        val text = "[[00:01]]星[00:01.325]灯[00:02.00]\n[00:03]纸船"
        assertEquals(LyricFormat.ENHANCED_LRC, LyricFormatDetection.detect(text))
        val parsed = LyricParsers.parseEnhancedLrc(text)
        assertTrue(parsed.isWordByWord)
        assertEquals(2, parsed.lines.size)
        assertEquals("星灯", parsed.lines[0].text)
        assertEquals(1000L, parsed.lines[0].startMs)
        assertEquals(2, parsed.lines[0].words.size)
        assertEquals(1325L, parsed.lines[0].words[1].startMs)
        assertEquals("纸船", parsed.lines[1].text)
        assertEquals(3000L, parsed.lines[1].startMs)
    }

    @Test
    fun `translation track accepts alternate line heads`() {
        val parsed = LyricParsers.parseLrc(
            "[[00:01]]星灯\n[00:05.37]纸船",
            translation = "[[00:01.00]]星光\n[00:05]小船",
        )
        assertEquals("星光", parsed.lines[0].translation)
        assertEquals("小船", parsed.lines[1].translation)
    }
}
