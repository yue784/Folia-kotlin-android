package dev.folia.player.ui.screen.lattice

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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** 队列拼贴里当前卡要画的歌词（保留逐字时间轴 / 翻译 / 罗马音 / 副歌标记）。 */
sealed interface LatticeLyricsState {
    data object Idle : LatticeLyricsState
    data object Loading : LatticeLyricsState
    data class Ready(val lyrics: ParsedLyrics) : LatticeLyricsState
    data class Empty(val message: String) : LatticeLyricsState
}

/**
 * 队列拼贴的歌词数据源。
 *
 * 与 `MonetLyricsViewModel` 同样的取数顺序与装配：
 *  1. 本地 sidecar（[LocalLyricFileResolver.resolveDetailed]，支持 lrc / 增强 lrc / vtt / ttml / qrc / yrc / krc
 *     与 `.t.lrc` 翻译，按设置的格式顺序取最优 sidecar）；
 *  2. 在线曲按 `Track.uri` 里的 `folia-online://` 身份回查平台歌词；本地曲可按设置先匹配在线歌词；
 *  3. 行级歌词用 [LyricAssembler] 补逐字，套用全局时间轴偏移，输出完整 [ParsedLyrics]。
 *
 * 设置联动：
 *  - `local_lyric_format_order`：本地 sidecar 的首选格式；
 *  - `global_lyric_timeline_offset_ms`：整段歌词时间轴偏移；
 *  - `keep_provider_word_timing`：丢弃平台逐字后按行时长重新均匀铺开；
 *  - `auto_use_best_lyric` / `lyric_match_priority` / `local_lyrics_priority`：在线匹配与先后。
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
            val loaded = try {
                loadLyrics(track)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                LyricLoad.None(error.message?.takeIf { it.isNotBlank() } ?: "歌词加载失败")
            }
            when (loaded) {
                is LyricLoad.Ready -> _state.value = LatticeLyricsState.Ready(loaded.lyrics)
                is LyricLoad.None -> _state.value = LatticeLyricsState.Empty(loaded.message)
            }
        }
    }

    private sealed interface LyricLoad {
        data class Ready(val lyrics: ParsedLyrics) : LyricLoad
        data class None(val message: String) : LyricLoad
    }

    private suspend fun loadLyrics(track: Track): LyricLoad {
        val values = settings.values.first()
        val order = resolveFormatOrder(values)
        val offsetMs = values[GLOBAL_OFFSET_KEY]?.toLongOrNull() ?: 0L
        val keepWordTiming = values[KEEP_PROVIDER_WORD_TIMING_KEY] != "false"
        val autoBest = values[AUTO_USE_BEST_LYRIC_KEY] != "false"
        val preferred = values[LYRIC_MATCH_PRIORITY_KEY]?.takeIf { it.isNotBlank() }
        val localPriority = values[LOCAL_LYRICS_PRIORITY_KEY] ?: "local"

        val local = withContext(Dispatchers.IO) {
            localLyrics.resolveDetailed(track, order)
        }?.takeIf { it.lyrics.lines.isNotEmpty() }
        fun localReady(): LyricLoad.Ready =
            LyricLoad.Ready(assembleParsed(local!!.lyrics, offsetMs, keepWordTiming))

        val song = track.toOnlineSong()
        if (song != null) {
            if (local != null) return localReady()
            return loadOnlineLyrics(song, offsetMs, keepWordTiming, preferred, autoBest)
        }

        suspend fun onlineMatched(): LyricLoad? {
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
            if (result.isPureMusic) return LyricLoad.None("纯音乐，无歌词")
            result.parsed?.takeIf { it.lines.isNotEmpty() }?.let {
                return LyricLoad.Ready(assembleParsed(it, offsetMs, keepWordTiming))
            }
            val lines = result.lyrics?.takeIf { it.isNotEmpty() } ?: return null
            return LyricLoad.Ready(assembleTimedLines(lines, offsetMs, keepWordTiming))
        }

        if (localPriority == "online") {
            onlineMatched()?.let { return it }
            if (local != null) return localReady()
            return LyricLoad.None("暂无歌词")
        }
        if (local != null) return localReady()
        onlineMatched()?.let { return it }
        return LyricLoad.None("本地歌曲暂无歌词")
    }

    private suspend fun loadOnlineLyrics(
        song: OnlineSong,
        offsetMs: Long,
        keepWordTiming: Boolean,
        preferred: String?,
        autoBest: Boolean,
    ): LyricLoad = try {
        val result = online.getLyrics(song)
        val lines = result.lyrics.orEmpty()
        val parsed = result.parsed
        when {
            result.isPureMusic -> LyricLoad.None("纯音乐，无歌词")
            parsed != null && parsed.lines.isNotEmpty() ->
                LyricLoad.Ready(assembleParsed(parsed, offsetMs, keepWordTiming))
            lines.isNotEmpty() ->
                LyricLoad.Ready(assembleTimedLines(lines, offsetMs, keepWordTiming))
            else -> {
                // 平台按 id 取词失败时再按「歌名 + 歌手 + 时长」严格匹配一次。
                val matched = runCatching {
                    online.matchLyrics(
                        title = song.name,
                        artist = song.artists.firstOrNull()?.name.orEmpty(),
                        album = song.album?.name.orEmpty(),
                        durationMs = song.durationMs,
                        preferredProviderId = preferred ?: song.sourceRef.providerId,
                        autoUseBest = autoBest,
                        keepProviderWordTiming = keepWordTiming,
                    )
                }.getOrNull()
                when {
                    matched?.isPureMusic == true -> LyricLoad.None("纯音乐，无歌词")
                    matched?.parsed?.lines?.isNotEmpty() == true ->
                        LyricLoad.Ready(assembleParsed(matched.parsed!!, offsetMs, keepWordTiming))
                    !matched?.lyrics.isNullOrEmpty() ->
                        LyricLoad.Ready(assembleTimedLines(matched.lyrics.orEmpty(), offsetMs, keepWordTiming))
                    else -> LyricLoad.None("暂无歌词")
                }
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        LyricLoad.None(error.message?.takeIf { it.isNotBlank() } ?: "歌词加载失败")
    }

    private fun assembleTimedLines(
        lines: List<dev.folia.domain.model.TimedLine>,
        offsetMs: Long,
        keepWordTiming: Boolean,
    ): ParsedLyrics {
        val assembled = LyricAssembler.fromTimedLines(lines, offsetMs)
        return assembleParsed(assembled, 0L, keepWordTiming)
    }

    /** 解析好的逐字歌词：保留已有时轴与翻译 / 罗马音，仅补偏移和缺的逐字。 */
    private fun assembleParsed(parsed: ParsedLyrics, offsetMs: Long, keepWordTiming: Boolean): ParsedLyrics {
        val baseLines = if (keepWordTiming) parsed.lines else parsed.lines.map { it.copy(words = emptyList()) }
        val shifted: List<ParsedLyricLine> = LyricAssembler.offset(baseLines, offsetMs)
        val withWords = LyricAssembler.withEstimatedWords(shifted)
        return ParsedLyrics(
            lines = withWords,
            isWordByWord = withWords.any { it.words.isNotEmpty() },
        )
    }

    /** 设置里的首选格式排到最前，其余按默认顺序补齐。 */
    private fun resolveFormatOrder(values: Map<String, String>): List<LocalLyricFileFormat> {
        val preferred = values[FORMAT_ORDER_KEY]
            ?.let { ext -> LocalLyricFileFormat.entries.firstOrNull { it.extension == ext } }
            ?: return LocalLyricFormatOrder.DEFAULT
        return LocalLyricFormatOrder.normalize(listOf(preferred) + LocalLyricFormatOrder.DEFAULT)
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

    private companion object {
        const val FORMAT_ORDER_KEY = "local_lyric_format_order"
        const val GLOBAL_OFFSET_KEY = "global_lyric_timeline_offset_ms"
        const val KEEP_PROVIDER_WORD_TIMING_KEY = "keep_provider_word_timing"
        const val AUTO_USE_BEST_LYRIC_KEY = "auto_use_best_lyric"
        const val LYRIC_MATCH_PRIORITY_KEY = "lyric_match_priority"
        const val LOCAL_LYRICS_PRIORITY_KEY = "local_lyrics_priority"
    }
}
