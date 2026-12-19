package dev.folia.player.ui.screen.lattice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.data.lyrics.LocalLyricFileResolver
import dev.folia.domain.lyrics.LocalLyricFileFormat
import dev.folia.domain.lyrics.LocalLyricFormatOrder
import dev.folia.domain.lyrics.toTimedLines
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.TimedLine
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

/** 队列拼贴里当前卡要画的歌词。 */
sealed interface LatticeLyricsState {
    data object Idle : LatticeLyricsState
    data object Loading : LatticeLyricsState
    data class Ready(val lines: List<TimedLine>) : LatticeLyricsState
    data class Empty(val message: String) : LatticeLyricsState
}

/**
 * 队列拼贴的歌词数据源。
 *
 * 本地识别：交给 [LocalLyricFileResolver]（支持 lrc / 增强 lrc / vtt / ttml / qrc / yrc / krc
 * 与 `.t.lrc` 翻译，按设置的格式顺序取最优 sidecar），不再只认同名 `.lrc`。
 * 在线曲按 `Track.uri` 里的 `folia-online://` 身份回查平台歌词。
 *
 * 设置联动（对齐上游歌词页能真实生效的项）：
 *  - `local_lyric_format_order`：本地 sidecar 的首选格式（排到最前）；
 *  - `global_lyric_timeline_offset_ms`：整段歌词时间轴偏移（毫秒）。
 *
 * 上游歌词页第 8 项「歌词过滤」是弹对话框填正则的工具行，本端没有这个对话框，
 * 因此这里不读 `lyricFilterRegex`——空读一个不存在的键只会是一段永远不生效的代码。
 */
@HiltViewModel
class LatticeLyricsViewModel @Inject constructor(
    private val online: OnlineMusicFacade,
    private val settings: SettingsRepository,
    private val localLyrics: LocalLyricFileResolver,
) : ViewModel() {

    private val _state = MutableStateFlow<LatticeLyricsState>(LatticeLyricsState.Idle)
    val state: StateFlow<LatticeLyricsState> = _state.asStateFlow()

    private var job: Job? = null
    private var loadedTrackId: String? = null

    fun load(track: Track?) {
        if (track == null) {
            job?.cancel()
            loadedTrackId = null
            _state.value = LatticeLyricsState.Idle
            return
        }
        // 空态允许重试：重新进这一屏时不会永远卡在上一次失败的提示上。
        if (track.id == loadedTrackId && _state.value !is LatticeLyricsState.Empty) return
        loadedTrackId = track.id
        job?.cancel()

        job = viewModelScope.launch {
            _state.value = LatticeLyricsState.Loading

            val values = settings.values.first()
            val order = resolveFormatOrder(values)
            val offsetMs = values[GLOBAL_OFFSET_KEY]?.toLongOrNull() ?: 0L
            val keepWordTiming = values[KEEP_PROVIDER_WORD_TIMING_KEY] != "false"
            val autoBest = values[AUTO_USE_BEST_LYRIC_KEY] != "false"
            val preferred = values[LYRIC_MATCH_PRIORITY_KEY]?.takeIf { it.isNotBlank() }
            val localPriority = values[LOCAL_LYRICS_PRIORITY_KEY] ?: "local"

            val local = withContext(Dispatchers.IO) {
                localLyrics.resolve(track, order)
            }?.takeIf { it.lines.isNotEmpty() }
            val localLines = local?.let { parsed ->
                val lines = if (keepWordTiming) parsed.lines else parsed.lines.map { it.copy(words = emptyList()) }
                lines.map { TimedLine(timeMs = it.startMs, text = it.text) }
            }

            // 本地文件曲：可跨平台匹配在线歌词；按「本地歌词优先」决定先后。
            suspend fun matchedLines(): List<TimedLine>? {
                val result = runCatching {
                    online.matchLyrics(
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        durationMs = track.durationMs,
                        preferredProviderId = preferred,
                        autoUseBest = autoBest,
                        keepProviderWordTiming = keepWordTiming,
                    )
                }.getOrNull() ?: return null
                if (result.isPureMusic) return emptyList()
                val parsed = result.parsed
                val lines = if (parsed != null && parsed.lines.isNotEmpty()) {
                    parsed.lines.map { TimedLine(timeMs = it.startMs, text = it.text) }
                } else {
                    result.lyrics.orEmpty()
                }
                return lines
            }

            val song = track.toOnlineSong()
            if (song == null) {
                if (localPriority == "online") {
                    val online = matchedLines()
                    if (!online.isNullOrEmpty()) {
                        _state.value = LatticeLyricsState.Ready(decorate(online, offsetMs))
                        return@launch
                    }
                    if (!localLines.isNullOrEmpty()) {
                        _state.value = LatticeLyricsState.Ready(decorate(localLines, offsetMs))
                        return@launch
                    }
                    _state.value = LatticeLyricsState.Empty("暂无歌词")
                    return@launch
                }
                if (!localLines.isNullOrEmpty()) {
                    _state.value = LatticeLyricsState.Ready(decorate(localLines, offsetMs))
                    return@launch
                }
                val online = matchedLines()
                if (!online.isNullOrEmpty()) {
                    _state.value = LatticeLyricsState.Ready(decorate(online, offsetMs))
                } else {
                    _state.value = LatticeLyricsState.Empty("本地歌曲暂无歌词")
                }
                return@launch
            }
            if (!localLines.isNullOrEmpty()) {
                _state.value = LatticeLyricsState.Ready(decorate(localLines, offsetMs))
                return@launch
            }

            _state.value = try {
                val result = online.getLyrics(song)
                val parsed = result.parsed
                val lines = if (parsed != null && parsed.lines.isNotEmpty()) {
                    parsed.lines.map { TimedLine(timeMs = it.startMs, text = it.text) }
                } else {
                    result.lyrics.orEmpty()
                }
                when {
                    result.isPureMusic -> LatticeLyricsState.Empty("纯音乐，无歌词")
                    lines.isEmpty() -> LatticeLyricsState.Empty("暂无歌词")
                    else -> LatticeLyricsState.Ready(decorate(lines, offsetMs))
                }
            } catch (error: Exception) {
                LatticeLyricsState.Empty(
                    error.message?.takeIf { it.isNotBlank() } ?: "歌词加载失败",
                )
            }
        }
    }

    /** 设置里的首选格式排到最前，其余按默认顺序补齐。缺省时即默认顺序。 */
    private fun resolveFormatOrder(values: Map<String, String>): List<LocalLyricFileFormat> {
        val preferred = values[FORMAT_ORDER_KEY]
            ?.let { ext -> LocalLyricFileFormat.entries.firstOrNull { it.extension == ext } }
            ?: return LocalLyricFormatOrder.DEFAULT
        return LocalLyricFormatOrder.normalize(listOf(preferred) + LocalLyricFormatOrder.DEFAULT)
    }

    private fun decorate(lines: List<TimedLine>, offsetMs: Long): List<TimedLine> =
        if (offsetMs == 0L) lines
        else lines.map { TimedLine(timeMs = it.timeMs + offsetMs, text = it.text) }

    /** 队列里的 [Track] 是 UI 形状；在线歌词仍按平台侧身份回查。 */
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
        const val KEEP_PROVIDER_WORD_TIMING_KEY = "keep_provider_word_timing"
        const val AUTO_USE_BEST_LYRIC_KEY = "auto_use_best_lyric"
        const val LYRIC_MATCH_PRIORITY_KEY = "lyric_match_priority"
        const val LOCAL_LYRICS_PRIORITY_KEY = "local_lyrics_priority"
    }
}
