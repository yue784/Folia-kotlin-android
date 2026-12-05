package dev.folia.player.ui.state.suite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.library.SwitchLibrarySuite
import dev.folia.domain.model.DEFAULT_LIBRARY_SUITE_AVAILABLE
import dev.folia.domain.model.LIBRARY_SUITE_INITIAL_CHOICE
import dev.folia.domain.model.LibrarySessionKeys
import dev.folia.domain.model.LibrarySuiteId
import dev.folia.domain.model.LibrarySuiteIndex
import dev.folia.domain.repository.LibrarySuiteRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 资料库界面（suite）的唯一持有者。
 *
 * - 对外只暴露**生效 suite**（`resolveId` 之后），UI 不读存储原值（契约 B7）；
 * - 写只经 [SwitchLibrarySuite]，保证「不可用不写、画面不变不写、先 flush 再写」。
 *
 * 首页与设置页各自用 `hiltViewModel()` 取到的是同一个实例（同一 Activity 作用域），
 * 所以在设置页切换后，首页立即跟着换肤，不需要额外广播。
 */
@HiltViewModel
class LibrarySuiteViewModel @Inject constructor(
    repository: LibrarySuiteRepository,
) : ViewModel() {

    private val index = LibrarySuiteIndex(
        // 文本套件（TUI）已按产品决定移除：本端是触摸端，两套渲染器（网格 / bravais）即全集。
        available = DEFAULT_LIBRARY_SUITE_AVAILABLE,
        defaultSuite = LibrarySuiteId.GRID,
    )

    /** 设置页选项：默认 suite 在最前（grid），其余按构建顺序。 */
    val options: List<LibrarySuiteId> = index.available

    val active: StateFlow<LibrarySuiteId> = repository.selection
        .map(index::resolveId)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            // 首帧就用「初始选择」而不是默认 suite，避免 bravais 用户先看到一帧 grid。
            initialValue = index.resolveId(LIBRARY_SUITE_INITIAL_CHOICE),
        )

    /**
     * 切换编排（唯一入口）。flushSession / resetTransitions 目前为空：
     * 首页没有跨 suite 暂存的浏览会话，切换后由不同 surface 重组天然清掉旧转场；
     * stage / 集合层落地后在这两个 lambda 里接真实清理（契约 §7.1），调用方不变。
     */
    private val switcher = SwitchLibrarySuite(index = index, repository = repository)

    fun select(id: LibrarySuiteId) {
        viewModelScope.launch { switcher.switch(LibrarySessionKeys.HOME, id) }
    }
}
