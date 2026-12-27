package dev.folia.player.state.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.folia.domain.model.FoliaPlaylistSummary
import dev.folia.domain.model.Track
import dev.folia.player.integration.CoverLoader
import dev.folia.player.integration.LibraryCatalog
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.FoliaPlaylistRepository
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.search.SearchHistory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 首页状态持有者：曲库快照 + 歌单 → 卡片分组。
 * 只发派生状态；播放动作仍走 [dev.folia.player.ui.PlayerViewModel]（共享一个 PlayerController）。
 */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val catalog: LibraryCatalog,
    playlistRepository: FoliaPlaylistRepository,
    private val coverLoader: CoverLoader,
    /** 歌单墙要问各平台「你有哪些歌单」；平台未登录时各自返回空表。 */
    private val online: OnlineMusicFacade,
    /**
     * 三个平台的登录态。
     *
     * 只用来「感知登录/登出」：歌单接口全在数据层，这里不需要它们的凭据。
     * 没有它的话，登录完成后墙仍旧是空的——`init` 只在首次挂载时跑一次，
     * 而登录发生在同一进程的稍后。
     */
    private val neteaseSession: dev.folia.data.online.NeteaseSessionStore,
    private val kugouAccount: dev.folia.data.online.KugouAccountStore,
    private val qqSession: dev.folia.data.online.QqSessionStore,
    /** 飞牛登录后它的曲库才在墙上出现：登录 / 登出也要触发一次重拉。 */
    private val feiniuSessions: dev.folia.data.online.FeiniuSessionStore,
    /**
     * 洛雪是否装了音源。
     *
     * 它同时决定两件事：洛雪在歌单墙 / 推荐页出不出现，以及「刚导入一份音源」之后
     * 首页要不要立刻重拉——不重拉就得重启才看得到自己刚装的东西。
     */
    private val lxSources: dev.folia.data.online.lx.LxSourceManager,
    /** 首页目录的隐藏项用 SharedPreferences 落盘（见 [HomeHiddenStore]）。 */
    @ApplicationContext context: Context,
    /** 搜索历史（与搜索页 / 命令面板同一份 `search_history`）与首页上次所在页签（仅本机状态）。 */
    private val settings: SettingsRepository,
) : ViewModel() {

    val tracks: StateFlow<List<Track>> = catalog.tracks
    val scanning: StateFlow<Boolean> = catalog.scanning

    private val hiddenStore = HomeHiddenStore(context)

    /** 首页目录的隐藏项（作用域 → 卡片 id 集合）；浏览 / 管理隐藏 / 只看隐藏都读这一份。 */
    val hiddenByScope: StateFlow<Map<String, Set<String>>> = hiddenStore.hiddenByScope

    /**
     * 搜索历史：与搜索页、命令面板同一份（设置存储键 `search_history`，规则在 [SearchHistory]）。
     * 首页搜索框只为它加读写方法，不另起一份存储 / 状态。
     */
    val searchHistory: StateFlow<List<String>> = settings.values
        .map { SearchHistory.decode(it[KEY_SEARCH_HISTORY]) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 首页上次停在哪一组（major `last_home_view_tab`；仅本机状态，不进设置导出）。 */
    val lastHomeGroup: StateFlow<String?> = settings.values
        .map { it[KEY_LAST_HOME_GROUP]?.takeIf { key -> key.isNotBlank() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 首页上次停在那个组的哪一页（`last_home_section`；仅本机状态）。 */
    val lastHomeSection: StateFlow<String?> = settings.values
        .map { it[KEY_LAST_HOME_SECTION]?.takeIf { key -> key.isNotBlank() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 记一条搜索（提交时调用；空词 / 超长词由 [SearchHistory] 忽略）。 */
    fun recordSearch(query: String) {
        val current = searchHistory.value
        val next = SearchHistory.withQuery(current, query)
        if (next != current) viewModelScope.launch { settings.set(KEY_SEARCH_HISTORY, SearchHistory.encode(next)) }
    }

    /** 从历史里删一条（任何大小写写法都算同一条）。 */
    fun removeSearchHistory(query: String) {
        val current = searchHistory.value
        val next = SearchHistory.withoutQuery(current, query)
        if (next != current) viewModelScope.launch { settings.set(KEY_SEARCH_HISTORY, SearchHistory.encode(next)) }
    }

    /** 清空搜索历史。 */
    fun clearSearchHistory() {
        viewModelScope.launch { settings.set(KEY_SEARCH_HISTORY, null) }
    }

    /** 记下首页当前的一级组（grid 首页；下次打开回到这里）。 */
    fun rememberHomeGroup(key: String) {
        viewModelScope.launch { settings.set(KEY_LAST_HOME_GROUP, key) }
    }

    /** 记下首页当前二级页（grid 首页；下次打开回到这里）。 */
    fun rememberHomeSection(key: String) {
        viewModelScope.launch { settings.set(KEY_LAST_HOME_SECTION, key) }
    }

    /** 切换一张卡在当前作用域的隐藏状态；调用方先用 [HomeHiddenRules.scopeOf] 取作用域。 */
    fun toggleHidden(scope: String, id: String) {
        hiddenStore.toggle(scope, id)
    }

    private val playlists: StateFlow<List<FoliaPlaylistSummary>> = playlistRepository.summaries.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList(),
    )

    /**
     * 在线歌单卡（网易云 / 酷狗 / QQ）。
     *
     * 与本地歌单分开一条流：它们的曲目不在本地曲库里，卡片只带平台 id 与远端封面，
     * 点开走在线歌单页（见 `HomeCardType.ONLINE_PLAYLIST`）。
     */
    private val onlineCards = MutableStateFlow<List<HomeCard>>(emptyList())

    /** 推荐页签的卡：各平台的私人 FM / 每日推荐 / 推荐歌单。 */
    private val radioCards = MutableStateFlow<List<HomeCard>>(emptyList())

    /** 在线收藏专辑：有专辑能力的平台（当前 Navidrome）返回真实数据；其它平台为空，不出「专辑」页。 */
    private val onlineAlbums = MutableStateFlow<List<HomeCard>>(emptyList())

    val content: StateFlow<HomeContent> =
        combine(catalog.tracks, playlists, onlineCards, radioCards, onlineAlbums) { tracks, local, remote, radio, albums ->
            // 平台显示名 / 顺序 / 探索能力取自平台注册表（真实数据）；两个首页的在线组共用这一份。
            val providers = online.providers()
            val labels = providers.associate { it.id to it.displayName }
            val order = providers.map { it.id }
            // 与 ExploreViewModel 的选源口径一致：有推荐能力且此刻可用，探索页才有内容。
            val exploreIds = providers
                .filter { it.isReadyForUse && (it.capabilities.explore || it.recommendations != null) }
                .map { it.id }
                .toSet()
            when (val base = buildHomeContent(tracks, local)) {
                // 在线歌单单独一路：Bravais 的「在线」组用 onlineCards；grid 的在线平台组也按 providerId 分。
                is HomeContent.Ready -> base.copy(
                    onlineCards = remote,
                    radio = radio,
                    onlineAlbums = albums,
                    providerLabels = labels,
                    providerOrder = order,
                    exploreProviderIds = exploreIds,
                )
                // 本地曲库是空的时候，只要在线歌单读到了东西，墙上就该有内容。
                else -> if (remote.isEmpty() && radio.isEmpty() && albums.isEmpty()) {
                    base
                } else {
                    HomeContent.Ready(
                        foliaCards = emptyList(),
                        folders = emptyList(),
                        albums = emptyList(),
                        artists = emptyList(),
                        radio = radio,
                        onlineCards = remote,
                        onlineAlbums = albums,
                        providerLabels = labels,
                        providerOrder = order,
                        exploreProviderIds = exploreIds,
                    )
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeContent.Loading)

    init {
        refreshOnline()
        refreshRadio()
        // 登录态一变就重拉：扫码成功、登出、换账号都会走到这里。
        viewModelScope.launch {
            combine(
                neteaseSession.session,
                kugouAccount.account,
                qqSession.account,
                feiniuSessions.session,
                lxSources.hasEnabledSources,
            ) { netease, kugou, qq, feiniu, lxReady ->
                // 只关心「有没有变」，不关心资料字段：用稳定的身份拼接当指纹。
                "${netease?.cookie?.hashCode()}/${kugou?.token?.hashCode()}/${qq?.uin}/${feiniu?.serverUrl}/$lxReady"
            }.distinctUntilChanged()
                // 第一次发射就是当前值：`init` 里已经拉过一遍，这里只处理「真的变了」。
                .drop(1)
                .collect {
                    refreshOnline()
                    refreshRadio()
                }
        }
    }

    fun refreshLibrary() {
        catalog.refresh()
        refreshOnline()
        refreshRadio()
    }

    /** 当前是否登录了这个平台（只用来决定推荐页签给不给「私人 FM / 每日推荐」入口）。 */
    private fun signedIn(providerId: String): Boolean = when (providerId) {
        "netease" -> neteaseSession.current() != null
        "kugou" -> kugouAccount.current() != null
        "qq" -> qqSession.current() != null
        // 飞牛的「登录」就是有一份可用的 NAS 会话；没有它，FM 一点就必然报未登录。
        "feiniu" -> feiniuSessions.current() != null
        else -> true
    }

    /**
     * 拉一遍推荐页签。
     *
     * 推荐是「这个平台能给我什么」，所以：
     *  - 私人 FM / 每日推荐是**能力**入口，只在平台已登录时出现（未登录点开必然失败）；
     *  - 推荐歌单要现拉，失败只少几张卡，不影响 FM / 日推入口。
     *
     * 五个平台的推荐并发拉，和歌单墙同一个理由：串行会把首页拖成好几秒。
     */
    fun refreshRadio() {
        viewModelScope.launch {
            val providers = online.providers().filter { it.recommendations != null && it.isReadyForUse }
            val cards = providers.map { provider ->
                async {
                    val out = ArrayList<HomeCard>()
                    val caps = provider.capabilities
                    val label = provider.displayName
                    if (caps.personalFm && signedIn(provider.id)) {
                        out += HomeCard(
                            id = "fm:${provider.id}",
                            name = "私人 FM",
                            type = HomeCardType.PERSONAL_FM,
                            trackIds = emptyList(),
                            trackCount = 0,
                            description = when (provider.id) {
                                // 飞牛的「FM」不是算法推荐，是服务端在你的 NAS 曲库里漫游，照实说。
                                "feiniu" -> "$label · 在你的曲库里漫游"
                                // 洛雪没有账号，猜不出你喜欢什么：它放的是榜单轮播，别写成个性化。
                                "lxmusic" -> "$label · 从榜单里挑的"
                                else -> "$label · 一直播下去"
                            },
                            providerId = provider.id,
                        )
                    }
                    if (caps.dailySongs && signedIn(provider.id)) {
                        out += HomeCard(
                            id = "daily:${provider.id}",
                            name = "每日推荐",
                            type = HomeCardType.ONLINE_DAILY,
                            trackIds = emptyList(),
                            trackCount = 0,
                            description = "$label · 今天为你挑的",
                            providerId = provider.id,
                        )
                    }
                    if (caps.recommendedPlaylists) {
                        val playlists = runCatching { online.recommendedPlaylists(provider.id, 12) }
                            .getOrElse { emptyList() }
                        playlists.forEach { playlist ->
                            val summary = if (playlist.trackCount > 0) {
                                "$label · ${playlist.trackCount} 首"
                            } else {
                                label
                            }
                            // 平台给了简介就显示真实简介（QQ 已去掉 <br> 与实体），没有才退回「平台 · N 首」。
                            val description = playlist.description?.takeIf { it.isNotBlank() } ?: summary
                            out += HomeCard(
                                id = "online:${provider.id}:${playlist.id}",
                                name = playlist.name,
                                type = HomeCardType.ONLINE_PLAYLIST,
                                trackIds = emptyList(),
                                trackCount = playlist.trackCount,
                                description = description,
                                providerId = provider.id,
                                coverUrl = playlist.coverUrl,
                                creator = playlist.creator,
                                // grid：第二行给创建者，摘要行给「平台 · N 首」。
                                summary = summary,
                            )
                        }
                    }
                    out
                }
            }.awaitAll().flatten()
            radioCards.value = cards
        }
    }

    /**
     * 拉一遍各平台歌单。单个平台失败只少几张卡，不影响其它平台与本地内容。
     *
     * 三个平台并发问：串行时“网易云 1s + 酷狗 1s + QQ 1s”会让首页白等三秒，
     * 而它们彼此没有依赖。
     */
    fun refreshOnline() {
        viewModelScope.launch {
            // isReadyForUse：没导入音源时洛雪不进墙（它那时只剩内置兜底，不算一个来源）。
            val providers = online.providers().filter { it.library != null && it.isReadyForUse }
            val loaded = providers.map { provider ->
                async {
                    val playlists = runCatching { online.playlists(provider.id) }.getOrElse { emptyList() }
                    val albums = if (provider.capabilities.albums) {
                        runCatching { online.favoriteAlbums(provider.id) }.getOrNull()?.items.orEmpty()
                    } else {
                        emptyList()
                    }
                    val playlistCards = playlists.map { playlist ->
                        val summary = if (playlist.trackCount > 0) {
                            "${provider.displayName} · ${playlist.trackCount} 首"
                        } else {
                            provider.displayName
                        }
                        val description = playlist.description?.takeIf { it.isNotBlank() } ?: summary
                        HomeCard(
                            id = "online:${provider.id}:${playlist.id}",
                            name = playlist.name,
                            type = HomeCardType.ONLINE_PLAYLIST,
                            trackIds = emptyList(),
                            trackCount = playlist.trackCount,
                            description = description,
                            providerId = provider.id,
                            coverUrl = playlist.coverUrl,
                            creator = playlist.creator,
                            summary = summary,
                        )
                    }
                    val albumCards = albums.mapNotNull { album ->
                        val albumId = album.id?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        HomeCard(
                            // 集合栈认 `@album:` 前缀改走专辑曲目；这里只保留平台前缀，fromHomeCard 再转换。
                            id = "online:${provider.id}:album:$albumId",
                            name = album.name,
                            type = HomeCardType.ONLINE_ALBUM,
                            trackIds = emptyList(),
                            trackCount = album.trackCount,
                            description = listOfNotNull(
                                album.artist?.takeIf { it.isNotBlank() },
                                provider.displayName,
                            ).joinToString(" · "),
                            providerId = provider.id,
                            coverUrl = album.coverUrl,
                        )
                    }
                    playlistCards to albumCards
                }
            }.awaitAll()
            onlineCards.value = loaded.flatMap { it.first }
            onlineAlbums.value = loaded.flatMap { it.second }
        }
    }

    /** 封面加载：UI 通过 produceState 调用（G4）。 */
    suspend fun loadCover(albumId: Long, sizePx: Int): android.graphics.Bitmap? =
        coverLoader.load(albumId, sizePx)

    private companion object {
        /** 搜索历史存储键（与搜索页 / 命令面板同一个键；搜索历史规则在 domain [SearchHistory]）。 */
        const val KEY_SEARCH_HISTORY = "search_history"

        /** 首页上次所在的一级组 / 二级页（major 的 local 状态键语义；仅本机，不进设置导出）。 */
        const val KEY_LAST_HOME_GROUP = "last_home_view_tab"
        const val KEY_LAST_HOME_SECTION = "last_home_section"
    }
}
