package dev.folia.player.ui.player

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.RepeatMode
import dev.folia.domain.model.Track
import dev.folia.player.ui.kit.FoliaCover
import dev.folia.player.ui.kit.FoliaIconButton
import dev.folia.player.ui.kit.FoliaProgressBar
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.kit.sampleCoverFor
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaSize
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.util.formatTime

/**
 * 底部播放胶囊（业务组件，对应原版 FloatingPlayerControls）：
 * 玻璃底 + 细边，圆角 28dp；封面/标题点击展开到播放页；循环 / 上一首 / 播放 / 下一首 / 进度条全部真实接通。
 *
 * 材质照 `capsuleGlass.ts:11-18` + `bottomDock.css`：
 * 深色 `bg-black/40`、浅色 `bg-white/60`，描边 `rgba(255,255,255,.09)` / `rgba(0,0,0,.06)`，
 * 投影 `0 25px 50px -12px rgba(0,0,0,.25)`。
 */
@Composable
fun FloatingPlayerControls(
    track: Track?,
    snapshot: PlaybackSnapshot,
    loadCover: suspend (Long, Int) -> Bitmap?,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val playing = snapshot.status == dev.folia.domain.model.PlaybackStatus.PLAYING
    val durationMs = snapshot.durationMs
    val capsuleShape = RoundedCornerShape(CAPSULE_RADIUS)
    val glassColor = if (colors.isDark) {
        FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_DARK)
    } else {
        FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_LIGHT)
    }
    val edgeColor = if (colors.isDark) FoliaPanelColors.edgeDark else FoliaPanelColors.edgeLight

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = CAPSULE_ELEVATION,
                shape = capsuleShape,
                ambientColor = Color.Black.copy(alpha = 0.25f),
                spotColor = Color.Black.copy(alpha = 0.25f),
            )
            .clip(capsuleShape)
            .background(glassColor)
            .border(1.dp, edgeColor, capsuleShape)
            .padding(horizontal = FoliaSpacing.lg, vertical = FoliaSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 封面 + 标题：点击展开播放页
            Row(
                modifier = Modifier
                    .weight(1f)
                    .foliaClickable(onClick = onOpenPlayer),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FoliaCover(
                    key = track?.albumId,
                    load = { if (track != null) loadCover(track.albumId, 40) else null },
                    modifier = Modifier
                        .size(COVER_SIZE)
                        .clip(RoundedCornerShape(FoliaSpacing.sm)),
                    contentDescription = track?.title,
                    placeholder = sampleCoverFor(track?.albumId),
                )
                Spacer(Modifier.width(FoliaSpacing.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track?.title ?: "未在播放",
                        color = colors.primary,
                        fontSize = FoliaType.rowEmphasis,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.displaySubtitle ?: "从曲库选择一首开始播放",
                        color = colors.textSecondary,
                        fontSize = FoliaType.hint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.width(FoliaSpacing.sm))

            FoliaIconButton(
                icon = repeatIcon(snapshot.repeatMode),
                contentDescription = "循环模式：${snapshot.repeatMode}",
                onClick = onCycleRepeat,
                size = FoliaSize.iconButton,
                iconSize = 18.dp,
                tint = if (snapshot.repeatMode != RepeatMode.OFF) colors.accent else colors.textSecondary,
            )
            FoliaIconButton(
                icon = Icons.Filled.Shuffle,
                contentDescription = "打乱队列",
                onClick = onShuffle,
                size = FoliaSize.iconButton,
                iconSize = 18.dp,
                tint = colors.textSecondary,
            )
            FoliaIconButton(
                icon = Icons.Filled.SkipPrevious,
                contentDescription = "上一首",
                onClick = onPrevious,
                enabled = snapshot.hasPrevious,
                size = FoliaSize.iconButton,
                iconSize = 22.dp,
            )
            FoliaIconButton(
                icon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                onClick = onToggle,
                enabled = track != null,
                size = FoliaSize.playButton,
                iconSize = 26.dp,
                circular = true,
                tint = colors.onAccent,
                container = colors.accent,
            )
            FoliaIconButton(
                icon = Icons.Filled.SkipNext,
                contentDescription = "下一首",
                onClick = onNext,
                enabled = snapshot.hasNext,
                size = FoliaSize.iconButton,
                iconSize = 22.dp,
            )
        }

        Spacer(Modifier.size(FoliaSpacing.sm))

        var scrubFraction by remember { mutableStateOf<Float?>(null) }
        val shownPositionMs = scrubFraction?.let { (it * durationMs).toLong() } ?: snapshot.positionMs
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatTime(shownPositionMs),
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.Medium,
            )
            FoliaProgressBar(
                progress = snapshot.progress,
                onSeekFraction = { fraction ->
                    if (durationMs > 0) onSeek((fraction * durationMs).toLong())
                },
                onScrubFraction = { scrubFraction = it },
                enabled = durationMs > 0,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = FoliaSpacing.sm),
            )
            Text(
                text = formatTime(durationMs),
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private fun repeatIcon(mode: RepeatMode): ImageVector = when (mode) {
    RepeatMode.ONE -> Icons.Filled.RepeatOne
    else -> Icons.Filled.Repeat
}

private val CAPSULE_RADIUS = 28.dp
private val COVER_SIZE = 40.dp

/** 投影 `0 25px 50px -12px rgba(0,0,0,.25)`（capsuleGlass.ts:17）。 */
private val CAPSULE_ELEVATION = 25.dp
