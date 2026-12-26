package dev.folia.player.ui.feature.playerpanel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.model.Track
import dev.folia.player.ui.icons.FoliaIcons
import dev.folia.player.ui.kit.FoliaTextInputDialog
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay

/**
 * 播放列表页签（对齐 major `panelTab/QueueTab.tsx`）：
 *
 * - 空队列：整页一颗 `ListMusic 28` 的空态「播放列表为空」，不画头部；
 * - 头部高 36：「播放队列 N」（13/20 semibold，数量正常字重 t3），右侧依次为
 *   「保存为歌单」quiet 文字钮（条件出现）、速记簿（NotebookPen 15）、队列拼贴（PanelsTopLeft 15）、
 *   打乱队列（Shuffle 15）；
 * - 列表：行高 48、最多 7.5 行（360），下限 2 行；列表高度按标签页可用高度收紧，下面还有内容时
 *   底部 32dp 渐隐；自动滚到当前曲的前一行；
 * - 行：无封面。整行圆角 8、左 12 右 6；当前曲铺 `fill` 底 + 左侧 3×20 强调条，歌名加粗；
 *   标题 13/19、副标题 12/17 t3；行尾三枚 28dp 图标钮（下一首播放 ListPlus / 移到队尾 ListEnd /
 *   从队列中删除 Trash2，图标 15）。触屏没有 hover，三枚动作按 D8 常显。
 */
@Composable
fun PanelQueueTab(
    queue: List<Track>,
    currentIndex: Int,
    onPlayAt: (Int) -> Unit,
    onMoveToNext: (Int) -> Unit,
    onMoveToEnd: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    canSavePlaylist: Boolean = false,
    onSavePlaylist: (String) -> Unit = {},
    onOpenScratchpad: (() -> Unit)? = null,
    onOpenLattice: (() -> Unit)? = null,
) {
    var saveDialogOpen by remember { mutableStateOf(false) }

    if (queue.isEmpty()) {
        PanelEmptyState(
            icon = FoliaIcons.QueueMusic,
            message = "播放列表为空",
            modifier = modifier,
        )
        return
    }

    val reduced = LocalReducedMotion.current
    val tabRoom = LocalPanelTabRoom.current
    val listState = rememberLazyListState()

    val rowsPx = minOf(RowHeight * queue.size, ListMaxHeight)
    val listHeight = maxOf(
        minOf(rowsPx, RowHeight * 2),
        minOf(tabRoom - HeadHeight, rowsPx),
    )

    val hasMoreBelow by remember(queue.size) {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            if (last == null) {
                queue.size > 1
            } else {
                val viewportEnd = info.viewportEndOffset
                last.index < queue.size - 1 || last.offset + last.size > viewportEnd + 4
            }
        }
    }

    // 自动滚到当前曲的前一行（当前曲贴到列表顶部，刚播完的那首仍在视野里）。
    var lastScrolledIndex by remember { mutableStateOf(-1) }
    var initialMount by remember { mutableStateOf(true) }
    LaunchedEffect(currentIndex, queue.size) {
        if (currentIndex !in queue.indices) return@LaunchedEffect
        val songChanged = lastScrolledIndex != -1 && lastScrolledIndex != currentIndex
        val target = maxOf(0, currentIndex - 1)
        val instant = initialMount || !songChanged || reduced
        if (!initialMount) delay(50)
        if (instant) listState.scrollToItem(target) else listState.animateScrollToItem(target)
        lastScrolledIndex = currentIndex
        initialMount = false
    }

    Column(modifier = modifier.fillMaxWidth()) {
        HeadRow(
            count = queue.size,
            canSavePlaylist = canSavePlaylist,
            onSaveClick = { saveDialogOpen = true },
            onOpenScratchpad = onOpenScratchpad,
            onOpenLattice = onOpenLattice,
            onShuffle = onShuffle,
            shuffleEnabled = queue.size > 1,
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .height(listHeight)
                .then(
                    if (hasMoreBelow) {
                        Modifier
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color.Black),
                                        startY = size.height - FadeHeight.toPx(),
                                        endY = size.height,
                                    ),
                                    blendMode = BlendMode.DstOut,
                                )
                            }
                    } else {
                        Modifier
                    },
                ),
        ) {
            itemsIndexed(queue) { index, track ->
                PanelQueueRow(
                    track = track,
                    isCurrent = index == currentIndex,
                    onPlay = { onPlayAt(index) },
                    onMoveToNext = { onMoveToNext(index) },
                    onMoveToEnd = { onMoveToEnd(index) },
                    onRemove = { onRemoveAt(index) },
                )
            }
        }
    }

    FoliaTextInputDialog(
        open = saveDialogOpen,
        title = "保存为歌单",
        placeholder = "输入歌单名称",
        confirmLabel = "保存",
        onConfirm = { name -> onSavePlaylist(name) },
        onDismissRequest = { saveDialogOpen = false },
    )
}

private val RowHeight = 48.dp
private val HeadHeight = 36.dp
private val ListMaxHeight = 360.dp
private val FadeHeight = 32.dp

@Composable
private fun HeadRow(
    count: Int,
    canSavePlaylist: Boolean,
    onSaveClick: () -> Unit,
    onOpenScratchpad: (() -> Unit)?,
    onOpenLattice: (() -> Unit)?,
    onShuffle: () -> Unit,
    shuffleEnabled: Boolean,
) {
    val colors = FoliaTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HeadHeight)
            .padding(start = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "播放队列",
                color = colors.textSecondary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = count.toString(),
                color = colors.textTertiary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                maxLines = 1,
            )
        }
        if (canSavePlaylist) {
            PanelQuietButton(text = "保存为歌单", onClick = onSaveClick)
        }
        if (onOpenScratchpad != null) {
            PanelSmallIconButton(
                icon = FoliaIcons.EditNote,
                contentDescription = "在速记簿里展开播放队列",
                onClick = onOpenScratchpad,
            )
        }
        if (onOpenLattice != null) {
            PanelSmallIconButton(
                icon = FoliaIcons.PanelsTopLeft,
                contentDescription = "队列拼贴",
                onClick = onOpenLattice,
            )
        }
        PanelSmallIconButton(
            icon = FoliaIcons.Shuffle,
            contentDescription = "打乱队列",
            onClick = onShuffle,
            enabled = shuffleEnabled,
        )
    }
}

@Composable
private fun PanelQueueRow(
    track: Track,
    isCurrent: Boolean,
    onPlay: () -> Unit,
    onMoveToNext: () -> Unit,
    onMoveToEnd: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = FoliaTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(RowHeight)
            .clip(shape)
            .background(if (isCurrent) colors.fill else Color.Transparent)
            .foliaTap(onClick = onPlay),
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                    .background(colors.accent),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(RowHeight)
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = track.title,
                        color = colors.primary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = track.displaySubtitle,
                    color = colors.textTertiary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PanelSmallIconButton(
                    icon = FoliaIcons.PlaylistAdd,
                    contentDescription = "下一首播放",
                    onClick = onMoveToNext,
                )
                PanelSmallIconButton(
                    icon = FoliaIcons.ListEnd,
                    contentDescription = "移到队尾",
                    onClick = onMoveToEnd,
                )
                PanelSmallIconButton(
                    icon = FoliaIcons.Trash2,
                    contentDescription = "从队列中删除",
                    onClick = onRemove,
                )
            }
        }
    }
}
