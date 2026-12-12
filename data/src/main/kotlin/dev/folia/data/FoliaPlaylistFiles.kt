package dev.folia.data

import android.content.Context
import android.net.Uri
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.playlist.FoliaPlaylistCodec
import dev.folia.domain.repository.FoliaPlaylistRepository
import dev.folia.domain.repository.MusicLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** 歌单文件的读写（SAF Uri）。UI 只给 Uri，不碰 InputStream。 */
class FoliaPlaylistFileStore(private val context: Context) {

    suspend fun readText(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            }
        }.getOrNull()
    }

    suspend fun writeText(uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                output.write(text.toByteArray(Charsets.UTF_8))
            }
            true
        } catch (_: FileNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /** 从 Uri 推一个不带后缀的显示名；拿不到就返回 null。 */
    fun displayNameOf(uri: Uri): String? {
        val raw = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment
        return raw?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
    }
}

/** 导入结果：给用户一句能说清「发生了什么」的话。 */
data class PlaylistImportOutcome(
    val playlist: FoliaPlaylist,
    /** 条目数（全部进歌单的）。 */
    val total: Int,
    /** M3U 里没能对上本地曲库的行数。 */
    val unmatched: Int,
    /** 完全认不出格式时为 false。 */
    val recognized: Boolean,
)

/**
 * 歌单文件导入。
 *
 * 两种格式：
 *  - `.folia`：本端导出格式，原样恢复（含在线条目）；
 *  - `.m3u / .m3u8`：只恢复本地曲目。普通 M3U 写的是文件路径，而本端曲库只认
 *    MediaStore，所以按「文件名 → 歌名+歌手」两级匹配；匹配不上的行计数后跳过，
 *    不会伪造一条指向不存在文件的条目。
 */
class FoliaPlaylistImporter(
    private val repository: FoliaPlaylistRepository,
    private val library: MusicLibrary,
) {

    suspend fun import(text: String, fallbackName: String): PlaylistImportOutcome {
        // 先试 .folia：它的首行是固定标记，认错的可能性为零。
        FoliaPlaylistCodec.decode(text)?.let { decoded ->
            val stored = repository.import(decoded.copy(name = decoded.name.ifBlank { fallbackName }))
            return PlaylistImportOutcome(
                playlist = stored,
                total = stored.entries.size,
                unmatched = 0,
                recognized = true,
            )
        }

        val m3u = FoliaPlaylistCodec.m3uDecode(text)
        if (m3u.isEmpty()) {
            return PlaylistImportOutcome(
                playlist = FoliaPlaylist(
                    id = "",
                    name = fallbackName,
                    createdAt = 0,
                    updatedAt = 0,
                ),
                total = 0,
                unmatched = 0,
                recognized = false,
            )
        }

        val tracks = runCatching { library.loadTracks() }.getOrElse { emptyList() }
        val byFileName = tracks.associateBy { it.fileName.lowercase() }
        val byTitleArtist = tracks.associateBy { "${it.title.lowercase()}|${it.artist.lowercase()}" }

        var unmatched = 0
        val refs = ArrayList<PlaylistEntryRef>(m3u.size)
        m3u.forEach { entry ->
            val direct = entry.ref
            if (direct != null) {
                // folia:// 行本身不带元数据，M3U 的 EXTINF 才是歌名 / 歌手 / 时长的来源。
                refs += if (direct is PlaylistEntryRef.Online && direct.title.isBlank()) {
                    direct.copy(
                        title = entry.title,
                        artist = entry.artist,
                        durationMs = entry.durationMs,
                    )
                } else {
                    direct
                }
                return@forEach
            }
            val pathName = entry.path.substringAfterLast('/').substringAfterLast('\\').lowercase()
            val byFile = byFileName[pathName]
            if (byFile != null) {
                refs += PlaylistEntryRef.Local(byFile.id)
                return@forEach
            }
            val byMeta = if (entry.title.isNotBlank()) {
                byTitleArtist["${entry.title.lowercase()}|${entry.artist.lowercase()}"]
            } else {
                null
            }
            if (byMeta != null) {
                refs += PlaylistEntryRef.Local(byMeta.id)
            } else {
                unmatched++
            }
        }

        val now = System.currentTimeMillis()
        val imported = FoliaPlaylist(
            id = "",
            name = fallbackName.ifBlank { "导入的歌单" },
            createdAt = now,
            updatedAt = now,
            entries = refs.map { ref -> FoliaPlaylistEntry(ref = ref, addedAt = now) },
        )
        val stored = repository.import(imported)
        return PlaylistImportOutcome(
            playlist = stored,
            total = stored.entries.size,
            unmatched = unmatched,
            recognized = true,
        )
    }

    /** 导出：`.folia` 保真，`.m3u` 通用。 */
    fun export(playlist: FoliaPlaylist, format: ExportFormat): String = when (format) {
        ExportFormat.FOLIA -> FoliaPlaylistCodec.encode(playlist)
        ExportFormat.M3U -> FoliaPlaylistCodec.m3uEncode(playlist)
    }

    enum class ExportFormat { FOLIA, M3U }
}
