package dev.folia.player.ui.settings

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.folia.domain.device.AndroidLayout
import dev.folia.domain.device.DeviceType
import dev.folia.domain.device.Orientation
import dev.folia.domain.model.ThemeMode
import dev.folia.player.integration.CrashLog
import dev.folia.player.ui.kit.FoliaChipRow
import dev.folia.player.ui.kit.FoliaPictureChoice
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSettingBlock
import dev.folia.player.ui.kit.FoliaSettingRow
import dev.folia.player.ui.kit.FoliaSettingsGroup
import dev.folia.player.ui.kit.FoliaSettingsTabs
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.screen.settings.HomeAndPlaylistPage
import dev.folia.player.ui.state.device.DeviceProfileViewModel
import dev.folia.player.ui.theme.FoliaControl
import dev.folia.player.ui.theme.FoliaMotion
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import kotlinx.coroutines.launch

/**
 * 设置页（复刻 sonnet `SettingsModal.tsx` 的紧凑档）。
 *
 * 骨架照 `SettingsModal.tsx:1146,1158,1212`：
 * - 遮罩 `fixed inset-0 z-[100]`（深 `rgba(0,0,0,.5)` / 浅 `.32`），`px-4 py-8` 居中；
 * - 窗口 `h-[90vh] w-full rounded-2xl` + `--st-win` 底 + `0 0 0 1px --st-line2` 描边；
 * - 顶栏（`SettingsCompactNav.tsx:102`）：☰ + 搜索框 + ×，`--st-side` 底 + 底部 1px 线；
 * - 页头（`PageHeader.tsx:36-37`）：大标题 `text-xl font-semibold leading-8`；
 * - 页内分组导航（`Tabs.tsx`）：accent 下划线 tab；
 * - 内容区 `px-4 pb-12`。
 *
 * 页内所有项来自 [SettingsSchema]，值落 DataStore（[SettingsViewModel]），无占位、无假控件。
 */
@Composable
fun SettingsScreen(
    viewModel: ThemeViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    deviceViewModel: DeviceProfileViewModel = hiltViewModel(),
) {
    val values by settingsViewModel.values.collectAsStateWithLifecycle()
    var groupIndex by rememberSaveable { mutableIntStateOf(0) }
    var pageId by rememberSaveable { mutableStateOf(SettingsSchema.pagesOf(SettingsSchema.groups[0]).first().id) }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val groups = SettingsSchema.groups
    val group = groups[groupIndex.coerceIn(groups.indices)]
    val pages = SettingsSchema.pagesOf(group)
    val page = pages.firstOrNull { it.id == pageId } ?: pages.first()

    val colors = FoliaTheme.colors
    val windowShape = RoundedCornerShape(FoliaControl.windowRadius)
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val anchors = remember { mutableStateMapOf<String, Int>() }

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

    // 返回键先关设置：底下的主界面也活着（可能是 Collection / Lattice，它们各自注册了
    // BackHandler），这里必须显式接管，否则返回会退到底层那一屏而不是关设置。
    BackHandler(onBack = onBack)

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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = FoliaControl.overlayPaddingH,
                    vertical = FoliaControl.overlayPaddingV,
                ),
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(FoliaControl.windowHeightFraction)
                    .clip(windowShape)
                    .background(colors.window)
                    .border(FoliaControl.hairline, colors.line2, windowShape)
                    // 窗口自身吃掉点击，别让冒泡到遮罩层把设置关掉。
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    SettingsTopBar(
                        query = query,
                        onQueryChange = { query = it },
                        onMenu = { drawerOpen = true },
                        onClose = onBack,
                    )

                    SettingsPageHeader(
                        title = if (query.isNotBlank()) "搜索" else page.title,
                        tabs = if (query.isNotBlank()) emptyList() else tabs,
                        activeId = activeSection,
                        onSelect = { id ->
                            anchors[id]?.let { y -> scope.launch { scrollState.animateScrollTo(y) } }
                        },
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .padding(horizontal = FoliaControl.contentPaddingH)
                            .padding(bottom = FoliaControl.contentPaddingBottom),
                    ) {
                        if (query.isNotBlank()) {
                            SearchResults(
                                query = query,
                                onOpen = { hit ->
                                    groupIndex = groups.indexOf(hit.group)
                                    pageId = hit.id
                                    query = ""
                                    scope.launch { scrollState.scrollTo(0) }
                                },
                            )
                        } else {
                            when (page.id) {
                                "appearance" -> {
                                    SectionAnchor("color", anchors) {
                                        AppearanceThemeSection(viewModel = viewModel, first = true)
                                    }
                                    SectionAnchor("device", anchors) {
                                        AppearanceDeviceSection(deviceViewModel = deviceViewModel)
                                    }
                                    SpecList(page.specs, values, settingsViewModel::set)
                                }

                                "home" -> {
                                    HomeAndPlaylistPage()
                                    SpecList(page.specs, values, settingsViewModel::set, firstGroup = false)
                                }

                                "developer" -> {
                                    SpecList(page.specs, values, settingsViewModel::set, firstGroup = true)
                                    CrashLogSection()
                                }

                                else -> SpecList(
                                    page.specs,
                                    values,
                                    settingsViewModel::set,
                                    firstGroup = true,
                                )
                            }
                        }
                    }
                }

                SettingsDrawer(
                    visible = drawerOpen,
                    groups = groups,
                    activeGroup = group,
                    pagesOf = SettingsSchema::pagesOf,
                    activePageId = page.id,
                    onSelectPage = { pickedGroup, pickedPage ->
                        groupIndex = groups.indexOf(pickedGroup)
                        pageId = pickedPage.id
                        scope.launch { scrollState.scrollTo(0) }
                        drawerOpen = false
                    },
                    onDismiss = { drawerOpen = false },
                )
            }
        }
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
        SettingsBarButton(icon = Icons.Filled.Menu, description = "设置分类", onClick = onMenu)
        SettingsSearchField(
            query = query,
            onQueryChange = onQueryChange,
            modifier = Modifier.weight(1f),
        )
        SettingsBarButton(icon = Icons.Filled.Close, description = "关闭设置", onClick = onClose)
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
            imageVector = Icons.Filled.Search,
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
                    imageVector = Icons.Filled.Close,
                    contentDescription = "清除搜索",
                    tint = colors.textTertiary,
                    modifier = Modifier.size(FoliaControl.searchIcon),
                )
            }
        }
    }
}

/** 页头（PageHeader.tsx:36-37）：大标题 20sp/600/32，有 tab 时由 tab 收边。 */
@Composable
private fun SettingsPageHeader(
    title: String,
    tabs: List<Pair<String, String>>,
    activeId: String?,
    onSelect: (String) -> Unit,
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
        ) {
            Text(
                text = title,
                color = colors.primary,
                fontSize = FoliaType.headline,
                lineHeight = FoliaType.headlineLineHeight,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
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
 * 抽屉侧栏（SettingsCompactNav.tsx:159 + SettingsSideList.tsx）：
 * 248dp 宽（最宽 82%）、`--st-side` 底、左滑入；分组名下挂分类项，选中 `fill2` 底。
 */
@Composable
private fun SettingsDrawer(
    visible: Boolean,
    groups: List<String>,
    activeGroup: String,
    pagesOf: (String) -> List<SettingsPage>,
    activePageId: String,
    onSelectPage: (String, SettingsPage) -> Unit,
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
                    .foliaClickable(onClick = onDismiss),
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(tween(FoliaMotion.unfoldMs)) { -it },
            exit = slideOutHorizontally(tween(FoliaMotion.unfoldMs)) { -it },
        ) {
            SettingsSideList(
                groups = groups,
                activeGroup = activeGroup,
                pagesOf = pagesOf,
                activePageId = activePageId,
                onSelectPage = onSelectPage,
                modifier = Modifier
                    .width(drawerWidth)
                    .fillMaxHeight(),
            )
        }
    }
}

/** 侧栏列表本体（SettingsSideList.tsx:55-77）。 */
@Composable
private fun SettingsSideList(
    groups: List<String>,
    activeGroup: String,
    pagesOf: (String) -> List<SettingsPage>,
    activePageId: String,
    onSelectPage: (String, SettingsPage) -> Unit,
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
            )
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
                val active = groupName == activeGroup && p.id == activePageId
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(FoliaControl.sideItemHeight)
                        .clip(RoundedCornerShape(FoliaControl.sideItemRadius))
                        .background(if (active) colors.fill2 else Color.Transparent)
                        .foliaClickable { onSelectPage(groupName, p) }
                        .padding(horizontal = FoliaControl.sideItemPaddingH),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = p.title,
                        color = if (active) colors.primary else colors.textSecondary,
                        fontSize = FoliaType.sideItem,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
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
    val hits = remember(query) {
        SettingsSchema.pages.mapNotNull { p ->
            val matched = p.specs.firstOrNull {
                it.title.contains(query, ignoreCase = true) ||
                    it.subtitle?.contains(query, ignoreCase = true) == true
            } ?: if (p.title.contains(query, ignoreCase = true)) p.specs.firstOrNull() else null
            if (matched != null) p to matched else null
        }
    }
    FoliaSettingsGroup(bare = true, first = true) {
        if (hits.isEmpty()) {
            FoliaSettingRow(title = "没有匹配的设置项", first = true)
        } else {
            hits.forEachIndexed { index, (p, spec) ->
                FoliaSettingRow(
                    title = spec.title,
                    subtitle = "${p.group} / ${p.title}",
                    first = index == 0,
                    onClick = { onOpen(p) },
                ) {
                    Text(
                        text = "打开",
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
    first: Boolean,
) {
    val mode by viewModel.mode.collectAsStateWithLifecycle()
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
        FoliaSettingBlock(title = "方向", subtitle = "默认竖屏；横屏手机进入紧凑档") {
            FoliaSegmented(
                options = Orientation.entries,
                selected = profile.orientation,
                onSelect = deviceViewModel::setOrientation,
                label = { if (it == Orientation.PORTRAIT) "竖屏" else "横屏" },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 通用渲染：按注册表把每一项画成对应控件，值直连 DataStore。 */
@Composable
private fun SpecList(
    specs: List<SettingSpec>,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    firstGroup: Boolean = false,
) {
    FoliaSettingsGroup(bare = true, first = firstGroup) {
        specs.filter { it.visible(values) }.forEachIndexed { index, spec ->
            when (spec.kind) {
                SettingKind.TOGGLE -> ToggleItem(spec, values, onChange, first = index == 0)
                SettingKind.SEGMENTED -> SegmentedItem(spec, values, onChange, first = index == 0)
                SettingKind.SLIDER -> SliderItem(spec, values, onChange, first = index == 0)
                SettingKind.SELECT -> SelectItem(spec, values, onChange, first = index == 0)
                SettingKind.PICTURE -> PictureItem(spec, values, onChange, first = index == 0)
            }
        }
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
    FoliaSettingBlock(title = spec.title, subtitle = spec.subtitle, first = first) {
        FoliaChipRow(
            options = spec.options,
            selected = spec.options.firstOrNull { it.value == current } ?: spec.options.first(),
            onSelect = { onChange(spec.id, it.value) },
            label = { it.label },
        )
    }
}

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
    "image", "card", "player", "lattice", "poster", "radio" -> Color(0xFF3F3F46)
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
    val colors = FoliaTheme.colors

    FoliaSettingsGroup(title = "诊断") {
        FoliaSettingBlock(
            title = "上次崩溃",
            subtitle = "记录最近一次未捕获异常的堆栈；遇到闪退请把这里的内容截图。",
            first = true,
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
                FoliaTextButton(
                    text = "清除记录",
                    onClick = {
                        CrashLog.clear(context)
                        text = null
                    },
                    color = colors.textSecondary,
                )
            }
        }
    }
}
