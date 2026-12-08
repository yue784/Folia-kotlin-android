package dev.folia.player.state.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.Playlist
import dev.folia.domain.model.Track
import dev.folia.player.integration.CoverLoader
import dev.folia.player.integration.LibraryCatalog
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.PlaylistRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    playlistRepository: PlaylistRepository,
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
) : ViewModel() {

    val tracks: StateFlow<List<Track>> = catalog.tracks
    val scanning: StateFlow<Boolean> = catalog.scanning

    private val playlists: StateFlow<List<Playlist>> = playlistRepository.playlists.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList(),
    )

    /**
     * 在线歌单卡（网易云 / 酷狗 / QQ）。
     *
     * 与本地歌单分开一条流：它们的曲目不在本地曲库里，卡片只带平台 id 与远端封面，
     * 点开走在线歌单页（见 `HomeCardType.ONLINE_PLAYLIST`）。
     */
    private val onlineCards = MutableStateFlow<List<HomeCard>>(emptyList())

    val content: StateFlow<HomeContent> =
        combine(catalog.tracks, playlists, onlineCards) { tracks, local, remote ->
            when (val base = buildHomeContent(tracks, local)) {
                is HomeContent.Ready -> base.copy(foliaCards = remote + base.foliaCards)
                // 本地曲库是空的时候，只要在线歌单读到了东西，墙上就该有内容。
                else -> if (remote.isEmpty()) {
                    base
                } else {
                    HomeContent.Ready(remote, emptyList(), emptyList(), emptyList())
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeContent.Loading)

    init {
        refreshOnline()
        // 登录态一变就重拉：扫码成功、登出、换账号都会走到这里。
        viewModelScope.launch {
            combine(
                neteaseSession.session,
                kugouAccount.account,
                qqSession.account,
            ) { netease, kugou, qq ->
                // 只关心「有没有变」，不关心资料字段：用稳定的身份拼接当指纹。
                "${netease?.cookie?.hashCode()}/${kugou?.token?.hashCode()}/${qq?.uin}"
            }.distinctUntilChanged()
                // 第一次发射就是当前值：`init` 里已经拉过一遍，这里只处理「真的变了」。
                .drop(1)
                .collect { refreshOnline() }
        }
    }

    fun refreshLibrary() {
        catalog.refresh()
        refreshOnline()
    }

    /**
     * 拉一遍各平台歌单。单个平台失败只少几张卡，不影响其它平台与本地内容。
     *
     * 三个平台并发问：串行时“网易云 1s + 酷狗 1s + QQ 1s”会让首页白等三秒，
     * 而它们彼此没有依赖。
     */
    fun refreshOnline() {
        viewModelScope.launch {
            val providers = online.providers().filter { it.library != null }
            val cards = providers.map { provider ->
                async {
                    val loaded = runCatching { online.playlists(provider.id) }.getOrElse { emptyList() }
                    loaded.map { playlist ->
                        HomeCard(
                            id = "online:${provider.id}:${playlist.id}",
                            name = playlist.name,
                            type = HomeCardType.ONLINE_PLAYLIST,
                            trackIds = emptyList(),
                            trackCount = playlist.trackCount,
                            description = if (playlist.trackCount > 0) {
                                "${provider.displayName} · ${playlist.trackCount} 首"
                            } else {
                                provider.displayName
                            },
                            providerId = provider.id,
                            coverUrl = playlist.coverUrl,
                        )
                    }
                }
            }.awaitAll().flatten()
            onlineCards.value = cards
        }
    }

    /** 封面加载：UI 通过 produceState 调用（G4）。 */
    suspend fun loadCover(albumId: Long, sizePx: Int): android.graphics.Bitmap? =
        coverLoader.load(albumId, sizePx)
}
