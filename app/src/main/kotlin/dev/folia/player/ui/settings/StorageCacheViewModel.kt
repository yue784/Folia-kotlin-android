package dev.folia.player.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.repository.AudioCacheStats
import dev.folia.domain.repository.OnlineAudioCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 设置 · 存储页的在线缓存子状态。
 *
 * 统计与清理都走 [OnlineAudioCache] 的读侧契约，不知道密文格式、密钥与目录结构；
 * 真正的删除在 data 层，和播放路径共用同一个缓存实例（见 AppModule 的注释）。
 */
@HiltViewModel
class StorageCacheViewModel @Inject constructor(
    private val cache: OnlineAudioCache,
) : ViewModel() {

    /** null = 还没统计出来，UI 显示「统计中…」而不是假的 0。 */
    private val _stats = MutableStateFlow<AudioCacheStats?>(null)
    val stats: StateFlow<AudioCacheStats?> = _stats.asStateFlow()

    private val _clearing = MutableStateFlow(false)
    val clearing: StateFlow<Boolean> = _clearing.asStateFlow()

    /** 上一次清理前的占用：用于「已清除 N 首 · 释放 X」的提示。 */
    private val _lastCleared = MutableStateFlow<AudioCacheStats?>(null)
    val lastCleared: StateFlow<AudioCacheStats?> = _lastCleared.asStateFlow()

    /** 每次进入存储页都重算一次：用户可能刚听了几首，退回设置时数字应当是新的。 */
    fun refresh() {
        viewModelScope.launch {
            runCatching { cache.stats() }.onSuccess { _stats.value = it }
        }
    }

    fun clear() {
        if (_clearing.value) return
        viewModelScope.launch {
            _clearing.value = true
            try {
                val before = _stats.value
                _stats.value = cache.clear()
                _lastCleared.value = before
            } finally {
                _clearing.value = false
            }
        }
    }
}
