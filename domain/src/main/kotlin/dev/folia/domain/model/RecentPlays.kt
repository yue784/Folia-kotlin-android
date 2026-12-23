package dev.folia.domain.model

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * 听歌档案（对应 major `explore/recentPlays.ts`）：本机自己记的「谁在什么时候播过、听过几次」。
 *
 * 一首歌在一个作用域里只留一条记录：最后一次播放时间、最后一次计入听歌的时间、
 * 按「听歌人的一天」（凌晨 4 点换日）计数的每日收听次数。保留 30 天，「最近播放」取 7 天。
 */
sealed interface PlayScope {
    val key: String

    /** 在线平台的一个账号（本端暂不区分账号时 [accountId] 为空串）。 */
    data class Online(val providerId: String, val accountId: String = "") : PlayScope {
        override val key: String get() = "$providerId:$accountId"
    }

    /** 本机媒体库。 */
    data object Local : PlayScope {
        override val key: String get() = "#local:"
    }

    /** Navidrome 服务器上的一个用户。 */
    data class Navidrome(val accountId: String = "") : PlayScope {
        override val key: String get() = "#navidrome:$accountId"
    }
}

/** 某一天的收听次数（[day] 为 [RecentPlays.dayOf] 算出的日号）。 */
data class DayCount(val day: Long, val count: Int)

/** 一条播放记录（对应 major `Play`）。 */
data class PlayRecord(
    val song: Track,
    val at: Long,
    val heardAt: Long = 0,
    val days: List<DayCount> = emptyList(),
    val checked: Boolean = false,
)

/** 一次听歌上报：歌曲时长与是否「接着上一段直着播下去」。 */
data class Listening(val lengthMs: Long, val wentStraightOn: Boolean)

/**
 * 听歌档案的纯规则（时间与日号由调用方传入，便于单测）。
 *
 * 播放与收听分开：播满几秒算「播过」，听到一半（长歌最多 4 分钟）才算一次「听」。
 * 只有「听」能让一首歌进入「再听一次」；被跳过的歌不算喜欢。
 */
object RecentPlays {
    const val HOUR_MS = 60 * 60 * 1000L
    const val DAY_MS = 24 * HOUR_MS

    /** 一首歌最后一次播放后保留多久。 */
    const val PLAYS_KEPT_MS = 30 * DAY_MS

    /** 「最近播放」看多久以内。 */
    const val RECENT_PLAYS_KEPT_MS = 7 * DAY_MS

    /** 一个作用域最多保留多少首。 */
    const val MAX_RECENT_PLAYS = 300

    /** 「再听一次」最多列多少首。 */
    const val MAX_REPLAYED_SONGS = 30

    /** 收听次数权重每过多少天减半。 */
    const val LISTENING_HALF_LIFE_DAYS = 7.0

    /** 听歌人的一天从几点开始（凌晨 4 点前的夜算前一天）。 */
    const val DAY_BEGINS_HOUR = 4

    /** 收听次数计多少天。 */
    const val LISTENING_KEPT_DAYS = 30

    /** 由曲目与账号得到它所属的作用域。 */
    fun scopeOf(track: Track, accountId: String = ""): PlayScope {
        val id = track.id
        if (!id.startsWith("online:")) return PlayScope.Local
        val provider = id.removePrefix("online:").substringBefore(':')
        return if (provider == "navidrome") PlayScope.Navidrome(accountId) else PlayScope.Online(provider, accountId)
    }

    /** 时间落在哪一个「听歌人的日」里（[offsetMs] 为本地时区偏移，东八区 = +8h）。 */
    fun dayOf(at: Long, offsetMs: Long, dayBeginsHour: Int = DAY_BEGINS_HOUR): Long =
        Math.floorDiv(at + offsetMs - dayBeginsHour * HOUR_MS, DAY_MS)

    fun keptAs(stored: PlayRecord, now: Long): PlayRecord = stored.copy(
        at = minOf(stored.at, now),
        heardAt = if (stored.heardAt > 0) minOf(stored.heardAt, now) else 0,
        days = stored.days.filter { it.count > 0 },
    )

    fun isKept(play: PlayRecord, now: Long): Boolean = now - play.at <= PLAYS_KEPT_MS

    fun isRecent(play: PlayRecord, now: Long): Boolean = now - play.at <= RECENT_PLAYS_KEPT_MS

    /** 仍在 30 天保留期内的记录（保留原有顺序）。 */
    fun keptOf(plays: List<PlayRecord>, now: Long): List<PlayRecord> = plays.filter { isKept(it, now) }

    /** 计在 [day] 上的收听次数：只数 30 天以内的日子。 */
    fun countedOn(days: List<DayCount>, day: Long): List<DayCount> =
        days.filter { day - it.day < LISTENING_KEPT_DAYS }

    fun listeningsIn(days: List<DayCount>): Int = days.sumOf { it.count }

    /** 在 [day] 上多记一次收听，顺手丢掉不再计数的日子。 */
    fun withListening(days: List<DayCount>, day: Long): List<DayCount> {
        val counted = countedOn(days, day)
        val before = counted.firstOrNull { it.day == day }?.count ?: 0
        return listOf(DayCount(day, before + 1)) + counted.filter { it.day != day }
    }

    /** [day] 这天看，这些收听次数的权重：单日 log2(1+n)，每过 7 天减半。 */
    fun weightOf(days: List<DayCount>, day: Long): Double =
        days.sumOf { (on, count) ->
            val age = maxOf(0L, day - on)
            (ln(1.0 + count) / ln(2.0)) * 0.5.pow(age / LISTENING_HALF_LIFE_DAYS)
        }

    /** 现在上报一次收听，是否可能是同一次聆听还在继续（同上一条记录相比）。 */
    fun goesOn(play: PlayRecord, now: Long, lengthMs: Long): Boolean =
        now >= play.heardAt && now - play.heardAt < lengthMs

    /**
     * 记一次播放 / 收听（对应 major `note`），返回新的存档与是否有变化。
     *
     * [listening] 为 null 表示「只记播过」；非 null 时按规则决定这次收听是否计入：
     * 直着接着播（同曲循环 / 倒回重播）一定计；否则与上一条间隔不足一个时长视为同一次。
     */
    fun note(
        plays: Map<String, List<PlayRecord>>,
        track: Track,
        scope: PlayScope,
        now: Long,
        offsetMs: Long,
        listening: Listening? = null,
    ): Pair<Map<String, List<PlayRecord>>, Boolean> {
        val before = plays[scope.key].orEmpty()
        val kept = before.filter { isKept(it, now) }
        val again = kept.firstOrNull { it.song.id == track.id }
        val isCounted = listening != null &&
            (listening.wentStraightOn || !(again != null && goesOn(again, now, listening.lengthMs)))
        if (!isCounted && again != null) {
            // 只刷新时间：记录本身和其它字段不变（但仍是新对象，方便 UI 观察）。
            val updated = again.copy(at = now)
            val nextList = listOf(updated) + kept.filter { it !== again }
            val next = plays + (scope.key to nextList.take(MAX_RECENT_PLAYS))
            val changed = before.size != nextList.size || before.firstOrNull()?.song?.id != track.id ||
                before.firstOrNull()?.at != now
            return next to changed
        }
        val days = if (isCounted) {
            withListening(again?.days.orEmpty(), dayOf(now, offsetMs))
        } else {
            again?.days.orEmpty()
        }
        val played = PlayRecord(
            song = track,
            at = now,
            heardAt = if (isCounted) now else again?.heardAt ?: 0,
            days = days,
            checked = again?.checked == true,
        )
        val nextList = (listOf(played) + kept.filter { it !== again }).take(MAX_RECENT_PLAYS)
        return (plays + (scope.key to nextList)) to true
    }

    fun notePlayed(
        plays: Map<String, List<PlayRecord>>,
        track: Track,
        now: Long,
        offsetMs: Long,
        accountId: String = "",
    ): Pair<Map<String, List<PlayRecord>>, Boolean> =
        note(plays, track, scopeOf(track, accountId), now, offsetMs)

    fun noteListened(
        plays: Map<String, List<PlayRecord>>,
        track: Track,
        lengthMs: Long,
        wentStraightOn: Boolean,
        now: Long,
        offsetMs: Long,
        accountId: String = "",
    ): Pair<Map<String, List<PlayRecord>>, Boolean> =
        note(
            plays,
            track,
            scopeOf(track, accountId),
            now,
            offsetMs,
            Listening(lengthMs, wentStraightOn),
        )

    /** 某作用域最近 7 天的播放记录（新的在前）。 */
    fun recentRecordsOf(plays: Map<String, List<PlayRecord>>, scope: PlayScope, now: Long): List<PlayRecord> =
        plays[scope.key].orEmpty().filter { isRecent(it, now) }.sortedByDescending { it.at }

    /** 全部作用域最近 7 天的记录，按时间倒序（播放历史页用）。 */
    fun allRecent(plays: Map<String, List<PlayRecord>>, now: Long): List<PlayRecord> =
        plays.values.flatten().filter { isRecent(it, now) }.sortedByDescending { it.at }

    /**
     * 某作用域 30 天内听过不止一次的歌（「再听一次」）：按收听权重从高到低，
     * 同权重时最近播放的在前，最多 [MAX_REPLAYED_SONGS] 首。
     */
    fun replayedOf(
        plays: Map<String, List<PlayRecord>>,
        scope: PlayScope,
        now: Long,
        offsetMs: Long,
    ): List<Track> {
        val today = dayOf(now, offsetMs)
        return keptOf(plays[scope.key].orEmpty(), now)
            .map { play -> play to countedOn(play.days, today) }
            .filter { (_, days) -> listeningsIn(days) > 1 }
            .map { (play, days) -> play to weightOf(days, today) }
            .sortedWith(compareByDescending<Pair<PlayRecord, Double>> { it.second }.thenByDescending { it.first.at })
            .take(MAX_REPLAYED_SONGS)
            .map { it.first.song }
    }

    /** 删除若干首歌的记录（对全部作用域生效），返回新存档。 */
    fun forget(plays: Map<String, List<PlayRecord>>, songIds: Set<String>): Map<String, List<PlayRecord>> {
        if (songIds.isEmpty()) return plays
        val next = LinkedHashMap<String, List<PlayRecord>>()
        for ((scope, list) in plays) {
            val kept = list.filter { it.song.id !in songIds }
            if (kept.isNotEmpty()) next[scope] = kept
        }
        return next
    }

    /** 时间倒序比较器用的小工具：避免几百毫秒的抖动靠不稳定排序。 */
    fun sortNewest(records: List<PlayRecord>): List<PlayRecord> =
        records.sortedWith(compareByDescending<PlayRecord> { it.at }.thenBy { abs(it.song.id.hashCode()) })
}
