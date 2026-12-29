package dev.folia.domain.model

import dev.folia.domain.navigation.CollectionOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 换层种类与压栈起点（major `bravaisShift.ts` / `bravaisTransitions.ts`）。 */
class BravaisShiftTest {

    @Test
    fun `shift kind distinguishes push back replace enter exit`() {
        assertEquals(
            BravaisShiftKind.PUSH,
            resolveBravaisShiftKind(1, 2, CollectionOrigin.HOME, CollectionOrigin.HOME),
        )
        assertEquals(
            BravaisShiftKind.BACK,
            resolveBravaisShiftKind(2, 1, CollectionOrigin.HOME, CollectionOrigin.HOME),
        )
        assertEquals(
            BravaisShiftKind.REPLACE,
            resolveBravaisShiftKind(2, 2, CollectionOrigin.HOME, CollectionOrigin.HOME),
        )
        assertEquals(
            BravaisShiftKind.ENTER,
            resolveBravaisShiftKind(0, 1, null, CollectionOrigin.SEARCH),
        )
        assertEquals(
            BravaisShiftKind.EXIT,
            resolveBravaisShiftKind(1, 0, CollectionOrigin.PLAYER, null),
        )
        // 从首页墙打开根集合是 PUSH（不是 ENTER，下面还有首页墙）。
        assertEquals(
            BravaisShiftKind.PUSH,
            resolveBravaisShiftKind(0, 1, null, CollectionOrigin.HOME),
        )
    }

    @Test
    fun `record push origin keeps tile tap and falls back to focus`() {
        assertNull(recordBravaisPushOrigin(null, null, "2,3,0"))

        val fromFocus = recordBravaisPushOrigin(null, "home", "2,3,0")
        assertEquals(BravaisPendingOrigin("home", "2,3,0"), fromFocus)

        // 墙上点磁贴已经记下起点：beforePush 不覆盖。
        val fromTap = BravaisPendingOrigin("home", "1,1,4")
        assertEquals(fromTap, recordBravaisPushOrigin(fromTap, "home", "2,3,0"))

        // 别的层留下的起点不能给这一层用。
        assertEquals(BravaisPendingOrigin("album", "2,3,0"), recordBravaisPushOrigin(fromTap, "album", "2,3,0"))
        assertNull(recordBravaisPushOrigin(fromTap, "album", null))
    }

    @Test
    fun `take push origin only accepts matching layer`() {
        val origin = BravaisPendingOrigin("home", "2,3,0")
        assertEquals(origin, takeBravaisPushOrigin(origin, "home"))
        assertNull(takeBravaisPushOrigin(origin, "album"))
        assertNull(takeBravaisPushOrigin(null, "home"))
    }

    @Test
    fun `layer matches navigation by depth and trail`() {
        assertTrue(bravaisLayerMatchesNavigation(BravaisSurface.HOME, "home", 0, emptyList()))
        assertTrue(bravaisLayerMatchesNavigation(BravaisSurface.COLLECTION, "album:1", 1, listOf("album:1")))
        assertTrue(!bravaisLayerMatchesNavigation(BravaisSurface.HOME, "album:1", 1, listOf("album:1")))
        assertTrue(!bravaisLayerMatchesNavigation(BravaisSurface.COLLECTION, "album:1", 2, listOf("album:2", "artist:3")))
    }
}
