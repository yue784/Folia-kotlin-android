package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.folia.domain.lyrics.LyricAssembler
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.TimedLine
import dev.folia.player.ui.player.monet.MonetBackdrop
import dev.folia.player.ui.player.monet.MonetCoverCard
import dev.folia.player.ui.player.monet.MonetLyricsRail
import dev.folia.player.ui.theme.FoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 莫奈播放页出图：背景（对角分割 + 取色渐变 + 漂移）+ 歌词轨（逐字 + 双行副字幕）。
 * 只为肉眼验收视觉，不参与发布。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class MonetScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun render(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent(content)
        compose.mainClock.advanceTimeBy(1200)
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(
            view.width.coerceAtLeast(1),
            view.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        view.draw(Canvas(bitmap))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 造一张「封面」：暖冷对角渐变 + 几块色斑，接近真实专辑图的观感。 */
    private fun syntheticCover(w: Int = 1024, h: Int = 1024): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xFF2E4A7D.toInt(), 0xFFB65C7A.toInt(), 0xFFE8A87C.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        paint.color = 0x663C1F4F
        canvas.drawCircle(w * 0.28f, h * 0.3f, w * 0.22f, paint)
        paint.color = 0x55F2D0A4.toInt()
        canvas.drawCircle(w * 0.72f, h * 0.68f, w * 0.3f, paint)
        return bmp
    }

    private fun sampleLyrics(): ParsedLyrics {
        val raw = listOf(
            TimedLine(0, "在薄雾里等一束光"),
            TimedLine(3_000, "落进你眼睛的颜色"),
            TimedLine(7_000, "睡莲慢慢浮上来"),
        )
        val assembled = LyricAssembler.fromTimedLines(raw)
        val lines = assembled.lines.mapIndexed { i, l ->
            when (i) {
                1 -> l.copy(
                    romanization = "luo jin ni yan jing de yan se",
                    translation = "the color that falls into your eyes",
                )
                else -> l
            }
        }
        return ParsedLyrics(lines = lines, isWordByWord = true)
    }

    @Test
    fun monetPlayerMock() = render("monet-player") {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        Box(Modifier.fillMaxSize().background(colors.background)) {
            MonetBackdrop(
                cover = syntheticCover().asImageBitmap(),
                colors = colors,
                modifier = Modifier.fillMaxSize(),
            )
            MonetLyricsRail(
                lyrics = sampleLyrics(),
                // 第 2 行第 5 个字刚唱到 250ms：pulse 落在 sin 弧的峰顶，
                // 正好能验「整字点亮 + 弹起」，而不是一道扫过去的亮暗边界。
                positionMs = 5_250,
                playing = false,
                colors = colors,
                title = "手写的从前",
                artist = "周杰伦",
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    /** 跳动峰值：第 2 行第 6 个字（“的”）刚唱到 210ms，sin 弧到顶，验它确实抬高、放大。 */
    @Test
    fun monetPlayerBounce() = render("monet-player-bounce") {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        Box(Modifier.fillMaxSize().background(colors.background)) {
            MonetBackdrop(
                cover = syntheticCover().asImageBitmap(),
                colors = colors,
                modifier = Modifier.fillMaxSize(),
            )
            MonetLyricsRail(
                lyrics = sampleLyrics(),
                positionMs = 5_710,
                playing = false,
                colors = colors,
                title = "手写的从前",
                artist = "周杰伦",
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun monetPlayerLandscape() = render("monet-player-landscape") {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        val cover = syntheticCover().asImageBitmap()
        Box(Modifier.fillMaxSize().background(colors.background)) {
            MonetBackdrop(
                cover = cover,
                colors = colors,
                modifier = Modifier.fillMaxSize(),
            )
            MonetLyricsRail(
                lyrics = sampleLyrics(),
                positionMs = 5_250,
                playing = false,
                colors = colors,
                title = "手写的从前",
                artist = "周杰伦",
                modifier = Modifier.fillMaxSize(),
            )
            MonetCoverCard(
                cover = cover,
                placeholder = colors.coverPlaceholder,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 64.dp)
                    .size(width = 264.dp, height = 306.dp),
            )
        }
    }
}
