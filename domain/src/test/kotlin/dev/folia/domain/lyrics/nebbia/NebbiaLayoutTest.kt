package dev.folia.domain.lyrics.nebbia

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 雾笺排版层的规格验收。
 *
 * 期望值分两类：
 *  - RNG 是与上游 `visualizerSeedHash.ts` 逐位对齐的参考值（在 Node 里按同一段代码算出），
 *    保证排版抖动在两端完全一致；
 *  - 横竖屏的断言直接对应源码的取值：字号只跟屏高 H 走（`Smin = max(26, H*0.065)`、`Smax = H*0.14`），
 *    所以横屏（H 小）字一定比竖屏小，位置必须落在屏幕内。
 */
class NebbiaLayoutTest {

    // ---- 确定性随机：与上游 JS 逐位一致 ----

    @Test
    fun `FNV-1a 与上游一致`() {
        assertEquals(1335831723L, NebbiaRandom.hashSeed("hello").toLong() and 0xFFFFFFFFL)
        assertEquals(3989415638L, NebbiaRandom.hashSeed("nebbia").toLong() and 0xFFFFFFFFL)
    }

    @Test
    fun `mulberry32 与上游一致`() {
        val next = NebbiaRandom.rng("nebbia")
        assertEquals(0.4089406388811767, next(), 1e-15)
        assertEquals(0.15803840546868742, next(), 1e-15)
        assertEquals(0.3326706048101187, next(), 1e-15)
    }

    @Test
    fun `按元素下标抖动与上游一致`() {
        assertEquals(0.34944310295395553, NebbiaRandom.hash01(123, 0, 7), 1e-15)
    }

    // ---- 逐字序列 ----

    @Test
    fun `逐字时间轴与词分组覆盖所有非空字`() {
        val source = NebbiaChars.buildNebbiaLines(threeLines(), "test")
        assertEquals(3, source.size)

        val first = source[0]
        // 「我会在你身边」= 我/会/在/你/身/边 六个字素。
        assertEquals(6, first.chars.size)
        assertEquals("我", first.chars[0].ch)
        assertEquals(0.0, first.chars[0].t, 1e-9)
        assertEquals(0.5, first.chars[0].d, 1e-9)
        assertEquals(2.5, first.chars[5].t, 1e-9)
        assertEquals(0.5, first.chars[5].d, 1e-9)

        // 每个非空字都落在某个词里，且不重复。
        val covered = first.words.flatten().sorted()
        assertEquals((0 until 6).toList(), covered)
        // 下一句的开始时间来自后一行。
        assertEquals(3.0, first.next, 1e-9)
        assertEquals(Double.POSITIVE_INFINITY, source[2].next, 0.0)
    }

    // ---- 横竖屏 ----

    @Test
    fun `横屏字号整体小于竖屏（字号只跟屏高走）`() {
        val source = NebbiaChars.buildNebbiaLines(threeLines(), "test")
        val portrait = layout(source, 1080.0, 2400.0)
        val landscape = layout(source, 2400.0, 1080.0)

        val maxPortrait = portrait.flatten().maxOf { it.s }
        val maxLandscape = landscape.flatten().maxOf { it.s }
        assertTrue(
            "竖屏最大字号 $maxPortrait 应大于横屏 $maxLandscape（Smax 按 H 取）",
            maxPortrait > maxLandscape,
        )
    }

    @Test
    fun `所有字中心都落在屏幕内`() {
        val source = NebbiaChars.buildNebbiaLines(threeLines(), "test")
        for ((w, h) in listOf(1080.0 to 2400.0, 2400.0 to 1080.0, 1080.0 to 1080.0)) {
            val result = layout(source, w, h)
            result.forEachIndexed { li, line ->
                line.forEach { pos ->
                    assertTrue("第 $li 句 x=${pos.x} 越界（W=$w）", pos.x in 0.0..w)
                    assertTrue("第 $li 句 y=${pos.y} 越界（H=$h）", pos.y in 0.0..h)
                    assertTrue("第 $li 句字号 ${pos.s} 非正", pos.s > 0.0)
                }
            }
        }
    }

    @Test
    fun `同一输入两次排版完全一致`() {
        val source = NebbiaChars.buildNebbiaLines(threeLines(), "test")
        val a = layout(source, 1080.0, 2400.0)
        val b = layout(source, 1080.0, 2400.0)
        assertEquals(a.size, b.size)
        for (li in a.indices) {
            for (ci in a[li].indices) {
                assertEquals(a[li][ci].x, b[li][ci].x, 0.0)
                assertEquals(a[li][ci].y, b[li][ci].y, 0.0)
                assertEquals(a[li][ci].s, b[li][ci].s, 0.0)
                assertEquals(a[li][ci].rot, b[li][ci].rot, 0.0)
            }
        }
    }

    @Test
    fun `同一句的字不会被排到同一个点`() {
        val source = NebbiaChars.buildNebbiaLines(threeLines(), "test")
        val result = layout(source, 1080.0, 2400.0)
        result.forEachIndexed { li, line ->
            for (i in line.indices) {
                for (j in i + 1 until line.size) {
                    val same = abs(line[i].x - line[j].x) < 1e-6 && abs(line[i].y - line[j].y) < 1e-6
                    assertTrue("第 $li 句第 $i、$j 个字重合", !same)
                }
            }
        }
    }

    // ---- fixture ----

    private fun layout(source: List<NebbiaSourceLine>, w: Double, h: Double): List<List<NebbiaCharPos>> =
        NebbiaLayout.layoutNebbiaSong(
            lines = source,
            width = w,
            height = h,
            params = NebbiaLayoutParams(),
            strokes = NebbiaStrokeCount.EMPTY,
            visibleUntil = { source[it].end + 0.05 },
            fogAt = { source[it].end },
        )

    /** 三句有词级时间的歌词，覆盖单字词与多字词。 */
    private fun threeLines(): List<ParsedLyricLine> = listOf(
        line(
            0, 3000, "我会在你身边",
            listOf(
                Triple("我", 0L, 500L),
                Triple("会", 500L, 1000L),
                Triple("在", 1000L, 1500L),
                Triple("你", 1500L, 2000L),
                Triple("身边", 2000L, 3000L),
            ),
        ),
        line(
            3000, 7000, "看这城市的灯光",
            listOf(
                Triple("看", 3000L, 3500L),
                Triple("这", 3500L, 4000L),
                Triple("城市", 4000L, 5000L),
                Triple("的", 5000L, 5500L),
                Triple("灯光", 5500L, 7000L),
            ),
        ),
        line(
            7000, 10000, "雨落在车窗上",
            listOf(
                Triple("雨", 7000L, 7600L),
                Triple("落", 7600L, 8200L),
                Triple("在", 8200L, 8800L),
                Triple("车窗", 8800L, 9500L),
                Triple("上", 9500L, 10000L),
            ),
        ),
    )

    private fun line(start: Long, end: Long, text: String, words: List<Triple<String, Long, Long>>): ParsedLyricLine =
        ParsedLyricLine(
            startMs = start,
            endMs = end,
            text = text,
            words = words.map { ParsedLyricWord(it.first, it.second, it.third) },
        )
}
