package dev.folia.player

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.folia.data.DataStorePlaybackRestoreStore
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.repository.RestoreState
import dev.folia.domain.repository.RestoreTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 播放现场落盘：队列与位置分两条路写，读的时候必须能拼回一份完整的现场。
 *
 * 这三件事正是「每次打开队列和进度都没了」的三条根因，所以逐条钉住：
 *  - 队列本体（含在线曲目）能原样回来；
 *  - 位置单独写之后仍然生效（不是被队列文件里那份旧位置盖掉）；
 *  - 换歌之后迟到的位置写入不会污染新歌。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackRestoreStoreTest {

    private lateinit var store: DataStorePlaybackRestoreStore

    private fun track(id: String, uri: String = "content://media/external/audio/media/$id") = RestoreTrack(
        id = id,
        uri = uri,
        title = "第 $id 首",
        artist = "歌手",
        album = "专辑",
        durationMs = 180_000,
    )

    private fun state(index: Int, positionMs: Long) = RestoreState(
        tracks = listOf(track("1"), track("2"), track("3")),
        index = index,
        positionMs = positionMs,
        repeatMode = RepeatMode.ALL,
        shuffleEnabled = true,
        fmProviderId = "kugou",
    )

    @Before
    fun setUp() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        store = DataStorePlaybackRestoreStore(app)
        store.clear()
    }

    @Test
    fun `队列与模式整份往返`() = runBlocking {
        store.saveQueue(state(index = 2, positionMs = 61_000))
        val loaded = store.load()
        assertEquals(listOf("1", "2", "3"), loaded?.tracks?.map { it.id })
        assertEquals(2, loaded?.index)
        assertEquals(61_000L, loaded?.positionMs)
        assertEquals(RepeatMode.ALL, loaded?.repeatMode)
        assertEquals(true, loaded?.shuffleEnabled)
        assertEquals("kugou", loaded?.fmProviderId)
    }

    @Test
    fun `在线曲目的占位地址一并存下`() = runBlocking {
        store.saveQueue(
            state(index = 0, positionMs = 0).copy(
                tracks = listOf(track("online:feiniu:abc", uri = "folia-online://feiniu/abc")),
            ),
        )
        assertEquals("folia-online://feiniu/abc", store.load()?.tracks?.first()?.uri)
    }

    @Test
    fun `位置单独写入后读回来的是新位置`() = runBlocking {
        store.saveQueue(state(index = 1, positionMs = 1_000))
        store.savePosition(1, 42_000)
        assertEquals(42_000L, store.load()?.positionMs)
    }

    @Test
    fun `换歌之后迟到的位置写入被丢掉`() = runBlocking {
        store.saveQueue(state(index = 1, positionMs = 1_000))
        // 已经切到第 3 首，但上一次位置属于第 2 首：不能把 99 秒记到第 3 首头上。
        store.savePosition(2, 99_000)
        val loaded = store.load()
        assertEquals(1, loaded?.index)
        assertEquals(1_000L, loaded?.positionMs)
    }

    @Test
    fun `清空之后没有现场`() = runBlocking {
        store.saveQueue(state(index = 0, positionMs = 0))
        store.clear()
        assertNull(store.load())
        // 清空后再写位置也不该凭空造出一份现场。
        store.savePosition(0, 5_000)
        assertNull(store.load())
    }

    @Test
    fun `没有存档时读出来是 null`() = runBlocking {
        assertNull(store.load())
    }
}
