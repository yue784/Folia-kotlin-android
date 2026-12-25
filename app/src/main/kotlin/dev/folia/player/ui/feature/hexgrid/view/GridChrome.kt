package dev.folia.player.ui.feature.hexgrid.view

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaPillButton
import dev.folia.player.ui.kit.FoliaPillKind
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaHexGrid
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 网格墙顶部 Chrome（major `GridView.tsx:1665-1720`）：
 *
 * - 左：40dp 返回圆钮（`left-6 top-5 w-10 h-10 rounded-full shadow-lg`）；
 * - 中：**一个** `rounded-2xl` 胶囊包住标题 + 副标题（`px-5 py-2 backdrop-blur-md`，底 bg 20%），
 *   标题右侧是面板开合指示（major `GridPanelToggleIndicator`）；点标题开合 Cut-in，长按开命令面板
 *   （触屏对 major 键盘快捷键的等价入口）；
 * - 右：`trailing` 槽位（集合页放后台同步/重试胶囊；major 此处**没有**「歌手 / 播放全部」胶囊，
 *   播放全部在信息面板，歌手链接在信息面板与卡片上）。
 *
 * Android 适配：
 * - 安全区用 `WindowInsets.safeDrawing` 的 Top + Horizontal（含状态栏、横屏挖孔/刘海），
 *   不再只认 `statusBarsPadding`；底部留给页面里的播放条；
 * - 窄视口（< 600dp，按视口宽度而不是写死像素）改三段式 Row，标题吃掉剩余宽度并省略，
 *   绝不与左右两侧重叠；宽视口保持 major 的「左返回 / 中绝对居中 / 右槽位」三列，
 *   标题左右各留视口 20%（至少 132dp）的避让带，长标题在避让带内省略；
 * - 无 backdrop-filter 的等价处理：标题胶囊用 65% 底色（`chromeSurfaceAlpha`）而不是 20%，
 *   否则没有模糊的 20% 底在亮封面上读不清。
 */
@Composable
fun HexGridChrome(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    /**
     * 标题胶囊点击（GridView.tsx:1700-1704：只有存在 Cut-in 面板时才可点，点了开合面板）。
     * null = 标题不可点（目录页等）。
     */
    onTitleClick: (() -> Unit)? = null,
    /** 面板是否展开：标题右侧显示面板开合指示（GridPanelToggleIndicator）。 */
    titlePanelOpen: Boolean = false,
    /**
     * 标题长按 = 打开命令面板。触摸端没有 Ctrl+K，集合页的命令入口就放在标题上
     * （与首页标题长按同一个手势）；单击仍是信息面板开合，两个动作不抢。
     */
    onTitleLongClick: (() -> Unit)? = null,
) {
    val colors = FoliaTheme.colors
    // major：返回键底 isDaylight ? rgba(0,0,0,0.05) : rgba(255,255,255,0.08)。
    val backBackground = if (colors.isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.Black.copy(alpha = 0.05f)
    }
    // 标题胶囊底：major color-mix(bg 20%) + backdrop-blur-md；无模糊等价用 65% 保证可读。
    val pillBackground = colors.background.copy(alpha = FoliaHexGrid.chromeSurfaceAlpha)
    val pillShape = RoundedCornerShape(16.dp)
    // 长按入口不要点击涟漪（会闪一圈水波）。
    val titleInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // 状态栏 + 横屏挖孔（左右）：safeDrawing 的 Top + Horizontal，等价 major 的顶部安全区。
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 按视口宽度切布局：窄视口用三段式 Row；宽视口用 major 的绝对居中三列。
            val compact = maxWidth < 600.dp
            if (compact) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = FoliaHexGrid.chromeInsetX, vertical = FoliaHexGrid.chromeInsetY),
                    verticalAlignment = Alignment.Top,
                ) {
                    ChromeBackButton(background = backBackground, onBack = onBack)
                    ChromeTitle(
                        title = title,
                        subtitle = subtitle,
                        onTitleClick = onTitleClick,
                        onTitleLongClick = onTitleLongClick,
                        titlePanelOpen = titlePanelOpen,
                        pillBackground = pillBackground,
                        pillShape = pillShape,
                        interaction = titleInteraction,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = FoliaSpacing.xs),
                    )
                    if (trailing != null) {
                        trailing.invoke()
                    } else {
                        // 右侧留与返回钮等宽的占位，让标题在窄视口里仍居中。
                        Spacer(Modifier.width(FoliaHexGrid.chromeButton))
                    }
                }
            } else {
                // 宽视口：返回钮左端、标题居中、右槽位右端；标题两侧按可用宽度 20% 避让（至少 132dp）。
                // 绝对居中 + 避让带：长标题在带内省略，任何宽度都不会压到左右控件。
                val innerWidth = (maxWidth - FoliaHexGrid.chromeInsetX * 2).coerceAtLeast(0.dp)
                val sideReserve = maxOf(132.dp, innerWidth * 0.20f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = FoliaHexGrid.chromeInsetX, vertical = FoliaHexGrid.chromeInsetY),
                ) {
                    Box(Modifier.align(Alignment.TopStart)) {
                        ChromeBackButton(background = backBackground, onBack = onBack)
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = sideReserve),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        ChromeTitle(
                            title = title,
                            subtitle = subtitle,
                            onTitleClick = onTitleClick,
                            onTitleLongClick = onTitleLongClick,
                            titlePanelOpen = titlePanelOpen,
                            pillBackground = pillBackground,
                            pillShape = pillShape,
                            interaction = titleInteraction,
                        )
                    }
                    if (trailing != null) {
                        Box(
                            modifier = Modifier.align(Alignment.TopEnd),
                            contentAlignment = Alignment.Center,
                        ) {
                            trailing.invoke()
                        }
                    }
                }
            }
        }
    }
}

/** 返回圆钮（40dp 视觉 / 44dp 触控热区；kit 的 FoliaCircleIconButton，阴影由外层给）。 */
@Composable
private fun ChromeBackButton(background: Color, onBack: () -> Unit) {
    FoliaCircleIconButton(
        icon = FoliaIcons.ChevronLeft,
        contentDescription = "返回",
        onClick = onBack,
        modifier = Modifier.shadow(8.dp, CircleShape),
        size = FoliaHexGrid.chromeButton,
        iconSize = 20.dp,
        tint = FoliaTheme.colors.primary,
        container = background,
    )
}

/**
 * 中央标题胶囊：`rounded-2xl px-5 py-2`，标题（18sp bold tracking-tight）+ 面板开合指示，
 * 副标题（12sp opacity-50 line-clamp-2）与标题在**同一个**胶囊里（major `GridView.tsx:1700-1720`）。
 */
@Composable
private fun ChromeTitle(
    title: String,
    subtitle: String,
    onTitleClick: (() -> Unit)?,
    onTitleLongClick: (() -> Unit)?,
    titlePanelOpen: Boolean,
    pillBackground: Color,
    pillShape: Shape,
    interaction: MutableInteractionSource,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        // 胶囊内左右各 20dp（px-5）；标题文字再让出开合指示（14dp + 6dp 间距）。
        val innerMax = (maxWidth - 40.dp).coerceAtLeast(0.dp)
        val titleTextMax = (innerMax - 20.dp).coerceAtLeast(0.dp)
        Column(
            modifier = Modifier
                .clip(pillShape)
                .background(pillBackground)
                .then(
                    when {
                        onTitleLongClick != null -> Modifier
                            .clip(pillShape)
                            .titleCombinedClick(interaction, onTitleClick, onTitleLongClick)
                        onTitleClick != null -> Modifier.foliaTap(onClick = onTitleClick)
                        else -> Modifier
                    },
                )
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    color = colors.primary,
                    fontSize = FoliaHexGrid.chromeTitleSize,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.45).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = titleTextMax),
                )
                if (onTitleClick != null) {
                    Icon(
                        imageVector = if (titlePanelOpen) {
                            FoliaIcons.KeyboardArrowUp
                        } else {
                            FoliaIcons.KeyboardArrowDown
                        },
                        contentDescription = if (titlePanelOpen) "收起信息面板" else "展开信息面板",
                        tint = colors.primary.copy(alpha = 0.6f),
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(14.dp),
                    )
                }
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    color = colors.primary.copy(alpha = FoliaHexGrid.chromeSubtitleAlpha),
                    fontSize = FoliaHexGrid.chromeSubtitleSize,
                    lineHeight = 19.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .widthIn(max = innerMax),
                )
            }
        }
    }
}

/**
 * 右上角后台同步 / 重试胶囊（major `GridView.tsx:1678-1696`）：
 * 只有「正在后台补齐」或「后台补齐中断」时才出现；点它续上/重试。
 * 用 kit 的 [FoliaPillButton]（Glass，32dp 高、44dp 热区），不手写胶囊。
 *
 * 数据能力不足（本地集合、在线集合已经整页 loading 完再进本页）时调用方不要传这个槽位——
 * 不要摆一颗永远点不动的假胶囊。
 */
@Composable
fun GridSyncPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 正在同步：禁用 + 文案换成「同步中」；出错时传 false 并在 label 里带「重试」。 */
    retrying: Boolean = false,
    /** 是否在末尾加「重试」（major 出错时多出这个加粗词）。 */
    showRetry: Boolean = false,
) {
    FoliaPillButton(
        text = if (showRetry && !retrying) "$label 重试" else label,
        icon = FoliaIcons.Refresh,
        onClick = onClick,
        modifier = modifier,
        kind = FoliaPillKind.Glass,
        enabled = !retrying,
        height = 32.dp,
        horizontalPadding = 12.dp,
        iconSize = 14.dp,
        fontSize = 12.sp,
        contentDescription = if (showRetry && !retrying) "$label，点按重试" else label,
    )
}

/** 标题手势：单击开合信息面板，长按开命令面板；不带涟漪。 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.titleCombinedClick(
    interactionSource: MutableInteractionSource,
    onClick: (() -> Unit)?,
    onLongClick: () -> Unit,
): Modifier = combinedClickable(
    interactionSource = interactionSource,
    indication = null,
    onClick = { onClick?.invoke() },
    onLongClick = onLongClick,
)
