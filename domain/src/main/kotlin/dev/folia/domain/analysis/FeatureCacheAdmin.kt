package dev.folia.domain.analysis

/**
 * 「音轨分析数据」的统计快照。
 *
 * [bytes] 是数据库文件的实际占用（含 WAL），不是按字段长度估算的：
 * 用户在这里关心的是「清掉能腾多少空间」，与系统设置里的口径一致才不会对不上。
 */
data class FeatureCacheStats(
    val tracks: Int = 0,
    /** 轻量段完成的数量（BPM / 拍点 / 首尾静音 / VAD）。 */
    val analyzed: Int = 0,
    /** 重型分离完成的数量（SCNet 四轨，最有价值也最耗电）。 */
    val separated: Int = 0,
    /**
     * 有**模型拍点**的数量（Beat This!，智能过渡真正用来对拍的那一层）。
     *
     * 单独一列而不是并进 [analyzed]：本地曲目只跑节拍、不跑轻量/重型，dspStatus
     * 永远是 PENDING；只看 analyzed 会让用户以为「分析没动」，其实接缝早已对齐。
     */
    val beatReady: Int = 0,
    val bytes: Long = 0L,
) {
    val isEmpty: Boolean get() = tracks == 0
}

/**
 * 分析缓存的管理入口：设置页「存储」用它展示占用并清空。
 *
 * 单独于 [AudioFeatureRepository] 的原因：仓库是播放路径的读接口，只需要
 * 「查一首、写一段」；统计与清空是低频的管理操作，还要连带取消排队中的
 * WorkManager 任务、通知播放器丢弃内存索引，职责不同。
 */
interface FeatureCacheAdmin {

    /** 当前占用。任何一段分析都没跑过时返回全 0，而不是 null。 */
    suspend fun stats(): FeatureCacheStats

    /**
     * 清空全部分析结果，并取消排队中的分析任务。
     *
     * 返回**清除前**的统计，供 UI 显示「已清除 N 首 · 释放 X」。
     * 清除后过渡会退化为「固定时长、不裁静音」，直到下次播放重新分析。
     */
    suspend fun clearAll(): FeatureCacheStats
}
