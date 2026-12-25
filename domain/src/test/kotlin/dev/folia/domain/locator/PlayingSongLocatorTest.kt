package dev.folia.domain.locator

import dev.folia.domain.model.LibraryCollectionDescriptor
import dev.folia.domain.model.Track
import dev.folia.domain.model.collectionKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「定位正在播放」纯规则：队列来源判定、页面作答步骤、来源落盘编解码。
 * 逐条对照 major `playingSongLocator.ts` / `resolveLocateStep.ts` / `usePlayingSongLocatorStore.ts`。
 */
class PlayingSongLocatorTest {

    private fun track(id: String) = Track(
        id = id,
        uri = "content://media/external/audio/media/$id",
        title = "曲目 $id",
        artist = "歌手",
        album = "专辑",
        durationMs = 180_000,
    )

    private val album = LibraryCollectionDescriptor.Local(
        id = "album:7",
        name = "测试专辑",
        type = "album",
        songIds = listOf("1", "2", "3"),
        coverAlbumId = 7,
        description = "歌手",
        trackCount = 3,
    )

    @Test
    fun `队列全是来源里的歌才算这张集合的`() {
        val source = PlaybackSource(album, setOf("1", "2", "3"))
        assertEquals(album, playbackSourceOf(source, listOf(track("1"), track("2")), track("2")))
        // 当前曲不在来源里：不算
        assertNull(playbackSourceOf(source, listOf(track("1")), track("9")))
        // 队列混入外来歌：不算
        assertNull(playbackSourceOf(source, listOf(track("1"), track("9")), track("1")))
        // 没有来源 / 没有当前曲：不算
        assertNull(playbackSourceOf(null, listOf(track("1")), track("1")))
        assertNull(playbackSourceOf(source, listOf(track("1")), songKey = null))
    }

    @Test
    fun `作答步骤与上游四步规则一致`() {
        // 在页面上：直接答 found（即使有过滤 / 还在加载）
        assertEquals(
            LocateStep.Answer(LocateAnswer.HERE),
            resolveLocateStep(isHere = true, isFiltered = true, waits = true, cardsStillArriving = true, hasReadFailed = true),
        )
        // 不在但被过滤：先清过滤
        assertEquals(
            LocateStep.Unfilter,
            resolveLocateStep(isHere = false, isFiltered = true, waits = false, cardsStillArriving = false, hasReadFailed = false),
        )
        // 等待型请求 + 卡片还在来：等
        assertEquals(
            LocateStep.Wait,
            resolveLocateStep(isHere = false, isFiltered = false, waits = true, cardsStillArriving = true, hasReadFailed = false),
        )
        // 自带按钮（waits=false）不等：卡片还在来也只能说「读不全」
        assertEquals(
            LocateStep.Answer(LocateAnswer.UNREAD),
            resolveLocateStep(isHere = false, isFiltered = false, waits = false, cardsStillArriving = true, hasReadFailed = false),
        )
        // 读失败：说「读不全」，不说「没有」
        assertEquals(
            LocateStep.Answer(LocateAnswer.UNREAD),
            resolveLocateStep(isHere = false, isFiltered = false, waits = true, cardsStillArriving = false, hasReadFailed = true),
        )
        // 列表完整、读成功、不在：明确说「这里没有」
        assertEquals(
            LocateStep.Answer(LocateAnswer.NOT_HERE),
            resolveLocateStep(isHere = false, isFiltered = false, waits = true, cardsStillArriving = false, hasReadFailed = false),
        )
    }

    @Test
    fun `队列接管判定：外来的歌才丢弃，同队列实例或混入外来歌继续等`() {
        val oldQueue = listOf(track("9"), track("8"))
        val asked = AskedQueue(
            collection = album,
            songKeys = setOf("1", "2"),
            queueRef = oldQueue,
            playing = "9",
        )
        // 仍是请求前那首旧歌：不是外来，继续等，不丢弃
        assertFalse(asked.shouldDrop("9"))
        // 旧歌之外的歌开始播（播放器接受了新队列或被别的播放顶掉）：丢弃
        assertTrue(asked.shouldDrop("7"))
        // 新队列里的歌不丢弃
        assertFalse(asked.shouldDrop("1"))
        // 队列实例没换（或混了外来歌）：继续等
        assertTrue(asked.shouldWait(oldQueue, sameQueueInstance = true))
        assertTrue(asked.shouldWait(listOf(track("1"), track("7")), sameQueueInstance = false))
        // 播放器换了队列、且全是这次请求的歌：可以提交来源
        assertFalse(asked.shouldWait(listOf(track("2"), track("1")), sameQueueInstance = false))
    }

    @Test
    fun `来源编解码往返保留集合与歌曲键`() {
        val source = PlaybackSource(
            collection = album,
            songKeys = setOf("1", "2", "online:netease:abc"),
        )
        val encoded = PlaybackSourceCodec.encode(source)
        val decoded = PlaybackSourceCodec.decode(encoded)
        assertEquals(source.collection, decoded?.collection)
        assertEquals(source.collection.collectionKey, decoded?.collection?.collectionKey)
        assertEquals(source.songKeys, decoded?.songKeys)
        // 坏数据返回 null，不抛
        assertNull(PlaybackSourceCodec.decode(""))
        assertNull(PlaybackSourceCodec.decode("v2\nxxx"))
        assertNull(PlaybackSourceCodec.decode("v1\nnot-a-descriptor\nabc"))
    }

    @Test
    fun `在线集合编解码保留 providerId`() {
        val online = LibraryCollectionDescriptor.Online(
            id = "pl-42",
            name = "每日推荐",
            type = "playlist",
            providerId = "netease",
            coverUrl = "https://example.invalid/cover.jpg",
            description = "为 你 推荐",
            trackCount = 30,
        )
        val decoded = dev.folia.domain.model.LibraryCollectionCodec.decode(
            dev.folia.domain.model.LibraryCollectionCodec.encode(online),
        )
        assertEquals(online, decoded)
        assertEquals(online.collectionKey, decoded?.collectionKey)
    }
}
