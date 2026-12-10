package dev.folia.data.online.lx

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.lxSourceDataStore by preferencesDataStore("lx_sources")

/**
 * 导入过的音源落盘。
 *
 * 存成一个 JSON 字符串而不是「一份脚本一个 key」：音源是**有序**的（取地址按列表顺序
 * 逐个试），而 Preferences 的键没有顺序；拆开放还会让「删一个」变成读-改-写三处。
 * 体积也不是问题：一份脚本几十 KB，十份也就几百 KB，写一次是毫秒级。
 */
class LxSourceStore(private val context: Context) {

    private val key = stringPreferencesKey("sources")

    val sources: Flow<List<LxSource>> = context.lxSourceDataStore.data.map { prefs ->
        LxSourceParser.decode(prefs[key])
    }

    suspend fun all(): List<LxSource> = sources.first()

    suspend fun add(source: LxSource) {
        update { current -> current.filterNot { it.id == source.id } + source }
    }

    suspend fun remove(id: String) {
        update { current -> current.filterNot { it.id == id } }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        update { current -> current.map { if (it.id == id) it.copy(enabled = enabled) else it } }
    }

    /** 记录一次加载结果：平台列表用于「这个音源能做什么」，错误用于设置页那一行红字。 */
    suspend fun markLoaded(id: String, platforms: List<String>, error: String?) {
        update { current ->
            current.map {
                if (it.id == id) it.copy(platforms = platforms, lastError = error) else it
            }
        }
    }

    private suspend fun update(transform: (List<LxSource>) -> List<LxSource>) {
        context.lxSourceDataStore.edit { prefs ->
            val current = LxSourceParser.decode(prefs[key])
            prefs[key] = LxSourceParser.encode(transform(current))
        }
    }
}
