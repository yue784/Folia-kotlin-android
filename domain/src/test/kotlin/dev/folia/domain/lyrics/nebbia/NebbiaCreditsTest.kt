package dev.folia.domain.lyrics.nebbia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 片尾不该依赖歌词。
 *
 * 雾笺曾把「有歌词」当成渲染前提：歌词还在加载或加载失败时整条链路直接返回，
 * 玻璃上什么都不写，看起来像渲染坏了。曲名与歌手本来就不需要歌词。
 */
class NebbiaCreditsTest {

    private fun line(t: Double, end: Double, text: String) = NebbiaSourceLine(
        chars = NebbiaChars.splitGraphemes(text).mapIndexed { i, ch -> NebbiaChar(ch, t + i * 0.1, 0.5) },
        words = emptyList(),
        t = t,
        end = end,
        next = Double.POSITIVE_INFINITY,
    )

    @Test
    fun `没有歌词也能接上曲名与歌手`() {
        val out = NebbiaCredits.appendNebbiaCredits(emptyList(), "夏虫", "洛天依")

        assertEquals(2, out.size)
        assertEquals("title", out[0].credits)
        assertEquals("artist", out[1].credits)
        // 没有歌词时从零起算，CREDITS_DELAY 之后开始写。
        assertEquals(NebbiaCredits.CREDITS_DELAY, out[0].t, 1e-9)
        assertTrue("曲名要有字", out[0].chars.isNotEmpty())
        assertTrue("歌手要排在曲名之后", out[1].t > out[0].t)
    }

    @Test
    fun `有歌词时片尾接在最后一句唱完之后`() {
        val source = listOf(line(1.0, 5.0, "雨落在车窗上"), line(6.0, 11.0, "一笔一笔写成你"))
        val out = NebbiaCredits.appendNebbiaCredits(source, "夏虫", "洛天依")

        assertEquals(4, out.size)
        assertEquals(11.0 + NebbiaCredits.CREDITS_DELAY, out[2].t, 1e-9)
        // 最后一句的 next 要收窄到片尾开始，避免它以为后面还有一句而多留。
        assertEquals(out[2].t, out[1].next, 1e-9)
    }

    @Test
    fun `没有曲名时什么都不加`() {
        assertTrue(NebbiaCredits.appendNebbiaCredits(emptyList(), "", "洛天依").isEmpty())
        assertTrue(NebbiaCredits.appendNebbiaCredits(emptyList(), null, null).isEmpty())
    }
}
