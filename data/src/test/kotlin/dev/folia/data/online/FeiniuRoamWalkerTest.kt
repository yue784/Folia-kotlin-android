package dev.folia.data.online

import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 漫游链的攒歌规则。
 *
 * 飞牛的漫游是一首一首往前走的（每首一次请求），所以这里的三条规则直接决定电台会不会
 * 「卡住」：同一首被算两次、队列里已有的又进来一次、游标不动时还在死循环。
 */
class FeiniuRoamWalkerTest {

    private fun song(id: String) = OnlineSong(
        id = id,
        name = "歌 $id",
        artists = listOf(OnlineArtist(name = "歌手")),
        sourceRef = PlaybackSourceRef.Online(providerId = "feiniu", mediaId = id),
    )

    @Test
    fun `同一首只收一次`() {
        val walker = FeiniuRoamWalker(limit = 10)
        assertTrue(walker.accept(song("a")))
        assertFalse(walker.accept(song("a")))
        assertEquals(1, walker.size)
    }

    @Test
    fun `队列里已有的歌不再收`() {
        val walker = FeiniuRoamWalker(limit = 10, exclude = setOf("feiniu:a"))
        assertFalse(walker.accept(song("a")))
        assertTrue(walker.accept(song("b")))
        assertEquals(listOf("b"), walker.result().map { it.id })
    }

    @Test
    fun `空节点不算数`() {
        val walker = FeiniuRoamWalker(limit = 3)
        assertFalse(walker.accept(null))
        assertEquals(0, walker.size)
    }

    @Test
    fun `攒够了就不再走`() {
        val walker = FeiniuRoamWalker(limit = 2)
        walker.accept(song("a"))
        assertTrue(walker.canWalk("cursor-1"))
        walker.accept(song("b"))
        // 够数之后即使游标还在，也不该再发请求——每次多一首就是多一次 NAS 往返。
        assertFalse(walker.canWalk("cursor-1"))
    }

    @Test
    fun `游标不动时就收手`() {
        val walker = FeiniuRoamWalker(limit = 10)
        assertTrue(walker.canWalk("same"))
        walker.markWalked("same")
        // 服务端把同一个 roamId 还回来：再请求只会拿到同一首，认出来就停。
        assertFalse(walker.canWalk("same"))
        assertTrue(walker.canWalk("next"))
    }

    @Test
    fun `没有游标就不走`() {
        val walker = FeiniuRoamWalker(limit = 10)
        assertFalse(walker.canWalk(null))
        assertFalse(walker.canWalk(""))
    }
}
