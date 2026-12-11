package dev.folia.player.ui.settings

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val values: StateFlow<Map<String, String>> = repo.values.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyMap(),
    )

    fun set(key: String, value: String) {
        // 动作项不落盘：点一下就去跳转，写进 DataStore 只会留下一条永远用不上的键。
        if (key == ACTION_OPEN_LITE) {
            openLite()
            return
        }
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

    /**
     * 互跳：Folia → Lite。没装就静默忽略（按钮只在联动开关打开时出现，
     * 但「开着开关又卸载了 Lite」这种情况不该崩）。
     */
    private fun openLite() {
        val intent = context.packageManager.getLaunchIntentForPackage(LITE_PACKAGE)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return
        runCatching { context.startActivity(intent) }
    }

    private companion object {
        const val ENABLE_RUN_LOG = "enable_run_log"
        const val ACTION_OPEN_LITE = "open_lite_app"
        const val LITE_PACKAGE = "folia.maimai.cn"
    }
}
