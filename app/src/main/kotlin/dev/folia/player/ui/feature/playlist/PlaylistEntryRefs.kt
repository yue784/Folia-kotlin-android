package dev.folia.player.ui.feature.playlist

import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineTrackUri

/**
 * 队列曲目 → 本地歌单条目：在线曲（`folia-online://` 占位 uri）带完整显示快照存进歌单，
 * 本地曲按 trackId 存；两样都解析不出来的（没有来源）不进歌单，与 major `canSaveQueueAsPlaylist` 一致。
 *
 * 主页控制栏与播放页面板的「保存为歌单」共用这一份解析，避免两处规则漂移。
 */
internal fun Track.toPlaylistEntryRef(): PlaylistEntryRef? {
    val online = OnlineTrackUri.parse(uri)
    if (online != null) {
        return PlaylistEntryRef.Online(
            providerId = online.providerId,
            mediaId = online.mediaId,
            title = title,
            artist = artist,
            album = album,
            coverUrl = coverUrl,
            durationMs = durationMs,
            providerData = online.extra,
        )
    }
    if (id.startsWith("online:")) return null
    return PlaylistEntryRef.Local(id)
}
