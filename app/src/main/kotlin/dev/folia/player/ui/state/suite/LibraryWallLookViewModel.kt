package dev.folia.player.ui.state.suite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.model.LibraryWallSeamDirection
import dev.folia.domain.model.LibraryWallSeamStyle
import dev.folia.domain.repository.LibraryWallLookRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Bravais 墙面偏好的唯一持有者（对应 sonnet `useLibraryWallLookStore`）。
 *
 * 只有 bravais 相关界面可以注入它（契约 B1）；grid 侧不得读取这里的任何字段。
 * 状态落在 DataStore（B5：禁止 rememberSaveable），进程重建 / 配置变更后仍在。
 */
@HiltViewModel
class LibraryWallLookViewModel @Inject constructor(
    private val repository: LibraryWallLookRepository,
) : ViewModel() {

    val state: StateFlow<LibraryWallLookState> = repository.state.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryWallLookState(),
    )

    fun setLook(look: LibraryWallLook) = viewModelScope.launch { repository.setLook(look) }

    fun setWindowsPerBlock(count: Int) = viewModelScope.launch { repository.setWindowsPerBlock(count) }

    fun setCollectionStackEdges(enabled: Boolean) =
        viewModelScope.launch { repository.setCollectionStackEdges(enabled) }

    fun setSeamClear(enabled: Boolean) = viewModelScope.launch { repository.setSeamClear(enabled) }

    fun setSeamStyle(style: LibraryWallSeamStyle) = viewModelScope.launch { repository.setSeamStyle(style) }

    fun setSeamDirection(direction: LibraryWallSeamDirection) =
        viewModelScope.launch { repository.setSeamDirection(direction) }

    fun setHomeFinite(enabled: Boolean) = viewModelScope.launch { repository.setHomeFinite(enabled) }

    fun setHomeWideSeam(enabled: Boolean) = viewModelScope.launch { repository.setHomeWideSeam(enabled) }

    fun setCollectionTilt(enabled: Boolean) = viewModelScope.launch { repository.setCollectionTilt(enabled) }

    fun setBackdropLyrics(enabled: Boolean) = viewModelScope.launch { repository.setBackdropLyrics(enabled) }

    fun setBackdropBlur(enabled: Boolean) = viewModelScope.launch { repository.setBackdropBlur(enabled) }
}
