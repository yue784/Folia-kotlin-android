package dev.folia.player.ui.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.BravaisLayoutStyle
import dev.folia.domain.model.BravaisScalePolicy
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.ui.feature.bravais.BravaisCardUi
import dev.folia.player.ui.feature.bravais.BravaisStage
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 展开卡上的控件到底能不能点。
 *
 * 手势层（拖动 / 点击命中）盖在墙之上，它会把任何一次点击当成「点了这张卡」。
 * 展开卡底部的 transport 画在墙层里，如果手势层不把它排除，点「暂停」就同时触发一次选卡
 * ——看起来像按钮没接功能：音乐被重播盖掉了。
 *
 * 这里用真实触摸事件（performTouchInput）而不是语义动作（performClick），
 * 后者绕过命中测试，测不出这个 bug。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class LatticeChromeHitTest {  // 层级回归：控件必须在手势层之上

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun queue(count: Int): List<BravaisCardUi> = List(count) { i ->
        BravaisCardUi(
            id = "t$i",
            name = "队列第 ${i + 1} 首",
            subtitle = "某位乐手",
            tag = "%02d".format(i + 1),
            coverAlbumId = -1,
            trackCount = 1,
            isTrack = true,
        )
    }

    private fun stage(
        items: List<BravaisCardUi>,
        onSelect: () -> Unit,
        onChromeClick: () -> Unit,
    ): @androidx.compose.runtime.Composable () -> Unit = {
        CompositionLocalProvider(
            LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT),
        ) {
            Box(Modifier.fillMaxSize().background(Color(0xFF101014))) {
                BravaisStage(
                    items = items,
                    look = LibraryWallLookState(look = LibraryWallLook.SOLID),
                    loadCover = { _, _ -> null },
                    onSelectItem = { onSelect() },
                    surface = BravaisSurface.COLLECTION,
                    seamLevel = BravaisSeamLevel.HIDDEN,
                    scalePolicy = BravaisScalePolicy.LATTICE,
                    layoutStyle = BravaisLayoutStyle.SCATTER,
                    modifier = Modifier.fillMaxSize(),
                    currentCardId = "t7",
                    reducedMotion = true,
                    dynamicBackground = false,
                    autoExpandCardId = "t7",
                    followPlayingSong = true,
                    expandedChrome = { _, _ ->
                        Box(
                            modifier = Modifier
                                .size(120.dp)
                                .testTag("chrome")
                                .background(Color.White.copy(alpha = 0.16f))
                                .clickable { onChromeClick() },
                        )
                    },
                    seam = {},
                )
            }
        }
    }

    @Test
    fun `点展开卡上的控件只触发控件、不触发选卡`() {
        var selected = 0
        var clicked = 0
        compose.mainClock.autoAdvance = false
        compose.setContent(stage(queue(18), onSelect = { selected += 1 }, onChromeClick = { clicked += 1 }))
        compose.mainClock.advanceTimeBy(1500)

        compose.onNodeWithTag("chrome").performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(300)

        assertEquals("控件应被点中一次（clicked=$clicked selected=$selected）", 1, clicked)
        assertEquals("手势层不该把它当成点卡（clicked=$clicked selected=$selected）", 0, selected)
    }

    @Test
    fun `在卡身上拖动只拖墙、不选卡`() {
        // 墙层盖在手势层之上后，要确认拖动仍然从卡身起手：卡身没有 pointerInput，
        // down 会落到下面那一层，拖动超过阈值后不再算点击。
        var selected = 0
        compose.mainClock.autoAdvance = false
        compose.setContent(stage(queue(18), onSelect = { selected += 1 }, onChromeClick = {}))
        compose.mainClock.advanceTimeBy(1500)

        compose.onRoot().performTouchInput {
            swipe(start = center, end = center + Offset(0f, -220.dp.toPx()), durationMillis = 300)
        }
        compose.mainClock.advanceTimeBy(400)

        assertEquals("拖动不应被当成点卡", 0, selected)
    }

    @Test
    fun `点展开卡上非控件区域仍然算选卡`() {
        var selected = 0
        var clicked = 0
        compose.mainClock.autoAdvance = false
        compose.setContent(stage(queue(18), onSelect = { selected += 1 }, onChromeClick = { clicked += 1 }))
        compose.mainClock.advanceTimeBy(1500)

        // 卡是 6×6 格（808 世界 dp ≈ 420 屏幕 dp），居中；往上 150dp 还在卡里、但在控件区之外。
        compose.onRoot().performTouchInput { click(Offset(center.x, center.y - 150.dp.toPx())) }
        compose.mainClock.advanceTimeBy(300)

        assertEquals("点卡身应触发一次选卡", 1, selected)
        assertEquals("没点到控件", 0, clicked)
    }
}
