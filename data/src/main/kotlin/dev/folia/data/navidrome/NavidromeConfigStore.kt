package dev.folia.data.navidrome

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private val Context.navidromeDataStore: DataStore<Preferences> by preferencesDataStore("navidrome")

private val KEY_URL = stringPreferencesKey("server_url")
private val KEY_USERNAME = stringPreferencesKey("username")
private val KEY_PASSWORD = stringPreferencesKey("password")
private val KEY_ENABLED = booleanPreferencesKey("enabled")

/** 上次搜索时服务器回了"要重新登录"：账户行据此显示「登录已过期」，不是「未登录」。 */
private val KEY_AUTH_EXPIRED = booleanPreferencesKey("auth_expired")

/** 设置页与账户列表要的一份快照。[enabled] 是那个开关，[config] 是填过的服务器。 */
data class NavidromeState(
    val enabled: Boolean = false,
    val config: NavidromeConfig? = null,
    /** 服务器已经把登录判过期（搜索回了 401 / Subsonic 40）。 */
    val authExpired: Boolean = false,
) {
    /** 真正能搜：开关开着，且服务器地址与账号都填了。 */
    val usable: Boolean get() = enabled && config?.isComplete == true

    /** 有人登录着：配置完整、没被判过期、密码还在。 */
    val signedIn: Boolean get() = usable && !authExpired && !config?.password.isNullOrBlank()
}

private fun Preferences.toNavidromeState(): NavidromeState {
    val url = this[KEY_URL].orEmpty()
    val user = this[KEY_USERNAME].orEmpty()
    val password = this[KEY_PASSWORD].orEmpty()
    return NavidromeState(
        enabled = this[KEY_ENABLED] ?: false,
        config = if (url.isBlank() && user.isBlank()) null else NavidromeConfig(url, user, password),
        authExpired = this[KEY_AUTH_EXPIRED] ?: false,
    )
}

/**
 * Navidrome 服务器配置的落盘。
 *
 * 与 sonnet 设置页 navidrome 视图字段一致：开关、地址、用户名、密码。
 * 密码按 Subsonic 协议要求存明文（见 [NavidromeConfig] 的说明），只在本机。
 *
 * 同时提供**同步可读的当前值**（[state]）：搜索来源的过滤发生在 `isReadyForUse`
 * 这种非挂起的属性里，不能每次去等一次磁盘读。构造时读一次（文件很小），
 * 之后由收集协程保持最新。
 */
class NavidromeConfigStore(
    context: Context,
    scope: CoroutineScope,
) {

    private val data = context.navidromeDataStore

    private val _state = MutableStateFlow(
        // 文件损坏/首次读失败时退回"未配置"，不要让启动路径因为一个设置文件崩掉。
        try {
            runBlocking { data.data.first().toNavidromeState() }
        } catch (_: Exception) {
            NavidromeState()
        },
    )
    val state: StateFlow<NavidromeState> = _state.asStateFlow()

    init {
        scope.launch {
            data.data.collect { _state.value = it.toNavidromeState() }
        }
    }

    /** 保存一份配置（测试连接成功后调用）。 */
    suspend fun save(config: NavidromeConfig, enabled: Boolean = true) {
        data.edit { prefs ->
            prefs[KEY_URL] = config.baseUrl
            prefs[KEY_USERNAME] = config.username
            prefs[KEY_PASSWORD] = config.password
            prefs[KEY_ENABLED] = enabled
            prefs[KEY_AUTH_EXPIRED] = false
        }
    }

    suspend fun setEnabled(enabled: Boolean) {
        data.edit { prefs -> prefs[KEY_ENABLED] = enabled }
    }

    suspend fun clear() {
        data.edit { prefs ->
            prefs.remove(KEY_URL)
            prefs.remove(KEY_USERNAME)
            prefs.remove(KEY_PASSWORD)
            prefs[KEY_ENABLED] = false
            prefs[KEY_AUTH_EXPIRED] = false
        }
    }

    /**
     * 登出：清密码、关开关，**保留地址与用户名**。
     *
     * sonnet 的登出不清地址（重登时少填一项），这里照做。清掉地址会让用户每次重新登录都要
     * 从浏览器里再复制一遍服务器地址。
     */
    suspend fun signOut() {
        data.edit { prefs ->
            prefs.remove(KEY_PASSWORD)
            prefs[KEY_ENABLED] = false
            prefs[KEY_AUTH_EXPIRED] = false
        }
    }

    /** 服务器判了登录过期（搜索 401），或者重新登录成功（清掉）。 */
    suspend fun markAuthExpired(expired: Boolean) {
        data.edit { prefs -> prefs[KEY_AUTH_EXPIRED] = expired }
    }
}
