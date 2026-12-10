package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.folia.domain.model.TimedLine
import dev.folia.domain.model.Track
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.player.ui.screen.lattice.LatticeLyricsState
import dev.folia.player.ui.screen.lattice.RadioWall
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 电台墙出图：正中一张大方卡、两边沿弧逐张缩小/倾斜/下沉，卡与卡之间留出间距（不再叠在一起）。
 * 私人 FM 那一张核对「接下来的歌背面朝上」。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class RadioWallScreenshotTest {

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

    private fun queue(count: Int): List<Track> = List(count) { i ->
        Track(
            id = "t$i",
            uri = "file:///t$i",
            title = "第 ${i + 1} 首队列曲目",
            artist = "某位乐手",
            album = "某张专辑",
            durationMs = 210_000,
        )
    }

    /** 当前曲的那三行歌词（当前行在第 12 秒）。 */
    private fun lyrics(): LatticeLyricsState = LatticeLyricsState.Ready(
        listOf(
            TimedLine(timeMs = 6_000, text = "城市的灯一盏一盏亮起来"),
            TimedLine(timeMs = 12_000, text = "把没说完的话留在风里"),
            TimedLine(timeMs = 18_000, text = "等下一班深夜的列车"),
        ),
    )

    @Test
    fun radioWallQueuePhone() = render("radio-wall-queue-phone") {
        CompositionLocalProvider(LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT)) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0E0E12))) {
                RadioWall(
                    queue = queue(14),
                    currentIndex = 6,
                    wDp = 393f,
                    hDp = 852f,
                    loadCover = { _, _ -> null },
                    tint = false,
                    tintIntensity = 0f,
                    tintColor = Color.Transparent,
                    reducedMotion = true,
                    isFm = false,
                    wrapsAround = true,
                    lyrics = lyrics(),
                    positionMs = 12_500,
                    onSelect = {},
                    onToggle = {},
                )
            }
        }
    }

    @Test
    fun radioWallFmPhone() = render("radio-wall-fm-phone") {
        CompositionLocalProvider(LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT)) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0E0E12))) {
                RadioWall(
                    queue = queue(14),
                    currentIndex = 6,
                    wDp = 393f,
                    hDp = 852f,
                    loadCover = { _, _ -> null },
                    tint = false,
                    tintIntensity = 0f,
                    tintColor = Color.Transparent,
                    reducedMotion = true,
                    isFm = true,
                    wrapsAround = true,
                    lyrics = lyrics(),
                    positionMs = 12_500,
                    onSelect = {},
                    onToggle = {},
                )
            }
        }
    }

}
