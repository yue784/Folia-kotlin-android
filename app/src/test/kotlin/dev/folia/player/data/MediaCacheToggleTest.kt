package dev.folia.player.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.folia.data.online.EncryptedAudioCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 缓存开关的门禁（设置 → 存储 → 缓存在线歌曲）。
 *
 * 只测**关掉之后不再写**这一条：读取路径刻意不受开关影响（已落盘的密文照常命中），
 * 所以这里不去碰 Keystore——`store` 在开关之后才取密钥，关闭时应当在落盘前就返回。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaCacheToggleTest {

    /** 与 `EncryptedAudioCache` 的命名版本一致：`v2-` + 哈希 + `.fca`。 */
    private val fileName = "v2-" + "a".repeat(20) + ".fca"

    private fun cache(): EncryptedAudioCache =
        EncryptedAudioCache(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun `关闭缓存后 store 直接返回 false`() = runBlocking {
        val cache = cache()
        cache.setEnabled(false)

        assertFalse(cache.store(fileName, "https://example.invalid/song.mp3"))
    }

    @Test
    fun `关闭缓存后重复关闭不改变状态`() {
        val cache = cache()
        cache.setEnabled(false)
        cache.setEnabled(false)

        // 没有公开的读侧；这里只确认不会因为重复关闭抛出 / 卡住。
        assertFalse(runBlocking { cache.store(fileName, "https://example.invalid/song.mp3") })
    }
}
