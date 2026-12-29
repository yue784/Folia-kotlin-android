package dev.folia.player.di

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.folia.data.DataStoreDeviceProfileRepository
import dev.folia.data.DataStoreFavoritesRepository
import dev.folia.data.DataStoreListeningHistoryRepository
import dev.folia.data.DataStoreSongNotesRepository
import dev.folia.data.DataStoreHudProjectionRepository
import dev.folia.data.DataStoreLibrarySuiteRepository
import dev.folia.data.DataStoreLibraryWallLookRepository
import dev.folia.data.DataStorePlaybackRestoreStore
import dev.folia.data.DataStorePresetRepository
import dev.folia.data.DataStorePonderRepository
import dev.folia.data.FoliaPlaylistDatabase
import dev.folia.data.FoliaPlaylistFileStore
import dev.folia.data.FoliaPlaylistImporter
import dev.folia.data.FoliaPlaylistMigration
import dev.folia.data.RoomFoliaPlaylistRepository
import dev.folia.data.DataStoreScratchpadRepository
import dev.folia.data.DataStoreSettingsRepository
import dev.folia.data.DataStoreThemeRepository
import dev.folia.data.MediaStoreMusicLibrary
import dev.folia.data.lyrics.LocalLyricFileResolver
import dev.folia.data.lyrics.OnlineLyricCache
import dev.folia.data.theme.DataThemeSongTextSource
import dev.folia.data.analysis.BeatAnalysisRequest
import dev.folia.data.analysis.FeatureAnalysisScheduler
import dev.folia.data.analysis.FoliaFeatureDatabase
import dev.folia.data.analysis.RoomAudioFeatureRepository
import dev.folia.data.analysis.RoomFeatureCacheAdmin
import dev.folia.data.online.EncryptedAudioCache
import dev.folia.data.online.FeiniuApi
import dev.folia.data.online.FeiniuProvider
import dev.folia.data.online.FeiniuSessionStore
import dev.folia.data.online.KugouAccountStore
import dev.folia.data.online.KugouAppAuth
import dev.folia.data.online.KugouDeviceIdentity
import dev.folia.data.online.KugouDeviceRegistry
import dev.folia.data.online.KugouProvider
import dev.folia.data.online.LxMusicProvider
import dev.folia.data.online.lx.LxScriptRuntime
import dev.folia.data.online.lx.LxSourceManager
import dev.folia.data.online.lx.LxSourceStore
import dev.folia.data.online.KugouQrLogin
import dev.folia.data.online.KugouUserApi
import dev.folia.data.online.NeteaseProvider
import dev.folia.data.online.NeteaseQrLogin
import dev.folia.data.online.NeteaseSessionStore
import dev.folia.data.online.OnlineMusicRepository
import dev.folia.data.online.PersistentKugouDevice
import dev.folia.data.online.QqProvider
import dev.folia.data.online.QqQrLogin
import dev.folia.data.online.QqSessionStore
import dev.folia.data.navidrome.NavidromeConfigStore
import dev.folia.data.navidrome.NavidromeProvider
import dev.folia.data.navidrome.NavidromeRepository
import dev.folia.domain.repository.DeviceProfileRepository
import dev.folia.domain.repository.HudProjectionRepository
import dev.folia.domain.repository.FavoritesRepository
import dev.folia.domain.repository.LibrarySuiteRepository
import dev.folia.domain.repository.LibraryWallLookRepository
import dev.folia.domain.repository.MusicLibrary
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineArtist
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PlaybackSourceRef
import dev.folia.domain.model.RealtimeFeatureSource
import dev.folia.domain.model.TransitionConfig
import dev.folia.domain.analysis.AudioFeatureRepository
import dev.folia.domain.analysis.FeatureCacheAdmin
import dev.folia.domain.repository.OnlineAudioCache
import dev.folia.domain.repository.OnlineAudioResolver
import dev.folia.player.integration.RunLog
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineProviderRegistry
import dev.folia.domain.repository.OnlineTrackUri
import dev.folia.domain.repository.ResolvedAudio
import dev.folia.domain.repository.PlaybackRestoreStore
import dev.folia.domain.repository.ListeningHistoryRepository
import dev.folia.domain.repository.SongNotesRepository
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.FoliaPlaylistRepository
import dev.folia.domain.repository.PonderRepository
import dev.folia.domain.repository.PresetRepository
import dev.folia.domain.repository.QueueController
import dev.folia.domain.repository.ScratchpadRepository
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.repository.ThemeRepository
import dev.folia.domain.repository.ThemeSongTextSource
import dev.folia.domain.tone.ToneController
import dev.folia.domain.tone.ToneSession
import dev.folia.engine.Media3Player
import dev.folia.player.analysis.ForegroundAnalysis
import dev.folia.player.integration.AppCoverLoader
import dev.folia.player.integration.CoverLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Singleton

/**
 * 组装点：整个工程里唯一知道"接口 → 具体实现"的地方。
 * 换引擎实现、换存储实现只改这里，UI 与 domain 不动。
 */
@OptIn(UnstableApi::class)
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * 播放实现是 [PlayerController] 与 [QueueController] 的同一宿主：
     * 队列与播控共享同一个 ExoPlayer 实例与应用线程，天然不会错位。
     */
    @Provides
    @Singleton
    fun provideMedia3Player(
        @ApplicationContext context: Context,
        onlineResolver: OnlineAudioResolver,
        audioCache: EncryptedAudioCache,
        settings: SettingsRepository,
        featureRepository: AudioFeatureRepository,
        analysisScheduler: FeatureAnalysisScheduler,
        foregroundAnalysis: ForegroundAnalysis,
        @ApplicationScope scope: CoroutineScope,
    ): Media3Player {
        // 静音裁剪需要特征库：首尾静音长度由轻量分析写库，这里只负责查与缓存。
        val player = Media3Player(
            context = context,
            onlineResolver = onlineResolver,
            audioCache = audioCache,
            featureRepository = featureRepository,
            /*
             * 播到哪首就把哪首投给节拍链：
             *  - 本地曲目（content:// / file://）不在加密缓存里，`CacheAnalysisCoordinator`
             *    永远看不到它们，direct 解码即可；
             *  - 在线曲目只能读**加密缓存**（流式地址有时效，也不该为分析把整首再拉一遍），
             *    所以这里先看缓存是否已落盘：已在就投 fileName，没在就交给「缓存完成事件」
             *    那条链（`CacheAnalysisCoordinator`）在下载完成后补投。
             *
             * 之前这里只处理本地曲目，在线曲目全靠缓存事件——而缓存对酷狗/飞牛/洛雪
             * 又从来没生效过（见 `OnlinePlaybackProvider.getCacheAudioSource` 的默认值），
             * 两条链一起断，表现就是「模型好像没工作」。
             */
            onNeedsBeatAnalysis = { track ->
                // 这个回调是从引擎的状态轮询里同步打出来的（主线程）。取缓存文件名要摸
                // Keystore、判断缓存是否落盘要 stat 文件，放到 IO 上做，别为一次投递卡住播放。
                scope.launch(Dispatchers.IO) {
                    when {
                        track.uri.startsWith("${OnlineTrackUri.SCHEME}:") -> {
                            val ref = OnlineTrackUri.parse(track.uri)
                            val fileName = ref?.let { audioCache.fileName(it.providerId, it.mediaId) }
                            // 缓存没落盘时不投：Worker 只会白跑一次解码再退回 PENDING。
                            if (fileName != null && audioCache.cachedFile(fileName) != null) {
                                analysisScheduler.enqueueBeat(
                                    BeatAnalysisRequest(
                                        trackId = track.stableId,
                                        fileName = fileName,
                                        title = track.title,
                                        artist = track.artist,
                                        album = track.album,
                                        durationMs = track.durationMs,
                                    ),
                                )
                                // 重型分离（鼓点）：时计「鼓面」动感与凝彩续拍依赖它。
                                // 缓存已落盘时随播放补投一次（已完成的会直接跳过）。
                                analysisScheduler.enqueueHeavy(
                                    trackId = track.stableId,
                                    fileName = fileName,
                                    title = track.title,
                                    artist = track.artist,
                                    album = track.album,
                                    durationMs = track.durationMs,
                                )
                                // 进程内重型兜底：国产 ROM 的 WorkManager 常被长期延后，
                                // 智能动感开启时由前台分析器立刻给当前这首算鼓点。
                                foregroundAnalysis.offerPlayback(
                                    trackId = track.stableId,
                                    fileName = fileName,
                                    uri = null,
                                    title = track.title,
                                    artist = track.artist,
                                    album = track.album,
                                    durationMs = track.durationMs,
                                )
                            }
                        }

                        track.uri.startsWith("content://") || track.uri.startsWith("file://") -> {
                            analysisScheduler.enqueueBeat(
                                BeatAnalysisRequest(
                                    trackId = track.stableId,
                                    uri = track.uri,
                                    title = track.title,
                                    artist = track.artist,
                                    album = track.album,
                                    durationMs = track.durationMs,
                                ),
                            )
                            // 本地曲目同样投重型分析：直接从 content:// 解码 PCM，不再只认加密缓存。
                            analysisScheduler.enqueueHeavy(
                                trackId = track.stableId,
                                uri = track.uri,
                                title = track.title,
                                artist = track.artist,
                                album = track.album,
                                durationMs = track.durationMs,
                            )
                            // 本地曲目没有缓存事件，进程内重型只能由播放回调触发。
                            foregroundAnalysis.offerPlayback(
                                trackId = track.stableId,
                                fileName = null,
                                uri = track.uri,
                                title = track.title,
                                artist = track.artist,
                                album = track.album,
                                durationMs = track.durationMs,
                            )
                        }
                    }
                }
            },
            onDiagnostic = { tag, message -> RunLog.w(tag, message) },
        )
        /*
         * 两条「跟着设置走」的开关在这里落地，而不是放在 Activity / 设置页：
         *  - 缓存开关必须对后台下载也成立（用户拨完就切走，在飞的下载要立刻停）；
         *  - 焦点策略要在第一次出声之前就位，不能等谁打开过设置页。
         *
         * 缺省都是开，与 SettingsSchema 的 default 一致：没写过的安装就是开缓存、
         * 不抢焦点（sonnet 的 v2 key 与 mixWithOtherAudio 也是这个默认）。
         */
        scope.launch {
            settings.values.collect { values ->
                audioCache.setEnabled(values["enable_media_cache"] != "false")
                player.setMixWithOtherAudio(values["mix_with_other_audio"] != "false")
                // 过渡开关（无缝过渡 / 模式 / 时长 / 播放淡入淡出）：
                // 四项一起解析成一份强类型配置推给引擎，避免引擎里再散着读四个字符串键。
                player.setTransition(TransitionConfig.fromSettings(values))
            }
        }
        return player
    }

    @Provides
    @Singleton
    fun providePlayerController(engine: Media3Player): PlayerController = engine

    @Provides
    @Singleton
    fun provideQueueController(engine: Media3Player): QueueController = engine

    /**
     * 实时频谱：播放页的律动视效读它。
     *
     * 与 PlayerController 分开成一条契约，是为了让 UI 不必知道「引擎」这个实现，
     * 也让没有音频输出（预览/测试）的场景能注入一个恒静的替身。
     */
    @Provides
    @Singleton
    fun provideRealtimeFeatureSource(engine: Media3Player): RealtimeFeatureSource = engine.realtime

    /**
     * 全应用共用的音频时钟（地基）。
     *
     * 歌词逐字、背景律动、智能动感统一注入它，而不是各自读 `snapshot.positionMs`。
     * 单例来自引擎：引擎是唯一写入者，UI 侧只读，保证「同一瞬间只有一个时间」。
     */
    @Provides
    @Singleton
    fun provideAudioClock(engine: Media3Player): dev.folia.domain.playback.AudioClock = engine.audioClock

    /**
     * 分析特征库。
     *
     * 单独一个库文件、且允许破坏性重建：这些数据随时可以从音频重算，不值得为它写迁移。
     */
    @Provides
    @Singleton
    fun provideFeatureDatabase(@ApplicationContext context: Context): FoliaFeatureDatabase =
        // get 而不是 create：Worker 不走 Hilt，它也从 get 取实例，
        // 两边必须是同一个 Room 对象（详见 FoliaFeatureDatabase 的说明）。
        FoliaFeatureDatabase.get(context)

    /**
     * 特征档案仓储：智能过渡、动感视效、以及将来的跨应用 Provider 都读同一个实例，
     * 保证「谁看到的数据都一样」。
     */
    @Provides
    @Singleton
    fun provideAudioFeatureRepository(db: FoliaFeatureDatabase): AudioFeatureRepository =
        RoomAudioFeatureRepository(db.profiles())

    /** 分析任务投递器：订阅缓存落盘事件，把该跑的歌交给 WorkManager。 */
    @Provides
    @Singleton
    fun provideFeatureAnalysisScheduler(@ApplicationContext context: Context): FeatureAnalysisScheduler =
        FeatureAnalysisScheduler(context)

    /**
     * 分析缓存管理：设置页「存储」用它展示占用并清空。
     *
     * 与仓储共用同一个库实例：清空必须删掉仓储正在读的那张表，
     * 两个 Room 对象会各自持有连接池，删除与读取互相看不见对方的锁。
     */
    @Provides
    @Singleton
    fun provideFeatureCacheAdmin(
        @ApplicationContext context: Context,
        db: FoliaFeatureDatabase,
        scheduler: FeatureAnalysisScheduler,
    ): FeatureCacheAdmin = RoomFeatureCacheAdmin(context, db, db.profiles(), scheduler)

    @Provides
    @Singleton
    fun provideCoverLoader(
        @ApplicationContext context: Context,
        localFallback: dev.folia.player.integration.LocalCoverStore,
    ): CoverLoader = AppCoverLoader(context, localFallback)

    @Provides
    @Singleton
    fun provideScratchpadRepository(@ApplicationContext context: Context): ScratchpadRepository =
        DataStoreScratchpadRepository(context)

    @Provides
    @Singleton
    fun provideFavoritesRepository(@ApplicationContext context: Context): FavoritesRepository =
        DataStoreFavoritesRepository(context)

    /** 听歌档案：本机自己的播放 / 收听记录（速记簿的播放历史页与探索页最近播放共用）。 */
    @Provides
    @Singleton
    fun provideListeningHistoryRepository(@ApplicationContext context: Context): ListeningHistoryRepository =
        DataStoreListeningHistoryRepository(context)

    /** 歌曲评论与时间轴注释（速记簿「时刻」页）。 */
    @Provides
    @Singleton
    fun provideSongNotesRepository(@ApplicationContext context: Context): SongNotesRepository =
        DataStoreSongNotesRepository(context)

    /** Folia 歌单库：与特征库分开一个文件，歌单的迁移节奏不跟着分析数据走。 */
    @Provides
    @Singleton
    fun provideFoliaPlaylistDatabase(@ApplicationContext context: Context): FoliaPlaylistDatabase =
        FoliaPlaylistDatabase.get(context)

    @Provides
    @Singleton
    fun provideFoliaPlaylistRepository(db: FoliaPlaylistDatabase): FoliaPlaylistRepository =
        RoomFoliaPlaylistRepository(db)

    @Provides
    @Singleton
    fun provideFoliaPlaylistMigration(
        @ApplicationContext context: Context,
        db: FoliaPlaylistDatabase,
        settings: SettingsRepository,
    ): FoliaPlaylistMigration = FoliaPlaylistMigration(context, db, settings)

    @Provides
    @Singleton
    fun provideFoliaPlaylistFileStore(@ApplicationContext context: Context): FoliaPlaylistFileStore =
        FoliaPlaylistFileStore(context)

    @Provides
    @Singleton
    fun provideFoliaPlaylistImporter(
        repository: FoliaPlaylistRepository,
        library: MusicLibrary,
    ): FoliaPlaylistImporter = FoliaPlaylistImporter(repository, library)

    /** 思索的「已看过」记录。 */
    @Provides
    @Singleton
    fun providePonderRepository(@ApplicationContext context: Context): PonderRepository =
        DataStorePonderRepository(context)

    @Provides
    @Singleton
    fun providePlaybackRestoreStore(@ApplicationContext context: Context): PlaybackRestoreStore =
        DataStorePlaybackRestoreStore(context)

    @Provides
    @Singleton
    fun providePresetRepository(@ApplicationContext context: Context): PresetRepository =
        DataStorePresetRepository(context)

    @Provides
    @Singleton
    fun provideMusicLibrary(@ApplicationContext context: Context): MusicLibrary =
        MediaStoreMusicLibrary(context)

    /** 本地 sidecar 歌词解析（多格式识别）：无状态、无会话语义，单例即可。 */
    @Provides
    @Singleton
    fun provideLocalLyricFileResolver(): LocalLyricFileResolver = LocalLyricFileResolver()

    /** 主题生成用的歌曲文本来源：本地 sidecar → 在线歌词 → 标题回退。 */
    @Provides
    @Singleton
    fun provideThemeSongTextSource(
        localLyrics: LocalLyricFileResolver,
        online: OnlineMusicFacade,
        settings: SettingsRepository,
    ): ThemeSongTextSource = DataThemeSongTextSource(localLyrics, online, settings)

    /**
     * 在线音乐门面（契约 01 §2）：平台清单与注册只在这一个地方发生。
     *
     * 注册写在 provide 里而不是 Application.onCreate：这份门面被注入时平台才存在，
     * 没被用到就不发请求，也不会在启动路径上多出任何网络初始化。
     */
    /** 在线音频的加密缓存（AES-256-CTR + Keystore 包装密钥），全局单例。 */
    @Provides
    @Singleton
    fun provideEncryptedAudioCache(@ApplicationContext context: Context): EncryptedAudioCache =
        EncryptedAudioCache(context)

    /**
     * 缓存的读侧契约：设置页只看统计与清理，不需要知道密文与密钥的实现。
     * 与 [provideEncryptedAudioCache] 是同一个实例，不能各建一份——
     * 两份实例会各自持有 `inFlight` / 信号量，清理时掐不掉对方在飞的下载。
     */
    @Provides
    @Singleton
    fun provideOnlineAudioCache(cache: EncryptedAudioCache): OnlineAudioCache = cache

    /**
     * 在线曲目的懒解析口：引擎播到 `folia-online://` 占位时才回调这里。
     *
     * 解析顺序就是缓存策略：
     *  1. **本地已缓存** → 返回 `file://....fca`（密文），引擎解密播放，不发任何平台请求；
     *  2. **未缓存** → 取流拿真实地址交给播放器立即出声，同时把整首下载成密文缓存。
     *     下一次播放（包括同一队列里再播到）就走第 1 条，秒开且不再耗流量。
     *
     * 只用 `sourceRef` 重建一个最小 [OnlineSong]——平台的 `getAudioSource` 全按
     * `sourceRef`（providerId / mediaId / providerData）回查，不需要歌名歌手。
     * [runBlocking] 是有意的：DataSource 在 IO 线程同步取数，这里阻塞它正是等待
     * 该首的签名/地址，不会卡 UI。
     */
    @Provides
    @Singleton
    fun provideOnlineAudioResolver(
        facade: OnlineMusicFacade,
        cache: EncryptedAudioCache,
        analysisScheduler: FeatureAnalysisScheduler,
    ): OnlineAudioResolver = OnlineAudioResolver { uri ->
        val ref = OnlineTrackUri.parse(uri) ?: return@OnlineAudioResolver null
        val fileName = cache.fileName(ref.providerId, ref.mediaId)

        cache.cachedFile(fileName)?.let { file ->
            cache.touch(fileName)
            // 命中旧缓存的两件事（都幂等）：
            //  1. 补记来源索引——本版本之前下载的文件没有记录，扫描时认不出来；
            //  2. 投一次分析——它可能已经缓存很久但从没分析过。
            // Worker 会先查状态，已完成的直接跳出，不会重复解码。
            cache.rememberOrigin(fileName, ref.providerId, ref.mediaId)
            analysisScheduler.enqueueLightweight(
                "online:${ref.providerId}:${ref.mediaId}",
                fileName,
            )
            analysisScheduler.enqueueHeavy(
                trackId = "online:${ref.providerId}:${ref.mediaId}",
                fileName = fileName,
            )
            return@OnlineAudioResolver ResolvedAudio(Uri.fromFile(file).toString())
        }

        // 占位 uri 里带着歌名歌手：自定义音源（洛雪脚本）取地址要拿它们回平台匹配，
        // 只给 mediaId 它匹配不到，表现就是「这首听不了」。缺失时照旧留空，不影响内置平台。
        val meta = ref.meta
        val song = OnlineSong(
            id = ref.mediaId,
            name = meta.title,
            artists = meta.artist.takeIf { it.isNotBlank() }
                ?.let { listOf(OnlineArtist(name = it)) }
                .orEmpty(),
            album = meta.album.takeIf { it.isNotBlank() }?.let { OnlineAlbum(name = it) },
            durationMs = meta.durationMs,
            sourceRef = PlaybackSourceRef.Online(
                providerId = ref.providerId,
                mediaId = ref.mediaId,
                providerData = ref.extra,
            ),
        )
        // 平台卡住（无响应、签名服务半死）时不能让 ExoPlayer 一直停在 BUFFERING：
        // 超时就当「这首拿不到」，交给播放器的「跳过下一首」处理，至少队列还能往下走。
        val source = runBlocking {
            withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                runCatching { facade.resolveAudioSource(song) }
                    .onFailure { error ->
                        RunLog.w(
                            "Online",
                            "取流失败 ${ref.providerId} ${ref.mediaId}：${error.message ?: error.javaClass.simpleName}",
                        )
                    }
                    .getOrNull()
            }
        } ?: run {
            RunLog.w("Online", "取流超时（${RESOLVE_TIMEOUT_MS}ms）或失败：${ref.providerId} ${ref.mediaId}")
            return@OnlineAudioResolver null
        }
        // 不等待：起播优先。缓存另取平台给的缓存档位（通常是 320k，飞牛这类自建源是原文件），
        // 地址与请求头**一起**交给缓存层——飞牛的串流要 Cookie，拿播放时那份会中途 401。
        // 只在非计费网络下才真正发起下载。
        cache.storeAsync(
            fileName,
            {
                facade.resolveCacheAudioSource(song)?.let { source ->
                    ResolvedAudio(source.url, source.headers)
                }
            },
            // 带上 origin：缓存完整落盘后，EncryptedAudioCache 会用它发出
            // 「可以分析了」的事件（trackId 由 providerId + mediaId 拼出）。
            providerId = ref.providerId,
            mediaId = ref.mediaId,
        )
        ResolvedAudio(source.url, source.headers)
    }

    /** 自定义音源（洛雪 JS）：脚本落盘。 */
    @Provides
    @Singleton
    fun provideLxSourceStore(@ApplicationContext context: Context): LxSourceStore = LxSourceStore(context)

    /** 音源运行环境（WebView 当 JS 引擎）：一个进程一个，脚本只加载当前在用的那一份。 */
    @Provides
    @Singleton
    fun provideLxScriptRuntime(@ApplicationContext context: Context): LxScriptRuntime = LxScriptRuntime(context)

    @Provides
    @Singleton
    fun provideLxSourceManager(
        store: LxSourceStore,
        runtime: LxScriptRuntime,
        @ApplicationScope scope: CoroutineScope,
    ): LxSourceManager = LxSourceManager(store, runtime, scope)

    @Provides
    @Singleton
    fun provideOnlineMusicFacade(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
        device: KugouDeviceIdentity,
        navidrome: NavidromeRepository,
        kugouAccount: KugouAccountStore,
        kugouRegistry: KugouDeviceRegistry,
        kugouAuth: KugouAppAuth,
        neteaseSession: NeteaseSessionStore,
        qqSession: QqSessionStore,
        feiniuSessions: FeiniuSessionStore,
        feiniuApi: FeiniuApi,
        lxSources: LxSourceManager,
    ): OnlineMusicFacade {
        // 两个在线平台的登录态在这里接进搜索/取流：酷狗用 token 扩大搜索可见范围，
        // 网易云用 Cookie 把取流从 96kbps 试听档提到 320k / 无损。
        OnlineProviderRegistry.register(KugouProvider(device, kugouAccount, kugouRegistry, kugouAuth))
        OnlineProviderRegistry.register(NeteaseProvider(neteaseSession))
        // QQ 音乐：搜索游客可用，取流与歌单要 `qm_keyst`；未登录时歌单返回空表。
        OnlineProviderRegistry.register(QqProvider(qqSession))
        // Navidrome 一直注册着（设置页要能配置它），没配置时 isReadyForUse 为假，
        // 不出现在搜索来源里——见 NavidromeProvider 的说明。
        OnlineProviderRegistry.register(NavidromeProvider(navidrome))
        // 飞牛：自建 NAS，登录之后才「可用」（未登录不会出现在搜索来源里，但账户行还在）。
        OnlineProviderRegistry.register(FeiniuProvider(feiniuSessions, feiniuApi))
        // 洛雪音源：免登录，读各家网页端的公开接口（当前接的是酷我）。
        OnlineProviderRegistry.register(LxMusicProvider(lxSources))
        // 在线歌词磁盘缓存：先读缓存再后台刷新（见 OnlineLyricCache）。
        return OnlineMusicRepository(OnlineLyricCache(context), scope)
    }

    /**
     * Navidrome 配置（订阅服务）。
     *
     * 单例 + 构造时同步读一次：搜索来源的过滤是同步判断（`isReadyForUse`），
     * 不能每次等一次磁盘读。配置文件只有四个字段，首次读的代价可以忽略。
     */
    @Provides
    @Singleton
    fun provideNavidromeConfigStore(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ): NavidromeConfigStore = NavidromeConfigStore(context, scope)

    @Provides
    @Singleton
    fun provideNavidromeRepository(store: NavidromeConfigStore): NavidromeRepository =
        NavidromeRepository(store)

    /**
     * 酷狗设备身份（mid / dfid）。
     *
     * 单例 + 落盘：设备身份参与搜索与取流签名，每次请求换一个会被服务端当成陌生设备。
     */
    @Provides
    @Singleton
    fun provideKugouDevice(@ApplicationContext context: Context): KugouDeviceIdentity =
        PersistentKugouDevice(context)

    /** 网易云登录态（Cookie + 昵称）：扫码成功后落盘，冷启动同步读回。 */
    @Provides
    @Singleton
    fun provideNeteaseSessionStore(@ApplicationContext context: Context): NeteaseSessionStore =
        NeteaseSessionStore(context)

    /** 网易云扫码登录客户端（纯 Kotlin 直连，无状态服务单例）。 */
    @Provides
    @Singleton
    fun provideNeteaseQrLogin(): NeteaseQrLogin = NeteaseQrLogin()

    /** 酷狗登录态（token + userid + 昵称）：扫码成功后落盘，冷启动同步读回。 */
    @Provides
    @Singleton
    fun provideKugouAccountStore(@ApplicationContext context: Context): KugouAccountStore =
        KugouAccountStore(context)

    /**
     * 酷狗设备登记：token 与 dfid 绑定，出码前必须登记过，否则取流一律 20028。
     * 标记跟着 dfid 一起落盘，换设备/清数据后会自动重新登记。
     */
    @Provides
    @Singleton
    fun provideKugouDeviceRegistry(
        @ApplicationContext context: Context,
        device: KugouDeviceIdentity,
    ): KugouDeviceRegistry = KugouDeviceRegistry(context, device)

    /** 酷狗扫码登录客户端：签名要用落盘的设备身份（mid/dfid），所以依赖 [KugouDeviceIdentity]。 */
    @Provides
    @Singleton
    fun provideKugouQrLogin(
        device: KugouDeviceIdentity,
        registry: KugouDeviceRegistry,
    ): KugouQrLogin = KugouQrLogin(device, registry)

    /**
     * 网页凭证 → 安卓凭证（`/v5/login_by_token`）。
     *
     * 取流网关不吃扫码拿到的 web token：会员曲要 app token + `vip_token` 才放行。
     * 单例是为了让兑换结果（50 分钟内有效）在搜索页与播放器之间共用。
     */
    @Provides
    @Singleton
    fun provideKugouAppAuth(
        device: KugouDeviceIdentity,
        account: KugouAccountStore,
    ): KugouAppAuth = KugouAppAuth(device, account)

    /** 飞牛登录态（地址 + music-token）：密码登录成功后落盘，冷启动同步读回。 */
    @Provides
    @Singleton
    fun provideFeiniuSessionStore(@ApplicationContext context: Context): FeiniuSessionStore =
        FeiniuSessionStore(context)

    @Provides
    @Singleton
    fun provideFeiniuApi(sessions: FeiniuSessionStore): FeiniuApi = FeiniuApi(sessions)

    /** QQ 音乐登录态（整串 Cookie）：扫码成功后落盘，冷启动同步读回。 */
    @Provides
    @Singleton
    fun provideQqSessionStore(@ApplicationContext context: Context): QqSessionStore =
        QqSessionStore(context)

    /** QQ 扫码登录客户端（无状态服务单例；一轮登录的 Cookie 罐在实例内部）。 */
    @Provides
    @Singleton
    fun provideQqQrLogin(): QqQrLogin = QqQrLogin()

    /** 酷狗账户信息（昵称）：扫码成功后补一次 `get_my_info`。 */
    @Provides
    @Singleton
    fun provideKugouUserApi(device: KugouDeviceIdentity): KugouUserApi = KugouUserApi(device)

    @Provides
    @Singleton
    fun provideThemeRepository(@ApplicationContext context: Context): ThemeRepository =
        DataStoreThemeRepository(context)

    /** 设备画像（契约 22 号）：横竖屏 / 缩放档 / 方向锁定的单一真源。 */
    @Provides
    @Singleton
    fun provideDeviceProfileRepository(@ApplicationContext context: Context): DeviceProfileRepository =
        DataStoreDeviceProfileRepository(context)

    /** 通用设置（契约 19/23 号）：一项设置一个稳定字符串键。 */
    @Provides
    @Singleton
    fun provideSettingsRepository(@ApplicationContext context: Context): SettingsRepository =
        DataStoreSettingsRepository(context)

    /** 资料库界面（suite）选择：与颜色主题正交，独立存储（契约 11 号 §2.4）。 */
    @Provides
    @Singleton
    fun provideLibrarySuiteRepository(@ApplicationContext context: Context): LibrarySuiteRepository =
        DataStoreLibrarySuiteRepository(context)

    /** HUD 投影开关：三件窗口效果（横屏 / 最亮 / 镜像）的唯一持久化状态。 */
    @Provides
    @Singleton
    fun provideHudProjectionRepository(@ApplicationContext context: Context): HudProjectionRepository =
        DataStoreHudProjectionRepository(context)

    /** Bravais 墙面偏好：bravais 专属，不进 FoliaTheme（契约 11 号 B3）。 */
    @Provides
    @Singleton
    fun provideLibraryWallLookRepository(@ApplicationContext context: Context): LibraryWallLookRepository =
        DataStoreLibraryWallLookRepository(context)

    /**
     * 调音会话是"一份状态、两个视图"的唯一持有者。
     * 用进程级作用域而不是 ViewModel 作用域：离开调音页后状态与落盘都还在。
     */
    @Provides
    @Singleton
    fun provideToneController(
        player: PlayerController,
        presets: PresetRepository,
        @ApplicationScope scope: CoroutineScope,
    ): ToneController = ToneSession(player, presets, scope)

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * 在线取址的超时：正常平台 1~3 秒回签名地址，超过这个值基本可以认定卡住。
     * 设得比 OkHttp 默认读超时略宽，避免把「就是慢但能成功」的歌误判成不可播。
     */
    private const val RESOLVE_TIMEOUT_MS = 12_000L

}
