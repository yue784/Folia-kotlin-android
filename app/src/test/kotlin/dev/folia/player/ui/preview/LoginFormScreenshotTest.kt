package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.player.ui.account.AccountViewModel
import dev.folia.player.ui.account.LoginForm
import dev.folia.player.ui.account.NavidromeDraft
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
 * 登录表单出图：飞牛那一版比 Navidrome 多一栏含义（地址或 FN ID），文案更长，
 * 在窄屏上撑爆是最容易犯的错。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class LoginFormScreenshotTest {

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
    fun feiniuLoginForm() = render("login-form-feiniu") {
        CompositionLocalProvider(LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT)) {
            Box(Modifier.fillMaxSize().background(FoliaColors.from(DomainFoliaTheme.MIDNIGHT).background).padding(24.dp)) {
                Box(Modifier.width(340.dp)) {
                    LoginForm(
                        providerId = AccountViewModel.FEINIU_PROVIDER_ID,
                        draft = NavidromeDraft(url = "192.168.1.10:5666", username = "folia", password = ""),
                        submitting = false,
                        failure = null,
                        detail = null,
                        onUrl = {},
                        onUser = {},
                        onPassword = {},
                        onSubmit = {},
                    )
                }
            }
        }
    }
}
