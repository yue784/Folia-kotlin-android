package dev.folia.data.online

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 一份 QQ 音乐登录态。
 *
 * QQ 与网易云一样是 **Cookie 体系**：`qm_keyst` 是播放票据、`uin` 是账号。
 * 昵称/头像是「可以再问一次」的资料，单独存，登录失效时不会被一起当成过期。
 */
data class QqAccount(
    val cookie: String,
    val uin: String,
    val nickname: String = "QQ 音乐",
    val avatarUrl: String? = null,
    /** 0 不是会员 / 1 绿钻 / 7 超级会员（`normalizeQQVipFields` 的折算）。 */
    val vipType: Int = 0,
    val vipLabel: String? = null,
    val vipExpireAt: Long? = null,
    /** 上次问资料的时刻，用来决定启动时要不要再问一次。 */
    val profileCheckedAt: Long = 0L,
) {
    val hasPlaybackKey: Boolean get() = QqCookie.playbackKey(cookie).isNotBlank()
}

/** 登录后读到的资料（昵称 / 头像 / 会员）；字段为 null 表示「这次没读到」。 */
data class QqProfile(
    val nickname: String? = null,
    val avatarUrl: String? = null,
    val vipType: Int? = null,
    val vipLabel: String? = null,
    val vipExpireAt: Long? = null,
)

/**
 * QQ 登录态落盘（`qq_account`）。
 *
 * 与 [NeteaseSessionStore] 同一个做法：SharedPreferences + StateFlow，启动时同步读到，
 * 平台行才能立刻画成「已登录」。
 */
class QqSessionStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _account = MutableStateFlow(load())
    val account: StateFlow<QqAccount?> = _account.asStateFlow()

    fun current(): QqAccount? = _account.value

    fun save(cookie: String, profile: QqProfile? = null) {
        val uin = QqCookie.uin(cookie)
        val previous = _account.value?.takeIf { it.uin == uin }
        val nickname = profile?.nickname?.takeIf { it.isNotBlank() }
            ?: QqCookie.nickname(cookie, uin).takeIf { it.isNotBlank() }
            ?: previous?.nickname?.takeIf { it.isNotBlank() }
            ?: uin.takeIf { it.isNotBlank() }?.let { "QQ $it" }
            ?: DEFAULT_NICKNAME
        val account = QqAccount(
            cookie = cookie,
            uin = uin,
            nickname = nickname,
            avatarUrl = profile?.avatarUrl?.takeIf { it.isNotBlank() }
                ?: QqCookie.avatar(cookie, uin)
                ?: previous?.avatarUrl,
            vipType = profile?.vipType ?: previous?.vipType ?: 0,
            vipLabel = profile?.vipLabel?.takeIf { it.isNotBlank() } ?: previous?.vipLabel,
            vipExpireAt = profile?.vipExpireAt ?: previous?.vipExpireAt,
            profileCheckedAt = if (profile != null) System.currentTimeMillis() else previous?.profileCheckedAt ?: 0L,
        )
        persist(account)
    }

    /** 只更新资料，凭证不动——启动时或「刷新会员状态」。 */
    fun saveProfile(profile: QqProfile) {
        val current = _account.value ?: return
        val account = current.copy(
            nickname = profile.nickname?.takeIf { it.isNotBlank() } ?: current.nickname,
            avatarUrl = profile.avatarUrl?.takeIf { it.isNotBlank() } ?: current.avatarUrl,
            vipType = profile.vipType ?: current.vipType,
            vipLabel = profile.vipLabel?.takeIf { it.isNotBlank() } ?: current.vipLabel,
            vipExpireAt = profile.vipExpireAt ?: current.vipExpireAt,
            profileCheckedAt = System.currentTimeMillis(),
        )
        persist(account)
    }

    fun clear() {
        prefs.edit().clear().apply()
        _account.value = null
    }

    private fun persist(account: QqAccount?) {
        _account.value = account
        if (account == null) {
            prefs.edit().clear().apply()
            return
        }
        prefs.edit()
            .putString(KEY_COOKIE, account.cookie)
            .putString(KEY_UIN, account.uin)
            .putString(KEY_NICKNAME, account.nickname)
            .putString(KEY_AVATAR, account.avatarUrl)
            .putInt(KEY_VIP_TYPE, account.vipType)
            .putString(KEY_VIP_LABEL, account.vipLabel)
            .putLong(KEY_VIP_EXPIRE_AT, account.vipExpireAt ?: 0L)
            .putLong(KEY_PROFILE_CHECKED_AT, account.profileCheckedAt)
            .apply()
    }

    private fun load(): QqAccount? {
        val cookie = prefs.getString(KEY_COOKIE, null)?.takeIf { it.isNotBlank() } ?: return null
        return QqAccount(
            cookie = cookie,
            uin = prefs.getString(KEY_UIN, null).orEmpty(),
            nickname = prefs.getString(KEY_NICKNAME, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_NICKNAME,
            avatarUrl = prefs.getString(KEY_AVATAR, null),
            vipType = prefs.getInt(KEY_VIP_TYPE, 0),
            vipLabel = prefs.getString(KEY_VIP_LABEL, null),
            vipExpireAt = prefs.getLong(KEY_VIP_EXPIRE_AT, 0L).takeIf { it > 0 },
            profileCheckedAt = prefs.getLong(KEY_PROFILE_CHECKED_AT, 0L),
        )
    }

    private companion object {
        const val PREFS = "qq_account"
        const val KEY_COOKIE = "cookie"
        const val KEY_UIN = "uin"
        const val KEY_NICKNAME = "nickname"
        const val KEY_AVATAR = "avatar"
        const val KEY_VIP_TYPE = "vip_type"
        const val KEY_VIP_LABEL = "vip_label"
        const val KEY_VIP_EXPIRE_AT = "vip_expire_at"
        const val KEY_PROFILE_CHECKED_AT = "profile_checked_at"
        const val DEFAULT_NICKNAME = "QQ 音乐"
    }
}
