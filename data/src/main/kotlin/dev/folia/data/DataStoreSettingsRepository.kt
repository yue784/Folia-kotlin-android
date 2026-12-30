package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.settings.MotionSettingsKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore("settings")

/**
 * 通用设置存储（契约 19/23 号）。独立 DataStore 文件 `settings`，
 * 每个设置项一个字符串键，键名直接沿用 sonnet 的存储键。
 *
 * 不用集中式 schema：新增选项只在上层声明 id 与默认值，存储层无需改动。
 */
class DataStoreSettingsRepository(private val context: Context) : SettingsRepository {

    override val values: Flow<Map<String, String>> = context.settingsDataStore.data.map { prefs ->
        val raw = prefs.asMap().entries
            .mapNotNull { (key, value) -> (value as? String)?.let { key.name to it } }
            .toMap()
        // 上游 folia-major 的 camelCase 键与单键帧率写法可能经配置码/备份直接落盘，
        // 读的时候统一规范化为本端键，避免设置静默失效。
        MotionSettingsKeys.normalize(raw)
    }

    override suspend fun set(key: String, value: String?) {
        val entries: Map<String, String?> = if (value == null) {
            mapOf(MotionSettingsKeys.normalizeKey(key) to null)
        } else {
            MotionSettingsKeys.normalize(mapOf(key to value))
        }
        context.settingsDataStore.edit { prefs ->
            entries.forEach { (k, v) ->
                val prefKey = stringPreferencesKey(k)
                if (v == null) prefs.remove(prefKey) else prefs[prefKey] = v
            }
        }
    }

    override suspend fun setAll(entries: Map<String, String>) {
        val normalized = MotionSettingsKeys.normalize(entries)
        context.settingsDataStore.edit { prefs ->
            normalized.forEach { (k, v) -> prefs[stringPreferencesKey(k)] = v }
        }
    }
}
