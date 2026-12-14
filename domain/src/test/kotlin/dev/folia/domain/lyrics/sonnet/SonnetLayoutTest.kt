package dev.folia.domain.lyrics.sonnet

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.ParsedLyrics
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

class SonnetLayoutTest {

    private fun sample(): SonnetProgram {
        val rows = listOf("有轻狂有人在迷茫", "不会有人总是过得去", "夜色落在窗台上")
        val lines = rows.mapIndexed { row, text ->
            val start = row * 3_000L
            val chars = text.mapIndexed { index, ch ->
                ParsedLyricWord(
                    text = ch.toString(),
                    startMs = start + index * 280L,
                    endMs = start + index * 280L + 280L,
                )
            }
            ParsedLyricLine(startMs = start, endMs = start + 2_400L, text = text, words = chars)
        }
        return SonnetProgramCompiler.compile(ParsedLyrics(lines, isWordByWord = true), "layout")
    }

    @Test
    fun `every shot kind fits portrait and landscape safe area`() {
        val program = sample()
        val shot = program.paragraphs.first().shots.first()
        val cases = listOf(393.0 to 852.0, 852.0 to 393.0, 360.0 to 640.0)
        SonnetShotKind.ALL.forEach { kind ->
            val variant = shot.copy(kind = kind)
            cases.forEach { (width, height) ->
                val placements = SonnetLayout.placements(
                    shot = variant,
                    lines = program.lines,
                    widthDp = width,
                    heightDp = height,
                    tuning = SonnetTuning(),
                )
                assertTrue("no placements $kind ${width}x$height", placements.isNotEmpty())
                placements.filter { it.role != SonnetRole.DECORATION }.forEach { p ->
                    val font = p.fontDp
                    val glyphs = p.segment.glyphs
                    val boxW: Double
                    val boxH: Double
                    if (p.vertical) {
                        boxW = glyphs.maxOfOrNull { SonnetLayout.defaultMeasure(it.char, font) } ?: font
                        boxH = max(1, glyphs.size) * font * 0.9
                    } else {
                        boxW = SonnetLayout.defaultMeasure(p.segment.text, font)
                        boxH = font * 1.2
                    }
                    // 上游 support 会在布局后沿法线偏移最多 0.3em（sonnetTextViewBuilder），
                    // 这是有意保留的呼吸感，不在安全区收放里。
                    val tolerance = max(1.5, p.fontDp * 0.32)
                    assertTrue(
                        "x out of safe area: $kind ${width}x$height role=${p.role} text=${p.segment.text} " +
                            "x=${p.centerX} w=$boxW",
                        abs(p.centerX) + boxW / 2 <= width * 0.48 + tolerance,
                    )
                    assertTrue(
                        "y out of safe area: $kind ${width}x$height role=${p.role} text=${p.segment.text} " +
                            "y=${p.centerY} h=$boxH",
                        abs(p.centerY) + boxH / 2 <= height * 0.46 + tolerance,
                    )
                }
            }
        }
    }

    @Test
    fun `decorations are added for hero shots`() {
        val program = sample()
        val shot = program.paragraphs.first().shots.first().copy(kind = SonnetShotKind.EDITORIAL_COLUMN)
        val placements = SonnetLayout.placements(shot, program.lines, 393.0, 852.0, SonnetTuning())
        assertTrue(placements.any { it.role == SonnetRole.DECORATION })
    }
}
