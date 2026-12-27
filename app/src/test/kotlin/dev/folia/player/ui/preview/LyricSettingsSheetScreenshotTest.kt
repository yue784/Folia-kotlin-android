package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.SubtitleSettings
import dev.folia.player.ui.feature.playerpanel.LyricSettingsCard
import dev.folia.player.ui.feature.playerpanel.LyricSettingsTab
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 歌词与外观设置弹层（二级页签 + 三级分组）出图：各页签一张（字幕页另出短横屏），肉眼看排版有没有截断 / 溢出。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class LyricSettingsSheetScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun styleTab() = shot("lyric-settings-style", LyricSettingsTab.STYLE, LyricVisualStyle.CLASSIC)

    @Test
    fun backgroundTab() = shot("lyric-settings-background", LyricSettingsTab.BACKGROUND, LyricVisualStyle.MONET)

    @Test
    fun typographyTab() = shot("lyric-settings-typography", LyricSettingsTab.TYPOGRAPHY, LyricVisualStyle.MONET)

    @Test
    fun subtitleTab() = shot("lyric-settings-subtitle", LyricSettingsTab.SUBTITLE, LyricVisualStyle.MONET)

    @Test
    @Config(sdk = [35], qualifiers = "w852dp-h393dp-xxhdpi")
    fun subtitleTabLandscape() = shot("lyric-settings-subtitle-landscape", LyricSettingsTab.SUBTITLE, LyricVisualStyle.MONET)

    @Test
    fun motionTab() = shot("lyric-settings-motion", LyricSettingsTab.MOTION, LyricVisualStyle.CLASSIC)

    private fun shot(name: String, tab: LyricSettingsTab, style: LyricVisualStyle) {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(colors.background)
                            .padding(12.dp),
                    ) {
                        LyricSettingsCard(
                            initialTab = tab,
                            visuals = MonetVisuals.DEFAULT,
                            style = style,
                            styleSettings = LyricStyleSettings.DEFAULT,
                            subtitle = SubtitleSettings.DEFAULT,
                            onSetting = { _, _ -> },
                            onDismiss = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(600)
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
