package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiProgramCompiler
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.lyrics.hanabi.toHanabiLines
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真实歌词链路冒烟：`ParsedLyrics → toHanabiLines → compile → HanabiScene.build`。
 *
 * 线上歌词绝大多数是「只有行时间、没有逐字时间」（words 为空），这和逐字歌词走的分支不同：
 * 分段、切片、逐字时间轴都会回退到按比例分配。任何一处除零 / 空列表索引都会在建场景时抛异常，
 * 而渲染器会把异常吞掉回退成「只有夜空」——在手机上就是一块背景。这里把两种情况都跑一遍。
 */
class HanabiRealLyricsChainTest {

    private val width = 1080.0
    private val height = 2400.0

    private val theme = HanabiColor.ThemeColors(
        primary = 0xFF7AC6FF.toInt(),
        accent = 0xFFFF7A8A.toInt(),
        secondary = 0xFFB39DFF.toInt(),
        background = 0xFF0B0D24.toInt(),
    )

    private val textures = IntArray(HanabiTextures.TEX_COUNT) { it + 1 }

    private fun lineOnlyLyrics(): ParsedLyrics = ParsedLyrics(
        lines = listOf(
            ParsedLyricLine(startMs = 0, endMs = 4000, text = ""),
            ParsedLyricLine(startMs = 4000, endMs = 8000, text = "夜が明けるまで"),
            ParsedLyricLine(startMs = 8000, endMs = 12000, text = "君の声を探して"),
            ParsedLyricLine(startMs = 12000, endMs = 16000, text = ""),
            ParsedLyricLine(startMs = 16000, endMs = 20000, text = "花火が咲いた"),
            ParsedLyricLine(startMs = 20000, endMs = 24000, text = "この瞬間を"),
        ),
        isWordByWord = false,
    )

    @Test
    fun `只有行时间的真实歌词也能编译并建出每一段场景`() {
        val lines = lineOnlyLyrics().lines.toHanabiLines()
        val program = HanabiProgramCompiler.compile(lines, seed = "real", duration = 30.0)
        assertTrue("段落为空", program.paragraphs.isNotEmpty())
        for (index in program.paragraphs.indices) {
            val scene = HanabiScene.build(program, index, width, height, theme, HanabiTuning(), textures, 1.0)
            val paragraph = program.paragraphs[index]
            var time = paragraph.startTime
            while (time <= paragraph.endTime) {
                assertTrue("t=$time rise 非有限", scene.timeline.rise(time).isFinite())
                assertTrue("t=$time spin 非有限", scene.timeline.spin(time).isFinite())
                time += 0.1
            }
            assertTrue("段落 $index 没有镜头", program.paragraphs[index].shots.isNotEmpty())
        }
    }

    @Test
    fun `完全无歌词时也能建出间奏场景`() {
        val program = HanabiProgramCompiler.compile(emptyList(), seed = "real")
        assertTrue(program.instrumental)
        for (index in program.paragraphs.indices) {
            val scene = HanabiScene.build(program, index, width, height, theme, HanabiTuning(), textures, 1.0)
            assertTrue("段落 $index 没有镜头", program.paragraphs[index].shots.isNotEmpty())
            assertTrue(scene.timeline.rise(program.paragraphs[index].startTime).isFinite())
        }
    }

    @Test
    fun `逐字歌词也能编译并建出场景`() {
        val parsed = lineOnlyLyrics()
        val wordByWord = parsed.copy(
            isWordByWord = true,
            lines = parsed.lines.map { line ->
                if (line.text.isEmpty()) line else {
                    val chars = line.text.codePoints().toArray().map { String(Character.toChars(it)) }
                    val step = (line.endMs - line.startMs).toDouble() / chars.size
                    line.copy(
                        words = chars.mapIndexed { i, ch ->
                            dev.folia.domain.lyrics.ParsedLyricWord(
                                ch,
                                (line.startMs + step * i).toLong(),
                                (line.startMs + step * (i + 1)).toLong(),
                            )
                        },
                    )
                }
            },
        )
        val program = HanabiProgramCompiler.compile(wordByWord.lines.toHanabiLines(), seed = "real", duration = 30.0)
        assertTrue(program.paragraphs.isNotEmpty())
        for (index in program.paragraphs.indices) {
            HanabiScene.build(program, index, width, height, theme, HanabiTuning(), textures, 1.0)
        }
    }

    /**
     * 排版落点：关掉运镜与 MG，只留文字，逐时刻扫描。
     *
     * 这条测试守的是「坐标约定」——`HanabiText` 的局部坐标以区域中心为原点，场景矩阵再把它
     * 搬到屏幕。两边任何一边弄错（原点、y 方向、单位），字都会跑到屏幕外，
     * 真机上看起来就只是「一片夜空」。这种情况单靠 build 不抛异常是发现不了的。
     */
    @Test
    fun `有歌词的段落里总会有字落在屏幕内`() {
        val tuning = HanabiTuning(textOnly = true, spin = 0.0, riseSpeed = 0.0, ambient = 0.0, ornamentAmount = 0.0)
        val program = HanabiProgramCompiler.compile(lineOnlyLyrics().lines.toHanabiLines(), seed = "real", duration = 30.0)

        for (index in program.paragraphs.indices) {
            val paragraph = program.paragraphs[index]
            if (paragraph.lines.isEmpty()) continue
            val scene = HanabiScene.build(program, index, width, height, theme, tuning, textures, 1.0)

            var visible = 0
            var onScreen = 0
            var time = paragraph.startTime
            while (time <= paragraph.endTime) {
                for (probe in scene.probe(time)) {
                    visible = maxOf(visible, probe.visibleGlyphs)
                    onScreen = maxOf(onScreen, probe.onScreenGlyphs)
                }
                time += 0.05
            }
            assertTrue("段落 $index 整段没有任何字入场（可见字=0）", visible > 0)
            assertTrue("段落 $index 有字可见，但没有一个字落在 ${width.toInt()}×${height.toInt()} 内", onScreen > 0)
        }
    }

    /**
     * 同一套落点在**默认运镜**下也要成立：上升与旋转会整体位移画面，
     * 但幅度是有限的（`riseSpeed`/`spin` 都在 0..2 之间），不该把刚入场的字甩出屏幕。
     */
    @Test
    fun `默认调参下开场段落也有字在屏幕内`() {
        val tuning = HanabiTuning()
        val program = HanabiProgramCompiler.compile(lineOnlyLyrics().lines.toHanabiLines(), seed = "real", duration = 30.0)
        val paragraph = program.paragraphs.first { it.lines.isNotEmpty() }
        val scene = HanabiScene.build(program, 0, width, height, theme, tuning, textures, 1.0)

        var onScreen = 0
        var time = paragraph.startTime
        while (time <= paragraph.endTime) {
            for (probe in scene.probe(time)) onScreen = maxOf(onScreen, probe.onScreenGlyphs)
            time += 0.05
        }
        assertTrue("默认调参下开场段落没有字落在屏幕内", onScreen > 0)
    }
}
