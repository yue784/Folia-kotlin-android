package dev.folia.data.online

import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.repository.OnlineCoverProvider
import dev.folia.domain.repository.OnlineLibraryProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlinePlaybackProvider
import dev.folia.domain.repository.OnlineRecommendationProvider
import dev.folia.domain.repository.OnlineSearchProvider

/**
 * QQ 音乐平台适配。
 *
 * 与另外两个平台的区别：**登录是硬前提**。游客能搜（`ct=24`），但取流一定要
 * `qm_keyst`，歌单一律要 `uin`。所以未登录时：搜索照做，取流报 `auth-required`，
 * 歌单返回空表（首页墙按「这个平台还没有内容」处理）。
 *
 * 歌词没做：QQ 的歌词接口要单独的 `PlayLyricInfo` 签名，且本端播放器在无歌词时
 * 会退回逐字滚动，不值得为它先塞一个半成品——能力开关注明 false，界面就不会给入口。
 */
class QqProvider(
    private val session: QqSessionStore,
    /** 音质偏好由账号页维护；`null` 表示用默认档（取到哪档算哪档）。 */
    private val quality: () -> String = { "hires" },
) : OnlineMusicProvider {

    override val id: String = QqApi.PROVIDER_ID
    override val displayName: String = "QQ 音乐"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        search = true,
        playback = true,
        lyrics = false,
        userLibrary = true,
        playlists = true,
        recommendations = true,
        dailySongs = true,
        personalFm = true,
        recommendedPlaylists = true,
    )

    /** QQ 的歌词要单独签名，这一版没做：开关是 false，界面不会给入口。 */
    override val lyrics: dev.folia.domain.repository.OnlineLyricsProvider? = null

    override val library: OnlineLibraryProvider = object : OnlineLibraryProvider {
        override suspend fun playlists(): List<OnlinePlaylist> {
            val account = session.current() ?: return emptyList()
            return runCatching { QqApi.playlists(QqHttp(), account.cookie) }.getOrElse { emptyList() }
        }

        override suspend fun playlistSongs(
            playlistId: String,
            limit: Int,
            offset: Int,
        ): OnlinePage<OnlineSong> {
            val account = session.current() ?: throw OnlineProviderError(
                code = OnlineErrorCode.AUTH_REQUIRED,
                message = "请先在账户里登录 QQ 音乐",
                providerId = id,
            )
            return QqApi.playlistSongs(QqHttp(), account.cookie, playlistId, limit)
        }
    }

    /** 封面兜底：自建歌单的 `GetSongList` 常不带专辑封面，按 mid 补一次详情。 */
    override val covers: OnlineCoverProvider = object : OnlineCoverProvider {
        override suspend fun fillMissingCovers(songs: List<OnlineSong>): List<OnlineSong> {
            val cookie = session.current()?.cookie.orEmpty()
            return QqApi.fillCovers(QqHttp(), cookie, songs)
        }
    }

    /**
     * 推荐：每日 30 首 / 私人 FM / 推荐歌单。
     *
     * 三条都走 musicu，**登录后才有内容**（日推与私人 FM 是账号级推荐；只有推荐歌单
     * 匿名也能读）。未登录时日推与 FM 抛 `auth-required`，界面说「先登录」而不是「没有推荐」。
     */
    override val recommendations: OnlineRecommendationProvider = object : OnlineRecommendationProvider {

        override suspend fun dailySongs(): List<OnlineSong> {
            val cookie = requireCookie()
            return QqApi.dailySongs(QqHttp(), cookie)
        }

        override suspend fun personalFm(exclude: Set<String>): List<OnlineSong> {
            val cookie = requireCookie()
            return QqApi.personalFm(QqHttp(), cookie)
                .filterNot { "${it.sourceRef.providerId}:${it.sourceRef.mediaId}" in exclude }
        }

        override suspend fun recommendedPlaylists(limit: Int): List<OnlinePlaylist> =
            QqApi.recommendedPlaylists(QqHttp(), session.current()?.cookie.orEmpty(), limit)

        private fun requireCookie(): String = session.current()?.cookie?.takeIf { it.isNotBlank() }
            ?: throw OnlineProviderError(
                code = OnlineErrorCode.AUTH_REQUIRED,
                message = "请先在账户里登录 QQ 音乐",
                providerId = id,
            )
    }

    override val search: OnlineSearchProvider = object : OnlineSearchProvider {
        override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            val keyword = query.trim()
            if (keyword.isBlank()) return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)
            val page = offset / limit.coerceAtLeast(1) + 1
            val cookie = session.current()?.cookie.orEmpty()
            val songs = runCatching { QqApi.search(QqHttp(), cookie, keyword, limit, page) }
                .getOrElse { error ->
                    throw OnlineProviderError(
                        code = OnlineErrorCode.NETWORK,
                        message = error.message ?: "QQ 音乐搜索失败",
                        providerId = id,
                        cause = error,
                    )
                }
            val nextOffset = offset + songs.size
            return OnlinePage(
                items = songs,
                total = null,
                hasMore = songs.size >= limit,
                nextOffset = nextOffset,
            )
        }
    }

    override val playback: OnlinePlaybackProvider = object : OnlinePlaybackProvider {
        override suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource? {
            val account = session.current()
            val data = song.sourceRef.providerData
            val mid = data["mid"] ?: song.sourceRef.mediaId
            val result = QqApi.playUrl(
                http = QqHttp(),
                cookie = account?.cookie.orEmpty(),
                mid = mid,
                mediaMid = data["mediaMid"].orEmpty(),
                requestedQuality = quality(),
            )
            result.url?.let { url ->
                return OnlineAudioSource(
                    url = url,
                    fetchedAt = System.currentTimeMillis(),
                    quality = result.quality,
                )
            }
            throw OnlineProviderError(
                code = if (result.loginRequired || account == null) {
                    OnlineErrorCode.AUTH_REQUIRED
                } else {
                    OnlineErrorCode.SUBSCRIPTION_REQUIRED
                },
                message = result.message ?: "QQ 音乐没有返回播放地址",
                providerId = id,
            )
        }

        /**
         * 缓存只取 320k：QQ 的 `high` 档对应 M800（320k MP3）。
         * 平台只给 AAC 或拒答时返回 null，调用方回退播放地址。
         */
        override suspend fun getCacheAudioSource(song: OnlineSong): OnlineAudioSource? {
            val account = session.current()
            val data = song.sourceRef.providerData
            val mid = data["mid"] ?: song.sourceRef.mediaId
            val result = runCatching {
                QqApi.playUrl(
                    http = QqHttp(),
                    cookie = account?.cookie.orEmpty(),
                    mid = mid,
                    mediaMid = data["mediaMid"].orEmpty(),
                    requestedQuality = "high",
                )
            }.getOrNull() ?: return null
            return result.url?.let { url ->
                OnlineAudioSource(
                    url = url,
                    fetchedAt = System.currentTimeMillis(),
                    quality = result.quality,
                )
            }
        }
    }
}
