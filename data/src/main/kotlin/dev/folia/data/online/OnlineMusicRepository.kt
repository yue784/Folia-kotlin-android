package dev.folia.data.online

import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.ExploreItemsPage
import dev.folia.domain.model.ExplorePage
import dev.folia.domain.model.OnlineAudioSource
import dev.folia.domain.model.OnlineErrorCode
import dev.folia.domain.model.OnlineLyricsResult
import dev.folia.domain.model.OnlinePage
import dev.folia.domain.model.OnlinePlaylist
import dev.folia.domain.model.OnlineProviderError
import dev.folia.domain.model.OnlineSong
import dev.folia.domain.model.PreferenceValue
import dev.folia.domain.model.ProviderCapabilities
import dev.folia.domain.model.RecommendationPreferences
import dev.folia.domain.repository.OnlineMusicFacade
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlineProviderRegistry

/**
 * 在线音乐门面实现（对应 sonnet `omni.ts`）。
 *
 * 平台清单只从这里取，UI 拿到的永远是 `OnlineMusicProvider` 接口，
 * 不出现 `KugouProvider` 这种具体类型 —— 契约 01 §2 的依赖方向不变式。
 */
class OnlineMusicRepository : OnlineMusicFacade {

    override fun providers(): List<OnlineMusicProvider> = OnlineProviderRegistry.list()

    override fun capabilitiesOf(providerId: String): ProviderCapabilities? =
        OnlineProviderRegistry.get(providerId)?.capabilities

    override suspend fun searchSongs(
        providerId: String,
        query: String,
        limit: Int,
        offset: Int,
    ): OnlinePage<OnlineSong> {
        val provider = OnlineProviderRegistry.require(providerId)
        val search = provider.search ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 不支持搜索",
            providerId = providerId,
        )
        val page = search.searchSongs(query, limit, offset)
        return page.withFilledCovers(provider)
    }

    override suspend fun resolveAudioSource(song: OnlineSong): OnlineAudioSource {
        val provider = OnlineProviderRegistry.forSong(song) ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNAVAILABLE,
            message = "未注册的平台：${song.sourceRef.providerId}",
            providerId = song.sourceRef.providerId,
        )
        val playback = provider.playback ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 不支持播放",
            providerId = provider.id,
        )
        return playback.getAudioSource(song) ?: throw OnlineProviderError(
            code = OnlineErrorCode.NOT_PLAYABLE,
            message = "${provider.displayName} 没有给出播放地址",
            providerId = provider.id,
        )
    }

    override suspend fun resolveCacheAudioSource(song: OnlineSong): OnlineAudioSource? {
        val playback = OnlineProviderRegistry.forSong(song)?.playback ?: return null
        // 缓存是可选优化：平台不支持低档、或取流被拒，都不该冒泡到播放路径。
        return runCatching { playback.getCacheAudioSource(song) }.getOrNull()
    }

    override suspend fun playlists(providerId: String): List<OnlinePlaylist> {
        val provider = OnlineProviderRegistry.get(providerId) ?: return emptyList()
        val library = provider.library ?: return emptyList()
        // 单个平台失败不该让整面墙空掉：收藏的歌单读到一半报错时返回已读到的部分。
        return runCatching { library.playlists() }.getOrElse { emptyList() }
    }

    override suspend fun playlistSongs(
        providerId: String,
        playlistId: String,
        limit: Int,
        offset: Int,
    ): OnlinePage<OnlineSong> {
        val provider = OnlineProviderRegistry.require(providerId)
        val library = provider.library ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 不支持读取歌单",
            providerId = providerId,
        )
        val page = library.playlistSongs(playlistId, limit, offset)
        return page.withFilledCovers(provider)
    }

    override suspend fun dailySongs(providerId: String): List<OnlineSong> {
        val provider = OnlineProviderRegistry.get(providerId) ?: return emptyList()
        val recommendations = provider.recommendations ?: return emptyList()
        // 推荐是首页的一排卡：一个平台未登录 / 网络失败不该让整页空掉，所以这里吞错给空表；
        // 私人 FM 是用户主动点开的，错误要冒到界面（见 personalFm）。
        return runCatching { recommendations.dailySongs() }.getOrElse { emptyList() }
            .withFilledCovers(provider)
    }

    override suspend fun personalFm(providerId: String, exclude: Set<String>): List<OnlineSong> {
        val provider = OnlineProviderRegistry.require(providerId)
        val recommendations = provider.recommendations ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 没有私人 FM",
            providerId = providerId,
        )
        return recommendations.personalFm(exclude).withFilledCovers(provider)
    }

    override suspend fun recommendedPlaylists(providerId: String, limit: Int): List<OnlinePlaylist> {
        val provider = OnlineProviderRegistry.get(providerId) ?: return emptyList()
        val recommendations = provider.recommendations ?: return emptyList()
        return runCatching { recommendations.recommendedPlaylists(limit) }.getOrElse { emptyList() }
    }

    /** 封面兜底（列表版）：推荐接口同样会裁封面，走同一套补图。 */
    private suspend fun List<OnlineSong>.withFilledCovers(provider: OnlineMusicProvider): List<OnlineSong> {        val covers = provider.covers ?: return this
        if (isEmpty() || all { !it.album?.coverUrl.isNullOrBlank() }) return this
        return runCatching { covers.fillMissingCovers(this) }.getOrNull() ?: this
    }

    /**
     * 封面兜底：列表接口裁掉封面时（cloudlist / GetSongList 等），在这里**统一**补一次。
     *
     * 放在门面而不是各 provider 的 `library` 里，是为了让「补封面」只有一处调用：
     * 搜索、歌单、以后新增的任何列表接口都走同一套，不会出现某个入口忘了补。
     * 补图是增强项，失败就原样返回，绝不影响列表本身。
     */
    private suspend fun OnlinePage<OnlineSong>.withFilledCovers(
        provider: OnlineMusicProvider,
    ): OnlinePage<OnlineSong> {
        val covers = provider.covers ?: return this
        if (items.isEmpty() || items.all { !it.album?.coverUrl.isNullOrBlank() }) return this
        val filled = runCatching { covers.fillMissingCovers(items) }.getOrNull() ?: return this
        return copy(items = filled)
    }

    /**
     * 歌词：先取歌曲所属平台，取不到再跨源回退。
     *
     * 上游有独立的歌词源链与自动匹配（`sourcePriority.ts` / `autoMatchBestLyric.ts`）；
     * 本端至少要做到「主源失败时，用同名同歌手的候选去其他平台再取一次」，
     * 否则 QQ / Navidrome 这类不提供歌词的来源会永远显示暂无歌词。
     *
     * 回退只在主源**没有歌词**时发生；纯音乐标记直接返回，不去别的平台找一首同名歌。
     */
    override suspend fun getLyrics(song: OnlineSong): OnlineLyricsResult {
        val primary = OnlineProviderRegistry.forSong(song) ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNAVAILABLE,
            message = "未注册的平台：${song.sourceRef.providerId}",
            providerId = song.sourceRef.providerId,
        )
        val primaryLyrics = primary.lyrics
        val first = runCatching { primaryLyrics?.getLyrics(song) }.getOrNull()
        if (first?.isPureMusic == true) return first
        first?.let { if (!it.lyrics.isNullOrEmpty()) return it }

        val query = listOf(song.name, song.artists.firstOrNull()?.name.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (query.isBlank()) return first ?: OnlineLyricsResult()

        for (candidate in OnlineProviderRegistry.list()) {
            if (candidate.id == primary.id) continue
            val search = candidate.search ?: continue
            val lyrics = candidate.lyrics ?: continue
            if (!candidate.isReadyForUse) continue
            val matches = runCatching { search.searchSongs(query, FALLBACK_SEARCH_LIMIT, 0).items }
                .getOrNull()
                .orEmpty()
            val best = matches
                .map { it to lyricMatchScore(song, it) }
                .filter { it.second >= FALLBACK_SCORE_THRESHOLD }
                .maxByOrNull { it.second }
                ?.first
                ?: continue
            val result = runCatching { lyrics.getLyrics(best) }.getOrNull() ?: continue
            if (!result.lyrics.isNullOrEmpty()) {
                return result.copy(sourceProviderId = candidate.id)
            }
        }
        return first ?: OnlineLyricsResult()
    }

    /**
     * 同名同歌手的粗匹配（0..1）：标题完全一致 0.6，包含 0.4；
     * 歌手名出现在候选里再 +0.4。低于 0.7 不接受，避免把翻唱/同名片当成歌词。
     */
    private fun lyricMatchScore(target: OnlineSong, candidate: OnlineSong): Double {
        val want = normalizeLyricText(target.name)
        val got = normalizeLyricText(candidate.name)
        if (want.isBlank() || got.isBlank()) return 0.0
        var score = when {
            want == got -> 0.6
            got.contains(want) || want.contains(got) -> 0.4
            else -> 0.0
        }
        if (score == 0.0) return 0.0
        val artist = normalizeLyricText(target.artists.firstOrNull()?.name.orEmpty())
        val candidateArtists = candidate.artists.joinToString(" ") { normalizeLyricText(it.name) }
        if (artist.isNotBlank() && candidateArtists.contains(artist)) score += 0.4
        return score
    }

    private fun normalizeLyricText(value: String): String =
        value.lowercase().replace(Regex("[\\s\\p{Punct}·・]+"), "")

    private companion object {
        const val FALLBACK_SEARCH_LIMIT = 5
        const val FALLBACK_SCORE_THRESHOLD = 0.7
    }

    override suspend fun setLiked(providerId: String, mediaId: String, liked: Boolean) {
        val provider = OnlineProviderRegistry.require(providerId)
        val likes = provider.likes ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 不能收藏",
            providerId = providerId,
        )
        likes.setLiked(mediaId, liked)
    }

    override suspend fun likedIds(providerId: String, limit: Int): Set<String> {
        val provider = OnlineProviderRegistry.get(providerId) ?: return emptySet()
        val likes = provider.likes ?: return emptySet()
        // 点亮红心是增强项：拉不到就当作「都没收藏」，不该让播放页报错或空白。
        return runCatching { likes.likedIds(limit) }.getOrElse { emptySet() }
    }

    // ---------------------------------------------------------------------
    // 探索页与推荐偏好
    // ---------------------------------------------------------------------

    override suspend fun exploreFeed(providerId: String, cursor: String?): ExplorePage {
        val provider = OnlineProviderRegistry.get(providerId) ?: return ExplorePage(emptyList())
        val recommendations = provider.recommendations ?: return ExplorePage(emptyList())

        if (provider.capabilities.explore) {
            val native = runCatching { recommendations.exploreFeed(cursor) }.getOrNull()
            if (native != null) return native.withFilledCovers(provider)
        }
        // 组合式探索页没有第二个 cursor：翻到「更多」时如实返回空页，而不是把首页再给一遍。
        if (cursor != null) return ExplorePage(emptyList())
        return ExploreComposer.compose(provider, recommendations).withFilledCovers(provider)
    }

    override suspend fun exploreSectionItems(providerId: String, cursor: String): ExploreItemsPage {
        val provider = OnlineProviderRegistry.get(providerId) ?: return ExploreItemsPage(emptyList())
        val recommendations = provider.recommendations ?: return ExploreItemsPage(emptyList())
        if (!provider.capabilities.exploreSections) return ExploreItemsPage(emptyList())
        return runCatching { recommendations.exploreSectionItems(cursor) }
            .getOrElse { ExploreItemsPage(emptyList()) }
    }

    override suspend fun recommendationPreferences(providerId: String): RecommendationPreferences {
        val provider = OnlineProviderRegistry.require(providerId)
        val recommendations = provider.recommendations ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 没有推荐",
            providerId = providerId,
        )
        if (!provider.capabilities.recommendationPreferences) {
            throw OnlineProviderError(
                code = OnlineErrorCode.UNSUPPORTED,
                message = "${provider.displayName} 没有推荐偏好",
                providerId = providerId,
            )
        }
        return recommendations.recommendationPreferences()
    }

    override suspend fun saveRecommendationPreferences(
        providerId: String,
        changes: Map<String, PreferenceValue>,
    ): Boolean {
        val provider = OnlineProviderRegistry.require(providerId)
        val recommendations = provider.recommendations ?: throw OnlineProviderError(
            code = OnlineErrorCode.UNSUPPORTED,
            message = "${provider.displayName} 没有推荐",
            providerId = providerId,
        )
        if (!provider.capabilities.recommendationPreferences) {
            throw OnlineProviderError(
                code = OnlineErrorCode.UNSUPPORTED,
                message = "${provider.displayName} 不支持保存推荐偏好",
                providerId = providerId,
            )
        }
        return recommendations.saveRecommendationPreferences(changes)
    }

    /** 探索页补封面：分区里的歌逐条补，失败就原样返回。 */
    private suspend fun ExplorePage.withFilledCovers(provider: OnlineMusicProvider): ExplorePage {
        val covers = provider.covers ?: return this
        val songs = sections.flatMap { section ->
            section.items.mapNotNull { (it as? ExploreItem.Song)?.song }
        }
        if (songs.isEmpty() || songs.all { !it.album?.coverUrl.isNullOrBlank() }) return this
        val filled = runCatching { covers.fillMissingCovers(songs) }.getOrNull() ?: return this
        val byKey = filled.associateBy { "song:${it.sourceRef.providerId}:${it.sourceRef.mediaId}" }
        return copy(
            sections = sections.map { section ->
                section.copy(
                    items = section.items.map { item ->
                        if (item is ExploreItem.Song) {
                            byKey["song:${item.song.sourceRef.providerId}:${item.song.sourceRef.mediaId}"]
                                ?.let { ExploreItem.Song(it) } ?: item
                        } else {
                            item
                        }
                    },
                )
            },
        )
    }
}
