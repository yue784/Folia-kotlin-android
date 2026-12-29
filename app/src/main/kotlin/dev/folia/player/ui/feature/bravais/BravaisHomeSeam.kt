package dev.folia.player.ui.feature.bravais

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSeamTarget
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaButton
import dev.folia.player.ui.kit.FoliaButtonVariant
import dev.folia.player.ui.kit.FoliaChip
import dev.folia.player.ui.kit.FoliaMenu
import dev.folia.player.ui.kit.FoliaMenuAnchor
import dev.folia.player.ui.kit.FoliaMenuEntry
import dev.folia.player.ui.kit.FoliaMenuStyle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay

/**
 * 首页的缝（major `BravaisSeamHome.tsx` / `BravaisSeamHomeWide.tsx` / `BravaisSeamHomeRow.tsx`）。
 *
 * 形态由 [target] 决定：
 * - HOME / HOME_SPINE 且 axis X：竖窄缝 / 竖书脊（120 / 64dp；窄屏默认书脊）；
 * - HOME / HOME_SPINE 且 axis Y：横条窄缝 / 横条书脊（72 / 52dp；手机竖屏默认这一档）；
 * - HOME_WIDE：宽信息条（272dp 的书背 + 目录页，视口 ≥1100dp 且开启时）；
 * - SEARCH：整条缝换成全局搜索框；
 * - NONE：不画（折叠时由 Stage 的边缘标签恢复）。
 *
 * 层级（竖缝）：页头（书库 + 折叠 + 页签）→ 可滚导航区（中段：扫描 / 二级切换 / 直达 / 状态）→ 过滤位 →
 * 账户入口 → 本页工具组 + 固定 4 格（搜索 / 设置 / 队列 / ⋯）。所有入口都从 [BravaisHomeSeamModel] 读。
 */
@Composable
fun BravaisHomeSeam(
    target: BravaisSeamTarget,
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
    look: LibraryWallLookState,
    contentKey: Any?,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 88.dp,
    /** 首页内批量面板：非空时缝切到 PANEL 形态，直接渲染批量列表。 */
    batch: BravaisHomeBatchPanelUi? = null,
) {
    if (target.variant == BravaisSeamVariant.NONE) return
    BravaisSeamShell(
        target = target,
        look = look,
        contentKey = contentKey,
        modifier = modifier,
    ) {
        when {
            target.variant == BravaisSeamVariant.PANEL && batch != null -> BravaisHomeBatchPanel(
                panel = batch,
                modifier = Modifier.fillMaxSize(),
            )
            target.variant == BravaisSeamVariant.SEARCH -> HomeSearchSeam(model, actions, row = target.axis == BravaisSeamAxis.Y)
            target.variant == BravaisSeamVariant.HOME_WIDE -> HomeWideSeam(model, actions)
            target.axis == BravaisSeamAxis.Y -> HomeRowSeam(model, actions, compact = target.variant == BravaisSeamVariant.HOME_SPINE)
            else -> HomeColumnSeam(model, actions, compact = target.variant == BravaisSeamVariant.HOME_SPINE, bottomInset = bottomInset)
        }
    }
}

/** 首页缝的页签/二级切换/直达/工具/菜单拼装。首页与宽版共用同一份模型，只是排法不同。 */

private fun sectionIcon(key: String): ImageVector = when (key) {
    "playlist", "playlists" -> FoliaIcons.QueueMusic
    "radio" -> FoliaIcons.Radio
    "explore", "explore-radio" -> FoliaIcons.Compass
    "albums" -> FoliaIcons.DiscAlbum
    "folders" -> FoliaIcons.Folder
    "artists" -> FoliaIcons.MicVocal
    "tags" -> FoliaIcons.Hash
    "recently-added" -> FoliaIcons.CalendarPlus
    "recently-played" -> FoliaIcons.History
    else -> FoliaIcons.GridView
}

/** 一级页签（竖排；compact 缩成一个字）。 */
@Composable
private fun HomeSeamTabs(
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
    compact: Boolean,
    horizontal: Boolean = false,
) {
    val colors = FoliaTheme.colors
    if (model.tabs.isEmpty()) return
    if (horizontal) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            model.tabs.forEach { tab ->
                val selected = tab.key == model.selectedTabKey
                Text(
                    text = if (compact) tab.short else tab.label,
                    color = if (selected) colors.primary else colors.primary.copy(alpha = 0.55f),
                    fontSize = if (compact) 12.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
                        .semantics { contentDescription = tab.label }
                        .foliaClickable(enabled = !tab.disabled) { actions.onSelectTab(tab.key) }
                        .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 6.dp else 8.dp),
                )
            }
        }
        return
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        model.tabs.forEach { tab ->
            val selected = tab.key == model.selectedTabKey
            val fontSize = if (compact) 12.sp else 14.sp
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .semantics { contentDescription = tab.label }
                    .foliaClickable(enabled = !tab.disabled) { actions.onSelectTab(tab.key) }
                    .padding(horizontal = if (compact) 3.dp else 4.dp, vertical = if (compact) 7.dp else 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                VerticalText(
                    text = if (compact) tab.short else tab.label,
                    color = if (selected) colors.primary else colors.primary.copy(alpha = if (tab.disabled) 0.30f else 0.55f),
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                    lineHeight = (fontSize.value * 1.15f).sp,
                )
            }
        }
    }
}

/**
 * 管理隐藏条（major `.bravais-seam-manage`）：标题 +「只看隐藏」开关 +「完成」。
 *
 * 开关 / 完成按钮走 kit（[FoliaChip] / [FoliaButton]，不自绘）；竖缝里纵向叠放，横条 / 宽信息条里横排。
 */
@Composable
private fun HomeManageBar(
    manage: BravaisHomeManageUi,
    horizontal: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    if (horizontal) {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = manage.title,
                color = colors.accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
            FoliaChip(
                label = manage.hiddenOnlyLabel,
                selected = manage.hiddenOnly,
                onClick = manage.onToggleHiddenOnly,
            )
            FoliaButton(
                onClick = manage.onDone,
                text = manage.doneLabel,
                variant = FoliaButtonVariant.Quiet,
            )
        }
        return
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.accent.copy(alpha = 0.10f))
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = manage.title,
            color = colors.accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
        FoliaChip(
            label = manage.hiddenOnlyLabel,
            selected = manage.hiddenOnly,
            onClick = manage.onToggleHiddenOnly,
            modifier = Modifier.fillMaxWidth(),
        )
        FoliaButton(
            onClick = manage.onDone,
            text = manage.doneLabel,
            variant = FoliaButtonVariant.Quiet,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 二级切换（竖：图标 + 仅激活项竖排文字 + 左侧 2dp 侧线；横：图标 + 文字 + 底部细线）。 */
@Composable
private fun HomeSeamSections(
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
    compact: Boolean,
    horizontal: Boolean = false,
    iconsOnly: Boolean = false,
) {
    val colors = FoliaTheme.colors
    if (model.sections.isEmpty()) return
    val reduced = BravaisMotion.resolveReducedTransitions(
        LocalReducedMotion.current,
        LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
    )
    // major `AnimatePresence initial={false}`：首次挂载的激活标签不转，之后切换激活项才转进来。
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    // major `motion.button layout='position' layoutDependency={activeKey}`：
    // 激活项的额外占位随展开 / 收缩平滑变化，后续各行跟着滑到新位置（240ms，降级不滑）。
    val slide = remember { Animatable(1f) }
    var prevKey by remember { mutableStateOf<String?>(null) }
    var lastKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(model.selectedSectionKey) {
        val old = lastKey
        prevKey = old
        lastKey = model.selectedSectionKey
        if (old != null && old != model.selectedSectionKey && !reduced) {
            slide.snapTo(0f)
            slide.animateTo(
                1f,
                tween(BravaisMotion.SEAM_TAB_SLIDE_MS, easing = seamEasing(BravaisMotion.SEAM_FLIP_IN_EASE)),
            )
        } else {
            slide.snapTo(1f)
        }
    }
    if (horizontal) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            model.sections.forEach { section ->
                val selected = section.key == model.selectedSectionKey
                val expansion = when {
                    selected -> slide.value
                    section.key == prevKey -> 1f - slide.value
                    else -> 0f
                }
                val label = if (compact) section.short else section.label
                // 与横排文字实测宽度同口径（中文全角 ≈ 1em）：占位随 expansion 变化，后面的项跟着滑。
                val extraW = 5.dp + (12f * label.trim().length * expansion).dp
                Box(contentAlignment = Alignment.BottomCenter) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Transparent)
                            .semantics { contentDescription = section.label }
                            .foliaClickable(enabled = !section.disabled) { actions.onSelectSection(section.key) }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = sectionIcon(section.key),
                            contentDescription = null,
                            tint = if (selected) colors.accent else colors.primary.copy(alpha = 0.55f),
                            modifier = Modifier.size(15.dp),
                        )
                        if (expansion > 0f && !iconsOnly) {
                            Box(modifier = Modifier.width(extraW)) {
                                BravaisSeamActiveLabel(animateIn = entered) {
                                    Text(
                                        text = label,
                                        color = colors.accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(bottom = 1.dp),
                                    )
                                }
                            }
                        }
                    }
                    // 横条激活项的底部 2dp 细线（major `.bravais-seam-home-row .is-active::before` scaleX）。
                    if (selected) {
                        val ruleEnter = rememberSeamEntrance(
                            durationMs = BravaisMotion.SEAM_RULE_IN_MS,
                            reduced = reduced,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 9.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(colors.accent)
                                .seamRuleIn(ruleEnter, vertical = false, reduced = reduced),
                        )
                    }
                }
            }
        }
        return
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        model.sections.forEach { section ->
            val selected = section.key == model.selectedSectionKey
            val expansion = when {
                selected -> slide.value
                section.key == prevKey -> 1f - slide.value
                else -> 0f
            }
            val label = if (compact) section.short else section.label
            val fontSize = if (compact) 11f else 12f
            val extraH = 6.dp + (fontSize * 1.15f * label.trim().length * expansion).dp
            // 激活项的左侧 2dp 细线是绝对定位的标记（major `.bravais-seam-section.is-active::before`）：
            // 图标与竖排字仍在缝里水平居中，不因侧线整体右偏。
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .semantics { contentDescription = section.label }
                    .foliaClickable(enabled = !section.disabled) { actions.onSelectSection(section.key) }
                    .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = if (compact) 7.dp else 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    val ruleEnter = rememberSeamEntrance(
                        durationMs = BravaisMotion.SEAM_RULE_IN_MS,
                        reduced = reduced,
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(2.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(colors.accent)
                            .seamRuleIn(ruleEnter, vertical = true, reduced = reduced),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = sectionIcon(section.key),
                        contentDescription = null,
                        tint = if (selected) colors.accent else colors.primary.copy(alpha = 0.55f),
                        modifier = Modifier.size(16.dp),
                    )
                    if (expansion > 0f) {
                        Box(modifier = Modifier.height(extraH)) {
                            BravaisSeamActiveLabel(animateIn = entered) {
                                VerticalText(
                                    text = label,
                                    color = colors.accent,
                                    fontSize = fontSize.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = (fontSize * 1.15f).sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 直达入口（竖：横排短名一行一个；横：一排短名）。 */
@Composable
private fun HomeSeamShortcuts(
    shortcuts: List<BravaisHomeShortcut>,
    rule: Boolean,
    horizontal: Boolean,
    compact: Boolean = false,
    onOpen: (BravaisHomeShortcut) -> Unit,
) {
    val colors = FoliaTheme.colors
    if (shortcuts.isEmpty()) return
    if (horizontal) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (rule) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .width(1.dp)
                        .height(18.dp)
                        .background(colors.primary.copy(alpha = 0.22f)),
                )
            }
            shortcuts.forEach { shortcut ->
                Text(
                    text = shortcut.short,
                    color = colors.primary.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .semantics { contentDescription = shortcut.label }
                        .foliaClickable { onOpen(shortcut) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
        return
    }
    // 竖缝里的直达入口：横排文字、一行一个、上下排列居中（major fb11 之后的定稿；不是并排两列）。
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (rule) {
            Box(
                modifier = Modifier
                    .width(18.dp)
                    .height(1.dp)
                    .background(colors.primary.copy(alpha = 0.22f)),
            )
            Spacer(Modifier.height(if (compact) 8.dp else 10.dp))
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            shortcuts.forEach { shortcut ->
                val shortcutFont = if (compact) 10.sp else 11.sp
                Text(
                    text = shortcut.short,
                    color = colors.primary.copy(alpha = 0.55f),
                    fontSize = shortcutFont,
                    fontWeight = FontWeight.Medium,
                    lineHeight = (shortcutFont.value * 1.3f).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .semantics { contentDescription = shortcut.label }
                        .foliaClickable { onOpen(shortcut) }
                        .padding(horizontal = if (compact) 2.dp else 6.dp, vertical = if (compact) 5.dp else 6.dp),
                )
            }
        }
    }
}

/** 工具格（major `BravaisSeamHomeTools`）：本页工具（最多 2×2 / 书脊 1×2）在上，固定 4 格在下。 */
@Composable
private fun HomeSeamDock(
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
    compact: Boolean,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onMore: () -> Unit,
    anchor: FoliaMenuAnchor,
    anchorHeight: Dp,
    menuWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val iconSize = if (compact) 36.dp else 40.dp
    val iconGlyph = if (compact) 16.dp else 18.dp
    val pageTools = model.pageTools.take(if (compact) 2 else 4)
    val menuEntries = model.menu.map { entry ->
        FoliaMenuEntry(
            id = entry.id,
            label = entry.label,
            icon = entry.icon,
            danger = entry.danger,
            disabled = entry.disabled,
            checked = entry.pressed,
            dividerBefore = entry.dividerBefore,
            onClick = {
                onMenuOpenChange(false)
                entry.onClick()
            },
        )
    }
    val moreButton = @Composable {
        Box {
            SeamIconButton(
                icon = FoliaIcons.MoreHoriz,
                contentDescription = "更多",
                onClick = onMore,
                size = iconSize,
                iconSize = iconGlyph,
                tint = colors.primary.copy(alpha = 0.55f),
            )
            FoliaMenu(
                expanded = menuOpen,
                onDismiss = { onMenuOpenChange(false) },
                entries = menuEntries,
                style = FoliaMenuStyle.BravaisHome,
                anchor = anchor,
                anchorHeight = anchorHeight,
                menuWidth = menuWidth,
            )
        }
    }
    val fixed = listOf(
        Triple("search", "搜索", FoliaIcons.Search) to actions.onSearch,
        Triple("settings", "设置", FoliaIcons.Settings) to actions.onSettings,
        Triple("queue", "播放队列", FoliaIcons.PanelsTopLeft) to actions.onQueue,
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        if (pageTools.isNotEmpty()) {
            HomeToolGrid(pageTools, compact, iconSize, iconGlyph)
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .width(if (compact) 32.dp else 76.dp)
                    .height(1.dp)
                    .background(colors.primary.copy(alpha = 0.14f)),
            )
            Spacer(Modifier.height(7.dp))
        }
        if (compact) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                fixed.forEach { (info, onClick) ->
                    SeamIconButton(info.third, info.second, onClick, size = iconSize, iconSize = iconGlyph, tint = colors.primary.copy(alpha = 0.66f))
                }
                moreButton()
            }
        } else {
            // 固定 2×2：上排 搜索 / 设置，下排 队列 / ⋯（major `DOCK_TOOLS` + more）。
            val cells: List<@Composable () -> Unit> = buildList {
                fixed.forEach { (info, onClick) ->
                    add {
                        SeamIconButton(info.third, info.second, onClick, size = iconSize, iconSize = iconGlyph, tint = colors.primary.copy(alpha = 0.66f))
                    }
                }
                add { moreButton() }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                cells.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { cell -> cell() }
                        if (row.size == 1) Box(Modifier.size(iconSize))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeToolGrid(tools: List<BravaisHomeTool>, compact: Boolean, cell: Dp, glyph: Dp) {
    val colors = FoliaTheme.colors
    Column(
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (compact) {
            tools.forEach { tool ->
                SeamIconButton(
                    icon = tool.icon,
                    contentDescription = tool.label,
                    onClick = tool.onClick,
                    size = cell,
                    iconSize = glyph,
                    tint = if (tool.pressed) colors.accent else colors.primary.copy(alpha = 0.66f),
                    container = if (tool.pressed) colors.accent.copy(alpha = 0.16f) else Color.Transparent,
                    enabled = !tool.disabled,
                )
            }
        } else {
            tools.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { tool ->
                        SeamIconButton(
                            icon = tool.icon,
                            contentDescription = tool.label,
                            onClick = tool.onClick,
                            size = cell,
                            iconSize = glyph,
                            tint = if (tool.pressed) colors.accent else colors.primary.copy(alpha = 0.66f),
                            container = if (tool.pressed) colors.accent.copy(alpha = 0.16f) else Color.Transparent,
                            enabled = !tool.disabled,
                        )
                    }
                    repeat((2 - row.size).coerceAtLeast(0)) { Box(Modifier.size(cell)) }
                }
            }
        }
    }
}

/** 首页竖窄缝 / 竖书脊（major `.bravais-seam-home`）。 */
@Composable
private fun HomeColumnSeam(
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
    compact: Boolean,
    bottomInset: Dp,
) {
    val colors = FoliaTheme.colors
    // 书脊与窄缝的图标统一 36dp（major `.bravais-seam-icon` / `.bravais-seam-tools` 的 compact 尺寸），
    // 折叠 / 账户 / 展开与工具格同尺寸，避免大小不一看起来没对齐。
    val iconButton = 36.dp
    val glyph = 16.dp
    val scroll = rememberScrollState()
    var menuOpen by remember { mutableStateOf(false) }
    var pendingMenu by remember { mutableStateOf(false) }
    LaunchedEffect(compact) {
        if (!compact && pendingMenu) {
            pendingMenu = false
            menuOpen = true
        }
        if (compact) menuOpen = false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(top = if (compact) 16.dp else 22.dp, bottom = bottomInset),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 导航区：唯一可伸缩的一段。页头贴顶；中段（扫描 / 二级切换 / 状态）在剩余空间里居中；
        // 直达入口贴中段底部、离工具格一个段间距（major fb3/fb11 的竖直分配）。
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val navMinHeight = maxHeight
            // 页签缩成单字 / 直达入口移到横条等同块换形：180ms 纯淡入（major `useBravaisSeamFade`）。
            BravaisSeamFade(fadeKey = "$compact|${model.shortcuts.isNotEmpty()}") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = navMinHeight)
                    .verticalScroll(scroll),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // 页头：书库（窄缝显示 / 书脊隐藏）→ 折叠 → 页签列。
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!compact) {
                        Text(
                            text = model.title,
                            color = colors.primary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 4.5.sp,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    SeamIconButton(
                        icon = FoliaIcons.FoldHorizontal,
                        contentDescription = "折叠到侧边",
                        onClick = actions.onFold,
                        size = iconButton,
                        iconSize = glyph,
                        tint = colors.primary.copy(alpha = 0.55f),
                    )
                    Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
                    HomeSeamTabs(model, actions, compact)
                }

                // 中段：扫描 / 二级切换 / 状态，在页头与直达入口之间竖直居中。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (compact) 10.dp else 16.dp, bottom = if (compact) 8.dp else 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BravaisSeamReveal(value = model.scan?.takeIf { it.isNotBlank() }) { scan ->
                        Text(
                            text = scan,
                            color = colors.primary.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HomeSeamSections(model, actions, compact)
                    BravaisSeamReveal(value = model.manage) { manage ->
                        HomeManageBar(
                            manage = manage,
                            horizontal = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                        )
                    }
                    if (!model.status.isNullOrBlank()) {
                        BravaisSeamFlipText(flipKey = model.status, axis = BravaisSeamFlipAxis.Y) {
                            Text(
                                text = model.status,
                                color = colors.primary.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // 直达入口：一行一个、上下排列，贴中段底部（没有入口时留一个 1dp 占位，让中段仍居中）。
                if (model.shortcuts.isNotEmpty()) {
                    HomeSeamShortcuts(model.shortcuts, rule = model.sections.isNotEmpty() || model.scan != null, horizontal = false, compact = compact) { it.onClick() }
                } else {
                    Spacer(Modifier.height(1.dp))
                }
            }
            }
        }

        // 过滤位：正在输入或有词时出现（书脊只显示一个漏斗图标）。
        val filter = model.filter
        if (filter != null) {
            BravaisSeamReveal(
                value = filter.takeIf { !compact && (it.editing || it.query.isNotEmpty()) },
            ) { shownFilter ->
                SeamFilterField(
                    filter = shownFilter,
                    variant = SeamFilterVariant.Home,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (compact && filter.query.isNotEmpty()) {
                SeamIconButton(
                    icon = FoliaIcons.ListFilter,
                    contentDescription = "过滤当前页",
                    onClick = { filter.onEditingChange(true) },
                    size = 36.dp,
                    iconSize = 16.dp,
                    tint = colors.accent,
                    container = colors.accent.copy(alpha = 0.14f),
                )
            }
        }

        // 账户入口（贴工具格上方）。
        if (model.account != null) {
            SeamIconButton(
                icon = FoliaIcons.Plug,
                contentDescription = model.account.label,
                onClick = model.account.onClick,
                size = iconButton,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.66f),
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
            )
        }

        // 工具格。
        HomeSeamDock(
            model = model,
            actions = actions,
            compact = compact,
            menuOpen = menuOpen,
            onMenuOpenChange = { menuOpen = it },
            onMore = {
                if (compact) {
                    pendingMenu = true
                    actions.onExpand()
                } else {
                    menuOpen = !menuOpen
                }
            },
            anchor = FoliaMenuAnchor.AboveEnd,
            anchorHeight = if (compact) 36.dp else 40.dp,
            menuWidth = if (compact) 112.dp else 100.dp,
            modifier = Modifier.padding(top = 4.dp),
        )

        if (compact) {
            SeamIconButton(
                icon = FoliaIcons.OpenInFull,
                contentDescription = "展开信息条",
                onClick = actions.onExpand,
                size = 36.dp,
                iconSize = 16.dp,
                tint = colors.primary.copy(alpha = 0.55f),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** 首页横条（major `.bravais-seam-home-row`）：fold / 书库 / 横排页签 / 二级 / 直达 / 过滤 / 账户 / 工具。 */
@Composable
private fun HomeRowSeam(
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
    compact: Boolean,
) {
    val colors = FoliaTheme.colors
    val iconSize = if (compact) 34.dp else 36.dp
    val glyph = if (compact) 15.dp else 16.dp
    var menuOpen by remember { mutableStateOf(false) }
    // 书脊上点「⋯」：先展开缝，展开后再自动打开菜单（major `openRequest`）。
    var pendingMenu by remember { mutableStateOf(false) }
    LaunchedEffect(compact) {
        if (!compact && pendingMenu) {
            pendingMenu = false
            menuOpen = true
        }
        if (compact) menuOpen = false
    }
    val filter = model.filter
    val showFilter = filter != null && !compact && (filter.editing || filter.query.isNotEmpty())
    // 手机横条（窄条 / 窄缝全开）宽度很紧：账户、本页工具、标题、直达、二级文字先让位（进「⋯」或省略），
    // 保证页签与固定工具都在首屏。
    val narrow = LocalConfiguration.current.screenWidthDp < 600
    val showAccount = model.account != null && !narrow

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(horizontal = if (compact || narrow) 12.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact || narrow) 8.dp else 14.dp),
    ) {
        // 固定：折叠。
        SeamIconButton(
            icon = FoliaIcons.FoldHorizontal,
            contentDescription = "折叠到侧边",
            onClick = actions.onFold,
            size = iconSize,
            iconSize = glyph,
            tint = colors.primary.copy(alpha = 0.55f),
        )
        // 可横滑的导航段：书库 / 页签 / 二级 / 直达；账户 / 过滤 / 工具 / 展开挤在两头固定。
        // 等级 / 直达 / 账户紧凑度变了：180ms 纯淡入（major `useBravaisSeamFade`）。
        BravaisSeamFade(fadeKey = "$compact|$narrow|${model.shortcuts.size}|${model.account != null}") {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp),
        ) {
            if (!compact && !narrow) {
                Text(
                    text = model.title,
                    color = colors.primary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.5.sp,
                    maxLines = 1,
                )
            }
            HomeSeamTabs(model, actions, compact || narrow, horizontal = true)
            if (!compact) {
                BravaisSeamReveal(value = model.scan?.takeIf { it.isNotBlank() }) { scan ->
                    Text(
                        text = scan,
                        color = colors.primary.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 260.dp),
                    )
                }
                if (model.sections.isNotEmpty()) {
                    HomeSeamSections(model, actions, compact || narrow, horizontal = true, iconsOnly = narrow)
                }
                if (!narrow && model.shortcuts.isNotEmpty()) {
                    HomeSeamShortcuts(model.shortcuts, rule = model.sections.isNotEmpty(), horizontal = true) { it.onClick() }
                }
                BravaisSeamReveal(value = model.manage) { manage ->
                    HomeManageBar(manage = manage, horizontal = true)
                }
                if (!model.status.isNullOrBlank()) {
                    BravaisSeamFlipText(flipKey = model.status) {
                        Text(
                            text = model.status,
                            color = colors.primary.copy(alpha = 0.55f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 320.dp),
                        )
                    }
                }
            }
        }
        }
        BravaisSeamReveal(
            value = filter?.takeIf { showFilter },
            modifier = Modifier.width(if (narrow) 84.dp else 180.dp),
        ) { shownFilter ->
            SeamFilterField(filter = shownFilter, variant = SeamFilterVariant.Home)
        }
        if (!showFilter && compact && filter != null && filter.query.isNotEmpty()) {
            SeamIconButton(
                icon = FoliaIcons.ListFilter,
                contentDescription = "过滤当前页",
                onClick = { filter.onEditingChange(true) },
                size = 30.dp,
                iconSize = 15.dp,
                tint = colors.accent,
                container = colors.accent.copy(alpha = 0.14f),
            )
        }
        if (showAccount && model.account != null) {
            SeamIconButton(
                icon = FoliaIcons.Plug,
                contentDescription = model.account.label,
                onClick = model.account.onClick,
                size = iconSize,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.66f),
            )
        }
        // 工具格（横向）：本页一组在前，固定 4 格在后；手机窄条把本页工具 / 账户收进「⋯」。
        HomeRowDock(
            model = model,
            actions = actions,
            compact = compact,
            narrow = narrow,
            menuOpen = menuOpen,
            onMenuOpenChange = { menuOpen = it },
            onMore = {
                if (compact) {
                    pendingMenu = true
                    actions.onExpand()
                } else {
                    menuOpen = !menuOpen
                }
            },
            iconSize = if (compact || narrow) 34.dp else 38.dp,
            glyph = glyph,
        )
        if (compact) {
            SeamIconButton(
                icon = FoliaIcons.OpenInFull,
                contentDescription = "展开信息条",
                onClick = actions.onExpand,
                size = 34.dp,
                iconSize = 16.dp,
                tint = colors.primary.copy(alpha = 0.55f),
            )
        }
    }
}

@Composable
private fun HomeRowDock(
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
    compact: Boolean,
    narrow: Boolean,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onMore: () -> Unit,
    iconSize: Dp,
    glyph: Dp,
) {
    val colors = FoliaTheme.colors
    val promoted = if (narrow) emptyList() else model.pageTools.take(if (compact) 2 else 4)
    // 窄条里没成格的本页工具 / 账户放进「⋯」最前面，保证都能点到。
    val menuEntries = buildList {
        if (narrow) {
            // 直达入口（探索 / 私人 FM / 全部歌曲…）在窄条里挪进菜单（major 的 menuShortcuts）。
            model.shortcuts.forEach { shortcut ->
                add(
                    FoliaMenuEntry(
                        id = "shortcut-${shortcut.id}",
                        label = shortcut.label,
                        icon = shortcut.icon,
                        onClick = {
                            onMenuOpenChange(false)
                            shortcut.onClick()
                        },
                    ),
                )
            }
            model.pageTools.forEach { tool ->
                add(
                    FoliaMenuEntry(
                        id = tool.id,
                        label = tool.label,
                        icon = tool.icon,
                        disabled = tool.disabled,
                        checked = tool.pressed,
                        onClick = {
                            onMenuOpenChange(false)
                            tool.onClick()
                        },
                    ),
                )
            }
            model.account?.let { account ->
                add(
                    FoliaMenuEntry(
                        id = "account",
                        label = account.label,
                        icon = FoliaIcons.Plug,
                        dividerBefore = model.pageTools.isNotEmpty(),
                        onClick = {
                            onMenuOpenChange(false)
                            account.onClick()
                        },
                    ),
                )
            }
        }
        model.menu.forEach { entry ->
            add(
                FoliaMenuEntry(
                    id = entry.id,
                    label = entry.label,
                    icon = entry.icon,
                    danger = entry.danger,
                    disabled = entry.disabled,
                    checked = entry.pressed,
                    dividerBefore = entry.dividerBefore || (narrow && (model.pageTools.isNotEmpty() || model.account != null)) && this.isEmpty(),
                    onClick = {
                        onMenuOpenChange(false)
                        entry.onClick()
                    },
                ),
            )
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        promoted.forEach { tool ->
            SeamIconButton(
                icon = tool.icon,
                contentDescription = tool.label,
                onClick = tool.onClick,
                size = iconSize,
                iconSize = glyph,
                tint = if (tool.pressed) colors.accent else colors.primary.copy(alpha = 0.66f),
                container = if (tool.pressed) colors.accent.copy(alpha = 0.16f) else Color.Transparent,
                enabled = !tool.disabled,
            )
        }
        if (promoted.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(20.dp)
                    .background(colors.primary.copy(alpha = 0.14f)),
            )
        }
        SeamIconButton(FoliaIcons.Search, "搜索", actions.onSearch, size = iconSize, iconSize = glyph, tint = colors.primary.copy(alpha = 0.66f))
        SeamIconButton(FoliaIcons.Settings, "设置", actions.onSettings, size = iconSize, iconSize = glyph, tint = colors.primary.copy(alpha = 0.66f))
        SeamIconButton(FoliaIcons.PanelsTopLeft, "播放队列", actions.onQueue, size = iconSize, iconSize = glyph, tint = colors.primary.copy(alpha = 0.66f))
        Box {
            SeamIconButton(
                icon = FoliaIcons.MoreHoriz,
                contentDescription = "更多",
                onClick = onMore,
                size = iconSize,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.55f),
            )
            FoliaMenu(
                expanded = menuOpen,
                onDismiss = { onMenuOpenChange(false) },
                entries = menuEntries,
                style = FoliaMenuStyle.BravaisHome,
                anchor = seamMenuAnchor(FoliaMenuAnchor.BelowEnd, FoliaMenuAnchor.AboveEnd),
                anchorHeight = iconSize,
                menuWidth = 200.dp,
            )
        }
    }
}

/**
 * 首页宽信息条（major `BravaisSeamHomeWide`）：272dp，左书背（76）+ 右目录页（196）。
 * 书背：书库 / 折叠 / 竖排全名页签 / 账户 / 固定工具；目录页：当前组名 / 编号目录 / 直达 / 本页工具 / 过滤。
 */
@Composable
private fun HomeWideSeam(
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
) {
    val colors = FoliaTheme.colors
    val activeTab = model.tabs.firstOrNull { it.key == model.selectedTabKey }
    val activeSection = model.sections.firstOrNull { it.key == model.selectedSectionKey }
    // 宽信息条里在线组用 account，其它组（Folia 等）用 wideAccount（major `account ?? wideAccount`）。
    val wideAccount = model.account ?: model.wideAccount
    var menuOpen by remember { mutableStateOf(false) }
    val filter = model.filter
    val fixed = listOf(
        Triple(FoliaIcons.Search, "搜索", actions.onSearch),
        Triple(FoliaIcons.Settings, "设置", actions.onSettings),
        Triple(FoliaIcons.PanelsTopLeft, "播放队列", actions.onQueue),
    )

    Row(modifier = Modifier.fillMaxSize()) {
        // 书背
        Column(
            modifier = Modifier
                .width(76.dp)
                .fillMaxHeight()
                .padding(top = 18.dp, bottom = 80.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = model.title,
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 3.2.sp,
                maxLines = 1,
            )
            Spacer(Modifier.height(8.dp))
            SeamIconButton(
                icon = FoliaIcons.FoldHorizontal,
                contentDescription = "折叠到侧边",
                onClick = actions.onFold,
                size = 32.dp,
                iconSize = 15.dp,
                tint = colors.primary.copy(alpha = 0.55f),
            )
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                model.tabs.forEach { tab ->
                    val selected = tab.key == model.selectedTabKey
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
                            .semantics { contentDescription = tab.label }
                            .foliaClickable(enabled = !tab.disabled) { actions.onSelectTab(tab.key) }
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        VerticalText(
                            text = tab.label,
                            color = if (selected) colors.primary else colors.primary.copy(alpha = 0.55f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 16.5.sp,
                        )
                    }
                }
            }
            if (wideAccount != null) {
                SeamIconButton(
                    icon = FoliaIcons.Plug,
                    contentDescription = wideAccount.label,
                    onClick = wideAccount.onClick,
                    size = 32.dp,
                    iconSize = 15.dp,
                    tint = colors.primary.copy(alpha = 0.66f),
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                fixed.forEach { (icon, label, onClick) ->
                    SeamIconButton(icon, label, onClick, size = 32.dp, iconSize = 15.dp, tint = colors.primary.copy(alpha = 0.66f))
                }
                Box {
                    SeamIconButton(
                        icon = FoliaIcons.MoreHoriz,
                        contentDescription = "更多",
                        onClick = { menuOpen = !menuOpen },
                        size = 32.dp,
                        iconSize = 15.dp,
                        tint = colors.primary.copy(alpha = 0.55f),
                    )
                    FoliaMenu(
                        expanded = menuOpen,
                        onDismiss = { menuOpen = false },
                        entries = model.menu.map { entry ->
                            FoliaMenuEntry(
                                id = entry.id, label = entry.label, icon = entry.icon, danger = entry.danger,
                                disabled = entry.disabled, checked = entry.pressed, dividerBefore = entry.dividerBefore,
                                onClick = { menuOpen = false; entry.onClick() },
                            )
                        },
                        style = FoliaMenuStyle.BravaisHome,
                        anchor = FoliaMenuAnchor.AboveEnd,
                        anchorHeight = 32.dp,
                        menuWidth = 112.dp,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(colors.primary.copy(alpha = 0.08f)),
        )
        // 目录页
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 14.dp, end = 14.dp, top = 20.dp, bottom = 80.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = activeSection?.label ?: activeTab?.label ?: model.title,
                color = colors.primary,
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BravaisSeamReveal(value = model.scan?.takeIf { it.isNotBlank() }) { scan ->
                Text(
                    text = scan,
                    color = colors.primary.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                    lineHeight = (12 * 1.4f).sp,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
            }
            val secs = model.sections
            if (secs.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    secs.forEachIndexed { index, section ->
                        val selected = section.key == model.selectedSectionKey
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .foliaClickable(enabled = !section.disabled) { actions.onSelectSection(section.key) }
                                .padding(horizontal = 6.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = (index + 1).toString().padStart(2, '0'),
                                color = if (selected) colors.accent else colors.primary.copy(alpha = 0.42f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = section.label,
                                color = if (selected) colors.accent else colors.primary,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = sectionIcon(section.key),
                                contentDescription = null,
                                tint = if (selected) colors.accent else colors.primary.copy(alpha = 0.55f),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
            BravaisSeamReveal(value = model.manage) { manage ->
                HomeManageBar(
                    manage = manage,
                    horizontal = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                )
            }
            if (model.shortcuts.isNotEmpty()) {
                Text(
                    text = "直达",
                    color = colors.primary.copy(alpha = 0.42f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    model.shortcuts.forEach { shortcut ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .foliaClickable { shortcut.onClick() }
                                .padding(horizontal = 6.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(shortcut.icon, null, tint = colors.primary.copy(alpha = 0.62f), modifier = Modifier.size(15.dp))
                            Text(shortcut.label, color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (model.pageTools.isNotEmpty()) {
                Text(
                    text = "本页工具",
                    color = colors.primary.copy(alpha = 0.42f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    (model.pageTools.take(4) + fixed.map { (icon, label, onClick) -> BravaisHomeTool(label, label, icon, onClick = onClick) }).forEach { tool ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .foliaClickable(enabled = !tool.disabled) { tool.onClick() }
                                .padding(horizontal = 6.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(tool.icon, null, tint = if (tool.pressed) colors.accent else colors.primary.copy(alpha = 0.62f), modifier = Modifier.size(15.dp))
                            Text(tool.label, color = if (tool.pressed) colors.accent else colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            BravaisSeamReveal(
                value = filter?.takeIf { it.editing || it.query.isNotEmpty() },
                modifier = Modifier.fillMaxWidth(),
            ) { shownFilter ->
                SeamFilterField(filter = shownFilter, variant = SeamFilterVariant.Home)
            }
            if (!model.status.isNullOrBlank()) {
                BravaisSeamFlipText(flipKey = model.status, axis = BravaisSeamFlipAxis.Y) {
                    Text(
                        text = model.status,
                        color = colors.primary.copy(alpha = 0.55f),
                        fontSize = 12.sp,
                        lineHeight = (12 * 1.4f).sp,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    )
                }
            }
        }
    }
}

/** 全局搜索形态：书库 › 搜索 + 带框输入 + 说明 + 提交 / 关闭（major `BravaisSeamSearch`）。 */
@Composable
private fun HomeSearchSeam(
    model: BravaisHomeSeamModel,
    actions: BravaisHomeSeamActions,
    row: Boolean,
) {
    val colors = FoliaTheme.colors
    val search = model.search ?: return
    val content = @Composable {
        val input = @Composable {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.primary.copy(alpha = 0.05f))
                    .border(1.dp, if (search.query.isNotEmpty()) colors.accent else colors.primary.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
                    .padding(start = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(FoliaIcons.Search, null, tint = colors.primary.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (search.query.isEmpty()) {
                        Text(search.placeholder, color = colors.primary.copy(alpha = 0.42f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = search.query,
                        onValueChange = search.onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = colors.primary, fontSize = 16.sp),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search.onSubmit() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = search.submitLabel,
                    color = colors.onAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(colors.accent)
                        .foliaClickable { search.onSubmit() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        if (row) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SeamIconButton(FoliaIcons.ChevronLeft, "关闭搜索", search.onClose, size = 34.dp, iconSize = 16.dp)
                Text("${model.title} › ${search.title}", color = colors.primary.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1)
                Box(modifier = Modifier.weight(1f)) { input() }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SeamBackButton(onClick = search.onClose, contentDescription = "关闭搜索")
                    Text("${model.title} › ${search.title}", color = colors.primary.copy(alpha = 0.55f), fontSize = 11.sp, letterSpacing = 0.88.sp)
                }
                input()
                Text(search.hint, color = colors.primary.copy(alpha = 0.55f), fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
    content()
}
