package dev.folia.player.ui.player.monet

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.data.lyrics.LocalLyricFileResolver
import dev.folia.domain.lyrics.LocalLyricFileFormat
import dev.folia.domain.lyrics.icuFolia.IcuFolia
import dev.folia.domain.lyrics.LocalLyricFormatOrder
import dev.folia.domain.lyrics.LyricFormat
import dev.folia.domain.lyrics.LyricAssembler
import dev.folia.domain.lyrics.LyricWordSegmentation
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.Track
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.domain.repository.SettingsRepository
import dev.folia.player.integration.RunLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    /** 当前歌词的实际来源（歌词页签据此展示真实来源）。 */
    enum class LyricOrigin { LOCAL_FILE, ONLINE, NONE }

    sealed interface State {
        data object Idle : State
        data object Loading : State

        /** [trackId] 与 [lyrics] 成对出现：渲染层必须用同一首的 seed 去编译同一首的歌词。 */
        data class Ready(
            val lyrics: ParsedLyrics,
            val trackId: String,
            val origin: LyricOrigin = LyricOrigin.NONE,
            /** 本地 sidecar 命中的文件名；在线歌词为 null。 */
            val sourceName: String? = null,
            /** 本地 sidecar 的格式标签（LRC / VTT / TTML / QRC / YRC / KRC）；在线歌词为 null。 */
            val format: String? = null,
        ) : State
        data class Empty(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * 提前解析好的下一首。雾笺的排版要几十到几百毫秒，切歌那一瞬间再去解析就只能先空着；
     * 这里只做旁路缓存，不影响当前 [state]。
     */
    private val prefetchedMap = object : LinkedHashMap<String, LyricLoad.Ready>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricLoad.Ready>?): Boolean = size > 4
    }
    private val _prefetched = MutableStateFlow<Map<String, ParsedLyrics>>(emptyMap())
    val prefetched: StateFlow<Map<String, ParsedLyrics>> = _prefetched.asStateFlow()
    private val prefetching = mutableSetOf<String>()

    private var job: Job? = null
    private var loadedTrackId: String? = null

    init {
        // icu-folia 词典/模型异步就绪：如果当前已经显示的是就绪前加载的歌词，
        // 补烘焙一次 autoWordSegments（对应上游对 isIcuFoliaReady 的晚到重烘焙）。
        viewModelScope.launch {
            IcuFolia.ready.collect { ready ->
                if (!ready) return@collect
                val current = _state.value as? State.Ready ?: return@collect
                // 只有按词样式需要预切；Monet 等样式不因引擎就绪而重建歌词对象。
                val values = runCatching { settings.values.first() }.getOrNull().orEmpty()
                if (!LyricVisualStyle.fromKey(values[LyricStyleKeys.STYLE]).usesWordSegmentation) {
                    return@collect
                }
                // 词库加载在后台线程，但整首歌切词不能压在主线程：按需预热后 ready 会晚到，
                // 若在这里同步 bake，首次进入按词样式会造成一整首歌时长的卡顿。
                val baked = runCatching {
                    withContext(Dispatchers.Default) { IcuFolia.bake(current.lyrics) }
                }
                    .onFailure { RunLog.w(TAG, "ICU 晚到烘焙失败：${it.message ?: it.javaClass.simpleName}") }
                    .getOrDefault(current.lyrics)
                if (baked !== current.lyrics) {
                    _state.value = current.copy(lyrics = baked)
                }
            }
        }
        // 播放中切到按词样式（或切歌后）按需预热 icu-folia：只在有中日文歌词时加载。
        viewModelScope.launch {
            settings.values.collect { values ->
                val usesWords = LyricVisualStyle.fromKey(values[LyricStyleKeys.STYLE]).usesWordSegmentation
                if (usesWords) {
                    val ready = _state.value as? State.Ready
                    if (ready != null && LyricWordSegmentation.lyricsContainHanKana(ready.lyrics.lines)) {
                        IcuFolia.warmUp()
                    }
                }
            }
        }
    }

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
            prefetchedMap[track.id]?.let { cached ->
                showLyrics(track.id, cached.lyrics, cached.origin, cached.sourceName, cached.format)
                return@launch
            }
            // 切歌解析期间保留上一首的 Ready：把状态置成 Loading/空歌词会让舞台整段消失，
            // 在深色背景上就是一下黑闪。新歌词解析完成后与新的 trackId 一起原子替换，
            // 期间由舞台层做换歌淡入淡出（对齐上游 swapSong）。
            if (_state.value !is State.Ready) {
                _state.value = State.Loading
            }
            val loaded = try {
                loadLyrics(track)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                RunLog.e(TAG, "歌词加载异常 ${track.id.take(36)}", error)
                LyricLoad.None("歌词加载失败：${error.message ?: error.javaClass.simpleName}")
            }
            when (loaded) {
                is LyricLoad.Ready -> showLyrics(
                    track.id,
                    loaded.lyrics,
                    loaded.origin,
                    loaded.sourceName,
                    loaded.format,
                )
                is LyricLoad.None -> {
                    RunLog.w(TAG, "歌词为空 ${track.id.take(36)}：${loaded.message}")
                    _state.value = State.Empty(loaded.message)
                }
            }
        }
    }

    /**
     * 重新匹配当前曲目的歌词（歌词页签「重新匹配歌词」）：丢掉预取缓存与已载标记，
     * 清掉当前歌词状态后按当前设置重走一遍 sidecar / 在线匹配。
     */
    fun rematch(track: Track?) {
        if (track == null) return
        prefetchedMap.remove(track.id)
        prefetching.remove(track.id)
        _prefetched.value = prefetchedMap.mapValues { it.value.lyrics }
        loadedTrackId = null
        job?.cancel()
        _state.value = State.Loading
        load(track)
    }

    /**
     * 发布一首歌的歌词：按需烘焙 icu-folia 预切（未就绪时原样返回，ready 流补烘焙），
     * 然后交给各歌词样式。AI 自动分词已移除，不再读写分词记录或发起 AI 请求。
     */
    private suspend fun showLyrics(
        trackId: String,
        lyrics: ParsedLyrics,
        origin: LyricOrigin = LyricOrigin.NONE,
        sourceName: String? = null,
        format: String? = null,
    ) {
        val styleValues = runCatching { settings.values.first() }.getOrNull().orEmpty()
        val styleUsesWords = LyricVisualStyle.fromKey(styleValues[LyricStyleKeys.STYLE]).usesWordSegmentation
        if (styleUsesWords && LyricWordSegmentation.lyricsContainHanKana(lyrics.lines)) {
            IcuFolia.warmUp()
        }
        val baked = if (styleUsesWords) {
            runCatching { withContext(Dispatchers.Default) { IcuFolia.bake(lyrics) } }
                .onFailure { RunLog.w(TAG, "ICU 烘焙失败：${it.message ?: it.javaClass.simpleName}") }
                .getOrDefault(lyrics)
        } else {
            lyrics
        }
        _state.value = State.Ready(baked, trackId, origin, sourceName, format)
        RunLog.i(TAG, "歌词就绪 ${trackId.take(36)}：${baked.lines.size} 行")
    }

    /** 后台预解析下一首，只成功时入缓存；失败留给真正切过去时重试。 */
    fun prefetch(track: Track?) {
        if (track == null || track.id == loadedTrackId) return
        if (prefetchedMap.containsKey(track.id) || !prefetching.add(track.id)) return
        viewModelScope.launch {
            val loaded = runCatching { loadLyrics(track) }.getOrNull()
            prefetching.remove(track.id)
            if (loaded is LyricLoad.Ready) {
                prefetchedMap[track.id] = loaded
                _prefetched.value = prefetchedMap.mapValues { it.value.lyrics }
            }
        }
    }

    private sealed interface LyricLoad {
        data class Ready(
            val lyrics: ParsedLyrics,
            val origin: LyricOrigin = LyricOrigin.NONE,
            val sourceName: String? = null,
            val format: String? = null,
        ) : LyricLoad
        data class None(val message: String) : LyricLoad
    }

    private suspend fun loadLyrics(track: Track): LyricLoad {
        val values = settings.values.first()
        val order = resolveFormatOrder(values)
        val offsetMs = values[GLOBAL_OFFSET_KEY]?.toLongOrNull() ?: 0L
        val keepWordTiming = values[KEY_KEEP_PROVIDER_WORD_TIMING] != "false"
        val autoBest = values[KEY_AUTO_USE_BEST_LYRIC] != "false"
        val preferred = values[KEY_LYRIC_MATCH_PRIORITY]?.takeIf { it.isNotBlank() }
        val localPriority = values[KEY_LOCAL_LYRICS_PRIORITY] ?: "local"

        val onlineRef = OnlineTrackUri.parse(track.uri)
        RunLog.i(
            TAG,
            "开始解析 ${track.id.take(36)}：在线=${onlineRef != null} " +
                "平台=${onlineRef?.providerId ?: "-"} 文件=${track.fileName.take(20)}",
        )
        val local = withContext(Dispatchers.IO) {
            localLyrics.resolveDetailed(track, order)
        }?.takeIf { it.lyrics.lines.isNotEmpty() }
        fun localReady(): LyricLoad.Ready = LyricLoad.Ready(
            lyrics = assembleParsed(local!!.lyrics, offsetMs, keepWordTiming),
            origin = LyricOrigin.LOCAL_FILE,
            sourceName = local.fileName,
            format = local.format.displayLabel(),
        )

        val song = track.toOnlineSong()
        if (song != null) {
            // 在线曲：本地 sidecar（若有）优先，否则走平台歌词（仓库内已带磁盘缓存与跨源回退）。
            if (local != null) return localReady()
            return loadOnlineLyrics(song, offsetMs, keepWordTiming, preferred, autoBest)
        }

        // 本地文件曲：本地 sidecar 与「歌名+歌手+时长严格匹配」的在线歌词按设置决定先后。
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
                return LyricLoad.Ready(
                    lyrics = assembleParsed(it, offsetMs, keepWordTiming),
                    origin = LyricOrigin.ONLINE,
                )
            }
            val lines = result.lyrics?.takeIf { it.isNotEmpty() } ?: return null
            return LyricLoad.Ready(
                lyrics = assembleTimedLines(lines, offsetMs, keepWordTiming),
                origin = LyricOrigin.ONLINE,
            )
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

    private fun LyricFormat.displayLabel(): String = when (this) {
        LyricFormat.LRC, LyricFormat.ENHANCED_LRC -> "LRC"
        else -> name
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
                LyricLoad.Ready(
                    lyrics = assembleParsed(parsed, offsetMs, keepWordTiming),
                    origin = LyricOrigin.ONLINE,
                )
            lines.isNotEmpty() -> LyricLoad.Ready(
                lyrics = assembleTimedLines(lines, offsetMs, keepWordTiming),
                origin = LyricOrigin.ONLINE,
            )
            else -> {
                // 平台按 id 取词失败时再按「歌名 + 歌手 + 时长」严格匹配一次：
                // 队列 uri 缺身份参数、hash 失效、该平台没有这份歌词时都能兜住。
                RunLog.w(TAG, "平台歌词为空，改用歌名匹配：${song.sourceRef.providerId} ${song.name.take(20)}")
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
                        LyricLoad.Ready(
                            lyrics = assembleParsed(matched.parsed!!, offsetMs, keepWordTiming),
                            origin = LyricOrigin.ONLINE,
                        )
                    !matched?.lyrics.isNullOrEmpty() ->
                        LyricLoad.Ready(
                            lyrics = assembleTimedLines(matched.lyrics.orEmpty(), offsetMs, keepWordTiming),
                            origin = LyricOrigin.ONLINE,
                        )
                    else -> LyricLoad.None("暂无歌词")
                }
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        RunLog.e(TAG, "在线歌词加载异常 ${song.sourceRef.providerId}", error)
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

    /** 解析好的逐字歌词（YRC/QRC/KRC/结构化）：保留已有时轴与翻译/罗马音，仅补偏移和缺的逐字。 */
    private fun assembleParsed(parsed: ParsedLyrics, offsetMs: Long, keepWordTiming: Boolean): ParsedLyrics {
        // 「保留音源逐字时序」关闭：丢弃平台逐字，按行时长重新均匀铺开。
        val baseLines = if (keepWordTiming) parsed.lines else parsed.lines.map { it.copy(words = emptyList()) }
        val shifted: List<ParsedLyricLine> = LyricAssembler.offset(baseLines, offsetMs)
        val withWords = LyricAssembler.withEstimatedWords(shifted)
        return ParsedLyrics(
            lines = withWords,
            isWordByWord = withWords.any { it.words.isNotEmpty() },
        )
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
        const val TAG = "MonetLyrics"
        const val FORMAT_ORDER_KEY = "local_lyric_format_order"
        const val GLOBAL_OFFSET_KEY = "global_lyric_timeline_offset_ms"
        const val KEY_AUTO_USE_BEST_LYRIC = "auto_use_best_lyric"
        const val KEY_LYRIC_MATCH_PRIORITY = "lyric_match_priority"
        const val KEY_KEEP_PROVIDER_WORD_TIMING = "keep_provider_word_timing"
        const val KEY_LOCAL_LYRICS_PRIORITY = "local_lyrics_priority"
    }
}
