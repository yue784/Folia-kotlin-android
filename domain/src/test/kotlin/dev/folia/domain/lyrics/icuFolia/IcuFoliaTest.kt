package dev.folia.domain.lyrics.icuFolia

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.hanabi.HanabiWordSegmentation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.text.BreakIterator
import java.util.Locale

/**
 * icu-folia（上游 `utils/lyrics/icuFolia/`）的 Kotlin 移植对照语料验证。
 *
 * 语料来自 folia-major `test/unit/lyrics/icuFolia/corpus.ts` 的 GOLDEN / KNOWN_GAPS，
 * 覆盖中文虚词附着与例外、繁简、粤语、日文文节、其他文字、拉丁连字符、混合脚本与符号。
 */
class IcuFoliaTest {

    /** 语料记法：词片段用 `/` 连接，空白片段省略（上游 `notate`）。 */
    private fun notate(pieces: List<String>): String = pieces.filter { it.trim().isNotEmpty() }.joinToString("/")

    @Before
    fun setUp() {
        IcuFolia.ensureLoaded()
    }

    private fun expectWellFormed(text: String, pieces: List<String>) {
        assertEquals("拼接不等于原文: $text", text, pieces.joinToString(""))
        assertTrue("存在空片段: $text -> $pieces", pieces.all { it.isNotEmpty() })
        pieces.forEach { piece ->
            if (piece.any { it.isWhitespace() }) {
                assertEquals("空白应独立成段: $text -> $pieces", "", piece.trim())
            }
        }
        // 边界不落在字素内部（代理对、组合记号、emoji 序列）。
        val graphemeEnds = HashSet<Int>()
        graphemeEnds.add(0)
        runCatching {
            val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
            iterator.setText(text)
            var cursor = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE) {
                graphemeEnds.add(end)
                cursor = end
                end = iterator.next()
            }
        }
        if (text.isEmpty()) {
            assertEquals(emptyList<String>(), pieces)
            return
        }
        var cursor = 0
        pieces.forEach { piece ->
            cursor += piece.length
            assertTrue("边界切在字素内部: $text @ ${cursor}", graphemeEnds.contains(cursor))
        }
    }

    @Test
    fun `语料 GOLDEN 逐条一致`() {
        val failures = ArrayList<String>()
        GOLDEN_CORPUS.forEach { (text, expected) ->
            val actual = notate(IcuFolia.segment(text)!!)
            if (actual != expected) failures += "$text: 期望 $expected，实际 $actual"
        }
        assertTrue("icu-folia 与上游语料不一致（${failures.size}/${GOLDEN_CORPUS.size}）：\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun `已知差距仍与上游当前输出一致`() {
        KNOWN_GAPS.forEach { gap ->
            val actual = notate(IcuFolia.segment(gap.text)!!)
            assertEquals("已知差距当前输出漂移: ${gap.text}", gap.current, actual)
            assertTrue("已知差距不应意外修好而未晋升 GOLDEN: ${gap.text}", actual != gap.wanted)
        }
    }

    @Test
    fun `语料每一行满足不变量`() {
        GOLDEN_CORPUS.forEach { case ->
            expectWellFormed(case.text, IcuFolia.segment(case.text)!!)
        }
    }

    @Test
    fun `随机拼接语料满足不变量`() {
        var seed = 12345L
        fun next(): Double {
            seed = (seed * 1103515245L + 12345L) % 2147483648L
            return seed.toDouble() / 2147483648.0
        }
        val glue = listOf("", " ", "\u3000", "，", "-", "\t")
        repeat(300) {
            val count = 1 + (next() * 3).toInt().coerceAtMost(2)
            val parts = ArrayList<String>(count)
            repeat(count) {
                parts += GOLDEN_CORPUS[(next() * GOLDEN_CORPUS.size).toInt().coerceAtMost(GOLDEN_CORPUS.size - 1)].text
            }
            val text = parts.joinToString(glue[(next() * glue.size).toInt().coerceAtMost(glue.size - 1)])
            expectWellFormed(text, IcuFolia.segment(text)!!)
        }
    }

    @Test
    fun `BMP 外与异常输入满足不变量`() {
        listOf("\uD842\uDFB7野家で食べた", "\uD842\uDFB7\uD842\uDFB7\uD842\uDFB7", "👨‍👩‍👧 家人", "   ", "。", "a", "中").forEach { text ->
            expectWellFormed(text, IcuFolia.segment(text)!!)
        }
        assertEquals(emptyList<String>(), IcuFolia.segment(""))
    }

    @Test
    fun `无引擎时退回 ICU 加连字符合并`() {
        GOLDEN_CORPUS.forEach { case ->
            expectWellFormed(case.text, IcuFoliaSegmenter.segmentWithIcuFolia(case.text, null))
        }
        assertEquals("rock-and-roll", notate(IcuFoliaSegmenter.segmentWithIcuFolia("rock-and-roll", null)))
    }

    // 每字一切、日文整段不分的假引擎：单独验证规则本身，不受 jieba 词典影响。
    private val perChar = object : IcuFoliaEngines {
        override fun cutChinese(text: String): List<String> = text.map { it.toString() }
        override fun parseJapanese(text: String): List<String> = listOf(text)
    }

    @Test
    fun `虚词贴到前一个词`() {
        assertEquals("走过的/日/子啊", notate(IcuFoliaSegmenter.segmentWithIcuFolia("走过的日子啊", perChar)))
    }

    @Test
    fun `虚词不贴到介词连词`() {
        assertEquals("天/和/地", notate(IcuFoliaSegmenter.segmentWithIcuFolia("天和地", perChar)))
        assertEquals("在/的", notate(IcuFoliaSegmenter.segmentWithIcuFolia("在的", perChar)))
    }

    @Test
    fun `虚词不跨空白或标点附着`() {
        assertEquals("你/的", notate(IcuFoliaSegmenter.segmentWithIcuFolia("你 的", perChar)))
        assertEquals("你/，/的", notate(IcuFoliaSegmenter.segmentWithIcuFolia("你，的", perChar)))
    }

    @Test
    fun `含假名走日文引擎、纯汉字走中文引擎`() {
        val seen = ArrayList<String>()
        val spy = object : IcuFoliaEngines {
            override fun cutChinese(text: String): List<String> {
                seen += "zh:$text"
                return listOf(text)
            }

            override fun parseJapanese(text: String): List<String> {
                seen += "ja:$text"
                return listOf(text)
            }
        }
        IcuFoliaSegmenter.segmentWithIcuFolia("君が好き 我爱你 Baby", spy)
        assertEquals(listOf("ja:君が好き", "zh:我爱你"), seen)
    }

    @Test
    fun `引擎输出拼不回原文时该 run 退回 ICU`() {
        val broken = object : IcuFoliaEngines {
            override fun cutChinese(text: String): List<String> = listOf("不", "对")
            override fun parseJapanese(text: String): List<String> = emptyList()
        }
        listOf("我爱你", "君が好き").forEach { text ->
            assertEquals(
                IcuFoliaSegmenter.segmentWithIcuFolia(text, null),
                IcuFoliaSegmenter.segmentWithIcuFolia(text, broken),
            )
        }
    }

    @Test
    fun `拉丁连字符复合词合并且不跨空白或汉字`() {
        assertEquals("K-pop/and/well-known", notate(IcuFoliaSegmenter.segmentWithIcuFolia("K-pop and well-known", null)))
        assertEquals("nine/-/five", notate(IcuFoliaSegmenter.segmentWithIcuFolia("nine - five", null)))
        assertEquals("爱/-/恨", notate(IcuFoliaSegmenter.segmentWithIcuFolia("爱-恨", perChar)))
    }

    @Test
    fun `bake 把预切写到每行且幂等`() {
        val lyrics = ParsedLyrics(
            lines = listOf(
                ParsedLyricLine(0, 4000, "故事的结局"),
                ParsedLyricLine(4000, 5000, ""),
                ParsedLyricLine(5000, 8000, "Hello"),
            ),
            isWordByWord = false,
        )
        val baked = IcuFolia.bake(lyrics)
        assertEquals(IcuFolia.segment("故事的结局"), baked.lines[0].autoWordSegments)
        assertNull(baked.lines[1].autoWordSegments)
        assertEquals(listOf("Hello"), baked.lines[2].autoWordSegments)
        assertSame("重复 bake 不应替换已有对象", baked, IcuFolia.bake(baked))
    }

    @Test
    fun `bake 保留用户保存的手动分词`() {
        val source = ParsedLyrics(
            lines = listOf(ParsedLyricLine(0, 4000, "故事的结局", wordSegments = listOf("故事", "的结局"))),
            isWordByWord = false,
        )
        val baked = IcuFolia.bake(source)
        assertEquals(listOf("故事", "的结局"), baked.lines[0].wordSegments)
        val line = HanabiLine(start = 0.0, end = 4.0, text = "故事的结局", words = emptyList(), wordSegments = baked.lines[0].wordSegments, autoWordSegments = baked.lines[0].autoWordSegments)
        assertEquals(listOf("故事", "的结局"), HanabiWordSegmentation.segmentLyricWords(line).map { it.text })
    }

    @Test
    fun `HanabiWordSegmentation 自动分词使用 icu-folia`() {
        val text = "我们一起走过的那些日子啊"
        val segments = HanabiWordSegmentation.segmentTextWords(text)
        assertEquals(listOf("我们", "一起", "走过的", "那些", "日子啊"), segments.map { it.text })
        assertEquals(text, segments.joinToString("") { it.text })
        assertEquals(segments.map { it.text }.joinToString("/"), notate(IcuFolia.segment(text)!!).replace("/", "/"))
    }

    @Test
    fun `Hanabi 预切优先级：手动分词高于预切`() {
        val auto = IcuFolia.segment("故事的结局")!!
        val useAuto = HanabiLine(start = 0.0, end = 4.0, text = "故事的结局", words = emptyList(), autoWordSegments = auto)
        assertEquals(auto, HanabiWordSegmentation.segmentLyricWords(useAuto).map { it.text })

        val useManual = HanabiLine(
            start = 0.0,
            end = 4.0,
            text = "故事的结局",
            words = emptyList(),
            wordSegments = listOf("故事", "的结局"),
            autoWordSegments = auto,
        )
        assertEquals(listOf("故事", "的结局"), HanabiWordSegmentation.segmentLyricWords(useManual).map { it.text })
    }

    @Test
    fun `Hanabi 过期预切被忽略`() {
        val stale = HanabiLine(start = 0.0, end = 4.0, text = "故事的结局", words = emptyList(), autoWordSegments = listOf("别的", "歌词"))
        val pieces = HanabiWordSegmentation.segmentLyricWords(stale).map { it.text }
        assertEquals("故事的结局", pieces.joinToString(""))
        assertFalse(pieces == listOf("别的", "歌词"))
    }

    @Test
    fun `Hanabi 预切空白与标点标记为不是词`() {
        val auto = IcuFolia.segment("Baby 我想你，")!!
        val line = HanabiLine(start = 0.0, end = 4.0, text = "Baby 我想你，", words = emptyList(), autoWordSegments = auto)
        val flags = HanabiWordSegmentation.segmentLyricWords(line).map { it.text to it.isWordLike }
        assertTrue(flags.contains(" " to false))
        assertTrue(flags.contains("，" to false))
        assertTrue(flags.contains("Baby" to true))
    }

    @Test
    fun `引擎未就绪时烘焙原样返回并可随后就绪`() {
        IcuFolia.resetForTests()
        try {
            assertFalse(IcuFolia.isReady)
            assertNull(IcuFolia.segment("故事的结局"))
            val source = ParsedLyrics(lines = listOf(ParsedLyricLine(0, 4000, "故事的结局")), isWordByWord = false)
            assertSame(source, IcuFolia.bake(source))

            IcuFolia.ensureLoaded()
            assertTrue(IcuFolia.isReady)
            val baked = IcuFolia.bake(source)
            assertNotSame(source, baked)
            assertNotNull(baked.lines[0].autoWordSegments)
        } finally {
            IcuFolia.ensureLoaded()
        }
    }
}
