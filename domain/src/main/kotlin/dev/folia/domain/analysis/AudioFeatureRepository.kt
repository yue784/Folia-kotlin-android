package dev.folia.domain.analysis

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

/**
 * 曲目特征档案的存储契约。
 *
 * 设计成「按段写入」而不是「整份覆盖」：轻量分析写 DSP / VAD / 段落，
 * 并发写同一首歌时各自只碰自己的列。整份 `upsert` 会让后写的一方把先写的一方覆盖回旧值。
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
     * 写段落粗分（P3）。只覆盖 `sectionsJson`，不碰 dsp / vad。
     * 「补算段落」在已完成的老曲目上单独跑一次流式解码，不走 [putDsp]。
     */
    suspend fun putSections(trackId: String, sections: List<TrackSection>): Boolean

    /** 删掉一首的分析结果（曲目被移出媒体库时调用）。 */
    suspend fun forget(trackId: String)

    /** 清空整表（设置页「清空分析数据」）。 */
    suspend fun clear()
}
