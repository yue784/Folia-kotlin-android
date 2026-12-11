package dev.folia.data.analysis

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.folia.domain.analysis.AnalysisStatus
import dev.folia.domain.analysis.DspFeatures
import dev.folia.domain.analysis.FeatureSchema
import dev.folia.domain.analysis.HeavyFeatures
import dev.folia.domain.analysis.TimelineBase
import dev.folia.domain.analysis.TrackFeatureProfile
import dev.folia.domain.analysis.TrackMeta
import dev.folia.domain.analysis.VadFeatures

/**
 * 特征档案表。
 *
 * 三处「现在多写一列、以后少改一次表」的冗余（伏笔 A2）：
 *  - [title] / [artist] / [album] / [durationMs]：跨应用契约里，对方手上只有歌名歌手，
 *    没有我们的 trackId。冗余一份，它才能按名字反查（ContentProvider 的 query 靠它）；
 *  - [schemaVersion]：模型升级后要能识别「这行是旧语义」，否则只能整表清空；
 *  - [timelineBase]：所有时间戳的基准。现在恒为 `AUDIO_START_MS`，但显式存下来，
 *    将来引入「带偏移的整轨分析」时消费端不必猜。
 *
 * 数组字段用 TEXT 存紧凑 JSON（见 [FeatureJson]）：这些字段只整体读写，没有逐元素查询。
 */
@Entity(
    tableName = "track_feature_profile",
    indices = [
        // 重型分析队列按状态 + 更新时间取前 N 条，这是唯一的批量查询路径。
        Index(value = ["heavyStatus", "updatedAtMs"]),
        // 跨应用按「歌名 + 歌手」反查。
        Index(value = ["title", "artist"]),
    ],
)
data class TransitionProfileEntity(
    /** 稳定 id（`StableTrackId`），不是 Track.id。 */
    @PrimaryKey @ColumnInfo(name = "trackId") val trackId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "artist") val artist: String,
    @ColumnInfo(name = "album") val album: String,
    @ColumnInfo(name = "durationMs") val durationMs: Long,
    @ColumnInfo(name = "schemaVersion") val schemaVersion: Int,
    @ColumnInfo(name = "timelineBase") val timelineBase: String,
    @ColumnInfo(name = "updatedAtMs") val updatedAtMs: Long,

    // ---- 轻量：DSP ----
    @ColumnInfo(name = "dspStatus") val dspStatus: String,
    @ColumnInfo(name = "bpm") val bpm: Float,
    @ColumnInfo(name = "beatGridMsJson") val beatGridMsJson: String,
    @ColumnInfo(name = "downbeatsMsJson") val downbeatsMsJson: String,
    @ColumnInfo(name = "replayGainDb") val replayGainDb: Float,
    @ColumnInfo(name = "integratedLufs") val integratedLufs: Float,

    // ---- 轻量：首尾静音 ----
    // 1→2 版本新增。DEFAULT 0/false 正好等于「还没测过」：
    // 迁移后用 needsAnalysis 补跑一次轻量段即可，不必清库重算重型。
    @ColumnInfo(name = "headSilenceMs", defaultValue = "0") val headSilenceMs: Long,
    @ColumnInfo(name = "tailSilenceMs", defaultValue = "0") val tailSilenceMs: Long,
    @ColumnInfo(name = "silenceAnalyzed", defaultValue = "0") val silenceAnalyzed: Boolean,

    // ---- 轻量：VAD ----
    @ColumnInfo(name = "vadStatus") val vadStatus: String,
    @ColumnInfo(name = "vocalRangesJson") val vocalRangesJson: String,

    // ---- 重型：离线分离 ----
    @ColumnInfo(name = "heavyStatus") val heavyStatus: String,
    @ColumnInfo(name = "drumHitsJson") val drumHitsJson: String,
    @ColumnInfo(name = "vocalEnergyCurveJson") val vocalEnergyCurveJson: String,
    @ColumnInfo(name = "bassActive") val bassActive: Boolean,
    @ColumnInfo(name = "heavyAttempts") val heavyAttempts: Int,
    @ColumnInfo(name = "heavyLastError") val heavyLastError: String,

    // ---- 模型节拍来源（v3 新增）----
    // 带默认值：AutoMigration 2→3 给已有行填 NONE / 0，语义是「没分析过」。
    @ColumnInfo(name = "beatSource", defaultValue = "'NONE'") val beatSource: String = "NONE",
    @ColumnInfo(name = "beatMeter", defaultValue = "0") val beatMeter: Int = 0,
    @ColumnInfo(name = "beatConfidence", defaultValue = "0") val beatConfidence: Float = 0f,
    /**
     * 模型节拍的**独立**进度（v4 新增）。
     *
     * 为什么不能借用 heavyStatus：节拍与 SCNet 是两条独立的链——节拍几十秒就能出结果，
     * SCNet 要几分钟、还要 Wi-Fi。以前节拍寄生在重型 Worker 里，结果是「SCNet 已完成
     * 的旧曲目永远不再跑节拍」，智能过渡对这些曲子永久退化成固定时长。
     */
    @ColumnInfo(name = "beatStatus", defaultValue = "'PENDING'") val beatStatus: String = "PENDING",

    /**
     * 段落粗分（v5 新增）：整轨能量台阶切出来的段，`[[start,end,level×1000,tag], ...]`。
     *
     * 空串 = 还没算过。由轻量流式解码顺手产出，不依赖模型开关；
     * 消费端（律动视效）拿它做「安静段压暗、副歌提亮」的慢速编排。
     */
    @ColumnInfo(name = "sectionsJson", defaultValue = "''") val sectionsJson: String = "",
) {

    fun toDomain(): TrackFeatureProfile = TrackFeatureProfile(
        meta = TrackMeta(
            trackId = trackId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
        ),
        schemaVersion = schemaVersion,
        timelineBase = timelineBase,
        dsp = DspFeatures(
            status = parseStatus(dspStatus),
            bpm = bpm,
            beatGridMs = FeatureJson.decodeLongs(beatGridMsJson),
            downbeatsMs = FeatureJson.decodeLongs(downbeatsMsJson),
            replayGainDb = replayGainDb,
            integratedLufs = integratedLufs,
            headSilenceMs = headSilenceMs,
            tailSilenceMs = tailSilenceMs,
            silenceAnalyzed = silenceAnalyzed,
            beatSource = beatSource,
            beatMeter = beatMeter,
            beatConfidence = beatConfidence,
        ),
        vad = VadFeatures(
            status = parseStatus(vadStatus),
            vocalActiveRanges = FeatureJson.decodeVocalRanges(vocalRangesJson),
        ),
        heavy = HeavyFeatures(
            status = parseStatus(heavyStatus),
            drumHits = FeatureJson.decodeDrumHits(drumHitsJson),
            vocalEnergyCurve = FeatureJson.decodeFloats(vocalEnergyCurveJson),
            bassActive = bassActive,
            attempts = heavyAttempts,
            lastError = heavyLastError,
        ),
        sections = FeatureJson.decodeSections(sectionsJson),
        updatedAtMs = updatedAtMs,
    )

    fun toMeta(): TrackMeta = TrackMeta(trackId, title, artist, album, durationMs)

    companion object {
        /**
         * 单例状态的 schemaVersion 以列值为准——旧行会带着旧版本号被读到，
         * 调用方才好据此决定「要不要重算」。
         */
        fun parseStatus(raw: String): AnalysisStatus =
            runCatching { AnalysisStatus.valueOf(raw) }.getOrDefault(AnalysisStatus.PENDING)

        /** 新骨架：元信息齐全，三段都是 PENDING。 */
        fun skeleton(meta: TrackMeta, now: Long): TransitionProfileEntity = TransitionProfileEntity(
            trackId = meta.trackId,
            title = meta.title,
            artist = meta.artist,
            album = meta.album,
            durationMs = meta.durationMs,
            schemaVersion = FeatureSchema.CURRENT,
            timelineBase = TimelineBase.AUDIO_START_MS,
            updatedAtMs = now,
            dspStatus = AnalysisStatus.PENDING.name,
            bpm = 0f,
            beatGridMsJson = "[]",
            downbeatsMsJson = "[]",
            replayGainDb = 0f,
            integratedLufs = 0f,
            headSilenceMs = 0L,
            tailSilenceMs = 0L,
            silenceAnalyzed = false,
            vadStatus = AnalysisStatus.PENDING.name,
            vocalRangesJson = "[]",
            heavyStatus = AnalysisStatus.PENDING.name,
            drumHitsJson = "[]",
            vocalEnergyCurveJson = "[]",
            bassActive = false,
            heavyAttempts = 0,
            heavyLastError = "",
            beatStatus = AnalysisStatus.PENDING.name,
            sectionsJson = "",
        )
    }
}
