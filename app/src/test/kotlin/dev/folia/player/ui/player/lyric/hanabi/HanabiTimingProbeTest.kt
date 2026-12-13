package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiProgramCompiler
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.lyrics.hanabi.toHanabiLines
import org.junit.Test

/**
 * 诊断用：把「一行字什么时候入场、什么时候退场、可读多久」打印出来。
 *
 * 线上「逐字飞过去」的表现是：字刚拉成条就被切走。这里把编译层与时间线层的数字摊开，
 * 用来区分「歌词时间本身很短」与「时间线把 enter/exit 挤在一起」。
 */
class HanabiTimingProbeTest {

    private val width = 1080.0
    private val height = 2400.0

    private val theme = HanabiColor.ThemeColors(
        primary = 0xFF7AC6FF.toInt(),
        accent = 0xFFFF7A8A.toInt(),
        secondary = 0xFFB39DFF.toInt(),
        background = 0xFF0B0D24.toInt(),
    )

    private val textures = IntArray(HanabiTextures.TEX_COUNT) { it + 1 }

    /** 一行 6 字、每字 0.25 秒；行与行之间空 0.2 秒。 */
    private fun wordByWord(startMs: Long, text: String): ParsedLyricLine {
        val chars = text.codePoints().toArray().map { String(Character.toChars(it)) }
        val step = 250L
        return ParsedLyricLine(
            startMs = startMs,
            endMs = startMs + step * chars.size,
            text = text,
            words = chars.mapIndexed { index, ch ->
                ParsedLyricWord(ch, startMs + step * index, startMs + step * (index + 1))
            },
        )
    }

    @Test
    fun `打印逐字歌词的入场退场时序`() {
        val lyrics = listOf(
            wordByWord(60_000, "人们都在沉醉"),
            wordByWord(61_700, "人们都已忘却"),
            wordByWord(63_400, "夜色落进眼里"),
            wordByWord(65_100, "谁还记得从前"),
        )
        val program = HanabiProgramCompiler.compile(lyrics.toHanabiLines(), seed = "probe", duration = 90.0)
        println("=== 段落 ${program.paragraphs.size} ===")
        program.paragraphs.forEach { paragraph ->
            println("段 ${paragraph.index} [%.2f, %.2f] kind=${paragraph.kind} shots=${paragraph.shots.size}".format(paragraph.startTime, paragraph.endTime))
            paragraph.shots.forEach { shot ->
                println(
                    "  shot %s [%.2f, %.2f] bridge=%s slices=%s".format(
                        shot.id, shot.startTime, shot.endTime, shot.isBridge,
                        shot.slices.joinToString { "${it.lineIndex}:${it.startOffset}..${it.endOffset}" }.ifEmpty { "-" },
                    ),
                )
            }
        }
        program.paragraphs.forEach { paragraph ->
            if (paragraph.shots.none { !it.isBridge }) return@forEach
            val scene = HanabiScene.build(program, paragraph.index, width, height, theme, HanabiTuning(), textures, 1.0)
            println("=== 段 ${paragraph.index} 时序 ===")
            paragraph.shots.forEachIndexed { index, shot ->
                val timing = scene.timeline.shots.getOrNull(index) ?: return@forEachIndexed
                val line = shot.slices.firstOrNull()?.let { slice ->
                    paragraph.lines.getOrNull(slice.lineIndex)?.let {
                        HanabiProgramCompiler.sliceLine(it, slice.startOffset, slice.endOffset)
                    }
                }
                val words = line?.words?.filter { it.text.trim().isNotEmpty() }.orEmpty()
                val sungStart = words.firstOrNull()?.start ?: Double.NaN
                val sungEnd = words.maxOfOrNull { it.end } ?: Double.NaN
                println(
                    "  %s [%.2f, %.2f] enter=%.2f exit=%.2f exitDur=%.2f 唱完=%.2f 停留=%.2fs".format(
                        shot.id, timing.start, timing.end, timing.enterAt, timing.exitAt, timing.exitDuration,
                        sungEnd, timing.exitAt - sungEnd,
                    ),
                )
                if (sungStart.isFinite() && sungStart < timing.enterAt) println("     ! enter 晚于第一个字：${sungStart - timing.enterAt}")
            }
        }
    }
}
