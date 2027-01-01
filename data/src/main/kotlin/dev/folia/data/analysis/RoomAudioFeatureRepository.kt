package dev.folia.data.analysis

import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.DspFeatures
import dev.folia.domain.analysis.FeatureChange
import dev.folia.domain.analysis.FeatureSchema
import dev.folia.domain.analysis.FeatureSection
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
 * 轻量与段落并发写同一首，各自只碰自己那几列。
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
            emitChange(FeatureChange(meta.trackId, FeatureSection.SECTIONS))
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

    override suspend fun forget(trackId: String) {
        dao.delete(trackId)
    }

    override suspend fun clear() {
        dao.deleteAll()
    }

}
