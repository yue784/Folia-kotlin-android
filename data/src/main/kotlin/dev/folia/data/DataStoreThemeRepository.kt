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
import kotlinx.coroutines.flow.map

private val Context.themeDataStore: DataStore<Preferences> by preferencesDataStore("theme")

/**
 * 主题偏好存储：独立 DataStore，不与调音方案库混在一起。
 *
 * 同时持久化：明暗模式（默认跟随系统）、自定义双主题、最近一次 AI/封面生成双主题、
 * 当前生效的主题来源。主题内容按 JSON 字符串存（[DualThemeCodec]），读回时再清洗一遍，
 * 损坏的值回退 null 而不是让整页崩掉。
 */
class DataStoreThemeRepository(private val context: Context) : ThemeRepository {
    private object Keys {
        val MODE = stringPreferencesKey("theme_mode")
        val CUSTOM_THEME = stringPreferencesKey("custom_dual_theme")
        val AI_THEME = stringPreferencesKey("ai_dual_theme")
        val ACTIVE_SOURCE = stringPreferencesKey("active_theme_source")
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

    override val aiTheme: Flow<DualTheme?> = context.themeDataStore.data.map { prefs ->
        decode(prefs[Keys.AI_THEME])
    }

    override suspend fun setAiTheme(theme: DualTheme?) {
        context.themeDataStore.edit { prefs ->
            if (theme == null) prefs.remove(Keys.AI_THEME)
            else prefs[Keys.AI_THEME] = DualThemeCodec.encode(ThemeSanitizer.sanitizeDualTheme(theme))
        }
    }

    override val activeSource: Flow<ThemeSource> = context.themeDataStore.data.map { prefs ->
        when (prefs[Keys.ACTIVE_SOURCE]) {
            ThemeSource.AI.name -> ThemeSource.AI
            ThemeSource.CUSTOM.name -> ThemeSource.CUSTOM
            else -> ThemeSource.DEFAULT
        }
    }

    override suspend fun setActiveSource(source: ThemeSource) {
        context.themeDataStore.edit { it[Keys.ACTIVE_SOURCE] = source.name }
    }

    private fun decode(raw: String?): DualTheme? =
        raw?.let { runCatching { DualThemeCodec.decode(it) }.getOrNull() }
}
