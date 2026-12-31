package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.model.Track
import dev.folia.domain.playerpanel.CapsuleGeometry
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.player.ui.feature.capsule.PlayerCapsule
import dev.folia.player.ui.feature.playerpanel.LyricPanelStatus
import dev.folia.player.ui.feature.playerpanel.PanelControlsTab
import dev.folia.player.ui.feature.playerpanel.PanelLyricTab
import dev.folia.player.ui.feature.playerpanel.PanelMetrics
import dev.folia.player.ui.feature.playerpanel.PanelQueueTab
import dev.folia.player.ui.feature.playerpanel.PanelSongHeader
import dev.folia.player.ui.feature.playerpanel.PanelTab
import dev.folia.player.ui.feature.playerpanel.UnifiedPanel
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 播放页整页布局出图（竖屏 + 横屏宽面板）：复用 `PlayerScreen` 同一套几何公式，
 * 只拼装真的 `UnifiedPanel / PanelSongHeader / PanelControlsTab / PanelQueueTab / PlayerCapsule`，
 * 用肉眼校验面板落点、折叠歌头、底部页签条、队列页与横屏宽面板两列布局。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class PlayerLayoutScreenshotTest {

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

    private fun sampleTrack(index: Int = 1) = Track(
        id = "t$index",
        uri = "file:///music/a.flac",
        title = if (index == 1) "雨天的旧唱片" else "夜航船 $index",
        artist = "某位乐手",
        album = "练习曲",
        durationMs = 215_000,
    )

    private fun sampleQueue() = List(12) { i ->
        Track(
            id = "q$i",
            uri = "file:///music/$i.flac",
            title = listOf("雨天的旧唱片", "夜航船", "旧书店", "晚风", "无人车站", "蓝色房间")[i % 6] + " ${i + 1}",
            artist = listOf("某位乐手", "白昼乐队", "林间")[i % 3],
            album = "练习曲",
            durationMs = 200_000L + i * 1000L,
        )
    }

    private fun sampleSnapshot() = PlaybackSnapshot(
        status = PlaybackStatus.PLAYING,
        positionMs = 72_000,
        durationMs = 215_000,
        currentTrack = sampleTrack(),
        queueIndex = 2,
        queueSize = 12,
        repeatMode = RepeatMode.ALL,
    )

    @Composable
    private fun PageHarness(
        widthDp: Float,
        heightDp: Float,
        selected: PanelTab,
        panelOpen: Boolean = true,
    ) {
        CompositionLocalProvider(
            LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
        ) {
            val landscape = PanelGeometry.isLandscape(widthDp, heightDp)
            val compactTier = PanelGeometry.resolveBottomLayout(widthDp, null) ==
                PanelGeometry.BottomLayout.COMPACT
            val baseBottomDp = PanelGeometry.capsuleBaseBottom(
                PanelGeometry.resolveBottomLayout(widthDp, null),
            )
            val panelEnd = when {
                landscape -> CapsuleGeometry.dockEdgePad(widthDp)
                compactTier -> CapsuleGeometry.dockCapsuleRight(widthDp)
                else -> CapsuleGeometry.dockEdgePad(widthDp)
            }
            val layout = if (landscape) {
                PanelGeometry.resolveLandscape(widthDp, endInset = panelEnd)
            } else {
                PanelGeometry.resolve(
                    windowWidth = widthDp,
                    windowHeight = heightDp,
                    hasHandle = true,
                    docked = compactTier,
                    narrowTab = selected.narrow,
                )
            }
            val track = sampleTrack()
            val tabs = PanelTab.visible(navidromeSignedIn = false, localTrack = false)
            val capsuleSidePad = CapsuleGeometry.capsuleSidePad(compactTier)
            val capsuleMaxWidthDp = minOf(CapsuleGeometry.CAPSULE_OUTER_MAX, widthDp)
            val colors = FoliaTheme.colors
            val handleSize = PanelGeometry.HANDLE_SIZE.dp

            Box(Modifier.fillMaxSize().background(colors.background)) {
                // 左主区占位（视觉/歌词层）
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .fillMaxWidth()
                        .padding(24.dp),
                ) {
                    Box(
                        Modifier
                            .size(((widthDp / 2f).coerceAtMost(240f)).dp)
                            .clip(CircleShape)
                            .background(colors.fill),
                    )
                }

                val header: @Composable (Boolean, androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp) -> Unit =
                    { isBig, coverRoom, surfaceWidth ->
                        PanelSongHeader(
                            track = track,
                            isBig = isBig,
                            coverRoom = coverRoom,
                            surfaceWidth = surfaceWidth,
                            loadCover = { _, _ -> null },
                            liked = true,
                            onToggleLike = {},
                            onShowCover = {},
                            onNavigateHome = {},
                            onLocate = {},
                            onOpenSettings = {},
                        )
                    }
                val content: @Composable androidx.compose.foundation.layout.ColumnScope.(PanelTab) -> Unit =
                    { tab ->
                        when (tab) {
                            PanelTab.CONTROLS -> PanelControlsTab(
                                volume = 0.65f,
                                onVolume = {},
                                muted = false,
                                onToggleMute = {},
                                repeatMode = RepeatMode.ALL,
                                onToggleLoop = {},
                                automixEnabled = true,
                                onToggleAutomix = {},
                                audioEffectsOn = true,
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
                                onOpenLyricStyleSettings = {},
                                onOpenBackgroundSettings = {},
                                themeSource = ThemeSource.DEFAULT,
                                hasCustomTheme = true,
                                onSelectThemeSource = {},
                                onOpenThemeEditor = {},
                                themeName = "午夜墨染",
                                isDaylight = false,
                                onSelectDaylight = {},
                                onGenerateTheme = {},
                                isGeneratingTheme = false,
                                canGenerateTheme = true,
                            )
                            PanelTab.QUEUE -> PanelQueueTab(
                                queue = sampleQueue(),
                                currentIndex = 2,
                                onPlayAt = {},
                                onMoveToNext = {},
                                onMoveToEnd = {},
                                onRemoveAt = {},
                                onShuffle = {},
                                canSavePlaylist = true,
                                onOpenScratchpad = {},
                                onOpenLattice = {},
                            )
                            PanelTab.COVER -> Box(Modifier.fillMaxWidth())
                            PanelTab.LYRICS -> PanelLyricTab(
                                status = LyricPanelStatus(
                                    sourceLabel = "本地文件",
                                    detail = "雨天的旧唱片.lrc · LRC · 42 行",
                                ),
                                offsetMs = 0,
                                localPriority = "local",
                                formatOrder = "lrc",
                                onOffsetChange = {},
                                onLocalPriorityChange = {},
                                onFormatOrderChange = {},
                                onRematch = {},
                            )
                            else -> Column {}
                        }
                    }

                val panelBottom = if (landscape || compactTier) {
                    baseBottomDp + PanelGeometry.HAND_ROOM + PanelGeometry.DOCK_SURFACE_ABOVE_CAPSULE
                } else {
                    baseBottomDp + if (layout.short) PanelGeometry.SHORT_HAND_ROOM else PanelGeometry.HAND_ROOM
                }
                val maxPanelHeight = (heightDp.dp - layout.topMargin.dp - panelBottom.dp).coerceAtLeast(120.dp)
                UnifiedPanel(
                    visible = panelOpen,
                    layout = layout,
                    maxHeight = maxPanelHeight,
                    tabs = tabs,
                    selected = selected,
                    onSelect = {},
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = panelEnd.dp, bottom = panelBottom.dp),
                    header = header,
                    content = content,
                )

                Box(Modifier.fillMaxSize()) {
                    PlayerCapsule(
                        track = track,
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
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = capsuleMaxWidthDp.dp)
                            .fillMaxWidth()
                            .padding(
                                start = capsuleSidePad.dp,
                                end = capsuleSidePad.dp,
                                bottom = baseBottomDp.dp,
                            ),
                    )
                    // 面板手柄占位：横竖屏同一位置（紧凑档挂在胶囊右端，其余贴右下）。
                    val handleEnd = if (compactTier) {
                        CapsuleGeometry.dockCapsuleRight(widthDp) +
                            PanelGeometry.DOCK_HANDLE_INSET -
                            (PanelGeometry.HANDLE_SIZE - PanelGeometry.COMPACT_COMPANION_SIZE) / 2f
                    } else {
                        CapsuleGeometry.dockEdgePad(widthDp)
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = handleEnd.dp, bottom = baseBottomDp.dp)
                            .size(handleSize)
                            .clip(CircleShape)
                            .background(colors.fill)
                            .border(1.dp, colors.line2, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = FoliaIcons.Tune,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun panelControlsPortraitPhone() {
        render("player-layout-controls-portrait") {
            PageHarness(widthDp = 393f, heightDp = 852f, selected = PanelTab.CONTROLS)
        }
    }

    @Test
    fun panelQueuePortraitPhone() {
        render("player-layout-queue-portrait") {
            PageHarness(widthDp = 393f, heightDp = 852f, selected = PanelTab.QUEUE)
        }
    }

    @Test
    fun panelCoverPortraitPhone() {
        render("player-layout-cover-portrait") {
            PageHarness(widthDp = 393f, heightDp = 852f, selected = PanelTab.COVER)
        }
    }

    @Test
    fun capsulePortraitCentered() {
        render("player-layout-capsule-portrait") {
            PageHarness(widthDp = 393f, heightDp = 852f, selected = PanelTab.CONTROLS, panelOpen = false)
        }
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun panelControlsLandscapeWide() {
        render("player-layout-controls-landscape") {
            PageHarness(widthDp = 852f, heightDp = 393f, selected = PanelTab.CONTROLS)
        }
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun panelQueueLandscapeWide() {
        render("player-layout-queue-landscape") {
            PageHarness(widthDp = 852f, heightDp = 393f, selected = PanelTab.QUEUE)
        }
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun panelCoverLandscapeWide() {
        render("player-layout-cover-landscape") {
            PageHarness(widthDp = 852f, heightDp = 393f, selected = PanelTab.COVER)
        }
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun panelLyricsLandscapeWide() {
        render("player-layout-lyrics-landscape") {
            PageHarness(widthDp = 852f, heightDp = 393f, selected = PanelTab.LYRICS)
        }
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun capsuleLandscapeClosedCentered() {
        render("player-layout-capsule-landscape-closed") {
            PageHarness(widthDp = 852f, heightDp = 393f, selected = PanelTab.CONTROLS, panelOpen = false)
        }
    }
}
