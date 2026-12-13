package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.LyricFormat
import dev.folia.domain.lyrics.LyricParsers
import dev.folia.domain.lyrics.hanabi.HanabiCatalog
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiColorMode
import dev.folia.domain.lyrics.hanabi.HanabiProgramCompiler
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.lyrics.hanabi.toHanabiLine
import dev.folia.domain.lyrics.hanabi.toHanabiLines
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归守门：**一行字在屏幕上到底能看清楚多久**。
 *
 * 线上「逐字飞过去、啥都看不见」的链路是：TTML 的 `<span>` 只写 `begin` 不写 `end`
 * → 每个字的时间窗宽度为 0 → 整行的「最后一个字唱完」退化成「最后一个字开始唱」
 * → 时间线把退场提到还没唱完的时候。这里直接按 Apple 风格的 TTML 跑一遍，
 * 断言「整行可见」的时长不短于这一行本身的六成，并且逐字时刻是散开的。
 */
class HanabiTtmlLineWindowTest {

    private val width = 1080.0
    private val height = 2400.0

    private val theme = HanabiColor.ThemeColors(
        primary = 0xFF7AC6FF.toInt(),
        accent = 0xFFFF7A8A.toInt(),
        secondary = 0xFFB39DFF.toInt(),
        background = 0xFF0B0D24.toInt(),
    )

    private val textures = IntArray(HanabiTextures.TEX_COUNT) { it + 1 }

    /** 视频里的那一行：同一个 <p> 里两行，12 个字，span 全部没有 end。 */
    private val ttml = """
        <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
          <p begin="60s" end="61.5s">
            <span begin="60.0s">人</span><span begin="60.125s">们</span><span begin="60.25s">都</span>
            <span begin="60.375s">在</span><span begin="60.5s">沉</span><span begin="60.625s">醉</span>
            <span begin="60.75s">人</span><span begin="60.875s">们</span><span begin="61.0s">都</span>
            <span begin="61.125s">已</span><span begin="61.25s">忘</span><span begin="61.375s">却</span>
          </p>
        </div></body></tt>
    """.trimIndent()

    @Test
    fun `逐字 TTML 的整行可见时长不短于这一行的六成`() {
        val parsed = LyricParsers.parse(ttml, LyricFormat.TTML)
        val parsedLine = parsed.lines.single()
        println("解析：line=[%.2f, %.2f] 词数=%d".format(parsedLine.startMs / 1000.0, parsedLine.endMs / 1000.0, parsedLine.words.size))
        assertTrue("每个字都要有非零时间窗", parsedLine.words.all { it.endMs > it.startMs })

        val line = parsedLine.toHanabiLine()
        val program = HanabiProgramCompiler.compile(parsed.lines.toHanabiLines(), seed = "ttml-window")
        val paragraphIndex = program.paragraphs.indexOfFirst { p -> p.shots.any { !it.isBridge } }
        val paragraph = program.paragraphs[paragraphIndex]
        val shotIndex = paragraph.shots.indexOfFirst { !it.isBridge }
        val shot = paragraph.shots[shotIndex]
        println("镜头：%s [%.2f, %.2f]".format(shot.id, shot.startTime, shot.endTime))

        val scene = HanabiScene.build(
            program, paragraphIndex,
            width, height, theme, HanabiTuning(), textures, 1.0,
        )
        val timing = scene.timeline.shots[shotIndex]
        val words = line.words.filter { it.text.trim().isNotEmpty() }
        val sungStart = words.first().start
        val sungEnd = words.maxOf { it.end }
        println(
            "时间线：enterAt=%.2f exitAt=%.2f exitDur=%.2f 唱=[%.2f, %.2f]".format(
                timing.enterAt, timing.exitAt, timing.exitDuration, sungStart, sungEnd,
            ),
        )
        // 退场不能早于最后一个字唱完。
        assertTrue("退场早于最后一个字唱完", timing.exitAt + 1e-6 >= sungEnd)

        val profile = HanabiCatalog.profileOf("uchiage-kiku")
        val text = HanabiText(
            width = width,
            height = height,
            regionWidth = profile.region.w * width,
            regionHeight = profile.region.h * height,
            spec = profile.text,
            palette = HanabiColor.resolvePalette(profile.palette, theme, HanabiColorMode.MIXED),
            line = line,
            seed = "ttml-window:text",
            enterAt = timing.enterAt,
            exitAt = timing.exitAt,
            exitDuration = timing.exitDuration,
            motion = 1.0,
            blockOpacity = 1.0,
            keyword = null,
            fontScale = 1.0,
        )

        // 逐字时刻必须散开，否则「逐字」就是同时亮。
        val sungTimes = text.anchors(sungStart).filter { !it.blank }.map { it.sungAt }.distinct()
        println("逐字时刻：${sungTimes.size} 个不同值")
        assertTrue("逐字时刻没有散开", sungTimes.size >= 8)

        var firstFull = Double.NaN
        var lastFull = Double.NaN
        var t = timing.enterAt - 0.1
        while (t <= timing.exitAt + timing.exitDuration + 0.1) {
            val visible = text.anchors(t).count { it.alpha > 0.5 && !it.blank }
            if (visible == 12) {
                if (firstFull.isNaN()) firstFull = t
                lastFull = t
            }
            t += 0.02
        }
        val full = if (firstFull.isNaN()) 0.0 else lastFull - firstFull
        val lineSpan = (sungEnd - sungStart).coerceAtLeast(1e-3)
        println("整行可见：%.2fs（占这一行的 %.0f%%）".format(full, full / lineSpan * 100))
        assertTrue("整行可见时间太短：%.2fs".format(full), full >= lineSpan * 0.6)
        assertTrue("整行从头到尾都没凑齐", full > 1e-3)
    }
}
