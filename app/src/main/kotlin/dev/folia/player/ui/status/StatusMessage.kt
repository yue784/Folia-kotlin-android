package dev.folia.player.ui.status

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateListOf

/**
 * 全局状态提示（对齐 major `useStatusMessageStore.ts` + `StatusToast.tsx`）。
 *
 * 「定位正在播放」的失败原因（没有来源 / 这里没有 / 列表未读完）走这里：任何屏幕、任何
 * 形态（网格 / 墙面 / 海报 / 电台 / 播放页面板）都用同一条提示通道，不各自长一行本地文案。
 * 单一 toast 栈、最多 [MAX_TOASTS] 条；同类型同文本原位替换并刷新计时（revision++）。
 *
 * 提示的计时 / 进度环由 [StatusToastHost] 里的条目自己驱动，到点调用 [dismiss]。
 * 纯 UI 状态，不落盘；进程活着期间有效（与 major 的 store 一致）。
 */
enum class StatusMessageType { INFO, SUCCESS, ERROR, LOADING }

@Immutable
data class StatusMessage(
    val type: StatusMessageType = StatusMessageType.INFO,
    val text: String,
    val subtitle: String? = null,
    val durationMs: Int = DEFAULT_DURATION_MS,
) {
    companion object {
        const val DEFAULT_DURATION_MS = 3000
    }
}

@Immutable
data class StatusToastEntry(
    val key: Long,
    val message: StatusMessage,
    /** 原位替换时递增，驱动条目重新开始计时（key 不变，不重建）。 */
    val revision: Int = 0,
)

object StatusMessages {
    /** 与 major `MAX_TOASTS` 一致：超过 5 条丢最旧的。 */
    const val MAX_TOASTS = 5

    private val _toasts = mutableStateListOf<StatusToastEntry>()

    /** 最新在前（堆叠时最上面是最新一条），Compose 直接读这个列表。 */
    val toasts: List<StatusToastEntry> get() = _toasts

    private var nextId = 0L

    /** 对齐 major `setStatusMessage`：null = 全部清掉。 */
    fun set(message: StatusMessage?) {
        if (message == null) {
            _toasts.clear()
            return
        }
        val existing = _toasts.indexOfFirst {
            it.message.type == message.type &&
                it.message.text == message.text &&
                it.message.subtitle == message.subtitle
        }
        if (existing >= 0) {
            val prev = _toasts[existing]
            _toasts[existing] = prev.copy(message = message, revision = prev.revision + 1)
            return
        }
        nextId += 1
        _toasts.add(0, StatusToastEntry(key = nextId, message = message))
        while (_toasts.size > MAX_TOASTS) _toasts.removeAt(_toasts.lastIndex)
    }

    fun show(
        text: String,
        type: StatusMessageType = StatusMessageType.INFO,
        subtitle: String? = null,
        durationMs: Int = StatusMessage.DEFAULT_DURATION_MS,
    ) {
        set(StatusMessage(type = type, text = text, subtitle = subtitle, durationMs = durationMs))
    }

    /** 条目倒计时结束或用户点关闭。 */
    fun dismiss(key: Long) {
        val index = _toasts.indexOfFirst { it.key == key }
        if (index >= 0) _toasts.removeAt(index)
    }

    fun clear() {
        _toasts.clear()
    }
}
