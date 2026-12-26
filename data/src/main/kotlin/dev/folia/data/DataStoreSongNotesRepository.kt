package dev.folia.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.model.SongNoteComment
import dev.folia.domain.model.SongNoteEntry
import dev.folia.domain.model.SongNotes
import dev.folia.domain.model.Track
import dev.folia.domain.repository.SongNotesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.songNotesDataStore by preferencesDataStore(name = "folia_song_notes")

/**
 * 歌曲评论（时刻）的 DataStore 实现。JSON 结构（`notes_v1`）：
 * `{ version:1, notes:[{ track:{…}, updatedAt, comments:[{ id, text, atMs?, createdAt, editedAt? }] }] }`
 * 坏 JSON 一律按空处理，下一次写入覆盖。
 */
class DataStoreSongNotesRepository(private val context: Context) : SongNotesRepository {

    private object Keys {
        val NOTES = stringPreferencesKey("notes_v1")
    }

    override val entries: Flow<Map<String, SongNoteEntry>> = context.songNotesDataStore.data.map { prefs ->
        decode(prefs[Keys.NOTES])
    }

    override suspend fun ensureTrack(track: Track) {
        if (track.id.isBlank()) return
        context.songNotesDataStore.edit { prefs ->
            val all = decode(prefs[Keys.NOTES])
            val existing = all[track.id]
            val next = if (existing == null) {
                all + (track.id to SongNoteEntry(track = track))
            } else {
                if (existing.track == track) return@edit
                all + (track.id to existing.copy(track = track))
            }
            prefs[Keys.NOTES] = encode(next.values)
        }
    }

    override suspend fun writeComment(track: Track, text: String, atMs: Long?): String? {
        var written: String? = null
        context.songNotesDataStore.edit { prefs ->
            val all = decode(prefs[Keys.NOTES])
            val entry = all[track.id] ?: SongNoteEntry(track = track)
            val (next, comment) = SongNotes.addComment(entry, text, atMs)
            if (comment == null) return@edit
            written = comment.id
            prefs[Keys.NOTES] = encode((all + (track.id to next)).values)
        }
        return written
    }

    override suspend fun rewriteComment(trackId: String, commentId: String, text: String) {
        context.songNotesDataStore.edit { prefs ->
            val all = decode(prefs[Keys.NOTES])
            val entry = all[trackId] ?: return@edit
            val next = SongNotes.rewriteComment(entry, commentId, text)
            if (next == entry) return@edit
            prefs[Keys.NOTES] = encode((all + (trackId to next)).values)
        }
    }

    override suspend fun eraseComment(trackId: String, commentId: String) {
        context.songNotesDataStore.edit { prefs ->
            val all = decode(prefs[Keys.NOTES])
            val entry = all[trackId] ?: return@edit
            val next = SongNotes.eraseComment(entry, commentId)
            if (next == entry) return@edit
            if (next.comments.isEmpty()) {
                val remaining = all - trackId
                if (remaining.isEmpty()) prefs.remove(Keys.NOTES) else prefs[Keys.NOTES] = encode(remaining.values)
            } else {
                prefs[Keys.NOTES] = encode((all + (trackId to next)).values)
            }
        }
    }

    private fun decode(raw: String?): Map<String, SongNoteEntry> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val array = root.optJSONArray("notes") ?: JSONArray()
            val out = LinkedHashMap<String, SongNoteEntry>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val track = decodeTrack(item.optJSONObject("track") ?: continue) ?: continue
                val commentsArr = item.optJSONArray("comments") ?: JSONArray()
                val comments = ArrayList<SongNoteComment>()
                val seen = HashSet<String>()
                for (j in 0 until commentsArr.length()) {
                    val c = commentsArr.optJSONObject(j) ?: continue
                    val id = c.optString("id").takeIf { it.isNotBlank() } ?: continue
                    if (!seen.add(id)) continue
                    val at = if (c.has("atMs") && !c.isNull("atMs")) c.optLong("atMs") else null
                    comments += SongNoteComment(
                        id = id,
                        text = c.optString("text"),
                        atMs = at,
                        createdAt = c.optLong("createdAt", 0L),
                        editedAt = if (c.has("editedAt") && !c.isNull("editedAt")) c.optLong("editedAt") else null,
                    )
                }
                out[track.id] = SongNoteEntry(track = track, comments = comments, updatedAt = item.optLong("updatedAt", 0L))
            }
            out
        }.getOrElse { emptyMap() }
    }

    private fun encode(entries: Collection<SongNoteEntry>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            val track = entry.track
            val trackObj = JSONObject()
                .put("id", track.id)
                .put("uri", track.uri)
                .put("title", track.title)
                .put("artist", track.artist)
                .put("album", track.album)
                .put("durationMs", track.durationMs)
                .put("albumId", track.albumId)
                .put("coverUrl", track.coverUrl ?: "")
            val commentsArr = JSONArray()
            entry.comments.forEach { c ->
                val obj = JSONObject().put("id", c.id).put("text", c.text).put("createdAt", c.createdAt)
                if (c.atMs != null) obj.put("atMs", c.atMs) else obj.put("atMs", JSONObject.NULL)
                if (c.editedAt != null) obj.put("editedAt", c.editedAt)
                commentsArr.put(obj)
            }
            array.put(JSONObject().put("track", trackObj).put("updatedAt", entry.updatedAt).put("comments", commentsArr))
        }
        return JSONObject().put("version", 1).put("notes", array).toString()
    }

    private fun decodeTrack(obj: JSONObject): Track? {
        val id = obj.optString("id").trim()
        if (id.isEmpty()) return null
        return Track(
            id = id,
            uri = obj.optString("uri"),
            title = obj.optString("title"),
            artist = obj.optString("artist"),
            album = obj.optString("album"),
            durationMs = obj.optLong("durationMs", 0L),
            albumId = obj.optLong("albumId", -1L),
            coverUrl = obj.optString("coverUrl").takeIf { it.isNotBlank() },
        )
    }
}
