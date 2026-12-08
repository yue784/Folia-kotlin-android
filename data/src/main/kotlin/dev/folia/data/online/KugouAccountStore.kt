package dev.folia.data.online

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 一份酷狗登录态。
 *
 * 酷狗扫码成功后给的是 `token` + `userid`（不像网易云那样给一整串 Cookie），
 * 之后要鉴权的接口把这两个当 cookie 用。
 *
 * 昵称与会员状态不是登录凭证，是**可以重新问一次**的资料（[KugouUserApi.fetchProfile]）：
 * 所以它们各自单独存，登录态本身失效时不会被一起当成「登录过期」。
 */
data class KugouAccount(
    val token: String,
    val userId: String,
    val nickname: String = "酷狗音乐",
    val avatarUrl: String? = null,
    /** 见 [KugouVip]：0 不是会员 / 1 VIP / 2 超级VIP。 */
    val vipType: Int = KugouVip.NONE,
    val vipLabel: String? = null,
    /** 会员到期时间（epoch 毫秒），界面按 `yyyy-MM-dd` 显示。 */
    val vipExpireAt: Long? = null,
    /** 会员取流票据（`vip_token`）；服务端按它放行会员曲，没有时取流只能靠 token。 */
    val vipToken: String? = null,
    /**
     * 安卓侧 app token（`login_by_token` 换来的）。
     *
     * 和 [token] 分工不同：[token] 是网页凭证，搜索/资料用它；取流网关只认这一个。
     * 空串表示还没换过（或换失败了），这时会员曲一定取不到链。
     */
    val appToken: String? = null,
    /** 上次换 app token 的时刻；超过 50 分钟要重换（服务端会作废旧值）。 */
    val appTokenAt: Long = 0L,
    /** 上次问资料的时刻，用来决定启动时要不要再问一次。 */
    val profileCheckedAt: Long = 0L,
)

/**
 * 酷狗登录态落盘。
 *
 * 与 [NeteaseSessionStore] 同一个做法：SharedPreferences + StateFlow——启动时要**同步**
 * 读到登录态（`buildRows` 同步决定平台行画成已登录还是未登录），并且登录成功后
 * 平台行要自己刷新，不需要页面手动查询。
 */
class KugouAccountStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _account = MutableStateFlow(load())
    val account: StateFlow<KugouAccount?> = _account.asStateFlow()

    fun save(token: String, userId: String, profile: KugouProfile? = null) {
        // 同一个账号（token 没变）才继承上一份资料：换了账号不该沿用上一个人的会员标签。
        val previous = _account.value?.takeIf { it.token == token }
        val resolved = profile?.nickname?.takeIf { it.isNotBlank() }
            ?: previous?.nickname?.takeIf { it.isNotBlank() }
            ?: userId.takeIf { it.isNotBlank() && it != "0" }?.let { "酷狗用户 $it" }
            ?: DEFAULT_NICKNAME
        val vip = profile?.vip
        val account = KugouAccount(
            token = token,
            userId = userId,
            nickname = resolved,
            avatarUrl = profile?.avatarUrl ?: previous?.avatarUrl,
            vipType = vip?.type ?: previous?.vipType ?: KugouVip.NONE,
            vipLabel = vip?.label?.takeIf { it.isNotBlank() } ?: previous?.vipLabel,
            vipExpireAt = vip?.expireAt ?: previous?.vipExpireAt,
            vipToken = vip?.vipToken ?: previous?.vipToken,
            appToken = previous?.appToken,
            appTokenAt = previous?.appTokenAt ?: 0L,
            profileCheckedAt = if (profile != null) {
                System.currentTimeMillis()
            } else {
                previous?.profileCheckedAt ?: 0L
            },
        )
        persist(account)
        _account.value = account
    }

    /** 只更新资料（昵称 / 会员），凭证不动——用于启动时或手动刷新。 */
    fun saveProfile(profile: KugouProfile) {
        val current = _account.value ?: return
        save(current.token, current.userId, profile)
    }

    /**
     * 保存换证结果（app token / vip_token / 会员档位）。
     *
     * 和 [save] 分开是因为这三样来自别的接口：单独写回可以避免把昵称、头像一起覆盖成空，
     * 而 `vip_type` 只在不小于已知档位时才覆盖——换证接口给的档位常常比资料接口更粗。
     */
    fun saveAppAuth(appToken: String, vipToken: String, vipType: Int) {
        val current = _account.value ?: return
        val updated = current.copy(
            appToken = appToken.takeIf { it.isNotBlank() } ?: current.appToken,
            appTokenAt = System.currentTimeMillis(),
            vipToken = vipToken.takeIf { it.isNotBlank() } ?: current.vipToken,
            vipType = maxOf(current.vipType, vipType),
        )
        persist(updated)
        _account.value = updated
    }

    fun clear() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_NICKNAME)
            .remove(KEY_AVATAR)
            .remove(KEY_VIP_TYPE)
            .remove(KEY_VIP_LABEL)
            .remove(KEY_VIP_EXPIRE)
            .remove(KEY_VIP_TOKEN)
            .remove(KEY_APP_TOKEN)
            .remove(KEY_APP_TOKEN_AT)
            .remove(KEY_PROFILE_CHECKED_AT)
            .apply()
        _account.value = null
    }

    fun current(): KugouAccount? = _account.value

    private fun persist(account: KugouAccount) {
        prefs.edit()
            .putString(KEY_TOKEN, account.token)
            .putString(KEY_USER_ID, account.userId)
            .putString(KEY_NICKNAME, account.nickname)
            .putString(KEY_AVATAR, account.avatarUrl)
            .putInt(KEY_VIP_TYPE, account.vipType)
            .putString(KEY_VIP_LABEL, account.vipLabel)
            .putLong(KEY_VIP_EXPIRE, account.vipExpireAt ?: 0L)
            .putString(KEY_VIP_TOKEN, account.vipToken)
            .putString(KEY_APP_TOKEN, account.appToken)
            .putLong(KEY_APP_TOKEN_AT, account.appTokenAt)
            .putLong(KEY_PROFILE_CHECKED_AT, account.profileCheckedAt)
            .apply()
    }

    private fun load(): KugouAccount? {
        val token = prefs.getString(KEY_TOKEN, null)
        if (token.isNullOrBlank()) return null
        return KugouAccount(
            token = token,
            userId = prefs.getString(KEY_USER_ID, null).orEmpty(),
            nickname = prefs.getString(KEY_NICKNAME, null) ?: DEFAULT_NICKNAME,
            avatarUrl = prefs.getString(KEY_AVATAR, null),
            vipType = prefs.getInt(KEY_VIP_TYPE, KugouVip.NONE),
            vipLabel = prefs.getString(KEY_VIP_LABEL, null),
            vipExpireAt = prefs.getLong(KEY_VIP_EXPIRE, 0L).takeIf { it > 0L },
            vipToken = prefs.getString(KEY_VIP_TOKEN, null),
            appToken = prefs.getString(KEY_APP_TOKEN, null),
            appTokenAt = prefs.getLong(KEY_APP_TOKEN_AT, 0L),
            profileCheckedAt = prefs.getLong(KEY_PROFILE_CHECKED_AT, 0L),
        )
    }

    private companion object {
        const val PREFS = "kugou_account"
        const val KEY_TOKEN = "token"
        const val KEY_USER_ID = "user_id"
        const val KEY_NICKNAME = "nickname"
        const val KEY_AVATAR = "avatar"
        const val KEY_VIP_TYPE = "vip_type"
        const val KEY_VIP_LABEL = "vip_label"
        const val KEY_VIP_EXPIRE = "vip_expire"
        const val KEY_VIP_TOKEN = "vip_token"
        const val KEY_APP_TOKEN = "app_token"
        const val KEY_APP_TOKEN_AT = "app_token_at"
        const val KEY_PROFILE_CHECKED_AT = "profile_checked_at"
        const val DEFAULT_NICKNAME = "酷狗音乐"
    }
}
