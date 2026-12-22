package dev.folia.domain.playerpanel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 播放页整体布局（底部档位迟滞 / 横屏分栏 / 大封面高度）的数值钉子。 */
class PlayerLayoutGeometryTest {

    @Test
    fun `窄于 944 进紧凑档且宽到 976 才回桌面档`() {
        assertEquals(PanelGeometry.BottomLayout.COMPACT, PanelGeometry.resolveBottomLayout(959f, null))
        assertEquals(PanelGeometry.BottomLayout.DESKTOP, PanelGeometry.resolveBottomLayout(960f, null))
        // 迟滞：944–975 沿用上一档
        assertEquals(PanelGeometry.BottomLayout.COMPACT, PanelGeometry.resolveBottomLayout(960f, PanelGeometry.BottomLayout.COMPACT))
        assertEquals(PanelGeometry.BottomLayout.DESKTOP, PanelGeometry.resolveBottomLayout(960f, PanelGeometry.BottomLayout.DESKTOP))
        assertEquals(PanelGeometry.BottomLayout.DESKTOP, PanelGeometry.resolveBottomLayout(976f, PanelGeometry.BottomLayout.COMPACT))
        assertEquals(PanelGeometry.BottomLayout.COMPACT, PanelGeometry.resolveBottomLayout(943f, PanelGeometry.BottomLayout.DESKTOP))
        assertEquals(PanelGeometry.BottomLayout.DESKTOP, PanelGeometry.resolveBottomLayout(944f, PanelGeometry.BottomLayout.DESKTOP))
    }

    @Test
    fun `底部基线与字幕净空按档位切换`() {
        assertEquals(16f, PanelGeometry.capsuleBaseBottom(PanelGeometry.BottomLayout.COMPACT))
        assertEquals(32f, PanelGeometry.capsuleBaseBottom(PanelGeometry.BottomLayout.DESKTOP))
        assertEquals(72f, PanelGeometry.subtitleClearance(PanelGeometry.BottomLayout.COMPACT))
        assertEquals(80f, PanelGeometry.subtitleClearance(PanelGeometry.BottomLayout.DESKTOP))
    }

    @Test
    fun `横竖屏都是覆盖式面板且胶囊在整窗居中`() {
        // 面板不随横屏变宽挤压主区：永远是 360（少内容页签 392 / 矮宽竖轨 560），被窗口宽 −2×16 夹住。
        assertEquals(360f, PanelGeometry.resolve(852f, 393f, hasHandle = true, docked = true).surfaceWidth)
        assertEquals(360f, PanelGeometry.resolve(393f, 852f, hasHandle = true, docked = true).surfaceWidth)
        assertEquals(360f, PanelGeometry.resolve(852f, 393f, hasHandle = true, docked = true, narrowTab = true).surfaceWidth)
        // 桌面档矮宽（480 高）走竖轨摊宽 560；少内容页签封顶 392。
        assertEquals(560f, PanelGeometry.resolve(1280f, 460f, hasHandle = true, docked = false).surfaceWidth)
        assertEquals(392f, PanelGeometry.resolve(1280f, 460f, hasHandle = true, docked = false, narrowTab = true).surfaceWidth)
        // 胶囊外层上限 544，左右内边距紧凑 12 / 桌面 16。
        assertEquals(544f, CapsuleGeometry.CAPSULE_OUTER_MAX)
        assertEquals(12f, CapsuleGeometry.capsuleSidePad(compact = true))
        assertEquals(16f, CapsuleGeometry.capsuleSidePad(compact = false))
    }

    @Test
    fun `大封面边长夹在最小 96 与内宽之间`() {
        assertEquals(336f, PanelGeometry.coverHeight(room = 648f, innerWidth = 336f))
        assertEquals(PanelGeometry.MIN_COVER, PanelGeometry.coverHeight(room = 180f, innerWidth = 336f))
        assertEquals(200f, PanelGeometry.coverHeight(room = 324f, innerWidth = 200f))
    }

    @Test
    fun `紧凑胶囊右距与最大宽`() {
        assertEquals(12f, CapsuleGeometry.dockCapsuleRight(393f))
        assertEquals(140f, CapsuleGeometry.dockCapsuleRight(800f))
        assertEquals((1200f - 520f) / 2f, CapsuleGeometry.dockCapsuleRight(1200f))
        assertEquals(520f, CapsuleGeometry.capsuleMaxWidth(compact = true))
        assertEquals(512f, CapsuleGeometry.capsuleMaxWidth(compact = false))
    }

    @Test
    fun `展开态行高常量与几何一致`() {
        assertEquals(30f, CapsuleGeometry.HEADER_ROW)
        assertEquals(22f, CapsuleGeometry.PROGRESS_ROW)
        assertEquals(108f, CapsuleGeometry.expandedHeight(CapsuleGeometry.HEADER_ROW, CapsuleGeometry.PROGRESS_ROW))
        assertFalse(CapsuleGeometry.dockCapsuleWidth(393f) <= 0f)
    }

    @Test
    fun `弹层默认在触发器下方铺满容器`() {
        val container = PopoverPlacement.Box(0f, 0f, 360f, 600f)
        val anchor = PopoverPlacement.Box(40f, 200f, 280f, 48f)
        assertEquals(344f, PopoverPlacement.fillWidth(container))
        val place = PopoverPlacement.place(anchor, layerHeight = 200f, container = container)
        assertEquals(PopoverPlacement.Side.UNDER, place.side)
        assertEquals(8f, place.left)
        assertEquals(254f, place.top)
        assertEquals(600f - 8f - 254f, place.maxHeight)
    }

    @Test
    fun `下方放不下且上方更宽裕时翻到上方`() {
        val container = PopoverPlacement.Box(0f, 0f, 360f, 500f)
        val anchor = PopoverPlacement.Box(40f, 380f, 280f, 48f)
        val place = PopoverPlacement.place(anchor, layerHeight = 260f, container = container)
        assertEquals(PopoverPlacement.Side.OVER, place.side)
        // 上方净空 = 380 - 6 - 8 = 366；层底贴 anchor.top - 6。
        assertEquals(366f, place.maxHeight)
        assertEquals(380f - 6f - 260f, place.top)
    }

    @Test
    fun `上下都放不下时选更宽裕的一侧并按可用高度截断`() {
        val container = PopoverPlacement.Box(0f, 0f, 360f, 320f)
        val anchor = PopoverPlacement.Box(40f, 140f, 280f, 48f)
        val rooms = PopoverPlacement.rooms(anchor, container)
        assertEquals(118f, rooms.under)
        assertEquals(126f, rooms.over)
        val place = PopoverPlacement.place(anchor, layerHeight = 300f, container = container)
        assertEquals(PopoverPlacement.Side.OVER, place.side)
        assertEquals(126f, place.maxHeight)
        // 层被截到可用高度：底边仍停在 anchor.top - gap 上方。
        assertEquals(140f - 6f - 126f, place.top)
    }
}
