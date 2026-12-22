package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.model.ScratchpadTag
import dev.folia.domain.model.ScratchpadTagState
import dev.folia.domain.model.ScratchpadTags
import dev.folia.domain.model.ScratchpadText
import dev.folia.domain.repository.ScratchpadRepository
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.scratchpadDataStore: DataStore<Preferences> by preferencesDataStore("scratchpad")

/**
 * 便签存储：DataStore preferences，一键一条（`note_<trackId>`）。
 *
 * 为什么不用 JSON 文件：便签是「高频小改、单条独立」，一条一键可以在保存一首时不重写其他首；
 * 也天然按曲目 id 定位，不需要索引。
 */
class DataStoreScratchpadRepository(private val context: Context) : ScratchpadRepository {

    private object Keys {
        const val PREFIX = "note_"
        const val TAGS = "tag_state_v1"
        fun of(trackId: String) = stringPreferencesKey(PREFIX + trackId)
        val tags = stringPreferencesKey(TAGS)
    }

    override val notes: Flow<Map<String, String>> = context.scratchpadDataStore.data.map { prefs ->
        prefs.asMap().entries
            .filter { (key, _) -> key.name.startsWith(Keys.PREFIX) }
            .mapNotNull { (key, value) -> (value as? String)?.let { key.name.removePrefix(Keys.PREFIX) to it } }
            .filter { (_, text) -> text.isNotEmpty() }
            .toMap()
    }

    override fun note(trackId: String): Flow<String> = context.scratchpadDataStore.data.map { prefs ->
        prefs[Keys.of(trackId)] ?: ""
    }

    override suspend fun save(trackId: String, text: String) {
        val normalized = ScratchpadText.normalize(text)
        context.scratchpadDataStore.edit { prefs ->
            if (normalized.isEmpty()) {
                prefs.remove(Keys.of(trackId))
            } else {
                prefs[Keys.of(trackId)] = normalized
            }
        }
    }

    // ---- 标签（song notes 的标签能力）：与便签正文分开存，旧 note_<trackId> 原样保留 ----

    override val tags: Flow<ScratchpadTagState> = context.scratchpadDataStore.data.map { prefs ->
        decodeTags(prefs[Keys.tags])
    }

    override fun tagsOf(trackId: String): Flow<List<ScratchpadTag>> = tags.map { state -> state.tagsOf(trackId) }

    override suspend fun addTag(trackId: String, tag: String) {
        context.scratchpadDataStore.edit { prefs ->
            val next = ScratchpadTags.addTag(decodeTags(prefs[Keys.tags]), trackId, tag)
            val encoded = encodeTags(next)
            if (encoded == null) prefs.remove(Keys.tags) else prefs[Keys.tags] = encoded
        }
    }

    override suspend fun removeTag(trackId: String, tag: String) {
        context.scratchpadDataStore.edit { prefs ->
            val next = ScratchpadTags.removeTag(decodeTags(prefs[Keys.tags]), trackId, tag)
            val encoded = encodeTags(next)
            if (encoded == null) prefs.remove(Keys.tags) else prefs[Keys.tags] = encoded
        }
    }

    /** 读失败（坏 JSON / 旧版本）按没有标签处理，不让整页崩掉；下一次写入会覆盖成合法结构。 */
    private fun decodeTags(raw: String?): ScratchpadTagState {
        if (raw.isNullOrBlank()) return ScratchpadTagState()
        return runCatching {
            val root = JSONObject(raw)
            val orderArray = root.optJSONArray("order") ?: JSONArray()
            val tracksObject = root.optJSONObject("tracks") ?: JSONObject()
            val order = ArrayList<ScratchpadTag>()
            val tracks = LinkedHashMap<String, List<String>>()
            for (i in 0 until orderArray.length()) {
                val item = orderArray.optJSONObject(i) ?: continue
                val key = item.optString("key").trim()
                val name = item.optString("name").trim()
                if (key.isEmpty() || name.isEmpty()) continue
                if (order.any { it.key == key }) continue
                order += ScratchpadTag(key, name)
                val ids = tracksObject.optJSONArray(key) ?: JSONArray()
                val list = ArrayList<String>()
                for (j in 0 until ids.length()) {
                    val id = ids.optString(j)
                    if (id.isNotBlank() && id !in list) list += id
                }
                if (list.isNotEmpty()) tracks[key] = list
            }
            // 只保留仍有曲目的标签，且曲目表只认识全局表里的 key。
            val kept = order.filter { !tracks[it.key].isNullOrEmpty() }
            ScratchpadTagState(order = kept, tracksByTag = kept.associate { it.key to tracks.getValue(it.key) })
        }.getOrElse { ScratchpadTagState() }
    }

    private fun encodeTags(state: ScratchpadTagState): String? {
        if (state.order.isEmpty()) return null
        val root = JSONObject()
        val orderArray = JSONArray()
        val tracksObject = JSONObject()
        state.order.forEach { tag ->
            val ids = state.tracksByTag[tag.key].orEmpty()
            if (ids.isEmpty()) return@forEach
            orderArray.put(JSONObject().put("key", tag.key).put("name", tag.name))
            tracksObject.put(tag.key, JSONArray(ids))
        }
        if (orderArray.length() == 0) return null
        root.put("order", orderArray)
        root.put("tracks", tracksObject)
        return root.toString()
    }
}
