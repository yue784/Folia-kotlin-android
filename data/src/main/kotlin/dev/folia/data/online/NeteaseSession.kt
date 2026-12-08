package dev.folia.data.online

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 网易云账号资料：昵称、头像、会员。 */
data class NeteaseProfile(
    /** 网易云账号 id：歌单接口（`/weapi/user/playlist`）用它，不从 Cookie 里猜。 */
    val userId: String? = null,
    val nickname: String? = null,
    val avatarUrl: String? = null,
    /** `profile.vipType`：0 不是会员 / 10 音乐包 / 11 黑胶VIP；null = 这次没读到，别覆盖旧值。 */
    val vipType: Int? = null,
) {
    /** 界面上的那枚小标签；接口给的码不在已知范围里就只画标签不写档位。 */
    val vipLabel: String?
        get() {
            val type = vipType ?: return null
            return when (type) {
                11 -> "黑胶VIP"
                10 -> "音乐包"
                0 -> null
                else -> "VIP"
            }
        }
}

/** 一份网易云登录态：Cookie 用于请求，昵称 / 会员只用于界面展示。 */
data class NeteaseSession(
    val cookie: String,
    /** 账号 id，歌单墙要用；null = 这个版本还没读到过。 */
    val userId: String? = null,
    val nickname: String = "网易云音乐",
    val avatarUrl: String? = null,
    val vipType: Int = 0,
    val vipLabel: String? = null,
    /** 上次问资料的时刻，用来决定启动时要不要再问一次。 */
    val profileCheckedAt: Long = 0L,
)

/**
 * 网易云登录态落盘。
 *
 * 与酷狗设备身份同一个做法：用 SharedPreferences 而不是 DataStore——这里只有一两条短字符串，
 * 且需要在启动时**同步**读到（`buildRows` 同步决定平台行是已登录还是未登录）。
 * 暴露 [session] 这个 StateFlow，登录成功后平台行会自己刷新，不用页面手动轮询。
 */
class NeteaseSessionStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _session = MutableStateFlow(load())
    val session: StateFlow<NeteaseSession?> = _session.asStateFlow()

    fun save(cookie: String, profile: NeteaseProfile? = null) {
        val previous = _session.value?.takeIf { it.cookie == cookie }
        val session = NeteaseSession(
            cookie = cookie,
            userId = profile?.userId ?: previous?.userId,
            nickname = profile?.nickname?.takeIf { it.isNotBlank() }
                ?: previous?.nickname
                ?: DEFAULT_NICKNAME,
            avatarUrl = profile?.avatarUrl ?: previous?.avatarUrl,
            vipType = profile?.vipType ?: previous?.vipType ?: 0,
            vipLabel = profile?.vipLabel ?: previous?.vipLabel,
            profileCheckedAt = if (profile != null) {
                System.currentTimeMillis()
            } else {
                previous?.profileCheckedAt ?: 0L
            },
        )
        persist(session)
        _session.value = session
    }

    /** 只更新资料（昵称 / 会员），Cookie 不动——用于启动时或手动刷新。 */
    fun saveProfile(profile: NeteaseProfile) {
        val current = _session.value ?: return
        save(current.cookie, profile)
    }

    fun clear() {
        prefs.edit()
            .remove(KEY_COOKIE)
            .remove(KEY_USER_ID)
            .remove(KEY_NICKNAME)
            .remove(KEY_AVATAR)
            .remove(KEY_VIP_TYPE)
            .remove(KEY_VIP_LABEL)
            .remove(KEY_PROFILE_CHECKED_AT)
            .apply()
        _session.value = null
    }

    fun current(): NeteaseSession? = _session.value

    private fun persist(session: NeteaseSession) {
        prefs.edit()
            .putString(KEY_COOKIE, session.cookie)
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_NICKNAME, session.nickname)
            .putString(KEY_AVATAR, session.avatarUrl)
            .putInt(KEY_VIP_TYPE, session.vipType)
            .putString(KEY_VIP_LABEL, session.vipLabel)
            .putLong(KEY_PROFILE_CHECKED_AT, session.profileCheckedAt)
            .apply()
    }

    private fun load(): NeteaseSession? {
        val cookie = prefs.getString(KEY_COOKIE, null)
        if (cookie.isNullOrBlank()) return null
        return NeteaseSession(
            cookie = cookie,
            userId = prefs.getString(KEY_USER_ID, null),
            nickname = prefs.getString(KEY_NICKNAME, null) ?: DEFAULT_NICKNAME,
            avatarUrl = prefs.getString(KEY_AVATAR, null),
            vipType = prefs.getInt(KEY_VIP_TYPE, 0),
            vipLabel = prefs.getString(KEY_VIP_LABEL, null),
            profileCheckedAt = prefs.getLong(KEY_PROFILE_CHECKED_AT, 0L),
        )
    }

    private companion object {
        const val PREFS = "netease_session"
        const val KEY_COOKIE = "cookie"
        const val KEY_USER_ID = "user_id"
        const val KEY_NICKNAME = "nickname"
        const val KEY_AVATAR = "avatar"
        const val KEY_VIP_TYPE = "vip_type"
        const val KEY_VIP_LABEL = "vip_label"
        const val KEY_PROFILE_CHECKED_AT = "profile_checked_at"
        const val DEFAULT_NICKNAME = "网易云音乐"
    }
}
