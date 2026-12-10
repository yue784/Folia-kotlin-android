package dev.folia.player.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.data.online.lx.LxSource
import dev.folia.data.online.lx.LxSourceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

/**
 * 「洛雪音源」设置页的状态。
 *
 * 导入是一个**会失败的操作**（网址 404、脚本不是音源、脚本要的接口不可达），
 * 所以这里把「正在导入」与「上一次的结果」都留在状态里，界面能逐条说清楚，
 * 而不是点完按钮什么也不发生。
 */
@HiltViewModel
class LxSourceViewModel @Inject constructor(
    private val manager: LxSourceManager,
) : ViewModel() {

    val sources: StateFlow<List<LxSource>> = manager.sources.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<Message?>(null)
    val message: StateFlow<Message?> = _message.asStateFlow()

    data class Message(val text: String, val isError: Boolean)

    /** 从网址导入：先下载，再交给管理器解析 + 试跑。 */
    fun importFromUrl(url: String) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            _message.value = Message("请输入以 http(s):// 开头的音源网址", true)
            return
        }
        runImport { download(trimmed) to trimmed }
    }

    /** 粘贴脚本 / 从文件读到的文本：不再区分来源，直接导入。 */
    fun importFromText(text: String, sourceUrl: String? = null) {
        if (text.isBlank()) {
            _message.value = Message("内容是空的", true)
            return
        }
        runImport { text to sourceUrl }
    }

    fun retry(id: String) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            val result = manager.retry(id)
            _busy.value = false
            _message.value = if (result.ok) {
                Message("「${result.source?.name}」已加载", false)
            } else {
                Message(result.error ?: "加载失败", true)
            }
        }
    }

    fun remove(id: String) {
        viewModelScope.launch { manager.remove(id) }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { manager.setEnabled(id, enabled) }
    }

    /** 界面侧自己发现的问题（比如选中的文件读不出来）：走同一条提示通道，不新增一个横幅。 */
    fun reportProblem(text: String) {
        _message.value = Message(text, true)
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun runImport(load: suspend () -> Pair<String, String?>) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            val result = runCatching {
                val (raw, origin) = load()
                manager.importSource(raw, origin)
            }
            _busy.value = false
            _message.value = result.fold(
                onSuccess = { imported ->
                    if (imported.ok) {
                        Message("已导入「${imported.source?.name}」", false)
                    } else {
                        Message(imported.error ?: "导入失败", true)
                    }
                },
                onFailure = { Message(it.message ?: "导入失败", true) },
            )
        }
    }

    /** 下载脚本：音源站点多数是静态文件，不跟随无限重定向，也限制体积。 */
    private suspend fun download(url: String): String = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Folia/1.0 (Android)")
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IllegalStateException("下载失败：HTTP $status")
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.size > 4 * 1024 * 1024) throw IllegalStateException("脚本超过 4 MB，不像是音源")
            String(bytes, Charsets.UTF_8)
        } finally {
            connection?.disconnect()
        }
    }
}
