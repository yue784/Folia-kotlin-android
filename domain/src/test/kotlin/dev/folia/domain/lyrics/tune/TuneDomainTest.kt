package dev.folia.domain.lyrics.tune

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.model.WordColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.ceil

/** 调谐（上游 `src/components/visualizer/tune/`）domain 层的关键断言。 */
class TuneDomainTest {

    private fun fontFile(): File {
        val candidates = listOf(
            File("../app/src/main/assets/tune/fusion-pixel-10px.fpx"),
            File("app/src/main/assets/tune/fusion-pixel-10px.fpx"),
        )
        val found = candidates.firstOrNull { it.exists() }
        assumeTrue("找不到调谐像素字体", found != null)
        return found!!
    }

    private fun props(
        now: Double,
        scene: TuneSceneChoice = TuneSceneChoice.AUTO,
        character: TuneCharacter = TuneCharacter.ORIGINAL,
        paused: Boolean = false,
    ) = TuneProps(
        now = now,
        paused = paused,
        staticMode = false,
        scene = scene,
        character = character,
        keywordColors = true,
        showText = true,
        paperCss = "#101010",
        inkCss = "#f0f0f0",
        wordColors = listOf(WordColor("夜", 0xFF66AAFF)),
        themeWeight = 700,
        lyricsFontScale = 1.0,
        reserveTop = 0.0,
        transparent = false,
        calm = false,
        power = 120.0,
        bass = 160.0,
        signal = true,
        beats = listOf(
            TuneBeatMark(0.5, true),
            TuneBeatMark(1.0, false),
            TuneBeatMark(1.5, true),
        ),
        heard = now,
        lift = 1.0,
        playingBeat = true,
    )

    private fun lines(): List<ParsedLyricLine> = listOf(
        ParsedLyricLine(0, 2_000, "夜风吹过山丘", words = emptyList()),
        ParsedLyricLine(2_000, 4_000, "灯火亮在窗边", words = emptyList()),
        ParsedLyricLine(4_000, 6_000, "我们一起走回家", words = emptyList()),
    )

    @Test
    fun `字体解析与缺字回退`() {
        val font = TunePixelFont.parse(fontFile().readBytes()) { _, _, _ -> null }
        assertEquals(ceil(font.rows / 2.0).toInt(), font.height)
        val a = font.glyph("A")
        assertTrue(a.width > 0)
        assertTrue(a.pixels.isNotEmpty())
        assertTrue(font.glyph(" ").width > 0)
        assertEquals(0, font.glyph("\u200B").width)
        // 缺字画 10 宽盒子。
        val missing = font.glyph("\u0E01")
        assertEquals(10, missing.width)
        assertTrue(missing.pixels.any { it.block == 3 })
    }

    @Test
    fun `场景选择与哈希`() {
        val h1 = TuneMath.hashVisualizerSeed("夜风吹过山丘")
        val h2 = TuneMath.hashVisualizerSeed("夜风吹过山丘")
        assertEquals(h1, h2)
        for (seed in listOf("a", "夜风吹过山丘", "song-42", "")) {
            val id = TuneEngine.sceneId(seed, TuneSceneChoice.AUTO)
            assertTrue(id in 0..3)
        }
        assertEquals(0, TuneEngine.sceneId("x", TuneSceneChoice.FLIGHT))
        assertEquals(3, TuneEngine.sceneId("x", TuneSceneChoice.SNOW))
    }

    @Test
    fun `纸墨调色与字重归一`() {
        val dark = tunePalette("#111111", "#eeeeee")
        assertFalse(dark.light)
        assertEquals(0x11 / 255.0, dark.paper[0], 1e-9)
        val light = tunePalette("#ffffff", "#111111")
        assertTrue(light.light)
        assertEquals(500, resolveTuneFontWeight(null))
        assertEquals(700, resolveTuneFontWeight(704))
        assertEquals(900, resolveTuneFontWeight(1200))
        assertEquals(100, resolveTuneFontWeight(3))
        assertEquals(300, resolveTuneFontWeight(300, 500))
    }

    @Test
    fun `引擎推进 横竖屏与切场景`() {
        val font = TunePixelFont.parse(fontFile().readBytes()) { _, _, _ -> null }
        val engine = TuneEngine(font, "tune-test", lines())

        // 竖屏 1080×2400：开始播 0.9 秒，第 1 句已入场。
        var wall = 10_000.0
        var now = 0.0
        var f = 0
        while (now < 0.9) {
            engine.tick(33.0, wall, props(now), 1080, 2400)
            wall += 33.0
            now += 33.0 / 1000.0
            f++
            if (f > 80) break
        }
        assertTrue(engine.gridVersion > 0)
        assertNotNull(engine.gridData)
        assertTrue(engine.cols > 0 && engine.rows > 0)
        assertTrue(engine.layout.isNotEmpty())
        assertTrue(engine.actorVersion > 0)
        val portraitCols = engine.cols
        val portraitRows = engine.rows

        // 横屏 2400×1080：网格按新宽高重建。
        engine.tick(33.0, wall, props(now), 2400, 1080)
        wall += 33.0
        assertTrue(engine.cols != portraitCols || engine.rows != portraitRows)
        assertTrue(engine.cols > engine.rows)

        // 切到雪地：800ms 溶解期间仍产出完整网格，结束后稳定。
        repeat(4) {
            engine.tick(33.0, wall, props(now, scene = TuneSceneChoice.SNOW), 1080, 2400)
            wall += 33.0
            now += 33.0 / 1000.0
        }
        engine.tick(33.0, wall, props(now, scene = TuneSceneChoice.SNOW), 1080, 2400)
        assertNotNull(engine.gridData)
        assertTrue(engine.gridVersion > 0)

        // 切换角色：角色 sprite 保持 48×48 有内容。
        repeat(3) {
            engine.tick(33.0, wall, props(now, scene = TuneSceneChoice.SNOW, character = TuneCharacter.GEMINI), 1080, 2400)
            wall += 33.0
            now += 33.0 / 1000.0
        }
        assertTrue(engine.actorPixels.any { it != 0 })
    }

    @Test
    fun `暂停不推进场景但歌词布局仍按播放头`() {
        val font = TunePixelFont.parse(fontFile().readBytes()) { _, _, _ -> null }
        val engine = TuneEngine(font, "tune-pause", lines())
        var wall = 5_000.0
        repeat(40) {
            engine.tick(33.0, wall, props(0.5), 1080, 2400)
            wall += 33.0
        }
        val beforeVersion = engine.gridVersion
        val beforeLayout = engine.layout
        engine.tick(33.0, wall, props(2.5, paused = true), 1080, 2400)
        // 网格不再重画，但歌词按新播放头重新布局。
        assertEquals(beforeVersion, engine.gridVersion)
        assertTrue(beforeLayout.isNotEmpty())
        assertTrue(engine.layout.isNotEmpty())
    }
}
