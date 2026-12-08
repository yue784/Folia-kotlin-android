package dev.folia.player.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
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
import dev.folia.data.online.KugouAccountStore
import dev.folia.data.online.KugouAppAuth
import dev.folia.data.online.KugouDeviceIdentity
import dev.folia.data.online.KugouDeviceRegistry
import dev.folia.data.online.KugouProvider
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
import dev.folia.engine.Media3Player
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
    fun provideMedia3Player(@ApplicationContext context: Context): Media3Player =
        Media3Player(context)

    @Provides
    @Singleton
    fun providePlayerController(engine: Media3Player): PlayerController = engine

    @Provides
    @Singleton
    fun provideQueueController(engine: Media3Player): QueueController = engine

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
        kugouAccount: KugouAccountStore,
        kugouRegistry: KugouDeviceRegistry,
        kugouAuth: KugouAppAuth,
        neteaseSession: NeteaseSessionStore,
        qqSession: QqSessionStore,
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

    /**
     * 在线歌落本地缓存。media3 能直接读 `file://`，这一层保留的原因是：
     * 平台给的取流地址有时效且经常不支持 Range 请求，先落盘能得到可 seek 的稳定源。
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
}
