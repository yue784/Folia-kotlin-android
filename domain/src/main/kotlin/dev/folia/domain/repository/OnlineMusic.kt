package dev.folia.domain.repository

import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.ProviderCapabilities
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
     * 缓存专用地址：**320k 这一档**，用来把无损/高解析的体积压下来。
     *
     * 只换缓存文件，不换正在播放的流——首次播放仍是原音质，缓存命中时才播这一份。
     * 返回 null = 平台没有这一档或取不到，调用方回退播放地址（体积大一些，但不会失败）。
     * 取不到时不要抛：缓存是可选优化。
     */
    suspend fun getCacheAudioSource(song: OnlineSong): OnlineAudioSource? = null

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

    /** 一份歌单里的歌，分页。 */
    suspend fun playlistSongs(
        playlistId: String,
        limit: Int = 300,
        offset: Int = 0,
    ): OnlinePage<OnlineSong>
}

interface OnlineLyricsProvider {
    suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult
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

    /** 已登录平台的歌单；未登录 / 不支持时返回空表，不抛错（首页墙不该因为一个平台失败而整面空）。 */
    suspend fun playlists(providerId: String): List<OnlinePlaylist>

    /** 某份歌单的曲目（分页）。 */
    suspend fun playlistSongs(
        providerId: String,
        playlistId: String,
        limit: Int = 300,
        offset: Int = 0,
    ): OnlinePage<OnlineSong>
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
