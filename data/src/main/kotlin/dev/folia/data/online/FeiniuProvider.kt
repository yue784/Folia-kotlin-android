package dev.folia.data.online

import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.repository.OnlineLibraryProvider
import dev.folia.domain.repository.OnlineLikeProvider
import dev.folia.domain.repository.OnlineLyricsProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlinePlaybackProvider
import dev.folia.domain.repository.OnlineRecommendationProvider
import dev.folia.domain.repository.OnlineSearchProvider

/**
 * 飞牛音乐（fnOS 自建 NAS 上的「音乐」应用）。
 *
 * 它和网易云 / QQ / 酷狗不是一类东西：
 *  - 没有二维码，也没有中间服务器 —— 用户在表单里填 **地址（或 FN ID）+ 用户名 + 密码**；
 *  - 曲库是用户自己的，所以「搜索 / 播放 / 歌词」之外的能力（推荐、日推、歌单广场）
 *    这里一个都不声明：没实现就不能在开关上撒谎（契约 01 §5）。
 *
 * 未登录时 [isReadyForUse] 为假：平台仍然注册着（账户页要能画那一行、能点登录），
 * 但不会出现在搜索来源里 —— 否则用户点进去得到的是一个必然失败的来源。
 */
class FeiniuProvider(
    private val sessions: FeiniuSessionStore,
    private val api: FeiniuApi,
) : OnlineMusicProvider {

    override val id: String = PROVIDER_ID
    override val displayName: String = "飞牛音乐"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        search = true,
        playback = true,
        lyrics = true,
        // 曲库是用户自己的：歌单一栏（「全部歌曲」「我喜欢的」+ 自建歌单）是它最有用的入口。
        playlists = true,
        // 漫游：飞牛服务端按 roamId 串起来的随机播放，拿来当私人 FM 正合适。
        personalFm = true,
        // 收藏是写接口（/favorite-track/create|delete），不是本地状态：心亮着就代表 NAS 上真的收藏了。
        likes = true,
    )

    override val search: OnlineSearchProvider = object : OnlineSearchProvider {
        override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            if (query.isBlank()) return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)
            return api.search(query, limit, offset)
        }
    }

    override val playback: OnlinePlaybackProvider = object : OnlinePlaybackProvider {
        override suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource {
            val session = sessions.current() ?: throw OnlineProviderError(
                code = OnlineErrorCode.AUTH_REQUIRED,
                message = "飞牛还没有登录",
                providerId = PROVIDER_ID,
            )
            if (song.sourceRef.providerData["unavailable"] == "1") {
                throw OnlineProviderError(
                    code = OnlineErrorCode.NOT_PLAYABLE,
                    message = "这台飞牛上这首歌的音频文件已被删除",
                    providerId = PROVIDER_ID,
                )
            }
            val (url, headers) = api.streamOf(session, song.sourceRef.mediaId)
            return OnlineAudioSource(
                url = url,
                fetchedAt = System.currentTimeMillis(),
                // 飞牛给的是原始文件（无损 / 原码率），没有「档位」概念：照实说 lossless。
                quality = "lossless",
                headers = headers,
            )
        }
    }

    override val library: OnlineLibraryProvider = object : OnlineLibraryProvider {
        override suspend fun playlists(): List<OnlinePlaylist> = api.playlists()

        override suspend fun playlistSongs(playlistId: String, limit: Int, offset: Int): OnlinePage<OnlineSong> =
            api.playlistSongs(playlistId, limit, offset)
    }

    override val lyrics: OnlineLyricsProvider = object : OnlineLyricsProvider {
        override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult = api.lyrics(song)
    }

    /**
     * 推荐：飞牛没有「猜你喜欢」这种算法推荐，但它有**漫游**——服务端按 roamId
     * 一首接一首地挑（见 [FeiniuApi.roamBatch]）。这就够撑起一个私人 FM，
     * 所以只声明 [ProviderCapabilities.personalFm] 一项，日推 / 推荐歌单仍为 false。
     */
    override val recommendations: OnlineRecommendationProvider = object : OnlineRecommendationProvider {
        override suspend fun dailySongs(): List<OnlineSong> = emptyList()

        override suspend fun personalFm(exclude: Set<String>): List<OnlineSong> =
            api.roamBatch(limit = FM_BATCH, exclude = exclude)

        override suspend fun recommendedPlaylists(limit: Int): List<OnlinePlaylist> = emptyList()
    }

    override val likes: OnlineLikeProvider = object : OnlineLikeProvider {
        override suspend fun setLiked(mediaId: String, liked: Boolean) = api.setFavorite(mediaId, liked)

        override suspend fun likedIds(limit: Int): Set<String> = api.favoriteIds(limit)
    }

    override val isReadyForUse: Boolean get() = sessions.current() != null

    private companion object {
        const val PROVIDER_ID = "feiniu"

        /** 一批几首：飞牛每首一次请求，8 首在局域网里约一两秒，起播不至于等太久。 */
        const val FM_BATCH = 8
    }
}
