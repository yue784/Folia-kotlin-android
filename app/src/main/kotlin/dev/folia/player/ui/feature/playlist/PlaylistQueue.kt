package dev.folia.player.ui.feature.playlist

import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.player.integration.OnlineCoverStore

/**
 * 歌单条目 → 可播放队列（原由旧歌单列表屏持有，现由网格歌单详情墙 `GridPlaylistScreen` 使用）。
 *
 * 条目里的本地引用在曲库里找不到时跳过；在线条目用条目里存的显示快照现造 `Track`
 * （`uri` 是 `folia-online://`，播到哪首由引擎懒解析）。`startIndex` 给「从这一条开始播」用。
 */
internal data class QueueSnapshot(
    val tracks: List<Track>,
    /** 条目 key → 在 [tracks] 里的下标。 */
    val startIndex: Map<String, Int>,
)

internal fun buildQueue(
    entries: List<FoliaPlaylistEntry>,
    tracksById: Map<String, Track>,
): QueueSnapshot {
    val tracks = ArrayList<Track>(entries.size)
    val index = HashMap<String, Int>(entries.size)
    entries.forEach { entry ->
        val track = when (val ref = entry.ref) {
            is PlaylistEntryRef.Local -> tracksById[ref.trackId]
            is PlaylistEntryRef.Online -> {
                val cover = ref.coverUrl?.takeIf { it.isNotBlank() }
                Track(
                    id = "online:${ref.providerId}:${ref.mediaId}",
                    uri = OnlineTrackUri.build(
                        providerId = ref.providerId,
                        mediaId = ref.mediaId,
                        extra = ref.providerData,
                        meta = OnlineTrackUri.Meta(
                            title = ref.title,
                            artist = ref.artist,
                            album = ref.album,
                            durationMs = ref.durationMs,
                        ),
                    ),
                    title = ref.title.ifBlank { "未知歌曲" },
                    artist = ref.artist.ifBlank { "未知歌手" },
                    album = ref.album,
                    durationMs = ref.durationMs,
                    albumId = cover?.let(OnlineCoverStore::albumIdFor) ?: -1L,
                    coverUrl = cover,
                )
            }
        } ?: return@forEach
        index[entry.ref.key] = tracks.size
        tracks += track
    }
    return QueueSnapshot(tracks, index)
}
