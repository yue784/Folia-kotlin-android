package dev.folia.player.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.PlaybackSnapshot
import dev.folia.domain.model.PlaybackStatus
import dev.folia.domain.model.Track
import dev.folia.player.ui.kit.FoliaProgressBar
import dev.folia.player.ui.kit.foliaClickable
import dev.folia.player.ui.theme.FoliaPanelColors
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType
import dev.folia.player.ui.util.formatTime
import dev.folia.player.ui.icons.FoliaIcons

/**
 * 底部播放条（对应设计稿第一张图）。
 *
 * 结构刻意做扁：**一条胶囊（已播时间 · 细进度线 · 总时长）+ 一枚悬浮的大圆形播放键**。
 * 封面、歌名、上一首/下一首、循环与随机都收进播放页 —— 首页需要的只有「现在到哪了」
 * 和「停一下」，把整排按钮塞进胶囊会让它比内容还抢眼。
 *
 * 胶囊整体可点 → 打开播放页；播放键压在胶囊右端、上下各露出一点，是这张设计稿的识别点。
 * 材质（深色 `bg-black/40`、浅色 `bg-white/60`、1dp 发丝边、25px 阴影）沿用原胶囊。
 */
@Composable
fun FloatingPlayerControls(
    track: Track?,
    snapshot: PlaybackSnapshot,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    val playing = snapshot.status == PlaybackStatus.PLAYING
    val durationMs = snapshot.durationMs
    val pillShape = RoundedCornerShape(percent = 50)
    val glassColor = if (colors.isDark) {
        FoliaPanelColors.capsuleDark.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_DARK)
    } else {
        FoliaPanelColors.capsuleLight.copy(alpha = FoliaPanelColors.CAPSULE_ALPHA_LIGHT)
    }
    val edgeColor = if (colors.isDark) FoliaPanelColors.edgeDark else FoliaPanelColors.edgeLight
    val playContainer = if (colors.isDark) Color.White else colors.primary
    val playTint = if (colors.isDark) Color.Black else colors.background

    var scrubFraction by remember { mutableStateOf<Float?>(null) }
    val shownPositionMs = scrubFraction?.let { (it * durationMs).toLong() } ?: snapshot.positionMs

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(BAR_HEIGHT),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 胶囊：两侧时间夹一条细线，整体可点开播放页。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(PILL_HEIGHT)
                .shadow(
                    elevation = CAPSULE_ELEVATION,
                    shape = pillShape,
                    ambientColor = Color.Black.copy(alpha = 0.22f),
                    spotColor = Color.Black.copy(alpha = 0.22f),
                )
                .clip(pillShape)
                .background(glassColor)
                .border(1.dp, edgeColor, pillShape)
                .foliaClickable(onClick = onOpenPlayer)
                .padding(start = 16.dp, end = 62.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
                    .padding(horizontal = 10.dp),
            )
            Text(
                text = formatTime(durationMs),
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
                fontWeight = FontWeight.Medium,
            )
        }

        // 白色大圆键：压在胶囊右端，上下各露出一截（设计稿的「挂」在条上）。
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(PLAY_BUTTON)
                .shadow(elevation = 10.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(if (track != null) playContainer else playContainer.copy(alpha = 0.5f))
                .foliaClickable(enabled = track != null, onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (playing) FoliaIcons.Pause else FoliaIcons.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                tint = playTint,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

private val BAR_HEIGHT = 60.dp
private val PILL_HEIGHT = 48.dp
private val PLAY_BUTTON = 56.dp

/** 投影 `0 25px 50px -12px rgba(0,0,0,.25)`（capsuleGlass.ts:17）。 */
private val CAPSULE_ELEVATION = 18.dp
