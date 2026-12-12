package dev.folia.data.online

import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.ExplorePage
import dev.folia.domain.model.ExploreSection
import dev.folia.domain.repository.OnlineMusicProvider
import dev.folia.domain.repository.OnlineRecommendationProvider

/**
 * 探索页的「组合式」实现：没有原生首页推荐接口的平台，用已有三件能力拼出一页。
 *
 * 这不是降级成空页：网易云 / QQ / 酷狗 的每日推荐、推荐歌单、私人 FM 都是真实接口，
 * 组合出来的分区与平台原生首页的构成高度重合（推荐歌单 + 每日 + FM），而且稳定得多——
 * 原生首页接口的 block 结构各平台、各版本都不一样，接一个坏的比组合三个好的更糟。
 *
 * 分区顺序按「打开探索页最想先看到什么」排：推荐歌单（能整张听）→ 每日推荐（今天的新歌）
 * → 私人 FM（不想选的时候一直放）。
 */
internal object ExploreComposer {

    private const val DAILY_LIMIT = 50
    private const val PLAYLIST_LIMIT = 12
    private const val FM_LIMIT = 20

    suspend fun compose(
        provider: OnlineMusicProvider,
        recommendations: OnlineRecommendationProvider,
    ): ExplorePage {
        val sections = ArrayList<ExploreSection>(3)

        // 推荐歌单：匿名也能拿到，失败只少一块。
        if (provider.capabilities.recommendedPlaylists) {
            val playlists = runCatching { recommendations.recommendedPlaylists(PLAYLIST_LIMIT) }
                .getOrElse { emptyList() }
            if (playlists.isNotEmpty()) {
                sections += ExploreSection(
                    id = "recommended-playlists",
                    title = "推荐歌单",
                    items = playlists.map { ExploreItem.Collection(it) },
                )
            }
        }

        // 每日推荐：未登录会抛 auth-required，这里吞掉——探索页不该因为一个分区未登录就整页报错。
        if (provider.capabilities.dailySongs) {
            val songs = runCatching { recommendations.dailySongs() }.getOrElse { emptyList() }
            if (songs.isNotEmpty()) {
                sections += ExploreSection(
                    id = "daily",
                    title = "每日推荐",
                    items = songs.take(DAILY_LIMIT).map { ExploreItem.Song(it) },
                )
            }
        }

        // 私人 FM：同样可能未登录；失败就不出这块。
        if (provider.capabilities.personalFm) {
            val songs = runCatching { recommendations.personalFm(emptySet()) }.getOrElse { emptyList() }
            if (songs.isNotEmpty()) {
                sections += ExploreSection(
                    id = "personal-fm",
                    title = "私人 FM",
                    items = songs.take(FM_LIMIT).map { ExploreItem.Song(it) },
                )
            }
        }

        return ExplorePage(sections = sections, nextCursor = null, refreshReadsAnew = false)
    }
}
