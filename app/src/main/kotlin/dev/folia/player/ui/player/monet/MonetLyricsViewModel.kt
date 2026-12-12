package dev.folia.player.ui.player.monet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.data.lyrics.LocalLyricFileResolver
import dev.folia.domain.lyrics.LocalLyricFileFormat
import dev.folia.domain.lyrics.LocalLyricFormatOrder
import dev.folia.domain.lyrics.LyricAssembler
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 莫奈歌词轨的数据源：**复用**本仓库既有的本地歌词识别与在线歌词回查，
 * 但交付的是带逐字时间轴的 [ParsedLyrics]（而不是拼贴卡用的行级 `TimedLine`）。
 *
 * 取数顺序与 `LatticeLyricsViewModel` 一致：
 *  1. 本地 sidecar（lrc/增强 lrc/vtt/ttml/qrc/yrc/krc + `.t.lrc` 翻译），按设置格式顺序；
 *  2. 在线曲按 `folia-online://` 身份回查平台歌词；
 *  3. 行级歌词再用 [LyricAssembler] 补逐字，套用全局时间轴偏移。
 */
@HiltViewModel
class MonetLyricsViewModel @Inject constructor(
    private val online: OnlineMusicFacade,
    private val settings: SettingsRepository,
    private val localLyrics: LocalLyricFileResolver,
) : ViewModel() {

    sealed interface State {
        data object Idle : State
        data object Loading : State
        data class Ready(val lyrics: ParsedLyrics) : State
        data class Empty(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null
    private var loadedTrackId: String? = null

    fun load(track: Track?) {
        if (track == null) {
            job?.cancel()
            loadedTrackId = null
            _state.value = State.Idle
            return
        }
        if (track.id == loadedTrackId && _state.value !is State.Empty) return
        loadedTrackId = track.id
        job?.cancel()

        job = viewModelScope.launch {
            _state.value = State.Loading

            val values = settings.values.first()
            val order = resolveFormatOrder(values)
            val offsetMs = values[GLOBAL_OFFSET_KEY]?.toLongOrNull() ?: 0L

            val local = withContext(Dispatchers.IO) {
                localLyrics.resolve(track, order)
            }
            if (local != null && local.lines.isNotEmpty()) {
                _state.value = State.Ready(assembleLocal(local, offsetMs))
                return@launch
            }

            val song = track.toOnlineSong()
            if (song == null) {
                _state.value = State.Empty("本地歌曲暂无歌词")
                return@launch
            }

            _state.value = try {
                val result = online.getLyrics(song)
                val lines = result.lyrics.orEmpty()
                when {
                    result.isPureMusic -> State.Empty("纯音乐，无歌词")
                    lines.isEmpty() -> State.Empty("暂无歌词")
                    else -> State.Ready(LyricAssembler.fromTimedLines(lines, offsetMs))
                }
            } catch (error: Exception) {
                State.Empty(error.message?.takeIf { it.isNotBlank() } ?: "歌词加载失败")
            }
        }
    }

    private fun assembleLocal(parsed: ParsedLyrics, offsetMs: Long): ParsedLyrics {
        val shifted: List<ParsedLyricLine> = LyricAssembler.offset(parsed.lines, offsetMs)
        val withWords = LyricAssembler.withEstimatedWords(shifted)
        return ParsedLyrics(lines = withWords, isWordByWord = withWords.any { it.words.isNotEmpty() })
    }

    private fun resolveFormatOrder(values: Map<String, String>): List<LocalLyricFileFormat> {
        val preferred = values[FORMAT_ORDER_KEY]
            ?.let { ext -> LocalLyricFileFormat.entries.firstOrNull { it.extension == ext } }
            ?: return LocalLyricFormatOrder.DEFAULT
        return LocalLyricFormatOrder.normalize(listOf(preferred) + LocalLyricFormatOrder.DEFAULT)
    }

    private fun Track.toOnlineSong(): OnlineSong? {
        val ref = OnlineTrackUri.parse(uri) ?: return null
        return OnlineSong(
            id = ref.mediaId,
            name = title,
            artists = listOf(OnlineArtist(name = artist.ifBlank { "未知歌手" })),
            album = album.takeIf { it.isNotBlank() }?.let {
                OnlineAlbum(name = it, coverUrl = coverUrl)
            },
            durationMs = durationMs,
            sourceRef = PlaybackSourceRef.Online(
                providerId = ref.providerId,
                mediaId = ref.mediaId,
                providerData = ref.extra,
            ),
        )
    }

    private companion object {
        const val FORMAT_ORDER_KEY = "local_lyric_format_order"
        const val GLOBAL_OFFSET_KEY = "global_lyric_timeline_offset_ms"
    }
}
