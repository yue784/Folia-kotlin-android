package dev.folia.domain.lyrics.hanabi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HanabiTextLayoutTest {

    private val text = "夜が明けるまで君"

    private fun glyphs(): List<HanabiTextLayout.LayoutGlyphInput> = text.map {
        HanabiTextLayout.LayoutGlyphInput(
            char = it.toString(),
            advance = 1.0,
            blank = it.isWhitespace(),
            upright = it.code in 0x4E00..0x9FFF,
            word = text.indexOf(it),
        )
    }

    private fun words(): List<HanabiTextLayout.LayoutWordInput> = glyphs().indices.map { index ->
        HanabiTextLayout.LayoutWordInput(index, index + 1, blank = false, space = false, scale = if (index == 0) 1.4 else 1.0)
    }

    @Test
    fun `九种排法都能排出全部字且落在文字区里`() {
        val glyphs = glyphs()
        val words = words()
        for (layout in TextLayout.entries) {
            val placement = HanabiTextLayout.layoutText(
                glyphs,
                words,
                HanabiTextLayout.LayoutParams(
                    layout = layout,
                    regionWidth = 320.0,
                    regionHeight = 220.0,
                    fontPx = 64.0,
                    tilt = 0.0,
                    seed = "hanabi",
                    tracking = 0.02,
                    wordGap = 0.06,
                    lineHeight = 1.16,
                    minAdvance = 1.0,
                    stairStep = 0.04,
                    padding = 0.08,
                ),
            )
            assertEquals("$layout 少排了字", glyphs.size, placement.glyphs.size)
            assertTrue("$layout 没有行", placement.rows.isNotEmpty())
            assertTrue("$layout 宽度越界：${placement.bounds.width}", placement.bounds.width <= 320.0 + 1e-6)
            assertTrue("$layout 高度越界：${placement.bounds.height}", placement.bounds.height <= 220.0 + 1e-6)
            for (glyph in placement.glyphs) {
                assertTrue("$layout 的字不在包围盒内", glyph.x >= placement.bounds.x - 1e-6)
                assertTrue("$layout 的字不在包围盒内", glyph.x <= placement.bounds.x + placement.bounds.width + 1e-6)
                assertTrue("$layout 的字不在包围盒内", glyph.y >= placement.bounds.y - 1e-6)
                assertTrue("$layout 的字不在包围盒内", glyph.y <= placement.bounds.y + placement.bounds.height + 1e-6)
            }
        }
    }

    @Test
    fun `重点词放大、虚词缩小`() {
        val texts = listOf("夜", "が", "明ける", "まで", "君")
        val words = texts.indices.map { index ->
            HanabiTextLayout.LayoutWordInput(index, index + 1, blank = false, space = false, scale = 1.0)
        }
        val scales = HanabiTextLayout.wordScalesWithText(texts, words, emphasis = 1.0, seed = "hanabi")
        // 最长实词是「明ける」，一定放大到 1.8；单字虚词「が」缩小。
        assertTrue("重点词没放大：$scales", scales[2] > 1.5)
        assertTrue("虚词没缩小：$scales", scales[1] < 1.0)
    }

    @Test
    fun `竖排把拉丁字母侧转、中日文直立`() {
        val glyphs = listOf(
            HanabiTextLayout.LayoutGlyphInput("A", 0.62, false, false, 0),
            HanabiTextLayout.LayoutGlyphInput("あ", 1.0, false, true, 1),
        )
        val words = glyphs.indices.map { HanabiTextLayout.LayoutWordInput(it, it + 1, false, false, 1.0) }
        val placement = HanabiTextLayout.layoutText(
            glyphs,
            words,
            HanabiTextLayout.LayoutParams(
                layout = TextLayout.VERTICAL,
                regionWidth = 200.0,
                regionHeight = 400.0,
                fontPx = 48.0,
                tilt = 0.0,
                seed = "hanabi",
                tracking = 0.02,
                wordGap = 0.06,
                lineHeight = 1.16,
                minAdvance = 1.0,
                stairStep = 0.04,
                padding = 0.08,
            ),
        )
        assertTrue("竖排没标记", placement.vertical)
        assertEquals(0.0, placement.glyphs[1].rotation, 1e-6)
        assertTrue("拉丁字母没侧转", kotlin.math.abs(placement.glyphs[0].rotation - Math.PI / 2) < 1e-6)
    }

    @Test
    fun `折行不拆开一个词`() {
        val text = "夜空に光る星たちは遠い夏の夜を照らし続ける"
        val segments = HanabiWordSegmentation.segmentTextWords(text)
        val chars = text.codePoints().toArray().map { String(Character.toChars(it)) }
        assertEquals(text, chars.joinToString(""))
        var cursor = 0
        val glyphWord = IntArray(chars.size) { 0 }
        val words = segments.mapIndexed { index, segment ->
            val length = segment.text.codePointCount(0, segment.text.length)
            for (g in cursor until minOf(cursor + length, chars.size)) glyphWord[g] = index
            cursor += length
            HanabiTextLayout.LayoutWordInput(
                start = cursor - length,
                end = cursor,
                blank = !segment.isWordLike,
                space = segment.text.trim().isEmpty(),
                scale = 1.0,
            )
        }
        val glyphs = chars.mapIndexed { index, char ->
            HanabiTextLayout.LayoutGlyphInput(char, 1.0, char.trim().isEmpty(), true, glyphWord[index])
        }
        val placement = HanabiTextLayout.layoutText(
            glyphs,
            words,
            HanabiTextLayout.LayoutParams(
                layout = TextLayout.CENTER,
                regionWidth = 260.0,
                regionHeight = 320.0,
                fontPx = 44.0,
                tilt = 0.0,
                seed = "hanabi",
                tracking = 0.02,
                wordGap = 0.06,
                lineHeight = 1.16,
                minAdvance = 0.0,
                stairStep = 0.04,
                padding = 0.08,
            ),
        )
        assertTrue("应当折成多行", placement.rows.size > 1)
        // 每个词的字都在同一行（词不会被拆到上下两行）。
        words.forEachIndexed { wordIndex, word ->
            val rows = (word.start until word.end)
                .filter { it < placement.glyphs.size && !placement.glyphs[it].blank }
                .map { placement.glyphs[it].row }
                .distinct()
            assertTrue("词 $wordIndex 被拆到多行：$rows", rows.size <= 1)
        }
    }

    @Test
    fun `排版对同一输入是确定的`() {
        fun run(): List<Double> = HanabiTextLayout.layoutText(
            glyphs(),
            words(),
            HanabiTextLayout.LayoutParams(
                layout = TextLayout.SCATTER,
                regionWidth = 320.0,
                regionHeight = 240.0,
                fontPx = 56.0,
                tilt = 0.0,
                seed = "hanabi",
                tracking = 0.02,
                wordGap = 0.06,
                lineHeight = 1.16,
                minAdvance = 1.0,
                stairStep = 0.04,
                padding = 0.08,
            ),
        ).glyphs.flatMap { listOf(it.x, it.y) }

        assertEquals(run(), run())
    }
}
