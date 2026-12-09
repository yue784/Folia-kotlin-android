package dev.folia.player.ui.screen.lattice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.TimedLine
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineTrackUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
 * 只服务 Lattice 卡内歌词，不改播放核心：
 *  - 先找本地同名 `.lrc`（本地曲目常见做法，读不到就跳过）；
 *  - 在线曲按 `Track.uri` 里的 `folia-online://` 身份回查平台歌词；
 *  - 失败只落成一句可读提示，不阻塞墙面与播放控制。
 */
@HiltViewModel
class LatticeLyricsViewModel @Inject constructor(
    private val online: OnlineMusicFacade,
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

            val local = withContext(Dispatchers.IO) { track.readLocalLyrics() }
            if (local != null) {
                _state.value = LatticeLyricsState.Ready(local)
                return@launch
            }

            val song = track.toOnlineSong()
            if (song == null) {
                _state.value = LatticeLyricsState.Empty("本地歌曲暂无歌词")
                return@launch
            }

            _state.value = try {
                val result = online.getLyrics(song)
                val lines = result.lyrics.orEmpty()
                when {
                    result.isPureMusic -> LatticeLyricsState.Empty("纯音乐，无歌词")
                    lines.isEmpty() -> LatticeLyricsState.Empty("暂无歌词")
                    else -> LatticeLyricsState.Ready(lines)
                }
            } catch (error: Exception) {
                LatticeLyricsState.Empty(
                    error.message?.takeIf { it.isNotBlank() } ?: "歌词加载失败",
                )
            }
        }
    }

    /** 本地曲目：与音频同目录、同名的 `.lrc`。读不到不是错误，交给在线分支或空态。 */
    private fun Track.readLocalLyrics(): List<TimedLine>? {
        if (folderPath.isBlank() || fileName.isBlank()) return null
        val stem = fileName.substringBeforeLast('.', fileName)
        val file = listOf("$stem.lrc", "$stem.LRC")
            .map { File(folderPath, it) }
            .firstOrNull { it.isFile }
            ?: return null
        return runCatching { parseLrc(file.readText()) }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() }
    }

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

    private fun parseLrc(text: String): List<TimedLine> {
        val lines = ArrayList<TimedLine>()
        text.lineSequence().forEach { raw ->
            val stamps = LRC_TIMESTAMP.findAll(raw).toList()
            if (stamps.isEmpty()) return@forEach
            val content = raw.substring(stamps.last().range.last + 1).trim()
            if (content.isEmpty()) return@forEach
            stamps.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
                val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
                val fraction = match.groupValues[3].let { value ->
                    when (value.length) {
                        0 -> 0L
                        1 -> value.toLong() * 100
                        2 -> value.toLong() * 10
                        else -> value.take(3).toLong()
                    }
                }
                lines += TimedLine(
                    timeMs = minutes * 60_000 + seconds * 1_000 + fraction,
                    text = content,
                )
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    private companion object {
        val LRC_TIMESTAMP = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")
    }
}
