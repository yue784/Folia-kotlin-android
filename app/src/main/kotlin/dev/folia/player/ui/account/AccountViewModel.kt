package dev.folia.player.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.data.navidrome.NavidromeConfig
import dev.folia.data.navidrome.NavidromePing
import dev.folia.data.navidrome.NavidromeRepository
import dev.folia.data.navidrome.NavidromeState
import dev.folia.data.online.FeiniuApi
import dev.folia.player.integration.RunLog
import dev.folia.data.online.FeiniuSession
import dev.folia.data.online.FeiniuSessionStore
import dev.folia.data.online.FeiniuUrls
import dev.folia.data.online.KugouAccount
import dev.folia.data.online.KugouAccountStore
import dev.folia.data.online.KugouAppAuth
import dev.folia.data.online.KugouQrLogin
import dev.folia.data.online.KugouUserApi
import dev.folia.data.online.QqAccount
import dev.folia.data.online.NeteaseQrLogin
import dev.folia.data.online.NeteaseSession
import dev.folia.data.online.NeteaseSessionStore
import dev.folia.data.online.QqQrLogin
import dev.folia.data.online.QqSessionStore
import dev.folia.domain.account.AccountStatus
import dev.folia.domain.account.AccountUser
import dev.folia.domain.account.Availability
import dev.folia.domain.account.LoginMethod
import dev.folia.domain.account.LoginMethodKind
import dev.folia.domain.account.LoginPhase
import dev.folia.domain.account.PasswordLoginError
import dev.folia.domain.account.ProviderAccount
import dev.folia.domain.account.RowLead
import dev.folia.domain.account.rowLeadsTo
import dev.folia.domain.account.rowStatus
import dev.folia.domain.repository.OnlineProviderRegistry
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 音质偏好（`useAudioSettingsStore.ts:157-165`）：五档，默认 ultra。 */
object AudioQuality {
    const val KEY = "default_audio_quality"
    const val DEFAULT = "ultra"
    val LEVELS = listOf(
        "standard" to "标准",
        "high" to "较高",
        "ultra" to "极高",
        "lossless" to "无损",
        "hires" to "Hi-Res",
    )
    val VALUES: List<String> = LEVELS.map { it.first }

    /** `exhigh` 是上一代的叫法，含义就是 high：迁移过来，不是回退到默认。 */
    fun resolve(saved: String?): String = when (saved) {
        "exhigh" -> "high"
        in VALUES -> saved!!
        else -> DEFAULT
    }
}

/** 登录窗口里那一次登录的界面态。没有登录会话时 [providerId] 为 null。 */
data class LoginUi(
    val providerId: String? = null,
    val phase: LoginPhase? = null,
    val failure: PasswordLoginError? = null,
    val detail: String? = null,
    val submitting: Boolean = false,
    /** 账号读到了：放完成动画。 */
    val done: Boolean = false,
    /** 扫码登录：二维码里要编码的内容（`https://music.163.com/login?codekey=…`）。 */
    val qrUrl: String? = null,
    /** 服务端直接给的二维码图片（QQ 的 `ptqrshow` 回 PNG，没有可编码的文本）。 */
    val qrImage: ByteArray? = null,
    /** 二维码下方的一句话提示（等待扫码 / 已扫码 / 已过期…）。 */
    val qrHint: String? = null,
    /** 二维码已过期或获取失败：显示「刷新二维码」，不再轮询。 */
    val qrExpired: Boolean = false,
)

data class AccountUiState(
    val rows: List<ProviderAccount> = emptyList(),
    /** 当前正在用的平台；登录窗口默认选它（网易云是本端的主力在线平台）。 */
    val activeProviderId: String = "netease",
    val quality: String = AudioQuality.DEFAULT,
    val navidrome: NavidromeState = NavidromeState(),
    val login: LoginUi = LoginUi(),
    /** 正在重新问一次昵称 / 会员（账户面板上的「刷新会员状态」）。 */
    val refreshingProfile: Boolean = false,
)

/**
 * 在线账户的唯一真源（对应 sonnet `providerAccountController.service.ts` 的窄化版）。
 *
 * 能真正走通的登录有三种：Navidrome 的账号密码表单，以及网易云 / 酷狗的扫码登录
 * （都是纯 Kotlin 直连官方服务器，见 `data/online/NeteaseQrLogin`、`KugouQrLogin`）。
 * 其它平台没有账户能力，行状态如实标成免登录——**不给它画一个点了必然失败的登录按钮**。
 */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val navidrome: NavidromeRepository,
    private val settings: SettingsRepository,
    private val neteaseQrLogin: NeteaseQrLogin,
    private val neteaseSession: NeteaseSessionStore,
    private val kugouQrLogin: KugouQrLogin,
    private val kugouAccount: KugouAccountStore,
    private val kugouUserApi: KugouUserApi,
    private val kugouAuth: KugouAppAuth,
    private val qqQrLogin: QqQrLogin,
    private val qqSession: QqSessionStore,
    private val feiniuSessions: FeiniuSessionStore,
    private val feiniuApi: FeiniuApi,
    /** 洛雪没有账号，但「没装音源就不算一个来源」——它那一行按这个值决定出不出。 */
    private val lxSources: dev.folia.data.online.lx.LxSourceManager,
) : ViewModel() {

    private val _state = MutableStateFlow(AccountUiState())
    val state: StateFlow<AccountUiState> = _state.asStateFlow()

    /** 设置页里正在编辑的表单（与登录窗口共用同一份草稿）。 */
    private val _draft = MutableStateFlow(NavidromeDraft())
    val draft: StateFlow<NavidromeDraft> = _draft.asStateFlow()

    private var doneJob: Job? = null

    /** 扫码轮询：关窗 / 换平台 / 重开都要停掉上一轮。 */
    private var qrJob: Job? = null

    init {
        viewModelScope.launch {
            navidrome.state.collect {
                _state.value = _state.value.copy(
                    navidrome = it,
                    rows = buildRows(
                        it,
                        neteaseSession.current(),
                        kugouAccount.current(),
                        qqSession.current(),
                        feiniuSessions.current(),
                    ),
                )
            }
        }
        // 网易云登录态变化（扫码成功 / 登出）→ 平台行跟着刷新。
        viewModelScope.launch {
            neteaseSession.session.collect { session ->
                _state.value = _state.value.copy(
                    rows = buildRows(
                        _state.value.navidrome,
                        session,
                        kugouAccount.current(),
                        qqSession.current(),
                        feiniuSessions.current(),
                    ),
                )
            }
        }
        // 酷狗登录态变化同理。
        viewModelScope.launch {
            kugouAccount.account.collect { account ->
                _state.value = _state.value.copy(
                    rows = buildRows(
                        _state.value.navidrome,
                        neteaseSession.current(),
                        account,
                        qqSession.current(),
                        feiniuSessions.current(),
                    ),
                )
            }
        }
        // 飞牛登录 / 登出同理。
        viewModelScope.launch {
            feiniuSessions.session.collect { session ->
                _state.value = _state.value.copy(
                    rows = buildRows(
                        _state.value.navidrome,
                        neteaseSession.current(),
                        kugouAccount.current(),
                        qqSession.current(),
                        session,
                    ),
                )
            }
        }
        // 洛雪：导入第一份音源 / 删掉最后一份 → 那一行出现或消失。
        viewModelScope.launch {
            lxSources.hasEnabledSources.collect {
                _state.value = _state.value.copy(
                    rows = buildRows(
                        _state.value.navidrome,
                        neteaseSession.current(),
                        kugouAccount.current(),
                        qqSession.current(),
                        feiniuSessions.current(),
                    ),
                )
            }
        }
        viewModelScope.launch {
            settings.values.collectLatest { values ->
                _state.value = _state.value.copy(quality = AudioQuality.resolve(values[AudioQuality.KEY]))
            }
        }
        // 首次进入把已保存的地址回填到表单草稿（登出后重登少填一项）。
        viewModelScope.launch {
            navidrome.state.collect { saved ->
                val savedConfig = saved.config
                if (_draft.value.isEmpty() && savedConfig != null) {
                    _draft.value = NavidromeDraft(
                        url = savedConfig.serverUrl,
                        username = savedConfig.username,
                        password = "",
                    )
                }
            }
        }
        // 昵称 / 会员是「可以再问一次」的资料：启动时补一次，别让会员状态停在登录那天。
        refreshStaleProfiles()
    }

    // ---- 平台列 ----

    private fun buildRows(
        navidromeState: NavidromeState,
        neteaseSessionValue: NeteaseSession?,
        kugouAccountValue: KugouAccount?,
        qqAccountValue: QqAccount?,
        feiniuSessionValue: FeiniuSession?,
    ): List<ProviderAccount> {
        val navidromeUser = navidromeState.config
            ?.takeIf { navidromeState.signedIn }
            ?.let { config ->
                AccountUser(
                    id = config.username,
                    nickname = config.username,
                )
            }
        val navidromeRow = ProviderAccount(
            providerId = NAVI_PROVIDER_ID,
            displayName = "Navidrome",
            shortName = "Navidrome",
            requiresAccount = true,
            availability = Availability(configured = true, canSignIn = true),
            status = if (navidromeUser != null) AccountStatus.AUTHENTICATED else AccountStatus.ANONYMOUS,
            // 服务器判过期时那一行要显示「登录已过期」而不是「未登录」。
            error = if (navidromeState.authExpired) "auth-required" else null,
            user = navidromeUser,
            canSync = true,
            methods = listOf(LoginMethod(id = "password", kind = LoginMethodKind.PASSWORD, label = "账号密码")),
        )
        // 网易云：扫码登录，登录态来自落盘的 Cookie。
        val neteaseRow = ProviderAccount(
            providerId = NETEASE_PROVIDER_ID,
            displayName = "网易云音乐",
            shortName = "网易云",
            requiresAccount = true,
            availability = Availability(configured = true, canSignIn = true),
            status = if (neteaseSessionValue != null) AccountStatus.AUTHENTICATED else AccountStatus.ANONYMOUS,
            user = neteaseSessionValue?.let {
                AccountUser(
                    id = "netease",
                    nickname = it.nickname,
                    avatarUrl = it.avatarUrl,
                    vipType = it.vipType,
                    vipLabel = it.vipLabel,
                )
            },
            methods = listOf(LoginMethod(id = "qr", kind = LoginMethodKind.QR_CODE, label = "扫码登录")),
        )
        // 酷狗：同样是扫码登录，登录态是 token + userid。
        val kugouRow = ProviderAccount(
            providerId = KUGOU_PROVIDER_ID,
            displayName = "酷狗音乐",
            shortName = "酷狗",
            requiresAccount = true,
            availability = Availability(configured = true, canSignIn = true),
            status = if (kugouAccountValue != null) AccountStatus.AUTHENTICATED else AccountStatus.ANONYMOUS,
            user = kugouAccountValue?.let {
                AccountUser(
                    id = it.userId,
                    nickname = it.nickname,
                    avatarUrl = it.avatarUrl,
                    vipType = it.vipType,
                    vipLabel = it.vipLabel,
                    vipExpireAt = it.vipExpireAt,
                )
            },
            methods = listOf(LoginMethod(id = "qr", kind = LoginMethodKind.QR_CODE, label = "扫码登录")),
        )
        // QQ 音乐：扫码登录，登录态是一整串 Cookie（`qm_keyst` 是播放票据）。
        val qqRow = ProviderAccount(
            providerId = QQ_PROVIDER_ID,
            displayName = "QQ 音乐",
            shortName = "QQ",
            requiresAccount = true,
            availability = Availability(configured = true, canSignIn = true),
            status = if (qqAccountValue != null) AccountStatus.AUTHENTICATED else AccountStatus.ANONYMOUS,
            user = qqAccountValue?.let {
                AccountUser(
                    id = it.uin,
                    nickname = it.nickname,
                    avatarUrl = it.avatarUrl,
                    vipType = it.vipType,
                    vipLabel = it.vipLabel,
                    vipExpireAt = it.vipExpireAt,
                )
            },
            methods = listOf(LoginMethod(id = "qr", kind = LoginMethodKind.QR_CODE, label = "扫码登录")),
        )
        // 飞牛：自建 NAS，只有账号密码表单（没有二维码）。地址每家都不一样，
        // 所以表单比别家多一栏「地址 / FN ID」。
        val feiniuRow = ProviderAccount(
            providerId = FEINIU_PROVIDER_ID,
            displayName = "飞牛音乐",
            shortName = "飞牛",
            requiresAccount = true,
            availability = Availability(configured = true, canSignIn = true),
            status = if (feiniuSessionValue != null) AccountStatus.AUTHENTICATED else AccountStatus.ANONYMOUS,
            user = feiniuSessionValue?.let {
                AccountUser(id = it.userGuid.ifBlank { it.serverUrl }, nickname = it.label)
            },
            methods = listOf(LoginMethod(id = "password", kind = LoginMethodKind.PASSWORD, label = "账号密码")),
        )
        val others = OnlineProviderRegistry.list()
            .filter {
                it.id != NAVI_PROVIDER_ID && it.id != NETEASE_PROVIDER_ID &&
                    it.id != KUGOU_PROVIDER_ID && it.id != QQ_PROVIDER_ID &&
                    it.id != FEINIU_PROVIDER_ID &&
                    // 免登录那一类：还没配好的（洛雪没装音源）不列——那一行除了「免登录」
                    // 三个字什么也给不了用户，点进去也没有可做的事。
                    it.isReadyForUse
            }
            .map { provider ->
                ProviderAccount(
                    providerId = provider.id,
                    displayName = provider.displayName,
                    shortName = provider.displayName,
                    requiresAccount = false,
                    availability = Availability(configured = provider.isReadyForUse, canSignIn = false),
                    status = AccountStatus.ANONYMOUS,
                )
            }
        return listOf(navidromeRow, neteaseRow, kugouRow, qqRow, feiniuRow) + others
    }

    // ---- 登录 ----

    /** 打开某个平台的登录（[providerId] 为 null 时只开窗口、选当前平台）。 */
    fun openLogin(providerId: String?) {
        val target = providerId ?: _state.value.activeProviderId
        RunLog.i("Login", "打开登录窗口：provider=$target")
        val row = _state.value.rows.firstOrNull { it.providerId == target }
        _state.value = _state.value.copy(activeProviderId = target)
        val lead = row?.let { rowLeadsTo(rowStatus(it)) }
        qrJob?.cancel()
        when {
            // 已登录 / 免登录 / 够不着：不重新发起登录，由 loginScene 决定画哪一幅。
            lead != RowLead.SIGN_IN -> {
                _state.value = _state.value.copy(login = LoginUi(providerId = target))
            }
            // 表单式登录（Navidrome / 飞牛）：开窗直接给表单，不自动开始（`loginView.ts:84`）。
            row?.methods?.any { it.kind == LoginMethodKind.PASSWORD } == true -> {
                if (target == FEINIU_PROVIDER_ID) prefillFeiniuDraft()
                _state.value = _state.value.copy(
                    login = LoginUi(providerId = target, phase = LoginPhase.PASSWORD),
                )
            }
            // 扫码平台（网易云）：选中即取码开轮询，窗口给二维码。
            row?.methods?.any { it.kind == LoginMethodKind.QR_CODE } == true -> startQrLogin(target)
            else -> {
                _state.value = _state.value.copy(login = LoginUi(providerId = target))
            }
        }
    }

    /**
     * 开始一轮扫码登录：取码 → 每 2s 轮询 → 成功后落盘并放完成动画。
     *
     * 平台协议差异（网易云 Cookie / 酷狗 token）全收在 [QrLoginFlow] 里，
     * 这里只负责五态流转与文案；轮询跑在 [viewModelScope] 上，关窗 / 换平台会
     * [qrJob] cancel，迟到的回答不会再改状态。
     */
    fun startQrLogin(providerId: String) {
        val flow = qrFlow(providerId) ?: return
        RunLog.i("Login", "开始扫码登录：$providerId")
        qrJob?.cancel()
        _state.value = _state.value.copy(
            login = LoginUi(providerId = providerId, phase = LoginPhase.LOADING, qrHint = "正在获取二维码…"),
        )
        qrJob = viewModelScope.launch {
            try {
                val ticket = flow.start()
                RunLog.i("Login", "二维码就绪：$providerId")
                _state.value = _state.value.copy(
                    login = _state.value.login.copy(
                        phase = LoginPhase.WAITING,
                        qrUrl = ticket.text,
                        qrImage = ticket.image,
                        qrHint = flow.scanHint,
                        qrExpired = false,
                    ),
                )
                while (isActive) {
                    delay(2_000)
                    when (val poll = flow.poll()) {
                        QrPoll.Waiting -> Unit
                        QrPoll.Scanned -> {
                            RunLog.i("Login", "已扫码，等待确认：$providerId")
                            _state.value = _state.value.copy(
                                login = _state.value.login.copy(
                                    phase = LoginPhase.SCANNED,
                                    qrHint = "已扫码，请在手机上确认",
                                ),
                            )
                        }
                        is QrPoll.Done -> {
                            RunLog.i("Login", "登录成功：$providerId nickname=${poll.nickname ?: "-"}")
                            _state.value = _state.value.copy(
                                login = _state.value.login.copy(
                                    phase = LoginPhase.CONFIRMED,
                                    qrHint = poll.nickname?.let { "登录成功：$it" } ?: "登录成功",
                                ),
                            )
                            delay(240)
                            _state.value = _state.value.copy(
                                login = _state.value.login.copy(done = true),
                            )
                            return@launch
                        }
                        QrPoll.Expired -> {
                            RunLog.w("Login", "二维码过期：$providerId")
                            _state.value = _state.value.copy(
                                login = _state.value.login.copy(
                                    qrExpired = true,
                                    qrHint = "二维码已过期，点「刷新二维码」重试",
                                ),
                            )
                            return@launch
                        }
                        is QrPoll.Failed -> {
                            RunLog.w("Login", "扫码失败：$providerId ${poll.message ?: ""}")
                            _state.value = _state.value.copy(
                                login = _state.value.login.copy(
                                    qrExpired = true,
                                    qrHint = poll.message?.let { "$it，点「刷新二维码」重试" }
                                        ?: "扫码登录失败，点「刷新二维码」重试",
                                ),
                            )
                            return@launch
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                RunLog.e("Login", "获取二维码失败：$providerId", error)
                _state.value = _state.value.copy(
                    login = _state.value.login.copy(
                        phase = LoginPhase.WAITING,
                        qrExpired = true,
                        qrHint = "获取二维码失败：${error.message ?: "网络错误"}，点「刷新二维码」重试",
                    ),
                )
            }
        }
    }

    /** 平台 id → 它这一轮扫码流程；不支持的平台返回 null（不画假的二维码）。 */
    private fun qrFlow(providerId: String): QrLoginFlow? = when (providerId) {
        NETEASE_PROVIDER_ID -> NeteaseQrFlow(neteaseQrLogin, neteaseSession)
        KUGOU_PROVIDER_ID -> KugouQrFlow(kugouQrLogin, kugouAccount, kugouUserApi, kugouAuth)
        QQ_PROVIDER_ID -> QqQrFlow(qqQrLogin, qqSession)
        else -> null
    }

    /** 过期 / 失败后重来一轮。 */
    fun refreshQr() {
        val providerId = _state.value.login.providerId ?: return
        startQrLogin(providerId)
    }

    /** 失败页的「重新填写」：清掉失败，回到表单。 */
    fun clearFailure() {
        _state.value = _state.value.copy(
            login = _state.value.login.copy(failure = null, detail = null, phase = LoginPhase.PASSWORD),
        )
    }

    fun closeLogin() {
        doneJob?.cancel()
        qrJob?.cancel()
        qrJob = null
        _state.value = _state.value.copy(login = LoginUi())
    }

    /** 完成动画放完了。 */
    fun doneEnded() {
        _state.value = _state.value.copy(login = _state.value.login.copy(done = false))
    }

    /** 登录窗口的「登录」按钮：按当前选中的平台分发到各自的表单提交。 */
    fun submitLogin(url: String, username: String, password: String) {
        if (_state.value.login.providerId == FEINIU_PROVIDER_ID) {
            submitFeiniu(url, username, password)
        } else {
            submitPassword(url, username, password)
        }
    }

    /** 飞牛表单预填：地址（是 FN ID 就给短码）+ 上次登录的用户名，密码永远不回填。 */
    private fun prefillFeiniuDraft() {
        val server = feiniuSessions.serverUrl()
        _draft.value = NavidromeDraft(
            url = if (server.isBlank()) "" else FeiniuUrls.fnIdOf(server).ifBlank { server },
            username = feiniuSessions.current()?.userName ?: _draft.value.username,
            password = "",
        )
    }

    /**
     * 提交飞牛的地址 + 账号密码。
     *
     * 失败照 [PasswordLoginError] 分类：飞牛把「密码错」包在业务码 120001 里（不是 HTTP 401），
     * 而「地址填成了 80 端口 / 没装音乐应用」回的是 HTML 页面 —— 两者要让用户看到不同的下一句话。
     */
    private fun submitFeiniu(url: String, username: String, password: String) {
        if (url.isBlank() || username.isBlank() || password.isBlank()) {
            _state.value = _state.value.copy(
                login = _state.value.login.copy(
                    providerId = FEINIU_PROVIDER_ID,
                    phase = LoginPhase.PASSWORD,
                    failure = PasswordLoginError.INVALID_CREDENTIALS,
                    detail = "地址、用户名、密码都要填",
                ),
            )
            return
        }
        _state.value = _state.value.copy(
            login = _state.value.login.copy(
                providerId = FEINIU_PROVIDER_ID,
                phase = LoginPhase.PASSWORD,
                submitting = true,
                failure = null,
                detail = null,
            ),
        )
        viewModelScope.launch {
            try {
                val session = feiniuApi.login(url, username, password)
                _draft.value = NavidromeDraft(
                    url = FeiniuUrls.fnIdOf(session.serverUrl).ifBlank { session.serverUrl },
                    username = session.userName,
                    password = "",
                )
                _state.value = _state.value.copy(
                    login = _state.value.login.copy(
                        phase = LoginPhase.CONFIRMED,
                        submitting = false,
                        failure = null,
                        detail = null,
                    ),
                )
                doneJob?.cancel()
                doneJob = viewModelScope.launch {
                    delay(240)
                    _state.value = _state.value.copy(login = _state.value.login.copy(done = true))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val code = (error as? dev.folia.domain.model.OnlineProviderError)?.code
                _state.value = _state.value.copy(
                    login = _state.value.login.copy(
                        phase = LoginPhase.PASSWORD,
                        submitting = false,
                        failure = when (code) {
                            dev.folia.domain.model.OnlineErrorCode.INVALID_CREDENTIALS ->
                                PasswordLoginError.INVALID_CREDENTIALS
                            dev.folia.domain.model.OnlineErrorCode.NETWORK,
                            dev.folia.domain.model.OnlineErrorCode.TIMEOUT ->
                                PasswordLoginError.NETWORK
                            dev.folia.domain.model.OnlineErrorCode.INVALID_RESPONSE ->
                                PasswordLoginError.UNAVAILABLE
                            else -> PasswordLoginError.UNKNOWN
                        },
                        detail = error.message,
                    ),
                )
            }
        }
    }

    /**
     * 提交账号密码登录（Navidrome / Subsonic）。
     *
     * 失败按 [PasswordLoginError] 分类报（6 种），不是统一一句"登录失败"。
     */
    fun submitPassword(url: String, username: String, password: String) {
        val config = NavidromeConfig(serverUrl = url, username = username, password = password)
        if (!config.isComplete || config.password.isBlank()) {
            _state.value = _state.value.copy(
                login = _state.value.login.copy(
                    failure = PasswordLoginError.UNKNOWN,
                    detail = "服务器地址、用户名、密码都要填",
                ),
            )
            return
        }
        val current = _state.value.login
        _state.value = _state.value.copy(
            login = current.copy(
                providerId = NAVI_PROVIDER_ID,
                phase = LoginPhase.PASSWORD,
                submitting = true,
                failure = null,
                detail = null,
            ),
        )
        viewModelScope.launch {
            val ping: NavidromePing = try {
                navidrome.testAndSave(config)
            } catch (error: Exception) {
                NavidromePing(ok = false, error = PasswordLoginError.NETWORK, detail = error.message)
            }
            if (ping.ok) {
                _draft.value = NavidromeDraft(url = config.serverUrl, username = config.username, password = "")
                _state.value = _state.value.copy(
                    login = _state.value.login.copy(
                        phase = LoginPhase.CONFIRMED,
                        submitting = false,
                        failure = null,
                        detail = null,
                    ),
                )
                // 读到账号 → 放完成动画（0.9s 后关窗，由窗口自己关）。
                doneJob?.cancel()
                doneJob = viewModelScope.launch {
                    delay(240)
                    _state.value = _state.value.copy(login = _state.value.login.copy(done = true))
                }
            } else {
                _state.value = _state.value.copy(
                    login = _state.value.login.copy(
                        phase = LoginPhase.PASSWORD,
                        submitting = false,
                        failure = ping.error ?: PasswordLoginError.UNKNOWN,
                        detail = ping.detail,
                    ),
                )
            }
        }
    }

    /** 重新检查登录（账户页签的"同步数据"位）：真的去 ping 一次服务器。 */
    fun recheckAccount() {
        val config = navidrome.config() ?: return
        viewModelScope.launch {
            val ping = navidrome.test(config)
            if (ping.ok) navidrome.markAuthExpired(false)
        }
    }

    /** 登出：Navidrome 清密码、保留地址与用户名；扫码平台清掉落盘的凭证。 */
    fun signOut(providerId: String = NAVI_PROVIDER_ID) {
        when (providerId) {
            NAVI_PROVIDER_ID -> viewModelScope.launch { navidrome.signOut() }
            NETEASE_PROVIDER_ID -> neteaseSession.clear()
            KUGOU_PROVIDER_ID -> kugouAccount.clear()
            QQ_PROVIDER_ID -> qqSession.clear()
            FEINIU_PROVIDER_ID -> feiniuSessions.clear()
        }
    }

    // ---- 账号资料（昵称 / 会员）----

    /**
     * 重新问一次昵称与会员。
     *
     * 会员状态会变（开了卡、到期了），登录那天取到的结果不能一直挂着——账户面板给一个手动入口，
     * 启动时也会按 [PROFILE_TTL_MS] 自动补一次。失败时保留旧值，不会把会员误清成非会员。
     */
    fun refreshProfile(providerId: String) {
        if (_state.value.refreshingProfile) return
        if (providerId != NETEASE_PROVIDER_ID && providerId != KUGOU_PROVIDER_ID &&
            providerId != QQ_PROVIDER_ID
        ) {
            return
        }
        _state.value = _state.value.copy(refreshingProfile = true)
        viewModelScope.launch {
            try {
                when (providerId) {
                    NETEASE_PROVIDER_ID -> fetchNeteaseProfile()
                    KUGOU_PROVIDER_ID -> fetchKugouProfile(forceAuth = true)
                    QQ_PROVIDER_ID -> fetchQqProfile()
                }
            } finally {
                _state.value = _state.value.copy(refreshingProfile = false)
            }
        }
    }

    /** 启动时的补取：只补过期的，两个平台都补，不阻塞界面。 */
    private fun refreshStaleProfiles() {
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            neteaseSession.current()
                ?.takeIf {
                    // `userId` 是后加的字段：老登录态没有它，歌单接口就查不了，
                    // 所以缺 id 时也要补问一次，不能等 TTL 到期。
                    it.userId.isNullOrBlank() || now - it.profileCheckedAt > PROFILE_TTL_MS
                }
                ?.let { fetchNeteaseProfile() }
            kugouAccount.current()
                ?.takeIf { now - it.profileCheckedAt > PROFILE_TTL_MS }
                ?.let { fetchKugouProfile() }
            qqSession.current()
                ?.takeIf { now - it.profileCheckedAt > PROFILE_TTL_MS }
                ?.let { fetchQqProfile() }
        }
    }

    private suspend fun fetchNeteaseProfile() {
        val session = neteaseSession.current() ?: return
        val profile = try {
            neteaseQrLogin.fetchProfile(session.cookie)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
        if (profile != null) neteaseSession.saveProfile(profile)
    }

    private suspend fun fetchKugouProfile(forceAuth: Boolean = false) {
        val account = kugouAccount.current() ?: return
        val profile = try {
            kugouUserApi.fetchProfile(account.token, account.userId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
        if (profile != null) kugouAccount.saveProfile(profile)
        // 「刷新会员状态」顺带重换一次取流凭证：会员刚续费 / vip_token 过期时，
        // 用户按这个按钮就是希望「现在能播」，而不是只把标签刷新一下。
        runCatching { kugouAuth.resolve(force = true) }
    }

    private suspend fun fetchQqProfile() {
        val account = qqSession.current() ?: return
        val profile = try {
            qqQrLogin.profile(account.cookie)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
        if (profile != null) qqSession.saveProfile(profile)
    }

    // ---- 音质 ----

    fun setQuality(value: String) {
        if (value !in AudioQuality.VALUES) return
        viewModelScope.launch { settings.set(AudioQuality.KEY, value) }
    }

    // ---- 设置页表单 ----

    fun updateDraft(transform: (NavidromeDraft) -> NavidromeDraft) {
        _draft.value = transform(_draft.value)
    }

    fun setNavidromeEnabled(enabled: Boolean) {
        viewModelScope.launch { navidrome.setEnabled(enabled) }
    }

    fun clearNavidrome() {
        viewModelScope.launch {
            navidrome.clear()
            _draft.value = NavidromeDraft()
        }
    }

    /** 设置页的"测试连接"：只测不存（打错一个字不该毁掉原本能用的配置）。 */
    fun testNavidrome(url: String, username: String, password: String) {
        val config = NavidromeConfig(url, username, password)
        _test.value = NavidromeTestState(testing = true)
        viewModelScope.launch {
            val ping = try {
                navidrome.test(config)
            } catch (error: Exception) {
                NavidromePing(ok = false, error = PasswordLoginError.NETWORK, detail = error.message)
            }
            _test.value = NavidromeTestState(
                testing = false,
                ok = ping.ok,
                failure = ping.error,
                detail = ping.detail,
                serverLabel = ping.takeIf { it.ok }?.let { p ->
                    listOfNotNull(p.serverType, p.serverVersion).joinToString(" ")
                },
            )
            if (ping.ok) navidrome.testAndSave(config)
        }
    }

    private val _test = MutableStateFlow(NavidromeTestState())
    val test: StateFlow<NavidromeTestState> = _test.asStateFlow()

    companion object {
        const val NAVI_PROVIDER_ID = "navidrome"
        const val NETEASE_PROVIDER_ID = "netease"
        const val KUGOU_PROVIDER_ID = "kugou"
        const val QQ_PROVIDER_ID = "qq"
        const val FEINIU_PROVIDER_ID = "feiniu"

        /** 昵称 / 会员资料多久算过期（启动时超过这个间隔才重新取）。 */
        private const val PROFILE_TTL_MS = 6 * 60 * 60 * 1000L
    }
}

/** 设置页与登录窗口共用的表单草稿。密码不回填（已保存时占位符提示）。 */
data class NavidromeDraft(
    val url: String = "",
    val username: String = "",
    val password: String = "",
) {
    fun isEmpty(): Boolean = url.isBlank() && username.isBlank() && password.isBlank()
}

data class NavidromeTestState(
    val testing: Boolean = false,
    val ok: Boolean? = null,
    val failure: PasswordLoginError? = null,
    val detail: String? = null,
    val serverLabel: String? = null,
)

/** 失败原因的一句话（界面直接用，不再拼"登录失败"）。 */
fun PasswordLoginError.hint(): String = when (this) {
    PasswordLoginError.INVALID_CREDENTIALS -> "用户名或密码不对，请重新输入"
    PasswordLoginError.NETWORK -> "连不上服务器：检查地址、端口与网络"
    PasswordLoginError.UNAVAILABLE -> "服务器有响应，但不是可登录的 Subsonic 服务"
    PasswordLoginError.WEB_LOGIN_REQUIRED -> "这台服务器前面有网关：先在网页里登录一次再试"
    PasswordLoginError.REFRESH -> "登录成功，但读取账号资料失败"
    PasswordLoginError.UNKNOWN -> "登录没有成功"
}
