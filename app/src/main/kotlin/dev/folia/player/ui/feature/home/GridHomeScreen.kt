package dev.folia.player.ui.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.player.state.home.HOME_TAG_CARD_ID_PREFIX
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeContent
import dev.folia.player.state.home.HomeViewModel
import dev.folia.player.state.home.LocalSection
import dev.folia.player.state.home.buildHomeTagCards
import dev.folia.player.state.home.toHomeCard
import dev.folia.player.ui.PlayerViewModel
import dev.folia.player.ui.feature.playerpanel.ScratchpadSheet
import dev.folia.player.ui.feature.playlist.PlaylistActionsHost
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.screen.home.HomePlayerBar
import dev.folia.player.ui.settings.SettingsViewModel
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 网格主题首页（major `Grid3D.tsx` 的 Compose 投影）。
 *
 * 结构：
 *  - 页头 [HomeHeader]：宽屏三栏 / 紧凑档菜单 + 当前组名 + 整条搜索层；
 *  - 主体：一级组（Folia / 各在线平台 / 本地 / Navidrome）→ 二级页胶囊 + 右侧动作行（浮在滑轨顶部）
 *    → [GridSlider]；本地空库走空态面板；
 *  - 搜索历史面板贴在页头下方（数据是共享的 `search_history`，与搜索页同一份）；
 *  - Folia 标签页的卡片、打开速记簿、标签卡点开都复用 Bravais 同一份速记簿数据与 `ScratchpadSheet`；
 *  - 底部仍是全应用唯一的 [HomePlayerBar]（含账户入口；不叠加 SwitcherPill）。
 *
 * 数据全部来自共享的 [HomeViewModel] / [PlayerViewModel] / [SettingsViewModel]；
 * 主题无关的投影规则（分组文本、标签卡、平台顺序/回退名）在 `state/home/HomeProjection`。
 *
 * 与 major 的已知差异（见交付报告）：
 *  - 在线组按「每个有真实数据的平台」拆组（major 只画当前音源一组；本端没有「当前音源」可读）；
 *  - 「调整顺序」不做（共享 repository 没有歌单 order 字段 / 重排接口）；
 *  - 探索是跳现有 Explore 页（major 在首页内嵌 ExploreSurface，且按当前音源）；
 *  - 地图入口只挂在本地组，走现有 DirectoryScreen（major 每个面都内嵌 GridMap）；
 *  - 扫描只有 `scanning` 布尔（没有百分比 / 目录），用旋转指示 + 「扫描中」；
 *  - guest / accountless / resolving 在线面板不做（没有逐平台账户态数据）；登录入口在右下账户钮。
 */
@Composable
fun GridHomeScreen(
    homeViewModel: HomeViewModel,
    onOpenSettings: () -> Unit,
    onOpenCommands: () -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenCollection: (HomeCard) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenExplore: () -> Unit,
    onOpenDirectory: () -> Unit,
    onOpenLogin: () -> Unit,
    /** 重新扫描 / 刷新曲库（本地空库的「重新扫描」、本地/Navidrome 的「刷新」动作）。 */
    onRefresh: () -> Unit,
    visibleSections: Set<LocalSection>,
    showDirectoryEntry: Boolean,
    accountAvatarUrl: String?,
    accountSignedIn: Boolean,
    modifier: Modifier = Modifier,
    playerViewModel: PlayerViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val colors = FoliaTheme.colors
    val content by homeViewModel.content.collectAsStateWithLifecycle()
    val scanning by homeViewModel.scanning.collectAsStateWithLifecycle()
    val searchHistory by homeViewModel.searchHistory.collectAsStateWithLifecycle()
    val lastHomeGroup by homeViewModel.lastHomeGroup.collectAsStateWithLifecycle()
    val lastHomeSection by homeViewModel.lastHomeSection.collectAsStateWithLifecycle()
    val libraryTracks by homeViewModel.tracks.collectAsStateWithLifecycle()
    val settings by settingsViewModel.values.collectAsStateWithLifecycle()
    val snapshot by playerViewModel.snapshot.collectAsStateWithLifecycle()
    val queue by playerViewModel.queue.collectAsStateWithLifecycle()
    val scratchpadTags by playerViewModel.scratchpadTags.collectAsStateWithLifecycle()
    val scratchpadNotes by playerViewModel.scratchpadNotes.collectAsStateWithLifecycle()

    val ready = content as? HomeContent.Ready
    val loading = content == HomeContent.Loading
    // 空库（HomeContent.Empty）也投影成「全空的 Ready」：首页仍要有 Folia / 本地两个一级组和它们的空态。
    val projectedReady = ready ?: EMPTY_HOME_READY
    val groups = remember(projectedReady) { buildHomeGroups(projectedReady) }
    val localEmpty = isLocalLibraryEmpty(projectedReady)
    val tagCards = remember(scratchpadTags, libraryTracks, queue) {
        buildHomeTagCards(scratchpadTags, libraryTracks, queue).map { it.toHomeCard() }
    }
    val cardStyle = GridCardStyle.fromSetting(settings["grid3d_card_style"])
    val rememberPosition = settings["remember_home_card_position"] != "false"

    // ---- 导航状态（一级组 / 每个组的二级页 / 每个页的焦点）----
    var pickedGroupKey by rememberSaveable { mutableStateOf("") }
    var userPickedGroup by rememberSaveable { mutableStateOf(false) }
    var sectionsByGroup by rememberSaveable(stateSaver = StringMapSaver) { mutableStateOf(emptyMap<String, String>()) }
    var focusBySection by rememberSaveable(stateSaver = IntMapSaver) { mutableStateOf(emptyMap<String, Int>()) }

    // 默认组：对齐 major 默认在在线歌单页；没有在线数据时落到有内容的 Folia / 本地；
    // 全空（新库 / 无登录）落本地空态，保留旧的「重新扫描 + 登录」引导。
    val defaultGroupKey = remember(groups, projectedReady) {
        val online = groups.firstOrNull { it.kind == HomeGroupKind.Online && it.providerId != "navidrome" }
        when {
            online != null -> online.key
            projectedReady.foliaCards.isNotEmpty() -> GridHomeKeys.FOLIA
            else -> GridHomeKeys.LOCAL
        }
    }
    val activeGroup = groups.firstOrNull { it.key == pickedGroupKey }
        ?: groups.firstOrNull { it.key == lastHomeGroup && !userPickedGroup }
        ?: groups.firstOrNull { it.key == defaultGroupKey }
        ?: groups.first()

    val sections = remember(activeGroup, projectedReady, visibleSections) {
        sectionsFor(activeGroup, projectedReady, visibleSections)
    }
    val selectableSections = sections.filter { !it.door }
    val activeSectionKey: String = run {
        val candidate = sectionsByGroup[activeGroup.key]
            ?: if (activeGroup.key == lastHomeGroup) lastHomeSection else null
        candidate?.takeIf { key -> selectableSections.any { it.key == key } }
            ?: selectableSections.firstOrNull()?.key
            ?: ""
    }
    val cards = remember(activeGroup, activeSectionKey, projectedReady, tagCards) {
        cardsFor(activeGroup, activeSectionKey, projectedReady, tagCards)
    }
    val emptyMessage = if (activeSectionKey.isEmpty()) "" else emptyMessageFor(activeGroup, activeSectionKey)
    val sectionFocusKey = "${activeGroup.key}|$activeSectionKey"
    val focusedIndex = (focusBySection[sectionFocusKey] ?: 0).coerceAtLeast(0)
    val showLocalEmpty = !loading && activeGroup.kind == HomeGroupKind.Local && localEmpty

    // ---- 搜索 / 速记簿 / 页头状态 ----
    val focusManager = LocalFocusManager.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var compactSearchOpen by rememberSaveable { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var scratchpadOpen by rememberSaveable { mutableStateOf(false) }
    var scratchpadTag by rememberSaveable { mutableStateOf<String?>(null) }
    val historyVisible = searchFocused && searchHistory.isNotEmpty()
    val placeholder = when {
        activeGroup.kind == HomeGroupKind.Local -> "搜索本地歌曲..."
        activeGroup.providerId == "navidrome" -> "搜索navidrome..."
        else -> "搜索在线歌曲..."
    }

    // 提交搜索：记进共享搜索历史（和搜索页同一份），再走现有 onOpenSearch 打开搜索页。
    fun submitSearch(raw: String) {
        val query = raw.trim()
        if (query.isEmpty()) return
        homeViewModel.recordSearch(query)
        searchFocused = false
        compactSearchOpen = false
        focusManager.clearFocus()
        onOpenSearch(query)
    }

    fun selectGroup(key: String) {
        if (key == activeGroup.key) return
        pickedGroupKey = key
        userPickedGroup = true
        homeViewModel.rememberHomeGroup(key)
        searchFocused = false
        focusManager.clearFocus()
    }

    val onSelectSection: (GridSection) -> Unit = { section ->
        if (section.door) {
            if (section.key == GridHomeKeys.ONLINE_EXPLORE) onOpenExplore()
        } else {
            sectionsByGroup = sectionsByGroup + (activeGroup.key to section.key)
            homeViewModel.rememberHomeSection(section.key)
        }
    }

    // 本地三页的焦点沿用设置 `home_focus_<section>`（`remember_home_card_position` 关闭时不读写）。
    var restoredLocalFocus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settings.isNotEmpty(), rememberPosition) {
        if (restoredLocalFocus || settings.isEmpty()) return@LaunchedEffect
        restoredLocalFocus = true
        if (!rememberPosition) return@LaunchedEffect
        val restored = focusBySection.toMutableMap()
        LocalSection.entries.forEach { section ->
            val saved = settings["home_focus_${section.key}"]?.toIntOrNull() ?: return@forEach
            restored["${GridHomeKeys.LOCAL}|${section.key}"] = saved
        }
        if (restored != focusBySection) focusBySection = restored
    }
    LaunchedEffect(activeGroup.kind, activeSectionKey, focusedIndex, rememberPosition, restoredLocalFocus) {
        if (!rememberPosition || !restoredLocalFocus) return@LaunchedEffect
        if (activeGroup.kind != HomeGroupKind.Local) return@LaunchedEffect
        if (settings["home_focus_${activeSectionKey}"] != focusedIndex.toString()) {
            settingsViewModel.set("home_focus_${activeSectionKey}", focusedIndex.toString())
        }
    }

    Box(modifier = modifier.fillMaxSize().background(colors.background)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                // 横屏挖孔：左右安全区让出来（竖屏 / 无挖孔为 0）。
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        ) {
            val compact = maxWidth < 960.dp
            // 页头 / 浮层 / 历史面板统一用 major 的 px-4 md:px-8：窄 16、宽 32。
            val pageInset = if (maxWidth < 768.dp) 16.dp else 32.dp
            PlaylistActionsHost(onCreated = onOpenPlaylist) { playlistActions ->
                // Folia 动作（新建 / 导入 / 速记簿；调整顺序没有共享数据能力，不画假按钮）；
                // 标签页只留速记簿（major FoliaGrid3DView）。本地只有「刷新」（没有导入文件夹能力）；
                // Navidrome 给刷新；其他在线组没有动作（major 在线 DesktopGrid3DSurface 不传 actions）。
                val openScratchpad: () -> Unit = {
                    scratchpadTag = null
                    scratchpadOpen = true
                }
                val scratchpadAction = GridHomeAction("folia-scratchpad", "打开速记簿", FoliaIcons.EditNote, onClick = openScratchpad)
                val actions: List<GridHomeAction> = when {
                    // major 的 Folia 动作文案：新建歌单 / 调整歌单顺序 / 导入歌单 / 打开速记簿；
                    // 「调整歌单顺序」没有共享数据能力（无 order 字段 / 重排接口），按 lead 决定不做，不画假按钮。
                    activeGroup.kind == HomeGroupKind.Folia -> if (activeSectionKey == GridHomeKeys.FOLIA_TAGS) {
                        listOf(scratchpadAction)
                    } else {
                        listOf(
                            GridHomeAction("folia-new", "新建歌单", FoliaIcons.PlaylistAdd) { playlistActions.create() },
                            GridHomeAction("folia-import", "导入歌单", FoliaIcons.QueueMusic) { playlistActions.importPlaylist() },
                            scratchpadAction,
                        )
                    }

                    activeGroup.kind == HomeGroupKind.Local -> listOf(
                        GridHomeAction(
                            id = "local-refresh",
                            label = if (scanning) "扫描中" else "刷新",
                            icon = FoliaIcons.Refresh,
                            enabled = !scanning,
                            onClick = onRefresh,
                        ),
                    )

                    activeGroup.kind == HomeGroupKind.Online && activeGroup.providerId == "navidrome" -> listOf(
                        GridHomeAction("navidrome-refresh", "刷新", FoliaIcons.Refresh, onClick = onRefresh),
                    )

                    else -> emptyList()
                }

                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    HomeHeader(
                        groups = groups,
                        activeGroupKey = activeGroup.key,
                        onSelectGroup = { selectGroup(it) },
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it },
                        onSearchSubmit = { submitSearch(searchQuery) },
                        onOpenSettings = onOpenSettings,
                        compact = compact,
                        compactSearchOpen = compactSearchOpen,
                        onCompactSearchOpenChange = { open ->
                            compactSearchOpen = open
                            if (!open) searchFocused = false
                        },
                        searchFocused = searchFocused,
                        onSearchFocusChange = { searchFocused = it },
                        placeholder = placeholder,
                        onOpenCommands = onOpenCommands,
                        scanning = scanning,
                    )

                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        Column(Modifier.fillMaxSize()) {
                            // 紧凑档的扫描提示放在内容区顶部（major 在页头；手机页头要给居中组名让位）。
                            if (compact && scanning && !loading && !showLocalEmpty) {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ScanStatusPill()
                                }
                            }
                            Box(Modifier.fillMaxWidth().weight(1f)) {
                                when {
                                    loading -> Box(Modifier.fillMaxSize().padding(top = 8.dp)) {
                                        GridSlider(
                                            cards = emptyList(),
                                            focusedIndex = 0,
                                            onFocusedIndexChange = {},
                                            onSelect = { _, _ -> },
                                            loadCover = homeViewModel::loadCover,
                                            emptyMessage = "",
                                            style = cardStyle,
                                            loading = true,
                                        )
                                    }

                                    showLocalEmpty -> LocalEmptyPanel(
                                        scanning = scanning,
                                        accountSignedIn = accountSignedIn,
                                        onRefresh = onRefresh,
                                        onOpenLogin = onOpenLogin,
                                    )

                                    else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                                        val hasTabs = sections.isNotEmpty()
                                        val mapEntry: (() -> Unit)? =
                                            if (showDirectoryEntry && activeGroup.kind == HomeGroupKind.Local) onOpenDirectory else null
                                        // 窄屏：页签与动作放不下同一行时，动作换到页签下方右对齐。
                                        val stacked = maxWidth < 600.dp && hasTabs && actions.isNotEmpty()
                                        // 极窄机（可用宽 < 320）：动作胶囊收紧内边距与字号，保证三颗 Folia 动作不溢出。
                                        val denseActions = maxWidth - pageInset * 2 < 320.dp
                                        val rows = when {
                                            hasTabs && actions.isNotEmpty() -> if (stacked) 2 else 1
                                            hasTabs || actions.isNotEmpty() -> 1
                                            else -> 0
                                        }
                                        val topInset = if (rows == 0) {
                                            0.dp
                                        } else {
                                            4.dp + 44.dp * rows + if (stacked) 2.dp else 0.dp
                                        }

                                        // 二级页签 + 动作行：浮在滑轨顶部（major DesktopGrid3DSurface 的 overlay 行）。
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopCenter)
                                                .fillMaxWidth()
                                                .padding(top = 4.dp, start = pageInset, end = pageInset),
                                        ) {
                                            if (stacked) {
                                                Column(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                ) {
                                                    if (hasTabs || mapEntry != null) {
                                                        GridViewTabs(
                                                            sections = sections,
                                                            activeKey = activeSectionKey,
                                                            onSelect = onSelectSection,
                                                            onOpenMap = mapEntry,
                                                        )
                                                    }
                                                    HomeActionButtons(
                                                        actions = actions,
                                                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                                        arrangeEnd = true,
                                                        dense = denseActions,
                                                    )
                                                }
                                            } else {
                                                Box(Modifier.fillMaxWidth()) {
                                                    if (hasTabs || mapEntry != null) {
                                                        Box(Modifier.align(Alignment.Center)) {
                                                            GridViewTabs(
                                                                sections = sections,
                                                                activeKey = activeSectionKey,
                                                                onSelect = onSelectSection,
                                                                onOpenMap = mapEntry,
                                                            )
                                                        }
                                                    }
                                                    HomeActionButtons(
                                                        actions = actions,
                                                        modifier = Modifier.align(Alignment.CenterEnd),
                                                        arrangeEnd = true,
                                                        dense = denseActions,
                                                    )
                                                }
                                            }
                                        }

                                        // 每个二级页一份滑轨状态（换页再回来时从记住的焦点重新居中，不沿用上一页的滚动位置）。
                                        key(activeGroup.key, activeSectionKey) {
                                            GridSlider(
                                                cards = cards,
                                                focusedIndex = focusedIndex,
                                                onFocusedIndexChange = { index ->
                                                    if (focusBySection[sectionFocusKey] != index) {
                                                        focusBySection = focusBySection + (sectionFocusKey to index)
                                                    }
                                                },
                                                onSelect = { card, _ ->
                                                    when {
                                                        GridHomeKeys.isTagCard(card) -> {
                                                            scratchpadTag = card.id.removePrefix(HOME_TAG_CARD_ID_PREFIX)
                                                            scratchpadOpen = true
                                                        }

                                                        card.playlistId != null -> onOpenPlaylist(card.playlistId)

                                                        else -> onOpenCollection(card)
                                                    }
                                                },
                                                loadCover = homeViewModel::loadCover,
                                                emptyMessage = emptyMessage,
                                                style = cardStyle,
                                                topInset = topInset,
                                                hasFloatingPlayer = snapshot.currentTrack != null,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 搜索历史：浮在内容区上方，贴在页头下沿（页头是上一个布局节点，所以这里无需量页头高度）。
                        // 点内容区任意处先收起历史（紧凑档同时收起整条搜索层，与 major 的点击外部一致）。
                        if (historyVisible || (compact && compactSearchOpen)) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .foliaTap {
                                        searchFocused = false
                                        focusManager.clearFocus()
                                        if (compact) compactSearchOpen = false
                                    },
                            )
                        }
                        if (historyVisible) {
                            val panelModifier = if (compact) {
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, start = pageInset, end = pageInset)
                            } else {
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .width(288.dp)
                                    .padding(top = 4.dp, end = pageInset)
                            }
                            HomeSearchHistoryPanel(
                                history = searchHistory,
                                onPick = { item ->
                                    searchQuery = item
                                    submitSearch(item)
                                },
                                onRemove = { homeViewModel.removeSearchHistory(it) },
                                onClear = { homeViewModel.clearSearchHistory() },
                                modifier = panelModifier,
                            )
                        }
                    }

                    // 底部胶囊 + 墙面工具面板（全应用唯一一套）；账户入口在胶囊右端，不另叠 SwitcherPill。
                    HomePlayerBar(
                        onOpenPlayer = onOpenPlayer,
                        showWallLook = false,
                        onOpenAccount = onOpenLogin,
                        accountAvatarUrl = accountAvatarUrl,
                        accountSignedIn = accountSignedIn,
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(FoliaSpacing.sm),
                    )
                }

                // 速记簿：全应用同一个 Sheet 与同一份便签 / 标签数据（标签卡点开带 initialTag）。
                if (scratchpadOpen) {
                    ScratchpadSheet(
                        track = snapshot.currentTrack,
                        tracks = (libraryTracks + queue).distinctBy { it.id },
                        notes = scratchpadNotes,
                        noteFlow = playerViewModel::noteFlow,
                        onSave = playerViewModel::saveNote,
                        onDismiss = {
                            scratchpadOpen = false
                            scratchpadTag = null
                        },
                        tagState = scratchpadTags,
                        onAddTag = playerViewModel::addTag,
                        onRemoveTag = playerViewModel::removeTag,
                        initialTag = scratchpadTag,
                    )
                }
            }
        }
    }
}

/** 首页动作（动作行里的一颗胶囊）。 */
private data class GridHomeAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** 动作行：FoliaPillButton(compact) 右对齐；窄屏换行后仍右对齐；极窄机用 dense 收紧内边距与字号。 */
@Composable
private fun HomeActionButtons(
    actions: List<GridHomeAction>,
    modifier: Modifier = Modifier,
    arrangeEnd: Boolean = false,
    dense: Boolean = false,
) {
    if (actions.isEmpty()) return
    Row(
        modifier = modifier,
        horizontalArrangement = if (arrangeEnd) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEachIndexed { index, action ->
            if (index > 0) Spacer(Modifier.width(if (dense) 6.dp else 8.dp))
            FoliaPillButton(
                text = action.label,
                icon = action.icon,
                onClick = action.onClick,
                kind = FoliaPillKind.Glass,
                compact = true,
                enabled = action.enabled,
                horizontalPadding = if (dense) 8.dp else 12.dp,
                iconSize = if (dense) 13.dp else 14.dp,
                fontSize = if (dense) 11.sp else 12.sp,
            )
        }
    }
}

/**
 * 本地空库面板（major `LocalGrid3DView` 的 isEmptyLibrary 分支）：
 * 图标 + 标题 + 一句说明 + 动作。本端没有「导入文件夹」，主操作是「重新扫描」；
 * 未登录时再给一颗「登录在线平台」（保留登录引导；不伪造文件夹导入）。
 */
@Composable
private fun LocalEmptyPanel(
    scanning: Boolean,
    accountSignedIn: Boolean,
    onRefresh: () -> Unit,
    onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(if (colors.isDark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.45f))
                .border(1.dp, colors.line, RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = FoliaIcons.LibraryMusic,
                contentDescription = null,
                tint = colors.primary.copy(alpha = 0.25f),
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = if (scanning) "正在扫描媒体库…" else "还没有本地音乐",
            color = colors.primary.copy(alpha = 0.9f),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (scanning) {
                "正在读取设备上的音乐，扫完会自己出现在这里。"
            } else {
                "点「重新扫描」重新读取设备上的音乐；文件夹、专辑、歌手会出现在这里。"
            },
            color = colors.textSecondary,
            fontSize = FoliaType.row,
            lineHeight = FoliaType.rowLineHeight,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(
            modifier = Modifier.padding(top = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaPillButton(
                text = if (scanning) "扫描中" else "重新扫描",
                icon = FoliaIcons.Refresh,
                onClick = onRefresh,
                kind = FoliaPillKind.Primary,
                enabled = !scanning,
            )
            if (!accountSignedIn) {
                FoliaPillButton(
                    text = "登录在线平台",
                    icon = FoliaIcons.Person,
                    onClick = onOpenLogin,
                    kind = FoliaPillKind.Glass,
                )
            }
        }
    }
}

/** 全空首页的投影（不变对象，避免每次重组新建）。 */
private val EMPTY_HOME_READY = HomeContent.Ready(
    foliaCards = emptyList(),
    folders = emptyList(),
    albums = emptyList(),
    artists = emptyList(),
)

private val StringMapSaver: Saver<Map<String, String>, Any> = mapSaver(
    save = { value -> value.toMap() },
    restore = { saved -> saved.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap() },
)

private val IntMapSaver: Saver<Map<String, Int>, Any> = mapSaver(
    save = { value -> value.toMap() },
    restore = { saved -> saved.mapNotNull { (key, value) -> (value as? Int)?.let { key to it } }.toMap() },
)
