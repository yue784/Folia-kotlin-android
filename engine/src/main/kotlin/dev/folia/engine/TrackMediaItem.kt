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
 * 这里只做投影，不解析、不下载；在线歌的取流、加密缓存与解密由
 * `OnlineCachingDataSource` 在数据源层完成（队列里放的是占位 uri）。
 */
internal fun Track.toMediaItem(): MediaItem {
    val remoteCover = coverUrl
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist.ifBlank { null })
        .setAlbumTitle(album.ifBlank { null })
        .apply {
            // 封面提示：系统通知/锁屏会据此取图；取不到也不影响播放。
            // 在线歌优先用远端地址（其 albumId 是合成值，MediaStore 里没有）。
            when {
                !remoteCover.isNullOrBlank() -> setArtworkUri(Uri.parse(remoteCover))
                albumId >= 0 -> setArtworkUri(Uri.parse("content://media/external/audio/albumart/$albumId"))
            }
        }
        .build()

    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(Uri.parse(uri))
        .setMediaMetadata(metadata)
        .build()
}
