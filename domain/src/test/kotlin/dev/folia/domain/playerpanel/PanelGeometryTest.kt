package dev.folia.domain.playerpanel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 契约 20 号 §二 / §六：面板外壳几何与矮屏可用性。 */
class PanelGeometryTest {

    @Test
    fun phoneUsesStandardSurfaceAndHandleRoom() {
        val l = PanelGeometry.resolve(windowWidth = 393f, windowHeight = 852f, hasHandle = true)
        assertEquals(360f, l.surfaceWidth)
        assertEquals(60f, l.handleRoom)
        assertEquals(56f, l.topMargin)
        assertFalse(l.short)
        assertFalse(l.useRail)
        assertTrue(l.docked)
    }

    @Test
    fun shortScreenCompressesMargins() {
        val l = PanelGeometry.resolve(windowWidth = 1280f, windowHeight = 390f, hasHandle = true, docked = false)
        assertTrue(l.short)
        assertEquals(52f, l.handleRoom)
        assertEquals(16f, l.topMargin)
        // 1280 − 32 = 1248 ≥ 560 且矮而宽 → 摊宽 + 竖轨
        assertTrue(l.useRail)
        assertEquals(560f, l.surfaceWidth)
        assertEquals(52f, l.railWidth)
    }

    @Test
    fun shortButNarrowKeepsRailOff() {
        val l = PanelGeometry.resolve(windowWidth = 360f, windowHeight = 390f, hasHandle = true)
        assertTrue(l.short)
        assertFalse(l.useRail)
        // 360 − 32 = 328 < 360，被可用宽夹住
        assertEquals(336f, l.surfaceWidth)
    }

    @Test
    fun narrowTabCapsWideSurfaceAt392() {
        val l = PanelGeometry.resolve(
            windowWidth = 1280f,
            windowHeight = 390f,
            hasHandle = true,
            docked = false,
            narrowTab = true,
        )
        assertEquals(392f, l.surfaceWidth)
        assertTrue(l.useRail)
    }

    fun dockedShrinksToSurface360() {
        val l = PanelGeometry.resolve(windowWidth = 900f, windowHeight = 900f, hasHandle = true, docked = true)
        assertEquals(360f, l.surfaceWidth)
        assertFalse(l.useRail)
    }

    @Test
    fun desktopKeepsSurface360() {
        val l = PanelGeometry.resolve(windowWidth = 1440f, windowHeight = 900f, hasHandle = true, docked = false)
        assertEquals(360f, l.surfaceWidth)
        assertFalse(l.docked)
    }

    @Test
    fun maxHeightSubtractsHandleRoom() {
        val l = PanelGeometry.resolve(windowWidth = 393f, windowHeight = 852f, hasHandle = true)
        assertEquals(852f - 56f - 60f, PanelGeometry.maxHeight(852f, l))
    }

    @Test
    fun maxHeightUsesBareGapWithoutHandle() {
        val l = PanelGeometry.resolve(windowWidth = 393f, windowHeight = 852f, hasHandle = false)
        assertEquals(852f - 56f - 8f, PanelGeometry.maxHeight(852f, l))
    }

    @Test
    fun maxHeightHasFloorSoShortScreenStaysUsable() {
        val l = PanelGeometry.resolve(windowWidth = 393f, windowHeight = 120f, hasHandle = true)
        assertEquals(120f, PanelGeometry.maxHeight(120f, l))
    }

    @Test
    fun bodyTopOffsetIsGapPlusLinePlusUnder() {
        assertEquals(21f, PanelGeometry.bodyTopOffset())
    }

    @Test
    fun dockThresholdIsNineSixty() {
        assertTrue(PanelGeometry.isDock(959f))
        assertFalse(PanelGeometry.isDock(960f))
    }

    @Test
    fun shortThresholdIsFourEighty() {
        assertTrue(PanelGeometry.isShort(479f))
        assertFalse(PanelGeometry.isShort(480f))
    }

    @Test
    fun surfaceNeverOverflowsWindow() {
        val l = PanelGeometry.resolve(windowWidth = 200f, windowHeight = 800f, hasHandle = true)
        assertTrue(l.surfaceWidth <= 200f - 2 * CapsuleGeometry.dockCapsuleRight(200f) + 0.001f)
    }
}
