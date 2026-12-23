package dev.folia.player.state.home

/**
 * 首页卡片视图模型 —— 对齐 PC `Grid3DSliderItem`（Grid3DSlider.tsx:14-22）。
 *
 * 卡片是「集合」的入口：一张卡代表一组歌（歌单 / 文件夹 / 专辑 / 歌手），
 * [trackIds] 指向曲库里的曲目，点开集合页按它还原真实曲目列表。
 */
data class HomeCard(
    val id: String,
    val name: String,
    val type: HomeCardType,
    val trackIds: List<String>,
    val trackCount: Int,
    /** 卡片第二行（PC getGrid3DSliderSecondaryText）：专辑卡=歌手、文件夹卡=路径、歌单卡=摘要。 */
    val description: String = "",
    /** 封面来源专辑（-1 = 无封面，显示占位唱片图标，对齐 PC 无 coverUrl 分支）。 */
    val coverAlbumId: Long = -1,
    /** 虚拟卡（PC isVirtual）：「全部歌曲」不是真实文件夹，批量操作不按它删。 */
    val isVirtual: Boolean = false,
    /**
     * 在线歌单归属的平台 id（`netease` / `kugou` / `qq`）；本地卡为 null。
     *
     * 在线歌单的曲目**不在本地曲库**里，所以这类卡不能走本地集合页（那里按 trackIds
     * 在曲库里查），点开要去在线歌单页按平台 id 现拉。
     */
    val providerId: String? = null,
    /** 在线歌单的远端封面；本地卡走 [coverAlbumId]。 */
    val coverUrl: String? = null,
    /** Folia 歌单卡的歌单 id；点开走歌单详情页而不是本地集合页。 */
    val playlistId: String? = null,
)

enum class HomeCardType {
    ALL_SONGS, FOLDER, ALBUM, ARTIST, PLAYLIST, ONLINE_PLAYLIST,

    /** 平台的「私人 FM」入口：点开按平台要一批歌起播，并进电台形态。 */
    PERSONAL_FM,

    /** 平台的「每日推荐」：点开走在线集合页（曲目按平台现拉，id 为 [DAILY_PLAYLIST_ID]）。 */
    ONLINE_DAILY,

    /** 在线收藏 / 自己的专辑：点开走在线集合页（曲目按平台现拉，id 以 `@album:` 开头）。 */
    ONLINE_ALBUM,
    ;

    companion object {
        /**
         * 「每日推荐」在导航栈里的合成歌单 id。
         *
         * 日推不是平台歌单，没有 playlistId；这里用一个不会与真实 id 冲突的固定值，
         * 由 `OnlineCollectionViewModel` 认出来改走 `dailySongs()`——这样它和普通在线歌单
         * 共用同一个导航栈、同一套渲染，不用为它再造一屏列表。
         */
        const val DAILY_PLAYLIST_ID = "@daily"
    }
}

/** 首页一级页签（对齐 PC homeGroups：在线音源判定不适用，本地库保留 Folia + 本地）。 */
enum class HomeTab(val label: String) {
    FOLIA("Folia"),
    LOCAL("本地"),
}

/**
 * 本地页签的三个 section（PC localHomeModel.ts:232-234）：
 * 文件夹（含虚拟「全部歌曲」卡）/ 专辑 / 歌手。
 */
enum class LocalSection(val key: String, val label: String, val emptyMessage: String) {
    FOLDERS("folders", "文件夹", "未找到文件夹"),
    ALBUMS("albums", "专辑", "未找到专辑"),
    ARTISTS("artists", "歌手", "未找到艺术家"),
}

/** 首页内容快照（03 号文档：状态可穷尽，禁止 boolean 拼状态）。 */
sealed interface HomeContent {
    data object Loading : HomeContent
    data object Empty : HomeContent
    data class Ready(
        val foliaCards: List<HomeCard>,
        val folders: List<HomeCard>,
        val albums: List<HomeCard>,
        val artists: List<HomeCard>,
        /** 「推荐」页签：各平台的私人 FM / 每日推荐 / 推荐歌单。 */
        val radio: List<HomeCard> = emptyList(),
        /** 在线歌单卡（网易云 / 酷狗 / QQ）：Bravais 的「在线」组用；grid 首页的 Folia 页签仍把两者并排显示。 */
        val onlineCards: List<HomeCard> = emptyList(),
        /** 在线收藏专辑（Navidrome / 已支持专辑接口的平台）；Bravais 在线组有数据时才出「专辑」页。 */
        val onlineAlbums: List<HomeCard> = emptyList(),
        /**
         * 在线平台的显示名（providerId → 平台注册表里的 displayName）。
         * Bravais 首页的在线组按平台拆组、组名取真实平台名；grid 首页不读它。
         */
        val providerLabels: Map<String, String> = emptyMap(),
    ) : HomeContent
}
