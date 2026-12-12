package dev.folia.player.ui.feature.bravais

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.BravaisMotion
import dev.folia.domain.model.BravaisSeamSpec
import dev.folia.domain.model.BravaisSeamVariant
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.LocalReducedMotion
import dev.folia.player.ui.theme.LocalReducedTransitionOverlay
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 缝里的一枚竖排页签（来自 homeModel 的数据投影，不在 UI 里自造）。
 *
 * [short] 是「一个字」短形（bravaisSeamTabLabels：中文取首字，拉丁取首字母大写）。
 * 书脊（64dp）与放不下全名的窄缝用它——源码在纵向放不下时缩成一个字，全名留在无障碍标签里。
 */
data class BravaisSeamTab(val key: String, val label: String, val short: String = label)

/**
 * 缝的内容描述（契约 13 号 §6 的 `layer.seam`）。
 *
 * UI 只读这个描述：页签、竖排标题、元数据都从数据层投影进来，
 * 组件自己**不发明**入口（B10 的后半句）。
 */
data class BravaisSeamModel(
    val variant: BravaisSeamVariant,
    val title: String = "",
    val meta: String = "",
    val tabs: List<BravaisSeamTab> = emptyList(),
    val selectedTabKey: String? = null,
    /** 二级切换（本地四行：文件夹 / 专辑 / 歌手 / 歌单；其他页签为空）。 */
    val sections: List<BravaisSeamTab> = emptyList(),
    val selectedSectionKey: String? = null,
    /**
     * 面包屑（契约 04 §3.2，对齐 sonnet `BravaisSeamCrumbs`）：书库 › 中间层… › 当前层。
     * 空 = 不显示（首页 / 单层集合）。由宿主用 domain 的 `buildBravaisCrumbs` 算好后传进来，
     * 组件不自己推断层级。
     */
    val crumbs: List<dev.folia.domain.navigation.BravaisCrumb> = emptyList(),
)

/** 缝上的交互（全部可空实现，调用方只接自己有的那几个）。 */
class BravaisSeamActions(
    val onBack: () -> Unit = {},
    val onToggleLevel: () -> Unit = {},
    val onSelectTab: (String) -> Unit = {},
    val onSelectSection: (String) -> Unit = {},
    val onPlay: () -> Unit = {},
    val onShuffle: () -> Unit = {},
    val onSearch: () -> Unit = {},
    val onSettings: () -> Unit = {},
    /** 登录 / 账户：底部工具列最上面那颗人形图标按钮。 */
    val onAccount: () -> Unit = {},
    val onQueue: () -> Unit = {},
    val onMore: () -> Unit = {},
    val onOpenPlayer: () -> Unit = {},
    /** 面包屑：退到第 N 层（保留 N 层）；0 = 整个关掉回书库。 */
    val onPopTo: (Int) -> Unit = {},
    /** 面包屑：「…」展开，露出被折叠的中间层。 */
    val onExpandCrumbs: () -> Unit = {},
)

/**
 * 书脊 / 信息条（契约 13 号 §4 / §5）。
 *
 * **它不是侧边栏**：它是墙中间裂开的开口，由 [BravaisStage] 在自己的世界层里留出这段宽度后画在这里，
 * 与墙共享同一个倾斜（B10）。所以这个组件只管「开口里画什么」，不管自己在屏幕的哪儿。
 *
 * 排版（bravaisHome.css / bravaisSeam.css 的对应规则）：
 * - 导航区（页签 + 二级切换）是**唯一可伸缩的一段**，放不下时在它内部滚，绝不压到底部工具；
 * - 书脊（64dp）页签缩成一个字；窄缝放不下全名时同样缩成一个字；
 * - 二级切换只有激活项显示竖排文字，其余只留一个点（源码里是图标，这里用点）。
 *
 * 材质（bravais.css --bravais-seam-paper）：
 * - 实色档：`color-mix(bg 90%, text 10%)`，不透明；
 * - 透光档：同一份纸色的 80% 半透明；
 * - 始终透明缝：bg 64% 半透明纱，透出下面的播放页画面。
 *
 * 换内容（换页签 / 换层 / 换档）时整块内容绕 Y 轴翻一次：转出 160ms → 换 → 转回 240ms
 * （契约 18 号 §4.2 的 `SEAM_FLIP_OUT/IN`）；调用方只要给出 [contentKey]，内容变了才会翻，
 * 曲库数据刷新（内容对象变了但 key 没变）不会翻。
 */
@Composable
fun BravaisSeam(
    model: BravaisSeamModel,
    actions: BravaisSeamActions,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
    seeThrough: Boolean = false,
    seamClear: Boolean = false,
    /** 内容身份键：只在「换内容」时变化（页签 / 层 / 档），数据刷新不要动它。null = 永不翻转。 */
    contentKey: Any? = null,
) {
    if (model.variant == BravaisSeamVariant.NONE) return
    val colors = FoliaTheme.colors
    // 缝内容翻转属于「转场覆盖」：单独一项设置也能停它，不必把控件微动效一起关掉。
    val reducedMotion = LocalReducedMotion.current || LocalReducedTransitionOverlay.current
    val density = LocalDensity.current.density

    // 翻转期间先画旧内容（shownModel），到 90° 才换 —— 与磁贴翻牌同一个做法。
    var shownModel by remember { mutableStateOf(model) }
    var shownKey by remember { mutableStateOf(contentKey) }
    var spinning by remember { mutableStateOf(false) }
    val spin = remember { Animatable(0f) }

    LaunchedEffect(contentKey) {
        if (contentKey == null || contentKey == shownKey) return@LaunchedEffect
        shownKey = contentKey
        if (reducedMotion) return@LaunchedEffect
        // 捕获本次新内容：转出到 90° 才换，转到侧面时替换，正面看到的一定是新的一屏。
        val next = model
        spinning = true
        spin.animateTo(90f, tween(BravaisMotion.SEAM_FLIP_OUT_MS, easing = SeamFlipOutEase))
        shownModel = next
        spin.animateTo(0f, tween(BravaisMotion.SEAM_FLIP_IN_MS, easing = SeamFlipInEase))
        spinning = false
    }
    // 不翻转时内容直接跟随（标题 / 元数据 / 选中态的小改动不需要翻）。
    SideEffect { if (!spinning) shownModel = model }
    // 缝纸：始终透明缝 > 透光档 > 实色档（与 sonnet 三档材质一致）。
    val paper = when {
        seamClear -> colors.background.copy(alpha = 0.64f)
        seeThrough -> lerp(colors.background, colors.primary, 0.10f).copy(alpha = 0.80f)
        else -> lerp(colors.background, colors.primary, 0.10f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .background(paper),
    ) {
        // 右缘发丝线：缝与墙的「裂口」边界。
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .width(0.5.dp)
                .fillMaxHeight()
                .background(colors.primary.copy(alpha = 0.10f)),
        )

        // 内容层：整块绕 Y 轴翻转（契约 18 号 §4.2 的 D4）。纸色与右缘发丝线不跟着转，
        // 翻转的是「开口里写着的那一屏字」。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationY = spin.value
                    cameraDistance = 16f * density
                    transformOrigin = TransformOrigin.Center
                },
        ) {
            when (shownModel.variant) {
                BravaisSeamVariant.HOME, BravaisSeamVariant.HOME_SPINE -> HomeSeam(
                    model = shownModel,
                    actions = actions,
                    compact = compact,
                    topInset = topInset,
                    bottomInset = bottomInset,
                )

                BravaisSeamVariant.SPINE -> SpineSeam(
                    model = shownModel,
                    actions = actions,
                    topInset = topInset,
                    bottomInset = bottomInset,
                )

                BravaisSeamVariant.FULL -> FullSeam(
                    model = shownModel,
                    actions = actions,
                    topInset = topInset,
                    bottomInset = bottomInset,
                )

                BravaisSeamVariant.NONE -> Unit
            }
        }
    }
}

/**
 * 首页窄缝 / 首页书脊：竖排页签 + 二级切换 + 底部工具。
 *
 * 纵向顺序（源码 fb2 / fb3）：
 * 页头（「书库」小字 + 折叠按钮 + 页签列）→ 二级切换 → **可滚动**的导航区 → 底部工具列（固定）。
 * 导航区是唯一可伸缩的一段：屏矮、页签多时在里面滚，不会把文字叠到底部工具上。
 */
@Composable
private fun HomeSeam(
    model: BravaisSeamModel,
    actions: BravaisSeamActions,
    compact: Boolean,
    topInset: Dp,
    bottomInset: Dp,
) {
    val colors = FoliaTheme.colors
    val iconButton = if (compact) 26.dp else 30.dp
    val glyph = if (compact) 16.dp else 18.dp
    val tabFont = if (compact) 12.sp else 14.sp
    val tabGap = if (compact) 2.dp else 4.dp
    val selected = model.selectedTabKey
    val scroll = rememberScrollState()
    // 放不下全名就缩成一个字：书脊一定缩；窄缝按总字数估（源码按测量决定，这里用稳定的近似）。
    val useShort = compact || model.tabs.sumOf { it.label.length } > 12

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(top = topInset, bottom = bottomInset),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(FoliaSpacing.xs))

        // 页头「书库」小字（bravaisHome.css .bravais-seam-home-title）只在宽缝出现：
        // 原图书脊（窄缝）里没有这行字，顶上只有一颗开合键——手机端高度紧张，也不该占一行。
        if (!compact) {
            Text(
                text = "书库",
                color = colors.primary.copy(alpha = 0.72f),
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (0.3f * 15f).sp,
                maxLines = 1,
            )
            Spacer(Modifier.height(8.dp))
        }

        // 开合缝（原图书脊顶部那颗四向箭头 ✛）：书脊上是「展开」，宽缝上是「收回书脊」。
        FoliaIconButton(
            icon = if (model.variant == BravaisSeamVariant.HOME) {
                FoliaIcons.Collapse
            } else {
                FoliaIcons.Expand
            },
            contentDescription = if (model.variant == BravaisSeamVariant.HOME) "收回书脊" else "展开信息条",
            onClick = actions.onToggleLevel,
            size = iconButton,
            iconSize = glyph,
            tint = colors.primary.copy(alpha = 0.62f),
        )

        Spacer(Modifier.height(if (compact) 4.dp else 8.dp))

        // 导航区：页签 + 二级切换。唯一带 weight 的一段；内容至少占满可用高（整体居中），
        // 放不下时在里面滚——绝不压到底部工具上（源码 fb2 的「导航区是唯一可伸缩的一段」）。
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val navHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = navHeight)
                    .verticalScroll(scroll),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(tabGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                model.tabs.forEach { tab ->
                    SeamTabCell(
                        label = if (useShort) tab.short else tab.label,
                        fullLabel = tab.label,
                        selected = tab.key == selected,
                        fontSize = tabFont,
                        compact = compact,
                        onClick = { actions.onSelectTab(tab.key) },
                    )
                }
            }

            // 二级切换（本地四行：文件夹 / 专辑 / 歌手 / 歌单）：
            // 源码只有激活项显示竖排文字，其余只显示图标；这里用圆点代替图标，省纵向空间。
            if (model.sections.isNotEmpty()) {
                Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(1.dp)
                        .background(colors.primary.copy(alpha = 0.14f)),
                )
                Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    model.sections.forEach { section ->
                        SectionCell(
                            label = section.label,
                            selected = section.key == model.selectedSectionKey,
                            compact = compact,
                            onClick = { actions.onSelectSection(section.key) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(FoliaSpacing.sm))
        }
        }

        // 底部工具列（自然高度，不参与滚动）：账户 / 搜索 / 设置 / 播放页 / 更多。
        Column(
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 账户：与下面几颗工具图标同一套写法（同样的尺寸、同色、同样的点击反馈），
            // 落在页签列与搜索之间，位置就是截图圈出来的那一格。
            FoliaIconButton(
                icon = FoliaIcons.Person,
                contentDescription = "登录 / 账户",
                onClick = actions.onAccount,
                size = iconButton,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.66f),
            )
            FoliaIconButton(
                icon = FoliaIcons.Search,
                contentDescription = "搜索",
                onClick = actions.onSearch,
                size = iconButton,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.66f),
            )
            FoliaIconButton(
                icon = FoliaIcons.Settings,
                contentDescription = "设置",
                onClick = actions.onSettings,
                size = iconButton,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.66f),
            )
            // 第 4 颗是「播放队列」（sonnet DOCK_TOOLS 的 queue = 进 Lattice），
            // 不再是「展开播放页」——后者与页头的展开键重复，且 sonnet 里播放页入口在「⋯」菜单。
            FoliaIconButton(
                icon = FoliaIcons.QueueMusic,
                contentDescription = "播放队列",
                onClick = actions.onQueue,
                size = iconButton,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.66f),
            )
            FoliaIconButton(
                icon = FoliaIcons.MoreHoriz,
                contentDescription = "更多",
                onClick = actions.onMore,
                size = iconButton,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.52f),
            )
            Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
            // 书脊最下方那颗 ↗：进播放页（原图书脊底部独立于工具列的一颗）。
            FoliaIconButton(
                icon = FoliaIcons.OpenPlayer,
                contentDescription = "打开播放页",
                onClick = actions.onOpenPlayer,
                size = iconButton,
                iconSize = glyph,
                tint = colors.primary.copy(alpha = 0.58f),
                container = colors.primary.copy(alpha = 0.08f),
                circular = true,
            )
        }
        Spacer(Modifier.height(FoliaSpacing.xs))
    }
}

/** 集合 · 书脊（64dp 宽）：返回 / 折叠 / 竖排标题 / 计数 / 播放。标题区可滚，长标题不挤出按钮。 */
@Composable
private fun SpineSeam(
    model: BravaisSeamModel,
    actions: BravaisSeamActions,
    topInset: Dp,
    bottomInset: Dp,
) {
    val colors = FoliaTheme.colors
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(top = topInset, bottom = bottomInset),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(FoliaSpacing.sm))
        FoliaIconButton(
            icon = FoliaIcons.ChevronLeft,
            contentDescription = "返回",
            onClick = actions.onBack,
            size = 30.dp,
            iconSize = 18.dp,
            tint = colors.primary.copy(alpha = 0.72f),
            container = colors.primary.copy(alpha = 0.06f),
            circular = true,
        )
        Spacer(Modifier.height(FoliaSpacing.xs))
        FoliaIconButton(
            icon = FoliaIcons.OpenInFull,
            contentDescription = "展开信息条",
            onClick = actions.onToggleLevel,
            size = 28.dp,
            iconSize = 16.dp,
            tint = colors.primary.copy(alpha = 0.55f),
        )

        // 标题区：weight(1f) + 滚动，标题再长也只在这段里滚。
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(FoliaSpacing.md))
            VerticalText(
                text = model.title,
                color = colors.primary,
                fontSize = BravaisSeamSpec.spineTitleSize(model.title).sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(FoliaRadius.md))
                    .semantics { contentDescription = "打开信息条" }
                    .foliaClickable(onClick = actions.onToggleLevel)
                    .padding(horizontal = 2.dp, vertical = 4.dp),
            )
            if (model.meta.isNotBlank()) {
                Spacer(Modifier.height(FoliaSpacing.xs))
                VerticalText(
                    text = model.meta,
                    color = colors.primary.copy(alpha = 0.45f),
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(FoliaSpacing.md))
        }

        FoliaIconButton(
            icon = FoliaIcons.PlayArrow,
            contentDescription = "播放全部",
            onClick = actions.onPlay,
            size = 32.dp,
            iconSize = 20.dp,
            tint = colors.accent,
            container = colors.accent.copy(alpha = 0.14f),
            circular = true,
        )
        Spacer(Modifier.height(FoliaSpacing.xs))
        // 书脊态也必须够得着「更多」：手机上默认就是这一档，
        // 少了它，歌单就只剩「播放」——加歌、移除、改名全都无处可点。
        FoliaIconButton(
            icon = FoliaIcons.MoreHoriz,
            contentDescription = "更多",
            onClick = actions.onMore,
            size = 26.dp,
            iconSize = 16.dp,
            tint = colors.primary.copy(alpha = 0.5f),
        )
        Spacer(Modifier.height(FoliaSpacing.xs))
    }
}

/**
 * 缝里的面包屑：书库 › 中间层… › 当前层。
 *
 * 对齐 sonnet `BravaisSeamCrumbs`（`bravaisCrumbs.ts:48-70` 算、组件只渲染）：
 * - 根与中间层可点（退到那一层），当前层不可点；
 * - 「…」点开露出被折叠的中间层（折叠规则在 domain，见 [buildBravaisCrumbs]）；
 * - 超过一条时整行横向滚，不换行挤压标题。
 */
@Composable
private fun SeamCrumbs(
    crumbs: List<dev.folia.domain.navigation.BravaisCrumb>,
    onPopTo: (Int) -> Unit,
    onExpand: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        crumbs.forEachIndexed { index, crumb ->
            if (index > 0) {
                Text(
                    text = "›",
                    color = colors.primary.copy(alpha = 0.25f),
                    fontSize = FoliaType.tag,
                )
            }
            when (crumb) {
                is dev.folia.domain.navigation.BravaisCrumb.Root -> CrumbCell(
                    label = crumb.label,
                    active = false,
                    onClick = { onPopTo(0) },
                )
                is dev.folia.domain.navigation.BravaisCrumb.Layer -> CrumbCell(
                    label = crumb.label,
                    active = false,
                    onClick = { onPopTo(crumb.depth) },
                )
                is dev.folia.domain.navigation.BravaisCrumb.More -> CrumbCell(
                    label = "…",
                    active = false,
                    onClick = onExpand,
                )
                is dev.folia.domain.navigation.BravaisCrumb.Current -> Text(
                    text = crumb.label,
                    color = colors.primary.copy(alpha = 0.85f),
                    fontSize = FoliaType.tag,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 140.dp),
                )
                is dev.folia.domain.navigation.BravaisCrumb.Panel -> Text(
                    text = crumb.label,
                    color = colors.primary.copy(alpha = 0.45f),
                    fontSize = FoliaType.tag,
                )
            }
        }
    }
}

@Composable
private fun CrumbCell(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = FoliaTheme.colors.primary.copy(alpha = if (active) 0.9f else 0.45f),
        fontSize = FoliaType.tag,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 110.dp)
            .clip(FoliaRadius.pill)
            .foliaClickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** 集合 · 完整信息条（300dp 宽）：面包屑 + 竖排大标题 + 元数据 + 播放/随机。 */
@Composable
private fun FullSeam(
    model: BravaisSeamModel,
    actions: BravaisSeamActions,
    topInset: Dp,
    bottomInset: Dp,
) {
    val colors = FoliaTheme.colors
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(top = topInset, bottom = bottomInset, start = 10.dp, end = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(FoliaSpacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FoliaIconButton(
                icon = FoliaIcons.ChevronLeft,
                contentDescription = "返回",
                onClick = actions.onBack,
                size = 32.dp,
                iconSize = 18.dp,
                tint = colors.primary.copy(alpha = 0.80f),
                container = colors.primary.copy(alpha = 0.06f),
                circular = true,
            )
            FoliaIconButton(
                icon = FoliaIcons.CloseFullscreen,
                contentDescription = "收起信息条",
                onClick = actions.onToggleLevel,
                size = 30.dp,
                iconSize = 16.dp,
                tint = colors.primary.copy(alpha = 0.55f),
            )
        }

        // 面包屑（契约 04 §3.2）：多级集合时显示「书库 › … › 当前层」，可逐层跳回。
        if (model.crumbs.isNotEmpty()) {
            SeamCrumbs(
                crumbs = model.crumbs,
                onPopTo = actions.onPopTo,
                onExpand = actions.onExpandCrumbs,
            )
        }

        // 标题区：weight(1f) + 滚动。
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(FoliaSpacing.lg))
            VerticalText(
                text = model.title,
                color = colors.primary,
                fontSize = BravaisSeamSpec.fullTitleSize(model.title).sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = (BravaisSeamSpec.fullTitleSize(model.title) * 1.02f).sp,
            )

            Spacer(Modifier.height(FoliaSpacing.md))
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(28.dp)
                    .background(colors.primary.copy(alpha = 0.18f)),
            )
            Spacer(Modifier.height(FoliaSpacing.md))

            if (model.meta.isNotBlank()) {
                VerticalText(
                    text = model.meta,
                    color = colors.primary.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(FoliaSpacing.md))
        }

        FoliaIconButton(
            icon = FoliaIcons.PlayArrow,
            contentDescription = "播放全部",
            onClick = actions.onPlay,
            size = 40.dp,
            iconSize = 22.dp,
            tint = colors.onAccent,
            container = colors.accent,
            circular = true,
        )
        Spacer(Modifier.height(FoliaSpacing.xs))
        FoliaIconButton(
            icon = FoliaIcons.Shuffle,
            contentDescription = "随机播放",
            onClick = actions.onShuffle,
            size = 32.dp,
            iconSize = 18.dp,
            tint = colors.primary.copy(alpha = 0.62f),
        )
        Spacer(Modifier.height(FoliaSpacing.xs))
    }
}

/** 一枚竖排页签：选中时主色字 + 14% 底，未选中 55% 透明。 */
@Composable
private fun SeamTabCell(
    label: String,
    fullLabel: String,
    selected: Boolean,
    fontSize: TextUnit,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .widthIn(min = if (compact) 22.dp else 26.dp)
            .heightIn(min = if (compact) 24.dp else 28.dp)
            .clip(RoundedCornerShape(FoliaRadius.md))
            .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .semantics { contentDescription = fullLabel }
            .foliaClickable(onClick = onClick)
            .padding(vertical = if (compact) 3.dp else 4.dp, horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        VerticalText(
            text = label,
            // 页签：选中主色、未选中主色 55%（bravaisHome.css .bravais-seam-home-tab）。
            color = if (selected) colors.primary else colors.primary.copy(alpha = 0.55f),
            fontSize = fontSize,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            // letter-spacing 0.18em：竖排里用行高表达（1 + 0.18）。
            lineHeight = (fontSize.value * 1.18f).sp,
        )
    }
}

/**
 * 竖排文字（`writing-mode: vertical-rl` 的原生等价物）。
 *
 * Compose 没有竖排布局，这里把每个字拆成一行、居中叠放；
 * 行高即「字距」，所以 letter-spacing 用 lineHeight 表达。
 */
@Composable
internal fun VerticalText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Normal,
    lineHeight: TextUnit = (fontSize.value * 1.12f).sp,
    maxLines: Int = Int.MAX_VALUE,
) {
    if (text.isBlank()) return
    Text(
        text = text.trim().toCharArray().joinToString("\n"),
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        lineHeight = lineHeight,
        textAlign = TextAlign.Center,
        maxLines = maxLines,
        modifier = modifier,
    )
}

/**
 * 二级切换的一枚：激活项强调色竖排（字号比页签小一号），未激活只留一个点
 * （源码里未激活只显示图标，不占纵向文字空间）。
 */
@Composable
private fun SectionCell(
    label: String,
    selected: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val fontSize = if (compact) 11.sp else 12.sp
    Box(
        modifier = Modifier
            .widthIn(min = if (compact) 20.dp else 24.dp)
            .heightIn(min = if (compact) 16.dp else 20.dp)
            .clip(RoundedCornerShape(FoliaRadius.sm))
            .background(if (selected) colors.accent.copy(alpha = 0.10f) else Color.Transparent)
            .semantics { contentDescription = label }
            .foliaClickable(onClick = onClick)
            .padding(vertical = if (compact) 2.dp else 3.dp, horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            VerticalText(
                text = label,
                color = colors.accent,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                lineHeight = (fontSize.value * 1.15f).sp,
            )
        } else {
            Box(
                modifier = Modifier
                    .size(if (compact) 3.dp else 4.dp)
                    .background(colors.primary.copy(alpha = 0.34f), CircleShape),
            )
        }
    }
}

/** 缝内容翻出：起步慢、越转越快（与磁贴翻牌一致）。 */
private val SeamFlipOutEase = CubicBezierEasing(0.4f, 0f, 1f, 1f)

/** 缝内容翻回：落定变慢。 */
private val SeamFlipInEase = CubicBezierEasing(0f, 0f, 0.2f, 1f)
