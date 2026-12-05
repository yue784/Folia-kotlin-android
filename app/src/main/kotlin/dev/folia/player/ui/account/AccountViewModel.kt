package dev.folia.player.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.data.navidrome.NavidromeConfig
import dev.folia.data.navidrome.NavidromePing
import dev.folia.data.navidrome.NavidromeRepository
import dev.folia.data.navidrome.NavidromeState
import dev.folia.domain.account.AccountStatus
import dev.folia.domain.account.AccountUser
import dev.folia.domain.account.Availability
import dev.folia.domain.account.LoginMethod
import dev.folia.domain.account.LoginMethodKind
import dev.folia.domain.account.LoginPhase
import dev.folia.domain.account.PasswordLoginError
import dev.folia.domain.account.ProviderAccount
import dev.folia.domain.repository.OnlineProviderRegistry
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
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
)

data class AccountUiState(
    val rows: List<ProviderAccount> = emptyList(),
    /** 当前正在用的平台；登录窗口默认选它。 */
    val activeProviderId: String = "navidrome",
    val quality: String = AudioQuality.DEFAULT,
    val navidrome: NavidromeState = NavidromeState(),
    val login: LoginUi = LoginUi(),
)

/**
 * 在线账户的唯一真源（对应 sonnet `providerAccountController.service.ts` 的窄化版）。
 *
 * 这一版真实存在的账户只有 Navidrome（Subsonic 协议的服务器账号）；酷狗是游客平台，
 * 行状态是 `accountless`——**不给它画一个点了必然失败的登录按钮**（契约 01 §5）。
 *
 * 登录方式因此也只有一种：账号密码表单（[LoginMethodKind.PASSWORD]）。扫码/浏览器那两路
 * 在窗口里按 `methods` 渲染，平台没声明就不会出现——等对应平台的协议接进来才用得上。
 */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val navidrome: NavidromeRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(AccountUiState())
    val state: StateFlow<AccountUiState> = _state.asStateFlow()

    /** 设置页里正在编辑的表单（与登录窗口共用同一份草稿）。 */
    private val _draft = MutableStateFlow(NavidromeDraft())
    val draft: StateFlow<NavidromeDraft> = _draft.asStateFlow()

    private var doneJob: Job? = null

    init {
        viewModelScope.launch {
            navidrome.state.collect {
                _state.value = _state.value.copy(navidrome = it, rows = buildRows(it))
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
    }

    // ---- 平台列 ----

    private fun buildRows(navidromeState: NavidromeState): List<ProviderAccount> {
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
        // 其余平台按注册表出：这一版没有账户能力的（酷狗）如实标成免登录。
        val others = OnlineProviderRegistry.list()
            .filter { it.id != NAVI_PROVIDER_ID }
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
        return listOf(navidromeRow) + others
    }

    // ---- 登录 ----

    /** 打开某个平台的登录（[providerId] 为 null 时只开窗口、不选）。 */
    fun openLogin(providerId: String?) {
        val target = providerId ?: _state.value.activeProviderId
        val row = _state.value.rows.firstOrNull { it.providerId == target }
        _state.value = _state.value.copy(
            activeProviderId = target,
            login = LoginUi(
                providerId = target,
                // Navidrome 是表单式登录：开窗直接给表单，不自动开始（`loginView.ts:84`）。
                phase = if (row?.methods?.any { it.kind == LoginMethodKind.PASSWORD } == true) {
                    LoginPhase.PASSWORD
                } else {
                    null
                },
            ),
        )
    }

    /** 失败页的「重新填写」：清掉失败，回到表单。 */
    fun clearFailure() {
        _state.value = _state.value.copy(
            login = _state.value.login.copy(failure = null, detail = null, phase = LoginPhase.PASSWORD),
        )
    }

    fun closeLogin() {
        doneJob?.cancel()
        _state.value = _state.value.copy(login = LoginUi())
    }

    /** 完成动画放完了。 */
    fun doneEnded() {
        _state.value = _state.value.copy(login = _state.value.login.copy(done = false))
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

    /** 登出：清密码、保留地址与用户名（重登时少填一项）。 */
    fun signOut(providerId: String = NAVI_PROVIDER_ID) {
        if (providerId != NAVI_PROVIDER_ID) return
        viewModelScope.launch { navidrome.signOut() }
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
