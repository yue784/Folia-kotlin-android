package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.nebbia.NebbiaGlyphMath.Pt
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 雾笺场景层的规格验收：出现节奏、让位、片尾。
 *
 * 断言全部对应上游 `nebbiaScene.ts` / `nebbiaCredits.ts` 的公式，不依赖画面：
 *  - 起雾时刻 = `min(next, end + 6) + hold`；
 *  - 书写不早于开唱，整句一个速度系数，写完不越过 `max(next, end)`（除非触到 0.3 的下限）；
 *  - 让位时刻 = `max(next, 写完 + 0.3 + 0.6)`；
 *  - 片尾曲名接在最后一句唱完 2.5 秒后，歌手再等曲名写完。
 */
class NebbiaSceneTest {

    private val params = NebbiaSceneParams(layouts = listOf(NebbiaLayouts.LINES2))

    // ---- 时刻公式 ----

    @Test
    fun `起雾在下一句开始后保持 hold 秒，最多等 6 秒`() {
        // 下一句紧接着来：跟 next 走。
        assertEquals(6.2, NebbiaScene.fogStartOf(end = 3.0, next = 5.0, hold = 1.2), 1e-9)
        // 下一句很远：最多等唱完 6 秒。
        assertEquals(10.2, NebbiaScene.fogStartOf(end = 3.0, next = 30.0, hold = 1.2), 1e-9)
        // 最后一句 next 为无穷：同样封顶 6 秒。
        assertEquals(
            10.2,
            NebbiaScene.fogStartOf(end = 3.0, next = Double.POSITIVE_INFINITY, hold = 1.2),
            1e-9,
        )
    }

    @Test
    fun `自然书写时间按总弧长和笔画数算`() {
        val g = twoStrokeGlyph() // 两笔，总长 2.0 em
        assertEquals(0.62, NebbiaScene.naturalWriteTime(g, 1.0), 1e-9)
        assertEquals(0.31, NebbiaScene.naturalWriteTime(g, 2.0), 1e-9)
    }

    @Test
    fun `让位时刻取下一句开始与读完留白中较晚的`() {
        val line = laid(oneLine("我会在你身边", 0.0, 2.5, 3.0), 1080.0, 2400.0)[0]
        val written = NebbiaScene.writtenAt(line)
        assertTrue("写完时刻应晚于开唱", written > line.t)
        assertEquals(
            maxOf(3.0, written + 0.3 + 0.6),
            NebbiaScene.yieldMoment(3.0, line),
            1e-9,
        )
        // 下一句来得很早，仍然要等这句读完再留 0.9 秒。
        assertEquals(written + 0.9, NebbiaScene.yieldMoment(0.0, line), 1e-9)
    }

    // ---- 书写节奏 ----

    @Test
    fun `逐字书写不早于开唱且顺序不倒退`() {
        val laid = laid(oneLine("我会在你身边", 0.0, 2.5, 3.0), 1080.0, 2400.0)[0]
        val chars = laid.chars.filter { it.glyph != null }
        assertEquals(6, chars.size)
        var prevStart = Double.NEGATIVE_INFINITY
        for (c in chars) {
            assertTrue("第 ${c.ch} 字在开唱前就开写：${c.wt} < ${c.t}", c.wt >= c.t - 1e-9)
            assertTrue("书写顺序倒退：${c.ch} 在 $prevStart 之前", c.wt >= prevStart - 1e-9)
            assertTrue("书写时长非正：${c.ch} wd=${c.wd}", c.wd > 0.0)
            prevStart = c.wt
        }
    }

    @Test
    fun `整句共用一个速度系数，写完不越过该句结束`() {
        val laid = laid(oneLine("我会在你身边", 0.0, 2.5, 3.0), 1080.0, 2400.0)[0]
        val chars = laid.chars.filter { it.glyph != null }
        val k = chars[0].wd / NebbiaScene.naturalWriteTime(chars[0].glyph!!, 1.0)
        assertTrue("速度系数应在 [0.3, 1]：$k", k in 0.3 - 1e-9..1.0 + 1e-9)
        for (c in chars) {
            assertEquals(
                "第 ${c.ch} 字没有共用系数",
                NebbiaScene.naturalWriteTime(c.glyph!!, 1.0) * k,
                c.wd,
                1e-9,
            )
        }
        val lastStart = chars.last().wt
        assertTrue(
            "整句写到 $lastStart+${chars.last().wd}，越过了 3.0 秒",
            lastStart + chars.last().wd <= 3.0 + 1e-6,
        )
    }

    @Test
    fun `慢慢显现的字按字长给时长`() {
        // 只允许 fade：所有字走显现，时长 clamp(d*3, 0.35, 1.2)。
        val source = oneLine("雨", 0.0, 0.2, Double.POSITIVE_INFINITY)
        val laid = laid(source, 1080.0, 2400.0, params.copy(appear = listOf("fade")))[0]
        val c = laid.chars.first { it.glyph != null }
        assertEquals(0.6, c.appearDur, 1e-9)
        // 显现的字不按「手指书写」画，但速度系数照样算好（渲染层按 appearDur > 0 走另一条路）。
        assertTrue(c.wd > 0.0)
        assertEquals(laid.t, c.wt, 1e-9)
    }

    @Test
    fun `同一输入两次排布逐字段相同`() {
        val source = oneLine("雨落在车窗上", 0.0, 3.0, Double.POSITIVE_INFINITY)
        val a = laid(source, 1080.0, 2400.0)[0]
        val b = laid(source, 1080.0, 2400.0)[0]
        assertEquals(a.chars.size, b.chars.size)
        for (i in a.chars.indices) {
            val ca = a.chars[i]
            val cb = b.chars[i]
            assertEquals(ca.x, cb.x, 0.0)
            assertEquals(ca.y, cb.y, 0.0)
            assertEquals(ca.s, cb.s, 0.0)
            assertEquals(ca.rot, cb.rot, 0.0)
            assertEquals(ca.wt, cb.wt, 0.0)
            assertEquals(ca.wd, cb.wd, 0.0)
            assertEquals(ca.beads, cb.beads)
            assertEquals(ca.drips, cb.drips)
            assertEquals(ca.ends, cb.ends)
        }
        assertEquals(a.fogAt, b.fogAt, 0.0)
        assertEquals(a.yieldAt, b.yieldAt, 0.0)
    }

    // ---- 让位 ----

    @Test
    fun `让位系数从 1 平滑降到 0`() {
        val line = laid(oneLine("我会在你身边", 0.0, 2.5, 3.0), 1080.0, 2400.0)[0]
        line.yieldAt = 10.0
        line.breathAt = Double.POSITIVE_INFINITY
        assertEquals(1.0, NebbiaScene.yieldFactor(line, 9.0), 1e-9) // 9.4 之前还是完整的
        // 让位从 yieldAt 前 0.6 秒起、用 1 秒降完，所以 10.4 起彻底没有。
        assertEquals(0.0, NebbiaScene.yieldFactor(line, 10.4), 1e-9)
        assertEquals(0.0, NebbiaScene.yieldFactor(line, 10.5), 1e-9)
        val mid = NebbiaScene.yieldFactor(line, 9.7)
        assertTrue("中途应在 0..1 之间：$mid", mid > 0.0 && mid < 1.0)
        // 单调不增。
        var prev = 1.0
        var t = 8.8
        while (t <= 10.2) {
            val v = NebbiaScene.yieldFactor(line, t)
            assertTrue("让位系数在 $t 反弹：$prev -> $v", v <= prev + 1e-12)
            prev = v
            t += 0.02
        }
    }

    @Test
    fun `哈气盖掉的句子在遮罩上留一成印子`() {
        val line = laid(oneLine("我会在你身边", 0.0, 2.5, 3.0), 1080.0, 2400.0)[0]
        line.yieldAt = 10.0
        line.breathAt = 9.0
        line.breathDur = 0.7
        // 哈气路径下遮罩最少留 BREATH_GHOST。
        assertEquals(NebbiaScene.BREATH_GHOST, NebbiaScene.yieldMask(line, 12.0), 1e-9)
        assertTrue(NebbiaScene.yieldMask(line, 9.0) > NebbiaScene.BREATH_GHOST)
    }

    @Test
    fun `起雾不会早于该句的起雾时刻`() {
        val laid = laid(oneLine("雨落在车窗上", 0.0, 3.0, 5.0), 1080.0, 2400.0)
        for (line in laid) {
            assertTrue("fogAt=${line.fogAt} 早于起雾时刻", line.fogAt >= 5.0 - 1e-9)
        }
    }

    // ---- 片尾 ----

    @Test
    fun `曲名接在最后一句唱完 2_5 秒后，歌手再等曲名写完`() {
        val source = listOf(
            NebbiaSourceLine(
                chars = listOf(NebbiaChar("雨", 8.0, 1.0), NebbiaChar("夜", 9.0, 1.0)),
                words = listOf(listOf(0, 1)),
                t = 8.0,
                end = 10.0,
                next = Double.POSITIVE_INFINITY,
            ),
        )
        val out = NebbiaCredits.appendNebbiaCredits(source, "  雨夜  ", "歌手")
        assertEquals(3, out.size)
        assertEquals("最后一句的 next 要指向片尾", 12.5, out[0].next, 1e-9)
        assertEquals("title", out[1].credits)
        assertEquals(12.5, out[1].t, 1e-9)
        assertEquals("雨夜", out[1].chars.joinToString("") { it.ch })
        assertEquals("artist", out[2].credits)
        assertTrue("歌手要排在曲名唱完之后：${out[2].t} vs ${out[1].end}", out[2].t > out[1].end)
    }

    @Test
    fun `没有曲名时不加片尾，没有歌词时仍加片尾`() {
        val source = listOf(
            NebbiaSourceLine(
                chars = listOf(NebbiaChar("雨", 0.0, 1.0)),
                words = listOf(listOf(0)),
                t = 0.0,
                end = 1.0,
                next = Double.POSITIVE_INFINITY,
            ),
        )
        assertEquals(source, NebbiaCredits.appendNebbiaCredits(source, "   ", "歌手"))
        assertEquals(source, NebbiaCredits.appendNebbiaCredits(source, null, null))
        // 空歌词也要接片尾：曲名与歌手不依赖歌词，否则歌词加载中就是一片空窗。
        val credits = NebbiaCredits.appendNebbiaCredits(emptyList(), "雨夜", null)
        assertEquals(1, credits.size)
        assertEquals("title", credits[0].credits)
    }

    @Test
    fun `片尾曲名唱完歌手才动笔，且片尾不起雾`() {
        val source = NebbiaCredits.appendNebbiaCredits(
            oneLine("雨落在车窗上", 0.0, 3.0, Double.POSITIVE_INFINITY),
            "雨夜",
            "歌手",
        )
        val laid = laid(source, 1080.0, 2400.0)
        val title = laid[1]
        val artist = laid[2]

        val titleLast = title.chars.filter { it.glyph != null }.last()
        val artistFirst = artist.chars.first { it.glyph != null }
        assertTrue(
            "歌手在曲名写完前就开写：${artistFirst.wt} < ${titleLast.wt + titleLast.wd + 0.4}",
            artistFirst.wt >= titleLast.wt + titleLast.wd + 0.4 - 1e-9,
        )
        assertEquals("片尾不该起雾", Double.POSITIVE_INFINITY, title.fogAt, 0.0)
        assertEquals("片尾不该起雾", Double.POSITIVE_INFINITY, artist.fogAt, 0.0)
        assertEquals("片尾不参与让位", Double.POSITIVE_INFINITY, title.yieldAt, 0.0)
    }

    @Test
    fun `字形齐全时每个字都带擦痕珠与收笔珠`() {
        val laid = laid(oneLine("雨落", 0.0, 1.0, Double.POSITIVE_INFINITY), 1080.0, 2400.0)[0]
        for (c in laid.chars) {
            val glyph = c.glyph
            assertNotNull("${c.ch} 应有字形", glyph)
            assertEquals(glyph!!.strokes.size, c.beads.size)
            assertEquals(glyph.strokes.size, c.drips.size)
            assertEquals(glyph.strokes.size, c.ends.size)
            for (beads in c.beads) {
                for (b in beads) {
                    assertTrue("珠半径越界：${b.r}", b.r in 1.6..5.2)
                    assertTrue("珠的弧长越界：${b.s}", b.s in 0.0..Double.MAX_VALUE)
                }
            }
        }
    }

    // ---- fixture ----

    private fun laid(
        source: List<NebbiaSourceLine>,
        w: Double,
        h: Double,
        p: NebbiaSceneParams = params,
    ): List<NebbiaLaidLine> = NebbiaScene.buildNebbiaScene(
        source = source,
        glyphs = NebbiaGlyphSource { twoStrokeGlyph() },
        params = p,
        widthDp = w,
        heightDp = h,
        fontScale = 1.0,
        seed = "test",
        strokes = NebbiaStrokeCount { 2 },
    )

    private fun oneLine(text: String, t: Double, end: Double, next: Double): List<NebbiaSourceLine> {
        val gs = NebbiaChars.splitGraphemes(text)
        val step = (end - t) / gs.size
        val chars = gs.mapIndexed { i, ch -> NebbiaChar(ch, t + i * step, step) }
        return listOf(
            NebbiaSourceLine(
                chars = chars,
                words = listOf(gs.indices.toList()),
                t = t,
                end = end,
                next = next,
            ),
        )
    }

    /** 两笔的正方形缺角，总弧长 2.0 em：用来算自然书写时间的基准。 */
    private fun twoStrokeGlyph(): NebbiaGlyphMath.Glyph = NebbiaGlyphMath.measure(
        listOf(
            listOf(Pt(0.2, 0.2), Pt(0.8, 0.2), Pt(0.8, 0.8)),
            listOf(Pt(0.2, 0.5), Pt(0.2, 0.8), Pt(0.7, 0.8)),
        ),
    )!!
}
