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
 * 轻量与段落并发写同一首是常态，读改写会让后写的一方把先写的一方覆盖掉。
 * 单条 UPDATE 在 SQLite 里是原子的，天然不会丢更新。
 */
@Dao
interface TransitionProfileDao {

    @Query("SELECT * FROM track_feature_profile WHERE trackId = :trackId")
    fun observe(trackId: String): Flow<TransitionProfileEntity?>

    @Query("SELECT * FROM track_feature_profile WHERE trackId = :trackId")
    suspend fun find(trackId: String): TransitionProfileEntity?

    /**
     * 跨应用反查：对方（Folia Lite）手上只有歌名/歌手/时长，没有我们的 trackId。
     *
     * 走 `(title, artist)` 复合索引；album 与时长作为二次过滤，降低重名曲错配。
     * 时长容差 ±5s：不同平台对同一首歌的时长上报常有一两秒差异，跨应用时还可能
     * 一个是整曲时长、一个是当前媒体会话的截断值。
     * `durationMs <= 0` 表示调用方没有时长，此时不参与过滤。
     */
    @Query(
        """
        SELECT * FROM track_feature_profile
        WHERE title = :title AND artist = :artist
          AND (:album = '' OR album = '' OR album = :album)
          AND (:durationMs <= 0 OR durationMs <= 0 OR ABS(durationMs - :durationMs) <= 5000)
        ORDER BY updatedAtMs DESC
        LIMIT 1
        """,
    )
    suspend fun findByMeta(title: String, artist: String, album: String, durationMs: Long): TransitionProfileEntity?

    /**
     * 宽松反查：同上，但 title/artist 允许包含匹配。
     *
     * 为什么需要：系统 MediaSession 给的字段与库里的标签常常只差一点——
     * 播放器在标题后加 "(Live)"、歌手用 "/" 而我们存 "、"、全角括号 vs 半角、
     * 甚至有播放器把 "歌名 - 歌手" 整串塞进 TITLE。精确匹配会一条都命中不了，
     * Lite 那边看到的就是「一直读不到特征数据」。
     *
     * 只作为精确匹配失败后的兜底；`titleLike` / `artistLike` 由调用方拼成 `%…%`。
     * 结果仍按时长接近程度、更新时间排序，避免同名翻唱抢在前面。
     */
    @Query(
        """
        SELECT * FROM track_feature_profile
        WHERE (title = :title OR title LIKE :titleLike)
          AND (:artist = '' OR artist = :artist OR artist LIKE :artistLike)
          AND (:durationMs <= 0 OR durationMs <= 0 OR ABS(durationMs - :durationMs) <= 8000)
        ORDER BY (album = :album) DESC, ABS(durationMs - :durationMs), updatedAtMs DESC
        LIMIT 1
        """,
    )
    suspend fun findByMetaLoose(
        title: String,
        titleLike: String,
        artist: String,
        artistLike: String,
        album: String,
        durationMs: Long,
    ): TransitionProfileEntity?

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

    /** 写轻量段。 */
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

    /**
     * 段落粗分单段更新（v5）：只碰 sectionsJson，不动 dsp/vad。
     * 旧库里的已完成曲目补算段落时，不重写 dsp 段。
     */
    @Query(
        """
        UPDATE track_feature_profile SET
            sectionsJson = :sections,
            updatedAtMs = :now
        WHERE trackId = :trackId
        """,
    )
    suspend fun updateSections(trackId: String, sections: String, now: Long): Int

    /**
     * schema 版本升级后的重置：把整行退回「全 PENDING」，让新算法重算。
     *
     * 只改特征列，保留元信息与 trackId。
     */
    @Query(
        """
        UPDATE track_feature_profile SET
            schemaVersion = :version,
            dspStatus = 'PENDING', bpm = 0, beatGridMsJson = '[]', downbeatsMsJson = '[]',
            replayGainDb = 0, integratedLufs = 0,
            headSilenceMs = 0, tailSilenceMs = 0, silenceAnalyzed = 0,
            vadStatus = 'PENDING', vocalRangesJson = '[]',
            sectionsJson = '',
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

    /** 轻量段已完成的曲目数。 */
    @Query("SELECT COUNT(*) FROM track_feature_profile WHERE dspStatus = 'COMPLETED'")
    suspend fun analyzedCount(): Int
}
