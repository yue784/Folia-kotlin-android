package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.PlayerControlSlotAction
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import dev.folia.player.ui.feature.capsule.PlayerCapsule
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.player.ControlSlotUi
import dev.folia.player.ui.player.controlSlotIcon
import dev.folia.player.ui.feature.home.GridHomeKeys
import dev.folia.player.ui.feature.home.HomeGroup
import dev.folia.player.ui.feature.home.HomeGroupKind
import dev.folia.player.ui.feature.home.HomeHeader
import dev.folia.player.ui.feature.playerpanel.PanelControlsTab
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import dev.folia.player.ui.theme.FoliaTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 窄屏（393×852dp）逐屏出图：只为人眼校对布局，不做断言。
 *
 * 为什么不用 `captureToImage`：画面里存在常驻动画（扫描环 / 封面转圈），
 * `waitForIdle` 永远等不到空闲会超时。这里直接画 decorView。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class ScreenshotGalleryTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun render(name: String, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent(content)
        // 高度/淡入都是动画：推到 1s 之后再截，否则量到的是动画中间态（展开态会少一截）。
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
    fun gridHeaderPhone() {
        render("grid-header-phone") {
            Surface {
                Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.TopCenter) {
                    HomeHeader(
                        groups = listOf(
                            HomeGroup(GridHomeKeys.FOLIA, "Folia", HomeGroupKind.Folia),
                            HomeGroup(GridHomeKeys.LOCAL, "本地", HomeGroupKind.Local),
                        ),
                        activeGroupKey = GridHomeKeys.LOCAL,
                        onSelectGroup = {},
                        searchQuery = "",
                        onSearchQueryChange = {},
                        onSearchSubmit = {},
                        onOpenSettings = {},
                        compact = true,
                        compactSearchOpen = false,
                        onCompactSearchOpenChange = {},
                        searchFocused = false,
                        onSearchFocusChange = {},
                        placeholder = "搜索本地歌曲...",
                    )
                }
            }
        }
    }

    @Test
    fun panelControlsPhone() {
        render("panel-controls-phone") {
            Surface {
                Box(Modifier.fillMaxWidth().padding(16.dp)) {
                    PanelControlsTab(
                        volume = 0.65f,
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
                        onSelectLyricStyle = {},
                        lyricStyleSettings = LyricStyleSettings(),
                        monetVisuals = MonetVisuals(),
                        onSetting = { _, _ -> },
                        animationIntensity = AnimationIntensity.NORMAL,
                        onCycleAnimationIntensity = {},
                        backgroundPreferences = dev.folia.domain.model.BackgroundPreferences(),
                        soraBackgroundTuning = dev.folia.domain.model.SoraBackgroundTuning(),
                        onSelectBackgroundMode = {},
                        onOpenLyricStyleSettings = null,
                        onOpenBackgroundSettings = null,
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
        }
    }

    private fun sampleTrack() = Track(
        id = "t1",
        uri = "file:///music/a.flac",
        title = "雨天的旧唱片",
        artist = "某位乐手",
        album = "练习曲",
        durationMs = 215_000,
    )

    private fun sampleSnapshot() = PlaybackSnapshot(
        status = PlaybackStatus.PLAYING,
        positionMs = 72_000,
        durationMs = 215_000,
        currentTrack = sampleTrack(),
        queueIndex = 2,
        queueSize = 18,
        repeatMode = RepeatMode.ALL,
    )

    private fun slot(action: PlayerControlSlotAction) = ControlSlotUi(
        action = action,
        icon = controlSlotIcon(action, RepeatMode.ALL, liked = false),
    )

    @Test
    fun capsuleRestPhone() {
        render("capsule-rest-phone") {
            Surface {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().padding(12.dp)) {
                        PlayerCapsule(
                            track = sampleTrack(),
                            snapshot = sampleSnapshot(),
                            loadCover = { _, _ -> null },
                            onPlayPause = {},
                            onNext = {},
                            onPrevious = {},
                            onSeek = {},
                            onOpenCommands = {},
                            onTapCapsule = {},
                            isPlayerScreen = true,
                            reducedMotion = true,
                            primarySlot = slot(PlayerControlSlotAction.LOOP),
                            secondarySlot = slot(PlayerControlSlotAction.LIKE),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun capsuleExpandedPhone() {
        render("capsule-expanded-phone") {
            Surface {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().padding(12.dp)) {
                        PlayerCapsule(
                            track = sampleTrack(),
                            snapshot = sampleSnapshot(),
                            loadCover = { _, _ -> null },
                            onPlayPause = {},
                            onNext = {},
                            onPrevious = {},
                            onSeek = {},
                            onOpenCommands = {},
                            onTapCapsule = {},
                            isPlayerScreen = true,
                            initialExpanded = true,
                            reducedMotion = true,
                            primarySlot = slot(PlayerControlSlotAction.LOOP),
                            secondarySlot = slot(PlayerControlSlotAction.LIKE),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun capsuleQuickPhone() {
        render("capsule-quick-phone") {
            Surface {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().padding(12.dp)) {
                        PlayerCapsule(
                            track = sampleTrack(),
                            snapshot = sampleSnapshot(),
                            loadCover = { _, _ -> null },
                            onPlayPause = {},
                            onNext = {},
                            onPrevious = {},
                            onSeek = {},
                            onOpenCommands = {},
                            onTapCapsule = {},
                            isPlayerScreen = true,
                            initialExpanded = true,
                            initialQuickVisible = true,
                            reducedMotion = true,
                            primarySlot = slot(PlayerControlSlotAction.LOOP),
                            secondarySlot = slot(PlayerControlSlotAction.LIKE),
                            quickActions = listOf(
                                slot(PlayerControlSlotAction.LIKE),
                                slot(PlayerControlSlotAction.SHUFFLE),
                                slot(PlayerControlSlotAction.ADD_TO_PLAYLIST),
                                slot(PlayerControlSlotAction.SUBTITLES),
                                slot(PlayerControlSlotAction.LYRIC_STYLE),
                            ),
                        )
                    }
                }
            }
        }
    }
}
