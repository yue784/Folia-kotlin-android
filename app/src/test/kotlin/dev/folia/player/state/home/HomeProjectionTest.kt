package dev.folia.player.state.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页共享投影（两套主题共用）的纯规则测试。 */
class HomeProjectionTest {

    @Test
    fun `文件夹标题超过两层才折叠 首末层保留`() {
        assertEquals("Music/Rock", formatHomeFolderTitle("Music/Rock"))
        assertEquals("Music/…/2026", formatHomeFolderTitle("Music/Rock/Live/2026"))
        assertEquals("Music/…/2026", formatHomeFolderTitle("Music\\Rock\\Live\\2026"))
        assertEquals("", formatHomeFolderTitle("   "))
    }

    @Test
    fun `文件夹卡显示折叠路径 第二行保留原始路径`() {
        val card = HomeCard(
            id = "folder-x",
            name = "Music/Rock/Live/2026",
            type = HomeCardType.FOLDER,
            trackIds = emptyList(),
            trackCount = 2,
            description = "Music/Rock/Live/2026",
        )
        assertEquals("Music/…/2026", card.homeDisplayName())
        assertEquals("Music/Rock/Live/2026", card.homeSecondaryText())
    }

    @Test
    fun `在线歌单第二行优先创建者 摘要不重复第二行`() {
        val card = HomeCard(
            id = "online:netease:1",
            name = "晚风",
            type = HomeCardType.ONLINE_PLAYLIST,
            trackIds = emptyList(),
            trackCount = 12,
            description = "网易云音乐",
            providerId = "netease",
            creator = "张三",
        )
        assertEquals("张三", card.homeSecondaryText())
        assertEquals("", card.homeSummaryText())

        val noCreator = card.copy(creator = null, description = "一个很长的歌单说明")
        assertEquals("一个很长的歌单说明", noCreator.homeSecondaryText())
        assertEquals("", noCreator.homeSummaryText())
    }

    @Test
    fun `平台名优先注册表 缺省回退真实名称`() {
        assertEquals("网易云音乐", providerLabel("netease", emptyMap()))
        assertEquals("QQ 音乐", providerLabel("qq", emptyMap()))
        assertEquals("自定义平台", providerLabel("netease", mapOf("netease" to "自定义平台")))
        assertEquals("在线", providerLabel("", emptyMap()))
        assertTrue(ONLINE_PROVIDER_ORDER.first() == "netease")
        assertTrue(ONLINE_PROVIDER_ORDER.last() == "navidrome")
    }

    @Test
    fun `专辑卡第二行是歌手 歌手卡回退类型名`() {
        val album = HomeCard(
            id = "album-1",
            name = "专辑名",
            type = HomeCardType.ALBUM,
            trackIds = emptyList(),
            trackCount = 3,
            description = "某歌手",
        )
        assertEquals("某歌手", album.homeSecondaryText())

        val artist = HomeCard(
            id = "artist-1",
            name = "某歌手",
            type = HomeCardType.ARTIST,
            trackIds = emptyList(),
            trackCount = 3,
        )
        assertEquals("歌手", artist.homeSecondaryText())
    }

    @Test
    fun `首页全量卡片覆盖六组 不包含标签卡`() {
        val ready = HomeContent.Ready(
            foliaCards = listOf(HomeCard("f", "Folia", HomeCardType.PLAYLIST, emptyList(), 0)),
            folders = listOf(HomeCard("d", "目录", HomeCardType.FOLDER, emptyList(), 0)),
            albums = listOf(HomeCard("a", "专辑", HomeCardType.ALBUM, emptyList(), 0)),
            artists = listOf(HomeCard("ar", "歌手", HomeCardType.ARTIST, emptyList(), 0)),
            onlineCards = listOf(HomeCard("o", "在线", HomeCardType.ONLINE_PLAYLIST, emptyList(), 0)),
            onlineAlbums = listOf(HomeCard("oa", "在线专辑", HomeCardType.ONLINE_ALBUM, emptyList(), 0)),
            radio = listOf(HomeCard("r", "推荐", HomeCardType.ONLINE_DAILY, emptyList(), 0)),
        )
        assertEquals(listOf("f", "o", "r", "oa", "d", "a", "ar"), ready.allHomeCards().map { it.id })
        assertTrue(ready.allHomeCards().none { it.id.startsWith(HOME_TAG_CARD_ID_PREFIX) })
    }
}
