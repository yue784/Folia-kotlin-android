package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.model.DayCount
import dev.folia.domain.model.PlayRecord
import dev.folia.domain.model.RecentPlays
import dev.folia.domain.model.Track
import dev.folia.domain.repository.ListeningHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

private val Context.listeningHistoryDataStore: DataStore<Preferences> by preferencesDataStore("listening_history")

/**
 * 听歌档案存储（对应 major `recentPlays.ts` 的 localStorage `folia_recent_plays`）。
 *
 * 一份 JSON：作用域 key → 播放记录列表。写入前按 30 天保留期与每作用域 300 首上限裁剪；
 * 坏数据回退为空，不影响播放。
 */
class DataStoreListeningHistoryRepository(private val context: Context) : ListeningHistoryRepository {

    private object Keys {
        val plays = stringPreferencesKey("plays_v1")
    }

    override val plays: Flow<Map<String, List<PlayRecord>>> = context.listeningHistoryDataStore.data.map { prefs ->
        decode(prefs[Keys.plays], System.currentTimeMillis())
    }

    override suspend fun notePlayed(track: Track, now: Long) {
        update(now) { map ->
            RecentPlays.notePlayed(map, track, now, offsetOf(now)).first
        }
    }

    override suspend fun noteListened(track: Track, lengthMs: Long, wentStraightOn: Boolean, now: Long) {
        update(now) { map ->
            RecentPlays.noteListened(map, track, lengthMs, wentStraightOn, now, offsetOf(now)).first
        }
    }

    override suspend fun forget(songIds: Set<String>) {
        if (songIds.isEmpty()) return
        context.listeningHistoryDataStore.edit { prefs ->
            val current = decode(prefs[Keys.plays], System.currentTimeMillis())
            val next = RecentPlays.forget(current, songIds)
            if (next == current) return@edit
            if (next.isEmpty()) prefs.remove(Keys.plays) else prefs[Keys.plays] = encode(next)
        }
    }

    override suspend fun clear() {
        context.listeningHistoryDataStore.edit { prefs -> prefs.remove(Keys.plays) }
    }

    private suspend fun update(now: Long, transform: (Map<String, List<PlayRecord>>) -> Map<String, List<PlayRecord>>) {
        context.listeningHistoryDataStore.edit { prefs ->
            val current = decode(prefs[Keys.plays], now)
            val next = transform(current)
            prefs[Keys.plays] = encode(next)
        }
    }

    private fun offsetOf(at: Long): Long = TimeZone.getDefault().getOffset(at).toLong()

    private fun decode(raw: String?, now: Long): Map<String, List<PlayRecord>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val out = LinkedHashMap<String, List<PlayRecord>>()
            for (scope in root.keys()) {
                val array = root.optJSONArray(scope) ?: continue
                val list = ArrayList<PlayRecord>()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val song = decodeTrack(item.optJSONObject("song") ?: continue) ?: continue
                    val at = item.optLong("at", 0L)
                    if (at <= 0L) continue
                    val daysArray = item.optJSONArray("days") ?: JSONArray()
                    val days = ArrayList<DayCount>()
                    for (j in 0 until daysArray.length()) {
                        val pair = daysArray.optJSONArray(j) ?: continue
                        if (pair.length() < 2) continue
                        val day = pair.optLong(0)
                        val count = pair.optInt(1)
                        if (count > 0) days += DayCount(day, count)
                    }
                    val record = RecentPlays.keptAs(
                        PlayRecord(
                            song = song,
                            at = at,
                            heardAt = item.optLong("heardAt", 0L),
                            days = days,
                            checked = item.optBoolean("checked", false),
                        ),
                        now,
                    )
                    if (RecentPlays.isKept(record, now)) list += record
                }
                if (list.isNotEmpty()) {
                    out[scope] = list.sortedByDescending { it.at }.take(RecentPlays.MAX_RECENT_PLAYS)
                }
            }
            out
        }.getOrElse { emptyMap() }
    }

    private fun encode(plays: Map<String, List<PlayRecord>>): String {
        val root = JSONObject()
        for ((scope, list) in plays) {
            val array = JSONArray()
            list.forEach { record ->
                val track = record.song
                val song = JSONObject()
                    .put("id", track.id)
                    .put("uri", track.uri)
                    .put("title", track.title)
                    .put("artist", track.artist)
                    .put("album", track.album)
                    .put("durationMs", track.durationMs)
                    .put("albumId", track.albumId)
                    .put("coverUrl", track.coverUrl ?: "")
                val days = JSONArray()
                record.days.forEach { day -> days.put(JSONArray().put(day.day).put(day.count)) }
                array.put(
                    JSONObject()
                        .put("song", song)
                        .put("at", record.at)
                        .put("heardAt", record.heardAt)
                        .put("days", days)
                        .put("checked", record.checked),
                )
            }
            root.put(scope, array)
        }
        return root.toString()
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
