package dev.folia.player.ui.feature.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.player.state.home.HomeTab
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaBreakpoint
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.feature.ponder.ponderAnchor

/**
 * 首页页头（Grid3D.tsx:408-825）：
 * 三等分布局（左标题+设置钮 / 中一级页签胶囊 / 右搜索框），py-8 px-4。
 * 紧凑档推拉门 / 页签菜单 / 扫描气泡是桌面窗口行为，移动端不适用（差异表 H4）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeHeader(
    activeTab: HomeTab,
    onTabSelected: (HomeTab) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onOpenSettings: () -> Unit,
    /** 命令面板（长按标题打开）：触屏没有 Cmd+K，标题是最稳的隐藏入口。 */
    onOpenCommands: () -> Unit = {},
    /** 手机档搜索入口：窄屏不塞输入框，点放大镜进搜索页（与 sonnet 紧凑档「搜索滑入」等价）。 */
    onOpenSearchEntry: () -> Unit = {},
    /** 播放队列（队列拼贴）入口；null = 不画（与 sonnet 一级页签右侧那颗队列图标同一动作）。 */
    onOpenQueue: (() -> Unit)? = null,
    /** 探索（推荐）入口：null = 不画。 */
    onOpenExplore: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** 媒体库扫描中（契约 21 号 §1.4 的进度环；原型是百分比 conic-gradient，这里用不定长弧）。 */
    scanning: Boolean = false,
) {
    val colors = FoliaTheme.colors
    val isDaylight = !colors.isDark
    // 标题只是长按入口，不要点击涟漪（点标题会闪一圈水波）。
    val titleInteraction = remember { MutableInteractionSource() }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // 手机档（<600dp）：输入框固定 224dp 会把标题和图标挤出屏幕，改成放大镜入口。
        val compact = maxWidth < FoliaBreakpoint.mediumMinDp.dp
        // 移动端两行布局（差异表 H4）：PC 三等分单行在手机宽度下会把页签挤扁（"本地"截断成"…"），
        // 第一行放标题+设置+入口，第二行页签独占整行居中。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.xxl),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 左：标题 + 设置钮（PC text-2xl bold opacity-90；图标 20px）
                Text(
                    text = "Folia",
                    color = colors.primary.copy(alpha = 0.9f),
                    fontSize = FoliaType.homeTitle,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.combinedClickable(
                        interactionSource = titleInteraction,
                        indication = null,
                        onClick = {},
                        onLongClick = onOpenCommands,
                    ),
                )
                HeaderIconButton(
                    icon = FoliaIcons.Settings,
                    contentDescription = "设置",
                    onClick = onOpenSettings,
                    tint = colors.primary.copy(alpha = 0.9f),
                    modifier = Modifier.ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.HOME_SETTINGS),
                )

                // 扫描进度环：真正在扫时才出现，转一圈 1.1s（契约 21 号 §1.4）。
                if (scanning) {
                    ScanningRing()
                }

                Spacer(Modifier.weight(1f))

                if (onOpenExplore != null) {
                    HeaderIconButton(
                        icon = FoliaIcons.AutoAwesome,
                        contentDescription = "探索",
                        onClick = onOpenExplore,
                        tint = colors.primary.copy(alpha = 0.9f),
                        modifier = Modifier.ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.HOME_EXPLORE),
                    )
                }

                if (onOpenQueue != null) {
                    HeaderIconButton(
                        icon = FoliaIcons.QueueMusic,
                        contentDescription = "播放队列",
                        onClick = onOpenQueue,
                        tint = colors.primary.copy(alpha = 0.9f),
                    )
                }

                // 右：搜索。宽屏是 224px 玻璃输入框；手机档收成一枚放大镜，点开进搜索页。
                if (compact) {
                    HeaderIconButton(
                        icon = FoliaIcons.Search,
                        contentDescription = "搜索",
                        onClick = onOpenSearchEntry,
                        tint = colors.primary.copy(alpha = 0.9f),
                        modifier = Modifier.ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.HOME_SEARCH),
                    )
                } else {
                    HomeSearchField(
                        query = searchQuery,
                        onQueryChange = onSearchQueryChange,
                        onSubmit = onSearchSubmit,
                        placeholder = if (activeTab == HomeTab.LOCAL) "搜索本地歌曲..." else "搜索歌单...",
                        rest = if (isDaylight) colors.primary.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.05f),
                        focused = if (isDaylight) colors.primary.copy(alpha = 0.1f) else Color.White.copy(alpha = 0.1f),
                    )
                }
            }

            // 第二行：一级页签胶囊独占整行
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = FoliaSpacing.md),
                contentAlignment = Alignment.Center,
            ) {
                HomeTabBar(
                    active = activeTab,
                    onSelect = onTabSelected,
                    modifier = Modifier.ponderAnchor(dev.folia.domain.ponder.PonderAnchorIds.HOME_TABS),
                )
            }
        }
    }
}

/**
 * 页头图标钮：40dp 触控热区 + 20dp 线性图标。
 *
 * 原来直接用 36dp 的 Icon + 内边距，热区只有 32dp 出头——手机竖屏上偏小、
 * 连点容易打空。热区固定 40dp（≥ 常用 44dp 视觉近似），图标本身不变大，
 * 所以排版观感与原来一致。
 */
@Composable
private fun HeaderIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .padding(start = FoliaSpacing.md)
            .size(40.dp)
            .clip(FoliaRadius.pill)
            .foliaClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** 扫描进度环：不定长弧（90°）+ 1.1s 匀速旋转（契约 21 号 §1.4 的 conic-gradient 进度环）。 */
@Composable
private fun ScanningRing() {
    val colors = FoliaTheme.colors
    val transition = rememberInfiniteTransition(label = "scanning")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scanningAngle",
    )
    Box(
        modifier = Modifier
            .padding(start = FoliaSpacing.md)
            .size(20.dp)
            .graphicsLayer { rotationZ = angle },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawArc(
                color = colors.accent,
                startAngle = -90f,
                sweepAngle = 90f,
                useCenter = false,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}


@Composable
private fun HomeSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    placeholder: String,
    rest: Color,
    focused: Color,
) {
    val colors = FoliaTheme.colors
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = TextStyle(color = colors.primary, fontSize = FoliaType.rowEmphasis),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        decorationBox = { inner ->
            Row(
                Modifier
                    .width(224.dp)
                    .clip(FoliaRadius.pill)
                    .background(rest)
                    .border(1.dp, colors.line, FoliaRadius.pill)
                    .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = FoliaIcons.Search,
                    contentDescription = null,
                    tint = colors.primary.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp),
                )
                Box(Modifier.padding(start = FoliaSpacing.md)) {
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = colors.primary.copy(alpha = 0.4f),
                            fontSize = FoliaType.rowEmphasis,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
