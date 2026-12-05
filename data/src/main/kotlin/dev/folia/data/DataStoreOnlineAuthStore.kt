package dev.folia.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.folia.data.online.OnlineAuthStore
import dev.folia.domain.model.OnlineAuthSession
import dev.folia.domain.model.OnlineAuthUser
import kotlinx.coroutines.flow.first
import org.json.JSONObject

private val Context.onlineAuthDataStore: DataStore<Preferences> by preferencesDataStore("online_auth")

/**
 * 在线平台的登录会话（DataStore）。
 *
 * 存成一个 JSON 字符串而不是拆成多个 key：会话是「一次成立、一起失效」的整体，
 * 拆开后可能出现「有昵称没 token」的半条记录，界面就会画出一个不能用的账号。
 */
class DataStoreOnlineAuthStore(private val context: Context) : OnlineAuthStore {

    private companion object {
        /** 每个平台一个 key，值为会话 JSON。 */
        fun keyOf(providerId: String) = stringPreferencesKey("session_$providerId")
    }

    override suspend fun read(providerId: String): OnlineAuthSession? {
        val text = context.onlineAuthDataStore.data.first()[keyOf(providerId)] ?: return null
        return runCatching {
            val json = JSONObject(text)
            val user = json.getJSONObject("user")
            OnlineAuthSession(
                user = OnlineAuthUser(
                    id = user.getString("id"),
                    nickname = user.optString("nickname", ""),
                    avatarUrl = user.optString("avatarUrl", "").takeIf(String::isNotBlank),
                    vip = user.optBoolean("vip", false),
                ),
                token = json.getString("token"),
                appToken = json.optString("appToken", "").takeIf(String::isNotBlank),
                webT1 = json.optString("webT1", "").takeIf(String::isNotBlank),
                vipToken = json.optString("vipToken", "").takeIf(String::isNotBlank),
                vipType = json.optInt("vipType", 0),
            )
        }.getOrNull()
    }

    override suspend fun write(providerId: String, session: OnlineAuthSession?) {
        context.onlineAuthDataStore.edit { prefs ->
            if (session == null) {
                prefs.remove(keyOf(providerId))
                return@edit
            }
            val json = JSONObject().apply {
                put(
                    "user",
                    JSONObject().apply {
                        put("id", session.user.id)
                        put("nickname", session.user.nickname)
                        put("avatarUrl", session.user.avatarUrl ?: "")
                        put("vip", session.user.vip)
                    },
                )
                put("token", session.token)
                put("appToken", session.appToken ?: "")
                put("webT1", session.webT1 ?: "")
                put("vipToken", session.vipToken ?: "")
                put("vipType", session.vipType)
            }
            prefs[keyOf(providerId)] = json.toString()
        }
    }
}
