package dev.folia.domain.lyrics

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 字素时间轴 / 行渲染提示 / TTML songPart 的单测。
 * 期望值全部按上游 `graphemeTiming.ts` / `renderHints.ts` / `ttmlConversion.ts` 手算。
 */
class GraphemeTimingTest {

    private fun word(text: String, startMs: Long, endMs: Long) = ParsedLyricWord(text, startMs, endMs)

    // ---- buildLineGraphemeTimeline：无词表 → 整行均分 ----

    @Test
    fun `no words falls back to even distribution`() {
        val line = ParsedLyricLine(startMs = 1_000, endMs = 3_000, text = "abcd")
        val timeline = LyricGraphemeTiming.buildLineGraphemeTimeline(line)
        assertEquals(4, timeline.size)
        assertEquals(1_000L, timeline[0].startMs)
        // 末字恰在行尾结束（buildEvenGraphemeTimings 的边界分支）
        assertEquals(3_000L, timeline[3].endMs)
        // 中间字均分：每字 500ms
        assertEquals(1_500L, timeline[1].startMs)
        assertEquals(2_000L, timeline[2].startMs)
    }

    // ---- buildLineGraphemeTimeline：有词表 → 词匹配回映射 ----

    @Test
    fun `words map back onto full text with word-internal even split`() {
        // "你好世界"，词表把前两个词各占一半：你好 [1000,2000)，世界 [2000,3000)
        val line = ParsedLyricLine(
            startMs = 1_000,
            endMs = 3_000,
            text = "你好世界",
            words = listOf(word("你好", 1_000, 2_000), word("世界", 2_000, 3_000)),
        )
        val timeline = LyricGraphemeTiming.buildLineGraphemeTimeline(line)
        assertEquals(listOf("你", "好", "世", "界"), timeline.map { it.char })
        // 词内均分：每字 500ms
        assertEquals(1_000L, timeline[0].startMs)
        assertEquals(1_500L, timeline[0].endMs)
        assertEquals(1_500L, timeline[1].startMs)
        assertEquals(2_000L, timeline[1].endMs)
        assertEquals(2_500L, timeline[3].startMs)
        assertEquals(3_000L, timeline[3].endMs)
        assertEquals(0, timeline[0].wordIndex)
    }

    @Test
    fun `gap graphemes get zero-length windows at word start`() {
        // 词表文本与展示文本之间有空格：你 好（空格不在词里）
        val line = ParsedLyricLine(
            startMs = 1_000,
            endMs = 3_000,
            text = "你 好",
            words = listOf(word("你", 1_000, 1_500), word("好", 1_500, 3_000)),
        )
        val timeline = LyricGraphemeTiming.buildLineGraphemeTimeline(line)
        assertEquals(3, timeline.size)
        // 空格字素：零时长窗口挂在后一个词的起点上（graphemeTiming.ts:109-115）
        assertEquals(" ", timeline[1].char)
        assertEquals(1_500L, timeline[1].startMs)
        assertEquals(1_500L, timeline[1].endMs)
    }

    // ---- adjustCladdaghTimeline：零时长段按 60ms/字借时平滑 ----

    @Test
    fun `claddagh adjust splits gap window smoothly`() {
        val line = ParsedLyricLine(
            startMs = 0,
            endMs = 1_000,
            text = "你 好",
            words = listOf(word("你", 0, 500), word("好", 500, 1_000)),
        )
        val raw = LyricGraphemeTiming.buildLineGraphemeTimeline(line)
        val adjusted = LyricGraphemeTiming.adjustCladdaghTimeline(raw, line.startMs, line.endMs)
        assertEquals(3, adjusted.size)
        // 借时后空格窗口 [470, 560-30)：段起点随前一字的窗口提前 30ms（上游行为）
        assertEquals(60L, adjusted[1].endMs - adjusted[1].startMs)
        assertEquals(470L, adjusted[1].startMs)
        // 两侧已计时的字素窗口各被偷走 30ms（deficit 60 对半）
        assertEquals(470L, adjusted[0].endMs)
        assertEquals(530L, adjusted[2].startMs)
        // 单调不回退
        for (i in 1 until adjusted.size) {
            assertTrue(adjusted[i].startMs >= adjusted[i - 1].startMs)
        }
    }

    // ---- buildLineRenderHints（renderHints.ts 阈值）----

    @Test
    fun `render hints thresholds`() {
        // micro：rawDuration < 100ms → none/instant，renderEnd = max(end, start+67) = max(90,67) = 90
        val micro = LyricGraphemeTiming.buildLineRenderHints(0, 90)
        assertEquals(LyricGraphemeTiming.TimingClass.MICRO, micro.timingClass)
        assertEquals(LyricGraphemeTiming.LineTransitionMode.NONE, micro.lineTransitionMode)
        assertEquals(LyricGraphemeTiming.WordRevealMode.INSTANT, micro.wordRevealMode)
        assertEquals(90L, micro.renderEndMs)

        // short：100..180ms → fast/fast；enter=clamp(120*0.45,45,60)=54? rawDuration=150 →
        // dur=max(150,120)=150, enter=clamp(67.5,45,60)=60, exit=clamp(33,30,40)=33, hold=30
        // linePassStart = 150+30=180；exitStart = max(0+60+10, 180, 150-33)=180；renderEnd=max(150,213)=213
        val short = LyricGraphemeTiming.buildLineRenderHints(0, 150)
        assertEquals(LyricGraphemeTiming.TimingClass.SHORT, short.timingClass)
        assertEquals(LyricGraphemeTiming.LineTransitionMode.FAST, short.lineTransitionMode)
        assertEquals(213L, short.renderEndMs)

        // normal：dur=3000ms → enter=min(420,max(220,1020))=420, exit=min(320,max(180,540))=320, hold=60
        // linePassStart=3000+60=3060；exitStart=max(3060, 3000-320)=3060；renderEnd=3060+320=3380
        val normal = LyricGraphemeTiming.buildLineRenderHints(0, 3_000)
        assertEquals(LyricGraphemeTiming.TimingClass.NORMAL, normal.timingClass)
        assertEquals(LyricGraphemeTiming.LineTransitionMode.NORMAL, normal.lineTransitionMode)
        assertEquals(3_380L, normal.renderEndMs)
    }

    @Test
    fun `render hints use last word end when provided`() {
        // 行尾 3000 但最后一词 2500 结束：linePassStart=2560 < end-exit=2680，
        // exitStart=2680，renderEnd = max(3000, 2680+320=3000) = 3000（退场窗口没超出行尾）
        val hints = LyricGraphemeTiming.buildLineRenderHints(0, 3_000, lastWordEndMs = 2_500)
        assertEquals(3_000L, hints.renderEndMs)
    }

    // ---- TTML songPart → isChorus ----

    @Test
    fun `ttml songPart chorus marks isChorus`() {
        val ttml = """
            <?xml version="1.0" encoding="utf-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyrics-ttml-internal/2015/1.4">
              <body><div>
                <p begin="1000ms" end="3000ms" itunes:songPart="chorus">副歌一行</p>
                <p begin="3000ms" end="5000ms">主歌一行</p>
              </div></body>
            </tt>
        """.trimIndent()
        val parsed = TtmlLyricParser.parse(ttml)
        assertEquals(2, parsed.lines.size)
        assertNotNull(parsed.lines[0].songPart)
        assertTrue(parsed.lines[0].isChorus)
        assertFalse(parsed.lines[1].isChorus)
    }

    // ---- 回环用的小数下标插值（对称性抽查在 app 侧，这里只保证时间轴单调）----

    @Test
    fun `timeline stays monotonic for qrc-like words`() {
        val line = ParsedLyricLine(
            startMs = 0,
            endMs = 4_000,
            text = "a b c d",
            words = listOf(
                word("a", 0, 1_000),
                word("b", 1_800, 2_200),
                word("c", 2_200, 3_000),
                word("d", 3_800, 4_000),
            ),
        )
        val adjusted = LyricGraphemeTiming.adjustCladdaghTimeline(
            LyricGraphemeTiming.buildLineGraphemeTimeline(line),
            line.startMs,
            line.endMs,
        )
        for (i in 1 until adjusted.size) {
            assertTrue(adjusted[i].startMs >= adjusted[i - 1].startMs - 1)
        }
        // 首尾不出界
        assertTrue(adjusted.first().startMs >= line.startMs - 60)
        assertTrue(abs(adjusted.last().endMs - line.endMs) <= 200)
    }
}
