package dev.folia.player.ui.player.lyric.sonnet

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetLyricFontStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.player.monet.MonetBackdrop
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * 商籁渲染回归：切歌时不能出现空场景/黑帧，段落转场时不能铺整屏不透明黑矩形。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SonnetRenderRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)

    private fun line(start: Long, end: Long, text: String): ParsedLyricLine {
        val span = (end - start) * 9 / 10
        val n = text.length
        val words = text.mapIndexed { i, ch ->
            ParsedLyricWord(ch.toString(), start + span * i / n, start + span * (i + 1) / n)
        }
        return ParsedLyricLine(startMs = start, endMs = end, text = text, words = words)
    }

    private fun capture(): Bitmap {
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(
            view.width.coerceAtLeast(1),
            view.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        view.draw(AndroidCanvas(bmp))
        return bmp
    }

    private fun diff(a: Bitmap, b: Bitmap): Double {
        var sum = 0.0
        var count = 0
        var y = 0
        while (y < minOf(a.height, b.height)) {
            var x = 0
            while (x < minOf(a.width, b.width)) {
                val ca = a.getPixel(x, y)
                val cb = b.getPixel(x, y)
                sum += abs(((ca shr 16) and 0xFF) - ((cb shr 16) and 0xFF)) +
                    abs(((ca shr 8) and 0xFF) - ((cb shr 8) and 0xFF)) +
                    abs((ca and 0xFF) - (cb and 0xFF))
                count += 3
                x += 8
            }
            y += 8
        }
        return sum / count
    }

    private fun brightPixels(bmp: Bitmap): Int {
        var count = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                val luma = 0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)
                if (luma > 170.0) count++
                x += 4
            }
            y += 4
        }
        return count
    }

    private fun meanLuma(bmp: Bitmap): Double {
        var sum = 0.0
        var count = 0
        var y = bmp.height / 8
        while (y < bmp.height * 7 / 8) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                sum += 0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)
                count++
                x += 8
            }
            y += 8
        }
        return sum / count
    }

    private fun meanBlue(bmp: Bitmap): Double {
        var sum = 0.0
        var count = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                sum += (bmp.getPixel(x, y) and 0xFF)
                count++
                x += 8
            }
            y += 8
        }
        return sum / count
    }

    private fun pumpUntil(timeoutMs: Long = 4_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            compose.mainClock.advanceTimeBy(16)
            if (condition()) return
            Thread.sleep(8)
        }
        assertTrue("条件在 ${timeoutMs}ms 内未满足", condition())
    }

    @Test
    fun keepsPreviousSceneWhileNextSongCompiles() {
        val first = ParsedLyrics(
            lines = listOf(
                line(0, 4000, "夜色落在窗台上"),
                line(4000, 8000, "灯火一盏一盏亮起"),
            ),
            isWordByWord = true,
        )
        val second = ParsedLyrics(
            lines = listOf(
                line(0, 4000, "把旧信折成纸船"),
                line(4000, 8000, "放它顺水而去"),
            ),
            isWordByWord = true,
        )
        val clock = mutableStateOf(1000L)
        val lyrics = mutableStateOf<ParsedLyrics?>(first)
        val songKey = mutableStateOf("song-a")
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    val density = LocalDensity.current
                    val widthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
                    val heightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
                    Box(Modifier.fillMaxSize().background(Color(0xFF2266AA))) {
                        SonnetLyrics(
                            lyrics = lyrics.value,
                            clock = clock,
                            widthPx = widthPx,
                            heightPx = heightPx,
                            colors = colors,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            settings = LyricStyleSettings.DEFAULT,
                            songKey = songKey.value,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        // 第一首后台编译并上屏。
        pumpUntil { brightPixels(capture()) > 150 }
        val before = capture()

        // 模拟切歌：歌词与 seed 成对原子替换。新节目还在后台编译，这一帧必须仍是旧场景，
        // 不能出现空帧（空帧叠在深色背景上就是用户看到的「突然黑一下」）。
        lyrics.value = second
        songKey.value = "song-b"
        compose.mainClock.advanceTimeByFrame()
        val during = capture()
        assertTrue("切歌当帧旧场景消失（bright=${brightPixels(during)}）", brightPixels(during) > 150)
        assertTrue("切歌当帧画面发生跳变 diff=${diff(before, during)}", diff(before, during) < 3.0)

        // 新节目编译完成后切到第二首。
        pumpUntil {
            val now = capture()
            brightPixels(now) > 150 && diff(before, now) > 5.0
        }
    }

    @Test
    fun paragraphTransitionNeverPaintsBlackFrame() {
        val lyrics = ParsedLyrics(
            lines = listOf(
                line(0, 3000, "夜色落在窗台上"),
                line(3000, 6000, "灯火一盏一盏亮起"),
                line(9000, 12000, "风把旧信吹远"),
                line(12000, 15000, "我们还在路上"),
            ),
            isWordByWord = true,
        )
        val clock = mutableStateOf(8300L)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    val density = LocalDensity.current
                    val widthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
                    val heightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
                    Box(Modifier.fillMaxSize().background(Color(0xFF2266AA))) {
                        SonnetLyrics(
                            lyrics = lyrics,
                            clock = clock,
                            widthPx = widthPx,
                            heightPx = heightPx,
                            colors = colors,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            settings = LyricStyleSettings.DEFAULT,
                            songKey = "transition-song",
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        pumpUntil { brightPixels(capture()) > 150 }
        val times = listOf(8300L, 8600L, 8750L, 8850L, 8950L, 9050L, 9150L, 9300L, 9600L)
        for (t in times) {
            clock.value = t
            compose.mainClock.advanceTimeBy(32)
            val frame = capture()
            // 背景是浅蓝：如果转场把整屏涂成不透明黑/透明清屏，蓝通道会塌到 0 左右。
            assertTrue("t=$t 转场出现黑帧 blue=${meanBlue(frame)}", meanBlue(frame) > 120.0)
        }
    }

    @Test
    fun paragraphTransitionOverBackdropNeverBlacksOut() {
        val lyrics = ParsedLyrics(
            lines = listOf(
                line(0, 3000, "夜色落在窗台上"),
                line(3000, 6000, "灯火一盏一盏亮起"),
                line(9000, 12000, "风把旧信吹远"),
                line(12000, 15000, "我们还在路上"),
            ),
            isWordByWord = true,
        )
        val light = FoliaColors.from(DomainFoliaTheme.DAYLIGHT)
        val clock = mutableStateOf(2500L)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides light) {
                MaterialTheme {
                    val density = LocalDensity.current
                    val widthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
                    val heightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
                    Box(Modifier.fillMaxSize()) {
                        MonetBackdrop(
                            cover = null,
                            colors = light,
                            visuals = MonetVisuals.DEFAULT.copy(backgroundLayout = MonetBackgroundLayout.FULL_OVERLAY),
                            modifier = Modifier.fillMaxSize(),
                        )
                        SonnetLyrics(
                            lyrics = lyrics,
                            clock = clock,
                            widthPx = widthPx,
                            heightPx = heightPx,
                            colors = light,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            settings = LyricStyleSettings.DEFAULT,
                            songKey = "backdrop-transition-song",
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        // 浅色主题背景本身很亮：任何把转场图层合成成黑色的回归都会让中间区域亮度塌下去。
        pumpUntil { meanLuma(capture()) > 150.0 }
        var t = 2500L
        while (t <= 10200L) {
            clock.value = t
            compose.mainClock.advanceTimeBy(32)
            val frame = capture()
            val luma = meanLuma(frame)
            assertTrue("t=$t 转场时背景变黑 luma=$luma", luma > 150.0)
            t += 50
        }
    }
}
