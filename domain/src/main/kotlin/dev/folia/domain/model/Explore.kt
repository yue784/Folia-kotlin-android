package dev.folia.domain.model

/**
 * 探索页（推荐页）的数据形状。
 *
 * 对齐上游 `ProviderExploreItem / ProviderExploreSection / ProviderExplorePage`，
 * 但只保留触屏端用得到的部分：一个分区就是一排（歌 + 歌单卡），分区的「更多」由
 * 自己的 cursor 翻，整页的「更多分区」由页 cursor 翻。
 *
 * cursor 对调用方是不透明字符串：平台怎么编码它（offset、页码、签名）不该泄漏到 UI。
 */
sealed interface ExploreItem {
    data class Song(val song: OnlineSong) : ExploreItem
    data class Collection(val playlist: OnlinePlaylist, val isMix: Boolean = false) : ExploreItem

    /** 去重与 LazyColumn key：同一页里同一首 / 同一张歌单只出现一次。 */
    val key: String
        get() = when (this) {
            is Song -> "song:${song.sourceRef.providerId}:${song.sourceRef.mediaId}"
            is Collection -> "collection:${playlist.providerId}:${playlist.id}"
        }
}

data class ExploreSection(
    val id: String,
    val title: String,
    val items: List<ExploreItem>,
    /** 有更多条目时非空，交给 [OnlineRecommendationProvider.exploreSectionItems]。 */
    val moreCursor: String? = null,
)

data class ExplorePage(
    val sections: List<ExploreSection>,
    val nextCursor: String? = null,
    /**
     * 平台的页面「只有整页重读才会变」：此时「换一批」直接重读首页，而不是让每个分区
     * 顺着自己的 cursor 往下翻。网易云属于这一类（首页推荐是按请求现算的）。
     */
    val refreshReadsAnew: Boolean = false,
)

data class ExploreItemsPage(
    val items: List<ExploreItem>,
    val moreCursor: String? = null,
)
