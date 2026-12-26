package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 胶囊控制槽的键/默认值合同（契约 20 号 §4.1）。 */
class PlayerControlSlotTest {

    @Test
    fun `默认主副槽位与 sonnet 一致`() {
        assertEquals(PlayerControlSlotAction.LOOP, PlayerControlSlotAction.DEFAULT_PRIMARY)
        assertEquals(PlayerControlSlotAction.LYRICS_TIMELINE, PlayerControlSlotAction.DEFAULT_SECONDARY)
        assertEquals("loop", PlayerControlSlotAction.DEFAULT_PRIMARY.key)
        assertEquals("lyrics-timeline", PlayerControlSlotAction.DEFAULT_SECONDARY.key)
    }

    @Test
    fun `持久化键原样沿用`() {
        assertEquals("player_control_slot_primary", PlayerControlSlotAction.KEY_PRIMARY)
        assertEquals("player_control_slot_secondary", PlayerControlSlotAction.KEY_SECONDARY)
    }

    @Test
    fun `fromKey 非法值返回 null`() {
        assertNull(PlayerControlSlotAction.fromKey(null))
        assertNull(PlayerControlSlotAction.fromKey(""))
        assertNull(PlayerControlSlotAction.fromKey("not-an-action"))
        assertEquals(PlayerControlSlotAction.QUEUE, PlayerControlSlotAction.fromKey("queue"))
    }

    @Test
    fun `resolve 非法值回退到默认`() {
        assertEquals(
            PlayerControlSlotAction.DEFAULT_PRIMARY,
            PlayerControlSlotAction.resolve(null, PlayerControlSlotAction.DEFAULT_PRIMARY),
        )
        assertEquals(
            PlayerControlSlotAction.DEFAULT_SECONDARY,
            PlayerControlSlotAction.resolve("oops", PlayerControlSlotAction.DEFAULT_SECONDARY),
        )
    }

    @Test
    fun `15 个动作键唯一且全部可反查`() {
        val actions = PlayerControlSlotAction.entries
        assertEquals(15, actions.size)
        assertEquals(actions.size, actions.map { it.key }.toSet().size)
        actions.forEach { assertEquals(it, PlayerControlSlotAction.fromKey(it.key)) }
        assertTrue(actions.any { it.key == "song-wall" })
        assertTrue(actions.any { it.key == "sleep-timer" })
        assertTrue(actions.any { it.key == "mark-moment" })
        assertTrue(actions.any { it.key == "lyric-style" })
    }

    @Test
    fun `快捷栏默认清单与上游一致`() {
        assertEquals(
            listOf("volume", "like", "add-to-playlist", "shuffle", "subtitles", "mark-moment", "lyric-style"),
            PlayerControlSlotAction.DEFAULT_ISLAND.map { it.key },
        )
        assertEquals("player_capsule_island", PlayerControlSlotAction.KEY_ISLAND)
        assertEquals(8, PlayerControlSlotAction.CAPSULE_ISLAND_MAX)
    }

    @Test
    fun `快捷栏解析去掉非法重复与槽位占用`() {
        val island = PlayerControlSlotAction.normalizeIsland(
            "volume,loop,bogus,like,volume,subtitles",
            primary = PlayerControlSlotAction.LOOP,
            secondary = PlayerControlSlotAction.LYRICS_TIMELINE,
        )
        assertEquals(
            listOf(PlayerControlSlotAction.VOLUME, PlayerControlSlotAction.LIKE, PlayerControlSlotAction.SUBTITLES),
            island,
        )
        assertEquals(
            "volume,like,subtitles",
            PlayerControlSlotAction.encodeIsland(island),
        )
        // 空串回退默认清单。
        assertEquals(
            PlayerControlSlotAction.DEFAULT_ISLAND,
            PlayerControlSlotAction.normalizeIsland(
                "",
                PlayerControlSlotAction.LOOP,
                PlayerControlSlotAction.LYRICS_TIMELINE,
            ),
        )
    }
}
