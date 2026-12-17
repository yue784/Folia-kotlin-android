package dev.folia.data.analysis

import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.DspFeatures
import dev.folia.domain.analysis.FeatureChange
import dev.folia.domain.analysis.FeatureSchema
import dev.folia.domain.analysis.FeatureSection
import dev.folia.domain.analysis.HeavyFeatures
import dev.folia.domain.analysis.TrackSection
import dev.folia.domain.analysis.TrackFeatureProfile
import dev.folia.domain.analysis.TrackMeta
import dev.folia.domain.analysis.VadFeatures
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map

/**
 * [AudioFeatureRepository] 的 Room 实现。
 *
 * 只用单段 UPDATE（见 [TransitionProfileDao] 的说明），因此这里没有任何锁：
 * 轻量段与重型段并发写同一首，各自只碰自己那几列。
 */
class RoomAudioFeatureRepository(
    private val dao: TransitionProfileDao,
    /** 抽出来便于单测控制时间，生产就是系统时钟。 */
    private val clock: () -> Long = System::currentTimeMillis,
) : AudioFeatureRepository {

    /**
     * 变更事件走**进程级**总线，而不是实例级。
     *
     * 原因：Worker（轻量/重型）各自 new 一个本类实例，播放器用的是 DI 里的那个单例。
     * 如果 `_changes` 是实例字段，Worker 写库后发出的事件只有它自己听得到，
     * 播放器的 `timingCache` 就永远等不到「分析完成」——模型拍点要等下次切歌才生效。
     * WorkManager 默认与 App 同进程，因此进程级共享是正确且最小的修法。
     *
     * `tryEmit` 而不是 `emit`：写库已经成功，通知失败不能让调用方以为写入失败。
     */
    override val changes: SharedFlow<FeatureChange> get() = ChangeBus.changes

    private fun emitChange(change: FeatureChange) = ChangeBus.tryEmit(change)

    private object ChangeBus {
        private val _changes = MutableSharedFlow<FeatureChange>(extraBufferCapacity = 64)
        val changes: SharedFlow<FeatureChange> = _changes.asSharedFlow()
        fun tryEmit(change: FeatureChange) { _changes.tryEmit(change) }
    }

    override fun observe(trackId: String): Flow<TrackFeatureProfile?> =
        dao.observe(trackId).map { it?.toDomain() }

    override suspend fun get(trackId: String): TrackFeatureProfile? =
        dao.find(trackId)?.toDomain()

    override suspend fun findByMeta(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ): TrackFeatureProfile? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        dao.findByMeta(cleanTitle, cleanArtist, album.trim(), durationMs)?.let { return it.toDomain() }

        // 精确匹配失败再走宽松匹配：跨应用时系统媒体会话的字段与库里的标签经常只差
        // 一个括号、一个分隔符，或者干脆把 "歌名 - 歌手" 整串塞进标题。
        // 没有标题就没有可匹配的东西，直接放弃，避免 `LIKE '%%'` 命中任意一首。
        if (cleanTitle.isBlank() && cleanArtist.isBlank()) return null
        return dao.findByMetaLoose(
            title = cleanTitle,
            titleLike = "%${cleanTitle.ifBlank { cleanArtist }}%",
            artist = cleanArtist,
            artistLike = "%$cleanArtist%",
            album = album.trim(),
            durationMs = durationMs,
        )?.toDomain()
    }

    override suspend fun ensure(meta: TrackMeta): TrackFeatureProfile {
        dao.insertIgnore(TransitionProfileEntity.skeleton(meta, clock()))
        // 元信息可能变（用户改了标签），但特征不该因此失效。
        dao.refreshMeta(meta.trackId, meta.title, meta.artist, meta.album, meta.durationMs)

        val row = dao.find(meta.trackId)
            ?: error("ensure 之后仍无记录：${meta.trackId}")

        if (row.schemaVersion != FeatureSchema.CURRENT) {
            // 旧版本的数组语义不可用，整行退回 PENDING 等重算。
            dao.resetForSchema(meta.trackId, FeatureSchema.CURRENT, clock())
            emitChange(FeatureChange(meta.trackId, FeatureSection.DSP))
            emitChange(FeatureChange(meta.trackId, FeatureSection.VAD))
            emitChange(FeatureChange(meta.trackId, FeatureSection.HEAVY))
            return dao.find(meta.trackId)?.toDomain() ?: row.toDomain()
        }
        return row.toDomain()
    }

    override suspend fun putDsp(trackId: String, dsp: DspFeatures): Boolean {
        val updated = dao.updateDsp(
            trackId = trackId,
            status = dsp.status.name,
            bpm = dsp.bpm,
            beatGrid = FeatureJson.encodeLongs(dsp.beatGridMs),
            downbeats = FeatureJson.encodeLongs(dsp.downbeatsMs),
            replayGainDb = dsp.replayGainDb,
            integratedLufs = dsp.integratedLufs,
            headSilenceMs = dsp.headSilenceMs,
            tailSilenceMs = dsp.tailSilenceMs,
            silenceAnalyzed = dsp.silenceAnalyzed,
            now = clock(),
        )
        if (updated > 0) emitChange(FeatureChange(trackId, FeatureSection.DSP))
        return updated > 0
    }

    override suspend fun putVad(trackId: String, vad: VadFeatures): Boolean {
        val updated = dao.updateVad(
            trackId = trackId,
            status = vad.status.name,
            ranges = FeatureJson.encodeVocalRanges(vad.vocalActiveRanges),
            now = clock(),
        )
        if (updated > 0) emitChange(FeatureChange(trackId, FeatureSection.VAD))
        return updated > 0
    }

    override suspend fun putSections(trackId: String, sections: List<TrackSection>): Boolean {
        val updated = dao.updateSections(
            trackId = trackId,
            sections = FeatureJson.encodeSections(sections),
            now = clock(),
        )
        if (updated > 0) emitChange(FeatureChange(trackId, FeatureSection.SECTIONS))
        return updated > 0
    }

    override suspend fun putBeat(
        trackId: String,
        bpm: Float,
        beatsMs: List<Long>,
        downbeatsMs: List<Long>,
        source: String,
        confidence: Float,
        meter: Int,
        status: AnalysisStatus,
    ): Boolean {
        val updated = dao.updateBeat(
            trackId = trackId,
            bpm = bpm,
            beats = FeatureJson.encodeLongs(beatsMs),
            downbeats = FeatureJson.encodeLongs(downbeatsMs),
            source = source,
            confidence = confidence,
            meter = meter,
            status = status.name,
            now = clock(),
        )
        if (updated > 0) emitChange(FeatureChange(trackId, FeatureSection.DSP))
        return updated > 0
    }

    override suspend fun putHeavy(trackId: String, heavy: HeavyFeatures): Boolean {
        val updated = dao.updateHeavy(
            trackId = trackId,
            status = heavy.status.name,
            drumHits = FeatureJson.encodeDrumHits(heavy.drumHits),
            energyCurve = FeatureJson.encodeFloats(heavy.vocalEnergyCurve),
            bassActive = heavy.bassActive,
            attempts = heavy.attempts,
            lastError = heavy.lastError,
            now = clock(),
        )
        if (updated > 0) emitChange(FeatureChange(trackId, FeatureSection.HEAVY))
        return updated > 0
    }

    override suspend fun claimHeavy(trackId: String): Boolean {
        val now = clock()
        // 超过这个时长仍停在 PROCESSING 的条目视为上一任已死（进程被杀等），允许回收重跑。
        // 比单曲最长推理时间宽一档，避免把仍在正常跑的条目抢走。
        val staleBefore = now - STALE_HEAVY_PROCESSING_MS
        return dao.claimHeavy(trackId, now, staleBefore) > 0
    }

    /** 没有行 = 还没建骨架，等同于「需要节拍分析」。 */
    override suspend fun needsBeat(trackId: String): Boolean =
        dao.beatStatusOf(trackId)?.let { it == AnalysisStatus.PENDING.name } ?: true

    override suspend fun claimBeat(trackId: String): Boolean =
        dao.claimBeat(trackId, clock()) > 0

    override suspend fun markBeatFailed(trackId: String) {
        if (dao.markBeatFailed(trackId, clock()) > 0) {
            emitChange(FeatureChange(trackId, FeatureSection.DSP))
        }
    }

    override suspend fun releaseBeat(trackId: String) {
        dao.releaseBeat(trackId, clock())
    }

    /**
     * 运行环境换代后重排失败的节拍条目，返回重排数量。
     *
     * 不发 [FeatureChange]：这条 UPDATE 跨所有曲目，事件总线的 key 是单曲 trackId，
     * 用空 id 广播反而会让订阅方误判。调用时机是启动扫描之前，UI 拿到的已经是新状态。
     */
    suspend fun requeueFailedBeats(): Int = dao.requeueFailedBeats(clock())

    /** 启动时回收上一进程残留的 PROCESSING 重型条目。返回回收数量。 */
    suspend fun resetProcessingHeavy(): Int = dao.resetProcessingHeavy(clock())

    override suspend fun heavyQueue(limit: Int, maxAttempts: Int): List<TrackMeta> =
        dao.heavyQueue(limit, maxAttempts).map { it.toMeta() }

    override suspend fun forget(trackId: String) {
        dao.delete(trackId)
    }

    override suspend fun clear() {
        dao.deleteAll()
    }

    private companion object {
        /** 重型分析单曲最长预计耗时约几分钟，15 分钟还没回写视为「上一任已死」。 */
        const val STALE_HEAVY_PROCESSING_MS = 15L * 60L * 1000L
    }
}
