package dev.folia.domain.lyrics.segmentation

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AI 分词核心逻辑的移植对齐：行边界重建、记录落行、自动触发判定，
 * 以及 AI 服务地址/配置解析（对应上游 `lyricSegmentationPrompt.mjs` / `lyricSegmentationRecord.ts` /
 * `autoLyricSegmentation.ts`）。
 */
class LyricSegmentationTest {

    private fun line(startMs: Long, text: String): ParsedLyricLine =
        ParsedLyricLine(startMs = startMs, endMs = startMs + 3000, text = text)

    // ---- 记录与行 key ----

    @Test
    fun `行 key 用毫秒起点加原文`() {
        assertEquals("1200|把回忆拼好给你", LyricSegmentation.lineKey(1200L, "把回忆拼好给你"))
    }

    @Test
    fun `记录只贴到仍匹配的行上且不改动其他行`() {
        val lyrics = listOf(line(1000, "把回忆拼好给你"), line(4000, "It's unbelievable"))
        val record = LyricSegmentationRecord(
            songKey = "song",
            updatedAt = 1L,
            source = LyricSegmentationSource.AI,
            lines = mapOf("1000|把回忆拼好给你" to listOf("把", "回忆", "拼好", "给", "你")),
        )
        val applied = LyricSegmentation.apply(lyrics, record)
        assertEquals(listOf("把", "回忆", "拼好", "给", "你"), applied[0].wordSegments)
        assertNull(applied[1].wordSegments)
        assertEquals(1, LyricSegmentation.countApplied(lyrics, record))
    }

    @Test
    fun `拼不回原文的边界被忽略且没有命中时返回原列表`() {
        val lyrics = listOf(line(1000, "把回忆拼好给你"))
        val stale = LyricSegmentationRecord(
            songKey = "song",
            updatedAt = 1L,
            source = LyricSegmentationSource.AI,
            lines = mapOf("1000|把回忆拼好给你" to listOf("把", "回忆", "拼好")),
        )
        val applied = LyricSegmentation.apply(lyrics, stale)
        assertSame(lyrics, applied)
        assertEquals(0, LyricSegmentation.countApplied(lyrics, stale))
    }

    @Test
    fun `时间对不上就不命中`() {
        val lyric = line(1000, "把回忆拼好给你")
        val record = LyricSegmentationRecord(
            songKey = "song",
            updatedAt = 1L,
            source = LyricSegmentationSource.AI,
            lines = mapOf("2000|把回忆拼好给你" to listOf("把", "回忆", "拼好", "给", "你")),
        )
        assertNull(LyricSegmentation.boundariesOf(lyric, record))
    }

    // ---- 边界对齐（realignSegmentsToText） ----

    @Test
    fun `边界拼得回原文时原样返回`() {
        val boundaries = listOf("把", "回忆", "拼好", "给", "你")
        assertEquals(boundaries, LyricSegmentationPrompt.realignSegmentsToText(boundaries, "把回忆拼好给你"))
    }

    @Test
    fun `模型规整了空白也能对齐回原文的实际空白`() {
        val text = "It's unbelievable,  isn't it?"
        val boundaries = listOf("It's ", "unbelievable, ", "isn't ", "it?")
        val realigned = LyricSegmentationPrompt.realignSegmentsToText(boundaries, text)
        assertEquals(text, realigned?.joinToString(""))
        // 空白归到后一段的段首：原文里连续两个空格整段落进 "  isn't"。
        assertEquals(listOf("It's", " unbelievable,", "  isn't", " it?"), realigned)
    }

    @Test
    fun `纯空白段被跳过且全角空格归到后一段`() {
        val text = "夜空　に光る"
        val realigned = LyricSegmentationPrompt.realignSegmentsToText(listOf("夜空", "に光る"), text)
        assertEquals(text, realigned?.joinToString(""))
        assertEquals(listOf("夜空", "　に光る"), realigned)
        // 边界本身已经拼得回原文时原样返回（含空白段）。
        val asIs = listOf("夜空", "　", "に光る")
        assertEquals(asIs, LyricSegmentationPrompt.realignSegmentsToText(asIs, text))
    }

    @Test
    fun `内容真的对不上时返回 null`() {
        assertNull(LyricSegmentationPrompt.realignSegmentsToText(listOf("把", "回忆", "给", "你"), "把回忆拼好给你"))
        assertNull(LyricSegmentationPrompt.realignSegmentsToText(listOf(" ", "  "), "把回忆"))
    }

    // ---- 响应解析（parseSegmentationResponse） ----

    @Test
    fun `正常响应逐行给出边界`() {
        val lines = listOf("把回忆拼好给你", "見えないように")
        val rows = listOf(
            listOf("把", "回忆", "拼好", "给", "你"),
            listOf("見えない", "ように"),
        )
        val parsed = LyricSegmentationPrompt.parseSegmentationResponse(rows, lines)
        assertEquals(rows, parsed.boundaries)
        assertTrue(parsed.rejections.isEmpty())
    }

    @Test
    fun `个别行答错保留为 null 其余行照常生效`() {
        val lines = listOf("把回忆拼好给你", "It's unbelievable")
        val rows = listOf(
            listOf("把", "回忆", "拼好", "给", "你"),
            listOf("It's", "unbelieveable"), // 拼写被改
        )
        val parsed = LyricSegmentationPrompt.parseSegmentationResponse(rows, lines)
        assertEquals(lines[0], parsed.boundaries[0]?.joinToString(""))
        assertNull(parsed.boundaries[1])
        assertEquals(1, parsed.rejections.size)
    }

    @Test
    fun `行不是数组时记 null 与拒绝`() {
        val parsed = LyricSegmentationPrompt.parseSegmentationResponse(
            listOf(null, listOf("a", "b")),
            listOf("x", "ab"),
        )
        assertNull(parsed.boundaries[0])
        assertEquals(listOf("a", "b"), parsed.boundaries[1])
        assertEquals(1, parsed.rejections.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `行数与歌词数不一致时整体失败`() {
        LyricSegmentationPrompt.parseSegmentationResponse(listOf(listOf("a")), listOf("a", "b"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `所有行都答错时整体失败`() {
        LyricSegmentationPrompt.parseSegmentationResponse(listOf(listOf("x")), listOf("y"))
    }

    @Test
    fun `代码围栏被剥掉`() {
        assertEquals("""{"lines":[]}""", LyricSegmentationPrompt.stripCodeFence("```json\n{\"lines\":[]}\n```"))
        assertEquals("""{"lines":[]}""", LyricSegmentationPrompt.stripCodeFence("""{"lines":[]}"""))
    }

    @Test
    fun `编号歌词块把每行加上序号`() {
        assertEquals(
            "Segment these 2 lyric lines.\n\n1. 第一行\n2. 第二行",
            LyricSegmentationPrompt.buildSourcePrompt(listOf("第一行", "第二行")),
        )
    }

    // ---- 自动断句判定 ----

    @Test
    fun `中文与日文歌词会被判定为需要 AI 分词`() {
        assertTrue(AutoLyricSegmentation.hasHanKanaLyrics(listOf(line(0, "把回忆拼好给你"), line(1000, "夜空に光る星"))))
        assertFalse(AutoLyricSegmentation.hasHanKanaLyrics(listOf(line(0, "hello"), line(1000, "world"))))
    }

    @Test
    fun `制作人员署名行不参与中日文判定`() {
        val lines = listOf(
            line(0, "作词 : 某人"),
            line(1000, "作曲 : 某人"),
            line(2000, "Hello"),
            line(3000, "world"),
        )
        assertFalse(AutoLyricSegmentation.hasHanKanaLyrics(lines))
    }

    @Test
    fun `仅一行中文的英文歌不触发自动分词`() {
        val lines = (0..8).map { line(it * 1000L, "english line $it") } +
            line(9000, "一句中文")
        assertFalse(AutoLyricSegmentation.hasHanKanaLyrics(lines))
    }

    @Test
    fun `pickLines 在开关关闭 已有记录 已试过时都返回 null`() {
        val lyrics = ParsedLyrics(
            lines = listOf(line(0, "把回忆拼好给你"), line(1000, "夜空に光る星")),
            isWordByWord = true,
        )
        assertEquals(2, AutoLyricSegmentation.pickLines(true, false, false, lyrics)?.size)
        assertNull(AutoLyricSegmentation.pickLines(false, false, false, lyrics))
        assertNull(AutoLyricSegmentation.pickLines(true, true, false, lyrics))
        assertNull(AutoLyricSegmentation.pickLines(true, false, true, lyrics))
        assertNull(AutoLyricSegmentation.pickLines(true, false, false, null))
    }

    // ---- AI 服务配置与地址 ----

    @Test
    fun `没有密钥视为未配置`() {
        assertNull(AiServiceSettings.configOf(emptyMap()))
        assertNull(AiServiceSettings.configOf(mapOf(AiServiceSettings.API_KEY to "   ")))
    }

    @Test
    fun `地址与模型留空时取默认值`() {
        val config = AiServiceSettings.configOf(mapOf(AiServiceSettings.API_KEY to "sk-test"))
        assertEquals("sk-test", config?.apiKey)
        assertEquals(AiServiceSettings.DEFAULT_API_URL, config?.apiUrl)
        assertEquals(AiServiceSettings.DEFAULT_MODEL, config?.model)
    }

    @Test
    fun `聊天补全地址补全规则`() {
        assertEquals(
            AiServiceSettings.DEFAULT_API_URL,
            AiServiceSettings.normalizeChatCompletionsUrl(""),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiServiceSettings.normalizeChatCompletionsUrl("https://api.openai.com/v1"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiServiceSettings.normalizeChatCompletionsUrl("https://api.openai.com/v1/chat/completions"),
        )
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            AiServiceSettings.normalizeChatCompletionsUrl("https://openrouter.ai/api/v1"),
        )
        assertEquals(
            "http://192.168.1.10:11434/v1/chat/completions",
            AiServiceSettings.normalizeChatCompletionsUrl("http://192.168.1.10:11434/v1"),
        )
    }

    @Test
    fun `手动导入解析 JSON 与纯文本兜底`() {
        val fromJson = LyricSegmentationPrompt.parseSegmentationRowsText(
            "```json\n{\"lines\":[[\"ab\",\"cd\"],[\"ef\"]]}\n```",
            2,
        )
        assertEquals(listOf(listOf("ab", "cd"), listOf("ef")), fromJson)
        val fromPlain = LyricSegmentationPrompt.parseSegmentationRowsText("ab/cd\nef", 2)
        assertEquals(listOf(listOf("ab", "cd"), listOf("ef")), fromPlain)
        assertNull(LyricSegmentationPrompt.parseSegmentationRowsText("ab/cd", 2))
        assertNull(LyricSegmentationPrompt.parseSegmentationRowsText("not json", 2))
    }
}
