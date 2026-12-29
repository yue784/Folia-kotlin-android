package dev.folia.player.ui.feature.bravais

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.BravaisDisplayRules
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSeamLevel
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.BravaisSurface
import dev.folia.domain.model.BravaisWallMode
import dev.folia.domain.model.LibraryWallLookRules
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.ui.icons.FoliaIcons

/** 首页二级切换的一页（major `BravaisHomeSection`）：在线 = 歌单 / 推荐；本地 = 文件夹 / 专辑 / 歌手；Folia = 歌单 / 标签。 */
data class BravaisHomeSection(
    val key: String,
    val label: String,
    /** 放不下时的一字短形（major `bravaisSeamTabLabels`）。 */
    val short: String = label,
    /**
     * 有限墙过滤身份里的 section 段（major `BravaisHomeDirectory` 的 `section`）：
     * Folia 的两个页是 `folia` / `folia-tags`；本地三行是 folders / albums / artists。
     */
    val wallSection: String = key,
    /** 一直是有限墙（不循环重复）：首页 Folia 的标签页签（major `bounded`）。 */
    val bounded: Boolean = false,
    /** 这一页的舞台层身份（major `home:<页签>`）：换页算换层走整墙波次；null = 继承组的 [BravaisHomeGroup.layerKey]。 */
    val layerKey: String? = null,
    /**
     * 这一页没有卡片时缝里的状态（为空时回退到组级 [BravaisHomeGroup.emptyStatus]）。
     * Folia 的「标签」页用它说明为什么空（本端速记簿没有标签数据源，见 18 号记录）。
     */
    val emptyStatus: String? = null,
)

/**
 * 首页的一个一级组（major `LibraryHomeGroupView`）：Folia / 各在线平台 / 本地。
 *
 * 带自己这一组的页签、二级页、每页的卡片、直达入口、本页工具（直接成格）与「⋯」里的本页动作。
 * 由 [dev.folia.player.ui.screen.home.BravaisHomeScreen] 从真实首页数据投影进来；缝只读、只调。
 */
data class BravaisHomeGroup(
    val key: String,
    /** 一级页签全名（Folia / 在线平台真实名 / 本地）。 */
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
    /** 某一级页自己的工具（盖过 [pageTools]）；Folia 的「标签」页没有歌单动作。 */
    val pageToolsBySection: Map<String, List<BravaisHomeTool>> = emptyMap(),
    /** 本页放不下的动作（进「⋯」菜单）。 */
    val menu: List<BravaisMenuItem> = emptyList(),
    /** 这一页没有卡片时缝里的状态（登录过期 / 空曲库 / 尚未配置）。 */
    val emptyStatus: String? = null,
    /**
     * 这组确实没有卡片、且原因明确时的空墙说明（major `BravaisWallHint`：未连在线平台 / 未导入本地音乐）。
     * 只在未过滤的卡片确实为空时由 surface 传给 Stage；过滤后为空、空歌单、空标签页都不传。
     */
    val wallHint: BravaisWallHint? = null,
    /** 账户入口：在线组在窄缝 / 横条 / 宽信息条里都画（major 的 `account`）。 */
    val account: BravaisAccountUi? = null,
    /** 只在宽信息条里画的账户入口（Folia 等非在线组，major 的 `wideAccount`）；窄缝与横条不画。 */
    val wideAccount: BravaisAccountUi? = null,
    /** 这一组的舞台层身份（major `home:<页签>`）：换组算换层，首页层之间走整墙波次。 */
    val layerKey: String = "home:$key",
)

/** 首页目录的隐藏视图（major `LibraryDirectoryVisibilityMode`）：浏览 / 管理隐藏 / 只看隐藏。 */
private enum class HomeVisibilityMode { BROWSE, MANAGE, MANAGE_HIDDEN_ONLY }

/**
 * Bravais 首页 surface：一面墙（[BravaisStage]）+ 墙里的缝（[BravaisHomeSeam]）。
 *
 * 与 grid 首页并列：这套 surface 自己画墙、自己排磁贴、自己导航；两者只共享底部播放条。
 *
 * 首页是两级页签（major `BravaisHome.tsx`）：
 * - 一级组：Folia / 各在线平台（真实平台名）/ 本地；二级：在线平台 = 歌单 / 推荐；本地 = 文件夹 / 专辑 / 歌手；
 *   Folia = 歌单 / 标签。
 * - 缝的形态（窄缝 / 书脊 / 宽信息条 / 横条 / 搜索）由 [BravaisSeamSpec.resolveTarget] 按视口、等级、
 *   方向与过滤/搜索状态算出来，缝本身只按 [BravaisSeamTarget] 排版。
 *
 * 本组件负责：当前组 / 当前页 / 缝等级 / 当前页过滤 / 隐藏视图 / 全局搜索，以及把这些状态投影成
 * [BravaisHomeSeamModel] 与 [BravaisHomeSeamActions]。
 *
 * 隐藏管理（major `BravaisHomeDirectory`）：
 * - 浏览：隐藏的卡不出现在墙上、也不进过滤与直达入口；
 * - 管理隐藏：显示全部（隐藏的卡置灰、眼睛常亮），缝里出「只看隐藏 / 完成」；
 * - 只看隐藏：只留隐藏的卡；「完成」回到浏览。
 * 墙上键入（major `useBravaisSeamFilter`）：非编辑态按可打印字符直接收窄当前墙；`/` 开头留给全局搜索。
 */
@Composable
fun BravaisHomeSurface(
    groups: List<BravaisHomeGroup>,
    wallLook: LibraryWallLookState,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onSelectCard: (BravaisCardUi) -> Unit,
    /** 磁贴右上角眼睛按钮（管理隐藏）：切换该卡在当前作用域的隐藏状态。 */
    onToggleHidden: (BravaisCardUi) -> Unit = {},
    /** 首页内批量：播放 / 入队 / 建歌单（传当前选中的卡片 id；由宿主解析成曲目并执行）。[onResult] 通知面板是否成功。 */
    onPlaySelectedCardIds: (List<String>) -> Unit = {},
    onEnqueueSelectedCardIds: (List<String>) -> Unit = {},
    onCreatePlaylistFromCardIds: (String, List<String>, (Boolean) -> Unit) -> Unit = { _, _, onResult -> onResult(true) },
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
    /** 「⋯」里的「有限墙模式」：切换设置「首页只用有限墙」（全局，不分页签）。 */
    onToggleHomeFinite: () -> Unit = {},
    initialGroupKey: String? = null,
    initialSectionKey: String? = null,
    /** 当前播放曲目所属专辑：用来给对应磁贴勾「正在播放」描边。 */
    nowPlayingAlbumId: Long? = null,
    /** 扫描进度文案（本地导入 / 重扫时）。 */
    scan: String? = null,
    reducedMotion: Boolean = dev.folia.player.ui.theme.LocalReducedMotion.current,
    dynamicBackground: Boolean = true,
    /** 定位正在播放的共享状态（Chrome）：透传给 [BravaisStage]，由 HomePlayerBar 画工具按钮上方的定位钮。 */
    wallLocate: BravaisWallLocateState? = null,
    /** 空墙说明（major `BravaisWallHint`）：宿主给了就用宿主的；没给时按当前组（在线未登录 / 本地未导入）兜底。 */
    wallHint: BravaisWallHint? = null,
    /** 有正在加载 / 正在播放的当前曲：首页左上角「回到播放页」才出现（没歌时不画，major `bravaisBack`）。 */
    hasCurrentSong: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    var selectedGroupKey by rememberSaveable { mutableStateOf(initialGroupKey ?: groups.firstOrNull()?.key ?: "") }
    var selectedSectionKey by rememberSaveable { mutableStateOf(initialSectionKey ?: "") }
    // -1 = 跟随视口默认（<900 书脊 / 宽屏完整信息条）；其它值是用户手动展开 / 收起的档位。
    var levelOverride by rememberSaveable { mutableStateOf(-1) }
    // 折叠前记下的等级（major `restoreLevel`；自动档记 -1）：边缘标签点开时回到它。
    var restoreOverride by rememberSaveable { mutableStateOf(-1) }
    // 0 = 浏览 / 1 = 管理隐藏 / 2 = 只看隐藏（[HomeVisibilityMode] 的序号；换组 / 换二级页时回到浏览）。
    var visibilityOrdinal by rememberSaveable { mutableStateOf(HomeVisibilityMode.BROWSE.ordinal) }
    var filterQuery by rememberSaveable { mutableStateOf("") }
    var filterEditing by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // 首页内批量：当前 section 的集合卡多选；批量时点卡切换选择、不打开集合。
    var batchOpen by rememberSaveable { mutableStateOf(false) }
    var batchSelected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var batchCreating by rememberSaveable { mutableStateOf(false) }
    var batchName by rememberSaveable { mutableStateOf("") }
    // 批量面板底部的操作结果提示（major `BravaisDirectoryPanel` 的 `panel.notice`）。
    var batchNotice by remember { mutableStateOf<BravaisSeamNotice?>(null) }
    // 墙上直接键入过滤：整面 surface 可聚焦，非编辑态下截获可打印字符（桌面 / 外接键盘；触屏用缝里的搜索 / ⋯ 过滤入口）。
    val keyFocusRequester = remember { FocusRequester() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(keyFocusRequester)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // 过滤框 / 搜索框自己拿着焦点时让按键落到输入框（它们会自己消费并收窄 / 提交）。
                if (filterEditing || searchOpen) return@onPreviewKeyEvent false
                if (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) return@onPreviewKeyEvent false
                val codePoint = event.utf16CodePoint
                if (codePoint < 0x20 || codePoint == 0x7F) return@onPreviewKeyEvent false
                val char = codePoint.toChar()
                if (char == '/' && filterQuery.isEmpty()) {
                    // major 的保留键：非批量模式下 `/` 留给全局搜索（搜索在线平台），不是过滤字符。
                    if (levelOverride == BravaisSeamLevel.HIDDEN.ordinal) levelOverride = -1
                    searchQuery = ""
                    filterEditing = false
                    searchOpen = true
                    return@onPreviewKeyEvent true
                }
                if (char == ' ' && filterQuery.isEmpty()) return@onPreviewKeyEvent false
                if (levelOverride == BravaisSeamLevel.HIDDEN.ordinal) levelOverride = -1
                filterQuery += char
                filterEditing = true
                true
            }
            .focusable(),
    ) {
        val widthDp = constraints.maxWidth / density
        val heightDp = constraints.maxHeight / density

        // 非编辑态把焦点留在 surface 上，键盘键入才收得到（过滤框收起 / 搜索关闭后也回到这里）。
        LaunchedEffect(filterEditing, searchOpen) {
            if (!filterEditing && !searchOpen) {
                runCatching { keyFocusRequester.requestFocus() }
            }
        }

        // 组可能在数据到达后才出现（在线平台组）/ 消失：当前选择不在了就落到第一组。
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
        val activeSection = group?.sections?.firstOrNull { it.key == sectionKey }
        // 批量面板只在本地组可用：这些卡带真实 trackIds，宿主的 3 个回调可以解析成曲目；
        // 在线歌单卡不带本地 trackIds（取曲目要联网），不假装能批量。
        val batchable = group?.key == "local" && totalCards.isNotEmpty()
        val batchActive = batchOpen && batchable

        // 隐藏视图（major `filterDirectoryByVisibility`）：浏览去掉隐藏的；管理隐藏显示全部；只看隐藏只留隐藏的。
        // 这一页没有可隐藏的卡（本地 / 专辑 / 歌手…）时管理态没有意义，按浏览走。
        val hasHideable = totalCards.any { it.hideable }
        val visibilityMode = if (hasHideable) {
            HomeVisibilityMode.entries[visibilityOrdinal.coerceIn(0, HomeVisibilityMode.entries.lastIndex)]
        } else {
            HomeVisibilityMode.BROWSE
        }
        val visibleCards = when (visibilityMode) {
            HomeVisibilityMode.BROWSE -> totalCards.filter { !it.hidden }
            HomeVisibilityMode.MANAGE -> totalCards
            HomeVisibilityMode.MANAGE_HIDDEN_ONLY -> totalCards.filter { it.hidden }
        }

        // 当前页过滤：只按名称 / 副标题收窄当前墙（在隐藏视图之上），不发请求。
        val query = filterQuery.trim()
        val filteredCards = if (query.isEmpty()) {
            visibleCards
        } else {
            visibleCards.filter {
                it.name.contains(query, ignoreCase = true) || it.subtitle.contains(query, ignoreCase = true)
            }
        }

        // 墙的模式与过滤身份（major `resolveHomeWallMode`）：批量 / 只看隐藏 / 过滤中恒有限；浏览与管理隐藏看设置
        // 「首页只用有限墙」（标签页签一直有限，且只在来源有卡片时生效）。
        val boundedSection = activeSection?.bounded == true
        val wallSpec = BravaisDisplayRules.resolveHomeWallMode(
            section = activeSection?.wallSection ?: group?.key.orEmpty(),
            visibilityMode = when (visibilityMode) {
                HomeVisibilityMode.BROWSE -> BravaisDisplayRules.HomeVisibility.BROWSE
                HomeVisibilityMode.MANAGE -> BravaisDisplayRules.HomeVisibility.MANAGE
                HomeVisibilityMode.MANAGE_HIDDEN_ONLY -> BravaisDisplayRules.HomeVisibility.MANAGE_HIDDEN_ONLY
            },
            batch = batchActive,
            query = query,
            finiteOnly = (wallLook.homeFinite || boundedSection) && totalCards.isNotEmpty(),
        )
        val stageLayerKey = activeSection?.layerKey ?: group?.layerKey ?: "home:"

        // 换组 / 换二级页：过滤词、编辑态与隐藏视图一起收掉（都是这一页的；major 的目录会话按页签 / section 分开）。
        LaunchedEffect(group?.key, sectionKey) {
            filterQuery = ""
            filterEditing = false
            visibilityOrdinal = HomeVisibilityMode.BROWSE.ordinal
            batchOpen = false
            batchSelected = emptyList()
            batchCreating = false
            batchName = ""
            batchNotice = null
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
        val manageActive = visibilityMode != HomeVisibilityMode.BROWSE
        val baseTarget = BravaisSeamSpec.resolveTarget(
            surface = BravaisSurface.HOME,
            level = level,
            viewportWidthDp = widthDp,
            horizontal = horizontal,
            homeWide = wallLook.homeWideSeam,
            filterOpen = filterEditing,
            panelOpen = batchActive,
            searchOpen = searchOpen,
        )
        // 管理隐藏条里的「只看隐藏 / 完成」走 kit 控件，竖书脊 64dp 放不下：与过滤编辑一样临时展开成窄缝。
        val target = if (manageActive && baseTarget.variant == BravaisSeamVariant.HOME_SPINE) {
            BravaisSeamSpec.resolveTarget(
                surface = BravaisSurface.HOME,
                level = level,
                viewportWidthDp = widthDp,
                horizontal = horizontal,
                homeWide = wallLook.homeWideSeam,
                filterOpen = true,
                panelOpen = batchActive,
                searchOpen = searchOpen,
            )
        } else {
            baseTarget
        }

        val currentCardId = if (nowPlayingAlbumId != null) {
            filteredCards.firstOrNull { it.coverAlbumId >= 0 && it.coverAlbumId == nowPlayingAlbumId }?.id
        } else {
            null
        }

        // 内容身份：同组内换二级页不换身份（不翻缝）；换组、换形态才翻（major `resolveSeamContentIdentity`）。
        val contentKey = "${target.variant.name}|${target.axis.name}|${group?.key.orEmpty()}"

        val tabs = groups.map { BravaisSeamTab(key = it.key, label = it.label, short = it.short) }
        val sections = group?.sections?.map { BravaisSeamTab(key = it.key, label = it.label, short = it.short) }.orEmpty()
        val filter = BravaisFilterUi(
            query = filterQuery,
            onQueryChange = { filterQuery = it },
            matchLabel = if (query.isNotEmpty()) "${filteredCards.size} / ${visibleCards.size}" else "",
            editing = filterEditing,
            onEditingChange = { filterEditing = it },
            onClear = { filterQuery = "" },
        )
        // 账户入口：在线组在窄缝 / 横条 / 宽信息条都画（[BravaisHomeGroup.account]）；
        // 宽信息条里 Folia 等非在线组也画（[BravaisHomeGroup.wideAccount]），窄缝与横条不画。
        val account = group?.account
        val wideAccount = if (target.variant == BravaisSeamVariant.HOME_WIDE) group?.wideAccount else null
        val manage = if (visibilityMode != HomeVisibilityMode.BROWSE) {
            BravaisHomeManageUi(
                hiddenOnly = visibilityMode == HomeVisibilityMode.MANAGE_HIDDEN_ONLY,
                onToggleHiddenOnly = {
                    visibilityOrdinal = if (visibilityMode == HomeVisibilityMode.MANAGE_HIDDEN_ONLY) {
                        HomeVisibilityMode.MANAGE.ordinal
                    } else {
                        HomeVisibilityMode.MANAGE_HIDDEN_ONLY.ordinal
                    }
                },
                onDone = { visibilityOrdinal = HomeVisibilityMode.BROWSE.ordinal },
            )
        } else {
            null
        }
        val emptyText = activeSection?.emptyStatus ?: group?.emptyStatus ?: "这里还没有内容"
        val status = when {
            filteredCards.isNotEmpty() -> null
            query.isNotEmpty() -> "没有匹配的条目"
            visibilityMode == HomeVisibilityMode.MANAGE_HIDDEN_ONLY -> "没有隐藏的条目"
            else -> emptyText
        }
        val basePageTools = group?.let { g -> g.pageToolsBySection[sectionKey] ?: g.pageTools }.orEmpty()
        val pageTools = if (batchable) {
            basePageTools + BravaisHomeTool(
                id = "home-batch",
                label = "批量",
                icon = FoliaIcons.CircleCheck,
                pressed = batchActive,
                onClick = {
                    batchOpen = true
                    batchSelected = emptyList()
                    batchCreating = false
                    batchName = ""
                    batchNotice = null
                },
            )
        } else {
            basePageTools
        }

        // 「⋯」菜单：本页动作 → 过滤当前页 → 管理隐藏 → 分隔线 → app 级入口（回到播放页 / 命令面板）。
        // 本页工具直接成格（每组最多 2 个，书脊也放得下），放不下的动作放进 group.menu。
        val menu = buildList {
            addAll(group?.menu.orEmpty())
            if (batchable) {
                add(
                    BravaisMenuItem(
                        id = "home-batch",
                        label = "批量选择",
                        icon = FoliaIcons.CircleCheck,
                        pressed = batchActive,
                        onClick = {
                            batchOpen = true
                            batchSelected = emptyList()
                            batchCreating = false
                            batchName = ""
                            batchNotice = null
                        },
                    ),
                )
            }
            add(
                BravaisMenuItem(
                    id = "filter-current",
                    label = "过滤当前页",
                    icon = FoliaIcons.ListFilter,
                    onClick = { filterEditing = true },
                ),
            )
            // 「有限墙模式」：切换设置「首页只用有限墙」（全局，不分页签）。标签页本来就是有限墙，不给。
            if (!boundedSection) {
                add(
                    BravaisMenuItem(
                        id = "finite-wall",
                        label = "有限墙模式",
                        icon = FoliaIcons.GridView,
                        pressed = wallLook.homeFinite,
                        onClick = onToggleHomeFinite,
                    ),
                )
            }
            if (hasHideable) {
                add(
                    BravaisMenuItem(
                        id = "manage-hidden",
                        label = "管理隐藏",
                        icon = FoliaIcons.EyeOff,
                        pressed = manageActive,
                        onClick = {
                            if (levelOverride == BravaisSeamLevel.HIDDEN.ordinal) levelOverride = -1
                            visibilityOrdinal = if (visibilityMode == HomeVisibilityMode.BROWSE) {
                                HomeVisibilityMode.MANAGE.ordinal
                            } else {
                                HomeVisibilityMode.BROWSE.ordinal
                            }
                        },
                    ),
                )
            }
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

        // 空墙说明（major `BravaisWallHint`）：只在这页未过滤的卡片确实为空、且原因明确时给；过滤后为空不算
        // （那是「没有匹配」，由缝的状态行说明）。优先用宿主传的，否则用组上按真实能力写的文案。
        val resolvedWallHint = if (totalCards.isNotEmpty()) {
            null
        } else {
            wallHint ?: group?.wallHint ?: when (group?.key) {
                "online" -> BravaisWallHint(
                    title = "还没有连接在线平台",
                    body = "点信息条里的「连接在线平台」登录，你的歌单、电台和收藏的专辑会铺满这面墙；也可以到「本地」页签扫描设备上的音乐。",
                )
                "local" -> BravaisWallHint(
                    title = "还没有导入本地音乐",
                    body = "在信息条里点「刷新」重新扫描，文件夹、专辑和歌手会铺满这面墙。",
                )
                else -> null
            }
        }

        val seamModel = BravaisHomeSeamModel(
            title = "书库",
            tabs = tabs,
            selectedTabKey = group?.key,
            sections = sections,
            selectedSectionKey = activeSection?.key,
            shortcuts = group?.shortcuts.orEmpty(),
            pageTools = pageTools,
            menu = menu,
            account = account,
            wideAccount = wideAccount,
            manage = manage,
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

        // 批量面板模型：行来自当前过滤后的卡；选中上限就是这一页。
        val batchPanel = if (batchActive) {
            val rows = filteredCards.map { card ->
                BravaisHomeBatchRow(
                    id = card.id,
                    title = card.name,
                    subtitle = card.subtitle,
                    selected = card.id in batchSelected,
                )
            }
            BravaisHomeBatchPanelUi(
                title = "批量选择",
                meta = if (query.isNotEmpty()) "${filteredCards.size} / ${totalCards.size} 项" else "${totalCards.size} 项",
                rows = rows,
                notice = batchNotice,
                creating = batchCreating,
                name = batchName,
                onNameChange = { batchName = it },
                onToggle = { id ->
                    batchSelected = if (id in batchSelected) batchSelected - id else batchSelected + id
                },
                onSelectAll = { batchSelected = filteredCards.map { it.id } },
                onClear = { batchSelected = emptyList() },
                onPlay = {
                    val ids = batchSelected.filter { id -> filteredCards.any { it.id == id } }
                    if (ids.isNotEmpty()) {
                        onPlaySelectedCardIds(ids)
                        batchOpen = false
                        batchSelected = emptyList()
                    }
                },
                onEnqueue = {
                    val ids = batchSelected.filter { id -> filteredCards.any { it.id == id } }
                    if (ids.isNotEmpty()) {
                        onEnqueueSelectedCardIds(ids)
                        batchOpen = false
                        batchSelected = emptyList()
                    }
                },
                onStartCreate = {
                    batchCreating = true
                    batchName = ""
                },
                onCreate = {
                    val name = batchName.trim()
                    val ids = batchSelected.filter { id -> filteredCards.any { it.id == id } }
                    if (name.isNotEmpty() && ids.isNotEmpty()) {
                        batchNotice = null
                        onCreatePlaylistFromCardIds(name, ids) { ok ->
                            if (ok) {
                                batchOpen = false
                                batchSelected = emptyList()
                                batchCreating = false
                                batchName = ""
                                batchNotice = null
                            } else {
                                batchNotice = BravaisSeamNotice("没有成功", BravaisSeamNoticeTone.ERROR)
                            }
                        }
                    }
                },
                onCancelCreate = {
                    batchCreating = false
                    batchName = ""
                },
                onClose = {
                    batchOpen = false
                    batchSelected = emptyList()
                    batchCreating = false
                    batchName = ""
                    batchNotice = null
                },
            )
        } else {
            null
        }
        // 系统返回先退出批量，再交回页面（不直接把整个首页退掉）。
        BackHandler(enabled = batchActive) {
            batchOpen = false
            batchSelected = emptyList()
            batchCreating = false
            batchName = ""
            batchNotice = null
        }

        BravaisStage(
            items = if (batchActive) {
                filteredCards.map { card ->
                    card.copy(
                        selected = card.id in batchSelected,
                        dimmed = card.id !in batchSelected,
                    )
                }
            } else {
                filteredCards
            },
            look = wallLook,
            loadCover = loadCover,
            onSelectItem = { card ->
                if (batchActive) {
                    batchSelected = if (card.id in batchSelected) batchSelected - card.id else batchSelected + card.id
                } else {
                    onSelectCard(card)
                }
            },
            surface = BravaisSurface.HOME,
            seamLevel = level,
            modifier = Modifier.fillMaxSize(),
            seamLabel = "书库",
            currentCardId = currentCardId,
            reducedMotion = reducedMotion,
            dynamicBackground = dynamicBackground,
            seamTarget = target,
            mode = wallSpec.mode,
            planCount = if (wallSpec.mode == BravaisWallMode.FINITE) visibleCards.size else null,
            filterKey = wallSpec.filterKey,
            layerKey = stageLayerKey,
            // 管理隐藏：眼睛常驻（Stage 读 managingHidden），已隐藏卡的 dimmed 由宿主投影时带上。
            managingHidden = manageActive,
            onToggleHiddenItem = onToggleHidden,
            // 工具按钮上方的定位钮（Stage 写「当前曲在不在当前页」并展开 / 居中）；空墙大字按当前组的空因给。
            wallLocate = wallLocate,
            wallHint = resolvedWallHint,
            // 左上角隐藏式返回：首页根层有正在播放 / 已加载的歌时回播放页，没歌时不画（与 major `bravaisBack` 一致）。
            onBack = if (hasCurrentSong) onOpenPlayer else null,
            backContentDescription = "回到播放页",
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
                    batch = batchPanel,
                )
            },
        )
    }
}
