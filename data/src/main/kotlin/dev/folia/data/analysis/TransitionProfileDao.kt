package dev.folia.data.analysis

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 特征档案的 SQL 入口。
 *
 * 所有写入都是**单段更新**（`UPDATE ... SET 几个列`），不是「读出来改完写回」：
 * 轻量分析与重型分析并发写同一首是常态，读改写会让后写的一方把先写的一方覆盖掉。
 * 单条 UPDATE 在 SQLite 里是原子的，天然不会丢更新。
 */
@Dao
interface TransitionProfileDao {

    @Query("SELECT * FROM track_feature_profile WHERE trackId = :trackId")
    fun observe(trackId: String): Flow<TransitionProfileEntity?>

    @Query("SELECT * FROM track_feature_profile WHERE trackId = :trackId")
    suspend fun find(trackId: String): TransitionProfileEntity?

    /** 已存在就什么都不做：`ensure` 必须幂等。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: TransitionProfileEntity)

    /**
     * 只刷新元信息，不动任何特征列、也不动 updatedAtMs。
     *
     * 元信息变了（改了标签、补了封面）不代表特征失效，不能因此让它重新排队分析。
     */
    @Query(
        """
        UPDATE track_feature_profile
        SET title = :title, artist = :artist, album = :album, durationMs = :durationMs
        WHERE trackId = :trackId
        """,
    )
    suspend fun refreshMeta(trackId: String, title: String, artist: String, album: String, durationMs: Long)

    @Query(
        """
        UPDATE track_feature_profile SET
            dspStatus = :status,
            bpm = :bpm,
            beatGridMsJson = :beatGrid,
            downbeatsMsJson = :downbeats,
            replayGainDb = :replayGainDb,
            integratedLufs = :integratedLufs,
            headSilenceMs = :headSilenceMs,
            tailSilenceMs = :tailSilenceMs,
            silenceAnalyzed = :silenceAnalyzed,
            updatedAtMs = :now
        WHERE trackId = :trackId
        """,
    )
    suspend fun updateDsp(
        trackId: String,
        status: String,
        bpm: Float,
        beatGrid: String,
        downbeats: String,
        replayGainDb: Float,
        integratedLufs: Float,
        headSilenceMs: Long,
        tailSilenceMs: Long,
        silenceAnalyzed: Boolean,
        now: Long,
    ): Int

    @Query(
        """
        UPDATE track_feature_profile SET
            vadStatus = :status,
            vocalRangesJson = :ranges,
            updatedAtMs = :now
        WHERE trackId = :trackId
        """,
    )
    suspend fun updateVad(trackId: String, status: String, ranges: String, now: Long): Int

    @Query(
        """
        UPDATE track_feature_profile SET
            heavyStatus = :status,
            drumHitsJson = :drumHits,
            vocalEnergyCurveJson = :energyCurve,
            bassActive = :bassActive,
            heavyAttempts = :attempts,
            heavyLastError = :lastError,
            updatedAtMs = :now
        WHERE trackId = :trackId
        """,
    )
    suspend fun updateHeavy(
        trackId: String,
        status: String,
        drumHits: String,
        energyCurve: String,
        bassActive: Boolean,
        attempts: Int,
        lastError: String,
        now: Long,
    ): Int

    /**
     * 待分析队列。`PROCESSING` 不返回：它已经在别人的手里，重复投递只会白跑一遍。
     * 按 `updatedAtMs` 升序，让「等得最久的」先跑。
     */
    @Query(
        """
        SELECT * FROM track_feature_profile
        WHERE heavyStatus IN ('PENDING', 'FAILED') AND heavyAttempts < :maxAttempts
        ORDER BY updatedAtMs ASC
        LIMIT :limit
        """,
    )
    suspend fun heavyQueue(limit: Int, maxAttempts: Int): List<TransitionProfileEntity>

    /**
     * 原子抢占：只有当前状态是 PENDING/FAILED 才改成 PROCESSING。
     *
     * 返回受影响行数——1 表示「这次归我跑」，0 表示已被别人抢走。
     */
    @Query(
        """
        UPDATE track_feature_profile
        SET heavyStatus = 'PROCESSING', updatedAtMs = :now
        WHERE trackId = :trackId AND heavyStatus IN ('PENDING', 'FAILED')
        """,
    )
    suspend fun claimHeavy(trackId: String, now: Long): Int

    /**
     * schema 版本升级后的重置：把整行退回「全 PENDING」，让新算法重算。
     *
     * 只改特征列，保留元信息与 trackId。history 不保留——旧语义的数组本来就不能用。
     */
    @Query(
        """
        UPDATE track_feature_profile SET
            schemaVersion = :version,
            dspStatus = 'PENDING', bpm = 0, beatGridMsJson = '[]', downbeatsMsJson = '[]',
            replayGainDb = 0, integratedLufs = 0,
            headSilenceMs = 0, tailSilenceMs = 0, silenceAnalyzed = 0,
            vadStatus = 'PENDING', vocalRangesJson = '[]',
            heavyStatus = 'PENDING', drumHitsJson = '[]', vocalEnergyCurveJson = '[]',
            bassActive = 0, heavyAttempts = 0, heavyLastError = '',
            updatedAtMs = :now
        WHERE trackId = :trackId
        """,
    )
    suspend fun resetForSchema(trackId: String, version: Int, now: Long): Int

    @Query("DELETE FROM track_feature_profile WHERE trackId = :trackId")
    suspend fun delete(trackId: String)

    @Query("DELETE FROM track_feature_profile")
    suspend fun deleteAll()

    // ---- 存储页统计 ---------------------------------------------------------

    @Query("SELECT COUNT(*) FROM track_feature_profile")
    suspend fun count(): Int

    /** 轻量段完成数：有这一行，过渡才谈得上「对齐拍点、跳静音」。 */
    @Query("SELECT COUNT(*) FROM track_feature_profile WHERE dspStatus = 'COMPLETED'")
    suspend fun analyzedCount(): Int

    /** 重型分离完成数：最有价值，也最慢最耗电的一段。 */
    @Query("SELECT COUNT(*) FROM track_feature_profile WHERE heavyStatus = 'COMPLETED'")
    suspend fun separatedCount(): Int
}
