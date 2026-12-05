package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.model.HudProjection
import dev.folia.domain.repository.HudProjectionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.hudProjectionDataStore: DataStore<Preferences> by preferencesDataStore("hud_projection")

/**
 * HUD 投影开关存储。键名沿用 sonnet 的 `folia_hdr_projection`，
 * 这样同一台设备上从 sonnet 迁移过来时开关状态不会丢。
 */
class DataStoreHudProjectionRepository(private val context: Context) : HudProjectionRepository {

    private object Keys {
        val ENABLED = booleanPreferencesKey(HudProjection.STORAGE_KEY)
    }

    override val enabled: Flow<Boolean> = context.hudProjectionDataStore.data.map { prefs ->
        prefs[Keys.ENABLED] ?: false
    }

    override suspend fun setEnabled(enabled: Boolean) {
        context.hudProjectionDataStore.edit { prefs -> prefs[Keys.ENABLED] = enabled }
    }
}
