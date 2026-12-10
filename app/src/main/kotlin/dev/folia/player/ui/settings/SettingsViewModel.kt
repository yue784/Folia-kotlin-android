package dev.folia.player.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.repository.SettingsRepository
import dev.folia.player.integration.RunLog
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 通用设置的唯一持有者（契约 19/23 号）：UI 只读 [values]、只经 [set] 写。
 * 值缺省时由渲染层按 [SettingsSpec.default] 解析，不在这里预填。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
) : ViewModel() {

    val values: StateFlow<Map<String, String>> = repo.values.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyMap(),
    )

    fun set(key: String, value: String) {
        // 运行日志是「开关即生效」的：不等 DataStore 回写，先切换内存缓冲，
        // 否则用户打开开关后马上复现问题，头几秒的事件会漏掉。
        if (key == ENABLE_RUN_LOG) RunLog.setEnabled(value == "true")
        viewModelScope.launch { repo.set(key, value) }
    }

    /** 批量写（配置码导入）：一次落盘，避免逐条写触发多次重组。 */
    fun setAll(entries: Map<String, String>) {
        entries[ENABLE_RUN_LOG]?.let { RunLog.setEnabled(it == "true") }
        viewModelScope.launch { repo.setAll(entries) }
    }

    private companion object {
        const val ENABLE_RUN_LOG = "enable_run_log"
    }
}
