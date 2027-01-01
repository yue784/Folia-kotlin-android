package dev.folia.player.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.device.AndroidLayout
import dev.folia.domain.device.DeviceType
import dev.folia.domain.device.Orientation
import dev.folia.domain.model.ThemeMode
import dev.folia.player.integration.CrashLog
import dev.folia.player.integration.LaunchTrace
import dev.folia.player.integration.RunLog
import dev.folia.player.ui.kit.FoliaColorPicker
import dev.folia.player.ui.kit.FoliaFoldedGroup
import dev.folia.player.ui.kit.FoliaPictureChoice
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSelect
import dev.folia.player.ui.kit.FoliaSelectOption
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaSettingsTabs
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.screen.settings.HomeAndPlaylistPage
import dev.folia.player.ui.state.device.DeviceProfileViewModel
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.feature.ponder.ponderAnchor
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.launch
import dev.folia.player.ui.icons.FoliaIcons
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置页（对齐上游 `SettingsModal.tsx` 的宽 / 紧凑双档）。
 *
 * 骨架照 `SettingsModal.tsx:1209,1220,1255,1272`：
 * - 遮罩 `fixed inset-0 z-[100]`（深 `rgba(0,0,0,.5)` / 浅 `.32`），`px-4 py-8 sm:px-5 sm:py-12` 居中；
 * - 宽档（`min-width: 768px`，安卓横屏 ≥600dp 也进宽档）窗口 `md:h-[86vh] md:w-[960px]` +
 *   `md:grid-cols-[212px_minmax(0,1fr)]`：左侧常驻 [SettingsSideList]（搜索框 + 分类 + 底部帮助），
 *   右侧 [SettingsPageHeader]（含关闭键）+ 内容区 `px-8 pb-16`；
 * - 紧凑档窗口 `h-[90vh] w-full`：顶栏 ☰ + 搜索 + ×，分类收进同一个侧栏的抽屉，内容区 `px-4 pb-12`；
 * - 页内所有项来自 [SettingsSchema]，值落 DataStore（[SettingsViewModel]），无占位、无假控件。
 *
 * 横竖屏适配要点：宽档侧栏与内容分列，内容区 `min-w-0` 且设置行按上游 `flex-wrap` 自适应，
 * 窄屏控件换行而不是把标题压成竖排单字列。
 */
@Composable
fun SettingsScreen(
    viewModel: ThemeViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenThemePark: () -> Unit = {},
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    deviceViewModel: DeviceProfileViewModel = hiltViewModel(),
    playerViewModel: dev.folia.player.ui.PlayerViewModel = hiltViewModel(),
) {
    val values by settingsViewModel.values.collectAsStateWithLifecycle()
    var groupIndex by rememberSaveable { mutableIntStateOf(0) }
    var pageId by rememberSaveable { mutableStateOf(SettingsSchema.pagesOf(SettingsSchema.groups[0]).first().id) }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    // 上游帮助是侧栏脚部固定入口，不进设置分类导航（HelpPage.tsx:18-24）。
    val navGroups = remember { SettingsSchema.groups.filter { it != "帮助" } }
    val group = navGroups[groupIndex.coerceIn(navGroups.indices)]
    val pages = SettingsSchema.pagesOf(group)
    val page = pages.firstOrNull { it.id == pageId } ?: pages.first()
    val searching = query.isNotBlank()

    val colors = FoliaTheme.colors
    val windowShape = RoundedCornerShape(FoliaControl.windowRadius)
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val anchors = remember { mutableStateMapOf<String, Int>() }
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp

    val tabs = remember(page.id) { sectionsOf(page.id) }
    val activeSection by remember(tabs.size) {
        derivedStateOf {
            val top = scrollState.value + 1
            anchors.entries.filter { it.value <= top }.maxByOrNull { it.value }?.key
                ?: tabs.firstOrNull()?.first
        }
    }

    val overlayColor = if (colors.isDark) {
        Color.Black.copy(alpha = 0.5f)
    } else {
        Color.Black.copy(alpha = 0.32f)
    }
    val onSelectPage: (String, SettingsPage) -> Unit = { pickedGroup, pickedPage ->
        groupIndex = navGroups.indexOf(pickedGroup).coerceAtLeast(0)
        pageId = pickedPage.id
        query = ""
        scope.launch { scrollState.scrollTo(0) }
        drawerOpen = false
    }

    // 抽屉开着时返回键先收抽屉；否则先关设置：底下的主界面也活着（可能是 Collection / Lattice，
    // 它们各自注册了 BackHandler），这里必须显式接管，否则返回会退到底层那一屏。
    BackHandler(enabled = drawerOpen) { drawerOpen = false }
    BackHandler(enabled = !drawerOpen, onBack = onBack)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(overlayColor),
    ) {
        // 遮罩自身可点关闭（SettingsModal.tsx `handleBackdropClose`）：
        // 单独铺一层，窗口再用 pointerInput 吞掉自己的点击，避免点内容误关。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onBack() } },
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (configuration.screenWidthDp >= 640) 20.dp else FoliaControl.overlayPaddingH,
                    vertical = if (configuration.screenWidthDp >= 640) 48.dp else FoliaControl.overlayPaddingV,
                ),
            contentAlignment = Alignment.Center,
        ) {
            // 上游 isWideSettingsLayout = (min-width: 768px)；安卓横屏常见 600–760dp，
            // 横屏 ≥600dp 一并进双栏，避免窄长的内容列与顶栏抽屉。
            val wide = maxWidth >= 768.dp || (landscape && maxWidth >= 600.dp)
            val windowWidth = if (wide) minOf(maxWidth, FoliaControl.windowMaxWidth) else maxWidth
            val windowHeight = maxHeight * if (wide) 0.86f else FoliaControl.windowHeightFraction
            val contentPaddingH = if (wide) 32.dp else FoliaControl.contentPaddingH
            val contentPaddingBottom = if (wide) 64.dp else FoliaControl.contentPaddingBottom

            Box(
                modifier = Modifier
                    .width(windowWidth)
                    .height(windowHeight)
                    .clip(windowShape)
                    .background(colors.window)
                    .border(FoliaControl.hairline, colors.line2, windowShape)
                    // 窗口自身吃掉点击，别让冒泡到遮罩层把设置关掉。
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                if (wide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        SettingsSideList(
                            groups = navGroups,
                            pagesOf = SettingsSchema::pagesOf,
                            activeId = when {
                                searching -> null
                                page.id == "help" -> "help"
                                else -> page.id
                            },
                            query = query,
                            onQueryChange = { query = it },
                            onSelectPage = onSelectPage,
                            onSelectHelp = {
                                groupIndex = navGroups.lastIndex
                                pageId = "help"
                                query = ""
                                scope.launch { scrollState.scrollTo(0) }
                            },
                            showSearch = true,
                            modifier = Modifier
                                .width(FoliaControl.windowSideWidth)
                                .fillMaxHeight(),
                        )
                        // 上游 `border-r border-[var(--st-line)]`
                        Box(
                            modifier = Modifier
                                .width(FoliaControl.hairline)
                                .fillMaxHeight()
                                .background(colors.line),
                        )
                        SettingsMainPane(
                            title = if (searching) "搜索" else page.title,
                            summary = if (searching) searchSummary(query) else null,
                            tabs = if (searching) emptyList() else tabs,
                            activeSection = activeSection,
                            onSelectSection = { id ->
                                anchors[id]?.let { y -> scope.launch { scrollState.animateScrollTo(y) } }
                            },
                            showClose = true,
                            onClose = onBack,
                            contentPaddingH = contentPaddingH,
                            contentPaddingBottom = contentPaddingBottom,
                            scrollState = scrollState,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            SettingsContent(
                                page = page,
                                query = query,
                                values = values,
                                settingsViewModel = settingsViewModel,
                                viewModel = viewModel,
                                deviceViewModel = deviceViewModel,
                                playerViewModel = playerViewModel,
                                onOpenThemePark = onOpenThemePark,
                                anchors = anchors,
                                scope = scope,
                                scrollState = scrollState,
                                onOpenSearchHit = { hit ->
                                    groupIndex = navGroups.indexOf(hit.group).coerceAtLeast(0)
                                    pageId = hit.id
                                    query = ""
                                    scope.launch { scrollState.scrollTo(0) }
                                },
                            )
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(Modifier.ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.SETTINGS_SEARCH)) {
                            SettingsTopBar(
                                query = query,
                                onQueryChange = { query = it },
                                onMenu = { drawerOpen = true },
                                onClose = onBack,
                            )
                        }
                        SettingsMainPane(
                            title = if (searching) "搜索" else page.title,
                            summary = if (searching) searchSummary(query) else null,
                            tabs = if (searching) emptyList() else tabs,
                            activeSection = activeSection,
                            onSelectSection = { id ->
                                anchors[id]?.let { y -> scope.launch { scrollState.animateScrollTo(y) } }
                            },
                            showClose = false,
                            onClose = onBack,
                            contentPaddingH = contentPaddingH,
                            contentPaddingBottom = contentPaddingBottom,
                            scrollState = scrollState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) {
                            SettingsContent(
                                page = page,
                                query = query,
                                values = values,
                                settingsViewModel = settingsViewModel,
                                viewModel = viewModel,
                                deviceViewModel = deviceViewModel,
                                playerViewModel = playerViewModel,
                                onOpenThemePark = onOpenThemePark,
                                anchors = anchors,
                                scope = scope,
                                scrollState = scrollState,
                                onOpenSearchHit = { hit ->
                                    groupIndex = navGroups.indexOf(hit.group).coerceAtLeast(0)
                                    pageId = hit.id
                                    query = ""
                                    scope.launch { scrollState.scrollTo(0) }
                                },
                            )
                        }
                    }
                    SettingsDrawer(
                        visible = drawerOpen,
                        groups = navGroups,
                        pagesOf = SettingsSchema::pagesOf,
                        activeId = when {
                            searching -> null
                            page.id == "help" -> "help"
                            else -> page.id
                        },
                        onSelectPage = onSelectPage,
                        onSelectHelp = {
                            groupIndex = navGroups.lastIndex
                            pageId = "help"
                            query = ""
                            scope.launch { scrollState.scrollTo(0) }
                            drawerOpen = false
                        },
                        onDismiss = { drawerOpen = false },
                    )
                }
            }
        }
    }
}

/** 搜索命中数摘要（上游 PageHeader 的 `summary`）。 */
private fun searchSummary(query: String): String {
    val count = SettingsSchema.pages.sumOf { p ->
        p.specs.count {
            it.title.contains(query, ignoreCase = true) || it.subtitle?.contains(query, ignoreCase = true) == true
        }
    }
    return if (count > 0) "找到 $count 项" else "没有匹配的设置项"
}

/** 右半区（页头 + 滚动内容），宽档与紧凑档共用同一套。 */
@Composable
private fun SettingsMainPane(
    title: String,
    summary: String?,
    tabs: List<Pair<String, String>>,
    activeSection: String?,
    onSelectSection: (String) -> Unit,
    showClose: Boolean,
    onClose: () -> Unit,
    contentPaddingH: Dp,
    contentPaddingBottom: Dp,
    scrollState: androidx.compose.foundation.ScrollState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier) {
        SettingsPageHeader(
            title = title,
            summary = summary,
            tabs = tabs,
            activeId = activeSection,
            onSelect = onSelectSection,
            showClose = showClose,
            onClose = onClose,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.SETTINGS_CONTENT)
                .verticalScroll(scrollState)
                .padding(horizontal = contentPaddingH)
                .padding(bottom = contentPaddingBottom),
        ) {
            content()
        }
    }
}

/** 具体设置页内容分发（两档共用，避免横竖屏两套实现漂移）。 */
@Composable
private fun SettingsContent(
    page: SettingsPage,
    query: String,
    values: Map<String, String>,
    settingsViewModel: SettingsViewModel,
    viewModel: ThemeViewModel,
    deviceViewModel: DeviceProfileViewModel,
    playerViewModel: dev.folia.player.ui.PlayerViewModel,
    onOpenThemePark: () -> Unit,
    anchors: SnapshotStateMap<String, Int>,
    scope: kotlinx.coroutines.CoroutineScope,
    scrollState: androidx.compose.foundation.ScrollState,
    onOpenSearchHit: (SettingsPage) -> Unit,
) {
    if (query.isNotBlank()) {
        SearchResults(query = query, onOpen = onOpenSearchHit)
        return
    }
    when (page.id) {
        "appearance" -> {
            val onThemeSetting: (String, String) -> Unit = { key, value ->
                settingsViewModel.set(key, value)
                when (key) {
                    "prefer_custom_theme" -> if (value == "true") {
                        settingsViewModel.set("auto_switch_song_theme", "false")
                        settingsViewModel.set("auto_generate_song_theme", "false")
                        viewModel.selectSource(dev.folia.domain.model.ThemeSource.CUSTOM)
                    }
                    "auto_switch_song_theme" -> if (value == "false") {
                        settingsViewModel.set("auto_generate_song_theme", "false")
                    } else {
                        settingsViewModel.set("prefer_custom_theme", "false")
                    }
                    "auto_generate_song_theme" -> if (value == "true") {
                        settingsViewModel.set("auto_switch_song_theme", "true")
                        settingsViewModel.set("prefer_custom_theme", "false")
                    }
                }
            }
            SectionAnchor("color", anchors) {
                AppearanceThemeSection(
                    viewModel = viewModel,
                    onOpenThemePark = onOpenThemePark,
                    first = true,
                )
            }
            SectionAnchor("device", anchors) {
                AppearanceDeviceSection(deviceViewModel = deviceViewModel)
            }
            SpecList(page, values, onThemeSetting)
        }

        "home" -> {
            HomeAndPlaylistPage()
            SpecList(page, values, settingsViewModel::set, firstGroup = false)
        }

        "controlbar" -> {
            PlayerControlLayoutSection(
                settings = values,
                onSet = settingsViewModel::set,
            )
        }

        "integration" -> {
            dev.folia.player.ui.account.NavidromeSettingsSection(
                accountViewModel = hiltViewModel(),
                first = true,
            )
            IntegrationUnavailable()
        }

        "developer" -> {
            SpecList(page, values, settingsViewModel::set, firstGroup = true)
            CrashLogSection()
            RunLogSection()
        }

        "storage" -> {
            SpecList(page, values, settingsViewModel::set, firstGroup = true)
            val scanning by playerViewModel.scanning.collectAsStateWithLifecycle()
            val lastScanAt by playerViewModel.lastScanAt.collectAsStateWithLifecycle()
            StorageExtras(
                values = values,
                onSetAll = settingsViewModel::setAll,
                lastScanAt = lastScanAt,
                scanning = scanning,
                onRescan = playerViewModel::refreshLibrary,
            )
        }

        "lyrics" -> {
            SpecList(page, values, settingsViewModel::set, firstGroup = true)
        }

        "lx-sources" -> LxSourceSettings()

        "help" -> dev.folia.player.ui.settings.help.HelpPage()

        else -> SpecList(
            page,
            values,
            settingsViewModel::set,
            firstGroup = true,
        )
    }
}

/** 页内分组（tab）定义：只有真实存在多个分组的页面才有。 */
private fun sectionsOf(pageId: String): List<Pair<String, String>> = when (pageId) {
    // 文案取自 AppearancePage 里两个 FoliaSettingsGroup 的 title
    "appearance" -> listOf("color" to "颜色主题", "device" to "设备与方向")
    else -> emptyList()
}

/** 紧凑档顶栏（SettingsCompactNav.tsx:102-132）。 */
@Composable
private fun SettingsTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onMenu: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = FoliaControl.topBarHeight)
            .background(colors.side)
            .padding(
                horizontal = FoliaControl.topBarPaddingH,
                vertical = FoliaControl.topBarPaddingV,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
    ) {
        SettingsBarButton(icon = FoliaIcons.Menu, description = "设置分类", onClick = onMenu)
        SettingsSearchField(
            query = query,
            onQueryChange = onQueryChange,
            modifier = Modifier.weight(1f),
        )
        SettingsBarButton(icon = FoliaIcons.Close, description = "关闭设置", onClick = onClose)
    }
}

/** 顶栏 32dp 图标按钮（`h-8 w-8 rounded-lg`，图标 16）。 */
@Composable
private fun SettingsBarButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .size(FoliaControl.topBarButton)
            .clip(RoundedCornerShape(FoliaControl.topBarButtonRadius))
            .foliaClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = colors.textSecondary,
            modifier = Modifier.size(FoliaControl.topBarIcon),
        )
    }
}

/** 搜索框（SettingsSearchField.tsx:40）：32dp 高、8dp 圆角、`fill` 底、13sp。 */
@Composable
private fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier
            .height(FoliaControl.searchFieldHeight)
            .clip(RoundedCornerShape(FoliaControl.searchFieldRadius))
            .background(colors.fill)
            .padding(horizontal = FoliaControl.searchFieldPaddingH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
    ) {
        Icon(
            imageVector = FoliaIcons.Search,
            contentDescription = null,
            tint = colors.textTertiary,
            modifier = Modifier.size(FoliaControl.searchIcon),
        )
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = "搜索设置",
                    color = colors.textTertiary,
                    fontSize = FoliaType.tab,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = colors.primary, fontSize = FoliaType.tab),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(FoliaControl.topBarIcon)
                    .foliaClickable { onQueryChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = FoliaIcons.Close,
                    contentDescription = "清除搜索",
                    tint = colors.textTertiary,
                    modifier = Modifier.size(FoliaControl.searchIcon),
                )
            }
        }
    }
}

/** 页头（PageHeader.tsx:36-37）：大标题 20sp/600/32，宽档自带关闭键，有 tab 时由 tab 收边。 */
@Composable
private fun SettingsPageHeader(
    title: String,
    summary: String?,
    tabs: List<Pair<String, String>>,
    activeId: String?,
    onSelect: (String) -> Unit,
    showClose: Boolean,
    onClose: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = FoliaControl.pageHeaderPaddingStart,
                    end = FoliaControl.pageHeaderPaddingEnd,
                    top = FoliaControl.pageHeaderPaddingTop,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = colors.primary,
                    fontSize = FoliaType.headline,
                    lineHeight = FoliaType.headlineLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (summary != null) {
                    Text(
                        text = summary,
                        color = colors.textSecondary,
                        fontSize = FoliaType.hint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (showClose) {
                SettingsBarButton(icon = FoliaIcons.Close, description = "关闭设置", onClick = onClose)
            }
        }
        if (tabs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = FoliaSpacing.md)
                    .height(FoliaControl.hairline)
                    .background(colors.line),
            )
        } else {
            FoliaSettingsTabs(
                tabs = tabs,
                activeId = activeId,
                onSelect = onSelect,
                modifier = Modifier.padding(
                    start = FoliaControl.pageHeaderPaddingStart,
                    end = FoliaControl.pageHeaderPaddingEnd,
                    top = FoliaSpacing.xs,
                ),
            )
        }
    }
}

/**
 * 紧凑档抽屉侧栏（SettingsCompactNav.tsx:159 + SettingsSideList.tsx）：
 * 248dp 宽（最宽 82%）、`--st-side` 底、左滑入；抽屉不画搜索框（顶栏已有）。
 */
@Composable
private fun SettingsDrawer(
    visible: Boolean,
    groups: List<String>,
    pagesOf: (String) -> List<SettingsPage>,
    activeId: String?,
    onSelectPage: (String, SettingsPage) -> Unit,
    onSelectHelp: () -> Unit,
    onDismiss: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val drawerWidth = minOf(maxWidth * FoliaControl.drawerMaxWidthFraction, FoliaControl.drawerWidth)
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(FoliaMotion.unfoldMs)),
            exit = fadeOut(tween(FoliaMotion.unfoldMs)),
        ) {
            val colors = FoliaTheme.colors
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (colors.isDark) 0.5f else 0.3f))
                    .foliaTap(onClick = onDismiss),
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(tween(FoliaMotion.unfoldMs)) { -it },
            exit = slideOutHorizontally(tween(FoliaMotion.unfoldMs)) { -it },
        ) {
            SettingsSideList(
                groups = groups,
                pagesOf = pagesOf,
                activeId = activeId,
                query = "",
                onQueryChange = {},
                onSelectPage = onSelectPage,
                onSelectHelp = onSelectHelp,
                showSearch = false,
                modifier = Modifier
                    .width(drawerWidth)
                    .fillMaxHeight(),
            )
        }
    }
}

/**
 * 侧栏列表本体（SettingsSideList.tsx:26-77）：宽档常驻（含搜索框与右边框），紧凑档进抽屉（无搜索框）。
 * 图标 16dp + 文字 13sp 单行省略，选中 `fill2` 底；帮助固定在底部。
 */
@Composable
private fun SettingsSideList(
    groups: List<String>,
    pagesOf: (String) -> List<SettingsPage>,
    activeId: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelectPage: (String, SettingsPage) -> Unit,
    onSelectHelp: () -> Unit,
    showSearch: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(
        modifier = modifier
            .background(colors.side)
            .padding(
                start = FoliaControl.sidePaddingH,
                end = FoliaControl.sidePaddingH,
                top = FoliaControl.sidePaddingTop,
                bottom = FoliaControl.sidePaddingBottom,
            ),
    ) {
        if (showSearch) {
            Box(Modifier.ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.SETTINGS_SEARCH)) {
                SettingsSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            groups.forEach { groupName ->
                Text(
                    text = groupName,
                    color = colors.textTertiary,
                    fontSize = FoliaType.sideGroupLabel,
                    lineHeight = FoliaType.sideGroupLabelLineHeight,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = FoliaControl.sideItemPaddingH,
                            end = FoliaControl.sideItemPaddingH,
                            top = FoliaControl.sideGroupLabelPaddingTop,
                            bottom = FoliaControl.sideGroupLabelPaddingBottom,
                        ),
                )
                pagesOf(groupName).forEach { p ->
                    SideItem(
                        icon = iconForPage(p.id),
                        label = p.title,
                        active = activeId == p.id,
                        onClick = { onSelectPage(groupName, p) },
                    )
                }
            }
        }
        // 上游 `mt-auto pt-3`：帮助固定在侧栏最下方，不随分类滚动。
        SideItem(
            icon = FoliaIcons.Help,
            label = "帮助",
            active = activeId == "help",
            onClick = onSelectHelp,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/** 侧栏分类项（`h-8 rounded-lg px-2.5 gap-2.5 text-[13px]`）。 */
@Composable
private fun SideItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(FoliaControl.sideItemHeight)
            .clip(RoundedCornerShape(FoliaControl.sideItemRadius))
            .background(if (active) colors.fill2 else Color.Transparent)
            .foliaTap(onClick = onClick)
            .padding(horizontal = FoliaControl.sideItemPaddingH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FoliaControl.iconLabelGap),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = (if (active) colors.primary else colors.textSecondary).copy(alpha = if (active) 1f else 0.7f),
            modifier = Modifier.size(FoliaControl.topBarIcon),
        )
        Text(
            text = label,
            color = if (active) colors.primary else colors.textSecondary,
            fontSize = FoliaType.sideItem,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 与上游 settingsNavModel.ts 的分类图标逐项对应（复用 FoliaIcons 的 Lucide 图标）。 */
private fun iconForPage(id: String): androidx.compose.ui.graphics.vector.ImageVector = when (id) {
    "appearance" -> FoliaIcons.Contrast
    "player" -> FoliaIcons.MonitorPlay
    "home" -> FoliaIcons.GridView
    "graphics" -> FoliaIcons.Bolt
    "controlbar" -> FoliaIcons.Tune
    "playback" -> FoliaIcons.PlayArrow
    "lyrics" -> FoliaIcons.Subtitles
    "integration" -> FoliaIcons.Plug
    "lx-sources" -> FoliaIcons.LibraryMusic
    "general" -> FoliaIcons.Settings
    "interaction" -> FoliaIcons.Bolt
    "storage" -> FoliaIcons.StyleDiorama
    "mods" -> FoliaIcons.StyleDiorama
    "developer" -> FoliaIcons.ChartBar
    else -> FoliaIcons.Settings
}

/** 锚点注册：把分组在滚动内容里的 y 记下来，供 tab 点击定位。 */
@Composable
private fun SectionAnchor(
    id: String,
    anchors: SnapshotStateMap<String, Int>,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                anchors[id] = coordinates.positionInParent().y.toInt()
            },
    ) {
        content()
    }
}

/** 搜索结果（对应 sonnet 搜索命中列表）：标题 + 所属页面。 */
@Composable
private fun SearchResults(
    query: String,
    onOpen: (SettingsPage) -> Unit,
) {
    val colors = FoliaTheme.colors
    data class Hit(val page: SettingsPage, val title: String, val subtitle: String, val unavailable: String?)
    val hits = remember(query) {
        SettingsSchema.pages.mapNotNull { p ->
            val matched = p.specs.firstOrNull {
                it.title.contains(query, ignoreCase = true) ||
                    it.subtitle?.contains(query, ignoreCase = true) == true
            }
            val keywords = SettingsSchema.pageSearchKeywords[p.id].orEmpty()
            val pageMatched = p.title.contains(query, ignoreCase = true) ||
                keywords.split(' ').any { it.isNotBlank() && it.contains(query, ignoreCase = true) }
            when {
                matched != null -> Hit(
                    page = p,
                    title = matched.title,
                    subtitle = if (matched.unavailable != null) {
                        "${p.group} / ${p.title} · 本端不适用：${matched.unavailable}"
                    } else {
                        "${p.group} / ${p.title}"
                    },
                    unavailable = matched.unavailable,
                )
                pageMatched -> Hit(
                    page = p,
                    title = p.title,
                    subtitle = "${p.group} / ${p.title}",
                    unavailable = null,
                )
                else -> null
            }
        }
    }
    FoliaSettingsGroup(bare = true, first = true) {
        if (hits.isEmpty()) {
            FoliaSettingRow(title = "没有匹配的设置项", first = true)
        } else {
            hits.forEachIndexed { index, hit ->
                FoliaSettingRow(
                    title = hit.title,
                    // 不适用项也进搜索（用户会来找它），但要当场说清"打开也调不了"。
                    subtitle = hit.subtitle,
                    first = index == 0,
                    onClick = { onOpen(hit.page) },
                ) {
                    Text(
                        text = if (hit.unavailable != null) "不适用" else "打开",
                        color = colors.textSecondary,
                        fontSize = FoliaType.hint,
                    )
                }
            }
        }
    }
}

/** 外观页 · 颜色主题（沿用 ThemeViewModel）。 */
@Composable
private fun AppearanceThemeSection(
    viewModel: ThemeViewModel,
    onOpenThemePark: () -> Unit,
    first: Boolean,
) {
    val colors = FoliaTheme.colors
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val source by viewModel.activeSource.collectAsStateWithLifecycle()
    val customTheme by viewModel.customTheme.collectAsStateWithLifecycle()
    val generatedTheme by viewModel.generatedTheme.collectAsStateWithLifecycle()
    val generation by viewModel.generation.collectAsStateWithLifecycle()
    FoliaSettingsGroup(title = "颜色主题", first = first) {
        FoliaSettingBlock(
            title = "主题模式",
            subtitle = "只改颜色与明暗，不改资料库界面的画法",
            first = true,
        ) {
            FoliaSegmented(
                options = ThemeMode.entries,
                selected = mode,
                onSelect = viewModel::setMode,
                label = { themeModeLabel(it) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        FoliaSettingBlock(
            title = "主题来源",
            subtitle = when (source) {
                dev.folia.domain.model.ThemeSource.DEFAULT -> "使用内置的午夜墨染 / 日光素白"
                dev.folia.domain.model.ThemeSource.SONG -> "使用按歌曲生成的封面取色主题：${
                    generatedTheme?.let { "${it.light.name} / ${it.dark.name}" } ?: "未生成"
                }"
                dev.folia.domain.model.ThemeSource.CUSTOM -> "使用自定义主题：${
                    customTheme?.let { "${it.light.name} / ${it.dark.name}" } ?: "未设置"
                }"
            },
        ) {
            FoliaSegmented(
                options = listOf(
                    dev.folia.domain.model.ThemeSource.DEFAULT,
                    dev.folia.domain.model.ThemeSource.SONG,
                    dev.folia.domain.model.ThemeSource.CUSTOM,
                ),
                selected = source,
                onSelect = viewModel::selectSource,
                label = { value ->
                    when (value) {
                        dev.folia.domain.model.ThemeSource.DEFAULT -> "默认"
                        dev.folia.domain.model.ThemeSource.SONG -> "歌曲"
                        dev.folia.domain.model.ThemeSource.CUSTOM -> "自定义"
                    }
                },
                optionEnabled = { value ->
                    when (value) {
                        dev.folia.domain.model.ThemeSource.SONG -> generatedTheme != null
                        dev.folia.domain.model.ThemeSource.CUSTOM -> customTheme != null
                        else -> true
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        FoliaSettingBlock(
            title = "主题乐园",
            subtitle = "可视化编辑亮/暗双主题：配色、信息与词色/图标；自动主题按歌曲使用封面取色",
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FoliaTextButton(
                    text = "打开主题乐园",
                    onClick = onOpenThemePark,
                    color = colors.onAccent,
                    container = colors.accent,
                    horizontalPadding = 14.dp,
                    verticalPadding = 7.dp,
                )
                FoliaTextButton(
                    text = if (generation.generating) "生成中…" else "生成封面取色主题",
                    onClick = viewModel::generateCurrentSongTheme,
                    enabled = !generation.generating,
                    color = colors.primary,
                    container = colors.fill,
                    horizontalPadding = 12.dp,
                    verticalPadding = 7.dp,
                )
            }
            val message = generation.error ?: generation.message
            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    color = if (generation.error != null) colors.error else colors.textSecondary,
                    fontSize = FoliaType.hint,
                    modifier = Modifier.padding(top = FoliaSpacing.xs),
                )
            }
        }
        if (viewModel.generatedTheme.value != null || viewModel.customTheme.value != null) {
            FoliaSettingRow(
                title = "重置主题",
                subtitle = "清空生成的主题并回到内置默认主题（自定义主题保留）",
                sub = true,
            ) {
                FoliaTextButton(
                    text = "重置",
                    onClick = viewModel::resetTheme,
                    color = colors.textSecondary,
                    container = colors.fill,
                    horizontalPadding = 12.dp,
                    verticalPadding = 6.dp,
                )
            }
        }
    }
}

/** 外观页 · 设备与方向（契约 22 号）。 */
@Composable
private fun AppearanceDeviceSection(deviceViewModel: DeviceProfileViewModel) {
    val profile by deviceViewModel.profile.collectAsStateWithLifecycle()
    val config = LocalConfiguration.current
    val shortSideDp = minOf(config.screenWidthDp, config.screenHeightDp).toFloat()
    val resolvedType = profile.resolvedType(shortSideDp)
    val resolvedScale = profile.resolvedUiScale(resolvedType)

    FoliaSettingsGroup(title = "设备与方向") {
        FoliaSettingBlock(
            title = "设备类型",
            subtitle = "自动：短边 ≤ ${AndroidLayout.SHORT_SIDE_PHONE_MAX_DP.toInt()}dp 判为手机",
            first = true,
        ) {
            FoliaSegmented(
                options = listOf<DeviceType?>(null, DeviceType.PHONE, DeviceType.TABLET),
                selected = profile.deviceType,
                onSelect = deviceViewModel::setDeviceType,
                label = { type ->
                    when (type) {
                        null -> "自动"
                        DeviceType.PHONE -> "手机"
                        DeviceType.TABLET -> "平板"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        FoliaSettingBlock(
            title = "界面缩放",
            subtitle = "当前生效 $resolvedScale%（横屏手机自动收 ${AndroidLayout.UI_SCALE_COMPACT_OFFSET}%）",
        ) {
            FoliaSlider(
                value = resolvedScale.toFloat(),
                onValueChange = { deviceViewModel.setUiScale(it.toInt()) },
                valueRange = AndroidLayout.UI_SCALE_MIN.toFloat()..AndroidLayout.UI_SCALE_MAX.toFloat(),
                steps = (AndroidLayout.UI_SCALE_MAX - AndroidLayout.UI_SCALE_MIN) / AndroidLayout.UI_SCALE_STEP - 1,
            )
        }
        FoliaSettingBlock(
            title = "方向",
            subtitle = "跟随系统时由系统的自动旋转开关决定；横屏手机进入紧凑档",
        ) {
            FoliaSegmented(
                options = Orientation.entries,
                selected = profile.orientation,
                onSelect = deviceViewModel::setOrientation,
                label = {
                    when (it) {
                        Orientation.AUTO -> "跟随系统"
                        Orientation.PORTRAIT -> "竖屏"
                        Orientation.LANDSCAPE -> "横屏"
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 通用渲染：按注册表把每一项画成对应控件，值直连 DataStore。
 *
 * [SettingsPage.folds] 里的项从平铺列表摘出来，页尾各成一张折叠卡（对应 sonnet `FoldedGroup`）；
 * 折叠组内的行一律 `first = false`，由行自己画顶部 hairline。
 */
@Composable
private fun SpecList(
    page: SettingsPage,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    firstGroup: Boolean = false,
) {
    val visible = page.specs.filter { it.visible(values) && it.id !in SettingsSchema.customRenderedSpecIds }
    // 本端生效的项照常铺；不能生效的收进页底折叠组（见 SettingSpec.unavailable 的说明）。
    val active = visible.filter { it.unavailable == null }
    val blocked = visible.filter { it.unavailable != null }
    val foldedIds = page.folds.flatMap { it.ids }.toSet()
    FoliaSettingsGroup(bare = true, first = firstGroup) {
        active.filterNot { it.id in foldedIds }.forEachIndexed { index, spec ->
            SpecItem(spec, values, onChange, first = index == 0)
        }
    }
    page.folds.forEach { fold ->
        val items = fold.ids.mapNotNull { id -> active.firstOrNull { it.id == id } }
        if (items.isEmpty()) return@forEach
        FoliaFoldedGroup(title = fold.title) {
            items.forEach { spec -> SpecItem(spec, values, onChange, first = false) }
        }
    }
    if (blocked.isNotEmpty()) {
        FoliaFoldedGroup(title = "本端不适用 ${blocked.size} 项") {
            blocked.forEachIndexed { index, spec ->
                UnavailableItem(spec, first = index == 0)
            }
        }
    }
}

/**
 * 「本端不适用」行：**不画开关**，只写标题与原因。
 *
 * 这些项来自 sonnet 的设置表，但本端没有对应能力（歌词层、舞台、引擎交叉淡化…）。
 * 画一个能拨却不改变任何东西的开关是假控件；直接删掉又会让用户找不到。
 * 所以收进折叠组并逐条说明——点开能看到"为什么"，关着时不占页面注意力。
 */
/**
 * 集成页里 sonnet 有、本端没有的五组（2026-12-05 登记）。
 *
 * 与设置项的「本端不适用」同一处理方式：不画能拨的开关，逐条写明缺什么。
 * 将来接上同步 / 舞台 / 歌词层，删掉对应一行即可。
 */
@Composable
private fun IntegrationUnavailable() {
    val colors = FoliaTheme.colors
    val rows = listOf(
        "同步服务器" to "本端没有同步服务端，也没有跨设备同步协议；曲库与设置只留在本机",
        "舞台模式（OBS / 直播）" to "没有 OBS 浏览器源与直播图层，舞台模式无处输出",
        "Discord 状态" to "桌面应用专有的 Rich Presence，安卓端没有",
        "歌词接口 / 系统歌词" to "本端未实现歌词渲染层，Lyricon 与 ColorOS 锁屏歌词没有数据源",
        "背景与字体市场" to "本端没有内容商店，字体与背景随主题包分发",
    )
    FoliaFoldedGroup(title = "本端不适用 ${rows.size} 项") {
        rows.forEachIndexed { index, (title, reason) ->
            FoliaSettingRow(
                title = title,
                subtitle = reason,
                enabled = false,
                first = index == 0,
                trailing = {
                    Text("不适用", color = colors.textTertiary, fontSize = FoliaType.tag)
                },
            )
        }
    }
}

@Composable
private fun UnavailableItem(spec: SettingSpec, first: Boolean) {
    val colors = FoliaTheme.colors
    FoliaSettingRow(
        title = spec.title,
        subtitle = spec.unavailable,
        enabled = false,
        first = first,
        trailing = {
            Text(
                text = "不适用",
                color = colors.textTertiary,
                fontSize = FoliaType.tag,
            )
        },
    )
}

@Composable
private fun SpecItem(
    spec: SettingSpec,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    first: Boolean,
) {
    when (spec.kind) {
        SettingKind.TOGGLE -> ToggleItem(spec, values, onChange, first = first)
        SettingKind.SEGMENTED -> SegmentedItem(spec, values, onChange, first = first)
        SettingKind.SLIDER -> SliderItem(spec, values, onChange, first = first)
        SettingKind.SELECT -> SelectItem(spec, values, onChange, first = first)
        SettingKind.PICTURE -> PictureItem(spec, values, onChange, first = first)
        SettingKind.COLOR -> ColorItem(spec, values, onChange, first = first)
        SettingKind.ACTION -> ActionItem(spec, onChange, first = first)
    }
}

@Composable
private fun ActionItem(
    spec: SettingSpec,
    onChange: (String, String) -> Unit,
    first: Boolean,
) {
    val colors = FoliaTheme.colors
    FoliaSettingRow(
        title = spec.title,
        subtitle = spec.subtitle,
        first = first,
        onClick = { onChange(spec.id, "run") },
    ) {
        Text("打开", color = colors.accent, fontSize = FoliaType.tag)
    }
}

private fun valueOf(spec: SettingSpec, values: Map<String, String>): String =
    values[spec.id] ?: spec.default

@Composable
private fun ToggleItem(
    spec: SettingSpec,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    first: Boolean,
) {
    val checked = valueOf(spec, values).toBoolean()
    FoliaSettingRow(title = spec.title, subtitle = spec.subtitle, first = first) {
        FoliaToggle(checked = checked, onCheckedChange = { onChange(spec.id, it.toString()) })
    }
}

@Composable
private fun SegmentedItem(
    spec: SettingSpec,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    first: Boolean,
) {
    val current = valueOf(spec, values)
    FoliaSettingBlock(title = spec.title, subtitle = spec.subtitle, first = first) {
        FoliaSegmented(
            options = spec.options,
            selected = spec.options.firstOrNull { it.value == current } ?: spec.options.first(),
            onSelect = { onChange(spec.id, it.value) },
            label = { it.label },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SliderItem(
    spec: SettingSpec,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    first: Boolean,
) {
    val current = valueOf(spec, values).toFloatOrNull() ?: spec.min
    val shown = if (spec.step >= 1f) current.toInt().toString() else "%.2f".format(current)
    FoliaSettingBlock(title = spec.title, subtitle = spec.subtitle, first = first) {
        Text(
            text = "$shown${spec.unit}",
            color = FoliaTheme.colors.textSecondary,
            fontSize = FoliaType.hint,
        )
        Spacer(Modifier.height(FoliaSpacing.xs))
        FoliaSlider(
            value = current,
            onValueChange = { onChange(spec.id, it.toString()) },
            valueRange = spec.min..spec.max,
            steps = if (spec.step > 0f) (((spec.max - spec.min) / spec.step).toInt() - 1).coerceAtLeast(0) else 0,
        )
    }
}

@Composable
private fun SelectItem(
    spec: SettingSpec,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    first: Boolean,
) {
    val current = valueOf(spec, values)
    FoliaSettingRow(title = spec.title, subtitle = spec.subtitle, first = first) {
        FoliaSelect(
            value = current,
            options = spec.options.map { FoliaSelectOption(it.value, it.label) },
            onSelect = { onChange(spec.id, it) },
        )
    }
}

@Composable
private fun ColorItem(
    spec: SettingSpec,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    first: Boolean,
) {
    val current = valueOf(spec, values)
    FoliaSettingBlock(title = spec.title, subtitle = spec.subtitle, first = first) {
        FoliaColorPicker(
            value = current,
            onChange = { onChange(spec.id, it) },
            swatches = COLOR_SWATCHES,
            areaHeight = 128.dp,
        )
    }
}

/** 取色器的推荐色：暗底、纯色与几个常用强调色（对应 ColorField 的 `swatches`）。 */
private val COLOR_SWATCHES = listOf(
    "#161419", "#000000", "#ffffff", "#ef4444", "#f59e0b", "#22c55e",
    "#38bdf8", "#a855f7", "#e879f9", "#94a3b8",
)

@Composable
private fun PictureItem(
    spec: SettingSpec,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    first: Boolean,
) {
    val current = valueOf(spec, values)
    FoliaSettingBlock(title = spec.title, subtitle = spec.subtitle, first = first) {
        FoliaPictureChoice(
            options = spec.options,
            selected = spec.options.firstOrNull { it.value == current } ?: spec.options.first(),
            onSelect = { onChange(spec.id, it.value) },
            label = { it.label },
            columns = 4,
            modifier = Modifier.fillMaxWidth(),
            preview = { option ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(FoliaSpacing.xs)
                        .background(
                            color = swatchFor(option.value),
                            shape = RoundedCornerShape(FoliaRadius.sm),
                        ),
                )
            },
        )
    }
}

private fun swatchFor(value: String): Color = when (value) {
    "image", "card", "player", "lattice", "poster", "radio", "stay" -> Color(0xFF3F3F46)
    else -> Color(0xFF52525B)
}

private fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "跟随系统"
    ThemeMode.DARK -> "午夜墨染"
    ThemeMode.LIGHT -> "日光素白"
}

/**
 * 上次崩溃（诊断）。
 *
 * 只做展示与清除：堆栈由 [CrashLog] 在进程崩溃时写好，用户截图即可。
 * 不在这里做"一键上报"——没有服务器，也不该擅自外传。
 */
@Composable
private fun CrashLogSection() {
    val context = LocalContext.current
    var text by remember { mutableStateOf(CrashLog.read(context)) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val colors = FoliaTheme.colors

    // 完整堆栈往往超过一屏，截图会漏掉最下面那几帧；导出成文件发回来最省事。
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        feedback = runCatching {
            val body = CrashLog.read(context) ?: error("没有崩溃记录")
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(body.toByteArray(Charsets.UTF_8))
            } ?: error("无法打开目标文件")
            "已导出（${body.length} 字符）"
        }.getOrElse { "导出失败：${it.message ?: "未知错误"}" }
    }

    FoliaSettingsGroup(title = "诊断") {
        FoliaSettingBlock(
            title = "最近一次回到前台",
            subtitle = "排查「切到后台又自己弹回来」：这里记录那次启动是谁递进来的（action / flags / referrer）。",
            first = true,
        ) {
            Text(
                text = LaunchTrace.last,
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                lineHeight = FoliaType.tagLineHeight,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (LaunchTrace.lastGapMs < 0) {
                    "进程首次启动"
                } else {
                    "距上次退到后台 ${LaunchTrace.lastGapMs} 毫秒"
                },
                color = colors.textTertiary,
                fontSize = FoliaType.hint,
            )
        }

        FoliaSettingBlock(
            title = "上次崩溃",
            subtitle = "记录最近一次未捕获异常的堆栈（含崩溃前最后几步）；遇到闪退请导出这个文件。",
        ) {
            val current = text
            if (current == null) {
                Text(
                    text = "没有崩溃记录。",
                    color = colors.textTertiary,
                    fontSize = FoliaType.hint,
                )
            } else {
                Text(
                    text = current.take(1800),
                    color = colors.textSecondary,
                    fontSize = FoliaType.tag,
                    lineHeight = FoliaType.tagLineHeight,
                )
                Spacer(Modifier.height(FoliaSpacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
                    FoliaTextButton(
                        text = "导出为文件",
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                            exportLauncher.launch("folia-crash-$stamp.txt")
                        },
                        color = colors.onAccent,
                        container = colors.accent,
                    )
                    FoliaTextButton(
                        text = "清除记录",
                        onClick = {
                            CrashLog.clear(context)
                            text = null
                            feedback = null
                        },
                        color = colors.textSecondary,
                    )
                }
                feedback?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = colors.textTertiary, fontSize = FoliaType.tag)
                }
            }
        }
    }
}

/**
 * 运行日志（诊断）。
 *
 * 开关本身是 [SettingsSchema] 里的 `enable_run_log`，切换时由 [SettingsViewModel]
 * 立即同步给 [RunLog]；这里只负责导出：用系统文件选择器把内存里的日志写成 txt，
 * 用户存到下载目录后发回来即可，不需要 adb，也不需要把日志常驻在磁盘上。
 */
@Composable
private fun RunLogSection() {
    val context = LocalContext.current
    val colors = FoliaTheme.colors
    var feedback by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        feedback = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(RunLog.dump(context).toByteArray(Charsets.UTF_8))
            } ?: error("无法打开目标文件")
            "已导出（${RunLog.count()} 条）"
        }.getOrElse { "导出失败：${it.message ?: "未知错误"}" }
    }

    FoliaSettingsGroup(title = "运行日志") {
        FoliaSettingBlock(
            title = "导出为文件",
            subtitle = "先打开上方「运行日志」开关，复现问题后回到这里导出；文件是纯文本 txt，可直接发回。",
            first = true,
        ) {
            Text(
                text = if (RunLog.isEnabled) {
                    "当前已开启，内存中 ${RunLog.count()} 条（上限 800 条）。"
                } else {
                    "当前未开启，不占运行内存。"
                },
                color = colors.textSecondary,
                fontSize = FoliaType.hint,
                lineHeight = FoliaType.hintLineHeight,
            )
            Spacer(Modifier.height(FoliaSpacing.xs))
            Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
                FoliaTextButton(
                    text = "导出为文件",
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                        exportLauncher.launch("folia-run-log-$stamp.txt")
                    },
                    color = colors.onAccent,
                    container = colors.accent,
                )
                FoliaTextButton(
                    text = "清空日志",
                    onClick = {
                        RunLog.clear()
                        feedback = "已清空"
                    },
                    color = colors.textSecondary,
                )
            }
            feedback?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = colors.textTertiary, fontSize = FoliaType.tag)
            }
        }
    }
}
