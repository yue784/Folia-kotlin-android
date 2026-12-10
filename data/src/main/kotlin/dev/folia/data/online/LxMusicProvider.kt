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
import dev.folia.domain.repository.OnlineLyricsProvider
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlinePlaybackProvider
import dev.folia.domain.repository.OnlineRecommendationProvider
import dev.folia.domain.repository.OnlineSearchProvider
import dev.folia.data.online.lx.LxSourceManager

/**
 * 洛雪音源（对应 sonnet `lxmusic/lxmusicProvider.ts` 的免登录那半边）。
 *
 * 它不是一个「平台」，而是「直接读各家公开网页接口」的一层：不要账号、不要 API 服务器，
 * 所以在账户页显示为**免登录**，也不需要任何登录按钮（`ProviderCapabilities` 里没有 auth）。
 *
 * 与另外几家的分工：网易云 / 酷狗 / QQ 走各自带登录态的接口，洛雪走它们**网页端**的公开接口。
 * 同一个关键词在两边都能搜到，区别是洛雪这一路未登录也能取到免费直链——
 * 这也是它存在的意义：不想登录时仍有一个能播的来源。
 */
class LxMusicProvider(
    /** 用户在设置里导入的自定义音源；没导入时它什么也不做，一切照旧走内置公有接口。 */
    private val customSources: LxSourceManager,
) : OnlineMusicProvider {

    override val id: String = PROVIDER_ID
    override val displayName: String = "洛雪音源"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        search = true,
        playback = true,
        lyrics = true,
        // 榜单当歌单：歌单墙上有洛雪那一栏（12 张榜），点进去是整屏曲目。
        playlists = true,
        // 「私人 FM」是榜单轮播，见 recommendations。
        recommendations = true,
        personalFm = true,
    )

    override val search: OnlineSearchProvider = object : OnlineSearchProvider {
        override suspend fun searchSongs(query: String, limit: Int, offset: Int): OnlinePage<OnlineSong> {
            if (query.isBlank()) return OnlinePage(emptyList(), 0, hasMore = false, nextOffset = offset)
            return LxMusicApi.search(query, limit, offset)
        }
    }

    override val playback: OnlinePlaybackProvider = object : OnlinePlaybackProvider {
        override suspend fun getAudioSource(song: OnlineSong): OnlineAudioSource {
            val nativeId = LxMusicApi.nativeId(song.sourceRef.mediaId) ?: throw OnlineProviderError(
                code = OnlineErrorCode.NOT_PLAYABLE,
                message = "这首不是洛雪认识的曲目 id：${song.sourceRef.mediaId}",
                providerId = PROVIDER_ID,
            )
            // 先问导入的音源：它们的存在意义就是补上「内置接口拿不到直链」的那部分。
            val custom = runCatching {
                customSources.resolveMusicUrl(
                    platform = "kw",
                    mediaId = nativeId,
                    title = song.name,
                    artist = song.artistText,
                    album = song.album?.name.orEmpty(),
                    durationMs = song.durationMs,
                    quality = "320k",
                )
            }.getOrNull()
            if (custom != null) {
                return OnlineAudioSource(
                    url = custom,
                    fetchedAt = System.currentTimeMillis(),
                    quality = "high",
                )
            }
            val url = LxMusicApi.audioUrl(nativeId) ?: throw OnlineProviderError(
                code = OnlineErrorCode.NOT_PLAYABLE,
                message = "酷我没有给这首歌免费直链（版权曲目要会员）。可在设置 → 洛雪音源里导入一个音源再试",
                providerId = PROVIDER_ID,
            )
            return OnlineAudioSource(
                url = url,
                fetchedAt = System.currentTimeMillis(),
                quality = "standard",
            )
        }
    }

    /**
     * 没导入（或全部关掉）音源时不出现。
     *
     * 洛雪这一路的价值全在「自定义音源」上：没有它，它就只是酷我公开接口的一层壳，
     * 而酷我那一套本该是内置兜底。没装音源还摆出一栏榜、一张私人 FM，是在冒充一个
     * 不存在的平台——用户点进去只会得到「取不到直链」。所以这里按「有没有可用音源」判。
     */
    override val isReadyForUse: Boolean get() = customSources.hasEnabledSources.value

    override val lyrics: OnlineLyricsProvider = object : OnlineLyricsProvider {
        override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult {
            val nativeId = LxMusicApi.nativeId(song.sourceRef.mediaId) ?: return OnlineLyricsResult()
            return LxMusicApi.lyrics(nativeId)
        }
    }

    /**
     * 曲库 = 酷我榜单。
     *
     * 洛雪没有账号，拿不到「我的歌单」；它有的是公开榜单，而榜单在界面上就是歌单：
     * 一张卡点进去是一屏曲目，能整屏入队。所以 `playlists` 这一格放榜单，而不是留空。
     */
    override val library: OnlineLibraryProvider = object : OnlineLibraryProvider {
        override suspend fun playlists(): List<OnlinePlaylist> = LxCharts.asPlaylists(PROVIDER_ID)

        override suspend fun playlistSongs(
            playlistId: String,
            limit: Int,
            offset: Int,
        ): OnlinePage<OnlineSong> {
            if (!LxCharts.isChart(playlistId)) {
                throw OnlineProviderError(
                    code = OnlineErrorCode.UNSUPPORTED,
                    message = "洛雪只知道榜单，读不了歌单 $playlistId",
                    providerId = PROVIDER_ID,
                )
            }
            return LxCharts.songs(playlistId, limit, offset)
        }
    }

    override val recommendations: OnlineRecommendationProvider = object : OnlineRecommendationProvider {
        /**
         * 洛雪没有「每日推荐」：没有账号就没有画像，端上拼一份交给用户是在编。
         * 返回空表而不是抛异常——推荐页那一格本来就不会出现（`dailySongs` 能力是关的）。
         */
        override suspend fun dailySongs(): List<OnlineSong> = emptyList()

        /**
         * 私人 FM = 从热歌榜 + 飙升榜里打乱着放。
         *
         * 它不是「猜你喜欢」，但在「一直有歌、风格跟着当下热点走」这件事上是成立的，
         * 界面上也照实写「从榜单里挑的」，不冒充个性化推荐。
         */
        override suspend fun personalFm(exclude: Set<String>): List<OnlineSong> =
            // 放映中把最后一份音源删掉时，别再续下一批：洛雪此刻已经不该存在了。
            if (!isReadyForUse) emptyList() else LxCharts.fmBatch(exclude)

        override suspend fun recommendedPlaylists(limit: Int): List<OnlinePlaylist> = emptyList()
    }

    private companion object {
        const val PROVIDER_ID = "lxmusic"
    }
}
