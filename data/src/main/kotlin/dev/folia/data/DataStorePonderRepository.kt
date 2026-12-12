package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.domain.ponder.PonderSeenCodec
import dev.folia.domain.repository.PonderRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ponderDataStore: DataStore<Preferences> by preferencesDataStore("ponder")

/**
 * 思索的「已看过」记录。
 *
 * 独立的 DataStore 文件而不是塞进通用设置：它是一组会随教程增删的 id，不是用户拨的开关；
 * 混进设置表会让「导出设置」多出一串内部 id，也会让设置搜索命中一些看不懂的条目。
 */
class DataStorePonderRepository(private val context: Context) : PonderRepository {

    private object Keys {
        val SEEN = stringPreferencesKey("seen_targets")
    }

    override val seen: Flow<Set<String>> = context.ponderDataStore.data.map { prefs ->
        PonderSeenCodec.parse(prefs[Keys.SEEN])
    }

    override suspend fun markSeen(targetId: String) {
        context.ponderDataStore.edit { prefs ->
            val current = PonderSeenCodec.parse(prefs[Keys.SEEN])
            val next = PonderSeenCodec.plus(current, targetId) ?: return@edit
            prefs[Keys.SEEN] = PonderSeenCodec.serialize(next)
        }
    }

    override suspend fun reset() {
        context.ponderDataStore.edit { prefs -> prefs.remove(Keys.SEEN) }
    }
}
