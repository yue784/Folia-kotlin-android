package dev.folia.player.state.collection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.player.integration.OnlineCoverStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.abs

/**
 * 在线集合的**唯一读取入口**（网格主题与墙面主题共用）。
 *
 * 主题只决定「怎么画」，不决定「怎么取」：两套 surface 拿到的都是同一次加载出来的
 * `List<Track>`。之前给在线歌单单独做了一屏列表页，等于让第三个主题自己长了一套
 * 读取 + 列表 UI —— 网格与墙面一打开在线歌单就被顶掉，正是要修掉的东西。
 *
 * 映射成 [Track] 而不是另造一个模型，是为了让既有渲染层（hex 网格 / 墙面 / 信息面板）
 * 一行都不用改：曲目只是「显示什么」，播放在宿主层换回 [OnlineSong] 走取流通道。
 */
@HiltViewModel
class OnlineCollectionViewModel @Inject constructor(
    private val online: OnlineMusicFacade,
) : ViewModel() {

    data class State(
        /** `providerId:playlistId`：同一份歌单只拉一次。 */
        val key: String? = null,
        val loading: Boolean = false,
        val error: String? = null,
        val songs: List<OnlineSong> = emptyList(),
        val tracks: List<Track> = emptyList(),
        /** 已经显示过内容时的「重新拉取」：保留旧曲目、不进入整屏 loading（Bravais 缝内重拉用）。 */
        val refreshing: Boolean = false,
        /** 歌单简介（打开歌单时按需向平台补一次；日推 / 专辑没有）。 */
        val description: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null

    /** 合成专辑 id → 远端封面地址：曲目封面走 `loadCover(albumId, px)` 这一条既有通道。 */
    // （映射改由 OnlineCoverStore 全局持有：播放页 / 队列 / 胶囊也用同一个 loadCover(albumId)。）

    /** 曲目 id → 平台侧歌曲：点卡起播时用它换回取流所需的 `hash` / `albumAudioId`。 */
    private var songsById: Map<String, OnlineSong> = emptyMap()

    fun load(providerId: String, playlistId: String) {
        val key = "$providerId:$playlistId"
        val current = _state.value
        if (current.key == key && (current.loading || current.tracks.isNotEmpty())) return
        fetch(providerId, playlistId, key)
    }

    fun reload(providerId: String, playlistId: String) {
        fetch(providerId, playlistId, "$providerId:$playlistId")
    }

    /**
     * 缝内的「重新拉取」（Bravais 元数据行）：已经显示过内容时保留旧曲目、不切到整屏 loading，
     * 成功替换为新一批，失败保留旧内容并结束 refreshing；还没加载过 / 换了集合就退回 [load]。
     */
    fun refresh(providerId: String, playlistId: String, onFailed: (String) -> Unit = {}) {
        val key = "$providerId:$playlistId"
        val current = _state.value
        if (current.key != key || current.tracks.isEmpty()) {
            fetch(providerId, playlistId, key)
            return
        }
        if (current.refreshing) return
        job?.cancel()
        _state.value = current.copy(refreshing = true)
        job = viewModelScope.launch {
            val songs = try {
                fetchSongs(providerId, playlistId)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                _state.value = _state.value.copy(refreshing = false)
                onFailed(error.message.orEmpty())
                return@launch
            }
            val tracks = songs.map { it.toTrack(providerId) }
            songsById = songs.zip(tracks).associate { (song, track) -> track.id to song }
            _state.value = State(
                key = key,
                loading = false,
                refreshing = false,
                songs = songs,
                tracks = tracks,
                description = _state.value.description,
            )
        }
    }

    fun songOf(trackId: String): OnlineSong? = songsById[trackId]

    /**
     * 一张「在线集合」的曲目：每日推荐走 recommendations；专辑走 albumSongs（id 带 @album: 前缀，
     * 由 LocalCollections.fromHomeCard 生成）；其余是平台歌单。
     */
    private suspend fun fetchSongs(providerId: String, playlistId: String): List<OnlineSong> = when {
        playlistId == dev.folia.player.state.home.HomeCardType.DAILY_PLAYLIST_ID ->
            online.dailySongs(providerId)
        playlistId.startsWith(ALBUM_PREFIX) ->
            online.albumSongs(providerId, playlistId.removePrefix(ALBUM_PREFIX), limit = 1000, offset = 0).items
        else -> online.playlistSongs(providerId, playlistId, limit = 1000, offset = 0).items
    }

    private fun fetch(providerId: String, playlistId: String, key: String) {
        job?.cancel()
        _state.value = State(key = key, loading = true)
        job = viewModelScope.launch {
            // 「每日推荐」不是平台歌单：同一个导航栈、同一套渲染，只是读取改走 recommendations。
            val songs = runCatching { fetchSongs(providerId, playlistId) }
            songs
                .onSuccess { items ->
                    val tracks = items.map { it.toTrack(providerId) }
                    songsById = items.zip(tracks).associate { (song, track) -> track.id to song }
                    // 曲目先显示出来，不让简介请求拖慢歌单打开。
                    _state.value = State(
                        key = key,
                        loading = false,
                        songs = items,
                        tracks = tracks,
                    )
                    // 打开歌单时顺手补一次简介（上游 `getPlaylistDetail`）：缺简介的 QQ 歌单也能在信息面板里看到。
                    // 补不到只是少一段描述，不影响曲目；期间若已经切到别的歌单就不再回填。
                    val description = runCatching { fetchDescription(providerId, playlistId) }.getOrNull()
                    val latest = _state.value
                    if (!description.isNullOrBlank() && latest.key == key && latest.tracks === tracks) {
                        _state.value = latest.copy(description = description)
                    }
                }
                .onFailure { error ->
                    _state.value = State(
                        key = key,
                        loading = false,
                        error = error.message ?: "歌单读取失败",
                    )
                }
        }
    }

    /** 歌单简介：只有普通平台歌单才补；日推与专辑不需要额外请求。 */
    private suspend fun fetchDescription(providerId: String, playlistId: String): String? {
        if (playlistId == dev.folia.player.state.home.HomeCardType.DAILY_PLAYLIST_ID) return null
        if (playlistId.startsWith(ALBUM_PREFIX)) return null
        return online.playlistDetail(providerId, playlistId)
            ?.description
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * 在线歌 → 可渲染的 [Track]。
     *
     * `uri` 用 `folia-online://` 占位地址，**不预先取流**：整张歌单一次性入队后，
     * 引擎播到哪首才由 `OnlineAudioResolver` 解析哪首（几百首不会在入队时各打一次请求）。
     * 只要有 `sourceRef`（providerId / mediaId / providerData），就够平台换回播放地址。
     */
    private fun OnlineSong.toTrack(providerId: String): Track {
        val cover = album?.coverUrl?.takeIf { it.isNotBlank() }
        val albumId = cover?.let { OnlineCoverStore.albumIdFor(it) } ?: -1L
        return Track(
            id = trackId(providerId, id),
            uri = OnlineTrackUri.build(this),
            title = name,
            artist = artistText.ifBlank { "未知歌手" },
            album = album?.name.orEmpty(),
            durationMs = durationMs,
            albumId = albumId,
            coverUrl = cover,
        )
    }

    companion object {
        /** 在线专辑在集合栈里的 id 前缀（与歌单 id 区分；首页专辑卡投影时加）。 */
        const val ALBUM_PREFIX = "@album:"

        fun trackId(providerId: String, songId: String): String = "online:$providerId:$songId"
    }
}
