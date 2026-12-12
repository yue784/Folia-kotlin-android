package dev.folia.domain.recommendation

import dev.folia.domain.model.ExplorePage
import dev.folia.domain.model.ExploreSection

/**
 * 把「本端推荐偏好」落到一页探索内容上。
 *
 * 纯函数：同一个输入永远得到同一个输出，方便单测，也让「偏好到底改变了什么」一眼可查。
 *
 * 三项偏好各自的作用：
 *  - [LocalRecommendationPreferences.Mix]：调整分区顺序与推荐歌单的数量——熟悉优先把
 *    「每日推荐 / 推荐歌单」放前面、少给陌生歌单；探索优先把 FM 放前面、只留少量歌单；
 *  - 每日推荐数量：截断 `daily` 分区；
 *  - FM 每批数量：截断 `personal-fm` 分区。
 *
 * 分区 id 认的是 [dev.folia.data.online.ExploreComposer] 产出的稳定 id；平台原生分区
 * （id 由平台给）不截断，只参与排序——截断一个不认识的平台分区会把它切成半块。
 */
object ExploreTuning {

    private const val DAILY = "daily"
    private const val FM = "personal-fm"
    private const val PLAYLISTS = "recommended-playlists"

    fun apply(page: ExplorePage, tuning: LocalRecommendationPreferences.Tuning): ExplorePage {
        val sectionOrder = when (tuning.mix) {
            LocalRecommendationPreferences.Mix.FAMILIAR -> listOf(PLAYLISTS, DAILY, FM)
            LocalRecommendationPreferences.Mix.BALANCED -> listOf(PLAYLISTS, DAILY, FM)
            LocalRecommendationPreferences.Mix.DISCOVER -> listOf(FM, DAILY, PLAYLISTS)
        }
        val playlistLimit = when (tuning.mix) {
            LocalRecommendationPreferences.Mix.FAMILIAR -> 18
            LocalRecommendationPreferences.Mix.BALANCED -> 12
            LocalRecommendationPreferences.Mix.DISCOVER -> 8
        }

        val tuned = page.sections.mapNotNull { section ->
            val items = when (section.id) {
                DAILY -> section.items.take(tuning.dailySize)
                FM -> section.items.take(tuning.fmSize)
                PLAYLISTS -> section.items.take(playlistLimit)
                else -> section.items
            }
            if (items.isEmpty()) null else section.copy(items = items)
        }

        val ordered = tuned.sortedWith(
            compareBy { section ->
                val known = sectionOrder.indexOf(section.id)
                if (known >= 0) known else sectionOrder.size
            },
        )
        return page.copy(sections = ordered)
    }

    /** 给调试/测试用：按 id 找分区。 */
    fun section(page: ExplorePage, id: String): ExploreSection? =
        page.sections.firstOrNull { it.id == id }
}
