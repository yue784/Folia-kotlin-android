package dev.folia.player.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.HudProjection
import dev.folia.domain.repository.HudProjectionRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * HUD 投影的唯一持有者（对齐 sonnet `services/hdrProjection.ts`）。
 *
 * 三个量必须分清：
 *  - [enabled]：已生效并落盘（关掉立即为 false）；
 *  - [remaining]：这一次开启的倒计时剩余秒数（0 = 没在数）；
 *  - [active]：画面此刻是否应当镜像 / 横屏 / 最亮 —— 等于"已生效 或 正在倒数"。
 *
 * 倒计时只有一份：面板关掉再打开、旋屏导致重组，读到的都是同一个剩余秒数；
 * 取消也取消的是同一个。ViewModel 随 Activity 作用域存活，所以关面板不会打断它。
 */
@HiltViewModel
class HudProjectionViewModel @Inject constructor(
    private val repo: HudProjectionRepository,
) : ViewModel() {

    val enabled: StateFlow<Boolean> = repo.enabled.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    private val _remaining = MutableStateFlow(0)

    /** 倒计时剩余秒数；0 = 没在倒计时。 */
    val remaining: StateFlow<Int> = _remaining.asStateFlow()

    /** 画面此刻是否该镜像 / 横屏 / 最亮：已生效或正在倒数。 */
    val active: StateFlow<Boolean> = combine(enabled, remaining) { on, left ->
        on || left > 0
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    private var countdown: Job? = null

    /**
     * 打开：先数 [HudProjection.COUNTDOWN_SECONDS] 秒再落盘生效。
     * 已在倒数时重复调用不改剩余秒数（与 sonnet 的单份倒计时一致）。
     */
    fun requestOn() {
        if (enabled.value || countdown?.isActive == true) return
        _remaining.value = HudProjection.COUNTDOWN_SECONDS
        countdown = viewModelScope.launch {
            while (_remaining.value > 0) {
                delay(1_000L)
                _remaining.value -= 1
            }
            repo.setEnabled(true)
        }
    }

    /** 关掉：立刻生效，不倒数（屏幕已经很亮、画面还是反的，等待没有意义）。 */
    fun requestOff() {
        countdown?.cancel()
        countdown = null
        _remaining.value = 0
        viewModelScope.launch { repo.setEnabled(false) }
    }

    /** 倒计时里的「取消」：不落盘，直接中止。 */
    fun cancelCountdown() = requestOff()

    fun toggle(on: Boolean) {
        if (on) requestOn() else requestOff()
    }
}
