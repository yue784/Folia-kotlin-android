package dev.folia.player.ui.feature.walltools

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.folia.domain.model.LibraryWallLook
import dev.folia.domain.model.Track
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme

/**
 * 胶囊右端的挂件按钮 + 它锚定的玻璃面板与队列浮岛（对应 sonnet `WallToolsButton`）。
 *
 * 布局照 `.lattice-tools-stack`：`column-reverse`、底 64px、右 0、gap 8px，所以从下往上是
 * **按钮 → 面板 → 队列浮岛**，两块玻璃左右对齐、宽度同为 [WallToolsPanel] 的宽度。
 *
 * 用 [Popup] 承载：面板要盖在墙上，不受底栏的父布局裁剪；`focusable` 让系统返回键先关面板。
 * 点击遮罩关闭与 sonnet 的「点外部关闭」一致。
 */
@Composable
fun WallToolsDock(
    open: Boolean,
    look: LibraryWallLook,
    posterTint: Boolean,
    volume: Float,
    muted: Boolean,
    queue: List<Track>,
    currentIndex: Int,
    canShuffle: Boolean,
    hasCurrent: Boolean,
    onDismiss: () -> Unit,
    onShuffle: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onMoveToNext: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onOpenPlayer: () -> Unit,
    /** 面板里的「墙面外观 → 透光」这一行是否出现（网格主题没有墙）。 */
    showWallLook: Boolean = true,
    /** 快捷排里的「队列拼贴」格；null = 这一格不画。 */
    onOpenQueue: (() -> Unit)? = null,
    /** 打开设置；null = 外壳没给动作（组件探针），这一格不画。 */
    onOpenSettings: (() -> Unit)? = null,
    /** 墙面灯光：面板底部「开灯 / 关灯」。 */
    lightsOn: Boolean = true,
    onToggleLights: () -> Unit = {},
    /** 「操作提示」的行（说明 + 标签）。 */
    helpRows: List<WallToolsHelpRow> = emptyList(),
    /**
     * 面板底边到屏幕底边的距离：胶囊 56 + 底留白 8 + 间距 24 = 88dp，再叠系统导航栏。
     * （sonnet `.lattice-tools-stack { bottom: 64px }` 是贴胶囊顶边，真机上会压住胶囊。）
     */
    bottomInset: Dp = 88.dp,
    onCycleLook: () -> Unit,
    onTogglePosterTint: () -> Unit,
    onVolumePreview: (Float) -> Unit,
    onVolumeCommit: (Float) -> Unit,
    onToggleMute: () -> Unit,
) {
    if (!open) return

    var queueOpen by remember { mutableStateOf(false) }

    Popup(
        alignment = Alignment.BottomEnd,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Box(Modifier.fillMaxSize()) {
            // 点外部关闭：sonnet 在 document 上听 pointerdown，落在 rootRef 之外就收起。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .foliaTap(onClick = onDismiss),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = BottomEndInset, bottom = bottomInset),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(StackGap),
            ) {
                AnimatedVisibility(
                    visible = queueOpen,
                    enter = fadeIn(tween(180)) + scaleIn(
                        tween(180),
                        initialScale = 0.96f,
                        transformOrigin = TransformOrigin(1f, 1f),
                    ),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.96f),
                ) {
                    WallToolsQueueIsland(
                        queue = queue,
                        currentIndex = currentIndex,
                        onPlayAt = onPlayAt,
                        onMoveToNext = onMoveToNext,
                        onRemoveAt = onRemoveAt,
                        onClear = onClearQueue,
                    )
                }
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn(tween(200)) + scaleIn(
                        tween(200),
                        initialScale = 0.9f,
                        transformOrigin = TransformOrigin(1f, 1f),
                    ),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.9f),
                ) {
                    WallToolsPanel(
                        look = look,
                        showWallLook = showWallLook,
                        posterTint = posterTint,
                        volume = volume,
                        muted = muted,
                        queueOpen = queueOpen,
                        canShuffle = canShuffle,
                        hasCurrent = hasCurrent,
                        onShuffle = onShuffle,
                        onToggleQueue = { queueOpen = !queueOpen },
                        onOpenQueue = onOpenQueue?.let { go ->
                            {
                                onDismiss()
                                go()
                            }
                        },
                        onOpenPlayer = {
                            onDismiss()
                            onOpenPlayer()
                        },
                        onOpenSettings = onOpenSettings?.let { go ->
                            {
                                onDismiss()
                                go()
                            }
                        },
                        onCycleLook = onCycleLook,
                        onTogglePosterTint = onTogglePosterTint,
                        onVolumePreview = onVolumePreview,
                        onVolumeCommit = onVolumeCommit,
                        onToggleMute = onToggleMute,
                        lightsOn = lightsOn,
                        onToggleLights = onToggleLights,
                        helpRows = helpRows,
                    )
                }
            }
        }
    }
}

/**
 * 队列浮岛（对应 sonnet `WallToolsQueueIsland`）。
 *
 * 结构：头部 36dp（「播放队列 · N 首」+ 清空两步确认）+ 列表（行 40dp）。
 * 高度 `2 + 36 + min(n,8) × 40`，最小 112 —— 与 `queueIslandHeight` 完全一致。
 */
@Composable
fun WallToolsQueueIsland(
    queue: List<Track>,
    currentIndex: Int,
    onPlayAt: (Int) -> Unit,
    onMoveToNext: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val dark = colors.isDark
    var clearPending by remember { mutableStateOf(false) }
    // 队列空了就没有「待确认」这回事（sonnet 同一条 effect）。
    LaunchedEffect(queue.size) { if (queue.isEmpty()) clearPending = false }

    val listState = rememberLazyListState()
    // 打开时把当前曲滚到中间（sonnet 量完高度后 align: 'center'）。
    LaunchedEffect(currentIndex, queue.size) {
        if (currentIndex in queue.indices) {
            listState.scrollToItem((currentIndex - 3).coerceAtLeast(0))
        }
    }

    val rows = minOf(queue.size, IslandMaxRows)
    val islandHeight = IslandBorder + IslandHeaderHeight + IslandRowHeight * rows

    BoxWithConstraints(modifier = modifier) {
        val width = minOf(PanelWidth, maxWidth - BottomEndInset * 2)
        Column(
            modifier = Modifier
                .width(width)
                .height(if (queue.isEmpty()) IslandMinHeight else islandHeight)
                .shadow(
                    elevation = 24.dp,
                    shape = IslandShape,
                    ambientColor = Color.Black.copy(alpha = 0.30f),
                    spotColor = Color.Black.copy(alpha = 0.30f),
                )
                .clip(IslandShape)
                .background(if (dark) PanelFillDark else PanelFillLight)
                .border(
                    1.dp,
                    if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f),
                    IslandShape,
                ),
        ) {
            // ---- 头部 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IslandHeaderHeight)
                    .padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "播放队列 · ${queue.size} 首",
                    color = colors.primary.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (queue.isNotEmpty()) {
                    HeaderAction(
                        text = if (clearPending) "确认清空" else null,
                        dark = dark,
                        confirming = clearPending,
                        onClick = {
                            if (clearPending) {
                                clearPending = false
                                onClear()
                            } else {
                                clearPending = true
                            }
                        },
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)),
            )
            // ---- 列表 ----
            if (queue.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("队列是空的", color = colors.primary.copy(alpha = 0.45f), fontSize = 12.sp)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                ) {
                    itemsIndexed(queue, key = { _, t -> t.id }) { index, track ->
                        QueueRow(
                            track = track,
                            current = index == currentIndex,
                            dark = dark,
                            onPlay = { onPlayAt(index) },
                            onMoveToNext = { onMoveToNext(index) },
                            onRemove = { onRemoveAt(index) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderAction(
    text: String?,
    dark: Boolean,
    confirming: Boolean,
    onClick: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (confirming) colors.accent else Color.Transparent)
            .foliaTap(onClick = onClick)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Lucide.Trash2,
            contentDescription = if (confirming) "确认清空" else "清空队列",
            tint = if (confirming) colors.onAccent else colors.primary.copy(alpha = 0.72f),
            modifier = Modifier.size(15.dp),
        )
        if (text != null) {
            Text(
                text = text,
                color = colors.onAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** 一行（40dp）：把手、当前曲竖条、歌名 / 歌手；右侧两个动作。 */
@Composable
private fun QueueRow(
    track: Track,
    current: Boolean,
    dark: Boolean,
    onPlay: () -> Unit,
    onMoveToNext: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IslandRowHeight)
            .clip(RoundedCornerShape(10.dp))
            .background(if (current) {
                if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f)
            } else {
                Color.Transparent
            })
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 把手：触屏没有悬停，sonnet 在 `@media (hover: none)` 下常显 0.4。
        Box(modifier = Modifier.width(18.dp).height(32.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = FoliaIcons.Menu,
                contentDescription = null,
                tint = colors.primary.copy(alpha = 0.4f),
                modifier = Modifier.size(13.dp),
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .foliaTap(onClick = onPlay)
                .padding(start = 2.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 当前曲的强调色竖条（3×18，圆角 2）。
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (current) colors.accent else Color.Transparent),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = colors.primary,
                    fontSize = 12.5.sp,
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.displaySubtitle,
                    color = colors.primary.copy(alpha = 0.52f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        RowAction(FoliaIcons.PlayArrow, "下一首播放", dark, onMoveToNext)
        RowAction(FoliaIcons.Close, "从队列移除", dark, onRemove)
    }
}

@Composable
private fun RowAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, dark: Boolean, onClick: () -> Unit) {
    val colors = FoliaTheme.colors
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .foliaTap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = colors.primary.copy(alpha = 0.7f),
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * 胶囊右端的挂件按钮（对应 sonnet `SlideActionButton` 的 **docked 档**）。
 *
 * 照 `SlideActionButton.tsx` 的 docked 分支抄：
 * - `w-12 h-12` 48dp 的盒子再 `scale-[0.8333] origin-right` → 视觉 **40dp**，正好填满胶囊的 `w-10` 挂件位；
 * - **没有自己的底色**（`bg-transparent`）、没有描边、没有投影 —— 它站在胶囊的玻璃上，只画一个图标；
 * - 图标 `size={20}` 随缩放落到 17dp；未打开是 `Settings2`，打开换成 `X`；
 * - 文字色 = 主题前景色（日光 `text-zinc-900` / 夜间 `text-white`）。
 */
@Composable
fun WallToolsButton(
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Box(
        modifier = modifier
            .size(ButtonVisualSize)
            .clip(CircleShape)
            .foliaTap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (open) FoliaIcons.Close else FoliaIcons.Settings2,
            contentDescription = if (open) "收起面板" else "打开面板",
            tint = colors.primary.copy(alpha = 0.92f),
            modifier = Modifier.size(ButtonIconSize),
        )
    }
}

// ---- 数值（WallToolsQueueIsland.css / WallToolsButton.css） ----

private val IslandShape = RoundedCornerShape(20.dp)
private val IslandHeaderHeight = 36.dp
private val IslandRowHeight = 40.dp
private val IslandMaxRows = 8
private val IslandMinHeight = 112.dp
private val IslandBorder = 2.dp

/** 挂件按钮的视觉尺寸：48dp × 0.8333 ≈ 40dp（`w-12 h-12 scale-[0.8333]`）。 */
private val ButtonVisualSize = 40.dp

/** 按钮图标：`size={20}` 随 0.8333 缩放 ≈ 17dp。 */
private val ButtonIconSize = 17.dp

/** `.lattice-tools-stack { bottom: 64px; gap: 8px }`：面板与浮岛之间的缝。 */
private val StackGap = 8.dp

/** 面板与屏幕右 / 下的留白（`@media (max-width: 640px) { right: 16px; bottom: 16px }`）。 */
private val BottomEndInset = 16.dp
