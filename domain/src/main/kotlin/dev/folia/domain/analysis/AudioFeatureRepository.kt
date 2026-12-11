package dev.folia.domain.analysis

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

/**
 * 曲目特征档案的存储契约。
 *
 * 设计成「按段写入」而不是「整份覆盖」：[DspFeatures] 由轻量分析在首播时写，
 * [HeavyFeatures] 由离线任务在几小时后写，两者并发写同一首歌是常态。
 * 整份 `upsert` 会让后写的一方把先写的一方覆盖回旧值（典型症状：重型算完了，
 * 用户切歌再切回来又变 PENDING）。
 */
interface AudioFeatureRepository {

    /** 任何一段写入成功后发一条。热的、不重放的：它是「刚刚变了」。 */
    val changes: SharedFlow<FeatureChange>

    /** 观察单曲档案；没有记录时发 null。 */
    fun observe(trackId: String): Flow<TrackFeatureProfile?>

    suspend fun get(trackId: String): TrackFeatureProfile?

    /**
     * 幂等建骨架：记录不存在就插入一条所有段为 PENDING 的档案，存在则只刷新元信息。
     *
     * 首播触发分析时先调它，后面的 [putDsp] / [putVad] 才有行可改。
     */
    suspend fun ensure(meta: TrackMeta): TrackFeatureProfile

    /** 写轻量段。返回 false 表示没有该行（调用方应先 [ensure]）。 */
    suspend fun putDsp(trackId: String, dsp: DspFeatures): Boolean

    suspend fun putVad(trackId: String, vad: VadFeatures): Boolean

    /** 写重型段（含 status / attempts / lastError）。 */
    suspend fun putHeavy(trackId: String, heavy: HeavyFeatures): Boolean

    /**
     * 抢占一首待分析曲目：`PENDING|FAILED → PROCESSING`，原子操作。
     *
     * 返回 true 表示这一次由你负责跑。返回 false 说明已被别的任务抢走或状态不允许。
     * 没有这一步，WorkManager 的唯一性保证失效时（例如两个不同 tag 的任务）会出现
     * 同一首歌被并行分析两遍，白烧电量。
     */
    suspend fun claimHeavy(trackId: String): Boolean

    /**
     * 待分析队列，按「最久没更新」升序。
     *
     * 只返回 `PENDING` 或 `FAILED` 且 `attempts < maxAttempts` 的条目；
     * `PROCESSING` 不返回（避免把「正在跑」当成「待跑」重复投递）。
     */
    suspend fun heavyQueue(limit: Int = 8, maxAttempts: Int = 3): List<TrackMeta>

    /** 删掉一首的分析结果（曲目被移出媒体库时调用）。 */
    suspend fun forget(trackId: String)

    /** 清空整表（设置页「清空分析数据」）。 */
    suspend fun clear()
}
