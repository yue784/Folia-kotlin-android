package dev.folia.player.ui.feature.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaMenu
import dev.folia.player.ui.kit.FoliaMenuAnchor
import dev.folia.player.ui.kit.FoliaMenuEntry
import dev.folia.player.ui.kit.FoliaSearchField
import dev.folia.player.ui.kit.FoliaSpinner
import dev.folia.player.ui.theme.FoliaGridMotion
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 首页页头（major `Grid3D.tsx:408-825`）：
 *
 * - 宽（≥960dp，安卓平板）：三栏——左 Folia 标题 + 设置 + 扫描状态；中一级组页签胶囊；右搜索框
 *   （224dp，聚焦且宽度够时展开到 288dp）。中间永远落在页面正中（两侧对齐，不随内容偏）。
 * - 紧凑（<960dp，手机竖/横屏）：左导航菜单（FoliaMenu 收一级组）+ 设置，中间当前组名，右搜索钮。
 *   点搜索钮整条页头换成搜索层（FoliaSearchField + 收起钮），搜索历史由宿主画在页头下方。
 *
 * 组件全部走 kit：FoliaIconButton / FoliaMenu / FoliaSearchField / FoliaSpinner。
 * 扫描状态只读 `scanning` 布尔（数据层没有百分比 / 目录），所以是旋转指示 + 「扫描中」，
 * 不假装百分比；紧凑档把它留到内容区顶部，避免挤占居中组名。
 * 一级组页签是 major `Grid3DHomeTabs` 的胶囊（见 HomeGroupTabs），不是普通按钮。
 * 标题长按 = 打开命令面板（安卓没有 Cmd+K 的触屏替代；major 没有，记为差异）。
 */
@Composable
fun HomeHeader(
    groups: List<HomeGroup>,
    activeGroupKey: String,
    onSelectGroup: (String) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    /** 提交搜索（宿主负责记历史 + 打开搜索页）；空词由宿主忽略。 */
    onSearchSubmit: () -> Unit,
    onOpenSettings: () -> Unit,
    /** 是否紧凑档（宿主按同一宽度阈值算一次，扫描状态与历史面板位置也用它）。 */
    compact: Boolean,
    /** 紧凑档的搜索层是否展开（宿主持有，点内容区 / 系统返回时能一并收起）。 */
    compactSearchOpen: Boolean,
    onCompactSearchOpenChange: (Boolean) -> Unit,
    searchFocused: Boolean,
    onSearchFocusChange: (Boolean) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onOpenCommands: () -> Unit = {},
    scanning: Boolean = false,
) {
    val sized = modifier.fillMaxWidth()
    if (compact) {
        CompactHeader(
            groups = groups,
            activeGroupKey = activeGroupKey,
            onSelectGroup = onSelectGroup,
            searchQuery = searchQuery,
            onSearchQueryChange = onSearchQueryChange,
            onSearchSubmit = onSearchSubmit,
            onOpenSettings = onOpenSettings,
            compactSearchOpen = compactSearchOpen,
            onCompactSearchOpenChange = onCompactSearchOpenChange,
            onSearchFocusChange = onSearchFocusChange,
            placeholder = placeholder,
            onOpenCommands = onOpenCommands,
            modifier = sized,
        )
    } else {
        DesktopHeader(
            groups = groups,
            activeGroupKey = activeGroupKey,
            onSelectGroup = onSelectGroup,
            searchQuery = searchQuery,
            onSearchQueryChange = onSearchQueryChange,
            onSearchSubmit = onSearchSubmit,
            onOpenSettings = onOpenSettings,
            searchFocused = searchFocused,
            onSearchFocusChange = onSearchFocusChange,
            placeholder = placeholder,
            onOpenCommands = onOpenCommands,
            scanning = scanning,
            modifier = sized,
        )
    }
}

/** 宽屏三栏（major 的三等分：两侧对齐、中间页签落在页面正中）。 */
@Composable
private fun DesktopHeader(
    groups: List<HomeGroup>,
    activeGroupKey: String,
    onSelectGroup: (String) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onOpenSettings: () -> Unit,
    searchFocused: Boolean,
    onSearchFocusChange: (Boolean) -> Unit,
    placeholder: String,
    onOpenCommands: () -> Unit,
    scanning: Boolean,
    modifier: Modifier,
) {
    val colors = FoliaTheme.colors
    // major px-4 md:px-8：宽屏（≥768）左右 32，窄屏 16；宽屏档本身 ≥960，所以这里恒为 32。
    BoxWithConstraints(modifier = modifier.padding(horizontal = 32.dp, vertical = 16.dp)) {
        // 搜索框 224 → 聚焦且够宽时 288（major md:w-56 focus-within:md:w-72）。
        val targetSearchWidth = if (searchFocused && maxWidth >= 900.dp) 288.dp else 224.dp
        val searchWidth by animateDpAsState(targetValue = targetSearchWidth, label = "homeSearchWidth")
        // 中间页签最宽 = 两侧各自让出 max(左侧内容, 搜索框)；避免长组名/多平台时把搜索框挤出。
        val sideReserve = maxOf(196.dp, searchWidth)
        val centerMax = (maxWidth - sideReserve * 2 - 16.dp).coerceAtLeast(120.dp)

        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TitleText(
                text = "Folia",
                fontSize = 24.sp,
                onOpenCommands = onOpenCommands,
            )
            FoliaIconButton(
                icon = FoliaIcons.Settings,
                contentDescription = "设置",
                onClick = onOpenSettings,
                size = 40.dp,
                iconSize = 20.dp,
                tint = colors.primary.copy(alpha = 0.9f),
                modifier = Modifier.padding(start = 4.dp),
            )
            if (scanning) {
                ScanStatusPill(Modifier.padding(start = 8.dp))
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = centerMax)
                .horizontalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center,
        ) {
            HomeGroupTabs(
                groups = groups,
                activeKey = activeGroupKey,
                onSelect = onSelectGroup,
            )
        }

        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FoliaSearchField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                onSubmit = { onSearchSubmit() },
                modifier = Modifier.width(searchWidth),
                placeholder = placeholder,
                onFocusChange = onSearchFocusChange,
                onLeadingClick = { onSearchSubmit() },
                contentDescription = "搜索",
            )
        }
    }
}

/** 紧凑档（major 窄于 960 的做法）：菜单收一级组、当前组名居中、搜索整条滑入。 */
@Composable
private fun CompactHeader(
    groups: List<HomeGroup>,
    activeGroupKey: String,
    onSelectGroup: (String) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onOpenSettings: () -> Unit,
    compactSearchOpen: Boolean,
    onCompactSearchOpenChange: (Boolean) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    placeholder: String,
    onOpenCommands: () -> Unit,
    modifier: Modifier,
) {
    val colors = FoliaTheme.colors
    val focusManager = LocalFocusManager.current
    var menuOpen by remember { mutableStateOf(false) }
    val activeLabel = groups.firstOrNull { it.key == activeGroupKey }?.label ?: "Folia"

    fun closeSearch() {
        onSearchFocusChange(false)
        onCompactSearchOpenChange(false)
        focusManager.clearFocus()
    }

    // 返回键先收搜索层 / 关菜单，再交给导航。
    BackHandler(enabled = compactSearchOpen) { closeSearch() }
    BackHandler(enabled = menuOpen) { menuOpen = false }

    BoxWithConstraints(modifier = modifier) {
        // major px-4 md:px-8：窄于 768 用 16，768–959 的紧凑档用 32。
        val horizontalPadding = if (maxWidth < 768.dp) 16.dp else 32.dp
        // BoxWithConstraintsScope 不穿过嵌套 Box：标题字号在顶层算好再带进去。
        val compactTitleSize = if (maxWidth - horizontalPadding * 2 < 340.dp) 20.sp else FoliaType.homeTitle
        // major Grid3D.tsx:620-631：紧凑档搜索层与常规页头以 160ms easeOut / y ±8 淡入淡出。
        val headerEnter = FoliaGridMotion.headerPopupEnter(8)
        val headerExit = FoliaGridMotion.headerPopupExit(-8)
        Box(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 6.dp)) {
        AnimatedContent(
            targetState = compactSearchOpen,
            transitionSpec = { headerEnter togetherWith headerExit },
            label = "compactHeader",
        ) { searchOpen ->
        if (searchOpen) {
            Row(
                modifier = Modifier.fillMaxWidth().height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FoliaSearchField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    onSubmit = { onSearchSubmit() },
                    modifier = Modifier.weight(1f),
                    placeholder = placeholder,
                    autoFocus = true,
                    onFocusChange = onSearchFocusChange,
                    trailing = {
                        FoliaIconButton(
                            icon = FoliaIcons.Close,
                            contentDescription = "收起搜索",
                            onClick = { closeSearch() },
                            size = 28.dp,
                            iconSize = 14.dp,
                        )
                    },
                )
            }
        } else {
            Box(Modifier.fillMaxWidth().height(44.dp)) {
                Row(
                    modifier = Modifier.align(Alignment.CenterStart),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        FoliaIconButton(
                            icon = FoliaIcons.Menu,
                            contentDescription = "导航菜单",
                            onClick = { menuOpen = true },
                            size = 40.dp,
                            iconSize = 20.dp,
                        )
                        // 页签菜单（major 紧凑档）：收一级组；激活组带勾，点外面 / 返回关闭。
                        FoliaMenu(
                            expanded = menuOpen,
                            onDismiss = { menuOpen = false },
                            entries = groups.map { group ->
                                FoliaMenuEntry(
                                    id = group.key,
                                    label = group.label,
                                    icon = if (group.key == activeGroupKey) FoliaIcons.Check else null,
                                    onClick = {
                                        menuOpen = false
                                        if (group.key != activeGroupKey) onSelectGroup(group.key)
                                    },
                                )
                            },
                            anchor = FoliaMenuAnchor.BelowStart,
                            anchorHeight = 44.dp,
                            minWidth = 196.dp,
                            maxWidth = 280.dp,
                            // major Grid3D.tsx:459-462：页签菜单 160ms、y −6→0 / 0→−6 淡入淡出。
                            popMotion = true,
                        )
                    }
                    FoliaIconButton(
                        icon = FoliaIcons.Settings,
                        contentDescription = "设置",
                        onClick = onOpenSettings,
                        size = 40.dp,
                        iconSize = 20.dp,
                        tint = colors.primary.copy(alpha = 0.9f),
                    )
                }

                // 中央当前组名：两侧各留 92dp（菜单+设置 / 搜索钮 + 余量），标题始终居中、不截断组名。
                // 切换组时 160ms y ±6 淡入淡出（major Grid3D.tsx:574-604）。
                val titleEnter = FoliaGridMotion.headerPopupEnter(-6)
                val titleExit = FoliaGridMotion.headerPopupExit(-6)
                AnimatedContent(
                    targetState = activeLabel,
                    transitionSpec = { titleEnter togetherWith titleExit },
                    label = "compactGroupTitle",
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 92.dp),
                ) { label ->
                    TitleText(
                        text = label,
                        fontSize = compactTitleSize,
                        onOpenCommands = onOpenCommands,
                    )
                }

                FoliaIconButton(
                    icon = FoliaIcons.Search,
                    contentDescription = "搜索",
                    onClick = {
                        menuOpen = false
                        onCompactSearchOpenChange(true)
                    },
                    size = 40.dp,
                    iconSize = 20.dp,
                    tint = colors.primary.copy(alpha = 0.9f),
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
            }
        }
        }
    }
}

/** 页头标题：可长按（命令面板触屏入口）；点击无动作、无涟漪。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TitleText(
    text: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
    onOpenCommands: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Text(
        text = text,
        color = FoliaTheme.colors.primary.copy(alpha = 0.9f),
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = modifier.combinedClickable(
            interactionSource = interaction,
            indication = null,
            onClick = {},
            onLongClick = onOpenCommands,
        ),
    )
}

/** 扫描状态胶囊：kit 旋转指示 + 「扫描中」（数据层没有百分比，不假装百分比）。 */
@Composable
fun ScanStatusPill(modifier: Modifier = Modifier) {
    val colors = FoliaTheme.colors
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(FoliaRadius.pill)
            .background(colors.fill2)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FoliaSpinner(size = 12.dp, strokeWidth = 1.5.dp, color = colors.accent)
        Text(
            text = "扫描中",
            color = colors.secondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
