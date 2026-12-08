package dev.folia.player.ui.account

import dev.folia.data.online.KugouAccountStore
import dev.folia.data.online.KugouAppAuth
import dev.folia.data.online.KugouVip
import dev.folia.data.online.KugouProfile
import dev.folia.data.online.KugouQrLogin
import dev.folia.data.online.KugouQrState
import dev.folia.data.online.KugouUserApi
import dev.folia.data.online.NeteaseQrLogin
import dev.folia.data.online.QqQrLogin
import dev.folia.data.online.QqQrState
import dev.folia.data.online.QqQrTicket
import dev.folia.data.online.QqSessionStore
import dev.folia.data.online.NeteaseQrState
import dev.folia.data.online.NeteaseSessionStore

/**
 * 一轮扫码登录：取码 → 轮询 → 收敛登录态。
 *
 * 各平台的协议差异（网易云是 Cookie、酷狗是 token+userid，状态码也不一样）都收在
 * 各自的实现里；[AccountViewModel] 只认「等待 / 已扫 / 成功 / 过期 / 失败」这五态，
 * 所以加平台不用再往轮询循环里塞 if。
 */
/**
 * 一张二维码的内容：要么是一段文本（网易云、酷狗，[QrBitmap] 负责编码），
 * 要么是一张现成的图片（QQ 的 `ptqrshow` 直接回 PNG）。
 */
class QrTicket(
    val text: String? = null,
    val image: ByteArray? = null,
)

interface QrLoginFlow {

    /** 平台名，用于提示文案（「打开网易云音乐 App，扫码登录」）。 */
    val providerName: String

    /** 二维码下方那句提示。QQ 的码要用**手机 QQ** 扫，不是用 QQ 音乐扫。 */
    val scanHint: String get() = "打开$providerName App，扫码登录"

    /** 取一张新二维码。 */
    suspend fun start(): QrTicket

    /** 问一次进度；[QrPoll.Done] 表示登录态已经落盘。 */
    suspend fun poll(): QrPoll
}

sealed interface QrPoll {
    data object Waiting : QrPoll
    data object Scanned : QrPoll
    data class Done(val nickname: String?) : QrPoll
    data object Expired : QrPoll
    data class Failed(val message: String?) : QrPoll
}

/** 网易云：803 时把这一轮攒下的 Cookie 整串存下来。 */
class NeteaseQrFlow(
    private val login: NeteaseQrLogin,
    private val store: NeteaseSessionStore,
) : QrLoginFlow {

    override val providerName: String = "网易云音乐"

    private var unikey: String? = null

    override suspend fun start(): QrTicket {
        val ticket = login.create()
        unikey = ticket.unikey
        return QrTicket(text = ticket.qrUrl)
    }

    override suspend fun poll(): QrPoll {
        val key = unikey ?: return QrPoll.Failed("二维码还没取到")
        val status = login.check(key)
        return when (status.state) {
            NeteaseQrState.WAITING -> QrPoll.Waiting
            NeteaseQrState.SCANNED -> QrPoll.Scanned
            NeteaseQrState.EXPIRED -> QrPoll.Expired
            NeteaseQrState.ERROR -> QrPoll.Failed(status.message)
            NeteaseQrState.CONFIRMED -> {
                val cookie = status.cookie.orEmpty()
                if (cookie.isBlank()) {
                    QrPoll.Failed("登录成功，但没有拿到凭证")
                } else {
                    store.save(cookie, login.fetchProfile(cookie))
                    QrPoll.Done(store.current()?.nickname)
                }
            }
        }
    }
}

/** 酷狗：status=4 时拿 token + userid；昵称再单独取一次，取不到回退成「酷狗用户 <id>」。 */
class KugouQrFlow(
    private val login: KugouQrLogin,
    private val store: KugouAccountStore,
    private val userApi: KugouUserApi,
    /**
     * 网页凭证 → 安卓凭证。登录成功后立刻换一次：换到的 `vip_token` 才是会员曲的
     * 通行证，等用户点歌时再换会让第一次播放在面板上卡两秒。
     */
    private val auth: KugouAppAuth? = null,
) : QrLoginFlow {

    override val providerName: String = "酷狗音乐"

    private var key: String? = null

    override suspend fun start(): QrTicket {
        val ticket = login.create()
        key = ticket.key
        return QrTicket(text = ticket.qrUrl)
    }

    override suspend fun poll(): QrPoll {
        val current = key ?: return QrPoll.Failed("二维码还没取到")
        val status = login.check(current)
        return when (status.state) {
            KugouQrState.WAITING -> QrPoll.Waiting
            KugouQrState.SCANNED -> QrPoll.Scanned
            KugouQrState.EXPIRED -> QrPoll.Expired
            KugouQrState.ERROR -> QrPoll.Failed(status.message)
            KugouQrState.CONFIRMED -> {
                val token = status.token
                if (token.isNullOrBlank()) {
                    QrPoll.Failed("登录成功，但没有拿到 token")
                } else {
                    val userId = status.userId.orEmpty()
                    // 扫码响应不保证带昵称与会员；统一去 `get_my_info` + `get_union_vip` 取，
                    // 取不到再退回扫码响应里可能带的昵称。
                    val profile = userApi.fetchProfile(token, userId)
                    val nickname = profile?.nickname ?: status.nickname
                    store.save(token, userId, profile?.copy(nickname = nickname) ?: KugouProfile(nickname = nickname))
                    // 3116 扫码拿到的 token 本身就是安卓端凭证：直接登记为 app token，
                    // 取流不必再绕一次 `login_by_token`（那一步失败时整条链就断了）。
                    val qrVip = when {
                        status.rawVipType == 33 || status.rawVipType == 4 -> KugouVip.SUPER
                        status.rawVipType > 0 || !status.vipToken.isNullOrBlank() -> KugouVip.VIP
                        else -> KugouVip.NONE
                    }
                    store.saveAppAuth(token, status.vipToken.orEmpty(), qrVip)
                    // 还没拿到 vip_token 时再补换一次；换不到也不影响登录，免费曲仍可播。
                    runCatching { auth?.resolve(force = false) }
                    QrPoll.Done(store.current()?.nickname)
                }
            }
        }
    }
}

/**
 * QQ 音乐：二维码是服务端给的 PNG，所以 [start] 回的是图片而不是文本。
 *
 * 扫码之后还要走 `check_sig` → `authorize` → `QQLogin` 才能拿到 `qm_keyst`，
 * 这三步全收在 [QqQrLogin.check] 里；这里只负责落盘与文案。
 */
class QqQrFlow(
    private val login: QqQrLogin,
    private val store: QqSessionStore,
) : QrLoginFlow {

    override val providerName: String = "QQ 音乐"

    override val scanHint: String = "打开手机 QQ 扫码登录"

    private var ticket: QqQrTicket? = null

    override suspend fun start(): QrTicket {
        val fresh = login.create()
        ticket = fresh
        return QrTicket(image = fresh.image)
    }

    override suspend fun poll(): QrPoll {
        val current = ticket ?: return QrPoll.Failed("二维码还没取到")
        val status = login.check(current)
        return when (status.state) {
            QqQrState.WAITING -> QrPoll.Waiting
            QqQrState.SCANNED -> QrPoll.Scanned
            QqQrState.EXPIRED -> QrPoll.Expired
            QqQrState.ERROR -> QrPoll.Failed(status.message)
            QqQrState.CONFIRMED -> {
                val cookie = status.cookie
                if (cookie.isNullOrBlank()) {
                    QrPoll.Failed("登录成功，但没有拿到凭证")
                } else {
                    // 昵称/会员单独问一次；问不到就退回扫码响应里的昵称（可能为空，存 UIN）。
                    val profile = runCatching { login.profile(cookie) }.getOrNull()
                    store.save(cookie, profile)
                    QrPoll.Done(store.current()?.nickname ?: status.nickname)
                }
            }
        }
    }
}
