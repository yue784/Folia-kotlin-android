package dev.folia.domain.model

import dev.folia.domain.lyrics.ParsedLyrics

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
 * 能不能取到歌词）全部由能力开关驱动，形状一旦走样，开关就会和实现脱节。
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
    /** 专辑歌手 / 乐队（首页专辑卡副标题用）；专辑内歌曲的 album 对象可以不带。 */
    val artist: String? = null,
    /** 专辑曲目数（平台给多少算多少；专辑内歌曲的 album 对象可以不带）。 */
    val trackCount: Int = 0,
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

/**
 * 平台侧的一份歌单（用户自建 / 收藏 / 「我喜欢」）。
 *
 * 只带展示需要的字段：曲目另行分页拉（`OnlineLibraryProvider.playlistSongs`），
 * 因为有的平台歌单动辄上千首，一次全拖回来会让首页等待十几秒。
 */
data class OnlinePlaylist(
    val id: String,
    val providerId: String,
    val name: String,
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val creator: String? = null,
    /** 「我喜欢」这类系统歌单：界面会给它一个固定的红心图标位。 */
    val isFavorite: Boolean = false,
    /** true = 收藏的别人的歌单。 */
    val subscribed: Boolean = false,
    /** 歌单简介（平台给才有；QQ 侧已归一为纯文本，见 `normalizeQqDescription`）。 */
    val description: String? = null,
)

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
    /**
     * 取流时必须带上的请求头（自建服务用它验身份）。
     *
     * 托管平台把凭据签进地址里，自建 NAS 不是：飞牛的串流只认
     * `Cookie: music-token=…`，而 ExoPlayer 不会替我们把 Cookie 塞进请求。
     * 所以地址与头要一起交给引擎（见 `OnlineAudioResolver`）。
     */
    val headers: Map<String, String> = emptyMap(),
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
    /** 实际给出歌词的平台 id；跨源回退时与歌曲自身平台不同。null 表示就是歌曲所属平台。 */
    val sourceProviderId: String? = null,
    /**
     * 带逐字时间轴 / 翻译 / 罗马音的完整解析结果。
     * 网易云 YRC、酷狗 KRC、QQ QRC 与 Navidrome 结构化歌词走这里；只有行级时保持 null，
     * 调用方仍可用 [lyrics]（`parsed.toTimedLines()` 的同一份数据）。
     */
    val parsed: ParsedLyrics? = null,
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
    val userLibrary: Boolean = false,
    val playlists: Boolean = false,
    val albums: Boolean = false,
    val artists: Boolean = false,
    val recommendations: Boolean = false,
    /** 每日推荐（推荐页签的「每日推荐」卡）。 */
    val dailySongs: Boolean = false,
    /** 私人 FM（推荐页签的「私人 FM」卡 + 电台形态）。 */
    val personalFm: Boolean = false,
    /** 推荐歌单（推荐页签的推荐歌单卡）。 */
    val recommendedPlaylists: Boolean = false,
    /** 原生探索页：平台自己给整页分区。false 时探索页由门面组合已有推荐能力。 */
    val explore: Boolean = false,
    /** 探索页分区内可继续翻页。 */
    val exploreSections: Boolean = false,
    /** 平台声明了推荐偏好项。false 时面板显示本端偏好。 */
    val recommendationPreferences: Boolean = false,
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
