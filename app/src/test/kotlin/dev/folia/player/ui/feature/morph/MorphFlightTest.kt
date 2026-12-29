package dev.folia.player.ui.feature.morph

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MorphFlightTest {
    private val from = Rect(10f, 20f, 110f, 170f)
    private val to = Rect(200f, 300f, 300f, 450f)

    @Test
    fun `top level exit needs a home launch and lands on the exact home card`() {
        val controller = MorphFlightController()
        assertFalse(controller.armExit(7L, from))

        controller.launch(coverAlbumId = 7L, from = from, sourceId = "album-7")
        assertEquals("album-7", controller.lastHomeSourceId)

        assertTrue(controller.armExit(9L, from))
        val outbound = controller.flight!!
        assertEquals(MorphFlight.Direction.OUT, outbound.direction)
        assertFalse(outbound.nested)
        assertEquals("album-7", outbound.homeSourceId)

        controller.landReturn(to, coverAlbumId = 7L)
        assertEquals(to, controller.flight!!.to)
        assertEquals(7L, controller.flight!!.toCoverAlbumId)

        assertTrue(controller.markLanded(outbound.sequence))
        assertEquals(MorphHandover.NONE, controller.handover)
        controller.clear(outbound.sequence)
        assertNull(controller.flight)
        assertNull(controller.lastHomeCoverAlbumId)
        assertNull(controller.lastHomeSourceId)
    }

    @Test
    fun `nested exit works without a home launch and keeps last home intact`() {
        val controller = MorphFlightController()
        assertTrue(controller.armExit(42L, from, nested = true))
        val outbound = controller.flight!!
        assertEquals(MorphFlight.Direction.OUT, outbound.direction)
        assertTrue(outbound.nested)
        assertNull(outbound.homeSourceId)

        controller.landReturn(to, coverAlbumId = 43L)
        assertEquals(to, controller.flight!!.to)
        assertTrue(controller.markLanded(outbound.sequence))
        controller.clear(outbound.sequence)

        // 嵌套返程不释放 lastHome（顶层返程才释放）。
        controller.launch(coverAlbumId = 1L, from = from, sourceId = "home-1")
        assertTrue(controller.armExit(42L, from, nested = true))
        controller.clear(controller.flight!!.sequence)
        assertEquals(1L, controller.lastHomeCoverAlbumId)
        assertEquals("home-1", controller.lastHomeSourceId)
    }

    @Test
    fun `inbound handover distinguishes plain turn and alone`() {
        val controller = MorphFlightController()

        controller.launch(coverAlbumId = 5L, from = from, sourceId = "card-5")
        controller.land(to, heroCoverAlbumId = 5L)
        val same = controller.flight!!
        assertTrue(controller.markLanded(same.sequence))
        assertEquals(MorphHandover.PLAIN, controller.handover)
        assertEquals(5L, controller.lastHomeCoverAlbumId)
        controller.clear(same.sequence)
        assertEquals(5L, controller.lastHomeCoverAlbumId)

        controller.launch(coverAlbumId = 5L, from = from, sourceId = "card-5")
        controller.land(to, heroCoverAlbumId = 8L)
        val different = controller.flight!!
        assertTrue(controller.markLanded(different.sequence))
        assertEquals(MorphHandover.TURN, controller.handover)
        controller.clear(different.sequence)

        controller.launch(coverAlbumId = 5L, from = from, sourceId = "card-5")
        val alone = controller.flight!!
        assertTrue(controller.markLanded(alone.sequence))
        assertEquals(MorphHandover.ALONE, controller.handover)
        controller.clear(alone.sequence)
    }
}
