package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.Prescription
import dev.folia.domain.model.ToneEdit
import dev.folia.domain.tone.ToneReducer
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import dev.folia.player.ui.tone.GraphicEqPanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 十段推子出图：393dp 宽屏上十根并排 + 每根上面的 dB 读数不能挤成一条线，
 * 这是这个控件最容易犯的错（也是当初想用旋转 Slider 的地方）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class GraphicEqScreenshotTest {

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

    @Test
    fun graphicEqFaders() = render("graphic-eq-ten-band") {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        // 一条像样的曲线：低音抬、中频削、高频略抬，正好覆盖正/负/零三种读数。
        val gains = listOf(6f, 4.5f, 2f, -1f, -3.5f, -2f, 0f, 1.5f, 3f, 5f)
        var prescription = Prescription(passthrough = false)
        gains.forEachIndexed { index, db ->
            prescription = ToneReducer.reduce(prescription, ToneEdit.SetGraphicGain(index, db))
        }
        CompositionLocalProvider(LocalFoliaColors provides colors) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.background)
                    .padding(20.dp),
            ) {
                Box(Modifier.width(353.dp)) {
                    GraphicEqPanel(prescription = prescription, onEdit = {})
                }
            }
        }
    }
}
