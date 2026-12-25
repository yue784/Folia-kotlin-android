package dev.folia.player.state.home

import dev.folia.domain.model.ScratchpadTagState
import dev.folia.domain.model.ScratchpadTags
import dev.folia.domain.model.Track

/**
 * 首页主题无关的投影规则（对应 major `library/core/home` 的纯函数部分）。
 *
 * 网格与 Bravais 两个首页都从这一份取：平台先后 / 显示名回退、标签卡模型、卡片种类与文案、
 * 卡片副文本与摘要。这里**不放任何 UI 类型**（不出现 BravaisCardUi / Compose 类型），
 * 两个主题各自把 [HomeCard] / [HomeTagCard] 投影成自己的卡片。
 */

/** 在线平台固定先后（与平台注册顺序、账户行无关；主流平台在前，Navidrome 殿后）。 */
val ONLINE_PROVIDER_ORDER: List<String> = listOf("netease", "kugou", "qq", "feiniu", "lxmusic", "navidrome")

/** 平台显示名的回退（真实名称；providerLabels 缺失时用）。 */
fun fallbackProviderLabel(providerId: String): String = when (providerId) {
    "netease" -> "网易云音乐"
    "kugou" -> "酷狗音乐"
    "qq" -> "QQ 音乐"
    "feiniu" -> "飞牛音乐"
    "lxmusic" -> "洛雪音源"
    "navidrome" -> "Navidrome"
    else -> providerId.ifBlank { "在线" }
}

/** 平台组名：平台注册表给的 displayName 优先，未知 id 回退真实名映射。 */
fun providerLabel(providerId: String, labels: Map<String, String>): String =
    labels[providerId]?.takeIf { it.isNotBlank() } ?: fallbackProviderLabel(providerId)

/** 首页卡片的主题无关种类；两个主题各自把它映射成自己的卡片类型（这里不放 UI 类型）。 */
enum class HomeCardKind { FOLDER, ALBUM, ARTIST, PLAYLIST, ONLINE }

/** 卡片种类（与 major `LibraryHomeCard.type` 对齐）。 */
val HomeCardType.homeCardKind: HomeCardKind
    get() = when (this) {
        HomeCardType.ALL_SONGS, HomeCardType.FOLDER -> HomeCardKind.FOLDER
        HomeCardType.ALBUM -> HomeCardKind.ALBUM
        HomeCardType.ARTIST -> HomeCardKind.ARTIST
        HomeCardType.PLAYLIST -> HomeCardKind.PLAYLIST
        HomeCardType.ONLINE_PLAYLIST,
        HomeCardType.ONLINE_ALBUM,
        HomeCardType.PERSONAL_FM,
        HomeCardType.ONLINE_DAILY,
        -> HomeCardKind.ONLINE
    }

/** 卡片种类的中文短文案（Bravais 的 tag / grid 的语义标签）。 */
val HomeCardType.homeLabel: String
    get() = when (this) {
        HomeCardType.ALL_SONGS -> "全部"
        HomeCardType.FOLDER -> "文件夹"
        HomeCardType.ALBUM -> "专辑"
        HomeCardType.ARTIST -> "歌手"
        HomeCardType.PLAYLIST -> "歌单"
        HomeCardType.ONLINE_PLAYLIST -> "在线"
        HomeCardType.ONLINE_ALBUM -> "专辑"
        HomeCardType.PERSONAL_FM -> "私人 FM"
        HomeCardType.ONLINE_DAILY -> "每日推荐"
    }

/** 标签卡 id 前缀（major `song-note-tag:<tagKey>`）。 */
const val HOME_TAG_CARD_ID_PREFIX = "song-note-tag:"

/**
 * 主题无关的标签卡模型（major `useSongNoteTagCards` 的 Android 投影）：一个标签一张，
 * 封面取该标签下最早打上标签的曲目（找不到曲目时无封面）。
 * grid 把它投影成 [HomeCard]，Bravais 投影成自己的卡片；两边不再各写一遍。
 */
data class HomeTagCard(
    val tagKey: String,
    val name: String,
    val trackCount: Int,
    val coverAlbumId: Long,
    val coverUrl: String?,
) {
    val id: String get() = "$HOME_TAG_CARD_ID_PREFIX$tagKey"
}

/** 从速记簿标签状态构造标签卡（曲目表 / 队列用来找封面；与 Bravais 原来的口径一致）。 */
fun buildHomeTagCards(
    tagState: ScratchpadTagState,
    tracks: List<Track>,
    queue: List<Track>,
): List<HomeTagCard> {
    val lookup = (tracks + queue).associateBy { it.id }
    return ScratchpadTags.tagGroups(tagState).map { group ->
        val first = lookup[group.trackIds.firstOrNull()]
        HomeTagCard(
            tagKey = group.tag.key,
            name = "#${group.tag.name}",
            trackCount = group.trackIds.size,
            coverAlbumId = first?.albumId ?: -1L,
            coverUrl = first?.coverUrl,
        )
    }
}

/** grid 的标签卡投影：第二行固定「标签」（major `home.foliaTagDescription`），首数在信息条里。 */
fun HomeTagCard.toHomeCard(): HomeCard = HomeCard(
    id = id,
    name = name,
    type = HomeCardType.PLAYLIST,
    trackIds = emptyList(),
    trackCount = trackCount,
    description = "标签",
    coverAlbumId = coverAlbumId,
    coverUrl = coverUrl,
)

/** 首页全量卡片（Bravais 的「首页内批量」按 id 回查集合卡；不含标签卡）。 */
fun HomeContent.Ready.allHomeCards(): List<HomeCard> =
    foliaCards + onlineCards + radio + onlineAlbums + folders + albums + artists

/** 文件夹路径的紧凑标题（major `formatGridMapFolderTitle`）：超过两层取「首层/…/末层」。 */
fun formatHomeFolderTitle(path: String): String {
    val segments = path.trim().split(Regex("[\\\\/]+")).filter { it.isNotEmpty() }
    if (segments.size <= 2) return segments.joinToString("/")
    return "${segments.first()}/…/${segments.last()}"
}

private const val COMPACT_DESCRIPTION_MAX = 72

/** 卡片第二行的紧凑写法（major `compactDescription`：空白归一，超长截断）。 */
private fun compactDescription(text: String?): String {
    if (text.isNullOrBlank()) return ""
    val normalized = text.trim().replace(Regex("\\s+"), " ")
    return if (normalized.length > COMPACT_DESCRIPTION_MAX) {
        normalized.substring(0, COMPACT_DESCRIPTION_MAX) + "..."
    } else {
        normalized
    }
}

/**
 * 卡片显示名（major `getGrid3DSliderDisplayName`）：文件夹卡显示紧凑路径，其余用名字。
 * 虚拟的「全部歌曲」没有真实路径，名字本身就是显示名。
 */
fun HomeCard.homeDisplayName(): String = when (type) {
    HomeCardType.FOLDER, HomeCardType.ALL_SONGS -> formatHomeFolderTitle(name).ifEmpty { name }
    else -> name
}

/**
 * 卡片第二行（major `getGrid3DSliderSecondaryText`）：
 * - 本地文件夹 / 「全部歌曲」= 路径（= 名称）；
 * - 在线歌单 = 创建者昵称，没有就退回描述；
 * - 歌单（Folia / 标签）= 描述（「歌单 / 收藏歌单 / 标签」）；
 * - 专辑 = 歌手；歌手 = 「歌手」；其余 = 描述。
 */
fun HomeCard.homeSecondaryText(): String = when (type) {
    HomeCardType.FOLDER, HomeCardType.ALL_SONGS -> description.ifBlank { name }
    HomeCardType.ONLINE_PLAYLIST -> creator?.takeIf { it.isNotBlank() } ?: compactDescription(description)
    HomeCardType.ARTIST -> description.ifBlank { "歌手" }
    HomeCardType.PLAYLIST -> compactDescription(description)
    else -> compactDescription(description)
}

/**
 * 卡片摘要（major `getGrid3DSliderSummaryText`）：读 [HomeCard.summary]；
 * 与第二行重复或为空时不显示。没有独立摘要数据（summary 为空）的类型就是空。
 */
fun HomeCard.homeSummaryText(): String {
    val secondary = homeSecondaryText()
    val compact = compactDescription(summary)
    return compact.takeIf { it.isNotEmpty() && it != secondary }.orEmpty()
}
