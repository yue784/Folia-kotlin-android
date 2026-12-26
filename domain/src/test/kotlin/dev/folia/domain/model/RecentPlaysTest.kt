package dev.folia.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 听歌档案纯规则：日号、收听计数、权重排序、遗忘与保留期。 */
class RecentPlaysTest {
    private val hour = RecentPlays.HOUR_MS
    private val day = RecentPlays.DAY_MS
    private val offset = 8 * hour // 东八区，便于手算

    private fun track(id: String, provider: String? = null) = Track(
        id = if (provider != null) "online:$provider:$id" else "local-$id",
        uri = "uri-$id",
        title = "歌 $id",
        artist = "歌手",
        album = "专辑",
        durationMs = 200_000L,
    )

    @Test
    fun `凌晨四点换日`() {
        val midnight = 1_700_000_000_000L
        val base = RecentPlays.dayOf(midnight, offset)
        val dayStart = base * day - offset + 4 * hour
        // 当地 04:00 整换日：03:59 仍算前一天，04:00 算新一天。
        assertEquals(base - 1, RecentPlays.dayOf(dayStart - 1, offset))
        assertEquals(base, RecentPlays.dayOf(dayStart, offset))
    }

    @Test
    fun `播放与收听分开计数且重复上报不会多算同一次聆听`() {
        val now = 20 * day + 10 * hour
        val song = track("a", "netease")
        var plays = emptyMap<String, List<PlayRecord>>()
        plays = RecentPlays.notePlayed(plays, song, now, offset).first
        val scope = RecentPlays.scopeOf(song)
        assertEquals(1, RecentPlays.recentRecordsOf(plays, scope, now).size)
        assertTrue(plays.getValue(scope.key).single().days.isEmpty())

        plays = RecentPlays.noteListened(plays, song, 200_000L, wentStraightOn = false, now = now + 100_000, offsetMs = offset).first
        assertEquals(1, RecentPlays.keptOf(plays.getValue(scope.key), now + 100_000).single().days.sumOf { it.count })
        // 同一段还没播完（间隔小于曲长）的上报不计第二次。
        plays = RecentPlays.noteListened(plays, song, 200_000L, wentStraightOn = false, now = now + 200_000, offsetMs = offset).first
        assertEquals(1, RecentPlays.keptOf(plays.getValue(scope.key), now + 200_000).single().days.sumOf { it.count })
        // 直着接下去（同曲循环）算下一次。
        plays = RecentPlays.noteListened(plays, song, 200_000L, wentStraightOn = true, now = now + 210_000, offsetMs = offset).first
        assertEquals(2, RecentPlays.keptOf(plays.getValue(scope.key), now + 210_000).single().days.sumOf { it.count })
    }

    @Test
    fun `再听一次按收听权重排序且只收听过两次以上的歌`() {
        val now = 40 * day + 10 * hour
        val scope = PlayScope.Online("netease")
        val once = track("once", "netease")
        val twice = track("twice", "netease")
        val looped = track("looped", "netease")
        var plays = emptyMap<String, List<PlayRecord>>()
        plays = RecentPlays.notePlayed(plays, once, now, offset).first
        plays = RecentPlays.noteListened(plays, once, 200_000, false, now, offset).first
        repeat(2) { i ->
            plays = RecentPlays.noteListened(plays, twice, 200_000, true, now - (2 - i) * 1000, offset).first
        }
        repeat(30) { i ->
            plays = RecentPlays.noteListened(plays, looped, 200_000, true, now - (30 - i) * 1000, offset).first
        }
        val replayed = RecentPlays.replayedOf(plays, scope, now, offset)
        // 一晚循环 30 次的权重 log2(31)≈4.95，高于 2 次（log2(3)≈1.58）。
        assertEquals(listOf(looped.id, twice.id), replayed.map { it.id })
        assertFalse(replayed.any { it.id == once.id })
    }

    @Test
    fun `超过三十天清除、最近播放只看七天且最多保留三百首`() {
        val now = 100 * day
        val scope = PlayScope.Local
        var plays = emptyMap<String, List<PlayRecord>>()
        plays = RecentPlays.notePlayed(plays, track("old"), now - 31 * day, offset).first
        plays = RecentPlays.notePlayed(plays, track("recent"), now - 8 * day, offset).first
        plays = RecentPlays.notePlayed(plays, track("fresh"), now - day, offset).first
        val kept = RecentPlays.keptOf(plays.getValue(scope.key), now)
        assertEquals(listOf("local-fresh", "local-recent"), kept.map { it.song.id })
        assertEquals(listOf("local-fresh"), RecentPlays.allRecent(plays, now).map { it.song.id })

        var many = emptyMap<String, List<PlayRecord>>()
        repeat(320) { i -> many = RecentPlays.notePlayed(many, track("t$i"), now - i * 1000, offset).first }
        assertEquals(RecentPlays.MAX_RECENT_PLAYS, many.getValue(scope.key).size)
    }

    @Test
    fun `按来源分开存放且遗忘会删掉对应曲目`() {
        val now = 10 * day
        val local = track("l")
        val online = track("o", "kugou")
        var plays = emptyMap<String, List<PlayRecord>>()
        plays = RecentPlays.notePlayed(plays, local, now, offset).first
        plays = RecentPlays.notePlayed(plays, online, now, offset).first
        assertEquals(PlayScope.Local, RecentPlays.scopeOf(local))
        assertEquals(PlayScope.Online("kugou"), RecentPlays.scopeOf(online))
        val forgotten = RecentPlays.forget(plays, setOf(online.id))
        assertTrue(RecentPlays.allRecent(forgotten, now).none { it.song.id == online.id })
        assertTrue(RecentPlays.allRecent(forgotten, now).any { it.song.id == local.id })
    }
}
