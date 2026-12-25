package dev.folia.player.ui.screen.home

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.Track
import dev.folia.domain.sorting.LocalSortField
import dev.folia.domain.sorting.SortDirection
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaCircleIconButton
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaMenu
import dev.folia.player.ui.kit.FoliaMenuAnchor
import dev.folia.player.ui.kit.FoliaMenuEntry
import dev.folia.player.ui.kit.FoliaMenuStyle
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 曲目侧栏（major `SidePanelList` + `TrackListItem`，`GridView.tsx:2302-2365`）：
 *
 * - 右侧玻璃面板（`right-6 top-24 w-80 rounded-3xl p-6 shadow-2xl border backdrop-blur-2xl`），
 *   顶部 60dp 行高虚拟列表；开合由右下角「列表」圆钮触发（`GridListSearchButton` 的点击动作）；
 * - 每行：封面 40dp + 标题（14sp semibold，单行省略）+ 歌手（10sp opacity-60）；
 *   行点击播放；行尾 收藏（收进速记簿）/ 入队（依据宿主是否给回调，缺回调不画）；
 *   编辑模式下换成移除钮；当前聚焦行高亮（`bg-black/10 dark:bg-white/10`）；
 * - 头部：标题（文件夹排序时按 major 隐藏标题）+ 排序方向钮 + 排序菜单 + 定位当前曲 + 关闭；
 * - 触屏适配：major 的行尾按钮是 hover 才出现（触屏点不到），这里常显；触控热区 44dp。
 *
 * 与信息面板的关系（集合页）：窄视口互斥、宽视口可同时打开（major 两边独立）；返回键先关本栏。
 */
@Composable
fun GridTrackPanel(
    open: Boolean,
    onClose: () -> Unit,
    title: String,
    tracks: List<Track>,
    loadCover: suspend (Long, Int) -> Bitmap?,
    /** 当前聚焦卡的下标：面板滚到它、高亮它（major `listFocusedIndex`）。 */
    focusedIndex: Int,
    onPlay: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 定位正在播放（当前曲在本页时增 nonce 让面板也滚回它）。 */
    onLocate: (() -> Unit)? = null,
    isPlayingHere: Boolean = false,
    /** 定位请求的序号：变化时强制滚到 [revealIndex]（同一下标也生效）。 */
    revealNonce: Int = 0,
    /** 本次定位请求的目标下标；null = 用 [focusedIndex]。 */
    revealIndex: Int? = null,
    /** 收进速记簿；null = 行尾不画这颗。 */
    onCollect: ((Track) -> Unit)? = null,
    /** 单曲入队；null = 行尾不画这颗。 */
    onEnqueue: ((Track) -> Unit)? = null,
    /** 编辑模式：行尾换成移除钮（major 侧栏没有编辑模式，这是集合页编辑模式的落点）。 */
    isEditMode: Boolean = false,
    /** 从集合移除；null = 编辑模式也不画移除。 */
    onRemove: ((Track) -> Unit)? = null,
    /** 文件夹（含「全部歌曲」）的排序控件；null = 不显示排序（标题照常显示）。 */
    sort: GridTrackSortUi? = null,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(24.dp)
    val listState = rememberLazyListState()
    var sortMenuOpen by remember { mutableStateOf(false) }
    // 滚动只在「打开面板」与「主动定位（revealNonce）」时发生：
    // 不跟随 focusedIndex 每次变化（拖墙 / 居中提交都会改它），否则用户正在点列表时列表被滚走，
    // 且每次拖墙结束都多出一轮 animateScrollToItem + 大块重组。
    val latestFocusedIndex = rememberUpdatedState(focusedIndex)
    val latestRevealIndex = rememberUpdatedState(revealIndex ?: focusedIndex)
    val latestTrackCount = rememberUpdatedState(tracks.size)
    var panelWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(open, revealNonce) {
        if (!open) {
            panelWasOpen = false
            return@LaunchedEffect
        }
        val count = latestTrackCount.value
        if (count == 0) return@LaunchedEffect
        val requested = if (panelWasOpen) latestRevealIndex.value else latestFocusedIndex.value
        val target = requested.coerceIn(0, count - 1)
        if (panelWasOpen) {
            listState.animateScrollToItem(target)
        } else {
            // 首次打开直接定位：集合几百首时从 0 一路滚到焦点行既慢又会持续打断点击。
            panelWasOpen = true
            listState.scrollToItem(target)
        }
    }

    AnimatedVisibility(
        visible = open,
        enter = fadeIn(tween(350, easing = gridPanelEase)) +
            slideInHorizontally(tween(350, easing = gridPanelEase)) { it / 3 } +
            scaleIn(tween(350, easing = gridPanelEase), initialScale = 0.95f),
        exit = fadeOut(tween(350, easing = gridPanelEase)) +
            slideOutHorizontally(tween(350, easing = gridPanelEase)) { it / 3 } +
            scaleOut(tween(350, easing = gridPanelEase), targetScale = 0.95f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .consumePanelPointer()
                .shadow(
                    elevation = 24.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.20f),
                    spotColor = Color.Black.copy(alpha = 0.20f),
                )
                .clip(shape)
                .background(colors.background.copy(alpha = 0.85f))
                .border(1.dp, colors.primary.copy(alpha = 0.12f), shape)
                .padding(24.dp),
        ) {
            // ---- 头部：隐藏标题时由排序方向钮领位（major headerLeadingActions）----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sort != null) {
                    FoliaCircleIconButton(
                        icon = if (sort.direction == SortDirection.ASC) {
                            FoliaIcons.ArrowUpNarrowWide
                        } else {
                            FoliaIcons.ArrowDownWideNarrow
                        },
                        contentDescription = "切换排序方向（当前${sort.direction.label}）",
                        onClick = sort.onDirectionChange,
                        size = 32.dp,
                        iconSize = 16.dp,
                        tint = colors.primary,
                    )
                }
                if (sort == null) {
                    Text(
                        text = title,
                        color = colors.primary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.45).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (onLocate != null) {
                    FoliaCircleIconButton(
                        icon = FoliaIcons.Crosshair,
                        contentDescription = "定位正在播放",
                        onClick = onLocate,
                        size = 32.dp,
                        iconSize = 18.dp,
                        tint = if (isPlayingHere) colors.accent else colors.primary,
                    )
                }
                if (sort != null) {
                    // 排序菜单：触发钮与 FoliaMenu 必须是同一个 Box 的直接子节点（Popup 以父布局为锚点）。
                    Box {
                        FoliaCircleIconButton(
                            icon = FoliaIcons.Tune,
                            contentDescription = "选择排序方式",
                            onClick = { sortMenuOpen = true },
                            size = 32.dp,
                            iconSize = 16.dp,
                            tint = colors.primary,
                        )
                        FoliaMenu(
                            expanded = sortMenuOpen,
                            onDismiss = { sortMenuOpen = false },
                            entries = LocalSortField.entries.map { field ->
                                FoliaMenuEntry(
                                    id = field.id,
                                    label = if (field == sort.field) "${field.label}（当前）" else field.label,
                                    onClick = {
                                        sort.onFieldChange(field)
                                        sortMenuOpen = false
                                    },
                                )
                            },
                            style = FoliaMenuStyle.Kit,
                            anchor = FoliaMenuAnchor.BelowEnd,
                            anchorHeight = 44.dp,
                        )
                    }
                }
                FoliaCircleIconButton(
                    icon = FoliaIcons.Close,
                    contentDescription = "关闭曲目列表",
                    onClick = onClose,
                    size = 32.dp,
                    iconSize = 18.dp,
                    tint = colors.primary,
                )
            }
            Spacer(Modifier.height(12.dp))

            // ---- 列表区：圆角 12，行高 60（major itemHeight=60）----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                if (tracks.isEmpty()) {
                    Text(
                        text = "还没有曲目",
                        color = colors.primary.copy(alpha = 0.5f),
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(
                            items = tracks,
                            key = { index, track -> "${track.id}#$index" },
                        ) { index, track ->
                            GridTrackRow(
                                track = track,
                                isActive = index == focusedIndex,
                                loadCover = loadCover,
                                onPlay = { onPlay(index) },
                                onCollect = onCollect,
                                onEnqueue = onEnqueue,
                                isEditMode = isEditMode,
                                onRemove = onRemove,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 排序控件（LocalTrackSortMenu 的 Android 版）：当前字段 + 方向 + 两个回调。 */
@Immutable
data class GridTrackSortUi(
    val field: LocalSortField,
    val direction: SortDirection,
    val onDirectionChange: () -> Unit,
    val onFieldChange: (LocalSortField) -> Unit,
)

/** 侧栏一行（major `TrackListItem`，行高 60）。 */
@Composable
private fun GridTrackRow(
    track: Track,
    isActive: Boolean,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: () -> Unit,
    onCollect: ((Track) -> Unit)?,
    onEnqueue: ((Track) -> Unit)?,
    isEditMode: Boolean,
    onRemove: ((Track) -> Unit)?,
) {
    val colors = FoliaTheme.colors
    val artistName = track.artist.substringBefore(',').trim().ifBlank { "未知歌手" }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (isActive) colors.primary.copy(alpha = 0.10f) else Color.Transparent,
                )
                .foliaTap(enabled = !isEditMode, onClick = onPlay)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 封面 40dp（rounded 4）：统一走 loadCover 这一条封面通道。
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.coverPlaceholder),
            ) {
                if (track.albumId >= 0) {
                    FoliaCover(
                        key = "grid-track-row:${track.id}:${track.albumId}",
                        load = { loadCover(track.albumId, 96) },
                        modifier = Modifier.fillMaxSize(),
                        contentDescription = track.title,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = track.title,
                    color = colors.primary,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = artistName,
                    color = colors.primary.copy(alpha = 0.60f),
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (isEditMode) {
                onRemove?.let { remove ->
                    FoliaCircleIconButton(
                        icon = FoliaIcons.Close,
                        contentDescription = "从集合移除",
                        onClick = { remove(track) },
                        size = 32.dp,
                        iconSize = 15.dp,
                        tint = Color(0xFFEF4444),
                    )
                }
            } else {
                onCollect?.let { collect ->
                    FoliaCircleIconButton(
                        icon = FoliaIcons.EditNote,
                        contentDescription = "收进速记簿",
                        onClick = { collect(track) },
                        size = 32.dp,
                        iconSize = 15.dp,
                        tint = colors.textSecondary,
                    )
                }
                onEnqueue?.let { enqueue ->
                    FoliaCircleIconButton(
                        icon = FoliaIcons.Add,
                        contentDescription = "加入队列",
                        onClick = { enqueue(track) },
                        size = 32.dp,
                        iconSize = 16.dp,
                        tint = colors.textSecondary,
                    )
                }
            }
        }
    }
}

/** 面板的滑入 + 缩放缓动（major `[0.16, 1, 0.3, 1]`）。 */
internal val gridPanelEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * 侧栏 / 信息面板是叠在六边形墙上的覆盖层：在面板根上挂一个**只占命中、不消费事件**的指针节点，
 * 让 Compose 命中测试停在面板这一层，落在面板空白处的触摸不会穿透到同级的六边形墙触发拖拽/居中
 * （等价 major `theme-glass-panel` 的 `pointer-events: auto`）。
 *
 * 注意不能在这里 consume()：面板根在 Main pass 消费后，后代 clickable / LazyColumn 的点击、
 * 拖动回收不到未消费事件，表现就是面板里所有按钮失效（关闭 / 收藏 / 入队 / 播放全都点不动）。
 */
internal fun Modifier.consumePanelPointer(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent()
        }
    }
}
