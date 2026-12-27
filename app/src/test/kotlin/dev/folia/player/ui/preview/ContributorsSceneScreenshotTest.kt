package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.player.ui.settings.help.ContributorsScene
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
 * 贡献者头像墙出图（竖屏 + 短横屏 852×393）：验证头像网格列数随宽度变化、
 * HUD / 底部控制条不互相遮挡，安全区与紧凑高度下的压缩排版正常。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class ContributorsSceneScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun portrait() = shot("contributors-portrait")

    @Test
    @Config(sdk = [35], qualifiers = "w852dp-h393dp-xxhdpi")
    fun landscape() = shot("contributors-landscape")

    private fun shot(name: String) {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(colors.background)) {
                        ContributorsScene(
                            onDismiss = {},
                            loadAvatar = { _, _ -> null },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(800)
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(
            view.width.coerceAtLeast(1),
            view.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        view.draw(Canvas(bmp))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
