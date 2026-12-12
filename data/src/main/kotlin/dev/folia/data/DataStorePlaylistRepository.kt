package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.model.Playlist
import dev.folia.domain.repository.PlaylistRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.net.URLDecoder
import java.net.URLEncoder

private val Context.playlistDataStore: DataStore<Preferences> by preferencesDataStore("playlists")

private val LEGACY_LIBRARY_KEY = stringPreferencesKey("playlist_library")

/**
 * 旧版本地歌单存储（只有 `trackIds` 的那一版）。
 *
 * **已停用**：歌单已升级成 [dev.folia.domain.model.FoliaPlaylist]（跨来源、带条目与来源），
 * 存在 [FoliaPlaylistDatabase] 里。这个类保留的唯一目的是「读一次旧数据做迁移」，
 * 迁移完成后不再有任何 UI 写入它。
 */
@Deprecated("歌单已迁移到 FoliaPlaylistRepository（Room）；这里只用于一次性读取旧数据")
class DataStorePlaylistRepository(private val context: Context) : PlaylistRepository {

    override val playlists: Flow<List<Playlist>> = context.playlistDataStore.data.map { prefs ->
        decodeLegacyPlaylists(prefs[LEGACY_LIBRARY_KEY].orEmpty())
    }

    override suspend fun save(playlist: Playlist) {
        context.playlistDataStore.edit { prefs ->
            val current = decodeLegacyPlaylists(prefs[LEGACY_LIBRARY_KEY].orEmpty()).toMutableList()
            val idx = current.indexOfFirst { it.id == playlist.id }
            if (idx >= 0) current[idx] = playlist else current.add(playlist)
            prefs[LEGACY_LIBRARY_KEY] = encodeLegacyPlaylists(current)
        }
    }

    override suspend fun delete(id: String) {
        context.playlistDataStore.edit { prefs ->
            val current = decodeLegacyPlaylists(prefs[LEGACY_LIBRARY_KEY].orEmpty()).filterNot { it.id == id }
            prefs[LEGACY_LIBRARY_KEY] = encodeLegacyPlaylists(current)
        }
    }
}

/** 迁移用：读出旧版 DataStore 里的全部歌单（只读，不写）。 */
internal suspend fun readLegacyPlaylists(context: Context): List<Playlist> =
    context.playlistDataStore.data.first().let { prefs ->
        decodeLegacyPlaylists(prefs[LEGACY_LIBRARY_KEY].orEmpty())
    }

/** 旧格式：每行 `id \t URLEncode(name) \t trackId1,trackId2,...`。 */
private fun encodeLegacyPlaylists(playlists: List<Playlist>): String =
    playlists.joinToString("\n") { p ->
        listOf(p.id, URLEncoder.encode(p.name, "UTF-8"), p.trackIds.joinToString(","))
            .joinToString("\t")
    }

private fun decodeLegacyPlaylists(encoded: String): List<Playlist> =
    encoded.lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size != 3 || parts[0].isBlank()) return@mapNotNull null
        val name = runCatching { URLDecoder.decode(parts[1], "UTF-8") }.getOrDefault(parts[1])
        Playlist(
            id = parts[0],
            name = name,
            trackIds = parts[2].split(',').filter { it.isNotBlank() },
        )
    }.toList()
