package dev.folia.player.ui.feature.bravais

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.BravaisSeamAxis
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamTarget
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.domain.model.LibraryWallLookState
import dev.folia.domain.navigation.BravaisCrumb
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaMenu
import dev.folia.player.ui.kit.FoliaMenuAnchor
import dev.folia.player.ui.kit.FoliaMenuEntry
import dev.folia.player.ui.kit.FoliaMenuStyle
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 集合 / 歌单 / 探索缝（对齐 major `BravaisSeamContent` 的 FullSeam / SpineSeam、`BravaisSeamRow` 的
 * FullRow / SpineRow、`BravaisListPanel` 与 `bravaisCollection.css` / `bravaisSeamRow.css`）。
 *
 * 四套内容按 [BravaisSeamTarget.variant] + [BravaisSeamTarget.axis] 分派：
 * - FULL + X：竖完整信息条（300dp）——面包屑、过滤、竖排大标题、元数据、描述、状态、播放 / 入队、动作格；
 * - SPINE + X：竖书脊（64dp）——返回 / 折叠 / 竖排标题 / 计数 / 过滤中图标 / 播放 / 随机 / 展开；
 * - FULL + Y：横向完整信息条（212dp）——头行 + 标题 / 信息 / 动作三栏；窄于 600dp 收成上下两行、动作只留图标；
 * - SPINE + Y：横向书脊（52dp）——一行；窄于 600dp 不画计数；
 * - PANEL：列表面板（宽 = target.width）——关闭 / 面包屑 / 折叠、过滤、标题、计数、44dp 行、底部播放 / 入队。
 *
 * 只排内容，不画缝壳：纸色、阴影、翻牌沿用 [BravaisSeamShell]；菜单 / 按钮 / 输入位全部用公共零件，
 * 不另写按钮。底部留出播放条的安全区（竖完整 96、书脊 84），横条不给安全区。
 */

/**
 * 底部播放条占位：`BravaisSeamShell` 已让出系统栏，这里再给底部播放胶囊让一段（竖完整 / 面板 88dp、竖书脊 72dp）。
 * 横条不贴底，不需要；矮窗口（手机横屏）里收窄，免得把标题挤没。
 */
private val SeamFullBottomInset = 88.dp
private val SeamSpineBottomInset = 72.dp
private val SeamShortBottomInset = 52.dp

/** 竖缝矮于它时（手机横屏）收紧间距、隐藏/压缩描述，保证按钮不被裁掉。 */
private val SeamShortHeight = 560.dp

/** 横条窄于它时（手机竖屏）收成上下两行、动作只留图标（major 容器查询 `bravais-seam-row` 600px）。 */
private val SeamRowCompactWidth = 600.dp

@Composable
fun BravaisCollectionSeam(
    target: BravaisSeamTarget,
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    panel: BravaisListPanelModel? = null,
    look: LibraryWallLookState = LibraryWallLookState(),
    contentKey: Any? = null,
) {
    // 换层 / 换形态才翻；数据变化（计数、匹配数）不翻。调用方给了 contentKey 就听调用方的。
    val key = contentKey ?: "${model.title}|${target.variant.name}"
    BravaisSeamShell(target = target, look = look, contentKey = key) {
        when (target.variant) {
            BravaisSeamVariant.FULL ->
                if (target.axis == BravaisSeamAxis.Y) {
                    FullRowSeam(model, actions)
                } else {
                    FullVerticalSeam(model, actions)
                }

            BravaisSeamVariant.SPINE ->
                if (target.axis == BravaisSeamAxis.Y) {
                    SpineRowSeam(model, actions)
                } else {
                    SpineVerticalSeam(model, actions)
                }

            BravaisSeamVariant.PANEL ->
                if (panel != null) PanelSeam(model, actions, panel) else FullVerticalSeam(model, actions)

            BravaisSeamVariant.NONE -> Unit

            // 首页 / 搜索 / 宽信息条不归集合缝画；误用时按竖完整信息条兜底。
            else -> FullVerticalSeam(model, actions)
        }
    }
}

// ---------------------------------------------------------------------------
// 竖完整信息条（300dp）
// ---------------------------------------------------------------------------

@Composable
private fun FullVerticalSeam(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val short = maxHeight < SeamShortHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 22.dp, end = 22.dp, top = if (short) 12.dp else 22.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 14.dp),
        ) {
            CrumbsRow(model, actions)
            model.filter?.let { filter ->
                SeamFilterField(filter = filter, variant = SeamFilterVariant.Strip)
            }
            SeamTitleArea(
                title = model.title,
                color = primary,
                onCollapse = actions.onToggleLevel,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
            SeamRule(primary)
            if (model.meta.isNotBlank()) {
                Text(
                    text = model.meta,
                    color = soft,
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            model.description?.takeIf { it.isNotBlank() && !short }?.let { description ->
                SeamBlurb(
                    text = description,
                    color = soft,
                    collapsedLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            model.status?.takeIf { it.isNotBlank() }?.let { status ->
                Text(
                    text = status,
                    color = soft,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ScopeActionsRow(model, actions, Modifier.fillMaxWidth())
            QuickActionsRow(
                model = model,
                actions = actions,
                horizontal = false,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(if (short) SeamShortBottomInset else SeamFullBottomInset))
        }
    }
}

/** 面包屑行：返回 32 圆钮 + 面包屑（最小高 32，major `.bravais-seam-crumbs`）。 */
@Composable
private fun CrumbsRow(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SeamBackButton(onClick = actions.onBack)
        SeamCrumbs(
            crumbs = model.crumbs,
            onPopTo = actions.onPopTo,
            onExpand = actions.onExpandCrumbs,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 完整信息条的标题区（竖排）：上引号靠右、下引号靠左，中间竖排大标题（800、字号按字数收）。
 * 整块是「收起信息条」按钮；标题太长时在自己的区域内滚动，不挤出下面的按钮。
 */
@Composable
private fun SeamTitleArea(
    title: String,
    color: Color,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontSize = BravaisSeamSpec.fullTitleSize(title)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .foliaTap(onClick = onCollapse)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SeamQuote(closing = false, color = color, modifier = Modifier.align(Alignment.End))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                VerticalText(
                    text = title,
                    color = color,
                    fontSize = fontSize.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = (fontSize * 1.25f).sp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        SeamQuote(closing = true, color = color, modifier = Modifier.align(Alignment.Start))
    }
}

/** 标题下方的分隔线（currentColor 12%）。 */
@Composable
private fun SeamRule(color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(color.copy(alpha = 0.12f)),
    )
}

/** 「播放全部｜随机 + 加入队列」一行（major `.bravais-seam-actions.is-scope`）。 */
@Composable
private fun ScopeActionsRow(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SeamPlayScope(
            labels = model.scopeLabels,
            onPlay = actions.onPlay,
            onShuffle = actions.onShuffle,
        )
        SeamActionButton(
            text = model.scopeLabels.enqueue,
            icon = FoliaIcons.PlaylistAdd,
            onClick = actions.onEnqueue,
        )
    }
}

// ---------------------------------------------------------------------------
// 书脊（竖 64dp）
// ---------------------------------------------------------------------------

@Composable
private fun SpineVerticalSeam(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    val titleSize = BravaisSeamSpec.spineTitleSize(model.title)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val short = maxHeight < SeamShortHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 8.dp, top = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 12.dp),
        ) {
            SeamIconButton(
                icon = FoliaIcons.ChevronLeft,
                contentDescription = "返回",
                onClick = actions.onBack,
                size = 36.dp,
                iconSize = 16.dp,
            )
            SeamIconButton(
                icon = FoliaIcons.FoldHorizontal,
                contentDescription = "折叠到侧边",
                onClick = actions.onFold,
                size = 36.dp,
                iconSize = 16.dp,
            )
            // 标题 / 计数 / 过滤图标放在可伸缩的滚动区里：矮窗口（手机横屏）也不把底部动作挤出缝。
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 12.dp),
            ) {
                // 书脊标题：点一下展开成完整信息条。
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .foliaClickable(onClick = actions.onToggleLevel)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    VerticalText(
                        text = model.title,
                        color = primary,
                        fontSize = titleSize.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = (titleSize * 1.25f).sp,
                    )
                }
                if (model.meta.isNotBlank()) {
                    VerticalText(
                        text = model.meta,
                        color = soft,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    )
                }
                // 过滤中：书脊放不下输入框，只留一个强调色漏斗图标；点了临时展开（调用方把等级抬到 FULL 并聚焦输入位）。
                model.filter?.takeIf { it.query.isNotEmpty() }?.let { filter ->
                    SeamIconButton(
                        icon = FoliaIcons.ListFilter,
                        contentDescription = filter.placeholder,
                        onClick = { filter.onEditingChange(true) },
                        size = 36.dp,
                        iconSize = 16.dp,
                        tint = colors.accent,
                        container = colors.accent.copy(alpha = 0.14f),
                    )
                }
            }
            SeamIconButton(
                icon = FoliaIcons.PlayArrow,
                contentDescription = model.scopeLabels.play,
                onClick = actions.onPlay,
                size = 36.dp,
                iconSize = 16.dp,
            )
            SeamIconButton(
                icon = FoliaIcons.Shuffle,
                contentDescription = model.scopeLabels.shuffle,
                onClick = actions.onShuffle,
                size = 36.dp,
                iconSize = 16.dp,
            )
            SeamIconButton(
                icon = FoliaIcons.OpenInFull,
                contentDescription = "展开信息条",
                onClick = actions.onToggleLevel,
                size = 36.dp,
                iconSize = 16.dp,
            )
            Spacer(Modifier.height(if (short) SeamShortBottomInset else SeamSpineBottomInset))
        }
    }
}

// ---------------------------------------------------------------------------
// 横向完整信息条（212dp）
// ---------------------------------------------------------------------------

@Composable
private fun FullRowSeam(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (maxWidth < SeamRowCompactWidth) {
            FullRowCompact(model, actions)
        } else {
            FullRowWide(model, actions)
        }
    }
}

/** 宽屏横条：头行（面包屑 + 右侧过滤）+ 标题 / 信息 / 动作三栏（major `.bravais-seam-row.is-full`）。 */
@Composable
private fun FullRowWide(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SeamBackButton(onClick = actions.onBack)
                SeamCrumbs(
                    crumbs = model.crumbs,
                    onPopTo = actions.onPopTo,
                    onExpand = actions.onExpandCrumbs,
                    modifier = Modifier.weight(1f),
                )
            }
            model.filter?.let { filter ->
                SeamFilterField(
                    filter = filter,
                    variant = SeamFilterVariant.Strip,
                    modifier = Modifier.widthIn(min = 180.dp, max = 320.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            RowTitleArea(
                title = model.title,
                color = primary,
                onCollapse = actions.onToggleLevel,
                modifier = Modifier.weight(1f, fill = false),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.Start,
            ) {
                if (model.meta.isNotBlank()) {
                    Text(
                        text = model.meta,
                        color = soft,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                model.description?.takeIf { it.isNotBlank() }?.let { description ->
                    SeamBlurb(
                        text = description,
                        color = soft,
                        collapsedLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                model.status?.takeIf { it.isNotBlank() }?.let { status ->
                    Text(
                        text = status,
                        color = soft,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.End,
            ) {
                ScopeActionsRow(model, actions)
                QuickActionsRow(model = model, actions = actions, horizontal = true)
            }
        }
    }
}

/**
 * 窄横条（手机竖屏，< 600dp）：上面一行标题（引号隐藏、26sp 单行），下面左边计数 / 简介、右边一排只有图标的动作；
 * 面包屑与过滤位共用头行。
 */
@Composable
private fun FullRowCompact(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 30.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SeamBackButton(onClick = actions.onBack)
                SeamCrumbs(
                    crumbs = model.crumbs,
                    onPopTo = actions.onPopTo,
                    onExpand = actions.onExpandCrumbs,
                    modifier = Modifier.weight(1f),
                )
            }
            model.filter?.let { filter ->
                SeamFilterField(
                    filter = filter,
                    variant = SeamFilterVariant.Strip,
                    modifier = Modifier.weight(0.85f),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .foliaTap(onClick = actions.onToggleLevel)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = model.title,
                color = primary,
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 30.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.Start,
            ) {
                if (model.meta.isNotBlank()) {
                    Text(
                        text = model.meta,
                        color = soft,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                model.description?.takeIf { it.isNotBlank() }?.let { description ->
                    SeamBlurb(
                        text = description,
                        color = soft,
                        collapsedLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                model.status?.takeIf { it.isNotBlank() }?.let { status ->
                    Text(
                        text = status,
                        color = soft,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            // 动作只留图标（文字进 contentDescription / aria-label）。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SeamIconButton(
                    icon = FoliaIcons.PlayArrow,
                    contentDescription = model.scopeLabels.play,
                    onClick = actions.onPlay,
                    size = 36.dp,
                    iconSize = 16.dp,
                )
                SeamIconButton(
                    icon = FoliaIcons.Shuffle,
                    contentDescription = model.scopeLabels.shuffle,
                    onClick = actions.onShuffle,
                    size = 36.dp,
                    iconSize = 16.dp,
                )
                SeamIconButton(
                    icon = FoliaIcons.PlaylistAdd,
                    contentDescription = model.scopeLabels.enqueue,
                    onClick = actions.onEnqueue,
                    size = 36.dp,
                    iconSize = 16.dp,
                )
                QuickActionsRow(model = model, actions = actions, horizontal = true)
            }
        }
    }
}

/** 横条里的标题区：前引号 + 横排大标题（最多两行）+ 后引号，整块点一下收成书脊。 */
@Composable
private fun RowTitleArea(
    title: String,
    color: Color,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontSize = BravaisSeamSpec.rowTitleSize(title, 40, 20)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .foliaTap(onClick = onCollapse)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SeamQuote(closing = true, color = color)
        Text(
            text = title,
            color = color,
            fontSize = fontSize.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = (fontSize * 1.15f).sp,
            letterSpacing = (fontSize * 0.01f).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        SeamQuote(closing = false, color = color)
    }
}

// ---------------------------------------------------------------------------
// 横向书脊（52dp）
// ---------------------------------------------------------------------------

@Composable
private fun SpineRowSeam(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    val titleSize = BravaisSeamSpec.rowTitleSize(model.title, 20, 15)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = maxWidth < SeamRowCompactWidth
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 12.dp else 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            SeamIconButton(
                icon = FoliaIcons.ChevronLeft,
                contentDescription = "返回",
                onClick = actions.onBack,
                size = 34.dp,
                iconSize = 16.dp,
            )
            SeamIconButton(
                icon = FoliaIcons.FoldHorizontal,
                contentDescription = "折叠到侧边",
                onClick = actions.onFold,
                size = 34.dp,
                iconSize = 16.dp,
            )
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
            ) {
                Text(
                    text = model.title,
                    color = primary,
                    fontSize = titleSize.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(8.dp))
                        .foliaClickable(onClick = actions.onToggleLevel)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
                if (!compact && model.meta.isNotBlank()) {
                    Text(
                        text = model.meta,
                        color = soft,
                        fontSize = 12.sp,
                        letterSpacing = 0.72.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 110.dp),
                    )
                }
            }
            model.filter?.takeIf { it.query.isNotEmpty() }?.let { filter ->
                SeamIconButton(
                    icon = FoliaIcons.ListFilter,
                    contentDescription = filter.placeholder,
                    onClick = { filter.onEditingChange(true) },
                    size = 34.dp,
                    iconSize = 16.dp,
                    tint = colors.accent,
                    container = colors.accent.copy(alpha = 0.14f),
                )
            }
            SeamIconButton(
                icon = FoliaIcons.PlayArrow,
                contentDescription = model.scopeLabels.play,
                onClick = actions.onPlay,
                size = 34.dp,
                iconSize = 16.dp,
            )
            SeamIconButton(
                icon = FoliaIcons.Shuffle,
                contentDescription = model.scopeLabels.shuffle,
                onClick = actions.onShuffle,
                size = 34.dp,
                iconSize = 16.dp,
            )
            SeamIconButton(
                icon = FoliaIcons.OpenInFull,
                contentDescription = "展开信息条",
                onClick = actions.onToggleLevel,
                size = 34.dp,
                iconSize = 16.dp,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 列表面板（宽 = target.width）
// ---------------------------------------------------------------------------

@Composable
private fun PanelSeam(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    panel: BravaisListPanelModel,
) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    val title = panel.title.ifBlank { model.title }
    val metaText = panel.meta.ifBlank { model.meta }
    // 面板开着时面包屑多一级「列表」；调用方已经带 Panel 就不重复加。
    val panelCrumbs = remember(model.crumbs, model.listLabel) {
        if (model.crumbs.any { it is BravaisCrumb.Panel }) {
            model.crumbs
        } else {
            model.crumbs + BravaisCrumb.Panel(model.listLabel ?: "列表")
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 22.dp, end = 22.dp, top = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SeamBackButton(onClick = panel.onClose, contentDescription = "关闭列表")
            SeamCrumbs(
                crumbs = panelCrumbs,
                onPopTo = actions.onPopTo,
                onExpand = actions.onExpandCrumbs,
                modifier = Modifier.weight(1f),
            )
            SeamLevelButton(text = "折叠", onClick = actions.onFold)
        }
        model.filter?.let { filter ->
            SeamFilterField(filter = filter, variant = SeamFilterVariant.Panel)
        }
        Text(
            text = title,
            color = primary,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 27.6.sp,
            letterSpacing = (-0.24).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (metaText.isNotBlank()) {
            Text(
                text = metaText,
                color = soft,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (panel.items.isEmpty()) {
            Text(
                text = panel.emptyLabel,
                color = soft,
                fontSize = 12.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
            Spacer(Modifier.weight(1f))
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 0.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(panel.items) { item ->
                    PanelRow(item = item, panel = panel, primary = primary, soft = soft, accent = colors.accent)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SeamPlayScope(
                labels = model.scopeLabels,
                onPlay = actions.onPlay,
                onShuffle = actions.onShuffle,
            )
            SeamActionButton(
                text = model.scopeLabels.enqueue,
                icon = FoliaIcons.PlaylistAdd,
                onClick = actions.onEnqueue,
            )
        }
        Spacer(Modifier.height(SeamFullBottomInset))
    }
}

/** 列表行（44dp）：序号徽标 4ch、标题 / 副题、时长；当前行序号用强调色；点一行播放。 */
@Composable
private fun PanelRow(
    item: BravaisListPanelItem,
    panel: BravaisListPanelModel,
    primary: Color,
    soft: Color,
    accent: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .foliaTap { panel.onPlay(item.key) }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = item.badge,
            color = if (item.current) accent else soft,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.88.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(30.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = item.title,
                color = primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    color = soft,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (item.time.isNotBlank()) {
            Text(
                text = item.time,
                color = soft,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 动作格（列表 + 「⋯ 更多」）+ 菜单
// ---------------------------------------------------------------------------

/**
 * 动作格：固定的「列表」（集合有列表面板时才画）与「⋯ 更多」。
 * 菜单项 = 模型里的低频集合动作 + 末尾分隔的「折叠到侧边」（major `BravaisSeamCollectionMenu`）。
 * 竖缝向上弹；横条简化为一律向下弹（major 横条在视口上半时向下、下半时向上，这里不拿视口半高）。
 */
@Composable
private fun QuickActionsRow(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    horizontal: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    var menuOpen by remember { mutableStateOf(false) }
    val listLabel = model.listLabel
    val openList = actions.onOpenList
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (listLabel != null && openList != null) {
            SeamIconButton(
                icon = FoliaIcons.List,
                contentDescription = listLabel,
                onClick = openList,
                size = 36.dp,
                iconSize = 18.dp,
                tint = primary.copy(alpha = 0.8f),
            )
        }
        Box {
            SeamIconButton(
                icon = FoliaIcons.MoreHoriz,
                contentDescription = "更多",
                onClick = { menuOpen = !menuOpen },
                size = 36.dp,
                iconSize = 18.dp,
                tint = primary.copy(alpha = if (menuOpen) 1f else 0.8f),
                container = if (menuOpen) primary.copy(alpha = 0.16f) else Color.Transparent,
            )
            FoliaMenu(
                expanded = menuOpen,
                onDismiss = { menuOpen = false },
                entries = buildCollectionMenuEntries(model, actions) { menuOpen = false },
                style = FoliaMenuStyle.BravaisSeam,
                anchor = if (horizontal) FoliaMenuAnchor.BelowEnd else FoliaMenuAnchor.AboveEnd,
                anchorHeight = 36.dp,
                minWidth = if (horizontal) 200.dp else 176.dp,
            )
        }
    }
}

private fun buildCollectionMenuEntries(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    close: () -> Unit,
): List<FoliaMenuEntry> = buildList {
    model.menu.forEach { item ->
        add(
            FoliaMenuEntry(
                id = item.id,
                label = item.label,
                icon = item.icon,
                danger = item.danger,
                disabled = item.disabled,
                dividerBefore = item.dividerBefore,
                onClick = {
                    close()
                    item.onClick()
                },
            ),
        )
    }
    add(
        FoliaMenuEntry(
            id = "hide",
            label = "折叠到侧边",
            dividerBefore = model.menu.isNotEmpty(),
            onClick = {
                close()
                actions.onFold()
            },
        ),
    )
}
