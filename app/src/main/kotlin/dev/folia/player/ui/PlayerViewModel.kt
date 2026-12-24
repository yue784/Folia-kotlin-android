package dev.folia.player.ui

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.lyrics.tempera.TemperaDrumHits
import dev.folia.domain.model.RealtimeFeatureSource
import dev.folia.domain.model.RealtimeFrame
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.PlayRecord
import dev.folia.domain.model.SongNoteEntry
import dev.folia.domain.model.SongNoteSort
import dev.folia.domain.model.SongNotes
import dev.folia.domain.model.RecentPlays
import dev.folia.domain.model.ScratchpadAddResult
import dev.folia.domain.model.ScratchpadEntry
import dev.folia.domain.model.ScratchpadTagState
import dev.folia.domain.model.ScratchpadTags
import dev.folia.domain.playback.AudioClock
import dev.folia.domain.model.Track
import dev.folia.player.integration.OnlineCoverStore
import dev.folia.domain.repository.FavoritesRepository
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.domain.repository.PlaybackRestoreStore
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.QueueController
import dev.folia.domain.repository.RestoreState
import dev.folia.domain.repository.RestoreTrack
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.repository.ListeningHistoryRepository
import dev.folia.domain.repository.ScratchpadRepository
import dev.folia.domain.repository.SongNotesRepository
import dev.folia.player.integration.CoverLoader
import dev.folia.player.integration.RunLog
import dev.folia.domain.lyrics.beatfx.BeatEffectIds
import dev.folia.domain.lyrics.beatfx.SmartBeatSettings
import dev.folia.player.integration.LibraryCatalog
import dev.folia.player.state.locator.LocatorPlaybackSnapshot
import dev.folia.player.state.locator.PlayingSongLocator
import dev.folia.player.state.locator.QueueSource
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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
    private val restore: PlaybackRestoreStore,
    private val coverLoader: CoverLoader,
    private val scratchpad: ScratchpadRepository,
    private val history: ListeningHistoryRepository,
    private val songNotes: SongNotesRepository,
    private val settings: SettingsRepository,
    /** 私人 FM 要按平台现要歌（推荐接口在数据层，由门面统一补封面 / 吞单平台失败）。 */
    private val online: OnlineMusicFacade,
    /** 实时频谱（智能动感）：只在播放页可见时采样。 */
    private val realtime: RealtimeFeatureSource,
    /** 曲目分析档案：花火读整曲节拍表做随拍烟花。 */
    private val featureRepo: AudioFeatureRepository,
    /** 全应用统一的连续音频时钟：歌词逐字 / 换行过渡 / 拍点相位共用同一个时间源。 */
    private val audioClock: AudioClock,
    /** 「定位正在播放」的全局服务：绑定播放现场并接收来源登记。 */
    private val locator: PlayingSongLocator,
) : ViewModel() {

    val snapshot: StateFlow<PlaybackSnapshot> = player.snapshot

    /** 连续音频时钟（与引擎同源、无锁可读）：Compose 歌词层每帧读它，而不是离散的 snapshot.positionMs。 */
    val lyricClock: AudioClock get() = audioClock

    /** 律动视效的输入；没在看播放页时恒为静音。 */
    val realtimeFrame: StateFlow<RealtimeFrame> = realtime.frames

    /**
     * 花火的随拍节拍表（毫秒）。按当前曲目从分析档案读，分析结果落库后自动更新；
     * 没分析过 / 在线歌 / 空拍都发空表——花火会退化成不随拍，画面照常。
     */
    data class BeatGrid(val beatsMs: List<Long> = emptyList(), val downbeatsMs: List<Long> = emptyList())

    private val _hanabiBeats = MutableStateFlow(BeatGrid())
    val hanabiBeats: StateFlow<BeatGrid> = _hanabiBeats.asStateFlow()

    /** 凝彩「墨染奥行」的鼓点时间线（秒）；没有分析结果时为 null。 */
    private val _temperaDrumHits = MutableStateFlow<TemperaDrumHits?>(null)
    val temperaDrumHits: StateFlow<TemperaDrumHits?> = _temperaDrumHits.asStateFlow()

    /**
     * 播放页进入/离开时调用。
     *
     * 显式开关而不是「有订阅就采」：StateFlow 的订阅者数量在 Compose 里很难精确
     * 对应「页面是否可见」（预览、重组都会短暂订阅），用生命周期直接控更可靠。
     */
    fun setBeatVisualizerActive(active: Boolean) {
        realtime.setSamplingEnabled(active)
    }

    /** 只读队列镜像（来自 QueueController）。 */
    val queue: StateFlow<List<Track>> = queueController.queue

    /** 提供给 locator 的现场读取器（队列取同一个 List 实例，用于判定是否真的换过队列）。 */
    private val locatorPlayback: () -> LocatorPlaybackSnapshot = {
        LocatorPlaybackSnapshot(
            currentSongId = snapshot.value.currentTrack?.id,
            queue = queue.value,
        )
    }

    /**
     * 私人 FM 会话：非 null 表示「现在这条队列是电台」。
     *
     * 电台不是普通歌单——队列播到快见底时要向平台再要一批（[watchFmRefill]），
     * 而点开任何一张歌单 / 搜索结果都会结束它（见 [leaveFm]）。
     */
    data class FmState(
        val providerId: String,
        val label: String,
        val loading: Boolean = false,
        val error: String? = null,
    )

    private val _fm = MutableStateFlow<FmState?>(null)
    val fm: StateFlow<FmState?> = _fm.asStateFlow()

    /** FM 的续歌协程与「正在要歌」闸门：同一时刻只发一次请求。 */
    private var fmJob: Job? = null
    private var fmRefilling = false

    /** 曲库快照：来自共享的 [LibraryCatalog]，首页 / 搜索 / 播放读同一份。 */
    val tracks: StateFlow<List<Track>> = catalog.tracks

    val scanning: StateFlow<Boolean> = catalog.scanning

    /** 音量是"设备当前值"，不进配方：配方描述音色，不描述听音环境。 */
    private val _volume = MutableStateFlow(1.0f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    /** 上次现场是否已经处理过：在这之前不写盘，免得空队列先把存档抹掉。 */
    private var restoreDone = false

    /**
     * 平台侧红心的本地投影：值同样是队列里的 track id（`online:<平台>:<mediaId>`）。
     *
     * 为什么不在本地收藏表里存：那是「本机喜欢」，与「NAS 上真的收藏了」是两件事。
     * 分开存，取消收藏时不会留下一条指向本机不存在的曲目的幽灵记录。
     *
     * 声明在 [favoriteIds] 之前：后者在初始化时就要读到它（Kotlin 的属性按书写顺序赋值）。
     */
    private val onlineLikedIds = MutableStateFlow<Set<String>>(emptySet())

    /** 哪些平台的红心已经拉过一次；[likesLoading] 防止连续切歌时并发重复拉。 */
    private val likesLoadedProviders = mutableSetOf<String>()
    private var likesLoading = false

    val favoriteIds: StateFlow<Set<String>> =
        combine(favorites.favoriteIds, onlineLikedIds) { local, remote -> local + remote }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    /** 全部便签（曲目 id → 文本）：列表页打「有便签」标记、播放页判断有没有内容。 */
    val scratchpadNotes: StateFlow<Map<String, String>> = scratchpad.notes.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap(),
    )

    /** 全部标签（全局标签表 + 每个标签下的曲目）：速记簿标签编辑与首页 Folia「标签」页共用。 */
    val scratchpadTags: StateFlow<ScratchpadTagState> = scratchpad.tags.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), ScratchpadTagState(),
    )

    /** 速记簿里收进的歌（按收集先后；界面按来源分组）。 */
    val scratchpadEntries: StateFlow<List<ScratchpadEntry>> = scratchpad.entries.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList(),
    )

    /** 听歌档案（作用域 key → 播放记录）：播放历史页 / 探索页最近播放共用。 */
    val listeningHistory: StateFlow<Map<String, List<PlayRecord>>> = history.plays.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap(),
    )

    /** 歌曲评论（时刻）：trackId → 条目。 */
    val comments: StateFlow<Map<String, SongNoteEntry>> = songNotes.entries.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap(),
    )

    /** 设置快照：本 VM 只读三处开关（自动跳过 / 启动自动播 / 扫描），不需要 UI 层参与。 */
    private val settingsValues = settings.values.stateIn(
        viewModelScope, SharingStarted.Eagerly, emptyMap(),
    )

    /** 连续自动跳过不可播放曲目的次数；播成功一首就清零，防止整库坏文件时无限跳。 */
    private var consecutiveAutoSkips = 0

    /** 「准备中」提示的守卫协程：出声 / 失败 / 超时任一发生就收掉。 */
    private var preparingJob: Job? = null

    /** 每次起播 +1，用来判断「这条提示还是不是当前这次的」。 */
    private var prepareToken = 0L


    init {
        startListeningRecorder()
        // 花火随拍 / 凝彩墨染 / 时计鼓面：当前曲目的拍点与鼓点落库后推给歌词层。
        // 用 flatMapLatest 语义的手动 collect，换歌时取消上一首的观察，避免旧档案覆盖新曲。
        // 注意这里必须用 [Track.stableId]：分析结果（Room 主键）按 stableId 写入
        // （本地曲目是 `local:<sha256>`，在线曲目是 `online:<provider>:<mediaId>`），
        // 用 MediaStore 的 [Track.id] 去查本地曲目永远查不到，鼓点会一直为空。
        var beatJob: kotlinx.coroutines.Job? = null
        viewModelScope.launch {
            snapshot.map { it.currentTrack?.stableId }.distinctUntilChanged().collect { id ->
                beatJob?.cancel()
                _hanabiBeats.value = BeatGrid()
                _temperaDrumHits.value = null
                if (id == null) return@collect
                val smart = SmartBeatSettings.fromSettings(settingsValues.value)
                RunLog.i(
                    "SmartBeat",
                    "曲目 ${id.take(24)} 模式=${smart.mode.key} 鼓面强度=${smart.strengthOf(BeatEffectIds.PENDOLO_DRUMHEAD)}",
                )
                beatJob = launch {
                    var lastLogged = ""
                    featureRepo.observe(id).distinctUntilChanged().collect { profile ->
                        val dsp = profile?.dsp
                        _hanabiBeats.value = if (dsp == null) BeatGrid() else
                            BeatGrid(dsp.beatGridMs, dsp.downbeatsMs)
                        val hits = profile?.heavy?.drumHits.orEmpty()
                        _temperaDrumHits.value = if (hits.isEmpty()) null else TemperaDrumHits(
                            times = DoubleArray(hits.size) { hits[it].tMs / 1000.0 },
                            strengths = DoubleArray(hits.size) { hits[it].strength.toDouble() },
                            kinds = IntArray(hits.size) { hits[it].kind },
                        )
                        // 只记变化，便于真机日志定位「没鼓点」是没分析、失败还是空结果。
                        val heavy = profile?.heavy
                        val signature = "${heavy?.status}:${hits.size}:${heavy?.lastError.orEmpty().take(60)}"
                        if (profile != null && signature != lastLogged) {
                            lastLogged = signature
                            RunLog.i("Analysis", "鼓点 ${id.take(24)}：${hits.size} 个，状态=${heavy?.status} ${heavy?.lastError.orEmpty().take(60)}")
                        }
                    }
                }
            }
        }
    }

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
        // 进程重启后先把上次的现场摆回去，再开始记录新的现场。
        // 顺序不能反：先开记录的话，启动瞬间那条「空队列」会立刻把存档抹掉。
        viewModelScope.launch {
            restoreLastSession()
            persistPlayback()
        }
    }

    init {
        // 「定位正在播放」：绑定现场读取器；当前曲 / 队列一变就把结果喂给 locator
        // （含接管待登记的队列来源、作废换歌前的定位请求）。
        locator.bindPlayback(locatorPlayback)
        viewModelScope.launch {
            combine(
                queue,
                snapshot.map { it.currentTrack?.id }.distinctUntilChanged(),
            ) { _, _ -> Unit }.collect { locator.onPlaybackChanged() }
        }
    }

    init {
        // 第一次播到某个平台的在线歌时，把那边的收藏拉一遍，把心点亮。
        // 放在「当前曲」上而不是启动时：没登录 / 没播过在线歌的用户不该为此多付一次请求。
        viewModelScope.launch {
            snapshot.map { it.currentTrack }.distinctUntilChanged().collect { track ->
                loadLikesIfNeeded(track)
            }
        }
    }

    /** 最近一次曲库扫描完成时间；设置页「存储」显示「上次扫描」。 */
    val lastScanAt: StateFlow<Long?> = catalog.lastScanAt

    /** 开/关媒体库变更监听（设置 `local_library_auto_scan`）。 */
    fun setAutoScan(enabled: Boolean) = catalog.setAutoScan(enabled)

    /** 读媒体库（共享目录）。恢复上次现场不再挂在这里：它跟「扫没扫描到本地歌」无关。 */
    fun refreshLibrary() {
        if (catalog.scanning.value) return
        viewModelScope.launch { catalog.refresh() }
    }

    fun playAt(index: Int) {
        val list = _tracksSnapshot()
        if (index !in list.indices) return
        noteSource(QueueSource.None, list)
        leaveFm()
        clearOnlinePreparing()
        player.setQueue(list, index)
    }

    /** 播放指定队列（歌单 / 搜索结果等），从 [startIndex] 起；[source] 决定是否登记定位来源。 */
    fun playQueue(tracks: List<Track>, startIndex: Int = 0, source: QueueSource = QueueSource.Keep) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        noteSource(source, tracks)
        leaveFm()
        clearOnlinePreparing()
        player.setQueue(tracks, startIndex)
    }

    /** 真正换队列前把「想登记的来源」交给 locator；Keep 不动当前来源。 */
    private fun noteSource(source: QueueSource, tracks: List<Track>) {
        when (source) {
            QueueSource.Keep -> Unit
            QueueSource.None -> locator.noteQueueStarted(null, tracks)
            is QueueSource.Collection -> locator.noteQueueStarted(source.collection, tracks)
        }
    }

    /**
     * 收掉「准备中」提示。
     *
     * 用自增 token 而不是「直接把值置空」：切歌时旧的守卫协程被 cancel 后
     * 还会执行 finally，如果它无条件置空，会把新一首刚设上的提示一起抹掉。
     */
    private fun clearOnlinePreparing() {
        prepareToken += 1
        preparingJob?.cancel()
        preparingJob = null
        _onlinePreparing.value = null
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
     * 播一首在线歌：以单曲队列起播（保留给「搜索里点一首」这类单点场景）。
     *
     * 不再预下载：队列里放 `folia-online://` 占位，引擎播到时才解析地址
     * （见 [OnlineAudioResolver] 与 [playOnlineQueue]）。
     */
    fun playOnline(
        song: OnlineSong,
        onStarted: (() -> Unit)? = null,
        source: QueueSource = QueueSource.None,
    ) {
        playOnlineQueue(listOf(song), 0, source = source)
        // 起播之后再交给上层决定去哪：解析要一两秒，先跳页会看到一页空白。
        onStarted?.invoke()
    }

    /**
     * 整张在线歌单起播：**整批**换成占位 Track 一次入队，播到 [startIndex] 那首。
     *
     * 这是「一次只能播一首」的修复口：曲目不再逐首下载、也不再一首一队列，
     * 切歌 / 下一首 / 随机都由引擎在这条队列里走，每首播到时懒解析地址。
     */
    fun playOnlineQueue(
        songs: List<OnlineSong>,
        startIndex: Int = 0,
        source: QueueSource = QueueSource.Keep,
    ) {
        if (songs.isEmpty()) return
        leaveFm()
        val tracks = songs.map { it.toQueueTrack() }
        val index = startIndex.coerceIn(0, tracks.lastIndex)
        noteSource(source, tracks)
        // 在线曲要现场取流（未命中缓存时还要等签名 / 重定向），这几百毫秒到两秒里
        // 界面给一个「准备中」，而不是让点击看起来没反应。出声、失败、超时都会清掉。
        val token = ++prepareToken
        _onlinePreparing.value = songs.getOrNull(index)
        preparingJob?.cancel()
        preparingJob = viewModelScope.launch {
            try {
                withTimeoutOrNull(PREPARE_TIMEOUT_MS) {
                    snapshot.first {
                        it.status == PlaybackStatus.PLAYING || it.status == PlaybackStatus.ERROR
                    }
                }
            } finally {
                // 只清自己这一次的提示：期间可能已经切到别的歌。
                if (prepareToken == token) _onlinePreparing.value = null
            }
        }
        player.setQueue(tracks, index)
    }

    /** 整张在线歌单入队（不抢播）：走统一的 [enqueue] 语义（队尾 / 下一首按设置）。 */
    fun enqueueOnline(songs: List<OnlineSong>) {
        if (songs.isEmpty()) return
        enqueue(songs.map { it.toQueueTrack() })
    }

    /** 在线歌 → 队列里的 [Track]：uri 是占位地址，封面 / 元数据照常带。 */
    private fun OnlineSong.toQueueTrack(): Track {
        val ref = sourceRef
        val cover = album?.coverUrl?.takeIf { it.isNotBlank() }
        return Track(
            id = "online:${ref.providerId}:${ref.mediaId}",
            uri = OnlineTrackUri.build(this),
            title = name,
            artist = artistText.ifBlank { "未知歌手" },
            album = album?.name.orEmpty(),
            durationMs = durationMs,
            // 合成专辑 id：播放页 / 队列 / 胶囊按它走同一个 loadCover(albumId)，拿到远端封面。
            albumId = cover?.let { OnlineCoverStore.albumIdFor(it) } ?: -1L,
            coverUrl = cover,
        )
    }

    // ---- 私人 FM ----

    /**
     * 起播某平台的私人 FM：先要一批（十几到几十首），整批入队，播完前自动续。
     *
     * 失败如实报在 [FmState.error] 里（未登录 / 会员 / 网络），界面据它显示一句原因，
     * 而不是「点了没反应」。
     */
    fun startPersonalFm(providerId: String) {
        val label = online.providers().firstOrNull { it.id == providerId }?.displayName ?: providerId
        if (_fm.value?.providerId == providerId && _fm.value?.loading == true) return
        _fm.value = FmState(providerId, label, loading = true)
        viewModelScope.launch {
            runCatching { online.personalFm(providerId) }
                .onSuccess { songs ->
                    if (songs.isEmpty()) {
                        _fm.value = FmState(providerId, label, error = "$label 这次没有给出推荐")
                        return@onSuccess
                    }
                    // 先起播再记状态：playOnlineQueue 会 leaveFm()，顺序反过来会把刚设的状态清掉。
                    playOnlineQueue(songs, 0)
                    _fm.value = FmState(providerId, label)
                    watchFmRefill(providerId)
                }
                .onFailure { error ->
                    _fm.value = FmState(
                        providerId = providerId,
                        label = label,
                        error = error.message ?: "$label 私人 FM 打不开",
                    )
                }
        }
    }

    /** 退出电台（点开别的歌单、按返回时调用）。 */
    fun stopPersonalFm() {
        leaveFm()
        _fm.value = null
    }

    /** 收起一句失败说明（错误只可能出现在起播前，此时没有在播的电台）。 */
    fun clearFmError() {
        if (_fm.value?.error != null) _fm.value = null
    }

    private fun leaveFm() {
        fmJob?.cancel()
        fmJob = null
        fmRefilling = false
        if (_fm.value != null && _fm.value?.loading != true) _fm.value = null
    }

    /**
     * 续歌：队列里剩下的歌少于 3 首时向平台再要一批。
     *
     * 用「当前曲在队列里的位置」算剩余，而不是队列长度：电台不会把已播的删掉，
     * 只看长度会在队列很长时永远不续、很短时反复续。
     */
    private fun watchFmRefill(providerId: String) {
        fmJob?.cancel()
        fmJob = viewModelScope.launch {
            combine(queue, snapshot.map { it.currentTrack?.id }.distinctUntilChanged()) { list, id -> list to id }
                .collect { (list, currentId) ->
                    val index = list.indexOfFirst { it.id == currentId }
                    val remaining = if (index < 0) list.size else list.size - index - 1
                    if (remaining <= 2) refillFm(providerId)
                }
        }
    }

    private fun refillFm(providerId: String) {
        if (fmRefilling) return
        fmRefilling = true
        viewModelScope.launch {
            // 队列里是 `online:provider:mediaId`，推荐接口要的是 `provider:mediaId`。
            val existing = queue.value.mapNotNull { track ->
                track.id.takeIf { it.startsWith("online:") }?.removePrefix("online:")
            }.toSet()
            runCatching { online.personalFm(providerId, existing) }
                .onSuccess { songs -> if (songs.isNotEmpty()) enqueueOnline(songs) }
                .onFailure { /* 续歌失败不打断播放：下一首播完还会再试 */ }
            fmRefilling = false
        }
    }

    fun togglePlayback() = player.toggle()
    fun next() = player.next()
    fun previous() = player.previous()
    fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    fun setVolume(value: Float) {
        _volume.value = value.coerceIn(0f, 1f)
        // 音量立即生效；淡入淡出统一由播放引擎的 DSP 处理（见 CrossfadeEngine）。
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

    /**
     * 队列浮岛点行播放：直接切到**队列**第 [index] 首（`QueueController.playAt`）。
     * 注意不是上面的 `playAt`（那个是曲库下标），也不走 `playQueue`（那会重装队列 / 退出私人 FM）。
     */
    fun playQueueAt(index: Int) = queueController.playAt(index)

    // ---- 收藏 / 歌单（G6/G7）----

    /**
     * 红心。
     *
     * 本地曲目写本地收藏表；能写收藏的在线平台（目前是飞牛）写回平台，
     * 其余在线平台没有这套写接口，那颗心在界面上是压暗的（见 [canLike]）。
     *
     * 先在本地翻面、失败再翻回去：收藏是一次点击就该有反馈的操作，
     * 等一个 NAS 往返（中继上可能几百毫秒）才亮，手感会很迟钝。
     */
    fun toggleFavorite(trackId: String) {
        val track = queue.value.firstOrNull { it.id == trackId }
            ?: snapshot.value.currentTrack?.takeIf { it.id == trackId }
        applyFavorite(trackId, track)
    }

    /**
     * 直接用一首已知 [track] 切换红心（集合 / 歌单 / 探索的聚焦卡，不需要先把它放进队列）。
     * 规则与 [toggleFavorite] 的 id 版相同：在线且平台支持写喜欢走平台并失败回滚，其余写本地收藏表。
     */
    fun toggleFavorite(track: Track) {
        applyFavorite(track.id, track)
    }

    /** 集合 / 歌单 / 探索看到在线曲目时按需拉一次该平台的已喜欢列表（每平台一次，失败不打扰）。 */
    fun ensureLikesLoaded(track: Track) {
        loadLikesIfNeeded(track)
    }

    private fun applyFavorite(trackId: String, track: Track?) {
        val ref = track?.uri?.let(OnlineTrackUri::parse)
        if (ref != null && likesSupported(ref.providerId)) {
            val liked = trackId !in favoriteIds.value
            onlineLikedIds.update { if (liked) it + trackId else it - trackId }
            viewModelScope.launch {
                runCatching { online.setLiked(ref.providerId, ref.mediaId, liked) }
                    .onFailure {
                        // 没写成就把心放回原样：宁可显示「没收藏」，也不要显示一个假的已收藏。
                        onlineLikedIds.update { set -> if (liked) set - trackId else set + trackId }
                    }
            }
            return
        }
        viewModelScope.launch { favorites.toggleFavorite(trackId) }
    }

    /** 这首歌的红心能不能真的写回去（本地曲目恒为 true；在线歌看平台能力）。 */
    fun canLike(track: Track?): Boolean {
        if (track == null) return false
        val ref = OnlineTrackUri.parse(track.uri) ?: return true
        return likesSupported(ref.providerId)
    }

    private fun likesSupported(providerId: String): Boolean =
        online.capabilitiesOf(providerId)?.likes == true

    /** 首次播到这个平台的歌时拉一遍已收藏的曲目；失败就当作都没收藏，不打扰用户。 */
    private fun loadLikesIfNeeded(track: Track?) {
        val ref = track?.uri?.let(OnlineTrackUri::parse) ?: return
        if (!likesSupported(ref.providerId)) return
        if (ref.providerId in likesLoadedProviders || likesLoading) return
        likesLoading = true
        viewModelScope.launch {
            val ids = runCatching { online.likedIds(ref.providerId) }.getOrDefault(emptySet())
            if (ids.isNotEmpty()) {
                val prefix = "online:${ref.providerId}:"
                onlineLikedIds.update { it + ids.map { id -> prefix + id } }
            }
            likesLoadedProviders += ref.providerId
            likesLoading = false
        }
    }

    // ---- 便签（scratchpad）----

    fun noteFlow(trackId: String) = scratchpad.note(trackId)

    fun saveNote(trackId: String, text: String) = viewModelScope.launch { scratchpad.save(trackId, text) }

    /** 给一首歌加标签（[tag] 可带 #；空闲/重复/超上限由仓库规则忽略）。 */
    fun addTag(trackId: String, tag: String) = viewModelScope.launch { scratchpad.addTag(trackId, tag) }

    /** 从一首歌移除标签。 */
    fun removeTag(trackId: String, tag: String) = viewModelScope.launch { scratchpad.removeTag(trackId, tag) }

    // ---- 速记簿条目 / 听歌档案 ----

    /** 收进速记簿（按曲目 id 去重）。回调给出本次收下 / 重复 / 拒绝计数。 */
    fun collectToScratchpad(tracks: List<Track>, origin: String? = null, onResult: (ScratchpadAddResult) -> Unit = {}) {
        if (tracks.isEmpty()) return
        viewModelScope.launch { onResult(scratchpad.collect(tracks, origin)) }
    }

    fun collectToScratchpad(track: Track, origin: String? = null, onResult: (ScratchpadAddResult) -> Unit = {}) =
        collectToScratchpad(listOf(track), origin, onResult)

    fun removeScratchpadEntries(keys: Set<String>) {
        if (keys.isEmpty()) return
        viewModelScope.launch { scratchpad.removeEntries(keys) }
    }

    fun moveScratchpadEntries(groupKey: String, movingKeys: List<String>, targetIndex: Int) {
        viewModelScope.launch { scratchpad.moveWithinGroup(groupKey, movingKeys, targetIndex) }
    }

    fun clearScratchpadEntries() = viewModelScope.launch { scratchpad.clearEntries() }

    // ---- 评论 / 标签（时刻页）----

    /** 写一条评论（[atMs] 为挂的时刻，毫秒；空文本且没挂时刻时不写）。 */
    fun writeComment(track: Track, text: String, atMs: Long? = null) {
        viewModelScope.launch { songNotes.writeComment(track, text, atMs) }
    }

    fun rewriteComment(trackId: String, commentId: String, text: String) {
        viewModelScope.launch { songNotes.rewriteComment(trackId, commentId, text) }
    }

    fun eraseComment(trackId: String, commentId: String) {
        viewModelScope.launch { songNotes.eraseComment(trackId, commentId) }
    }

    /** 给一首歌打标签（同时把曲目快照记进评论库，时刻页才能显示歌名与封面）。 */
    fun tagSong(track: Track, rawTag: String) {
        viewModelScope.launch {
            songNotes.ensureTrack(track)
            scratchpad.addTag(track.id, rawTag)
        }
    }

    fun untagSong(trackId: String, rawTag: String) = viewModelScope.launch { scratchpad.removeTag(trackId, rawTag) }

    /** 别名：首页标签卡的标签筛选也要用。 */
    fun renameTag(key: String, rawNewName: String) = viewModelScope.launch {
        scratchpad.updateTags { ScratchpadTags.renameTag(it, key, rawNewName) }
    }

    fun deleteTag(key: String) = viewModelScope.launch {
        scratchpad.updateTags { ScratchpadTags.deleteTag(it, key) }
    }

    fun moveTag(key: String, delta: Int) = viewModelScope.launch {
        scratchpad.updateTags { ScratchpadTags.moveTag(it, key, delta) }
    }

    // ---- 队列整体顺序与速记簿播放动作 ----

    /** 播放一首（已在队列里就跳过去；不在就接在队尾再跳过去，不换队）。 */
    fun playNow(track: Track) {
        val q = queue.value
        val at = q.indexOfFirst { it.id == track.id }
        if (at >= 0) playQueueAt(at) else playQueue(q + track, q.size)
    }

    /** 把队列整体换成 [order]（等长同集）：用逐次 reorder 落地，交给引擎维护当前曲下标。 */
    fun setQueueOrder(order: List<Track>) {
        val working = queue.value.toMutableList()
        if (order.size != working.size) return
        for (i in order.indices) {
            val target = order[i]
            var j = i
            while (j < working.size && working[j].id != target.id) j++
            if (j == working.size) return
            if (j != i) {
                queueController.reorder(j, i)
                val moved = working.removeAt(j)
                working.add(i, moved)
            }
        }
    }

    /** 移出队列里的若干位置（一次调用，按原下标降序删，避免错位）。 */
    fun removeQueuePositions(indices: Collection<Int>) {
        indices.distinct().sortedDescending().forEach { idx ->
            if (idx in queue.value.indices) queueController.removeAt(idx)
        }
    }

    /** 下一首播放：把指定曲目挪到当前曲之后（按目标顺序逐个重排，交给上层算好）。 */
    fun moveQueuePositions(indices: Collection<Int>, target: Int) {
        val working = queue.value.toMutableList()
        if (working.isEmpty()) return
        val items = indices.filter { it in working.indices }.sorted().map { working[it] }
        if (items.isEmpty()) return
        val rest = working.filterIndexed { i, _ -> i !in indices }
        val at = target.coerceIn(0, rest.size)
        val next = rest.take(at) + items + rest.drop(at)
        if (next == working) return
        setQueueOrder(next)
    }

    /** 从播放历史里删除这些歌（全部作用域一起忘掉）。 */
    fun forgetPlays(songIds: Set<String>) {
        if (songIds.isEmpty()) return
        viewModelScope.launch { history.forget(songIds) }
    }

    /**
     * 听歌记录器（对应 major `useRecentPlaysRecorder`）：
     * 播满 5 秒记一次「播过」，听到一半（长歌最多 4 分钟）记一次「听过」，
     * 之后每再满一个曲长记下一次；暂停与拖动不计入已听。
     */
    private fun startListeningRecorder() {
        viewModelScope.launch {
            var heardTrackId: String? = null
            var heardMs = 0.0
            var lastPosMs = 0L
            var reports = 0
            while (true) {
                delay(250)
                val snap = snapshot.value
                val track = snap.currentTrack
                val pos = snap.positionMs
                if (track == null) {
                    heardTrackId = null
                    lastPosMs = pos
                    continue
                }
                if (track.id != heardTrackId) {
                    heardTrackId = track.id
                    heardMs = 0.0
                    reports = 0
                    lastPosMs = pos
                    continue
                }
                val sounding = snap.status == PlaybackStatus.PLAYING && snap.playWhenReady
                val step = pos - lastPosMs
                lastPosMs = pos
                if (!sounding || step <= 0 || step > 2000) continue
                heardMs += step
                val lengthMs = run {
                    val reported = snap.durationMs.takeIf { it > 0 }
                    val catalogued = track.durationMs.takeIf { it > 0 }
                    maxOf(reported ?: catalogued ?: 240_000L, 2 * RECENT_PLAY_SECONDS * 1000L)
                }
                val dueMs = if (reports == 0) {
                    RECENT_PLAY_SECONDS * 1000.0
                } else {
                    minOf(lengthMs * 0.5, 240_000.0) + (reports - 1) * lengthMs
                }
                if (heardMs < dueMs) continue
                val report = reports
                reports++
                if (report == 0) {
                    history.notePlayed(track)
                } else {
                    history.noteListened(track, lengthMs, wentStraightOn = report > 1)
                }
            }
        }
    }



    /** 封面加载（G4）：统一走 [CoverLoader]（在线合成 id / 本地专辑 id 都由它分流）。 */
    suspend fun loadCover(albumId: Long, sizePx: Int): Bitmap? = coverLoader.load(albumId, sizePx)

    /**
     * 给「从存档恢复回来的」在线曲目重新登记远端封面。
     *
     * [OnlineCoverStore] 的「合成专辑 id → 远端地址」是一张进程内的表，重启后是空的；
     * 而存档里的 Track 带着 `coverUrl`、`albumId` 是上个进程按 URL 哈希算出来的合成 id。
     * 不重新登记，`loadCover(albumId)` 查不到地址 —— 表现就是「冷启动后进队列拼贴，
     * 整面墙没有封面；先进一次歌单，封面才冒出来」（歌单页会把封面再登记一遍）。
     *
     * 合成 id 由 URL 决定，所以这里登记完 id 不会变；仍然比较后再 copy，
     * 是为了本地曲目（没有 coverUrl）和 id 已正确的情形不产生多余对象。
     */
    private fun Track.withOnlineCoverRegistered(): Track {
        val url = coverUrl?.takeIf { it.isNotBlank() } ?: return this
        val registered = OnlineCoverStore.albumIdFor(url)
        return if (registered == albumId) this else copy(albumId = registered)
    }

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

    // ---- 播放现场（队列 + 位置 + 模式 + 电台）----

    /**
     * 把上次的现场摆回去。
     *
     * 三件事以前都是错的，合起来就是「每次打开队列和进度都没了」：
     *  1. 恢复只挂在 `refreshLibrary()` 里 —— 没开自动扫描、没给媒体库权限就永远不恢复；
     *  2. 队列只存了曲目 id，靠曲库反查 —— 在线歌（`folia-online://`）根本查不到，
     *     整条队列被当成「都失效了」直接清掉；
     *  3. 位置存在同一份节流写入里 —— 结构没变就不写，切走时最后几秒全丢。
     * 现在存的是完整曲目快照，恢复在 VM 起来时就做，与曲库扫描无关。
     */
    private suspend fun restoreLastSession() {
        val state = runCatching { restore.load() }.getOrNull()
        // 已经有人起播（深链 / 通知栏点进来）就别抢：现场只在「还没有队列」时摆回去。
        if (state != null && queue.value.isEmpty() && state.tracks.isNotEmpty()) {
            val tracks = state.tracks.map { it.toTrack().withOnlineCoverRegistered() }
            // `auto_play_on_launch`（契约 23 号通用组）：断点续播后是否直接出声。
            val autoPlay = settingsValues.value["auto_play_on_launch"] == "true"
            player.setQueue(
                tracks,
                state.index.coerceIn(0, tracks.lastIndex),
                autoPlay = autoPlay,
                startPositionMs = state.positionMs,
            )
            player.setRepeatMode(state.repeatMode)
            if (state.shuffleEnabled) player.setShuffleEnabled(true)
            // 上次是私人 FM：接着续歌，否则重启后它退化成一条播完就停的普通队列。
            state.fmProviderId?.takeIf { it.isNotBlank() }?.let { providerId ->
                val label = online.providers().firstOrNull { it.id == providerId }?.displayName ?: providerId
                _fm.value = FmState(providerId, label)
                watchFmRefill(providerId)
            }
        }
        // 处理完才开闸：这之前写盘会先用「空队列」把存档抹掉。
        restoreDone = true
    }

    /**
     * 记录现场。
     *
     * 分两条路写（见 [PlaybackRestoreStore]）：队列结构变了写整份，位置每几秒写一个小数字。
     * 暂停那一刻立刻写一次 —— 按了暂停就切走 / 划掉后台是最常见的用法，不能等 5 秒的节拍。
     */
    private suspend fun persistPlayback() {
        // 先把 id 列表单独去重：queue 只在真的变化时发新列表，用引用相等判断「变没变」，
        // 避免每 500ms 把整条队列拼成一个字符串比较（几百首就是几十 KB 的无谓分配）。
        val ids = queueController.queue.map { q -> q.map { it.id } }.distinctUntilChanged()
        var lastIds: List<String>? = null
        var lastIndex = -1
        var lastRepeat: RepeatMode? = null
        var lastShuffle = false
        var lastFm: String? = null
        var lastStatus: PlaybackStatus? = null
        var lastSaveAt = 0L

        combine(ids, player.snapshot) { i, s -> i to s }.collect { (trackIds, snapshot) ->
            if (!restoreDone) return@collect
            if (trackIds.isEmpty()) {
                if (lastIds?.isNotEmpty() == true) restore.clear()
                lastIds = trackIds
                lastStatus = snapshot.status
                return@collect
            }
            val queueNow = queueController.queue.value
            if (queueNow.isEmpty()) return@collect
            val index = snapshot.queueIndex.coerceIn(0, queueNow.lastIndex)
            val fmId = _fm.value?.providerId
            val now = System.currentTimeMillis()
            val structureChanged = trackIds !== lastIds || index != lastIndex ||
                snapshot.repeatMode != lastRepeat || snapshot.shuffleEnabled != lastShuffle ||
                fmId != lastFm
            if (structureChanged) {
                lastIds = trackIds
                lastIndex = index
                lastRepeat = snapshot.repeatMode
                lastShuffle = snapshot.shuffleEnabled
                lastFm = fmId
                restore.saveQueue(
                    RestoreState(
                        tracks = queueNow.map { RestoreTrack.of(it) },
                        index = index,
                        positionMs = snapshot.positionMs,
                        repeatMode = snapshot.repeatMode,
                        shuffleEnabled = snapshot.shuffleEnabled,
                        fmProviderId = fmId,
                    ),
                )
                lastSaveAt = now
            } else {
                val justPaused = snapshot.status == PlaybackStatus.PAUSED &&
                    lastStatus != PlaybackStatus.PAUSED
                val due = now - lastSaveAt >= POSITION_SAVE_INTERVAL_MS &&
                    snapshot.status in POSITION_SAVE_STATUSES
                if (justPaused || due) {
                    restore.savePosition(index, snapshot.positionMs)
                    lastSaveAt = now
                }
            }
            lastStatus = snapshot.status
        }
    }

    /**
     * 立刻把现场写一次（Activity 进后台时调）。
     *
     * 播放位置本来就每几秒落一次盘，这里补的是「用户刚拖完进度条就划走」那一下：
     * 只写队列文件的头部与位置，不等下一次节拍。
     */
    fun flushPlaybackState() {
        if (!restoreDone) return
        val queueNow = queue.value
        if (queueNow.isEmpty()) return
        val snapshot = snapshot.value
        val index = snapshot.queueIndex.coerceIn(0, queueNow.lastIndex)
        viewModelScope.launch {
            restore.saveQueue(
                RestoreState(
                    tracks = queueNow.map { RestoreTrack.of(it) },
                    index = index,
                    positionMs = snapshot.positionMs,
                    repeatMode = snapshot.repeatMode,
                    shuffleEnabled = snapshot.shuffleEnabled,
                    fmProviderId = _fm.value?.providerId,
                ),
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        locator.unbindPlayback(locatorPlayback)
        // 不释放 player：它是 Application 级单例，界面销毁不代表播放结束。
    }

    private fun _tracksSnapshot(): List<Track> = catalog.tracks.value

    private companion object {

        /** 播放中「播到哪儿」的落盘间隔：5 秒足够细，也不会把闪存当草稿纸。 */
        const val POSITION_SAVE_INTERVAL_MS = 5_000L

        /** 只有这几种状态下位置才有意义（IDLE / ENDED 存下去会变成「从 0 开始」）。 */
        val POSITION_SAVE_STATUSES = setOf(
            PlaybackStatus.PLAYING,
            PlaybackStatus.PAUSED,
            PlaybackStatus.PREPARING,
        )

        /** 一次连续失败最多自动跳这么多次（4 首连坏基本可以判定是目录/解码问题，停下来更诚实）。 */
        const val MAX_AUTO_SKIPS = 3

        /** 在线曲「准备中」提示最长挂多久：取流卡住也不该让界面一直转圈。 */
        const val PREPARE_TIMEOUT_MS = 15_000L
    }
}

/** 播满多少秒算「播过」（对应 major `RECENT_PLAY_SECONDS`）。 */
private const val RECENT_PLAY_SECONDS = 5
