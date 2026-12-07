package dev.folia.player.ui

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Playlist
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import dev.folia.domain.repository.FavoritesRepository
import dev.folia.domain.repository.OnlineTrackCache
import dev.folia.domain.repository.PlaybackRestoreStore
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.PlaylistRepository
import dev.folia.domain.repository.QueueController
import dev.folia.domain.repository.RestoreState
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.repository.ScratchpadRepository
import dev.folia.player.integration.CoverLoader
import dev.folia.player.integration.LibraryCatalog
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 播放页 / 曲库的共享状态持有者：单向数据流，UI 只发意图、只读状态。
 * 这里只认 domain 契约（PlayerController/QueueController/MusicLibrary/…），
 * 不 import 引擎实现，也不持有任何 Android 视图类型。
 *
 * 新增能力（阶段二，接口缺口 G1–G10）：
 *  - 队列增删改（插队/移尾/删除/清空/重排/打乱）
 *  - 循环模式三态
 *  - 收藏 / 本地歌单
 *  - 播放位置与队列恢复（进程重启后回到上次位置）
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val player: PlayerController,
    private val queueController: QueueController,
    private val catalog: LibraryCatalog,
    private val favorites: FavoritesRepository,
    private val playlistRepository: PlaylistRepository,
    private val restore: PlaybackRestoreStore,
    private val coverLoader: CoverLoader,
    private val scratchpad: ScratchpadRepository,
    private val settings: SettingsRepository,
    private val onlineTrackCache: OnlineTrackCache,
) : ViewModel() {

    val snapshot: StateFlow<PlaybackSnapshot> = player.snapshot

    /** 只读队列镜像（来自 QueueController）。 */
    val queue: StateFlow<List<Track>> = queueController.queue

    /** 曲库快照：来自共享的 [LibraryCatalog]，首页 / 搜索 / 播放读同一份。 */
    val tracks: StateFlow<List<Track>> = catalog.tracks

    val scanning: StateFlow<Boolean> = catalog.scanning

    /** 音量是"设备当前值"，不进配方：配方描述音色，不描述听音环境。 */
    private val _volume = MutableStateFlow(1.0f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    private var restoredOnce = false

    val favoriteIds: StateFlow<Set<String>> = favorites.favoriteIds.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet(),
    )

    /** 全部便签（曲目 id → 文本）：列表页打「有便签」标记、播放页判断有没有内容。 */
    val scratchpadNotes: StateFlow<Map<String, String>> = scratchpad.notes.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap(),
    )

    val playlists: StateFlow<List<Playlist>> = playlistRepository.playlists.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList(),
    )

    /** 设置快照：本 VM 只读三处开关（自动跳过 / 启动自动播 / 扫描），不需要 UI 层参与。 */
    private val settingsValues = settings.values.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyMap(),
    )

    /** 连续自动跳过不可播放曲目的次数；播成功一首就清零，防止整库坏文件时无限跳。 */
    private var consecutiveAutoSkips = 0

    /** 播放淡入的协程：换歌时从 0 升到用户音量，用户自己拖音量则立即让位。 */
    private var fadeJob: Job? = null

    init {
        // `auto_skip_unplayable`：引擎报错时自动跳下一首（只读状态、不改播放核心）。
        viewModelScope.launch {
            player.snapshot.collect { state ->
                when (state.status) {
                    PlaybackStatus.ERROR -> {
                        val enabled = settingsValues.value["auto_skip_unplayable"] == "true"
                        if (enabled && consecutiveAutoSkips < MAX_AUTO_SKIPS) {
                            consecutiveAutoSkips++
                            player.next()
                        }
                    }
                    PlaybackStatus.PLAYING -> consecutiveAutoSkips = 0
                    else -> Unit
                }
            }
        }
    }

    init {
        // `playback_fade`：每首开始时把输出音量从 0 拉到用户音量（sonnet 的 playbackFade）。
        // 只在**换歌**时淡入：暂停后继续不重新淡入（否则每次按播放都像换了首歌）。
        viewModelScope.launch {
            var pending = false
            var lastId: String? = null
            player.snapshot.collect { state ->
                val id = state.currentTrack?.id
                if (id != null && id != lastId) {
                    lastId = id
                    pending = true
                }
                if (pending && state.status == PlaybackStatus.PLAYING) {
                    pending = false
                    if (settingsValues.value["playback_fade"] != "false") fadeIn()
                }
            }
        }
    }

    /**
     * 200ms 线性淡入（12 步）。步数不用再细：人耳在这个时长内分辨不出更细的
     * 音量台阶，只是多一倍主线程调度。音量由 ExoPlayer.setVolume 纯 JVM 调用。
     */
    private fun fadeIn() {
        fadeJob?.cancel()
        val target = _volume.value
        fadeJob = viewModelScope.launch {
            val steps = FADE_STEPS
            for (step in 1..steps) {
                player.setVolume(target * step / steps)
                delay(FADE_STEP_MS)
            }
            player.setVolume(target)
        }
    }

    init {
        // 进程重启后回到上次位置：监听状态与队列，节流落盘（G8）。
        viewModelScope.launch {
            combine(player.snapshot, queueController.queue) { s, q -> s to q }
                .debounce(RESTORE_PERSIST_DEBOUNCE_MS)
                .collect { (s, q) ->
                    when (s.status) {
                        PlaybackStatus.PLAYING, PlaybackStatus.PAUSED -> {
                            if (q.isEmpty()) restore.clear()
                            else restore.save(
                                RestoreState(
                                    trackIds = q.map { it.id },
                                    index = s.queueIndex.coerceIn(0, q.size - 1),
                                    positionMs = s.positionMs,
                                    repeatMode = s.repeatMode,
                                ),
                            )
                        }
                        else -> Unit
                    }
                }
        }
    }

    /** 最近一次曲库扫描完成时间；设置页「存储」显示「上次扫描」。 */
    val lastScanAt: StateFlow<Long?> = catalog.lastScanAt

    /** 开/关媒体库变更监听（设置 `local_library_auto_scan`）。 */
    fun setAutoScan(enabled: Boolean) = catalog.setAutoScan(enabled)

    /** 读媒体库（共享目录）；成功后首次恢复上次播放位置。权限缺失时保持空列表，不崩溃。 */
    fun refreshLibrary() {
        if (catalog.scanning.value) return
        viewModelScope.launch {
            catalog.refresh()
            if (!restoredOnce) {
                restoredOnce = true
                restoreIfNeeded()
            }
        }
    }

    fun playAt(index: Int) {
        val list = _tracksSnapshot()
        if (index !in list.indices) return
        player.setQueue(list, index)
    }

    /** 播放指定队列（歌单 / 搜索结果等），从 [startIndex] 起。 */
    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        player.setQueue(tracks, startIndex)
    }

    // ---- 在线播放（契约 01）----

    /** 正在准备（解析地址 + 落缓存）的在线歌；非 null 时 UI 显示「准备中」。 */
    private val _onlinePreparing = MutableStateFlow<OnlineSong?>(null)
    val onlinePreparing: StateFlow<OnlineSong?> = _onlinePreparing.asStateFlow()

    /** 在线播失败的原因（一次一句，消费后清空）。 */
    private val _onlineError = MutableStateFlow<String?>(null)
    val onlineError: StateFlow<String?> = _onlineError.asStateFlow()

    fun clearOnlineError() {
        _onlineError.value = null
    }

    /**
     * 播一首在线歌：解析地址 → 落本地缓存 → 以单曲队列起播。
     *
     * 引擎只吃本地 fd（见 [OnlineTrackCache] 的说明），所以这一步是串行的下载，
     * 期间用 [onlinePreparing] 告诉用户「在准备」，而不是让点击看起来没反应。
     */
    fun playOnline(song: OnlineSong, onStarted: (() -> Unit)? = null) {
        if (_onlinePreparing.value != null) return
        viewModelScope.launch {
            _onlinePreparing.value = song
            _onlineError.value = null
            try {
                val track = onlineTrackCache.prepare(song)
                player.setQueue(listOf(track), 0)
                // 起播之后再交给上层决定去哪：下载要几秒，先跳页会看到一页空白。
                onStarted?.invoke()
            } catch (error: OnlineProviderError) {
                _onlineError.value = "${song.name}：${error.message}"
            } catch (error: Exception) {
                _onlineError.value = "${song.name}：${error.message ?: "在线播放失败"}"
            } finally {
                _onlinePreparing.value = null
            }
        }
    }

    fun togglePlayback() = player.toggle()
    fun next() = player.next()
    fun previous() = player.previous()
    fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    fun setVolume(value: Float) {
        _volume.value = value.coerceIn(0f, 1f)
        fadeJob?.cancel()
        player.setVolume(_volume.value)
    }

    // ---- 循环 / 队列（G1/G2/G3）----

    fun cycleRepeatMode() {
        val next = when (snapshot.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        player.setRepeatMode(next)
    }

    fun setRepeatMode(mode: RepeatMode) = player.setRepeatMode(mode)

    // ---- 睡眠定时（命令面板 surface）：到点暂停，不卸载曲目 ----

    private val _sleepDeadline = MutableStateFlow<Long?>(null)

    /** 到点时间（epoch ms）；null = 未开启。UI 自己按秒算剩余，不在这里推 tick。 */
    val sleepDeadline: StateFlow<Long?> = _sleepDeadline.asStateFlow()

    private var sleepJob: Job? = null

    fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _sleepDeadline.value = null
            return
        }
        val deadline = System.currentTimeMillis() + minutes * 60_000L
        _sleepDeadline.value = deadline
        sleepJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            player.pause()
            _sleepDeadline.value = null
        }
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        _sleepDeadline.value = null
    }
    fun insertNext(track: Track) = queueController.insertNext(track)
    /**
     * 加入队列（`queue_default_behavior`）：默认接在队尾；设为「下一首」时插到当前曲目之后。
     *
     * 插队要保持**传入顺序**：`insertNext` 每次都插在当前曲之后，所以倒着插一遍，
     * 结果才是 t1,t2,t3（正着插会变成 t3,t2,t1）。队列为空时插队没有锚点，退回追加。
     */
    fun enqueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val insertNext = settingsValues.value["queue_default_behavior"] == "next" && queue.value.isNotEmpty()
        if (insertNext) {
            tracks.asReversed().forEach { queueController.insertNext(it) }
        } else {
            queueController.enqueue(tracks)
        }
    }
    fun moveToEnd(index: Int) = queueController.moveToEnd(index)
    fun moveToNext(index: Int) = queueController.moveToNext(index)
    fun removeAt(index: Int) = queueController.removeAt(index)
    fun clearQueue() = queueController.clear()
    fun reorder(from: Int, to: Int) = queueController.reorder(from, to)
    fun shuffle() = queueController.shuffle()

    // ---- 收藏 / 歌单（G6/G7）----

    fun toggleFavorite(trackId: String) = viewModelScope.launch { favorites.toggleFavorite(trackId) }

    // ---- 便签（scratchpad）----

    fun noteFlow(trackId: String) = scratchpad.note(trackId)

    fun saveNote(trackId: String, text: String) = viewModelScope.launch { scratchpad.save(trackId, text) }

    fun savePlaylist(playlist: Playlist) = viewModelScope.launch { playlistRepository.save(playlist) }

    fun deletePlaylist(id: String) = viewModelScope.launch { playlistRepository.delete(id) }

    /** 封面加载（G4）：由 UI 通过 remember + produceState 调用。 */
    suspend fun loadCover(albumId: Long, sizePx: Int): Bitmap? = coverLoader.load(albumId, sizePx)

    /**
     * 诊断：先给一行"当前状态"，再附上引擎最近日志，用户可直接复制，不必连 adb。
     */
    fun diagnostics(): String {
        val state = snapshot.value
        return buildString {
            appendLine("status=${state.status} pos=${state.positionMs}/${state.durationMs}ms")
            appendLine("xruns=${state.xruns} latency=${state.latencyMs}ms msg=${state.message}")
            appendLine("track=${state.currentTrack?.title ?: "-"} queue=${state.queueIndex + 1}/${state.queueSize} repeat=${state.repeatMode}")
            appendLine("---- engine log ----")
            append(player.dumpDiagnostics())
        }
    }

    private suspend fun restoreIfNeeded() {
        val tracks = _tracksSnapshot()
        if (tracks.isEmpty()) return
        val state = restore.restore.first() ?: return
        val byId = tracks.associateBy { it.id }
        val restored = state.trackIds.mapNotNull { byId[it] }
        if (restored.isEmpty()) {
            restore.clear()
            return
        }
        // `auto_play_on_launch`（契约 23 号通用组）：断点续播后是否直接出声。
        val autoPlay = settingsValues.value["auto_play_on_launch"] == "true"
        player.setQueue(restored, state.index.coerceIn(0, restored.size - 1), autoPlay = autoPlay)
        player.setRepeatMode(state.repeatMode)
        if (state.positionMs > 0) player.seekTo(state.positionMs)
        // 不在这里 clear：恢复后的位置由 init 的节流收集持续落盘，作为下次启动的起点。
    }

    override fun onCleared() {
        super.onCleared()
        // 不释放 player：它是 Application 级单例，界面销毁不代表播放结束。
    }

    private fun _tracksSnapshot(): List<Track> = catalog.tracks.value

    private companion object {
        /** 淡入总时长 ≈ 12 × 18ms ≈ 216ms。 */
        const val FADE_STEPS = 12
        const val FADE_STEP_MS = 18L
        const val RESTORE_PERSIST_DEBOUNCE_MS = 2000L

        /** 一次连续失败最多自动跳这么多次（4 首连坏基本可以判定是目录/解码问题，停下来更诚实）。 */
        const val MAX_AUTO_SKIPS = 3
    }
}
