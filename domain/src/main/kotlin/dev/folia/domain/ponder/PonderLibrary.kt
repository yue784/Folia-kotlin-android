package dev.folia.domain.ponder

/**
 * 本端内建的思索教程。
 *
 * 内容只讲**这台设备上真实存在的东西**：没有桌面快捷键、没有 OBS、没有 27 套歌词动画，
 * 就不写「按 G」「投屏」「切换 machi」这种教程——照着找找不到的教程，比没有教程更糟。
 *
 * 锚点 id 与 Compose 侧登记的一一对应（见 [PonderAnchorIds]）。找不到锚点时退化为纯字幕，
 * 所以新增一步不需要同时改 UI，只有「想让它真的指到某个控件」时才去补锚点。
 */
object PonderAnchorIds {
    // 首页
    const val HOME_TABS = "home.tabs"
    const val HOME_SEARCH = "home.search"
    const val HOME_CARDS = "home.cards"
    const val HOME_ACCOUNT = "home.account"
    const val HOME_SETTINGS = "home.settings"
    const val HOME_COMMANDS = "home.commands"
    const val HOME_EXPLORE = "home.explore"

    // 播放页
    const val PLAYER_TRANSPORT = "player.transport"
    const val PLAYER_QUEUE = "player.queue"
    const val PLAYER_MORE = "player.more"
    const val PLAYER_WALL = "player.wall"

    // 搜索
    const val SEARCH_FIELD = "search.field"
    const val SEARCH_SOURCES = "search.sources"
    const val SEARCH_RESULTS = "search.results"

    // 歌单
    const val PLAYLIST_LIST = "playlist.list"
    const val PLAYLIST_CREATE = "playlist.create"
    const val PLAYLIST_IMPORT = "playlist.import"

    // 探索
    const val EXPLORE_FEED = "explore.feed"
    const val EXPLORE_REFRESH = "explore.refresh"
    const val EXPLORE_PREFERENCES = "explore.preferences"

    // 设置
    const val SETTINGS_SIDEBAR = "settings.sidebar"
    const val SETTINGS_SEARCH = "settings.search"
    const val SETTINGS_CONTENT = "settings.content"
}

object PonderLibrary {

    private fun chapter(id: String, title: String, vararg steps: PonderStep) =
        PonderChapter(id = id, title = title, steps = steps.toList())

    private fun step(text: String, anchorId: String? = null) = PonderStep(text, anchorId)

    // ------------------------------------------------------------------
    // 入门：思索自己怎么用
    // ------------------------------------------------------------------
    private val ponderBasics = PonderTarget(
        id = "ponder-basics",
        title = "思索怎么用",
        summary = "右侧灯泡、点亮可教区域、整页教程，以及怎么把提示关掉。",
        category = PonderCategory.BASICS,
        chapters = listOf(
            chapter(
                "ponder-what", "你现在看到的这个东西",
                step("「思索」是应用内的引导：它不会替你操作，只把当前这一屏的功能讲清楚。"),
                step("教程里被框住的区域，就是这一步在讲的地方；没有框的步骤只是在说明一件事。"),
            ),
            chapter(
                "ponder-open", "三种打开方式",
                step("点屏幕右侧的灯泡，当前页可教的区域会亮起来；点任意一块就能看它的教程。", PonderAnchorIds.HOME_TABS),
                step("右上角那颗灯泡：点一下打开**当前页面**的教程。它可以在设置里关掉。", PonderAnchorIds.HOME_SETTINGS),
                step("命令面板里搜「思索」或「教程」，可以直接打开教程目录。", PonderAnchorIds.HOME_COMMANDS),
            ),
            chapter(
                "ponder-controls", "看的时候怎么操作",
                step("底部字幕卡上的「下一步 / 上一步」翻页；点右上角关闭或按返回键退出。"),
                step("看过一遍的教程会被记住。想重看，随时从目录里点开，不受「已看过」影响。"),
                step("如果提示打扰到你：设置 → 通用 → 思索提示，可以选「始终 / 未读时 / 关闭」。"),
            ),
        ),
    )

    // ------------------------------------------------------------------
    // 首页
    // ------------------------------------------------------------------
    private val homeBasics = PonderTarget(
        id = "home-basics",
        title = "首页与卡片",
        summary = "两个页签、横向卡片流、搜索入口和账户按钮。",
        category = PonderCategory.LIBRARY,
        chapters = listOf(
            chapter(
                "home-tabs", "两个页签",
                step("顶部的「Folia」是歌单页签：你建的和导入的歌单都在这儿。", PonderAnchorIds.HOME_TABS),
                step("「本地」是曲库页签：下面还有文件夹 / 专辑 / 歌手三个小分栏。", PonderAnchorIds.HOME_TABS),
            ),
            chapter(
                "home-cards", "卡片流",
                step("左右滑动翻卡，中间的卡会自动放大；点中间的卡打开它。", PonderAnchorIds.HOME_CARDS),
                step("点两边的卡不会直接打开，而是先滑到中间——避免误触。", PonderAnchorIds.HOME_CARDS),
                step("歌曲数量、封面和名字都在卡片下方一行里。", PonderAnchorIds.HOME_CARDS),
            ),
            chapter(
                "home-entries", "几个入口",
                step("左上角的放大镜进搜索页：可以同时搜本地曲库和已登录的在线音源。", PonderAnchorIds.HOME_SEARCH),
                step("右上角是设置与命令面板。", PonderAnchorIds.HOME_SETTINGS),
                step("右下角的圆形头像是账户入口：登录在线音源、配置自建服务器。", PonderAnchorIds.HOME_ACCOUNT),
                step("「探索」进推荐页：按音源给出的分区挑歌，可以整批换一换。", PonderAnchorIds.HOME_EXPLORE),
            ),
        ),
    )

    // ------------------------------------------------------------------
    // 播放页
    // ------------------------------------------------------------------
    private val playerBasics = PonderTarget(
        id = "player-basics",
        title = "播放页",
        summary = "播放控制、队列、音频控制台和歌词墙。",
        category = PonderCategory.PLAYBACK,
        chapters = listOf(
            chapter(
                "player-transport", "基本控制",
                step("底部中间的圆键是播放 / 暂停；两侧是上一首 / 下一首。", PonderAnchorIds.PLAYER_TRANSPORT),
                step("进度条可以拖动；拖动时不会松手就跳，松手才定位。", PonderAnchorIds.PLAYER_TRANSPORT),
            ),
            chapter(
                "player-queue", "队列与更多",
                step("队列图标打开当前播放队列：可以拖动排序、单曲移除。", PonderAnchorIds.PLAYER_QUEUE),
                step("「更多」里是音频控制台：十段均衡器、交叉馈送、限幅这些调音项。", PonderAnchorIds.PLAYER_MORE),
            ),
            chapter(
                "player-wall", "歌词墙",
                step("点歌词区域进全屏拼贴墙：当前队列铺成一面海报墙。", PonderAnchorIds.PLAYER_WALL),
                step("墙上点任意一张海报，直接跳到那首播放。", PonderAnchorIds.PLAYER_WALL),
            ),
        ),
    )

    // ------------------------------------------------------------------
    // 搜索
    // ------------------------------------------------------------------
    private val searchBasics = PonderTarget(
        id = "search-basics",
        title = "搜索",
        summary = "本地与在线一起搜，结果可以直接入队或存进歌单。",
        category = PonderCategory.LIBRARY,
        chapters = listOf(
            chapter(
                "search-input", "输入与来源",
                step("顶部输入关键词。本地曲库会即时过滤，在线音源按回车再查。", PonderAnchorIds.SEARCH_FIELD),
                step("来源条可以只看某一个音源；没登录的音源不会出现在这里。", PonderAnchorIds.SEARCH_SOURCES),
            ),
            chapter(
                "search-actions", "对结果做什么",
                step("点一条结果直接播放；右侧的加号把它加进队列。", PonderAnchorIds.SEARCH_RESULTS),
                step("长按或点更多，可以「加入歌单」或「存进速记簿」。", PonderAnchorIds.SEARCH_RESULTS),
                step("在线结果第一次播放会先取流并缓存，所以会有一点点等待；之后同一首秒开。", PonderAnchorIds.SEARCH_RESULTS),
            ),
        ),
    )

    // ------------------------------------------------------------------
    // 歌单
    // ------------------------------------------------------------------
    private val playlistBasics = PonderTarget(
        id = "playlist-basics",
        title = "歌单",
        summary = "跨音源的聚合歌单：新建、加歌、导入导出。",
        category = PonderCategory.LIBRARY,
        chapters = listOf(
            chapter(
                "playlist-what", "和平台歌单有什么不同",
                step("Folia 歌单归本机保管，不绑在某个音源账号上：一首网易云、一首本地、一首 NAS，可以放在同一张歌单里。", PonderAnchorIds.PLAYLIST_LIST),
                step("平台歌单被删或账号退出，歌单里的歌不会跟着消失；只是那几首暂时取不到流。", PonderAnchorIds.PLAYLIST_LIST),
            ),
            chapter(
                "playlist-create", "新建与加歌",
                step("在歌单页签右上角点「新建」，起个名字就建好了。", PonderAnchorIds.PLAYLIST_CREATE),
                step("在搜索结果、集合页、播放队列里都能「加入歌单」，选目标歌单即可。", PonderAnchorIds.SEARCH_RESULTS),
            ),
            chapter(
                "playlist-file", "导入与导出",
                step("「导入」认两种文件：`.m3u / .m3u8` 播放列表，以及本端导出的 `.folia` 歌单文件。", PonderAnchorIds.PLAYLIST_IMPORT),
                step("导出会把歌单写成 `.folia`：换机、备份、发给别人都用它。", PonderAnchorIds.PLAYLIST_IMPORT),
            ),
        ),
    )

    // ------------------------------------------------------------------
    // 探索
    // ------------------------------------------------------------------
    private val exploreBasics = PonderTarget(
        id = "explore-basics",
        title = "探索与推荐",
        summary = "按分区看推荐、换一批，以及调整推荐口味。",
        category = PonderCategory.ONLINE,
        chapters = listOf(
            chapter(
                "explore-feed", "推荐分区",
                step("探索页把当前音源的推荐按分区铺开：每日推荐、推荐歌单、私人 FM 各占一块。", PonderAnchorIds.EXPLORE_FEED),
                step("点分区里的歌直接播；点歌单卡进它的曲目页。", PonderAnchorIds.EXPLORE_FEED),
            ),
            chapter(
                "explore-refresh", "换一批",
                step("顶部的「换一批」只换推荐内容，不会把你的播放队列清掉。", PonderAnchorIds.EXPLORE_REFRESH),
                step("某个分区还有更多时，分区标题右侧会出现「更多」，单独往下翻。", PonderAnchorIds.EXPLORE_FEED),
            ),
            chapter(
                "explore-preferences", "推荐口味",
                step("右上角的调节键打开推荐偏好：推荐比例、每日推荐数量、私人 FM 每批数量都在这儿。", PonderAnchorIds.EXPLORE_PREFERENCES),
                step("这些偏好保存在本机，对所有音源生效；改完回到探索页会按新口味重拉。", PonderAnchorIds.EXPLORE_PREFERENCES),
            ),
        ),
    )

    // ------------------------------------------------------------------
    // 设置
    // ------------------------------------------------------------------
    private val settingsBasics = PonderTarget(
        id = "settings-basics",
        title = "设置",
        summary = "左侧分组、设置搜索、存储与备份。",
        category = PonderCategory.SETTINGS,
        chapters = listOf(
            chapter(
                "settings-nav", "怎么找一项设置",
                step("左侧按「界面 / 音乐 / 连接 / 应用 / 高级 / 帮助」分组；点组名展组内页面。", PonderAnchorIds.SETTINGS_SIDEBAR),
                step("上面的搜索框直接搜设置名：拼音、英文键名、说明文字都能命中。", PonderAnchorIds.SETTINGS_SEARCH),
            ),
            chapter(
                "settings-truth", "写着的和真的能用的",
                step("页面底部的「本端不适用」折叠组里，是这项设置在安卓上确实不生效的项，每一项都写明了原因。", PonderAnchorIds.SETTINGS_CONTENT),
                step("它们不是坏了，也不会有「拨了没反应」的假开关——将来补上能力，这一行就删掉。", PonderAnchorIds.SETTINGS_CONTENT),
            ),
            chapter(
                "settings-storage", "存储与备份",
                step("「存储与备份」里能看缓存占用、曲库重扫，以及导出运行日志。", PonderAnchorIds.SETTINGS_CONTENT),
                step("歌单的备份走歌单页的「导出」，不在这里——备份的是内容，不是设置项。", PonderAnchorIds.SETTINGS_CONTENT),
            ),
        ),
    )

    val targets: List<PonderTarget> = listOf(
        ponderBasics,
        homeBasics,
        playerBasics,
        searchBasics,
        playlistBasics,
        exploreBasics,
        settingsBasics,
    )

    private val byId: Map<String, PonderTarget> = targets.associateBy { it.id }

    fun find(id: String): PonderTarget? = byId[id]

    /** 目录页：按分类分组，空组不出现。 */
    fun byCategory(): List<Pair<PonderCategory, List<PonderTarget>>> =
        PonderCategory.entries
            .map { category -> category to targets.filter { it.category == category } }
            .filter { (_, list) -> list.isNotEmpty() }

    /** 当前页面该打开哪一个教程：路径前缀 → 目标 id。 */
    fun targetForPage(pageId: String): String? = when {
        pageId.startsWith("home") -> "home-basics"
        pageId.startsWith("player") -> "player-basics"
        pageId.startsWith("search") -> "search-basics"
        pageId.startsWith("playlist") -> "playlist-basics"
        pageId.startsWith("explore") -> "explore-basics"
        pageId.startsWith("settings") -> "settings-basics"
        else -> null
    }
}
