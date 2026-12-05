package dev.folia.player.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.OnlineAuthUser
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineQrPhase
import dev.folia.domain.repository.OnlineAuthProvider
import dev.folia.domain.repository.OnlineMusicFacade
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 扫码登录的状态机（对应 sonnet `loginView.ts` 的 `LoginScene`，只保留扫码这一条支路）。
 *
 * 为什么状态放在 ViewModel 而不是 Composable：轮询要跨重组活着，窗口关掉就要停；
 * 这两件事都是「活在界面之外的生命周期」，放在 composition 里会随重组重启。
 */
@HiltViewModel
class OnlineAuthViewModel @Inject constructor(
    facade: OnlineMusicFacade,
) : ViewModel() {

    /** 当前登录的窗口长什么样。 */
    sealed interface Phase {
        /** 没打开过，或刚关掉。 */
        data object Idle : Phase

        /** 正在取二维码。 */
        data object Preparing : Phase

        /** 码已经出来，等扫。[imageDataUrl] 为空时只画平台记号（平台没给图）。 */
        data class Waiting(val imageDataUrl: String?) : Phase

        /** 扫过了，等手机确认。 */
        data object Scanned : Phase

        /** 确认了，正在读账号。 */
        data object Reading : Phase

        data class SignedIn(val user: OnlineAuthUser) : Phase

        data class Failed(val message: String) : Phase
    }

    /** 有登录能力的平台；没有就是 null（界面据此不画入口）。 */
    private val providerId: String? = facade.providers()
        .firstOrNull { it.capabilities.auth }
        ?.id

    private val auth: OnlineAuthProvider? = providerId?.let(facade::auth)

    /** 平台显示名，窗口标题与按钮文案用。 */
    val providerName: String = facade.providers()
        .firstOrNull { it.capabilities.auth }
        ?.displayName
        ?: "在线音乐"

    private val _phase = MutableStateFlow<Phase>(Phase.Idle)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _user = MutableStateFlow<OnlineAuthUser?>(null)

    /** 已登录的账号；null = 游客。首页入口按它切形态。 */
    val user: StateFlow<OnlineAuthUser?> = _user.asStateFlow()

    /** 平台支持登录才画入口，否则整个功能不出现（不是画一个必然失败的按钮）。 */
    val available: Boolean = auth != null

    private var pollJob: Job? = null

    init {
        // 启动即恢复：登录态是持久化的，首页入口一开始就该是头像而不是「登录」。
        viewModelScope.launch {
            _user.value = runCatching { auth?.currentUser() }.getOrNull()
        }
    }

    /** 打开窗口：已登录就停在账号态，没登录才开始取码。 */
    fun open() {
        val signedIn = _user.value
        if (signedIn != null) {
            _phase.value = Phase.SignedIn(signedIn)
            return
        }
        requestCode()
    }

    /** 换一张码（过期、失败后重来都走这里）。 */
    fun refresh() {
        requestCode()
    }

    /** 关窗：停轮询，回到 Idle；登录态不动。 */
    fun dismiss() {
        pollJob?.cancel()
        pollJob = null
        if (_phase.value !is Phase.SignedIn) _phase.value = Phase.Idle
    }

    /** 退出登录。 */
    fun signOut() {
        pollJob?.cancel()
        pollJob = null
        viewModelScope.launch {
            runCatching { auth?.signOut() }
            _user.value = null
            _phase.value = Phase.Idle
        }
    }

    private fun requestCode() {
        val provider = auth
        if (provider == null) {
            _phase.value = Phase.Failed("当前平台不支持登录")
            return
        }
        pollJob?.cancel()
        _phase.value = Phase.Preparing
        pollJob = viewModelScope.launch {
            val ticket = try {
                provider.requestQrCode()
            } catch (error: OnlineProviderError) {
                _phase.value = Phase.Failed(error.message)
                return@launch
            } catch (error: Exception) {
                // 兜底文案不能只写「未知错误」：`NetworkOnMainThreadException` 这类异常
                // 的 message 就是 null，把类名带出来才查得动。
                _phase.value = Phase.Failed("获取二维码失败：${error.message ?: error.javaClass.simpleName}")
                return@launch
            }
            _phase.value = Phase.Waiting(ticket.imageDataUrl)
            poll(provider, ticket.key)
        }
    }

    /**
     * 每两秒问一次（`kugou.js` 的轮询节奏）。
     *
     * 网络抖动不立刻判死：sonnet 对「扫码之后的临时失败」容忍 3 次
     * （`qq-login-qr.js:56` 的 `TICKET_EXCHANGE_MAX_FAILURES`），否则过一次地铁就丢码。
     * 但连续失败到上限必须停 —— 一直转圈比报错更让人困惑。
     */
    private suspend fun poll(provider: OnlineAuthProvider, key: String) {
        var failures = 0
        while (currentCoroutineContext().isActive) {
            delay(POLL_INTERVAL_MS)
            val check = try {
                provider.checkQrCode(key)
            } catch (error: OnlineProviderError) {
                if (error.code == OnlineErrorCode.NETWORK || error.code == OnlineErrorCode.TIMEOUT) {
                    if (++failures >= MAX_POLL_FAILURES) {
                        _phase.value = Phase.Failed("网络不稳定，已停止等待，请刷新二维码")
                        return
                    }
                    continue
                }
                _phase.value = Phase.Failed(error.message)
                return
            } catch (error: Exception) {
                if (++failures >= MAX_POLL_FAILURES) {
                    _phase.value = Phase.Failed("网络不稳定，已停止等待，请刷新二维码")
                    return
                }
                continue
            }
            failures = 0
            when (check.phase) {
                OnlineQrPhase.EXPIRED -> {
                    _phase.value = Phase.Failed("二维码已过期，请刷新")
                    return
                }
                OnlineQrPhase.WAITING -> Unit
                OnlineQrPhase.SCANNED -> if (_phase.value !is Phase.Scanned) {
                    _phase.value = Phase.Scanned
                }
                OnlineQrPhase.CONFIRMED -> {
                    val user = check.user ?: return
                    _phase.value = Phase.Reading
                    // 让「正在读取账号」露一下脸：立刻切成成功的话，用户会怀疑是不是真读到了。
                    delay(READING_HOLD_MS)
                    _user.value = user
                    _phase.value = Phase.SignedIn(user)
                    return
                }
            }
        }
    }

    private companion object {
        /** 2000ms 轮询间隔。 */
        const val POLL_INTERVAL_MS = 2_000L

        /** 连续 3 次网络失败就停。 */
        const val MAX_POLL_FAILURES = 3

        /** 400ms「正在读取账号」停留。 */
        const val READING_HOLD_MS = 400L
    }
}
