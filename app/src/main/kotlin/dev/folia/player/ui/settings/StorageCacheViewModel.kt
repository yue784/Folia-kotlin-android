package dev.folia.player.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.analysis.FeatureCacheAdmin
import dev.folia.domain.analysis.FeatureCacheStats
import dev.folia.domain.repository.AudioCacheStats
import dev.folia.domain.repository.OnlineAudioCache
import dev.folia.domain.repository.PlayerController
import dev.folia.player.analysis.CacheAnalysisCoordinator
import dev.folia.player.analysis.ForegroundAnalysis
import dev.folia.player.analysis.ForegroundAnalysisState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 设置 · 存储页的两类缓存状态：在线音频（密文文件）与音轨分析（特征库）。
 *
 * 两者刻意分开：音频缓存是「值钱的下载结果」，清了要重新走网络；
 * 分析结果是「可重算的派生数据」，清了只是过渡暂时退化。文案与确认语气都不同，
 * 不能合并成一个「清除缓存」——那会让用户以为清掉的是歌。
 */
@HiltViewModel
class StorageCacheViewModel @Inject constructor(
    private val cache: OnlineAudioCache,
    private val featureAdmin: FeatureCacheAdmin,
    private val player: PlayerController,
    private val analysisCoordinator: CacheAnalysisCoordinator,
    private val foregroundAnalysis: ForegroundAnalysis,
) : ViewModel() {

    /** null = 还没统计出来，UI 显示「统计中…」而不是假的 0。 */
    private val _stats = MutableStateFlow<AudioCacheStats?>(null)
    val stats: StateFlow<AudioCacheStats?> = _stats.asStateFlow()

    private val _clearing = MutableStateFlow(false)
    val clearing: StateFlow<Boolean> = _clearing.asStateFlow()

    /** 上一次清理前的占用：用于「已清除 N 首 · 释放 X」的提示。 */
    private val _lastCleared = MutableStateFlow<AudioCacheStats?>(null)
    val lastCleared: StateFlow<AudioCacheStats?> = _lastCleared.asStateFlow()

    private val _featureStats = MutableStateFlow<FeatureCacheStats?>(null)
    val featureStats: StateFlow<FeatureCacheStats?> = _featureStats.asStateFlow()

    private val _featureClearing = MutableStateFlow(false)
    val featureClearing: StateFlow<Boolean> = _featureClearing.asStateFlow()

    private val _featureCleared = MutableStateFlow<FeatureCacheStats?>(null)
    val featureCleared: StateFlow<FeatureCacheStats?> = _featureCleared.asStateFlow()

    /** 进程内即时分析（轻量 + 节拍）的实时进度，让「到底有没有在跑」一眼可见。 */
    val analysisState: StateFlow<ForegroundAnalysisState> = foregroundAnalysis.state

    init {
        // 分析每完成一首就顺手刷新统计：用户点完「立即分析」后，数字应当自己往上走，
        // 而不是停在「暂无」让人以为按钮没反应。
        viewModelScope.launch {
            foregroundAnalysis.state.collect { state ->
                if (!state.running && state.done > 0) {
                    runCatching { featureAdmin.stats() }.onSuccess { _featureStats.value = it }
                }
            }
        }
    }

    /** 用户主动触发：不等 WorkManager 的后台时机，立刻分析所有已缓存曲目。 */
    fun analyzeNow() {
        foregroundAnalysis.analyzeAllCached()
    }

    /** 每次进入存储页都重算一次：用户可能刚听了几首，退回设置时数字应当是新的。 */
    fun refresh() {
        viewModelScope.launch {
            runCatching { cache.stats() }.onSuccess { _stats.value = it }
            runCatching { featureAdmin.stats() }.onSuccess { _featureStats.value = it }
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

    /**
     * 清空音轨分析数据。
     *
     * 四步的顺序不能换：先让 admin 取消任务并删表，再通知播放器丢弃内存索引，
     * 然后重排分析任务（否则已缓存的歌在本次运行里永远不会再被分析），
     * 最后重读统计。反过来做，删除前播放器会把刚清空的值又预取回内存。
     */
    fun clearFeatures() {
        if (_featureClearing.value) return
        viewModelScope.launch {
            _featureClearing.value = true
            try {
                val before = runCatching { featureAdmin.clearAll() }.getOrNull()
                player.onAnalysisCacheCleared()
                analysisCoordinator.rescan()
                _featureCleared.value = before
                runCatching { featureAdmin.stats() }.onSuccess { _featureStats.value = it }
            } finally {
                _featureClearing.value = false
            }
        }
    }
}
