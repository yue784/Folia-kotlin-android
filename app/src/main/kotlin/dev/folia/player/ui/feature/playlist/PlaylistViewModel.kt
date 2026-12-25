package dev.folia.player.ui.feature.playlist

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.data.FoliaPlaylistFileStore
import dev.folia.data.FoliaPlaylistImporter
import dev.folia.domain.model.FoliaPlaylist
import dev.folia.domain.model.FoliaPlaylistEntry
import dev.folia.domain.model.FoliaPlaylistOrigin
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaylistEntryRef
import dev.folia.domain.model.onlineEntryOf
import dev.folia.domain.repository.FoliaPlaylistRepository
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.player.ui.feature.online.ProviderOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 「添加曲目」对话框里「在线」来源的状态。 */
data class OnlineSearchState(
    val providers: List<ProviderOption> = emptyList(),
    val providerId: String = "",
    val query: String = "",
    val results: List<OnlineSong> = emptyList(),
    val loading: Boolean = false,
    /** 已经搜过一次：用来区分「还没搜」和「搜了没结果」两种空态。 */
    val searched: Boolean = false,
    val error: String? = null,
)

/** 「从在线音源导入歌单」的状态。 */
data class OnlineImportState(
    val providers: List<ProviderOption> = emptyList(),
    val providerId: String = "",
    val playlists: List<OnlinePlaylist> = emptyList(),
    val loading: Boolean = false,
    /** 正在导入的那张平台歌单 id；非 null 时界面锁住其余行，防止连点建出两张。 */
    val importingId: String? = null,
    val error: String? = null,
)

/**
 * 歌单的唯一状态持有者。
 *
 * 列表（[summaries]）与详情（[detail]）分开：列表页不需要把每张歌单的条目读进内存，
 * 详情页只持有当前打开的那一张。所有写操作走仓储，写完后重新读详情——不在 ViewModel
 * 里维护一份「可能与数据库不一致」的副本。
 *
 * 在线能力（搜索加歌 / 导入平台歌单）也收在这里：歌单是**跨来源**的容器，
 * 本地曲库与在线音源只是它的两个进货口，不该各自长一个 ViewModel。
 */
@HiltViewModel
class PlaylistViewModel @Inject constructor(
    private val repository: FoliaPlaylistRepository,
    private val importer: FoliaPlaylistImporter,
    private val files: FoliaPlaylistFileStore,
    private val online: OnlineMusicFacade,
) : ViewModel() {

    val summaries: StateFlow<List<FoliaPlaylistSummary>> = repository.summaries.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    private val _detail = MutableStateFlow<FoliaPlaylist?>(null)
    val detail: StateFlow<FoliaPlaylist?> = _detail.asStateFlow()

    /** 最近一次 [open] / [refreshDetail] 读完的 id：区分「还在读」与「读完了但不存在 / 失败」。 */
    private val _detailLoadedId = MutableStateFlow<String?>(null)
    val detailLoadedId: StateFlow<String?> = _detailLoadedId.asStateFlow()

    private val _onlineSearch = MutableStateFlow(OnlineSearchState())
    val onlineSearch: StateFlow<OnlineSearchState> = _onlineSearch.asStateFlow()

    private val _onlineImport = MutableStateFlow(OnlineImportState())
    val onlineImport: StateFlow<OnlineImportState> = _onlineImport.asStateFlow()

    /** 一次性提示（导入结果、失败原因）。UI 消费后调用 [clearMessage]。 */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init {
        viewModelScope.launch { repository.ensureFavorite() }
    }

    fun open(id: String) {
        // 换歌单时先把上一张的清掉：否则读取期间界面（与定位应答）会拿着上一张的条目。
        if (_detail.value?.id != id) {
            _detail.value = null
            _detailLoadedId.value = null
        }
        viewModelScope.launch {
            _detail.value = runCatching { repository.playlist(id) }.getOrNull()
            _detailLoadedId.value = id
        }
    }

    fun closeDetail() {
        _detail.value = null
    }

    fun refreshDetail(id: String) {
        viewModelScope.launch {
            _detail.value = runCatching { repository.playlist(id) }.getOrNull()
            _detailLoadedId.value = id
        }
    }

    fun create(name: String, onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            val playlist = repository.create(name)
            _message.value = "已新建歌单「${playlist.name}」"
            onCreated(playlist.id)
        }
    }

    /**
     * 新建歌单并一次写入一批条目（把队列存为歌单、批量建歌单用）。
     *
     * 合并成一次提示：分两次调 create + addEntries 会连续弹「已新建」「已加入 N 首」两条 Toast，
     * 实际只是一个动作。写入失败仍保留空歌单（与 create 行为一致），提示带上错误。
     */
    fun createWithEntries(name: String, refs: List<PlaylistEntryRef>, onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            val playlist = repository.create(name)
            val result = if (refs.isEmpty()) null else runCatching { repository.addEntries(playlist.id, refs) }.getOrNull()
            _message.value = when {
                refs.isEmpty() -> "已新建歌单「${playlist.name}」"
                result == null -> "已新建歌单「${playlist.name}」，但写入曲目失败"
                result.added == 0 && result.duplicates > 0 -> "已新建歌单「${playlist.name}」，这些歌已经在歌单里了"
                result.duplicates > 0 -> "已存为歌单「${playlist.name}」，${result.added} 首（${result.duplicates} 首已在歌单里）"
                else -> "已存为歌单「${playlist.name}」，共 ${result.added} 首"
            }
            refreshIfOpen(playlist.id)
            onCreated(playlist.id)
        }
    }

    fun rename(id: String, name: String) {
        viewModelScope.launch {
            repository.rename(id, name)
            _detail.value = repository.playlist(id)
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            val deleted = repository.delete(id)
            _message.value = if (deleted) "歌单已删除" else "「我喜欢的音乐」不能删除"
            if (deleted) _detail.value = null
        }
    }

    // ---- 加入曲目（本地与在线共用一条链路）----

    /** 批量加入：本地曲目与在线曲目可以混在一次提交里。 */
    fun addEntries(playlistId: String, refs: List<PlaylistEntryRef>) {
        if (refs.isEmpty()) return
        viewModelScope.launch {
            val result = repository.addEntries(playlistId, refs)
            _message.value = when {
                result.added == 0 && result.duplicates > 0 -> "这些歌已经在歌单里了"
                result.duplicates > 0 -> "已加入 ${result.added} 首（${result.duplicates} 首已在歌单里）"
                else -> "已加入 ${result.added} 首"
            }
            refreshIfOpen(playlistId)
        }
    }

    /** 本地曲目加入歌单（搜索结果、集合页的「加入歌单」都走这里）。 */
    fun addLocalTracks(playlistId: String, trackIds: List<String>) {
        addEntries(playlistId, trackIds.map { PlaylistEntryRef.Local(it) })
    }

    /** 一条内容加入歌单：本地与在线共用入口，界面不必区分类型。 */
    fun add(playlistId: String, target: PlaylistAddTarget) {
        when (target) {
            is PlaylistAddTarget.Local -> addLocalTracks(playlistId, listOf(target.track.id))
            is PlaylistAddTarget.Online -> addOnlineSong(playlistId, target.song)
        }
    }

    /** 在线歌曲加入歌单：带显示快照，账号退出后仍能显示。 */
    fun addOnlineSong(playlistId: String, song: OnlineSong) {
        viewModelScope.launch {
            val result = repository.addEntries(playlistId, listOf(onlineEntryOf(song)))
            _message.value = if (result.added > 0) "已加入歌单" else "这首歌已经在歌单里了"
            refreshIfOpen(playlistId)
        }
    }

    fun removeEntry(playlistId: String, entryKey: String) {
        viewModelScope.launch {
            repository.removeEntry(playlistId, entryKey)
            refreshIfOpen(playlistId)
        }
    }

    /** 删除模式提交后的一次撤销 / 失败重试批次（PR #67 B16）。 */
    data class RemovalCommit(
        val playlistId: String,
        val entries: List<Pair<Int, PlaylistEntryRef>>,
        val failed: Boolean = false,
    )

    private val _removalCommit = MutableStateFlow<RemovalCommit?>(null)
    val removalCommit: StateFlow<RemovalCommit?> = _removalCommit.asStateFlow()

    fun dismissRemovalCommit() {
        _removalCommit.value = null
    }

    /** 按原位置把刚移出的条目插回（从后往前挪，保证结果顺序不变）。 */
    fun undoLastRemoval() {
        val commit = _removalCommit.value ?: return
        if (commit.failed) return
        _removalCommit.value = null
        viewModelScope.launch {
            val ordered = commit.entries.sortedBy { it.first }
            val startSize = repository.playlist(commit.playlistId)?.entryCount ?: 0
            val added = repository.addEntries(commit.playlistId, ordered.map { it.second })
            if (added.added > 0) {
                var current = startSize
                ordered.forEach { (index, _) ->
                    val target = index.coerceAtMost(current)
                    if (target < current) repository.moveEntry(commit.playlistId, current - 1, target)
                    current -= 1
                }
            }
            refreshIfOpen(commit.playlistId)
        }
    }

    /** 失败批次原样重试。 */
    fun retryLastRemoval(onDone: () -> Unit = {}) {
        val commit = _removalCommit.value?.takeIf { it.failed } ?: return@retryLastRemoval
        removeEntries(commit.playlistId, commit.entries.map { it.second.key }, onDone = onDone)
    }

    /**
     * 批量移出（bravais 删除模式退出时的一次提交）：按条目 key 逐个从歌单移除，全部落库后刷新详情并弹一次汇总提示。
     * [onDone] 在写入与刷新之后回调，供界面放开「提交中仍然隐藏」的那批条目（失败时会重新显示）。
     */
    fun removeEntries(playlistId: String, entryKeys: List<String>, onDone: () -> Unit = {}) {
        if (entryKeys.isEmpty()) {
            onDone()
            return
        }
        val keySet = entryKeys.toSet()
        val snapshot = _detail.value?.takeIf { it.id == playlistId }?.entries
            ?.mapIndexedNotNull { index, entry ->
                entry.takeIf { it.ref.key in keySet }?.let { index to it.ref }
            }.orEmpty()
        viewModelScope.launch {
            try {
                entryKeys.forEach { repository.removeEntry(playlistId, it) }
                _message.value = "已移出 ${entryKeys.size} 首"
                _removalCommit.value = RemovalCommit(playlistId, snapshot)
                refreshIfOpen(playlistId)
            } catch (t: Throwable) {
                _message.value = "移出失败，可重试"
                _removalCommit.value = RemovalCommit(playlistId, snapshot, failed = true)
            } finally {
                onDone()
            }
        }
    }

    fun moveEntry(playlistId: String, from: Int, to: Int) {
        viewModelScope.launch {
            repository.moveEntry(playlistId, from, to)
            refreshIfOpen(playlistId)
        }
    }

    // ---- 在线搜索（添加曲目用）----

    /** 打开「添加曲目」的在线来源：重读可用音源（设置里可能刚配好 Navidrome）。 */
    fun prepareOnlineSearch() {
        val providers = searchProviders()
        _onlineSearch.update { state ->
            state.copy(
                providers = providers,
                providerId = state.providerId.takeIf { id -> providers.any { it.id == id } }
                    ?: providers.firstOrNull()?.id.orEmpty(),
                error = null,
            )
        }
    }

    fun searchOnline(providerId: String, query: String) {
        val keyword = query.trim()
        _onlineSearch.update {
            it.copy(
                providerId = providerId,
                query = query,
                results = if (keyword.isEmpty()) emptyList() else it.results,
                searched = keyword.isNotEmpty(),
                loading = keyword.isNotEmpty(),
                error = null,
            )
        }
        if (keyword.isEmpty()) return
        viewModelScope.launch {
            runCatching { online.searchSongs(providerId, keyword) }
                .onSuccess { page ->
                    // 期间用户可能换了音源或改了关键词：只认最后一次请求的结果。
                    _onlineSearch.update { state ->
                        if (state.providerId == providerId && state.query == query) {
                            state.copy(results = page.items, loading = false)
                        } else {
                            state
                        }
                    }
                }
                .onFailure { error ->
                    _onlineSearch.update { state ->
                        if (state.providerId == providerId) {
                            state.copy(loading = false, error = error.readable())
                        } else {
                            state
                        }
                    }
                }
        }
    }

    // ---- 从在线音源导入平台歌单 ----

    /** 打开「在线导入」：重读能提供歌单的平台，并拉第一个平台的歌单。 */
    fun prepareOnlineImport() {
        val providers = libraryProviders()
        val current = _onlineImport.value.providerId
        val providerId = current.takeIf { id -> providers.any { it.id == id } }
            ?: providers.firstOrNull()?.id.orEmpty()
        _onlineImport.value = OnlineImportState(providers = providers, providerId = providerId)
        if (providerId.isNotEmpty()) loadOnlinePlaylists(providerId)
    }

    fun loadOnlinePlaylists(providerId: String) {
        _onlineImport.update {
            it.copy(providerId = providerId, loading = true, playlists = emptyList(), error = null)
        }
        viewModelScope.launch {
            runCatching { online.playlists(providerId) }
                .onSuccess { playlists ->
                    _onlineImport.update { state ->
                        if (state.providerId == providerId) {
                            state.copy(playlists = playlists, loading = false)
                        } else {
                            state
                        }
                    }
                }
                .onFailure { error ->
                    _onlineImport.update { state ->
                        if (state.providerId == providerId) {
                            state.copy(loading = false, error = error.readable())
                        } else {
                            state
                        }
                    }
                }
        }
    }

    /**
     * 把一张平台歌单转存成 Folia 私有歌单。
     *
     * 曲目一次性拉全（带上限）：转存的意义就是「以后不依赖平台还在不在」，
     * 存一半的歌单比不存更糟。超过上限时只存前 [ONLINE_IMPORT_LIMIT] 首，
     * 并在提示里说明，而不是静默截断。
     */
    fun importOnlinePlaylist(playlist: OnlinePlaylist, onImported: (String) -> Unit = {}) {
        if (_onlineImport.value.importingId != null) return
        _onlineImport.update { it.copy(importingId = playlist.id) }
        viewModelScope.launch {
            try {
                val songs = fetchAllSongs(playlist.providerId, playlist.id)
                if (songs.isEmpty()) {
                    _message.value = "「${playlist.name}」里没有可导入的歌曲"
                    return@launch
                }
                val now = System.currentTimeMillis()
                val draft = FoliaPlaylist(
                    id = "",
                    name = playlist.name,
                    createdAt = now,
                    updatedAt = now,
                    origin = FoliaPlaylistOrigin(
                        providerId = playlist.providerId,
                        collectionId = playlist.id,
                        name = playlist.name,
                        savedAt = now,
                    ),
                    entries = songs.map { FoliaPlaylistEntry(onlineEntryOf(it), now) },
                )
                val saved = repository.import(draft)
                _message.value = if (songs.size >= ONLINE_IMPORT_LIMIT) {
                    "已导入「${saved.name}」前 ${saved.entryCount} 首（平台歌单超过 ${ONLINE_IMPORT_LIMIT} 首上限）"
                } else {
                    "已导入「${saved.name}」，共 ${saved.entryCount} 首"
                }
                _detail.value = saved
                onImported(saved.id)
            } catch (error: Throwable) {
                _message.value = "导入失败：${error.readable()}"
            } finally {
                _onlineImport.update { it.copy(importingId = null) }
            }
        }
    }

    // ---- 本地文件导入 / 导出 ----

    fun importFrom(uri: Uri, fallbackName: String?) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val text = files.readText(uri)
                if (text == null) {
                    _message.value = "读不到这个文件"
                    return@launch
                }
                val name = fallbackName ?: files.displayNameOf(uri) ?: "导入的歌单"
                val outcome = importer.import(text, name)
                _message.value = when {
                    !outcome.recognized -> "认不出这个文件：支持 .folia / .m3u / .m3u8"
                    outcome.total == 0 -> "文件里没有可导入的歌曲"
                    outcome.unmatched > 0 -> "已导入 ${outcome.total} 首（${outcome.unmatched} 首没在曲库找到）"
                    else -> "已导入歌单「${outcome.playlist.name}」，共 ${outcome.total} 首"
                }
                if (outcome.recognized && outcome.playlist.id.isNotBlank()) {
                    _detail.value = outcome.playlist
                }
            } finally {
                _busy.value = false
            }
        }
    }

    fun exportTo(uri: Uri, playlist: FoliaPlaylist, format: FoliaPlaylistImporter.ExportFormat) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val ok = files.writeText(uri, importer.export(playlist, format))
                _message.value = if (ok) "已导出「${playlist.name}」" else "导出失败：这个位置不可写"
            } finally {
                _busy.value = false
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun searchProviders(): List<ProviderOption> = online.providers()
        .filter { it.capabilities.search && it.isReadyForUse }
        .map { ProviderOption(id = it.id, name = it.displayName) }

    private fun libraryProviders(): List<ProviderOption> = online.providers()
        .filter { it.library != null && it.isReadyForUse }
        .map { ProviderOption(id = it.id, name = it.displayName) }

    private suspend fun fetchAllSongs(providerId: String, playlistId: String): List<OnlineSong> {
        val songs = ArrayList<OnlineSong>()
        var offset = 0
        while (songs.size < ONLINE_IMPORT_LIMIT) {
            val page = online.playlistSongs(
                providerId = providerId,
                playlistId = playlistId,
                limit = ONLINE_IMPORT_PAGE,
                offset = offset,
            )
            songs += page.items
            if (!page.hasMore || page.items.isEmpty()) break
            offset = page.nextOffset
        }
        return songs.take(ONLINE_IMPORT_LIMIT)
    }

    private fun Throwable.readable(): String =
        message?.takeIf { it.isNotBlank() } ?: "网络或登录状态有问题"

    private suspend fun refreshIfOpen(playlistId: String) {
        if (_detail.value?.id == playlistId) {
            _detail.value = repository.playlist(playlistId)
        }
    }

    private companion object {
        /** 转存上限：几千首的歌单一次拉完会既慢又吃内存，2000 首足够日常使用。 */
        const val ONLINE_IMPORT_LIMIT = 2_000
        const val ONLINE_IMPORT_PAGE = 200
    }
}
