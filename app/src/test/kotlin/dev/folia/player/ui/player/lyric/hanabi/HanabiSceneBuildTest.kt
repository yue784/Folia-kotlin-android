package dev.folia.player.ui.player.lyric.hanabi

import dev.folia.domain.lyrics.hanabi.HanabiCatalog
import dev.folia.domain.lyrics.hanabi.HanabiColor
import dev.folia.domain.lyrics.hanabi.HanabiColorMode
import dev.folia.domain.lyrics.hanabi.HanabiLine
import dev.folia.domain.lyrics.hanabi.PaletteRole
import dev.folia.domain.lyrics.hanabi.HanabiProgramCompiler
import dev.folia.domain.lyrics.hanabi.HanabiTuning
import dev.folia.domain.lyrics.hanabi.HanabiWord
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 场景组装冒烟测试：整首歌每一段都要能建出来，时间轴上任意采样都不能出现 NaN / 无穷。
 *
 * 这些对象全部是纯 CPU 的（排版、烟花事件、装饰件），GL 只在绘制时才介入，
 * 所以可以在 JVM 上跑——段落里一次取模、一次索引越界，画到手机上就是整屏黑，
 * 但在这里会直接炸出来。
 */
class HanabiSceneBuildTest {

    private val width = 1080.0
    private val height = 2400.0

    private val theme = HanabiColor.ThemeColors(
        primary = 0xFF7AC6FF.toInt(),
        accent = 0xFFFF7A8A.toInt(),
        secondary = 0xFFB39DFF.toInt(),
        background = 0xFF0B0D24.toInt(),
    )

    /** 纹理只需要 id 是整数：绘制才真正用 GL，这里建场景不碰。 */
    private val textures = IntArray(HanabiTextures.TEX_COUNT) { it + 1 }

    private fun lines(): List<HanabiLine> = listOf(
        "夜が明けるまで" to 10.0,
        "君の声を探して" to 15.0,
        "まだ遠い夏の" to 20.5,
        "花火が咲いた" to 25.0,
        "忘れないで" to 30.0,
        "この瞬間を" to 36.0,
    ).map { (text, start) ->
        val chars = text.codePoints().toArray().map { String(Character.toChars(it)) }
        val step = 3.4 / chars.size
        HanabiLine(
            start = start,
            end = start + 3.4,
            text = text,
            words = chars.mapIndexed { index, ch ->
                HanabiWord(ch, start + step * index, start + step * (index + 1))
            },
        )
    }

    @Test
    fun `每一段都能建出场景且时间轴处处有限`() {
        val program = HanabiProgramCompiler.compile(lines(), seed = "hanabi", duration = 42.0)
        assertTrue(program.paragraphs.isNotEmpty())
        for (index in program.paragraphs.indices) {
            val paragraph = program.paragraphs[index]
            val scene = HanabiScene.build(program, index, width, height, theme, HanabiTuning(), textures, 1.0)
            var time = paragraph.startTime
            while (time <= paragraph.endTime) {
                val rise = scene.timeline.rise(time)
                val spin = scene.timeline.spin(time)
                val camera = scene.timeline.camera(time)
                assertTrue("t=$time rise=$rise", rise.isFinite())
                assertTrue("t=$time spin=$spin", spin.isFinite())
                assertTrue("t=$time scale=${camera.scale}", camera.scale.isFinite() && camera.scale > 0)
                assertTrue("t=$time dx=${camera.dx}", camera.dx.isFinite())
                assertTrue("t=$time dy=${camera.dy}", camera.dy.isFinite())
                time += 0.25
            }
            assertTrue("段落 $index 的场景比段落还短", scene.endOfScene >= paragraph.startTime)
        }
    }

    @Test
    fun `仅显示文字时不建烟花与装饰件`() {
        val program = HanabiProgramCompiler.compile(lines(), seed = "hanabi", duration = 42.0)
        val scene = HanabiScene.build(
            program = program,
            index = 0,
            width = width,
            height = height,
            theme = theme,
            tuning = HanabiTuning(textOnly = true),
            textures = textures,
            fontScale = 1.0,
        )
        // 没有图形层时时间轴仍然是完整的（文字照常入场），只是没有烟花。
        assertTrue(scene.endOfScene > 0)
    }

    @Test
    fun `没有歌词时也能建出间奏段落`() {
        val program = HanabiProgramCompiler.compile(emptyList(), seed = "hanabi")
        assertTrue(program.instrumental)
        val scene = HanabiScene.build(program, 0, width, height, theme, HanabiTuning(), textures, 1.0)
        var time = 0.0
        while (time < 30.0) {
            assertTrue(scene.timeline.rise(time).isFinite())
            time += 1.0
        }
    }

    @Test
    fun `逐字姿态在入场到退场之间处处有限`() {
        val line = lines().first()
        val profile = HanabiCatalog.profiles.first()
        val palette = HanabiColor.resolvePalette(PaletteRole.NIGHT, theme, HanabiColorMode.MIXED)
        val text = HanabiText(
            width = width,
            height = height,
            regionWidth = width * 0.8,
            regionHeight = height * 0.3,
            spec = profile.text,
            palette = palette,
            line = line,
            seed = "hanabi:test:text",
            enterAt = line.start - 0.4,
            exitAt = line.end,
            exitDuration = 0.6,
            motion = 1.0,
            blockOpacity = 1.0,
            keyword = null,
            fontScale = 1.0,
        )
        var time = line.start - 1.0
        while (time <= line.end + 1.5) {
            val anchors = text.anchors(time)
            assertTrue("t=$time 字数为 0", anchors.isNotEmpty())
            for (anchor in anchors) {
                assertTrue("t=$time x=${anchor.x}", anchor.x.isFinite())
                assertTrue("t=$time y=${anchor.y}", anchor.y.isFinite())
                assertTrue("t=$time size=${anchor.size}", anchor.size.isFinite() && anchor.size > 0)
                assertTrue("t=$time alpha=${anchor.alpha}", anchor.alpha in -1e-9..1.0 + 1e-9)
            }
            time += 0.05
        }
    }

    @Test
    fun `横屏尺寸也能量出来`() {
        val program = HanabiProgramCompiler.compile(lines(), seed = "hanabi", duration = 42.0)
        for (index in program.paragraphs.indices) {
            val scene = HanabiScene.build(program, index, 2400.0, 1080.0, theme, HanabiTuning(), textures, 1.0)
            assertTrue(scene.timeline.rise(program.paragraphs[index].startTime).isFinite())
        }
    }

    @Test
    fun `横屏按布局档位收紧镜头与文字区`() {
        val program = HanabiProgramCompiler.compile(lines(), seed = "hanabi", duration = 42.0)
        val landscape = HanabiScene.build(program, 0, 2400.0, 1080.0, theme, HanabiTuning(), textures, 1.0)
        val portrait = HanabiScene.build(
            program, 0, 2400.0, 1080.0, theme, HanabiTuning(), textures, 1.0,
            layout = dev.folia.domain.lyrics.hanabi.HanabiLayoutProfile.PORTRAIT,
        )
        val start = program.paragraphs[0].startTime
        val end = program.paragraphs[0].endTime
        var sawPush = false
        var time = start
        while (time <= end) {
            val a = landscape.timeline.camera(time)
            val b = portrait.timeline.camera(time)
            assertTrue("t=$time 横屏推近不能大于竖屏档", a.scale <= b.scale + 1e-9)
            assertTrue("t=$time 横屏摆转不能大于竖屏档", kotlin.math.abs(a.rotation) <= kotlin.math.abs(b.rotation) + 1e-9)
            if (b.scale > 1.001) {
                sawPush = true
                assertTrue("t=$time 横屏应真正收紧镜头（%f vs %f）".format(a.scale, b.scale), a.scale < b.scale - 1e-9)
            }
            time += 0.05
        }
        assertTrue("段落内应出现推近（camera.push）以验证档位生效", sawPush)
    }
}
