package dev.folia.data.analysis

import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.DspFeatures
import dev.folia.domain.analysis.FeatureChange
import dev.folia.domain.analysis.FeatureSchema
import dev.folia.domain.analysis.FeatureSection
import dev.folia.domain.analysis.HeavyFeatures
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
     * `tryEmit` 而不是 `emit`：写库已经成功，通知失败不能让调用方以为写入失败。
     * 缓冲 32 条足够——消费端只关心「哪首变了」，重复事件本身无害。
     */
    private val _changes = MutableSharedFlow<FeatureChange>(extraBufferCapacity = 32)
    override val changes: SharedFlow<FeatureChange> = _changes.asSharedFlow()

    override fun observe(trackId: String): Flow<TrackFeatureProfile?> =
        dao.observe(trackId).map { it?.toDomain() }

    override suspend fun get(trackId: String): TrackFeatureProfile? =
        dao.find(trackId)?.toDomain()

    override suspend fun ensure(meta: TrackMeta): TrackFeatureProfile {
        dao.insertIgnore(TransitionProfileEntity.skeleton(meta, clock()))
        // 元信息可能变（用户改了标签），但特征不该因此失效。
        dao.refreshMeta(meta.trackId, meta.title, meta.artist, meta.album, meta.durationMs)

        val row = dao.find(meta.trackId)
            ?: error("ensure 之后仍无记录：${meta.trackId}")

        if (row.schemaVersion != FeatureSchema.CURRENT) {
            // 旧版本的数组语义不可用，整行退回 PENDING 等重算。
            dao.resetForSchema(meta.trackId, FeatureSchema.CURRENT, clock())
            _changes.tryEmit(FeatureChange(meta.trackId, FeatureSection.DSP))
            _changes.tryEmit(FeatureChange(meta.trackId, FeatureSection.VAD))
            _changes.tryEmit(FeatureChange(meta.trackId, FeatureSection.HEAVY))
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
        if (updated > 0) _changes.tryEmit(FeatureChange(trackId, FeatureSection.DSP))
        return updated > 0
    }

    override suspend fun putVad(trackId: String, vad: VadFeatures): Boolean {
        val updated = dao.updateVad(
            trackId = trackId,
            status = vad.status.name,
            ranges = FeatureJson.encodeVocalRanges(vad.vocalActiveRanges),
            now = clock(),
        )
        if (updated > 0) _changes.tryEmit(FeatureChange(trackId, FeatureSection.VAD))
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
        if (updated > 0) _changes.tryEmit(FeatureChange(trackId, FeatureSection.HEAVY))
        return updated > 0
    }

    override suspend fun claimHeavy(trackId: String): Boolean =
        dao.claimHeavy(trackId, clock()) > 0

    override suspend fun heavyQueue(limit: Int, maxAttempts: Int): List<TrackMeta> =
        dao.heavyQueue(limit, maxAttempts).map { it.toMeta() }

    override suspend fun forget(trackId: String) {
        dao.delete(trackId)
    }

    override suspend fun clear() {
        dao.deleteAll()
    }
}
