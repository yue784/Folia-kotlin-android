package dev.folia.player.ui.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.player.ui.feature.playerpanel.PanelControlsTab
import dev.folia.player.ui.feature.playerpanel.PanelMetrics
import dev.folia.player.ui.feature.playerpanel.PanelTab
import dev.folia.player.ui.feature.playerpanel.UnifiedPanel
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 二级菜单弹层（真实 `UnifiedPanel` 外壳 + `PopoverPlacement` 定位）：
 * 在面板里点开「歌词样式」步进，确认三级选择层开在窗口树里、点选立即写回样式、
 * 「更多设置」走完整设置入口并收起弹层。
 *
 * 精确像素落点由 `PlayerLayoutGeometryTest` 的 `PopoverPlacement` 纯函数用例覆盖
 * （Robolectric 的 PopupWindow 坐标在语义树里是反向的，不在 UI 测试里断言坐标）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class PanelPopoverPositionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lyricStylePopoverOpensSelectsAndOpensMore() {
        val widthDp = 393f
        val heightDp = 852f
        val layout = PanelGeometry.resolve(
            windowWidth = widthDp,
            windowHeight = heightDp,
            hasHandle = true,
            docked = true,
            narrowTab = false,
        )
        val panelEnd = 12.dp
        val panelBottom = 16.dp + 56.dp + PanelGeometry.DOCK_SURFACE_ABOVE_CAPSULE.dp
        val tabs = PanelTab.visible(navidromeSignedIn = false, localTrack = false)
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        var picked: LyricVisualStyle? = null
        var moreClicks = 0
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                Box(Modifier.fillMaxSize().background(FoliaTheme.colors.background)) {
                    UnifiedPanel(
                        visible = true,
                        layout = layout,
                        maxHeight = PanelMetrics.maxHeight(heightDp, layout, 16f),
                        tabs = tabs,
                        selected = PanelTab.CONTROLS,
                        onSelect = {},
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = panelEnd, bottom = panelBottom),
                        header = { _, _, _ -> Box(Modifier.fillMaxSize(0.05f)) },
                        content = { tab ->
                            if (tab == PanelTab.CONTROLS) {
                                Column(Modifier.fillMaxSize()) {
                                    PanelControlsTab(
                                        volume = 0.6f,
                                        onVolume = {},
                                        muted = false,
                                        onToggleMute = {},
                                        repeatMode = RepeatMode.ALL,
                                        onToggleLoop = {},
                                        automixEnabled = false,
                                        onToggleAutomix = {},
                                        audioEffectsOn = false,
                                        onOpenConsole = {},
                                        transparentBackground = false,
                                        onToggleTransparentBackground = {},
                                        lyricStyle = LyricVisualStyle.MONET,
                                        onSelectLyricStyle = { picked = it },
                                        lyricStyleSettings = LyricStyleSettings(),
                                        monetVisuals = MonetVisuals(),
                                        onSetting = { _, _ -> },
                                        animationIntensity = AnimationIntensity.NORMAL,
                                        onCycleAnimationIntensity = {},
                                        backgroundPreferences = dev.folia.domain.model.BackgroundPreferences(),
                                        soraBackgroundTuning = dev.folia.domain.model.SoraBackgroundTuning(),
                                        onSelectBackgroundMode = {},
                                        onOpenLyricStyleSettings = { moreClicks += 1 },
                                        onOpenBackgroundSettings = {},
                                        themeSource = ThemeSource.DEFAULT,
                                        hasCustomTheme = false,
                                        onSelectThemeSource = {},
                                        onOpenThemeEditor = {},
                                        themeName = "午夜墨染",
                                        isDaylight = false,
                                        onSelectDaylight = {},
                                        onGenerateTheme = {},
                                        isGeneratingTheme = false,
                                        canGenerateTheme = false,
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("歌词样式：莫奈", substring = true).performClick()
        compose.waitForIdle()

        // 选择层开在触发器下方：三列图片网格 + 底部更多设置入口都存在。
        assertEquals(1, compose.onAllNodesWithText("更多设置").fetchSemanticsNodes().size)
        compose.onAllNodesWithText("群唱")[0].performClick()
        compose.waitForIdle()
        assertEquals(LyricVisualStyle.CAPPELLA, picked)

        // 选择层保持打开（可连续试几个），点「更多设置」先收起再进完整设置。
        compose.onNodeWithText("更多设置").performClick()
        compose.waitForIdle()
        assertEquals(1, moreClicks)
    }
}
