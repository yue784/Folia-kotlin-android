package dev.folia.domain.repository

import dev.folia.domain.model.PlayRecord
import dev.folia.domain.model.Track
import kotlinx.coroutines.flow.Flow

/**
 * 听歌档案存储契约（对应 major `recentPlays.ts` 的 localStorage）。
 *
 * 只存规则需要的最小集合：每个作用域一份播放记录，按作用域 key 分开。
 * 播放与收听由 [notePlayed] / [noteListened] 两个口上报；「删除记录」按曲目 id 从全部作用域删。
 */
interface ListeningHistoryRepository {
    /** 全部作用域的播放记录（未过 30 天保留期；顺序不保证，UI 自己排序）。 */
    val plays: Flow<Map<String, List<PlayRecord>>>

    /** 记一次「播过」。 */
    suspend fun notePlayed(track: Track, now: Long = System.currentTimeMillis())

    /** 记一次「听过」；[lengthMs] 是当时按多长算的，[wentStraightOn] 表示同曲直着接着播。 */
    suspend fun noteListened(
        track: Track,
        lengthMs: Long,
        wentStraightOn: Boolean,
        now: Long = System.currentTimeMillis(),
    )

    /** 忘掉这些曲目的全部记录（播放历史删除）。 */
    suspend fun forget(songIds: Set<String>)

    /** 清空全部听歌档案。 */
    suspend fun clear()
}
