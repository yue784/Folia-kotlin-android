package dev.folia.player.ui.feature.bravais

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.BravaisMotion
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
import dev.folia.player.ui.kit.FoliaSelect
import dev.folia.player.ui.kit.FoliaSelectOption
import dev.folia.player.ui.kit.FoliaTextField
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMorph
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay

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

// ---------------------------------------------------------------------------
// 缝的附加状态（表单 / 删除模式 / 重新拉取 / 本地排序）
// 这些是集合 / 歌单 / 探索三个屏幕投影给缝的附加模型；缝只读、只调，不自己发明数据。
// ---------------------------------------------------------------------------

/** 表单里可选的一张歌单（major pick-playlist 表单的行）。 */
data class BravaisSeamPlaylistOption(
    val id: String,
    val name: String,
    val detail: String = "",
)

/**
 * 缝内的表单态（major `BravaisSeamFormView`）：集合层 / 歌手页的整条缝原地翻成输入框 / 确认 / 选择列表，
 * 完成或取消后再翻回。不是导航，不写返回栈；返回 / Esc 先撤销它（选择态里展开的「新建歌单」先收起输入框）。
 */
sealed interface BravaisSeamFormUi {
    val title: String
    val message: String?
    val pending: Boolean
    val error: String?
    val cancelLabel: String
    val onCancel: () -> Unit

    /** 横排输入框（初值是现在的名字），提交时把值交给 [onSubmit]。 */
    data class Rename(
        override val title: String,
        override val cancelLabel: String,
        override val onCancel: () -> Unit,
        val initial: String,
        val placeholder: String,
        val submitLabel: String,
        val onSubmit: (String) -> Unit,
        override val message: String? = null,
        override val pending: Boolean = false,
        override val error: String? = null,
    ) : BravaisSeamFormUi

    /** 删除确认：标题 + 说明 +「删除 / 取消」；确认键是危险主按钮。 */
    data class ConfirmDelete(
        override val title: String,
        override val cancelLabel: String,
        override val onCancel: () -> Unit,
        val submitLabel: String,
        val onSubmit: () -> Unit,
        override val message: String? = null,
        override val pending: Boolean = false,
        override val error: String? = null,
    ) : BravaisSeamFormUi

    /**
     * 选歌单（major pick-playlist）：可选的歌单行 + 顶上「新建歌单…」在同一个表单里展开输入框。
     * [creating] 由宿主持有（返回 / Esc 先收起新建输入框再撤销整个表单）。
     */
    data class PickPlaylist(
        override val title: String,
        override val cancelLabel: String,
        override val onCancel: () -> Unit,
        val playlists: List<BravaisSeamPlaylistOption>,
        val creating: Boolean,
        val createLabel: String?,
        val placeholder: String,
        val submitLabel: String,
        val emptyLabel: String?,
        val onPick: (String) -> Unit,
        val onStartCreate: (() -> Unit)?,
        val onCreate: (String) -> Unit,
        override val message: String? = null,
        override val pending: Boolean = false,
        override val error: String? = null,
    ) : BravaisSeamFormUi
}

/**
 * 列表面板的删除模式（major `BravaisDeleteMode` + `bravais-delete-bar`）：
 * 已移出几首 · 撤销 · 重做 · 完成；每行末尾一个 X。调用方持状态（草稿 / 撤销 / 重做），交换出最终提交。
 */
class BravaisDeleteModeUi(
    val title: String,
    val status: String,
    val doneLabel: String,
    val undoLabel: String,
    val redoLabel: String,
    val canUndo: Boolean,
    val canRedo: Boolean,
    /** 按列表行 / 磁贴的 key 移出（调用方映射到歌单条目 key）。 */
    val onRemove: (String) -> Unit,
    /** 移出按钮的无障碍名：给行标题，返回「从歌单移出「标题」」。 */
    val removeLabel: (String) -> String,
    val onUndo: () -> Unit,
    val onRedo: () -> Unit,
    val onDone: () -> Unit,
)

/** 列表面板里的本地文件夹排序（major `.bravais-panel-tools`）：排序项下拉 + 方向切换。 */
class BravaisPanelSortUi(
    val field: String,
    val options: List<FoliaSelectOption>,
    val ascending: Boolean,
    val directionLabel: String,
    val onField: (String) -> Unit,
    val onToggleDirection: () -> Unit,
)

/** 元数据行上的「重新拉取」（major `BravaisSeamMetaLine` 的 reload 分支）：整行是按钮，计数后跟刷新图标。 */
class BravaisMetaReloadUi(
    val label: String,
    val pending: Boolean,
    val enabled: Boolean,
    val onReload: () -> Unit,
)

@Composable
fun BravaisCollectionSeam(
    target: BravaisSeamTarget,
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    panel: BravaisListPanelModel? = null,
    look: LibraryWallLookState = LibraryWallLookState(),
    contentKey: Any? = null,
    /** 表单态的投影：非空时整条缝翻成表单（优先于面板 / 书本形态）。 */
    form: BravaisSeamFormUi? = null,
    /** 列表面板的删除模式（歌单曲目移出）；非空时面板显示模式栏与每行 X，底部播放 / 入队收起。 */
    deleteMode: BravaisDeleteModeUi? = null,
    /** 面板底部「移除歌曲」入口；deleteMode 非空或这里为 null 时不画。 */
    enterDelete: BravaisEnterDeleteUi? = null,
    /** 元数据行上的「重新拉取」。 */
    metaReload: BravaisMetaReloadUi? = null,
    /** 本地文件夹列表面板的排序工具。 */
    sort: BravaisPanelSortUi? = null,
    /** 专辑 / 歌手海报（target.variant == POSTER 时渲染）；null = 不画海报，按普通缝兜底。 */
    poster: BravaisPosterUi? = null,
    /** 面板行单击定位（major：单击行把墙上对应卡展开并居中；双击才播放）。null = 单击仍播放。 */
    onLocateItem: ((String) -> Unit)? = null,
) {
    // 海报：整条缝换成凝彩海报，自己画纸 / 色块与安全区，不走 BravaisSeamShell。
    if (target.variant == BravaisSeamVariant.POSTER && form == null && poster != null) {
        BravaisSeamPoster(model = model, actions = actions, poster = poster, look = look)
        return
    }
    // 换层 / 换形态才翻；数据变化（计数、匹配数）不翻。调用方给了 contentKey 就听调用方的。
    val key = contentKey ?: "${model.title}|${target.variant.name}"
    BravaisSeamShell(target = target, look = look, contentKey = key) {
        when {
            form != null -> SeamFormView(form)
            // 表单目标但宿主没给表单模型（理论不可达）：不翻成空白，按当前等级内容兜底。
            target.variant == BravaisSeamVariant.FORM -> FullVerticalSeam(model, actions, metaReload)
            else -> when (target.variant) {
                BravaisSeamVariant.FULL ->
                    if (target.axis == BravaisSeamAxis.Y) {
                        FullRowSeam(model, actions, metaReload)
                    } else {
                        FullVerticalSeam(model, actions, metaReload)
                    }

                BravaisSeamVariant.SPINE ->
                    if (target.axis == BravaisSeamAxis.Y) {
                        SpineRowSeam(model, actions)
                    } else {
                        SpineVerticalSeam(model, actions)
                    }

                BravaisSeamVariant.PANEL ->
                    if (panel != null) {
                        PanelSeam(model, actions, panel, deleteMode, enterDelete, metaReload, sort)
                    } else {
                        FullVerticalSeam(model, actions, metaReload)
                    }

                BravaisSeamVariant.NONE -> Unit

                // 首页 / 搜索 / 宽信息条不归集合缝画；误用时按竖完整信息条兜底。
                else -> FullVerticalSeam(model, actions, metaReload)
            }
        }
    }
}

/** 面板底部进入删除模式的入口（major `entries.enterDeleteMode`）。 */
class BravaisEnterDeleteUi(
    val label: String,
    val enabled: Boolean,
    val onEnter: () -> Unit,
)

// ---------------------------------------------------------------------------
// 竖完整信息条（300dp）
// ---------------------------------------------------------------------------

@Composable
private fun FullVerticalSeam(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    metaReload: BravaisMetaReloadUi? = null,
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
            if (model.meta.isNotBlank() || metaReload != null) {
                SeamMetaText(
                    meta = model.meta,
                    color = soft,
                    reload = metaReload,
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
                BravaisSeamFlipText(flipKey = status, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = status,
                        color = soft,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
            ScopeActionsRow(model, actions, Modifier.fillMaxWidth())
            QuickActionsRow(
                model = model,
                actions = actions,
                horizontal = false,
                modifier = Modifier.fillMaxWidth(),
            )
            BravaisSeamNoticeView(notice = model.notice, modifier = Modifier.fillMaxWidth())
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
            expanded = model.crumbsExpanded,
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
        // 矮窗口（手机横屏）：整套收紧——按钮 36→30、间距 12→6、顶部 16→8、标题封顶 20sp、计数 11→9sp，
        // 底部让位 72→48；固定占位从约 344dp 降到 238dp，436dp 高的横屏里标题能完整显示、计数可滚动看到。
        val iconButton = if (short) 30.dp else 36.dp
        val iconGlyph = if (short) 14.dp else 16.dp
        val gap = if (short) 6.dp else 12.dp
        val topPad = if (short) 8.dp else 16.dp
        val titleFont = if (short) minOf(titleSize, 20) else titleSize
        val metaFont = if (short) 9.sp else 11.sp
        val metaLine = if (short) 11.sp else 14.sp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 8.dp, top = topPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            SeamIconButton(
                icon = FoliaIcons.ChevronLeft,
                contentDescription = "返回",
                onClick = actions.onBack,
                size = iconButton,
                iconSize = iconGlyph,
            )
            SeamIconButton(
                icon = FoliaIcons.FoldHorizontal,
                contentDescription = "折叠到侧边",
                onClick = actions.onFold,
                size = iconButton,
                iconSize = iconGlyph,
            )
            // 标题 / 计数 / 过滤图标放在可伸缩的滚动区里：矮窗口（手机横屏）也不把底部动作挤出缝。
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(gap),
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
                        fontSize = titleFont.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = (titleFont * 1.25f).sp,
                    )
                }
                if (model.meta.isNotBlank()) {
                    BravaisSeamFlipText(flipKey = model.meta, axis = BravaisSeamFlipAxis.Y) {
                        VerticalText(
                            text = model.meta,
                            color = soft,
                            fontSize = metaFont,
                            lineHeight = metaLine,
                        )
                    }
                }
                // 过滤中：书脊放不下输入框，只留一个强调色漏斗图标；点了临时展开（调用方把等级抬到 FULL 并聚焦输入位）。
                model.filter?.takeIf { it.query.isNotEmpty() }?.let { filter ->
                    SeamIconButton(
                        icon = FoliaIcons.ListFilter,
                        contentDescription = filter.placeholder,
                        onClick = { filter.onEditingChange(true) },
                        size = iconButton,
                        iconSize = iconGlyph,
                        tint = colors.accent,
                        container = colors.accent.copy(alpha = 0.14f),
                    )
                }
            }
            SeamIconButton(
                icon = FoliaIcons.PlayArrow,
                contentDescription = model.scopeLabels.play,
                onClick = actions.onPlay,
                size = iconButton,
                iconSize = iconGlyph,
            )
            SeamIconButton(
                icon = FoliaIcons.Shuffle,
                contentDescription = model.scopeLabels.shuffle,
                onClick = actions.onShuffle,
                size = iconButton,
                iconSize = iconGlyph,
            )
            SeamIconButton(
                icon = FoliaIcons.OpenInFull,
                contentDescription = "展开信息条",
                onClick = actions.onToggleLevel,
                size = iconButton,
                iconSize = iconGlyph,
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
    metaReload: BravaisMetaReloadUi? = null,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (maxWidth < SeamRowCompactWidth) {
            FullRowCompact(model, actions, metaReload)
        } else {
            FullRowWide(model, actions, metaReload)
        }
    }
}

/** 宽屏横条：头行（面包屑 + 右侧过滤）+ 标题 / 信息 / 动作三栏（major `.bravais-seam-row.is-full`）。 */
@Composable
private fun FullRowWide(
    model: BravaisCollectionSeamModel,
    actions: BravaisCollectionSeamActions,
    metaReload: BravaisMetaReloadUi? = null,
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
                    expanded = model.crumbsExpanded,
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
                if (model.meta.isNotBlank() || metaReload != null) {
                    SeamMetaText(
                        meta = model.meta,
                        color = soft,
                        reload = metaReload,
                        maxLines = 2,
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
                    BravaisSeamFlipText(flipKey = status, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = status,
                            color = soft,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
        BravaisSeamNoticeView(notice = model.notice, modifier = Modifier.fillMaxWidth())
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
    metaReload: BravaisMetaReloadUi? = null,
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
                    expanded = model.crumbsExpanded,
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
                if (model.meta.isNotBlank() || metaReload != null) {
                    SeamMetaText(
                        meta = model.meta,
                        color = soft,
                        reload = metaReload,
                        maxLines = 2,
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
                    BravaisSeamFlipText(flipKey = status, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = status,
                            color = soft,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
        BravaisSeamNoticeView(notice = model.notice, modifier = Modifier.fillMaxWidth())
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
                    BravaisSeamFlipText(flipKey = model.meta, modifier = Modifier.widthIn(max = 110.dp)) {
                        Text(
                            text = model.meta,
                            color = soft,
                            fontSize = 12.sp,
                            letterSpacing = 0.72.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
    deleteMode: BravaisDeleteModeUi? = null,
    enterDelete: BravaisEnterDeleteUi? = null,
    metaReload: BravaisMetaReloadUi? = null,
    sort: BravaisPanelSortUi? = null,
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
        if (metaText.isNotBlank() || metaReload != null) {
            SeamMetaText(
                meta = metaText,
                color = soft,
                reload = metaReload,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // 删除模式栏（major `.bravais-delete-bar`）：标题 + 已移出几首 / 提示 + 撤销 · 重做 · 完成。
        if (deleteMode != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = deleteMode.title,
                        color = primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        text = deleteMode.status,
                        color = soft,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        maxLines = 2,
                    )
                }
                SeamIconButton(
                    icon = FoliaIcons.Undo,
                    contentDescription = deleteMode.undoLabel,
                    onClick = deleteMode.onUndo,
                    enabled = deleteMode.canUndo,
                    size = 34.dp,
                    iconSize = 16.dp,
                )
                SeamIconButton(
                    icon = FoliaIcons.Redo,
                    contentDescription = deleteMode.redoLabel,
                    onClick = deleteMode.onRedo,
                    enabled = deleteMode.canRedo,
                    size = 34.dp,
                    iconSize = 16.dp,
                )
                SeamActionButton(
                    text = deleteMode.doneLabel,
                    icon = FoliaIcons.Check,
                    onClick = deleteMode.onDone,
                    primary = true,
                )
            }
        }
        // 本地文件夹的排序工具（major `.bravais-panel-tools`）：排序项下拉 + 升 / 降序切换。
        if (sort != null && deleteMode == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FoliaSelect(
                    value = sort.field,
                    options = sort.options,
                    onSelect = sort.onField,
                    modifier = Modifier.weight(1f),
                    contentDescription = "排序方式",
                )
                SeamIconButton(
                    icon = if (sort.ascending) FoliaIcons.ArrowUpNarrowWide else FoliaIcons.ArrowDownWideNarrow,
                    contentDescription = sort.directionLabel,
                    onClick = sort.onToggleDirection,
                    size = 34.dp,
                    iconSize = 16.dp,
                )
            }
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
                items(panel.items, key = { it.key }) { item ->
                    PanelRow(
                        item = item,
                        panel = panel,
                        primary = primary,
                        soft = soft,
                        accent = colors.accent,
                        deleteMode = deleteMode,
                    )
                }
            }
        }
        if (deleteMode == null) {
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
                enterDelete?.let { enter ->
                    SeamActionButton(
                        text = enter.label,
                        icon = FoliaIcons.ListX,
                        enabled = enter.enabled,
                        onClick = enter.onEnter,
                    )
                }
            }
        }
        Spacer(Modifier.height(SeamFullBottomInset))
    }
}

/** 列表行（44dp）：序号徽标 4ch、标题 / 副题、时长；当前行序号用强调色；点一行播放；删除模式末尾一个 X。 */
@Composable
private fun PanelRow(
    item: BravaisListPanelItem,
    panel: BravaisListPanelModel,
    primary: Color,
    soft: Color,
    accent: Color,
    deleteMode: BravaisDeleteModeUi? = null,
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
        if (deleteMode != null) {
            SeamIconButton(
                icon = FoliaIcons.Close,
                contentDescription = deleteMode.removeLabel(item.title),
                onClick = { deleteMode.onRemove(item.key) },
                size = 28.dp,
                iconSize = 14.dp,
                tint = soft,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 缝内表单（major BravaisSeamFormView）：改名 / 删除确认 / 选歌单（含新建）
// ---------------------------------------------------------------------------

@Composable
private fun SeamFormView(form: BravaisSeamFormUi) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 22.dp, end = 22.dp, top = 76.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = form.title,
            color = primary,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 26.4.sp,
            letterSpacing = (-0.22).sp,
            modifier = Modifier.fillMaxWidth(),
        )
        form.message?.takeIf { it.isNotBlank() }?.let { message ->
            Text(
                text = message,
                color = soft,
                fontSize = 13.sp,
                lineHeight = 21.sp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        when (form) {
            is BravaisSeamFormUi.Rename -> SeamFormRename(form)
            is BravaisSeamFormUi.ConfirmDelete -> SeamFormConfirmDelete(form)
            is BravaisSeamFormUi.PickPlaylist -> SeamFormPickPlaylist(form)
        }
        form.error?.takeIf { it.isNotBlank() }?.let { error ->
            SeamFormError(error, colors.error, seamReducedTransitions())
        }
    }
}

/** 缝内表单错误（major `.bravais-seam .bravais-form-error`）：自下 6dp 升起 200ms，降级只淡入。 */
@Composable
private fun SeamFormError(text: String, color: Color, reduced: Boolean) {
    val enter = rememberSeamEntrance(BravaisMotion.SEAM_FORM_ERROR_MS, reduced = reduced)
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .seamSlideIn(enter, fromY = BravaisMotion.SEAM_REVEAL_SHIFT.dp, reduced = reduced),
    )
}

@Composable
private fun seamReducedTransitions(): Boolean = BravaisMotion.resolveReducedTransitions(
    LocalReducedMotion.current,
    LocalReducedMorph.current || LocalReducedTransitionOverlay.current,
)

/** 表单里的输入框（major `bravais-form-input`）：自动聚焦、Enter 提交；复用 kit 的 FoliaTextField，不另画输入框。 */
@Composable
private fun SeamFormInput(
    initial: String,
    placeholder: String,
    submitLabel: String,
    cancelLabel: String,
    pending: Boolean,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val focusRequester = remember { FocusRequester() }
    var value by remember(initial) { mutableStateOf(initial) }
    var localError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    fun submit() {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            localError = "名字不能为空"
            return
        }
        localError = null
        if (!pending) onSubmit(trimmed)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FoliaTextField(
            value = value,
            onValueChange = { value = it; localError = null },
            modifier = Modifier.fillMaxWidth(),
            placeholder = placeholder,
            enabled = !pending,
            height = 40.dp,
            onDone = { submit() },
            contentDescription = placeholder,
            focusRequester = focusRequester,
        )
        localError?.let { error ->
            SeamFormError(error, colors.error, seamReducedTransitions())
        }
        // 表单按钮：与缝里其它动作同一个 chrome 按钮（44 高、15sp、圆角 12），主按钮 16% 底。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SeamActionButton(
                text = submitLabel,
                onClick = { submit() },
                enabled = !pending,
                primary = true,
                height = 44.dp,
                fontSize = 15.sp,
            )
            SeamActionButton(
                text = cancelLabel,
                onClick = onCancel,
                enabled = !pending,
                height = 44.dp,
                fontSize = 15.sp,
            )
        }
    }
}

@Composable
private fun SeamFormRename(form: BravaisSeamFormUi.Rename) {
    SeamFormInput(
        initial = form.initial,
        placeholder = form.placeholder,
        submitLabel = form.submitLabel,
        cancelLabel = form.cancelLabel,
        pending = form.pending,
        onSubmit = form.onSubmit,
        onCancel = form.onCancel,
    )
}

@Composable
private fun SeamFormConfirmDelete(form: BravaisSeamFormUi.ConfirmDelete) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SeamActionButton(
            text = form.submitLabel,
            onClick = form.onSubmit,
            enabled = !form.pending,
            primary = true,
            danger = true,
            height = 44.dp,
            fontSize = 15.sp,
        )
        SeamActionButton(
            text = form.cancelLabel,
            onClick = form.onCancel,
            enabled = !form.pending,
            height = 44.dp,
            fontSize = 15.sp,
        )
    }
}

/**
 * 选歌单（major pick-playlist）：新建态与列表态二选一；「新建歌单…」在同一个表单里展开输入框，
 * 取消新建回到列表，取消列表才撤销整个表单。
 */
@Composable
private fun ColumnScope.SeamFormPickPlaylist(form: BravaisSeamFormUi.PickPlaylist) {
    val colors = FoliaTheme.colors
    val primary = colors.primary
    val soft = primary.copy(alpha = 0.55f)
    // 「新建歌单…」与展开的输入框之间整块翻牌（major `BravaisSeamFormView` 的 `BravaisSeamFlip axis="x"`）。
    BravaisSeamFlip(
        flipKey = if (form.creating) "creating" else "list",
        axis = BravaisSeamFlipAxis.X,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (form.creating) {
            SeamFormInput(
                initial = "",
                placeholder = form.placeholder,
                submitLabel = form.submitLabel,
                cancelLabel = form.cancelLabel,
                pending = form.pending,
                onSubmit = form.onCreate,
                onCancel = form.onCancel,
            )
        } else {
            val createLabel = form.createLabel
            val startCreate = form.onStartCreate
            if (createLabel != null && startCreate != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .foliaClickable(enabled = !form.pending, onClick = startCreate)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = FoliaIcons.Add,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.width(16.dp),
                    )
                    Text(
                        text = createLabel,
                        color = colors.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    if (form.playlists.isEmpty()) {
        if (!form.emptyLabel.isNullOrBlank()) {
            Text(
                text = form.emptyLabel,
                color = soft,
                fontSize = 13.sp,
                lineHeight = 21.sp,
            )
        }
        Spacer(Modifier.weight(1f))
    } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            items(form.playlists, key = { it.id }) { playlist ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .foliaClickable(enabled = !form.pending, onClick = { form.onPick(playlist.id) })
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = playlist.name,
                        color = primary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (playlist.detail.isNotBlank()) {
                        Text(
                            text = playlist.detail,
                            color = soft,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SeamActionButton(
            text = form.cancelLabel,
            onClick = form.onCancel,
            enabled = !form.pending,
            height = 44.dp,
            fontSize = 15.sp,
        )
    }
}

/**
 * 元数据行（major `BravaisSeamMetaLine`）：没有重新拉取时就是一段 12sp 的行；
 * 有时整行是按钮，计数后跟一个刷新图标（读首页时图标不转，只置淡）。
 */
@Composable
private fun SeamMetaText(
    meta: String,
    color: Color,
    reload: BravaisMetaReloadUi?,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    if (reload == null) {
        BravaisSeamFlipText(flipKey = meta, modifier = modifier) {
            Text(
                text = meta,
                color = color,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .foliaClickable(enabled = reload.enabled, onClick = reload.onReload)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (meta.isNotBlank()) {
            BravaisSeamFlipText(flipKey = meta, modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = meta,
                    color = color,
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = FoliaIcons.Refresh,
            contentDescription = reload.label,
            tint = color.copy(alpha = if (reload.enabled && !reload.pending) 0.7f else 0.35f),
            modifier = Modifier.width(14.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// 动作格（列表 + 「⋯ 更多」）+ 菜单
// ---------------------------------------------------------------------------

/**
 * 动作格：固定的「列表」（集合有列表面板时才画）与「⋯ 更多」。
 * 菜单项 = 模型里的低频集合动作 + 末尾分隔的「折叠到侧边」（major `BravaisSeamCollectionMenu`）。
 * 竖缝向上弹；横条按缝在视口的半区定（上半向下、下半向上，major `seamPopAnchorFor`）。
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
                anchor = seamMenuAnchor(FoliaMenuAnchor.BelowEnd, FoliaMenuAnchor.AboveEnd),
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
                checked = item.pressed,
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
