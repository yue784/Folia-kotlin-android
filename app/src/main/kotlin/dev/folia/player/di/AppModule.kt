package dev.folia.player.di

import android.content.Context
import android.net.Uri
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.folia.data.DataStoreDeviceProfileRepository
import dev.folia.data.DataStoreFavoritesRepository
import dev.folia.data.DataStoreHudProjectionRepository
import dev.folia.data.DataStoreLibrarySuiteRepository
import dev.folia.data.DataStoreLibraryWallLookRepository
import dev.folia.data.DataStorePlaybackRestoreStore
import dev.folia.data.DataStorePlaylistRepository
import dev.folia.data.DataStorePresetRepository
import dev.folia.data.DataStoreScratchpadRepository
import dev.folia.data.DataStoreSettingsRepository
import dev.folia.data.DataStoreThemeRepository
import dev.folia.data.MediaStoreMusicLibrary
import dev.folia.data.online.CachedOnlineTrackCache
import dev.folia.data.online.KugouDeviceIdentity
import dev.folia.data.online.KugouProvider
import dev.folia.data.online.OnlineMusicRepository
import dev.folia.data.online.PersistentKugouDevice
import dev.folia.data.navidrome.NavidromeConfigStore
import dev.folia.data.navidrome.NavidromeProvider
import dev.folia.data.navidrome.NavidromeRepository
import dev.folia.domain.model.Track
import dev.folia.domain.repository.DeviceProfileRepository
import dev.folia.domain.repository.HudProjectionRepository
import dev.folia.domain.repository.FavoritesRepository
import dev.folia.domain.repository.LibrarySuiteRepository
import dev.folia.domain.repository.LibraryWallLookRepository
import dev.folia.domain.repository.MusicLibrary
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineProviderRegistry
import dev.folia.domain.repository.OnlineTrackCache
import dev.folia.domain.repository.PlaybackRestoreStore
import dev.folia.domain.repository.PlayerController
import dev.folia.domain.repository.PlaylistRepository
import dev.folia.domain.repository.PresetRepository
import dev.folia.domain.repository.QueueController
import dev.folia.domain.repository.ScratchpadRepository
import dev.folia.domain.repository.SettingsRepository
import dev.folia.domain.repository.ThemeRepository
import dev.folia.domain.tone.ToneController
import dev.folia.domain.tone.ToneSession
import dev.folia.engine.EnginePlayer
import dev.folia.player.integration.CoverLoader
import dev.folia.player.integration.MediaStoreCoverLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/**
 * 组装点：整个工程里唯一知道"接口 → 具体实现"的地方。
 * 换引擎实现、换存储实现只改这里，UI 与 domain 不动。
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /**
     * 引擎实例是 [PlayerController] 与 [QueueController] 的同一宿主：
     * 队列与播控共享一条串行命令通道，天然不会并发。
     */
    @Provides
    @Singleton
    fun provideEnginePlayer(@ApplicationContext context: Context): EnginePlayer =
        EnginePlayer(openFd = { track: Track -> openTrackFd(context, track) })

    @Provides
    @Singleton
    fun providePlayerController(engine: EnginePlayer): PlayerController = engine

    @Provides
    @Singleton
    fun provideQueueController(engine: EnginePlayer): QueueController = engine

    @Provides
    @Singleton
    fun provideCoverLoader(@ApplicationContext context: Context): CoverLoader =
        MediaStoreCoverLoader(context)

    @Provides
    @Singleton
    fun provideScratchpadRepository(@ApplicationContext context: Context): ScratchpadRepository =
        DataStoreScratchpadRepository(context)

    @Provides
    @Singleton
    fun provideFavoritesRepository(@ApplicationContext context: Context): FavoritesRepository =
        DataStoreFavoritesRepository(context)

    @Provides
    @Singleton
    fun providePlaylistRepository(@ApplicationContext context: Context): PlaylistRepository =
        DataStorePlaylistRepository(context)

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

    /**
     * 在线音乐门面（契约 01 §2）：平台清单与注册只在这一个地方发生。
     *
     * 注册写在 provide 里而不是 Application.onCreate：这份门面被注入时平台才存在，
     * 没被用到就不发请求，也不会在启动路径上多出任何网络初始化。
     */
    @Provides
    @Singleton
    fun provideOnlineMusicFacade(
        device: KugouDeviceIdentity,
        navidrome: NavidromeRepository,
    ): OnlineMusicFacade {
        OnlineProviderRegistry.register(KugouProvider(device))
        // Navidrome 一直注册着（设置页要能配置它），没配置时 isReadyForUse 为假，
        // 不出现在搜索来源里——见 NavidromeProvider 的说明。
        OnlineProviderRegistry.register(NavidromeProvider(navidrome))
        return OnlineMusicRepository()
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

    /**
     * 在线歌落本地缓存（引擎只吃 fd，见 [OnlineTrackCache] 的说明）。
     * cacheDir 由 Context 提供，下载失败留下的 .part 不会污染下次命中的判断。
     */
    @Provides
    @Singleton
    fun provideOnlineTrackCache(
        facade: OnlineMusicFacade,
        @ApplicationContext context: Context,
    ): OnlineTrackCache = CachedOnlineTrackCache(facade, context.cacheDir)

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

    private fun openTrackFd(context: Context, track: Track): Int = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(track.uri), "r")?.detachFd() ?: -1
    }.getOrDefault(-1)
}
