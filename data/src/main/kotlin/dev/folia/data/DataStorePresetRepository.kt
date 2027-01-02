package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.model.SchemeLibrary
import dev.folia.domain.repository.PresetRepository
import dev.folia.domain.tone.ToneLibraryCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.presetDataStore: DataStore<Preferences> by preferencesDataStore("prescription")

/**
 * 调音方案库的本机存储。
 *
 * 新格式只有一个 key（版本化 JSON，见 [ToneLibraryCodec]）：
 *  - **整库写入**：方案数量少、改动低频，一次写完整库不会留下半状态；
 *  - **不保留旧数据**：旧版单配方 key 与旧紧凑字符串方案库不再读取，写入新格式时一并清掉，
 *    升级后回到默认方案。
 */
class DataStorePresetRepository(private val context: Context) : PresetRepository {

    override val schemes: Flow<SchemeLibrary> = context.presetDataStore.data.map { preferences ->
        preferences[Keys.library]
            ?.let { encoded -> ToneLibraryCodec.decode(encoded) }
            ?.normalized()
            ?: SchemeLibrary()
    }

    override suspend fun saveSchemes(library: SchemeLibrary) {
        val normalized = library.normalized()
        val encoded = ToneLibraryCodec.encode(normalized)
        context.presetDataStore.edit { preferences ->
            preferences.clear()
            preferences[Keys.library] = encoded
        }
    }

    private object Keys {
        val library = stringPreferencesKey("tone_library_v3")
    }
}
