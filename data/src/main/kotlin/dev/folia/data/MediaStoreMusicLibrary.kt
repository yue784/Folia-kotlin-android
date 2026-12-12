package dev.folia.data

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import dev.folia.domain.library.LocalFileNameMetadata
import dev.folia.domain.model.Track
import dev.folia.domain.repository.MusicLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * MediaStore 实现。只做一件事：把系统媒体库投影成 [Track]。
 *
 * 不返回真实路径：Android 10+ 的分区存储下路径随时会变/被拒，
 * 上层拿到的是 content:// URI，media3 的 DataSource 直接按 URI 读取，不再经过 fd。
 *
 * 标签缺失时用文件名兜底（[LocalFileNameMetadata]，对齐上游 `extractMetadataFromFilename`）：
 * 媒体库对没有歌手标签的文件给的是 `<unknown>`，这种情况下按「歌手 - 标题」再认一次，
 * 否则整个曲库会挤进一个「未知歌手」组。
 */
class MediaStoreMusicLibrary(private val context: Context) : MusicLibrary {

    override suspend fun loadTracks(): List<Track> = withContext(Dispatchers.IO) {
        @Suppress("DEPRECATION")  // VOLUME_EXTERNAL 需要 API 29，minSdk 26 只能用这个常量
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            // 集合页「按文件名 / 修改时间 / 音轨号」排序的三项事实（契约 10 §9.2、sonnet localSongSorting）。
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DATE_MODIFIED,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND " +
            "${MediaStore.Audio.Media.DURATION} >= ?"
        val arguments = arrayOf(MIN_DURATION_MS.toString())

        val tracks = ArrayList<Track>()
        context.contentResolver.query(
            collection,
            projection,
            selection,
            arguments,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val albumIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val dateAddedColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val displayNameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val trackNumberColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val dateModifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val trackNumber = cursor.getInt(trackNumberColumn)
                val fileName = cursor.getString(displayNameColumn).orEmpty()
                // 标签缺失时的兜底（上游 extractMetadataFromFilename）：媒体库给不出歌手时
                // （null 或 "<unknown>"），按「歌手 - 标题」的文件名认一次；有标签就不动它。
                val fromName = LocalFileNameMetadata.parse(fileName)
                val artist = cursor.getString(artistColumn)
                    ?.takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING }
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { fromName.artist.orEmpty() }
                tracks += Track(
                    id = id.toString(),
                    uri = ContentUris.withAppendedId(collection, id).toString(),
                    title = cursor.getString(titleColumn)?.takeIf { it.isNotBlank() }
                        ?: fromName.title.ifBlank { "未知曲目" },
                    artist = artist,
                    album = cursor.getString(albumColumn).orEmpty(),
                    durationMs = cursor.getLong(durationColumn),
                    albumId = cursor.getLong(albumIdColumn),
                    folderPath = cursor.getString(dataColumn).orEmpty()
                        .substringBeforeLast('/'),
                    dateAddedSeconds = cursor.getLong(dateAddedColumn),
                    fileName = fileName,
                    // MediaStore 的 TRACK 用 0 表示「没有编号」，与 sonnet 的 `trackNumber?: number` 同义。
                    trackNumber = trackNumber.takeIf { it > 0 },
                    modifiedSeconds = cursor.getLong(dateModifiedColumn),
                )
            }
        }
        tracks
    }

    private companion object {
        /** 太短的多半是提示音/录音碎片，不该出现在音乐列表里。 */
        const val MIN_DURATION_MS = 10_000L
    }
}
