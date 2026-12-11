package dev.folia.domain.analysis

/**
 * 分析结果的数据契约（对应「智能播放与音频分析引擎」契约 §4，并补上原稿的四处缺口）。
 *
 * 三条铁律：
 *  1. **所有时间戳都是「距音频起点的毫秒数」**，见 [TimelineBase.AUDIO_START_MS]。
 *     不要混入 LRC 的 `[offset:]`、也不要混入蓝牙输出延迟——那是消费端（渲染端）的事。
 *  2. **[TrackFeatureProfile.schemaVersion] 必须随字段语义变化升级**，否则旧数据会被
 *     当成新语义读，症状是「鼓点整体偏移」这类很难查的 bug。
 *  3. **特征按 [TrackFeatureProfile.trackId]（稳定 id）索引**，不是 Track.id。
 */

/**
 * 时间轴基准。目前只有一种：音频第 0 帧。
 *
 * 保留成显式字段而不是隐含约定，是为了将来「分析的是带 offset 的整轨」时不至于
 * 让消费端猜。消费端遇到不认识的值应当直接放弃使用该 profile，而不是硬套。
 */
object TimelineBase {
    const val AUDIO_START_MS: String = "AUDIO_START_MS"
}

/**
 * 契约版本号。字段增删改语义时 +1，并在读侧按版本丢弃/迁移。
 *
 * v2：引入 Beat This! 模型节拍。bpm / beatGridMs / downbeatsMs 的语义从
 * 「轻量能量法的等间隔铺格」升级为「模型的逐拍真实检测（可能变速）」；
 * 读侧据此丢弃 v1 的旧网格并重算，避免把等间隔格当成真拍点。
 */
object FeatureSchema {
    const val CURRENT: Int = 2
}

/**
 * 分析段的状态机。
 *
 * `PENDING → PROCESSING → COMPLETED | FAILED`，`FAILED` 可回到 `PENDING`（退避重试）。
 * 轻量段（dsp / vad）正常应当一次到 `COMPLETED`；重型段因为资源门槛可能长期停在
 * `PENDING`——这正是消费端必须同时支持「兜底路径」和「完整路径」的原因。
 */
enum class AnalysisStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    FAILED,
}

/**
 * 一次鼓点。`strength` 是 0..1 的相对强度，供视效分级（强鼓点爆发、弱鼓点脉冲）。
 *
 * [kind]：0=底鼓、1=军鼓、2=踩镲，-1=未分类（旧版本分析出来的行）。
 * 判据与 Web 侧的 `drumHitPicking.ts` 一致：三条频带（<150 Hz / 150–4000 Hz / >6000 Hz）
 * 里上升最强的带。消费端（律动视效的仿真鼓面、墨染、涟漪）要按类别分别驱动，
 * 没有它就只能把每个鼓点都当军鼓处理。
 */
data class DrumHit(
    val tMs: Long,
    val strength: Float,
    val kind: Int = KIND_UNKNOWN,
) {
    companion object {
        const val KIND_UNKNOWN = -1
        const val KIND_KICK = 0
        const val KIND_SNARE = 1
        const val KIND_HAT = 2
    }
}

/** 一段人声区间（闭开区间语义：`startMs` 有声，`endMs` 那一刻停止）。 */
data class VocalRange(
    val startMs: Long,
    val endMs: Long,
) {
    init {
        require(endMs >= startMs) { "人声区间结束早于开始：$startMs..$endMs" }
    }

    val durationMs: Long get() = endMs - startMs
}

/**
 * 轻量段：BPM / 拍网格 / 重拍 / 响度。
 *
 * [bpm] 为 0 表示没测出来（不要用 120 之类的默认值冒充，消费端会据此降级）。
 */
data class DspFeatures(
    val status: AnalysisStatus = AnalysisStatus.PENDING,
    val bpm: Float = 0f,
    /** 每一拍的起点（毫秒），从 [TimelineBase.AUDIO_START_MS] 起算。 */
    val beatGridMs: List<Long> = emptyList(),
    /** 每小节第一拍的位置，是 [beatGridMs] 的子集。 */
    val downbeatsMs: List<Long> = emptyList(),
    /**
     * 相对目标响度的增益（dB）。正值 = 这首比目标轻，要提；负值 = 要压。
     * 没有测出响度时为 0（中性），消费端必须能接受 0。
     */
    val replayGainDb: Float = 0f,
    /** 整轨积分响度（LUFS 近似值）；0 表示未知。仅诊断与调参用。 */
    val integratedLufs: Float = 0f,
    /**
     * 开头连续静音时长（毫秒）。
     *
     * 只有 [silenceAnalyzed] 为 true 时才可信；否则按 0 处理（不跳过）。
     * 过渡与起播据此跳过前奏空白。
     */
    val headSilenceMs: Long = 0L,
    /** 结尾连续静音时长（毫秒）。语义同 [headSilenceMs]。 */
    val tailSilenceMs: Long = 0L,
    /**
     * 是否跑过静音边界检测。
     *
     * 单独一个标志而不是靠「值为 0」判断：0 既可能是「确实没有静音」，
     * 也可能是「旧版本没测过」。前者可以放心用，后者必须退化成不裁剪。
     */
    val silenceAnalyzed: Boolean = false,
    /**
     * 拍网格来源（P1）：MODEL=模型逐拍检测，TRACKER_FALLBACK=轻量能量法，NONE=未分析。
     * 消费端据此决定信任级别；默认 NONE 保证旧数据只读到「没来源」时安全退回。
     */
    val beatSource: String = "NONE",
    /** 拍号：0=未知，3/4/5。默认 0 让消费端退回既有假设。 */
    val beatMeter: Int = 0,
    /** 网格置信度 0..1；默认 0。 */
    val beatConfidence: Float = 0f,
)

/** 轻量段：人声活动时间线（粗粒度兜底，精度到几十毫秒即可）。 */
data class VadFeatures(
    val status: AnalysisStatus = AnalysisStatus.PENDING,
    val vocalActiveRanges: List<VocalRange> = emptyList(),
)

/**
 * 重型段：由离线分离模型异步补充，可能永远不来。
 *
 * 这里**只存特征，不存分离出的音频**——原始 stem 用完即弃，既省存储也避免
 * 明文音频长期落在磁盘上（在线缓存本身是密文）。
 */
data class HeavyFeatures(
    val status: AnalysisStatus = AnalysisStatus.PENDING,
    /** 鼓轨起音点，按时间升序。 */
    val drumHits: List<DrumHit> = emptyList(),
    /**
     * 人声轨逐秒能量，下标 i 对应 `[i*1000, (i+1)*1000)`。
     *
     * 长度约定为 `ceil(durationMs / 1000)`；缺失的秒用 0 补齐，宁可显示「没人声」
     * 也不要让曲线整体错位。
     */
    val vocalEnergyCurve: List<Float> = emptyList(),
    /** 贝斯轨是否有持续低频活动（整曲级粗判，用于背景律动强度）。 */
    val bassActive: Boolean = false,
    /** 已尝试次数，用于退避重试。 */
    val attempts: Int = 0,
    /** 最近一次失败原因（可读文本），成功时置空。 */
    val lastError: String = "",
) {
    val isUsable: Boolean get() = status == AnalysisStatus.COMPLETED && drumHits.isNotEmpty()
}

/**
 * 曲目元信息（分析表的冗余列）。
 *
 * 为什么把 title/artist/album/duration 也存进来：跨应用契约里对方只有
 * 「通知/媒体会话里的歌名歌手」，没有我们的 trackId；冗余一份才能让它按
 * 名字反查。同时这些字段让分析表在媒体库重建后仍能自解释。
 */
data class TrackMeta(
    /** 稳定 id，见 `StableTrackId`。主键。 */
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
)

/** 一份完整的曲目特征档案。 */
data class TrackFeatureProfile(
    val meta: TrackMeta,
    val schemaVersion: Int = FeatureSchema.CURRENT,
    /** 见 [TimelineBase]；消费端不认识就整份丢弃。 */
    val timelineBase: String = TimelineBase.AUDIO_START_MS,
    val dsp: DspFeatures = DspFeatures(),
    val vad: VadFeatures = VadFeatures(),
    val heavy: HeavyFeatures = HeavyFeatures(),
    /**
     * 段落粗分（P3）：整轨能量台阶切出来的段，用于视效的段落级明暗编排。
     *
     * 独立于 [dsp] / [heavy]：它由轻量流式解码顺手算出，不依赖模型，
     * 也不随模型开关变化。空列表 = 还没算过（旧数据或超短曲）。
     */
    val sections: List<TrackSection> = emptyList(),
    /** 最后一次写入时间（epoch ms），用于排查「为什么还是旧数据」。 */
    val updatedAtMs: Long = 0L,
) {
    val trackId: String get() = meta.trackId
    val durationMs: Long get() = meta.durationMs
}

/** 特征变更通知的粒度：消费端据此决定要不要重新拉整份档案。 */
enum class FeatureSection { DSP, VAD, HEAVY, SECTIONS }

/**
 * 特征写库后的变更信号（A4 伏笔）。
 *
 * 现在只有内部消费（智能动感、将来的 ContentProvider 的 `notifyChange`）。
 * 做成热流是因为它表达的是「刚刚发生了什么」，不是「现在是什么状态」——
 * 状态该由 [AudioFeatureRepository.get] 提供，两者不要混用。
 */
data class FeatureChange(
    val trackId: String,
    val section: FeatureSection,
)
