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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.folia.domain.lyrics.LyricAssembler
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.MonetPortraitStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.TimedLine
import dev.folia.player.ui.player.monet.MonetBackdrop
import dev.folia.player.ui.player.monet.MonetPoster
import dev.folia.player.ui.theme.FoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 莫奈海报出图（上游 VisualizerMonet 版式）：背景 + 头部 + 歌词轨 + 描述胶囊 +
 * 肖像列（仅宽度 ≥768dp，即横屏显示）+ 底部音频条。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class MonetScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun render(name: String, advanceMs: Long = 4200, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent(content)
        var remaining = advanceMs
        while (remaining > 0) {
            compose.mainClock.advanceTimeByFrame()
            remaining -= 16
        }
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

    @Composable
    private fun PosterStage(
        positionMs: Long,
        colors: FoliaColors,
        visuals: MonetVisuals = MonetVisuals.DEFAULT,
        cover: Bitmap = syntheticCover(),
    ) {
        val clock = remember { mutableLongStateOf(positionMs) }
        Box(Modifier.fillMaxSize().background(colors.background)) {
            MonetBackdrop(
                cover = cover.asImageBitmap(),
                colors = colors,
                visuals = visuals,
                modifier = Modifier.fillMaxSize(),
            )
            MonetPoster(
                lyrics = sampleLyrics(),
                clock = clock,
                title = "手写的从前",
                artist = "周杰伦",
                album = "哎呦，不错哦",
                themeName = "午夜墨染",
                themeDescription = null,
                colors = colors,
                visuals = visuals,
                fontStyle = DomainFoliaTheme.MIDNIGHT.fontStyle,
                fontWeight = null,
                animationIntensity = AnimationIntensity.NORMAL,
                lyricsIcons = listOf("Sparkles", "Music", "Star"),
                cover = cover.asImageBitmap(),
                coverKey = "mock-cover",
                wordColors = emptyList(),
                frames = null,
                onSeek = {},
                onPortraitOffsetChange = {},
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    @Test
    fun monetPlayerMock() = render("monet-player") {
        PosterStage(positionMs = 5_250, colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT))
    }

    @Test
    fun monetPlayerLight() = render("monet-player-light") {
        PosterStage(positionMs = 5_250, colors = FoliaColors.from(DomainFoliaTheme.DAYLIGHT))
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun monetPlayerLandscape() = render("monet-player-landscape") {
        PosterStage(positionMs = 5_250, colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT))
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun monetPlayerLandscapeMirrored() = render("monet-player-landscape-mirrored") {
        PosterStage(
            positionMs = 5_250,
            colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
            visuals = MonetVisuals.DEFAULT.copy(
                mirrorLayout = true,
                portraitStyle = MonetPortraitStyle.RECTANGULAR,
            ),
        )
    }
}
