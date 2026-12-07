package dev.folia.engine

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dev.folia.domain.model.Track

/**
 * 读取层：把 domain 的 [Track] 投影成 media3 能直接消费的 [MediaItem]。
 *
 * 旧实现里「读取」是 `ContentResolver.openFileDescriptor` 拿到一个 fd 交给 C++ 引擎；
 * 换成 media3 后，ExoPlayer 的 DataSource 自己认识 `content://` / `file://`，
 * 所以读取层退化成一次无损投影——不再需要 fd、不再需要自己写文件代理。
 *
 * 这里只做投影，不解析、不下载；在线歌的「先落盘再生效」仍由 data 层的
 * `OnlineTrackCache` 负责（它产出的也是 `file://` URI，ExoPlayer 同样直接读）。
 */
internal fun Track.toMediaItem(): MediaItem {
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist.ifBlank { null })
        .setAlbumTitle(album.ifBlank { null })
        .apply {
            // 专辑封面提示：系统通知/锁屏会据此取图；取不到也不影响播放。
            if (albumId >= 0) {
                setArtworkUri(Uri.parse("content://media/external/audio/albumart/$albumId"))
            }
        }
        .build()

    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(Uri.parse(uri))
        .setMediaMetadata(metadata)
        .build()
}
