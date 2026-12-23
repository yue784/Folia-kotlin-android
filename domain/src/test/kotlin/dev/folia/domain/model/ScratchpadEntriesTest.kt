package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 速记簿条目：去重、容量、来源分组、组内挪动。 */
class ScratchpadEntriesTest {
    private fun track(id: String) = Track(
        id = id,
        uri = "uri-$id",
        title = "歌 $id",
        artist = "歌手",
        album = "专辑",
        durationMs = 180_000,
    )

    @Test
    fun `收进时按曲目去重并受容量限制`() {
        val a = track("online:netease:1")
        val b = track("local-1")
        val (first, r1) = ScratchpadEntries.append(emptyList(), listOf(a, b, a), now = 100)
        assertEquals(2, r1.added)
        assertEquals(1, r1.duplicates)
        assertEquals(listOf(100L, 100L), first.map { it.addedAt })
        val (_, r2) = ScratchpadEntries.append(first, listOf(a, track("local-2")), now = 200)
        assertEquals(1, r2.duplicates)
        assertEquals(1, r2.added)
        val (full, r3) = ScratchpadEntries.append(first, listOf(track("local-3")), capacity = 2)
        assertEquals(2, full.size)
        assertEquals(1, r3.rejected)
    }

    @Test
    fun `按来源分组且组内挪动不影响别的组`() {
        val a = track("online:kugou:1")
        val b = track("local-1")
        val c = track("online:kugou:2")
        val d = track("online:netease:1")
        val entries = ScratchpadEntries.append(emptyList(), listOf(a, b, c, d), now = 1).first
        val groups = ScratchpadEntries.groups(entries)
        assertEquals(listOf("online:kugou", "local", "online:netease"), groups.map { it.key })
        assertEquals(listOf(a.id, c.id), groups[0].entries.map { it.key })
        val moved = ScratchpadEntries.moveWithinGroup(entries, "online:kugou", listOf(c.id), 0)
        // 只改 kugou 组在原位置（0、2）上的顺序：c 到 0，a 到 2；local 与 netease 原地不动。
        assertEquals(listOf(c.id, b.id, a.id, d.id), moved.map { it.key })
        assertTrue(ScratchpadEntries.remove(entries, setOf(b.id)).none { it.key == b.id })
    }
}
