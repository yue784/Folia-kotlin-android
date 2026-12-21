package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.model.DualTheme
import dev.folia.domain.model.DualThemeCodec
import dev.folia.domain.model.ThemeMode
import dev.folia.domain.model.ThemeSanitizer
import dev.folia.domain.model.ThemeSource
import dev.folia.domain.repository.ThemeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.themeDataStore: DataStore<Preferences> by preferencesDataStore("theme")

/**
 * 主题偏好存储：独立 DataStore，不与调音方案库混在一起。
 *
 * 同时持久化：明暗模式（默认跟随系统）、自定义双主题、最近一次封面生成双主题、
 * 当前生效的主题来源。主题内容按 JSON 字符串存（[DualThemeCodec]），读回时再清洗一遍，
 * 损坏的值回退 null 而不是让整页崩掉。
 */
class DataStoreThemeRepository(private val context: Context) : ThemeRepository {
    private object Keys {
        val MODE = stringPreferencesKey("theme_mode")
        val CUSTOM_THEME = stringPreferencesKey("custom_dual_theme")
        val GENERATED_THEME = stringPreferencesKey("generated_dual_theme")
        /** 旧版本键：AI 服务移除后把已保存的生成主题迁移到新键。 */
        val LEGACY_AI_THEME = stringPreferencesKey("ai_dual_theme")
        val ACTIVE_SOURCE = stringPreferencesKey("active_theme_source")

        /** 按歌曲保存的双主题：JSON 对象，键是稳定歌曲 key，值是 DualThemeCodec 文本。 */
        val SONG_THEMES = stringPreferencesKey("song_dual_themes")
    }

    override val mode: Flow<ThemeMode> = context.themeDataStore.data.map { prefs ->
        ThemeMode.fromId(prefs[Keys.MODE] ?: ThemeMode.SYSTEM.name)
    }

    override suspend fun setMode(mode: ThemeMode) {
        context.themeDataStore.edit { it[Keys.MODE] = mode.name }
    }

    override val customTheme: Flow<DualTheme?> = context.themeDataStore.data.map { prefs ->
        decode(prefs[Keys.CUSTOM_THEME])
    }

    override suspend fun setCustomTheme(theme: DualTheme?) {
        context.themeDataStore.edit { prefs ->
            if (theme == null) prefs.remove(Keys.CUSTOM_THEME)
            else prefs[Keys.CUSTOM_THEME] = DualThemeCodec.encode(ThemeSanitizer.sanitizeDualTheme(theme))
        }
    }

    override val generatedTheme: Flow<DualTheme?> = context.themeDataStore.data.map { prefs ->
        decode(prefs[Keys.GENERATED_THEME] ?: prefs[Keys.LEGACY_AI_THEME])
    }

    override suspend fun setGeneratedTheme(theme: DualTheme?) {
        context.themeDataStore.edit { prefs ->
            prefs.remove(Keys.LEGACY_AI_THEME)
            if (theme == null) prefs.remove(Keys.GENERATED_THEME)
            else prefs[Keys.GENERATED_THEME] = DualThemeCodec.encode(ThemeSanitizer.sanitizeDualTheme(theme))
        }
    }

    override val activeSource: Flow<ThemeSource> = context.themeDataStore.data.map { prefs ->
        when (prefs[Keys.ACTIVE_SOURCE]) {
            ThemeSource.SONG.name, "AI" -> ThemeSource.SONG
            ThemeSource.CUSTOM.name -> ThemeSource.CUSTOM
            else -> ThemeSource.DEFAULT
        }
    }

    override suspend fun setActiveSource(source: ThemeSource) {
        context.themeDataStore.edit { it[Keys.ACTIVE_SOURCE] = source.name }
    }

    override suspend fun songTheme(songKey: String): DualTheme? {
        if (songKey.isBlank()) return null
        val raw = context.themeDataStore.data.first()[Keys.SONG_THEMES] ?: return null
        return decodeSongThemes(raw)[songKey]
    }

    override suspend fun setSongTheme(songKey: String, theme: DualTheme?) {
        if (songKey.isBlank()) return
        context.themeDataStore.edit { prefs ->
            val map = LinkedHashMap(decodeSongThemes(prefs[Keys.SONG_THEMES]))
            // 重新插入：最近写入的排在最后，超出上限时从最久未用的开始丢。
            map.remove(songKey)
            if (theme != null) {
                map[songKey] = ThemeSanitizer.sanitizeDualTheme(theme)
            }
            while (map.size > MAX_SONG_THEMES) {
                map.remove(map.keys.first())
            }
            if (map.isEmpty()) {
                prefs.remove(Keys.SONG_THEMES)
            } else {
                prefs[Keys.SONG_THEMES] = encodeSongThemes(map)
            }
        }
    }

    /** 坏掉的单条跳过，不影响其余歌曲的主题。 */
    private fun decodeSongThemes(raw: String?): LinkedHashMap<String, DualTheme> {
        val out = LinkedHashMap<String, DualTheme>()
        if (raw.isNullOrBlank()) return out
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return out
        obj.keys().forEach { key ->
            val encoded = obj.optString(key, "")
            val theme = runCatching { DualThemeCodec.decode(encoded) }.getOrNull()
            if (theme != null) out[key] = theme
        }
        return out
    }

    private fun encodeSongThemes(map: Map<String, DualTheme>): String {
        val obj = JSONObject()
        map.forEach { (key, theme) -> obj.put(key, DualThemeCodec.encode(theme)) }
        return obj.toString()
    }

    private fun decode(raw: String?): DualTheme? =
        raw?.let { runCatching { DualThemeCodec.decode(it) }.getOrNull() }

    private companion object {
        /** 每首歌一条，给得足够多；超出按 LRU 丢弃最旧，避免 DataStore 无限膨胀。 */
        const val MAX_SONG_THEMES = 200
    }
}
