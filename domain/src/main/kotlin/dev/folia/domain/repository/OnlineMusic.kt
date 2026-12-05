package dev.folia.domain.repository

import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineAuthUser
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineQrCheck
import dev.folia.domain.model.OnlineQrTicket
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

    /** 平台真实的音质档位；null = 用默认 standard/high/lossless/hires。 */
    val audioQualityLevels: List<String>?
        get() = null
}

interface OnlineLyricsProvider {
    suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult
}

/**
 * 扫码登录（对应 sonnet `OnlineAuthProvider`，`types:867-...`）。
 *
 * 只有「二维码」这一种登录方式：sonnet 里浏览器登录、账号密码表单都依赖桌面端能力
 * （打开浏览器、注入 cookie），Android 上没有等价物，硬做出来只会是一个必然失败的入口。
 * 酷狗本身同时支持扫码（`kugou.js:4620-4730`），所以这里只收这一条真能走通的路径。
 */
interface OnlineAuthProvider {
    /** 恢复已保存的会话；没有就是 null。 */
    suspend fun currentUser(): OnlineAuthUser?

    /** 取一张新码。失败抛 [OnlineProviderError]。 */
    suspend fun requestQrCode(): OnlineQrTicket

    /**
     * 轮询一次。
     *
     * 返回 [OnlineQrPhase.CONFIRMED] 时实现方已把会话落盘，[OnlineQrCheck.user] 是那个账号。
     */
    suspend fun checkQrCode(key: String): OnlineQrCheck

    /** 退出登录：清会话与凭证。 */
    suspend fun signOut()
}

interface OnlineMusicProvider {
    /** 平台 id，同时是 sonnet 里该平台目录名（netease / qq / kugou / …）。 */
    val id: String

    val displayName: String

    val capabilities: ProviderCapabilities

    val search: OnlineSearchProvider?
    val playback: OnlinePlaybackProvider?
    val lyrics: OnlineLyricsProvider?

    /** 扫码登录；[ProviderCapabilities.auth] 为 false 时必须为 null。 */
    val auth: OnlineAuthProvider?
        get() = null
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

    suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult

    /**
     * 平台的扫码登录；平台不支持（[ProviderCapabilities.auth] 为 false）时返回 null。
     *
     * 返回 null 而不是抛异常：界面要靠它决定「画不画登录入口」，
     * 每次判断都走一遍 try/catch 会在热路径上制造噪音。
     */
    fun auth(providerId: String): OnlineAuthProvider? = OnlineProviderRegistry.get(providerId)?.auth
}

/**
 * 把在线歌变成可播放的 [Track]。
 *
 * 存在的理由：引擎只吃本地 fd（`EnginePlayer` 的 `openFd`），在线流必须先落成文件。
 * 这一层放在 domain 是因为「在线歌能不能播」属于领域语义，下载细节属于 data。
 */
interface OnlineTrackCache {
    suspend fun prepare(song: OnlineSong): Track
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
