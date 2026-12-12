package dev.folia.domain.recommendation

import dev.folia.domain.model.ExploreItem
import dev.folia.domain.model.ExplorePage
import dev.folia.domain.model.ExploreSection
import dev.folia.domain.model.OnlinePlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreTuningTest {

    private fun collections(prefix: String, count: Int): List<ExploreItem> =
        (1..count).map { index ->
            ExploreItem.Collection(
                OnlinePlaylist(
                    id = "$prefix-$index",
                    providerId = "netease",
                    name = "$prefix $index",
                ),
            )
        }

    private fun page() = ExplorePage(
        sections = listOf(
            ExploreSection("recommended-playlists", "推荐歌单", collections("p", 20)),
            ExploreSection("daily", "每日推荐", collections("d", 50)),
            ExploreSection("personal-fm", "私人 FM", collections("f", 30)),
        ),
    )

    @Test
    fun `均衡档按默认上限裁剪并保持顺序`() {
        val tuned = ExploreTuning.apply(
            page(),
            LocalRecommendationPreferences.Tuning(
                mix = LocalRecommendationPreferences.Mix.BALANCED,
                dailySize = 30,
                fmSize = 20,
            ),
        )
        assertEquals(
            listOf("recommended-playlists", "daily", "personal-fm"),
            tuned.sections.map { it.id },
        )
        assertEquals(12, tuned.sections[0].items.size)
        assertEquals(30, tuned.sections[1].items.size)
        assertEquals(20, tuned.sections[2].items.size)
    }

    @Test
    fun `探索优先把 FM 放最前且少给歌单`() {
        val tuned = ExploreTuning.apply(
            page(),
            LocalRecommendationPreferences.Tuning(
                mix = LocalRecommendationPreferences.Mix.DISCOVER,
                dailySize = 20,
                fmSize = 10,
            ),
        )
        assertEquals(
            listOf("personal-fm", "daily", "recommended-playlists"),
            tuned.sections.map { it.id },
        )
        assertEquals(8, tuned.sections[2].items.size)
        assertEquals(10, tuned.sections[0].items.size)
    }

    @Test
    fun `熟悉优先多给歌单`() {
        val tuned = ExploreTuning.apply(
            page(),
            LocalRecommendationPreferences.Tuning(
                mix = LocalRecommendationPreferences.Mix.FAMILIAR,
                dailySize = 50,
                fmSize = 30,
            ),
        )
        assertEquals(18, tuned.sections[0].items.size)
        assertEquals(50, tuned.sections[1].items.size)
        assertEquals(30, tuned.sections[2].items.size)
    }

    @Test
    fun `未知分区保留并排在已知分区之后`() {
        val input = page().copy(
            sections = page().sections + ExploreSection("platform-extra", "平台分区", collections("x", 3)),
        )
        val tuned = ExploreTuning.apply(
            input,
            LocalRecommendationPreferences.Tuning(
                mix = LocalRecommendationPreferences.Mix.BALANCED,
                dailySize = 30,
                fmSize = 20,
            ),
        )
        assertEquals("platform-extra", tuned.sections.last().id)
        assertEquals(3, tuned.sections.last().items.size)
    }

    @Test
    fun `裁空的分区不再出现`() {
        val input = ExplorePage(sections = listOf(ExploreSection("daily", "每日推荐", emptyList())))
        val tuned = ExploreTuning.apply(
            input,
            LocalRecommendationPreferences.Tuning(
                mix = LocalRecommendationPreferences.Mix.BALANCED,
                dailySize = 30,
                fmSize = 20,
            ),
        )
        assertTrue(tuned.sections.isEmpty())
    }
}
