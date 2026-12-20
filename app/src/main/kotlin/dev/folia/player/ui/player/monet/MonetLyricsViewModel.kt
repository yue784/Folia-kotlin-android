package dev.folia.player.ui.player.monet

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.folia.data.lyrics.LocalLyricFileResolver
import dev.folia.data.lyrics.LyricSegmentationAiClient
import dev.folia.domain.lyrics.LocalLyricFileFormat
import dev.folia.domain.lyrics.icuFolia.IcuFolia
import dev.folia.domain.lyrics.LocalLyricFormatOrder
import dev.folia.domain.lyrics.LyricAssembler
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.segmentation.AiServiceSettings
import dev.folia.domain.lyrics.segmentation.AutoLyricSegmentation
import dev.folia.domain.lyrics.segmentation.LyricSegmentation
import dev.folia.domain.lyrics.segmentation.LyricSegmentationPrompt
import dev.folia.domain.lyrics.segmentation.LyricSegmentationRecord
import dev.folia.domain.lyrics.segmentation.LyricSegmentationSource
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.Track
import dev.folia.domain.repository.LyricSegmentationRepository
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
    /** 每首歌保存的 AI / 手动分词记录。 */
    private val segmentations: LyricSegmentationRepository,
    /** AI 歌词分词（对应上游「AI 自动断句」）。 */
    private val segmentationAi: LyricSegmentationAiClient,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    sealed interface State {
        data object Idle : State
        data object Loading : State

        /** [trackId] 与 [lyrics] 成对出现：渲染层必须用同一首的 seed 去编译同一首的歌词。 */
        data class Ready(val lyrics: ParsedLyrics, val trackId: String) : State
        data class Empty(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** 手动 AI 分词 / 导入 / 重置的结果提示（设置 → 歌词的「AI 歌词分词」面板展示）。 */
    private val _segmentationNotice = MutableStateFlow<String?>(null)
    val segmentationNotice: StateFlow<String?> = _segmentationNotice.asStateFlow()

    /**
     * 提前解析好的下一首。雾笺的排版要几十到几百毫秒，切歌那一瞬间再去解析就只能先空着；
     * 这里只做旁路缓存，不影响当前 [state]。
     */
    private val prefetchedMap = object : LinkedHashMap<String, ParsedLyrics>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedLyrics>?): Boolean = size > 4
    }
    private val _prefetched = MutableStateFlow<Map<String, ParsedLyrics>>(emptyMap())
    val prefetched: StateFlow<Map<String, ParsedLyrics>> = _prefetched.asStateFlow()
    private val prefetching = mutableSetOf<String>()

    private var job: Job? = null
    private var loadedTrackId: String? = null

    /** 本会话里已经为哪些曲目发起过自动分词（对齐上游「每首歌只自动跑一次」）。 */
    private val autoSegmentationAttempted = mutableSetOf<String>()

    /** 当前在途的自动分词任务：关闭设置 / 离开按词样式 / 切歌时取消，不写盘也不扣费后白干。 */
    private var autoSegmentationJob: Job? = null
    private var autoSegmentationJobTrack: String? = null

    init {
        // icu-folia 词典/模型异步就绪：如果当前已经显示的是就绪前加载的歌词，
        // 补烘焙一次 autoWordSegments（对应上游对 isIcuFoliaReady 的晚到重烘焙）。
        viewModelScope.launch {
            IcuFolia.ready.collect { ready ->
                if (!ready) return@collect
                val current = _state.value as? State.Ready ?: return@collect
                val baked = runCatching { IcuFolia.bake(current.lyrics) }
                    .onFailure { RunLog.w(TAG, "ICU 晚到烘焙失败：${it.message ?: it.javaClass.simpleName}") }
                    .getOrDefault(current.lyrics)
                if (baked !== current.lyrics) {
                    _state.value = State.Ready(baked, current.trackId)
                }
            }
        }
        // 播放中才把「AI 自动断句」从关拨到开：当前这首已经加载好的歌词不会再走一遍 load，
        // 在开关打开的那一刻补一次判定（对应上游 hook 对 enabled 的响应）。
        viewModelScope.launch {
            var wasEnabled = false
            var wasUsesWords = false
            settings.values.collect { values ->
                val enabled = values[KEY_AUTO_SEGMENTATION] == "true"
                val usesWords = LyricVisualStyle.fromKey(values[LyricStyleKeys.STYLE]).usesWordSegmentation
                if (!enabled || !usesWords) {
                    // 关掉开关或切到不按词排版的样式：中止在途请求，并归还这首歌的「已试过」。
                    autoSegmentationJob?.cancel()
                    autoSegmentationJob = null
                    autoSegmentationJobTrack?.let { autoSegmentationAttempted.remove(it) }
                    autoSegmentationJobTrack = null
                }
                if (enabled && usesWords && (!wasEnabled || !wasUsesWords)) {
                    val ready = _state.value as? State.Ready
                    if (ready != null) {
                        val record = runCatching { segmentations.load(ready.trackId) }.getOrNull()
                        maybeAutoSegment(ready.trackId, ready.lyrics, hasRecord = record != null)
                    }
                }
                wasEnabled = enabled
                wasUsesWords = usesWords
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
                showLyrics(track.id, cached)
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
                is LyricLoad.Ready -> showLyrics(track.id, loaded.lyrics)
                is LyricLoad.None -> {
                    RunLog.w(TAG, "歌词为空 ${track.id.take(36)}：${loaded.message}")
                    _state.value = State.Empty(loaded.message)
                }
            }
        }
    }

    /**
     * 发布一首歌的歌词：先把已保存的分词记录贴到仍匹配的行上（上游 `applyLyricWordSegmentation`），
     * 再按「AI 自动断句」的开关决定要不要发起一次 AI 分词。
     */
    private suspend fun showLyrics(trackId: String, lyrics: ParsedLyrics) {
        // 先烘焙 icu-folia 预切（未就绪时原样返回，等 ready 流再补），再贴 AI/手动分词记录；
        // 用户保存的 wordSegments 优先级更高，bake 不会覆盖它。
        // 分词是可选的润色，绝不能让一次分词异常把歌词整个卡在 Loading。
        val baked = runCatching { withContext(Dispatchers.Default) { IcuFolia.bake(lyrics) } }
            .onFailure { RunLog.w(TAG, "ICU 烘焙失败：${it.message ?: it.javaClass.simpleName}") }
            .getOrDefault(lyrics)
        val record = runCatching { segmentations.load(trackId) }.getOrNull()
        val withSegmentation = if (record != null) {
            val lines = LyricSegmentation.apply(baked.lines, record)
            if (lines === baked.lines) baked else baked.copy(lines = lines)
        } else {
            baked
        }
        _state.value = State.Ready(withSegmentation, trackId)
        RunLog.i(TAG, "歌词就绪 ${trackId.take(36)}：${withSegmentation.lines.size} 行")
        maybeAutoSegment(trackId, baked, hasRecord = record != null)
    }

    /**
     * 「AI 自动断句」（对应上游 `useAutoLyricSegmentation`）：设置打开、这首歌没有保存过分词、
     * 本会话还没为它试过、歌词是中文 / 日文、并且填了 AI 服务密钥时，才发起一次分词。
     *
     * 只影响按词排版的样式（花火等走 `HanabiWordSegmentation.segmentLyricWords` 的样式读
     * `wordSegments`）。每首歌每个会话只试一次，失败后不会在重试循环里反复花钱。
     */
    private fun maybeAutoSegment(trackId: String, lyrics: ParsedLyrics, hasRecord: Boolean) {
        if (hasRecord || autoSegmentationAttempted.contains(trackId)) return
        autoSegmentationJob?.cancel()
        autoSegmentationJobTrack = trackId
        autoSegmentationJob = viewModelScope.launch {
            try {
                val values = settings.values.first()
                if (values[KEY_AUTO_SEGMENTATION] != "true") return@launch
                if (!LyricVisualStyle.fromKey(values[LyricStyleKeys.STYLE]).usesWordSegmentation) return@launch
                if (AiServiceSettings.configOf(values) == null) return@launch
                val lines = AutoLyricSegmentation.pickLines(
                    enabled = true,
                    hasRecord = hasRecord,
                    alreadyAttempted = autoSegmentationAttempted.contains(trackId),
                    lyrics = lyrics,
                    usesWords = true,
                ) ?: return@launch
                // 歌词/状态稳定一会儿再发请求，避免切歌瞬间的中间态触发一次付费请求。
                delay(AUTO_SEGMENT_SETTLE_MS)
                val ready = _state.value as? State.Ready
                if (ready == null || ready.trackId != trackId) return@launch
                if (!autoSegmentationAttempted.add(trackId)) return@launch
                runAutoSegmentation(trackId, lines)
            } catch (error: CancellationException) {
                // 被取消（关设置 / 切样式 / 切歌）的尝试不占「已试过」。
                autoSegmentationAttempted.remove(trackId)
                throw error
            }
        }
    }

    /** 调一次 AI 分词，成功则写盘并把结果贴到仍停在这一首的当前歌词上。 */
    private suspend fun runAutoSegmentation(trackId: String, lines: List<ParsedLyricLine>) {
        val result = try {
            segmentationAi.segment(lines.map { it.text })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val message = error.message ?: error.javaClass.simpleName
            Log.w(TAG, "AI 自动断句失败：$message")
            Toast.makeText(appContext, "AI 自动断句失败：$message", Toast.LENGTH_LONG).show()
            return
        }
        // 请求期间用户/别处已经保存过分词：不覆盖用户结果。
        if (runCatching { segmentations.load(trackId) }.getOrNull() != null) return
        val applied = applySegmentationRows(trackId, lines, result.boundaries)
        if (applied == 0) {
            Toast.makeText(appContext, "AI 自动断句没有返回可用结果", Toast.LENGTH_SHORT).show()
        } else {
            Log.i(TAG, "AI 自动断句完成：$trackId $applied 行")
        }
    }

    /** 把「与 [lines] 一一对应的边界」校验后写盘，并贴到当前歌词上（仍停在同一首才刷新画面）。 */
    private suspend fun applySegmentationRows(
        trackId: String,
        lines: List<ParsedLyricLine>,
        rows: List<List<String>?>,
    ): Int {
        val boundaries = LinkedHashMap<String, List<String>>()
        lines.forEachIndexed { index, line ->
            val row = rows.getOrNull(index) ?: return@forEachIndexed
            if (LyricSegmentation.isValidBoundaries(line.text, row)) {
                boundaries[LyricSegmentation.lineKey(line)] = row
            }
        }
        if (boundaries.isEmpty()) return 0
        val record = LyricSegmentationRecord(
            songKey = trackId,
            updatedAt = System.currentTimeMillis(),
            source = LyricSegmentationSource.AI,
            lines = boundaries,
        )
        runCatching { segmentations.save(record) }
            .onFailure { Log.w(TAG, "AI 分词记录保存失败：${it.message}") }
        // 歌曲已经切走也照样落盘（请求已经花掉，下次播到直接生效）；还停在这一首才刷新画面。
        val current = _state.value
        if (current is State.Ready && current.trackId == trackId) {
            val nextLines = LyricSegmentation.apply(current.lyrics.lines, record)
            if (nextLines !== current.lyrics.lines) {
                _state.value = State.Ready(current.lyrics.copy(lines = nextLines), trackId)
            }
        }
        return boundaries.size
    }

    private fun currentSegmentLines(): Pair<State.Ready, List<ParsedLyricLine>>? {
        val ready = _state.value as? State.Ready ?: return null
        val lines = ready.lyrics.lines.filter { it.text.isNotBlank() }
        return if (lines.isEmpty()) null else ready to lines
    }

    /** 手动入口：为当前歌曲复制完整分词提示词（含歌词行）。 */
    fun buildSegmentationPromptForCurrentSong(): String? {
        val (_, lines) = currentSegmentLines() ?: return null
        return LyricSegmentationPrompt.buildManualPrompt(lines.map { it.text })
    }

    /** 手动入口：不管自动开关/是否已保存，立即为当前歌曲跑一次 AI 分词并写盘。 */
    fun runManualSegmentation() {
        val (ready, lines) = currentSegmentLines() ?: run {
            _segmentationNotice.value = "当前没有可用的歌词行"
            return
        }
        autoSegmentationJob?.cancel()
        autoSegmentationJob = viewModelScope.launch {
            _segmentationNotice.value = "正在用 AI 分词…"
            try {
                val result = segmentationAi.segment(lines.map { it.text })
                val applied = applySegmentationRows(ready.trackId, lines, result.boundaries)
                _segmentationNotice.value = if (applied > 0) "AI 分词已应用：$applied 行" else "AI 分词没有返回可用结果"
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _segmentationNotice.value = "AI 分词失败：${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    /** 手动入口：导入外部模型给出的 JSON / 纯文本分词结果，并应用到当前歌词。 */
    fun importSegmentation(raw: String) {
        val (ready, lines) = currentSegmentLines() ?: run {
            _segmentationNotice.value = "当前没有可用的歌词行"
            return
        }
        val rows = LyricSegmentationPrompt.parseSegmentationRowsText(raw, lines.size)
            ?: run {
                _segmentationNotice.value = "分词结果格式不对或行数对不上（需要 JSON 或每行以 / 分隔）"
                return
            }
        val parsed = try {
            LyricSegmentationPrompt.parseSegmentationResponse(rows, lines.map { it.text })
        } catch (error: IllegalArgumentException) {
            _segmentationNotice.value = "分词结果无法对应到当前歌词：${error.message ?: "格式错误"}"
            return
        }
        viewModelScope.launch {
            val applied = applySegmentationRows(ready.trackId, lines, parsed.boundaries)
            _segmentationNotice.value = if (applied > 0) "已导入分词：$applied 行" else "分词结果没有可用行"
        }
    }

    /** 手动入口：删掉当前歌曲保存的分词记录，回到默认/ICU 分词。 */
    fun resetSegmentation() {
        val ready = _state.value as? State.Ready ?: run {
            _segmentationNotice.value = "当前没有可用的歌词"
            return
        }
        viewModelScope.launch {
            runCatching { segmentations.delete(ready.trackId) }
            autoSegmentationAttempted.remove(ready.trackId)
            val current = _state.value
            if (current is State.Ready && current.trackId == ready.trackId) {
                val cleared = current.lyrics.copy(
                    lines = current.lyrics.lines.map { it.copy(wordSegments = null) },
                )
                _state.value = State.Ready(cleared, current.trackId)
            }
            _segmentationNotice.value = "已重置当前歌曲的分词"
        }
    }

    /** 后台预解析下一首，只成功时入缓存；失败留给真正切过去时重试。 */
    fun prefetch(track: Track?) {
        if (track == null || track.id == loadedTrackId) return
        if (prefetchedMap.containsKey(track.id) || !prefetching.add(track.id)) return
        viewModelScope.launch {
            val loaded = runCatching { loadLyrics(track) }.getOrNull()
            prefetching.remove(track.id)
            if (loaded is LyricLoad.Ready) {
                prefetchedMap[track.id] = loaded.lyrics
                _prefetched.value = HashMap(prefetchedMap)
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
            localLyrics.resolve(track, order)
        }?.takeIf { it.lines.isNotEmpty() }

        val song = track.toOnlineSong()
        if (song != null) {
            // 在线曲：本地 sidecar（若有）优先，否则走平台歌词（仓库内已带磁盘缓存与跨源回退）。
            if (local != null) return LyricLoad.Ready(assembleParsed(local, offsetMs, keepWordTiming))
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
                return LyricLoad.Ready(assembleParsed(it, offsetMs, keepWordTiming))
            }
            val lines = result.lyrics?.takeIf { it.isNotEmpty() } ?: return null
            return LyricLoad.Ready(assembleTimedLines(lines, offsetMs, keepWordTiming))
        }

        if (localPriority == "online") {
            onlineMatched()?.let { return it }
            if (local != null) return LyricLoad.Ready(assembleParsed(local, offsetMs, keepWordTiming))
            return LyricLoad.None("暂无歌词")
        }
        if (local != null) return LyricLoad.Ready(assembleParsed(local, offsetMs, keepWordTiming))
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
            lines.isNotEmpty() -> LyricLoad.Ready(assembleTimedLines(lines, offsetMs, keepWordTiming))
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
        const val AUTO_SEGMENT_SETTLE_MS = 2_500L
        const val FORMAT_ORDER_KEY = "local_lyric_format_order"
        const val GLOBAL_OFFSET_KEY = "global_lyric_timeline_offset_ms"
        const val KEY_AUTO_SEGMENTATION = "auto_ai_lyric_segmentation"
        const val KEY_AUTO_USE_BEST_LYRIC = "auto_use_best_lyric"
        const val KEY_LYRIC_MATCH_PRIORITY = "lyric_match_priority"
        const val KEY_KEEP_PROVIDER_WORD_TIMING = "keep_provider_word_timing"
        const val KEY_LOCAL_LYRICS_PRIORITY = "local_lyrics_priority"
    }
}
