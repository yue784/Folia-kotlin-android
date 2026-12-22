package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import dev.folia.domain.playerpanel.CapsuleGeometry
import dev.folia.domain.playerpanel.PanelGeometry
import dev.folia.domain.playerpanel.PanelLayout
import dev.folia.player.ui.feature.capsule.PlayerCapsule
import dev.folia.player.ui.feature.playerpanel.PanelControlsTab
import dev.folia.player.ui.feature.playerpanel.PanelMetrics
import dev.folia.player.ui.feature.playerpanel.PanelSongHeader
import dev.folia.player.ui.feature.playerpanel.PanelTab
import dev.folia.player.ui.feature.playerpanel.UnifiedPanel
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.FoliaSpacing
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
 * 播放页整页布局出图（竖屏 + 横屏分栏）：复用 `PlayerScreen` 同一套几何公式，
 * 只拼装真的 `UnifiedPanel / PanelSongHeader / PanelControlsTab / PlayerCapsule`，
 * 用肉眼校验面板落点、折叠歌头、底部页签条与横屏左右分栏。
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
            val compactTier = PanelGeometry.resolveBottomLayout(widthDp, null) ==
                PanelGeometry.BottomLayout.COMPACT
            val baseBottomDp = PanelGeometry.capsuleBaseBottom(
                PanelGeometry.resolveBottomLayout(widthDp, null),
            )
            // 覆盖式面板：主区 / 歌词 / 胶囊永远按整窗宽适配，面板只浮在右下角。
            val layout = PanelGeometry.resolve(
                windowWidth = widthDp,
                windowHeight = heightDp,
                hasHandle = true,
                docked = compactTier,
                narrowTab = selected.narrow,
            )
            val maxPanelHeight = PanelMetrics.maxHeight(heightDp, layout, baseBottomDp)
            val track = sampleTrack()
            val tabs = PanelTab.visible(navidromeSignedIn = false, localTrack = false)
            val capsuleSidePad = CapsuleGeometry.capsuleSidePad(compactTier)
            val capsuleMaxWidthDp = minOf(CapsuleGeometry.CAPSULE_OUTER_MAX, widthDp)
            val colors = FoliaTheme.colors

            Box(Modifier.fillMaxSize().background(colors.background)) {
                // 左主区占位（视觉/歌词层）
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .fillMaxWidth()
                        .padding(FoliaSpacing.lg),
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
                                repeatMode = RepeatMode.ALL,
                                onRepeatMode = {},
                                onOpenConsole = {},
                                onOpenLyricStyleSettings = {},
                        onOpenBackgroundSettings = {},
                                lyricStyle = dev.folia.domain.model.LyricVisualStyle.MONET,
                                themeName = "午夜",
                                isDaylight = false,
                                automixEnabled = true,
                                audioEffectsOn = true,
                            )
                            PanelTab.COVER -> Box(Modifier.fillMaxWidth())
                            else -> Column {}
                        }
                    }

                val panelBottom = if (compactTier) {
                    baseBottomDp + CapsuleGeometry.REST_HEIGHT + PanelGeometry.DOCK_SURFACE_ABOVE_CAPSULE
                } else {
                    baseBottomDp + if (layout.short) PanelGeometry.SHORT_HAND_ROOM else PanelGeometry.HAND_ROOM
                }
                val panelEnd = if (compactTier) {
                    CapsuleGeometry.dockCapsuleRight(widthDp)
                } else {
                    CapsuleGeometry.dockEdgePad(widthDp)
                }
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
                        form = dev.folia.domain.playerpanel.CapsuleForm.REST,
                        track = track,
                        snapshot = sampleSnapshot(),
                        loadCover = { _, _ -> null },
                        onTapForm = {},
                        onPlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onSeek = {},
                        onCycleRepeat = {},
                        onShuffle = {},
                        onOpenPanel = {},
                        reducedMotion = true,
                        hidePanelButton = true,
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
    fun panelControlsLandscapeOverlay() {
        render("player-layout-controls-landscape") {
            PageHarness(widthDp = 852f, heightDp = 393f, selected = PanelTab.CONTROLS)
        }
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-xxhdpi")
    fun panelCoverLandscapeOverlay() {
        render("player-layout-cover-landscape") {
            PageHarness(widthDp = 852f, heightDp = 393f, selected = PanelTab.COVER)
        }
    }
}
