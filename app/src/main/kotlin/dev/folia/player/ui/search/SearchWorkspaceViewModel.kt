package dev.folia.player.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.search.SearchHistory
import dev.folia.domain.search.SearchMerge
import dev.folia.domain.model.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 搜索工作区的唯一状态持有者（契约 07 §1–§2，对齐 sonnet `useSearchNavigationStore`）。
 *
 * 三件事收在这里，UI 只读 [state]：
 * 1. **来源 × 种类** 两排页签的选择（来源 = 全部 / 各在线平台 / 本地）；
 * 2. **执行**：本地同步过滤，在线走 [OnlineMusicFacade]；「全部」是多平台并发 + 结果穿插；
 * 3. **历史**：跨会话持久化（键 `search_history`），每次提交都记，规则在 [SearchHistory]。
 *
 * 种类目前只有「单曲」：`ProviderCapabilities` 里没有声明专辑/歌单检索能力的平台，
 * 画出一排点了没结果的页签等于骗人。等平台侧补上能力位，这里只需往 [kindsOf] 加分支。
 */
@HiltViewModel
class SearchWorkspaceViewModel @Inject constructor(
    private val facade: OnlineMusicFacade,
    private val settings: SettingsRepository,
) : ViewModel() {

    enum class Kind(val id: String, val label: String) {
        SONG("song", "单曲"),
    }

    data class Source(val id: String, val label: String, val isLocal: Boolean = false)

    data class ProviderState(
        val items: List<OnlineSong> = emptyList(),
        val hasMore: Boolean = false,
        val nextOffset: Int = 0,
        val loading: Boolean = false,
        val error: String? = null,
    )

    data class UiState(
        val query: String = "",
        val sourceId: String = SOURCE_ALL,
        val kind: Kind = Kind.SONG,
        val local: List<Track> = emptyList(),
        val online: List<OnlineSong> = emptyList(),
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
        val hasMore: Boolean = false,
        val error: String? = null,
    ) {
        val isEmpty: Boolean get() = local.isEmpty() && online.isEmpty()
    }

    private fun readyProviders(): List<OnlineMusicProvider> =
        facade.providers().filter { it.capabilities.search && it.isReadyForUse }

    /**
     * 已注册且**现在**能用的平台（注册顺序即展示顺序）。
     *
     * Navidrome 没配置服务器时 `isReadyForUse` 为假，不出现在来源页签里（点进去必然失败）。
     * 配置可能在 App 运行中被改（设置页），所以每次进搜索页都 [refreshSources] 重读一次。
     */
    var providers: List<OnlineMusicProvider> = readyProviders()
        private set

    private fun buildSources(list: List<OnlineMusicProvider>): List<Source> = buildList {
        // 来源页签：全部 → 各平台 → 本地（对齐 `searchSources.ts:25-48` 的排序规则）。
        add(Source(SOURCE_ALL, "全部"))
        list.forEach { add(Source(it.id, it.displayName)) }
        add(Source(SOURCE_LOCAL, "本地", isLocal = true))
    }

    private val _sources = MutableStateFlow(buildSources(providers))
    val sources: StateFlow<List<Source>> = _sources.asStateFlow()

    /** 重新读平台清单（设置页刚配好 Navidrome 时，回到搜索页就能看到它）。 */
    fun refreshSources() {
        val next = readyProviders()
        if (next.map { it.id } == providers.map { it.id }) return
        providers = next
        val rebuilt = buildSources(next)
        _sources.value = rebuilt
        // 当前来源没了就回「全部」，不让界面停在一个不存在的来源上。
        if (rebuilt.none { it.id == _state.value.sourceId }) {
            _state.value = _state.value.copy(sourceId = SOURCE_ALL)
        }
    }

    /** 当前来源可用的种类；≤1 时 UI 不画第二排（sonnet `SearchTabs.tsx:73-94`）。 */
    fun kindsOf(sourceId: String): List<Kind> = when (sourceId) {
        SOURCE_LOCAL -> listOf(Kind.SONG)
        else -> listOf(Kind.SONG)
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** 历史从设置存储里来（同一份键，任何入口写入都会回灌）。 */
    val history: StateFlow<List<String>> = settings.values
        .map { SearchHistory.decode(it[KEY_HISTORY]) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var searchJob: Job? = null
    /** 每个平台的当前一页（「全部」时多桶，单平台时只有一桶）。 */
    private var buckets: Map<String, ProviderState> = emptyMap()
    private var currentTracks: List<Track> = emptyList()

    fun setSource(sourceId: String) {
        if (_state.value.sourceId == sourceId) return
        _state.value = _state.value.copy(sourceId = sourceId, kind = Kind.SONG)
        rerun()
    }

    fun setKind(kind: Kind) {
        if (_state.value.kind == kind) return
        _state.value = _state.value.copy(kind = kind)
        rerun()
    }

    /** 输入框变化（UI 已做防抖，这里再防 300ms，避免连打时把平台打到限流）。 */
    fun onQueryChange(raw: String, tracks: List<Track>) {
        currentTracks = tracks
        if (raw.trim() == _state.value.query && searchJob?.isActive == true) return
        searchJob?.cancel()
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            buckets = emptyMap()
            _state.value = _state.value.copy(
                query = "",
                local = emptyList(),
                online = emptyList(),
                loading = false,
                loadingMore = false,
                hasMore = false,
                error = null,
            )
            return
        }
        _state.value = _state.value.copy(query = trimmed)
        searchJob = viewModelScope.launch {
            delay(DEBOUNCE_MS)
            runSearch(trimmed)
        }
    }

    /** 提交搜索（回车 / 点历史）：立即执行，并记入历史。 */
    fun submit(raw: String, tracks: List<Track>) {
        currentTracks = tracks
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        searchJob?.cancel()
        val withHistory = SearchHistory.withQuery(history.value, trimmed)
        if (withHistory != history.value) {
            viewModelScope.launch { settings.set(KEY_HISTORY, SearchHistory.encode(withHistory)) }
        }
        _state.value = _state.value.copy(query = trimmed)
        searchJob = viewModelScope.launch { runSearch(trimmed) }
    }

    fun removeHistory(query: String) {
        viewModelScope.launch {
            settings.set(KEY_HISTORY, SearchHistory.encode(SearchHistory.withoutQuery(history.value, query)))
        }
    }

    fun clearHistory() {
        viewModelScope.launch { settings.set(KEY_HISTORY, null) }
    }

    /** 翻下一页：单来源翻那一家，「全部」把还有下一页的平台一起翻。 */
    fun loadMore() {
        val current = _state.value
        if (current.query.isBlank() || current.loadingMore || !current.hasMore) return
        val targets = activeProviderIds(current.sourceId).filter { buckets[it]?.hasMore == true }
        if (targets.isEmpty()) return
        _state.value = current.copy(loadingMore = true, error = null)
        viewModelScope.launch {
            targets.map { providerId ->
                async { fetchPage(providerId, current.query, buckets[providerId]!!.nextOffset) }
            }.awaitAll()
            publish()
            _state.value = _state.value.copy(loadingMore = false)
        }
    }

    private fun rerun() {
        val current = _state.value
        if (current.query.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch { runSearch(current.query) }
    }

    private suspend fun runSearch(query: String) {
        val sourceId = _state.value.sourceId
        buckets = emptyMap()
        val local = if (sourceId == SOURCE_ALL || sourceId == SOURCE_LOCAL) filterLocal(currentTracks, query) else emptyList()
        _state.value = _state.value.copy(
            local = local,
            online = emptyList(),
            loading = sourceId != SOURCE_LOCAL,
            loadingMore = false,
            hasMore = false,
            error = null,
        )
        if (sourceId == SOURCE_LOCAL) return

        val ids = activeProviderIds(sourceId)
        if (ids.isEmpty()) {
            _state.value = _state.value.copy(loading = false, error = "没有可用的在线音源")
            return
        }
        // 并发 4（对齐 useSearchNavigationStore.ts:307）：平台多一点也不会把请求挤成一串。
        coroutineScope {
            ids.chunked(MAX_CONCURRENCY).forEach { chunk ->
                chunk.map { providerId ->
                    async { fetchPage(providerId, query, 0) }
                }.awaitAll()
                publish()
            }
        }
        _state.value = _state.value.copy(loading = false)
    }

    private suspend fun fetchPage(providerId: String, query: String, offset: Int) {
        buckets = buckets + (providerId to (buckets[providerId] ?: ProviderState()).copy(loading = true))
        runCatching {
            facade.searchSongs(providerId, query, limit = PAGE_SIZE, offset = offset)
        }.onSuccess { page ->
            val prior = buckets[providerId]?.items ?: emptyList()
            buckets = buckets + (
                providerId to ProviderState(
                    items = if (offset == 0) page.items else prior + page.items,
                    hasMore = page.hasMore,
                    nextOffset = page.nextOffset,
                    loading = false,
                    error = null,
                )
                )
        }.onFailure { error ->
            buckets = buckets + (
                providerId to (buckets[providerId] ?: ProviderState()).copy(
                    loading = false,
                    error = (error as? OnlineProviderError)?.message ?: error.message ?: "在线搜索失败",
                )
                )
        }
    }

    /** 把桶合并进状态：单平台原序，「全部」按 index 轮流穿插 + 同名同艺人去重。 */
    private fun publish() {
        val sourceId = _state.value.sourceId
        val ids = activeProviderIds(sourceId)
        val online = SearchMerge.interleave(
            buckets = ids.map { buckets[it]?.items.orEmpty() },
            keyOf = { SearchMerge.songKey(it.name, it.artistText) },
        )
        val errors = ids.mapNotNull { buckets[it]?.error }.distinct()
        _state.value = _state.value.copy(
            online = online,
            hasMore = ids.any { buckets[it]?.hasMore == true },
            error = errors.firstOrNull(),
        )
    }

    private fun activeProviderIds(sourceId: String): List<String> = when (sourceId) {
        SOURCE_ALL -> providers.map { it.id }
        SOURCE_LOCAL -> emptyList()
        else -> listOfNotNull(providers.firstOrNull { it.id == sourceId }?.id)
    }

    /** 本地三字段过滤（与 sonnet `:183-207` 一致：歌名 / 歌手 / 专辑）。 */
    private fun filterLocal(tracks: List<Track>, query: String): List<Track> = tracks.filter {
        it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)
    }

    companion object {
        const val SOURCE_ALL = "all"
        const val SOURCE_LOCAL = "local"
        private const val KEY_HISTORY = "search_history"
        private const val DEBOUNCE_MS = 300L
        private const val PAGE_SIZE = 30
        private const val MAX_CONCURRENCY = 4
    }
}
