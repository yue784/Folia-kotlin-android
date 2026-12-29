package dev.folia.player.ui.feature.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.folia.player.state.home.HomeCard
import dev.folia.player.state.home.HomeCardType
import dev.folia.player.state.home.homeDisplayName
import dev.folia.player.state.home.homeSecondaryText
import dev.folia.player.ui.feature.morph.LocalMorphFlight
import dev.folia.player.ui.feature.morph.MorphFlight
import dev.folia.player.ui.theme.FoliaCardRail
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMorph
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 首页网格滑轨（major `Grid3DSlider.tsx` 的 Compose 版本，无 Canvas / 手势自绘）。
 *
 * 参数（宽 + 高双条件，`Grid3DSlider.tsx:301-317`）：
 *  - 窄（<768）→ 192；宽且矮（<380 高）→ 208；宽且够高 → 218 / 312 / 360（按 1440/2000 与高度档）；
 *  - 卡间距 48；变换半径 600、峰值缩放 card 1.2 / image 1.25、最小 0.5、透明度 1−0.85t（≥0.15）、
 *    上浮 6dp、焦点 z 最高；
 *  - 安卓适配：**高度不足时按比例缩小**。短视口（<380 高）不做 1.2 放大，极矮时相纸卡降为
 *    紧凑文字（标题 + 单行副文本，甚至只留标题），保证「页头 / 页签 / 信息条 / 卡片」都在屏内；
 *  - 两套卡片样式由设置 `grid3d_card_style` 决定（见 [GridCardStyle]）。
 *
 * 交互：点非焦点卡 → 平滑居中并成为焦点（报告给宿主）；点焦点卡 → [onSelect]（打开集合/歌单）；
 * 拖动 / 快速滑动由 LazyRow 承担；滚动停止后把最近视口中心的卡报告为焦点（major `handleScroll` 的 closestIndex）；
 * 键盘 / 滚轮 / hover 是桌面行为，安卓触屏不适用。
 */
@Composable
fun GridSlider(
    cards: List<HomeCard>,
    focusedIndex: Int,
    onFocusedIndexChange: (Int) -> Unit,
    onSelect: (HomeCard, Int) -> Unit,
    loadCover: suspend (Long, Int) -> Bitmap?,
    emptyMessage: String,
    style: GridCardStyle,
    modifier: Modifier = Modifier,
    /** 滑轨上方要避开的浮层高度（二级页签 + 动作行），由宿主的 overlay 行决定。 */
    topInset: Dp = 0.dp,
    /** 数据还没到时画 5 张骨架（major `Grid3DSlider` 的 isLoading 分支）。 */
    loading: Boolean = false,
    /** 底部有悬浮播放条时（major `hasFloatingPlayer`）宽/高阈值上移一档：380→420、600→660、720→780。 */
    hasFloatingPlayer: Boolean = false,
) {
    val colors = FoliaTheme.colors
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val width = maxWidth
        val height = maxHeight

        // major 的三档几何都按容器真实宽高算（不是窗口/屏幕）；有悬浮播放条时阈值上移（:301-317）。
        val isNarrow = width < 768.dp
        val shortThreshold = if (hasFloatingPlayer) 420.dp else 380.dp
        val largeHeight = if (hasFloatingPlayer) 660.dp else 600.dp
        val ultraHeight = if (hasFloatingPlayer) 780.dp else 720.dp
        val isShort = height < shortThreshold
        val isLargeDesktop = !isShort && !isNarrow && width >= 1440.dp && height >= largeHeight
        val isUltraDesktop = !isShort && !isNarrow && width >= 2000.dp && height >= ultraHeight
        val widthCover: Dp = when {
            isNarrow -> 192.dp
            isShort -> 208.dp
            isUltraDesktop -> 360.dp
            isLargeDesktop -> 312.dp
            else -> 218.dp
        }

        // 短视口放弃 1.2 装饰性放大：不然只能把卡片缩到读不清，或让卡片溢出被裁。
        val peakScale = when {
            isShort -> 1f
            style == GridCardStyle.Image -> FoliaCardRail.peakScaleImage
            else -> FoliaCardRail.peakScaleCard
        }
        val infoReserve = if (isShort) 48.dp else 88.dp
        val cardArea = (height - topInset - infoReserve).coerceAtLeast(0.dp)
        val maxUnscaled = ((cardArea - FOCUS_LIFT_BUDGET) / peakScale).coerceAtLeast(0.dp)

        // 卡片文字区高度（与 GridCard 的布局常量一一对应）：
        // 完整相纸卡 = 上下 32 + 封面下 24 + 标题 20 + 副文本 (4+16) + 摘要 (8+28) = 132；
        // 紧凑档 = 上下 16 + 8 + 标题 18 + 副文本 (2+14) = 58 ≈ 60；只留标题 = 42 ≈ 44。
        val fullChrome = if (style == GridCardStyle.Card) 132.dp else 0.dp
        val compactChrome = if (style == GridCardStyle.Card) 60.dp else 0.dp
        val titleOnlyChrome = if (style == GridCardStyle.Card) 44.dp else 0.dp

        var compactCard = false
        var showSecondary = true
        val cover: Dp = if (style == GridCardStyle.Image) {
            minOf(widthCover, maxUnscaled).coerceAtLeast(MIN_COVER)
        } else if (!isShort && widthCover + fullChrome <= maxUnscaled) {
            minOf(widthCover, maxUnscaled - fullChrome).coerceAtLeast(MIN_COVER)
        } else {
            compactCard = true
            if (maxUnscaled - compactChrome >= COMPACT_WITH_SECONDARY_MIN) {
                minOf(widthCover, maxUnscaled - compactChrome).coerceAtLeast(MIN_COVER)
            } else {
                showSecondary = false
                minOf(widthCover, maxUnscaled - titleOnlyChrome).coerceAtLeast(MIN_COVER)
            }
        }
        val edgePadding = ((width - cover) / 2f).coerceAtLeast(0.dp)

        when {
            loading -> {
                LoadingSkeleton(style = style, cover = cover)
                return@BoxWithConstraints
            }

            cards.isEmpty() -> {
                Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(topInset))
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = emptyMessage,
                            color = colors.primary.copy(alpha = 0.4f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                }
                return@BoxWithConstraints
            }
        }

        val safeFocused = focusedIndex.coerceIn(0, cards.lastIndex)
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(topInset))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                val density = LocalDensity.current
                val transformRangePx = with(density) { FoliaCardRail.transformRange.toPx() }
                val liftPx = with(density) { FoliaCardRail.focusLift.toPx() }
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeFocused)
                val scope = rememberCoroutineScope()
                val morph = LocalMorphFlight.current
                val reducedMorph = LocalReducedMorph.current
                val cardBounds = remember { mutableStateMapOf<String, Rect>() }
                // 自己发起的焦点变化（点卡 / 滚动停下）不再触发“外部焦点滚动”，避免动画打架。
                var internalFocus by remember { mutableStateOf<Int?>(null) }
                // 首帧是「瞬时居中」，之后的外部焦点变化才用平滑滚动；首帧不居中会让焦点卡贴左边缘。
                var initialCentered by remember { mutableStateOf(false) }
                // major Grid3DSlider.tsx:180-217：远距跳转先在目标附近 staging，再平滑滑入。
                var prevFocused by remember { mutableStateOf(safeFocused) }

                // 滚动停止后：最近视口中心的卡成为焦点（major handleScroll 的 closestIndex）。
                // drop(1)：首帧布局还没居中，它的初始 idle 不算“滚动停止”——否则会把记忆的焦点冲成 0/邻卡。
                LaunchedEffect(listState, cards.size) {
                    snapshotFlow { listState.isScrollInProgress }
                        .distinctUntilChanged()
                        .drop(1)
                        .collect { scrolling ->
                            if (!scrolling) {
                                val closest = closestCardIndex(listState) ?: return@collect
                                if (closest != safeFocused) {
                                    internalFocus = closest
                                    onFocusedIndexChange(closest)
                                }
                            }
                        }
                }

                // 外部焦点（首帧恢复记忆 / 换页签 / 宿主改值）→ 精确居中。
                // 不能用 scrollToItem 当居中：contentPadding 会随内容滚走，scrollToItem 把卡对齐到视口左缘；
                // 这里按实测的卡中心与视口中心差滚过去（major 的 targetScrollLeft 等价）。
                LaunchedEffect(safeFocused, cards.size) {
                    if (internalFocus == safeFocused) {
                        internalFocus = null
                        prevFocused = safeFocused
                        return@LaunchedEffect
                    }
                    // 远距焦点切换（>18 张）：先瞬移到距目标 4 张的 staging 位置，再平滑居中，
                    // 避免 LazyRow 从列表一端滚到另一端时连续加载上百张卡。
                    if (initialCentered && !reducedMorph && kotlin.math.abs(safeFocused - prevFocused) > GRID3D_WINDOW_RADIUS) {
                        val direction = if (safeFocused > prevFocused) 1 else -1
                        val staging = (safeFocused - direction * GRID3D_LEAP_CARDS).coerceIn(0, cards.lastIndex)
                        listState.scrollToItem(staging)
                    }
                    centerCard(listState, safeFocused, animate = initialCentered)
                    prevFocused = safeFocused
                    initialCentered = true
                }

                LazyRow(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    // major：两端 edgePadding = (视口宽 − 封面) / 2，焦点卡居中、两侧各露出邻卡。
                    contentPadding = PaddingValues(horizontal = edgePadding),
                    horizontalArrangement = Arrangement.spacedBy(FoliaCardRail.cardGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(
                        count = cards.size,
                        key = { index -> cards[index].id },
                        contentType = { "grid-card" },
                    ) { index ->
                        val card = cards[index]
                        val focused = index == safeFocused
                        Box(
                            modifier = Modifier
                                .zIndex(if (focused) FoliaCardRail.maxZ else 1f)
                                .onGloballyPositioned { coords ->
                                    val rect = coords.boundsInRoot()
                                    cardBounds[card.id] = rect
                                    // 返程移形换影的落点：首页起飞的那张卡（major measureSourceCard(lastHome.sourceKey)）。
                                    val flight = morph?.flight
                                    if (flight?.direction == MorphFlight.Direction.OUT &&
                                        (focused || card.id == flight.homeSourceId)
                                    ) {
                                        morph.landReturn(rect, card.coverAlbumId)
                                    }
                                }
                                .graphicsLayer {
                                    // 每帧从 LazyList 的可见项几何算距离（major updateCardTransforms 的等价）。
                                    val info = listState.layoutInfo
                                    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
                                    if (item == null) {
                                        alpha = 0f
                                    } else {
                                        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                                        val dist = abs(item.offset + item.size / 2f - center)
                                        val t = (dist / transformRangePx).coerceIn(0f, 1f)
                                        val scale = peakScale - (peakScale - FoliaCardRail.minScale) * t
                                        scaleX = scale
                                        scaleY = scale
                                        alpha = maxOf(
                                            FoliaCardRail.minOpacity,
                                            1f - FoliaCardRail.opacityFalloff * t,
                                        )
                                        translationY = -liftPx * (1f - t)
                                    }
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    if (focused) {
                                        // 标签卡打开的是速记簿，不是集合页：不起飞。
                                        val opensCollection = card.playlistId != null || card.type != HomeCardType.PLAYLIST
                                        if (opensCollection && !reducedMorph) {
                                            cardBounds[card.id]?.let { morph?.launch(card.coverAlbumId, it, card.id) }
                                        }
                                        onSelect(card, index)
                                    } else {
                                        internalFocus = index
                                        onFocusedIndexChange(index)
                                        scope.launch { centerCard(listState, index, animate = true) }
                                    }
                                },
                        ) {
                            GridCard(
                                card = card,
                                coverSize = cover,
                                loadCover = loadCover,
                                style = style,
                                compact = compactCard,
                                showSecondary = showSecondary,
                                focused = focused,
                            )
                        }
                    }
                }
            }

            // 底部焦点信息条（major Grid3DSlider.tsx:897-911）：标题 +「N 首 · 副文本」。
            FocusInfoBar(
                card = cards[safeFocused],
                short = isShort,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 焦点信息条：标题 text-2xl / 短视口 16sp；副行等宽「N 首 · 副文本」（短视口缩到 10sp）。 */
@Composable
private fun FocusInfoBar(
    card: HomeCard,
    short: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val secondary = card.homeSecondaryText()
    val parts = listOfNotNull(
        card.trackCount.takeIf { it > 0 }?.let { "$it 首" },
        secondary.takeIf { it.isNotBlank() },
    )
    Column(
        modifier = modifier
            .padding(horizontal = 24.dp)
            .padding(top = if (short) 4.dp else 20.dp, bottom = if (short) 4.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = card.homeDisplayName(),
            color = colors.primary,
            fontSize = if (short) 16.sp else 24.sp,
            lineHeight = if (short) 22.sp else 32.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 560.dp),
        )
        if (parts.isNotEmpty()) {
            Text(
                text = parts.joinToString(" · "),
                color = colors.textSecondary,
                fontSize = if (short) 10.sp else 12.sp,
                lineHeight = if (short) 14.sp else 17.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .padding(top = if (short) 2.dp else 4.dp),
            )
        }
    }
}

/** 加载骨架（major `Grid3DSlider` isLoading：5 张、与真实卡片同宽、居中排列）。 */
@Composable
private fun LoadingSkeleton(style: GridCardStyle, cover: Dp) {
    val colors = FoliaTheme.colors
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(FoliaCardRail.cardGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(5) {
                if (style == GridCardStyle.Image) {
                    Box(
                        Modifier
                            .width(cover)
                            .height(cover)
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.fill2.copy(alpha = 0.65f)),
                    )
                } else {
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier
                            .width(cover)
                            .clip(shape)
                            .border(1.dp, colors.line2, shape)
                            .background(colors.background.copy(alpha = 0.7f))
                            .padding(16.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.fill2.copy(alpha = 0.65f)),
                        )
                        Spacer(Modifier.height(24.dp))
                        Box(
                            Modifier
                                .fillMaxWidth(0.75f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.fill2.copy(alpha = 0.65f)),
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier
                                .fillMaxWidth(0.5f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.fill2.copy(alpha = 0.65f)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 把 index 卡精确滚到视口正中。
 *
 * `scrollToItem` / `animateScrollToItem` 只把目标项对齐到视口起点，**不会**保留 contentPadding
 * （edgePadding 会随内容滚走），直接拿它居中会贴左边缘、滚动停止后按视口中心算的 closestIndex
 * 还会跳到邻卡。所以这里先保证目标可见（不可见才 scrollToItem），再按实测的「卡中心 − 视口中心」
 * 滚动差值——与 major `getGrid3DTargetScrollLeft` 等价。
 */
private suspend fun centerCard(state: LazyListState, index: Int, animate: Boolean) {
    if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) {
        state.scrollToItem(index)
    }
    val info = state.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
    val delta = item.offset + item.size / 2f - viewportCenter
    if (abs(delta) > 0.5f) {
        if (animate) state.animateScrollBy(delta) else state.scrollBy(delta)
    }
}

/** 视口中心最近的可见卡片 index（major updateCardTransforms 的 closestIndex）。 */
private fun closestCardIndex(state: LazyListState): Int? {
    val info = state.layoutInfo
    if (info.visibleItemsInfo.isEmpty()) return null
    val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
    return info.visibleItemsInfo
        .minByOrNull { abs(it.offset + it.size / 2f - viewportCenter) }
        ?.index
}

/** 远距跳转判定窗口与 staging 张数（major Grid3DSlider.tsx:84-85）。 */
private const val GRID3D_WINDOW_RADIUS = 18
private const val GRID3D_LEAP_CARDS = 4

/** 焦点卡上浮 6dp + 缩放溢出的预算：给卡片留出被裁切前的余量。 */
private val FOCUS_LIFT_BUDGET = 6.dp

/** 安卓极矮视口的最低封面（再小就只剩色块，失去辨识）。 */
private val MIN_COVER = 56.dp

/** 紧凑相纸卡还放得下「标题 + 单行副文本」的最低封面（低于它就只留标题）。 */
private val COMPACT_WITH_SECONDARY_MIN = 80.dp
