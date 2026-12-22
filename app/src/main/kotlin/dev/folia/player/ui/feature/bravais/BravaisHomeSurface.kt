package dev.folia.player.ui.feature.bravais

import android.graphics.Bitmap
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamTarget
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.ui.icons.FoliaIcons

/** 首页二级切换的一页（major `BravaisHomeSection`）：在线 = 歌单 / 推荐；本地 = 文件夹 / 专辑 / 歌手。 */
data class BravaisHomeSection(
    val key: String,
    val label: String,
    /** 放不下时的一字短形（major `bravaisSeamTabLabels`）。 */
    val short: String = label,
)

/**
 * 首页的一个一级组（major `LibraryHomeGroupView`）：Folia / 在线 / 本地。
 *
 * 带自己这一组的页签、二级页、每页的卡片、直达入口、本页工具（直接成格）与「⋯」里的本页动作。
 * 由 [dev.folia.player.ui.screen.home.BravaisHomeScreen] 从真实首页数据投影进来；缝只读、只调。
 */
data class BravaisHomeGroup(
    val key: String,
    /** 一级页签全名（Folia / 在线 / 本地）。 */
    val label: String,
    /** 放不下全名时的一字短形。 */
    val short: String = label,
    /** 二级切换（为空 = 只有一页；此时卡片 map 的 key 用 [key]）。 */
    val sections: List<BravaisHomeSection> = emptyList(),
    /** section key → 卡片；单页组用 [key] 作 key。 */
    val cards: Map<String, List<BravaisCardUi>> = emptyMap(),
    /** 直达入口（特殊集合 / 探索）。 */
    val shortcuts: List<BravaisHomeShortcut> = emptyList(),
    /** 本页工具（目录 / 刷新 / 新建歌单 / 导入…，在工具格上方直接成格，最多 2 个以适配书脊的两格）。 */
    val pageTools: List<BravaisHomeTool> = emptyList(),
    /** 本页放不下的动作（进「⋯」菜单）。 */
    val menu: List<BravaisMenuItem> = emptyList(),
    /** 这一页没有卡片时缝里的状态（登录过期 / 空曲库 / 尚未配置）。 */
    val emptyStatus: String? = null,
)

/**
 * Bravais 首页 surface：一面墙（[BravaisStage]）+ 墙里的缝（[BravaisHomeSeam]）。
 *
 * 与 grid 首页并列：这套 surface 自己画墙、自己排磁贴、自己导航；两者只共享底部播放条。
 *
 * 首页是两级页签（major `BravaisHome.tsx`）：
 * - 一级组：Folia / 在线 / 本地；二级：在线 = 歌单 / 推荐；本地 = 文件夹 / 专辑 / 歌手；Folia 只有歌单。
 * - 缝的形态（窄缝 / 书脊 / 宽信息条 / 横条 / 搜索）由 [BravaisSeamSpec.resolveTarget] 按视口、等级、
 *   方向与过滤/搜索状态算出来，缝本身只按 [BravaisSeamTarget] 排版。
 *
 * 本组件负责：当前组 / 当前页 / 缝等级 / 当前页过滤 / 全局搜索，以及把这些状态投影成
 * [BravaisHomeSeamModel] 与 [BravaisHomeSeamActions]。
 */
@Composable
fun BravaisHomeSurface(
    groups: List<BravaisHomeGroup>,
    wallLook: LibraryWallLookState,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onSelectCard: (BravaisCardUi) -> Unit,
    /** 全局搜索提交（trim 后非空）：跳到搜索页，由宿主执行搜索。 */
    onOpenSearch: (String) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenPlayer: () -> Unit = {},
    /** 账户入口：打开共用登录窗口。 */
    onOpenLogin: () -> Unit = {},
    /** 「播放队列」= Lattice。 */
    onOpenQueue: () -> Unit = {},
    /** 「⋯」里的命令面板入口（保留已有能力）。 */
    onOpenCommands: () -> Unit = {},
    initialGroupKey: String? = null,
    initialSectionKey: String? = null,
    /** 当前播放曲目所属专辑：用来给对应磁贴勾「正在播放」描边。 */
    nowPlayingAlbumId: Long? = null,
    /** 扫描进度文案（本地导入 / 重扫时）。 */
    scan: String? = null,
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    var selectedGroupKey by rememberSaveable { mutableStateOf(initialGroupKey ?: groups.firstOrNull()?.key ?: "") }
    var selectedSectionKey by rememberSaveable { mutableStateOf(initialSectionKey ?: "") }
    // -1 = 跟随视口默认（<900 书脊 / 宽屏完整信息条）；其它值是用户手动展开 / 收起的档位。
    var levelOverride by rememberSaveable { mutableStateOf(-1) }
    // 折叠前记下的等级（major `restoreLevel`；自动档记 -1）：边缘标签点开时回到它。
    var restoreOverride by rememberSaveable { mutableStateOf(-1) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var filterEditing by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val widthDp = constraints.maxWidth / density
        val heightDp = constraints.maxHeight / density

        // 组可能在数据到达后才出现（在线组）/ 消失：当前选择不在了就落到第一组。
        val group = groups.firstOrNull { it.key == selectedGroupKey } ?: groups.firstOrNull()
        LaunchedEffect(group?.key) {
            if (group != null && group.key != selectedGroupKey) {
                selectedGroupKey = group.key
                selectedSectionKey = group.sections.firstOrNull()?.key ?: group.key
            }
        }
        val sectionKey = group?.let { g ->
            g.sections.firstOrNull { it.key == selectedSectionKey }?.key
                ?: g.sections.firstOrNull()?.key
                ?: g.key
        }.orEmpty()
        val totalCards = group?.let { g -> g.cards[sectionKey] ?: g.cards[g.key] } ?: emptyList()

        // 当前页过滤：只按名称 / 副标题收窄当前墙，不发请求。
        val query = filterQuery.trim()
        val filteredCards = if (query.isEmpty()) {
            totalCards
        } else {
            totalCards.filter {
                it.name.contains(query, ignoreCase = true) || it.subtitle.contains(query, ignoreCase = true)
            }
        }

        // 换组 / 换二级页：过滤词与编辑态一起收掉（过滤是这一页的）。
        LaunchedEffect(group?.key, sectionKey) {
            filterQuery = ""
            filterEditing = false
        }
        // 搜索打开时结束过滤编辑。
        LaunchedEffect(searchOpen) {
            if (searchOpen) filterEditing = false
        }

        val autoLevel = BravaisSeamSpec.defaultLevel(widthDp)
        val level = if (levelOverride < 0) autoLevel else BravaisSeamLevel.entries[levelOverride.coerceIn(0, 2)]
        val horizontal = LibraryWallLookRules.resolveSeamHorizontal(
            wallLook.seamDirection,
            LibraryWallLookRules.isPortraitWall(widthDp, heightDp),
        )
        val target = BravaisSeamSpec.resolveTarget(
            surface = BravaisSurface.HOME,
            level = level,
            viewportWidthDp = widthDp,
            horizontal = horizontal,
            homeWide = wallLook.homeWideSeam,
            filterOpen = filterEditing,
            searchOpen = searchOpen,
        )

        val currentCardId = if (nowPlayingAlbumId != null) {
            filteredCards.firstOrNull { it.coverAlbumId >= 0 && it.coverAlbumId == nowPlayingAlbumId }?.id
        } else {
            null
        }

        // 内容身份：同组内换二级页 / 在线四页不换身份（不翻缝）；换组、换形态才翻（major `resolveSeamContentIdentity`）。
        val contentKey = "${target.variant.name}|${target.axis.name}|${group?.key.orEmpty()}"

        val activeSection = group?.sections?.firstOrNull { it.key == sectionKey }
        val tabs = groups.map { BravaisSeamTab(key = it.key, label = it.label, short = it.short) }
        val sections = group?.sections?.map { BravaisSeamTab(key = it.key, label = it.label, short = it.short) }.orEmpty()
        val filter = BravaisFilterUi(
            query = filterQuery,
            onQueryChange = { filterQuery = it },
            matchLabel = if (query.isNotEmpty()) "${filteredCards.size} / ${totalCards.size}" else "",
            editing = filterEditing,
            onEditingChange = { filterEditing = it },
            onClear = { filterQuery = "" },
        )
        // 账户入口：major 里只在在线组出现（登录的是在线平台）；本地 / Folia 不占缝的空间。
        // 首页宽信息条里 Folia 也画账户入口（major 的 wideAccount，窄缝与横条不画）。
        val account = if (group?.key == "online" || target.variant == BravaisSeamVariant.HOME_WIDE) {
            BravaisAccountUi(label = "登录 / 账户", onClick = onOpenLogin)
        } else {
            null
        }
        val status = when {
            totalCards.isEmpty() -> group?.emptyStatus ?: "这里还没有内容"
            filteredCards.isEmpty() && query.isNotEmpty() -> "没有匹配的条目"
            else -> null
        }

        // 「⋯」菜单：本页动作 → 过滤当前页 → 分隔线 → app 级入口（回到播放页 / 命令面板）。
        // 本页工具直接成格（每组最多 2 个，书脊也放得下），放不下的动作放进 group.menu。
        val menu = buildList {
            addAll(group?.menu.orEmpty())
            add(
                BravaisMenuItem(
                    id = "filter-current",
                    label = "过滤当前页",
                    icon = FoliaIcons.ListFilter,
                    onClick = { filterEditing = true },
                ),
            )
            add(
                BravaisMenuItem(
                    id = "back-to-player",
                    label = "回到播放页",
                    icon = FoliaIcons.OpenPlayer,
                    dividerBefore = true,
                    onClick = onOpenPlayer,
                ),
            )
            add(
                BravaisMenuItem(
                    id = "open-commands",
                    label = "命令面板",
                    icon = FoliaIcons.Menu,
                    onClick = onOpenCommands,
                ),
            )
        }

        val searchUi = BravaisHomeSearchUi(
            title = "搜索",
            placeholder = "搜索在线平台",
            hint = "联网搜索歌曲、歌手、专辑，结果在搜索页里打开；不会收窄当前这面墙。",
            submitLabel = "搜索",
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            onSubmit = {
                val submitted = searchQuery.trim()
                if (submitted.isNotEmpty()) {
                    searchOpen = false
                    searchQuery = ""
                    onOpenSearch(submitted)
                }
            },
            onClose = { searchOpen = false },
        )

        val seamModel = BravaisHomeSeamModel(
            title = "书库",
            tabs = tabs,
            selectedTabKey = group?.key,
            sections = sections,
            selectedSectionKey = activeSection?.key,
            shortcuts = group?.shortcuts.orEmpty(),
            pageTools = group?.pageTools.orEmpty(),
            menu = menu,
            account = account,
            filter = filter,
            scan = scan,
            status = status,
            search = searchUi,
        )
        val seamActions = BravaisHomeSeamActions(
            onToggleLevel = {
                levelOverride = when (level) {
                    BravaisSeamLevel.FULL -> BravaisSeamLevel.SPINE.ordinal
                    else -> BravaisSeamLevel.FULL.ordinal
                }
            },
            onFold = {
                restoreOverride = if (levelOverride == BravaisSeamLevel.HIDDEN.ordinal) restoreOverride else levelOverride
                levelOverride = BravaisSeamLevel.HIDDEN.ordinal
            },
            onExpand = { levelOverride = BravaisSeamLevel.FULL.ordinal },
            onSelectTab = { key ->
                val next = groups.firstOrNull { it.key == key }
                if (next != null) {
                    selectedGroupKey = next.key
                    selectedSectionKey = next.sections.firstOrNull()?.key ?: next.key
                }
            },
            onSelectSection = { key -> selectedSectionKey = key },
            onSearch = {
                if (level == BravaisSeamLevel.HIDDEN) levelOverride = -1
                if (searchOpen) {
                    searchOpen = false
                } else {
                    searchQuery = ""
                    filterEditing = false
                    searchOpen = true
                }
            },
            onSettings = onOpenSettings,
            onQueue = onOpenQueue,
            onOpenPlayer = onOpenPlayer,
        )

        BravaisStage(
            items = filteredCards,
            look = wallLook,
            loadCover = loadCover,
            onSelectItem = onSelectCard,
            surface = BravaisSurface.HOME,
            seamLevel = level,
            modifier = Modifier.fillMaxSize(),
            seamLabel = "书库",
            currentCardId = currentCardId,
            reducedMotion = reducedMotion,
            dynamicBackground = dynamicBackground,
            seamTarget = target,
            // 折叠（hidden）时边缘标签点一下恢复；被拖出屏（collapsed）时交给 Stage 自己在当前视口重开。
            onRestoreSeam = if (level == BravaisSeamLevel.HIDDEN) {
                { levelOverride = restoreOverride }
            } else {
                null
            },
            seam = {
                BravaisHomeSeam(
                    target = target,
                    model = seamModel,
                    actions = seamActions,
                    look = wallLook,
                    contentKey = contentKey,
                    bottomInset = if (target.axis == BravaisSeamAxis.Y) 0.dp else 88.dp,
                )
            },
        )
    }
}
