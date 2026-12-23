package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 契约 11 号 §3 的五条关键规则（每条都对应 sonnet 里防过的一个 bug）。 */
class LibraryWallLookRulesTest {

    @Test
    fun `窗数越界钳到边界而不是回默认`() {
        assertEquals(1, LibraryWallLookRules.clampWindowsPerBlock(0))
        assertEquals(1, LibraryWallLookRules.clampWindowsPerBlock(-3))
        assertEquals(6, LibraryWallLookRules.clampWindowsPerBlock(9))
        assertEquals(3, LibraryWallLookRules.clampWindowsPerBlock(3))
    }

    @Test
    fun `窗数占比按 12 格四舍五入`() {
        assertEquals(8, LibraryWallLookRules.windowSharePercent(1))
        assertEquals(25, LibraryWallLookRules.windowSharePercent(3))
        assertEquals(50, LibraryWallLookRules.windowSharePercent(6))
    }

    @Test
    fun `竖屏判定留出 10 的缓冲`() {
        assertTrue(LibraryWallLookRules.isPortraitWall(100f, 110f))
        assertFalse(LibraryWallLookRules.isPortraitWall(100f, 109f))
        assertFalse(LibraryWallLookRules.isPortraitWall(0f, 0f))
    }

    @Test
    fun `信息条方向按墙面实测尺寸解析`() {
        assertTrue(LibraryWallLookRules.resolveSeamHorizontal(LibraryWallSeamDirection.AUTO, portrait = true))
        assertFalse(LibraryWallLookRules.resolveSeamHorizontal(LibraryWallSeamDirection.AUTO, portrait = false))
        assertFalse(LibraryWallLookRules.resolveSeamHorizontal(LibraryWallSeamDirection.AUTO_REVERSE, portrait = true))
        assertTrue(LibraryWallLookRules.resolveSeamHorizontal(LibraryWallSeamDirection.AUTO_REVERSE, portrait = false))
        assertTrue(LibraryWallLookRules.resolveSeamHorizontal(LibraryWallSeamDirection.HORIZONTAL, portrait = true))
        assertFalse(LibraryWallLookRules.resolveSeamHorizontal(LibraryWallSeamDirection.VERTICAL, portrait = false))
    }

    @Test
    fun `只有部分透明档开窗`() {
        assertEquals(0, LibraryWallLookRules.visibleWindows(LibraryWallLook.SOLID, 3))
        assertEquals(0, LibraryWallLookRules.visibleWindows(LibraryWallLook.CLEAR, 6))
        assertEquals(6, LibraryWallLookRules.visibleWindows(LibraryWallLook.PARTIAL, 9))
        assertEquals(3, LibraryWallLookRules.visibleWindows(LibraryWallLook.PARTIAL, 3))
    }

    @Test
    fun `缝始终透明时实色预设不生效`() {
        assertFalse(LibraryWallLookRules.seamStyleApplies(seamClear = true))
        assertTrue(LibraryWallLookRules.seamStyleApplies(seamClear = false))
    }

    @Test
    fun `默认墙面偏好对齐 major`() {
        val state = LibraryWallLookState()
        assertEquals(LibraryWallSeamDirection.AUTO, state.seamDirection)
        assertTrue(state.homeWideSeam)
        assertTrue(state.collectionTilt)
        assertFalse(state.homeFinite)
        assertTrue(state.seamClear)
        assertEquals(LibraryWallLook.SOLID, state.look)
    }
}
