package dev.folia.player.ui.feature.explore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.ExploreSection
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlayScope
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.RecentPlays
import dev.folia.domain.model.Track
import dev.folia.domain.model.PreferenceValue
import dev.folia.domain.model.RecommendationPreference
import dev.folia.domain.model.RecommendationPreferencesEditor
import dev.folia.domain.recommendation.ExploreTuning
import dev.folia.domain.recommendation.LocalRecommendationPreferences
import dev.folia.domain.repository.ListeningHistoryRepository
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.SettingsRepository
import dev.folia.player.ui.feature.online.ProviderOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ExploreUiState(
    val providers: List<ProviderOption> = emptyList(),
    val providerId: String? = null,
    val sections: List<ExploreSection> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val loadingMoreIds: Set<String> = emptySet(),
)

data class PreferencesUiState(
    val open: Boolean = false,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val fromPlatform: Boolean = false,
    val items: List<RecommendationPreference> = emptyList(),
    val note: String? = null,
    val message: String? = null,
)

/**
 * 探索页与推荐偏好。
 *
 * 数据流只有一条：**取一页 → 按本端偏好裁剪排序 → 交给界面**。偏好改变时重新取一页，
 * 而不是在已有内容上打补丁——平台推荐本来就是「这次给你这批」，重取比就地改更接近
 * 用户的预期（点「均衡」之后看到的是重新挑的一批，而不是同一批被截短）。
 */
@HiltViewModel
class ExploreViewModel @Inject constructor(
    private val online: OnlineMusicFacade,
    private val settings: SettingsRepository,
    private val history: ListeningHistoryRepository,
) : ViewModel() {

    private val settingsValues: StateFlow<Map<String, String>> = settings.values.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyMap(),
    )

    val tuning: StateFlow<LocalRecommendationPreferences.Tuning> =
        settingsValues.map(LocalRecommendationPreferences::tuning).stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            LocalRecommendationPreferences.tuning(emptyMap()),
        )

    private val _state = MutableStateFlow(ExploreUiState())
    val state: StateFlow<ExploreUiState> = _state.asStateFlow()

    private val _preferences = MutableStateFlow(PreferencesUiState())
    val preferences: StateFlow<PreferencesUiState> = _preferences.asStateFlow()

    /** 平台给的分区（不含本机自己的「最近播放 / 再听一次」）。 */
    private var platformSections: List<ExploreSection> = emptyList()

    /** 听歌档案快照：本机自己的分区直接由它算，不阻塞主线程。 */
    private val historyPlays = history.plays.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        emptyMap(),
    )

    init {
        reload()
        // 听歌档案变化（播完一首 / 删除记录）时，探索页自己的分区跟着刷新，不用整页重拉。
        viewModelScope.launch {
            history.plays.collect { refreshOwnSections() }
        }
    }

    /**
     * 本机自己的分区（对应 major `ownSections.ts`）：正在看的这个平台的「最近播放」（7 天内）
     * 与「再听一次」（30 天内听过不止一次，按收听权重排序）。本机没记过就整节不出现。
     */
    private fun ownSections(plays: Map<String, List<dev.folia.domain.model.PlayRecord>>, providerId: String): List<ExploreSection> {
        val now = System.currentTimeMillis()
        val offset = java.util.TimeZone.getDefault().getOffset(now).toLong()
        val scope = PlayScope.Online(providerId)
        val recent = RecentPlays.recentRecordsOf(plays, scope, now)
            .map { it.song }
            .distinctBy { it.id }
            .mapNotNull { it.toOnlineSong() }
        val replayed = RecentPlays.replayedOf(plays, scope, now, offset)
            .mapNotNull { it.toOnlineSong() }
        return buildList {
            if (recent.isNotEmpty()) add(ExploreSection("folia-recent-plays", "最近播放", recent.map { ExploreItem.Song(it) }))
            if (replayed.isNotEmpty()) add(ExploreSection("folia-play-again", "再听一次", replayed.map { ExploreItem.Song(it) }))
        }
    }

    private fun Track.toOnlineSong(): OnlineSong? {
        if (!id.startsWith("online:")) return null
        val rest = id.removePrefix("online:")
        val providerId = rest.substringBefore(':')
        val mediaId = rest.substringAfter(':', "")
        if (providerId.isBlank() || mediaId.isBlank()) return null
        return OnlineSong(
            id = mediaId,
            name = title,
            artists = listOf(OnlineArtist(name = artist)),
            // 专辑名可能为空（本地文件多数没有专辑标签），但 coverUrl 仍然是这首歌的封面
            album = if (album.isNotBlank() || !coverUrl.isNullOrBlank()) {
                OnlineAlbum(name = album, coverUrl = coverUrl)
            } else null,
            durationMs = durationMs,
            sourceRef = PlaybackSourceRef.Online(providerId = providerId, mediaId = mediaId),
        )
    }

    private fun refreshOwnSections() {
        val state = _state.value
        val providerId = state.providerId ?: return
        val merged = ownSections(historyPlays.value, providerId) + platformSections
        if (merged != state.sections) _state.value = state.copy(sections = merged)
    }

    /** 可选音源：有推荐能力且当前可用（已登录 / 已配置）。 */
    private fun providerOptions(): List<ProviderOption> = online.providers()
        .filter { it.recommendations != null && it.isReadyForUse }
        .map { ProviderOption(id = it.id, name = it.displayName) }

    fun selectProvider(providerId: String) {
        if (_state.value.providerId == providerId) return
        _state.value = _state.value.copy(providerId = providerId)
        reload()
    }

    fun reload() {
        val options = providerOptions()
        val providerId = _state.value.providerId?.takeIf { id -> options.any { it.id == id } }
            ?: options.firstOrNull()?.id
        if (providerId == null) {
            _state.value = ExploreUiState(
                providers = options,
                providerId = null,
                loading = false,
                error = "先登录一个在线音源，探索页才有内容",
            )
            return
        }
        _state.value = _state.value.copy(
            providers = options,
            providerId = providerId,
            loading = _state.value.sections.isEmpty(),
            refreshing = _state.value.sections.isNotEmpty(),
            error = null,
        )
        viewModelScope.launch {
            try {
                val page = online.exploreFeed(providerId, null)
                val tuned = ExploreTuning.apply(page, tuning.value)
                platformSections = tuned.sections
                _state.value = _state.value.copy(
                    sections = ownSections(historyPlays.value, providerId) + tuned.sections,
                    loading = false,
                    refreshing = false,
                    error = if (tuned.sections.isEmpty()) {
                        "这个音源这次没给出推荐，稍后再试或换一个音源"
                    } else {
                        null
                    },
                )
            } catch (error: OnlineProviderError) {
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    error = error.message,
                )
            } catch (error: Throwable) {
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    error = error.message ?: "加载推荐失败",
                )
            }
        }
    }

    fun loadMore(sectionId: String) {
        val current = _state.value
        val providerId = current.providerId ?: return
        val section = current.sections.firstOrNull { it.id == sectionId } ?: return
        val cursor = section.moreCursor ?: return
        if (sectionId in current.loadingMoreIds) return
        _state.value = current.copy(loadingMoreIds = current.loadingMoreIds + sectionId)
        viewModelScope.launch {
            val page = runCatching { online.exploreSectionItems(providerId, cursor) }.getOrNull()
            val merged = if (page == null) {
                current.sections
            } else {
                current.sections.map { existing ->
                    if (existing.id != sectionId) {
                        existing
                    } else {
                        existing.copy(
                            items = existing.items + page.items,
                            moreCursor = page.moreCursor,
                        )
                    }
                }
            }
            _state.value = _state.value.copy(
                sections = merged,
                loadingMoreIds = _state.value.loadingMoreIds - sectionId,
            )
        }
    }

    // ---------------------------------------------------------------------
    // 推荐偏好
    // ---------------------------------------------------------------------

    fun openPreferences() {
        _preferences.value = PreferencesUiState(open = true, loading = true)
        viewModelScope.launch { loadPreferences() }
    }

    fun closePreferences() {
        _preferences.value = _preferences.value.copy(open = false)
    }

    fun clearPreferenceMessage() {
        _preferences.value = _preferences.value.copy(message = null)
    }

    private suspend fun loadPreferences() {
        val providerId = _state.value.providerId
        val supportsPlatform = providerId != null &&
            online.capabilitiesOf(providerId)?.recommendationPreferences == true
        if (supportsPlatform) {
            val platform = runCatching { online.recommendationPreferences(providerId) }.getOrNull()
            if (platform != null && platform.items.isNotEmpty()) {
                _preferences.value = _preferences.value.copy(
                    loading = false,
                    fromPlatform = true,
                    items = RecommendationPreferencesEditor.sanitize(platform.items),
                    note = platform.note,
                )
                return
            }
        }
        _preferences.value = _preferences.value.copy(
            loading = false,
            fromPlatform = false,
            items = LocalRecommendationPreferences.preferences(settingsValues.value).items,
            note = LocalRecommendationPreferences.preferences(settingsValues.value).note,
        )
    }

    fun savePreferences(changes: Map<String, PreferenceValue>) {
        val current = _preferences.value
        if (current.saving || changes.isEmpty()) return
        _preferences.value = current.copy(saving = true, message = null)
        viewModelScope.launch {
            try {
                if (current.fromPlatform) {
                    val providerId = _state.value.providerId
                    val confirmed = providerId != null &&
                        online.saveRecommendationPreferences(providerId, changes)
                    _preferences.value = _preferences.value.copy(
                        saving = false,
                        items = RecommendationPreferencesEditor.apply(current.items, changes),
                        message = if (confirmed) "已保存到平台" else "平台没有确认写入，下次打开会以平台为准",
                    )
                } else {
                    val entries = LocalRecommendationPreferences.settingsOf(changes)
                    settings.setAll(entries)
                    _preferences.value = _preferences.value.copy(
                        saving = false,
                        items = RecommendationPreferencesEditor.apply(current.items, changes),
                        message = "已保存，正在按新口味重拉推荐",
                    )
                    // 偏好变了就重取一页：截断/排序只对「这一批」有意义，用户期待的是换一批。
                    reload()
                }
            } catch (error: Throwable) {
                _preferences.value = _preferences.value.copy(
                    saving = false,
                    message = error.message ?: "保存失败",
                )
            }
        }
    }

    fun resetPreferences() {
        val defaults = RecommendationPreferencesEditor.defaults(_preferences.value.items)
        savePreferences(defaults)
    }

    /** 播放一首探索条目里的歌（界面回调，仅做类型收敛）。 */
    fun songOf(item: ExploreItem): dev.folia.domain.model.OnlineSong? =
        (item as? ExploreItem.Song)?.song
}
