package dev.folia.domain.repository

import dev.folia.domain.locator.PlaybackSource

/**
 * 「播放来源」（队列从哪张集合的页面开始播）的持久化契约。
 *
 * 与播放现场（[PlaybackRestoreStore]）分开存：来源在播放器接受队列之后才写，
 * 且跨重启有效（重启恢复队列后，定位仍能回到那张集合页）。传 null = 清空。
 */
interface PlaybackSourceStore {
    suspend fun load(): PlaybackSource?
    suspend fun save(source: PlaybackSource?)
}
