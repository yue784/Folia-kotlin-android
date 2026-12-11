package dev.folia.domain.model

/**
 * 一首可播放的音频。
 *
 * [uri] 是唯一可以被引擎消费的东西，但它**故意不是路径**：
 * Android 的媒体库给的是 content://，SAF/网络流将来也是别的 scheme。
 * 把 URI 换成文件描述符是基础设施的事（engine 模块注入的 opener），
 * domain 只负责携带它。
 */
data class Track(
    val id: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    /** MediaStore 专辑 ID；-1 表示未知。封面按它加载（G4 最小增量）。 */
    val albumId: Long = -1,
    /** 文件所在父目录（MediaStore DATA 截去文件名）。首页「文件夹」分组用，纯展示不用于访问。 */
    val folderPath: String = "",
    /** 加入媒体库的时间（秒）。组封面取「最近加入、带封面的那首」，对齐 PC getLocalCoverUrl。 */
    val dateAddedSeconds: Long = 0,
    /**
     * 文件名（含后缀，MediaStore DISPLAY_NAME）。本地排序「按文件名」用；
     * 在线歌曲没有磁盘文件，留空。
     */
    val fileName: String = "",
    /** 音轨号（MediaStore TRACK；0 / 缺失记为 null）。「按音轨号」排序用。 */
    val trackNumber: Int? = null,
    /** 文件最后修改时间（秒，MediaStore DATE_MODIFIED）。「按修改时间」排序用。 */
    val modifiedSeconds: Long = 0,
    /**
     * 在线曲目的远端封面地址（本地歌为空，走 [albumId] 查 MediaStore）。
     * 播放页 / 播放条 / 通知栏按它取图：在线歌的 [albumId] 是合成值，MediaStore 里查不到。
     */
    val coverUrl: String? = null,
) {
    val displaySubtitle: String
        get() = if (artist.isBlank()) album else artist

    /**
     * 持久化用的稳定标识（见 [StableTrackId]）。
     *
     * 分析结果（Room 主键）、跨应用特征契约都按它索引，**不要**再用 [id] 做持久化 key：
     * 本地曲目的 [id] 会随媒体库重建而重排。
     */
    val stableId: String
        get() = StableTrackId.of(id, uri, durationMs)
}
