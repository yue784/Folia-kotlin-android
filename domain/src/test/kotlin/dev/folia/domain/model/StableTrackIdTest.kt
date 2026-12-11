package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 稳定 id 的语义：同一首歌在任何一次扫描后都必须落到同一个 key。
 *
 * 这几条用例保护的是「媒体库重建之后，已经算好的分析特征全部对不上」这个事故：
 * 特征表用 stableId 当主键，一旦它随 MediaStore 的数字 id 漂移，用户就会看到
 * 「明明算过，却永远是 PENDING」。
 */
class StableTrackIdTest {

    private fun localTrack(id: String, uri: String, durationMs: Long = 200_000L) = Track(
        id = id,
        uri = uri,
        title = "某首歌",
        artist = "某位歌手",
        album = "某张专辑",
        durationMs = durationMs,
    )

    @Test
    fun `在线曲目沿用平台主键`() {
        val track = localTrack(
            id = "online:kugou:abc123",
            uri = "folia-online://kugou/abc123",
        )

        assertEquals("online:kugou:abc123", track.stableId)
    }

    @Test
    fun `本地曲目的 MediaStore id 变化不影响稳定 id`() {
        // 同一个文件，媒体库重建后 _ID 从 42 变成 977——uri 才是真正的身份。
        val before = localTrack(id = "42", uri = "content://media/external/audio/media/42")
        val after = localTrack(id = "977", uri = "content://media/external/audio/media/42")

        assertEquals(before.stableId, after.stableId)
        assertTrue(before.stableId.startsWith("local:"))
    }

    @Test
    fun `不同本地曲目得到不同稳定 id`() {
        val a = localTrack(id = "1", uri = "content://media/external/audio/media/1")
        val b = localTrack(id = "2", uri = "content://media/external/audio/media/2")

        assertNotEquals(a.stableId, b.stableId)
    }

    @Test
    fun `同一 uri 但时长不同视为不同条目`() {
        // 文件被替换成另一段音频时，时长通常先变——用它把「同名占位」区分开，
        // 避免旧的鼓点特征被套到新内容上。
        val original = localTrack(id = "1", uri = "content://media/external/audio/media/1", durationMs = 180_000)
        val replaced = localTrack(id = "1", uri = "content://media/external/audio/media/1", durationMs = 240_000)

        assertNotEquals(original.stableId, replaced.stableId)
    }

    @Test
    fun `稳定 id 长度固定且可重复计算`() {
        val track = localTrack(id = "1", uri = "content://media/external/audio/media/1")

        assertEquals(track.stableId, track.stableId)
        assertEquals("local:".length + 32, track.stableId.length)
    }
}
