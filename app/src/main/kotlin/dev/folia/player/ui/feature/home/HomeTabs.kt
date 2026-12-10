package dev.folia.player.ui.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.folia.player.state.home.HomeTab
import dev.folia.player.state.home.LocalSection
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.theme.FoliaTab
import dev.folia.player.ui.theme.FoliaTheme
import kotlin.math.roundToInt
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 首页页签胶囊族（Grid3DHomeTabs.tsx + GridViewTabs.tsx）：
 * 容器玻璃底、激活项底下白色滑块（spring stiffness 460 / dampingRatio 0.885，M60）、
 * 文字颜色 300ms 过渡（M61）。安卓无 hover，页签切换即视觉反馈。
 */

/** 通用胶囊页签行：一级页签与本地 section 页签共用同一滑块逻辑。 */
@Composable
private fun <T> PillTabRow(
    tabs: List<T>,
    label: (T) -> String,
    isActive: (T) -> Boolean,
    onSelect: (T) -> Unit,
    containerColor: Color,
    pillColor: Color,
    activeText: Color,
    inactiveText: Color,
    textStyle: TextStyle,
    itemPaddingH: Dp,
    itemPaddingV: Dp,
    modifier: Modifier = Modifier,
    labelMaxWidth: Dp = Dp.Unspecified,
    itemHeight: Dp = Dp.Unspecified,
    /** 页签左侧的额外入口（GridViewTabs 的「地图」胶囊 + 竖线分隔）；null = 纯页签。 */
    leading: (@Composable () -> Unit)? = null,
) {
    val springSpec = spring<Dp>(dampingRatio = FoliaTab.snapDampingRatio, stiffness = FoliaTab.snapStiffness)
    // 页签记窗口坐标，滑块渲染时再用容器当前原点现算相对位置：
    // 1) 坐标系统一在 padding 之后的内层（滑块也在内层），滑块四周留出 containerPadding 灰边（PC p-1）；
    // 2) 消除容器/页签定位回调的时序依赖，首帧不再错位。
    val containerOrigin = remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val windowBounds = remember { mutableStateMapOf<T, androidx.compose.ui.geometry.Rect>() } // key → 窗口 bounds

    Box(
        modifier = modifier
            .clip(FoliaRadius.pill)
            .background(containerColor)
            .padding(FoliaTab.containerPadding)
            .onGloballyPositioned { containerOrigin.value = it.positionInWindow() },
    ) {
        // 定位层：与内容区同尺寸（matchParentSize 不影响外层自身大小），滑块在其中
        // 按激活页签的 bounds 摆放——不能把 matchParentSize 直接挂在滑块上，
        // 否则它会强制滑块宽度等于整行（一个页签变三个页签长）。
        Box(Modifier.matchParentSize()) {
            val activeTab = tabs.firstOrNull(isActive)
            val origin = containerOrigin.value
            val activeBounds = activeTab?.let { tab ->
                windowBounds[tab]?.let { rect -> (rect.left - origin.x) to rect.width }
            }
            if (activeBounds != null) {
                val pillX by animateFloatAsState(
                    targetValue = activeBounds.first,
                    animationSpec = spring(dampingRatio = FoliaTab.snapDampingRatio, stiffness = FoliaTab.snapStiffness),
                    label = "tabPillX",
                )
                val pillW by animateDpAsState(
                    targetValue = with(LocalDensity.current) { activeBounds.second.toDp() },
                    animationSpec = springSpec,
                    label = "tabPillW",
                )
                Box(
                    Modifier
                        .offset { IntOffset(pillX.roundToInt(), 0) }
                        .width(pillW)
                        .fillMaxHeight()
                        .background(pillColor, FoliaRadius.pill),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            leading?.invoke()
            tabs.forEach { tab ->
                val active = isActive(tab)
                val targetColor = if (active) activeText else inactiveText
                val color by animateColorAsState(
                    targetValue = targetColor,
                    animationSpec = tween(durationMillis = 300),
                    label = "tabText",
                )
                var contentModifier = Modifier
                    .onGloballyPositioned { coords ->
                        windowBounds[tab] = coords.boundsInWindow()
                    }
                    .clip(FoliaRadius.pill)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelect(tab) },
                    )
                contentModifier = if (itemHeight != Dp.Unspecified) {
                    contentModifier.height(itemHeight)
                } else {
                    contentModifier.padding(vertical = itemPaddingV)
                }
                Box(contentModifier.padding(horizontal = itemPaddingH), contentAlignment = Alignment.Center) {
                    Text(
                        text = label(tab),
                        style = textStyle.copy(color = color),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (labelMaxWidth != Dp.Unspecified) Modifier.widthIn(max = labelMaxWidth) else Modifier,
                    )
                }
            }
        }
    }
}

/** 一级页签（Grid3DHomeTabs）：Folia / 本地。在线音源、舞台、队列拼贴判定不适用（差异表 D1/D5）。 */
@Composable
fun HomeTabBar(
    active: HomeTab,
    onSelect: (HomeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val isDaylight = !colors.isDark
    PillTabRow(
        tabs = HomeTab.entries.toList(),
        label = { it.label },
        isActive = { it == active },
        onSelect = onSelect,
        // 容器：亮 bg-black/5 / 暗 bg-white/10；激活胶囊白底黑字（activeText text-black）。
        containerColor = if (isDaylight) Color.Black.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.1f),
        pillColor = Color.White,
        activeText = Color.Black,
        inactiveText = if (isDaylight) Color.Black.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.6f),
        textStyle = TextStyle(fontSize = FoliaType.homeTab, fontWeight = FontWeight.Medium),
        itemPaddingH = FoliaTab.itemPaddingH,
        itemPaddingV = FoliaTab.itemPaddingV,
        labelMaxWidth = FoliaTab.itemMaxLabelWidth,
        modifier = modifier,
    )
}

/**
 * 本地页签的 section 页签（GridViewTabs 语义）：地图 / 文件夹 / 专辑 / 歌手。
 *
 * 与 sonnet `GridViewTabs.tsx` 一致：胶囊最左是一颗「地图」钮（图标 + 文字），
 * 用一条 1dp 竖线（`mx-1 h-3.5 w-px`）与后面的类型页签分开——地图是**打开目录页**的入口，
 * 不是第四个页签（它不参与 section 切换，点击即离开首页去目录 surface）。
 */
@Composable
fun LocalSectionTabs(
    active: LocalSection,
    onSelect: (LocalSection) -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier,
    /** 可见的 section 页签（设置 `show_home_tab_*`）；调用方保证非空。 */
    sections: List<LocalSection> = LocalSection.entries.toList(),
    /** 「地图」入口是否显示（设置 `show_home_directory_entry`）。 */
    showMap: Boolean = true,
) {
    val colors = FoliaTheme.colors
    // 地图钮不是页签：它不参与 section 切换，点了直接离开首页去目录 surface。
    val mapEntry: (@Composable () -> Unit)? = if (!showMap) {
        null
    } else {
        {
            Row(
                Modifier
                    .clip(FoliaRadius.pill)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenMap,
                    )
                    .height(FoliaTab.sectionItemHeight)
                    .padding(horizontal = FoliaTab.sectionItemPaddingH),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = FoliaIcons.Map,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Box(Modifier.width(6.dp))
                Text(
                    text = "地图",
                    color = colors.textSecondary,
                    fontSize = FoliaType.hint,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
            // 竖线分隔（sonnet mx-1 h-3.5 w-px，用 1dp / 14dp 等价）。
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .width(1.dp)
                    .height(14.dp)
                    .background(colors.line2),
            )
        }
    }
    PillTabRow(
        tabs = sections,
        label = { it.label },
        isActive = { it == active },
        onSelect = onSelect,
        containerColor = colors.fill2,
        pillColor = colors.raise,
        activeText = colors.primary,
        inactiveText = colors.textSecondary,
        textStyle = TextStyle(fontSize = FoliaType.hint, fontWeight = FontWeight.Medium),
        itemPaddingH = FoliaTab.sectionItemPaddingH,
        itemPaddingV = 0.dp,
        itemHeight = FoliaTab.sectionItemHeight,
        modifier = modifier
            .height(FoliaTab.sectionHeight)
            .padding(FoliaTab.sectionPadding),
        leading = mapEntry,
    )
}
