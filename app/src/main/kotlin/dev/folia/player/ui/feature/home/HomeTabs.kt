package dev.folia.player.ui.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.theme.FoliaGridMotion
import dev.folia.player.ui.theme.FoliaTab
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.roundToInt

/**
 * 网格首页的两级页签（major `Grid3DHomeTabs.tsx` + `GridViewTabs.tsx` 的 Compose 投影）。
 *
 * 安卓触屏适配：视觉高度对齐 major（一级胶囊 40、二级胶囊 28），触控热区统一扩到 44dp——
 * 一级页签的可点盒子 48dp（胶囊底仍 40dp 居中），二级页签的可点盒子 44dp（胶囊底 28dp 居中）。
 * 二级页签不是 `FoliaPillButton`：major 的 GridViewTabs 本身就是独立组件（激活项文字 / 未激活项图标、
 * 地图入口 + 分隔线），这里逐条复刻它的结构。
 */

/**
 * 一级组页签（major Grid3DHomeTabs）：Folia / 各在线平台 / 本地 / Navidrome。
 * 激活项白色胶囊（spring 460/0.885 滑动）、未激活 60% 文字；容器黑 5% / 白 10%。
 */
@Composable
fun HomeGroupTabs(
    groups: List<HomeGroup>,
    activeKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (groups.isEmpty()) return
    val colors = FoliaTheme.colors
    val isDaylight = !colors.isDark
    val container = if (isDaylight) Color.Black.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.10f)
    val inactiveText = if (isDaylight) Color.Black.copy(alpha = 0.60f) else Color.White.copy(alpha = 0.60f)
    // major 的激活文字两档都是黑（白胶囊上黑字）；胶囊始终白色。
    val activeText = Color.Black
    val density = LocalDensity.current
    val springSpec = spring<Dp>(dampingRatio = FoliaGridMotion.tabSpringDampingRatio, stiffness = FoliaGridMotion.tabSpringStiffness)
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    val origin = remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .height(48.dp)
            .onGloballyPositioned { origin.value = it.positionInWindow() },
    ) {
        // 胶囊底：40dp 高居中（major p-1 + 30dp 项 = 38；安卓放大 2dp 与触控档一致）。
        Box(
            Modifier
                .matchParentSize()
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(container),
        )
        // 激活胶囊：按激活项的实测宽度/位置滑过去（spring 460 / dampingRatio 0.885，M60）。
        Box(Modifier.matchParentSize()) {
            val active = groups.firstOrNull { it.key == activeKey }
            val activeBounds = active?.let { bounds[it.key] }
            if (activeBounds != null) {
                val x by animateFloatAsState(
                    targetValue = activeBounds.left - origin.value.x,
                    animationSpec = spring(dampingRatio = FoliaGridMotion.tabSpringDampingRatio, stiffness = FoliaGridMotion.tabSpringStiffness),
                    label = "groupPillX",
                )
                val w by animateDpAsState(
                    targetValue = with(density) { activeBounds.width.toDp() },
                    animationSpec = springSpec,
                    label = "groupPillW",
                )
                Box(
                    Modifier
                        .offset { IntOffset(x.roundToInt(), with(density) { 6.dp.roundToPx() }) }
                        .width(w)
                        .height(36.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(Color.White),
                )
            }
        }
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            groups.forEach { group ->
                val active = group.key == activeKey
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .onGloballyPositioned { coords -> bounds[group.key] = coords.boundsInWindow() }
                        .clip(RoundedCornerShape(percent = 50))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { if (!active) onSelect(group.key) }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val textColor by animateColorAsState(
                        targetValue = if (active) activeText else inactiveText,
                        animationSpec = tween(FoliaGridMotion.TAB_TEXT_COLOR_MS),
                        label = "groupTabText",
                    )
                    Text(
                        text = group.label,
                        color = textColor,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = FoliaTab.itemMaxLabelWidth),
                    )
                }
            }
        }
    }
}

/**
 * 二级页签胶囊（major GridViewTabs）：容器 28dp、项 24dp、地图入口 + 竖线分隔。
 * 激活项显示图标 + 文字；未激活项有图标时只显示图标（major：没有图标才保留文字）；
 * 地图入口与「探索」这类 door 永远显示图标 + 文字（它们不参与选中态）。
 */
@Composable
fun GridViewTabs(
    sections: List<GridSection>,
    activeKey: String,
    onSelect: (GridSection) -> Unit,
    modifier: Modifier = Modifier,
    /** 非 null 时最左画「地图」入口（本地组；major 的 `home.allAlbums` = 全部）。 */
    onOpenMap: (() -> Unit)? = null,
    mapLabel: String = "全部",
) {
    if (sections.isEmpty() && onOpenMap == null) return
    val colors = FoliaTheme.colors
    val isDaylight = !colors.isDark
    val container = if (isDaylight) Color.Black.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.10f)
    val softText = colors.textSecondary
    val strongText = if (isDaylight) colors.primary.copy(alpha = 0.85f) else colors.primary.copy(alpha = 0.90f)
    val activePill = if (isDaylight) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.15f)
    val divider = if (isDaylight) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.15f)

    val density = LocalDensity.current
    val springSpec = spring<Dp>(dampingRatio = FoliaGridMotion.tabSpringDampingRatio, stiffness = FoliaGridMotion.tabSpringStiffness)
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    val origin = remember { mutableStateOf(Offset.Zero) }
    val activeSection = sections.firstOrNull { !it.door && it.key == activeKey }

    Box(
        modifier = modifier
            .height(44.dp)
            .onGloballyPositioned { origin.value = it.positionInWindow() },
    ) {
        // 28dp 视觉胶囊居中；44dp 是触控热区（点按范围）。
        Box(
            Modifier
                .matchParentSize()
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(container),
        )
        // 激活胶囊按实测位置滑动（major GridViewTabs.tsx:41 layoutId spring(460,36,0.9)）。
        Box(Modifier.matchParentSize()) {
            val activeBounds = activeSection?.let { bounds[it.key] }
            if (activeBounds != null) {
                val x by animateFloatAsState(
                    targetValue = activeBounds.left - origin.value.x,
                    animationSpec = spring(dampingRatio = FoliaGridMotion.tabSpringDampingRatio, stiffness = FoliaGridMotion.tabSpringStiffness),
                    label = "sectionPillX",
                )
                val w by animateDpAsState(
                    targetValue = with(density) { activeBounds.width.toDp() },
                    animationSpec = springSpec,
                    label = "sectionPillW",
                )
                Box(
                    Modifier
                        .offset { IntOffset(x.roundToInt(), with(density) { 10.dp.roundToPx() }) }
                        .width(w)
                        .height(24.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(activePill),
                )
            }
        }
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onOpenMap != null) {
                GridViewTabItem(
                    icon = FoliaIcons.Map,
                    label = mapLabel,
                    showLabel = true,
                    active = false,
                    color = softText,
                    onClick = onOpenMap,
                )
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .width(1.dp)
                        .height(14.dp)
                        .background(divider),
                )
            }
            sections.forEach { section ->
                val active = !section.door && section.key == activeKey
                val showLabel = section.door || active || section.icon == null
                GridViewTabItem(
                    icon = section.icon,
                    label = section.label,
                    showLabel = showLabel,
                    active = active,
                    color = if (active) strongText else softText,
                    onBounds = { bounds[section.key] = it },
                    onClick = { if (section.door || !active) onSelect(section) },
                )
            }
        }
    }
}

/** 二级页签的一项：44dp 触控盒；内部 24dp 胶囊（激活底色由外层滑动胶囊绘制）。 */
@Composable
private fun GridViewTabItem(
    icon: ImageVector?,
    label: String,
    showLabel: Boolean,
    active: Boolean,
    color: Color,
    onBounds: ((Rect) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val labelAlpha by animateFloatAsState(
        targetValue = if (showLabel) 1f else 0f,
        animationSpec = tween(
            durationMillis = FoliaGridMotion.TAB_LABEL_MS,
            delayMillis = if (active) FoliaGridMotion.TAB_LABEL_DELAY_MS else 0,
        ),
        label = "sectionTabLabel",
    )
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 44.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(percent = 50))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(24.dp)
                .onGloballyPositioned { onBounds?.invoke(it.boundsInWindow()) }
                .padding(horizontal = if (showLabel) 12.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(13.dp),
                )
            }
            if (showLabel) {
                Text(
                    text = label,
                    color = color,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = labelAlpha },
                )
            }
        }
    }
}
