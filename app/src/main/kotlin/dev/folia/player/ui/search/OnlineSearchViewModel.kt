package dev.folia.player.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineMusicProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 在线搜索的薄壳：只调 [OnlineMusicFacade]，不 import 任何具体平台。
 *
 * 搜索输入用 300ms 防抖 + 取消上一个任务：在线接口对每个按键都发一次请求，
 * 既慢又容易被限流（`rate-limited` 是契约里真实存在的错误码）。
 */
@HiltViewModel
class OnlineSearchViewModel @Inject constructor(
    private val facade: OnlineMusicFacade,
) : ViewModel() {

    data class UiState(
        val query: String = "",
        val loading: Boolean = false,
        val songs: List<OnlineSong> = emptyList(),
        val error: String? = null,
    )

    /** 已注册且支持搜索的平台；空 = 当前没有任何在线音源可用。 */
    val providers: List<OnlineMusicProvider> = facade.providers().filter { it.capabilities.search }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed == _state.value.query && searchJob?.isActive == true) return
        searchJob?.cancel()
        if (trimmed.isEmpty()) {
            _state.value = UiState()
            return
        }
        val provider = providers.firstOrNull()
        if (provider == null) {
            _state.value = UiState(query = trimmed, error = "没有可用的在线音源")
            return
        }
        _state.value = _state.value.copy(query = trimmed, loading = true, error = null)
        searchJob = viewModelScope.launch {
            delay(300)
            try {
                val page = facade.searchSongs(provider.id, trimmed, limit = 30, offset = 0)
                _state.value = UiState(query = trimmed, loading = false, songs = page.items)
            } catch (error: OnlineProviderError) {
                _state.value = UiState(query = trimmed, loading = false, error = error.message)
            } catch (error: Exception) {
                _state.value = UiState(
                    query = trimmed,
                    loading = false,
                    error = error.message ?: "在线搜索失败",
                )
            }
        }
    }
}
