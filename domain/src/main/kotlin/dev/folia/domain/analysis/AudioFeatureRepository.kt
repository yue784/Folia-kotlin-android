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
     * 按「歌名 + 歌手 + 专辑 + 时长」反查一份档案。
     *
     * 只给跨应用读取用：对方手上没有 stableId（本地曲目的 id 是它自己的媒体库 _ID），
     * 只能拿展示信息来对齐。**内部一律走 [get]，不要用这个**——重名曲会错配。
     * 返回最近更新的一条；查不到返回 null。
     */
    suspend fun findByMeta(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ): TrackFeatureProfile?

    /**
     * 幂等建骨架：记录不存在就插入一条所有段为 PENDING 的档案，存在则只刷新元信息。
     *
     * 首播触发分析时先调它，后面的 [putDsp] / [putVad] 才有行可改。
     */
    suspend fun ensure(meta: TrackMeta): TrackFeatureProfile

    /** 写轻量段。返回 false 表示没有该行（调用方应先 [ensure]）。 */
    suspend fun putDsp(trackId: String, dsp: DspFeatures): Boolean

    suspend fun putVad(trackId: String, vad: VadFeatures): Boolean

    /**
     * 写段落粗分（P3）。只覆盖 `sectionsJson`，不碰 dsp / vad / heavy。
     *
     * 会单独成段，是因为「补算段落」需要在已完成的老曲目上跑一次流式解码：
     * 那条路径绝不能走 [putDsp]——它会把 bpm / 拍网格 / 重拍一起写回轻量追踪器的值，
     * 等于把模型算好的网格冲掉。
     */
    suspend fun putSections(trackId: String, sections: List<TrackSection>): Boolean

    /**
     * 写模型节拍结果（P1）：只覆盖 bpm / 拍网格 / 重拍三个既有字段，
     * 不碰轻量层写的响度、静音、VAD。返回 false 表示没有该行（调用方应先 [ensure]）。
     *
     * 单独的理由：模型节拍由重型链「先拍后分」写入，轻量层可能仍在并发写同一行的其它段；
     * 走 [putDsp] 整段覆盖会把轻量层刚写的静音/VAD 冲回旧值。
     */
    suspend fun putBeat(
        trackId: String,
        bpm: Float,
        beatsMs: List<Long>,
        downbeatsMs: List<Long>,
        source: String,
        confidence: Float,
        meter: Int,
        status: AnalysisStatus,
    ): Boolean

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
     * 节拍段是否还需要算（P1 独立任务）。
     *
     * 判据是**节拍自己的状态**，不是 heavyStatus：SCNet 早已完成的曲目仍然可能从没跑过
     * 节拍模型（例如从旧版本升级上来的库），那种曲目必须补跑，否则智能过渡永远没有网格。
     */
    suspend fun needsBeat(trackId: String): Boolean

    /** 抢占节拍任务：`PENDING → PROCESSING`。true 表示这一次由你负责跑。 */
    suspend fun claimBeat(trackId: String): Boolean

    /** 节拍段失败：只把状态置 FAILED，保留轻量层的兜底网格。 */
    suspend fun markBeatFailed(trackId: String)

    /** 任务被取消：把抢占退回 PENDING（下次还能重来），同样不碰任何特征列。 */
    suspend fun releaseBeat(trackId: String)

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
