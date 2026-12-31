package dev.folia.player.ui.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.builtinDualTheme
import dev.folia.player.ui.feature.playerpanel.LyricSettingsCard
import dev.folia.player.ui.feature.playerpanel.LyricSettingsTab
import dev.folia.player.ui.feature.playerpanel.LyricStyleStepper
import dev.folia.player.ui.theme.FoliaThemeRoot
import dev.folia.player.ui.themepark.ThemeQuickEditorCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 控制页二级 / 三级交互回归：
 *
 * - 步进行左右箭头切到相邻样式（循环）；
 * - 点行中展开三级图片选择层，选择即生效且层保持开着「可连续试」；
 * - 样式快捷参数开关写对应设置键；
 * - 主题快速编辑保存回调收到清洗后的双主题。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class PanelControlInteractionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lyricStepperStepsOpensPickerAndListsAllStyles() {
        val style = mutableStateOf(LyricVisualStyle.MONET)
        val picked = mutableListOf<LyricVisualStyle>()
        var moreClicks = 0
        compose.setContent {
            FoliaThemeRoot(mode = ThemeMode.DARK) {
                Box(Modifier.fillMaxWidth().padding(12.dp)) {
                    LyricStyleStepper(
                        style = style.value,
                        styleSettings = LyricStyleSettings(),
                        visuals = MonetVisuals(),
                        animationIntensity = AnimationIntensity.NORMAL,
                        onSelect = {
                            picked += it
                            style.value = it
                        },
                        onSetting = { _, _ -> },
                        onCycleAnimationIntensity = {},
                        onOpenMore = { moreClicks += 1 },
                    )
                }
            }
        }

        // 右箭头步进到下一个样式。
        compose.onNodeWithContentDescription("歌词样式 下一个").performClick()
        compose.waitForIdle()
        assertEquals(LyricVisualStyle.CLASSIC, style.value)

        // 左箭头回到上一个。
        compose.onNodeWithContentDescription("歌词样式 上一个").performClick()
        compose.waitForIdle()
        assertEquals(LyricVisualStyle.MONET, style.value)

        // 点行中展开选择层：三列图片网格 + 底部更多设置。
        compose.onNodeWithContentDescription("歌词样式：莫奈").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("更多设置").assertIsDisplayed()
        // 选择「群唱」：立即生效，选择层保持开着。
        compose.onAllNodesWithText("群唱")[0].performClick()
        compose.waitForIdle()
        assertEquals(LyricVisualStyle.CAPPELLA, style.value)
        compose.onNodeWithText("更多设置").assertIsDisplayed()
        // 点「更多设置」：选择层收起，交给外部打开歌词与外观设置弹层（落在样式页签）。
        compose.onNodeWithText("更多设置").performClick()
        compose.waitForIdle()
        assertEquals(1, moreClicks)
    }

    @Test
    fun lyricSettingsCardTabsSwitchAndResetWritesSettings() {
        val settings = mutableMapOf<String, String>()
        val cardTab = mutableStateOf(LyricSettingsTab.STYLE)
        compose.setContent {
            FoliaThemeRoot(mode = ThemeMode.DARK) {
                Box(Modifier.fillMaxWidth().padding(12.dp)) {
                    LyricSettingsCard(
                        initialTab = cardTab.value,
                        visuals = MonetVisuals.DEFAULT,
                        style = LyricVisualStyle.CLASSIC,
                        styleSettings = LyricStyleSettings.DEFAULT,
                        onSetting = { key, value -> settings[key] = value },
                        onDismiss = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        compose.waitForIdle()

        // 二级页签切到「背景」：三级分组卡片换成背景图片网格 + 背景参数。
        compose.onNodeWithText("背景").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("通用").assertIsDisplayed()

        // 切到「排版」：字体与字幕分组。
        compose.onNodeWithText("排版").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("字体与字幕").assertIsDisplayed()

        // 切回「歌词样式」并挑一个样式：设置键立即写入。
        compose.onNodeWithText("歌词样式").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("流光")[0].performClick()
        compose.waitForIdle()
        assertEquals(LyricVisualStyle.CLASSIC.key, settings[LyricStyleKeys.STYLE])

        // 标题栏「默认」按上游改为页签级：只重置当前样式调参，不改样式选择。
        compose.onNodeWithText("默认").performClick()
        compose.waitForIdle()
        assertEquals(LyricVisualStyle.CLASSIC.key, settings[LyricStyleKeys.STYLE])
        assertEquals("true", settings[LyricStyleKeys.CLASSIC_WORD_ROTATION])
    }

    @Test
    fun lyricStyleQuickParamsWriteSettings() {
        val settings = mutableMapOf<String, String>()
        compose.setContent {
            FoliaThemeRoot(mode = ThemeMode.DARK) {
                Box(Modifier.fillMaxWidth().padding(12.dp)) {
                    LyricStyleStepper(
                        style = LyricVisualStyle.CLASSIC,
                        styleSettings = LyricStyleSettings(classicWordRotation = true),
                        visuals = MonetVisuals(),
                        animationIntensity = AnimationIntensity.NORMAL,
                        onSelect = {},
                        onSetting = { key, value -> settings[key] = value },
                        onCycleAnimationIntensity = {},
                    )
                }
            }
        }

        compose.onNodeWithContentDescription("逐字旋转").performClick()
        compose.waitForIdle()
        assertEquals("false", settings[LyricStyleKeys.CLASSIC_WORD_ROTATION])
    }

    @Test
    fun themeQuickEditorSavesSanitizedDualTheme() {
        val saved = mutableListOf<DualTheme>()
        val dual = builtinDualTheme("Custom")
        compose.setContent {
            FoliaThemeRoot(mode = ThemeMode.DARK) {
                Box(Modifier.fillMaxWidth().padding(12.dp)) {
                    ThemeQuickEditorCard(
                        editCustom = true,
                        initialTheme = dual,
                        defaultTheme = dual,
                        isDaylight = false,
                        coverColors = listOf("#7c3aed", "#f472b6"),
                        onDismiss = {},
                        onSave = { saved += it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        compose.onNodeWithText("保存并应用").performScrollTo().performClick()
        compose.waitForIdle()
        assertNotNull(saved.firstOrNull())
        assertEquals(dual.light.name.trim(), saved.first().light.name)
        assertEquals(dual.dark.name.trim(), saved.first().dark.name)
    }
}
