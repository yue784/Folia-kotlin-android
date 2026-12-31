package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.builtinDualTheme
import dev.folia.player.ui.feature.playerpanel.BackgroundModeStepper
import dev.folia.player.ui.feature.playerpanel.LyricStyleStepper
import dev.folia.player.ui.feature.playerpanel.PanelControlsTab
import dev.folia.player.ui.feature.playerpanel.QuickEffectPickerCard
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalFoliaColors
import dev.folia.player.ui.themepark.ThemeQuickEditorCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 控制页二级 / 三级菜单出图（人眼校对布局，不做像素断言）：
 *
 * - 歌词样式图片选择层（三列网格 + 底部「更多设置」）；
 * - 背景布局图片选择层（整幅 / 半屏）；
 * - 控制页切成其它样式（流光 + 半屏）时的步进行与快捷参数；
 * - 主题快速编辑卡片（样例条 / 亮暗 / 四色井 / 名称 / 取色器 / 底部按钮）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class PanelControlLevelsScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun render(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent(content)
        compose.mainClock.advanceTimeBy(1000)
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(
            view.width.coerceAtLeast(1),
            view.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        view.draw(Canvas(bitmap))
        File(File("build/screenshots").apply { mkdirs() }, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Composable
    private fun Surface(content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(FoliaTheme.colors.background),
            ) { content() }
        }
    }

    @Test
    fun lyricStylePickerPhone() {
        render("panel-lyric-style-picker") {
            Surface {
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 48.dp)) {
                    QuickEffectPickerCard(
                        value = LyricVisualStyle.CLASSIC,
                        options = LyricVisualStyle.entries,
                        label = { it.label },
                        onSelect = {},
                        picture = { style ->
                            // 图片格的实际实现在 PanelAppearanceRows 内部；这里复用同一组图标做版面校对。
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                androidx.compose.material3.Icon(
                                    imageVector = stylePreviewIcon(style),
                                    contentDescription = null,
                                    tint = FoliaTheme.colors.accent.copy(alpha = 0.88f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        onOpenMore = {},
                        modifier = Modifier.width(336.dp),
                    )
                }
            }
        }
    }

    @Test
    fun backgroundPickerPhone() {
        render("panel-background-picker") {
            Surface {
                Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 48.dp)) {
                    QuickEffectPickerCard(
                        value = MonetBackgroundLayout.HALF_PANE_GRADIENT,
                        options = listOf(
                            MonetBackgroundLayout.FULL_OVERLAY,
                            MonetBackgroundLayout.HALF_PANE_GRADIENT,
                        ),
                        label = {
                            if (it == MonetBackgroundLayout.FULL_OVERLAY) "整幅" else "半屏"
                        },
                        onSelect = {},
                        picture = { layout ->
                            val colors = FoliaTheme.colors
                            if (layout == MonetBackgroundLayout.FULL_OVERLAY) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(
                                            androidx.compose.ui.graphics.Brush.linearGradient(
                                                listOf(
                                                    colors.accent.copy(alpha = 0.55f),
                                                    colors.secondary.copy(alpha = 0.30f),
                                                    colors.background,
                                                ),
                                            ),
                                        ),
                                )
                            } else {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(
                                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                listOf(colors.accent.copy(alpha = 0.62f), colors.background),
                                            ),
                                        ),
                                )
                            }
                        },
                        onOpenMore = {},
                        modifier = Modifier.width(336.dp),
                    )
                }
            }
        }
    }

    @Test
    fun appearanceRowsClassicHalfPhone() {
        render("panel-appearance-rows-classic") {
            Surface {
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp)) {
                    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) {
                        LyricStyleStepper(
                            style = LyricVisualStyle.CLASSIC,
                            styleSettings = dev.folia.domain.model.LyricStyleSettings(),
                            visuals = MonetVisuals(),
                            animationIntensity = AnimationIntensity.CHAOTIC,
                            onSelect = {},
                            onSetting = { _, _ -> },
                            onCycleAnimationIntensity = {},
                            onOpenMore = {},
                        )
                        BackgroundModeStepper(
                            preferences = dev.folia.domain.model.BackgroundPreferences(
                                mode = dev.folia.domain.model.BackgroundMode.MONET,
                            ),
                            visuals = MonetVisuals().copy(
                                backgroundDriftEnabled = false,
                                backgroundBlurPx = 30f,
                            ),
                            soraTuning = dev.folia.domain.model.SoraBackgroundTuning(),
                            onSelect = {},
                            onSetting = { _, _ -> },
                            onOpenMore = {},
                        )
                    }
                }
            }
        }
    }

    @Test
    fun controlsTabWithAnimationChipPhone() {
        render("panel-controls-levels") {
            Surface {
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp)) {
                    PanelControlsTab(
                        volume = 0.35f,
                        onVolume = {},
                        muted = false,
                        onToggleMute = {},
                        repeatMode = RepeatMode.ONE,
                        onToggleLoop = {},
                        automixEnabled = false,
                        onToggleAutomix = {},
                        audioEffectsOn = false,
                        onOpenConsole = {},
                        transparentBackground = false,
                        onToggleTransparentBackground = {},
                        lyricStyle = LyricVisualStyle.MONET,
                        onSelectLyricStyle = {},
                        lyricStyleSettings = LyricStyleSettings(),
                        monetVisuals = MonetVisuals(),
                        onSetting = { _, _ -> },
                        animationIntensity = AnimationIntensity.CALM,
                        onCycleAnimationIntensity = {},
                        backgroundPreferences = dev.folia.domain.model.BackgroundPreferences(),
                        soraBackgroundTuning = dev.folia.domain.model.SoraBackgroundTuning(),
                        onSelectBackgroundMode = {},
                        onOpenLyricStyleSettings = {},
                        onOpenBackgroundSettings = {},
                        themeSource = ThemeSource.DEFAULT,
                        hasCustomTheme = false,
                        onSelectThemeSource = {},
                        onOpenThemeEditor = {},
                        themeName = "忧郁破晓",
                        isDaylight = false,
                        onSelectDaylight = {},
                        onGenerateTheme = {},
                        isGeneratingTheme = false,
                        canGenerateTheme = false,
                    )
                }
            }
        }
    }

    @Test
    fun themeQuickEditorPhone() {
        render("panel-theme-quick-editor") {
            Surface {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val dual = builtinDualTheme("Custom")
                    ThemeQuickEditorCard(
                        editCustom = true,
                        initialTheme = dual,
                        defaultTheme = dual,
                        isDaylight = false,
                        coverColors = listOf("#7c3aed", "#f472b6", "#22d3ee", "#fb7185"),
                        onDismiss = {},
                        onSave = {},
                        modifier = Modifier.fillMaxWidth(0.96f),
                    )
                }
            }
        }
    }

    private fun stylePreviewIcon(style: LyricVisualStyle) = when (style) {
        LyricVisualStyle.MONET -> FoliaIcons.StyleMonet
        LyricVisualStyle.CLASSIC -> FoliaIcons.StyleClassic
        LyricVisualStyle.STILL -> FoliaIcons.StyleStill
        LyricVisualStyle.TILT -> FoliaIcons.StyleTilt
        LyricVisualStyle.PARTITA -> FoliaIcons.StylePartita
        LyricVisualStyle.CADENZA -> FoliaIcons.StyleCadenza
        LyricVisualStyle.CLADDAGH -> FoliaIcons.StyleCladdagh
        LyricVisualStyle.CAPPELLA -> FoliaIcons.StyleCappella
        LyricVisualStyle.FUME -> FoliaIcons.StyleFume
        LyricVisualStyle.PENDOLO -> FoliaIcons.StylePendolo
        LyricVisualStyle.NEBBIA -> FoliaIcons.StyleNebbia
        LyricVisualStyle.HANABI -> FoliaIcons.StyleHanabi
        LyricVisualStyle.LUMIERE -> FoliaIcons.StyleLumiere
        LyricVisualStyle.SONNET -> FoliaIcons.StyleSonnet
        LyricVisualStyle.TEMPERA -> FoliaIcons.StyleTempera
        LyricVisualStyle.DIORAMA -> FoliaIcons.StyleDiorama
        LyricVisualStyle.TUNE -> FoliaIcons.StyleTune
        LyricVisualStyle.MIRO -> FoliaIcons.StyleMiro
    }
}
