package dev.folia.player.state.collection

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.player.ui.feature.home.RemoteCoverLoader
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
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null

    /** 合成专辑 id → 远端封面地址：曲目封面走 `loadCover(albumId, px)` 这一条既有通道。 */
    private val covers = HashMap<Long, String>()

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

    fun songOf(trackId: String): OnlineSong? = songsById[trackId]

    /** 在线曲目的封面：先查合成 id，未命中交给调用方回落本地封面。 */
    suspend fun cover(albumId: Long, sizePx: Int): Bitmap? =
        covers[albumId]?.let { RemoteCoverLoader.load(it, sizePx) }

    private fun fetch(providerId: String, playlistId: String, key: String) {
        job?.cancel()
        _state.value = State(key = key, loading = true)
        job = viewModelScope.launch {
            runCatching { online.playlistSongs(providerId, playlistId, limit = 1000, offset = 0) }
                .onSuccess { page ->
                    val tracks = page.items.map { it.toTrack(providerId) }
                    songsById = page.items.zip(tracks).associate { (song, track) -> track.id to song }
                    _state.value = State(
                        key = key,
                        loading = false,
                        songs = page.items,
                        tracks = tracks,
                    )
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

    /**
     * 在线歌 → 可渲染的 [Track]。
     *
     * `uri` 留空是**故意的**：这些曲目永远不会被交给播放引擎（宿主在点卡时换回
     * [OnlineSong] 走 `playOnline`），填一个假地址反而会让某条路径误以为自己能直接播。
     */
    private fun OnlineSong.toTrack(providerId: String): Track {
        val cover = album?.coverUrl?.takeIf { it.isNotBlank() }
        val albumId = cover?.let { url ->
            val synthetic = ONLINE_ALBUM_BASE + abs(url.hashCode().toLong()) % ONLINE_ALBUM_RANGE
            covers[synthetic] = url
            synthetic
        } ?: -1L
        return Track(
            id = trackId(providerId, id),
            uri = "",
            title = name,
            artist = artistText.ifBlank { "未知歌手" },
            album = album?.name.orEmpty(),
            durationMs = durationMs,
            albumId = albumId,
        )
    }

    companion object {
        /** 合成专辑 id 的起点：抬到 MediaStore 永远到不了的范围，避免与本地专辑撞号。 */
        private const val ONLINE_ALBUM_BASE = 700_000_000_000L
        private const val ONLINE_ALBUM_RANGE = 10_000_000L

        fun trackId(providerId: String, songId: String): String = "online:$providerId:$songId"
    }
}
