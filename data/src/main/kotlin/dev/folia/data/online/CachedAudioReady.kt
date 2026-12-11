package dev.folia.data.online

/**
 * 一份密文缓存**刚刚完整落盘**的通知（不是「可以播放」，而是「文件已经是完整的」）。
 *
 * 为什么需要它：播放路径上的 `storeAsync` 是 fire-and-forget —— 起播不等下载，
 * 因此没有任何地方能知道「这首下完了」。离线分析必须卡在「文件完整且写入流已关闭」
 * 之后才能读，否则会读到半个文件。这个事件就是那唯一的时机点。
 *
 * [providerId] / [mediaId] 是缓存文件名（SHA-256 摘要）的原始输入，无法从
 * [fileName] 反推，所以必须由发起下载的一方带下来；有了它们才能拼出与
 * `StableTrackId` 一致的 `trackId`，分析结果才存得进 Room。
 */
data class CachedAudioReady(
    val fileName: String,
    val providerId: String,
    val mediaId: String,
) {
    /** 与 `dev.folia.domain.model.StableTrackId` 对在线曲目的生成规则保持一致。 */
    val trackId: String get() = "online:$providerId:$mediaId"
}
