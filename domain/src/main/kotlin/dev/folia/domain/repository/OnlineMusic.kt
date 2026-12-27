package dev.folia.domain.repository

import dev.folia.domain.model.ExploreItemsPage
import dev.folia.domain.model.ExplorePage
import dev.folia.domain.model.OnlineAlbum
import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.PreferenceValue
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.model.RecommendationPreferences
import dev.folia.domain.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 在线音乐平台的领域契约。
 *
 * 对应 sonnet `src/types/onlineMusic.ts:1312-1360` 的 `OnlineMusicProvider`：
 * 每个成员在这里是独立接口（Kotlin 没有可选的属性实现），由各平台按
 * [ProviderCapabilities] 决定提供哪几个，没提供的一律为 null。
 *
 * 依赖方向（`docs/contracts/online-music-omni.md:9`）：
 * UI / ViewModel 只 import [OnlineMusicFacade]，永远不 import 具体平台。
 */

interface OnlineSearchProvider {
    suspend fun searchSongs(
        query: String,
        limit: Int = 30,
        offset: Int = 0,
    ): OnlinePage<OnlineSong>
}

interface OnlinePlaybackProvider {
    /** 按平台侧 id 查一首。能力开关 [ProviderCapabilities.songDetail] 为 false 时可不实现。 */
    suspend fun getSongDetail(id: String): OnlineSong? = null

    /**
     * 要播放地址。
     *
     * 返回 null = 平台答了但没给地址（说不清原因）；抛 [OnlineProviderError] = 知道原因。
     * 这条区别来自 `types:499-558`，调用方据此决定是「静默跳过」还是「告诉用户为什么」。
     */
    suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource?

    /**
     * 缓存专用地址。
     *
     * 默认**复用播放地址**：缓存是「听过的歌下次秒开」的基础能力，不该要求每个平台
     * 各写一遍。以前这里默认返回 null，而调用方（`OnlineAudioResolver`）拿到 null
     * 并不会回退到播放地址——结果就是酷狗 / 飞牛 / 洛雪 / 自建源**从来没缓存过**，
     * 只有手写了这个方法的网易云和 QQ 能用。
     *
     * 平台有更省的档位（320k）时再覆写：体积能压到无损的 1/4，命中缓存时播的也是这一份。
     * 取不到时不要抛——缓存是可选优化，抛出去会把整条播放路径带崩。
     */
    suspend fun getCacheAudioSource(song: OnlineSong): OnlineAudioSource? =
        runCatching { getAudioSource(song) }.getOrNull()

    /** 平台真实的音质档位；null = 用默认 standard/high/lossless/hires。 */
    val audioQualityLevels: List<String>?
        get() = null
}

/**
 * 平台侧「我的音乐」：歌单列表与歌单曲目（契约里 `capabilities.playlists` 对应的那部分）。
 *
 * 两个方法都按 `OnlineSong` 返回而不是 `Track`：这些歌**不在本地曲库里**，
 * 播放要走在线取流 + `OnlineAudioCache`（加密缓存），不能当成 `trackIds` 塞进本地集合。
 */
interface OnlineLibraryProvider {
    /** 用户自己的歌单（含「我喜欢」与收藏）。顺序按平台给的来，界面不再重排。 */
    suspend fun playlists(): List<OnlinePlaylist>

    /**
     * 补一份歌单的资料（简介、播放数等；上游 `getPlaylistDetail`）。
     *
     * 返回值只带补到的字段（或直接返回平台详情），调用方按需合并到已有歌单；平台不支持 / 读不到时
     * 返回 null，不该挡住歌单本身。
     */
    suspend fun playlistDetail(playlistId: String): OnlinePlaylist? = null

    /** 一份歌单里的歌，分页。 */
    suspend fun playlistSongs(
        playlistId: String,
        limit: Int = 300,
        offset: Int = 0,
    ): OnlinePage<OnlineSong>

    /**
     * 账号收藏 / 自己的专辑（首页「专辑」页签的数据源）。
     *
     * 平台没有这个能力时不覆写：返回空页，`capabilities.albums` 也保持 false，首页不会给它一个
     * 必然空的页签；实现了才打开能力位。
     */
    suspend fun favoriteAlbums(limit: Int = 100, offset: Int = 0): OnlinePage<OnlineAlbum> =
        OnlinePage(items = emptyList(), total = 0, hasMore = false, nextOffset = offset)

    /** 一张专辑的曲目；没有这个能力的平台不覆写（调用方按能力位拦截）。 */
    suspend fun albumSongs(
        albumId: String,
        limit: Int = 300,
        offset: Int = 0,
    ): OnlinePage<OnlineSong> = throw OnlineProviderError(
        code = OnlineErrorCode.UNSUPPORTED,
        message = "该平台没有专辑曲目接口",
    )
}

interface OnlineLyricsProvider {
    suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult
}

/**
 * 平台的「推荐」：每日推荐、私人 FM、推荐歌单（`capabilities.recommendations` 对应的部分）。
 *
 * 对应 sonnet `OnlineRecommendationProvider`（`types:1300-1330`）里触屏端用得到的三项；
 * 日推历史、不喜欢、偏好这些先不做——没有对应界面，做了也是死接口。
 *
 * 三个方法都约定：**失败抛 [OnlineProviderError]，没内容返回空表**。调用方据此决定
 * 「显示原因」还是「这次没有推荐」，不会把一次网络失败伪装成「平台没有推荐」。
 */
interface OnlineRecommendationProvider {
    /** 每日推荐（网易云 / QQ 是 30 首，酷狗给多少算多少）。未登录时会抛 `auth-required`。 */
    suspend fun dailySongs(): List<OnlineSong>

    /**
     * 私人 FM 的一批（十几到几十首）。[exclude] 是队列里已有的歌（`providerId:mediaId`），
     * 结果会尽量去重——FM 是持续补歌的，同一首在队列里出现两次没有意义。
     */
    suspend fun personalFm(exclude: Set<String> = emptySet()): List<OnlineSong>

    /** 推荐歌单（电台页的「推荐歌单」一排）。 */
    suspend fun recommendedPlaylists(limit: Int = 12): List<OnlinePlaylist>

    /**
     * 探索页的一整页推荐（`capabilities.explore`）。
     *
     * [cursor] 为空表示从头读。默认不支持：大多数平台没有「首页推荐」这种整页接口，
     * 它们的探索页由门面用「每日推荐 + 推荐歌单 + 私人 FM」组合出来（见 data 层）。
     */
    suspend fun exploreFeed(cursor: String? = null): ExplorePage = throw OnlineProviderError(
        code = OnlineErrorCode.UNSUPPORTED,
        message = "该平台没有原生探索页",
    )

    /** 某个分区往下翻（`capabilities.exploreSections`）。[cursor] 是分区自己的 cursor。 */
    suspend fun exploreSectionItems(cursor: String): ExploreItemsPage = throw OnlineProviderError(
        code = OnlineErrorCode.UNSUPPORTED,
        message = "该平台不支持分区内翻页",
    )

    /**
     * 平台声明的推荐偏好（`capabilities.recommendationPreferences`）。
     *
     * 没声明的平台不实现：面板会退到本端偏好，而不是显示一张空的平台偏好表。
     */
    suspend fun recommendationPreferences(): RecommendationPreferences = throw OnlineProviderError(
        code = OnlineErrorCode.UNSUPPORTED,
        message = "该平台没有推荐偏好",
    )

    /**
     * 保存推荐偏好。返回 true = 平台确认写入；false = 写了但回读不一致。
     *
     * 抛错 = 写入失败。默认不支持。
     */
    suspend fun saveRecommendationPreferences(changes: Map<String, PreferenceValue>): Boolean =
        throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "该平台不支持保存推荐偏好",
        )
}

/**
 * 平台侧的「红心」（`capabilities.likes`）。
 *
 * 与本地收藏是两件事：本地收藏只在本机有效，红心是把喜好写回平台。
 * 所以只有真的能写的平台才实现它（目前是飞牛），没实现的平台界面上那颗心是压暗的，
 * 而不是点了亮一下、重启就灭。
 *
 * 约定：**幂等**。重复收藏 / 重复取消都不该报错——用户连点两下不该看到一句失败。
 */
interface OnlineLikeProvider {
    /** 收藏 / 取消收藏一首。[mediaId] 是平台侧 id（飞牛就是曲目 GUID）。 */
    suspend fun setLiked(mediaId: String, liked: Boolean)

    /**
     * 已收藏的曲目 id（一页，够点亮界面上那些心就行）。
     *
     * 不做全量：几万首的曲库翻完要好几十个请求，而红心只需要「现在这首收藏过没有」。
     * 翻页由调用方按需再来，这里只给第一批。
     */
    suspend fun likedIds(limit: Int = 300): Set<String>
}

/**
 * 封面兜底（**全平台唯一**的一套契约）。
 *
 * 列表类接口（云歌单 / 收藏歌单 / 歌单详情）经常只回歌名、歌手、hash，把专辑与封面裁掉：
 * 酷狗的 cloudlist、QQ 的 GetSongList 都属于这类。各平台的「补一张图」接口不同，
 * 但**调用方只认这一个接口**——所有主题（网格 / 墙面 / 播放页）拿到的都是同一份补全后的结果，
 * 不会出现「这个主题有封面、那个主题没有」。
 *
 * 实现方负责：只补缺封面的、控制并发、失败静默、结果缓存（见 `OnlineCoverFiller`）。
 */
interface OnlineCoverProvider {
    /** 为列表里缺封面的歌补全 `album.coverUrl`，返回与输入同序的列表。 */
    suspend fun fillMissingCovers(songs: List<OnlineSong>): List<OnlineSong>
}

interface OnlineMusicProvider {
    /** 平台 id，同时是 sonnet 里该平台目录名（netease / qq / kugou / …）。 */
    val id: String

    val displayName: String

    val capabilities: ProviderCapabilities

    val search: OnlineSearchProvider?
    val playback: OnlinePlaybackProvider?
    val lyrics: OnlineLyricsProvider?

    /** 平台侧歌单；`null` = 这个平台不提供（界面的「歌单」墙就不会去问它）。 */
    val library: OnlineLibraryProvider? get() = null

    /** 推荐（每日 / 私人 FM / 推荐歌单）；`null` = 这个平台没有推荐，推荐页签不会给它卡。 */
    val recommendations: OnlineRecommendationProvider? get() = null

    /** 红心；`null` = 这个平台不能写收藏（界面上那颗心压暗，不假装能点）。 */
    val likes: OnlineLikeProvider? get() = null

    /**
     * 封面兜底；`null` = 列表接口本来就带封面、不需要补（如 Navidrome 的 coverArt）。
     * 由 [OnlineMusicFacade] 在列表出口统一调用，页面无需各自处理。
     */
    val covers: OnlineCoverProvider? get() = null

    /**
     * 此刻能不能用（默认 true）。
     *
     * Navidrome 这类"要先在设置里填服务器地址"的平台，没配置时**平台还存在**（这样设置页能配置、
     * 注册表不用反复增删），但不能出现在搜索来源里——否则用户点进去得到的是一个必然失败的来源。
     */
    val isReadyForUse: Boolean get() = true
}

/**
 * 唯一公开入口（对应 sonnet `omni.ts`）。
 *
 * UI 只跟它说话：平台 id 是字符串参数，不出现任何具体实现类型。
 */
interface OnlineMusicFacade {
    /** 已注册的平台，顺序即注册顺序（`providerRegistry.ts:127-156` 的展示顺序）。 */
    fun providers(): List<OnlineMusicProvider>

    fun capabilitiesOf(providerId: String): ProviderCapabilities?

    suspend fun searchSongs(
        providerId: String,
        query: String,
        limit: Int = 30,
        offset: Int = 0,
    ): OnlinePage<OnlineSong>

    /** 解析播放地址；平台没给地址时抛 [OnlineProviderError]。 */
    suspend fun resolveAudioSource(song: OnlineSong): OnlineAudioSource

    /** 解析**缓存用**的 320k 地址；没有这一档/取不到时返回 null（调用方回退播放地址）。 */
    suspend fun resolveCacheAudioSource(song: OnlineSong): OnlineAudioSource?

    suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult

    /**
     * 本地歌曲的在线歌词匹配：按歌名 / 歌手 / 时长在已注册且可用的歌词平台里找候选。
     *
     * [preferredProviderId] 是设置里的「歌词匹配优先来源」；[autoUseBest] 打开时跨平台搜索并
     * 优先逐字歌词，关闭时只问优先平台/第一个可用平台。[keepProviderWordTiming] 关闭时不再
     * 为平台自带逐字加权重。
     */
    suspend fun matchLyrics(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        preferredProviderId: String? = null,
        autoUseBest: Boolean = true,
        keepProviderWordTiming: Boolean = true,
    ): OnlineLyricsResult? = null

    /** 本地歌曲的在线元数据匹配（封面补全用）：同样按歌名/歌手/时长严格匹配，返回带封面的候选。 */
    suspend fun matchOnlineSong(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        preferredProviderId: String? = null,
    ): OnlineSong? = null

    /** 已登录平台的歌单；未登录 / 不支持时返回空表，不抛错（首页墙不该因为一个平台失败而整面空）。 */
    suspend fun playlists(providerId: String): List<OnlinePlaylist>

    /**
     * 补一份在线歌单的资料（简介 / 播放数）：平台没有能力或读不到时返回 null。
     * 上游把这一步放在「打开歌单」时懒补，首页不必为每张卡多发一轮请求。
     */
    suspend fun playlistDetail(providerId: String, playlistId: String): OnlinePlaylist? = null

    /** 某份歌单的曲目（分页）。 */
    suspend fun playlistSongs(
        providerId: String,
        playlistId: String,
        limit: Int = 300,
        offset: Int = 0,
    ): OnlinePage<OnlineSong>

    /** 某平台账号收藏 / 自己的专辑（首页专辑页签）；不支持 / 未登录时返回空页。 */
    suspend fun favoriteAlbums(
        providerId: String,
        limit: Int = 100,
        offset: Int = 0,
    ): OnlinePage<OnlineAlbum>

    /** 某平台一张专辑的曲目。 */
    suspend fun albumSongs(
        providerId: String,
        albumId: String,
        limit: Int = 300,
        offset: Int = 0,
    ): OnlinePage<OnlineSong>

    /** 每日推荐；平台不支持或未登录时返回空表（推荐页签不该因为一个平台失败而整面空）。 */
    suspend fun dailySongs(providerId: String): List<OnlineSong>

    /** 私人 FM 的一批；[exclude] 是队列里已有的 `providerId:mediaId`。 */
    suspend fun personalFm(providerId: String, exclude: Set<String> = emptySet()): List<OnlineSong>

    /** 推荐歌单；平台不支持时返回空表。 */
    suspend fun recommendedPlaylists(providerId: String, limit: Int = 12): List<OnlinePlaylist>

    /** 写红心；平台不支持时抛 `unsupported`（界面本来就不该给它入口）。 */
    suspend fun setLiked(providerId: String, mediaId: String, liked: Boolean)

    /** 平台侧已收藏的曲目 id；不支持 / 未登录时返回空表（界面只是少点亮几颗心）。 */
    suspend fun likedIds(providerId: String, limit: Int = 300): Set<String>

    /**
     * 探索页的一整页。
     *
     * 平台原生支持就用平台的；不支持时由门面用「每日推荐 + 推荐歌单 + 私人 FM」组合，
     * 保证探索页在任何已登录音源下都有内容，而不是一片空白。
     */
    suspend fun exploreFeed(providerId: String, cursor: String? = null): ExplorePage

    /** 探索页某个分区往下翻；平台不支持分区翻页时返回空页。 */
    suspend fun exploreSectionItems(providerId: String, cursor: String): ExploreItemsPage

    /** 推荐偏好：平台声明了就用平台的，否则是本端偏好（真实生效）。 */
    suspend fun recommendationPreferences(providerId: String): RecommendationPreferences

    /** 保存推荐偏好；返回 true = 确认写入。 */
    suspend fun saveRecommendationPreferences(
        providerId: String,
        changes: Map<String, PreferenceValue>,
    ): Boolean
}

/**
 * 平台注册表（`providerRegistry.ts:39-77`）。
 *
 * 单例而不是 DI 注入的集合：平台注册发生在进程启动的最外层，
 * 而 UI 可能在任何时刻问「现在有哪些平台」，两者之间不该有初始化顺序依赖。
 */
object OnlineProviderRegistry {

    private val providers = LinkedHashMap<String, OnlineMusicProvider>()
    private val _version = MutableStateFlow(0)

    /** 每次注册/注销 +1；UI 可以拿它做 key 重建平台列表。 */
    val version: StateFlow<Int> = _version.asStateFlow()

    @Synchronized
    fun register(provider: OnlineMusicProvider) {
        providers[provider.id] = provider
        _version.value += 1
    }

    @Synchronized
    fun unregister(providerId: String): Boolean {
        val removed = providers.remove(providerId) != null
        if (removed) _version.value += 1
        return removed
    }

    @Synchronized
    fun get(providerId: String): OnlineMusicProvider? = providers[providerId]

    /** 不存在就抛 `unavailable`（`types:430` 的错误语义），不返回 null 让上层猜。 */
    fun require(providerId: String): OnlineMusicProvider =
        get(providerId) ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNAVAILABLE,
            message = "未注册的平台：$providerId",
            providerId = providerId,
        )

    @Synchronized
    fun list(): List<OnlineMusicProvider> = providers.values.toList()

    /** 只看 sourceRef，不猜歌名（`online-music-omni.md:29`）。 */
    fun forSong(song: OnlineSong): OnlineMusicProvider? = get(song.sourceRef.providerId)
}
