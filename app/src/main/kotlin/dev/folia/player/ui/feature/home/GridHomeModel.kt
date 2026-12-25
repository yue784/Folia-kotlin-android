package dev.folia.player.ui.feature.home

import androidx.compose.ui.graphics.vector.ImageVector
import dev.folia.player.state.home.HOME_TAG_CARD_ID_PREFIX
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeContent
import dev.folia.player.state.home.LocalSection
import dev.folia.player.state.home.ONLINE_PROVIDER_ORDER
import dev.folia.player.state.home.providerLabel
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 网格首页的「来源 → 分组 → 二级页 → 卡片」投影（对应 major `core/home/homeSources` + 三个 Grid3D 视图）。
 *
 * 只做**网格**自己的结构：一级组（Folia / 各在线平台 / 本地 / Navidrome）、每组可切/可跳的二级页、
 * 每页的卡片与空态。主题无关的规则（平台顺序/回退名/标签卡/卡片文本）在 `state/home/HomeProjection`，
 * Bravais 的首页结构由它自己的 `BravaisHomeScreen` 投影，两边不互相复制数据规则。
 */

enum class HomeGroupKind { Folia, Online, Local }

/** 一级组：`Folia` / `online:<providerId>`（Navidrome 用 `navidrome`，同 major 的组键）/ `local`。 */
data class HomeGroup(
    val key: String,
    val label: String,
    val kind: HomeGroupKind,
    val providerId: String? = null,
)

/**
 * 二级页：[door] = 不是列表页、点了直接走人（探索 / 地图），永远显示图标 + 文字且不参与选中；
 * 其余是可切换的 section。
 */
data class GridSection(
    val key: String,
    val label: String,
    val icon: ImageVector?,
    val door: Boolean = false,
)

object GridHomeKeys {
    const val FOLIA = "folia"
    const val LOCAL = "local"
    const val NAVIDROME = "navidrome"

    const val FOLIA_PLAYLISTS = "playlists"
    const val FOLIA_TAGS = "tags"

    const val LOCAL_FOLDERS = "folders"
    const val LOCAL_ALBUMS = "albums"
    const val LOCAL_ARTISTS = "artists"

    const val ONLINE_PLAYLIST = "playlist"
    const val ONLINE_RADIO = "radio"
    const val ONLINE_EXPLORE = "explore"
    const val ONLINE_ALBUMS = "albums"

    /** 在线平台组键：Navidrome 单独成组并沿用 major 的 `navidrome` 键，其余 `online:<providerId>`。 */
    fun onlineGroup(providerId: String): String =
        if (providerId == "navidrome") NAVIDROME else "online:$providerId"

    /** 标签卡（major `song-note-tag:<key>`）。 */
    fun isTagCard(card: HomeCard): Boolean = card.id.startsWith(HOME_TAG_CARD_ID_PREFIX)
}

/** 有真实卡片的在线平台（按注册表顺序；Navidrome 殿后）。 */
private fun orderedOnlineProviderIds(ready: HomeContent.Ready): List<String> {
    val ids = (ready.onlineCards + ready.radio + ready.onlineAlbums)
        .mapNotNull { card -> card.providerId?.takeIf { it.isNotBlank() } }
        .distinct()
    val registry = (ready.providerOrder + ONLINE_PROVIDER_ORDER).distinct()
    return ids.sortedWith(
        compareBy(
            { id -> registry.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it } },
            { id -> providerLabel(id, ready.providerLabels) },
        ),
    )
}

/** 一级组投影：Folia、各在线平台（有真实数据才出现）、本地、Navidrome。 */
fun buildHomeGroups(ready: HomeContent.Ready): List<HomeGroup> {
    val ordered = orderedOnlineProviderIds(ready)
    val providers = ordered.filter { it != "navidrome" }
    val navidrome = ordered.filter { it == "navidrome" }
    return buildList {
        add(HomeGroup(GridHomeKeys.FOLIA, "Folia", HomeGroupKind.Folia))
        providers.forEach { id ->
            add(HomeGroup(GridHomeKeys.onlineGroup(id), providerLabel(id, ready.providerLabels), HomeGroupKind.Online, id))
        }
        add(HomeGroup(GridHomeKeys.LOCAL, "本地", HomeGroupKind.Local))
        navidrome.forEach { id ->
            add(HomeGroup(GridHomeKeys.NAVIDROME, providerLabel(id, ready.providerLabels), HomeGroupKind.Online, id))
        }
    }
}

/** 本地三页的可见集（设置 `show_home_tab_folders/albums/artists`；空集按全部，避免全关后卡死）。 */
fun resolveVisibleLocalSections(visibleSections: Set<LocalSection>): List<LocalSection> =
    LocalSection.entries.filter { it in visibleSections }.ifEmpty { LocalSection.entries.toList() }

/** 某组的二级页：Folia 歌单/标签；本地 文件夹/专辑/歌手；在线 歌单/推荐/探索/专辑（按真实数据）。 */
fun sectionsFor(
    group: HomeGroup,
    ready: HomeContent.Ready,
    visibleSections: Set<LocalSection>,
): List<GridSection> = when (group.kind) {
    HomeGroupKind.Folia -> listOf(
        GridSection(GridHomeKeys.FOLIA_PLAYLISTS, "歌单", FoliaIcons.QueueMusic),
        GridSection(GridHomeKeys.FOLIA_TAGS, "标签", FoliaIcons.Hash),
    )

    HomeGroupKind.Local -> resolveVisibleLocalSections(visibleSections).map { section ->
        GridSection(
            key = section.key,
            label = section.label,
            icon = when (section) {
                LocalSection.FOLDERS -> FoliaIcons.FolderTree
                LocalSection.ALBUMS -> FoliaIcons.Album
                LocalSection.ARTISTS -> FoliaIcons.Person
            },
        )
    }

    HomeGroupKind.Online -> buildList {
        val providerId = group.providerId ?: return@buildList
        if (ready.onlineCards.any { it.providerId == providerId }) {
            add(GridSection(GridHomeKeys.ONLINE_PLAYLIST, "歌单", FoliaIcons.QueueMusic))
        }
        if (ready.radio.any { it.providerId == providerId }) {
            add(GridSection(GridHomeKeys.ONLINE_RADIO, "推荐", FoliaIcons.Radio))
        }
        // 探索只在平台真的有推荐 / 探索能力且可用时出现（数据来自平台注册表）；它跳现有探索页。
        if (providerId in ready.exploreProviderIds) {
            add(GridSection(GridHomeKeys.ONLINE_EXPLORE, "探索", FoliaIcons.Compass, door = true))
        }
        if (ready.onlineAlbums.any { it.providerId == providerId }) {
            add(GridSection(GridHomeKeys.ONLINE_ALBUMS, "专辑", FoliaIcons.DiscAlbum))
        }
    }
}

/** 某页的卡片。标签卡由调用方用共享投影从速记簿标签状态生成（同一份状态，不新建数据流）。 */
fun cardsFor(
    group: HomeGroup,
    sectionKey: String,
    ready: HomeContent.Ready,
    tagCards: List<HomeCard>,
): List<HomeCard> = when (group.kind) {
    HomeGroupKind.Folia -> if (sectionKey == GridHomeKeys.FOLIA_TAGS) tagCards else ready.foliaCards

    HomeGroupKind.Local -> when (sectionKey) {
        GridHomeKeys.LOCAL_FOLDERS -> ready.folders
        GridHomeKeys.LOCAL_ALBUMS -> ready.albums
        else -> ready.artists
    }

    HomeGroupKind.Online -> {
        val providerId = group.providerId
        when (sectionKey) {
            GridHomeKeys.ONLINE_PLAYLIST -> ready.onlineCards.filter { it.providerId == providerId }
            GridHomeKeys.ONLINE_RADIO -> ready.radio.filter { it.providerId == providerId }
            GridHomeKeys.ONLINE_ALBUMS -> ready.onlineAlbums.filter { it.providerId == providerId }
            else -> emptyList()
        }
    }
}

/** 空态文案：Folia 与本地沿用 major 的文案；在线按页给真实说明。 */
fun emptyMessageFor(group: HomeGroup, sectionKey: String): String = when (group.kind) {
    HomeGroupKind.Folia -> if (sectionKey == GridHomeKeys.FOLIA_TAGS) {
        "还没有标签。在速记簿里给一首歌加上标签，这里就会出现。"
    } else {
        "还没有歌单。新建一张，或者在任何来源的歌上用「加入歌单」。"
    }

    HomeGroupKind.Local -> when (sectionKey) {
        GridHomeKeys.LOCAL_FOLDERS -> "未找到文件夹"
        GridHomeKeys.LOCAL_ALBUMS -> "未找到专辑"
        else -> "未找到歌手"
    }

    HomeGroupKind.Online -> when (sectionKey) {
        GridHomeKeys.ONLINE_PLAYLIST -> "这个平台还没有歌单"
        GridHomeKeys.ONLINE_RADIO -> "这个平台还没有推荐"
        GridHomeKeys.ONLINE_ALBUMS -> "这个平台还没有收藏专辑"
        else -> "暂无内容"
    }
}

/** 本地曲库是否为空（文件夹 / 专辑 / 歌手都没有）：空库走 major `LocalGrid3DView` 的空态。 */
fun isLocalLibraryEmpty(ready: HomeContent.Ready): Boolean =
    ready.folders.isEmpty() && ready.albums.isEmpty() && ready.artists.isEmpty()
