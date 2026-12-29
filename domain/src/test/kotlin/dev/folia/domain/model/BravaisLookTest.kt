package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 透光档的纯规则（major `bravaisLook.ts`）。 */
class BravaisLookTest {

    @Test
    fun `reserved per block only exists for partial look`() {
        assertEquals(0, BravaisLook.resolveReservedPerBlock(LibraryWallLook.SOLID, 4))
        assertEquals(0, BravaisLook.resolveReservedPerBlock(LibraryWallLook.CLEAR, 4))
        assertEquals(4, BravaisLook.resolveReservedPerBlock(LibraryWallLook.PARTIAL, 4))
        assertEquals(6, BravaisLook.resolveReservedPerBlock(LibraryWallLook.PARTIAL, 99))
        assertEquals(1, BravaisLook.resolveReservedPerBlock(LibraryWallLook.PARTIAL, 0))
        assertEquals(3, BravaisLook.resolveReservedPerBlock(LibraryWallLookState(look = LibraryWallLook.PARTIAL)))
    }

    @Test
    fun `empty slots are windows in finite transparent layers`() {
        assertEquals(BravaisTileKind.WINDOW, BravaisLook.resolveEmptySlotKind(LibraryWallLook.SOLID, reserved = true, mode = BravaisWallMode.INFINITE))
        assertEquals(BravaisTileKind.WINDOW, BravaisLook.resolveEmptySlotKind(LibraryWallLook.SOLID, reserved = true, mode = BravaisWallMode.FINITE))
        assertEquals(BravaisTileKind.WALL, BravaisLook.resolveEmptySlotKind(LibraryWallLook.SOLID, reserved = false, mode = BravaisWallMode.FINITE))
        assertEquals(BravaisTileKind.WALL, BravaisLook.resolveEmptySlotKind(LibraryWallLook.PARTIAL, reserved = false, mode = BravaisWallMode.INFINITE))
        assertEquals(BravaisTileKind.WINDOW, BravaisLook.resolveEmptySlotKind(LibraryWallLook.PARTIAL, reserved = false, mode = BravaisWallMode.FINITE))
        assertEquals(BravaisTileKind.WINDOW, BravaisLook.resolveEmptySlotKind(LibraryWallLook.CLEAR, reserved = false, mode = BravaisWallMode.FINITE))
    }

    @Test
    fun `see-through face is clear content that is not expanded`() {
        assertTrue(BravaisLook.isSeeThroughFace(LibraryWallLook.CLEAR, BravaisTileKind.CONTENT, expanded = false))
        assertFalse(BravaisLook.isSeeThroughFace(LibraryWallLook.CLEAR, BravaisTileKind.CONTENT, expanded = true))
        assertFalse(BravaisLook.isSeeThroughFace(LibraryWallLook.CLEAR, BravaisTileKind.WINDOW, expanded = false))
        assertFalse(BravaisLook.isSeeThroughFace(LibraryWallLook.PARTIAL, BravaisTileKind.CONTENT, expanded = false))
        assertFalse(BravaisLook.isSeeThroughFace(LibraryWallLook.SOLID, BravaisTileKind.CONTENT, expanded = false))
    }

    @Test
    fun `face key distinguishes window wall and see-through content`() {
        assertEquals("window", BravaisLook.faceKey("item", BravaisTileKind.WINDOW, seeThrough = false))
        assertNull(BravaisLook.faceKey("item", BravaisTileKind.WALL, seeThrough = false))
        assertNull(BravaisLook.faceKey(null, BravaisTileKind.CONTENT, seeThrough = false))
        assertEquals("item", BravaisLook.faceKey("item", BravaisTileKind.CONTENT, seeThrough = false))
        assertEquals("~item", BravaisLook.faceKey("item", BravaisTileKind.CONTENT, seeThrough = true))
    }
}
