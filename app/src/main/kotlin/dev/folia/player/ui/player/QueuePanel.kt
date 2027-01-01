package dev.folia.player.ui.player

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.Track
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaMenu
import dev.folia.player.ui.kit.FoliaMenuAnchor
import dev.folia.player.ui.kit.FoliaMenuEntry
import dev.folia.player.ui.kit.foliaTap
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.theme.FoliaRadius
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 播放队列面板（业务组件，G1 的真实入口）：
 *  - 行点击 → 播放该曲
 *  - 行「更多」菜单 → 下一首播放 / 移到队尾 / 移除（对应原版 hover 三按钮，D8 映射为菜单）
 *  - 顶部 → 打乱 / 清空
 */
@Composable
fun QueuePanel(
    queue: List<Track>,
    currentIndex: Int,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlayAt: (Int) -> Unit,
    onMoveToNext: (Int) -> Unit,
    onMoveToEnd: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onShuffle: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "队列",
                color = FoliaTheme.colors.primary,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${queue.size} 首",
                color = FoliaTheme.colors.textSecondary,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.width(FoliaSpacing.sm))
            FoliaIconButton(
                icon = FoliaIcons.Shuffle,
                contentDescription = "打乱队列",
                onClick = onShuffle,
                enabled = queue.size > 2,
                size = FoliaSize.iconButton,
                iconSize = 18.dp,
            )
            FoliaIconButton(
                icon = FoliaIcons.ClearAll,
                contentDescription = "清空队列",
                onClick = onClear,
                enabled = queue.isNotEmpty(),
                size = FoliaSize.iconButton,
                iconSize = 18.dp,
            )
        }

        if (queue.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "队列为空",
                    color = FoliaTheme.colors.textTertiary,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                )
            }
            return@Column
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            // 同一首可以入队两次：key 必须带位置，只用 track.id 会让 LazyColumn 抛
            // "Key was already used" —— 那是当场闪退，不是画错。
            itemsIndexed(queue, key = { index, track -> "$index:${track.id}" }) { index, track ->
                QueueRow(
                    track = track,
                    isCurrent = index == currentIndex,
                    loadCover = loadCover,
                    onPlay = { onPlayAt(index) },
                    onMoveToNext = { onMoveToNext(index) },
                    onMoveToEnd = { onMoveToEnd(index) },
                    onRemove = { onRemoveAt(index) },
                )
            }
        }
    }
}

@Composable
private fun QueueRow(
    track: Track,
    isCurrent: Boolean,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onPlay: () -> Unit,
    onMoveToNext: () -> Unit,
    onMoveToEnd: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = FoliaTheme.colors
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isCurrent) colors.fill else Color.Transparent)
            .foliaTap(onClick = onPlay)
            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FoliaCover(
            key = track.albumId,
            load = { loadCover(track.albumId, 48) },
            modifier = Modifier
                .size(FoliaSize.queueRow)
                .clip(RoundedCornerShape(FoliaRadius.sm)),
            contentDescription = track.title,
            placeholder = sampleCoverFor(track.albumId),
        )
        Spacer(Modifier.width(FoliaSpacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isCurrent) colors.accent else colors.primary,
                fontSize = FoliaType.queueTitle,
                lineHeight = FoliaType.queueTitleLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.displaySubtitle,
                color = colors.textSecondary,
                fontSize = FoliaType.queueSubtitle,
                lineHeight = FoliaType.queueSubtitleLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box {
            FoliaIconButton(
                icon = FoliaIcons.MoreHoriz,
                contentDescription = "更多操作",
                onClick = { menuOpen = true },
                size = FoliaSize.iconButton,
                iconSize = 20.dp,
                tint = colors.textSecondary,
            )
            FoliaMenu(
                expanded = menuOpen,
                onDismiss = { menuOpen = false },
                entries = listOf(
                    FoliaMenuEntry("next", "下一首播放") {
                        menuOpen = false
                        onMoveToNext()
                    },
                    FoliaMenuEntry("end", "移到队尾") {
                        menuOpen = false
                        onMoveToEnd()
                    },
                    FoliaMenuEntry("remove", "移除", danger = true, dividerBefore = true) {
                        menuOpen = false
                        onRemove()
                    },
                ),
                anchor = FoliaMenuAnchor.BelowEnd,
            )
        }
    }
}
