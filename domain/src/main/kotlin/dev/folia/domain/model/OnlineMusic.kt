package dev.folia.domain.model

/**
 * 在线音乐的数据形状。
 *
 * 逐条对应 sonnet `src/types/onlineMusic.ts`，**字段名与语义不重命名**：
 *  - `PlaybackSourceRef`      ← `types:39-49`
 *  - `OnlinePage`             ← `types:143-148`
 *  - `OnlineAudioSource`      ← `types:150-168`
 *  - `OnlineLyricsResult`     ← `types:195-203`
 *  - `ProviderCapabilities`   ← `types:51-105`
 *
 * 为什么照抄这套形状而不是另设计一套：UI 侧的平台判断（能不能搜索、有没有歌词、
 * 要不要登录）全部由能力开关驱动，形状一旦走样，开关就会和实现脱节。
 */

/** 播放来源。每首在线歌必须带 [Online]，没有它会被当成本地曲目。 */
sealed interface PlaybackSourceRef {
    data class Online(
        val providerId: String,
        val mediaId: String,
        val variant: String? = null,
        val providerData: Map<String, String> = emptyMap(),
    ) : PlaybackSourceRef

    data class Local(val mediaId: String) : PlaybackSourceRef
}

data class OnlineArtist(
    val id: String? = null,
    val name: String,
)

data class OnlineAlbum(
    val id: String? = null,
    val name: String,
    val coverUrl: String? = null,
)

/**
 * 在线歌曲（对应 sonnet `UnifiedSong`，`types.ts:1763`）。
 *
 * [sourceRef] 是唯一身份：播放、歌词、红心都按它回查平台，不靠歌名歌手猜。
 */
data class OnlineSong(
    val id: String,
    val name: String,
    val artists: List<OnlineArtist>,
    val album: OnlineAlbum? = null,
    val durationMs: Long = 0L,
    val sourceRef: PlaybackSourceRef.Online,
) {
    val artistText: String
        get() = artists.joinToString(" / ") { it.name }
}

/** 分页（`types:143-148`）：`hasMore` 与 `nextOffset` 一起决定还能不能往下翻。 */
data class OnlinePage<T>(
    val items: List<T>,
    val total: Int? = null,
    val hasMore: Boolean,
    val nextOffset: Int,
)

/** 音频源（`types:150-168`）。[quality] 以平台**实际返回**的档位为准，不是请求的档位。 */
data class OnlineAudioSource(
    val url: String,
    val fetchedAt: Long,
    val expiresAt: Long? = null,
    val quality: String = "standard",
    val preview: Boolean = false,
    val clipStartMs: Long? = null,
)

/** 歌词一行。[timeMs] 是这一行开始的时间。 */
data class TimedLine(
    val timeMs: Long,
    val text: String,
)

/** 歌词结果（`types:195-203`）。 */
data class OnlineLyricsResult(
    val lyrics: List<TimedLine>? = null,
    val isPureMusic: Boolean = false,
)

/**
 * 能力开关（`types:51-105`）。
 *
 * 必须与「真的实现了哪些成员」一致：界面只看开关，开关说 true 而实现抛
 * `unsupported`，用户看到的就是一个必然失败的功能。
 */
data class ProviderCapabilities(
    val search: Boolean = false,
    val playback: Boolean = false,
    val lyrics: Boolean = false,
    /** 扫码登录（`ProviderCapabilities.auth`，`types:51-105`）。 */
    val auth: Boolean = false,
    val userLibrary: Boolean = false,
    val playlists: Boolean = false,
    val albums: Boolean = false,
    val artists: Boolean = false,
    val recommendations: Boolean = false,
    val mutations: Boolean = false,
    val wordByWordLyrics: Boolean = false,
    val likes: Boolean = false,
    val songDetail: Boolean = false,
)

/**
 * 统一错误（`types:430-446`）。
 *
 * [code] 用原文串而不是 enum：契约要求错误码原样透传，多一层 enum 映射只会在
 * 新平台加码时漏掉分支。取值见 `OnlineErrorCode`。
 */
class OnlineProviderError(
    val code: String,
    override val message: String,
    val providerId: String? = null,
    override val cause: Throwable? = null,
    val httpStatus: Int? = null,
    val retryAfterMs: Long? = null,
) : Exception(message, cause)

/** 错误码（`types:354-387`，**原文保留**）。 */
object OnlineErrorCode {
    const val AUTH_REQUIRED = "auth-required"
    const val UNSUPPORTED = "unsupported"
    const val NOT_PUBLIC = "not-public"
    const val UNAVAILABLE = "unavailable"
    const val NOT_PLAYABLE = "not-playable"
    const val PREVIEW_ONLY = "preview-only"
    const val SUBSCRIPTION_REQUIRED = "subscription-required"
    const val NETWORK = "network"
    const val TIMEOUT = "timeout"
    const val RATE_LIMITED = "rate-limited"
    const val SERVICE_UNAVAILABLE = "service-unavailable"
    const val INVALID_RESPONSE = "invalid-response"
    const val INVALID_CREDENTIALS = "invalid-credentials"
    const val TAKEN_DOWN = "taken-down"
}

// ---------------------------------------------------------------------------
// 扫码登录
// ---------------------------------------------------------------------------

/**
 * 已登录的账号（对应 sonnet `ProviderUser`，`types:1165-1172`）。
 *
 * [avatarUrl] 保留平台原样给的地址（含 http），显示侧再决定要不要改写 ——
 * `PlatformMark.tsx:80-89` 里那条「App 里原样用，网页里换 https」的规则属于 UI，
 * 不属于这里。
 */
data class OnlineAuthUser(
    val id: String,
    val nickname: String,
    val avatarUrl: String? = null,
    val vip: Boolean = false,
)

/**
 * 持久化的登录会话。
 *
 * [token] 与 [user] 分开：token 是凭证，只该被请求层用；UI 只画 user。
 * 两者一起存、一起清，不给出「有账号没凭证」的中间态。
 *
 * 酷狗是概念版平台，凭证有**两级**，不能混：
 *  - [token]：扫码登录拿到的**网页 token**，只用来换 appToken；
 *  - [appToken]：概念版 `/v5/login_by_token` 换到的**安卓 token**，取流真正用它
 *    （`kugou.js:476` `saveKGVipSessionCache({ appToken })`）。
 *  - [webT1]：网页 cookie 的 t1，换 token 时 AES 加密进 t1 字段。
 *
 * [vipToken] / [vipType] 是会员权益字段：概念版登录的 `secu_params` 里加密下发，
 * 解出来才知道账号是不是会员（不解密会把会员当游客）。
 */
data class OnlineAuthSession(
    val user: OnlineAuthUser,
    val token: String,
    val appToken: String? = null,
    val webT1: String? = null,
    val vipToken: String? = null,
    val vipType: Int = 0,
)

/**
 * 一张待扫的二维码。
 *
 * [imageDataUrl] 是平台**直接返回的 PNG data URL**（酷狗 `/v2/qrcode` 的 `qrcode_img`），
 * 因此客户端不需要二维码编码库 —— 见 `data/online/KugouAuth.kt` 的说明。
 */
data class OnlineQrTicket(
    val key: String,
    val imageDataUrl: String?,
)

/**
 * 轮询状态（酷狗 `handleKGLoginQrCheck`，`kugou.js:4661-4680` 的 status 0/1/2/4）。
 *
 * [EXPIRED] 与 [WAITING] 必须分开：前者要用户点刷新，后者只需继续等 ——
 * 合成一个「未成功」会让界面永远转圈或者一直催人刷新。
 */
enum class OnlineQrPhase {
    EXPIRED,
    WAITING,
    SCANNED,
    CONFIRMED,
}

/** 一次轮询的结果。[user] 只在 [OnlineQrPhase.CONFIRMED] 时非空。 */
data class OnlineQrCheck(
    val phase: OnlineQrPhase,
    val user: OnlineAuthUser? = null,
)
