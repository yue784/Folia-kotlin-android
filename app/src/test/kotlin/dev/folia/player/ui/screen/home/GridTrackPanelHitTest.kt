package dev.folia.player.ui.screen.home

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.Track
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 集合页曲目侧栏的触控命中回归：
 * 视觉按钮 32dp，但触控热区 44dp 必须整体可点；外圈落点不能漏到整行播放，
 * 否则表现就是「点收藏/入队/关闭没反应，反而开始播放」。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class GridTrackPanelHitTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tracks = listOf(
        Track(
            id = "t1",
            uri = "file:///t1",
            title = "第一首",
            artist = "歌手甲",
            album = "专辑",
            durationMs = 200_000L,
        ),
        Track(
            id = "t2",
            uri = "file:///t2",
            title = "第二首",
            artist = "歌手乙",
            album = "专辑",
            durationMs = 210_000L,
        ),
    )

    private fun setPanel(
        onPlay: (Int) -> Unit = {},
        onClose: () -> Unit = {},
        onCollect: (Track) -> Unit = {},
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT)) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        GridTrackPanel(
                            open = true,
                            onClose = onClose,
                            title = "测试集合",
                            tracks = tracks,
                            loadCover = { _, _ -> null },
                            focusedIndex = 0,
                            onPlay = onPlay,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .width(320.dp)
                                .height(600.dp),
                            onCollect = onCollect,
                            onEnqueue = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `标题栏关闭钮的 44dp 外圈也能点到`() {
        var closed = 0
        var played = -1
        setPanel(onPlay = { played = it }, onClose = { closed++ })

        val node = compose.onNodeWithContentDescription("关闭曲目列表")
        val semantics = node.fetchSemanticsNode()
        val density = semantics.layoutInfo.density
        with(density) {
            assertTrue(
                "关闭钮的触控热区应至少 44dp，实际 ${semantics.boundsInRoot.width.toDp()}",
                semantics.boundsInRoot.width.toDp() >= 43.dp,
            )
        }

        node.performTouchInput { click(Offset(2.dp.toPx(), centerY)) }
        compose.waitForIdle()

        assertEquals(1, closed)
        assertEquals(-1, played)
    }

    @Test
    fun `行尾收藏钮外圈命中收藏而不触发整行播放`() {
        var played = -1
        var collected: Track? = null
        setPanel(onPlay = { played = it }, onCollect = { collected = it })

        val node = compose.onAllNodesWithContentDescription("收进速记簿")[0]
        val semantics = node.fetchSemanticsNode()
        val density = semantics.layoutInfo.density
        with(density) {
            assertTrue(
                "行尾按钮的热区应至少 44dp，实际 ${semantics.boundsInRoot.width.toDp()}",
                semantics.boundsInRoot.width.toDp() >= 43.dp,
            )
        }

        node.performTouchInput { click(Offset(2.dp.toPx(), centerY)) }
        compose.waitForIdle()

        assertEquals("t1", collected?.id)
        assertEquals(-1, played)
    }

    @Test
    fun `点行内标题仍触发整行播放`() {
        var played = -1
        setPanel(onPlay = { played = it })

        compose.onNodeWithText("第一首").performTouchInput { click(center) }
        compose.waitForIdle()

        assertEquals(0, played)
    }

    @Test
    fun `落在面板上的触摸不会穿透到底下的墙`() {
        var wallPresses = 0
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides FoliaColors.from(DomainFoliaTheme.MIDNIGHT)) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        // 模拟面板下面的六边形墙：整屏指针输入节点。
                        Box(
                            Modifier.fillMaxSize().pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.type == PointerEventType.Press) wallPresses++
                                    }
                                }
                            },
                        )
                        GridTrackPanel(
                            open = true,
                            onClose = {},
                            title = "测试集合",
                            tracks = tracks,
                            loadCover = { _, _ -> null },
                            focusedIndex = 0,
                            onPlay = {},
                            modifier = Modifier
                                .align(Alignment.Center)
                                .width(320.dp)
                                .height(600.dp),
                            onCollect = {},
                            onEnqueue = {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        // 面板居中 320x600（屏幕 393x852dp），点面板内靠下的空白处。
        compose.onRoot().performTouchInput { click(Offset(centerX, height - 150.dp.toPx())) }
        compose.waitForIdle()

        assertEquals("面板内的触摸不应落到下面的墙上", 0, wallPresses)
    }
}
