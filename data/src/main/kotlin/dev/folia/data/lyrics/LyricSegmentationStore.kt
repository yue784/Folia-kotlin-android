package dev.folia.data.lyrics

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.lyrics.segmentation.LyricSegmentationRecord
import dev.folia.domain.lyrics.segmentation.LyricSegmentationSource
import dev.folia.domain.repository.LyricSegmentationRepository
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.lyricSegmentationDataStore: DataStore<Preferences> by preferencesDataStore("lyric_segmentation")

/**
 * 每首歌保存的分词记录（对应上游 `services/lyricSegmentation.ts`）。
 *
 * 独立的 DataStore 文件而不是塞进通用设置：记录是按歌曲累积的大块数据（一份记录几十行边界），
 * 不是用户拨的开关；混进设置表会把它拖进「导出设置」，也会让设置搜索命中读不懂的条目。
 *
 * 键沿用上游的 `lyricSeg_` 前缀。上游刻意不让它叫 `lyric_`（清歌词缓存时会被一并清掉），
 * 这里同样与歌词缓存分开存放：只有删掉这首歌的分词记录才会消失。
 */
class LyricSegmentationStore(private val context: Context) : LyricSegmentationRepository {

    override suspend fun load(songKey: String): LyricSegmentationRecord? {
        val prefs = context.lyricSegmentationDataStore.data.first()
        val raw = prefs[stringPreferencesKey(KEY_PREFIX + songKey)] ?: return null
        return decode(raw)?.takeIf { it.songKey == songKey }
    }

    override suspend fun save(record: LyricSegmentationRecord) {
        context.lyricSegmentationDataStore.edit { prefs ->
            prefs[stringPreferencesKey(KEY_PREFIX + record.songKey)] = encode(record)
        }
    }

    override suspend fun delete(songKey: String) {
        context.lyricSegmentationDataStore.edit { prefs ->
            prefs.remove(stringPreferencesKey(KEY_PREFIX + songKey))
        }
    }

    private fun encode(record: LyricSegmentationRecord): String = JSONObject().apply {
        put("version", record.version)
        put("songKey", record.songKey)
        put("updatedAt", record.updatedAt)
        put("source", record.source.wire)
        put("lines", JSONObject().apply {
            record.lines.forEach { (key, boundaries) ->
                put(key, JSONArray(boundaries))
            }
        })
    }.toString()

    /** 结构不对（版本不同、缺字段、来源不认识）一律当作没有记录，不拿半截数据去贴歌词。 */
    private fun decode(raw: String): LyricSegmentationRecord? {
        val json = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return null
        }
        if (json.optInt("version", 0) != LyricSegmentationRecord.RECORD_VERSION) return null
        val songKey = json.optString("songKey", "")
        if (songKey.isEmpty()) return null
        val source = LyricSegmentationSource.fromWire(json.optString("source", "")) ?: return null
        val linesJson = json.optJSONObject("lines") ?: return null
        val lines = LinkedHashMap<String, List<String>>()
        val keys = linesJson.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val array = linesJson.optJSONArray(key) ?: continue
            val boundaries = ArrayList<String>(array.length())
            for (index in 0 until array.length()) {
                val value = array.opt(index)
                if (value == null || value == JSONObject.NULL) continue
                boundaries += value.toString()
            }
            if (boundaries.isNotEmpty()) lines[key] = boundaries
        }
        return LyricSegmentationRecord(
            songKey = songKey,
            updatedAt = json.optLong("updatedAt", 0L),
            source = source,
            lines = lines,
            version = LyricSegmentationRecord.RECORD_VERSION,
        )
    }

    private companion object {
        const val KEY_PREFIX = "lyricSeg_"
    }
}
