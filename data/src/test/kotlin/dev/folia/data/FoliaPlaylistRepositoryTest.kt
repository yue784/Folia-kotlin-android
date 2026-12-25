package dev.folia.data

import androidx.room.Room
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.repository.FoliaPlaylistRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 歌单仓储在真 Room（内存库）上的行为。
 *
 * 这组用例存在的理由是一次真实事故：歌单头曾经用 `OnConflictStrategy.REPLACE` 更新
 * `updatedAt`，而条目表对歌单头有 `ON DELETE CASCADE`。SQLite 的 REPLACE 是「删旧行 +
 * 插新行」，于是「加歌后顺手 touch 一下」把刚写进去的条目整批级联删了：事务提交成功、
 * `added` 是正数、界面提示成功，打开却是空歌单。纯函数测试抓不到，必须落库验证。
 *
 * 因此每个写操作后都要**重新读一遍库里有什么**，而不是相信返回值。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FoliaPlaylistRepositoryTest {

    private lateinit var db: FoliaPlaylistDatabase
    private lateinit var repository: FoliaPlaylistRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            FoliaPlaylistDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = RoomFoliaPlaylistRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `新建后加歌，条目与条目数都真的落库`() = runBlocking {
        val playlist = repository.create("通勤")
        val result = repository.addEntries(
            playlist.id,
            listOf(PlaylistEntryRef.Local("t1"), PlaylistEntryRef.Local("t2")),
        )

        assertEquals(2, result.added)
        // 关键断言：不能只看 added，要回库确认条目还在。
        val stored = repository.playlist(playlist.id)
        assertNotNull(stored)
        assertEquals(listOf("local:t1", "local:t2"), stored!!.entries.map { it.ref.key })
        assertEquals(2, summaryOf(playlist.id).entryCount)
    }

    @Test
    fun `连续加两批歌不会把前一批冲掉`() = runBlocking {
        val playlist = repository.create("两批")

        repository.addEntries(playlist.id, listOf(PlaylistEntryRef.Local("t1")))
        repository.addEntries(playlist.id, listOf(PlaylistEntryRef.Local("t2")))

        assertEquals(
            listOf("local:t1", "local:t2"),
            repository.playlist(playlist.id)!!.entries.map { it.ref.key },
        )
    }

    @Test
    fun `改名不会清空条目`() = runBlocking {
        val playlist = repository.create("旧名")
        repository.addEntries(playlist.id, listOf(PlaylistEntryRef.Local("t1")))

        repository.rename(playlist.id, "新名")

        val stored = repository.playlist(playlist.id)!!
        assertEquals("新名", stored.name)
        assertEquals(1, stored.entries.size)
        assertEquals(1, summaryOf(playlist.id).entryCount)
    }

    @Test
    fun `删一条只删那一条`() = runBlocking {
        val playlist = repository.create("删歌")
        repository.addEntries(
            playlist.id,
            listOf(PlaylistEntryRef.Local("t1"), PlaylistEntryRef.Local("t2")),
        )

        repository.removeEntry(playlist.id, "local:t1")

        assertEquals(listOf("local:t2"), repository.playlist(playlist.id)!!.entries.map { it.ref.key })
    }

    @Test
    fun `排序后顺序变化但条目不丢`() = runBlocking {
        val playlist = repository.create("排序")
        repository.addEntries(
            playlist.id,
            listOf(
                PlaylistEntryRef.Local("t1"),
                PlaylistEntryRef.Local("t2"),
                PlaylistEntryRef.Local("t3"),
            ),
        )

        repository.moveEntry(playlist.id, from = 2, to = 0)

        assertEquals(
            listOf("local:t3", "local:t1", "local:t2"),
            repository.playlist(playlist.id)!!.entries.map { it.ref.key },
        )
    }

    @Test
    fun `重复加同一首只算一次重复，不计入 added`() = runBlocking {
        val playlist = repository.create("去重")
        repository.addEntries(playlist.id, listOf(PlaylistEntryRef.Local("t1")))

        val again = repository.addEntries(
            playlist.id,
            listOf(PlaylistEntryRef.Local("t1"), PlaylistEntryRef.Local("t2")),
        )

        assertEquals(1, again.added)
        assertEquals(1, again.duplicates)
        assertEquals(2, repository.playlist(playlist.id)!!.entries.size)
    }

    @Test
    fun `本地与在线混排都能落库`() = runBlocking {
        val playlist = repository.create("混排")
        repository.addEntries(
            playlist.id,
            listOf(
                PlaylistEntryRef.Local("t1"),
                PlaylistEntryRef.Online(
                    providerId = "netease",
                    mediaId = "m1",
                    title = "在线的一首",
                    artist = "某歌手",
                    album = "某专辑",
                    coverUrl = "https://example.invalid/a.jpg",
                    durationMs = 210_000,
                ),
            ),
        )

        val stored = repository.playlist(playlist.id)!!.entries
        assertEquals(2, stored.size)
        assertEquals("online:netease:m1", stored[1].ref.key)
        // 在线条目的显示快照要留下来：平台挂了也能显示，不是只剩一个空壳 id。
        assertEquals("在线的一首", (stored[1].ref as PlaylistEntryRef.Online).title)
        assertEquals("https://example.invalid/a.jpg", summaryOf(playlist.id).coverUrl)
    }

    @Test
    fun `收藏歌单自动建好，加歌也不丢`() = runBlocking {
        val favorite = repository.ensureFavorite()

        repository.addEntries(favorite.id, listOf(PlaylistEntryRef.Local("t1")))

        assertEquals(FoliaPlaylist.FAVORITE_ID, favorite.id)
        assertEquals(1, repository.playlist(favorite.id)!!.entries.size)
        // 再调一次是幂等的：不会把收藏歌单重建、也不会清掉里面的歌。
        repository.ensureFavorite()
        assertEquals(1, repository.playlist(favorite.id)!!.entries.size)
    }

    @Test
    fun `导入的歌单自带条目与来源`() = runBlocking {
        val draft = FoliaPlaylist(
            id = "",
            name = "平台歌单",
            createdAt = 0,
            updatedAt = 0,
            entries = listOf(
                dev.folia.domain.model.FoliaPlaylistEntry(
                    PlaylistEntryRef.Local("t1"),
                    addedAt = 1_000,
                ),
            ),
        )

        val saved = repository.import(draft)

        val stored = repository.playlist(saved.id)!!
        assertEquals(1, stored.entries.size)
        assertEquals(1_000, stored.entries.first().addedAt)
    }

    @Test
    fun `新建歌单排在最后，收藏歌单始终置顶`() = runBlocking {
        repository.ensureFavorite()
        val first = repository.create("第一张")
        val second = repository.create("第二张")

        assertEquals(
            listOf(FoliaPlaylist.FAVORITE_ID, first.id, second.id),
            repository.summaries.first().map { it.id },
        )
    }

    @Test
    fun `导入的歌单排在非收藏列表末尾`() = runBlocking {
        repository.ensureFavorite()
        val first = repository.create("已有的")
        val imported = repository.import(
            FoliaPlaylist(id = "", name = "导入的", createdAt = 0, updatedAt = 0),
        )

        assertEquals(
            listOf(FoliaPlaylist.FAVORITE_ID, first.id, imported.id),
            repository.summaries.first().map { it.id },
        )
    }

    @Test
    fun `重排只改非收藏歌单，收藏歌单固定置顶`() = runBlocking {
        repository.ensureFavorite()
        val a = repository.create("A")
        val b = repository.create("B")
        val c = repository.create("C")

        assertTrue(repository.reorder(listOf(c.id, a.id, b.id)))
        assertEquals(
            listOf(FoliaPlaylist.FAVORITE_ID, c.id, a.id, b.id),
            repository.summaries.first().map { it.id },
        )

        // 重排之后再新建：新歌单仍排在非收藏列表末尾（major 的 max(rank)+1）。
        val d = repository.create("D")
        assertEquals(
            listOf(FoliaPlaylist.FAVORITE_ID, c.id, a.id, b.id, d.id),
            repository.summaries.first().map { it.id },
        )
    }

    @Test
    fun `歌单集合对不上时重排不写入`() = runBlocking {
        val a = repository.create("A")
        val b = repository.create("B")

        assertFalse(repository.reorder(listOf(a.id))) // 少了一张
        assertFalse(repository.reorder(listOf(a.id, a.id, b.id))) // 重复

        val c = repository.create("C")
        assertFalse(repository.reorder(listOf(b.id, a.id))) // 编辑期间多了一张
        assertEquals(listOf(a.id, b.id, c.id), repository.summaries.first().map { it.id })
    }

    private suspend fun summaryOf(id: String) =
        repository.summaries.first().first { it.id == id }
}
