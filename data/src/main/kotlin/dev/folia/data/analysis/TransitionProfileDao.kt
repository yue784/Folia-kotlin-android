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
     * Lite 那边看到的就是「智能动感一直读不到数据」。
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

    /**
     * 写轻量段。**节拍三列有「模型优先」不变量**：
     *
     * 新曲的轻量 Worker 与重型 Worker 可能并发，重型在解码后立刻跑模型节拍（P1「先拍后分」），
     * 有可能比轻量更早写完。如果这里无条件覆盖 bpm / 网格，模型的真拍点会被 BeatTracker 的
     * 等间隔格盖掉，而 beatSource 还留着 MODEL——数据自相矛盾。
     *
     * 所以：只要当前行已经是 MODEL，就保留其 bpm 与网格；否则写轻量结果并标记来源。
     * SQLite 的 SET 全部基于旧行求值，后面对的 `beatSource` 判断读到的仍是旧值，安全。
     */
    @Query(
        """
        UPDATE track_feature_profile SET
            dspStatus = :status,
            bpm = CASE WHEN beatSource = 'MODEL' THEN bpm ELSE :bpm END,
            beatGridMsJson = CASE WHEN beatSource = 'MODEL' THEN beatGridMsJson ELSE :beatGrid END,
            downbeatsMsJson = CASE WHEN beatSource = 'MODEL' THEN downbeatsMsJson ELSE :downbeats END,
            beatSource = CASE WHEN beatSource = 'MODEL' THEN 'MODEL' ELSE 'TRACKER_FALLBACK' END,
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
     * 段落粗分单段更新（v5）：只碰 sectionsJson，不动 dsp/vad/heavy。
     *
     * 单独一段的理由与 [updateBeat] 相同：旧库里的已完成曲目补算段落时，
     * 绝不能顺手重写 dsp 段——那会把模型拍点覆盖成轻量追踪器的空网格。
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
     * 模型节拍的单段更新（P1）：只碰 bpm / 拍网格 / 重拍 / 来源三列，
     * 不动轻量层的响度/静音/VAD。与 [updateDsp] 并发写同一行也不会互相覆盖。
     */
    @Query(
        """
        UPDATE track_feature_profile SET
            bpm = :bpm,
            beatGridMsJson = :beats,
            downbeatsMsJson = :downbeats,
            beatSource = :source,
            beatConfidence = :confidence,
            beatMeter = :meter,
            beatStatus = :status,
            updatedAtMs = :now
        WHERE trackId = :trackId
        """,
    )
    suspend fun updateBeat(
        trackId: String,
        bpm: Float,
        beats: String,
        downbeats: String,
        source: String,
        confidence: Float,
        meter: Int,
        status: String,
        now: Long,
    ): Int

    /** 节拍段失败：只改状态，**不动** bpm/网格——轻量层的兜底网格还要继续用。 */
    @Query(
        """
        UPDATE track_feature_profile SET beatStatus = 'FAILED', updatedAtMs = :now
        WHERE trackId = :trackId
        """,
    )
    suspend fun markBeatFailed(trackId: String, now: Long): Int

    /** 原子抢占节拍任务：只有 PENDING 才归本次跑。 */
    @Query(
        """
        UPDATE track_feature_profile SET beatStatus = 'PROCESSING', updatedAtMs = :now
        WHERE trackId = :trackId AND beatStatus = 'PENDING'
        """,
    )
    suspend fun claimBeat(trackId: String, now: Long): Int

    /** 取消（Worker 被杀）时把抢占退回 PENDING，**不动**已有网格。 */
    @Query(
        """
        UPDATE track_feature_profile SET beatStatus = 'PENDING', updatedAtMs = :now
        WHERE trackId = :trackId AND beatStatus = 'PROCESSING'
        """,
    )
    suspend fun releaseBeat(trackId: String, now: Long): Int

    /** 节拍段状态；null = 连行都没有（还没建骨架），等同于需要分析。 */
    @Query("SELECT beatStatus FROM track_feature_profile WHERE trackId = :trackId")
    suspend fun beatStatusOf(trackId: String): String?

    /**
     * 把「失败」的节拍条目整体退回 PENDING。
     *
     * 只应由**运行环境换代**（APK 更新 / 模型或 ORT 换了）触发：那一批 FAILED 记的是
     * 「旧环境算不出来」，不是「这首歌没有拍点」。不重排的话，用户换上了修好的版本，
     * 设置页依旧显示「7 首失败」，而那 7 首永远不会再被分析——看起来就像修复没生效。
     */
    @Query(
        """
        UPDATE track_feature_profile SET beatStatus = 'PENDING', updatedAtMs = :now
        WHERE beatStatus = 'FAILED'
        """,
    )
    suspend fun requeueFailedBeats(now: Long): Int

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
     * 进程启动时把所有残留的 PROCESSING 退回 PENDING。
     *
     * WorkManager 与前台分析器都在同一个进程里跑重型推理；进程一旦被杀 / 崩溃，
     * 没来得及走 CancellationException 清理的条目会永久停在 PROCESSING。
     * 新进程启动时不可能有仍存活的重型任务，所以这时可以安全地全部回收。
     */
    @Query(
        """
        UPDATE track_feature_profile
        SET heavyStatus = 'PENDING', updatedAtMs = :now
        WHERE heavyStatus = 'PROCESSING'
        """,
    )
    suspend fun resetProcessingHeavy(now: Long): Int

    /**
     * 原子抢占：PENDING/FAILED 直接抢；**陈旧的 PROCESSING 也可以回收**。
     *
     * 为什么必须能回收：重型推理动辄几分钟，进程被系统杀掉 / 用户划掉 App 时
     * `CancellationException` 的清理代码根本没机会执行，行会永久停在 PROCESSING。
     * 只认 PENDING/FAILED 的话，之后 `claimHeavy` 永远返回 0，Worker 把「没抢到」
     * 当成 Skipped 成功退出，这首歌的鼓点就再也不会被算出来。
     *
     * 只有 `updatedAtMs` 早于 `staleBefore` 的 PROCESSING 才视为「上一任已经不在」；
     * 正在跑的条目 `updatedAtMs` 接近当前时间，不会被并发抢走。
     *
     * 返回受影响行数——1 表示「这次归我跑」，0 表示已被别人抢走。
     */
    @Query(
        """
        UPDATE track_feature_profile
        SET heavyStatus = 'PROCESSING', updatedAtMs = :now
        WHERE trackId = :trackId AND (
            heavyStatus IN ('PENDING', 'FAILED')
            OR (heavyStatus = 'PROCESSING' AND updatedAtMs < :staleBefore)
        )
        """,
    )
    suspend fun claimHeavy(trackId: String, now: Long, staleBefore: Long): Int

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
            beatSource = 'NONE', beatMeter = 0, beatConfidence = 0, beatStatus = 'PENDING',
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

    /**
     * 「有可用过渡特征」的曲目数。
     *
     * 两个来源都算：轻量段完成（BPM / 静音 / VAD），或模型拍点完成。
     * 本地曲目只会走后者（它们不进加密缓存，没有轻量段），只数 dspStatus 会永远显示 0。
     */
    @Query(
        """
        SELECT COUNT(*) FROM track_feature_profile
        WHERE dspStatus = 'COMPLETED' OR beatStatus = 'COMPLETED'
        """,
    )
    suspend fun analyzedCount(): Int

    /** 重型分离完成数：最有价值，也最慢最耗电的一段。 */
    @Query("SELECT COUNT(*) FROM track_feature_profile WHERE heavyStatus = 'COMPLETED'")
    suspend fun separatedCount(): Int

    /** 有模型拍点的曲目数：智能过渡的对拍依据，独立于轻/重型状态。 */
    @Query("SELECT COUNT(*) FROM track_feature_profile WHERE beatSource = 'MODEL'")
    suspend fun beatReadyCount(): Int

    /** 节拍任务还没跑完（排队 / 抢占中）的曲目数。 */
    @Query("SELECT COUNT(*) FROM track_feature_profile WHERE beatStatus = 'PENDING' OR beatStatus = 'PROCESSING'")
    suspend fun beatPendingCount(): Int

    /** 节拍任务已判定失败的曲目数。 */
    @Query("SELECT COUNT(*) FROM track_feature_profile WHERE beatStatus = 'FAILED'")
    suspend fun beatFailedCount(): Int
}
